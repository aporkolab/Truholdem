package com.truholdem.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.truholdem.model.Card;
import com.truholdem.model.GamePhase;
import com.truholdem.model.Pot;

/**
 * A game as one particular viewer may see it.
 *
 * @param raiseAllowed whether the current player may still raise
 */
public record GameResponse(
        UUID id,
        int handNumber,
        GamePhase phase,
        boolean isFinished,
        int smallBlind,
        int bigBlind,
        int dealerPosition,
        int buttonSeatPosition,
        boolean deadButton,
        List<PlayerView> players,
        List<Card> communityCards,
        int currentPlayerIndex,
        int currentPot,
        List<Pot> pots,
        int currentBet,
        int minRaiseAmount,
        int lastRaiseAmount,
        boolean raiseAllowed,
        String winnerName,
        String winningHandDescription,
        List<UUID> winnerIds,
        Instant createdAt,
        Instant updatedAt) {

    /**
     * @param hand empty if the viewer may not see these cards
     */
    public record PlayerView(
            UUID id,
            String name,
            boolean isBot,
            int seatPosition,
            int chips,
            int betAmount,
            int totalBetInRound,
            boolean folded,
            boolean isAllIn,
            boolean hasActed,
            List<Card> hand) {
    }
}
