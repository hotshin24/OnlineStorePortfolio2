package com.shop.batch;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface BatchMapper {

    BatchJobRow findJob(@Param("jobCd") String jobCd);

    int insertRun(BatchRunRow row);

    /** 작업 행 잠금 (BT-3 A): 잠금이 없거나 만료됐을 때만 1행. 만료 비교는 앱 시계 기준 */
    int acquireLock(@Param("jobId") long jobId, @Param("runId") long runId, @Param("owner") String owner,
                    @Param("expiresAt") LocalDateTime expiresAt, @Param("now") LocalDateTime now,
                    @Param("updatedAt") LocalDateTime updatedAt, @Param("updatedBy") String updatedBy);

    /** 이 실행이 잡은 잠금만 푼다 */
    int releaseLock(@Param("jobId") long jobId, @Param("runId") long runId,
                    @Param("updatedAt") LocalDateTime updatedAt, @Param("updatedBy") String updatedBy);

    int updateProgress(BatchRunRow row);

    int finishRun(BatchRunRow row);
}
