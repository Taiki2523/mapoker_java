package com.mapoker.application.table;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.history.UserTableHistoryService;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.ShowdownResult;
import com.mapoker.domain.rules.Street;
import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.infrastructure.config.GameProperties;
import com.mapoker.infrastructure.config.WalletProperties;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import com.mapoker.infrastructure.persistence.InMemoryGameRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserTableHistoryRepository;
import com.mapoker.interfaces.http.dto.GameResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 着席・退席の識別子、バイイン検証、再 join の整合性を確認する。
 * 最小バイイン 200、最大バイイン 1000（BB=10）。
 */
class MembershipConsistencyTest {

    private TableStore store;
    private GameLifecycleService gameLifecycle;
    private GameReadService gameRead;
    private InMemoryGameRepository gameRepo;
    private TableMembershipService service;
    private WalletService wallet;
    private String tableId;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        ObjectProvider<GameEventPublisher> publisher = mock(ObjectProvider.class);
        ObjectProvider<WalletService> walletProvider = mock(ObjectProvider.class);
        wallet = mock(WalletService.class);
        when(walletProvider.getIfAvailable()).thenReturn(wallet);

        gameRepo = new InMemoryGameRepository();
        gameRead = new GameReadService(gameRepo);
        store = new TableStore();
        gameLifecycle = new GameLifecycleService(gameRepo, gameRead, publisher, mock(GameActionService.class), store);
        var events = new TableEventPublisher(publisher, gameRead);
        var query = new TableQueryService(store, gameRead, () -> false);
        var props = new GameProperties(OddChipRule.LOW_INDEX, "Player");
        service = new TableMembershipService(store, query, events, gameLifecycle, gameRead, props,
                walletProvider, new UserTableHistoryService(new InMemoryUserTableHistoryRepository()));
        var lifecycle = new TableLifecycleService(store, query, gameLifecycle, gameRead, props,
                new WalletProperties(10000, 1000, 24, 20, 100, List.of()));
        tableId = lifecycle.createRingTable(new TableLifecycleService.CreateRingTableInput(
                "T", 4, 10, "public", List.of("casual"))).table().id();
    }

    private int stackOf(int seat) {
        return gameLifecycle.getSeatStack(store.tables.get(tableId).gameId(), seat);
    }

    /** カードを配らないオフライン進行でも使えるよう、current_hand を含めずに can_rebuy を得る。 */
    private boolean canRebuy(String gameId, int seat) {
        return GameResponse.from(gameRead.getGame(gameId), seat, false, -1, false).canRebuy();
    }

    // --- 本人識別 -------------------------------------------------------

    @Test
    void guestJoinDoesNotReuseSeatOfAuthenticatedMember() {
        int owned = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();

        int guest = service.join(tableId, "alice", 500).assignedSeatIndex();

        assertThat(guest).isNotEqualTo(owned);
        assertThat(store.getOrInitMembers(tableId)).hasSize(2);
        assertThat(store.getOrInitMembers(tableId))
                .filteredOn(m -> "pid-1".equals(m.publicId())).hasSize(1);
    }

    @Test
    void authenticatedMembersWithSameNameKeepSeparateSeats() {
        int first = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();
        int second = service.join(tableId, "alice", 500, "alice#0002", null, "pid-2").assignedSeatIndex();

        assertThat(second).isNotEqualTo(first);
        assertThat(store.getOrInitMembers(tableId)).hasSize(2);
    }

    @Test
    void guestLeaveDoesNotRemoveAuthenticatedMember() {
        service.join(tableId, "alice", 500, "alice#0001", null, "pid-1");

        var members = service.leave(tableId, "alice", null);

        assertThat(members).hasSize(1);
        assertThat(members.get(0).publicId()).isEqualTo("pid-1");
        assertThat(stackOf(members.get(0).seatIndex())).isEqualTo(500);
    }

    @Test
    void guestLeaveRequiresName() {
        int seat = service.join(tableId, "alice", 500).assignedSeatIndex();

        assertThat(service.leave(tableId, null, seat)).hasSize(1);
        assertThat(service.leave(tableId, " ", seat)).hasSize(1);
        assertThat(stackOf(seat)).isEqualTo(500);

        assertThat(service.leave(tableId, "alice", seat)).isEmpty();
    }

    @Test
    void reconnectKeepsIdentityFields() {
        int seat = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();

        service.join(tableId, "alice", 0, "alice#0001", "avatar-url", "pid-1");

        var member = store.getOrInitMembers(tableId).get(0);
        assertThat(member.seatIndex()).isEqualTo(seat);
        assertThat(member.publicId()).isEqualTo("pid-1");
    }

    // --- 再 join の冪等性 --------------------------------------------------

    @Test
    void rejoinWithoutBuyInKeepsStackAndDoesNotCashOut() {
        int seat = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();

        service.join(tableId, "alice", 0, "alice#0001", null, "pid-1");
        service.join(tableId, "alice", 0, "alice#0001", null, "pid-1");

        assertThat(stackOf(seat)).isEqualTo(500);
        verify(wallet, never()).cashOut(anyString(), anyString(), anyInt());
    }

    @Test
    void rejoinWithPositiveBuyInKeepsPositiveStackAndDoesNotMoveFunds() {
        int seat = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();

        var result = service.join(tableId, "alice", 700, "alice#0001", null, "pid-1");

        assertThat(result.assignedSeatIndex()).isEqualTo(seat);
        assertThat(stackOf(seat)).isEqualTo(500);
        verify(wallet).buyIn("pid-1", tableId, 500);
        verifyNoMoreInteractions(wallet);
    }

    @Test
    void rejoinDuringHandKeepsStackAndCancelsPendingLeave() {
        int seat = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();
        service.join(tableId, "bob", 500);
        gameLifecycle.startHand(store.tables.get(tableId).gameId(), 10);
        int stack = stackOf(seat);
        assertThat(stack).isPositive();
        assertThat(service.leave(tableId, "alice", null, "pid-1"))
                .anyMatch(member -> member.seatIndex() == seat && member.pendingLeave());

        var result = service.join(tableId, "alice", 700, "alice#0001", null, "pid-1");

        assertThat(result.assignedSeatIndex()).isEqualTo(seat);
        assertThat(result.members()).anyMatch(member -> member.seatIndex() == seat && !member.pendingLeave());
        assertThat(stackOf(seat)).isEqualTo(stack);
        verify(wallet).buyIn("pid-1", tableId, 500);
        verifyNoMoreInteractions(wallet);
    }

    @Test
    void canStartNextHandAfterMidHandJoinAndPendingLeave() {
        service.join(tableId, "alice", 500);
        int leavingSeat = service.join(tableId, "bob", 500).assignedSeatIndex();
        String gameId = store.tables.get(tableId).gameId();
        gameLifecycle.startHand(gameId, 10);
        int joiningSeat = service.join(tableId, "carol", 500).assignedSeatIndex();
        var game = gameRead.getGame(gameId);
        assertThat(game.getPlayers().get(joiningSeat).isSittingOut()).isTrue();
        assertThat(service.leave(tableId, "bob", null))
                .anyMatch(member -> member.seatIndex() == leavingSeat && member.pendingLeave());

        game = gameRead.getGame(gameId);
        game.applyAction(game.getCurrentPlayer(), Action.of(ActionType.FOLD, 0));
        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);
        gameRepo.update(gameId, game);
        service.processPendingLeaves(tableId);

        assertThat(stackOf(leavingSeat)).isZero();
        assertThat(gameRead.getGame(gameId).canStartHand()).isTrue();
    }

    // --- ゲストの退席（ウォレットなしのキャッシュアウト） ----------------------
    // PostgreSQL のウォレットは publicId を UUID として扱い、ゲスト名を渡すと失敗する。
    // その失敗を模して、ゲスト名での cashOut を例外にする。

    private void rejectGuestCashOut(String guestName) {
        doThrow(new IllegalArgumentException("invalid UUID"))
                .when(wallet)
                .cashOut(eq(guestName), anyString(), anyInt());
    }

    @Test
    void guestImmediateLeaveClearsStackWithoutWalletCashOut() {
        rejectGuestCashOut("bob");
        int seat = service.join(tableId, "bob", 500).assignedSeatIndex();

        assertThat(service.leave(tableId, "bob", seat)).isEmpty();

        assertThat(stackOf(seat)).isZero();
        verify(wallet, never()).cashOut(anyString(), anyString(), anyInt());
    }

    @Test
    void guestDeferredLeaveClearsStackWithoutWalletCashOut() {
        rejectGuestCashOut("bob");
        service.join(tableId, "alice", 500, "alice#0001", null, "pid-1");
        int leavingSeat = service.join(tableId, "bob", 500).assignedSeatIndex();
        String gameId = store.tables.get(tableId).gameId();
        gameLifecycle.startHand(gameId, 10);
        assertThat(service.leave(tableId, "bob", leavingSeat))
                .anyMatch(member -> member.seatIndex() == leavingSeat && member.pendingLeave());

        var game = gameRead.getGame(gameId);
        game.applyAction(game.getCurrentPlayer(), Action.of(ActionType.FOLD, 0));
        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);
        gameRepo.update(gameId, game);
        service.processPendingLeaves(tableId);

        assertThat(store.getOrInitMembers(tableId)).noneMatch(member -> member.seatIndex() == leavingSeat);
        assertThat(stackOf(leavingSeat)).isZero();
        verify(wallet, never()).cashOut(eq("bob"), anyString(), anyInt());
    }

    @Test
    void authenticatedImmediateLeaveCashesOutByPublicId() {
        int seat = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();

        assertThat(service.leave(tableId, "alice", null, "pid-1")).isEmpty();

        assertThat(stackOf(seat)).isZero();
        verify(wallet).cashOut("pid-1", store.tables.get(tableId).gameId(), 500);
    }

    @Test
    void rejoinWithPositiveBuyInRefillsEmptyStack() {
        int seat = service.join(tableId, "alice", 0, "alice#0001", null, "pid-1").assignedSeatIndex();

        var result = service.join(tableId, "alice", 700, "alice#0001", null, "pid-1");

        assertThat(result.assignedSeatIndex()).isEqualTo(seat);
        assertThat(stackOf(seat)).isEqualTo(700);
        verify(wallet).rebuy("pid-1", tableId, 700);
        verifyNoMoreInteractions(wallet);
    }

    @Test
    void allInSeatCannotRebuyUntilHandEnds() {
        int alice = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();
        int bob = service.join(tableId, "bob", 1000).assignedSeatIndex();
        service.join(tableId, "carol", 1000);
        String gameId = store.tables.get(tableId).gameId();
        var game = gameLifecycle.startHand(gameId, 10, false, true);
        while (game.getStreet() == Street.PREFLOP) {
            int current = game.getCurrentPlayer();
            game.applyAction(current, current == alice
                    ? Action.of(ActionType.RAISE, 500) : Action.of(ActionType.CALL, 0));
        }
        gameRepo.update(gameId, game);
        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.getPlayers().get(alice).isAllIn()).isTrue();
        assertThat(stackOf(alice)).isZero();

        var result = service.join(tableId, "alice", 700, "alice#0001", null, "pid-1");

        assertThat(result.assignedSeatIndex()).isEqualTo(alice);
        assertThat(stackOf(alice)).isZero();
        assertThat(canRebuy(gameId, alice)).isFalse();

        game = gameRead.getGame(gameId);
        while (game.getStatus() == GameStatus.IN_PROGRESS) {
            game.applyAction(game.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
        }
        gameRepo.update(gameId, game);
        assertThat(game.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        service.join(tableId, "alice", 700, "alice#0001", null, "pid-1");
        assertThat(stackOf(alice)).isZero();
        assertThat(canRebuy(gameId, alice)).isFalse();
        verify(wallet).buyIn("pid-1", tableId, 500);
        verifyNoMoreInteractions(wallet);

        game = gameRead.getGame(gameId);
        ShowdownResult showdown = game.resolveShowdownManual(List.of(bob));
        game.applyPayouts(showdown.payouts());
        gameRepo.update(gameId, game);
        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(stackOf(alice)).isZero();
        assertThat(canRebuy(gameId, alice)).isTrue();

        service.join(tableId, "alice", 700, "alice#0001", null, "pid-1");

        assertThat(stackOf(alice)).isEqualTo(700);
        verify(wallet).rebuy("pid-1", tableId, 700);
        verifyNoMoreInteractions(wallet);
    }

    @Test
    void emptySeatOutsideHandCanRebuyDuringHand() {
        service.join(tableId, "alice", 500);
        service.join(tableId, "bob", 500);
        int dave = service.join(tableId, "dave", 0, "dave#0001", null, "pid-4").assignedSeatIndex();
        String gameId = store.tables.get(tableId).gameId();
        var game = gameLifecycle.startHand(gameId, 10);
        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(canRebuy(gameId, dave)).isTrue();

        service.join(tableId, "dave", 700, "dave#0001", null, "pid-4");

        assertThat(stackOf(dave)).isEqualTo(700);
        assertThat(game.getPlayers().get(dave).isFolded()).isTrue();
        verify(wallet).rebuy("pid-4", tableId, 700);
    }

    @Test
    void rejoinWithGuestNameWithoutBuyInKeepsStack() {
        int seat = service.join(tableId, "bob", 500).assignedSeatIndex();

        service.join(tableId, "bob", 0);

        assertThat(stackOf(seat)).isEqualTo(500);
    }

    @Test
    void rejoinWithOutOfRangeBuyInIsRejectedBeforeAnyFundsMove() {
        int seat = service.join(tableId, "alice", 500, "alice#0001", null, "pid-1").assignedSeatIndex();

        assertThatThrownBy(() -> service.join(tableId, "alice", 5, "alice#0001", null, "pid-1"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(stackOf(seat)).isEqualTo(500);
        verify(wallet, never()).cashOut(anyString(), anyString(), anyInt());
    }

    // --- バイイン範囲 ------------------------------------------------------

    @Test
    void buyInRangeIsEnforcedForGuestWithoutPublicId() {
        assertThatThrownBy(() -> service.join(tableId, "carol", 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.join(tableId, "carol", 999_999))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.getOrInitMembers(tableId)).isEmpty();
    }

    @Test
    void buyInRangeIsEnforcedWithoutWalletService() {
        @SuppressWarnings("unchecked")
        ObjectProvider<WalletService> none = mock(ObjectProvider.class);
        when(none.getIfAvailable()).thenReturn(null);
        var props = new GameProperties(OddChipRule.LOW_INDEX, "Player");
        @SuppressWarnings("unchecked")
        ObjectProvider<GameEventPublisher> publisher = mock(ObjectProvider.class);
        var noWallet = new TableMembershipService(store, new TableQueryService(store, gameRead, () -> false),
                new TableEventPublisher(publisher, gameRead), gameLifecycle, gameRead, props, none,
                new UserTableHistoryService(new InMemoryUserTableHistoryRepository()));

        assertThatThrownBy(() -> noWallet.join(tableId, "dave", 1, "dave", null, "pid-3"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void zeroBuyInStillAllowedForSeatReservation() {
        int seat = service.join(tableId, "erin", 0).assignedSeatIndex();

        assertThat(stackOf(seat)).isZero();
    }

    // --- leave の席指定 ----------------------------------------------------

    @Test
    void guestLeaveWithSeatIndexRequiresMatchingSeat() {
        int seat = service.join(tableId, "frank", 500).assignedSeatIndex();
        int other = (seat + 1) % 4;

        var untouched = service.leave(tableId, "frank", other);
        assertThat(untouched).hasSize(1);

        var removed = service.leave(tableId, "frank", seat);
        assertThat(removed).isEmpty();
    }
}
