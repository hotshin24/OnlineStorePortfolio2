package com.shop.admin.query;

import java.time.LocalTime;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 감사 기록 조회(접속 기록 점검·작업 로그·데이터 변경 로그)의 기간 상한과 점검 기준 (구현 IM-525 A~IM-528 A).
 * 기간: 기본 1개월(점검 주기), 최대 3개월. 정보주체나 대상 행(테이블·ID, 작업 로그 ID)을 지정하면 보관 기간 3년까지 (IM-525 A).
 * 점검 기준은 시스템 정책값 확정값과 같다: 업무 시간 08:00~20:00 (SY-70 A), 다량 다운로드 1,000명 (SY-71 A),
 * 연속 로그인 실패 3회 (SY-72 A), 점검 주기 1개월 (SY-77 A). 공통코드 정책값을 읽게 될 때까지 이 설정값을 쓴다.
 */
@ConfigurationProperties("shop.admin.audit")
public record AuditProperties(@DefaultValue("1") int defaultMonths, @DefaultValue("3") int maxMonths, @DefaultValue("3") int targetMaxYears,
                              @DefaultValue("50") int pageDefaultSize, @DefaultValue("100") int pageMaxSize,
                              @DefaultValue("08:00") LocalTime workStartTime, @DefaultValue("20:00") LocalTime workEndTime,
                              @DefaultValue("1000") int bulkDownloadCnt, @DefaultValue("3") int loginFailureCnt,
                              @DefaultValue("1") int reviewCycleMonths, @DefaultValue("100") int summaryListLimit) {
    public AuditProperties {
        if (defaultMonths < 1 || defaultMonths > maxMonths || maxMonths > targetMaxYears * 12 || pageDefaultSize < 1 || pageDefaultSize > pageMaxSize
                || !workStartTime.isBefore(workEndTime) || bulkDownloadCnt < 1 || loginFailureCnt < 2 || reviewCycleMonths < 1 || summaryListLimit < 1)
            throw new IllegalStateException("shop.admin.audit 값 범위가 틀림");
    }
}
