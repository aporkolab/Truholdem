package com.truholdem.service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.truholdem.config.CacheConfig;
import com.truholdem.model.GamePhase;
import com.truholdem.model.HandHistory;
import com.truholdem.model.HandHistory.ActionRecord;
import com.truholdem.model.HandHistory.HandHistoryPlayer;
import com.truholdem.model.Player;
import com.truholdem.model.PlayerStatistics;
import com.truholdem.model.User;
import com.truholdem.repository.PlayerStatisticsRepository;
import com.truholdem.repository.UserRepository;

/**
 * Statistics by player name. The name of a registered user belongs to that user: nobody else can change
 * those numbers by taking the same name at a table.
 */
@Service
@Transactional
public class PlayerStatisticsService {

    private static final Logger logger = LoggerFactory.getLogger(PlayerStatisticsService.class);

    private static final int MIN_HANDS_FOR_WIN_RATE = 10;
    private static final Limit TOP_10 = Limit.of(10);
    private static final Limit MAX_SEARCH_RESULTS = Limit.of(50);

    private final PlayerStatisticsRepository statsRepository;
    private final UserRepository userRepository;
    private final AchievementService achievementService;

    public PlayerStatisticsService(
            PlayerStatisticsRepository statsRepository,
            UserRepository userRepository,
            AchievementService achievementService) {
        this.statsRepository = statsRepository;
        this.userRepository = userRepository;
        this.achievementService = achievementService;
    }

    // ---- Recording ----

    /** Counts a new game for everybody at the table. */
    public void startSession(List<Player> players) {
        // Always lock in the same order, or two games with the same names could block each other
        players.stream()
                .sorted(Comparator.comparing(Player::getName))
                .forEach(player -> update(player.getName(), player.getUserId(), PlayerStatistics::startNewSession));
    }

    /** Adds a finished hand to the statistics of everybody who was dealt in. */
    public void recordHand(HandHistory hand) {
        hand.getPlayers().stream()
                .sorted(Comparator.comparing(HandHistoryPlayer::getPlayerName))
                .forEach(player -> update(player.getPlayerName(), player.getUserId(),
                        stats -> recordHand(stats, hand, player)));
    }

    private void recordHand(PlayerStatistics stats, HandHistory hand, HandHistoryPlayer player) {
        List<ActionRecord> actions = hand.actionsOf(player.getPlayerId());
        int paid = actions.stream().mapToInt(ActionRecord::amount).sum();
        boolean won = player.getChipsWon() > 0;

        List<ActionRecord> preFlop = actions.stream()
                .filter(action -> GamePhase.PRE_FLOP.name().equals(action.phase()) && !action.isBlind())
                .toList();
        stats.recordHandPlayed(
                preFlop.stream().anyMatch(action -> action.amount() > 0),
                preFlop.stream().anyMatch(action -> isRaise(action.action())));

        actions.forEach(action -> count(stats, action.action()));
        boolean folded = actions.stream().anyMatch(action -> "FOLD".equals(action.action()));
        if (hand.endedInShowdown() && !folded) {
            stats.recordShowdown(won);
        }
        if (paid == player.getStartingChips()) {
            stats.recordAllIn();
            stats.recordAllInResult(won);
        }
        stats.recordResult(player.getChipsWon(), player.getChipsInvested());
    }

    private static void count(PlayerStatistics stats, String action) {
        switch (action) {
            case "BET" -> stats.recordBet();
            case "RAISE", "ALL_IN" -> stats.recordRaise();
            case "CALL" -> stats.recordCall();
            case "FOLD" -> stats.recordFold();
            case "CHECK" -> stats.recordCheck();
            default -> { } // blinds are not decisions
        }
    }

    private static boolean isRaise(String action) {
        return "RAISE".equals(action) || "ALL_IN".equals(action);
    }

    private void update(String playerName, UUID userId, Consumer<PlayerStatistics> change) {
        Optional<User> registered = userRepository.findByUsername(playerName);
        if (registered.isPresent() && !registered.get().getId().equals(userId)) {
            logger.debug("No statistics for a seat that uses the name of a registered user");
            return;
        }
        PlayerStatistics stats = statsRepository.findAndLockByPlayerName(playerName)
                .orElseGet(() -> statsRepository.save(new PlayerStatistics(playerName)));
        if (registered.isPresent() && stats.getUserId() == null) {
            stats.setUserId(userId);
        }
        change.accept(stats);
        if (stats.getUserId() != null) {
            achievementService.unlockEarned(stats);
        }
    }

    // ---- Lookup ----

    @Transactional(readOnly = true)
    public Optional<PlayerStatistics> getStatsByName(String playerName) {
        return statsRepository.findByPlayerName(playerName);
    }

    @Transactional(readOnly = true)
    public Optional<PlayerStatistics> getStatsByUserId(UUID userId) {
        return statsRepository.findByUserId(userId);
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> searchPlayers(String nameQuery) {
        return statsRepository.findByPlayerNameContainingIgnoreCase(nameQuery, MAX_SEARCH_RESULTS);
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> getTopByHandsWon() {
        return statsRepository.findTop10ByOrderByHandsWonDesc();
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> getTopByWinnings() {
        return statsRepository.findTop10ByOrderByTotalWinningsDesc();
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> getTopByBiggestPot() {
        return statsRepository.findTop10ByOrderByBiggestPotWonDesc();
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> getTopByWinStreak() {
        return statsRepository.findTop10ByOrderByLongestWinStreakDesc();
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> getTopByWinRate() {
        return statsRepository.findTopPlayersByWinRate(MIN_HANDS_FOR_WIN_RATE, TOP_10);
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> getMostActive() {
        return statsRepository.findTop20ByOrderByHandsPlayedDesc();
    }

    @Transactional(readOnly = true)
    public List<PlayerStatistics> getRecentlyActive() {
        return statsRepository.findTop20ByLastHandPlayedIsNotNullOrderByLastHandPlayedDesc();
    }

    @Cacheable(CacheConfig.LEADERBOARD)
    @Transactional(readOnly = true)
    public LeaderboardData getLeaderboard() {
        return new LeaderboardData(
                getTopByWinnings(),
                getTopByHandsWon(),
                getTopByWinRate(),
                getTopByBiggestPot(),
                getTopByWinStreak(),
                getMostActive());
    }

    public record LeaderboardData(
            List<PlayerStatistics> byWinnings,
            List<PlayerStatistics> byHandsWon,
            List<PlayerStatistics> byWinRate,
            List<PlayerStatistics> byBiggestPot,
            List<PlayerStatistics> byWinStreak,
            List<PlayerStatistics> mostActive) {
    }

    /**
     * @return null if nobody has played under this name
     */
    @Transactional(readOnly = true)
    public PlayerStatsSummary getStatsSummary(String playerName) {
        return statsRepository.findByPlayerName(playerName).map(PlayerStatsSummary::new).orElse(null);
    }

    public record PlayerStatsSummary(
            String playerName,
            int handsPlayed,
            int handsWon,
            double winRate,
            BigDecimal netProfit,
            double vpip,
            double pfr,
            double aggressionFactor,
            double wtsd,
            double wonAtShowdown,
            int biggestPotWon,
            int longestWinStreak,
            int totalSessions) {

        PlayerStatsSummary(PlayerStatistics stats) {
            this(
                    stats.getPlayerName(),
                    stats.getHandsPlayed(),
                    stats.getHandsWon(),
                    stats.getWinRate(),
                    stats.getNetProfit(),
                    stats.getVPIP(),
                    stats.getPFR(),
                    stats.getAggressionFactor(),
                    stats.getWTSD(),
                    stats.getWonAtShowdown(),
                    stats.getBiggestPotWon(),
                    stats.getLongestWinStreak(),
                    stats.getTotalSessions());
        }
    }
}
