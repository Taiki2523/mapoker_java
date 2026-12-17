package com.mapoker.application.table;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.history.UserTableHistoryService;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.infrastructure.config.GameProperties;
import com.mapoker.infrastructure.config.WalletProperties;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import com.mapoker.infrastructure.persistence.InMemoryGameRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserTableHistoryRepository;
import com.mapoker.interfaces.http.dto.GameResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** 離席でゲーム状態も再配信され、can_start_hand が在席数を反映することを確認する（#161）。 */
class LeavePublishesGameStateTest {

    private GameEventPublisher publisher;
    private TableStore store;
    private TableMembershipService membership;
    private TableLifecycleService lifecycle;
    private GameReadService gameRead;
    private InMemoryGameRepository gameRepo;
    private String tableId;
    private String gameId;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        publisher = mock(GameEventPublisher.class);
        ObjectProvider<GameEventPublisher> publisherProvider = mock(ObjectProvider.class);
        when(publisherProvider.getIfAvailable()).thenReturn(publisher);
        ObjectProvider<WalletService> walletProvider = mock(ObjectProvider.class);
        when(walletProvider.getIfAvailable()).thenReturn(mock(WalletService.class));

        gameRepo = new InMemoryGameRepository();
        gameRead = new GameReadService(gameRepo);
        store = new TableStore();
        var gameLifecycle = new GameLifecycleService(gameRepo, gameRead, publisherProvider, mock(GameActionService.class), store);
        var events = new TableEventPublisher(publisherProvider, gameRead);
        var query = new TableQueryService(store, gameRead, () -> false);
        var props = new GameProperties(OddChipRule.LOW_INDEX, "Player");
        membership = new TableMembershipService(store, query, events, gameLifecycle, gameRead, props,
                walletProvider, new UserTableHistoryService(new InMemoryUserTableHistoryRepository()));
        lifecycle = new TableLifecycleService(store, query, gameLifecycle, gameRead, props,
                new WalletProperties(10000, 1000, 24, 20, 100, List.of()));
        var created = lifecycle.createRingTable(new TableLifecycleService.CreateRingTableInput(
                "T", 4, 10, "public", List.of("casual"))).table();
        tableId = created.id();
        gameId = created.gameId();
    }

    private int seated() {
        return (int) store.getOrInitMembers(tableId).stream().filter(m -> !m.pendingLeave()).count();
    }

    @Test
    void immediateLeaveRepublishesGameStateAfterMembers() {
        membership.join(tableId, "alice", 500);
        membership.join(tableId, "bob", 500);
        clearInvocations(publisher);

        membership.leave(tableId, "bob", null);

        var order = inOrder(publisher);
        order.verify(publisher).publishMembers(eq(tableId), any());
        order.verify(publisher).publishGameState(eq(tableId), any(GameState.class));
        // 退室後の在席は 1 人。配信されるゲーム状態の can_start_hand は false になる
        assertThat(seated()).isEqualTo(1);
        GameState state = gameRead.getGame(gameId);
        assertThat(GameResponse.from(state, null, false, seated()).canStartHand()).isFalse();
    }

    @Test
    void positiveStackLeaveDuringHandIsPendingAndRepublishesGameState() {
        membership.join(tableId, "alice", 500);
        membership.join(tableId, "bob", 500);
        lifecycle.startHand(tableId, 10);
        clearInvocations(publisher);

        membership.leave(tableId, "bob", null);

        verify(publisher).publishMembers(eq(tableId), any());
        ArgumentCaptor<GameState> captor = ArgumentCaptor.forClass(GameState.class);
        verify(publisher).publishGameState(eq(tableId), captor.capture());
        assertThat(store.getOrInitMembers(tableId)).anySatisfy(member -> {
            assertThat(member.name()).isEqualTo("bob");
            assertThat(member.pendingLeave()).isTrue();
        });
        // 離席予定者は在席に数えない
        assertThat(seated()).isEqualTo(1);
    }

    @Test
    void bustedSeatLeavesImmediatelyDuringHand() {
        membership.join(tableId, "alice", 500);
        membership.join(tableId, "bob", 500);
        int seatIndex = membership.join(tableId, "carol", 500).assignedSeatIndex();
        GameState busted = gameRead.getGame(gameId);
        busted.getPlayers().get(seatIndex).setStack(0);
        gameRepo.update(gameId, busted);
        lifecycle.startHand(tableId, 10);
        clearInvocations(publisher);

        var remaining = membership.leave(tableId, "carol", null);

        assertThat(remaining).extracting(TableMemberRecord::name)
                .containsExactlyInAnyOrder("alice", "bob");
        assertThat(store.getOrInitMembers(tableId)).containsExactlyElementsOf(remaining);
        var order = inOrder(publisher);
        order.verify(publisher).publishMembers(eq(tableId), any());
        order.verify(publisher).publishGameState(eq(tableId), any(GameState.class));
    }

    @ParameterizedTest
    @CsvSource({"false, 10, 10", "false, 0, 0", "true, 0, 10"})
    void zeroStackLeaveDuringHandIsPendingIfUnfoldedOrContributed(
            boolean folded, int contributed, int totalContrib) {
        membership.join(tableId, "alice", 500);
        membership.join(tableId, "bob", 500);
        int seatIndex = membership.join(tableId, "carol", 500).assignedSeatIndex();
        lifecycle.startHand(tableId, 10);
        Player player = gameRead.getGame(gameId).getPlayers().get(seatIndex);
        player.setStack(0);
        player.setFolded(folded);
        player.setAllIn(!folded && totalContrib > 0);
        player.setContributed(contributed);
        player.setTotalContrib(totalContrib);

        var remaining = membership.leave(tableId, "carol", null);

        assertThat(remaining).anySatisfy(member -> {
            assertThat(member.name()).isEqualTo("carol");
            assertThat(member.pendingLeave()).isTrue();
        });
    }

    @Test
    void leaveOfUnknownMemberDoesNotRepublishGameState() {
        membership.join(tableId, "alice", 500);
        clearInvocations(publisher);

        membership.leave(tableId, "nobody", null);

        verify(publisher, never()).publishGameState(eq(tableId), any(GameState.class));
    }
}
