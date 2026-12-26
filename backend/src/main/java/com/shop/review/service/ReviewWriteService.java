package com.shop.review.service;

import com.shop.common.persistence.DbErrors;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.sanction.SanctionGuard;
import com.shop.member.sanction.SanctionRules;
import com.shop.review.ReviewPolicy;
import com.shop.display.service.BannedWordChecker;
import com.shop.review.domain.DetailRatings;
import com.shop.review.domain.PersonalInfoPatterns;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.*;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 고객의 상품평 쓰기·고치기·지우기 (PM-101 A~PM-104 A, PM-112 A, PM-113 A, PM-115 A, PM-116 A, PM-123 A, PM-127 A).
 * 자격은 주문과 주문 상품 상세를 공유로 잠근 뒤 본다. 반품·배송 처리가 같은 행을 배타로 잡으므로 "반품이 끝난 순간 쓰는" 일이 없다.
 * 회원 번호, 상품, 대가 유형은 요청에서 받지 않고 주문에서 읽는다.
 * 승인된 금칙어가 든 글은 저장하지 않고 걸린 말을 알려 준다 (PM-419 A).
 */
@Service
public class ReviewWriteService {

    static final int BODY_MAX = 1000;
    private static final Set<String> SIZE_FEEDBACK = Set.of("SMALL", "TRUE_TO_SIZE", "LARGE");
    private static final Set<String> RECEIVED = Set.of("DELIVERED", "PURCHASE_CONFIRMED");

    /** newPhotoConsents: 이번에 보낸 사진 순서대로의 마케팅 활용 동의. 모자라면 동의하지 않은 것 (PM-147 A) */
    public record Input(int rating, String sizeFeedback, Map<String, String> detailRatings, String body, List<Boolean> newPhotoConsents, ReviewBodyInfoService.Given bodyInfo, String channel, String ip) {
        public Input(int rating, String sizeFeedback, Map<String, String> detailRatings, String body, List<Boolean> newPhotoConsents) {
            this(rating, sizeFeedback, detailRatings, body, newPhotoConsents, null, null, null);
        }
    }

    private final ReviewMapper mapper;
    private final ReviewStateService states;
    private final ReviewRewardService rewards;
    private final SanctionGuard sanctions;
    private final ReviewPolicy policy;
    private final DetailRatings details;
    private final ReviewBodyInfoService bodies;
    private final BannedWordChecker bannedWords;
    private final Clock clock;

    public ReviewWriteService(ReviewMapper mapper, ReviewStateService states, ReviewRewardService rewards, SanctionGuard sanctions, ReviewPolicy policy, DetailRatings details, ReviewBodyInfoService bodies, BannedWordChecker bannedWords, Clock clock) {
        this.bannedWords = bannedWords;
        this.bodies = bodies;
        this.mapper = mapper;
        this.states = states;
        this.rewards = rewards;
        this.sanctions = sanctions;
        this.policy = policy;
        this.details = details;
        this.clock = clock;
    }

    /** 사진을 풀기 전에 한 번 본다: 어차피 거절할 요청에 메모리를 쓰지 않으려는 것이다. 잠그지 않으므로 저장할 때 다시 본다 */
    @Transactional(readOnly = true)
    public void precheckWrite(long memberId, String orderNo, String orderItemNo, Input in) {
        checkBody(in);
        Purchase p = mapper.findPurchase(memberId, orderNo, orderItemNo);
        if (p == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다.");
        requireNotWritten(p.orderItemId);
        requireWritable(p, now());
        sanctions.require(memberId, SanctionRules.Type.REVIEW);   // 지우기와 이의제기는 막지 않는다
        checkSizeFeedback(p, in.sizeFeedback());
        details.toJson(p.largeCategoryCd, in.detailRatings());
        bodies.check(p.sizeSystemCd, in.bodyInfo(), bodies.consented(memberId));
    }

    @Transactional(readOnly = true)
    public void precheckEdit(long memberId, long reviewId, int rowVersion, Input in) {
        checkBody(in);
        requireEditable(own(memberId, mapper.find(reviewId)), rowVersion);
        sanctions.require(memberId, SanctionRules.Type.REVIEW);
    }

    @Transactional
    public long write(long memberId, String orderNo, String orderItemNo, Input in, List<Media> photos) {
        String body = checkBody(in);
        LocalDateTime now = now();
        Long orderId = mapper.lockOrderShared(memberId, orderNo);
        Purchase p = orderId == null ? null : mapper.lockPurchase(orderId, orderItemNo, null);
        if (p == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다.");
        requireNotWritten(p.orderItemId);   // 이미 썼으면 다른 까닭보다 이것을 먼저 알려 준다
        requireWritable(p, now);
        checkSizeFeedback(p, in.sizeFeedback());
        bodies.agree(memberId, in.bodyInfo(), in.channel(), in.ip());
        Writer w = lockWriter(memberId);

        Review r = new Review();
        r.orderItemId = p.orderItemId;
        r.memberId = memberId;
        r.ratingVal = in.rating();
        r.sizeFeedbackCd = in.sizeFeedback();
        r.detailRatingJson = details.toJson(p.largeCategoryCd, in.detailRatings());
        r.reviewBodyCn = body;
        r.photoReviewYn = photos.isEmpty() ? "N" : "Y";
        r.reviewStatusCd = ReviewRows.PUBLISHED;
        r.statusChangedAt = now;
        r.aggregateChangedAt = now;
        product(r, p);
        if (p.employeePurchase) {   // 임직원 할인으로 산 상품 (PM-145 A)
            r.compensationTypeCd = "EMPLOYEE";
            r.compensationDisclosureDesc = "임직원 구매 후기";
        }
        try {
            mapper.insert(r);
        } catch (DuplicateKeyException e) {
            if (!"UK_PRM_REVIEW_ORDER_ITEM_ID".equals(DbErrors.constraintName(e))) throw e;
            requireNotWritten(p.orderItemId);   // 같은 때 두 번 누른 것. 앞의 것이 커밋돼 이제 보인다
            throw e;
        }
        mapper.insertSnapshot(snapshot(r.reviewId, p, w));
        bodies.save(r.reviewId, memberId, p.sizeSystemCd, in.bodyInfo(), now);
        addPhotos(r.reviewId, photos, 1, in.newPhotoConsents(), now);
        if (PersonalInfoPatterns.found(body)) states.hideNew(r, ReviewStateService.cause("AUTO_CHECK", "PERSONAL_INFO_EXPOSED", 0), now);
        else states.recordPublished(r);
        rewards.written(r, p, now);
        return r.reviewId;
    }

    /** 게시 중인 것만, 쓸 수 있는 기간 안에서 덮어쓴다. 상품·등급 사본은 고친 때의 값으로 다시 정한다 (선행 17-6 A, PM-127 A) */
    @Transactional
    public void edit(long memberId, long reviewId, int rowVersion, Input in, List<Long> keepMediaIds, List<Media> photos) {
        String body = checkBody(in);
        LocalDateTime now = now();
        Review seen = own(memberId, mapper.find(reviewId));   // 잠그지 않고 읽어 주문을 찾는다. 주문 번호는 바뀌지 않는다
        long orderId = mapper.lockOrderOfItemShared(seen.orderItemId);
        Purchase p = mapper.lockPurchase(orderId, null, seen.orderItemId);
        bodies.agree(memberId, in.bodyInfo(), in.channel(), in.ip());
        Writer w = lockWriter(memberId);
        Review r = own(memberId, mapper.lock(reviewId));
        requireEditable(r, rowVersion);
        requireWritable(p, now);
        checkSizeFeedback(p, in.sizeFeedback());

        r.ratingVal = in.rating();
        r.sizeFeedbackCd = in.sizeFeedback();
        r.detailRatingJson = details.toJson(p.largeCategoryCd, in.detailRatings());
        r.reviewBodyCn = body;
        r.lastEditedAt = now;
        r.aggregateChangedAt = now;
        product(r, p);
        RowVersions.requireUpdated(mapper.updateContent(r), "PRM_REVIEW", reviewId);
        r.rowVer++;
        RowVersions.requireUpdated(mapper.updateSnapshot(snapshot(reviewId, p, w)), "PRM_REVIEW_WRITER_SNAPSHOT", reviewId);
        bodies.save(reviewId, memberId, p.sizeSystemCd, in.bodyInfo(), now);
        editPhotos(r, keepMediaIds, photos, in.newPhotoConsents(), now);
        rewards.edited(r, p, now);
        if (PersonalInfoPatterns.found(body)) states.hide(r, ReviewStateService.cause("AUTO_CHECK", "PERSONAL_INFO_EXPOSED", 0), now);
    }

    /** 이미 지웠으면 아무것도 하지 않는다. 숨겨진 것도 지울 수 있다 */
    @Transactional
    public void delete(long memberId, long reviewId) {
        rewards.lockMember(memberId);
        Review r = own(memberId, mapper.lock(reviewId));
        if (ReviewRows.DELETED_BY_WRITER.equals(r.reviewStatusCd)) return;
        LocalDateTime now = now();
        states.deleteByWriter(r, now);
        rewards.settle(r, mapper.findPurchaseById(r.orderItemId), now);
    }

    /** 사진의 마케팅 활용 동의 (PM-147 A). 기간이 지났거나 숨겨졌어도 끌 수 있다 */
    @Transactional
    public void marketingConsent(long memberId, long reviewId, long mediaId, boolean consent) {
        rewards.lockMember(memberId);
        Review r = own(memberId, mapper.lock(reviewId));
        Media m = ReviewRows.DELETED_BY_WRITER.equals(r.reviewStatusCd) ? null : mapper.findOneMedia(reviewId, mediaId);
        if (m == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "사진이 없습니다.");
        if ("Y".equals(m.marketingUseConsentYn) == consent) return;
        m.marketingUseConsentYn = consent ? "Y" : "N";
        if (consent) {
            m.marketingUseConsentedAt = now();
            m.marketingUseRevokedAt = null;
        } else m.marketingUseRevokedAt = now();
        RowVersions.requireUpdated(mapper.updateMarketing(m), "PRM_REVIEW_MEDIA", mediaId);
        if (!consent) states.withdrawUsage(mediaId, m.marketingUseRevokedAt);
    }

    // ----------------------------------------------------------------

    private void addPhotos(long reviewId, List<Media> photos, int firstSn, List<Boolean> consents, LocalDateTime now) {
        for (int i = 0; i < photos.size(); i++) {
            Media m = photos.get(i);
            m.reviewId = reviewId;
            m.sortSn = firstSn + i;
            m.scannedAt = now;
            if (consents != null && i < consents.size() && Boolean.TRUE.equals(consents.get(i))) {
                m.marketingUseConsentYn = "Y";
                m.marketingUseConsentedAt = now;
            }
            mapper.insertMedia(m);
        }
    }

    /** 남길 사진 번호에 없는 것은 뺀 것이다. 새 사진은 늘 뒤에 붙는다 */
    private void editPhotos(Review r, List<Long> keep, List<Media> photos, List<Boolean> consents, LocalDateTime now) {
        List<Media> old = mapper.findMedia(List.of(r.reviewId));
        Set<Long> keepIds = keep == null ? Set.of() : new HashSet<>(keep);
        if (!old.stream().map(m -> m.reviewMediaId).collect(Collectors.toSet()).containsAll(keepIds))
            throw new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, "이 상품평의 사진이 아닙니다.", Map.of("field", "keepMediaIds"));
        if (keepIds.size() + photos.size() > policy.photoMax())
            throw new BusinessException(ErrorCode.REVIEW_PHOTO_INVALID, "사진은 " + policy.photoMax() + "장까지입니다.", Map.of("reason", "TOO_MANY"));
        old.stream().filter(m -> !keepIds.contains(m.reviewMediaId)).forEach(m -> states.removePhoto(m, now));
        addPhotos(r.reviewId, photos, mapper.nextSortSn(r.reviewId), consents, now);
        mapper.refreshPhotoYn(r);
        r.photoReviewYn = mapper.find(r.reviewId).photoReviewYn;   // 이어서 숨기면 상태 UPDATE가 이 값을 함께 쓴다
    }

    private static void requireEditable(Review r, int rowVersion) {
        if (r.rowVer != rowVersion) throw new RowVersionConflictException("PRM_REVIEW", r.reviewId);
        if (!ReviewRows.PUBLISHED.equals(r.reviewStatusCd))
            throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "숨겨졌거나 지운 상품평은 고칠 수 없습니다.");
    }

    private String checkBody(Input in) {
        if (in.rating() < 1 || in.rating() > 5) throw invalid("rating", "별점은 1점에서 5점까지입니다.");
        String body = in.body() == null ? "" : in.body().strip();
        int len = body.codePointCount(0, body.length()), min = policy.bodyMin();
        if (len < min || len > BODY_MAX) throw invalid("body", "글은 " + min + "자에서 " + BODY_MAX + "자까지입니다. 지금 " + len + "자입니다.");
        if (in.sizeFeedback() != null && !SIZE_FEEDBACK.contains(in.sizeFeedback())) throw invalid("sizeFeedback", "사이즈 체감 값이 올바르지 않습니다.");
        bannedWords.requireClean(BannedWordChecker.Use.REVIEW, body);
        return body;
    }

    /** 사이즈가 있는 상품은 꼭 고르고, 한 사이즈뿐인 상품은 받지 않는다 (PM-113 A) */
    private static void checkSizeFeedback(Purchase p, String v) {
        boolean sized = !"FREE_SIZE".equals(p.sizeSystemCd);
        if (sized && v == null) throw invalid("sizeFeedback", "사이즈가 어땠는지 골라 주세요.");
        if (!sized && v != null) throw invalid("sizeFeedback", "사이즈가 없는 상품입니다.");
    }

    private void requireNotWritten(long orderItemId) {
        Long id = mapper.findIdByOrderItem(orderItemId);
        if (id != null) throw new BusinessException(ErrorCode.REVIEW_ALREADY_WRITTEN, "이미 상품평을 쓴 상품입니다.", Map.of("reviewId", id));
    }

    private void requireWritable(Purchase p, LocalDateTime now) {
        if (p.remainingQty < 1) throw notWritable("NO_REMAINING_QTY", "취소하거나 반품한 상품에는 쓸 수 없습니다.");
        if (p.deliveredAt == null || !RECEIVED.contains(p.orderItemStatusCd) || ReviewStateService.factualHold(p) != null) throw notWritable("NOT_DELIVERED", "배송이 끝난 상품에만 쓸 수 있습니다.");
        if (now.isAfter(policy.writableUntil(p.deliveredAt))) throw new BusinessException(ErrorCode.REVIEW_PERIOD_ENDED, "상품평을 쓰거나 고칠 수 있는 기간이 지났습니다.");
    }

    /** 탈퇴 확정과 순서를 맞추려고 리뷰보다 회원을 먼저 잡고, 잡은 뒤의 상태로 판단한다 */
    private Writer lockWriter(long memberId) {
        rewards.lockMember(memberId);
        Writer w = mapper.findWriter(memberId);
        if (w == null || !"ACTIVE".equals(w.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "상품평을 쓸 수 없는 회원 상태입니다.");
        sanctions.require(memberId, SanctionRules.Type.REVIEW);
        return w;
    }

    static Review own(long memberId, Review r) {
        if (r == null || r.memberId == null || r.memberId != memberId) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다.");
        return r;
    }

    private static void product(Review r, Purchase p) {
        r.styleId = p.styleId;
        r.styleColorId = p.styleColorId;
        r.skuId = p.skuId;
        r.reviewGroupStyleId = p.reviewGroupStyleId;
    }

    private static Snapshot snapshot(long reviewId, Purchase p, Writer w) {
        Snapshot s = new Snapshot();
        s.reviewId = reviewId;
        s.colorDisplayNm = p.colorDisplayNm;
        s.sizeDisplayNm = p.sizeNm;
        s.gradeId = w.gradeId;
        s.gradeNm = w.gradeNm;
        return s;
    }

    private static BusinessException invalid(String field, String message) {
        return new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, message, Map.of("field", field));
    }

    private static BusinessException notWritable(String reason, String message) {
        return new BusinessException(ErrorCode.REVIEW_NOT_WRITABLE, message, Map.of("reason", reason));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
