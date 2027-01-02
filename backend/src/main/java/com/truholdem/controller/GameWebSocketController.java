package com.truholdem.controller;

import java.security.Principal;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.messaging.simp.annotation.SubscribeMapping;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import com.truholdem.dto.GameResponse;
import com.truholdem.dto.PlayerActionRequest;
import com.truholdem.mapper.GameMapper;
import com.truholdem.model.User;
import com.truholdem.service.GameAuthorizationService;
import com.truholdem.service.PokerGameService;

import jakarta.validation.Valid;

/**
 * Games over STOMP. What happens at a table goes to everybody through /topic/game/{gameId}, an error only to
 * the sender through /user/queue/errors. Messages sent while a client was offline are gone, but each one has
 * the whole state: after reconnecting, a client subscribes to /app/game/{gameId} and gets the current state.
 */
@Controller
public class GameWebSocketController {

    private static final Logger logger = LoggerFactory.getLogger(GameWebSocketController.class);

    private final PokerGameService pokerGameService;
    private final GameAuthorizationService authorizationService;
    private final GameMapper gameMapper;

    public GameWebSocketController(
            PokerGameService pokerGameService,
            GameAuthorizationService authorizationService,
            GameMapper gameMapper) {
        this.pokerGameService = pokerGameService;
        this.authorizationService = authorizationService;
        this.gameMapper = gameMapper;
    }

    @SubscribeMapping("/game/{gameId}")
    public GameResponse getCurrentState(@DestinationVariable UUID gameId, Principal principal) {
        return pokerGameService.getGame(gameId)
                .map(game -> gameMapper.toResponse(game, userIdOf(principal)))
                .orElseThrow(() -> new NoSuchElementException("Game not found: " + gameId));
    }

    @MessageMapping("/game/{gameId}/action")
    public void handlePlayerAction(
            @DestinationVariable UUID gameId,
            @Payload @Valid PlayerActionRequest request,
            Principal principal) {
        if (request.getPlayerId() == null) {
            throw new IllegalArgumentException("Player ID is required");
        }
        authorizationService.checkCanPlay(gameId, request.getPlayerId(), userIdOf(principal));
        pokerGameService.playerAct(gameId, request.getPlayerId(), request.getAction(), request.getAmount());
    }

    @MessageExceptionHandler({
            IllegalArgumentException.class,
            IllegalStateException.class,
            NoSuchElementException.class,
            AccessDeniedException.class})
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorMessage handleRejectedAction(RuntimeException e) {
        return new ErrorMessage(e.getMessage());
    }

    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorMessage handleUnexpectedError(Exception e) {
        logger.error("WebSocket action failed", e);
        return new ErrorMessage("The action could not be processed");
    }

    public record ErrorMessage(String message) {
    }

    private static UUID userIdOf(Principal principal) {
        return principal instanceof Authentication authentication && authentication.getPrincipal() instanceof User user
                ? user.getId()
                : null;
    }
}
