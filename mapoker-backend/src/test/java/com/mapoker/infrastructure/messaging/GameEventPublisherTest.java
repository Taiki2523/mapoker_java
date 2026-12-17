package com.mapoker.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mapoker.application.table.TableMemberRecord;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.table.TableRecord;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.domain.hand.PreflopKind;
import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.interfaces.http.dto.GameResponse;
import com.mapoker.interfaces.ws.dto.GameBroadcastPayload;
import com.mapoker.interfaces.ws.dto.HoleCardsPayload;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import tools.jackson.databind.json.JsonMapper;

class GameEventPublisherTest {

    private final SimpMessagingTemplate messaging = mock(SimpMessagingTemplate.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<TableQueryService> provider = mock(ObjectProvider.class);
    private final TableQueryService tables = mock(TableQueryService.class);
    private final GameEventPublisher publisher = new GameEventPublisher(messaging, provider);

    private GameState game() {
        GameState g = GameState.newGame(
                List.of(new Player("p1", 100), new Player("p2", 100)), 0, 10, new Random(1), OddChipRule.LOW_INDEX);
        g.startHand(10);
        g.getPlayers().get(0).setHole(new Card[] {Card.parse("AS"), Card.parse("KS")});
        g.getPlayers().get(1).setHole(new Card[] {Card.parse("2H"), Card.parse("7D")});
        return g;
    }

    private void tableOfType(String gameType) {
        when(provider.getObject()).thenReturn(tables);
        when(tables.getMembers("t1")).thenReturn(List.of(
                new TableMemberRecord("a", 0, "now", false, "a", null, "pub-a"),
                new TableMemberRecord("b", 1, "now", false, "b", null, "pub-b")));
        when(tables.getTable("t1")).thenReturn(new TableRecord(
                "t1", "r", "t", gameType, 5, 10, 100, 1000, 6, List.of(), "public", "active", "t1",
                Instant.now(), true, 0, false, null));
    }

    private HoleCardsPayload sentTo(String publicId) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(messaging).convertAndSendToUser(eq(publicId), eq("/queue/hole-cards"), captor.capture());
        return (HoleCardsPayload) captor.getValue();
    }

    @Test
    void eachMemberReceivesOnlyOwnCurrentHand() {
        tableOfType("ring");
        publisher.publishHoleCards("t1", game());

        HoleCardsPayload a = sentTo("pub-a");
        assertThat(a.currentHand().kind()).isEqualTo(PreflopKind.SUITED);
        assertThat(a.hole()).hasSize(2);
        HoleCardsPayload b = sentTo("pub-b");
        assertThat(b.currentHand().kind()).isEqualTo(PreflopKind.OFFSUIT);
    }

    @Test
    void currentHandIsNullAfterFoldAndAtShowdown() {
        tableOfType("ring");
        GameState folded = game();
        folded.getPlayers().get(0).setFolded(true);
        publisher.publishHoleCards("t1", folded);
        assertThat(sentTo("pub-a").currentHand()).isNull();
    }

    @Test
    void currentHandIsNullAtShowdown() {
        tableOfType("ring");
        GameState g = game();
        g.setStatus(GameStatus.SHOWDOWN);
        publisher.publishHoleCards("t1", g);
        assertThat(sentTo("pub-a").currentHand()).isNull();
    }

    @Test
    void currentHandIsNullOnOfflineTables() {
        tableOfType("offline");
        publisher.publishHoleCards("t1", game());
        HoleCardsPayload a = sentTo("pub-a");
        assertThat(a.currentHand()).isNull();
        assertThat(a.hole()).hasSize(2);
    }

    @Test
    void standaloneGameWithoutMembersCanStartInBroadcast() {
        String id = "game-standalone";
        when(provider.getIfAvailable()).thenReturn(tables);
        when(tables.seatedCountForHandStart(id)).thenCallRealMethod();
        when(tables.getMembers(id)).thenReturn(List.of());

        publisher.publishGameState(id, game());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(messaging).convertAndSend(eq("/topic/tables/" + id + "/game"), captor.capture());
        assertThat(((GameBroadcastPayload) captor.getValue()).game().canStartHand()).isTrue();
    }

    @Test
    void broadcastCarriesTheSameLegalActionsAsHttpAfterCall() {
        GameState g = game();
        g.applyAction(g.getCurrentPlayer(), Action.of(ActionType.CALL, 0));
        publisher.publishGameState("t1", g);

        var mapper = JsonMapper.builder().build();
        var legal = mapper.valueToTree(broadcast().game()).get("legal_actions");
        assertThat(legal).isEqualTo(mapper.valueToTree(GameResponse.from(g, 0, false)).get("legal_actions"));
        assertThat(legal).isEqualTo(mapper.readTree("""
                {"fold":true,"check":true,"raise":{"min":20,"max":100},"all_in":{"amount":100}}
                """));
    }

    @Test
    void onlineBlindRunoutPublishesFiveCardsAndNullLegalActions() {
        GameState g = blindRunout(false);
        assertThat(g.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        g.applyPayouts(g.resolveShowdown().payouts());
        publisher.publishGameState("t1", g);

        var response = broadcast().game();
        assertThat(response.status()).isEqualTo(GameStatus.FINISHED);
        assertThat(response.community()).hasSize(5);
        assertThat(JsonMapper.builder().build().valueToTree(response).get("legal_actions").isNull()).isTrue();
    }

    @Test
    void offlineBlindRunoutPublishesNoCardsAndNullLegalActions() {
        GameState g = blindRunout(true);
        publisher.publishGameState("t1", g);

        var response = broadcast().game();
        assertThat(response.status()).isEqualTo(GameStatus.SHOWDOWN);
        assertThat(response.community()).isEmpty();
        assertThat(response.players()).allSatisfy(player -> assertThat(player.hole()).isNull());
        assertThat(JsonMapper.builder().build().valueToTree(response).get("legal_actions").isNull()).isTrue();
    }

    private static GameState blindRunout(boolean offline) {
        GameState g = GameState.newStandaloneGame(
                List.of(new Player("sb", 5), new Player("bb", 10)),
                0, 10, new Random(1), OddChipRule.LOW_INDEX);
        g.startHand(10, false, offline);
        return g;
    }

    @Test
    void broadcastDoesNotCarryAnyCurrentHand() {
        tableOfType("ring");
        publisher.publishGameState("t1", game());
        assertThat(broadcast().game().players())
                .allSatisfy(p -> assertThat(p.currentHand()).isNull());
    }

    @Test
    void broadcastOmitsHoleCardsWhileBettingIsOpen() {
        tableOfType("ring");
        publisher.publishGameState("t1", gameWithAllInBlind());

        var response = broadcast().game();
        assertThat(response.status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(response.players()).allSatisfy(player -> assertThat(player.hole()).isNull());
    }

    @Test
    void broadcastIncludesPublicHoleCardsWhenBettingIsClosed() {
        tableOfType("ring");
        GameState game = gameWithAllInBlind();
        game.getPlayers().get(0).setFolded(true);
        publisher.publishGameState("t1", game);

        var response = broadcast().game();
        assertThat(response.status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(response.players()).hasSize(3);
        assertThat(response.players().get(0).hole()).isNull();
        assertThat(response.players().get(1).hole()).containsExactly(game.getPlayers().get(1).getHole());
        assertThat(response.players().get(2).hole()).isNull();
    }

    private GameState gameWithAllInBlind() {
        GameState game = GameState.newGame(
                List.of(new Player("p1", 100), new Player("p2", 5), new Player("p3", 100)),
                2, 10, new Random(1), OddChipRule.LOW_INDEX);
        game.startHand(10);
        assertThat(game.getPlayers().get(1).isAllIn()).isTrue();
        return game;
    }

    private GameBroadcastPayload broadcast() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(messaging).convertAndSend(eq("/topic/tables/t1/game"), captor.capture());
        return (GameBroadcastPayload) captor.getValue();
    }
}
