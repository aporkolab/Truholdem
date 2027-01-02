package com.truholdem.repository;

import com.truholdem.model.PlayerAchievement;
import com.truholdem.model.PlayerStatistics;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PlayerAchievementRepository extends JpaRepository<PlayerAchievement, UUID> {

    List<PlayerAchievement> findByPlayerStats(PlayerStatistics playerStats);

    List<PlayerAchievement> findByPlayerStatsIdOrderByUnlockedAtDesc(UUID playerStatsId);

    @Query("SELECT COALESCE(SUM(pa.achievement.points), 0) FROM PlayerAchievement pa WHERE pa.playerStats.id = :statsId")
    int getTotalPointsByPlayerStatsId(@Param("statsId") UUID statsId);

    @EntityGraph(attributePaths = {"playerStats", "achievement"})
    List<PlayerAchievement> findTop20ByOrderByUnlockedAtDesc();
}
