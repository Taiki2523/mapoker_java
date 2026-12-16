package com.mapoker.application.table;

import com.mapoker.application.game.GameReadService;
import com.mapoker.domain.game.GameState;
import com.mapoker.infrastructure.config.TableResolutionConfig;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TableResolutionPolicyTest {

    @Test
    void registeredTablesOnlyIgnoresUnregisteredGames() {
        GameState game = mock(GameState.class);
        when(game.getId()).thenReturn("unregistered");
        GameReadService reads = mock(GameReadService.class);
        when(reads.listGames()).thenReturn(List.of(game));
        when(reads.getGame("unregistered")).thenReturn(game);
        var service = new TableQueryService(new TableStore(), reads,
                new TableResolutionConfig().registeredTableResolutionPolicy());

        assertThat(service.listTables()).isEmpty();
        assertThatThrownBy(() -> service.getTable("unregistered"))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> service.getMembers("unregistered"))
                .isInstanceOf(NoSuchElementException.class);
    }
}
