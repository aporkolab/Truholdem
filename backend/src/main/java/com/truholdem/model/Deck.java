package com.truholdem.model;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A shuffled deck of 52 cards.
 */
public class Deck {

    // A predictable generator would let a player compute the other hands from the visible cards
    private static final SecureRandom RANDOM = new SecureRandom();

    private final List<Card> cards = new ArrayList<>(52);

    public Deck() {
        for (Suit suit : Suit.values()) {
            for (Value value : Value.values()) {
                cards.add(new Card(suit, value));
            }
        }
        shuffle();
    }

    public void shuffle() {
        Collections.shuffle(cards, RANDOM);
    }

    public Card drawCard() {
        if (cards.isEmpty()) {
            throw new IllegalStateException("The deck is empty");
        }
        return cards.removeFirst();
    }

    public List<Card> getCards() {
        return cards;
    }
}
