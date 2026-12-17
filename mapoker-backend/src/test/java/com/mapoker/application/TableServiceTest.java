package com.mapoker.application;

import com.mapoker.application.auth.User;
import com.mapoker.application.auth.UserService;
import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.history.HandHistoryService;
import com.mapoker.application.history.UserTableHistoryService;
import com.mapoker.application.table.TableEventPublisher;
import com.mapoker.application.table.TableLifecycleService;
import com.mapoker.application.table.TableMemberRecord;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.table.TableStore;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.infrastructure.config.GameProperties;
import com.mapoker.infrastructure.config.WalletProperties;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import com.mapoker.infrastructure.messaging.WebSocketEventListener;
import com.mapoker.infrastructure.persistence.InMemoryGameRepository;
import com.mapoker.infrastructure.persistence.InMemoryHandHistoryRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserTableHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * TableService の単体テスト。
 *
 * <p>Spring を起動せず、InMemory 実装を直接注入する。
 * WalletService と GameEventPublisher は null を返す ObjectProvider で stub する
 * （コードが getIfAvailable()==null を許容しているため）。
 *
 * <p>table-join-bb 追加時に join() の変更が既存ケースを壊さないことを確認する基準テストとして機能する。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TableServiceTest {

    @Mock ObjectProvider<WalletService> walletProvider;
    @Mock ObjectProvider<GameEventPublisher> publisherProvider;
    @Mock ObjectProvider<TableMembershipService> membershipProvider;
    @Mock ObjectProvider<TableQueryService> queryProvider;
    @Mock ObjectProvider<UserService> userProvider;
    @Mock UserService userService;

    private TableStore store;
    private TableQueryService queryService;
    private GameLifecycleService gameLifecycle;
    private GameActionService gameAction;
    private GameReadService gameRead;
    private TableMembershipService membershipService;
    private TableLifecycleService lifecycleService;

    private static final GameProperties GAME_PROPS =
            new GameProperties(OddChipRule.LOW_INDEX, "Player");
    private static final WalletProperties WALLET_PROPS =
            new WalletProperties(10000, 1000, 24, 20, 100, List.of());

    /** デフォルトテーブル作成入力（2人・BB=10・public） */
    private static TableLifecycleService.CreateRingTableInput defaultInput() {
        return new TableLifecycleService.CreateRingTableInput("Test Table", 2, 10, "public", List.of("casual"));
    }

    @BeforeEach
    void setUp() {
        // ObjectProvider は常に null を返す（Wallet・Publisher 不要なテスト用）
        when(walletProvider.getIfAvailable()).thenReturn(null);
        when(publisherProvider.getIfAvailable()).thenReturn(null);
        when(membershipProvider.getIfAvailable()).thenReturn(null);
        when(queryProvider.getIfAvailable()).thenReturn(null);

        var gameRepo = new InMemoryGameRepository();
        var historyRepo = new InMemoryHandHistoryRepository();
        var userTableHistoryRepo = new InMemoryUserTableHistoryRepository();
        var userTableHistoryService = new UserTableHistoryService(userTableHistoryRepo);
        var handHistoryService = new HandHistoryService(historyRepo, userTableHistoryService);
        gameRead = new GameReadService(gameRepo);
        store = new TableStore();
        gameAction = new GameActionService(gameRepo, gameRead, handHistoryService, membershipProvider, queryProvider, publisherProvider, store);
        gameLifecycle = new GameLifecycleService(gameRepo, gameRead, publisherProvider, gameAction, store);

        var eventPublisher = new TableEventPublisher(publisherProvider, gameRead);
        queryService = new TableQueryService(store, gameRead, () -> false);
        membershipService = new TableMembershipService(store, queryService, eventPublisher, gameLifecycle,
                gameRead, GAME_PROPS, walletProvider, userTableHistoryService);
        lifecycleService = new TableLifecycleService(store, queryService, gameLifecycle, gameRead, GAME_PROPS, WALLET_PROPS);
    }

    // -----------------------------------------------------------------------
    // createRingTable — 正常系
    // -----------------------------------------------------------------------

    @Test
    void standaloneGameRequiresTwoActiveMembersOnceItHasARoster() {
        var players = List.of(new GameLifecycleService.PlayerInput("alice", 100),
                new GameLifecycleService.PlayerInput("bob", 100));
        String id = gameLifecycle.createGame(players, 0, 10, 42L, OddChipRule.LOW_INDEX).getId();
        var members = store.getOrInitMembers(id);
        members.add(new TableMemberRecord("alice", 0, "now", false, null, null, null));
        members.add(new TableMemberRecord("bob", 1, "now", true, null, null, null));

        assertThatThrownBy(() -> lifecycleService.startHand(id, 10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("not enough players at the table");

        members.set(1, new TableMemberRecord("bob", 1, "now", false, null, null, null));
        assertThat(lifecycleService.startHand(id, 10).getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    @Test
    void normalTableResolvesWhenBothBlindsAreAllInAtStart() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 1000);
        membershipService.join(table.id(), "bob", 1000);
        gameLifecycle.setSeatStack(table.id(), 0, 5);
        gameLifecycle.setSeatStack(table.id(), 1, 5);

        var state = lifecycleService.startHand(table.id(), 10);

        assertThat(state.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(state.getCommunity()).hasSize(5);
        assertThat(state.getLastShowdown()).isNotNull();
    }

    @Test
    void createTableReturnsTableWithCorrectProperties() {
        var result = lifecycleService.createRingTable(defaultInput());
        assertThat(result.table().name()).isEqualTo("Test Table");
        assertThat(result.table().bigBlind()).isEqualTo(10);
        assertThat(result.table().maxPlayers()).isEqualTo(2);
        assertThat(result.table().visibility()).isEqualTo("public");
        assertThat(result.table().flags()).containsExactly("casual");
        assertThat(result.table().id()).isNotBlank();
    }

    @Test
    void createTableAutoGeneratesNameWhenBlank() {
        var input = new TableLifecycleService.CreateRingTableInput(null, 2, 10, "public", null);
        var result = lifecycleService.createRingTable(input);
        assertThat(result.table().name()).isEqualTo("Guest-" + result.table().id().substring(0, 6));
    }

    @Test
    void createTableUsesGuestWhenCreatorNameContainsOnlyNonBreakingSpaces() {
        var input = new TableLifecycleService.CreateRingTableInput(
                null, 2, 5, 10, "public", null, 0, false, "\u00A0");
        var result = lifecycleService.createRingTable(input);
        assertThat(result.table().name()).isEqualTo("Guest-" + result.table().id().substring(0, 6));
    }

    @Test
    void createTableAutoGeneratesNameWhenTableNameContainsOnlyNonBreakingSpaces() {
        var input = new TableLifecycleService.CreateRingTableInput("\u00A0", 2, 10, "public", null);
        var result = lifecycleService.createRingTable(input);
        assertThat(result.table().name()).isEqualTo("Guest-" + result.table().id().substring(0, 6));
    }

    @Test
    void createTableNormalizesPrivateVisibility() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 2, 10, "private", null);
        assertThat(lifecycleService.createRingTable(input).table().visibility()).isEqualTo("private");
    }

    @Test
    void createTableDefaultsToPublicForUnknownVisibility() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 2, 10, null, null);
        assertThat(lifecycleService.createRingTable(input).table().visibility()).isEqualTo("public");
    }

    @Test
    void createTableDefaultsFlagsToCasualWhenNull() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 2, 10, "public", null);
        assertThat(lifecycleService.createRingTable(input).table().flags()).containsExactly("casual");
    }

    @Test
    void createTableNormalizesFlags() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 2, 10, "public", List.of("Newbie", "CASUAL", "casual"));
        var flags = lifecycleService.createRingTable(input).table().flags();
        // 大文字→小文字、重複除去
        assertThat(flags).containsExactlyInAnyOrder("newbie", "casual");
    }

    @Test
    void createTableMinBuyInIsBigBlindTimesMultiplier() {
        var result = lifecycleService.createRingTable(defaultInput());
        // minBuyinBbMultiplier=20, BB=10 → 200
        assertThat(result.table().minBuyIn()).isEqualTo(200);
    }

    // -----------------------------------------------------------------------
    // createRingTable — バリデーション
    // -----------------------------------------------------------------------

    @Test
    void createTableThrowsForPlayerCountTooSmall() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 1, 10, "public", null);
        assertThatThrownBy(() -> lifecycleService.createRingTable(input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("player count");
    }

    @Test
    void createTableThrowsForPlayerCountTooLarge() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 10, 10, "public", null);
        assertThatThrownBy(() -> lifecycleService.createRingTable(input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("player count");
    }

    @Test
    void createTableThrowsForZeroBigBlind() {
        var input = new TableLifecycleService.CreateRingTableInput("T", 2, 0, "public", null);
        assertThatThrownBy(() -> lifecycleService.createRingTable(input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("big blind");
    }

    // -----------------------------------------------------------------------
    // join — 正常系
    // -----------------------------------------------------------------------

    @Test
    void joinAssignsSeatToNewMember() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        var result = membershipService.join(table.id(), "alice", 0);
        assertThat(result.assignedSeatIndex()).isBetween(0, 1);
        assertThat(result.members()).hasSize(1);
        assertThat(result.members().get(0).name()).isEqualTo("alice");
    }

    @Test
    void joinTwoMembersFillsSeats() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 0);
        var result = membershipService.join(table.id(), "bob", 0);
        assertThat(result.members()).hasSize(2);
    }

    @Test
    void joinWithSameNameReturnsExistingSeat() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        var first = membershipService.join(table.id(), "alice", 0);
        var second = membershipService.join(table.id(), "alice", 0);
        assertThat(second.assignedSeatIndex()).isEqualTo(first.assignedSeatIndex());
        assertThat(second.members()).hasSize(1);
    }

    @Test
    void joinWithBlankNameUsesDefaultPlayerName() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        var result = membershipService.join(table.id(), "  ", 0);
        assertThat(result.members().get(0).name()).isEqualTo("Player");
    }

    @Test
    void joinWithNullNameUsesDefaultPlayerName() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        var result = membershipService.join(table.id(), null, 0);
        assertThat(result.members().get(0).name()).isEqualTo("Player");
    }

    // -----------------------------------------------------------------------
    // join — テーブル満席
    // -----------------------------------------------------------------------

    @Test
    void joinThrowsWhenTableFull() {
        var table = lifecycleService.createRingTable(defaultInput()).table(); // maxPlayers=2
        membershipService.join(table.id(), "alice", 0);
        membershipService.join(table.id(), "bob", 0);
        assertThatThrownBy(() -> membershipService.join(table.id(), "charlie", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("full");
    }

    // -----------------------------------------------------------------------
    // join — ハンド進行中は sittingOut=true で着席
    // -----------------------------------------------------------------------

    @Test
    void joinDuringActiveHandSetsSittingOut() {
        // 2人テーブルを作って先に2人入れてハンド開始、3人目を途中参加させる試みは
        // maxPlayers=2 で満席になるため、3人テーブルで確認する
        var input = new TableLifecycleService.CreateRingTableInput("T", 3, 10, "public", null);
        var table = lifecycleService.createRingTable(input).table();
        membershipService.join(table.id(), "alice", 1000);
        membershipService.join(table.id(), "bob", 1000);
        // ハンド開始（pot>0 → active）
        lifecycleService.startHand(table.id(), 10);

        // ハンド中に charlie が参加 → sittingOut=true でゲームに反映されているはず
        var result = membershipService.join(table.id(), "charlie", 0);
        assertThat(result.members()).hasSize(3);
        // sittingOut の確認はゲーム状態を直接見る
        var game = queryService.getTableGame(table.id());
        int charlieSeat = result.assignedSeatIndex();
        assertThat(game.getPlayers().get(charlieSeat).isSittingOut()).isTrue();
    }

    // -----------------------------------------------------------------------
    // leave — 正常系
    // -----------------------------------------------------------------------

    @Test
    void leaveRemovesMemberWhenHandNotActive() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 0);
        var result = membershipService.leave(table.id(), "alice", null);
        assertThat(result).isEmpty();
    }

    @Test
    void leaveUnknownNameIsNoOp() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 0);
        var result = membershipService.leave(table.id(), "nobody", null);
        assertThat(result).hasSize(1);
    }

    // -----------------------------------------------------------------------
    // leave — ハンド進行中は pendingLeave=true
    // -----------------------------------------------------------------------

    @Test
    void leaveDuringActiveHandSetsPendingLeave() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 1000);
        membershipService.join(table.id(), "bob", 1000);
        lifecycleService.startHand(table.id(), 10); // pot=15 → active

        var members = membershipService.leave(table.id(), "alice", null);
        var alice = members.stream().filter(m -> m.name().equals("alice")).findFirst().orElseThrow();
        assertThat(alice.pendingLeave()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void disconnectLeavesAuthenticatedSeatAfterGracePeriod(boolean handActive) {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        String publicId = "public-alice";
        membershipService.join(table.id(), "alice", 1000);
        membershipService.join(table.id(), "alice", 1000, "alice", null, publicId);
        if (handActive) {
            lifecycleService.startHand(table.id(), 10);
        }
        var membersBeforeDisconnect = queryService.getMembers(table.id());
        var guest = membersBeforeDisconnect.stream().filter(member -> member.publicId() == null)
                .findFirst().orElseThrow();

        when(membershipProvider.getIfAvailable()).thenReturn(membershipService);
        when(userProvider.getIfAvailable()).thenReturn(userService);
        when(userService.getByPublicId(publicId)).thenReturn(new User(1, publicId, "alice", "0001", null, null));
        var listener = new WebSocketEventListener(membershipProvider, userProvider);
        var scheduler = mock(ThreadPoolTaskScheduler.class);
        doReturn(mock(ScheduledFuture.class)).when(scheduler).schedule(any(Runnable.class), any(Instant.class));
        ReflectionTestUtils.setField(listener, "scheduler", scheduler);

        String sessionId = "session-1";
        var subscribe = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subscribe.setSessionId(sessionId);
        subscribe.setDestination("/topic/tables/" + table.id() + "/game");
        listener.handleSubscribe(new SessionSubscribeEvent(this,
                MessageBuilder.createMessage(new byte[0], subscribe.getMessageHeaders()), () -> publicId));
        var disconnect = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        disconnect.setSessionId(sessionId);
        listener.handleDisconnect(new SessionDisconnectEvent(this,
                MessageBuilder.createMessage(new byte[0], disconnect.getMessageHeaders()), sessionId, CloseStatus.NORMAL));

        var leaveTask = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).schedule(leaveTask.capture(), any(Instant.class));
        assertThat(queryService.getMembers(table.id())).isEqualTo(membersBeforeDisconnect);
        leaveTask.getValue().run();

        var membersAfterGracePeriod = queryService.getMembers(table.id());
        if (handActive) {
            assertThat(membersAfterGracePeriod).hasSize(2).contains(guest);
            assertThat(membersAfterGracePeriod).filteredOn(member -> publicId.equals(member.publicId()))
                    .singleElement().satisfies(member -> assertThat(member.pendingLeave()).isTrue());
        } else {
            assertThat(membersAfterGracePeriod).containsExactly(guest);
        }
    }

    // -----------------------------------------------------------------------
    // processPendingLeaves
    // -----------------------------------------------------------------------

    @Test
    void processPendingLeavesRemovesPendingMembers() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 1000);
        membershipService.join(table.id(), "bob", 1000);
        lifecycleService.startHand(table.id(), 10);  // hand active

        membershipService.leave(table.id(), "alice", null); // pendingLeave=true

        // ハンド終了を模倣してから processPendingLeaves を呼ぶ
        membershipService.processPendingLeaves(table.id());

        var members = queryService.getMembers(table.id());
        assertThat(members.stream().noneMatch(m -> m.name().equals("alice"))).isTrue();
        assertThat(members.stream().anyMatch(m -> m.name().equals("bob"))).isTrue();
    }

    @Test
    void actionEndingHandReturnsStateAfterPendingLeaveCashOut() {
        when(membershipProvider.getIfAvailable()).thenReturn(membershipService);
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 1000);
        int bobSeat = membershipService.join(table.id(), "bob", 1000).assignedSeatIndex();
        lifecycleService.startHand(table.id(), 10);
        membershipService.leave(table.id(), "bob", null);
        String gameId = queryService.getTable(table.id()).gameId();
        int current = gameRead.getGame(gameId).getCurrentPlayer();

        GameState response = gameAction.applyAction(gameId, current, ActionType.FOLD, 0);

        assertThat(response.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(response.getPlayers().get(bobSeat).getStack()).isZero();
        assertThat(gameRead.getGame(gameId).getPlayers().get(bobSeat).getStack()).isZero();
        assertThat(queryService.getMembers(table.id())).noneMatch(m -> m.name().equals("bob"));
    }

    @Test
    void processPendingLeavesKeepsNonPendingMembers() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        membershipService.join(table.id(), "alice", 1000);
        membershipService.join(table.id(), "bob", 1000);
        lifecycleService.startHand(table.id(), 10);

        // bob だけ pendingLeave
        membershipService.leave(table.id(), "bob", null);
        membershipService.processPendingLeaves(table.id());

        var members = queryService.getMembers(table.id());
        assertThat(members.stream().anyMatch(m -> m.name().equals("alice"))).isTrue();
        assertThat(members.stream().noneMatch(m -> m.name().equals("bob"))).isTrue();
    }

    @Test
    void processPendingLeavesOnEmptyTableIsNoOp() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        // 例外なく完了すればよい
        membershipService.processPendingLeaves(table.id());
        assertThat(queryService.getMembers(table.id())).isEmpty();
    }

    // -----------------------------------------------------------------------
    // findSeatIndex
    // -----------------------------------------------------------------------

    @Test
    void findSeatIndexReturnsCorrectIndex() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        var joinResult = membershipService.join(table.id(), "alice", 0);
        Integer found = queryService.findSeatIndex(table.id(), "alice");
        assertThat(found).isEqualTo(joinResult.assignedSeatIndex());
    }

    @Test
    void findSeatIndexReturnsNullForUnknownName() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        assertThat(queryService.findSeatIndex(table.id(), "nobody")).isNull();
    }

    @Test
    void findSeatIndexReturnsNullForBlankName() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        assertThat(queryService.findSeatIndex(table.id(), "  ")).isNull();
    }

    // -----------------------------------------------------------------------
    // getMembers / getTable
    // -----------------------------------------------------------------------

    @Test
    void getMembersReturnsEmptyListInitially() {
        var table = lifecycleService.createRingTable(defaultInput()).table();
        assertThat(queryService.getMembers(table.id())).isEmpty();
    }

    @Test
    void getTableReturnsCreatedTable() {
        var created = lifecycleService.createRingTable(defaultInput()).table();
        var fetched = queryService.getTable(created.id());
        assertThat(fetched.id()).isEqualTo(created.id());
        assertThat(fetched.name()).isEqualTo(created.name());
    }
}
