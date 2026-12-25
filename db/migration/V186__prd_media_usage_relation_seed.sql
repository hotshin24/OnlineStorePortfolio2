-- V186__prd_media_usage_relation_seed.sql: 정책값 1개, 배치 작업 1개
-- tools/pdfgen/prd/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PC-405 A (사용자 승인 2026-12-25 11:57, 30일), IM-1420 A와 조건 7 (13:03). 권한은 상품 등록·심사(PRD_STYLE)의 것을 쓴다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103280, 1715, 'DISPLAY_POLICY', 'USAGE_EXPIRY_NOTICE_DAYS', '사용 허용 종료 사전 알림 일수', 'Usage Expiry Notice Days', '사진 사용 권리가 끝나기 이 일수 전에 담당 관리자에게 알림. 매거진·룩북과 외부 게시 건이 함께 쓴다. 이미 알린 것은 값을 바꿔도 다시 알리지 않는다 (PM-72 A, PC-405 A).', 30, 'Y', '30', 'DAY', 'INTEGER', '1', '180', 'SYSTEM', 'FLYWAY:V186');

-- 매일 08:30: 권리가 끝난 매거진·룩북은 종료, 끝난 게시 건은 내림 요청으로 바꾸고, 끝나기 전 것은 담당에게 알린다
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(120, 'PRM_DISPLAY_USAGE_EXPIRE', '사진 사용 권리 종료·사전 알림 (매거진·룩북, 외부 게시 건)', '사진 사용 권리 종료·사전 알림 (매거진·룩북, 외부 게시 건) (전시 PM-72 A, 상품 PC-405 A, 알림 NT-44 A, BT-46 A)', 'PRM', 'APPLICATION', 'Y', 30, 10, '매일 08:30', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V186');
