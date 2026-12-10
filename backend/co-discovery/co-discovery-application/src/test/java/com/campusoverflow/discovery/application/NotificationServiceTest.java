package com.campusoverflow.discovery.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.notification.Notification;
import com.campusoverflow.discovery.domain.notification.NotificationRepository;
import com.campusoverflow.discovery.domain.notification.NotificationType;
import com.campusoverflow.shared.domain.NotFoundException;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T08:00:00Z");
    private static final PageRequest PAGE = new PageRequest(1, 20);
    private static final Actor HONG = new Actor(2, "小红", Role.STUDENT);

    private NotificationRepository notifications;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        notifications = mock(NotificationRepository.class);
        service = new NotificationService(notifications);
    }

    private static Notification notification(long id, boolean read) {
        return Notification.reconstitute(id, 2, NotificationType.ANSWER_ACCEPTED,
                "你的回答被采纳了", "/questions/10", "evt-1", read, NOW);
    }

    @Test
    @DisplayName("列表：通知实体转换为视图字段")
    void listMapsToView() {
        when(notifications.findByRecipient(2, PAGE))
                .thenReturn(new PageResult<>(List.of(notification(7, false)), 1, 1, 20));

        PageResult<NotificationView> result = service.list(HONG, PAGE);

        assertThat(result.total()).isEqualTo(1);
        NotificationView view = result.items().get(0);
        assertThat(view.id()).isEqualTo(7);
        assertThat(view.type()).isEqualTo("ANSWER_ACCEPTED");
        assertThat(view.title()).isEqualTo("你的回答被采纳了");
        assertThat(view.link()).isEqualTo("/questions/10");
        assertThat(view.read()).isFalse();
        assertThat(view.createdAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("未读数：直接取仓储计数")
    void unreadCountDelegates() {
        when(notifications.countUnread(2)).thenReturn(3L);

        assertThat(service.unreadCount(HONG)).isEqualTo(3L);
    }

    @Test
    @DisplayName("标记已读：状态变为已读并保存")
    void markReadSavesNotification() {
        Notification notification = notification(7, false);
        when(notifications.findById(7)).thenReturn(Optional.of(notification));

        service.markRead(HONG, 7);

        assertThat(notification.read()).isTrue();
        verify(notifications).save(notification);
    }

    @Test
    @DisplayName("标记已读：通知不存在时抛 DIS-4001")
    void markReadMissingThrows() {
        when(notifications.findById(99)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.markRead(HONG, 99))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("通知不存在");
    }

    @Test
    @DisplayName("全部已读：返回仓储更新的条数")
    void markAllReadDelegates() {
        when(notifications.markAllRead(2)).thenReturn(5);

        assertThat(service.markAllRead(HONG)).isEqualTo(5);
    }
}