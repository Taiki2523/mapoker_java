package com.mapoker.application.game;

import com.mapoker.application.history.HandHistoryEntry;
import com.mapoker.application.history.HandHistoryService;
import com.mapoker.application.ports.GameRepository;
import com.mapoker.application.table.TableMemberRecord;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.table.TableStore;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.LastAction;
import com.mapoker.domain.game.Player;
import com.mapoker.domain.game.ShowdownResult;
import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.rules.Street;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * プレイヤーアクションとショーダウン解決を担うサービス。
 * アクション適用後のハンド履歴記録・離席確定・イベント発行も責務とする。
 */
@Service
public class GameActionService {

    private static final String MASKED_HOLE_CARD = "??";

    private final TableStore tableStore;
    private final GameRepository gameRepository;
    private final GameReadService readService;
    private final HandHistoryService handHistoryService;
    private final ObjectProvider<TableMembershipService> tableMembershipProvider;
    private final ObjectProvider<TableQueryService> tableQueryProvider;
    private final ObjectProvider<GameEventPublisher> eventPublisherProvider;

    public GameActionService(GameRepository gameRepository,
                             GameReadService readService,
                             HandHistoryService handHistoryService,
                             ObjectProvider<TableMembershipService> tableMembershipProvider,
                             ObjectProvider<TableQueryService> tableQueryProvider,
                             ObjectProvider<GameEventPublisher> eventPublisherProvider,
                             TableStore tableStore) {
        this.tableStore = tableStore;
        this.gameRepository = gameRepository;
        this.readService = readService;
        this.handHistoryService = handHistoryService;
        this.tableMembershipProvider = tableMembershipProvider;
        this.tableQueryProvider = tableQueryProvider;
        this.eventPublisherProvider = eventPublisherProvider;
    }

    public GameState applyAction(String id, int playerIndex, ActionType type, int amount) {
        synchronized (tableStore.lock(id)) {
            GameState state = readService.getGame(id);
            Street streetBefore = state.getStreet();
            Action applied = state.applyAction(playerIndex, Action.of(type, amount));
            Instant streetRevealedAt = state.getStreet() != streetBefore ? Instant.now() : null;
            ActionRecord record = new ActionRecord(
                    gameRepository.findActionsByGameId(id).size() + 1,
                    playerIndex, type, amount);
            boolean offline = isOfflineTable(id);
            if (!offline) {
                state.setLastAction(new LastAction(record.seq(), playerIndex, applied.type(), applied.amount()));
            }
            if (state.getStatus() == GameStatus.SHOWDOWN && !offline) {
                return completeOnlineShowdown(id, state, streetRevealedAt, record.seq() + 1, List.of(record));
            }
            gameRepository.update(id, state, record);
            return afterActionOrRunout(id, state, streetRevealedAt);
        }
    }

    GameState completeShowdownAtStart(String id, GameState state) {
        int nextSeq = gameRepository.findActionsByGameId(id).size() + 1;
        return completeOnlineShowdown(id, state, Instant.now(), nextSeq, List.of());
    }

    private GameState completeOnlineShowdown(String id, GameState state, Instant streetRevealedAt,
                                        int nextSeq, List<ActionRecord> precedingActions) {
        ShowdownResult result = state.resolveShowdown();
        state.applyPayouts(result.payouts());
        List<ActionRecord> records = new ArrayList<>(precedingActions);
        records.addAll(showdownRecords(nextSeq, result));
        gameRepository.update(id, state, records);
        return afterActionOrRunout(id, state, streetRevealedAt);
    }

    /**
     * 配信・履歴・離席予定者の処理を行い、呼び出し元へ返す状態を返す。
     * 離席予定者の精算は保存済みの状態を別に読み直して更新するため、ハンド終了時は読み直した状態を返す。
     */
    private GameState afterActionOrRunout(String id, GameState state, Instant streetRevealedAt) {
        publishGame(id, state, streetRevealedAt);
        recordHandHistoryIfFinished(id, state);
        if (state.getStatus() == GameStatus.FINISHED) {
            TableMembershipService membership = tableMembershipProvider.getIfAvailable();
            if (membership != null) {
                membership.processPendingLeaves(id);
                return readService.getGame(id);
            }
        }
        return state;
    }

    /** オフライン卓かどうか。テーブル情報がない（ゲーム単体）場合は false。 */
    private boolean isOfflineTable(String id) {
        TableQueryService qs = tableQueryProvider.getIfAvailable();
        if (qs == null) return false;
        try {
            return "offline".equals(qs.getTable(id).gameType());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** ショーダウン結果（勝者・配当）をアクション履歴の行にする。 */
    private static List<ActionRecord> showdownRecords(int startSeq, ShowdownResult result) {
        List<ActionRecord> rows = new ArrayList<>();
        int seq = startSeq;
        boolean isFoldWin = result.bestHand() == null || result.bestHand().rank() == null;
        String handLabel = isFoldWin ? "fold_win" : result.bestHand().rank().getLabel();
        for (int winnerIdx : result.winnerIndexes()) {
            rows.add(new ActionRecord(seq++, winnerIdx, ActionType.SHOWDOWN, 0, handLabel));
        }
        List<Integer> payouts = result.payouts();
        for (int i = 0; i < payouts.size(); i++) {
            if (payouts.get(i) > 0) {
                rows.add(new ActionRecord(seq++, i, ActionType.PAYOUT, payouts.get(i), null));
            }
        }
        return rows;
    }

    /**
     * オフラインショーダウン宣言を記録し、全員宣言済みなら自動解決する。
     * @return 全員宣言済みで解決した場合 true、まだ待機中の場合 false
     */
    public boolean declareOfflineResult(String id, int playerIndex, boolean win) {
        synchronized (tableStore.lock(id)) {
            GameState state = readService.getGame(id);
            boolean allDeclared = state.declareOfflineResult(playerIndex, win);
            if (allDeclared) {
                List<Integer> winners = state.getDeclaredWinners();
                ShowdownResult result = state.resolveShowdownManual(winners);
                state.applyPayouts(result.payouts());
                gameRepository.update(id, state);
                List<ActionRecord> existing = gameRepository.findActionsByGameId(id);
                boolean alreadyRecorded = existing.stream()
                        .anyMatch(a -> a.actionType() == com.mapoker.domain.rules.ActionType.SHOWDOWN
                                || a.actionType() == com.mapoker.domain.rules.ActionType.PAYOUT);
                if (!alreadyRecorded) {
                    int nextSeq = existing.size() + 1;
                    for (int winnerIdx : result.winnerIndexes()) {
                        gameRepository.appendAction(id, new ActionRecord(
                                nextSeq++, winnerIdx, com.mapoker.domain.rules.ActionType.SHOWDOWN, 0, "manual"));
                    }
                    List<Integer> payouts = result.payouts();
                    for (int i = 0; i < payouts.size(); i++) {
                        if (payouts.get(i) > 0) {
                            gameRepository.appendAction(id, new ActionRecord(
                                    nextSeq++, i, com.mapoker.domain.rules.ActionType.PAYOUT, payouts.get(i), null));
                        }
                    }
                }
                TableMembershipService membership = tableMembershipProvider.getIfAvailable();
                if (membership != null) membership.processPendingLeaves(id);
            } else {
                gameRepository.update(id, state);
            }
            publishGame(id, readService.getGame(id), null);
            return allDeclared;
        }
    }

    public ShowdownResult resolveOfflineShowdown(String id, List<Integer> declaredWinners) {
        synchronized (tableStore.lock(id)) {
            GameState state = readService.getGame(id);
            ShowdownResult result = state.resolveShowdownManual(declaredWinners);
            state.applyPayouts(result.payouts());
            gameRepository.update(id, state);

            List<ActionRecord> existing = gameRepository.findActionsByGameId(id);
            boolean alreadyRecorded = existing.stream()
                    .anyMatch(a -> a.actionType() == ActionType.SHOWDOWN || a.actionType() == ActionType.PAYOUT);
            if (!alreadyRecorded) {
                int nextSeq = existing.size() + 1;
                for (int winnerIdx : result.winnerIndexes()) {
                    gameRepository.appendAction(id, new ActionRecord(nextSeq++, winnerIdx,
                            ActionType.SHOWDOWN, 0, "manual"));
                }
                List<Integer> payouts = result.payouts();
                for (int i = 0; i < payouts.size(); i++) {
                    if (payouts.get(i) > 0) {
                        gameRepository.appendAction(id, new ActionRecord(nextSeq++, i,
                                ActionType.PAYOUT, payouts.get(i), null));
                    }
                }
            }

            TableMembershipService membership = tableMembershipProvider.getIfAvailable();
            if (membership != null) {
                membership.processPendingLeaves(id);
            }
            publishGame(id, readService.getGame(id), null);
            return result;
        }
    }

    /**
     * ショーダウンを解決します。
     *
     * <p>すでに解決済み（{@code finished} で結果あり）の場合は、状態を変えずに確定済みの結果を返します。
     * オンライン卓は最後のアクションで自動解決されるため、通常は デプロイ前に {@code showdown} で
     * 止まったハンドの救済や、{@code curl} 利用者の互換のために使われます。
     *
     * @param id ゲーム ID
     * @return ショーダウン結果
     */
    public ShowdownResult resolveShowdown(String id) {
        synchronized (tableStore.lock(id)) {
            GameState state = readService.getGame(id);
            if (state.getStatus() == GameStatus.FINISHED && state.getLastShowdown() != null) {
                return state.getLastShowdown();
            }
            ShowdownResult result = state.resolveShowdown();
            state.applyPayouts(result.payouts());

            List<ActionRecord> existing = gameRepository.findActionsByGameId(id);
            boolean alreadyRecorded = existing.stream()
                    .anyMatch(a -> a.actionType() == ActionType.SHOWDOWN || a.actionType() == ActionType.PAYOUT);
            gameRepository.update(id, state, alreadyRecorded
                    ? List.of()
                    : showdownRecords(existing.size() + 1, result));

            recordHandHistoryIfFinished(id, state);
            TableMembershipService membership = tableMembershipProvider.getIfAvailable();
            if (membership != null) {
                membership.processPendingLeaves(id);
            }
            publishGame(id, readService.getGame(id), null);
            return result;
        }
    }

    private void publishGame(String tableId, GameState state, Instant streetRevealedAt) {
        GameEventPublisher pub = eventPublisherProvider.getIfAvailable();
        if (pub != null) {
            pub.publishGameState(tableId, state, streetRevealedAt);
            // 本人の current_hand はストリートやフォールドで変わるため、状態配信のたびに本人宛にも送る
            pub.publishHoleCards(tableId, state);
        }
    }

    private void recordHandHistoryIfFinished(String tableId, GameState state) {
        if (state.getStatus() != GameStatus.FINISHED || state.getLastShowdown() == null) {
            return;
        }
        handHistoryService.record(buildHandHistoryEntry(tableId, state));
    }

    private HandHistoryEntry buildHandHistoryEntry(String tableId, GameState state) {
        List<Integer> payouts = state.getLastShowdown().payouts();
        List<HandHistoryEntry.PlayerSnapshot> players = new ArrayList<>();
        List<TableMemberRecord> members = lookupMembers(tableId);
        for (int seatIndex = 0; seatIndex < state.getPlayers().size(); seatIndex++) {
            Player player = state.getPlayers().get(seatIndex);
            int payout = seatIndex < payouts.size() ? payouts.get(seatIndex) : 0;
            int stackBefore = player.getStack() + player.getTotalContrib() - payout;
            players.add(new HandHistoryEntry.PlayerSnapshot(
                    resolvePlayerName(members, seatIndex, player.getId()),
                    seatIndex, stackBefore, player.getStack(),
                    player.isFolded(), maskHoleCards(player.getHole())));
        }
        return new HandHistoryEntry(tableId, UUID.randomUUID().toString(), players,
                state.getLastShowdown().winnerIndexes(),
                payouts.stream().mapToInt(Integer::intValue).sum(),
                state.getStreet().getLabel(), Instant.now());
    }

    private List<TableMemberRecord> lookupMembers(String tableId) {
        TableQueryService queryService = tableQueryProvider.getIfAvailable();
        if (queryService == null) return List.of();
        try {
            return queryService.getMembers(tableId);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private String resolvePlayerName(List<TableMemberRecord> members, int seatIndex, String fallback) {
        return members.stream()
                .filter(m -> m.seatIndex() == seatIndex)
                .map(TableMemberRecord::name)
                .findFirst()
                .orElseGet(() -> (fallback != null && !fallback.isBlank())
                        ? fallback : "Seat " + (seatIndex + 1));
    }

    private List<String> maskHoleCards(Card[] hole) {
        if (hole == null) return List.of();
        List<String> masked = new ArrayList<>();
        for (Card card : hole) {
            if (card != null) masked.add(MASKED_HOLE_CARD);
        }
        return List.copyOf(masked);
    }
}
