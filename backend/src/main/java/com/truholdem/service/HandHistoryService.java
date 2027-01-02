package com.truholdem.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.truholdem.model.Game;
import com.truholdem.model.GamePhase;
import com.truholdem.model.HandHistory;
import com.truholdem.model.Player;
import com.truholdem.model.PlayerAction;
import com.truholdem.repository.HandHistoryRepository;

/**
 * Records hands while they are played and looks up finished ones.
 */
@Service
@Transactional
public class HandHistoryService {

    private static final Logger logger = LoggerFactory.getLogger(HandHistoryService.class);

    private static final Limit MAX_HANDS = Limit.of(50);
    private static final Limit TOP_POTS = Limit.of(10);

    private final HandHistoryRepository handHistoryRepository;

    public HandHistoryService(HandHistoryRepository handHistoryRepository) {
        this.handHistoryRepository = handHistoryRepository;
    }

    // ---- Recording ----

    /** Call this when the cards are dealt and the blinds are posted. */
    public HandHistory startRecording(Game game) {
        return handHistoryRepository.save(new HandHistory(game));
    }

    public void recordAction(UUID gameId, Player player, PlayerAction action, int amount, GamePhase phase) {
        findOpenRecord(gameId).ifPresent(history -> history.recordAction(player, action, amount, phase));
    }

    /**
     * @param winnings what each winner got from the pots, by player id
     * @return the finished record; empty if nobody started one for this hand
     */
    public Optional<HandHistory> finishRecording(Game game, Map<UUID, Integer> winnings) {
        Optional<HandHistory> record = findOpenRecord(game.getId());
        record.ifPresent(history -> history.finish(game, winnings));
        return record;
    }

    private Optional<HandHistory> findOpenRecord(UUID gameId) {
        return handHistoryRepository.findFirstByGameIdAndFinishedFalseOrderByHandNumberDesc(gameId);
    }

    // ---- Lookup ----

    @Transactional(readOnly = true)
    public Optional<HandHistory> getHandHistory(UUID historyId) {
        return handHistoryRepository.findByIdAndFinishedTrue(historyId).map(HandHistoryService::load);
    }

    @Transactional(readOnly = true)
    public List<HandHistory> getGameHistory(UUID gameId) {
        return load(handHistoryRepository.findByGameIdAndFinishedTrueOrderByHandNumberDesc(gameId));
    }

    @Transactional(readOnly = true)
    public Page<HandHistory> getGameHistory(UUID gameId, int page, int size) {
        PageRequest newestFirst = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "handNumber"));
        Page<HandHistory> hands = handHistoryRepository.findByGameIdAndFinishedTrue(gameId, newestFirst);
        load(hands.getContent());
        return hands;
    }

    @Transactional(readOnly = true)
    public List<HandHistory> getPlayerHistory(UUID playerId) {
        return load(handHistoryRepository.findByPlayerId(playerId, MAX_HANDS));
    }

    /** The last hands that a user played while logged in. */
    @Transactional(readOnly = true)
    public List<HandHistory> getUserHistory(UUID userId) {
        return load(handHistoryRepository.findByUserId(userId, MAX_HANDS));
    }

    @Transactional(readOnly = true)
    public List<HandHistory> getPlayerWins(String playerName) {
        return load(handHistoryRepository.findByWinnerNameAndFinishedTrueOrderByPlayedAtDesc(playerName, MAX_HANDS));
    }

    @Transactional(readOnly = true)
    public List<HandHistory> getRecentHands() {
        return load(handHistoryRepository.findByFinishedTrueOrderByPlayedAtDesc(MAX_HANDS));
    }

    @Transactional(readOnly = true)
    public List<HandHistory> getBiggestPots() {
        return load(handHistoryRepository.findByFinishedTrueOrderByFinalPotDesc(TOP_POTS));
    }

    @Transactional(readOnly = true)
    public long getHandCount(UUID gameId) {
        return handHistoryRepository.countByGameIdAndFinishedTrue(gameId);
    }

    /** The collections are lazy and the callers read them after the transaction. */
    private static List<HandHistory> load(List<HandHistory> hands) {
        hands.forEach(HandHistoryService::load);
        return hands;
    }

    private static HandHistory load(HandHistory hand) {
        Hibernate.initialize(hand.getPlayers());
        Hibernate.initialize(hand.getActions());
        Hibernate.initialize(hand.getBoard());
        return hand;
    }

    // ---- Replay ----

    @Transactional(readOnly = true)
    public ReplayData generateReplayData(UUID historyId) {
        return handHistoryRepository.findByIdAndFinishedTrue(historyId).map(ReplayData::new).orElse(null);
    }

    public record ReplayData(
            UUID id,
            int handNumber,
            int smallBlind,
            int bigBlind,
            int dealerPosition,
            List<PlayerSnapshot> players,
            List<ReplayAction> actions,
            List<String> board,
            String winnerName,
            String winningHand,
            int finalPot) {

        public ReplayData(HandHistory history) {
            this(
                    history.getId(),
                    history.getHandNumber(),
                    history.getSmallBlind(),
                    history.getBigBlind(),
                    history.getDealerPosition(),
                    history.getPlayers().stream().map(PlayerSnapshot::new).toList(),
                    history.getActions().stream().map(ReplayAction::new).toList(),
                    history.getBoard().stream().map(card -> cardName(card.value(), card.suit())).toList(),
                    history.getWinnerName(),
                    history.getWinningHandDescription(),
                    history.getFinalPot());
        }

        private static String cardName(String value, String suit) {
            return value + " of " + suit;
        }
    }

    public record PlayerSnapshot(
            UUID id,
            String name,
            int startingChips,
            int seatPosition,
            String holeCard1,
            String holeCard2,
            Integer chipsWon) {

        PlayerSnapshot(HandHistory.HandHistoryPlayer player) {
            this(
                    player.getPlayerId(),
                    player.getPlayerName(),
                    player.getStartingChips(),
                    player.getSeatPosition(),
                    ReplayData.cardName(player.getHoleCard1Value(), player.getHoleCard1Suit()),
                    ReplayData.cardName(player.getHoleCard2Value(), player.getHoleCard2Suit()),
                    player.getChipsWon());
        }
    }

    public record ReplayAction(
            UUID playerId,
            String playerName,
            String action,
            int amount,
            String phase) {

        ReplayAction(HandHistory.ActionRecord action) {
            this(action.playerId(), action.playerName(), action.action(), action.amount(), action.phase());
        }
    }

    // ---- Deleting ----

    public void deleteGameHistory(UUID gameId) {
        handHistoryRepository.deleteByGameIdAndFinishedTrue(gameId);
        logger.info("Deleted the hand history of game {}", gameId);
    }
}
