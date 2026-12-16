package com.mapoker.interfaces.ws.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.hand.CurrentHand;

import java.util.List;

/**
 * 本人宛のホールカード通知です。
 *
 * @param tableId テーブル ID
 * @param seatIndex 本人の席番号
 * @param hole 本人のホールカード
 * @param currentHand 本人の現在の手（対象外の状態では null）
 */
public record HoleCardsPayload(
        String tableId,
        int seatIndex,
        List<Card> hole,
        @JsonProperty("current_hand") CurrentHand currentHand) {}
