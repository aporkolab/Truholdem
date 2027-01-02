package com.truholdem.model;

public enum Value {
    TWO(2), THREE(3), FOUR(4), FIVE(5), SIX(6), SEVEN(7), EIGHT(8), NINE(9), TEN(10), JACK(11), QUEEN(12), KING(13),
    ACE(14);

    private static final String SYMBOLS = "23456789TJQKA";

    private final int strength;

    Value(int strength) {
        this.strength = strength;
    }

    public int getStrength() {
        return strength;
    }

    /** One character: 2-9, T, J, Q, K or A. */
    public char getSymbol() {
        return SYMBOLS.charAt(ordinal());
    }

    /** @throws IllegalArgumentException if no value has this symbol */
    public static Value ofSymbol(char symbol) {
        int index = SYMBOLS.indexOf(Character.toUpperCase(symbol));
        if (index < 0) {
            throw new IllegalArgumentException("Unknown card value: " + symbol);
        }
        return values()[index];
    }
}
