-- V45__sys_ai_run_not_started.sql: AI 회의에서 시작하지 못한 도우미의 사유 2개 (AI-226 B, 2026-12-25 사용자 승인). 손으로 쓴 파일이고 앞의 V 파일은 바꾸지 않는다.
-- 권한이 없거나 쓸 수 있는 설정이 없어 모델을 부르지 않은 자식 실행을 성공·실패와 구별해 남긴다. 상태는 FAILED, 시작 일시는 NULL, 종료 일시는 만든 시각이다.
-- 값 목록만 늘리므로 이미 있는 행은 그대로 맞는다. 자식 실행에만 쓰는 것은 앱이 지킨다.
SET NAMES utf8mb4;

ALTER TABLE SYS_AI_RUN
  MODIFY COLUMN FAILURE_REASON_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '실패 사유 코드 | Failure Reason Code | 14개',
  DROP CHECK CK_SYS_AI_RUN_FAILURE_REASON_CD,
  ADD CONSTRAINT CK_SYS_AI_RUN_FAILURE_REASON_CD CHECK (FAILURE_REASON_CD IN ('MODEL_ERROR', 'MODEL_REFUSED', 'ANSWER_CUT', 'BAD_REPLY', 'TIMEOUT', 'CALL_LIMIT', 'TOKEN_LIMIT', 'COST_LIMIT', 'SPEND_LIMIT', 'SUBJECT_REVOKED', 'SERVER_STOPPED', 'INTERNAL', 'NOT_PERMITTED', 'NOT_AVAILABLE'));

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104967, 1950, 'AI_RUN_FAILURE_REASON', 'NOT_PERMITTED', '권한 없음', 'Not Permitted', '요청한 관리자에게 그 도우미의 권한이 없어 시작하지 않음. 모델을 부르지 않은 자식 실행만 (AI-226 B)', 130, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V45'),
(104968, 1950, 'AI_RUN_FAILURE_REASON', 'NOT_AVAILABLE', '쓸 수 없음', 'Not Available', '사용 중인 설정 버전이 없거나 총괄과 모델이 달라 시작하지 않음. 모델을 부르지 않은 자식 실행만 (AI-226 B)', 140, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V45');
