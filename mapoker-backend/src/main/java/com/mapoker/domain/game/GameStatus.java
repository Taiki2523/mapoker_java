package com.mapoker.domain.game;

/**
 * ゲーム進行状態を表す列挙型です。
 */
public enum GameStatus {
    /** ハンド進行中です。 */
    IN_PROGRESS("in_progress"),
    /** ショーダウン処理中です。 */
    SHOWDOWN("showdown"),
    /** ハンドが終了しています。 */
    FINISHED("finished");

    private final String label;

    GameStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
