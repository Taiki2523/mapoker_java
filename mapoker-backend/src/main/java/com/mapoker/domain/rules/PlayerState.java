package com.mapoker.domain.rules;

/**
 * 行動検証に必要なプレイヤー状態を表すレコードです。
 *
 * @param stack 現在スタック
 * @param contributed 現ストリートでの拠出額
 * @param hasFolded フォールド済みかどうか
 * @param isAllIn オールイン状態かどうか
 * @param hasActed 現ストリートで最後の再オープン以降に行動済みかどうか
 */
public record PlayerState(int stack, int contributed, boolean hasFolded, boolean isAllIn, boolean hasActed) {
    public PlayerState(int stack, int contributed, boolean hasFolded, boolean isAllIn) {
        this(stack, contributed, hasFolded, isAllIn, false);
    }
}
