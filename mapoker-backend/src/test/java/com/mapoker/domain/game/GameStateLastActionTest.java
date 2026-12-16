package com.mapoker.domain.game;

import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.rules.Street;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class GameStateLastActionTest {
    @Test
    void reportsActualAmountsBeforeStreetChanges() {
        var game = start(100);
        assertAction(game, ActionType.CALL, 0, 5);
        assertAction(game, ActionType.CHECK, 0, 0);
        assertAction(game, ActionType.BET, 20, 20);
        assertAction(game, ActionType.RAISE, 50, 50);
        assertAction(game, ActionType.CALL, 0, 30);
        assertThat(game.getStreet()).isEqualTo(Street.TURN);
        assertAction(game, ActionType.FOLD, 0, 0);
    }

    @Test
    void reportsShortCallAndAllInIncludingPriorContribution() {
        assertAction(start(8), ActionType.CALL, 0, 3);
        assertAction(start(100), ActionType.ALL_IN, 0, 100);
    }

    @Test
    void startingHandClearsPreviousAction() {
        var game = start(100);
        int actor = game.getCurrentPlayer();
        assertAction(game, ActionType.FOLD, 0, 0);
        game.setLastAction(new LastAction(1, actor, ActionType.FOLD, 0));
        game.startHand(10);
        assertThat(game.getLastAction()).isNull();
    }

    private static GameState start(int smallBlindStack) {
        var game = GameState.newGame(List.of(new Player("p0", 100), new Player("p1", smallBlindStack)),
                0, 10, new Random(1), OddChipRule.LOW_INDEX);
        game.startHand(10);
        return game;
    }

    private static void assertAction(GameState game, ActionType type, int requested, int applied) {
        assertThat(game.applyAction(game.getCurrentPlayer(), Action.of(type, requested)))
                .isEqualTo(Action.of(type, applied));
    }
}
