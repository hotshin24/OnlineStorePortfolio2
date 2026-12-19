package com.shop.batch;

import java.time.LocalDate;

/**
 * 실행 계기와 그 값 (배치 BT-7 A·BT-13 A·BT-15 A·BT-57 A, 구현 IM-429 A~IM-434 A).
 * 정기 실행은 {@link #SCHEDULED}. 수동 실행·재실행은 관리자 API가 {@link BatchRunner#withLaunch}로 넘긴다.
 *
 * @param triggerCd  SCHEDULED · MANUAL · RERUN (EXECUTION_TRIGGER_CD)
 * @param adminId    실행 관리자 (수동·운영자 재실행, 정기는 null)
 * @param baseDt     기준 일자. null이면 하루 한 번 작업은 오늘 (IM-432 A)
 * @param rerunOf    재실행이 메우는 원래 실행 (RERUN일 때만)
 * @param attemptSn  시도 차수 (재실행은 원래 + 1)
 */
public record BatchLaunch(String triggerCd, Long adminId, LocalDate baseDt, Long rerunOf, int attemptSn) {

    public static final BatchLaunch SCHEDULED = new BatchLaunch("SCHEDULED", null, null, null, 1);

    public static BatchLaunch manual(long adminId, LocalDate baseDt) {
        return new BatchLaunch("MANUAL", adminId, baseDt, null, 1);
    }

    /** 자동 재시도: 관리자 없는 재실행 (배치 BT-15 A, 구현 IM-897 A) */
    public static BatchLaunch autoRetry(LocalDate baseDt, long rerunOf, int originalAttemptSn) {
        return new BatchLaunch("RERUN", null, baseDt, rerunOf, originalAttemptSn + 1);
    }

    public static BatchLaunch rerun(long adminId, LocalDate baseDt, long rerunOf, int originalAttemptSn) {
        return new BatchLaunch("RERUN", adminId, baseDt, rerunOf, originalAttemptSn + 1);
    }
}
