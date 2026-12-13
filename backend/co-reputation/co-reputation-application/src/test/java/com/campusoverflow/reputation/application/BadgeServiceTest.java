package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.reputation.api.event.BadgeAwardedEvent;
import com.campusoverflow.reputation.application.ReputationTestFixtures.InMemoryBadges;
import com.campusoverflow.reputation.application.ReputationTestFixtures.RecordingEvents;
import com.campusoverflow.reputation.domain.BadgeType;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BadgeServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T08:00:00Z");

    private InMemoryBadges badges;
    private RecordingEvents events;
    private BadgeService service;

    @BeforeEach
    void setUp() {
        badges = new InMemoryBadges();
        events = new RecordingEvents();
        service = new BadgeService(badges, events, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("授予徽章：写入仓储并发布 BadgeAwarded")
    void grantNewBadgeAwardsAndPublishes() {
        service.grant(3L, BadgeType.FIRST_ANSWER);

        assertThat(badges.typesOf(3L)).containsExactly(BadgeType.FIRST_ANSWER);
        assertThat(badges.awards().get(0).awardedAt()).isEqualTo(NOW);

        BadgeAwardedEvent event = events.single(BadgeAwardedEvent.class);
        assertThat(event.userId()).isEqualTo(3L);
        assertThat(event.badgeCode()).isEqualTo("FIRST_ANSWER");
        assertThat(event.badgeName()).isEqualTo("初来乍到");
        assertThat(event.occurredAt()).isEqualTo(NOW);
        assertThat(event.eventId()).isNotBlank();
    }

    @Test
    @DisplayName("授予徽章：已拥有时幂等跳过，不重复写入也不发事件")
    void grantExistingBadgeIsIdempotent() {
        service.grant(3L, BadgeType.FIRST_ANSWER);
        service.grant(3L, BadgeType.FIRST_ANSWER);

        assertThat(badges.awards()).hasSize(1);
        assertThat(events.published()).hasSize(1);
    }

    @Test
    @DisplayName("授予徽章：幂等检查按用户隔离")
    void grantChecksBadgePerUser() {
        service.grant(4L, BadgeType.TEACHER_ENDORSED);
        service.grant(3L, BadgeType.TEACHER_ENDORSED);

        assertThat(badges.typesOf(3L)).containsExactly(BadgeType.TEACHER_ENDORSED);
        assertThat(events.ofType(BadgeAwardedEvent.class))
                .extracting(BadgeAwardedEvent::userId)
                .containsExactly(4L, 3L);
    }
}
