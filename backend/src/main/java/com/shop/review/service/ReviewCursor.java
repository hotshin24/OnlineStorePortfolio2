package com.shop.review.service;

import com.shop.review.domain.ReviewRows.Listed;
import com.shop.review.service.ReviewQueryService.Sort;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.*;

/**
 * "더 보기"의 이어 갈 자리. 어떤 정렬이든 앞 쪽에 나온 글이 다시 나오거나 아직 안 나온 글이 빠지지 않아야 한다.
 * <ul>
 *   <li>최신순: 마지막 글의 작성 일시와 번호. 둘 다 바뀌지 않는 값이다.</li>
 *   <li>도움돼요순·별점순: 수와 별점이 보는 동안 바뀌므로 값으로 이어 갈 수 없다. 이미 보여 준 글의 번호를 모두 담는다.
 *       번호는 차이만 적어 한 건에 1~3바이트다. 주소 길이 때문에 {@link #SEEN_MAX}건까지만 이어지고 그 뒤로는 최신순으로 봐야 한다.</li>
 * </ul>
 */
record ReviewCursor(String createdAt, Long id, List<Long> seen) {

    static final int SEEN_MAX = 1000;

    static String next(ReviewCursor before, Sort sort, List<Listed> page) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(sort.ordinal());
        if (sort == Sort.NEW) {
            Listed last = page.getLast();
            out.writeBytes((last.createdAt + "|" + last.reviewId).getBytes(StandardCharsets.UTF_8));
        } else {
            TreeSet<Long> seen = new TreeSet<>(before == null ? List.of() : before.seen);
            page.forEach(l -> seen.add(l.reviewId));
            if (seen.size() > SEEN_MAX) return null;
            long prev = 0;
            for (long id : seen) {
                long gap = id - prev;
                prev = id;
                for (; gap > 0x7F; gap >>>= 7) out.write((int) (gap & 0x7F) | 0x80);
                out.write((int) gap);
            }
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }

    static ReviewCursor read(String cursor, Sort sort) {
        try {
            byte[] b = Base64.getUrlDecoder().decode(cursor);
            if (b.length < 2 || b[0] != sort.ordinal()) throw ReviewQueryService.badCursor();
            if (sort == Sort.NEW) {
                String[] p = new String(b, 1, b.length - 1, StandardCharsets.UTF_8).split("\\|", -1);
                if (p.length != 2) throw ReviewQueryService.badCursor();
                return new ReviewCursor(LocalDateTime.parse(p[0]).toString(), Long.valueOf(p[1]), null);
            }
            List<Long> seen = new ArrayList<>();
            long id = 0, gap = 0;
            int shift = 0;
            for (int i = 1; i < b.length; i++) {
                gap |= (long) (b[i] & 0x7F) << shift;
                shift += 7;
                if (b[i] < 0) {
                    if (shift > 56) throw ReviewQueryService.badCursor();
                    continue;
                }
                seen.add(id += gap);
                gap = shift = 0;
            }
            if (shift != 0 || seen.isEmpty() || seen.size() > SEEN_MAX) throw ReviewQueryService.badCursor();
            return new ReviewCursor(null, null, seen);
        } catch (IllegalArgumentException | DateTimeException e) {
            throw ReviewQueryService.badCursor();
        }
    }
}
