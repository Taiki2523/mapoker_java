package com.mapoker.domain.hand;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mapoker.domain.PokerConstants;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.card.Rank;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 進行中の本人の現在の手です。
 *
 * <p>コミュニティカードが 3 枚以上のときは {@code rank} と {@code kickers}（{@code best_hand} と同形）、
 * それ未満のときは {@code kind} と {@code ranks}（高い方が先）を持ちます。使わない側は {@code null} で、
 * JSON には出力されません。
 *
 * @param rank 役（プリフロップでは null）
 * @param kickers キッカー（プリフロップでは null）
 * @param kind プリフロップの分類（フロップ以降では null）
 * @param ranks プリフロップの 2 枚のランク（フロップ以降では null）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CurrentHand(HandRank rank, List<Rank> kickers, PreflopKind kind, List<Rank> ranks) {

    /**
     * ホールカードとコミュニティカードから現在の手を評価します。
     *
     * @param hole ホールカード（2 枚必要）
     * @param community コミュニティカード（null 要素は無視する）
     * @return 現在の手。ホールが 2 枚に満たない、またはコミュニティが 5 枚を超える場合は空
     */
    public static Optional<CurrentHand> evaluate(List<Card> hole, List<Card> community) {
        List<Card> h = hole == null ? List.of() : hole.stream().filter(Objects::nonNull).toList();
        List<Card> c = community == null ? List.of() : community.stream().filter(Objects::nonNull).toList();
        if (h.size() != PokerConstants.HOLE_CARDS || c.size() > PokerConstants.COMMUNITY_CARDS) {
            return Optional.empty();
        }
        if (c.size() < PokerConstants.FLOP_CARDS) {
            return Optional.of(preflop(h));
        }
        List<Card> all = new ArrayList<>(h);
        all.addAll(c);
        HandValue v = HandEvaluator.evalBest(all.toArray(new Card[0]));
        return Optional.of(new CurrentHand(v.rank(), v.kickers(), null, null));
    }

    private static CurrentHand preflop(List<Card> hole) {
        List<Rank> ranks = hole.stream()
                .map(Card::rank)
                .sorted(Comparator.comparingInt(Rank::getValue).reversed())
                .toList();
        PreflopKind kind;
        if (hole.get(0).rank() == hole.get(1).rank()) {
            kind = PreflopKind.POCKET_PAIR;
        } else if (hole.get(0).suit() == hole.get(1).suit()) {
            kind = PreflopKind.SUITED;
        } else {
            kind = PreflopKind.OFFSUIT;
        }
        return new CurrentHand(null, null, kind, ranks);
    }
}
