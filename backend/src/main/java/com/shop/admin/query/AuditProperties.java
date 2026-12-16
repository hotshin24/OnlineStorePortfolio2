package com.shop.admin.query;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 감사 기록 조회(접속 기록 점검·작업 로그·데이터 변경 로그)의 기간 상한과 목록 크기 (구현 IM-525 A, IM-526 A).
 * 기간: 기본 1개월(점검 주기), 최대 3개월. 정보주체나 대상 행(테이블·ID, 작업 로그 ID)을 지정하면 보관 기간 3년까지 (IM-525 A).
 * 점검 기준(업무 시간, 다량 다운로드, 연속 로그인 실패, 점검 주기)은 {@link AuditPolicy}가 공통코드 SYSTEM_POLICY에서 읽는다 (구현 IM-568 A).
 */
@ConfigurationProperties("shop.admin.audit")
public record AuditProperties(@DefaultValue("1") int defaultMonths, @DefaultValue("3") int maxMonths, @DefaultValue("3") int targetMaxYears,
                              @DefaultValue("50") int pageDefaultSize, @DefaultValue("100") int pageMaxSize,
                              @DefaultValue("100") int summaryListLimit) {
    public AuditProperties {
        if (defaultMonths < 1 || defaultMonths > maxMonths || maxMonths > targetMaxYears * 12 || pageDefaultSize < 1 || pageDefaultSize > pageMaxSize
                || summaryListLimit < 1)
            throw new IllegalStateException("shop.admin.audit 값 범위가 틀림");
    }
}
