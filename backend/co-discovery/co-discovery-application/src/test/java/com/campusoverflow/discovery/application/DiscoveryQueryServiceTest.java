package com.campusoverflow.discovery.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.search.SearchHit;
import com.campusoverflow.discovery.domain.search.SearchIndex;
import com.campusoverflow.discovery.domain.search.SearchPort;
import com.campusoverflow.discovery.domain.search.SearchQuery;
import com.campusoverflow.discovery.domain.search.SearchSort;
import com.campusoverflow.identity.api.IdentityApi;
import com.campusoverflow.identity.api.UserSummary;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DiscoveryQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T08:00:00Z");

    private SearchPort search;
    private SearchIndex index;
    private IdentityApi identity;
    private DiscoveryQueryService service;

    @BeforeEach
    void setUp() {
        search = mock(SearchPort.class);
        index = mock(SearchIndex.class);
        identity = mock(IdentityApi.class);
        service = new DiscoveryQueryService(search, index, identity);
    }

    private static SearchQuery query() {
        return new SearchQuery("跳表", null, null, SearchSort.RELEVANCE, false, false, new PageRequest(1, 20));
    }

    private static SearchHit hit() {
        return new SearchHit(10L, "跳表和红黑树如何取舍", "并发场景优先跳表", List.of("数据结构"),
                100L, 5L, 7, 2, true, false, NOW);
    }

    @Test
    @DisplayName("搜索：命中映射为视图并带作者信息")
    void searchMapsHitsWithAuthor() {
        when(search.search(query())).thenReturn(new PageResult<>(List.of(hit()), 1, 1, 20));
        when(identity.findUsers(List.of(5L))).thenReturn(Map.of(5L,
                new UserSummary(5L, "小红", Role.STUDENT, true, "计算机工程学院")));

        PageResult<SearchResultView> page = service.search(query());

        assertThat(page.total()).isEqualTo(1);
        SearchResultView view = page.items().get(0);
        assertThat(view.id()).isEqualTo(10L);
        assertThat(view.title()).isEqualTo("跳表和红黑树如何取舍");
        assertThat(view.excerpt()).isEqualTo("并发场景优先跳表");
        assertThat(view.tags()).containsExactly("数据结构");
        assertThat(view.courseId()).isEqualTo(100L);
        assertThat(view.author().displayName()).isEqualTo("小红");
        assertThat(view.author().role()).isEqualTo("STUDENT");
        assertThat(view.author().verified()).isTrue();
        assertThat(view.score()).isEqualTo(7);
        assertThat(view.accepted()).isTrue();
    }

    @Test
    @DisplayName("搜索：作者查不到时降级为已注销用户")
    void searchMissingAuthorFallsBack() {
        when(search.search(query())).thenReturn(new PageResult<>(List.of(hit()), 1, 1, 20));
        when(identity.findUsers(List.of(5L))).thenReturn(Map.of());

        SearchResultView view = service.search(query()).items().get(0);

        assertThat(view.author().displayName()).isEqualTo("已注销用户");
        assertThat(view.author().role()).isEqualTo("STUDENT");
        assertThat(view.author().verified()).isFalse();
    }

    @Test
    @DisplayName("相关问题：问题没有标签时返回空列表")
    void relatedWithoutTagsReturnsEmpty() {
        when(index.findTags(10L)).thenReturn(List.of());

        assertThat(service.related(10L, 5)).isEmpty();
    }

    @Test
    @DisplayName("相关问题：按 Jaccard 相似度从高到低排序")
    void relatedRanksBySimilarity() {
        when(index.findTags(10L)).thenReturn(List.of("数据结构", "跳表"));
        when(index.findCandidatesSharingTags(10L, List.of("数据结构", "跳表"), 15)).thenReturn(List.of(
                new SearchIndex.RelatedCandidate(21L, "红黑树", 1, 3, 9, 4, false),
                new SearchIndex.RelatedCandidate(22L, "跳表实现", 2, 2, 5, 1, true)));

        List<RelatedQuestionView> related = service.related(10L, 5);

        assertThat(related).extracting(RelatedQuestionView::id).containsExactly(22L, 21L);
        assertThat(related.get(0).similarity()).isEqualTo(1.0);
        assertThat(related.get(1).similarity()).isEqualTo(0.25);
    }
}