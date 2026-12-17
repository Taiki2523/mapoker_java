package com.mapoker.application.history;

import com.mapoker.application.table.TableRecord;
import com.mapoker.infrastructure.persistence.InMemoryHandHistoryRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserTableHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * {@link HandHistoryService} の単体テスト。Spring を起動せず InMemory リポジトリを使う。
 */
class HandHistoryServiceTest {

    private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

    private InMemoryHandHistoryRepository handRepo;
    private UserTableHistoryService userTableHistory;
    private HandHistoryService service;

    @BeforeEach
    void setUp() {
        handRepo = spy(new InMemoryHandHistoryRepository());
        userTableHistory = new UserTableHistoryService(new InMemoryUserTableHistoryRepository());
        service = new HandHistoryService(handRepo, userTableHistory);
    }

    @Test
    void recordIgnoresEntriesWithoutTableId() {
        service.record(null);
        service.record(entry(null, 1));
        service.record(entry("  ", 2));

        assertThat(handRepo.findRecentByTableIds(List.of("  "), 10)).isEmpty();
    }

    @Test
    void listRecentReturnsHandsOfTablesTheUserJoinedNewestFirst() {
        userTableHistory.recordJoin("alice", table("t1"), 0);
        userTableHistory.recordJoin("alice", table("t2"), 1);
        userTableHistory.recordJoin("bob", table("t3"), 0);
        service.record(entry("t1", 1));
        service.record(entry("t2", 3));
        service.record(entry("t1", 2));
        service.record(entry("t3", 4));

        List<HandHistoryEntry> recent = service.listRecentForUser("  alice ");

        assertThat(recent).extracting(HandHistoryEntry::handId).containsExactly("h3", "h2", "h1");
    }

    @Test
    void listRecentCountsRejoinedTableOnce() {
        userTableHistory.recordJoin("alice", table("t1"), 0);
        userTableHistory.recordLeave("alice", "t1", 0);
        userTableHistory.recordJoin("alice", table("t1"), 2);
        service.record(entry("t1", 1));
        assertThat(userTableHistory.listRecent("alice")).hasSize(2);

        assertThat(service.listRecentForUser("alice")).extracting(HandHistoryEntry::handId).containsExactly("h1");
        // リポジトリ側でも重複は除かれるため、サービスが重複を除いて渡していることを直接確かめる
        verify(handRepo).findRecentByTableIds(List.of("t1"), 20);
    }

    @Test
    void listRecentAppliesLimitAndClampsNonPositiveLimitToOne() {
        userTableHistory.recordJoin("alice", table("t1"), 0);
        for (int i = 1; i <= 5; i++) service.record(entry("t1", i));

        assertThat(service.listRecentForUser("alice", 2)).extracting(HandHistoryEntry::handId)
                .containsExactly("h5", "h4");
        assertThat(service.listRecentForUser("alice", 0)).extracting(HandHistoryEntry::handId)
                .containsExactly("h5");
        // リポジトリ側でも下限 1 に丸めるため、サービスが 1 を渡していることを直接確かめる
        verify(handRepo).findRecentByTableIds(List.of("t1"), 2);
        verify(handRepo).findRecentByTableIds(List.of("t1"), 1);
    }

    @Test
    void listRecentIsEmptyForUserWithoutTables() {
        service.record(entry("t1", 1));

        assertThat(service.listRecentForUser("nobody")).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void listRecentIsEmptyForBlankUsername(String username) {
        userTableHistory.recordJoin("alice", table("t1"), 0);
        service.record(entry("t1", 1));

        assertThat(service.listRecentForUser(username)).isEmpty();
    }

    @Test
    void playerSnapshotFallsBackToSeatNameAndNormalizesLists() {
        var snapshot = new HandHistoryEntry.PlayerSnapshot(" ", 2, 100, 90, false, null);
        var hand = new HandHistoryEntry("t1", "h", null, null, 0, "preflop", BASE);

        assertThat(snapshot.name()).isEqualTo("Seat 3");
        assertThat(snapshot.holeCards()).isEmpty();
        assertThat(hand.players()).isEmpty();
        assertThat(hand.winners()).isEmpty();
    }

    private static HandHistoryEntry entry(String tableId, int n) {
        var player = new HandHistoryEntry.PlayerSnapshot("alice", 0, 100, 110, false, List.of("??", "??"));
        return new HandHistoryEntry(tableId, "h" + n, List.of(player), List.of(0), 20, "river",
                BASE.plusSeconds(n));
    }

    private static TableRecord table(String id) {
        return new TableRecord(id, id, "Table " + id, "ring", 5, 10, 200, 1000, 6,
                List.of("casual"), "public", "waiting", id, BASE, false, 0, false, null);
    }
}
