package com.campusoverflow.reputation.application;

import com.campusoverflow.identity.api.CourseSummary;
import com.campusoverflow.identity.api.IdentityApi;
import com.campusoverflow.identity.api.UserSummary;
import com.campusoverflow.qa.api.QaQueryApi;
import com.campusoverflow.qa.api.QuestionRef;
import com.campusoverflow.reputation.domain.BadgeAward;
import com.campusoverflow.reputation.domain.BadgeRepository;
import com.campusoverflow.reputation.domain.BadgeType;
import com.campusoverflow.reputation.domain.Bounty;
import com.campusoverflow.reputation.domain.BountyRepository;
import com.campusoverflow.reputation.domain.BountyStatus;
import com.campusoverflow.reputation.domain.LedgerEntry;
import com.campusoverflow.reputation.domain.LedgerRepository;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationAccountRepository;
import com.campusoverflow.reputation.domain.ReputationReason;
import com.campusoverflow.shared.audit.AuditTrail;
import com.campusoverflow.shared.event.IntegrationEvent;
import com.campusoverflow.shared.event.IntegrationEventPublisher;
import com.campusoverflow.shared.event.ProcessedEventStore;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * 手写测试替身。应用服务只依赖端口接口，因此不需要 Spring 容器与数据库，
 * 单个用例可在毫秒级完成。
 */
final class ReputationTestFixtures {

    private ReputationTestFixtures() {
    }

    /** 内存账户仓储：保存的是同一个可变对象，便于断言服务对余额的修改。 */
    static final class InMemoryAccounts implements ReputationAccountRepository {
        private final Map<Long, ReputationAccount> store = new LinkedHashMap<>();
        private int lastTopLimit;

        InMemoryAccounts put(ReputationAccount account) {
            store.put(account.userId(), account);
            return this;
        }

        ReputationAccount get(long userId) {
            return store.get(userId);
        }

        int size() {
            return store.size();
        }

        int lastTopLimit() {
            return lastTopLimit;
        }

        @Override
        public Optional<ReputationAccount> findByUserId(long userId) {
            return Optional.ofNullable(store.get(userId));
        }

        @Override
        public List<ReputationAccount> findAllByUserId(Collection<Long> userIds) {
            return userIds.stream().map(store::get).filter(Objects::nonNull).collect(Collectors.toList());
        }

        @Override
        public List<ReputationAccount> topByReputation(int limit) {
            lastTopLimit = limit;
            return store.values().stream()
                    .sorted(Comparator.comparingInt(ReputationAccount::reputation).reversed())
                    .limit(limit)
                    .collect(Collectors.toList());
        }

        @Override
        public List<ReputationAccount> findAll() {
            return new ArrayList<>(store.values());
        }

        @Override
        public ReputationAccount save(ReputationAccount account) {
            store.put(account.userId(), account);
            return account;
        }
    }

    /** 内存账本：append 时模拟数据库分配自增 ID。 */
    static final class InMemoryLedger implements LedgerRepository {
        private final List<LedgerEntry> entries = new ArrayList<>();
        private final AtomicLong ids = new AtomicLong();
        private int positiveVoteGainToday;

        InMemoryLedger withPositiveVoteGainToday(int gain) {
            this.positiveVoteGainToday = gain;
            return this;
        }

        List<LedgerEntry> entries() {
            return List.copyOf(entries);
        }

        List<LedgerEntry> entriesOf(long userId) {
            return entries.stream().filter(e -> e.userId() == userId).toList();
        }

        @Override
        public boolean exists(String eventId, long userId, ReputationReason reason) {
            return entries.stream().anyMatch(e -> e.eventId().equals(eventId) && e.userId() == userId
                    && e.reason() == reason);
        }

        @Override
        public void append(LedgerEntry entry) {
            entries.add(new LedgerEntry(ids.incrementAndGet(), entry.userId(), entry.eventId(), entry.reason(),
                    entry.delta(), entry.refType(), entry.refId(), entry.createdAt()));
        }

        @Override
        public PageResult<LedgerEntry> findByUser(long userId, PageRequest page) {
            List<LedgerEntry> matched = entriesOf(userId);
            int from = Math.min(page.offset(), matched.size());
            int to = Math.min(from + page.size(), matched.size());
            return new PageResult<>(matched.subList(from, to), matched.size(), page.page(), page.size());
        }

        @Override
        public long countByUserAndReason(long userId, ReputationReason reason) {
            return entries.stream().filter(e -> e.userId() == userId && e.reason() == reason).count();
        }

        @Override
        public int sumPositiveVoteDeltaSince(long userId, Instant since) {
            return positiveVoteGainToday;
        }

        @Override
        public Map<Long, Long> sumByUser() {
            return entries.stream().collect(Collectors.groupingBy(LedgerEntry::userId,
                    Collectors.summingLong(LedgerEntry::delta)));
        }
    }

    static final class InMemoryBadges implements BadgeRepository {
        private final List<BadgeAward> awards = new ArrayList<>();

        List<BadgeAward> awards() {
            return List.copyOf(awards);
        }

        List<BadgeType> typesOf(long userId) {
            return awards.stream().filter(a -> a.userId() == userId).map(BadgeAward::type).toList();
        }

        @Override
        public boolean has(long userId, BadgeType type) {
            return awards.stream().anyMatch(a -> a.userId() == userId && a.type() == type);
        }

        @Override
        public void award(BadgeAward award) {
            awards.add(award);
        }

        @Override
        public List<BadgeAward> findByUser(long userId) {
            return awards.stream().filter(a -> a.userId() == userId).toList();
        }
    }

    static final class InMemoryBounties implements BountyRepository {
        private final Map<Long, Bounty> store = new LinkedHashMap<>();
        private final AtomicLong ids = new AtomicLong();

        Bounty get(long id) {
            return store.get(id);
        }

        @Override
        public Optional<Bounty> findOpenByQuestion(long questionId) {
            return store.values().stream()
                    .filter(b -> b.questionId() == questionId && b.status() == BountyStatus.OPEN)
                    .findFirst();
        }

        @Override
        public Optional<Bounty> findLatestByQuestion(long questionId) {
            return store.values().stream()
                    .filter(b -> b.questionId() == questionId)
                    .max(Comparator.comparingLong(Bounty::id));
        }

        @Override
        public List<Bounty> findDue(Instant now, int limit) {
            return store.values().stream().filter(b -> b.isDue(now)).limit(limit).toList();
        }

        @Override
        public Bounty save(Bounty bounty) {
            if (bounty.id() == null) {
                bounty.assignId(ids.incrementAndGet());
            }
            store.put(bounty.id(), bounty);
            return bounty;
        }
    }

    static final class StubIdentity implements IdentityApi {
        private final Map<Long, UserSummary> users = new LinkedHashMap<>();
        private final Set<Long> courseManagers = new HashSet<>();

        StubIdentity withUser(long id, String displayName, boolean verified) {
            users.put(id, new UserSummary(id, displayName, Role.STUDENT, verified, "计算机工程学院"));
            return this;
        }

        StubIdentity withCourseManager(long userId) {
            courseManagers.add(userId);
            return this;
        }

        @Override
        public Optional<UserSummary> findUser(long userId) {
            return Optional.ofNullable(users.get(userId));
        }

        @Override
        public Map<Long, UserSummary> findUsers(Collection<Long> userIds) {
            Map<Long, UserSummary> result = new HashMap<>();
            userIds.forEach(id -> findUser(id).ifPresent(u -> result.put(id, u)));
            return result;
        }

        @Override
        public Optional<UserSummary> findByDisplayName(String displayName) {
            return users.values().stream().filter(u -> u.displayName().equals(displayName)).findFirst();
        }

        @Override
        public Optional<CourseSummary> findCourse(long courseId) {
            return Optional.empty();
        }

        @Override
        public boolean canManageCourse(long userId, Long courseId) {
            return courseManagers.contains(userId);
        }
    }

    static final class StubQa implements QaQueryApi {
        private final Map<Long, QuestionRef> questions = new HashMap<>();

        StubQa withQuestion(long id, long authorId, Long courseId, Long acceptedAnswerId, boolean deleted) {
            questions.put(id, new QuestionRef(id, authorId, courseId, "问题" + id, acceptedAnswerId, deleted));
            return this;
        }

        @Override
        public Optional<QuestionRef> findQuestion(long questionId) {
            return Optional.ofNullable(questions.get(questionId));
        }
    }

    /** 记录所有已发布事件，便于断言“业务动作 → 集成事件”的契约。 */
    static final class RecordingEvents implements IntegrationEventPublisher {
        private final List<IntegrationEvent> published = new ArrayList<>();

        List<IntegrationEvent> published() {
            return List.copyOf(published);
        }

        <T extends IntegrationEvent> List<T> ofType(Class<T> type) {
            return published.stream().filter(type::isInstance).map(type::cast).toList();
        }

        <T extends IntegrationEvent> T single(Class<T> type) {
            List<T> matched = ofType(type);
            if (matched.size() != 1) {
                throw new AssertionError("期望 1 个 " + type.getSimpleName() + "，实际 " + matched.size());
            }
            return matched.get(0);
        }

        @Override
        public void publish(IntegrationEvent event) {
            published.add(event);
        }
    }

    record AuditEntry(String action, Long actorId, String targetType, String targetId, String detail) {
    }

    static final class RecordingAudit implements AuditTrail {
        private final List<AuditEntry> entries = new ArrayList<>();

        List<AuditEntry> entries() {
            return List.copyOf(entries);
        }

        List<AuditEntry> ofAction(String action) {
            return entries.stream().filter(e -> e.action().equals(action)).toList();
        }

        @Override
        public void record(String action, Long actorId, String targetType, String targetId, String detail) {
            entries.add(new AuditEntry(action, actorId, targetType, targetId, detail));
        }
    }

    static final class InMemoryLeaderboardStore implements LeaderboardStore {
        record Increment(long userId, int delta, Instant at) {
        }

        private final List<Increment> increments = new ArrayList<>();
        private List<Entry> topEntries = List.of();
        private LeaderboardPeriod requestedPeriod;
        private Instant requestedAt;
        private int requestedLimit;

        InMemoryLeaderboardStore withTopEntries(List<Entry> entries) {
            this.topEntries = entries;
            return this;
        }

        List<Increment> increments() {
            return List.copyOf(increments);
        }

        LeaderboardPeriod requestedPeriod() {
            return requestedPeriod;
        }

        Instant requestedAt() {
            return requestedAt;
        }

        int requestedLimit() {
            return requestedLimit;
        }

        @Override
        public void increment(long userId, int delta, Instant at) {
            increments.add(new Increment(userId, delta, at));
        }

        @Override
        public List<Entry> top(LeaderboardPeriod period, Instant at, int limit) {
            this.requestedPeriod = period;
            this.requestedAt = at;
            this.requestedLimit = limit;
            return topEntries;
        }
    }

    static final class StubProcessedEventStore implements ProcessedEventStore {
        private final Set<String> processed = new HashSet<>();

        StubProcessedEventStore withAlreadyProcessed(String eventId, String consumer) {
            processed.add(key(eventId, consumer));
            return this;
        }

        @Override
        public boolean markProcessed(String eventId, String consumer) {
            return processed.add(key(eventId, consumer));
        }

        private static String key(String eventId, String consumer) {
            return consumer + ":" + eventId;
        }
    }
}
