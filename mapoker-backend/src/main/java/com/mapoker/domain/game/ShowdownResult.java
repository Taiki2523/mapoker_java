package com.mapoker.domain.game;

import com.mapoker.domain.hand.HandValue;
import java.util.List;

/**
 * ショーダウン結果を表すレコードです。
 *
 * @param winnerIndexes 勝者の席番号一覧
 * @param bestHand 勝利ハンドの内容
 * @param payouts 各勝者への配当一覧
 *
 * <p>一覧は変更できないコピーとして保持する。保存済みの状態と共有しても書き換えられない。
 */
public record ShowdownResult(List<Integer> winnerIndexes, HandValue bestHand, List<Integer> payouts) {

    public ShowdownResult {
        winnerIndexes = winnerIndexes == null ? null : List.copyOf(winnerIndexes);
        payouts = payouts == null ? null : List.copyOf(payouts);
    }
}
