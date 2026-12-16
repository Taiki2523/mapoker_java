package com.mapoker.domain.hand;

/**
 * プリフロップ（ホールカード 2 枚）の手札分類です。
 */
public enum PreflopKind {
    /** 同じランクの 2 枚です。 */
    POCKET_PAIR("pocket_pair"),
    /** 同じスートの 2 枚です。 */
    SUITED("suited"),
    /** 異なるスート・異なるランクの 2 枚です。 */
    OFFSUIT("offsuit");

    private final String label;

    PreflopKind(String label) {
        this.label = label;
    }

    /**
     * 分類のラベルを返します。
     *
     * @return {@code pocket_pair} / {@code suited} / {@code offsuit}
     */
    public String getLabel() {
        return label;
    }
}
