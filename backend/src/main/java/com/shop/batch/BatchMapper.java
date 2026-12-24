package com.shop.batch;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface BatchMapper {

    BatchJobRow findJob(@Param("jobCd") String jobCd);

    int insertRun(BatchRunRow row);

    /** 같은 기준 일자의 하루 한 번 실행(실행 중·성공·일부 실패, 재실행 제외)이 있는지 (BT-14 A, 구현 IM-432 A) */
    boolean existsOnceRun(@Param("jobId") long jobId, @Param("baseDt") java.time.LocalDate baseDt);

    /** 이 실행을 원래 실행으로 가리키는 재실행이 이미 있는지 (구현 IM-434 A) */
    boolean existsRerunOf(@Param("runId") long runId);

    /** 멈춘 작업의 건너뜀 행이 from 이후에 이미 있는지 (구현 IM-656 A) */
    boolean existsDisabledSkip(@Param("jobId") long jobId, @Param("summary") String summary, @Param("from") LocalDateTime from);

    /** 멈춘 작업 중 before 전에 멈춘 것 (구현 IM-655 A) */
    java.util.List<StoppedJob> findStoppedJobs(@Param("before") LocalDateTime before);

    /** 작업 행 잠금 (실행 행 INSERT 전) */
    Long lockJobRow(@Param("jobId") long jobId);

    /** 작업 행 잠금 (BT-3 A): 잠금이 없거나 만료됐을 때만 1행. 만료 비교는 앱 시계 기준 */
    int acquireLock(@Param("jobId") long jobId, @Param("runId") long runId, @Param("owner") String owner,
                    @Param("expiresAt") LocalDateTime expiresAt, @Param("now") LocalDateTime now,
                    @Param("updatedAt") LocalDateTime updatedAt, @Param("updatedBy") String updatedBy);

    /** 이 실행이 잡은 잠금만 푼다 */
    int releaseLock(@Param("jobId") long jobId, @Param("runId") long runId,
                    @Param("updatedAt") LocalDateTime updatedAt, @Param("updatedBy") String updatedBy);

    /** 도는 동안 자기 잠금의 만료를 늘린다 (BT-3 A, BT-8 A). 0행이면 다른 실행이 넘겨받았거나 감시가 풀었다 */
    int extendLock(@Param("jobId") long jobId, @Param("runId") long runId, @Param("expiresAt") LocalDateTime expiresAt,
                   @Param("updatedAt") LocalDateTime updatedAt, @Param("updatedBy") String updatedBy);

    int updateProgress(BatchRunRow row);

    int finishRun(BatchRunRow row);

    /** 잠금이 만료된 작업의 현재 실행이 실행 중이면 중단으로 (BT-17 A) */
    int abortExpiredCurrentRun(@Param("jobId") long jobId, @Param("now") LocalDateTime now,
                               @Param("summary") String summary, @Param("updatedBy") String updatedBy);

    // ---- 감시 (BT-16 A·BT-17 A, 구현 IM-252~IM-256) ----

    /** 사용 중인 작업 전부와 감시에 쓰는 칸 */
    java.util.List<MonitorJob> findMonitorJobs();

    /** 실행 중인 행 */
    java.util.List<MonitorRun> findRunningRuns();

    /** 작업의 끝난 실행(건너뜀 제외) 최근 n개 상태, 최신 순 */
    java.util.List<String> findRecentFinishedStatuses(@Param("jobId") long jobId, @Param("limit") int limit);

    /** 진행 없음 한도를 넘은 실행 중 행을 중단으로 (조건부) */
    int abortRun(@Param("runId") long runId, @Param("now") LocalDateTime now, @Param("summary") String summary,
                 @Param("updatedBy") String updatedBy);

    /** 중단한 실행이 쥐고 있던 잠금을 푼다 */
    int releaseLockOfRun(@Param("jobId") long jobId, @Param("runId") long runId,
                         @Param("updatedAt") LocalDateTime updatedAt, @Param("updatedBy") String updatedBy);

    /** 같은 사유를 재알림 간격 안에 알리지 않았을 때만 마지막 알림 칸을 쓴다 (조건부, 1이면 이번에 알림) */
    int claimAlert(@Param("jobId") long jobId, @Param("reason") String reason, @Param("now") LocalDateTime now,
                   @Param("repeatFrom") LocalDateTime repeatFrom, @Param("updatedBy") String updatedBy);

    /** 담당 관리자 (없으면 null) */
    Long findResponsibleAdmin(@Param("jobId") long jobId);

    /** 자동 재시도 대상 (BT-15 A). notBefore보다 먼저 끝난 실패는 다시 하지 않는다 */
    java.util.List<RetryTarget> findRetryTargets(@org.apache.ibatis.annotations.Param("now") java.time.LocalDateTime now,
                                                 @org.apache.ibatis.annotations.Param("notBefore") java.time.LocalDateTime notBefore);
}
