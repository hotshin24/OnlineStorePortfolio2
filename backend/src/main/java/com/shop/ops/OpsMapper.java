package com.shop.ops;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관제 화면의 조회 (구현 IM-1053). 읽기만 한다. 질문·답 본문, 회원·관리자 번호, 도구 인자와 근거, 위반한 행의 키는 고르지 않는다 */
@Mapper
public interface OpsMapper {

    // ---- AI ----
    List<Map<String, Object>> findActiveRuns(@Param("now") LocalDateTime now, @Param("max") int max);

    List<Map<String, Object>> findEndedRuns(@Param("from") LocalDateTime from, @Param("max") int max);

    List<Map<String, Object>> countRunsByStatus(@Param("since") LocalDateTime since);

    List<Map<String, Object>> countNotJoined(@Param("since") LocalDateTime since);

    List<Map<String, Object>> sumSpent(@Param("since") LocalDateTime since);

    Map<String, Object> sumCalls(@Param("since") LocalDateTime since);

    /** 이 실행과 같은 대화의 실행을 물은 차례로 */
    List<Map<String, Object>> findTurns(@Param("runNo") String runNo, @Param("max") int max);

    /** 실행 하나와 그 자식 */
    List<Map<String, Object>> findRunTree(@Param("runNo") String runNo);

    List<Map<String, Object>> findModelCalls(@Param("runIds") List<Long> runIds);

    List<Map<String, Object>> findToolCalls(@Param("runIds") List<Long> runIds);

    // ---- 무결성 ----
    /** 작업마다 마지막으로 끝난 실행 (건너뜀 제외) */
    List<CheckJob> findCheckJobs(@Param("jobCds") List<String> jobCds);

    List<Map<String, Object>> countStockExceptions();

    /** 유형·대상마다 마지막 대사 */
    List<Map<String, Object>> findLastRecons(@Param("from") LocalDate from);

    // ---- 저장 용량 ----
    /** 지금 DB의 모든 표. 크기와 예상 행 수는 InnoDB가 통계를 마지막으로 계산한 때의 값이고, 표가 크게 바뀌기 전에는 며칠 앞의 것일 수 있다. 표를 세지 않는다 */
    List<Map<String, Object>> findTableSizes();

    /** 작업마다 주기와 마지막으로 끝난 실행 (건너뜀 제외) */
    List<Map<String, Object>> findRetentionJobs(@Param("jobCds") List<String> jobCds);

    /** 코드만으로 찾지 않는다: 같은 코드가 다른 그룹에 있을 수 있다 */
    List<Map<String, Object>> findPolicies(@Param("codes") List<PolicyRef> codes);

    /** 하루 기록(SYS_STORAGE_DAILY_RECORD)의 도메인·디스크 크기. 표별 크기는 읽지 않는다. 같은 날을 다시 돌렸으면 뒤의 줄이 새것이다 */
    List<Map<String, Object>> findStorageRecords(@Param("jobCd") String jobCd, @Param("from") LocalDate from);

    /** 작업 번호. 없으면 null */
    Long findBatchJobId(@Param("jobCd") String jobCd);

    /** 효력 있는 최고 관리자 역할을 가진 사용 중 관리자 (저장 공간 알림을 받는 사람) */
    List<Long> findSuperAdmins(@Param("now") LocalDateTime now);

    record PolicyRef(String group, String code) {}

    class CheckJob {
        public String jobCd, jobNm, useYn, scheduleDesc, batchRunStatusCd, checksJson, successChecksJson;
        public int expectedIntervalMinuteCnt;
        public Long batchRunId;
        public LocalDateTime startedAt, endedAt, successStartedAt, successEndedAt;
        public boolean running;
    }
}
