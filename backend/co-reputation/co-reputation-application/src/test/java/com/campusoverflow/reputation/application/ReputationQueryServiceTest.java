package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryAccounts;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryBadges;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryLedger;
import com.campusoverflow.reputation.application.ReputationTestFixtures.StubIdentity;
import com.campusoverflow.reputation.domain.BadgeAward;
import com.campusoverflow.reputation.domain.BadgeType;
import com.campusoverflow.reputation.domain.LedgerEntry;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationReason;
import com.campusoverflow.shared.domain.ForbiddenException;
import com.campusoverflow.shared.domain.NotFoundException;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReputationQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");
    private static final PageRequest PAGE = new PageRequest(1, 20);
    private static final Actor SELF = new Actor(5L, "小红", Role.STUDENT);
    private static final Actor OTHER = new Actor(6L, "小明", Role.STUDENT);
    private static final Actor ADMIN = new Actor(1L, "管理员", Role.ADMIN);

    private InMemoryAccounts accounts;
    private InMemoryLedger ledger;
    private InMemoryBadges badges;
    private StubIdentity identity;
    private ReputationQueryService service;

    @BeforeEach
    void setUp() {
        accounts = new InMemoryAccounts();
        ledger = new InMemoryLedger();
        badges = new InMemoryBadges();
        identity = new StubIdentity();
        service = new ReputationQueryService(accounts, ledger, badges, identity);
    }

    @Test
    @DisplayName("档案：本人可见可用与冻结积分")
    void profileForSelfExposesPointBalances() {
        identity.withUser(5L, "小红", true);
        accounts.put(ReputationAccount.reconstitute(5L, 120, 30, 70, 3L));
        badges.award(new BadgeAward(5L, BadgeType.FIRST_ACCEPTED, NOW));

        ReputationProfileView view = service.profile(5L, SELF);

        assertThat(view.userId()).isEqualTo(5L);
        assertThat(view.displayName()).isEqualTo("小红");
        assertThat(view.reputation()).isEqualTo(120);
        assertThat(view.availablePoints()).isEqualTo(30);
        assertThat(view.frozenPoints()).isEqualTo(70);

        assertThat(view.badges()).hasSize(1);
        ReputationProfileView.BadgeView badge = view.badges().get(0);
        assertThat(badge.code()).isEqualTo("FIRST_ACCEPTED");
        assertThat(badge.name()).isEqualTo("初露锋芒");
        assertThat(badge.description()).isEqualTo("第一个回答被采纳");
        assertThat(badge.awardedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("档案：他人查看时积分字段为 null")
    void profileHidesBalancesFromOthers() {
        identity.withUser(5L, "小红", false);
        accounts.put(ReputationAccount.reconstitute(5L, 120, 30, 70, 3L));

        ReputationProfileView view = service.profile(5L, OTHER);

        assertThat(view.reputation()).isEqualTo(120);
        assertThat(view.availablePoints()).isNull();
        assertThat(view.frozenPoints()).isNull();
        assertThat(view.badges()).isEmpty();
    }

    @Test
    @DisplayName("档案：管理员可查看他人积分")
    void profileExposesBalancesToAdmin() {
        identity.withUser(5L, "小红", false);
        accounts.put(ReputationAccount.reconstitute(5L, 120, 30, 70, 3L));

        ReputationProfileView view = service.profile(5L, ADMIN);

        assertThat(view.availablePoints()).isEqualTo(30);
        assertThat(view.frozenPoints()).isEqualTo(70);
    }

    @Test
    @DisplayName("档案：用户不存在时抛 RP-4003")
    void profileMissingUserThrows() {
        assertThatThrownBy(() -> service.profile(404L, SELF))
                .isInstanceOfSatisfying(NotFoundException.class, e -> {
                    assertThat(e.code()).isEqualTo("RP-4003");
                    assertThat(e.getMessage()).isEqualTo("用户不存在");
                });
    }

    @Test
    @DisplayName("档案：账户缺失时声誉与积分计为 0")
    void profileWithoutAccountStartsWithZero() {
        identity.withUser(5L, "小红", true);

        ReputationProfileView view = service.profile(5L, SELF);

        assertThat(view.reputation()).isZero();
        assertThat(view.availablePoints()).isZero();
        assertThat(view.frozenPoints()).isZero();
        assertThat(view.badges()).isEmpty();
    }

    @Test
    @DisplayName("流水：本人可分页查看并映射字段")
    void ledgerForSelfMapsEntries() {
        ledger.append(LedgerEntry.of(5L, "evt-1", ReputationReason.ANSWER_ACCEPTED, 15, "ANSWER", 77L, NOW));

        PageResult<LedgerEntryView> page = service.ledger(5L, SELF, PAGE);

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.page()).isEqualTo(1);
        LedgerEntryView view = page.items().get(0);
        assertThat(view.id()).isEqualTo(1L);
        assertThat(view.reason()).isEqualTo("ANSWER_ACCEPTED");
        assertThat(view.reasonLabel()).isEqualTo("回答被采纳");
        assertThat(view.delta()).isEqualTo(15);
        assertThat(view.refType()).isEqualTo("ANSWER");
        assertThat(view.refId()).isEqualTo(77L);
        assertThat(view.createdAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("流水：非本人且非管理员访问被拒绝 RP-1002")
    void ledgerRejectsStranger() {
        assertThatThrownBy(() -> service.ledger(5L, OTHER, PAGE))
                .isInstanceOfSatisfying(ForbiddenException.class,
                        e -> assertThat(e.code()).isEqualTo("RP-1002"));
    }

    @Test
    @DisplayName("流水：未登录访问被拒绝 RP-1002")
    void ledgerRejectsAnonymousViewer() {
        assertThatThrownBy(() -> service.ledger(5L, null, PAGE))
                .isInstanceOfSatisfying(ForbiddenException.class,
                        e -> assertThat(e.code()).isEqualTo("RP-1002"));
    }
}
