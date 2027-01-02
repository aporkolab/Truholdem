package com.truholdem.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Cards and hand ranges")
class HandRangeTest {

    @ParameterizedTest
    @CsvSource({"As, SPADES, ACE", "th, HEARTS, TEN", "10D, DIAMONDS, TEN", " 2c , CLUBS, TWO"})
    void parsesCards(String notation, Suit suit, Value value) {
        assertThat(Card.parse(notation)).isEqualTo(new Card(suit, value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "A", "1s", "Ax", "Asd", "INVALID"})
    void rejectsWhatIsNotACard(String notation) {
        assertThatIllegalArgumentException().isThrownBy(() -> Card.parse(notation));
    }

    @ParameterizedTest
    @EnumSource(Value.class)
    void everyCardSurvivesItsNotation(Value value) {
        for (Suit suit : Suit.values()) {
            Card card = new Card(suit, value);
            assertThat(Card.parse(card.toNotation())).isEqualTo(card);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "QQ          | 6",
            "AKs         | 4",
            "AKo         | 12",
            "AK          | 16",
            "KA          | 16",
            "TT+         | 30",
            "ATs+        | 16",
            "A2+         | 192",
            "22+         | 78",
            "AKs, AK     | 16",
            "AJs+, AJo+, AK, KQ | 64"})
    @DisplayName("counts every hand once, even if the notation mentions it twice")
    void countsCombos(String notation, int combos) {
        HandRange range = HandRange.fromNotation(notation);

        assertThat(range.getComboCount()).isEqualTo(combos);
        assertThat(range.generateHands(List.of())).hasSize(combos).doesNotHaveDuplicates();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " , ", "XX", "A", "AKx", "AAs", "AKso", "22-55", "AK++"})
    void rejectsWhatIsNotARange(String notation) {
        assertThatIllegalArgumentException().isThrownBy(() -> HandRange.fromNotation(notation));
    }

    @ParameterizedTest
    @EnumSource(PositionType.class)
    void everyPositionHasARange(PositionType position) {
        HandRange range = HandRange.forPositionType(position);

        assertThat(range.generateHands(List.of())).hasSize(range.getComboCount()).doesNotHaveDuplicates();
    }

    @Test
    void writesTheHandsInTheUsualNotation() {
        assertThat(HandRange.fromNotation("QQ+,ATs,54o").getNotations())
                .containsExactly("AA", "KK", "QQ", "ATs", "54o");
    }

    @Test
    void knowsItsShareOfAllHands() {
        assertThat(HandRange.fromNotation("AA").getRangePercentage()).isCloseTo(100.0 / 221, within(1e-9));
    }
}
