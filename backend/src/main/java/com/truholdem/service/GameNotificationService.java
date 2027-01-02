package com.truholdem.service;

import org.springframework.stereotype.Service;

import com.truholdem.model.GameUpdateType;
import com.truholdem.dto.PlayerActionMessageDto;
import com.truholdem.dto.ShowdownResult;
import com.truholdem.dto.WebSocketGameUpdateMessage;
import com.truholdem.mapper.GameMapper;
import com.truholdem.model.Game;

/**
 * Tells everybody who watches a table what happened there.
 */
@Service
public class GameNotificationService {

    private final BroadcastService broadcastService;
    private final GameMapper gameMapper;

    public GameNotificationService(BroadcastService broadcastService, GameMapper gameMapper) {
        this.broadcastService = broadcastService;
        this.gameMapper = gameMapper;
    }

    public void broadcastGameUpdate(Game game) {
        broadcast(game, GameUpdateType.GAME_STATE, null, "Game state updated");
    }

    public void broadcastPlayerAction(Game game, PlayerActionMessageDto action) {
        broadcast(game, GameUpdateType.PLAYER_ACTION, action,
                action.playerName() + " performed " + action.action());
    }

    public void broadcastShowdown(Game game, ShowdownResult result) {
        broadcast(game, GameUpdateType.SHOWDOWN, result, result.getMessage());
    }

    private void broadcast(Game game, GameUpdateType type, Object payload, String message) {
        broadcastService.send("/topic/game/" + game.getId(),
                new WebSocketGameUpdateMessage(type, gameMapper.toPublicResponse(game), payload, message));
    }
}
