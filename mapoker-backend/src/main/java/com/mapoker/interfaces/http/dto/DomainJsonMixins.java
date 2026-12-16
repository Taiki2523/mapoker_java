package com.mapoker.interfaces.http.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.card.Rank;
import com.mapoker.domain.card.Suit;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.hand.CurrentHand;
import com.mapoker.domain.hand.HandRank;
import com.mapoker.domain.hand.PreflopKind;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.rules.Street;
import org.springframework.boot.jackson.JacksonMixin;

/** Domain values retain their existing JSON representation at the serialization boundary. */
final class DomainJsonMixins {
    private DomainJsonMixins() {}

    @JacksonMixin(Card.class)
    abstract static class CardMixin {
        @JsonValue
        abstract String toCode();

        @JsonCreator
        static Card parse(String value) {
            return Card.parse(value);
        }
    }

    @JacksonMixin(Rank.class)
    abstract static class RankMixin {
        @JsonValue
        abstract String getCode();

        @JsonCreator
        static Rank fromCode(String value) {
            return Rank.fromCode(value);
        }
    }

    @JacksonMixin(Suit.class)
    abstract static class SuitMixin {
        @JsonValue
        abstract String getCode();

        @JsonCreator
        static Suit fromCode(String value) {
            return Suit.fromCode(value);
        }
    }

    @JacksonMixin(GameStatus.class)
    abstract static class GameStatusMixin {
        @JsonValue
        abstract String getLabel();
    }

    @JacksonMixin(OddChipRule.class)
    abstract static class OddChipRuleMixin {
        @JsonValue
        abstract String getLabel();

        @JsonCreator
        static OddChipRule fromLabel(String value) {
            return OddChipRule.fromLabel(value);
        }
    }

    @JacksonMixin(CurrentHand.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    abstract static class CurrentHandMixin {}

    @JacksonMixin(HandRank.class)
    abstract static class HandRankMixin {
        @JsonValue
        abstract String getLabel();

        @JsonCreator
        static HandRank fromLabel(String value) {
            return HandRank.fromLabel(value);
        }
    }

    @JacksonMixin(PreflopKind.class)
    abstract static class PreflopKindMixin {
        @JsonValue
        abstract String getLabel();
    }

    @JacksonMixin(ActionType.class)
    abstract static class ActionTypeMixin {
        @JsonValue
        abstract String getLabel();

        @JsonCreator
        static ActionType fromLabel(String value) {
            return ActionType.fromLabel(value);
        }
    }

    @JacksonMixin(Street.class)
    abstract static class StreetMixin {
        @JsonValue
        abstract String getLabel();
    }
}
