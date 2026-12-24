package com.shop.review.service;

import com.shop.common.persistence.DbErrors;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberLockSupport;
import com.shop.review.ReviewPolicy;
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
import java.util.Map;
import java.util.Set;

/**
 * 고객의 상품평 쓰기·고치기·지우기 (PM-101 A~PM-104 A, PM-112 A, PM-113 A, PM-115 A, PM-116 A, PM-123 A, PM-127 A).
 * 자격은 주문과 주문 상품 상세를 공유로 잠근 뒤 본다. 반품·배송 처리가 같은 행을 배타로 잡으므로 "반품이 끝난 순간 쓰는" 일이 없다.
 * 회원 번호, 상품, 대가 유형은 요청에서 받지 않고 주문에서 읽는다.
 * 금칙어 검사(PM-116 A의 앞부분)는 사전 표가 3차 전시라 아직 없다. 여는 때는 PM-419의 답을 따른다.
 */
@Service
public class ReviewWriteService {

    static final int BODY_MAX = 1000;
    private static final Set<String> SIZE_FEEDBACK = Set.of("SMALL", "TRUE_TO_SIZE", "LARGE");
    private static final Set<String> RECEIVED = Set.of("DELIVERED", "PURCHASE_CONFIRMED");

    public record Input(int rating, String sizeFeedback, String body) {}

    private final ReviewMapper mapper;
    private final ReviewStateService states;
    private final MemberLockSupport memberLocks;
    private final ReviewPolicy policy;
    private final Clock clock;

    public ReviewWriteService(ReviewMapper mapper, ReviewStateService states, MemberLockSupport memberLocks, ReviewPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.states = states;
        this.memberLocks = memberLocks;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional
    public long write(long memberId, String orderNo, String orderItemNo, Input in) {
        String body = checkBody(in);
        LocalDateTime now = now();
        Long orderId = mapper.lockOrderShared(memberId, orderNo);
        Purchase p = orderId == null ? null : mapper.lockPurchase(orderId, orderItemNo, null);
        if (p == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다.");
        requireNotWritten(p.orderItemId);   // 이미 썼으면 다른 까닭보다 이것을 먼저 알려 준다
        requireWritable(p, now);
        checkSizeFeedback(p, in.sizeFeedback());
        Writer w = lockWriter(memberId);

        Review r = new Review();
        r.orderItemId = p.orderItemId;
        r.memberId = memberId;
        r.ratingVal = in.rating();
        r.sizeFeedbackCd = in.sizeFeedback();
        r.reviewBodyCn = body;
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
        if (PersonalInfoPatterns.found(body)) states.hide(r, null, "AUTO_CHECK", "PERSONAL_INFO_EXPOSED", 0, now);
        else states.recordPublished(r);
        return r.reviewId;
    }

    /** 게시 중인 것만, 쓸 수 있는 기간 안에서 덮어쓴다. 상품·등급 사본은 고친 때의 값으로 다시 정한다 (선행 17-6 A, PM-127 A) */
    @Transactional
    public void edit(long memberId, long reviewId, int rowVersion, Input in) {
        String body = checkBody(in);
        LocalDateTime now = now();
        Review seen = own(memberId, mapper.find(reviewId));   // 잠그지 않고 읽어 주문을 찾는다. 주문 번호는 바뀌지 않는다
        long orderId = mapper.lockOrderOfItemShared(seen.orderItemId);
        Purchase p = mapper.lockPurchase(orderId, null, seen.orderItemId);
        Writer w = lockWriter(memberId);
        Review r = own(memberId, mapper.lock(reviewId));
        if (r.rowVer != rowVersion) throw new RowVersionConflictException("PRM_REVIEW", reviewId);
        if (!ReviewRows.PUBLISHED.equals(r.reviewStatusCd))
            throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "숨겨졌거나 지운 상품평은 고칠 수 없습니다.");
        requireWritable(p, now);
        checkSizeFeedback(p, in.sizeFeedback());

        r.ratingVal = in.rating();
        r.sizeFeedbackCd = in.sizeFeedback();
        r.reviewBodyCn = body;
        r.lastEditedAt = now;
        r.aggregateChangedAt = now;
        product(r, p);
        RowVersions.requireUpdated(mapper.updateContent(r), "PRM_REVIEW", reviewId);
        r.rowVer++;
        RowVersions.requireUpdated(mapper.updateSnapshot(snapshot(reviewId, p, w)), "PRM_REVIEW_WRITER_SNAPSHOT", reviewId);
        if (PersonalInfoPatterns.found(body)) states.hide(r, ReviewRows.PUBLISHED, "AUTO_CHECK", "PERSONAL_INFO_EXPOSED", 0, now);
    }

    /** 이미 지웠으면 아무것도 하지 않는다. 숨겨진 것도 지울 수 있다 */
    @Transactional
    public void delete(long memberId, long reviewId) {
        memberLocks.lockShared(memberId);
        Review r = own(memberId, mapper.lock(reviewId));
        if (ReviewRows.DELETED_BY_WRITER.equals(r.reviewStatusCd)) return;
        states.deleteByWriter(r, now());
    }

    // ----------------------------------------------------------------

    private String checkBody(Input in) {
        if (in.rating() < 1 || in.rating() > 5) throw invalid("rating", "별점은 1점에서 5점까지입니다.");
        String body = in.body() == null ? "" : in.body().strip();
        int len = body.codePointCount(0, body.length()), min = policy.bodyMin();
        if (len < min || len > BODY_MAX) throw invalid("body", "글은 " + min + "자에서 " + BODY_MAX + "자까지입니다. 지금 " + len + "자입니다.");
        if (in.sizeFeedback() != null && !SIZE_FEEDBACK.contains(in.sizeFeedback())) throw invalid("sizeFeedback", "사이즈 체감 값이 올바르지 않습니다.");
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
        if (p.deliveredAt == null || !RECEIVED.contains(p.orderItemStatusCd)) throw notWritable("NOT_DELIVERED", "배송이 끝난 상품에만 쓸 수 있습니다.");
        if (now.isAfter(policy.writableUntil(p.deliveredAt))) throw new BusinessException(ErrorCode.REVIEW_PERIOD_ENDED, "상품평을 쓰거나 고칠 수 있는 기간이 지났습니다.");
    }

    /** 탈퇴 확정과 순서를 맞추려고 리뷰보다 회원을 먼저 잡고, 잡은 뒤의 상태로 판단한다 */
    private Writer lockWriter(long memberId) {
        memberLocks.lockShared(memberId);
        Writer w = mapper.findWriter(memberId);
        if (w == null || !"ACTIVE".equals(w.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "상품평을 쓸 수 없는 회원 상태입니다.");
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
