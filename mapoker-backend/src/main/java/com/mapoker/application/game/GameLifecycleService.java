package com.mapoker.application.game;

import com.mapoker.application.ports.GameRepository;
import com.mapoker.application.table.TableStore;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Random;
import java.security.SecureRandom;
import java.util.UUID;

/**
 * ゲームの作成・ハンド開始・シート操作を担うサービス。
 * TableMembershipService / TableLifecycleService から呼び出される。
 */
@Service
public class GameLifecycleService {

    private static final String STANDALONE_ID_PREFIX = "game-";

    private final TableStore tableStore;
    private final GameRepository gameRepository;
    private final GameReadService readService;
    private final GameActionService gameAction;
    private final ObjectProvider<GameEventPublisher> eventPublisherProvider;

    public GameLifecycleService(GameRepository gameRepository,
                                GameReadService readService,
                                ObjectProvider<GameEventPublisher> eventPublisherProvider,
                                GameActionService gameAction,
                                TableStore tableStore) {
        this.tableStore = tableStore;
        this.gameRepository = gameRepository;
        this.readService = readService;
        this.gameAction = gameAction;
        this.eventPublisherProvider = eventPublisherProvider;
    }

    public GameState createGame(List<PlayerInput> playerInputs, int buttonIndex, int bigBlind,
                                Long seed, OddChipRule oddChipRule) {
        List<Player> players = playerInputs.stream()
                .map(pi -> new Player(pi.id(), pi.stack()))
                .toList();
        Random rng = seed != null ? new Random(seed) : new SecureRandom();
        GameState state = GameState.newStandaloneGame(players, buttonIndex, bigBlind, rng, oddChipRule);
        String id = STANDALONE_ID_PREFIX + UUID.randomUUID();
        state.setId(id);
        gameRepository.create(id, state);
        return state;
    }

    public static boolean isStandaloneGame(String id) {
        return id.startsWith(STANDALONE_ID_PREFIX);
    }

    public GameState createRingGame(List<PlayerInput> playerInputs, int bigBlind, OddChipRule oddChipRule) {
        return createRingGame(playerInputs, bigBlind, oddChipRule, 0);
    }

    public GameState createRingGame(List<PlayerInput> playerInputs, int bigBlind, OddChipRule oddChipRule, int ante) {
        return createRingGame(playerInputs, bigBlind, oddChipRule, ante, false);
    }

    public GameState createRingGame(List<PlayerInput> playerInputs, int bigBlind, OddChipRule oddChipRule,
                                    int ante, boolean straddleEnabled) {
        List<Player> players = playerInputs.stream()
                .map(pi -> new Player(pi.id(), pi.stack()))
                .toList();
        GameState state = GameState.newGame(players, 0, bigBlind, new SecureRandom(), oddChipRule, ante, straddleEnabled);
        String id = UUID.randomUUID().toString();
        state.setId(id);
        state.setStatus(GameStatus.FINISHED);
        gameRepository.create(id, state);
        return state;
    }

    public GameState startHand(String id, int bigBlind) {
        return startHand(id, bigBlind, false, false);
    }

    public GameState startHand(String id, int bigBlind, boolean doStraddle) {
        return startHand(id, bigBlind, doStraddle, false);
    }

    public GameState startHand(String id, int bigBlind, boolean doStraddle, boolean skipCardDeal) {
        synchronized (tableStore.lock(id)) {
            GameState state = readService.getGame(id);
            state.startHand(bigBlind, doStraddle, skipCardDeal);
            if (!skipCardDeal && state.getStatus() == GameStatus.SHOWDOWN) {
                gameAction.completeShowdownAtStart(id, state);
                return state;
            }
            gameRepository.update(id, state);
            publishGame(id, state);
            if (!skipCardDeal) {
                publishHoleCards(id, state);
            }
            return state;
        }
    }

    public void setStraddleIntent(String id, boolean straddle) {
        synchronized (tableStore.lock(id)) {
            GameState state = readService.getGame(id);
            state.setNextHandStraddle(straddle);
            gameRepository.update(id, state);
        }
    }

    public void setButtonIndex(String tableId, int buttonIndex) {
        synchronized (tableStore.lock(tableId)) {
            GameState state = readService.getGame(tableId);
            state.setButtonIndex(buttonIndex);
            gameRepository.update(tableId, state);
        }
    }

    public void setSeatStack(String tableId, int seatIndex, int amount) {
        synchronized (tableStore.lock(tableId)) {
            GameState state = readService.getGame(tableId);
            state.getPlayers().get(seatIndex).setStack(amount);
            gameRepository.update(tableId, state);
        }
    }

    public void setSittingOut(String tableId, int seatIndex, boolean value) {
        synchronized (tableStore.lock(tableId)) {
            GameState state = readService.getGame(tableId);
            state.getPlayers().get(seatIndex).setSittingOut(value);
            gameRepository.update(tableId, state);
        }
    }

    public int getSeatStack(String tableId, int seatIndex) {
        return readService.getGame(tableId).getPlayers().get(seatIndex).getStack();
    }

    public boolean isBustedSeatOutsideHand(GameState state, int seatIndex) {
        Player player = state.getPlayers().get(seatIndex);
        return player.getStack() == 0 && player.isFolded()
                && player.getContributed() == 0 && player.getTotalContrib() == 0;
    }

    private void publishGame(String tableId, GameState state) {
        GameEventPublisher pub = eventPublisherProvider.getIfAvailable();
        if (pub != null) {
            pub.publishGameState(tableId, state, null);
        }
    }

    private void publishHoleCards(String tableId, GameState state) {
        GameEventPublisher pub = eventPublisherProvider.getIfAvailable();
        if (pub != null) {
            pub.publishHoleCards(tableId, state);
        }
    }

    /** ゲーム作成時のプレイヤー入力パラメータ。 */
    public record PlayerInput(String id, int stack) {}
}
