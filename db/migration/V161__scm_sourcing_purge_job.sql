-- V161__scm_sourcing_purge_job.sql: 협력사 지급 계좌를 파기하는 매일 작업의 행
-- tools/pdfgen/sou/seed_p4.py가 만든다. 손으로 고치지 않는다.
-- 이 작업의 서버 코드(28번)와 함께 합친다. 코드 없이 행만 있거나 행 없이 코드만 있으면 배치 시험이 실패한다.
-- 근거: WC-428 C(계좌를 끝내고 나갈 지급이 없어진 뒤 12개월, 반려는 30일), WC-255 A, BT-52 A. 작업 번호 101은 2번이 줌.

SET NAMES utf8mb4;

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(101, 'SCM_SOURCING_RETENTION_PURGE', '생산·소싱 보관 정리 (협력사 담당자 연락처와 지급 계좌 파기, 보관 기한 지난 서면·원장)', '생산·소싱 보관 정리 (협력사 담당자 연락처와 지급 계좌 파기, 보관 기한 지난 서면·원장) (생산·소싱 WC-255 A, WC-257 A, WC-428 C, 회원 C-290 A, BT-52 A)', 'SCM', 'APPLICATION', 'Y', 30, 10, '매일 04:15', 1440, 'Y', 0, 'Y', 'SYSTEM', 'FLYWAY:V161');
