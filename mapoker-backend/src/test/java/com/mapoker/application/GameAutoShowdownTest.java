package com.mapoker.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.mapoker.application.game.ActionRecord;
import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.history.HandHistoryService;
import com.mapoker.application.history.UserTableHistoryService;
import com.mapoker.application.table.TableStore;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.table.TableRecord;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import com.mapoker.infrastructure.persistence.InMemoryGameRepository;
import com.mapoker.infrastructure.persistence.InMemoryHandHistoryRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserTableHistoryRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** オンライン卓のショーダウン自動解決（#160）を検証する。Spring 不要。 */
class GameAutoShowdownTest {

    private static final List<GameLifecycleService.PlayerInput> TWO_PLAYERS = List.of(
            new GameLifecycleService.PlayerInput("alice", 1000),
            new GameLifecycleService.PlayerInput("bob", 1000));

    private InMemoryGameRepository repo;
    private GameReadService read;
    private InMemoryHandHistoryRepository historyRepo;
    private GameLifecycleService lifecycle;
    private GameActionService action;
    private TableQueryService tables;
    private GameEventPublisher publisher;
    private final List<GameStatus> publishedStatuses = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(value);
        return p;
    }

    private void build(InMemoryGameRepository repository, TableQueryService tableQuery) {
        repo = repository;
        tables = tableQuery;
        publisher = mock(GameEventPublisher.class);
        doAnswer(inv -> {
            publishedStatuses.add(inv.<GameState>getArgument(1).getStatus());
            return null;
        }).when(publisher).publishGameState(anyString(), any(GameState.class), any());
        historyRepo = new InMemoryHandHistoryRepository();
        var history = new HandHistoryService(historyRepo,
                new UserTableHistoryService(new InMemoryUserTableHistoryRepository()));
        read = new GameReadService(repo);
        TableStore tableStore = new TableStore();
        action = new GameActionService(repo, read, history, provider((TableMembershipService) null),
                provider(tableQuery), provider(publisher), tableStore);
        lifecycle = new GameLifecycleService(repo, read, provider(publisher), action, tableStore);
    }

    @BeforeEach
    void setUp() {
        build(new InMemoryGameRepository(), null);
    }

    private static TableRecord table(String id, String gameType) {
        return new TableRecord(id, "r", "t", gameType, 5, 10, 100, 1000, 6, List.of(), "public", "active", id,
                Instant.now(), true, 0, false, null);
    }

    private String newHand() {
        GameState created = lifecycle.createGame(TWO_PLAYERS, 1, 10, null, OddChipRule.LOW_INDEX);
        lifecycle.startHand(created.getId(), 10);
        return created.getId();
    }

    /** 最初のボタンは作成時に指定した1。SB=P1, BB=P0。リバーの最後のチェック直前まで進める（7 アクション）。 */
    private void playUntilLastAction(String id) {
        action.applyAction(id, 1, ActionType.CALL, 0);
        action.applyAction(id, 0, ActionType.CHECK, 0);
        action.applyAction(id, 0, ActionType.CHECK, 0);
        action.applyAction(id, 1, ActionType.CHECK, 0);
        action.applyAction(id, 0, ActionType.CHECK, 0);
        action.applyAction(id, 1, ActionType.CHECK, 0);
        action.applyAction(id, 0, ActionType.CHECK, 0);
    }

    private static int totalStack(GameState s) {
        return s.getPlayers().stream().mapToInt(p -> p.getStack()).sum();
    }

    @Test
    void lastActionResolvesShowdownInOnline() {
        String id = newHand();
        playUntilLastAction(id);
        assertThat(read.getGame(id).getStatus()).isEqualTo(GameStatus.IN_PROGRESS);

        GameState after = action.applyAction(id, 1, ActionType.CHECK, 0);

        assertThat(after.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(after.getLastShowdown()).isNotNull();
        assertThat(totalStack(after)).isEqualTo(2000);
        assertThat(after.getPot()).isZero();
        assertThat(publishedStatuses).doesNotContain(GameStatus.SHOWDOWN);
        assertThat(publishedStatuses.get(publishedStatuses.size() - 1)).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    void actionShowdownAndPayoutRowsAreRecordedOnceWithContiguousSeq() {
        String id = newHand();
        playUntilLastAction(id);
        action.applyAction(id, 1, ActionType.CHECK, 0);

        List<ActionRecord> rows = repo.findActionsByGameId(id);
        assertThat(rows).extracting(ActionRecord::seq)
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, rows.size()).boxed().toList());
        assertThat(rows.stream().filter(r -> r.actionType() == ActionType.SHOWDOWN)).isNotEmpty();
        assertThat(rows.stream().filter(r -> r.actionType() == ActionType.PAYOUT)).isNotEmpty();

        action.resolveShowdown(id);
        assertThat(repo.findActionsByGameId(id)).hasSameSizeAs(rows);
    }

    @Test
    void resolveShowdownIsIdempotentOnFinishedHand() {
        String id = newHand();
        playUntilLastAction(id);
        action.applyAction(id, 1, ActionType.CHECK, 0);
        GameState state = read.getGame(id);
        List<Integer> stacks = state.getPlayers().stream().map(p -> p.getStack()).toList();
        int rows = repo.findActionsByGameId(id).size();

        var first = action.resolveShowdown(id);
        var second = action.resolveShowdown(id);

        assertThat(second).isEqualTo(first).isEqualTo(state.getLastShowdown());
        assertThat(read.getGame(id).getPlayers().stream().map(p -> p.getStack()).toList()).isEqualTo(stacks);
        assertThat(repo.findActionsByGameId(id)).hasSize(rows);
    }

    @Test
    void allInRunoutResolvesInTheSameCall() {
        String id = newHand();
        action.applyAction(id, 1, ActionType.ALL_IN, 0);
        GameState after = action.applyAction(id, 0, ActionType.CALL, 0);

        assertThat(after.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(after.getCommunity()).hasSize(5);
        assertThat(after.getLastShowdown()).isNotNull();
        assertThat(totalStack(after)).isEqualTo(2000);
        assertThat(publishedStatuses).doesNotContain(GameStatus.SHOWDOWN);
    }

    @Test
    void standaloneBlindAllInResolvesDuringStartAndRecordsOnlyShowdownAndPayout() {
        var players = List.of(new GameLifecycleService.PlayerInput("sb", 5),
                new GameLifecycleService.PlayerInput("bb", 10));
        String id = lifecycle.createGame(players, 0, 10, 42L, OddChipRule.LOW_INDEX).getId();

        GameState after = lifecycle.startHand(id, 10);

        assertThat(after.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(read.getGame(id).getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(after.getCommunity()).hasSize(5);
        assertThat(after.getLastAction()).isNull();
        assertThat(totalStack(after)).isEqualTo(15);
        assertThat(repo.findActionsByGameId(id)).extracting(ActionRecord::actionType)
                .containsOnly(ActionType.SHOWDOWN, ActionType.PAYOUT);
        assertThat(historyRepo.findRecentByTableIds(List.of(id), 10)).hasSize(1);
        assertThat(publishedStatuses).containsExactly(GameStatus.FINISHED);
    }

    @Test
    void offlineBlindAllInWaitsForManualResultWithoutDealingCards() {
        var players = List.of(new GameLifecycleService.PlayerInput("sb", 5),
                new GameLifecycleService.PlayerInput("bb", 10));
        String id = lifecycle.createRingGame(players, 10, OddChipRule.LOW_INDEX).getId();

        GameState after = lifecycle.startHand(id, 10, false, true);

        assertThat(after.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(after.getCommunity()).isEmpty();
        assertThat(after.getPlayers()).allSatisfy(player -> assertThat(player.getHole()).containsOnlyNulls());
        assertThat(repo.findActionsByGameId(id)).isEmpty();
        assertThat(publishedStatuses).containsExactly(GameStatus.SHOWDOWN);
        action.resolveOfflineShowdown(id, List.of(0));
        assertThat(read.getGame(id).getStatus()).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    void foldWinStaysImmediateAndWritesNoShowdownRows() {
        String id = newHand();
        GameState after = action.applyAction(id, 1, ActionType.FOLD, 0);

        assertThat(after.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(after.isFoldWin()).isTrue();
        assertThat(repo.findActionsByGameId(id))
                .noneMatch(r -> r.actionType() == ActionType.SHOWDOWN || r.actionType() == ActionType.PAYOUT);
    }

    @Test
    void gameWithoutTableIsResolvedAutomatically() {
        TableQueryService noTable = mock(TableQueryService.class);
        when(noTable.getTable(anyString())).thenThrow(new java.util.NoSuchElementException("no table"));
        build(new InMemoryGameRepository(), noTable);
        String id = newHand();
        playUntilLastAction(id);

        assertThat(action.applyAction(id, 1, ActionType.CHECK, 0).getStatus()).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    void offlineTableStopsAtShowdownAndIsNotAutoResolved() {
        TableQueryService q = mock(TableQueryService.class);
        build(new InMemoryGameRepository(), q);
        String id = newHand();
        when(q.getTable(id)).thenReturn(table(id, "offline"));
        playUntilLastAction(id);

        GameState after = action.applyAction(id, 1, ActionType.CHECK, 0);

        assertThat(after.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(after.getLastShowdown()).isNull();
        assertThat(repo.findActionsByGameId(id)).noneMatch(r -> r.actionType() == ActionType.PAYOUT);
    }

    /** #174: オフライン卓は showdown で止まり、全員の勝敗宣言がそろった時点で finished になり配当が入る。 */
    @Test
    void offlineShowdownIsFinishedByManualDeclarationsWithPayouts() {
        TableQueryService q = mock(TableQueryService.class);
        build(new InMemoryGameRepository(), q);
        // 実際のオフライン卓と同じく、カードを配らずにハンドを開始する
        String id = lifecycle.createGame(TWO_PLAYERS, 1, 10, null, OddChipRule.LOW_INDEX).getId();
        when(q.getTable(id)).thenReturn(table(id, "offline"));
        lifecycle.startHand(id, 10, false, true);
        playUntilLastAction(id);
        action.applyAction(id, 1, ActionType.CHECK, 0);

        GameState stopped = read.getGame(id);
        assertThat(stopped.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(stopped.getCommunity()).isEmpty();
        assertThat(stopped.getPlayers()).allSatisfy(player -> assertThat(player.getHole()).containsOnlyNulls());
        assertThat(stopped.getPot()).isEqualTo(20);
        assertThat(stopped.getPlayers()).extracting(p -> p.getStack()).containsExactly(990, 990);

        // 1 人目の宣言だけでは確定しない
        assertThat(action.declareOfflineResult(id, 0, true)).isFalse();
        GameState pending = read.getGame(id);
        assertThat(pending.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(pending.getLastShowdown()).isNull();
        assertThat(pending.getPlayers()).extracting(p -> p.getStack()).containsExactly(990, 990);
        assertThat(repo.findActionsByGameId(id)).noneMatch(r -> r.actionType() == ActionType.PAYOUT);

        // 全員の宣言がそろうと確定する
        assertThat(action.declareOfflineResult(id, 1, false)).isTrue();
        GameState finished = read.getGame(id);
        assertThat(finished.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(finished.getPot()).isZero();
        assertThat(finished.getPlayers()).extracting(p -> p.getStack()).containsExactly(1010, 990);
        assertThat(finished.getLastShowdown()).isNotNull();
        assertThat(finished.getLastShowdown().winnerIndexes()).containsExactly(0);
        assertThat(repo.findActionsByGameId(id))
                .filteredOn(r -> r.actionType() == ActionType.PAYOUT)
                .extracting(ActionRecord::playerIndex, ActionRecord::amount)
                .containsExactly(tuple(0, 20));
        assertThat(publishedStatuses.get(publishedStatuses.size() - 1)).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    void handLeftInShowdownBeforeDeployCanStillBeResolved() {
        TableQueryService q = mock(TableQueryService.class);
        build(new InMemoryGameRepository(), q);
        String id = newHand();
        when(q.getTable(id)).thenReturn(table(id, "offline"));
        playUntilLastAction(id);
        action.applyAction(id, 1, ActionType.CHECK, 0);
        assertThat(read.getGame(id).getStatus()).isEqualTo(GameStatus.SHOWDOWN);

        var result = action.resolveShowdown(id);

        assertThat(result).isNotNull();
        assertThat(read.getGame(id).getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(totalStack(read.getGame(id))).isEqualTo(2000);
    }

    @Test
    void failureWhilePersistingLeavesNoResultRows() {
        InMemoryGameRepository failing = spy(new InMemoryGameRepository());
        build(failing, null);
        String id = newHand();
        playUntilLastAction(id);
        int before = failing.findActionsByGameId(id).size();
        doThrow(new IllegalStateException("db down")).when(failing).update(anyString(), any(GameState.class), anyList());

        GameState stored = read.getGame(id);
        List<Integer> stacksBefore = stacks(stored);
        int potBefore = stored.getPot();
        var streetBefore = stored.getStreet();
        var lastActionBefore = stored.getLastAction();

        assertThatThrownBy(() -> action.applyAction(id, 1, ActionType.CHECK, 0))
                .isInstanceOf(IllegalStateException.class);

        assertThat(failing.findActionsByGameId(id)).hasSize(before);
        GameState after = read.getGame(id);
        assertThat(after.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(after.getStreet()).isEqualTo(streetBefore);
        assertThat(stacks(after)).isEqualTo(stacksBefore);
        assertThat(after.getPot()).isEqualTo(potBefore).isPositive();
        assertThat(after.getLastShowdown()).isNull();
        assertThat(after.getLastAction()).isEqualTo(lastActionBefore);
        assertThat(after.getCurrentPlayer()).isEqualTo(1);
        assertThat(historyRepo.findRecentByTableIds(List.of(id), 10)).isEmpty();
    }

    @Test
    void readBeforeSaveCommitsDoesNotSeeResolution() {
        InMemoryGameRepository spied = spy(new InMemoryGameRepository());
        build(spied, null);
        String id = newHand();
        playUntilLastAction(id);
        List<Integer> stacksBefore = stacks(read.getGame(id));
        List<GameState> seenDuringSave = new ArrayList<>();
        doAnswer(inv -> {
            seenDuringSave.add(spied.findById(id).orElseThrow());
            return inv.callRealMethod();
        }).when(spied).update(anyString(), any(GameState.class), anyList());

        GameState after = action.applyAction(id, 1, ActionType.CHECK, 0);

        assertThat(after.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(seenDuringSave).singleElement().satisfies(seen -> {
            assertThat(seen.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
            assertThat(seen.getLastShowdown()).isNull();
            assertThat(stacks(seen)).isEqualTo(stacksBefore);
        });
        GameState committed = read.getGame(id);
        assertThat(committed.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(stacks(committed)).isEqualTo(stacks(after));
    }

    private static List<Integer> stacks(GameState s) {
        return s.getPlayers().stream().map(p -> p.getStack()).toList();
    }
}
