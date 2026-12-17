package com.mapoker;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.ports.GameRepository;
import com.mapoker.application.ports.UserRepository;
import com.mapoker.application.table.TableLifecycleService;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.domain.rules.ActionType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

class PostgresTableUpdateIntegrationTest extends CompatibilityTestSupport.Postgres {

    @Autowired private GameActionService gameAction;
    @Autowired private GameLifecycleService gameLifecycle;
    @Autowired private TableLifecycleService tables;
    @Autowired private TableMembershipService membership;
    @Autowired private UserRepository users;
    @Autowired private WalletService wallets;
    @MockitoSpyBean private GameRepository gameRepository;

    @Test
    void serializesUpdatesForTheSameTable() throws Exception {
        int buyIn = 500;
        int bigBlind = 10;
        String tableId = tables.createRingTable(new TableLifecycleService.CreateRingTableInput(
                "Table Updates", 3, bigBlind, "public", List.of())).table().id();
        membership.join(tableId, "player-one", buyIn);
        membership.join(tableId, "player-two", buyIn);
        var started = tables.startHand(tableId, bigBlind);

        var user = users.createWithGoogle("table-updates-player", "0001", null);
        wallets.initializeWallet(user.publicId());
        long balanceBefore = wallets.getBalance(user.publicId()).chipBalance();

        var executor = Executors.newSingleThreadExecutor();
        AtomicReference<Future<TableMembershipService.JoinResult>> joining = new AtomicReference<>();
        try {
            // アクションの処理中に参加を始め、少しだけ待ってからアクションを続ける
            doAnswer(invocation -> {
                if (joining.get() == null) {
                    joining.set(executor.submit(() -> membership.join(
                            tableId, user.username(), buyIn, user.username(), null, user.publicId())));
                    try {
                        joining.get().get(300, TimeUnit.MILLISECONDS);
                    } catch (TimeoutException waitingForTable) {
                        // 同じ卓の更新が終わるまで参加は待つ
                    }
                }
                return invocation.callRealMethod();
            }).when(gameRepository).findActionsByGameId(tableId);

            gameAction.applyAction(tableId, started.getCurrentPlayer(), ActionType.CALL, 0);

            assertThat(joining.get()).isNotNull();
            var joined = joining.get().get(5, TimeUnit.SECONDS);
            int stack = gameLifecycle.getSeatStack(tableId, joined.assignedSeatIndex());
            assertThat(stack).isEqualTo(buyIn);
            assertThat(balanceBefore - wallets.getBalance(user.publicId()).chipBalance()).isEqualTo(stack);
        } finally {
            executor.shutdownNow();
        }
    }
}
