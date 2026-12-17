package com.mapoker.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mapoker.application.game.ActionRecord;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.domain.game.ShowdownResult;
import com.mapoker.domain.card.Rank;
import com.mapoker.domain.hand.HandRank;
import com.mapoker.domain.hand.HandValue;
import java.util.ArrayList;
import com.mapoker.domain.rules.ActionType;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class InMemoryGameRepositoryTest {

    @Test
    void updateWithActionsStoresStateAndAllActionsInOrder() {
        InMemoryGameRepository repo = new InMemoryGameRepository();
        GameState g = GameState.newGame(List.of(new Player("a", 100), new Player("b", 100)), 0, 10,
                new Random(1), OddChipRule.LOW_INDEX);
        repo.create("g1", g);

        repo.update("g1", g, List.of(
                new ActionRecord(1, 0, ActionType.CHECK, 0),
                new ActionRecord(2, 0, ActionType.SHOWDOWN, 0, "Flush"),
                new ActionRecord(3, 0, ActionType.PAYOUT, 20, null)));

        assertThat(repo.findById("g1")).get().extracting(GameState::getId).isEqualTo("g1");
        assertThat(repo.findActionsByGameId("g1")).extracting(ActionRecord::seq).containsExactly(1, 2, 3);
        assertThat(repo.findActionsByGameId("g1")).extracting(ActionRecord::actionType)
                .containsExactly(ActionType.CHECK, ActionType.SHOWDOWN, ActionType.PAYOUT);
    }

    @Test
    void callerMutationIsInvisibleUntilUpdateCommits() {
        InMemoryGameRepository repo = new InMemoryGameRepository();
        GameState g = GameState.newGame(List.of(new Player("a", 100), new Player("b", 100)), 0, 10,
                new Random(1), OddChipRule.LOW_INDEX);
        repo.create("g1", g);
        g.getPlayers().get(0).setStack(1);

        GameState working = repo.findById("g1").orElseThrow();
        working.getPlayers().get(0).setStack(50);
        working.setPot(50);
        working.getCommunity().add(working.getDeck().get(0));

        GameState stored = repo.findById("g1").orElseThrow();
        assertThat(stored.getPlayers().get(0).getStack()).isEqualTo(100);
        assertThat(stored.getPot()).isZero();
        assertThat(stored.getCommunity()).isEmpty();
        assertThat(repo.findAll()).singleElement().extracting(GameState::getPot).isEqualTo(0);

        repo.update("g1", working);
        working.getPlayers().get(0).setStack(7);

        assertThat(repo.findById("g1").orElseThrow().getPlayers().get(0).getStack()).isEqualTo(50);
        assertThat(repo.findById("g1").orElseThrow().getPot()).isEqualTo(50);
    }

    @Test
    void lastShowdownOfFetchedStateCannotChangeStoredState() {
        InMemoryGameRepository repo = new InMemoryGameRepository();
        GameState g = GameState.newGame(List.of(new Player("a", 100), new Player("b", 100)), 0, 10,
                new Random(1), OddChipRule.LOW_INDEX);
        List<Integer> winners = new ArrayList<>(List.of(0));
        List<Integer> payouts = new ArrayList<>(List.of(20, 0));
        List<Rank> kickers = new ArrayList<>(List.of(Rank.ACE));
        g.setLastShowdown(new ShowdownResult(winners, new HandValue(HandRank.HIGH_CARD, kickers), payouts));
        repo.create("g1", g);
        winners.add(1);
        payouts.set(0, 999);
        kickers.add(Rank.KING);

        ShowdownResult fetched = repo.findById("g1").orElseThrow().getLastShowdown();
        assertThatThrownBy(() -> fetched.payouts().set(0, 999)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> fetched.winnerIndexes().add(1)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> fetched.bestHand().kickers().add(Rank.KING))
                .isInstanceOf(UnsupportedOperationException.class);

        ShowdownResult stored = repo.findById("g1").orElseThrow().getLastShowdown();
        assertThat(stored.winnerIndexes()).containsExactly(0);
        assertThat(stored.payouts()).containsExactly(20, 0);
        assertThat(stored.bestHand().kickers()).containsExactly(Rank.ACE);
    }
}
