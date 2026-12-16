package com.mapoker.domain.hand;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapoker.domain.card.Card;
import com.mapoker.domain.card.Rank;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CurrentHandTest {

    private static List<Card> cards(String... codes) {
        return Arrays.stream(codes).map(Card::parse).toList();
    }

    private static CurrentHand made(String[] hole, String... community) {
        Optional<CurrentHand> r = CurrentHand.evaluate(cards(hole), cards(community));
        assertThat(r).isPresent();
        return r.get();
    }

    private static void assertRank(String[] hole, String[] community, HandRank expected) {
        CurrentHand h = made(hole, community);
        assertThat(h.rank()).isEqualTo(expected);
        assertThat(h.kind()).isNull();
        assertThat(h.ranks()).isNull();
        assertThat(h.kickers()).isNotEmpty();
    }

    @Test
    void allNineMadeHandsAreEvaluated() {
        assertRank(new String[] {"AS", "9D"}, new String[] {"2C", "5H", "KD"}, HandRank.HIGH_CARD);
        assertRank(new String[] {"AS", "AD"}, new String[] {"2C", "5H", "KD"}, HandRank.ONE_PAIR);
        assertRank(new String[] {"AS", "AD"}, new String[] {"2C", "2H", "KD"}, HandRank.TWO_PAIR);
        assertRank(new String[] {"AS", "AD"}, new String[] {"AC", "5H", "KD"}, HandRank.THREE_OF_A_KIND);
        assertRank(new String[] {"4S", "5D"}, new String[] {"6C", "7H", "8D"}, HandRank.STRAIGHT);
        assertRank(new String[] {"AS", "9S"}, new String[] {"2S", "5S", "KS"}, HandRank.FLUSH);
        assertRank(new String[] {"AS", "AD"}, new String[] {"AC", "KH", "KD"}, HandRank.FULL_HOUSE);
        assertRank(new String[] {"AS", "AD"}, new String[] {"AC", "AH", "KD"}, HandRank.FOUR_OF_A_KIND);
        assertRank(new String[] {"4S", "5S"}, new String[] {"6S", "7S", "8S"}, HandRank.STRAIGHT_FLUSH);
    }

    @Test
    void royalFlushIsStraightFlush() {
        CurrentHand h = made(new String[] {"AS", "KS"}, "QS", "JS", "TS");
        assertThat(h.rank()).isEqualTo(HandRank.STRAIGHT_FLUSH);
        assertThat(h.kickers()).containsExactly(Rank.ACE);
    }

    @Test
    void turnAndRiverUseAllAvailableCards() {
        assertThat(made(new String[] {"AS", "AD"}, "2C", "7H", "KD", "AC").rank())
                .isEqualTo(HandRank.THREE_OF_A_KIND);
        assertThat(made(new String[] {"AS", "AD"}, "2C", "7H", "KD", "9C", "AH").rank())
                .isEqualTo(HandRank.THREE_OF_A_KIND);
    }

    @Test
    void preflopPocketPair() {
        CurrentHand h = made(new String[] {"AS", "AD"});
        assertThat(h.kind()).isEqualTo(PreflopKind.POCKET_PAIR);
        assertThat(h.ranks()).containsExactly(Rank.ACE, Rank.ACE);
        assertThat(h.rank()).isNull();
        assertThat(h.kickers()).isNull();
    }

    @Test
    void preflopSuitedAndOffsuitOrderHighFirst() {
        CurrentHand suited = made(new String[] {"KS", "AS"});
        assertThat(suited.kind()).isEqualTo(PreflopKind.SUITED);
        assertThat(suited.ranks()).containsExactly(Rank.ACE, Rank.KING);

        CurrentHand off = made(new String[] {"2H", "TD"});
        assertThat(off.kind()).isEqualTo(PreflopKind.OFFSUIT);
        assertThat(off.ranks()).containsExactly(Rank.TEN, Rank.TWO);
    }

    @Test
    void noValueWhenHoleIsIncompleteOrCommunityTooLarge() {
        assertThat(CurrentHand.evaluate(cards("AS"), cards())).isEmpty();
        assertThat(CurrentHand.evaluate(List.of(), cards())).isEmpty();
        assertThat(CurrentHand.evaluate(cards("AS", "AD"), cards("2C", "3C", "4C", "5C", "6C", "7C"))).isEmpty();
    }

    @Test
    void ignoresNullCommunityPlaceholders() {
        List<Card> community = Arrays.asList(Card.parse("2C"), Card.parse("7H"), Card.parse("KD"), null, null);
        Optional<CurrentHand> r = CurrentHand.evaluate(cards("AS", "AD"), community);
        assertThat(r).isPresent();
        assertThat(r.get().rank()).isEqualTo(HandRank.ONE_PAIR);
    }
}
