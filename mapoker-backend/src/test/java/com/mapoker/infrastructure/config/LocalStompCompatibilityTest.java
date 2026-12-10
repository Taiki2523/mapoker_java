package com.mapoker.infrastructure.config;

import com.mapoker.CompatibilityTestSupport;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LocalStompCompatibilityTest extends CompatibilityTestSupport.LocalServer {

    @Test
    void acceptsAnonymousConnectWithoutCsrfToken() throws Exception {
        var response = new CompletableFuture<String>();
        try (var client = HttpClient.newHttpClient()) {
            // SockJS exposes the raw WebSocket transport at /ws/websocket.
            var socket = client.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .buildAsync(URI.create("ws://localhost:" + port + "/ws/websocket"), new WebSocket.Listener() {
                        private final StringBuilder frame = new StringBuilder();

                        @Override
                        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                            frame.append(data);
                            if (last) {
                                response.complete(frame.toString());
                            }
                            return WebSocket.Listener.super.onText(webSocket, data, last);
                        }

                        @Override
                        public void onError(WebSocket webSocket, Throwable error) {
                            response.completeExceptionally(error);
                        }
                    }).get(5, TimeUnit.SECONDS);
            try {
                socket.sendText("CONNECT\naccept-version:1.2\nhost:localhost\n\n\0", true)
                        .get(5, TimeUnit.SECONDS);
                assertThat(response.get(5, TimeUnit.SECONDS)).startsWith("CONNECTED\n");
            } finally {
                socket.abort();
            }
        }
    }
}
