package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.reputation.api.event.ReputationChangedEvent;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryAccounts;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryLeaderboardStore;
import com.campusoverflow.reputation.application.ReputationTestFixtures.StubIdentity;
import com.campusoverflow.reputation.application.ReputationTestFixtures.StubProcessedEventStore;
import com.campusoverflow.reputation.domain.ReputationAccount;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LeaderboardServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");

    private InMemoryLeaderboardStore store;
    private InMemoryAccounts accounts;
    private StubIdentity identity;
    private StubProcessedEventStore processed;
    private LeaderboardService service;

    @BeforeEach
    void setUp() {
        store = new InMemoryLeaderboardStore();
        accounts = new InMemoryAccounts();
        identity = new StubIdentity();
        processed = new StubProcessedEventStore();
        service = new LeaderboardService(store, accounts, identity, processed,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("订阅事件：首次处理时把增量写入排行榜存储")
    void reputationChangedIncrementsStore() {
        service.on(new ReputationChangedEvent("evt-1", NOW, 5L, 10, 110, "ANSWER_VOTE"));

        assertThat(store.increments())
                .containsExactly(new InMemoryLeaderboardStore.Increment(5L, 10, NOW));
    }

    @Test
    @DisplayName("订阅事件：重复投递被幂等守卫拦截")
    void reputationChangedIsIdempotent() {
        processed.withAlreadyProcessed("evt-1", LeaderboardService.CONSUMER);

        service.on(new ReputationChangedEvent("evt-1", NOW, 5L, 10, 110, "ANSWER_VOTE"));

        assertThat(store.increments()).isEmpty();
    }

    @Test
    @DisplayName("周期榜：按存储顺序编号并补齐用户信息")
    void topWeekMapsEntriesAndRanks() {
        store.withTopEntries(List.of(new LeaderboardStore.Entry(5L, 120), new LeaderboardStore.Entry(6L, 90)));
        identity.withUser(5L, "小红", true);

        List<LeaderboardEntryView> top = service.top(LeaderboardPeriod.WEEK, 20);

        assertThat(top).containsExactly(
                new LeaderboardEntryView(1, 5L, "小红", true, 120),
                new LeaderboardEntryView(2, 6L, "已注销用户", false, 90));
        assertThat(store.requestedPeriod()).isEqualTo(LeaderboardPeriod.WEEK);
        assertThat(store.requestedAt()).isEqualTo(NOW);
        assertThat(store.requestedLimit()).isEqualTo(20);
    }

    @Test
    @DisplayName("总榜：直接读账户表，不经过排行榜存储")
    void topAllReadsAccountTable() {
        accounts.put(ReputationAccount.reconstitute(5L, 300, 0, 0, 1L));
        accounts.put(ReputationAccount.reconstitute(6L, 120, 0, 0, 1L));
        identity.withUser(5L, "小红", true);
        identity.withUser(6L, "小明", false);

        List<LeaderboardEntryView> top = service.top(LeaderboardPeriod.ALL, 10);

        assertThat(top).extracting(LeaderboardEntryView::userId).containsExactly(5L, 6L);
        assertThat(top.get(0).rank()).isEqualTo(1);
        assertThat(top.get(0).score()).isEqualTo(300L);
        assertThat(top.get(1).displayName()).isEqualTo("小明");
        assertThat(top.get(1).verified()).isFalse();
        assertThat(accounts.lastTopLimit()).isEqualTo(10);
        assertThat(store.requestedPeriod()).isNull();
    }

    @Test
    @DisplayName("榜单长度：limit 被收敛到 1–100")
    void topClampsLimit() {
        service.top(LeaderboardPeriod.MONTH, 0);
        assertThat(store.requestedLimit()).isEqualTo(1);

        service.top(LeaderboardPeriod.MONTH, 500);
        assertThat(store.requestedLimit()).isEqualTo(100);
    }
}
