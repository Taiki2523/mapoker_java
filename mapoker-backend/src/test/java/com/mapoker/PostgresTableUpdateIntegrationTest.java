package com.mapoker;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.ports.GameRepository;
import com.mapoker.application.ports.UserRepository;
import com.mapoker.application.table.TableLifecycleService;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableStore;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.domain.rules.ActionType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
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
    @Autowired private TableStore tableStore;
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

        Object tableLock = tableStore.lock(tableId);
        AtomicReference<FutureTask<TableMembershipService.JoinResult>> joining = new AtomicReference<>();
        AtomicReference<Thread> joiningThread = new AtomicReference<>();
        // アクションの処理中に参加を始め、参加が終わるか、同じ卓の更新を待ち始めるまで待つ
        doAnswer(invocation -> {
            if (joining.get() == null) {
                var task = new FutureTask<>(() -> membership.join(
                        tableId, user.username(), buyIn, user.username(), null, user.publicId()));
                var thread = new Thread(task, "table-updates-join");
                joining.set(task);
                joiningThread.set(thread);
                thread.start();
                awaitDoneOrBlockedOn(task, thread, tableLock);
            }
            return invocation.callRealMethod();
        }).when(gameRepository).findActionsByGameId(tableId);

        try {
            gameAction.applyAction(tableId, started.getCurrentPlayer(), ActionType.CALL, 0);

            assertThat(joining.get()).isNotNull();
            var joined = joining.get().get(10, TimeUnit.SECONDS);
            int stack = gameLifecycle.getSeatStack(tableId, joined.assignedSeatIndex());
            assertThat(stack).isEqualTo(buyIn);
            assertThat(balanceBefore - wallets.getBalance(user.publicId()).chipBalance()).isEqualTo(stack);
        } finally {
            Thread thread = joiningThread.get();
            if (thread != null) {
                thread.interrupt();
                thread.join(TimeUnit.SECONDS.toMillis(10));
            }
        }
    }

    private static void awaitDoneOrBlockedOn(FutureTask<?> task, Thread thread, Object lock)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!task.isDone() && !isBlockedOn(thread, lock)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("join neither finished nor waited for the table");
            }
            Thread.sleep(5);
        }
    }

    private static boolean isBlockedOn(Thread thread, Object lock) {
        ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(thread.threadId());
        if (info == null || info.getThreadState() != Thread.State.BLOCKED) {
            return false;
        }
        LockInfo waitingFor = info.getLockInfo();
        return waitingFor != null && waitingFor.getIdentityHashCode() == System.identityHashCode(lock);
    }
}
