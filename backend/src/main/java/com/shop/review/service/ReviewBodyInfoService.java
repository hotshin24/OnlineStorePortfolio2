package com.shop.review.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.shop.common.code.CodeCache;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.BodyConsentListener;
import com.shop.member.service.ConsentService;
import com.shop.member.service.MemberLockSupport;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 상품평에 적는 키와 평소 사이즈 (PM-417 B). 적지 않아도 상품평을 쓸 수 있고, 공개는 상품평마다 고르며 처음 값은 비공개다.
 * 체형 정보 동의가 있어야 저장하고, 동의를 거두면 모든 상품평에서 지운다. 몸무게는 받지 않는다. 집계와 AI에 쓰지 않는다.
 */
@Service
public class ReviewBodyInfoService implements BodyConsentListener {

    static final int HEIGHT_MIN = 100, HEIGHT_MAX = 230;
    private static final String FREE_SIZE = "FREE_SIZE";
    /** 관리 분류의 사이즈 체계 → 사본의 칸 */
    private static final Map<String, String> COLUMNS = Map.of("TOP_SIZE", "USUAL_TOP_SIZE_CD", "BOTTOM_SIZE", "USUAL_BOTTOM_SIZE_CD", "WAIST_SIZE", "USUAL_WAIST_SIZE_CD", "SHOE_SIZE", "USUAL_SHOE_SIZE_CD");

    /** consent: 화면의 동의 칸. 이미 동의한 회원이면 보지 않는다 */
    public record Given(Integer heightCm, String usualSize, @JsonProperty("public") Boolean shown, Boolean consent) {
        boolean empty() {
            return heightCm == null && (usualSize == null || usualSize.isBlank());
        }
    }
    public record View(Integer heightCm, String usualSize, @JsonProperty("public") boolean shown) {}
    /** usualSizes가 비면 사이즈가 없는 상품이라 키만 받는다 */
    public record Options(List<String> usualSizes, boolean consentNeeded) {}

    private final ReviewMapper mapper;
    private final ConsentService consents;
    private final MemberLockSupport memberLocks;
    private final CodeCache codes;
    private final Clock clock;

    public ReviewBodyInfoService(ReviewMapper mapper, @Lazy ConsentService consents, MemberLockSupport memberLocks, CodeCache codes, Clock clock) {
        this.mapper = mapper;
        this.consents = consents;
        this.memberLocks = memberLocks;
        this.codes = codes;
        this.clock = clock;
    }

    boolean consented(long memberId) {
        return consents.bodyConsentId(memberId) != null;
    }

    Options options(String sizeSystem, boolean consented) {
        List<String> sizes = FREE_SIZE.equals(sizeSystem) ? List.of() : codes.values(sizeSystem).keySet().stream().filter(c -> codes.selectable(sizeSystem, c)).toList();
        return new Options(sizes, !consented);
    }

    static View view(Integer heightCm, String usualSize, String shownYn) {
        return heightCm == null && usualSize == null ? null : new View(heightCm, usualSize, "Y".equals(shownYn));
    }

    void check(String sizeSystem, Given in, boolean consented) {
        if (in == null || in.empty()) return;
        if (in.heightCm != null && (in.heightCm < HEIGHT_MIN || in.heightCm > HEIGHT_MAX)) throw invalid("bodyInfo.heightCm", "키는 " + HEIGHT_MIN + "에서 " + HEIGHT_MAX + "cm까지 적을 수 있습니다.");
        if (size(in) != null && (!COLUMNS.containsKey(sizeSystem) || !codes.selectable(sizeSystem, size(in)))) throw invalid("bodyInfo.usualSize", "이 상품의 사이즈가 아닙니다.");
        if (!consented && !Boolean.TRUE.equals(in.consent)) throw invalid("bodyInfo.consent", "키와 사이즈를 저장하려면 체형 정보 수집에 동의해 주세요.");
    }

    /** 회원을 공유로 잠그기 전에 부른다: 동의를 새로 남길 때는 회원을 배타로 잠근다. 공유로 잡은 뒤 배타로 올리면 같은 회원의 두 요청이 서로 기다린다 */
    void agree(long memberId, Given in, String channel, String ip) {
        if (in != null && !in.empty() && !consented(memberId) && Boolean.TRUE.equals(in.consent)) consents.agreeBody(memberId, channel, ip);
    }

    /** 적은 것이 없으면 전에 적은 것을 지운다. 회원과 상품평을 잠근 뒤에 부른다 */
    void save(long reviewId, long memberId, String sizeSystem, Given in, LocalDateTime now) {
        if (in == null || in.empty()) {
            mapper.purgeBody(reviewId, null, "DELETED_BY_WRITER", now);
            return;
        }
        Long consentId = consents.bodyConsentId(memberId);   // 잠근 뒤 다시 읽는다: 그사이 거두었으면 저장하지 않는다
        check(sizeSystem, in, consentId != null);
        mapper.saveBody(reviewId, consentId, in.heightCm, COLUMNS.get(sizeSystem), size(in), Boolean.TRUE.equals(in.shown) ? "Y" : "N");
    }

    /** 상품평 하나에서만 지운다. 고칠 기간이 지났거나 숨긴 글에서도 된다 */
    @Transactional
    public void remove(long memberId, long reviewId) {
        memberLocks.lockShared(memberId);
        Review r = ReviewWriteService.own(memberId, mapper.lock(reviewId));
        mapper.purgeBody(r.reviewId, null, "DELETED_BY_WRITER", LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
    }

    @Override
    public void onBodyConsentRevoked(long memberId, LocalDateTime now) {
        mapper.purgeBody(null, memberId, "CONSENT_REVOKED", now);
    }

    private static String size(Given in) {
        return in.usualSize == null || in.usualSize.isBlank() ? null : in.usualSize;
    }

    private static BusinessException invalid(String field, String message) {
        return new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, message, Map.of("field", field));
    }
}
