package com.truholdem.dto;

import java.util.Locale;
import java.util.Map;

/**
 * How well a hand does against others, found by dealing the rest of the cards many times.
 *
 * @param equity            the share of the pot that the hand wins on average, from 0 to 1
 * @param handTypeBreakdown how often the hand ended up as each type, by the name of the type
 * @param confidenceLow     the lower end of the 95% confidence interval of the equity
 * @param confidenceHigh    the upper end of it
 */
public record EquityResult(
        double winProbability,
        double tieProbability,
        double loseProbability,
        double equity,
        int simulationCount,
        Map<String, Double> handTypeBreakdown,
        double confidenceLow,
        double confidenceHigh) {

    /** @param potShares the sum of the shares of the pot that the hand won: 1 for a win, 1/2 for a two-way tie */
    public static EquityResult of(int simulations, int wins, int ties, double potShares,
                                  Map<String, Double> handTypeBreakdown) {
        double equity = potShares / simulations;
        double margin = 1.96 * Math.sqrt(equity * (1 - equity) / simulations);
        return new EquityResult(
                (double) wins / simulations,
                (double) ties / simulations,
                (double) (simulations - wins - ties) / simulations,
                equity,
                simulations,
                handTypeBreakdown,
                Math.max(0, equity - margin),
                Math.min(1, equity + margin));
    }

    public String equityPercentage() {
        return String.format(Locale.ROOT, "%.1f%%", equity * 100);
    }

    public boolean isFavorite() {
        return equity > 0.5;
    }
}
