package com.truholdem.model;

import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

@Embeddable
public class Card {

    @Enumerated(EnumType.STRING)
    private Suit suit;

    @Enumerated(EnumType.STRING)
    @Column(name = "card_value")
    private Value value;

    public Card() {
    }

    public Card(Suit suit, Value value) {
        this.suit = suit;
        this.value = value;
    }

    /**
     * @param notation the value and the suit, for example "As", "10h" or "TH"
     * @throws IllegalArgumentException if it is not a card
     */
    public static Card parse(String notation) {
        String card = notation.strip().replace("10", "T");
        if (card.length() != 2) {
            throw new IllegalArgumentException("Not a card: " + notation);
        }
        return new Card(Suit.ofSymbol(card.charAt(1)), Value.ofSymbol(card.charAt(0)));
    }

    /** The reverse of {@link #parse}. */
    public String toNotation() {
        return "" + value.getSymbol() + suit.getSymbol();
    }

    public Suit getSuit() {
        return suit;
    }

    public void setSuit(Suit suit) {
        this.suit = suit;
    }

    public Value getValue() {
        return value;
    }

    public void setValue(Value value) {
        this.value = value;
    }

    @Override
    public String toString() {
        return value + " of " + suit;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof Card card && suit == card.suit && value == card.value;
    }

    @Override
    public int hashCode() {
        return Objects.hash(suit, value);
    }
}
