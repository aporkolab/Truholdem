package com.truholdem.dto;

import static java.util.stream.Collectors.joining;

import java.util.List;
import java.util.UUID;

import com.truholdem.model.Card;

/**
 * Who won how much at the showdown, and the hands in the order in which they were shown.
 */
public class ShowdownResult {

    private final List<WinnerInfo> winners;
    private final List<ShownHand> shownHands;
    private final int totalPot;
    private final String message;

    public ShowdownResult(List<WinnerInfo> winners, List<ShownHand> shownHands, int totalPot) {
        this.winners = winners;
        this.shownHands = shownHands;
        this.totalPot = totalPot;
        this.message = describe(winners);
    }

    private static String describe(List<WinnerInfo> winners) {
        if (winners.size() == 1) {
            WinnerInfo winner = winners.getFirst();
            return "%s wins %d with %s".formatted(
                    winner.playerName(), winner.amountWon(), winner.handDescription());
        }
        return winners.stream()
                .map(winner -> "%s wins %d".formatted(winner.playerName(), winner.amountWon()))
                .collect(joining(", "));
    }

    public List<WinnerInfo> getWinners() {
        return winners;
    }

    public List<ShownHand> getShownHands() {
        return shownHands;
    }

    public int getTotalPot() {
        return totalPot;
    }

    public String getMessage() {
        return message;
    }

    public record WinnerInfo(
            UUID playerId,
            String playerName,
            int amountWon,
            String handDescription,
            List<Card> holeCards) {
    }

    public record ShownHand(
            UUID playerId,
            String playerName,
            List<Card> holeCards,
            String handDescription) {
    }
}
