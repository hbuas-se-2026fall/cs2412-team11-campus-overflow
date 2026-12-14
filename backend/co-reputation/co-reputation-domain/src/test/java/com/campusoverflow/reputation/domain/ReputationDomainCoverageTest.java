package com.campusoverflow.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusoverflow.shared.domain.BusinessRuleException;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 声誉领域补充用例：值对象、枚举与聚合的重建/边界路径。 */
class ReputationDomainCoverageTest {

    private static final Instant NOW = Instant.parse("2026-10-08T02:00:00Z");

    @Test
    @DisplayName("投票值越界时抛 RP-1001")
    void voteEffectRejectsOutOfRangeValues() {
        assertThatThrownBy(() -> ReputationRulebook.voteEffect(2))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("+1、0 或 -1");
    }

    @Test
    @DisplayName("账本流水工厂方法写入全部字段，事件号与原因不允许为空")
    void ledgerEntryFactoryAndGuards() {
        LedgerEntry entry = LedgerEntry.of(7L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 15, "ANSWER", 100L, NOW);

        assertThat(entry.id()).isNull();
        assertThat(entry.userId()).isEqualTo(7L);
        assertThat(entry.eventId()).isEqualTo("evt-1");
        assertThat(entry.delta()).isEqualTo(15);
        assertThat(entry.refType()).isEqualTo("ANSWER");
        assertThat(entry.refId()).isEqualTo(100L);
        assertThat(entry.createdAt()).isEqualTo(NOW);

        assertThatThrownBy(() -> new LedgerEntry(1L, 7L, null, ReputationReason.ANSWER_ACCEPTED, 15, "ANSWER", 100L,
                NOW)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new LedgerEntry(1L, 7L, "evt-1", null, 15, "ANSWER", 100L, NOW))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("声誉原因区分投票类与非投票类")
    void reputationReasonLabelsAndVoteFlag() {
        assertThat(ReputationReason.ANSWER_ACCEPTED.label()).isEqualTo("回答被采纳");
        assertThat(ReputationReason.QUESTION_VOTE.isVote()).isTrue();
        assertThat(ReputationReason.ANSWER_VOTE.isVote()).isTrue();
        assertThat(ReputationReason.BOUNTY_AWARDED.isVote()).isFalse();
        assertThat(ReputationReason.values()).hasSize(4);
    }

    @Test
    @DisplayName("徽章类型带展示名与描述")
    void badgeTypeExposesDisplayNameAndDescription() {
        assertThat(BadgeType.FIRST_ANSWER.displayName()).isEqualTo("初来乍到");
        assertThat(BadgeType.FIRST_ANSWER.description()).isEqualTo("提交第一个回答");
        assertThat(BadgeType.valueOf("REPUTATION_1000").displayName()).isEqualTo("德高望重");
    }

    @Test
    @DisplayName("声誉达到 1000 时再授予顶级徽章")
    void badgePolicyGrantsTopBadge() {
        assertThat(BadgePolicy.forReputation(1000))
                .containsExactlyInAnyOrder(BadgeType.REPUTATION_100, BadgeType.REPUTATION_1000);
    }

    @Test
    @DisplayName("徽章授予记录保存用户、类型与时间")
    void badgeAwardRecord() {
        BadgeAward award = new BadgeAward(7L, BadgeType.HELPER_10, NOW);

        assertThat(award.userId()).isEqualTo(7L);
        assertThat(award.type()).isEqualTo(BadgeType.HELPER_10);
        assertThat(award.awardedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("账户重建后可继续记账，积分冻结/退还必须为正")
    void accountReconstituteAndPointGuards() {
        ReputationAccount acc = ReputationAccount.reconstitute(9L, 120, 500, 50, 3L);

        assertThat(acc.userId()).isEqualTo(9L);
        assertThat(acc.reputation()).isEqualTo(120);
        assertThat(acc.availablePoints()).isEqualTo(500);
        assertThat(acc.frozenPoints()).isEqualTo(50);
        assertThat(acc.version()).isEqualTo(3L);

        acc.applyReputation(15);
        assertThat(acc.reputation()).isEqualTo(135);

        assertThatThrownBy(() -> acc.freezePoints(0)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("积分必须为正数");
        assertThatThrownBy(() -> acc.refundFrozen(51)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("冻结积分不足");
    }

    @Test
    @DisplayName("悬赏重建后可被读取，主键只能分配一次")
    void bountyReconstituteAndAssignId() {
        Bounty b = Bounty.reconstitute(30L, 10L, 9L, 50, BountyStatus.OPEN, NOW, NOW.plusSeconds(3600),
                null, null, null);

        assertThat(b.id()).isEqualTo(30L);
        assertThat(b.questionId()).isEqualTo(10L);
        assertThat(b.sponsorId()).isEqualTo(9L);
        assertThat(b.points()).isEqualTo(50);
        assertThat(b.status()).isEqualTo(BountyStatus.OPEN);
        assertThat(b.createdAt()).isEqualTo(NOW);
        assertThat(b.expiresAt()).isEqualTo(NOW.plusSeconds(3600));
        assertThat(b.winnerId()).isNull();
        assertThat(b.answerId()).isNull();
        assertThat(b.closedAt()).isNull();

        Bounty fresh = Bounty.reconstitute(null, 10L, 9L, 50, BountyStatus.OPEN, NOW, NOW.plusSeconds(3600),
                null, null, null);
        fresh.assignId(31L);
        assertThat(fresh.id()).isEqualTo(31L);
        assertThatThrownBy(() -> fresh.assignId(32L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("悬赏关闭：状态置为过期并记录关闭时间")
    void bountyCloseMarksExpired() {
        Bounty b = Bounty.reconstitute(null, 10L, 9L, 50, BountyStatus.OPEN, NOW, NOW.plusSeconds(60),
                null, null, null);

        b.close(NOW.plusSeconds(120));

        assertThat(b.status()).isEqualTo(BountyStatus.EXPIRED);
        assertThat(b.closedAt()).isEqualTo(NOW.plusSeconds(120));
        assertThat(b.isDue(NOW.plusSeconds(120))).isFalse();
    }

    @Test
    @DisplayName("悬赏期限超过 14 天时抛 RP-2004")
    void bountyRejectsTooLongDuration() {
        Actor teacher = new Actor(9, "王老师", Role.TEACHER);

        assertThatThrownBy(() -> Bounty.open(10, true, teacher, true, 50, 15, NOW))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("悬赏期限");
    }
}
