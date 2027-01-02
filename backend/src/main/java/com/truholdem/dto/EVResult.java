package com.truholdem.dto;

import java.util.Locale;

import com.truholdem.model.PlayerAction;

/**
 * What an action is worth in chips compared to folding, if nobody bets any more after it.
 *
 * @param evPercentOfPot  the expected value in percent of the pot before the action
 * @param breakEvenEquity the equity above which the action wins chips
 * @param equityDelta     how far the actual equity is above that
 * @param amountRequired  the chips that the action costs
 * @param potSize         the pot before the action
 */
public record EVResult(
        PlayerAction action,
        double expectedValue,
        double evPercentOfPot,
        double breakEvenEquity,
        double actualEquity,
        double equityDelta,
        int amountRequired,
        int potSize,
        boolean isProfitable,
        String explanation) {

    public static EVResult forFold(int potSize, double equity) {
        return of(PlayerAction.FOLD, 0, 0, equity, 0, potSize,
                "Folding costs nothing but gives up the pot");
    }

    public static EVResult forCheck(int potSize, double equity) {
        return of(PlayerAction.CHECK, equity * potSize, 0, equity, 0, potSize, format(
                "Check for free with %.1f%% equity", equity * 100));
    }

    public static EVResult forCall(int potSize, int callAmount, double equity) {
        int finalPot = potSize + callAmount;
        double breakEven = (double) callAmount / finalPot;
        return of(PlayerAction.CALL, equity * finalPot - callAmount, breakEven, equity, callAmount, potSize, format(
                "Call %d into a pot of %d. That needs %.1f%% equity and there is %.1f%%",
                callAmount, potSize, breakEven * 100, equity * 100));
    }

    /** @param foldEquity the chance that everybody folds to the bet */
    public static EVResult forBet(int potSize, int betAmount, double equity, double foldEquity) {
        return forBetOrRaise(PlayerAction.BET, potSize, 0, betAmount, equity, foldEquity);
    }

    /**
     * @param toCall the part of the amount that only matches the bet of the opponent
     * @param amount all the chips that the raise costs
     * @param foldEquity the chance that everybody folds to the raise
     */
    public static EVResult forRaise(int potSize, int toCall, int amount, double equity, double foldEquity) {
        return forBetOrRaise(PlayerAction.RAISE, potSize, toCall, amount, equity, foldEquity);
    }

    private static EVResult forBetOrRaise(PlayerAction action, int potSize, int toCall, int amount,
                                          double equity, double foldEquity) {
        int finalPot = potSize + amount + amount - toCall;
        double called = 1 - foldEquity;
        double ev = foldEquity * potSize + called * (equity * finalPot - amount);
        double breakEven = called == 0 ? 0
                : Math.max(0, (amount - foldEquity * potSize / called) / finalPot);
        return of(action, ev, breakEven, equity, amount, potSize, format(
                "%s %d into a pot of %d. Everybody folds in %.0f%%. Otherwise it needs %.1f%% equity and there is %.1f%%",
                action == PlayerAction.BET ? "Bet" : "Raise with", amount, potSize,
                foldEquity * 100, breakEven * 100, equity * 100));
    }

    private static EVResult of(PlayerAction action, double ev, double breakEven, double equity,
                               int amount, int potSize, String explanation) {
        double percentOfPot = potSize == 0 ? 0 : ev / potSize * 100;
        return new EVResult(action, ev, percentOfPot, breakEven, equity, equity - breakEven,
                amount, potSize, ev >= 0, explanation);
    }

    private static String format(String text, Object... values) {
        return String.format(Locale.ROOT, text, values);
    }
}
