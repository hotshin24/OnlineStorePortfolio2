package com.shop.inquiry;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.List;

/** 고객센터의 정책값과 문의 유형 (CL-211 A). 공통코드에서 읽고, 값이 없으면 그 기능만 열지 않는다 */
@Component
public class InquiryPolicy {

    private static final String GROUP = "INQUIRY_POLICY", TYPES = "INQUIRY_TYPE";

    /** 고객이 고르는 유형(중분류) 하나 */
    public record Type(String code, String name, String englishName, String groupCd, int targetBusinessDays, String teamRoleCd, boolean open) {}

    private final CodeCache cache;

    public InquiryPolicy(CodeCache cache) {
        this.cache = cache;
    }

    public int reopenDays() { return number("INQUIRY_REOPEN_PERIOD"); }
    public int noResponseDays() { return number("INQUIRY_NO_RESPONSE_CLOSE_PERIOD"); }
    public int alertHours() { return number("INQUIRY_DEADLINE_ALERT_HOURS"); }
    /** PDF를 받는가. 격리 변환의 보안 검증이 끝나기 전에는 N이고 화면에서 바꾸지 못한다 (CL-225 조건부 B) */
    public boolean pdfEnabled() {
        CodeRows.Value v = cache.find("INQUIRY_POLICY", "INQUIRY_PDF_ENABLED_YN");
        return v != null && "Y".equals(v.attr1Val);
    }
    public int pdfPageMax() { return number("INQUIRY_PDF_MAX_PAGE_CNT"); }
    public int photoMax() { return number("INQUIRY_ATTACHMENT_MAX_CNT"); }
    public int photoMaxBytes() { return number("INQUIRY_ATTACHMENT_MAX_SIZE") * 1024 * 1024; }
    /** 사진을 모두 담은 요청 하나의 크기 (글과 머리글 몫 256KB) */
    public long requestMaxBytes() { return (long) photoMax() * photoMaxBytes() + 256 * 1024; }
    /** 끝난 뒤 만족도를 남길 수 있는 날 (CL-224 A). 끝날 때 기한을 적어 두므로 바꿔도 이미 물은 문의는 그대로다 */
    public int satisfactionDays() { return number("SATISFACTION_PERIOD"); }
    /** 응답이 이보다 적은 달은 "표본이 적음"으로 알린다 (IM-1419 B). */
    public int satisfactionSmallSample() { return number("SATISFACTION_MIN_SAMPLE"); }
    public int questionDailyLimit() { return number("PRODUCT_QNA_DAILY_LIMIT"); }

    // 비회원 문의와 개인정보 요구 (CL-221 A, CL-222 A)
    public int guestCodeMinutes() { return number("GUEST_VERIFICATION_VALID_PERIOD"); }
    public int guestAttemptLimit() { return number("GUEST_VERIFICATION_ATTEMPT_LIMIT"); }
    public int guestLockMinutes() { return number("GUEST_LOOKUP_LOCK_PERIOD"); }
    public int guestAccessMinutes() { return number("GUEST_ACCESS_VALID_PERIOD"); }
    public int guestDailyLimit() { return number("GUEST_INQUIRY_DAILY_LIMIT"); }
    /** 법정 상한이 10일이라 더 늘릴 수 없다 */
    public int privacyLegalDays() { return number("PRIVACY_REQUEST_LEGAL_DAYS"); }

    /** 종료 뒤 보관 개월 수. 법정 기간이라 화면에서 바꾸지 않는다 (전자상거래법 시행령 6조, CL-80 A) */
    public int retentionMonths() {
        CodeRows.Value v = cache.find("PII_RETENTION_REASON", "INQUIRY_RECORD");
        if (v == null || v.attr1Val == null) throw closed("INQUIRY_RECORD");
        return Integer.parseInt(v.attr1Val);
    }

    /** 없거나 대분류면 null */
    public Type type(String code) {
        CodeRows.Value v = code == null ? null : cache.find(TYPES, code);
        return v == null || v.attr1Val == null ? null : type(v);
    }

    public List<Type> types() {
        return cache.values(TYPES).values().stream().filter(v -> v.attr1Val != null).map(this::type).toList();
    }

    public List<CodeRows.Value> groups() {
        return cache.values(TYPES).values().stream().filter(v -> v.attr1Val == null).toList();
    }

    /** 고객 화면에 보이는 대분류인가 */
    public boolean openGroup(String code) {
        return groups().stream().anyMatch(g -> g.codeCd.equals(code) && open(g));
    }

    public static boolean open(CodeRows.Value v) {
        return "Y".equals(v.useYn) && "Y".equals(v.attr4Val);
    }

    private Type type(CodeRows.Value v) {
        return new Type(v.codeCd, v.codeNm, v.codeEnglishNm, v.attr1Val, Integer.parseInt(v.attr2Val), v.attr3Val, open(v) && openGroup(v.attr1Val));
    }

    private int number(String key) {
        CodeRows.Value v = cache.find(GROUP, key);
        if (v == null || v.attr1Val == null) throw closed(key);
        return Integer.parseInt(v.attr1Val);
    }

    private static BusinessException closed(String key) {
        return new BusinessException(ErrorCode.INQUIRY_NOT_OPEN, "고객센터 기준값이 없습니다: " + key);
    }
}
