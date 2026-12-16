package com.mapoker;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.table.TableLifecycleService;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.ports.UserRepository;
import com.mapoker.application.history.UserTableHistoryService;
import com.mapoker.application.history.HandHistoryEntry;
import com.mapoker.application.history.HandHistoryEntry.PlayerSnapshot;
import com.mapoker.application.ports.GameRepository;
import com.mapoker.application.ports.HandHistoryRepository;
import com.mapoker.application.ports.UserTableHistoryRepository;
import com.mapoker.application.table.TableRecord;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.card.Rank;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.LastAction;
import com.mapoker.domain.game.Player;
import com.mapoker.domain.game.ShowdownResult;
import com.mapoker.domain.hand.HandRank;
import com.mapoker.domain.hand.HandValue;
import com.mapoker.domain.rules.Street;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.rules.ActionType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresPersistenceIntegrationTest extends CompatibilityTestSupport.Postgres {
    private static final String SOURCE = "compatibility-source";
    private static final String WRITTEN = "compatibility-written";
    private static final String USERNAME = "compatibility-player";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private GameRepository gameRepository;
    @Autowired private HandHistoryRepository handHistoryRepository;
    @Autowired private UserTableHistoryRepository userTableHistoryRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GameReadService gameService;
    @Autowired
    private GameLifecycleService gameLifecycle;
    @Autowired
    private GameActionService gameAction;

    @Autowired
    private TableLifecycleService tableLifecycleService;
    @Autowired
    private TableMembershipService tableMembershipService;

    @Autowired
    private UserTableHistoryService userTableHistoryService;

    @Test
    void persistsUsersAndGameLifecycleInPostgres() {
        var user = userRepository.createWithGoogle("alice", "0000", null);
        assertThat(user.id()).isPositive();
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.publicId()).isNotBlank();

        var game = gameLifecycle.createGame(
                List.of(
                        new GameLifecycleService.PlayerInput("p1", 100),
                        new GameLifecycleService.PlayerInput("p2", 100)
                ),
                0,
                10,
                42L,
                OddChipRule.LOW_INDEX
        );

        var waiting = gameService.getGame(game.getId());
        assertThat(waiting.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(waiting.getButtonIndex()).isZero();

        var started = tableLifecycleService.startHand(game.getId(), 10);
        assertThat(started.getButtonIndex()).isZero();
        assertThat(started.getPot()).isEqualTo(15);
        assertThat(gameService.getGame(game.getId()).getLastAction()).isNull();
        int actor = started.getCurrentPlayer();
        var nextState = gameAction.applyAction(game.getId(), actor, ActionType.CALL, 0);
        var reloaded = gameService.getGame(game.getId());

        assertThat(nextState.getStatus()).isIn(GameStatus.IN_PROGRESS, GameStatus.SHOWDOWN, GameStatus.FINISHED);
        assertThat(reloaded.getPlayers()).hasSize(2);
        assertThat(reloaded.getPlayers()).allSatisfy(player -> assertThat(player.getHole()).hasSize(2).doesNotContainNull());
        assertThat(gameService.getActions(game.getId())).hasSize(1);
        assertThat(reloaded.getLastAction()).isEqualTo(new LastAction(1, actor, ActionType.CALL, 5));
        gameAction.applyAction(game.getId(), reloaded.getCurrentPlayer(), ActionType.FOLD, 0);
        gameLifecycle.startHand(game.getId(), 10);
        assertThat(gameService.getGame(game.getId()).getLastAction()).isNull();
    }

    @Test
    void persistsUserTableHistoryInPostgres() {
        userRepository.createWithGoogle("history_alice", "0001", null);

        var created = tableLifecycleService.createRingTable(new TableLifecycleService.CreateRingTableInput(
                "History Table",
                3,
                10,
                "public",
                List.of("casual", "newbie")
        ));

        var joinResult = tableMembershipService.join(created.table().id(), "history_alice", 0);
        tableMembershipService.leave(created.table().id(), "history_alice", null);

        var history = userTableHistoryService.listRecent("history_alice", 10);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).tableName()).isEqualTo("History Table");
        assertThat(history.get(0).seatIndex()).isEqualTo(joinResult.assignedSeatIndex());
        assertThat(history.get(0).flags()).containsExactly("casual", "newbie");
        assertThat(history.get(0).active()).isFalse();
        assertThat(history.get(0).leftAt()).isNotNull();
    }

    @Test
    @Transactional
    @Sql("/compatibility/postgres-json.sql")
    void readsFixedGameJsonAndWritesEquivalentJson() {
        var deck = cards("AS", "TH", "KC", "QD", "2C", "3D", "4H", "5S", "9C", "8D");
        var community = cards("2C", "3D", "4H", "5S", "9C");
        var firstHole = cards("AS", "TH");
        var secondHole = cards("KC", "QD");
        var showdown = new ShowdownResult(List.of(0), new HandValue(HandRank.STRAIGHT, List.of(Rank.FIVE)),
                List.of(20, 0));
        var declarations = Map.of(0, true, 1, false);

        var read = gameRepository.findById(SOURCE).orElseThrow();
        assertThat(read.getDeck()).isEqualTo(deck);
        assertThat(read.getCommunity()).isEqualTo(community);
        assertThat(read.getActed()).containsExactly(true, false);
        assertThat(read.getPlayers()).hasSize(2);
        assertThat(read.getPlayers().get(0).getHole()).containsExactlyElementsOf(firstHole);
        assertThat(read.getPlayers().get(1).getHole()).containsExactlyElementsOf(secondHole);
        assertThat(read.getLastShowdown()).isEqualTo(showdown);
        assertThat(read.getShowdownDeclarations()).isEqualTo(declarations);

        var first = new Player("first", 90);
        first.setHole(firstHole.toArray(Card[]::new));
        var second = new Player("second", 90);
        second.setHole(secondHole.toArray(Card[]::new));
        var written = GameState.newGame(List.of(first, second), 0, 10, new Random(42), OddChipRule.LOW_INDEX);
        written.setId(WRITTEN);
        written.setStreet(Street.RIVER);
        written.setStatus(GameStatus.SHOWDOWN);
        written.setDeck(deck);
        written.setDeckPos(9);
        written.setCommunity(community);
        written.setActed(new boolean[]{true, false});
        written.setLastShowdown(showdown);
        written.setShowdownDeclarations(declarations);
        gameRepository.create(WRITTEN, written);

        String gameJson = """
                SELECT deck::text AS deck, community::text AS community, acted::text AS acted,
                       last_showdown::text AS last_showdown, showdown_declarations::text AS showdown_declarations
                FROM games WHERE id = ?
                """;
        String holeJson = "SELECT hole::text FROM players WHERE game_id = ? ORDER BY player_index";
        assertThat(jdbc.queryForMap(gameJson, WRITTEN)).isEqualTo(jdbc.queryForMap(gameJson, SOURCE));
        assertThat(jdbc.queryForList(holeJson, String.class, WRITTEN))
                .isEqualTo(jdbc.queryForList(holeJson, String.class, SOURCE));
    }

    @Test
    @Transactional
    @Sql("/compatibility/postgres-json.sql")
    void readsFixedHistoryJsonAndWritesEquivalentJson() {
        var players = List.of(new PlayerSnapshot("first", 0, 100, 110, false, List.of("??", "??")));
        var winners = List.of(0);
        var flags = List.of("casual", "newbie");
        var finished = Instant.parse("2026-01-02T03:04:05Z");

        var hands = handHistoryRepository.findRecentByTableIds(List.of(SOURCE), 10);
        assertThat(hands).singleElement().satisfies(hand -> {
            assertThat(hand.players()).isEqualTo(players);
            assertThat(hand.winners()).isEqualTo(winners);
        });
        var sessions = userTableHistoryRepository.findRecentByUsername(USERNAME, 10);
        assertThat(sessions).singleElement().satisfies(session -> assertThat(session.flags()).isEqualTo(flags));

        handHistoryRepository.save(new HandHistoryEntry(WRITTEN, "compatibility-written-hand",
                players, winners, 20, "river", finished));
        userTableHistoryRepository.recordJoin(USERNAME, new TableRecord(WRITTEN, "room", "Test Table", "ring",
                5, 10, 200, 1000, 2, flags, "public", "waiting", WRITTEN, finished, true, 0, false, null), 0);

        String handJson = """
                SELECT players::text AS players, winners::text AS winners FROM hand_history WHERE table_id = ?
                """;
        String flagJson = "SELECT flags::text FROM user_table_sessions WHERE username = ? AND table_id = ?";
        assertThat(jdbc.queryForMap(handJson, WRITTEN)).isEqualTo(jdbc.queryForMap(handJson, SOURCE));
        assertThat(jdbc.queryForObject(flagJson, String.class, USERNAME, WRITTEN))
                .isEqualTo(jdbc.queryForObject(flagJson, String.class, USERNAME, SOURCE));
    }

    private static List<Card> cards(String... codes) {
        return Arrays.stream(codes).map(Card::parse).toList();
    }
}
