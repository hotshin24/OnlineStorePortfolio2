package com.shop.review.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.DetailRatings;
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
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 상품평 조회: 쓸 수 있는 상품, 내 상품평, 상품 화면의 목록과 요약, 내 반응 (PM-133 A, PM-135 A). 회원 번호·주문번호·신고 수는 남에게 주지 않는다 */
@Service
@Transactional(readOnly = true)
public class ReviewQueryService {

    static final int MINE_SIZE = 20, LIST_MAX = 30;
    /** 이의를 낼 수 없는 사유 (PM-122 A). 배송 완료 취소는 다시 배송되면 풀리는 것이라 판단할 것이 없다 */

    public enum Sort { NEW, HELPFUL, RATING_HIGH, RATING_LOW }

    public record Writable(String orderNo, String orderItemNo, String styleNo, String productName, String colorName, String sizeName, String imageUrl,
                           LocalDateTime deliveredAt, LocalDateTime writableUntil, boolean sizeFeedbackRequired, List<String> detailRatingItems, ReviewBodyInfoService.Options bodyInfoOptions) {}
    public record Limits(int bodyMin, int bodyMax, int photoMax, int photoMaxBytes, long requestMaxBytes, List<String> photoTypes) {}
    public record Written(String orderItemNo, long reviewId) {}
    /** written은 주문번호로 물었을 때만, totalCount는 거르지 않은 첫 쪽에만 있다 */
    public record WritablePage(List<Writable> items, String nextCursor, Integer totalCount, List<Written> written, Limits limits) {}

    /** 답글을 쓴 관리자의 이름은 주지 않는다 */
    public record ReplyView(String text, LocalDateTime repliedAt, LocalDateTime editedAt) {
        static ReplyView of(String text, LocalDateTime at, LocalDateTime edited) {
            return text == null ? null : new ReplyView(text, at, edited);
        }
    }
    public record ObjectionView(boolean allowed, LocalDateTime at, String result, String resultReason) {}
    public record MyPhoto(long mediaId, int width, int height, String status, String inspection, String hiddenReason, ObjectionView objection, boolean marketingUse) {}
    public record Photo(long mediaId, int width, int height) {}
    public record MyReview(long reviewId, int rowVersion, String orderNo, String orderItemNo, String styleNo, String productName, String colorName, String sizeName,
                           String imageUrl, boolean sizeFeedbackRequired, List<String> detailRatingItems, int rating, String sizeFeedback,
                           Map<String, String> detailRatings, String body, List<MyPhoto> photos, String status, String hiddenReason, ObjectionView objection,
                           ReplyView sellerReply, boolean replyUnderReview, boolean editable, LocalDateTime editableUntil, LocalDateTime createdAt, LocalDateTime editedAt,
                           Limits limits, ReviewBodyInfoService.View bodyInfo, ReviewBodyInfoService.Options bodyInfoOptions) {}
    public record MyPage(List<MyReview> items, String nextCursor, Integer totalCount) {}

    /** 임시조치로 가린 자리는 reviewId와 notice만 있고 나머지는 모두 비어 있다 */
    public record ListedReview(long reviewId, String notice, String writerName, Boolean writerWithdrawn, Integer rating, String sizeFeedback, String colorName,
                               String sizeName, String gradeName, Map<String, String> detailRatings, String body, Boolean edited, List<Photo> photos, Integer helpfulCount, ReplyView sellerReply,
                               String compensationText, Boolean previousGeneration, LocalDateTime createdAt, ReviewBodyInfoService.View bodyInfo) {}
    public record ListPage(List<ListedReview> items, String nextCursor, Integer totalCount) {}
    public record SummaryView(int reviewCount, BigDecimal averageRating, int sizeSmall, int sizeTrueToSize, int sizeLarge, LocalDateTime updatedAt) {}
    public record ReactionView(long reviewId, boolean mine, boolean reportedByMe, boolean replyReportedByMe, boolean helpfulByMe, boolean reportCancelable, boolean replyReportCancelable, List<Long> cancelablePhotoIds) {}

    private final ReviewMapper mapper;
    private final ReviewPolicy policy;
    private final DetailRatings details;
    private final ReviewBodyInfoService bodies;
    private final Clock clock;

    public ReviewQueryService(ReviewMapper mapper, ReviewPolicy policy, DetailRatings details, ReviewBodyInfoService bodies, Clock clock) {
        this.bodies = bodies;
        this.mapper = mapper;
        this.policy = policy;
        this.details = details;
        this.clock = clock;
    }

    public WritablePage writable(long memberId, String orderNo, String orderItemNo, String cursor) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Purchase> rows = mapper.findWritable(memberId, policy.deliveredAfter(now), orderNo, orderItemNo, idCursor(cursor), MINE_SIZE + 1);
        List<Purchase> page = cut(rows, MINE_SIZE);
        boolean consented = bodies.consented(memberId);
        return new WritablePage(page.stream().map(p -> new Writable(p.orderNo, p.orderItemNo, p.styleNo, p.styleNm, p.colorDisplayNm, p.sizeNm, p.productImageUrl,
                p.deliveredAt, policy.writableUntil(p.deliveredAt), !"FREE_SIZE".equals(p.sizeSystemCd), details.items(p.largeCategoryCd), bodies.options(p.sizeSystemCd, consented))).toList(),
                rows.size() > MINE_SIZE ? encode(String.valueOf(page.getLast().orderItemId)) : null,
                cursor == null && orderNo == null && orderItemNo == null ? mapper.countWritable(memberId, policy.deliveredAfter(now)) : null,
                orderNo == null ? null : mapper.findWritten(memberId, orderNo).stream().map(w -> new Written(w.orderItemNo, w.reviewId)).toList(), limits());
    }

    public MyPage mine(long memberId, String cursor) {
        List<Mine> rows = mapper.findMine(memberId, null, idCursor(cursor), MINE_SIZE + 1);
        List<Mine> page = cut(rows, MINE_SIZE);
        return new MyPage(views(memberId, page), rows.size() > MINE_SIZE ? encode(String.valueOf(page.getLast().reviewId)) : null, cursor == null ? mapper.countMine(memberId) : null);
    }

    public MyReview mineOne(long memberId, long reviewId) {
        return views(memberId, mapper.findMine(memberId, reviewId, null, 1)).stream().findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다."));
    }

    public ListPage list(SalesChannel channel, String styleNo, Sort sort, Long colorId, String sizeCd, boolean photoOnly, String cursor, int size) {
        if (size < 1 || size > LIST_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "size는 1에서 " + LIST_MAX + "까지입니다.");
        VisibleStyle s = visible(channel, styleNo);
        ReviewCursor after = cursor == null || cursor.isBlank() ? null : ReviewCursor.read(cursor, sort);
        List<Long> skus = sizeCd == null || sizeCd.isBlank() ? null : mapper.findSkuIds(s.reviewGroupStyleId, sizeCd);
        if (skus != null && skus.isEmpty()) return new ListPage(List.of(), null, after == null ? 0 : null);
        ListQuery q = new ListQuery(s.reviewGroupStyleId, s.styleId, sort.name(), colorId, skus, photoOnly, after == null ? null : after.createdAt(),
                after == null ? null : after.id(), after == null ? null : after.seen(), size + 1);
        List<Listed> rows = mapper.findList(q), page = cut(rows, size);
        String next = rows.size() > size ? ReviewCursor.next(after, sort, page) : null;
        Map<Long, List<Media>> photos = photos(page.stream().filter(l -> !l.tempMeasure && !l.writerWithdrawn).map(l -> l.reviewId).toList());
        return new ListPage(page.stream().map(l -> view(l, photos.getOrDefault(l.reviewId, List.of()))).toList(), next, after == null ? mapper.countList(q) : null);
    }

    public SummaryView summary(SalesChannel channel, String styleNo) {
        Summary s = mapper.findSummary(visible(channel, styleNo).styleId);
        return new SummaryView(s.reviewCnt, s.reviewAverageRatingVal, s.sizeFeedbackSmallCnt, s.sizeFeedbackTrueToSizeCnt, s.sizeFeedbackLargeCnt, s.reviewCacheUpdatedAt);
    }

    public List<ReactionView> reactions(long memberId, List<Long> reviewIds) {
        if (reviewIds.isEmpty()) return List.of();
        if (reviewIds.size() > LIST_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "한 번에 " + LIST_MAX + "개까지입니다.");
        return mapper.findReactions(memberId, reviewIds).stream().map(r -> new ReactionView(r.reviewId, r.mine, r.reportedByMe, r.replyReportedByMe, r.helpfulByMe, r.reportCancelable, r.replyReportCancelable,
                r.cancelablePhotoIdList == null ? List.of() : java.util.Arrays.stream(r.cancelablePhotoIdList.split(",")).map(Long::valueOf).toList())).toList();
    }

    // ----------------------------------------------------------------

    private VisibleStyle visible(SalesChannel channel, String styleNo) {
        VisibleStyle s = mapper.findVisibleStyle(styleNo, channel.name(), LocalDateTime.now(clock));
        if (s == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품이 없습니다.");
        return s;
    }

    private Map<Long, List<Media>> photos(List<Long> reviewIds) {
        return reviewIds.isEmpty() ? Map.of() : mapper.findMedia(reviewIds).stream().collect(Collectors.groupingBy(m -> m.reviewId));
    }

    private Limits limits() {
        return new Limits(policy.bodyMin(), ReviewWriteService.BODY_MAX, policy.photoMax(), policy.photoMaxBytes(), policy.requestMaxBytes(), List.of("image/jpeg", "image/png"));
    }

    private List<MyReview> views(long memberId, List<Mine> rows) {
        boolean consented = bodies.consented(memberId);
        Map<Long, List<Media>> photos = photos(rows.stream().map(m -> m.reviewId).toList());
        return rows.stream().map(m -> view(m, photos.getOrDefault(m.reviewId, List.of()), consented)).toList();
    }

    private boolean objectionOpen(String reason, LocalDateTime hiddenAt, LocalDateTime objectionAt) {
        return objectionAt == null && !ReviewObjectionService.NO_OBJECTION.contains(reason) && LocalDateTime.now(clock).isBefore(hiddenAt.plusDays(policy.objectionDays()));
    }

    private MyPhoto view(Media p) {
        ObjectionView o = "HIDDEN".equals(p.mediaDisplayStatusCd)
                ? new ObjectionView(objectionOpen(p.hiddenReasonCd, p.hiddenAt, p.objectionAt), p.objectionAt, p.objectionResultCd, p.objectionResultCn) : null;
        return new MyPhoto(p.reviewMediaId, p.widthPixelVal, p.heightPixelVal, p.mediaDisplayStatusCd, p.scanStatusCd, p.hiddenReasonCd, o, "Y".equals(p.marketingUseConsentYn));
    }

    private MyReview view(Mine m, List<Media> photos, boolean consented) {
        boolean published = "PUBLISHED".equals(m.reviewStatusCd);
        LocalDateTime until = m.deliveredAt == null ? null : policy.writableUntil(m.deliveredAt);
        boolean editable = published && until != null && !LocalDateTime.now(clock).isAfter(until);
        ObjectionView objection = "HIDDEN".equals(m.reviewStatusCd)
                ? new ObjectionView(objectionOpen(m.hiddenReasonCd, m.hiddenAt, m.objectionAt), m.objectionAt, m.objectionResultCd, m.objectionResultCn) : null;
        return new MyReview(m.reviewId, m.rowVer, m.orderNo, m.orderItemNo, m.styleNo, m.styleNm, m.colorDisplayNm, m.sizeDisplayNm, m.productImageUrl,
                !"FREE_SIZE".equals(m.sizeSystemCd), details.items(m.largeCategoryCd), m.ratingVal, m.sizeFeedbackCd, details.read(m.detailRatingJson),
                m.reviewBodyCn, photos.stream().map(this::view).toList(), m.reviewStatusCd, m.hiddenReasonCd, objection, ReplyView.of(m.sellerReplyCn, m.sellerRepliedAt, m.sellerReplyUpdatedAt), m.replyUnderReview, editable, until, m.createdAt, m.lastEditedAt, limits(),
                ReviewBodyInfoService.view(m.heightCmVal, m.usualSizeCd, m.bodyDisclosedYn), bodies.options(m.sizeSystemCd, consented));
    }

    private ListedReview view(Listed l, List<Media> photos) {
        if (l.tempMeasure) return new ListedReview(l.reviewId, "TEMPORARY_MEASURE", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        // 별명이 없으면 비워 두고 화면이 "MONOWAVE member"로 보인다 (IM-1355 A). 탈퇴한 회원의 사진은 주지 않는다 (PM-139 A)
        return new ListedReview(l.reviewId, null, l.nicknameNm, l.writerWithdrawn, l.ratingVal, l.sizeFeedbackCd, l.colorDisplayNm, l.sizeDisplayNm, l.gradeNm,
                details.read(l.detailRatingJson), l.reviewBodyCn, l.lastEditedAt != null,
                photos.stream().filter(p -> "PUBLISHED".equals(p.mediaDisplayStatusCd) && "PASSED".equals(p.scanStatusCd)).map(p -> new Photo(p.reviewMediaId, p.widthPixelVal, p.heightPixelVal)).toList(), l.helpfulCnt, ReplyView.of(l.sellerReplyCn, l.sellerRepliedAt, l.sellerReplyUpdatedAt), l.compensationDisclosureDesc, l.previousGeneration, l.createdAt, ReviewBodyInfoService.view(l.heightCmVal, l.usualSizeCd, "Y"));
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

    static BusinessException badCursor() {
        return new BusinessException(ErrorCode.INVALID_CURSOR, "목록 커서가 올바르지 않습니다. 처음부터 다시 불러오세요.");
    }
}
