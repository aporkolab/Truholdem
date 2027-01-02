package com.truholdem.dto;

import java.util.List;
import java.util.Map;

import com.truholdem.model.PlayerAction;

/**
 * What to do with a hand. The equity is simulated; the choice follows rules of thumb and not a solver.
 *
 * @param recommendedSize         the chips to bet or raise with, 0 for other actions
 * @param mixedStrategy           how often to choose which action
 * @param alternatives            the other actions, the best one first
 * @param exploitativeAdjustments how to react to opponents who make typical mistakes
 */
public record GTORecommendationDto(
        PlayerAction primaryAction,
        int recommendedSize,
        Map<PlayerAction, Double> mixedStrategy,
        HandStrengthCategory handCategory,
        String reasoning,
        double expectedValue,
        double confidence,
        List<ActionAlternative> alternatives,
        List<String> exploitativeAdjustments,
        String positionAdvice) {

    public enum HandStrengthCategory {
        VALUE_HEAVY("Strong Value", "Bet or raise for value."),
        MEDIUM_STRENGTH("Medium Strength", "Mostly check and call to keep the pot small."),
        DRAWING("Drawing Hand", "Weigh the price against the chance to hit. Semi-bluff now and then."),
        BLUFF_CANDIDATE("Bluff Candidate", "A good hand to bluff with, but not every time."),
        TRASH("No Value", "Fold to a bet and don't bluff.");

        private final String displayName;
        private final String defaultStrategy;

        HandStrengthCategory(String displayName, String defaultStrategy) {
            this.displayName = displayName;
            this.defaultStrategy = defaultStrategy;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDefaultStrategy() {
            return defaultStrategy;
        }
    }

    public record ActionAlternative(PlayerAction action, int size, double expectedValue, String reasoning) {
    }
}
