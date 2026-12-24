package com.shop.review.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows.*;
import com.shop.review.mapper.ReviewMapper;
import com.shop.review.mapper.ReviewMapper.ListQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/** 상품평 조회: 쓸 수 있는 상품, 내 상품평, 상품 화면의 목록과 요약, 내 반응 (PM-133 A, PM-135 A). 회원 번호·주문번호·신고 수는 남에게 주지 않는다 */
@Service
@Transactional(readOnly = true)
public class ReviewQueryService {

    static final int MINE_SIZE = 20, LIST_MAX = 30;
    /** 이의를 낼 수 없는 사유 (PM-122 A). 배송 완료 취소는 다시 배송되면 풀리는 것이라 판단할 것이 없다 */
    private static final Set<String> NO_OBJECTION = Set.of("ORDER_RETURNED", "SANCTIONED", "DELIVERY_REVERTED");

    public enum Sort { NEW, HELPFUL, RATING_HIGH, RATING_LOW }

    public record Writable(String orderNo, String orderItemNo, String styleNo, String productName, String colorName, String sizeName, String imageUrl,
                           LocalDateTime deliveredAt, LocalDateTime writableUntil, boolean sizeFeedbackRequired) {}
    public record Limits(int bodyMin, int bodyMax) {}
    public record WritablePage(List<Writable> items, String nextCursor, Limits limits) {}

    public record ObjectionView(boolean allowed, LocalDateTime at, String result, String resultReason) {}
    public record MyReview(long reviewId, int rowVersion, String orderNo, String orderItemNo, String styleNo, String productName, String colorName, String sizeName,
                           int rating, String sizeFeedback, String body, List<Object> photos, String status, String hiddenReason, ObjectionView objection,
                           Object sellerReply, boolean editable, LocalDateTime editableUntil, LocalDateTime createdAt, LocalDateTime editedAt) {}
    public record MyPage(List<MyReview> items, String nextCursor) {}

    /** 임시조치로 가린 자리는 reviewId와 notice만 있고 나머지는 모두 비어 있다 */
    public record ListedReview(long reviewId, String notice, String writerName, Boolean writerWithdrawn, Integer rating, String sizeFeedback, String colorName,
                               String sizeName, String gradeName, String body, Boolean edited, List<Object> photos, Integer helpfulCount, Object sellerReply,
                               String compensationText, Boolean previousGeneration, LocalDateTime createdAt) {}
    public record ListPage(List<ListedReview> items, String nextCursor, Integer totalCount) {}
    public record SummaryView(int reviewCount, BigDecimal averageRating, int sizeSmall, int sizeTrueToSize, int sizeLarge, LocalDateTime updatedAt) {}
    public record ReactionView(long reviewId, boolean mine, boolean reportedByMe) {}

    private final ReviewMapper mapper;
    private final ReviewPolicy policy;
    private final Clock clock;

    public ReviewQueryService(ReviewMapper mapper, ReviewPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.clock = clock;
    }

    public WritablePage writable(long memberId, String cursor) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Purchase> rows = mapper.findWritable(memberId, policy.deliveredAfter(now), idCursor(cursor), MINE_SIZE + 1);
        List<Purchase> page = cut(rows, MINE_SIZE);
        return new WritablePage(page.stream().map(p -> new Writable(p.orderNo, p.orderItemNo, p.styleNo, p.styleNm, p.colorDisplayNm, p.sizeNm, p.productImageUrl,
                p.deliveredAt, policy.writableUntil(p.deliveredAt), !"FREE_SIZE".equals(p.sizeSystemCd))).toList(),
                rows.size() > MINE_SIZE ? encode(String.valueOf(page.getLast().orderItemId)) : null, new Limits(policy.bodyMin(), ReviewWriteService.BODY_MAX));
    }

    public MyPage mine(long memberId, String cursor) {
        List<Mine> rows = mapper.findMine(memberId, null, idCursor(cursor), MINE_SIZE + 1);
        List<Mine> page = cut(rows, MINE_SIZE);
        return new MyPage(page.stream().map(this::view).toList(), rows.size() > MINE_SIZE ? encode(String.valueOf(page.getLast().reviewId)) : null);
    }

    public MyReview mineOne(long memberId, long reviewId) {
        return mapper.findMine(memberId, reviewId, null, 1).stream().findFirst().map(this::view)
                .orElseThrow(() -> new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다."));
    }

    public ListPage list(SalesChannel channel, String styleNo, Sort sort, Long colorId, String sizeCd, String cursor, int size) {
        if (size < 1 || size > LIST_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "size는 1에서 " + LIST_MAX + "까지입니다.");
        VisibleStyle s = visible(channel, styleNo);
        String[] after = cursor == null || cursor.isBlank() ? null : listCursor(cursor, sort);
        List<Long> skus = sizeCd == null || sizeCd.isBlank() ? null : mapper.findSkuIds(s.reviewGroupStyleId, sizeCd);
        if (skus != null && skus.isEmpty()) return new ListPage(List.of(), null, after == null ? 0 : null);
        ListQuery q = new ListQuery(s.reviewGroupStyleId, s.styleId, sort.name(), colorId, skus, after == null ? null : after[1],
                after == null ? null : Long.valueOf(after[2]), size + 1);
        List<Listed> rows = mapper.findList(q), page = cut(rows, size);
        String next = null;
        if (rows.size() > size) {
            Listed l = page.getLast();
            String v = switch (sort) {
                case NEW -> l.createdAt.toString();
                case HELPFUL -> String.valueOf(l.helpfulCnt);
                case RATING_HIGH, RATING_LOW -> String.valueOf(l.ratingVal);
            };
            next = encode(sort + "|" + v + "|" + l.reviewId);
        }
        return new ListPage(page.stream().map(ReviewQueryService::view).toList(), next, after == null ? mapper.countList(q) : null);
    }

    public SummaryView summary(SalesChannel channel, String styleNo) {
        Summary s = mapper.findSummary(visible(channel, styleNo).styleId);
        return new SummaryView(s.reviewCnt, s.reviewAverageRatingVal, s.sizeFeedbackSmallCnt, s.sizeFeedbackTrueToSizeCnt, s.sizeFeedbackLargeCnt, s.reviewCacheUpdatedAt);
    }

    public List<ReactionView> reactions(long memberId, List<Long> reviewIds) {
        if (reviewIds.isEmpty()) return List.of();
        if (reviewIds.size() > LIST_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "한 번에 " + LIST_MAX + "개까지입니다.");
        return mapper.findReactions(memberId, reviewIds).stream().map(r -> new ReactionView(r.reviewId, r.mine, r.reportedByMe)).toList();
    }

    // ----------------------------------------------------------------

    private VisibleStyle visible(SalesChannel channel, String styleNo) {
        VisibleStyle s = mapper.findVisibleStyle(styleNo, channel.name(), LocalDateTime.now(clock));
        if (s == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품이 없습니다.");
        return s;
    }

    private MyReview view(Mine m) {
        boolean published = "PUBLISHED".equals(m.reviewStatusCd);
        LocalDateTime until = m.deliveredAt == null ? null : policy.writableUntil(m.deliveredAt);
        boolean editable = published && until != null && !LocalDateTime.now(clock).isAfter(until);
        ObjectionView objection = "HIDDEN".equals(m.reviewStatusCd)
                ? new ObjectionView(m.objectionAt == null && !NO_OBJECTION.contains(m.hiddenReasonCd), m.objectionAt, m.objectionResultCd, m.objectionResultCn) : null;
        return new MyReview(m.reviewId, m.rowVer, m.orderNo, m.orderItemNo, m.styleNo, m.styleNm, m.colorDisplayNm, m.sizeDisplayNm, m.ratingVal, m.sizeFeedbackCd,
                m.reviewBodyCn, List.of(), m.reviewStatusCd, m.hiddenReasonCd, objection, null, editable, until, m.createdAt, m.lastEditedAt);
    }

    private static ListedReview view(Listed l) {
        if (l.tempMeasure) return new ListedReview(l.reviewId, "TEMPORARY_MEASURE", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        // 별명이 없는 회원은 이름을 만들지 않고 비워 둔다 (IM-1355의 답 전)
        return new ListedReview(l.reviewId, null, l.nicknameNm, l.writerWithdrawn, l.ratingVal, l.sizeFeedbackCd, l.colorDisplayNm, l.sizeDisplayNm, l.gradeNm,
                l.reviewBodyCn, l.lastEditedAt != null, List.of(), l.helpfulCnt, null, l.compensationDisclosureDesc, l.previousGeneration, l.createdAt);
    }

    private static <T> List<T> cut(List<T> rows, int size) {
        return rows.size() > size ? rows.subList(0, size) : rows;
    }

    private static String encode(String v) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(v.getBytes(StandardCharsets.UTF_8));
    }

    private static Long idCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) return null;
        try {
            return Long.valueOf(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw badCursor();
        }
    }

    private static String[] listCursor(String cursor, Sort sort) {
        try {
            String[] p = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|", -1);
            if (p.length != 3 || Sort.valueOf(p[0]) != sort) throw badCursor();
            Long.parseLong(p[2]);
            if (sort == Sort.NEW) LocalDateTime.parse(p[1]); else Integer.parseInt(p[1]);
            return p;
        } catch (IllegalArgumentException | java.time.DateTimeException e) {
            throw badCursor();
        }
    }

    private static BusinessException badCursor() {
        return new BusinessException(ErrorCode.INVALID_CURSOR, "목록 커서가 올바르지 않습니다. 처음부터 다시 불러오세요.");
    }
}
