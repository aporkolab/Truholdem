package com.truholdem.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import com.truholdem.domain.event.TournamentCompleted;
import com.truholdem.domain.event.TournamentCreated;
import com.truholdem.domain.event.TournamentEvent;
import com.truholdem.domain.event.TournamentLevelAdvanced;
import com.truholdem.domain.event.TournamentPlayerEliminated;
import com.truholdem.domain.event.TournamentPlayerRegistered;
import com.truholdem.domain.event.TournamentStarted;
import com.truholdem.domain.event.TournamentTableCreated;
import com.truholdem.domain.event.TournamentTablesRebalanced;
import com.truholdem.dto.TournamentMessage;

/**
 * Tells the subscribers of a tournament what happens in it.
 */
@Service
public class TournamentNotificationService {

    private static final String TOURNAMENT_TOPIC = "/topic/tournament/";
    private static final String LOBBY_TOPIC = "/topic/tournaments/lobby";

    private final BroadcastService broadcastService;

    public TournamentNotificationService(BroadcastService broadcastService) {
        this.broadcastService = broadcastService;
    }

    @EventListener
    public void onTournamentEvent(TournamentEvent event) {
        switch (event) {
            case TournamentCreated created -> onCreated(created);
            case TournamentPlayerRegistered registered -> send(registered, "PLAYER_REGISTERED", Map.of(
                    "playerId", registered.getPlayerId(),
                    "playerName", registered.getPlayerName(),
                    "currentCount", registered.getCurrentRegistrations(),
                    "maxPlayers", registered.getMaxPlayers()));
            case TournamentStarted started -> send(started, "TOURNAMENT_STARTED", Map.of(
                    "playerCount", started.getPlayerCount(),
                    "tableCount", started.getTableCount(),
                    "prizePool", started.getPrizePool()));
            case TournamentTableCreated table -> send(table, "TABLE_CREATED", Map.of(
                    "tableId", table.getTableId(),
                    "tableNumber", table.getTableNumber(),
                    "playerIds", table.getSeatedPlayerIds(),
                    "isFinalTable", table.isFinalTable()));
            case TournamentLevelAdvanced level -> send(level, "BLIND_LEVEL_INCREASED", Map.of(
                    "newLevel", level.getNewLevel(),
                    "smallBlind", level.getSmallBlind(),
                    "bigBlind", level.getBigBlind(),
                    "ante", level.getAnte(),
                    "playersRemaining", level.getPlayersRemaining()));
            case TournamentPlayerEliminated eliminated -> onEliminated(eliminated);
            case TournamentTablesRebalanced rebalanced -> onRebalanced(rebalanced);
            case TournamentCompleted completed -> send(completed, "TOURNAMENT_COMPLETED", Map.of(
                    "winnerId", completed.getWinnerId(),
                    "winnerName", completed.getWinnerName(),
                    "totalPrizePool", completed.getTotalPrizePool(),
                    "totalPlayers", completed.getTotalPlayers(),
                    "finalLevel", completed.getFinalLevel(),
                    "durationMinutes", completed.getDuration().toMinutes(),
                    "topFinishers", completed.getTopFinishers()));
        }
    }

    private void onCreated(TournamentCreated created) {
        Map<String, Object> data = Map.of(
                "name", created.getTournamentName(),
                "type", created.getTournamentType(),
                "buyIn", created.getBuyIn(),
                "startingChips", created.getStartingChips(),
                "maxPlayers", created.getMaxPlayers());
        send(created, "TOURNAMENT_CREATED", data);
        broadcastService.send(LOBBY_TOPIC,
                TournamentMessage.of("TOURNAMENT_CREATED", created.getTournamentId(), data));
    }

    private void onEliminated(TournamentPlayerEliminated eliminated) {
        Map<String, Object> data = new HashMap<>(Map.of(
                "playerId", eliminated.getPlayerId(),
                "playerName", eliminated.getPlayerName(),
                "finishPosition", eliminated.getFinishPosition(),
                "prize", eliminated.getPrizeWon(),
                "playersRemaining", eliminated.getPlayersRemaining()));
        UUID eliminatedBy = eliminated.getEliminatedBy();
        if (eliminatedBy != null) {
            data.put("eliminatedBy", eliminatedBy);
        }
        send(eliminated, "PLAYER_ELIMINATED", data);
    }

    private void onRebalanced(TournamentTablesRebalanced rebalanced) {
        if (rebalanced.isFinalTableFormed()) {
            send(rebalanced, "FINAL_TABLE_REACHED", Map.of("activeTableCount", rebalanced.getActiveTableCount()));
        }
        send(rebalanced, "TABLE_REBALANCED", Map.of(
                "activeTableCount", rebalanced.getActiveTableCount(),
                "playerMoves", rebalanced.getPlayerMoves(),
                "closedTableIds", rebalanced.getClosedTableIds(),
                "finalTableFormed", rebalanced.isFinalTableFormed()));
    }

    private void send(TournamentEvent event, String type, Map<String, Object> data) {
        UUID tournamentId = event.getTournamentId();
        broadcastService.send(TOURNAMENT_TOPIC + tournamentId, TournamentMessage.of(type, tournamentId, data));
    }
}
