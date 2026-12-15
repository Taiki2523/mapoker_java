package com.mapoker.infrastructure.messaging;

import com.mapoker.application.table.TableMemberRecord;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.hand.CurrentHand;
import com.mapoker.domain.game.GameState;
import com.mapoker.interfaces.http.dto.GameResponse;
import com.mapoker.interfaces.http.dto.TableResponse;
import com.mapoker.interfaces.ws.dto.GameBroadcastPayload;
import com.mapoker.interfaces.ws.dto.HoleCardsPayload;
import com.mapoker.interfaces.ws.dto.MembersBroadcastPayload;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@Component
public class GameEventPublisher {

    private final SimpMessagingTemplate messaging;
    private final ObjectProvider<TableQueryService> tableQueryServiceProvider;

    public GameEventPublisher(SimpMessagingTemplate messaging,
                              ObjectProvider<TableQueryService> tableQueryServiceProvider) {
        this.messaging = messaging;
        this.tableQueryServiceProvider = tableQueryServiceProvider;
    }

    public void publishGameState(String tableId, GameState state) {
        publishGameState(tableId, state, null);
    }

    public void publishGameState(String tableId, GameState state, Instant streetRevealedAt) {
        int seatedCount = -1;
        try {
            TableQueryService qs = tableQueryServiceProvider.getIfAvailable();
            if (qs != null) {
                seatedCount = (int) qs.getMembers(tableId).stream()
                        .filter(m -> !m.pendingLeave())
                        .count();
            }
        } catch (Exception ignored) {}
        GameResponse response = GameResponse.from(state, null, false, seatedCount);
        messaging.convertAndSend(
                "/topic/tables/" + tableId + "/game",
                new GameBroadcastPayload(response, streetRevealedAt)
        );
    }

    public void publishHoleCards(String tableId, GameState state) {
        try {
            TableQueryService qs = tableQueryServiceProvider.getObject();
            List<TableMemberRecord> members = qs.getMembers(tableId);
            boolean offline = isOffline(qs, tableId);
            for (TableMemberRecord member : members) {
                if (member.seatIndex() < 0 || member.seatIndex() >= state.getPlayers().size()) {
                    continue;
                }
                Card[] holeCards = state.getPlayers().get(member.seatIndex()).getHole();
                List<Card> hole = holeCards == null
                        ? List.of()
                        : Arrays.stream(holeCards)
                        .filter(Objects::nonNull)
                        .toList();
                if (member.publicId() == null) continue;
                CurrentHand currentHand = offline
                        ? null
                        : state.currentHandOf(member.seatIndex()).orElse(null);
                messaging.convertAndSendToUser(
                        member.publicId(),
                        "/queue/hole-cards",
                        new HoleCardsPayload(tableId, member.seatIndex(), hole, currentHand)
                );
            }
        } catch (RuntimeException ignored) {
            // Skip user-specific delivery if table/members cannot be resolved.
        }
    }

    private static boolean isOffline(TableQueryService qs, String tableId) {
        try {
            var table = qs.getTable(tableId);
            return table != null && "offline".equals(table.gameType());
        } catch (RuntimeException e) {
            return false;
        }
    }

    public void publishMembers(String tableId, List<TableMemberRecord> members) {
        List<TableResponse.MemberDto> memberDtos = members.stream()
                .map(member -> new TableResponse.MemberDto(
                        member.name(),
                        member.seatIndex(),
                        member.joinedAt(),
                        member.pendingLeave(),
                        member.displayName(),
                        member.avatarUrl()
                ))
                .toList();
        messaging.convertAndSend(
                "/topic/tables/" + tableId + "/members",
                new MembersBroadcastPayload(tableId, memberDtos)
        );
    }
}
