package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusoverflow.reputation.api.event.BountyAwardedEvent;
import com.campusoverflow.reputation.api.event.BountyClosedEvent;
import com.campusoverflow.reputation.api.event.BountyOpenedEvent;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryAccounts;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryBadges;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryBounties;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryLedger;
import com.campusoverflow.reputation.application.ReputationTestFixtures.RecordingAudit;
import com.campusoverflow.reputation.application.ReputationTestFixtures.RecordingEvents;
import com.campusoverflow.reputation.application.ReputationTestFixtures.StubIdentity;
import com.campusoverflow.reputation.application.ReputationTestFixtures.StubQa;
import com.campusoverflow.reputation.domain.Bounty;
import com.campusoverflow.reputation.domain.BountyStatus;
import com.campusoverflow.reputation.domain.LedgerEntry;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationReason;
import com.campusoverflow.shared.domain.BusinessRuleException;
import com.campusoverflow.shared.domain.ForbiddenException;
import com.campusoverflow.shared.domain.NotFoundException;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BountyServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Actor TEACHER = new Actor(9L, "王老师", Role.TEACHER);

    private InMemoryBounties bounties;
    private InMemoryAccounts accounts;
    private InMemoryLedger ledger;
    private RecordingEvents events;
    private RecordingAudit audit;
    private StubQa qa;
    private StubIdentity identity;
    private BountyService service;

    @BeforeEach
    void setUp() {
        bounties = new InMemoryBounties();
        accounts = new InMemoryAccounts();
        ledger = new InMemoryLedger();
        events = new RecordingEvents();
        audit = new RecordingAudit();
        qa = new StubQa();
        identity = new StubIdentity();
        ReputationLedgerService ledgerService = new ReputationLedgerService(accounts, ledger,
                new BadgeService(new InMemoryBadges(), events, CLOCK), events, CLOCK);
        service = new BountyService(bounties, accounts, ledgerService, qa, identity, events, audit, CLOCK);
    }

    private void givenOpenableQuestion() {
        qa.withQuestion(10L, 1L, 100L, null, false);
        identity.withCourseManager(9L);
    }

    @Test
    @DisplayName("发起悬赏：冻结积分、落库并发布 BountyOpened")
    void openFreezesPointsAndPublishesEvent() {
        givenOpenableQuestion();
        accounts.put(ReputationAccount.open(9L, 1000));

        long bountyId = service.open(TEACHER, 10L, 50, 7);

        assertThat(bountyId).isEqualTo(1L);
        Bounty saved = bounties.get(bountyId);
        assertThat(saved.status()).isEqualTo(BountyStatus.OPEN);
        assertThat(saved.questionId()).isEqualTo(10L);
        assertThat(saved.sponsorId()).isEqualTo(9L);
        assertThat(saved.points()).isEqualTo(50);
        assertThat(saved.createdAt()).isEqualTo(NOW);
        assertThat(saved.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));

        assertThat(accounts.get(9L).availablePoints()).isEqualTo(950);
        assertThat(accounts.get(9L).frozenPoints()).isEqualTo(50);

        BountyOpenedEvent event = events.single(BountyOpenedEvent.class);
        assertThat(event.bountyId()).isEqualTo(bountyId);
        assertThat(event.questionId()).isEqualTo(10L);
        assertThat(event.sponsorId()).isEqualTo(9L);
        assertThat(event.points()).isEqualTo(50);
        assertThat(event.occurredAt()).isEqualTo(NOW);

        List<ReputationTestFixtures.AuditEntry> auditEntries = audit.ofAction("BOUNTY_OPEN");
        assertThat(auditEntries).hasSize(1);
        assertThat(auditEntries.get(0).actorId()).isEqualTo(9L);
        assertThat(auditEntries.get(0).targetType()).isEqualTo("QUESTION");
        assertThat(auditEntries.get(0).targetId()).isEqualTo("10");
        assertThat(auditEntries.get(0).detail()).isEqualTo("points=50");
    }

    @Test
    @DisplayName("发起悬赏：问题不存在时抛 RP-4001")
    void openMissingQuestionThrows() {
        accounts.put(ReputationAccount.open(9L, 1000));

        assertThatThrownBy(() -> service.open(TEACHER, 404L, 50, 7))
                .isInstanceOfSatisfying(NotFoundException.class, e -> {
                    assertThat(e.code()).isEqualTo("RP-4001");
                    assertThat(e.getMessage()).isEqualTo("问题不存在");
                });
    }

    @Test
    @DisplayName("发起悬赏：非课程管理者被拒绝 RP-2001")
    void openRejectsNonCourseManager() {
        qa.withQuestion(10L, 1L, 100L, null, false);
        accounts.put(ReputationAccount.open(9L, 1000));

        assertThatThrownBy(() -> service.open(TEACHER, 10L, 50, 7))
                .isInstanceOfSatisfying(ForbiddenException.class,
                        e -> assertThat(e.code()).isEqualTo("RP-2001"));
    }

    @Test
    @DisplayName("发起悬赏：发起人没有声誉账户时抛 RP-4002")
    void openMissingAccountThrows() {
        givenOpenableQuestion();

        assertThatThrownBy(() -> service.open(TEACHER, 10L, 50, 7))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("RP-4002"));
    }

    @Test
    @DisplayName("发起悬赏：可用积分不足时抛 RP-3001 且不落库")
    void openWithInsufficientPointsThrows() {
        givenOpenableQuestion();
        accounts.put(ReputationAccount.open(9L, 20));

        assertThatThrownBy(() -> service.open(TEACHER, 10L, 50, 7))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.code()).isEqualTo("RP-3001"));
        assertThat(bounties.get(1L)).isNull();
        assertThat(events.published()).isEmpty();
    }

    @Test
    @DisplayName("结算：问题没有进行中的悬赏时静默返回")
    void settleWithoutOpenBountyIsNoop() {
        service.settleOnAccept(10L, 50L, 3L, "evt-accept");

        assertThat(events.published()).isEmpty();
        assertThat(ledger.entries()).isEmpty();
    }

    @Test
    @DisplayName("结算：采纳他人回答时发放悬赏并记 BOUNTY_AWARDED 流水")
    void settleAwardsBountyToWinner() {
        Bounty bounty = Bounty.open(10L, true, TEACHER, true, 50, 7, NOW);
        bounties.save(bounty);
        ReputationAccount sponsor = ReputationAccount.open(9L, 1000);
        sponsor.freezePoints(50);
        accounts.put(sponsor);

        service.settleOnAccept(10L, 50L, 3L, "evt-accept");

        Bounty settled = bounties.get(1L);
        assertThat(settled.status()).isEqualTo(BountyStatus.AWARDED);
        assertThat(settled.winnerId()).isEqualTo(3L);
        assertThat(settled.answerId()).isEqualTo(50L);
        assertThat(settled.closedAt()).isEqualTo(NOW);

        assertThat(sponsor.availablePoints()).isEqualTo(950);
        assertThat(sponsor.frozenPoints()).isZero();

        List<LedgerEntry> winnerEntries = ledger.entriesOf(3L);
        assertThat(winnerEntries).hasSize(1);
        assertThat(winnerEntries.get(0).reason()).isEqualTo(ReputationReason.BOUNTY_AWARDED);
        assertThat(winnerEntries.get(0).delta()).isEqualTo(50);
        assertThat(winnerEntries.get(0).eventId()).isEqualTo("evt-accept");
        assertThat(winnerEntries.get(0).refType()).isEqualTo("BOUNTY");
        assertThat(winnerEntries.get(0).refId()).isEqualTo(1L);

        BountyAwardedEvent event = events.single(BountyAwardedEvent.class);
        assertThat(event.bountyId()).isEqualTo(1L);
        assertThat(event.sponsorId()).isEqualTo(9L);
        assertThat(event.winnerId()).isEqualTo(3L);
        assertThat(event.points()).isEqualTo(50);
        assertThat(audit.ofAction("BOUNTY_AWARDED")).hasSize(1);
    }

    @Test
    @DisplayName("结算：被采纳的是发起人自己的回答时关闭并退款")
    void settleOwnAnswerClosesAndRefunds() {
        Bounty bounty = Bounty.open(10L, true, TEACHER, true, 50, 7, NOW);
        bounties.save(bounty);
        ReputationAccount sponsor = ReputationAccount.open(9L, 1000);
        sponsor.freezePoints(50);
        accounts.put(sponsor);

        service.settleOnAccept(10L, 50L, 9L, "evt-accept");

        assertThat(bounties.get(1L).status()).isEqualTo(BountyStatus.EXPIRED);
        assertThat(sponsor.availablePoints()).isEqualTo(1000);
        assertThat(sponsor.frozenPoints()).isZero();
        assertThat(ledger.entries()).isEmpty();
        assertThat(events.single(BountyClosedEvent.class).refundedPoints()).isEqualTo(50);
        assertThat(audit.ofAction("BOUNTY_CLOSED")).hasSize(1);
    }

    @Test
    @DisplayName("到期：关闭悬赏并退回冻结积分")
    void expireDueClosesAndRefunds() {
        Bounty due = Bounty.open(10L, true, TEACHER, true, 50, 1, NOW.minus(Duration.ofDays(2)));
        bounties.save(due);
        ReputationAccount sponsor = ReputationAccount.open(9L, 1000);
        sponsor.freezePoints(50);
        accounts.put(sponsor);

        int closed = service.expireDue();

        assertThat(closed).isEqualTo(1);
        assertThat(bounties.get(1L).status()).isEqualTo(BountyStatus.EXPIRED);
        assertThat(sponsor.availablePoints()).isEqualTo(1000);
        assertThat(sponsor.frozenPoints()).isZero();
        assertThat(events.single(BountyClosedEvent.class).refundedPoints()).isEqualTo(50);
    }

    @Test
    @DisplayName("到期：发起人账户缺失时跳过，不计数也不改状态")
    void expireDueSkipsBountyWithoutSponsorAccount() {
        Bounty due = Bounty.open(10L, true, TEACHER, true, 50, 1, NOW.minus(Duration.ofDays(2)));
        bounties.save(due);

        assertThat(service.expireDue()).isZero();
        assertThat(bounties.get(1L).status()).isEqualTo(BountyStatus.OPEN);
        assertThat(events.published()).isEmpty();
    }

    @Test
    @DisplayName("查询：最新悬赏映射为视图字段")
    void latestMapsToView() {
        Bounty bounty = Bounty.open(10L, true, TEACHER, true, 50, 7, NOW);
        bounties.save(bounty);
        identity.withUser(9L, "王老师", true);

        Optional<BountyView> found = service.latest(10L);
        assertThat(found).isPresent();
        BountyView view = found.get();
        assertThat(view.id()).isEqualTo(1L);
        assertThat(view.questionId()).isEqualTo(10L);
        assertThat(view.sponsorId()).isEqualTo(9L);
        assertThat(view.sponsorName()).isEqualTo("王老师");
        assertThat(view.points()).isEqualTo(50);
        assertThat(view.status()).isEqualTo("OPEN");
        assertThat(view.createdAt()).isEqualTo(NOW);
        assertThat(view.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
        assertThat(view.winnerId()).isNull();
        assertThat(view.answerId()).isNull();
    }

    @Test
    @DisplayName("查询：发起人查不到时降级为已注销用户，无悬赏时返回空")
    void latestFallsBackForMissingSponsor() {
        Bounty bounty = Bounty.open(10L, true, TEACHER, true, 50, 7, NOW);
        bounties.save(bounty);

        assertThat(service.latest(10L).orElseThrow().sponsorName()).isEqualTo("已注销用户");
        assertThat(service.latest(99L)).isEmpty();
    }
}
