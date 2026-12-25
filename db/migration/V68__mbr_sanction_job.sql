-- V68__mbr_sanction_job.sql: 끝난 회원 제재를 정리하는 앱 배치의 작업 행 (손으로 씀, 구현 IM-1490, 15번)
-- 서버 코드(SanctionBatchService)와 함께 들어간다. 전체 정지가 끝난 회원은 이 작업이 돌아야 다시 로그인할 수 있어 1분마다 돈다.

SET NAMES utf8mb4;

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT,
    SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(63, 'MBR_SANCTION_EXPIRY', '끝난 회원 제재 정리', '기간이 지난 제재를 끝내고 회원 상태를 전체 정지에 맞춘다 (회원 C-314 A, C-130 A)', 'MBR', 'APPLICATION', 'Y', 10, 5, '1분마다', 1, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V68');
