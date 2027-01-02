package com.truholdem.model;

public enum Suit {
    HEARTS, DIAMONDS, CLUBS, SPADES;

    /** One character: h, d, c or s. */
    public char getSymbol() {
        return Character.toLowerCase(name().charAt(0));
    }

    /** @throws IllegalArgumentException if no suit has this symbol */
    public static Suit ofSymbol(char symbol) {
        for (Suit suit : values()) {
            if (suit.getSymbol() == Character.toLowerCase(symbol)) {
                return suit;
            }
        }
        throw new IllegalArgumentException("Unknown suit: " + symbol);
    }
}
