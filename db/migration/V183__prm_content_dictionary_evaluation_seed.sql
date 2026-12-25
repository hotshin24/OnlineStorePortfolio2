-- V183__prm_content_dictionary_evaluation_seed.sql: 정책값 3개, 상태 이력 대상 1개, 메뉴 2개와 권한 6개
-- tools/pdfgen/dsp/seed_p3c.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PM-404 B, PM-419 A, CL-224 A (사용자 승인 2026-12-25 11:57), 답글-숨김 조건부 B, IM-1419 B (12:20). 기간 도래와 보관 정리는 V104의 작업(PRM_DISPLAY_PUBLISH, PRM_DISPLAY_PURGE)이 함께 한다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103610, 1754, 'INQUIRY_POLICY', 'SATISFACTION_PERIOD', '만족도 작성 기간', 'Satisfaction Period', '상담이 끝난 뒤 남길 수 있는 기간. 끝날 때 기한을 적어 두므로 값을 바꿔도 이미 물어본 문의는 그대로 (CL-224 A).', 130, 'Y', '7', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V183'),
(103611, 1754, 'INQUIRY_POLICY', 'SATISFACTION_MIN_SAMPLE', '만족도 적은 표본 기준', 'Satisfaction Minimum Sample', '한 달의 응답이 이보다 적으면 평균 옆에 표본이 적다고 알린다. 저장한 값은 바뀌지 않는다 (IM-1419 B).', 140, 'Y', '10', 'COUNT', 'INTEGER', '1', '1000', 'SYSTEM', 'FLYWAY:V183'),
(103455, 1731, 'REVIEW_POLICY', 'REVIEW_REPLY_REPORT_MIN_JOIN_DAYS', '답글 신고를 세는 최소 가입 일수', 'Reply Report Minimum Join Days', '가입한 지 이 일수가 안 된 회원의 답글 신고는 자동 숨김에 세지 않는다. 신고는 받아 담당자에게 보인다. 이미 숨긴 것은 값을 바꿔도 그대로 (답글-숨김 조건부 B).', 270, 'Y', '7', 'DAY', 'INTEGER', '0', '90', 'SYSTEM', 'FLYWAY:V183'),
(103647, 1581, 'STATUS_HIST_TARGET', 'PRM_DISPLAY_CONTENT', '전시 콘텐츠', 'Display Content', '전시 상태 DISPLAY_STATUS_CD (전시 PM-59 A, PM-404 B). 보관: 원래 행과 같이 지운다 (SY-57 A)', 145, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V183');

-- 메뉴와 권한. 콘텐츠의 승인은 쓴 사람이 아닌 관리자. 금칙어는 고객 응대(7)가 넣고 다른 관리자가 승인한다 (IM-1421 A). 나머지 역할은 관리자 화면에서 준다
INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(189, 'PRM_DISPLAY_CONTENT', 'READ', '매거진·룩북', 315, 'Y', 'N', 'SYSTEM', 'FLYWAY:V183'),
(190, 'PRM_DISPLAY_CONTENT', 'WRITE', '매거진·룩북', 315, 'Y', 'N', 'SYSTEM', 'FLYWAY:V183'),
(191, 'PRM_DISPLAY_CONTENT', 'APPROVE', '매거진·룩북', 315, 'Y', 'N', 'SYSTEM', 'FLYWAY:V183'),
(192, 'PRM_SEARCH_DICTIONARY', 'READ', '검색 사전·금칙어', 325, 'Y', 'N', 'SYSTEM', 'FLYWAY:V183'),
(193, 'PRM_SEARCH_DICTIONARY', 'WRITE', '검색 사전·금칙어', 325, 'Y', 'N', 'SYSTEM', 'FLYWAY:V183'),
(194, 'PRM_SEARCH_DICTIONARY', 'APPROVE', '검색 사전·금칙어', 325, 'Y', 'N', 'SYSTEM', 'FLYWAY:V183');
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 189, 'SYSTEM', 'FLYWAY:V183'),
(1, 190, 'SYSTEM', 'FLYWAY:V183'),
(1, 191, 'SYSTEM', 'FLYWAY:V183'),
(1, 192, 'SYSTEM', 'FLYWAY:V183'),
(1, 193, 'SYSTEM', 'FLYWAY:V183'),
(1, 194, 'SYSTEM', 'FLYWAY:V183'),
(7, 192, 'SYSTEM', 'FLYWAY:V183'),
(7, 193, 'SYSTEM', 'FLYWAY:V183');
