package com.truholdem.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.truholdem.model.GamePhase;

/**
 * How well somebody played a hand.
 *
 * @param evDifference the chips that the decisions cost in total, compared to the best ones
 * @param keyDecisions the decisions that cost a noticeable part of the pot
 */
public record HandAnalysisDto(
        UUID handHistoryId,
        String playerName,
        String handSummary,
        OverallAssessment overallAssessment,
        double evDifference,
        Map<GamePhase, StreetAnalysis> streetAnalyses,
        List<DecisionAnalysis> keyDecisions,
        List<String> suggestions,
        List<String> studyTopics) {

    public long getMistakeCount() {
        return countActions(ActionAssessment.MISTAKE) + getBlunderCount();
    }

    public long getBlunderCount() {
        return countActions(ActionAssessment.BLUNDER);
    }

    private long countActions(ActionAssessment assessment) {
        return streetAnalyses.values().stream()
                .flatMap(street -> street.actions().stream())
                .filter(action -> action.assessment() == assessment)
                .count();
    }

    public enum OverallAssessment {
        OPTIMAL("Optimal Play", "Every decision was the best one or close to it"),
        GOOD("Good Play", "Minor mistakes that cost little"),
        MIXED("Mixed Play", "Some good decisions, some mistakes"),
        POOR("Poor Play", "Several significant mistakes"),
        COSTLY("Costly Mistakes", "Major errors that cost many chips");

        private final String label;
        private final String description;

        OverallAssessment(String label, String description) {
            this.label = label;
            this.description = description;
        }

        public String getLabel() {
            return label;
        }

        public String getDescription() {
            return description;
        }
    }

    /**
     * @param equityAtStart against the opponents who were in the hand when the cards of the street came
     * @param equityAtEnd   against those who were left at its end
     */
    public record StreetAnalysis(
            GamePhase phase,
            double equityAtStart,
            double equityAtEnd,
            int potAtStart,
            int potAtEnd,
            String boardTexture,
            List<ActionAnalysis> actions,
            String streetSummary) {
    }

    /**
     * @param actionIndex the place of the action in the list of actions of the hand
     * @param amount      the chips that the player paid
     * @param options     what the player could have done, the best one first
     */
    public record ActionAnalysis(
            int actionIndex,
            String action,
            int amount,
            double equityAtTime,
            double potOdds,
            double actualEV,
            double optimalEV,
            String optimalAction,
            ActionAssessment assessment,
            String reasoning,
            List<EVResult> options) {

        @JsonProperty("evLost")
        public double evLost() {
            return optimalEV - actualEV;
        }

        public boolean wasOptimal() {
            return assessment == ActionAssessment.OPTIMAL || assessment == ActionAssessment.GOOD;
        }
    }

    public enum ActionAssessment {
        OPTIMAL("✓ Optimal"),
        GOOD("○ Good"),
        ACCEPTABLE("~ Acceptable"),
        QUESTIONABLE("? Questionable"),
        MISTAKE("✗ Mistake"),
        BLUNDER("✗✗ Blunder");

        private final String symbol;

        ActionAssessment(String symbol) {
            this.symbol = symbol;
        }

        public String getSymbol() {
            return symbol;
        }

        /** Judges a loss by its share of the pot. */
        public static ActionAssessment fromEVLoss(double evLoss, int potSize) {
            double percentOfPot = evLoss / Math.max(1, potSize) * 100;
            if (percentOfPot < 1) {
                return OPTIMAL;
            }
            if (percentOfPot < 3) {
                return GOOD;
            }
            if (percentOfPot < 8) {
                return ACCEPTABLE;
            }
            if (percentOfPot < 15) {
                return QUESTIONABLE;
            }
            return percentOfPot < 30 ? MISTAKE : BLUNDER;
        }
    }

    public record DecisionAnalysis(
            GamePhase phase,
            String situation,
            String actualAction,
            String optimalAction,
            double evDifference,
            EquityResult equityAtDecision,
            List<EVResult> actionEVs,
            GTORecommendationDto gtoRecommendation,
            String detailedExplanation) {
    }
}
