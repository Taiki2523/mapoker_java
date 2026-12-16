package com.mapoker.interfaces.http.dto;

import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.rules.Street;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class GameResponseVisibilityTest {

    @Test
    void inProgressCardsBelongToTheViewer() {
        GameState game = startedGame();

        assertVisibleSeats(game, 0, false, 0);
        assertVisibleSeats(game, 1, false, 1);
        assertVisibleSeats(game, 0, true);
        assertVisibleSeats(game, null, false);
    }

    @Test
    void showdownAndNormalFinishRevealOnlyNonFoldedPlayers() {
        GameState game = startedGame();
        act(game, ActionType.FOLD);
        act(game, ActionType.ALL_IN);
        act(game, ActionType.CALL);

        assertThat(game.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(game.getStreet()).isEqualTo(Street.RIVER);
        assertThat(game.getCommunity()).hasSize(5);
        assertVisibleSeats(game, 0, false, 0, 1, 2);
        assertVisibleSeats(game, null, true, 1, 2);

        game.applyPayouts(game.resolveShowdown().payouts());

        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertVisibleSeats(game, 0, false, 0, 1, 2);
        assertVisibleSeats(game, null, true, 1, 2);
    }

    @Test
    void foldWinCardsBelongToTheirOwners() {
        GameState game = startedGame();
        act(game, ActionType.ALL_IN);
        act(game, ActionType.FOLD);
        act(game, ActionType.FOLD);

        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(game.isFoldWin()).isTrue();
        assertVisibleSeats(game, 0, false, 0);
        assertVisibleSeats(game, 1, false, 1);
        assertVisibleSeats(game, null, true);
        assertVisibleSeats(game, null, false);
    }

    @Test
    void allInCardsBelongToTheirOwnerWhileTwoPlayersCanBet() {
        GameState game = startedGame();
        act(game, ActionType.ALL_IN);

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertVisibleSeats(game, 0, false, 0);
        assertVisibleSeats(game, 1, false, 1);
        assertVisibleSeats(game, null, true);
        assertVisibleSeats(game, null, false);
    }

    @Test
    void remainingActorWhoStillFacesTheBetKeepsAllInCardsWithTheirOwner() {
        GameState game = startedGame();
        act(game, ActionType.ALL_IN);
        act(game, ActionType.FOLD);

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertVisibleSeats(game, null, false);
        assertVisibleSeats(game, null, true);
        assertVisibleSeats(game, 0, false, 0);
        assertVisibleSeats(game, 2, false, 2);
    }

    @Test
    void allInBlindsAllowBothPlayersCardsToBePublic() {
        GameState game = GameState.newGame(
                List.of(new Player("p0", 5), new Player("p1", 5)),
                0, 10, new Random(42), OddChipRule.LOW_INDEX);
        game.startHand(10);

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertVisibleSeats(game, null, false, 0, 1);
    }

    @Test
    void allInRunoutReachesShowdownWithTheFullBoard() {
        GameState game = startedGame();
        act(game, ActionType.ALL_IN);
        act(game, ActionType.CALL);
        act(game, ActionType.CALL);

        assertThat(game.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(game.getStreet()).isEqualTo(Street.RIVER);
        assertThat(game.getCommunity()).hasSize(5);
        assertVisibleSeats(game, null, false, 0, 1, 2);
    }

    private static GameState startedGame() {
        GameState game = GameState.newGame(
                List.of(new Player("p0", 100), new Player("p1", 100), new Player("p2", 100)),
                2, 10, new Random(42), OddChipRule.LOW_INDEX);
        game.startHand(10);
        return game;
    }

    private static void act(GameState game, ActionType type) {
        game.applyAction(game.getCurrentPlayer(), Action.of(type, 0));
    }

    private static void assertVisibleSeats(
            GameState game, Integer viewerIndex, boolean spectator, Integer... expectedSeats) {
        var players = GameResponse.from(game, viewerIndex, spectator).players();
        assertThat(IntStream.range(0, players.size())
                .filter(i -> players.get(i).hole() != null)
                .boxed()
                .toList()).containsExactly(expectedSeats);
        for (int seat : expectedSeats) {
            assertThat(players.get(seat).hole()).containsExactly(game.getPlayers().get(seat).getHole());
        }
    }
}
