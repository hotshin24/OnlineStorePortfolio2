package com.shop.admin.query;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 개인정보 조회 사유 (정책 31-2, 구현 IM-315 A). 머리글 X-Access-Reason은 조회 사유 코드 9개 중 하나,
 * 기타(OTHER)이면 X-Access-Reason-Desc(UTF-8 퍼센트 인코딩, 500자까지)가 필수 (CK_SYS_PII_ACCESS_LOG_ACCESS_REASON_DESC).
 */
public record AccessReason(String code, String desc) {

    public static final String HEADER = "X-Access-Reason";
    public static final String DESC_HEADER = "X-Access-Reason-Desc";
    public static final String ATTR = AccessReason.class.getName();
    static final Set<String> CODES = Set.of("CUSTOMER_INQUIRY", "ORDER_DELIVERY", "CLAIM", "FRAUD_CHECK", "LEGAL_REQUEST", "MARKETING",
            "SYSTEM_OPERATION", "DATA_SUBJECT_REQUEST", "OTHER");

    public static AccessReason parse(HttpServletRequest req) {
        String code = req.getHeader(HEADER);
        if (code == null || !CODES.contains(code.strip()))
            throw new BusinessException(ErrorCode.ACCESS_REASON_REQUIRED, "조회 사유 머리글 " + HEADER + "에 " + CODES + " 중 하나를 넣어 주세요.");
        String raw = req.getHeader(DESC_HEADER), desc = null;
        if (raw != null && !raw.isBlank()) {
            try {
                desc = URLDecoder.decode(raw, StandardCharsets.UTF_8).strip();
            } catch (IllegalArgumentException e) {
                throw new BusinessException(ErrorCode.ACCESS_REASON_REQUIRED, DESC_HEADER + "는 UTF-8 퍼센트 인코딩이어야 합니다.");
            }
            if (desc.length() > 500) throw new BusinessException(ErrorCode.ACCESS_REASON_REQUIRED, "조회 사유 설명은 500자까지입니다.");
            if (desc.isEmpty()) desc = null;
        }
        if (code.strip().equals("OTHER") && desc == null)
            throw new BusinessException(ErrorCode.ACCESS_REASON_REQUIRED, "기타 사유는 " + DESC_HEADER + "에 설명을 넣어 주세요.");
        return new AccessReason(code.strip(), desc);
    }

    /** 인터셉터가 넣어 둔 값 (@PiiQuery API에서만) */
    public static AccessReason of(HttpServletRequest req) {
        return (AccessReason) req.getAttribute(ATTR);
    }
}
