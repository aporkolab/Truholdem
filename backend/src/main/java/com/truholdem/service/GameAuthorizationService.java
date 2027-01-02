package com.truholdem.service;

import java.util.NoSuchElementException;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import com.truholdem.model.Game;
import com.truholdem.model.Player;

/**
 * Decides who may act in a game. The seats of a logged-in user belong to that user alone. The seats of a
 * guest have no owner: anybody who knows the random ids of the game and the player may use them.
 */
@Service
public class GameAuthorizationService {

    private static final Logger logger = LoggerFactory.getLogger(GameAuthorizationService.class);

    private final PokerGameService pokerGameService;

    public GameAuthorizationService(PokerGameService pokerGameService) {
        this.pokerGameService = pokerGameService;
    }

    /**
     * @param userId the user who wants to act, or null for a guest
     */
    public void checkCanPlay(UUID gameId, UUID playerId, UUID userId) {
        Player player = findGame(gameId).findPlayer(playerId)
                .orElseThrow(() -> new NoSuchElementException("Player not found: " + playerId));
        if (!hasControl(player, userId)) {
            logger.warn("User {} tried to act for player {} in game {}", userId, playerId, gameId);
            throw new AccessDeniedException("You can only control your own player");
        }
    }

    /**
     * For what moves the whole table on: the turn of a bot and the next hand.
     *
     * @param userId the user who asks, or null for a guest
     */
    public void checkCanAdvance(UUID gameId, UUID userId) {
        if (findGame(gameId).getPlayers().stream().noneMatch(player -> hasControl(player, userId))) {
            logger.warn("User {} tried to advance game {} without a seat in it", userId, gameId);
            throw new AccessDeniedException("You are not a participant in this game");
        }
    }

    private static boolean hasControl(Player player, UUID userId) {
        return player.isGuest() || player.isOwnedBy(userId);
    }

    private Game findGame(UUID gameId) {
        return pokerGameService.getGame(gameId)
                .orElseThrow(() -> new NoSuchElementException("Game not found: " + gameId));
    }
}
