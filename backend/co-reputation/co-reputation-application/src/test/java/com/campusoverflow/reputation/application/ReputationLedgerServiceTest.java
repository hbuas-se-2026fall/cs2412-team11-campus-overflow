package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.reputation.api.event.ReputationChangedEvent;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryAccounts;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryBadges;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryLedger;
import com.campusoverflow.reputation.application.ReputationTestFixtures.RecordingEvents;
import com.campusoverflow.reputation.domain.BadgeType;
import com.campusoverflow.reputation.domain.LedgerEntry;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationReason;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReputationLedgerServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private InMemoryAccounts accounts;
    private InMemoryLedger ledger;
    private InMemoryBadges badges;
    private RecordingEvents events;
    private ReputationLedgerService service;

    @BeforeEach
    void setUp() {
        accounts = new InMemoryAccounts();
        ledger = new InMemoryLedger();
        badges = new InMemoryBadges();
        events = new RecordingEvents();
        BadgeService badgeService = new BadgeService(badges, events, CLOCK);
        service = new ReputationLedgerService(accounts, ledger, badgeService, events, CLOCK);
    }

    @Test
    @DisplayName("记账：改余额、追加流水、发布事件并按阈值授予徽章")
    void recordAppliesDeltaAndPublishesEvent() {
        accounts.put(ReputationAccount.open(5L, 0));

        boolean recorded = service.record(5L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 120, "ANSWER", 77L);

        assertThat(recorded).isTrue();
        assertThat(accounts.get(5L).reputation()).isEqualTo(120);

        LedgerEntry entry = ledger.entries().get(0);
        assertThat(entry.userId()).isEqualTo(5L);
        assertThat(entry.eventId()).isEqualTo("evt-1");
        assertThat(entry.reason()).isEqualTo(ReputationReason.ANSWER_ACCEPTED);
        assertThat(entry.delta()).isEqualTo(120);
        assertThat(entry.refType()).isEqualTo("ANSWER");
        assertThat(entry.refId()).isEqualTo(77L);
        assertThat(entry.createdAt()).isEqualTo(NOW);

        ReputationChangedEvent event = events.single(ReputationChangedEvent.class);
        assertThat(event.userId()).isEqualTo(5L);
        assertThat(event.delta()).isEqualTo(120);
        assertThat(event.reputation()).isEqualTo(120);
        assertThat(event.reason()).isEqualTo("ANSWER_ACCEPTED");
        assertThat(event.occurredAt()).isEqualTo(NOW);

        assertThat(badges.typesOf(5L)).containsExactly(BadgeType.REPUTATION_100);
    }

    @Test
    @DisplayName("记账：增量为 0 时视为无需记账")
    void recordIgnoresZeroDelta() {
        boolean recorded = service.record(5L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 0, "ANSWER", 77L);

        assertThat(recorded).isFalse();
        assertThat(ledger.entries()).isEmpty();
        assertThat(events.published()).isEmpty();
        assertThat(accounts.size()).isZero();
    }

    @Test
    @DisplayName("记账：同一事件重复投递被幂等忽略")
    void recordIgnoresDuplicateEvent() {
        accounts.put(ReputationAccount.open(5L, 0));
        service.record(5L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 15, "ANSWER", 77L);

        boolean second = service.record(5L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 15, "ANSWER", 77L);

        assertThat(second).isFalse();
        assertThat(ledger.entries()).hasSize(1);
        assertThat(accounts.get(5L).reputation()).isEqualTo(15);
        assertThat(events.ofType(ReputationChangedEvent.class)).hasSize(1);
    }

    @Test
    @DisplayName("记账：账户不存在时自动开户，声誉从 0 起算")
    void recordOpensMissingAccount() {
        boolean recorded = service.record(8L, "evt-2", ReputationReason.BOUNTY_AWARDED, 50, "BOUNTY", 5L);

        assertThat(recorded).isTrue();
        ReputationAccount created = accounts.get(8L);
        assertThat(created).isNotNull();
        assertThat(created.reputation()).isEqualTo(50);
        assertThat(created.availablePoints()).isZero();
        assertThat(created.frozenPoints()).isZero();
        assertThat(ledger.entriesOf(8L)).hasSize(1);
    }
}
