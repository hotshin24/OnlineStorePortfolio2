package com.shop.review.service;

import com.shop.common.web.BusinessException;
import com.shop.review.domain.ReviewRows.Listed;
import com.shop.review.service.ReviewQueryService.Sort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 더 보기의 커서 (사용자 조건 10: 중복과 누락 방지). SQL은 매퍼 시험에서 따로 본다 */
class ReviewCursorTest {

    private static Listed row(long id, int helpful) {
        Listed l = new Listed();
        l.reviewId = id;
        l.helpfulCnt = helpful;
        l.createdAt = LocalDateTime.of(2026, 12, 1, 0, 0).plusMinutes(id);
        return l;
    }

    @Test
    @DisplayName("보는 동안 도움돼요 수가 계속 바뀌어도 모든 글이 한 번씩만 나온다")
    void helpfulChangesBetweenPages() {
        Random r = new Random(7);
        for (int round = 0; round < 200; round++) {
            List<Listed> all = new ArrayList<>();
            for (int i = 0; i < 95; i++) all.add(row(1000 + i * 37L, r.nextInt(10)));
            List<Long> shown = new ArrayList<>();
            ReviewCursor c = null;
            while (true) {
                Set<Long> seen = c == null ? Set.of() : new HashSet<>(c.seen());
                List<Listed> rows = all.stream().filter(l -> !seen.contains(l.reviewId))
                        .sorted(Comparator.comparingInt((Listed l) -> -l.helpfulCnt).thenComparing(l -> -l.reviewId)).limit(11).toList();
                List<Listed> page = rows.subList(0, Math.min(10, rows.size()));
                page.forEach(l -> shown.add(l.reviewId));
                if (rows.size() <= 10) break;
                c = ReviewCursor.read(ReviewCursor.next(c, Sort.HELPFUL, page), Sort.HELPFUL);
                all.forEach(l -> l.helpfulCnt = Math.max(0, l.helpfulCnt + r.nextInt(5) - 2));
            }
            assertThat(shown).doesNotHaveDuplicates().hasSize(95);
        }
    }

    @Test
    @DisplayName("이미 보여 준 번호 1,000개를 담아도 커서는 3,000자를 넘지 않고, 그보다 많으면 더 잇지 않는다")
    void seenLimit() {
        List<Listed> page = new ArrayList<>();
        for (int i = 0; i < 1000; i++) page.add(row(5_000_000_000L + i * 200L, 0));
        String cursor = ReviewCursor.next(null, Sort.RATING_LOW, page);
        assertThat(cursor.length()).isLessThan(3000);
        ReviewCursor c = ReviewCursor.read(cursor, Sort.RATING_LOW);
        assertThat(c.seen()).containsExactlyElementsOf(page.stream().map(l -> l.reviewId).toList());
        assertThat(ReviewCursor.next(c, Sort.RATING_LOW, List.of(row(1, 0)))).isNull();
    }

    @Test
    @DisplayName("다른 정렬의 커서, 고친 커서, 뜻 없는 글자는 400으로 거절한다")
    void badCursors() {
        String helpful = ReviewCursor.next(null, Sort.HELPFUL, List.of(row(300, 1)));
        String recent = ReviewCursor.next(null, Sort.NEW, List.of(row(300, 1)));
        assertThat(ReviewCursor.read(recent, Sort.NEW).id()).isEqualTo(300L);
        for (Object[] x : new Object[][]{{helpful, Sort.NEW}, {recent, Sort.HELPFUL}, {helpful, Sort.RATING_HIGH}, {"%%%", Sort.NEW}, {"", Sort.NEW}, {"AQ", Sort.HELPFUL},
                {Base64.getUrlEncoder().encodeToString(new byte[]{1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 1}), Sort.HELPFUL}, {Base64.getUrlEncoder().encodeToString(new byte[]{1, -1}), Sort.HELPFUL}})
            assertThatThrownBy(() -> ReviewCursor.read((String) x[0], (Sort) x[1])).as(String.valueOf(x[0])).isInstanceOf(BusinessException.class);
    }
}
