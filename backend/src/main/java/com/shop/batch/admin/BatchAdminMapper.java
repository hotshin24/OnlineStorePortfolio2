package com.shop.batch.admin;

import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** 배치 운영 API 조회와 DB 이벤트 작업 호출 (구현 IM-433 A·IM-436 A) */
@Mapper
public interface BatchAdminMapper {

    List<JobView> findJobs();

    JobView findJob(@Param("jobCd") String jobCd);

    /** 작업마다 가장 최근 실행 */
    List<RunView> findLastRuns();

    List<RunView> findRecentRuns(@Param("jobId") long jobId, @Param("limit") int limit);

    /**
     * @param resultJobs 결과 요약을 함께 읽을 작업. null이면 어느 작업도 읽지 않는다
     * @param onlyJobs   이 작업들의 실행만. null이면 전부
     * @param statuses   이 상태들의 실행만. null이면 전부
     */
    List<RunView> findRuns(@Param("jobCd") String jobCd, @Param("status") String status, @Param("from") LocalDateTime from,
                           @Param("to") LocalDateTime to, @Param("offset") int offset, @Param("limit") int limit,
                           @Param("resultJobs") Collection<String> resultJobs, @Param("onlyJobs") Collection<String> onlyJobs,
                           @Param("statuses") Collection<String> statuses);

    long countRuns(@Param("jobCd") String jobCd, @Param("status") String status, @Param("from") LocalDateTime from,
                   @Param("to") LocalDateTime to, @Param("onlyJobs") Collection<String> onlyJobs, @Param("statuses") Collection<String> statuses);

    RunView findRun(@Param("runId") long runId);

    /** 이 실행을 원래 실행으로 가리키는 재실행 (건너뜀 포함) */
    List<RunView> findReruns(@Param("runId") long runId);

    /** 운영 칸 고치기 (BT-12 A, 구현 IM-654 A·IM-657 A): 화면에서 본 값이 그대로일 때만 1행 */
    int stopJob(StatusChange c);

    int resumeJob(StatusChange c);

    int updateSettings(SettingsChange c);

    /** 사용 중인 관리자인지 (담당 관리자 지정) */
    boolean isActiveAdmin(@Param("adminId") long adminId);

    /** 운영 칸 담당 관리자 고를 값 (구현 IM-719 A) */
    java.util.List<java.util.Map<String, Object>> findActiveAdmins();

    class StatusChange extends com.shop.common.persistence.Audited {
        public long batchJobId;
        public LocalDateTime changedAt;
        public String stopReasonCn;
        /** 화면에서 본 마지막 중지·재개 시각 */
        public LocalDateTime seenChangedAt;
    }

    class SettingsChange extends com.shop.common.persistence.Audited {
        public long batchJobId;
        public int executionLimitMinuteCnt, noProgressLimitMinuteCnt;
        public Long responsibleAdminUserId;
        public int seenExecutionLimitMinuteCnt, seenNoProgressLimitMinuteCnt;
        public Long seenResponsibleAdminUserId;
    }

    boolean existsRunning(@Param("jobId") long jobId);

    /** DB 이벤트 작업 프로시저 호출. proc은 서비스의 고정 목록에서만 온다 (IM-433 A) */
    void callJob(@Param("proc") String proc, @Param("trigger") String trigger, @Param("adminId") Long adminId,
                 @Param("baseDt") LocalDate baseDt, @Param("rerunOf") Long rerunOf);
}
