package com.truholdem.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.truholdem.model.Card;
import com.truholdem.model.Game;
import com.truholdem.model.GamePhase;
import com.truholdem.model.HandRanking;
import com.truholdem.model.Player;
import com.truholdem.model.PlayerAction;
import com.truholdem.model.Suit;
import com.truholdem.model.Value;

/**
 * Plays for the bots. Before the flop a bot judges its hand by a fixed ranking, after it by simulated
 * run-outs. What it does with the hand depends on the price, its position, its personality and what it has
 * seen of its opponents.
 */
@Service
public class AdvancedBotAIService {

    private static final Logger logger = LoggerFactory.getLogger(AdvancedBotAIService.class);

    private static final int MONTE_CARLO_ITERATIONS = 500;
    private static final int LATE_POSITION = 2;
    private static final int BUTTON = 3;

    private final HandEvaluator handEvaluator;
    private final Cache<UUID, OpponentModel> opponentModels = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterAccess(Duration.ofHours(1))
            .build();

    public AdvancedBotAIService(HandEvaluator handEvaluator) {
        this.handEvaluator = handEvaluator;
    }

    /**
     * @return a move that the rules allow. The amount of a bet or raise is the bot's new total on this street.
     */
    public BotDecision decide(Game game, Player bot) {
        BotPersonality personality = getBotPersonality(bot.getName());
        double handStrength = calculateHandStrength(
                bot.getHand(), game.getCommunityCards(), game.getPlayersStillInHand().size());
        double strength = Math.clamp(
                personality.judge(handStrength) + getBettorAdjustment(game.getLastAggressorId()), 0.0, 1.0);

        Turn turn = new Turn(game, bot, personality, strength,
                calculatePotOdds(game, bot), getPositionScore(game, bot));
        logger.debug("Bot {} ({}) holds a hand of strength {}, sees it as {}, pot odds {}, position {}",
                bot.getName(), personality, handStrength, strength, turn.potOdds(), turn.position());

        return game.getPhase() == GamePhase.PRE_FLOP ? decidePreFlop(turn) : decidePostFlop(turn);
    }

    // ---- Before the flop ----

    private BotDecision decidePreFlop(Turn turn) {
        double strength = turn.strength();

        // AA, KK, QQ
        if (strength > 0.85) {
            return turn.isFacingAllIn()
                    ? turn.call("Premium hand, calling all-in")
                    : turn.raiseTo(getRaiseTarget(turn), "Premium hand");
        }
        // TT, AK, AQs
        if (strength > 0.70) {
            if (turn.isFacingAllIn()) {
                return chance(0.7 + (strength - 0.70) * 2)
                        ? turn.call("Strong hand, calling all-in")
                        : turn.fold("Strong hand, folding to all-in");
            }
            return turn.position() >= LATE_POSITION && turn.personality().isAggressive()
                    ? turn.raiseTo(getRaiseTarget(turn), "Strong hand, late position")
                    : turn.call("Strong hand");
        }
        // 99-77, AJ, KQ
        if (strength > 0.50) {
            if (turn.isFacingAllIn()) {
                return strength > turn.potOdds() || strength > 0.55 && chance(0.25)
                        ? turn.call("Medium hand, calling all-in")
                        : turn.fold("Medium hand, folding to all-in");
            }
            double limit = Math.max(turn.personality().callThreshold, 0.15) * turn.bot().getChips();
            return turn.toCall() <= limit
                    ? turn.call("Medium hand, acceptable price")
                    : turn.fold("Medium hand, too expensive");
        }
        // 66-22, suited connectors
        if (strength > 0.35) {
            if (turn.isFacingAllIn()) {
                return strength > 0.40 && chance(0.15)
                        ? turn.call("Speculative hand, gambling call")
                        : turn.fold("Speculative hand, folding to all-in");
            }
            if (turn.position() >= LATE_POSITION && turn.toCall() <= turn.bot().getChips() * 0.10) {
                return turn.call("Speculative hand, implied odds");
            }
        }
        return turn.fold("Weak hand");
    }

    // ---- After the flop ----

    private BotDecision decidePostFlop(Turn turn) {
        double strength = turn.strength();

        if (turn.isFacingOverbet() && strength < 0.75) {
            return strength > 0.65 && chance(0.15)
                    ? turn.call("Hero call against an overbet")
                    : turn.fold("Folding to an overbet");
        }
        // Two pair or better, strong overpairs
        if (strength > 0.80) {
            return turn.isFacingAllIn()
                    ? turn.call("Strong made hand, calling all-in")
                    : betOrRaise(turn, "Strong made hand");
        }
        // Top pair with a good kicker, overpairs
        if (strength > 0.60) {
            if (turn.toCall() == 0) {
                return betOrRaise(turn, "Good hand");
            }
            if (strength > turn.potOdds()) {
                return turn.call("Good hand, good price");
            }
            return chance(getBluffChance(turn))
                    ? turn.raiseTo(getBluffTarget(turn), "Bluff raise")
                    : turn.fold("Good hand, bad price");
        }
        // Middle pair, draws
        if (strength > 0.40 && strength + getImpliedOdds(turn) > turn.potOdds()) {
            return turn.call("Medium hand or draw, good price");
        }
        if (turn.toCall() == 0) {
            return chance(getBluffChance(turn))
                    ? turn.raiseTo(getBluffTarget(turn), "Bluff bet")
                    : turn.call("Weak hand, free card");
        }
        return turn.isFacingAllIn() && strength > 0.30 && chance(0.08)
                ? turn.call("Weak hand, catching a bluff")
                : turn.fold("Weak hand");
    }

    private BotDecision betOrRaise(Turn turn, String reasoning) {
        return turn.raiseTo(turn.toCall() == 0 ? getBetTarget(turn) : getRaiseTarget(turn), reasoning);
    }

    private double getImpliedOdds(Turn turn) {
        if (turn.game().getPhase() == GamePhase.RIVER) {
            return 0; // no more cards and no more bets to win
        }
        return turn.game().getPlayers().stream().filter(Player::canAct).count() * 0.02;
    }

    // ---- Bluffs ----

    double getBluffChance(Turn turn) {
        Game game = turn.game();
        if (turn.bot().getChips() < game.getBigBlind() * 3) {
            return 0;
        }
        List<Player> opponents = game.getPlayersStillInHand().stream()
                .filter(player -> player != turn.bot())
                .toList();

        double chance = turn.personality().bluffFrequency + turn.position() * 0.05;
        if (opponents.size() == 1) {
            chance += 0.1;
        }
        if (game.getPhase() == GamePhase.RIVER) {
            chance += 0.05;
        }
        double foldFrequency = opponents.stream()
                .mapToDouble(opponent -> getModel(opponent.getId()).getFoldFrequency())
                .average()
                .orElse(OpponentModel.USUAL_FOLD_FREQUENCY);
        return chance * foldFrequency / OpponentModel.USUAL_FOLD_FREQUENCY;
    }

    private static boolean chance(double probability) {
        return ThreadLocalRandom.current().nextDouble() < probability;
    }

    // ---- Bet sizes ----

    private static int getBetTarget(Turn turn) {
        int pot = turn.game().getCurrentPot();
        double share = (0.3 + turn.strength() * 0.4) * turn.personality().aggressionFactor;
        return (int) Math.min(pot, pot * (share + randomBetween(0, 0.1)));
    }

    private static int getRaiseTarget(Turn turn) {
        double share = 0.5 + turn.strength() * 0.5 * turn.personality().aggressionFactor;
        return turn.getBetPlusPotShare(share + randomBetween(-0.05, 0.05));
    }

    private static int getBluffTarget(Turn turn) {
        return turn.getBetPlusPotShare(randomBetween(0.5, 0.75));
    }

    private static double randomBetween(double min, double max) {
        return ThreadLocalRandom.current().nextDouble(min, max);
    }

    // ---- Hand strength ----

    /**
     * @param playersInHand including the owner of the hand
     * @return roughly the chance to win against all of them, from 0 to 1
     */
    public double calculateHandStrength(List<Card> hand, List<Card> communityCards, int playersInHand) {
        if (hand == null || hand.size() < 2) {
            return 0;
        }
        if (communityCards == null || communityCards.isEmpty()) {
            return calculatePreFlopStrength(hand);
        }

        Set<Card> knownCards = new HashSet<>(hand);
        knownCards.addAll(communityCards);
        List<Card> unknownCards = getOtherCards(knownCards);
        int cardsToCome = 5 - communityCards.size();

        double won = 0;
        for (int i = 0; i < MONTE_CARLO_ITERATIONS; i++) {
            Collections.shuffle(unknownCards, ThreadLocalRandom.current());
            List<Card> opponentHand = unknownCards.subList(0, 2);
            List<Card> board = new ArrayList<>(communityCards);
            board.addAll(unknownCards.subList(2, 2 + cardsToCome));

            HandRanking own = handEvaluator.evaluate(hand, board);
            int comparison = own.compareTo(handEvaluator.evaluate(opponentHand, board));
            won += comparison > 0 ? 1 : comparison == 0 ? 0.5 : 0;
        }
        return Math.pow(won / MONTE_CARLO_ITERATIONS, Math.max(1, playersInHand - 1));
    }

    /** A fixed ranking of the starting hands, from about 0.34 for 32 to 0.97 for AA. */
    double calculatePreFlopStrength(List<Card> hand) {
        Card c1 = hand.get(0);
        Card c2 = hand.get(1);
        int high = Math.max(c1.getValue().ordinal(), c2.getValue().ordinal());
        int low = Math.min(c1.getValue().ordinal(), c2.getValue().ordinal());

        if (high == low) {
            if (high >= Value.TEN.ordinal()) {
                return 0.85 + (high - Value.TEN.ordinal()) * 0.03;
            }
            return high >= Value.SEVEN.ordinal()
                    ? 0.65 + (high - Value.SEVEN.ordinal()) * 0.05
                    : 0.50 + high * 0.02;
        }

        double strength;
        if (high >= Value.JACK.ordinal() && low >= Value.TEN.ordinal()) {
            strength = 0.70;
        } else if (high >= Value.KING.ordinal() && low >= Value.NINE.ordinal()) {
            strength = 0.55;
        } else if (high == Value.ACE.ordinal()) {
            strength = 0.50 + low * 0.01;
        } else {
            strength = 0.30 + (high + low) * 0.01;
        }
        if (c1.getSuit() == c2.getSuit()) {
            strength += 0.05;
        }
        int gap = high - low;
        if (gap == 1) {
            strength += 0.03;
        } else if (gap == 2) {
            strength += 0.02;
        }
        return Math.min(0.85, strength);
    }

    private static List<Card> getOtherCards(Set<Card> usedCards) {
        List<Card> cards = new ArrayList<>();
        for (Suit suit : Suit.values()) {
            for (Value value : Value.values()) {
                Card card = new Card(suit, value);
                if (!usedCards.contains(card)) {
                    cards.add(card);
                }
            }
        }
        return cards;
    }

    /** @return the share of the final pot that a call costs; 0 if checking is free */
    double calculatePotOdds(Game game, Player bot) {
        int toCall = game.getCurrentBet() - bot.getBetAmount();
        return toCall <= 0 ? 0 : (double) toCall / (game.getCurrentPot() + toCall);
    }

    /** @return 3 for the last to act after the flop, 2 for the one before, 1 for the middle, 0 for the early seats */
    int getPositionScore(Game game, Player bot) {
        List<Player> order = game.getPlayersLeftOfButton();
        int place = order.indexOf(bot);
        int playersBehind = order.size() - 1 - place;
        if (place < 0) {
            return 0;
        }
        if (playersBehind == 0) {
            return BUTTON;
        }
        if (playersBehind == 1 && order.size() > 3) {
            return LATE_POSITION;
        }
        return place >= order.size() / 2 ? 1 : 0;
    }

    // ---- Opponents ----

    /** Lets the bots learn from what somebody did. */
    public void recordOpponentAction(UUID playerId, PlayerAction action) {
        opponentModels.asMap().compute(playerId,
                (_, model) -> (model == null ? OpponentModel.UNKNOWN : model).after(action));
    }

    OpponentModel getModel(UUID playerId) {
        OpponentModel model = playerId == null ? null : opponentModels.getIfPresent(playerId);
        return model == null ? OpponentModel.UNKNOWN : model;
    }

    /** The bet of somebody who hardly ever bets means more than that of somebody who always does. */
    private double getBettorAdjustment(UUID bettorId) {
        double aggression = getModel(bettorId).getAggressionFactor();
        if (aggression > 2) {
            return 0.05;
        }
        return aggression < 0.5 ? -0.05 : 0;
    }

    /** What somebody has done so far in a game. */
    record OpponentModel(int actions, int betsAndRaises, int calls, int folds) {

        static final OpponentModel UNKNOWN = new OpponentModel(0, 0, 0, 0);
        static final double USUAL_FOLD_FREQUENCY = 0.3;
        static final double USUAL_AGGRESSION_FACTOR = 1;

        /** With less than this, everybody counts as average. */
        private static final int MIN_ACTIONS = 10;

        OpponentModel after(PlayerAction action) {
            return switch (action) {
                case BET, RAISE, ALL_IN -> new OpponentModel(actions + 1, betsAndRaises + 1, calls, folds);
                case CALL -> new OpponentModel(actions + 1, betsAndRaises, calls + 1, folds);
                case FOLD -> new OpponentModel(actions + 1, betsAndRaises, calls, folds + 1);
                case CHECK -> new OpponentModel(actions + 1, betsAndRaises, calls, folds);
            };
        }

        /** Bets and raises per call. */
        double getAggressionFactor() {
            return actions < MIN_ACTIONS
                    ? USUAL_AGGRESSION_FACTOR
                    : (double) betsAndRaises / Math.max(1, calls);
        }

        double getFoldFrequency() {
            return actions < MIN_ACTIONS ? USUAL_FOLD_FREQUENCY : (double) folds / actions;
        }
    }

    // ---- Personalities ----

    /** The same name always gets the same personality. */
    BotPersonality getBotPersonality(String botName) {
        return switch (Math.abs(botName.hashCode()) % 4) {
            case 0 -> BotPersonality.TIGHT_AGGRESSIVE;
            case 1 -> BotPersonality.LOOSE_AGGRESSIVE;
            case 2 -> BotPersonality.TIGHT_PASSIVE;
            default -> BotPersonality.LOOSE_PASSIVE;
        };
    }

    public enum BotPersonality {
        TIGHT_AGGRESSIVE(1.2, 0.08, 0.15, 1.3),
        LOOSE_AGGRESSIVE(0.9, 0.05, 0.25, 1.4),
        TIGHT_PASSIVE(1.3, 0.12, 0.05, 0.8),
        LOOSE_PASSIVE(0.8, 0.03, 0.10, 0.9);

        final double handRangeMultiplier;
        final double callThreshold;
        final double bluffFrequency;
        final double aggressionFactor;

        /**
         * @param handRangeMultiplier above 1 asks for better hands, below 1 for worse ones
         * @param callThreshold the share of the stack that a medium hand may cost before the flop
         * @param bluffFrequency the basic chance to bluff
         * @param aggressionFactor scales bets and raises
         */
        BotPersonality(double handRangeMultiplier, double callThreshold, double bluffFrequency,
                       double aggressionFactor) {
            this.handRangeMultiplier = handRangeMultiplier;
            this.callThreshold = callThreshold;
            this.bluffFrequency = bluffFrequency;
            this.aggressionFactor = aggressionFactor;
        }

        /** How good a hand looks to this personality. Everybody agrees on the best hands. */
        double judge(double handStrength) {
            return Math.pow(handStrength, handRangeMultiplier);
        }

        boolean isAggressive() {
            return aggressionFactor > 1;
        }
    }

    // ---- Moves ----

    /** What a decision is based on, and the moves that are legal in this situation. */
    record Turn(Game game, Player bot, BotPersonality personality, double strength, double potOdds, int position) {

        int toCall() {
            return Math.max(0, game.getCurrentBet() - bot.getBetAmount());
        }

        /** Or close to it: after a call for half of the stack there is no way back. */
        boolean isFacingAllIn() {
            return toCall() > 0 && toCall() >= bot.getChips() * 0.5;
        }

        /** A bet of more than twice the pot. The bet itself is in the pot already. */
        boolean isFacingOverbet() {
            return toCall() > 0 && toCall() > 2 * Math.max(0, game.getCurrentPot() - toCall());
        }

        /** The current bet plus this share of the pot after a call. */
        int getBetPlusPotShare(double share) {
            return game.getCurrentBet() + (int) ((game.getCurrentPot() + toCall()) * share);
        }

        /** Or checks if that is free. */
        BotDecision call(String reasoning) {
            return new BotDecision(toCall() == 0 ? PlayerAction.CHECK : PlayerAction.CALL, 0, reasoning);
        }

        /** Or checks if that is free. */
        BotDecision fold(String reasoning) {
            return new BotDecision(toCall() == 0 ? PlayerAction.CHECK : PlayerAction.FOLD, 0, reasoning);
        }

        /** As near to the target as the rules and the stack allow. Calls if no raise is possible. */
        BotDecision raiseTo(int target, String reasoning) {
            int currentBet = game.getCurrentBet();
            int stack = bot.getBetAmount() + bot.getChips();
            if (stack <= currentBet || !game.isRaiseAllowed(bot)) {
                return call(reasoning);
            }
            int minimum = currentBet + Math.max(game.getMinRaiseAmount(), game.getBigBlind());
            int total = Math.min(stack, Math.max(minimum, target));
            return new BotDecision(currentBet == 0 ? PlayerAction.BET : PlayerAction.RAISE, total, reasoning);
        }
    }

    public record BotDecision(PlayerAction action, int amount, String reasoning) {
    }
}
