package com.mapoker.interfaces.http.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * テーブル参加・退出時の名義指定リクエストです。
 *
 * @param name 参加者名
 * @param buyIn バイイン額
 * @param seatIndex 退出対象の席番号（未認証時の席特定に使用）
 */
public record TableMembershipRequest(
        @Size(max = 50) String name,
        @JsonProperty("buy_in") @Min(0) Integer buyIn,
        @JsonProperty("seat_index") @Min(0) Integer seatIndex
) {
    /** 席番号を指定しない参加・退出リクエスト。 */
    public TableMembershipRequest(String name, Integer buyIn) {
        this(name, buyIn, null);
    }
}
