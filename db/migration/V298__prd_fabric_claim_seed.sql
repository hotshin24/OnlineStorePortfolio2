-- V298__prd_fabric_claim_seed.sql: 정책값 1개, 상태 이력 대상 1개, 배치 작업 1개
-- tools/pdfgen/prd/seed_p3f.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PC-401 A와 조건 (사용자 승인 2026-12-25 11:33). 권한은 있는 것을 쓴다: 원단은 상품 마스터(PRD_MASTER), 상품의 소재와 기능성 표시는 상품 등록·심사(PRD_STYLE)

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106078, 1120, 'PRODUCT_POLICY', 'TEST_REPORT_EXPIRY_NOTICE_DAYS', '성적서 기한 사전 알림 일수', 'Test Report Expiry Notice Days', '기능성 표시의 시험성적서가 끝나기 이 일수 전에 담당 관리자에게 알림. 이미 알린 성적서는 값을 바꿔도 다시 알리지 않는다 (PC-401 A) [제안].', 30, 'Y', '30', 'DAY', 'INTEGER', '1', '180', 'SYSTEM', 'FLYWAY:V298'),
(106077, 1581, 'STATUS_HIST_TARGET', 'PRD_STYLE_FUNCTIONAL_CLAIM', '기능성 표시', 'Functional Claim', '상태 FUNCTIONAL_CLAIM_STATUS_CD (PC-401 A). 원래 행과 같이 둔다', 510, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V298');

-- 매일 00:15: 어제까지였던 성적서의 표시를 내리고 상품의 표시 이력을 닫는다. 곧 끝날 것은 담당에게 알린다
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(122, 'PRD_FUNCTIONAL_CLAIM_EXPIRE', '기한이 지난 성적서의 기능성 표시 내림, 끝나기 전 알림', '기한이 지난 성적서의 기능성 표시 내림, 끝나기 전 알림 (상품 PC-401 A)', 'PRD', 'APPLICATION', 'Y', 30, 10, '매일 00:15', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V298');
