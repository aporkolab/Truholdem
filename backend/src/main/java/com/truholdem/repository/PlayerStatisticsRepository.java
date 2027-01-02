package com.truholdem.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.truholdem.model.PlayerStatistics;

import jakarta.persistence.LockModeType;

public interface PlayerStatisticsRepository extends JpaRepository<PlayerStatistics, UUID> {

    Optional<PlayerStatistics> findByUserId(UUID userId);

    Optional<PlayerStatistics> findByPlayerName(String playerName);

    /**
     * For updates. The same name can sit at several tables, and without the lock two hands that end at
     * the same time would overwrite each other's numbers.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PlayerStatistics> findAndLockByPlayerName(String playerName);

    List<PlayerStatistics> findByPlayerNameContainingIgnoreCase(String name, Limit limit);

    List<PlayerStatistics> findTop10ByOrderByHandsWonDesc();

    List<PlayerStatistics> findTop10ByOrderByTotalWinningsDesc();

    List<PlayerStatistics> findTop10ByOrderByBiggestPotWonDesc();

    List<PlayerStatistics> findTop10ByOrderByLongestWinStreakDesc();

    @Query("""
            SELECT ps FROM PlayerStatistics ps
            WHERE ps.handsPlayed >= :minHands
            ORDER BY ps.handsWon * 1.0 / ps.handsPlayed DESC""")
    List<PlayerStatistics> findTopPlayersByWinRate(int minHands, Limit limit);

    List<PlayerStatistics> findTop20ByOrderByHandsPlayedDesc();

    List<PlayerStatistics> findTop20ByLastHandPlayedIsNotNullOrderByLastHandPlayedDesc();
}
