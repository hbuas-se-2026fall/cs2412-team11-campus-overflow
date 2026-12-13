package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.identity.api.event.UserRegisteredEvent;
import com.campusoverflow.qa.api.event.AnswerAcceptedEvent;
import com.campusoverflow.qa.api.event.AnswerEndorsedEvent;
import com.campusoverflow.qa.api.event.AnswerSubmittedEvent;
import com.campusoverflow.qa.api.event.VoteCastEvent;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryAccounts;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryBadges;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryBounties;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryLedger;
import com.campusoverflow.reputation.application.ReputationTestFixtures.RecordingAudit;
import com.campusoverflow.reputation.application.ReputationTestFixtures.RecordingEvents;
import com.campusoverflow.reputation.application.ReputationTestFixtures.StubIdentity;
import com.campusoverflow.reputation.application.ReputationTestFixtures.StubQa;
import com.campusoverflow.reputation.domain.BadgeType;
import com.campusoverflow.reputation.domain.Bounty;
import com.campusoverflow.reputation.domain.BountyStatus;
import com.campusoverflow.reputation.domain.LedgerEntry;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationReason;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReputationEventHandlersTest {

    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Actor TEACHER = new Actor(9L, "王老师", Role.TEACHER);

    private InMemoryAccounts accounts;
    private InMemoryLedger ledger;
    private InMemoryBadges badges;
    private InMemoryBounties bounties;
    private RecordingEvents events;
    private ReputationEventHandlers handlers;

    @BeforeEach
    void setUp() {
        accounts = new InMemoryAccounts();
        ledger = new InMemoryLedger();
        badges = new InMemoryBadges();
        bounties = new InMemoryBounties();
        events = new RecordingEvents();
        BadgeService badgeService = new BadgeService(badges, events, CLOCK);
        ReputationLedgerService ledgerService = new ReputationLedgerService(accounts, ledger, badgeService, events,
                CLOCK);
        BountyService bountyService = new BountyService(bounties, accounts, ledgerService, new StubQa(),
                new StubIdentity(), events, new RecordingAudit(), CLOCK);
        handlers = new ReputationEventHandlers(accounts, ledger, ledgerService, badgeService, bountyService, CLOCK);
    }

    @Test
    @DisplayName("注册：教师开户时发放 1000 悬赏积分")
    void userRegisteredOpensAccountWithRolePoints() {
        handlers.on(new UserRegisteredEvent("evt-reg", NOW, 9L, "王老师", Role.TEACHER));

        ReputationAccount account = accounts.get(9L);
        assertThat(account).isNotNull();
        assertThat(account.reputation()).isZero();
        assertThat(account.availablePoints()).isEqualTo(1000);
        assertThat(account.frozenPoints()).isZero();
    }

    @Test
    @DisplayName("注册：账户已存在时幂等跳过，不覆盖余额")
    void userRegisteredIsIdempotent() {
        accounts.put(ReputationAccount.reconstitute(9L, 42, 10, 0, 2L));

        handlers.on(new UserRegisteredEvent("evt-reg", NOW, 9L, "王老师", Role.TEACHER));

        assertThat(accounts.size()).isEqualTo(1);
        assertThat(accounts.get(9L).reputation()).isEqualTo(42);
        assertThat(accounts.get(9L).availablePoints()).isEqualTo(10);
    }

    @Test
    @DisplayName("采纳：回答者 +15、获首个采纳徽章，并结算悬赏")
    void answerAcceptedRewardsAuthorAndSettlesBounty() {
        Bounty bounty = Bounty.open(10L, true, TEACHER, true, 50, 7, NOW);
        bounties.save(bounty);
        ReputationAccount sponsor = ReputationAccount.open(9L, 1000);
        sponsor.freezePoints(50);
        accounts.put(sponsor);

        handlers.on(new AnswerAcceptedEvent("evt-accept", NOW, 50L, 10L, 3L, 1L, 9L, "问题"));

        List<LedgerEntry> authorEntries = ledger.entriesOf(3L);
        assertThat(authorEntries).extracting(LedgerEntry::reason)
                .containsExactly(ReputationReason.ANSWER_ACCEPTED, ReputationReason.BOUNTY_AWARDED);
        assertThat(authorEntries.get(0).delta()).isEqualTo(15);
        assertThat(authorEntries.get(0).refType()).isEqualTo("ANSWER");
        assertThat(authorEntries.get(0).refId()).isEqualTo(50L);
        assertThat(authorEntries.get(1).delta()).isEqualTo(50);

        assertThat(accounts.get(3L).reputation()).isEqualTo(65);
        assertThat(badges.typesOf(3L)).containsExactly(BadgeType.FIRST_ACCEPTED);

        assertThat(bounties.get(1L).status()).isEqualTo(BountyStatus.AWARDED);
        assertThat(bounties.get(1L).winnerId()).isEqualTo(3L);
        assertThat(sponsor.frozenPoints()).isZero();
    }

    @Test
    @DisplayName("采纳：自问自答不加分也不授徽章")
    void selfAcceptedAnswerEarnsNothing() {
        handlers.on(new AnswerAcceptedEvent("evt-accept", NOW, 50L, 10L, 3L, 3L, 3L, "问题"));

        assertThat(ledger.entries()).isEmpty();
        assertThat(badges.awards()).isEmpty();
        assertThat(events.published()).isEmpty();
    }

    @Test
    @DisplayName("投票：回答被赞记 +10 到 ANSWER_VOTE")
    void answerUpvoteRecordsAnswerVote() {
        handlers.on(new VoteCastEvent("evt-vote", NOW, "ANSWER", 50L, 3L, 6L, 10L, 0, 1));

        LedgerEntry entry = ledger.entriesOf(3L).get(0);
        assertThat(entry.reason()).isEqualTo(ReputationReason.ANSWER_VOTE);
        assertThat(entry.delta()).isEqualTo(10);
        assertThat(entry.refType()).isEqualTo("ANSWER");
        assertThat(entry.refId()).isEqualTo(50L);
        assertThat(accounts.get(3L).reputation()).isEqualTo(10);
    }

    @Test
    @DisplayName("投票：问题被赞按每日上限截断")
    void questionUpvoteIsCapped() {
        ledger.withPositiveVoteGainToday(195);

        handlers.on(new VoteCastEvent("evt-vote", NOW, "QUESTION", 10L, 3L, 6L, 10L, 0, 1));

        LedgerEntry entry = ledger.entries().get(0);
        assertThat(entry.reason()).isEqualTo(ReputationReason.QUESTION_VOTE);
        assertThat(entry.delta()).isEqualTo(5);
        assertThat(accounts.get(3L).reputation()).isEqualTo(5);
    }

    @Test
    @DisplayName("投票：改投为踩记 -12，不受每日上限影响")
    void downvoteIsNotCapped() {
        ledger.withPositiveVoteGainToday(200);

        handlers.on(new VoteCastEvent("evt-vote", NOW, "ANSWER", 50L, 3L, 6L, 10L, 1, -1));

        assertThat(ledger.entries().get(0).delta()).isEqualTo(-12);
        assertThat(accounts.get(3L).reputation()).isEqualTo(-12);
    }

    @Test
    @DisplayName("回答提交与教师认证：分别授予对应徽章")
    void submittedAndEndorsedAnswersAwardBadges() {
        handlers.on(new AnswerSubmittedEvent("evt-sub", NOW, 50L, 10L, 3L, 1L, "问题"));
        handlers.on(new AnswerEndorsedEvent("evt-end", NOW, 50L, 10L, 3L, 9L, "问题"));

        assertThat(badges.typesOf(3L)).containsExactly(BadgeType.FIRST_ANSWER, BadgeType.TEACHER_ENDORSED);
    }
}
