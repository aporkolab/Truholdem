package com.truholdem.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.truholdem.model.HandHistory;

/**
 * Everything that is shown to users must leave out unfinished hands.
 */
public interface HandHistoryRepository extends JpaRepository<HandHistory, UUID> {

    /** The record of the hand that is being played. */
    Optional<HandHistory> findFirstByGameIdAndFinishedFalseOrderByHandNumberDesc(UUID gameId);

    Optional<HandHistory> findByIdAndFinishedTrue(UUID id);

    List<HandHistory> findByGameIdAndFinishedTrueOrderByHandNumberDesc(UUID gameId);

    Page<HandHistory> findByGameIdAndFinishedTrue(UUID gameId, Pageable pageable);

    long countByGameIdAndFinishedTrue(UUID gameId);

    @Query("""
            SELECT h FROM HandHistory h
            WHERE h.finished = true
              AND EXISTS (SELECT 1 FROM h.players p WHERE p.playerId = :playerId)
            ORDER BY h.playedAt DESC""")
    List<HandHistory> findByPlayerId(UUID playerId, Limit limit);

    @Query("""
            SELECT h FROM HandHistory h
            WHERE h.finished = true
              AND EXISTS (SELECT 1 FROM h.players p WHERE p.userId = :userId)
            ORDER BY h.playedAt DESC""")
    List<HandHistory> findByUserId(UUID userId, Limit limit);

    List<HandHistory> findByWinnerNameAndFinishedTrueOrderByPlayedAtDesc(String winnerName, Limit limit);

    List<HandHistory> findByFinishedTrueOrderByPlayedAtDesc(Limit limit);

    List<HandHistory> findByFinishedTrueOrderByFinalPotDesc(Limit limit);

    void deleteByGameIdAndFinishedTrue(UUID gameId);
}
