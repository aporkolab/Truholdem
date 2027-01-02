package com.truholdem.dto;

import com.truholdem.model.BlindLevel;
import com.truholdem.model.Tournament;
import com.truholdem.model.TournamentRegistration;
import com.truholdem.model.TournamentStatus;
import com.truholdem.model.TournamentTable;
import com.truholdem.model.TournamentType;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * @param organizerId the user who may start and pause the tournament; null for tournaments of older versions
 * @param nextBlinds null at the last level
 * @param duration hours:minutes:seconds since the start; null before it
 */
public record TournamentDetailResponse(
    UUID id,
    String name,
    UUID organizerId,
    TournamentType type,
    TournamentStatus status,

    int registeredPlayers,
    int playersRemaining,
    int minPlayers,
    int maxPlayers,

    int currentLevel,
    BlindLevelInfo currentBlinds,
    BlindLevelInfo nextBlinds,
    long secondsToNextLevel,

    int startingChips,
    int averageStack,
    int chipLeaderStack,
    String chipLeaderName,

    int buyIn,
    int prizePool,
    List<Integer> payoutStructure,
    int paidPositions,

    int tableCount,
    List<TableSummary> tables,

    Instant createdAt,
    Instant startTime,
    String duration
) {

    public static TournamentDetailResponse from(Tournament tournament) {
        Optional<TournamentRegistration> chipLeader = tournament.getChipLeader();
        List<TableSummary> tables = tournament.getActiveTables().stream().map(TableSummary::from).toList();

        return new TournamentDetailResponse(
            tournament.getId(),
            tournament.getName(),
            tournament.getOrganizerId(),
            tournament.getTournamentType(),
            tournament.getStatus(),
            tournament.getRegistrations().size(),
            tournament.getPlayersRemaining(),
            tournament.getMinPlayers(),
            tournament.getMaxPlayers(),
            tournament.getCurrentLevel(),
            BlindLevelInfo.current(tournament),
            BlindLevelInfo.next(tournament),
            tournament.getTimeToNextLevel().toSeconds(),
            tournament.getStartingChips(),
            tournament.getAverageStack(),
            chipLeader.map(TournamentRegistration::getCurrentChips).orElse(0),
            chipLeader.map(TournamentRegistration::getPlayerName).orElse(null),
            tournament.getBuyIn(),
            tournament.getPrizePool(),
            tournament.getPayoutStructure(),
            tournament.getPaidPositions(),
            tables.size(),
            tables,
            tournament.getCreatedAt(),
            tournament.getStartTime(),
            tournament.getStartTime() == null ? null : format(tournament.getDuration())
        );
    }

    private static String format(Duration duration) {
        return String.format("%d:%02d:%02d",
            duration.toHours(), duration.toMinutesPart(), duration.toSecondsPart());
    }

    public record BlindLevelInfo(
        int level,
        int smallBlind,
        int bigBlind,
        int ante
    ) {
        public static BlindLevelInfo current(Tournament tournament) {
            return from(tournament, tournament.getCurrentLevel());
        }

        /** Null at the last level. */
        public static BlindLevelInfo next(Tournament tournament) {
            return tournament.getBlindStructure().hasMoreLevels(tournament.getCurrentLevel())
                ? from(tournament, tournament.getCurrentLevel() + 1)
                : null;
        }

        private static BlindLevelInfo from(Tournament tournament, int levelNumber) {
            BlindLevel level = tournament.getBlindStructure().getLevelAt(levelNumber);
            return new BlindLevelInfo(
                levelNumber,
                level.getSmallBlind(),
                level.getBigBlind(),
                level.getAnte()
            );
        }
    }

    public record TableSummary(
        UUID id,
        int tableNumber,
        int playerCount,
        boolean isFinalTable
    ) {
        public static TableSummary from(TournamentTable table) {
            return new TableSummary(
                table.getId(),
                table.getTableNumber(),
                table.getPlayerCount(),
                table.isFinalTable()
            );
        }
    }
}
