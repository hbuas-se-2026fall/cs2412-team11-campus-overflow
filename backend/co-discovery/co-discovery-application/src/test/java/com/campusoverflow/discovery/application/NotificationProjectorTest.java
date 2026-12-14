package com.campusoverflow.discovery.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.notification.Notification;
import com.campusoverflow.discovery.domain.notification.NotificationRepository;
import com.campusoverflow.discovery.domain.notification.NotificationType;
import com.campusoverflow.identity.api.IdentityApi;
import com.campusoverflow.identity.api.UserSummary;
import com.campusoverflow.qa.api.QaQueryApi;
import com.campusoverflow.qa.api.QuestionRef;
import com.campusoverflow.qa.api.event.AnswerAcceptedEvent;
import com.campusoverflow.qa.api.event.AnswerEndorsedEvent;
import com.campusoverflow.qa.api.event.AnswerSubmittedEvent;
import com.campusoverflow.qa.api.event.CommentPostedEvent;
import com.campusoverflow.reputation.api.event.BadgeAwardedEvent;
import com.campusoverflow.reputation.api.event.BountyAwardedEvent;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 通知投影器：上游事件 → 站内通知 的映射与幂等行为。 */
class NotificationProjectorTest {

    private static final Instant NOW = Instant.parse("2026-12-10T08:00:00Z");

    private NotificationRepository notifications;
    private IdentityApi identity;
    private QaQueryApi qa;
    private NotificationProjector projector;

    @BeforeEach
    void setUp() {
        notifications = mock(NotificationRepository.class);
        identity = mock(IdentityApi.class);
        qa = mock(QaQueryApi.class);
        projector = new NotificationProjector(notifications, identity, qa);
    }

    private static UserSummary user(long id, String name, Role role, boolean verified) {
        return new UserSummary(id, name, role, verified, "计算机工程学院");
    }

    private Notification capturedNotification() {
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("新回答：通知问题作者，标题带回答者昵称")
    void answerSubmittedNotifiesQuestionAuthor() {
        when(identity.findUser(5L)).thenReturn(Optional.of(user(5L, "小红", Role.STUDENT, true)));

        projector.on(new AnswerSubmittedEvent("evt-1", NOW, 100L, 10L, 5L, 2L, "跳表的实现"));

        Notification n = capturedNotification();
        assertThat(n.recipientId()).isEqualTo(2L);
        assertThat(n.type()).isEqualTo(NotificationType.ANSWER_RECEIVED);
        assertThat(n.title()).isEqualTo("小红 回答了你的问题「跳表的实现」");
        assertThat(n.link()).isEqualTo("/questions/10");
        assertThat(n.sourceEventId()).isEqualTo("evt-1");
        assertThat(n.read()).isFalse();
        assertThat(n.createdAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("新回答：作者即提问者时不发通知")
    void answerSubmittedByAuthorIsIgnored() {
        projector.on(new AnswerSubmittedEvent("evt-1", NOW, 100L, 10L, 2L, 2L, "跳表的实现"));

        verify(notifications, never()).save(any());
    }

    @Test
    @DisplayName("新回答：作者不在身份上下文时用 ID 兜底")
    void answerSubmittedWithUnknownAuthorFallsBackToId() {
        when(identity.findUser(5L)).thenReturn(Optional.empty());

        projector.on(new AnswerSubmittedEvent("evt-1", NOW, 100L, 10L, 5L, 2L, "跳表的实现"));

        assertThat(capturedNotification().title()).isEqualTo("用户5 回答了你的问题「跳表的实现」");
    }

    @Test
    @DisplayName("重复投递的事件不再产生通知")
    void duplicateEventIsIgnored() {
        when(notifications.exists("evt-1", 2L)).thenReturn(true);

        projector.on(new AnswerSubmittedEvent("evt-1", NOW, 100L, 10L, 5L, 2L, "跳表的实现"));

        verify(notifications, never()).save(any());
    }

    @Test
    @DisplayName("回答被采纳：通知回答作者；自我采纳不发")
    void answerAcceptedNotifiesAnswerAuthor() {
        projector.on(new AnswerAcceptedEvent("evt-2", NOW, 100L, 10L, 5L, 2L, 2L, "跳表的实现"));

        Notification n = capturedNotification();
        assertThat(n.recipientId()).isEqualTo(5L);
        assertThat(n.type()).isEqualTo(NotificationType.ANSWER_ACCEPTED);
        assertThat(n.title()).isEqualTo("你的回答被采纳：「跳表的实现」");
        assertThat(n.link()).isEqualTo("/questions/10");

        projector.on(new AnswerAcceptedEvent("evt-3", NOW, 100L, 10L, 2L, 2L, 2L, "跳表的实现"));
        verify(notifications, times(1)).save(any());
    }

    @Test
    @DisplayName("教师认证：通知回答作者；自认证不发")
    void answerEndorsedNotifiesAnswerAuthorOnce() {
        projector.on(new AnswerEndorsedEvent("evt-2", NOW, 100L, 10L, 5L, 9L, "跳表的实现"));

        Notification n = capturedNotification();
        assertThat(n.recipientId()).isEqualTo(5L);
        assertThat(n.type()).isEqualTo(NotificationType.ANSWER_ENDORSED);
        assertThat(n.title()).isEqualTo("你的回答获得教师认证：「跳表的实现」");

        projector.on(new AnswerEndorsedEvent("evt-3", NOW, 100L, 10L, 5L, 5L, "跳表的实现"));
        verify(notifications, times(1)).save(any());
    }

    @Test
    @DisplayName("评论提及：只提醒他人，忽略不存在与自己的昵称")
    void commentMentionsNotifyOtherUsersOnly() {
        when(qa.findQuestion(10L)).thenReturn(Optional.of(new QuestionRef(10L, 1L, 100L, "跳表的实现", null, false)));
        when(identity.findByDisplayName("王老师")).thenReturn(Optional.of(user(7L, "王老师", Role.TEACHER, true)));
        when(identity.findByDisplayName("小明")).thenReturn(Optional.of(user(3L, "小明", Role.STUDENT, false)));
        when(identity.findByDisplayName("查无此人")).thenReturn(Optional.empty());
        when(identity.findUser(3L)).thenReturn(Optional.of(user(3L, "小刚", Role.STUDENT, false)));

        projector.on(new CommentPostedEvent("evt-4", NOW, 50L, 10L, 3L,
                "感谢 @王老师 与 @小明 ，另外 @查无此人 也看看"));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(captor.capture());
        Notification n = captor.getValue();
        assertThat(n.recipientId()).isEqualTo(7L);
        assertThat(n.type()).isEqualTo(NotificationType.MENTIONED);
        assertThat(n.title()).isEqualTo("小刚 在「跳表的实现」的评论中提到了你");
        assertThat(n.link()).isEqualTo("/questions/10");
    }

    @Test
    @DisplayName("评论无 @提及时不产生通知")
    void commentWithoutMentionSavesNothing() {
        when(qa.findQuestion(10L)).thenReturn(Optional.of(new QuestionRef(10L, 1L, null, "跳表的实现", null, false)));

        projector.on(new CommentPostedEvent("evt-4", NOW, 50L, 10L, 3L, "这段代码的时间复杂度是多少"));

        verify(notifications, never()).save(any());
    }

    @Test
    @DisplayName("悬赏结算：通知获奖者，问题标题缺失时用 ID 兜底")
    void bountyAwardedNotifiesWinner() {
        when(qa.findQuestion(10L)).thenReturn(Optional.empty());

        projector.on(new BountyAwardedEvent("evt-5", NOW, 30L, 10L, 9L, 5L, 50));

        Notification n = capturedNotification();
        assertThat(n.recipientId()).isEqualTo(5L);
        assertThat(n.type()).isEqualTo(NotificationType.BOUNTY_AWARDED);
        assertThat(n.title()).isEqualTo("你赢得了悬赏 50 分：「问题 #10」");
        assertThat(n.link()).isEqualTo("/questions/10");
    }

    @Test
    @DisplayName("徽章授予：通知用户并链接到声誉页")
    void badgeAwardedNotifiesUser() {
        projector.on(new BadgeAwardedEvent("evt-6", NOW, 5L, "FIRST_ACCEPTED", "初露锋芒"));

        Notification n = capturedNotification();
        assertThat(n.recipientId()).isEqualTo(5L);
        assertThat(n.type()).isEqualTo(NotificationType.BADGE_AWARDED);
        assertThat(n.title()).isEqualTo("获得徽章：初露锋芒");
        assertThat(n.link()).isEqualTo("/users/5/reputation");
    }
}
