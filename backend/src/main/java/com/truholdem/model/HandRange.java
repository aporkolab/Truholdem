package com.truholdem.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The starting hands that somebody plays, for example from a certain position. */
public final class HandRange {

    private static final double ALL_COMBOS = 1326;

    private final String description;
    private final Set<HandCombo> hands;

    private HandRange(String description, Set<HandCombo> hands) {
        this.description = description;
        this.hands = Collections.unmodifiableSet(hands);
    }

    public static HandRange premiumRange() {
        return new HandRange("Premium", parse("QQ+, AKs"));
    }

    public static HandRange earlyPositionOpen() {
        return new HandRange("Early Position Open", parse("TT+, ATs+, KQs, AQo+"));
    }

    public static HandRange middlePositionOpen() {
        return new HandRange("Middle Position Open", parse("88+, ATs+, KJs+, QJs, JTs, T9s, AJo+, KQo"));
    }

    public static HandRange buttonOpen() {
        return new HandRange("Button Open", parse(
                "22+, A2s+, K2s+, Q8s+, JTs, T9s, 98s, 87s, 76s, 65s, 54s, A2o+, K7o+, Q8o+"));
    }

    public static HandRange bigBlindDefend() {
        return new HandRange("Big Blind Defend", parse(
                "22+, A2s+, K8s+, Q8s+, J8s+, T9s, 98s, 87s, 76s, 65s, 54s, A4o+, K8o+, Q8o+, J8o+"));
    }

    public static HandRange threeBetRange() {
        return new HandRange("3-Bet", parse("JJ+, AQs+, A5s, A4s, 76s, 65s, AQo+"));
    }

    public static HandRange forPositionType(PositionType positionType) {
        return switch (positionType) {
            case EARLY -> earlyPositionOpen();
            case MIDDLE, SMALL_BLIND -> middlePositionOpen();
            case CUTOFF, LATE, DEALER -> buttonOpen();
            case BIG_BLIND -> bigBlindDefend();
        };
    }

    /**
     * @param notation hands separated by commas: "QQ" is a pair, "AKs" suited, "AKo" offsuit and "AK" both.
     *                 A plus adds the better hands of the same kind: "TT+" or "ATs+".
     * @throws IllegalArgumentException if it holds no hand or something that is not a hand
     */
    public static HandRange fromNotation(String notation) {
        return new HandRange("Custom: " + notation, parse(notation));
    }

    private static Set<HandCombo> parse(String notation) {
        Set<HandCombo> hands = new LinkedHashSet<>();
        for (String part : notation.split(",")) {
            if (!part.isBlank()) {
                hands.addAll(parseHand(part.strip()));
            }
        }
        if (hands.isEmpty()) {
            throw new IllegalArgumentException("The range holds no hands");
        }
        return hands;
    }

    private static List<HandCombo> parseHand(String notation) {
        boolean andBetter = notation.endsWith("+");
        String hand = andBetter ? notation.substring(0, notation.length() - 1) : notation;
        String suits = hand.length() == 3 ? hand.substring(2).toLowerCase() : "";
        if (hand.length() < 2 || hand.length() > 3 || hand.length() == 3 && !suits.equals("s") && !suits.equals("o")) {
            throw new IllegalArgumentException("Not a starting hand: " + notation);
        }

        Value first = Value.ofSymbol(hand.charAt(0));
        Value second = Value.ofSymbol(hand.charAt(1));
        int high = Math.max(first.ordinal(), second.ordinal());
        int low = Math.min(first.ordinal(), second.ordinal());
        boolean pair = high == low;
        if (pair && !suits.isEmpty()) {
            throw new IllegalArgumentException("A pair is neither suited nor offsuit: " + notation);
        }

        List<HandCombo> hands = new ArrayList<>();
        int best = !andBetter ? low : pair ? Value.ACE.ordinal() : high - 1;
        for (int i = best; i >= low; i--) {
            Value other = Value.values()[i];
            Value highCard = pair ? other : Value.values()[high];
            if (!pair && !suits.equals("o")) {
                hands.add(new HandCombo(highCard, other, true));
            }
            if (pair || !suits.equals("s")) {
                hands.add(new HandCombo(highCard, other, false));
            }
        }
        return hands;
    }

    /** @return every hand of the range as two cards, without those that hold one of the dead cards */
    public List<List<Card>> generateHands(Collection<Card> deadCards) {
        return hands.stream()
                .flatMap(hand -> hand.toCards().stream())
                .filter(cards -> Collections.disjoint(cards, deadCards))
                .toList();
    }

    public boolean containsHand(Card card1, Card card2) {
        boolean firstIsHigher = card1.getValue().compareTo(card2.getValue()) >= 0;
        return hands.contains(new HandCombo(
                (firstIsHigher ? card1 : card2).getValue(),
                (firstIsHigher ? card2 : card1).getValue(),
                card1.getSuit() == card2.getSuit()));
    }

    /** The share of all starting hands in percent. */
    public double getRangePercentage() {
        return getComboCount() / ALL_COMBOS * 100;
    }

    public int getComboCount() {
        return hands.stream().mapToInt(HandCombo::getComboCount).sum();
    }

    /** The hands as in "AA", "AKs" and "AKo". */
    public List<String> getNotations() {
        return hands.stream().map(HandCombo::toString).toList();
    }

    public String getDescription() {
        return description;
    }

    @Override
    public String toString() {
        return description + " " + getNotations();
    }

    /** Two card values without their suits; a pair counts as offsuit. */
    private record HandCombo(Value high, Value low, boolean suited) {

        boolean isPair() {
            return high == low;
        }

        int getComboCount() {
            return isPair() ? 6 : suited ? 4 : 12;
        }

        List<List<Card>> toCards() {
            List<List<Card>> cards = new ArrayList<>();
            for (Suit highSuit : Suit.values()) {
                for (Suit lowSuit : Suit.values()) {
                    boolean sameSuit = highSuit == lowSuit;
                    if (isPair() ? highSuit.compareTo(lowSuit) < 0 : sameSuit == suited) {
                        cards.add(List.of(new Card(highSuit, high), new Card(lowSuit, low)));
                    }
                }
            }
            return cards;
        }

        @Override
        public String toString() {
            return "" + high.getSymbol() + low.getSymbol() + (isPair() ? "" : suited ? "s" : "o");
        }
    }
}
