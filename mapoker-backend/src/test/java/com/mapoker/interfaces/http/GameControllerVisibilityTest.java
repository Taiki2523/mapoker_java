package com.mapoker.interfaces.http;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.table.TableLifecycleService;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.auth.UserService;
import com.mapoker.application.table.TableRecord;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.hand.HandRank;
import com.mapoker.domain.hand.PreflopKind;
import java.time.Instant;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.infrastructure.config.GameProperties;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GameControllerVisibilityTest {

    @Test
    void authenticatedUserOnlySeesOwnHoleCards() {
        GameReadService gameRead = mock(GameReadService.class);
        GameLifecycleService gameLifecycle = mock(GameLifecycleService.class);
        GameActionService gameAction = mock(GameActionService.class);
        TableQueryService tableQueryService = mock(TableQueryService.class);
        TableLifecycleService tableLifecycleService = mock(TableLifecycleService.class);
        UserService userService = mock(UserService.class);
        GameController controller = new GameController(gameRead, gameLifecycle, gameAction, new GameProperties(OddChipRule.LOW_INDEX, "Player"), tableQueryService, tableLifecycleService, userService);

        GameState state = startedGame();
        when(gameRead.getGame("game-1")).thenReturn(state);
        var appAlice = new com.mapoker.application.auth.User(
                1L, "pub-alice", "alice", "0000", null, java.time.LocalDateTime.now());
        when(userService.getByPublicId("pub-alice")).thenReturn(appAlice);
        when(tableQueryService.findSeatIndexByPublicId("game-1", "pub-alice")).thenReturn(1);

        var response = controller.getGame(
                "game-1",
                0,
                "0",
                new User("pub-alice", "secret", List.of())
        );

        assertThat(response.players().get(0).hole()).isNull();
        assertThat(response.players().get(1).hole()).hasSize(2);
    }

    @Test
    void authenticatedUserCannotSpoofViewerIndexWithoutSeat() {
        GameReadService gameRead = mock(GameReadService.class);
        GameLifecycleService gameLifecycle = mock(GameLifecycleService.class);
        GameActionService gameAction = mock(GameActionService.class);
        TableQueryService tableQueryService = mock(TableQueryService.class);
        TableLifecycleService tableLifecycleService = mock(TableLifecycleService.class);
        UserService userService = mock(UserService.class);
        GameController controller = new GameController(gameRead, gameLifecycle, gameAction, new GameProperties(OddChipRule.LOW_INDEX, "Player"), tableQueryService, tableLifecycleService, userService);

        GameState state = startedGame();
        when(gameRead.getGame("game-1")).thenReturn(state);
        var appMallory = new com.mapoker.application.auth.User(
                2L, "pub-mallory", "mallory", "0000", null, java.time.LocalDateTime.now());
        when(userService.getByPublicId("pub-mallory")).thenReturn(appMallory);
        when(tableQueryService.findSeatIndexByPublicId("game-1", "pub-mallory")).thenReturn(null);

        var response = controller.getGame(
                "game-1",
                0,
                "0",
                new User("pub-mallory", "secret", List.of())
        );

        assertThat(response.players()).allSatisfy(player -> assertThat(player.hole()).isNull());
    }

    @Test
    void anonymousViewerCanUseExplicitViewerIndex() {
        GameReadService gameRead = mock(GameReadService.class);
        GameLifecycleService gameLifecycle = mock(GameLifecycleService.class);
        GameActionService gameAction = mock(GameActionService.class);
        TableQueryService tableQueryService = mock(TableQueryService.class);
        TableLifecycleService tableLifecycleService = mock(TableLifecycleService.class);
        GameController controller = new GameController(gameRead, gameLifecycle, gameAction, new GameProperties(OddChipRule.LOW_INDEX, "Player"), tableQueryService, tableLifecycleService, mock(UserService.class));

        GameState state = startedGame();
        when(gameRead.getGame("game-1")).thenReturn(state);

        var response = controller.getGame("game-1", 0, "0", null);

        assertThat(response.players().get(0).hole()).hasSize(2);
        assertThat(response.players().get(1).hole()).isNull();
    }

    @Test
    void failedIdentityLookupDoesNotFallBackToRequestedSeat() {
        GameReadService gameRead = mock(GameReadService.class);
        TableQueryService tables = mock(TableQueryService.class);
        when(gameRead.getGame("game-1")).thenReturn(startedGame());
        when(tables.findSeatIndexByPublicId("game-1", "pub-alice"))
                .thenThrow(new IllegalStateException("lookup unavailable"));
        GameController controller = new GameController(gameRead, mock(GameLifecycleService.class),
                mock(GameActionService.class), new GameProperties(OddChipRule.LOW_INDEX, "Player"),
                tables, mock(TableLifecycleService.class), mock(UserService.class));
        var response = controller.getGame("game-1", 0, "0", new User("pub-alice", "secret", List.of()));
        assertThat(response.players()).allSatisfy(player -> assertThat(player.hole()).isNull());
    }

    private GameController controllerFor(GameState state, String gameType) {
        GameReadService gameRead = mock(GameReadService.class);
        TableQueryService tables = mock(TableQueryService.class);
        when(gameRead.getGame("game-1")).thenReturn(state);
        when(tables.getTable("game-1")).thenReturn(new TableRecord(
                "game-1", "room", "t", gameType, 5, 10, 100, 1000, 6, List.of(), "public", "active",
                "game-1", Instant.now(), true, 0, false, null));
        return new GameController(gameRead, mock(GameLifecycleService.class), mock(GameActionService.class),
                new GameProperties(OddChipRule.LOW_INDEX, "Player"), tables,
                mock(TableLifecycleService.class), mock(UserService.class));
    }

    @Test
    void currentHandIsPreflopKindOnlyForViewer() {
        GameState state = startedGame();
        state.getPlayers().get(0).setHole(new Card[] {Card.parse("AS"), Card.parse("KS")});
        var response = controllerFor(state, "ring").getGame("game-1", 0, "0", null);

        var mine = response.players().get(0).currentHand();
        assertThat(mine).isNotNull();
        assertThat(mine.kind()).isEqualTo(PreflopKind.SUITED);
        assertThat(mine.ranks()).extracting(r -> r.getCode()).containsExactly("A", "K");
        assertThat(mine.rank()).isNull();
        assertThat(response.players().get(1).currentHand()).isNull();
    }

    @Test
    void currentHandUsesCommunityAfterFlop() {
        GameState state = startedGame();
        state.getPlayers().get(0).setHole(new Card[] {Card.parse("AS"), Card.parse("AD")});
        state.setCommunity(new java.util.ArrayList<>(List.of(Card.parse("AC"), Card.parse("5H"), Card.parse("9D"))));
        var response = controllerFor(state, "ring").getGame("game-1", 0, "0", null);

        var mine = response.players().get(0).currentHand();
        assertThat(mine.rank()).isEqualTo(HandRank.THREE_OF_A_KIND);
        assertThat(mine.kind()).isNull();
    }

    @Test
    void currentHandIsNullForSpectatorOrUnspecifiedViewer() {
        GameState state = startedGame();
        assertThat(controllerFor(state, "ring").getGame("game-1", 0, "1", null).players())
                .allSatisfy(p -> assertThat(p.currentHand()).isNull());
        assertThat(controllerFor(state, "ring").getGame("game-1", null, "0", null).players())
                .allSatisfy(p -> assertThat(p.currentHand()).isNull());
    }

    @Test
    void currentHandIsNullAfterFoldAndAtShowdown() {
        GameState folded = startedGame();
        folded.getPlayers().get(0).setFolded(true);
        assertThat(controllerFor(folded, "ring").getGame("game-1", 0, "0", null).players().get(0).currentHand())
                .isNull();

        GameState showdown = startedGame();
        showdown.setStatus(GameStatus.SHOWDOWN);
        assertThat(controllerFor(showdown, "ring").getGame("game-1", 0, "0", null).players())
                .allSatisfy(p -> assertThat(p.currentHand()).isNull());
        showdown.setStatus(GameStatus.FINISHED);
        assertThat(controllerFor(showdown, "ring").getGame("game-1", 0, "0", null).players())
                .allSatisfy(p -> assertThat(p.currentHand()).isNull());
    }

    @Test
    void currentHandIsNullOnOfflineTablesButHoleCardsRemain() {
        GameState state = startedGame();
        var response = controllerFor(state, "offline").getGame("game-1", 0, "0", null);
        assertThat(response.players().get(0).currentHand()).isNull();
        assertThat(response.players().get(0).hole()).hasSize(2);
    }

    @Test
    void currentHandSerializesWithoutUnusedFields() throws Exception {
        GameState state = startedGame();
        state.getPlayers().get(0).setHole(new Card[] {Card.parse("AS"), Card.parse("AD")});
        var response = controllerFor(state, "ring").getGame("game-1", 0, "0", null);
        String json = tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(response.players().get(0).currentHand());
        assertThat(json).isEqualTo("{\"kind\":\"pocket_pair\",\"ranks\":[\"A\",\"A\"]}");
    }

    private static GameState startedGame() {
        GameState game = GameState.newGame(
                List.of(new Player("p1", 100), new Player("p2", 100)),
                0,
                10,
                new Random(42),
                OddChipRule.LOW_INDEX
        );
        game.setId("game-1");
        game.startHand(10);
        return game;
    }
}
