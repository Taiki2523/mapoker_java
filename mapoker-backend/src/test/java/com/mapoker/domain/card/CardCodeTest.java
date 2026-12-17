package com.mapoker.domain.card;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * カード文字列（{@link Card}・{@link Rank}・{@link Suit}）の変換と不正入力のテスト。
 */
class CardCodeTest {

    @ParameterizedTest
    @CsvSource({
            "AS, ACE, SPADES",
            "th, TEN, HEARTS",
            "10D, TEN, DIAMONDS",
            "2c, TWO, CLUBS",
            "kH, KING, HEARTS"
    })
    void parseAcceptsUpperLowerAndTenAliases(String code, Rank rank, Suit suit) {
        Card card = Card.parse(code);

        assertThat(card.rank()).isEqualTo(rank);
        assertThat(card.suit()).isEqualTo(suit);
    }

    @Test
    void toCodeUsesSingleCharacterTen() {
        assertThat(Card.parse("10S").toCode()).isEqualTo("TS");
        assertThat(Card.parse(Card.parse("qd").toCode())).isEqualTo(Card.parse("QD"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "A", "10SH"})
    void parseRejectsWrongLength(String code) {
        assertThatThrownBy(() -> Card.parse(code))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid card");
    }

    @Test
    void parseRejectsUnknownRank() {
        assertThatThrownBy(() -> Card.parse("1S"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown rank");
    }

    @Test
    void parseRejectsUnknownSuit() {
        assertThatThrownBy(() -> Card.parse("AX"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown suit");
    }

    @Test
    void rankFromValueCoversWholeRange() {
        for (Rank r : Rank.values()) {
            assertThat(Rank.fromValue(r.getValue())).isEqualTo(r);
        }
        assertThat(Rank.fromValue(14)).isEqualTo(Rank.ACE);
        assertThat(Rank.fromValue(2)).isEqualTo(Rank.TWO);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 15})
    void rankFromValueRejectsOutOfRange(int value) {
        assertThatThrownBy(() -> Rank.fromValue(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown rank value");
    }

    @Test
    void rankFromCodeAcceptsTenAliasesCaseInsensitively() {
        assertThat(Rank.fromCode("10")).isEqualTo(Rank.TEN);
        assertThat(Rank.fromCode("t")).isEqualTo(Rank.TEN);
        assertThat(Rank.fromCode("T")).isEqualTo(Rank.TEN);
        assertThat(Rank.fromCode("a")).isEqualTo(Rank.ACE);
    }
}
