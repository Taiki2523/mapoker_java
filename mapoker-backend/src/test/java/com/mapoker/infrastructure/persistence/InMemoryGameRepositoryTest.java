package com.mapoker.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapoker.application.game.ActionRecord;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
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

        assertThat(repo.findById("g1")).containsSame(g);
        assertThat(repo.findActionsByGameId("g1")).extracting(ActionRecord::seq).containsExactly(1, 2, 3);
        assertThat(repo.findActionsByGameId("g1")).extracting(ActionRecord::actionType)
                .containsExactly(ActionType.CHECK, ActionType.SHOWDOWN, ActionType.PAYOUT);
    }
}
