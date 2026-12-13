package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryAccounts;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryLedger;
import com.campusoverflow.reputation.domain.LedgerEntry;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationReason;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReconciliationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");

    private InMemoryAccounts accounts;
    private InMemoryLedger ledger;
    private ReconciliationService service;

    @BeforeEach
    void setUp() {
        accounts = new InMemoryAccounts();
        ledger = new InMemoryLedger();
        service = new ReconciliationService(accounts, ledger);
    }

    @Test
    @DisplayName("对账：账户余额等于流水之和时无差异")
    void reconcileReturnsEmptyWhenConsistent() {
        accounts.put(ReputationAccount.reconstitute(5L, 30, 0, 0, 1L));
        ledger.append(LedgerEntry.of(5L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 10, "ANSWER", 1L, NOW));
        ledger.append(LedgerEntry.of(5L, "evt-2", ReputationReason.ANSWER_VOTE, 20, "ANSWER", 2L, NOW));

        assertThat(service.reconcile()).isEmpty();
    }

    @Test
    @DisplayName("对账：余额与流水之和不一致时返回差异明细")
    void reconcileReportsMismatch() {
        accounts.put(ReputationAccount.reconstitute(5L, 40, 0, 0, 1L));
        accounts.put(ReputationAccount.reconstitute(6L, 10, 0, 0, 1L));
        ledger.append(LedgerEntry.of(5L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 15, "ANSWER", 1L, NOW));
        ledger.append(LedgerEntry.of(5L, "evt-2", ReputationReason.ANSWER_VOTE, 10, "ANSWER", 2L, NOW));
        ledger.append(LedgerEntry.of(6L, "evt-3", ReputationReason.ANSWER_VOTE, 10, "ANSWER", 3L, NOW));

        assertThat(service.reconcile()).containsExactly(new ReconciliationService.Mismatch(5L, 40, 25L));
    }

    @Test
    @DisplayName("对账：没有流水的账户其流水和按 0 计")
    void reconcileTreatsMissingLedgerAsZero() {
        accounts.put(ReputationAccount.reconstitute(7L, 0, 0, 0, 1L));
        accounts.put(ReputationAccount.reconstitute(8L, 5, 0, 0, 1L));

        assertThat(service.reconcile()).containsExactly(new ReconciliationService.Mismatch(8L, 5, 0L));
    }
}
