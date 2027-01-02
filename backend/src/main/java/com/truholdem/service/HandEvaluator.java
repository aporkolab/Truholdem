package com.truholdem.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.truholdem.model.Card;
import com.truholdem.model.HandRanking;
import com.truholdem.model.HandType;
import com.truholdem.model.Suit;
import com.truholdem.model.Value;

/**
 * Finds the best five of seven cards. The simulations of the bots and the hand analysis call this thousands of
 * times per request, so it counts the cards instead of trying out all combinations.
 */
@Component
public class HandEvaluator {

    private static final Value[] VALUES = Value.values();
    private static final int CARDS = 7;
    private static final int HAND_SIZE = 5;
    private static final int FIVE_IN_A_ROW = 0b11111;
    private static final int WHEEL = 1 << Value.ACE.ordinal()
            | 1 << Value.FIVE.ordinal()
            | 1 << Value.FOUR.ordinal()
            | 1 << Value.THREE.ordinal()
            | 1 << Value.TWO.ordinal();

    /** @throws IllegalArgumentException unless there are seven cards */
    public HandRanking evaluate(List<Card> holeCards, List<Card> communityCards) {
        int cards = holeCards.size() + communityCards.size();
        if (cards != CARDS) {
            throw new IllegalArgumentException("A hand needs " + CARDS + " cards, not " + cards);
        }

        int[] counts = new int[VALUES.length];
        int[] valuesOfSuit = new int[Suit.values().length];
        count(holeCards, counts, valuesOfSuit);
        count(communityCards, counts, valuesOfSuit);

        int flush = findFlush(valuesOfSuit);
        Value straightFlush = findStraight(flush);
        if (straightFlush == Value.ACE) {
            return new HandRanking(HandType.ROYAL_FLUSH, List.of(Value.ACE), List.of());
        }
        if (straightFlush != null) {
            return new HandRanking(HandType.STRAIGHT_FLUSH, List.of(straightFlush), List.of());
        }

        List<Value> quads = new ArrayList<>(1);
        List<Value> trips = new ArrayList<>(2);
        List<Value> pairs = new ArrayList<>(3);
        int allValues = 0;
        for (int value = VALUES.length - 1; value >= 0; value--) {
            if (counts[value] > 0) {
                allValues |= 1 << value;
            }
            switch (counts[value]) {
                case 4 -> quads.add(VALUES[value]);
                case 3 -> trips.add(VALUES[value]);
                case 2 -> pairs.add(VALUES[value]);
                default -> { }
            }
        }

        if (!quads.isEmpty()) {
            return withKickers(HandType.FOUR_OF_A_KIND, quads, allValues);
        }
        if (trips.size() > 1 || !trips.isEmpty() && !pairs.isEmpty()) {
            Value best = trips.getFirst();
            Value pair = trips.size() > 1 && (pairs.isEmpty() || trips.get(1).compareTo(pairs.getFirst()) > 0)
                    ? trips.get(1)
                    : pairs.getFirst();
            return new HandRanking(HandType.FULL_HOUSE, List.of(best, pair), List.of());
        }
        if (flush != 0) {
            return new HandRanking(HandType.FLUSH, List.of(), highest(flush, HAND_SIZE));
        }
        Value straight = findStraight(allValues);
        if (straight != null) {
            return new HandRanking(HandType.STRAIGHT, List.of(straight), List.of());
        }
        if (!trips.isEmpty()) {
            return withKickers(HandType.THREE_OF_A_KIND, trips, allValues);
        }
        if (pairs.size() > 1) {
            return withKickers(HandType.TWO_PAIR, pairs.subList(0, 2), allValues);
        }
        if (!pairs.isEmpty()) {
            return withKickers(HandType.ONE_PAIR, pairs, allValues);
        }
        return new HandRanking(HandType.HIGH_CARD, List.of(), highest(allValues, HAND_SIZE));
    }

    private static void count(List<Card> cards, int[] counts, int[] valuesOfSuit) {
        for (Card card : cards) {
            counts[card.getValue().ordinal()]++;
            valuesOfSuit[card.getSuit().ordinal()] |= 1 << card.getValue().ordinal();
        }
    }

    /** @return the values of the suit that has at least five cards, as a bit set; 0 if there is none */
    private static int findFlush(int[] valuesOfSuit) {
        for (int values : valuesOfSuit) {
            if (Integer.bitCount(values) >= HAND_SIZE) {
                return values;
            }
        }
        return 0;
    }

    /** @return the highest card of the best straight, or null */
    private static Value findStraight(int values) {
        for (int high = Value.ACE.ordinal(); high >= Value.SIX.ordinal(); high--) {
            int straight = FIVE_IN_A_ROW << high - HAND_SIZE + 1;
            if ((values & straight) == straight) {
                return VALUES[high];
            }
        }
        return (values & WHEEL) == WHEEL ? Value.FIVE : null;
    }

    private static HandRanking withKickers(HandType type, List<Value> ranks, int allValues) {
        int others = allValues;
        for (Value rank : ranks) {
            others &= ~(1 << rank.ordinal());
        }
        int kickers = switch (type) {
            case FOUR_OF_A_KIND, TWO_PAIR -> 1;
            case THREE_OF_A_KIND -> 2;
            default -> 3;
        };
        return new HandRanking(type, ranks, highest(others, kickers));
    }

    private static List<Value> highest(int values, int count) {
        List<Value> highest = new ArrayList<>(count);
        for (int value = VALUES.length - 1; value >= 0 && highest.size() < count; value--) {
            if ((values & 1 << value) != 0) {
                highest.add(VALUES[value]);
            }
        }
        return highest;
    }
}
