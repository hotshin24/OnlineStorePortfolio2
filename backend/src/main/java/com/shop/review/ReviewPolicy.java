package com.shop.review;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.code.PolicyKey;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 상품평 정책값 (공통코드 REVIEW_POLICY, PM-414 A, PM-415 A). 숫자는 여기에 적지 않는다.
 * 값이 없거나 형식·범위가 틀리면 그 값을 쓰는 기능만 503 REVIEW_NOT_OPEN으로 닫힌다. PolicyKey에 넣으면 값이 없을 때 앱 전체가 뜨지 않아 따로 읽는다.
 * 키 이름이 굳고 시드가 next에 오르면 PolicyKey로 옮긴다.
 */
@Component
public class ReviewPolicy {

    static final String GROUP = "REVIEW_POLICY";

    private final CodeCache cache;

    public ReviewPolicy(CodeCache cache) {
        this.cache = cache;
    }

    /** 쓰고 고칠 수 있는 마지막 시각 (PM-414 A). 지난 뒤에도 지우기, 신고, 이의는 된다 */
    public LocalDateTime writableUntil(LocalDateTime deliveredAt) {
        return deliveredAt.plusDays(number("REVIEW_WRITE_PERIOD", "DAY"));
    }

    /** 이 시각 뒤에 배송 완료된 것만 아직 쓸 수 있다 (목록 조회의 범위) */
    public LocalDateTime deliveredAfter(LocalDateTime now) {
        return now.minusDays(number("REVIEW_WRITE_PERIOD", "DAY"));
    }

    public int bodyMin() {
        return number("REVIEW_MIN_BODY_LENGTH", null);
    }

    /** 자동 숨김 기준: 처리 전 신고를 한 서로 다른 회원 수 (PM-422 A의 조건) */
    public int reportHideMembers() {
        return number("REVIEW_REPORT_HIDE_CNT", null);
    }

    /** 작성자 삭제 뒤 글을 비우기까지의 날 (PM-123 A) */
    public int deletedRetentionDays() {
        return number("REVIEW_DELETED_CONTENT_RETENTION", "DAY");
    }

    /** 최근 이 기간에 고의적인 허위로 확정된 신고가 falseReportLimit번 이상인 회원의 신고는 자동 숨김에 세지 않는다 (PM-428 A) */
    public LocalDateTime falseReportsSince(LocalDateTime now) {
        return now.minusMonths(number("REVIEW_FALSE_REPORT_PERIOD", "MONTH"));
    }

    /** 가입한 지 이 일수가 안 된 회원의 답글 신고는 임시 숨김에 세지 않는다 (답글-숨김 조건부 B) */
    public int replyReportMinJoinDays() {
        return number("REVIEW_REPLY_REPORT_MIN_JOIN_DAYS", "DAY");
    }

    public int falseReportLimit() {
        return number("REVIEW_FALSE_REPORT_LIMIT", null);
    }

    /** 권리침해로 가렸거나 처리 전 신고·이의가 있는 사진을 작성자가 뺐을 때, 처리가 끝나지 않아도 지우는 날까지 (PM-434 A) */
    public int preservedPhotoDays() {
        return number("REVIEW_REMOVED_MEDIA_HOLD_PERIOD", "DAY");
    }

    /** 숨긴 날부터 이의를 낼 수 있는 기간 (PM-436 A) */
    public int objectionDays() {
        return number("REVIEW_OBJECTION_PERIOD", "DAY");
    }

    /** 신고나 관리자가 숨긴 사진 파일을 두는 기간. 이의 기간보다 짧으면 심사할 사진이 없으므로 둘 가운데 긴 것을 쓴다 */
    public int hiddenPhotoDays() {
        return Math.max(number("REVIEW_HIDDEN_MEDIA_RETENTION", "DAY"), objectionDays());
    }

    /** 이의를 기각한 뒤 사진 파일을 두는 기간 */
    public int rejectedPhotoDays() {
        return number("REVIEW_REJECTED_MEDIA_RETENTION", "DAY");
    }

    /** 관리자가 상품평을 지운 뒤 사진 파일을 두는 기간 */
    public int adminDeletedPhotoDays() {
        return number("REVIEW_ADMIN_DELETED_MEDIA_RETENTION", "DAY");
    }

    /** 권리침해로 가리는 기간. 법의 상한 30일을 넘길 수 없다 (정보통신망법 44조의2 4항) */
    public int tempMeasureDays() {
        return Math.min(30, number("REVIEW_TEMP_MEASURE_PERIOD", "DAY"));
    }

    /** 임시조치 기한의 며칠 전에 처음 알리는가 (확정표 8-5) */
    public int tempMeasureFirstAlertDays() {
        return number("REVIEW_TEMP_MEASURE_FIRST_ALERT_DAYS", "DAY");
    }

    /** 며칠 전부터 매일 알리는가 */
    public int tempMeasureAlertDays() {
        return number("REVIEW_TEMP_MEASURE_ALERT_DAYS", "DAY");
    }

    /** 며칠 전에 최고 관리자에게 넘기는가 */
    public int tempMeasureEscalationDays() {
        return number("REVIEW_TEMP_MEASURE_ESCALATION_DAYS", "DAY");
    }

    /** 리뷰 하나의 사진 수 (PM-415 A) */
    public int photoMax() {
        return number("REVIEW_MEDIA_MAX_CNT", null);
    }

    /** 사진 한 장의 바이트 한도 (PM-415 A) */
    public int photoMaxBytes() {
        return number("REVIEW_MEDIA_MAX_SIZE", "MEGABYTE") * 1024 * 1024;
    }

    /** 사진이 든 요청 전체의 한도: 사진 장수 × 한 장의 한도 + 글 1MB */
    public long requestMaxBytes() {
        return (long) photoMaxBytes() * photoMax() + 1024 * 1024;
    }

    /** 도움돼요 조작 방지를 쓰는가 (PM-435 A). 값이 없거나 Y가 아니면 거르지 않는다 */
    public boolean helpfulGuard() {
        CodeRows.Value v = cache.find(GROUP, "REVIEW_HELPFUL_GUARD_YN");
        return v != null && "Y".equals(v.attr1Val);
    }

    /** unit: 날·달·크기처럼 바뀌면 뜻이 달라지는 것만 확인한다. 개수는 null */
    public int number(String code, String unit) {
        CodeRows.Value v = cache.find(GROUP, code);
        if (v == null || v.attr1Val == null || unit != null && !unit.equals(v.attr2Val) || !"INTEGER".equals(v.attr3Val)
                || PolicyKey.check(v.attr3Val, v.attr1Val, v.attr4Val, v.attr5Val) != null)
            throw new BusinessException(ErrorCode.REVIEW_NOT_OPEN, "상품평 기준값 " + code + "이 정해지지 않았습니다.");
        return Integer.parseInt(v.attr1Val);
    }
}
