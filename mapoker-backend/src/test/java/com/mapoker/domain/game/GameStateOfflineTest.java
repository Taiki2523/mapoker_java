package com.mapoker.domain.game;

import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * オフラインモード向け GameState 機能のテスト。
 * startHand(skipCardDeal=true) と resolveShowdownManual() を検証する。
 */
class GameStateOfflineTest {

    private static GameState game3P() {
        return GameState.newGame(
                List.of(new Player("p0", 500), new Player("p1", 500), new Player("p2", 500)),
                2, 10, new Random(1), OddChipRule.LOW_INDEX);
    }

    // ---- startHand(skipCardDeal=true) ----

    @Test
    void startHandSkipCardDeal_doesNotDealHoleCards() {
        GameState g = game3P();
        g.startHand(10, false, true);

        assertThat(g.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        for (Player p : g.getPlayers()) {
            if (!p.isFolded()) {
                assertThat(p.getHole()).allSatisfy(card -> assertThat(card).isNull());
            }
        }
    }

    @Test
    void startHandSkipCardDeal_communityIsEmpty() {
        GameState g = game3P();
        g.startHand(10, false, true);
        assertThat(g.getCommunity()).isEmpty();
    }

    @Test
    void startHandSkipCardDeal_blindsAndPotAreSet() {
        GameState g = game3P();
        g.startHand(10, false, true);

        assertThat(g.getPot()).isGreaterThan(0);
        assertThat(g.getCurrentBet()).isEqualTo(10);
    }

    @Test
    void startHandNormal_isUnchanged() {
        GameState g = game3P();
        g.startHand(10, false, false);

        assertThat(g.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        long dealtPlayers = g.getPlayers().stream()
                .filter(p -> !p.isFolded())
                .filter(p -> p.getHole()[0] != null && p.getHole()[1] != null)
                .count();
        assertThat(dealtPlayers).isEqualTo(3);
    }

    // ---- resolveShowdownManual() ----

    @Test
    void resolveShowdownManual_singleWinner_receivesEntirePot() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        int potBefore = g.getPot();
        ShowdownResult result = g.resolveShowdownManual(List.of(0));

        assertThat(result.winnerIndexes()).containsExactly(0);
        assertThat(result.bestHand()).isNull();
        assertThat(result.payouts().get(0)).isEqualTo(potBefore);
    }

    @Test
    void resolveShowdownManual_twoWinners_splitsPotEvenly() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        int potBefore = g.getPot();
        ShowdownResult result = g.resolveShowdownManual(List.of(0, 1));

        assertThat(result.winnerIndexes()).containsExactlyInAnyOrder(0, 1);
        assertThat(result.payouts().get(0) + result.payouts().get(1)).isEqualTo(potBefore);
    }

    @Test
    void resolveShowdownManual_statusMustBeShowdown() {
        GameState g = game3P();
        g.startHand(10, false, true);

        assertThatThrownBy(() -> g.resolveShowdownManual(List.of(0)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("showdown not available");
    }

    @Test
    void resolveShowdownManual_emptyWinnersThrows() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        assertThatThrownBy(() -> g.resolveShowdownManual(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resolveShowdownManual_setsLastShowdown() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        g.resolveShowdownManual(List.of(0));
        assertThat(g.getLastShowdown()).isNotNull();
        assertThat(g.getLastShowdown().winnerIndexes()).containsExactly(0);
    }

    @Test
    void resolveShowdownManual_nullWinnersThrows() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        assertThatThrownBy(() -> g.resolveShowdownManual(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be empty");
    }

    @Test
    void resolveShowdownManual_outOfRangeIndexThrows() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        assertThatThrownBy(() -> g.resolveShowdownManual(List.of(3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid player index");
        assertThatThrownBy(() -> g.resolveShowdownManual(List.of(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid player index");
    }

    @Test
    void resolveShowdownManual_foldedWinnerThrows() {
        GameState g = game3P();
        g.startHand(10, false, true);
        int folder = g.getCurrentPlayer();
        g.applyAction(folder, Action.of(ActionType.FOLD, 0));
        advanceToShowdown(g);

        assertThatThrownBy(() -> g.resolveShowdownManual(List.of(folder)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has folded");
    }

    @Test
    void offlineStreetsAdvanceWithoutCommunityCards() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(g.getDeck()).isNull();
        assertThat(g.getCommunity()).isEmpty();
    }

    // ---- declareOfflineResult() ----

    @Test
    void declareOfflineResult_resolvesOnlyWhenAllActivePlayersDeclared() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        assertThat(g.isAllDeclared()).isFalse();
        assertThat(g.declareOfflineResult(0, true)).isFalse();
        assertThat(g.declareOfflineResult(1, false)).isFalse();
        assertThat(g.declareOfflineResult(2, true)).isTrue();
        assertThat(g.isAllDeclared()).isTrue();
        assertThat(g.getDeclaredWinners()).containsExactlyInAnyOrder(0, 2);
    }

    @Test
    void declareOfflineResult_foldedPlayersAreNotRequired() {
        GameState g = game3P();
        g.startHand(10, false, true);
        int folder = g.getCurrentPlayer();
        g.applyAction(folder, Action.of(ActionType.FOLD, 0));
        advanceToShowdown(g);

        List<Integer> active = new ArrayList<>(List.of(0, 1, 2));
        active.remove(Integer.valueOf(folder));
        assertThat(g.declareOfflineResult(active.get(0), true)).isFalse();
        assertThat(g.declareOfflineResult(active.get(1), false)).isTrue();
        assertThat(g.getDeclaredWinners()).containsExactly(active.get(0));
    }

    @Test
    void declareOfflineResult_redeclarationOverwritesPreviousAnswer() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        g.declareOfflineResult(0, true);
        g.declareOfflineResult(0, false);

        assertThat(g.getDeclaredWinners()).isEmpty();
        assertThat(g.getShowdownDeclarations()).containsEntry(0, false).hasSize(1);
    }

    @Test
    void declareOfflineResult_requiresShowdown() {
        GameState g = game3P();
        g.startHand(10, false, true);

        assertThatThrownBy(() -> g.declareOfflineResult(0, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("showdown not available");
    }

    @Test
    void declareOfflineResult_rejectsInvalidIndex() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);

        assertThatThrownBy(() -> g.declareOfflineResult(-1, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid player index");
        assertThatThrownBy(() -> g.declareOfflineResult(3, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid player index");
    }

    @Test
    void declareOfflineResult_rejectsFoldedPlayer() {
        GameState g = game3P();
        g.startHand(10, false, true);
        int folder = g.getCurrentPlayer();
        g.applyAction(folder, Action.of(ActionType.FOLD, 0));
        advanceToShowdown(g);

        assertThatThrownBy(() -> g.declareOfflineResult(folder, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("folded player cannot declare");
    }

    @Test
    void startHandClearsPreviousDeclarations() {
        GameState g = game3P();
        g.startHand(10, false, true);
        advanceToShowdown(g);
        g.declareOfflineResult(0, true);
        g.applyPayouts(g.resolveShowdownManual(List.of(0)).payouts());

        g.startHand(10, false, true);

        assertThat(g.getShowdownDeclarations()).isEmpty();
        assertThat(g.getLastShowdown()).isNull();
    }

    @Test
    void setShowdownDeclarationsNullBecomesEmptyMap() {
        GameState g = game3P();
        g.setShowdownDeclarations(null);

        assertThat(g.getShowdownDeclarations()).isEmpty();
    }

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
