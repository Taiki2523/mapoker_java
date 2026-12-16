package com.mapoker.infrastructure.config;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.mapoker.CompatibilityTestSupport;
import com.mapoker.application.table.TableMemberRecord;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.LastAction;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.csrf.DeferredCsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.InvalidCsrfTokenException;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.messaging.web.socket.server.CsrfTokenHandshakeInterceptor;
import org.springframework.web.socket.WebSocketHandler;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StompCompatibilityTest extends CompatibilityTestSupport.Mvc {
    private static final String GAME = "/topic/tables/table-1/game";
    private static final String MEMBERS = "/topic/tables/table-1/members";
    private static final String PRIVATE_CARDS = "/user/queue/hole-cards";
    private static final Instant REVEALED_AT = Instant.parse("2026-01-02T03:04:05Z");

    private final String sessionId = UUID.randomUUID().toString();

    @Autowired @Qualifier("clientInboundChannel")
    private MessageChannel inbound;

    @Autowired @Qualifier("brokerMessagingTemplate")
    private SimpMessagingTemplate brokerTemplate;

    @Autowired private ObjectProvider<TableQueryService> tableQueries;

    @Test
    void acceptsConnectWithHttpTokenAndRejectsMissingOrInvalidToken() throws Exception {
        var fetched = mvc.perform(get("/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        var token = JsonPath.parse(fetched.getResponse().getContentAsString());
        String headerName = token.read("$.headerName");
        String headerValue = token.read("$.token");

        var request = new MockHttpServletRequest();
        request.setSession((MockHttpSession) fetched.getRequest().getSession(false));
        var response = new MockHttpServletResponse();
        var deferred = new HttpSessionCsrfTokenRepository().loadDeferredToken(request, response);
        request.setAttribute(DeferredCsrfToken.class.getName(), deferred);
        new XorCsrfTokenRequestAttributeHandler().handle(request, response, deferred::get);
        var sessionAttributes = new HashMap<String, Object>();
        new CsrfTokenHandshakeInterceptor().beforeHandshake(new ServletServerHttpRequest(request),
                new ServletServerHttpResponse(response), mock(WebSocketHandler.class), sessionAttributes);

        var valid = headers(StompCommand.CONNECT, null, true);
        valid.setSessionAttributes(sessionAttributes);
        valid.setNativeHeader(headerName, headerValue);
        assertThat(inbound.send(message(valid))).isTrue();

        var missing = headers(StompCommand.CONNECT, null, true);
        missing.setSessionAttributes(sessionAttributes);
        assertRejected(missing, InvalidCsrfTokenException.class);

        var invalid = headers(StompCommand.CONNECT, null, true);
        invalid.setSessionAttributes(sessionAttributes);
        invalid.setNativeHeader(headerName, "invalid");
        assertRejected(invalid, InvalidCsrfTokenException.class);

        var anonymous = headers(StompCommand.CONNECT, null, false);
        anonymous.setSessionAttributes(sessionAttributes);
        anonymous.setNativeHeader(headerName, headerValue);
        assertRejected(anonymous, AccessDeniedException.class);

        assertThat(inbound.send(message(headers(StompCommand.DISCONNECT, null, true)))).isTrue();
    }

    @Test
    void permitsOnlyAuthenticatedSubscriptionsToSupportedDestinationsAndRejectsClientSends() {
        for (String destination : List.of(GAME, MEMBERS, PRIVATE_CARDS)) {
            assertThat(inbound.send(message(headers(StompCommand.SUBSCRIBE, destination, true)))).isTrue();
            assertRejected(headers(StompCommand.SUBSCRIBE, destination, false), AccessDeniedException.class);
            assertRejected(headers(StompCommand.SEND, destination, true), AccessDeniedException.class);
        }
        assertRejected(headers(StompCommand.SUBSCRIBE, "/queue/hole-cards-other-session", true),
                AccessDeniedException.class);
        assertRejected(headers(StompCommand.SUBSCRIBE, "/topic/tables/table-1/unknown", true),
                AccessDeniedException.class);
        assertRejected(headers(StompCommand.SEND, "/app/tables/table-1/game", true), AccessDeniedException.class);
        assertThat(inbound.send(message(headers(StompCommand.DISCONNECT, null, true)))).isTrue();
    }

    @Test
    void publishesGameMembersAndPrivateCardsUsingBrokerJsonContract() {
        var channel = new ExecutorSubscribableChannel();
        var published = new ArrayList<Message<?>>();
        channel.subscribe(published::add);
        var template = new SimpMessagingTemplate(channel);
        template.setMessageConverter(brokerTemplate.getMessageConverter());
        var publisher = new GameEventPublisher(template, tableQueries);
        var members = List.of(
                new TableMemberRecord("first", 0, REVEALED_AT.toString(), "first#0001", null, "public-first"),
                new TableMemberRecord("second", 1, REVEALED_AT.toString(), "second#0002", null, "public-second"),
                new TableMemberRecord("guest", 0, REVEALED_AT.toString()));
        when(tables.getMembers("table-1")).thenReturn(members);
        var game = GameState.newGame(List.of(new Player("first", 100), new Player("second", 100)),
                0, 10, new Random(42), OddChipRule.LOW_INDEX);
        game.setId("table-1");
        game.startHand(10);
        game.getPlayers().get(0).setHole(new Card[]{Card.parse("AS"), Card.parse("TH")});
        game.getPlayers().get(1).setHole(new Card[]{Card.parse("KC"), Card.parse("QD")});

        game.setLastAction(new LastAction(1, 1, ActionType.CALL, 5));
        publisher.publishGameState("table-1", game, REVEALED_AT);
        publisher.publishHoleCards("table-1", game);
        publisher.publishMembers("table-1", members);
        game.setStatus(GameStatus.SHOWDOWN);
        publisher.publishGameState("table-1", game);
        game.setStatus(GameStatus.IN_PROGRESS);
        game.setCommunity(List.of(Card.parse("AC"), Card.parse("AD"), Card.parse("9D")));
        publisher.publishHoleCards("table-1", game);

        assertThat(published).hasSize(7);
        var progress = body(published.get(0), GAME);
        assertThat(progress.<Map<String, Object>>read("$")).containsOnlyKeys("game", "streetRevealedAt");
        assertThat(progress.<String>read("$.game.id")).isEqualTo("table-1");
        assertThat(progress.<Map<String, Object>>read("$.game.last_action"))
                .isEqualTo(Map.of("seq", 1, "player_index", 1, "type", "call", "amount", 5));
        assertThat(progress.<String>read("$.game.status")).isEqualTo("in_progress");
        assertThat(progress.<Integer>read("$.game.current_player")).isIn(0, 1);
        assertThat(progress.<String>read("$.streetRevealedAt")).isEqualTo("2026-01-02T03:04:05Z");
        assertThat(progress.<Object>read("$.game.players[0].hole")).isNull();
        assertThat(progress.<Object>read("$.game.players[1].hole")).isNull();
        assertThat(progress.<Object>read("$.game.players[0].current_hand")).isNull();
        assertThat(progress.<Object>read("$.game.players[1].current_hand")).isNull();

        var first = body(published.get(1), "/user/public-first/queue/hole-cards");
        assertThat(first.<Map<String, Object>>read("$")).containsOnlyKeys("tableId", "seatIndex", "hole", "current_hand");
        assertThat(first.<String>read("$.tableId")).isEqualTo("table-1");
        assertThat(first.<Integer>read("$.seatIndex")).isZero();
        assertThat(first.<List<String>>read("$.hole")).containsExactly("AS", "TH");
        assertThat(first.<Map<String, Object>>read("$.current_hand"))
                .isEqualTo(Map.of("kind", "offsuit", "ranks", List.of("A", "T")));
        var second = body(published.get(2), "/user/public-second/queue/hole-cards");
        assertThat(second.<String>read("$.tableId")).isEqualTo("table-1");
        assertThat(second.<Integer>read("$.seatIndex")).isEqualTo(1);
        assertThat(second.<List<String>>read("$.hole")).containsExactly("KC", "QD");
        assertThat(second.<List<String>>read("$.current_hand.ranks")).containsExactly("K", "Q");

        var roster = body(published.get(3), MEMBERS);
        assertThat(roster.<Map<String, Object>>read("$")).containsOnlyKeys("tableId", "members");
        assertThat(roster.<String>read("$.tableId")).isEqualTo("table-1");
        assertThat(roster.<List<?>>read("$.members")).hasSize(3);
        assertThat(roster.<String>read("$.members[0].name")).isEqualTo("first");
        assertThat(roster.<Integer>read("$.members[0].seat_index")).isZero();
        assertThat(roster.<String>read("$.members[0].joined_at")).isEqualTo("2026-01-02T03:04:05Z");
        assertThat(roster.<String>read("$.members[0].display_name")).isEqualTo("first#0001");
        assertThat(roster.<Boolean>read("$.members[0].pending_leave")).isFalse();
        assertThat(roster.<Object>read("$.members[0].avatar_url")).isNull();

        var showdown = body(published.get(4), GAME);
        assertThat(showdown.<String>read("$.game.status")).isEqualTo("showdown");
        assertThat(showdown.<Object>read("$.streetRevealedAt")).isNull();
        assertThat(showdown.<List<String>>read("$.game.players[0].hole")).containsExactly("AS", "TH");
        assertThat(showdown.<List<String>>read("$.game.players[1].hole")).containsExactly("KC", "QD");

        var flop = body(published.get(5), "/user/public-first/queue/hole-cards");
        assertThat(flop.<Map<String, Object>>read("$.current_hand"))
                .isEqualTo(Map.of("rank", "ThreeOfAKind", "kickers", List.of("A", "T", "9")));
    }

    private static DocumentContext body(Message<?> message, String destination) {
        assertThat(SimpMessageHeaderAccessor.getDestination(message.getHeaders())).isEqualTo(destination);
        assertThat(message.getPayload()).isInstanceOf(byte[].class);
        return JsonPath.parse(new String((byte[]) message.getPayload(), StandardCharsets.UTF_8));
    }

    private void assertRejected(StompHeaderAccessor accessor, Class<? extends Throwable> cause) {
        assertThatThrownBy(() -> inbound.send(message(accessor)))
                .isInstanceOf(MessagingException.class)
                .hasCauseInstanceOf(cause);
    }

    private StompHeaderAccessor headers(StompCommand command, String destination, boolean authenticated) {
        var headers = StompHeaderAccessor.create(command);
        headers.setSessionId(sessionId);
        if (authenticated) {
            headers.setUser(UsernamePasswordAuthenticationToken.authenticated("public-first", null, List.of()));
        }
        if (destination != null) {
            headers.setDestination(destination);
        }
        if (command == StompCommand.SUBSCRIBE) {
            headers.setSubscriptionId(destination);
        }
        headers.setLeaveMutable(true);
        return headers;
    }

    private static Message<byte[]> message(StompHeaderAccessor headers) {
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }
}
