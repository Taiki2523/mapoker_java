package com.mapoker.interfaces.http.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.card.Rank;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.LastAction;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.domain.game.ShowdownResult;
import com.mapoker.domain.hand.CurrentHand;
import com.mapoker.domain.hand.HandRank;
import com.mapoker.domain.rules.LegalActions;
import com.mapoker.domain.rules.Street;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ゲーム状態レスポンスです。
 *
 * @param id ゲーム ID
 * @param status ゲーム状態
 * @param street 現在ストリート
 * @param buttonIndex ボタン位置
 * @param smallBlindIdx スモールブラインド位置
 * @param bigBlindIdx ビッグブラインド位置
 * @param currentPlayer 現在アクション中のプレイヤー位置
 * @param currentBet 現在ベット額
 * @param lastRaiseSize 直近レイズ幅
 * @param bigBlind ビッグブラインド額
 * @param potTotal ポット総額
 * @param players プレイヤー一覧
 * @param community コミュニティカード
 * @param oddChipRule 端数チップルール
 * @param canStartHand ハンド開始可否
 * @param viewerMembershipActive 閲覧者の参加状態
 * @param canRebuy リバイ可否
 * @param legalActions 手番のプレイヤーの合法手
 * @param lastAction 直近プレイヤー行動
 * @param lastShowdown 直近ショーダウン結果
 * @param ante アンティ額（0 でアンティなし）
 * @param straddleEnabled ストラドル機能が有効かどうか
 * @param straddleIdx 現ハンドでストラドルしているプレイヤーのインデックス（-1 はストラドルなし）
 * @param nextUtgIdx 次ハンドでUTGになるプレイヤーのインデックス（-1 は3人未満）
 */
public record GameResponse(
        String id,
        GameStatus status,
        Street street,
        @JsonProperty("button_index") int buttonIndex,
        @JsonProperty("small_blind_idx") int smallBlindIdx,
        @JsonProperty("big_blind_idx") int bigBlindIdx,
        @JsonProperty("current_player") int currentPlayer,
        @JsonProperty("current_bet") int currentBet,
        @JsonProperty("last_raise_size") int lastRaiseSize,
        @JsonProperty("big_blind") int bigBlind,
        @JsonProperty("pot_total") int potTotal,
        List<PlayerResponse> players,
        List<Card> community,
        @JsonProperty("odd_chip_rule") OddChipRule oddChipRule,
        @JsonProperty("can_start_hand") boolean canStartHand,
        @JsonProperty("viewer_membership_active") boolean viewerMembershipActive,
        @JsonProperty("can_rebuy") boolean canRebuy,
        @JsonInclude(JsonInclude.Include.ALWAYS) @JsonProperty("legal_actions") LegalActionsDto legalActions,
        @JsonProperty("last_action") LastActionDto lastAction,
        @JsonProperty("last_showdown") ShowdownDto lastShowdown,
        int ante,
        @JsonProperty("straddle_enabled") boolean straddleEnabled,
        @JsonProperty("straddle_idx") int straddleIdx,
        @JsonProperty("next_utg_idx") int nextUtgIdx,
        @JsonProperty("showdown_declarations") java.util.Map<Integer, Boolean> showdownDeclarations
) {
    public record LastActionDto(int seq, @JsonProperty("player_index") int playerIndex, String type, int amount) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LegalActionsDto(
            Boolean fold, Boolean check, AmountDto call, RangeDto bet, RangeDto raise,
            @JsonProperty("all_in") AmountDto allIn) {
        public record AmountDto(int amount) {}
        public record RangeDto(int min, int max) {}

        static LegalActionsDto from(LegalActions actions) {
            if (actions == null) return null;
            return new LegalActionsDto(
                    actions.fold() ? true : null,
                    actions.check() ? true : null,
                    amount(actions.call()), range(actions.bet()), range(actions.raise()), amount(actions.allIn()));
        }

        private static AmountDto amount(Integer amount) {
            return amount == null ? null : new AmountDto(amount);
        }

        private static RangeDto range(LegalActions.Range range) {
            return range == null ? null : new RangeDto(range.min(), range.max());
        }
    }

    /**
     * プレイヤー表示 DTO です。
     *
     * @param id プレイヤー ID
     * @param stack 現在スタック
     * @param contributed 現ストリート拠出額
     * @param folded フォールド済みかどうか
     * @param allIn オールイン状態かどうか
     * @param hole ホールカード
     * @param currentHand 本人の現在の手（本人以外・観戦者・対象外の状態では null）
     */
    public record PlayerResponse(
            String id,
            int stack,
            int contributed,
            boolean folded,
            @JsonProperty("all_in") boolean allIn,
            List<Card> hole,
            @JsonProperty("current_hand") CurrentHand currentHand
    ) {}

    /**
     * ショーダウン表示 DTO です。
     *
     * @param winners 勝者一覧
     * @param bestHand 最良ハンド
     * @param payouts 配当一覧
     */
    public record ShowdownDto(
            List<Integer> winners,
            @JsonProperty("best_hand") BestHandDto bestHand,
            List<Integer> payouts
    ) {
        /**
         * 最良ハンド表示 DTO です。
         *
         * @param rank 役
         * @param kickers キッカー一覧
         */
        public record BestHandDto(HandRank rank, List<Rank> kickers) {}
    }

    /**
     * ドメイン状態からゲームレスポンスを生成します。
     *
     * @param g           ゲーム状態
     * @param viewerIndex 閲覧者の席番号
     * @param spectator   観戦者かどうか
     * @param seatedCount テーブルに着席中の実プレイヤー数（-1 の場合はロスター未考慮）
     * @return 生成したゲームレスポンス
     */
    /** ロスター未考慮の旧シグネチャ（後方互換）。 */
    public static GameResponse from(GameState g, Integer viewerIndex, boolean spectator) {
        return from(g, viewerIndex, spectator, -1);
    }

    public static GameResponse from(GameState g, Integer viewerIndex, boolean spectator, int seatedCount) {
        return from(g, viewerIndex, spectator, seatedCount, true);
    }

    /**
     * ドメイン状態からゲームレスポンスを生成します。
     *
     * @param g ゲーム状態
     * @param viewerIndex 閲覧者の席番号
     * @param spectator 観戦者かどうか
     * @param seatedCount 着席中プレイヤー数（不明は -1）
     * @param includeCurrentHand 本人の current_hand を返してよいか（オフライン卓では false）
     * @return ゲームレスポンス
     */
    public static GameResponse from(GameState g, Integer viewerIndex, boolean spectator, int seatedCount,
            boolean includeCurrentHand) {
        List<PlayerResponse> playerResponses = new ArrayList<>();
        boolean showAll = g.getStatus() == GameStatus.SHOWDOWN
                || (g.getStatus() == GameStatus.FINISHED && !g.isFoldWin());
        boolean showAllIn = g.getStatus() == GameStatus.IN_PROGRESS && g.bettingClosedByAllIn();

        for (int i = 0; i < g.getPlayers().size(); i++) {
            Player p = g.getPlayers().get(i);
            List<Card> hole = null;
            boolean publicCards = !p.isFolded() && (showAll || (showAllIn && p.isAllIn()));
            boolean ownCards = !spectator && viewerIndex != null && viewerIndex == i;
            if (ownCards) {
                hole = p.getHole() != null ? Arrays.asList(p.getHole()) : List.of();
            } else if (publicCards && p.getHole() != null && p.getHole().length > 0 && p.getHole()[0] != null) {
                hole = Arrays.asList(p.getHole());
            }
            CurrentHand currentHand = null;
            if (includeCurrentHand && !spectator && viewerIndex != null && viewerIndex == i) {
                currentHand = g.currentHandOf(i).orElse(null);
            }
            playerResponses.add(new PlayerResponse(
                    p.getId(), p.getStack(), p.getContributed(),
                    p.isFolded(), p.isAllIn(), hole, currentHand));
        }

        boolean canStartHand = g.canStartHand()
                && (seatedCount < 0 || seatedCount >= com.mapoker.domain.PokerConstants.MIN_PLAYERS);
        boolean viewerMembershipActive = false;
        boolean canRebuy = false;
        if (viewerIndex != null && viewerIndex >= 0 && viewerIndex < g.getPlayers().size()) {
            Player vp = g.getPlayers().get(viewerIndex);
            viewerMembershipActive = true;
            canRebuy = vp.getStack() == 0 && !g.isSeatInActiveHand(viewerIndex);
        }

        ShowdownDto showdownDto = null;
        if (g.getLastShowdown() != null) {
            ShowdownResult sr = g.getLastShowdown();
            // bestHand は fold-win またはオフライン手動宣言では null になる
            ShowdownDto.BestHandDto bestHandDto = (!g.isFoldWin() && sr.bestHand() != null)
                    ? new ShowdownDto.BestHandDto(sr.bestHand().rank(), sr.bestHand().kickers())
                    : null;
            showdownDto = new ShowdownDto(
                    sr.winnerIndexes(),
                    bestHandDto,
                    sr.payouts());
        }

        LastAction action = g.getLastAction();
        LastActionDto lastAction = action == null ? null
                : new LastActionDto(action.seq(), action.playerIndex(), action.type().getLabel(), action.amount());
        return new GameResponse(
                g.getId(), g.getStatus(), g.getStreet(),
                g.getButtonIndex(), g.getSmallBlindIdx(), g.getBigBlindIdx(), g.getCurrentPlayer(),
                g.getCurrentBet(), g.getLastRaiseSize(), g.getBigBlindSize(),
                g.getPot(), playerResponses, g.getCommunity(), g.getOddChipRule(),
                canStartHand, viewerMembershipActive, canRebuy, LegalActionsDto.from(g.legalActions()), lastAction, showdownDto,
                g.getAnte(), g.isStraddleEnabled(), g.getStraddleIdx(), g.computeNextUtgIdx(),
                g.getShowdownDeclarations().isEmpty() ? null : g.getShowdownDeclarations());
    }
}
