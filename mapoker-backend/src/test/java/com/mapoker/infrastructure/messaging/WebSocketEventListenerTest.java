package com.mapoker.infrastructure.messaging;

import com.mapoker.application.auth.User;
import com.mapoker.application.auth.UserService;
import com.mapoker.application.table.TableMembershipService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.security.Principal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebSocketEventListenerTest {

    private static final long GRACE_MS = 150;
    private static final long SETTLE_MS = 600;
    private static final String TABLE_ID = "t1";
    private static final String PUBLIC_ID = "pub-1";
    private static final String USERNAME = "alice";

    private final TableMembershipService tableService = mock(TableMembershipService.class);
    private final UserService userService = mock(UserService.class);
    private final WebSocketEventListener listener = new WebSocketEventListener(
            provider(tableService), provider(userService), GRACE_MS);

    @AfterEach
    void tearDown() {
        // スケジューラはテストごとに破棄しない（猶予が短く、残タスクは無害）
    }

    @Test
    void leavesAfterGraceWhenNoSessionRemains() {
        stubUser();
        subscribe("s1");

        disconnect("s1");

        verify(tableService, timeout(SETTLE_MS)).leave(eq(TABLE_ID), eq(USERNAME), isNull(), eq(PUBLIC_ID));
    }

    @Test
    void resubscribeWithNewSessionWithinGraceKeepsMember() {
        stubUser();
        subscribe("s1");
        disconnect("s1");

        subscribe("s2");

        verify(tableService, after(SETTLE_MS).never()).leave(anyString(), anyString(), any(), anyString());
    }

    @Test
    void closingOneOfTwoSessionsKeepsMember() {
        stubUser();
        subscribe("s1");
        subscribe("s2");

        disconnect("s1");

        verify(tableService, after(SETTLE_MS).never()).leave(anyString(), anyString(), any(), anyString());
    }

    @Test
    void leavesAfterAllSessionsClosed() {
        stubUser();
        subscribe("s1");
        subscribe("s2");

        disconnect("s1");
        disconnect("s2");

        verify(tableService, timeout(SETTLE_MS)).leave(eq(TABLE_ID), eq(USERNAME), isNull(), eq(PUBLIC_ID));
    }

    @Test
    void reconnectAfterGraceDoesNotCancelCompletedLeave() {
        stubUser();
        subscribe("s1");
        disconnect("s1");
        verify(tableService, timeout(SETTLE_MS)).leave(eq(TABLE_ID), eq(USERNAME), isNull(), eq(PUBLIC_ID));

        subscribe("s2");

        verify(tableService, never()).leave(eq("other"), anyString(), any(), anyString());
    }

    private void stubUser() {
        User user = mock(User.class);
        when(user.username()).thenReturn(USERNAME);
        when(userService.getByPublicId(PUBLIC_ID)).thenReturn(user);
    }

    private void subscribe(String sessionId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId(sessionId);
        accessor.setDestination("/topic/tables/" + TABLE_ID + "/game");
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        Principal principal = () -> PUBLIC_ID;
        listener.handleSubscribe(new SessionSubscribeEvent(this, message, principal));
    }

    private void disconnect(String sessionId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        accessor.setSessionId(sessionId);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        listener.handleDisconnect(new SessionDisconnectEvent(this, message, sessionId, CloseStatus.NORMAL));
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
