package com.shop.admin.query;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.LocalTime;

/**
 * 감사 기록 조회의 점검 기준 (SY-70 A~SY-72 A, SY-77 A, 구현 IM-527 A·IM-528 A·IM-568 A). 점검 기준은 공통코드 SYSTEM_POLICY에서 읽고,
 * 기간 상한·목록 크기는 {@link AuditProperties}.
 */
@Component
public class AuditPolicy {

    private final PolicyValues p;
    private final AuditProperties props;

    public AuditPolicy(PolicyValues p, AuditProperties props) {
        this.p = p;
        this.props = props;
    }

    public int defaultMonths() { return props.defaultMonths(); }

    public int maxMonths() { return props.maxMonths(); }

    public int targetMaxYears() { return props.targetMaxYears(); }

    public int pageDefaultSize() { return props.pageDefaultSize(); }

    public int pageMaxSize() { return props.pageMaxSize(); }

    public int summaryListLimit() { return props.summaryListLimit(); }

    /** PII_ACCESS_REVIEW_WORK_START_TIME (SY-70 A) */
    public LocalTime workStartTime() { return p.time(PolicyKey.SYS_REVIEW_WORK_START_TIME); }

    /** PII_ACCESS_REVIEW_WORK_END_TIME (SY-70 A) */
    public LocalTime workEndTime() { return p.time(PolicyKey.SYS_REVIEW_WORK_END_TIME); }

    /** PII_ACCESS_REVIEW_BULK_DOWNLOAD_CNT (SY-71 A) */
    public int bulkDownloadCnt() { return p.number(PolicyKey.SYS_REVIEW_BULK_DOWNLOAD_CNT); }

    /** PII_ACCESS_REVIEW_LOGIN_FAILURE_CNT (SY-72 A) */
    public int loginFailureCnt() { return p.number(PolicyKey.SYS_REVIEW_LOGIN_FAILURE_CNT); }

    /** PII_ACCESS_LOG_REVIEW_CYCLE 개월 (SY-77 A) */
    public int reviewCycleMonths() { return p.number(PolicyKey.SYS_REVIEW_CYCLE); }
}
