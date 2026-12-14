package com.campusoverflow.discovery.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusoverflow.discovery.domain.notification.MentionParser;
import com.campusoverflow.discovery.domain.notification.Notification;
import com.campusoverflow.discovery.domain.notification.NotificationType;
import com.campusoverflow.discovery.domain.search.RelatedQuestionPolicy;
import com.campusoverflow.discovery.domain.search.SearchDocument;
import com.campusoverflow.discovery.domain.search.SearchHit;
import com.campusoverflow.discovery.domain.search.SearchQuery;
import com.campusoverflow.discovery.domain.search.SearchSort;
import com.campusoverflow.shared.domain.BusinessRuleException;
import com.campusoverflow.shared.page.PageRequest;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 内容发现领域补充用例：投影值对象、搜索条件边界与通知重建。 */
class DiscoveryDomainCoverageTest {

    private static final Instant NOW = Instant.parse("2026-12-10T08:00:00Z");

    @Test
    @DisplayName("搜索文档复制标签列表，调用方后续修改不影响已建文档")
    void searchDocumentDefensivelyCopiesTags() {
        SearchDocument doc = new SearchDocument(10L, 100L, 5L, "跳表的实现", "并发场景优先跳表",
                List.of("数据结构"), NOW);

        assertThat(doc.questionId()).isEqualTo(10L);
        assertThat(doc.courseId()).isEqualTo(100L);
        assertThat(doc.authorId()).isEqualTo(5L);
        assertThat(doc.title()).isEqualTo("跳表的实现");
        assertThat(doc.bodyText()).isEqualTo("并发场景优先跳表");
        assertThat(doc.tags()).containsExactly("数据结构");
        assertThat(doc.createdAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> doc.tags().add("并发")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("搜索命中暴露排序与展示所需字段")
    void searchHitExposesRankingFields() {
        SearchHit hit = new SearchHit(10L, "跳表的实现", "优先跳表", List.of("数据结构"), 100L, 5L,
                7, 2, true, true, NOW);

        assertThat(hit.questionId()).isEqualTo(10L);
        assertThat(hit.title()).isEqualTo("跳表的实现");
        assertThat(hit.snippet()).isEqualTo("优先跳表");
        assertThat(hit.tags()).containsExactly("数据结构");
        assertThat(hit.courseId()).isEqualTo(100L);
        assertThat(hit.authorId()).isEqualTo(5L);
        assertThat(hit.score()).isEqualTo(7);
        assertThat(hit.answerCount()).isEqualTo(2);
        assertThat(hit.accepted()).isTrue();
        assertThat(hit.bountyOpen()).isTrue();
        assertThat(hit.createdAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("无关键词时按最新排序、默认首页，标签统一小写")
    void queryWithoutKeywordDefaultsToNewestAndFirstPage() {
        SearchQuery q = new SearchQuery(null, 100L, "  数据结构  ", null, false, false, null);

        assertThat(q.keyword()).isNull();
        assertThat(q.terms()).isEmpty();
        assertThat(q.tag()).isEqualTo("数据结构");
        assertThat(q.sort()).isEqualTo(SearchSort.NEWEST);
        assertThat(q.page()).isEqualTo(new PageRequest(1, 20));
    }

    @Test
    @DisplayName("有关键词且未指定排序时按相关度排序")
    void queryWithKeywordDefaultsToRelevance() {
        SearchQuery q = new SearchQuery("红黑树 跳表", null, "  ", null, false, false, new PageRequest(2, 10));

        assertThat(q.terms()).containsExactly("红黑树", "跳表");
        assertThat(q.sort()).isEqualTo(SearchSort.RELEVANCE);
        assertThat(q.tag()).isNull();
        assertThat(q.page()).isEqualTo(new PageRequest(2, 10));
    }

    @Test
    @DisplayName("关键词超过 50 个字符时抛 DIS-1002")
    void queryRejectsTooLongKeyword() {
        String longKeyword = "跳".repeat(51);

        assertThatThrownBy(() -> new SearchQuery(longKeyword, null, null, null, false, false, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("50");
    }

    @Test
    @DisplayName("通知可按持久化状态重建，主键只分配一次")
    void notificationReconstituteAndViews() {
        Notification n = Notification.reconstitute(7L, 2L, NotificationType.MENTIONED, "有人提到了你", "/questions/10",
                "evt-1", true, NOW);

        assertThat(n.id()).isEqualTo(7L);
        assertThat(n.recipientId()).isEqualTo(2L);
        assertThat(n.type()).isEqualTo(NotificationType.MENTIONED);
        assertThat(n.title()).isEqualTo("有人提到了你");
        assertThat(n.link()).isEqualTo("/questions/10");
        assertThat(n.sourceEventId()).isEqualTo("evt-1");
        assertThat(n.read()).isTrue();
        assertThat(n.createdAt()).isEqualTo(NOW);

        Notification fresh = Notification.create(2L, NotificationType.BOUNTY_AWARDED, "你赢得了悬赏", "/questions/10",
                "evt-2", NOW);
        fresh.assignId(8L);
        assertThat(fresh.id()).isEqualTo(8L);
        assertThat(fresh.read()).isFalse();
    }

    @Test
    @DisplayName("空的评论内容不产生提及")
    void mentionsOfEmptyTextAreEmpty() {
        assertThat(MentionParser.extract(null)).isEmpty();
        assertThat(MentionParser.extract("")).isEmpty();
    }

    @Test
    @DisplayName("Jaccard 相似度在并集为空时定义为 0")
    void jaccardOfEmptySetsIsZero() {
        assertThat(RelatedQuestionPolicy.jaccard(0, 0, 0)).isZero();
        assertThat(RelatedQuestionPolicy.jaccard(1, 2, 3)).isEqualTo(0.25);
    }
}
