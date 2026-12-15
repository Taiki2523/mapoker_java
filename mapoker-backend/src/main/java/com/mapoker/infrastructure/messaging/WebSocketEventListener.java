package com.mapoker.infrastructure.messaging;

import com.mapoker.application.auth.UserService;
import com.mapoker.application.table.TableMembershipService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * WebSocket セッションの接続・切断イベントを処理するコンポーネントです。
 *
 * <p>切断時は 30 秒の猶予を設けた後、テーブルから自動退席します。
 * 猶予期間内に再接続（再購読）した場合はキャンセルします。
 */
@Component
public class WebSocketEventListener {

    private static final long DEFAULT_DISCONNECT_GRACE_MS = 30_000;

    private record TableSubscription(String tableId, String username, String publicId) {

        /** 同じ利用者が同じテーブルを購読していることを表すキー（セッション ID に依存しない）。 */
        String memberKey() {
            return tableId + "/" + publicId;
        }
    }

    private final Map<String, TableSubscription> sessionToTable = new ConcurrentHashMap<>();
    /** テーブル・利用者（memberKey）→ 保留中の退席タスク */
    private final Map<String, ScheduledFuture<?>> pendingLeaves = new ConcurrentHashMap<>();

    private final ObjectProvider<TableMembershipService> tableServiceProvider;
    private final ObjectProvider<UserService> userServiceProvider;
    private final ThreadPoolTaskScheduler scheduler;
    private final long disconnectGraceMs;

    @Autowired
    public WebSocketEventListener(ObjectProvider<TableMembershipService> tableServiceProvider,
                                  ObjectProvider<UserService> userServiceProvider) {
        this(tableServiceProvider, userServiceProvider, DEFAULT_DISCONNECT_GRACE_MS);
    }

    WebSocketEventListener(ObjectProvider<TableMembershipService> tableServiceProvider,
                           ObjectProvider<UserService> userServiceProvider,
                           long disconnectGraceMs) {
        this.disconnectGraceMs = disconnectGraceMs;
        this.tableServiceProvider = tableServiceProvider;
        this.userServiceProvider = userServiceProvider;
        this.scheduler = new ThreadPoolTaskScheduler();
        this.scheduler.setPoolSize(2);
        this.scheduler.setThreadNamePrefix("ws-disconnect-");
        this.scheduler.initialize();
    }

    /**
     * ゲーム topic への購読を検知し、sessionId とテーブル・ユーザー情報を記録します。
     *
     * <p>再接続時は保留中の退席タスクをキャンセルします。
     */
    @EventListener
    public void handleSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        String destination = accessor.getDestination();
        String sessionId = accessor.getSessionId();
        if (destination == null || sessionId == null) return;

        // /topic/tables/{tableId}/game
        if (!destination.matches("/topic/tables/[^/]+/game")) return;

        String[] parts = destination.split("/");
        if (parts.length < 5) return;
        String tableId = parts[3];

        String principalName = event.getUser() != null ? event.getUser().getName() : null;
        if (principalName == null) return;

        UserService userService = userServiceProvider.getIfAvailable();
        if (userService == null) return;
        String username;
        try {
            username = userService.getByPublicId(principalName).username();
        } catch (Exception e) {
            return;
        }

        TableSubscription subscription = new TableSubscription(tableId, username, principalName);
        sessionToTable.put(sessionId, subscription);

        // 再接続: 同じ利用者・テーブルの保留中の退席をキャンセル（セッション ID は再接続で変わる）
        ScheduledFuture<?> pending = pendingLeaves.remove(subscription.memberKey());
        if (pending != null) pending.cancel(false);
    }

    /**
     * WebSocket 切断を検知し、猶予時間後に自動退席を実行します。
     */
    @EventListener
    public void handleDisconnect(SessionDisconnectEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        String sessionId = accessor.getSessionId();
        if (sessionId == null) return;

        TableSubscription subscription = sessionToTable.remove(sessionId);
        if (subscription == null) return;

        String memberKey = subscription.memberKey();
        // 同じ利用者が別のセッション（別タブなど）で購読中なら退席させない
        boolean otherSessionActive = sessionToTable.values().stream()
                .anyMatch(other -> other.memberKey().equals(memberKey));
        if (otherSessionActive) return;

        ScheduledFuture<?> task = scheduler.schedule(() -> {
            pendingLeaves.remove(memberKey);
            TableMembershipService tableService = tableServiceProvider.getIfAvailable();
            if (tableService == null) return;
            try {
                tableService.leave(subscription.tableId(), subscription.username(), null, subscription.publicId());
            } catch (Exception ignored) {}
        }, Instant.now().plusMillis(disconnectGraceMs));

        ScheduledFuture<?> previous = pendingLeaves.put(memberKey, task);
        if (previous != null) previous.cancel(false);
    }
}
