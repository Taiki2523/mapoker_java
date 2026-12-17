package com.mapoker.application.table;

import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.ports.OfflinePlayerRepository.OfflinePlayerData;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.ShowdownResult;
import com.mapoker.domain.rules.Action;
import com.mapoker.domain.rules.ActionType;
import com.mapoker.domain.rules.Street;
import com.mapoker.infrastructure.config.GameProperties;
import com.mapoker.infrastructure.config.WalletProperties;
import com.mapoker.infrastructure.messaging.GameEventPublisher;
import com.mapoker.infrastructure.persistence.InMemoryGameRepository;
import com.mapoker.infrastructure.persistence.InMemoryOfflinePlayerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * オフライン卓の着席・リバイがハンドの進行中に席の状態を変えないことを確認する。
 */
class OfflineSessionServiceTest {

    private TableStore store;
    private InMemoryGameRepository gameRepo;
    private GameReadService gameRead;
    private GameLifecycleService gameLifecycle;
    private InMemoryOfflinePlayerRepository offlineRepo;
    private OfflineSessionService service;
    private String tableId;
    private String gameId;
    private String inviteCode;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        ObjectProvider<GameEventPublisher> publisher = mock(ObjectProvider.class);
        gameRepo = new InMemoryGameRepository();
        gameRead = new GameReadService(gameRepo);
        store = new TableStore();
        gameLifecycle = new GameLifecycleService(gameRepo, gameRead, publisher, mock(GameActionService.class), store);
        var query = new TableQueryService(store, gameRead, () -> false);
        offlineRepo = new InMemoryOfflinePlayerRepository();
        service = new OfflineSessionService(store, query, gameLifecycle, gameRead, offlineRepo, publisher,
                new TableEventPublisher(publisher, gameRead));
        var lifecycle = new TableLifecycleService(store, query, gameLifecycle, gameRead,
                new GameProperties(OddChipRule.LOW_INDEX, "Player"),
                new WalletProperties(10000, 1000, 24, 20, 100, List.of()));
        tableId = lifecycle.createOfflineTable(
                new TableLifecycleService.CreateOfflineTableInput("T", 3, 10, "public")).table().id();
        gameId = store.tables.get(tableId).gameId();
        inviteCode = store.tables.get(tableId).inviteCode();
    }

    private int stackOf(int seat) {
        return gameLifecycle.getSeatStack(gameId, seat);
    }

    private int buyInOf(int seat) {
        return offlineRepo.findByGameId(gameId).stream()
                .filter(p -> p.seatIndex() == seat)
                .mapToInt(OfflinePlayerData::offlineBuyIn)
                .sum();
    }

    @Test
    void seatInActiveHandCannotRebuyUntilHandEnds() {
        int alice = 0;
        int bob = 1;
        service.seatPlayer(tableId, alice, "alice", 500, inviteCode);
        service.seatPlayer(tableId, bob, "bob", 1000, inviteCode);
        service.seatPlayer(tableId, 2, "carol", 1000, inviteCode);
        GameState game = gameLifecycle.startHand(gameId, 10, false, true);
        while (game.getStreet() == Street.PREFLOP) {
            int current = game.getCurrentPlayer();
            game.applyAction(current, current == alice
                    ? Action.of(ActionType.RAISE, 500) : Action.of(ActionType.CALL, 0));
        }
        gameRepo.update(gameId, game);
        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(stackOf(alice)).isZero();
        int bobStack = stackOf(bob);

        assertThatThrownBy(() -> service.seatPlayer(tableId, alice, "alice", 700, inviteCode))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.seatPlayer(tableId, bob, "bob", 300, inviteCode))
                .isInstanceOf(IllegalStateException.class);
        assertThat(stackOf(alice)).isZero();
        assertThat(stackOf(bob)).isEqualTo(bobStack);
        assertThat(buyInOf(alice)).isEqualTo(500);
        assertThat(buyInOf(bob)).isEqualTo(1000);

        game = gameRead.getGame(gameId);
        while (game.getStatus() == GameStatus.IN_PROGRESS) {
            game.applyAction(game.getCurrentPlayer(), Action.of(ActionType.CHECK, 0));
        }
        gameRepo.update(gameId, game);
        assertThat(game.getStatus()).isEqualTo(GameStatus.SHOWDOWN);
        assertThatThrownBy(() -> service.seatPlayer(tableId, alice, "alice", 700, inviteCode))
                .isInstanceOf(IllegalStateException.class);
        assertThat(stackOf(alice)).isZero();
        assertThat(buyInOf(alice)).isEqualTo(500);

        game = gameRead.getGame(gameId);
        ShowdownResult showdown = game.resolveShowdownManual(List.of(bob));
        game.applyPayouts(showdown.payouts());
        gameRepo.update(gameId, game);
        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);

        service.seatPlayer(tableId, alice, "alice", 700, inviteCode);

        assertThat(stackOf(alice)).isEqualTo(700);
        assertThat(buyInOf(alice)).isEqualTo(1200);
    }
}
