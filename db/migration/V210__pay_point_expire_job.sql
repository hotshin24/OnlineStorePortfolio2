-- V210__pay_point_expire_job.sql: 유효기한이 지난 적립금을 소멸시키는 앱 배치의 작업 행 (손으로 씀, 28번. 번호는 2번이 정함)
-- 서버 코드(PointExpireBatchService)와 함께 들어간다. 결제 매일 검증보다 먼저 돈다.

SET NAMES utf8mb4;

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT,
    SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(69, 'PAY_POINT_EXPIRE', '적립금 소멸', '유효기한이 지난 적립 건의 남은 금액을 소멸시킨다. 회원 한 명이 트랜잭션 하나 (12-1 A)', 'PAY', 'APPLICATION', 'Y', 60, 10, '매일 00:20', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V210');
