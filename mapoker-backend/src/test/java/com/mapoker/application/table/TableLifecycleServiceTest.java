package com.mapoker.application.table;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.infrastructure.config.GameProperties;
import com.mapoker.infrastructure.config.WalletProperties;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import com.mapoker.infrastructure.persistence.InMemoryGameRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link TableLifecycleService} の単体テスト。
 *
 * <p>Spring を起動せず、InMemory リポジトリと実サービスを組み合わせる。
 * {@link GameActionService} はショーダウン自動解決にしか使われないため Mockito で置き換える。
 */
class TableLifecycleServiceTest {

    private static final GameProperties GAME_PROPS = new GameProperties(OddChipRule.LOW_INDEX, "Player");
    private static final WalletProperties WALLET_PROPS =
            new WalletProperties(10000, 1000, 24, 20, 100, List.of());

    private TableStore store;
    private GameReadService gameRead;
    private GameLifecycleService gameLifecycle;
    private TableLifecycleService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<GameEventPublisher> publisherProvider = mock(ObjectProvider.class);
        when(publisherProvider.getIfAvailable()).thenReturn(null);

        var gameRepo = new InMemoryGameRepository();
        store = new TableStore();
        gameRead = new GameReadService(gameRepo);
        gameLifecycle = new GameLifecycleService(
                gameRepo, gameRead, publisherProvider, mock(GameActionService.class), store);
        var queryService = new TableQueryService(store, gameRead, () -> false);
        service = new TableLifecycleService(store, queryService, gameLifecycle, gameRead, GAME_PROPS, WALLET_PROPS);
    }

    // ---- createRingTable ----

    @Test
    void createRingTableRejectsNonPositiveSmallBlind() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 2, 0, 10, "public", null);

        assertThatThrownBy(() -> service.createRingTable(input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("small blind must be positive");
    }

    @Test
    void createRingTableFallsBackToCasualWhenAllFlagsAreBlank() {
        var input = new TableLifecycleService.CreateRingTableInput(
                "T", 2, 5, 10, "public", Arrays.asList(" ", null, ""));

        TableRecord table = service.createRingTable(input).table();

        assertThat(table.flags()).containsExactly("casual");
    }

    @Test
    void createRingTableKeepsExplicitSmallBlindAndAnte() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 3, 4, 10, "PRIVATE", List.of("Deep"), 2);

        var result = service.createRingTable(input);

        assertThat(result.table().smallBlind()).isEqualTo(4);
        assertThat(result.table().bigBlind()).isEqualTo(10);
        assertThat(result.table().ante()).isEqualTo(2);
        assertThat(result.table().visibility()).isEqualTo("private");
        assertThat(result.table().flags()).containsExactly("deep");
        assertThat(result.table().status()).isEqualTo("inactive");
        assertThat(result.game().getAnte()).isEqualTo(2);
        assertThat(result.game().getPlayers()).hasSize(3);
        assertThat(store.lastEmptiedAt).containsKey(result.table().id());
    }

    // ---- createOfflineTable ----

    @Test
    void createOfflineTableRejectsInvalidPlayerCount() {
        assertThatThrownBy(() -> service.createOfflineTable(
                new TableLifecycleService.CreateOfflineTableInput("T", 1, 10, "public")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("player count");
        assertThatThrownBy(() -> service.createOfflineTable(
                new TableLifecycleService.CreateOfflineTableInput("T", 10, 10, "public")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("player count");
    }

    @Test
    void createOfflineTableRejectsNonPositiveBigBlind() {
        assertThatThrownBy(() -> service.createOfflineTable(
                new TableLifecycleService.CreateOfflineTableInput("T", 2, 0, "public")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("big blind must be positive");
    }

    @Test
    void createOfflineTableIssuesInviteCodeAndDerivesSmallBlind() {
        TableRecord table = service.createOfflineTable(
                new TableLifecycleService.CreateOfflineTableInput("Home", 4, 1, null)).table();

        assertThat(table.gameType()).isEqualTo("offline");
        assertThat(table.inviteCode()).matches("\\d{6}");
        assertThat(table.smallBlind()).isEqualTo(1);
        assertThat(table.flags()).containsExactly("casual");
        assertThat(table.visibility()).isEqualTo("public");
        assertThat(store.tableMembers.get(table.id())).isEmpty();
    }

    // ---- startHand ----

    @Test
    void startHandReturnsCurrentStateWhenHandAlreadyInProgress() {
        String id = seatedRingTable();
        GameState first = service.startHand(id, 10);
        int pot = first.getPot();
        int button = first.getButtonIndex();

        GameState again = service.startHand(id, 10);

        assertThat(again.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(again.getPot()).isEqualTo(pot);
        assertThat(again.getButtonIndex()).isEqualTo(button);
    }

    @Test
    void startHandDoesNotCountMembersWhoAreLeaving() {
        String id = service.createRingTable(
                new TableLifecycleService.CreateRingTableInput("T", 2, 10, "public", null)).table().id();
        store.getOrInitMembers(id).add(new TableMemberRecord("alice", 0, "now", false));
        store.getOrInitMembers(id).add(new TableMemberRecord("bob", 1, "now", true));
        gameLifecycle.setSeatStack(id, 0, 100);
        gameLifecycle.setSeatStack(id, 1, 100);

        assertThatThrownBy(() -> service.startHand(id, 10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("not enough players at the table");
    }

    @Test
    void startHandOnOfflineTableSkipsCardDeal() {
        String id = service.createOfflineTable(
                new TableLifecycleService.CreateOfflineTableInput("Home", 2, 10, "public")).table().id();
        seat(id);

        GameState state = service.startHand(id, 10);

        assertThat(state.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(state.getDeck()).isNull();
        for (Player p : state.getPlayers()) {
            assertThat(p.getHole()).allSatisfy(card -> assertThat(card).isNull());
        }
    }

    @Test
    void startHandOnRingTableDealsHoleCards() {
        String id = seatedRingTable();

        GameState state = service.startHand(id, 10);

        assertThat(state.getPlayers()).allSatisfy(p -> assertThat(p.getHole()).doesNotContainNull());
    }

    // ---- setStraddleIntent ----

    @Test
    void setStraddleIntentIsPersistedForNextHand() {
        String id = seatedRingTable();

        service.setStraddleIntent(id, true);
        assertThat(gameRead.getGame(id).isNextHandStraddle()).isTrue();

        service.setStraddleIntent(id, false);
        assertThat(gameRead.getGame(id).isNextHandStraddle()).isFalse();
    }

    // ---- removeStaleEmptyTables ----

    @Test
    void removeStaleEmptyTablesDeletesOnlyTablesEmptyForOverAnHour() {
        String stale = service.createRingTable(
                new TableLifecycleService.CreateRingTableInput("Old", 2, 10, "public", null)).table().id();
        String fresh = service.createRingTable(
                new TableLifecycleService.CreateRingTableInput("New", 2, 10, "public", null)).table().id();
        store.lastEmptiedAt.put(stale, Instant.now().minus(2, ChronoUnit.HOURS));

        service.removeStaleEmptyTables();

        assertThat(store.tables).doesNotContainKey(stale).containsKey(fresh);
        assertThat(store.tableMembers).doesNotContainKey(stale).containsKey(fresh);
        assertThat(store.lastEmptiedAt).doesNotContainKey(stale).containsKey(fresh);
        assertThat(store.deletedTableIds).containsExactly(stale);
    }

    // ---- helpers ----

    private String seatedRingTable() {
        String id = service.createRingTable(
                new TableLifecycleService.CreateRingTableInput("T", 2, 10, "public", null)).table().id();
        seat(id);
        return id;
    }

    private void seat(String id) {
        store.getOrInitMembers(id).add(new TableMemberRecord("alice", 0, "now"));
        store.getOrInitMembers(id).add(new TableMemberRecord("bob", 1, "now"));
        gameLifecycle.setSeatStack(id, 0, 100);
        gameLifecycle.setSeatStack(id, 1, 100);
    }
}
