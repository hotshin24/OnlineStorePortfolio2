package com.shop.batch;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

/** 배치 정책값 (구현 IM-253 A·IM-568 A). 값은 공통코드 BATCH_POLICY에서 읽고, 실행 서버 이름 등 설정값은 {@link BatchProperties} */
@Component
public class BatchPolicy {

    private final PolicyValues p;
    private final BatchProperties props;

    public BatchPolicy(PolicyValues p, BatchProperties props) {
        this.p = p;
        this.props = props;
    }

    public String instanceName() { return props.instanceName(); }

    public String applicationVersion() { return props.applicationVersion(); }

    public int pageSize() { return props.pageSize(); }

    /** 검증 하나가 새 규칙을 시작할 수 있는 시간 (STB-56) */
    public java.time.Duration checkRunLimit() { return props.check().runLimit(); }

    /** 나눠 읽는 규칙 하나가 쓸 수 있는 시간 (STB-52) */
    public java.time.Duration checkRuleLimit() { return props.check().ruleLimit(); }

    /** 실패 건 목록 최대 수 (FAILED_ITEM_MAX_COUNT, BT-6 A) */
    /** 파기 결과 확인 주기 (개월, 배치 BT-31 A) */
    public int piiPurgeReviewCycleMonths() { return p.number(PolicyKey.BATCH_PII_PURGE_REVIEW_CYCLE); }

    public int failedItemMax() { return p.number(PolicyKey.BATCH_FAILED_ITEM_MAX_COUNT); }

    /** 감시 기준 (CONSECUTIVE_FAILURE_ALERT_COUNT, MISSED_RUN_MARGIN, ALERT_REPEAT_INTERVAL) */
    public Monitor monitor() {
        return new Monitor(p.number(PolicyKey.BATCH_CONSECUTIVE_FAILURE_ALERT_COUNT), p.duration(PolicyKey.BATCH_MISSED_RUN_MARGIN),
                p.duration(PolicyKey.BATCH_ALERT_REPEAT_INTERVAL));
    }

    /**
     * @param consecutiveFailureCount 연속 실패 알림 기준 횟수. 개인정보 파기 작업은 1 (BT-27 A)
     * @param missedRunMargin         빠진 실행 감시 여유. 개인정보 파기 작업은 0
     * @param alertRepeatInterval     같은 사유 재알림 간격
     */
    public record Monitor(int consecutiveFailureCount, java.time.Duration missedRunMargin, java.time.Duration alertRepeatInterval) {
    }
}
