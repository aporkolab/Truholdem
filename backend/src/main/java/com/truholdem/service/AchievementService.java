package com.truholdem.service;

import com.truholdem.model.Achievement;
import com.truholdem.model.PlayerAchievement;
import com.truholdem.model.PlayerStatistics;
import com.truholdem.repository.AchievementRepository;
import com.truholdem.repository.PlayerAchievementRepository;
import com.truholdem.repository.PlayerStatisticsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class AchievementService {

    private static final Logger logger = LoggerFactory.getLogger(AchievementService.class);

    private final AchievementRepository achievementRepository;
    private final PlayerAchievementRepository playerAchievementRepository;
    private final PlayerStatisticsRepository statsRepository;

    public AchievementService(
            AchievementRepository achievementRepository,
            PlayerAchievementRepository playerAchievementRepository,
            PlayerStatisticsRepository statsRepository) {
        this.achievementRepository = achievementRepository;
        this.playerAchievementRepository = playerAchievementRepository;
        this.statsRepository = statsRepository;
    }

    public List<Achievement> checkAndUnlockAchievements(String playerName) {
        return statsRepository.findAndLockByPlayerName(playerName).map(this::unlockEarned).orElse(List.of());
    }

    /**
     * Unlocks every achievement that these statistics qualify for.
     *
     * @return the new ones
     */
    public List<Achievement> unlockEarned(PlayerStatistics stats) {
        Set<UUID> unlocked = playerAchievementRepository.findByPlayerStats(stats).stream()
                .map(unlock -> unlock.getAchievement().getId())
                .collect(Collectors.toSet());
        List<Achievement> earned = achievementRepository.findAll().stream()
                .filter(achievement -> !unlocked.contains(achievement.getId()))
                .filter(achievement -> achievement.checkRequirement(stats))
                .toList();
        for (Achievement achievement : earned) {
            playerAchievementRepository.save(new PlayerAchievement(stats, achievement));
            logger.info("Achievement {} unlocked", achievement.getCode());
        }
        return earned;
    }

    @Transactional(readOnly = true)
    public List<Achievement> getAllAchievements() {
        return achievementRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<Achievement> getVisibleAchievements() {
        return achievementRepository.findByIsHiddenFalse();
    }

    @Transactional(readOnly = true)
    public List<Achievement> getAchievementsByCategory(String category) {
        return achievementRepository.findByCategory(category);
    }

    @Transactional(readOnly = true)
    public List<UnlockedAchievement> getPlayerAchievements(String playerName) {
        return statsRepository.findByPlayerName(playerName).map(this::findUnlocked).orElse(List.of());
    }

    @Transactional(readOnly = true)
    public List<UnlockedAchievement> getRecentUnlocks() {
        return playerAchievementRepository.findTop20ByOrderByUnlockedAtDesc().stream()
                .map(UnlockedAchievement::new)
                .toList();
    }

    private List<UnlockedAchievement> findUnlocked(PlayerStatistics stats) {
        return playerAchievementRepository.findByPlayerStatsIdOrderByUnlockedAtDesc(stats.getId()).stream()
                .map(UnlockedAchievement::new)
                .toList();
    }

    /** The unlocked ones first, then those that are closest to it. */
    @Transactional(readOnly = true)
    public List<AchievementProgress> getPlayerProgress(String playerName) {
        PlayerStatistics stats = statsRepository.findByPlayerName(playerName).orElse(null);
        if (stats == null) {
            return List.of();
        }
        Set<UUID> unlocked = playerAchievementRepository.findByPlayerStats(stats).stream()
                .map(unlock -> unlock.getAchievement().getId())
                .collect(Collectors.toSet());
        return achievementRepository.findByIsHiddenFalse().stream()
                .map(achievement -> AchievementProgress.of(achievement, unlocked.contains(achievement.getId()), stats))
                .sorted(Comparator.comparing(AchievementProgress::isUnlocked)
                        .thenComparing(AchievementProgress::progressPercentage)
                        .reversed())
                .toList();
    }

    @Transactional(readOnly = true)
    public int getPlayerTotalPoints(String playerName) {
        return statsRepository.findByPlayerName(playerName)
                .map(stats -> playerAchievementRepository.getTotalPointsByPlayerStatsId(stats.getId()))
                .orElse(0);
    }

    @Transactional(readOnly = true)
    public AchievementSummary getPlayerSummary(String playerName) {
        List<UnlockedAchievement> unlocked = getPlayerAchievements(playerName);
        return new AchievementSummary(
                playerName,
                unlocked.size(),
                (int) achievementRepository.count(),
                unlocked.stream().mapToInt(unlock -> unlock.achievement().getPoints()).sum(),
                unlocked.stream().limit(5).map(AchievementInfo::new).toList());
    }

    public record UnlockedAchievement(String playerName, Achievement achievement, LocalDateTime unlockedAt) {

        UnlockedAchievement(PlayerAchievement unlock) {
            this(unlock.getPlayerStats().getPlayerName(), unlock.getAchievement(), unlock.getUnlockedAt());
        }
    }

    public record AchievementProgress(
            Achievement achievement,
            boolean isUnlocked,
            int currentProgress,
            int requiredProgress,
            int progressPercentage) {

        static AchievementProgress of(Achievement achievement, boolean unlocked, PlayerStatistics stats) {
            int current = achievement.progressOf(stats);
            int required = achievement.getRequirementValue();
            int percentage = unlocked || required <= 0 ? 100 : (int) Math.min(100, 100L * current / required);
            return new AchievementProgress(achievement, unlocked, current, required, percentage);
        }
    }

    public record AchievementSummary(
            String playerName,
            int unlockedCount,
            int totalAchievements,
            int totalPoints,
            List<AchievementInfo> recentUnlocks) {
    }

    public record AchievementInfo(String code, String name, String icon, LocalDateTime unlockedAt) {

        AchievementInfo(UnlockedAchievement unlock) {
            this(
                    unlock.achievement().getCode(),
                    unlock.achievement().getName(),
                    unlock.achievement().getIcon(),
                    unlock.unlockedAt());
        }
    }
}
