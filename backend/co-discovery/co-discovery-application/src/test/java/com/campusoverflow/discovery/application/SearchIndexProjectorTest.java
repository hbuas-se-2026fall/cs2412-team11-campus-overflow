package com.campusoverflow.discovery.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.search.SearchDocument;
import com.campusoverflow.discovery.domain.search.SearchIndex;
import com.campusoverflow.qa.api.event.AnswerAcceptedEvent;
import com.campusoverflow.qa.api.event.AnswerSubmittedEvent;
import com.campusoverflow.qa.api.event.ContentDeletedEvent;
import com.campusoverflow.qa.api.event.QuestionEditedEvent;
import com.campusoverflow.qa.api.event.QuestionPostedEvent;
import com.campusoverflow.qa.api.event.VoteCastEvent;
import com.campusoverflow.reputation.api.event.BountyAwardedEvent;
import com.campusoverflow.reputation.api.event.BountyClosedEvent;
import com.campusoverflow.reputation.api.event.BountyOpenedEvent;
import com.campusoverflow.shared.event.ProcessedEventStore;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 搜索投影器：事件折叠为搜索文档，且每个事件先经幂等守卫去重。 */
class SearchIndexProjectorTest {

    private static final Instant NOW = Instant.parse("2026-12-10T08:00:00Z");
    private static final String CONSUMER = "discovery.search-index";

    private SearchIndex index;
    private ProcessedEventStore processed;
    private SearchIndexProjector projector;

    @BeforeEach
    void setUp() {
        index = mock(SearchIndex.class);
        processed = mock(ProcessedEventStore.class);
        projector = new SearchIndexProjector(index, processed);
    }

    private void firstTime(String eventId) {
        when(processed.markProcessed(eventId, CONSUMER)).thenReturn(true);
    }

    private void duplicate(String eventId) {
        when(processed.markProcessed(eventId, CONSUMER)).thenReturn(false);
    }

    @Test
    @DisplayName("问题发布：插入搜索文档并沿用问题字段")
    void questionPostedInsertsDocument() {
        firstTime("evt-1");

        projector.on(new QuestionPostedEvent("evt-1", NOW, 10L, 5L, 100L, "跳表的实现",
                "并发场景优先跳表", List.of("数据结构", "并发")));

        ArgumentCaptor<SearchDocument> captor = ArgumentCaptor.forClass(SearchDocument.class);
        verify(index).insert(captor.capture());
        SearchDocument doc = captor.getValue();
        assertThat(doc.questionId()).isEqualTo(10L);
        assertThat(doc.courseId()).isEqualTo(100L);
        assertThat(doc.authorId()).isEqualTo(5L);
        assertThat(doc.title()).isEqualTo("跳表的实现");
        assertThat(doc.bodyText()).isEqualTo("并发场景优先跳表");
        assertThat(doc.tags()).containsExactly("数据结构", "并发");
        assertThat(doc.createdAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("问题编辑：只更新文本与标签")
    void questionEditedUpdatesText() {
        firstTime("evt-2");

        projector.on(new QuestionEditedEvent("evt-2", NOW, 10L, "跳表的实现（修订）", "新的正文",
                List.of("数据结构")));

        verify(index).updateText(10L, "跳表的实现（修订）", "新的正文", List.of("数据结构"), NOW);
    }

    @Test
    @DisplayName("回答提交：回答数加一")
    void answerSubmittedIncrementsAnswerCount() {
        firstTime("evt-3");

        projector.on(new AnswerSubmittedEvent("evt-3", NOW, 100L, 10L, 5L, 2L, "跳表的实现"));

        verify(index).adjustAnswerCount(10L, 1, NOW);
    }

    @Test
    @DisplayName("内容删除：问题软删除，回答则回答数减一")
    void contentDeletedBranchesOnTargetType() {
        firstTime("evt-4");
        firstTime("evt-5");

        projector.on(new ContentDeletedEvent("evt-4", NOW, "QUESTION", 10L, 10L));
        projector.on(new ContentDeletedEvent("evt-5", NOW, "ANSWER", 100L, 10L));

        verify(index).markDeleted(10L);
        verify(index).adjustAnswerCount(10L, -1, NOW);
    }

    @Test
    @DisplayName("回答采纳：标记问题已有采纳答案")
    void answerAcceptedMarksAccepted() {
        firstTime("evt-6");

        projector.on(new AnswerAcceptedEvent("evt-6", NOW, 100L, 10L, 5L, 2L, 2L, "跳表的实现"));

        verify(index).markAccepted(10L, NOW);
    }

    @Test
    @DisplayName("投票：仅问题票影响热度分，回答票忽略")
    void voteCastOnlyAdjustsQuestionScore() {
        firstTime("evt-7");
        firstTime("evt-8");

        projector.on(new VoteCastEvent("evt-7", NOW, "QUESTION", 10L, 2L, 5L, 10L, -1, 1));
        projector.on(new VoteCastEvent("evt-8", NOW, "ANSWER", 100L, 5L, 7L, 10L, 0, 1));

        verify(index).adjustScore(10L, 2);
        verify(index, never()).adjustScore(100L, 1);
    }

    @Test
    @DisplayName("悬赏开启/发放/关闭：切换搜索投影的悬赏标记")
    void bountyEventsToggleBountyFlag() {
        firstTime("evt-9");
        firstTime("evt-10");
        firstTime("evt-11");

        projector.on(new BountyOpenedEvent("evt-9", NOW, 30L, 10L, 9L, 50, NOW.plusSeconds(3600)));
        projector.on(new BountyAwardedEvent("evt-10", NOW, 30L, 10L, 9L, 5L, 50));
        projector.on(new BountyClosedEvent("evt-11", NOW, 30L, 10L, 9L, 50));

        verify(index).setBountyOpen(10L, true);
        verify(index, org.mockito.Mockito.times(2)).setBountyOpen(10L, false);
    }

    @Test
    @DisplayName("重复投递的事件全部跳过，不触碰索引")
    void duplicateEventsAreSkipped() {
        for (String eventId : List.of("evt-1", "evt-2", "evt-3", "evt-4", "evt-6", "evt-7", "evt-9", "evt-10",
                "evt-11")) {
            duplicate(eventId);
        }

        projector.on(new QuestionPostedEvent("evt-1", NOW, 10L, 5L, 100L, "跳表", "正文", List.of("数据结构")));
        projector.on(new QuestionEditedEvent("evt-2", NOW, 10L, "跳表", "正文", List.of("数据结构")));
        projector.on(new AnswerSubmittedEvent("evt-3", NOW, 100L, 10L, 5L, 2L, "跳表"));
        projector.on(new ContentDeletedEvent("evt-4", NOW, "QUESTION", 10L, 10L));
        projector.on(new AnswerAcceptedEvent("evt-6", NOW, 100L, 10L, 5L, 2L, 2L, "跳表"));
        projector.on(new VoteCastEvent("evt-7", NOW, "QUESTION", 10L, 2L, 5L, 10L, 0, 1));
        projector.on(new BountyOpenedEvent("evt-9", NOW, 30L, 10L, 9L, 50, NOW));
        projector.on(new BountyAwardedEvent("evt-10", NOW, 30L, 10L, 9L, 5L, 50));
        projector.on(new BountyClosedEvent("evt-11", NOW, 30L, 10L, 9L, 50));

        verifyNoInteractions(index);
    }
}
