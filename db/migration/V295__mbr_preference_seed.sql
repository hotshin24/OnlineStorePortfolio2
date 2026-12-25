-- V295__mbr_preference_seed.sql: 취향 점수 기준값 5개, 변경 기록 대상 1개, 배치 작업 1개
-- tools/pdfgen/cols/seed_pref.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 회원 C-404 B와 조건 13 (사용자 승인 2026-12-25 11:57), IM-1572 A (12:13), C-407 A. 기준값의 숫자는 제안이다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106052, 1055, 'MEMBER_POLICY', 'PREFERENCE_PERIOD', '취향 계산 기간', 'Preference Period', '구매 확정이 이 기간 안인 주문만 센다. 바꾸면 규칙 버전을 올리고 다음 밤에 모두 다시 계산한다 (C-404 B) [제안]', 140, 'Y', '365', 'DAY', 'INTEGER', '30', '730', 'SYSTEM', 'FLYWAY:V295'),
(106053, 1055, 'MEMBER_POLICY', 'PREFERENCE_HALF_LIFE', '취향 반감 기간', 'Preference Half Life', '이만큼 지난 주문은 절반으로 센다 (C-404 B) [제안]', 150, 'Y', '180', 'DAY', 'INTEGER', '30', '730', 'SYSTEM', 'FLYWAY:V295'),
(106054, 1055, 'MEMBER_POLICY', 'PREFERENCE_HALF_SCORE_ORDER_COUNT', '50점이 되는 주문 수', 'Preference Half Score Order Count', '방금 산 주문이 이만큼이면 50점. 주문이 늘수록 100에 가까워진다 (C-404 B) [제안]', 160, 'Y', '2', 'COUNT', 'INTEGER', '1', '20', 'SYSTEM', 'FLYWAY:V295'),
(106055, 1055, 'MEMBER_POLICY', 'PREFERENCE_SELECTED_SCORE', '직접 고른 관심의 점수', 'Preference Selected Score', '있던 행은 다음에 저장할 때 바뀐다 (38-2, C-404 B)', 170, 'Y', '80', NULL, 'INTEGER', '0', '100', 'SYSTEM', 'FLYWAY:V295'),
(106056, 1055, 'MEMBER_POLICY', 'PREFERENCE_RULE_VER', '취향 점수 규칙 버전', 'Preference Rule Version', '위의 기간·반감·주문 수를 저장하면 서버가 1 올린다. 화면에 보인다 (C-404 B)', 180, 'N', '1', NULL, 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V295');

-- "처음부터 다시"를 누른 이력을 데이터 변경 로그에 남긴다 (C-407 A 조건). 켬과 거둠은 동의 기록에 남는다
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106080, 1601, 'DATA_CHANGE_TARGET', 'DCT_0190', '회원 개인 설정 · 취향 점수 초기화 일시', 'Preference Reset At', '회원이 처음부터 다시를 누를 때마다 (C-407 A)', 1900, 'N', 'MBR_MEMBER_SETTING', 'PREFERENCE_RESET_AT', 'VALUE', '3차', NULL, 'SYSTEM', 'FLYWAY:V295');

-- 개인화를 켠 회원만 밤마다 다시 계산한다
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(121, 'MBR_PREFERENCE_CALCULATE', '회원 취향 점수 다시 계산 (개인화를 켠 회원, 구매 이력에서 처음부터)', '회원 취향 점수 다시 계산 (개인화를 켠 회원, 구매 이력에서 처음부터) (회원 C-404 B, IM-1572 A)', 'MBR', 'APPLICATION', 'Y', 60, 10, '매일 03:20', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V295');
