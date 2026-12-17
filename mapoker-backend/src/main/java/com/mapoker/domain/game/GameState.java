package com.mapoker.domain.game;

import com.mapoker.domain.PokerConstants;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.card.Deck;
import com.mapoker.domain.card.Rank;
import com.mapoker.domain.hand.CurrentHand;
import com.mapoker.domain.hand.HandEvaluator;
import com.mapoker.domain.hand.HandRank;
import com.mapoker.domain.hand.HandValue;
import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionValidator;
import com.mapoker.domain.rules.LegalActions;
import com.mapoker.domain.rules.PlayerState;
import com.mapoker.domain.rules.Street;
import com.mapoker.domain.rules.TableState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Texas Hold'em 1ゲームの進行状態をすべて保持するドメインオブジェクト。
 *
 * <p>このクラスはゲームのコアロジック（ブラインド投下・アクション適用・ストリート進行・
 * サイドポット分配・ショーダウン解決）を担う。Spring 非依存の純粋 Java クラス。
 *
 * <h2>ライフサイクル</h2>
 * <ol>
 *   <li>{@link #newGame} でゲームインスタンスを生成する</li>
 *   <li>{@link #startHand} で各ハンドを開始（ブラインド投下・カード配布）する</li>
 *   <li>{@link #applyAction} でプレイヤーのアクションを適用する（バリデーション含む）</li>
 *   <li>ストリートが進み {@code status == SHOWDOWN} になったら {@link #resolveShowdown} を呼ぶ</li>
 *   <li>{@link #applyPayouts} でポットを配分し、ステータスが {@code FINISHED} になる</li>
 * </ol>
 *
 * <h2>制約</h2>
 * <ul>
 *   <li>{@code bet}/{@code raise} の {@code amount} は増分ではなく合計額（raise-to total）</li>
 *   <li>最小レイズ幅は {@code max(bigBlind, currentBet)}、raise-to 下限は
 *       {@code currentBet + max(bigBlind, currentBet)}。サブミニオールインは許容するが
 *       {@code raiseOpen=false} にしてベッティングを再オープンしない</li>
 *   <li>奇数チップの端数配分は {@link OddChipRule} で制御する</li>
 * </ul>
 */
public class GameState {

    private String id;
    private List<Player> players;
    private List<Card> deck;
    private int deckPos;
    private List<Card> community;
    private int pot;
    private int buttonIndex;
    private int smallBlindIdx;
    private int bigBlindIdx;
    private int currentPlayer;
    private int currentBet;
    private int lastRaiseSize;
    private int bigBlindSize;
    private Street street;
    private GameStatus status;
    private boolean[] acted;
    private OddChipRule oddChipRule;
    private boolean raiseOpen;
    private ShowdownResult lastShowdown;
    private LastAction lastAction;
    private boolean foldWin = false;
    private int ante = 0;
    private boolean straddleEnabled = false;
    private int straddleIdx = -1;
    private boolean nextHandStraddle = false;
    /** オフラインショーダウン宣言 (playerIndex → isWin)。全員宣言で自動解決。 */
    private java.util.Map<Integer, Boolean> showdownDeclarations = new java.util.HashMap<>();

    private GameState() {}

    /**
     * 永続化からの復元専用の空インスタンスを生成する。
     * リポジトリ実装がデシリアライズ後に各フィールドをセッターで埋める用途に限定する。
     *
     * @return フィールド未設定の空 {@link GameState}
     */
    public static GameState empty() {
        return new GameState();
    }

    /**
     * 可変な要素（プレイヤー、デッキ、ボード、行動済みフラグ、宣言）を複製したディープコピーを返す。
     * 不変な値（{@link ShowdownResult}・{@link LastAction}・カード）は共有する。
     *
     * @return 元のインスタンスと状態を共有しない {@link GameState}
     */
    public GameState copy() {
        GameState c = new GameState();
        c.id = id;
        c.players = players == null ? null : new ArrayList<>(players.stream().map(Player::new).toList());
        c.deck = deck == null ? null : new ArrayList<>(deck);
        c.deckPos = deckPos;
        c.community = community == null ? null : new ArrayList<>(community);
        c.pot = pot;
        c.buttonIndex = buttonIndex;
        c.smallBlindIdx = smallBlindIdx;
        c.bigBlindIdx = bigBlindIdx;
        c.currentPlayer = currentPlayer;
        c.currentBet = currentBet;
        c.lastRaiseSize = lastRaiseSize;
        c.bigBlindSize = bigBlindSize;
        c.street = street;
        c.status = status;
        c.acted = acted == null ? null : acted.clone();
        c.oddChipRule = oddChipRule;
        c.raiseOpen = raiseOpen;
        c.lastShowdown = lastShowdown;
        c.lastAction = lastAction;
        c.foldWin = foldWin;
        c.ante = ante;
        c.straddleEnabled = straddleEnabled;
        c.straddleIdx = straddleIdx;
        c.nextHandStraddle = nextHandStraddle;
        c.showdownDeclarations = new HashMap<>(showdownDeclarations);
        return c;
    }

    /**
     * 新しいゲームインスタンスを生成する。プレイヤーリストはディープコピーされる。
     *
     * <p>このメソッドはデッキの生成とシャッフルのみを行い、ブラインド投下やカード配布は
     * 行わない。ハンドを開始するには別途 {@link #startHand} を呼ぶこと。
     *
     * @param players     参加プレイヤーのリスト（2〜9人）
     * @param buttonIndex ボタン位置（プレイヤーリストの 0-based インデックス）
     * @param bigBlind    ビッグブラインド額（正の値）
     * @param rng         シャッフル用乱数生成器。{@code null} の場合はデフォルト {@link Random}
     * @param oddChipRule 奇数チップの配分ルール。{@code null} の場合は {@link OddChipRule#LOW_INDEX}
     * @return 初期化済みの {@link GameState}（アンティなし）
     * @throws IllegalArgumentException プレイヤー数・ビッグブラインド額・ボタン位置が不正な場合
     */
    public static GameState newGame(List<Player> players, int buttonIndex, int bigBlind, Random rng, OddChipRule oddChipRule) {
        return newGame(players, buttonIndex, bigBlind, rng, oddChipRule, 0);
    }

    /**
     * アンティ付きで新しいゲームインスタンスを生成する。プレイヤーリストはディープコピーされる。
     *
     * @param players     参加プレイヤーのリスト（2〜9人）
     * @param buttonIndex ボタン位置（プレイヤーリストの 0-based インデックス）
     * @param bigBlind    ビッグブラインド額（正の値）
     * @param rng         シャッフル用乱数生成器。{@code null} の場合はデフォルト {@link Random}
     * @param oddChipRule 奇数チップの配分ルール。{@code null} の場合は {@link OddChipRule#LOW_INDEX}
     * @param ante        アンティ額（0 でアンティなし）
     * @return 初期化済みの {@link GameState}
     * @throws IllegalArgumentException プレイヤー数・ビッグブラインド額・ボタン位置が不正な場合
     */
    public static GameState newGame(List<Player> players, int buttonIndex, int bigBlind, Random rng, OddChipRule oddChipRule, int ante) {
        return newGame(players, buttonIndex, bigBlind, rng, oddChipRule, ante, false);
    }

    /**
     * アンティ・ストラドル設定付きで新しいゲームインスタンスを生成する。
     *
     * @param players         参加プレイヤーのリスト（2〜9人）
     * @param buttonIndex     ボタン位置（プレイヤーリストの 0-based インデックス）
     * @param bigBlind        ビッグブラインド額（正の値）
     * @param rng             シャッフル用乱数生成器。{@code null} の場合はデフォルト {@link Random}
     * @param oddChipRule     奇数チップの配分ルール。{@code null} の場合は {@link OddChipRule#LOW_INDEX}
     * @param ante            アンティ額（0 でアンティなし）
     * @param straddleEnabled ストラドル機能を有効にするか
     * @return 初期化済みの {@link GameState}
     * @throws IllegalArgumentException プレイヤー数・ビッグブラインド額・ボタン位置が不正な場合
     */
    public static GameState newGame(List<Player> players, int buttonIndex, int bigBlind, Random rng, OddChipRule oddChipRule, int ante, boolean straddleEnabled) {
        if (players.size() < PokerConstants.MIN_PLAYERS || players.size() > PokerConstants.MAX_PLAYERS)
            throw new IllegalArgumentException("players must be 2-9");
        if (bigBlind <= 0)
            throw new IllegalArgumentException("big blind must be positive");
        if (buttonIndex < 0 || buttonIndex >= players.size())
            throw new IllegalArgumentException("invalid button index");

        GameState g = new GameState();
        g.players = new ArrayList<>();
        for (Player p : players) g.players.add(new Player(p));
        g.buttonIndex = buttonIndex;
        g.street = Street.PREFLOP;
        g.status = GameStatus.IN_PROGRESS;
        g.currentBet = 0;
        g.lastRaiseSize = bigBlind;
        g.bigBlindSize = bigBlind;
        g.oddChipRule = oddChipRule != null ? oddChipRule : OddChipRule.LOW_INDEX;
        g.raiseOpen = true;
        g.deck = Deck.newDeck();
        Deck.shuffle(g.deck, rng);
        g.acted = new boolean[players.size()];
        g.community = new ArrayList<>();
        g.ante = Math.max(0, ante);
        g.straddleEnabled = straddleEnabled;
        return g;
    }

    /** API で作成する単体ゲームを、最初のハンドを待つ状態で初期化する。 */
    public static GameState newStandaloneGame(
            List<Player> players, int buttonIndex, int bigBlind, Random rng, OddChipRule oddChipRule) {
        GameState game = newGame(players, buttonIndex, bigBlind, rng, oddChipRule);
        game.status = GameStatus.FINISHED;
        game.smallBlindIdx = -1;
        game.bigBlindIdx = -1;
        game.currentPlayer = -1;
        return game;
    }

    private boolean isWaitingForFirstHand() {
        // The persisted blind index is unset until the first hand posts blinds.
        return status == GameStatus.FINISHED && smallBlindIdx == -1;
    }

    /**
     * 新しいハンドを開始する（ストラドルなし）。
     *
     * @param bigBlind ビッグブラインド額
     * @throws IllegalStateException ショーダウンが未解決の場合、またはチップ保有者が2人未満の場合
     */
    public void startHand(int bigBlind) {
        startHand(bigBlind, false);
    }

    /**
     * 新しいハンドを開始する。ボタンを次のアクティブプレイヤーに進め、ブラインドを投下し、
     * 各プレイヤーにホールカードを2枚配布する。
     *
     * <p>チップが0のプレイヤーは自動的にフォールド扱いになる。
     * ヘッズアップ（2人）のときはボタン = スモールブラインドとなる（ポーカールール準拠）。
     * {@code straddleEnabled} かつ {@code doStraddle} かつ3人以上のとき、UTGがストラドルをポストする。
     * UTGのスタックがストラドル額未満の場合はストラドルをスキップする。
     *
     * @param bigBlind   ビッグブラインド額
     * @param doStraddle このハンドでストラドルするか（{@code straddleEnabled} が false のときは無視される）
     * @throws IllegalStateException ショーダウンが未解決の場合、またはチップ保有者が2人未満の場合
     */
    public void startHand(int bigBlind, boolean doStraddle) {
        startHand(bigBlind, doStraddle, false);
    }

    /**
     * 新しいハンドを開始する。{@code skipCardDeal=true} の場合、デッキシャッフルとホールカード配布をスキップする。
     * オフラインモード（物理カード運用）向け。
     */
    public void startHand(int bigBlind, boolean doStraddle, boolean skipCardDeal) {
        if (status == GameStatus.SHOWDOWN)
            throw new IllegalStateException("cannot start hand: showdown not resolved");
        boolean firstHand = isWaitingForFirstHand();
        if (countPlayersWithChips() < PokerConstants.MIN_PLAYERS)
            throw new IllegalStateException("not enough players with chips");

        status = GameStatus.IN_PROGRESS;
        foldWin = false;
        lastShowdown = null;
        lastAction = null;
        showdownDeclarations.clear();
        community.clear();
        deckPos = 0;
        pot = 0;
        currentBet = 0;
        lastRaiseSize = bigBlind;
        bigBlindSize = bigBlind;
        raiseOpen = true;
        street = Street.PREFLOP;

        for (Player p : players) {
            p.setFolded(false);
            p.setAllIn(false);
            p.setSittingOut(false);
            p.setContributed(0);
            p.setTotalContrib(0);
            p.setHole(new Card[PokerConstants.HOLE_CARDS]);
        }

        int activePlayers = 0;
        for (Player p : players) {
            if (p.getStack() <= 0) {
                p.setFolded(true);
            } else {
                activePlayers++;
            }
        }
        if (!firstHand || players.get(buttonIndex).isFolded()) {
            buttonIndex = nextActive(buttonIndex);
        }

        if (skipCardDeal) {
            deck = null;
        } else if (!firstHand || deck == null) {
            deck = Deck.newDeck();
            Deck.shuffle(deck, null);
        }

        if (activePlayers == 2) {
            smallBlindIdx = buttonIndex;
            bigBlindIdx = nextActive(buttonIndex);
        } else {
            smallBlindIdx = nextActive(buttonIndex);
            bigBlindIdx = nextActive(smallBlindIdx);
        }

        if (ante > 0) {
            for (int i = 0; i < players.size(); i++) {
                postAnte(i, ante);
            }
        }

        postBlind(smallBlindIdx, bigBlind / PokerConstants.SMALL_BLIND_DIVISOR);
        postBlind(bigBlindIdx, bigBlind);

        for (Player p : players) {
            if (!p.isFolded() && p.getStack() <= 0) {
                p.setAllIn(true);
            }
        }

        if (!skipCardDeal) {
            for (int i = 0; i < 2; i++) {
                for (Player p : players) {
                    if (p.isFolded()) continue;
                    Card[] hole = p.getHole();
                    hole[i] = draw();
                }
            }
        }

        currentBet = players.get(bigBlindIdx).getContributed();
        lastRaiseSize = bigBlind;
        bigBlindSize = bigBlind;
        raiseOpen = true;
        acted = new boolean[players.size()];

        straddleIdx = -1;
        boolean effectiveStraddle = doStraddle || nextHandStraddle;
        nextHandStraddle = false;
        if (straddleEnabled && effectiveStraddle && activePlayers > 2) {
            int candidate = nextActive(bigBlindIdx);
            int straddleAmount = bigBlind * 2;
            if (players.get(candidate).getStack() >= straddleAmount) {
                straddleIdx = candidate;
                postBlind(straddleIdx, straddleAmount);
                currentBet = straddleAmount;
                lastRaiseSize = straddleAmount;
            }
        }

        currentPlayer = firstToAct();
        if (bettingClosedByAllIn()) {
            runOutBoard();
        }
    }

    /** 行動可能なプレイヤーがいないか、残る 1 人が現在のベット額を満たしている。 */
    public boolean bettingClosedByAllIn() {
        Player actor = null;
        for (Player p : players) {
            if (p.isFolded() || p.isAllIn() || p.isSittingOut()) continue;
            if (actor != null) return false;
            actor = p;
        }
        return actor == null || actor.getContributed() >= currentBet;
    }

    private void runOutBoard() {
        while (street != Street.RIVER) {
            advanceStreet();
        }
        status = GameStatus.SHOWDOWN;
    }

    /**
     * オフラインショーダウン宣言を記録する。
     * @param playerIndex 宣言プレイヤー
     * @param win true=勝利, false=敗北
     * @return 全員が宣言完了したかどうか
     */
    public boolean declareOfflineResult(int playerIndex, boolean win) {
        if (status != GameStatus.SHOWDOWN)
            throw new IllegalStateException("showdown not available in status " + status);
        if (playerIndex < 0 || playerIndex >= players.size())
            throw new IllegalArgumentException("invalid player index: " + playerIndex);
        if (players.get(playerIndex).isFolded())
            throw new IllegalArgumentException("folded player cannot declare: " + playerIndex);
        showdownDeclarations.put(playerIndex, win);
        return isAllDeclared();
    }

    /** 非フォールドプレイヤー全員が宣言済みかどうかを返す。 */
    public boolean isAllDeclared() {
        for (int i = 0; i < players.size(); i++) {
            if (!players.get(i).isFolded() && !showdownDeclarations.containsKey(i)) return false;
        }
        return true;
    }

    /** 宣言済み勝者インデックスのリストを返す（isWin=true のもの）。 */
    public List<Integer> getDeclaredWinners() {
        List<Integer> winners = new ArrayList<>();
        showdownDeclarations.forEach((idx, win) -> { if (win) winners.add(idx); });
        return winners;
    }

    /**
     * オフラインモード向けショーダウン解決。カード評価を行わず、宣言された勝者にポットを分配する。
     * {@code splitPots} のサイドポット計算（totalContrib ベース）は流用する。
     */
    public ShowdownResult resolveShowdownManual(List<Integer> declaredWinners) {
        if (status != GameStatus.SHOWDOWN)
            throw new IllegalStateException("showdown not available in status " + status);
        if (declaredWinners == null || declaredWinners.isEmpty())
            throw new IllegalArgumentException("declared winners must not be empty");
        for (int idx : declaredWinners) {
            if (idx < 0 || idx >= players.size())
                throw new IllegalArgumentException("invalid player index: " + idx);
            if (players.get(idx).isFolded())
                throw new IllegalArgumentException("player " + idx + " has folded and cannot be declared winner");
        }
        List<Integer> payouts = splitPots(declaredWinners);
        ShowdownResult result = new ShowdownResult(List.copyOf(declaredWinners), null, payouts);
        lastShowdown = result;
        return result;
    }

    public LegalActions legalActions() {
        if (status != GameStatus.IN_PROGRESS || currentPlayer < 0 || currentPlayer >= players.size()) {
            return null;
        }
        return LegalActions.from(tableState(), playerState(currentPlayer));
    }

    private TableState tableState() {
        return new TableState(street, bigBlindSize, currentBet, lastRaiseSize, raiseOpen);
    }

    private PlayerState playerState(int playerIndex) {
        Player player = players.get(playerIndex);
        return new PlayerState(player.getStack(), player.getContributed(),
                player.isFolded(), player.isAllIn(), acted[playerIndex]);
    }

    public Action applyAction(int playerIndex, Action action) {
        if (status != GameStatus.IN_PROGRESS)
            throw new IllegalStateException("game not in progress");
        if (playerIndex != currentPlayer)
            throw new IllegalStateException("not current player");

        Player p = players.get(playerIndex);
        ActionValidator.validate(tableState(), playerState(playerIndex), action);

        int previousContribution = p.getContributed();
        switch (action.type()) {
            case FOLD -> {
                players.get(playerIndex).setFolded(true);
                acted[playerIndex] = true;
            }
            case CHECK -> acted[playerIndex] = true;
            case CALL -> {
                // 金額指定（追加で払う額）は検証済みのため、自動コールと同じ合計拠出額にする
                commitBet(playerIndex, Math.min(currentBet, p.getContributed() + p.getStack()));
                acted[playerIndex] = true;
            }
            case BET -> {
                commitBet(playerIndex, action.amount());
                currentBet = action.amount();
                lastRaiseSize = action.amount();
                resetActedExcept(playerIndex);
                raiseOpen = true;
            }
            case RAISE -> {
                int raiseSize = action.amount() - currentBet;
                commitBet(playerIndex, action.amount());
                currentBet = action.amount();
                lastRaiseSize = raiseSize;
                resetActedExcept(playerIndex);
                raiseOpen = true;
            }
            case ALL_IN -> {
                int target = p.getContributed() + p.getStack();
                commitBet(playerIndex, target);
                if (target > currentBet) {
                    int raiseSize = target - currentBet;
                    int previousBet = currentBet;
                    currentBet = target;
                    if (raiseSize >= ActionValidator.minRaiseSize(bigBlindSize, previousBet)) {
                        lastRaiseSize = raiseSize;
                        raiseOpen = true;
                        resetActedExcept(playerIndex);
                    } else {
                        raiseOpen = false;
                        acted[playerIndex] = true;
                    }
                } else {
                    acted[playerIndex] = true;
                }
            }
        }

        int amount = switch (action.type()) {
            case CALL -> p.getContributed() - previousContribution;
            case BET, RAISE, ALL_IN -> p.getContributed();
            default -> 0;
        };
        Action applied = Action.of(action.type(), amount);

        // If only 1 non-folded player remains, auto-resolve
        if (remainingActive() <= 1) {
            List<Integer> winners = remainingIndexes();
            List<Integer> payouts = splitPots(winners);
            ShowdownResult result = new ShowdownResult(winners, new HandValue(HandRank.HIGH_CARD, List.of()), payouts);
            lastShowdown = result;
            foldWin = true;
            applyPayouts(payouts);
            return applied;
        }

        if (isBettingRoundComplete()) {
            if (activeCount() <= 1) {
                runOutBoard();
                return applied;
            }
            if (street == Street.RIVER) {
                status = GameStatus.SHOWDOWN;
                return applied;
            }
            advanceStreet();
            return applied;
        }

        currentPlayer = nextToAct(currentPlayer);
        return applied;
    }

    public ShowdownResult resolveShowdown() {
        if (status != GameStatus.SHOWDOWN)
            throw new IllegalStateException("showdown not available in status " + status);
        if (community.size() < PokerConstants.COMMUNITY_CARDS)
            throw new IllegalStateException("community cards incomplete");

        Map<Integer, HandValue> handValues = new HashMap<>();
        HandValue best = new HandValue(HandRank.HIGH_CARD, List.of(Rank.TWO));
        List<Integer> winners = new ArrayList<>();

        for (int i = 0; i < players.size(); i++) {
            Player p = players.get(i);
            if (p.isFolded()) continue;
            if (p.isSittingOut()) continue;
            Card[] seven = buildSeven(p.getHole(), community);
            HandValue val = HandEvaluator.eval7(seven);
            handValues.put(i, val);
            int cmp = val.compareTo(best);
            if (cmp > 0) {
                best = val;
                winners.clear();
                winners.add(i);
            } else if (cmp == 0) {
                winners.add(i);
            }
        }
        if (winners.isEmpty())
            throw new IllegalStateException("no active players at showdown");

        List<Integer> payouts = splitPots(handValues);
        ShowdownResult result = new ShowdownResult(List.copyOf(winners), best, payouts);
        lastShowdown = result;
        return result;
    }

    public void applyPayouts(List<Integer> payouts) {
        if (payouts.size() != players.size())
            throw new IllegalArgumentException("payouts length mismatch");
        for (int i = 0; i < players.size(); i++) {
            players.get(i).setStack(players.get(i).getStack() + payouts.get(i));
        }
        pot = 0;
        currentBet = 0;
        lastRaiseSize = bigBlindSize;
        status = GameStatus.FINISHED;
    }

    public boolean canStartHand() {
        return countPlayersWithChips() >= PokerConstants.MIN_PLAYERS;
    }

    /**
     * 席が進行中のハンド（ショーダウン待ちを含む）に参加しているかを返す。
     * スタックが 0、フォールド済み、そのハンド全体の拠出額が 0 の席は参加していないとみなす。
     */
    public boolean isSeatInActiveHand(int seatIndex) {
        boolean handActive = (status == GameStatus.IN_PROGRESS && pot > 0) || status == GameStatus.SHOWDOWN;
        if (!handActive) {
            return false;
        }
        Player player = players.get(seatIndex);
        boolean bustedOutsideHand = player.getStack() == 0 && player.isFolded()
                && player.getContributed() == 0 && player.getTotalContrib() == 0;
        return !bustedOutsideHand;
    }

    // ---- private helpers ----

    private void advanceStreet() {
        street = street.next();
        for (int i = 0; i < players.size(); i++) {
            players.get(i).setContributed(0);
            acted[i] = false;
        }
        currentBet = 0;
        lastRaiseSize = bigBlindSize;
        raiseOpen = true;
        // deck == null はオフラインモード（物理カード使用）。カード操作をスキップする。
        if (deck != null) {
            burn();
            switch (street) {
                case FLOP -> { community.add(draw()); community.add(draw()); community.add(draw()); }
                case TURN, RIVER -> community.add(draw());
                default -> {}
            }
        }
        currentPlayer = firstToAct();
    }

    private void postAnte(int playerIndex, int amount) {
        if (amount <= 0) return;
        Player p = players.get(playerIndex);
        if (p.isFolded() || p.isSittingOut()) return;
        int actual = Math.min(amount, p.getStack());
        if (actual == 0) return;
        p.setStack(p.getStack() - actual);
        p.setTotalContrib(p.getTotalContrib() + actual);
        if (p.getStack() == 0) p.setAllIn(true);
        pot += actual;
    }

    private void postBlind(int playerIndex, int amount) {
        if (amount <= 0) return;
        Player p = players.get(playerIndex);
        if (p.getStack() < amount) amount = p.getStack();
        if (amount == 0) return;
        p.setStack(p.getStack() - amount);
        p.setContributed(p.getContributed() + amount);
        p.setTotalContrib(p.getTotalContrib() + amount);
        if (p.getStack() == 0) p.setAllIn(true);
        pot += amount;
    }

    private void commitBet(int playerIndex, int target) {
        Player p = players.get(playerIndex);
        int current = p.getContributed();
        if (target < current) return;
        int delta = target - current;
        if (delta > p.getStack()) {
            delta = p.getStack();
            target = current + delta;
        }
        p.setStack(p.getStack() - delta);
        p.setContributed(target);
        p.setTotalContrib(p.getTotalContrib() + delta);
        if (p.getStack() == 0) p.setAllIn(true);
        pot += delta;
    }

    private Card draw() {
        return deck.get(deckPos++);
    }

    private void burn() {
        draw();
    }

    private void resetActed() {
        for (int i = 0; i < acted.length; i++) acted[i] = false;
    }

    private void resetActedExcept(int playerIndex) {
        for (int i = 0; i < acted.length; i++) {
            if (i == playerIndex) {
                acted[i] = true;
            } else if (isActive(i)) {
                acted[i] = false;
            } else {
                acted[i] = true;
            }
        }
    }

    private boolean isActive(int i) {
        return !players.get(i).isFolded() && !players.get(i).isAllIn();
    }

    private int remainingActive() {
        int count = 0;
        for (Player p : players) {
            if (!p.isFolded() && !p.isSittingOut()) count++;
        }
        return count;
    }

    private List<Integer> remainingIndexes() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            if (!players.get(i).isFolded()) out.add(i);
        }
        return out;
    }

    private int activeCount() {
        int count = 0;
        for (int i = 0; i < players.size(); i++) if (isActive(i)) count++;
        return count;
    }

    private boolean isBettingRoundComplete() {
        for (int i = 0; i < players.size(); i++) {
            Player p = players.get(i);
            if (p.isFolded()) continue;
            if (p.isAllIn()) continue;
            if (p.isSittingOut()) continue;
            if (p.getContributed() != currentBet) return false;
            if (!acted[i]) return false;
        }
        return true;
    }

    private int firstToAct() {
        if (street == Street.PREFLOP) {
            int lastBlindIdx = straddleIdx >= 0 ? straddleIdx : bigBlindIdx;
            return nextActive(lastBlindIdx);
        }
        return nextActive(buttonIndex);
    }

    /**
     * 次のハンドでUTGになるプレイヤーのインデックスを返す。
     * ストラドル選択UIの表示用。3人未満の場合は -1 を返す。
     */
    public int computeNextUtgIdx() {
        if (countPlayersWithChips() <= 2) return -1;
        int nextButton = isWaitingForFirstHand() && players.get(buttonIndex).getStack() > 0
                ? buttonIndex : nextActiveByStack(buttonIndex);
        int nextSB = nextActiveByStack(nextButton);
        int nextBB = nextActiveByStack(nextSB);
        return nextActiveByStack(nextBB);
    }

    private int countPlayersWithChips() {
        // startHand clears sittingOut before selecting players for the new hand.
        int count = 0;
        for (Player p : players) {
            if (p.getStack() > 0) count++;
        }
        return count;
    }

    private int nextActiveByStack(int from) {
        int n = players.size();
        for (int i = 1; i <= n; i++) {
            int idx = (from + i) % n;
            Player p = players.get(idx);
            if (p.getStack() <= 0) continue;
            return idx;
        }
        return from;
    }

    private int nextToAct(int from) {
        return nextActive(from);
    }

    private int nextActive(int from) {
        int n = players.size();
        for (int i = 1; i <= n; i++) {
            int idx = (from + i) % n;
            Player p = players.get(idx);
            if (p.isFolded()) continue;
            if (p.isAllIn()) continue;
            if (p.isSittingOut()) continue;
            return idx;
        }
        return from;
    }

    // ---- showdown / side-pot helpers ----

    private static Card[] buildSeven(Card[] hole, List<Card> community) {
        Card[] out = new Card[PokerConstants.TOTAL_EVAL_CARDS];
        out[0] = hole[0];
        out[1] = hole[1];
        for (int i = 0; i < PokerConstants.COMMUNITY_CARDS; i++) out[PokerConstants.HOLE_CARDS + i] = community.get(i);
        return out;
    }

    // フォールドウィン用：勝者リストを直接渡す
    private List<Integer> splitPots(List<Integer> winners) {
        int[] payouts = new int[players.size()];
        List<SidePot> pots = buildSidePots();
        for (SidePot sp : pots) {
            List<Integer> eligible = intersect(sp.eligible(), winners);
            if (eligible.isEmpty()) continue;
            int base = sp.amount() / eligible.size();
            int rem = sp.amount() % eligible.size();
            for (int idx : eligible) payouts[idx] += base;
            distributeRemainder(payouts, eligible, rem);
        }
        List<Integer> result = new ArrayList<>(players.size());
        for (int v : payouts) result.add(v);
        return result;
    }

    // ショーダウン用：サイドポットごとに eligible 内の最強ハンドを再評価する
    private List<Integer> splitPots(Map<Integer, HandValue> handValues) {
        int[] payouts = new int[players.size()];
        List<SidePot> pots = buildSidePots();
        for (SidePot sp : pots) {
            List<Integer> potWinners = findPotWinners(sp.eligible(), handValues);
            if (potWinners.isEmpty()) continue;
            int base = sp.amount() / potWinners.size();
            int rem = sp.amount() % potWinners.size();
            for (int idx : potWinners) payouts[idx] += base;
            distributeRemainder(payouts, potWinners, rem);
        }
        List<Integer> result = new ArrayList<>(players.size());
        for (int v : payouts) result.add(v);
        return result;
    }

    private List<Integer> findPotWinners(List<Integer> eligible, Map<Integer, HandValue> handValues) {
        HandValue best = null;
        List<Integer> winners = new ArrayList<>();
        for (int idx : eligible) {
            HandValue val = handValues.get(idx);
            if (val == null) continue;
            if (best == null || val.compareTo(best) > 0) {
                best = val;
                winners.clear();
                winners.add(idx);
            } else if (val.compareTo(best) == 0) {
                winners.add(idx);
            }
        }
        return winners;
    }

    private record SidePot(int amount, List<Integer> eligible) {}

    private List<SidePot> buildSidePots() {
        record Entry(int index, int contrib) {}
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            int tc = players.get(i).getTotalContrib();
            if (tc > 0) entries.add(new Entry(i, tc));
        }
        if (entries.isEmpty()) return List.of();
        entries.sort(Comparator.comparingInt(Entry::contrib));

        List<SidePot> pots = new ArrayList<>();
        List<Entry> remaining = new ArrayList<>(entries);
        int prev = 0;
        while (!remaining.isEmpty()) {
            int level = remaining.get(0).contrib();
            int amount = (level - prev) * remaining.size();
            List<Integer> eligible = new ArrayList<>();
            for (Entry e : remaining) {
                if (!players.get(e.index()).isFolded()) eligible.add(e.index());
            }
            pots.add(new SidePot(amount, eligible));
            prev = level;
            List<Entry> next = new ArrayList<>();
            for (Entry e : remaining) {
                if (e.contrib() > level) next.add(e);
            }
            remaining = next;
        }
        return pots;
    }

    private static List<Integer> intersect(List<Integer> eligible, List<Integer> winners) {
        Set<Integer> set = new HashSet<>(winners);
        List<Integer> out = new ArrayList<>();
        for (int e : eligible) if (set.contains(e)) out.add(e);
        return out;
    }

    // 端数はポットの勝者に 1 チップずつ配る。順番は low_index なら席番号の昇順、button_left ならボタンの左から時計回り。
    // winners はサイドポット構築の都合で拠出額順に並んでいるため、必ず並べ直す。
    private void distributeRemainder(int[] payouts, List<Integer> winners, int rem) {
        if (rem <= 0) return;
        List<Integer> order;
        if (oddChipRule == OddChipRule.BUTTON_LEFT) {
            order = orderByButtonLeft(winners);
        } else {
            order = new ArrayList<>(winners);
            Collections.sort(order);
        }
        for (int i = 0; i < rem; i++) payouts[order.get(i % order.size())]++;
    }

    private List<Integer> orderByButtonLeft(List<Integer> winners) {
        Set<Integer> set = new HashSet<>(winners);
        List<Integer> out = new ArrayList<>();
        int n = players.size();
        for (int i = 1; i <= n; i++) {
            int idx = (buttonIndex + i) % n;
            if (set.contains(idx)) out.add(idx);
        }
        return out;
    }

    // ---- getters ----

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public List<Player> getPlayers() { return players; }
    public List<Card> getDeck() { return deck; }
    public void setDeck(List<Card> deck) { this.deck = deck; }
    public int getDeckPos() { return deckPos; }
    public void setDeckPos(int deckPos) { this.deckPos = deckPos; }
    public List<Card> getCommunity() { return community; }

    /**
     * 指定プレイヤーの現在の手を返します。
     *
     * <p>ハンド進行中（{@code IN_PROGRESS}）で、フォールドしておらず、ホールカードが配られている場合のみ値を返します。
     * ショーダウン以降は {@code last_showdown} が役を示すため返しません。
     *
     * @param playerIndex プレイヤーのインデックス
     * @return 現在の手。条件を満たさない場合は空
     */
    public Optional<CurrentHand> currentHandOf(int playerIndex) {
        if (status != GameStatus.IN_PROGRESS || playerIndex < 0 || playerIndex >= players.size()) {
            return Optional.empty();
        }
        Player p = players.get(playerIndex);
        if (p.isFolded() || p.getHole() == null) {
            return Optional.empty();
        }
        return CurrentHand.evaluate(List.of(p.getHole()), community);
    }
    public int getPot() { return pot; }
    public void setPot(int pot) { this.pot = pot; }
    public int getButtonIndex() { return buttonIndex; }
    public int getSmallBlindIdx() { return smallBlindIdx; }
    public int getBigBlindIdx() { return bigBlindIdx; }
    public int getCurrentPlayer() { return currentPlayer; }
    public int getCurrentBet() { return currentBet; }
    public int getLastRaiseSize() { return lastRaiseSize; }
    public int getBigBlindSize() { return bigBlindSize; }
    public Street getStreet() { return street; }
    public GameStatus getStatus() { return status; }
    public boolean[] getActed() { return acted; }
    public OddChipRule getOddChipRule() { return oddChipRule; }
    public boolean isRaiseOpen() { return raiseOpen; }
    public boolean isFoldWin() { return foldWin; }
    public LastAction getLastAction() { return lastAction; }

    public void setLastAction(LastAction lastAction) { this.lastAction = lastAction; }

    public ShowdownResult getLastShowdown() { return lastShowdown; }
    public void setStatus(GameStatus status) { this.status = status; }
    public void setPlayers(List<Player> players) { this.players = players; }
    public void setCommunity(List<Card> community) { this.community = community; }
    public void setButtonIndex(int buttonIndex) { this.buttonIndex = buttonIndex; }
    public void setSmallBlindIdx(int smallBlindIdx) { this.smallBlindIdx = smallBlindIdx; }
    public void setBigBlindIdx(int bigBlindIdx) { this.bigBlindIdx = bigBlindIdx; }
    public void setCurrentPlayer(int currentPlayer) { this.currentPlayer = currentPlayer; }
    public void setCurrentBet(int currentBet) { this.currentBet = currentBet; }
    public void setLastRaiseSize(int lastRaiseSize) { this.lastRaiseSize = lastRaiseSize; }
    public void setBigBlindSize(int bigBlindSize) { this.bigBlindSize = bigBlindSize; }
    public void setStreet(Street street) { this.street = street; }
    public void setActed(boolean[] acted) { this.acted = acted; }
    public void setOddChipRule(OddChipRule oddChipRule) { this.oddChipRule = oddChipRule; }
    public void setRaiseOpen(boolean raiseOpen) { this.raiseOpen = raiseOpen; }
    public void setFoldWin(boolean foldWin) { this.foldWin = foldWin; }
    public void setLastShowdown(ShowdownResult lastShowdown) { this.lastShowdown = lastShowdown; }
    public int getAnte() { return ante; }
    public void setAnte(int ante) { this.ante = ante; }
    public boolean isStraddleEnabled() { return straddleEnabled; }
    public void setStraddleEnabled(boolean straddleEnabled) { this.straddleEnabled = straddleEnabled; }
    public int getStraddleIdx() { return straddleIdx; }
    public void setStraddleIdx(int straddleIdx) { this.straddleIdx = straddleIdx; }
    public boolean isNextHandStraddle() { return nextHandStraddle; }
    public void setNextHandStraddle(boolean nextHandStraddle) { this.nextHandStraddle = nextHandStraddle; }
    public java.util.Map<Integer, Boolean> getShowdownDeclarations() { return showdownDeclarations; }
    public void setShowdownDeclarations(java.util.Map<Integer, Boolean> d) { this.showdownDeclarations = d != null ? d : new java.util.HashMap<>(); }
}
