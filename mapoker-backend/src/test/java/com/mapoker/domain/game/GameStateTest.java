package com.mapoker.domain.game;

import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.rules.Street;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GameStateTest {

    private static GameState newGame2P() {
        List<Player> players = List.of(new Player("p1", 100), new Player("p2", 100));
        return GameState.newGame(players, 0, 10, new Random(42), OddChipRule.LOW_INDEX);
    }

    private static GameState newGame3P() {
        List<Player> players = List.of(
                new Player("p1", 100),
                new Player("p2", 100),
                new Player("p3", 100)
        );
        return GameState.newGame(players, 0, 10, new Random(42), OddChipRule.LOW_INDEX);
    }

    private static void finishHandByFoldingToWinner(GameState g) {
        while (g.getStatus() == GameStatus.IN_PROGRESS) {
            g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.FOLD, 0));
        }
    }

    @Test
    void newGameCreated() {
        GameState g = newGame2P();
        assertThat(g.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(g.getPlayers()).hasSize(2);
    }

    @Test
    void startHandPostsBlinds() {
        GameState g = newGame2P();
        g.startHand(10);
        // SB posts 5, BB posts 10 → pot = 15
        assertThat(g.getPot()).isEqualTo(15);
        assertThat(g.getCurrentBet()).isEqualTo(10);
    }

    @Test
    void anteBlindsAndStraddleCanPutEveryPlayerAllInAtStart() {
        GameState game = GameState.newGame(
                List.of(new Player("utg", 22), new Player("sb", 7), new Player("bb", 12)),
                2, 10, new Random(42), OddChipRule.LOW_INDEX, 2, true);

        game.startHand(10, true);

        assertThat(game.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(game.getStreet()).isEqualTo(Street.RIVER);
        assertThat(game.getCommunity()).hasSize(5);
        assertThat(game.getPot()).isEqualTo(41);
        assertThat(game.getPlayers()).allMatch(Player::isAllIn);
    }

    @Test
    void lonePlayerWhoHasMatchedCurrentBetRunsOutBoardAtStart() {
        GameState game = GameState.newStandaloneGame(
                List.of(new Player("sb", 5), new Player("bb", 100)),
                0, 10, new Random(42), OddChipRule.LOW_INDEX);

        game.startHand(10);

        assertThat(game.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(game.getCommunity()).hasSize(5);
        assertThat(game.getPlayers().get(1).isAllIn()).isFalse();
    }

    @Test
    void lonePlayerWhoStillOwesChipsCanAct() {
        GameState game = GameState.newStandaloneGame(
                List.of(new Player("sb", 100), new Player("bb", 10)),
                0, 10, new Random(42), OddChipRule.LOW_INDEX);

        game.startHand(10);

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.getCurrentPlayer()).isZero();
        assertThat(game.getCommunity()).isEmpty();
    }

    @Test
    void buttonAdvancesBetweenHands() {
        GameState g = newGame3P();

        g.startHand(10);
        assertThat(g.getButtonIndex()).isEqualTo(1);
        finishHandByFoldingToWinner(g);

        g.startHand(10);
        assertThat(g.getButtonIndex()).isEqualTo(2);
        finishHandByFoldingToWinner(g);

        g.startHand(10);
        assertThat(g.getButtonIndex()).isEqualTo(0);
    }

    @Test
    void canStartHandWithPlayerWhoJoinedDuringPreviousHand() {
        GameState g = newGame3P();
        Player joining = g.getPlayers().get(2);
        joining.setStack(0);
        g.startHand(10);
        joining.setSittingOut(true);
        joining.setStack(100);
        finishHandByFoldingToWinner(g);
        g.getPlayers().get(1).setStack(0);

        assertThat(g.canStartHand()).isTrue();
    }

    @Test
    void nextUtgMatchesNextHandWithPlayerWhoJoinedDuringPreviousHand() {
        GameState g = newGame3P();
        Player joining = g.getPlayers().get(2);
        joining.setStack(0);
        g.startHand(10);
        joining.setSittingOut(true);
        joining.setStack(100);
        finishHandByFoldingToWinner(g);

        int nextUtg = g.computeNextUtgIdx();
        g.startHand(10);

        assertThat(nextUtg).isEqualTo(g.getCurrentPlayer()).isEqualTo(2);
    }

    @Test
    void headsUpButtonPostsSmallBlind() {
        GameState g = newGame2P();

        g.startHand(10);

        assertThat(g.getButtonIndex()).isEqualTo(1);
        assertThat(g.getSmallBlindIdx()).isEqualTo(g.getButtonIndex());
        assertThat(g.getBigBlindIdx()).isNotEqualTo(g.getSmallBlindIdx());
    }

    @Test
    void headsUpButtonRotatesEachHand() {
        GameState g = newGame2P();

        g.startHand(10);
        int btn1 = g.getButtonIndex();
        int sb1  = g.getSmallBlindIdx();
        int bb1  = g.getBigBlindIdx();
        finishHandByFoldingToWinner(g);

        g.startHand(10);
        int btn2 = g.getButtonIndex();
        int sb2  = g.getSmallBlindIdx();
        int bb2  = g.getBigBlindIdx();
        finishHandByFoldingToWinner(g);

        g.startHand(10);
        int btn3 = g.getButtonIndex();

        // ボタンは毎ハンド移動する
        assertThat(btn2).isNotEqualTo(btn1);
        // 3ハンド目は1ハンド目と同じ位置に戻る（2人卓）
        assertThat(btn3).isEqualTo(btn1);
        // SBとBBが入れ替わっている
        assertThat(sb2).isEqualTo(bb1);
        assertThat(bb2).isEqualTo(sb1);
        // ヘッズアップ: SB=ボタン
        assertThat(sb1).isEqualTo(btn1);
        assertThat(sb2).isEqualTo(btn2);
    }

    @Test
    void multiPlayerBlindsFollowButton() {
        GameState g = newGame3P();

        g.startHand(10);

        assertThat(g.getButtonIndex()).isEqualTo(1);
        assertThat(g.getSmallBlindIdx()).isEqualTo((g.getButtonIndex() + 1) % 3);
        assertThat(g.getBigBlindIdx()).isEqualTo((g.getButtonIndex() + 2) % 3);
    }

    @Test
    void foldEndsHand() {
        GameState g = newGame2P();
        g.startHand(10);
        int firstActor = g.getCurrentPlayer();
        g.applyAction(firstActor, Action.of(ActionType.FOLD, 0));
        assertThat(g.getStatus()).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    void checkProgressesStreet() {
        GameState g = newGame2P();
        g.startHand(10);
        // 2P preflop: SB acts first
        // SB calls (or check if already equal), BB checks → move to flop
        int first = g.getCurrentPlayer();
        // SB needs to call 5 more to match BB's 10
        g.applyAction(first, Action.of(ActionType.CALL, 0));
        int second = g.getCurrentPlayer();
        g.applyAction(second, Action.of(ActionType.CHECK, 0));
        assertThat(g.getStreet().ordinal()).isGreaterThan(0); // moved past preflop
    }

    @Test
    void wrongPlayerThrows() {
        GameState g = newGame2P();
        g.startHand(10);
        int first = g.getCurrentPlayer();
        int other = first == 0 ? 1 : 0;
        assertThatThrownBy(() -> g.applyAction(other, Action.of(ActionType.FOLD, 0)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void fullHandReachesShowdown() {
        GameState g = newGame2P();
        g.startHand(10);
        // Play until game ends: call if there's a bet, otherwise check
        int safety = 50;
        while (g.getStatus() == GameStatus.IN_PROGRESS && safety-- > 0) {
            int pi = g.getCurrentPlayer();
            Player p = g.getPlayers().get(pi);
            Action action = p.getContributed() < g.getCurrentBet()
                    ? Action.of(ActionType.CALL, 0)
                    : Action.of(ActionType.CHECK, 0);
            g.applyAction(pi, action);
        }
        assertThat(g.getStatus()).isIn(GameStatus.SHOWDOWN, GameStatus.FINISHED);
    }

    @Test
    void shortStackAllInCallRunsOutBoardToShowdown() {
        List<Player> players = List.of(new Player("p1", 20), new Player("p2", 100));
        GameState g = GameState.newGame(players, 1, 10, new Random(42), OddChipRule.LOW_INDEX);

        g.startHand(10);
        g.applyAction(0, Action.of(ActionType.ALL_IN, 0));
        g.applyAction(1, Action.of(ActionType.CALL, 0));

        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(g.getCommunity()).hasSize(5);
        assertThat(g.getStreet()).isEqualTo(Street.RIVER);
    }

    @Test
    void tooFewPlayersThrows() {
        assertThatThrownBy(() ->
                GameState.newGame(List.of(new Player("p1", 100)), 0, 10, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tooManyPlayersThrows() {
        List<Player> players = new ArrayList<>();
        for (int i = 0; i < 10; i++) players.add(new Player("p" + i, 100));

        assertThatThrownBy(() -> GameState.newGame(players, 0, 10, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("players must be 2-9");
    }

    @Test
    void nonPositiveBigBlindThrows() {
        List<Player> players = List.of(new Player("p1", 100), new Player("p2", 100));

        assertThatThrownBy(() -> GameState.newGame(players, 0, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("big blind must be positive");
    }

    @Test
    void buttonIndexOutOfRangeThrows() {
        List<Player> players = List.of(new Player("p1", 100), new Player("p2", 100));

        assertThatThrownBy(() -> GameState.newGame(players, -1, 10, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid button index");
        assertThatThrownBy(() -> GameState.newGame(players, 2, 10, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid button index");
    }

    @Test
    void nullOddChipRuleDefaultsToLowIndexAndNegativeAnteIsClamped() {
        List<Player> players = List.of(new Player("p1", 100), new Player("p2", 100));
        GameState g = GameState.newGame(players, 0, 10, null, null, -5);

        assertThat(g.getOddChipRule()).isEqualTo(OddChipRule.LOW_INDEX);
        assertThat(g.getAnte()).isZero();
    }

    @Test
    void newGameCopiesPlayersSoCallerListIsNotMutated() {
        Player original = new Player("p1", 100);
        GameState g = GameState.newGame(List.of(original, new Player("p2", 100)), 0, 10, null, null);
        g.startHand(10);

        assertThat(original.getStack()).isEqualTo(100);
        assertThat(original.getContributed()).isZero();
    }

    @Test
    void startHandThrowsWhenFewerThanTwoPlayersHaveChips() {
        GameState g = GameState.newGame(
                List.of(new Player("p1", 100), new Player("p2", 0), new Player("p3", 0)),
                0, 10, new Random(42), OddChipRule.LOW_INDEX);

        assertThat(g.canStartHand()).isFalse();
        assertThatThrownBy(() -> g.startHand(10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not enough players with chips");
    }

    @Test
    void startHandFoldsPlayersWithoutChipsAndSkipsThemForBlinds() {
        GameState g = GameState.newGame(
                List.of(new Player("p1", 100), new Player("p2", 0), new Player("p3", 100)),
                2, 10, new Random(42), OddChipRule.LOW_INDEX);
        g.startHand(10);

        assertThat(g.getPlayers().get(1).isFolded()).isTrue();
        assertThat(g.getPlayers().get(1).getHole()).allSatisfy(card -> assertThat(card).isNull());
        // 2 人だけ在席するのでヘッズアップ扱い（ボタン = SB）
        assertThat(g.getSmallBlindIdx()).isEqualTo(g.getButtonIndex());
        assertThat(g.getSmallBlindIdx()).isNotEqualTo(1);
        assertThat(g.getBigBlindIdx()).isNotEqualTo(1);
    }

    @Test
    void applyActionThrowsWhenHandIsNotInProgress() {
        GameState g = newGame2P();
        g.startHand(10);
        finishHandByFoldingToWinner(g);

        assertThatThrownBy(() -> g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CHECK, 0)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("game not in progress");
    }

    @Test
    void applyPayoutsRejectsLengthMismatch() {
        GameState g = newGame2P();
        g.startHand(10);

        assertThatThrownBy(() -> g.applyPayouts(List.of(20)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("payouts length mismatch");
    }

    @Test
    void applyPayoutsAddsChipsAndResetsPot() {
        GameState g = newGame2P();
        g.startHand(10);
        int stack0 = g.getPlayers().get(0).getStack();
        int stack1 = g.getPlayers().get(1).getStack();

        g.applyPayouts(List.of(15, 0));

        assertThat(g.getPlayers().get(0).getStack()).isEqualTo(stack0 + 15);
        assertThat(g.getPlayers().get(1).getStack()).isEqualTo(stack1);
        assertThat(g.getPot()).isZero();
        assertThat(g.getCurrentBet()).isZero();
        assertThat(g.getLastRaiseSize()).isEqualTo(10);
        assertThat(g.getStatus()).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    void resolveShowdownThrowsWhenCommunityIncomplete() {
        GameState g = newGame2P();
        g.startHand(10, false, true);
        int safety = 50;
        while (g.getStatus() == GameStatus.IN_PROGRESS && safety-- > 0) {
            int pi = g.getCurrentPlayer();
            Player p = g.getPlayers().get(pi);
            g.applyAction(pi, p.getContributed() < g.getCurrentBet()
                    ? Action.of(ActionType.CALL, 0)
                    : Action.of(ActionType.CHECK, 0));
        }

        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThatThrownBy(g::resolveShowdown)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("community cards incomplete");
    }

    @Test
    void currentHandOfIsEmptyOutsideHandOrForInvalidIndex() {
        GameState waiting = GameState.newStandaloneGame(
                List.of(new Player("p1", 100), new Player("p2", 100)), 0, 10, new Random(42), null);
        assertThat(waiting.currentHandOf(0)).isEmpty();

        GameState g = newGame2P();
        g.startHand(10);
        assertThat(g.currentHandOf(-1)).isEmpty();
        assertThat(g.currentHandOf(2)).isEmpty();
        assertThat(g.currentHandOf(0)).isPresent();
    }

    @Test
    void currentHandOfIsEmptyForFoldedPlayer() {
        GameState g = newGame3P();
        g.startHand(10);
        int folder = g.getCurrentPlayer();
        g.applyAction(folder, Action.of(ActionType.FOLD, 0));

        assertThat(g.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(g.currentHandOf(folder)).isEmpty();
    }

    @Test
    void legalActionsIsNullWhenHandIsNotInProgress() {
        GameState g = newGame2P();
        g.startHand(10);
        finishHandByFoldingToWinner(g);

        assertThat(g.legalActions()).isNull();
    }
}
