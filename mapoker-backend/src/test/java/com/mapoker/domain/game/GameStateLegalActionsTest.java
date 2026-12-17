package com.mapoker.domain.game;

import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.rules.LegalActions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GameStateLegalActionsTest {
    @Test
    void firstActorCanCallRaiseOrShove() {
        assertActions(() -> started(10, 100, 100),
                new LegalActions(true, false, 5, null, new LegalActions.Range(20, 100), 100));
        for (int amount : new int[] {0, 5}) {
            GameState g = started(10, 100, 100);
            int seat = g.getCurrentPlayer();
            apply(g, ActionType.CALL, amount);
            assertThat(g.getPlayers().get(seat).getContributed()).isEqualTo(g.getCurrentBet());
        }
    }

    @Test
    void shortAndExactCallsCanAlsoShove() {
        for (int stack : new int[] {7, 10}) {
            assertActions(() -> started(10, stack, 100),
                    new LegalActions(true, false, stack - 5, null, null, stack));
            GameState g = started(10, stack, 100);
            Player actor = g.getPlayers().get(g.getCurrentPlayer());
            int pot = g.getPot();
            apply(g, ActionType.CALL, g.legalActions().call());
            assertThat(actor.getStack()).isZero();
            assertThat(g.getPot()).isEqualTo(pot + stack - 5);
        }
    }

    @Test
    void bigBlindCanCheckAndRaiseToEntireStack() {
        assertActions(() -> {
            GameState g = started(100, 1000, 1000);
            apply(g, ActionType.CALL, 0);
            return g;
        }, new LegalActions(true, true, null, null, new LegalActions.Range(200, 1000), 1000));
    }

    @Test
    void bigBlindCanSendTheEntireRaiseToAmountWithOrWithoutCardDealing() {
        for (boolean offline : new boolean[] {false, true}) {
            GameState g = game(100, 1000, 1000);
            g.startHand(100, false, offline);
            apply(g, ActionType.RAISE, 200);
            Player bigBlind = g.getPlayers().get(g.getCurrentPlayer());
            assertThat(bigBlind.getContributed()).isEqualTo(100);
            assertThat(bigBlind.getStack()).isEqualTo(900);
            int max = g.legalActions().raise().max();
            assertThat(max).isEqualTo(1000);

            apply(g, ActionType.RAISE, max);

            assertThat(bigBlind.getContributed()).isEqualTo(1000);
            assertThat(bigBlind.getStack()).isZero();
        }
    }

    @Test
    void betAndRaiseCanHaveOneSelectableAmount() {
        assertActions(() -> started(10, 20, 100),
                new LegalActions(true, false, 5, null, new LegalActions.Range(20, 20), 20));
        assertActions(() -> flop(20), new LegalActions(true, true, null, new LegalActions.Range(10, 10), null, 10));
    }

    @Test
    void flopBetUsesStackAsMaximumAndDisappearsBelowBigBlind() {
        assertActions(() -> flop(100), new LegalActions(true, true, null, new LegalActions.Range(10, 90), null, 90));
        assertActions(() -> flop(17), new LegalActions(true, true, null, null, null, 7));
    }

    @Test
    void openingBetIncludesSmallBlindWhenBigBlindIsAllInFromAnte() {
        GameState g = startWithBigBlindAllInFromAnte(100);
        Player smallBlind = g.getPlayers().get(g.getCurrentPlayer());
        assertThat(g.getCurrentBet()).isZero();
        assertThat(smallBlind.getContributed()).isEqualTo(5);
        assertThat(smallBlind.getStack()).isEqualTo(90);
        assertThat(g.legalActions().bet()).isEqualTo(new LegalActions.Range(10, 95));
        int pot = g.getPot();

        apply(g, ActionType.BET, g.legalActions().bet().max());

        assertThat(smallBlind.getContributed()).isEqualTo(95);
        assertThat(smallBlind.getStack()).isZero();
        assertThat(g.getPot()).isEqualTo(pot + 90);
        assertRange(() -> startWithBigBlindAllInFromAnte(100), ActionType.BET, new LegalActions.Range(10, 95));
    }

    @Test
    void openingBetAvailabilityUsesTotalIncludingSmallBlind() {
        GameState shortStack = startWithBigBlindAllInFromAnte(14);
        assertThat(shortStack.legalActions().bet()).isNull();
        reject(shortStack, ActionType.BET, 10);
        assertActions(() -> startWithBigBlindAllInFromAnte(15),
                new LegalActions(true, true, null, new LegalActions.Range(10, 10), null, 10));
    }

    @Test
    void straddleSetsRaiseMinimum() {
        assertActions(() -> {
            GameState g = game(10, 100, 100, 100);
            g.setStraddleEnabled(true);
            g.startHand(10, true);
            assertThat(g.getStraddleIdx()).isNotNegative();
            return g;
        }, new LegalActions(true, false, 15, null, new LegalActions.Range(40, 100), 100));
    }

    @Test
    void closedBettingDistinguishesUnactedAndActedPlayers() {
        assertActions(GameStateLegalActionsTest::shortAllIn,
                new LegalActions(true, false, 25, null, new LegalActions.Range(50, 200), 200));
        assertActions(() -> {
            GameState g = shortAllIn();
            apply(g, ActionType.CALL, 0);
            return g;
        }, new LegalActions(true, false, 5, null, null, null));
    }

    @Test
    void shortOpeningAllInSetsRaiseMinimumToCurrentBetPlusBigBlind() {
        assertActions(() -> {
            GameState g = started(100, 1000, 130, 1000);
            apply(g, ActionType.CALL, 0);
            apply(g, ActionType.CALL, 0);
            apply(g, ActionType.CHECK, 0);
            apply(g, ActionType.ALL_IN, 0);
            return g;
        }, new LegalActions(true, false, 30, null, new LegalActions.Range(130, 900), 900));
    }

    @Test
    void raiseMinimumAboveIntegerLimitIsOmitted() {
        GameState g = started(1_100_000_000, 1_200_000_000, 1_200_000_000);
        assertThat(g.legalActions().raise()).isNull();
        reject(g, ActionType.RAISE, 1_200_000_000);
    }

    @Test
    void noActionsWhenTheHandOrActorCannotPlay() {
        assertThat(game(10, 100, 100).legalActions()).isNull();
        GameState g = started(10, 100, 100);
        Player actor = g.getPlayers().get(g.getCurrentPlayer());
        actor.setFolded(true);
        assertThat(g.legalActions()).isNull();
        actor.setFolded(false);
        actor.setAllIn(true);
        assertThat(g.legalActions()).isNull();
        actor.setAllIn(false);
        actor.setStack(0);
        assertThat(g.legalActions()).isNull();
        g.setCurrentPlayer(-1);
        assertThat(g.legalActions()).isNull();
        g.setStatus(GameStatus.SHOWDOWN);
        assertThat(g.legalActions()).isNull();
    }

    private static GameState game(int bb, int... stacks) {
        return GameState.newStandaloneGame(
                Arrays.stream(stacks).mapToObj(stack -> new Player("player-" + stack, stack)).toList(),
                0, bb, new Random(1), OddChipRule.LOW_INDEX);
    }

    private static GameState started(int bb, int... stacks) {
        GameState g = game(bb, stacks);
        g.startHand(bb);
        return g;
    }

    private static GameState flop(int bigBlindPlayerStack) {
        GameState g = started(10, 100, bigBlindPlayerStack);
        apply(g, ActionType.CALL, 0);
        apply(g, ActionType.CHECK, 0);
        return g;
    }

    private static GameState startWithBigBlindAllInFromAnte(int smallBlindStack) {
        GameState g = game(10, 200, smallBlindStack, 5);
        g.setAnte(5);
        g.startHand(10);
        apply(g, ActionType.CHECK, 0);
        assertThat(g.getCurrentPlayer()).isEqualTo(1);
        return g;
    }

    private static GameState shortAllIn() {
        GameState g = started(10, 210, 210, 35);
        apply(g, ActionType.CALL, 0);
        apply(g, ActionType.CALL, 0);
        apply(g, ActionType.CHECK, 0);
        apply(g, ActionType.BET, 20);
        apply(g, ActionType.ALL_IN, 0);
        return g;
    }

    private static void assertActions(Supplier<GameState> state, LegalActions expected) {
        assertThat(state.get().legalActions()).isEqualTo(expected);
        apply(state.get(), ActionType.FOLD, 0);
        if (expected.check()) apply(state.get(), ActionType.CHECK, 0);
        else reject(state.get(), ActionType.CHECK, 0);
        if (expected.call() == null) {
            reject(state.get(), ActionType.CALL, 0);
        } else {
            apply(state.get(), ActionType.CALL, 0);
            apply(state.get(), ActionType.CALL, expected.call());
            reject(state.get(), ActionType.CALL, expected.call() + 1);
            reject(state.get(), ActionType.CALL, -1);
        }
        assertRange(state, ActionType.BET, expected.bet());
        assertRange(state, ActionType.RAISE, expected.raise());
        if (expected.allIn() == null) reject(state.get(), ActionType.ALL_IN, 0);
        else apply(state.get(), ActionType.ALL_IN, expected.allIn());
    }

    private static void assertRange(Supplier<GameState> state, ActionType type, LegalActions.Range range) {
        if (range == null) {
            reject(state.get(), type, state.get().getCurrentBet() + 100);
            return;
        }
        apply(state.get(), type, range.min());
        apply(state.get(), type, range.max());
        reject(state.get(), type, range.min() - 1);
        reject(state.get(), type, range.max() + 1);
    }

    private static void apply(GameState g, ActionType type, int amount) {
        g.applyAction(g.getCurrentPlayer(), Action.of(type, amount));
    }

    private static Object snapshot(GameState g) {
        return Arrays.asList(g.getStatus(), g.getStreet(), g.getCurrentPlayer(), g.getCurrentBet(),
                g.getPot(), g.isRaiseOpen(), g.getLastRaiseSize(), g.getActed().clone(),
                g.getPlayers().stream().map(Player::new).toList(), List.copyOf(g.getCommunity()));
    }

    private static void reject(GameState g, ActionType type, int amount) {
        var before = snapshot(g);
        assertThatThrownBy(() -> apply(g, type, amount)).isInstanceOf(IllegalArgumentException.class);
        assertThat(snapshot(g)).usingRecursiveComparison().isEqualTo(before);
    }
}
