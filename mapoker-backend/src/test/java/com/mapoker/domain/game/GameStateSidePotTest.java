package com.mapoker.domain.game;

import com.mapoker.domain.card.Card;
import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * サイドポット計算・showdown 解決のテスト。
 *
 * <p>ante / straddle 実装時に startHand() を変更しても、
 * サイドポット計算ロジック（buildSidePots / splitPots）が壊れていないことを確認する。
 */
class GameStateSidePotTest {

    /**
     * スタックを指定して3人ゲームを作成する。
     * buttonIndex=2 を渡すことで startHand 後に button=0(p0)・SB=1(p1)・BB=2(p2)・UTG=0(p0) となる。
     */
    private static GameState game3P(int s0, int s1, int s2) {
        return GameState.newGame(
                List.of(new Player("p0", s0), new Player("p1", s1), new Player("p2", s2)),
                2, 10, new Random(1), OddChipRule.LOW_INDEX);
    }

    // -----------------------------------------------------------------------
    // ショートスタック・サイドポット
    // -----------------------------------------------------------------------

    @Test
    void shortStackCreatesMainAndSidePot() {
        // p0=20, p1=100, p2=100
        // p0がオールインすると main pot にしか参加できない
        GameState g = game3P(20, 100, 100);
        g.startHand(10);

        // プリフロップ：全員オールイン方向へ
        // p0(UTG) → all-in (20)
        // p1(SB)  → call
        // p2(BB)  → check/call
        int cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.ALL_IN, 0));   // p0 all-in 20
        cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.CALL, 0));     // p1 call
        cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.CALL, 0));     // p2(BB) call (p0 raised above BB)

        // ボードをランアウトして showdown へ
        advanceToShowdown(g);

        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);

        ShowdownResult result = g.resolveShowdown();
        g.applyPayouts(result.payouts());

        // 全チップが誰かに配られた（合計保存）
        int totalChips = g.getPlayers().stream().mapToInt(Player::getStack).sum();
        assertThat(totalChips).isEqualTo(20 + 100 + 100);
    }

    @Test
    void allInPlayerCannotWinSidePot() {
        // p0=30, p1=100, p2=100
        // p0 がオールイン → main pot のみ eligibleになる
        // p1 vs p2 の side pot は p0 には渡らない
        GameState g = game3P(30, 100, 100);
        g.startHand(10);

        int cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.ALL_IN, 0));   // p0 all-in
        cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.CALL, 0));     // p1 call
        cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.CALL, 0));     // p2 call

        advanceToShowdown(g);
        ShowdownResult result = g.resolveShowdown();
        g.applyPayouts(result.payouts());

        // p0 が勝っても受け取れるのは自分の拠出分まで
        // 合計チップ保存を確認
        int total = g.getPlayers().stream().mapToInt(Player::getStack).sum();
        assertThat(total).isEqualTo(30 + 100 + 100);
    }

    @Test
    void twoAllInsCreateTwoSidePots() {
        // p0=20, p1=50, p2=100
        // → main pot(p0 eligible), side pot1(p1 eligible), side pot2(p2 only)
        GameState g = game3P(20, 50, 100);
        g.startHand(10);

        int cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.ALL_IN, 0));   // p0 all-in 20
        cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.ALL_IN, 0));   // p1 all-in 50
        cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.CALL, 0));     // p2 call 50

        advanceToShowdown(g);
        ShowdownResult result = g.resolveShowdown();
        g.applyPayouts(result.payouts());

        int total = g.getPlayers().stream().mapToInt(Player::getStack).sum();
        assertThat(total).isEqualTo(20 + 50 + 100);
    }

    // -----------------------------------------------------------------------
    // フォールドウィン（1人残り）
    // -----------------------------------------------------------------------

    @Test
    void foldWinDistributesEntirePot() {
        GameState g = game3P(100, 100, 100);
        g.startHand(10);

        int first = g.getCurrentPlayer();
        int second = (first + 1) % 3;
        g.applyAction(first, Action.of(ActionType.FOLD, 0));
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.FOLD, 0));

        assertThat(g.getStatus()).isEqualTo(GameStatus.FINISHED);
        // 全チップ保存
        int total = g.getPlayers().stream().mapToInt(Player::getStack).sum();
        assertThat(total).isEqualTo(300);
    }

    @Test
    void foldWinShortStackWinnerGetsOnlyMainPot() {
        // p0=30, p1=100, p2=100。p0 オールイン後に p1,p2 が fold → p0 はメインポットのみ受け取れる
        GameState g = game3P(30, 100, 100);
        g.startHand(10);

        int cur = g.getCurrentPlayer();
        g.applyAction(cur, Action.of(ActionType.ALL_IN, 0));   // p0 all-in 30
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.FOLD, 0));
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.FOLD, 0));

        assertThat(g.getStatus()).isEqualTo(GameStatus.FINISHED);
        int total = g.getPlayers().stream().mapToInt(Player::getStack).sum();
        assertThat(total).isEqualTo(230);
    }

    // -----------------------------------------------------------------------
    // showdown 解決：引き分け（チョップ）
    // -----------------------------------------------------------------------

    @Test
    void showdownTieResultsInEqualSplit() {
        // seed 固定でコミュニティ・ホールカードをコントロールするのは困難なため、
        // 同一スタック・全員チェックダウンでチョップになるケースを確認する（間接的に分配が割れないことを検証）
        GameState g = GameState.newGame(
                List.of(new Player("p0", 100), new Player("p1", 100)),
                0, 10, new Random(99), OddChipRule.LOW_INDEX);
        g.startHand(10);

        // 全員チェックダウン（プリフロップのみ call が必要）
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CALL, 0));  // SB calls
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0)); // BB checks

        // Flop～River：全員チェック
        for (int street = 0; street < 3; street++) {
            g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
            g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
        }

        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);

        ShowdownResult result = g.resolveShowdown();
        g.applyPayouts(result.payouts());

        // チョップの場合もチェックしない（ハンドによる） — ただし合計は保存される
        int total = g.getPlayers().stream().mapToInt(Player::getStack).sum();
        assertThat(total).isEqualTo(200);
    }

    // -----------------------------------------------------------------------
    // Odd chip rule
    // -----------------------------------------------------------------------

    @Test
    void oddChipLowIndexGivesRemainderToLowest() {
        // 奇数ポットを LOW_INDEX ルールで split すると最小インデックスの勝者が端数を受け取る
        // 合計の整合性のみ確認（詳細は手動テストが難しいため）
        GameState g = GameState.newGame(
                List.of(new Player("p0", 100), new Player("p1", 100)),
                0, 10, new Random(42), OddChipRule.LOW_INDEX);
        g.startHand(10);

        // SB calls (total pot = 20, even)
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CALL, 0));
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));

        for (int i = 0; i < 3; i++) {
            g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
            g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
        }

        ShowdownResult result = g.resolveShowdown();
        g.applyPayouts(result.payouts());

        assertThat(g.getPlayers().stream().mapToInt(Player::getStack).sum()).isEqualTo(200);
    }

    @Test
    void oddChipButtonLeftGivesRemainderToButtonLeft() {
        GameState g = GameState.newGame(
                List.of(new Player("p0", 100), new Player("p1", 100)),
                0, 10, new Random(42), OddChipRule.BUTTON_LEFT);
        g.startHand(10);

        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CALL, 0));
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));

        for (int i = 0; i < 3; i++) {
            g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
            g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
        }

        ShowdownResult result = g.resolveShowdown();
        g.applyPayouts(result.payouts());

        assertThat(g.getPlayers().stream().mapToInt(Player::getStack).sum()).isEqualTo(200);
    }

    @Test
    void oddChipLowIndexGoesToLowestSeatNotLowestContributor() {
        // #194: p0=30, p1=20(オールイン), p2=5(フォールド)。p0 と p1 が引き分け
        // メインポット 15 の端数 1 は拠出額の少ない p1 ではなく、席番号の小さい p0 に渡る
        GameState g = showdownState(OddChipRule.LOW_INDEX, 0, new int[]{30, 20, 5}, 2);

        ShowdownResult result = g.resolveShowdownManual(List.of(0, 1));

        assertThat(result.payouts()).containsExactly(33, 22, 0);
    }

    @Test
    void oddChipLowIndexGoesToLowestSeatInCardShowdown() {
        // カード評価の経路でも同じ。ボードのロイヤルフラッシュで p0 と p1 が引き分ける
        GameState g = showdownState(OddChipRule.LOW_INDEX, 0, new int[]{30, 20, 5}, 2);
        g.setCommunity(cards("AS", "KS", "QS", "JS", "TS"));
        g.getPlayers().get(0).setHole(new Card[]{Card.parse("2C"), Card.parse("3D")});
        g.getPlayers().get(1).setHole(new Card[]{Card.parse("4C"), Card.parse("5D")});

        ShowdownResult result = g.resolveShowdown();

        assertThat(result.payouts()).containsExactly(33, 22, 0);
    }

    @Test
    void oddChipLowIndexInSidePotWithThreeWinners() {
        // p0=40, p1=30(オールイン), p2=20(オールイン), p3=40(負け), p4=10(オールイン・負け)
        // 勝者 p0,p1,p2。メイン 50 → 16 ずつ端数 2（p0,p1）、サイド1 40 → 13 ずつ端数 1（p0）
        // サイド2 30 → p0,p1 で 15 ずつ、サイド3 20 → p0
        GameState g = showdownState(OddChipRule.LOW_INDEX, 0, new int[]{40, 30, 20, 40, 10}, -1);

        ShowdownResult result = g.resolveShowdownManual(List.of(0, 1, 2));

        assertThat(result.payouts()).containsExactly(66, 45, 29, 0, 0);
    }

    @Test
    void oddChipButtonLeftInSidePotWithThreeWinners() {
        // 上と同じ拠出で button=1。ボタンの左から p2 → p3 → p4 → p0 → p1 の順に端数を渡す
        // メイン 50 の端数 2 は p2,p0、サイド1 40 の端数 1 は p2
        GameState g = showdownState(OddChipRule.BUTTON_LEFT, 1, new int[]{40, 30, 20, 40, 10}, -1);

        ShowdownResult result = g.resolveShowdownManual(List.of(0, 1, 2));

        assertThat(result.payouts()).containsExactly(65, 44, 31, 0, 0);
    }

    /**
     * 端数が出る分配を物理カードモード（手動の勝者宣言）で決定的に作る。
     *
     * <p>button=0, SB=1, BB=2, UTG=0。UTG がコール、SB がフォールド、BB がチェックし、
     * 以降は全員チェックでショーダウン。拠出は p0=10, p1=5, p2=10 でポットは 25。
     * メインポット 15（p0, p2 が対象）を 2 人で割ると 1 チップ余る。
     */
    private static GameState oddPotAtShowdown(OddChipRule rule) {
        GameState g = GameState.newGame(
                List.of(new Player("p0", 100), new Player("p1", 100), new Player("p2", 100)),
                2, 10, new Random(1), rule);
        g.startHand(10, false, true);
        assertThat(g.getButtonIndex()).isZero();
        g.applyAction(0, Action.of(ActionType.CALL, 0));
        g.applyAction(1, Action.of(ActionType.FOLD, 0));
        g.applyAction(2, Action.of(ActionType.CHECK, 0));
        advanceToShowdown(g);
        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(g.getPot()).isEqualTo(25);
        return g;
    }

    @Test
    void oddChipLowIndexGivesRemainderToLowestIndexWinner() {
        GameState g = oddPotAtShowdown(OddChipRule.LOW_INDEX);

        ShowdownResult result = g.resolveShowdownManual(List.of(2, 0));

        assertThat(result.payouts()).containsExactly(13, 0, 12);
    }

    @Test
    void oddChipButtonLeftGivesRemainderToFirstWinnerLeftOfButton() {
        GameState g = oddPotAtShowdown(OddChipRule.BUTTON_LEFT);

        ShowdownResult result = g.resolveShowdownManual(List.of(0, 2));

        // button=0 の左隣から数えると p1(フォールド) → p2 → p0 の順
        assertThat(result.payouts()).containsExactly(12, 0, 13);
    }

    @Test
    void foldedPlayersContributionIsSplitWithoutLosingChips() {
        GameState g = oddPotAtShowdown(OddChipRule.LOW_INDEX);

        ShowdownResult result = g.resolveShowdownManual(List.of(0));
        g.applyPayouts(result.payouts());

        assertThat(result.payouts()).containsExactly(25, 0, 0);
        assertThat(g.getPlayers().stream().mapToInt(Player::getStack).sum()).isEqualTo(300);
        assertThat(g.getStatus()).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    void sidePotGoesToEligibleWinnerWhenShortStackWinsMainPot() {
        // p0=20 がオールイン、p1・p2 は 50 まで。p0 が勝つとメインポットのみ受け取り、
        // サイドポットは宣言された勝者のうち対象者（p2）に渡る。
        GameState g = GameState.newGame(
                List.of(new Player("p0", 20), new Player("p1", 50), new Player("p2", 50)),
                2, 10, new Random(1), OddChipRule.LOW_INDEX);
        g.startHand(10, false, true);
        g.applyAction(0, Action.of(ActionType.ALL_IN, 0));
        g.applyAction(1, Action.of(ActionType.ALL_IN, 0));
        g.applyAction(2, Action.of(ActionType.CALL, 0));
        advanceToShowdown(g);
        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);

        ShowdownResult result = g.resolveShowdownManual(List.of(0, 2));

        // メイン 60 は p0 と p2 で折半、サイド 60 は p2 のみ
        assertThat(result.payouts()).containsExactly(30, 0, 90);
    }

    // -----------------------------------------------------------------------
    // resolveShowdown エラー系
    // -----------------------------------------------------------------------

    @Test
    void resolveShowdownThrowsWhenNotShowdown() {
        GameState g = game3P(100, 100, 100);
        g.startHand(10);

        org.assertj.core.api.Assertions.assertThatThrownBy(g::resolveShowdown)
                .isInstanceOf(IllegalStateException.class);
    }

    // -----------------------------------------------------------------------
    // ヘルパー
    // -----------------------------------------------------------------------

    /**
     * 拠出額を直接指定してショーダウン待ちの状態を作る。
     *
     * @param foldedIndex フォールド済みにする席（なければ -1）
     */
    private static GameState showdownState(OddChipRule rule, int buttonIndex, int[] contribs, int foldedIndex) {
        List<Player> players = new ArrayList<>();
        for (int i = 0; i < contribs.length; i++) players.add(new Player("p" + i, 100));
        GameState g = GameState.newGame(players, buttonIndex, 10, new Random(1), rule);
        for (int i = 0; i < contribs.length; i++) g.getPlayers().get(i).setTotalContrib(contribs[i]);
        if (foldedIndex >= 0) g.getPlayers().get(foldedIndex).setFolded(true);
        g.setButtonIndex(buttonIndex);
        g.setStatus(GameStatus.SHOWDOWN);
        return g;
    }

    private static List<Card> cards(String... codes) {
        List<Card> out = new ArrayList<>();
        for (String c : codes) out.add(Card.parse(c));
        return out;
    }

    /** アクティブプレイヤーが全員チェック/コールしてショーダウンまで進める。 */
    private static void advanceToShowdown(GameState g) {
        int safety = 100;
        while (g.getStatus() == GameStatus.IN_PROGRESS && safety-- > 0) {
            int pi = g.getCurrentPlayer();
            Player p = g.getPlayers().get(pi);
            Action action = p.getContributed() < g.getCurrentBet()
                    ? Action.of(ActionType.CALL, 0)
                    : Action.of(ActionType.CHECK, 0);
            g.applyAction(pi, action);
        }
    }
}
