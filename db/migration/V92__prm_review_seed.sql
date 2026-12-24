-- V92__prm_review_seed.sql: 상품평 정책값 26개, 세부 평가 항목 4개, 상태 이력 대상, 메뉴·권한 3개, 배치 작업 5개, 알림 문구 5개
-- tools/pdfgen/rvw/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PM-415 A·PM-422 A·PM-428 A·PM-434 A~PM-436 A(정책값), IM-1353 A(세부 평가), PM-121 A·SY-57 A(상태 이력), AD-56 A(권한), PM-131 A·PM-409 A·BT-46 A·BT-47 A(작업). 사용자 승인 2026-12-25.
-- 넣지 않은 것: 권리침해의 저절로 공개·삭제(PM-432 보류), 판매자 답글의 변경 기록 대상(답글을 열 때).

SET NAMES utf8mb4;

-- REVIEW_POLICY 정책값
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1731, 'REVIEW_POLICY', '리뷰 정책 기준값', 'Review Policy Threshold', 'PRM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)', 'SYSTEM', 'FLYWAY:V92');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103399, 1731, 'REVIEW_POLICY', 'REVIEW_WRITE_PERIOD', '리뷰 작성·수정 기한', 'Review Write Period', '배송 완료 + 이 일수 안에서 작성·수정. 삭제, 신고, 이의제기는 기간이 지나도 된다 (PM-102 A, PM-127 A, PM-414 A).', 10, 'Y', '90', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V92'),
(103400, 1731, 'REVIEW_POLICY', 'REVIEW_MIN_BODY_LENGTH', '리뷰 본문 최소 글자 수', 'Review Minimum Body Length', '본문 글자 수 하한 (앱 검사) (PM-115 A, PM-415 A).', 20, 'Y', '10', 'PIECE', 'INTEGER', '1', '100', 'SYSTEM', 'FLYWAY:V92'),
(103401, 1731, 'REVIEW_POLICY', 'REVIEW_MEDIA_MAX_CNT', '리뷰 미디어 최대 개수', 'Review Media Maximum Count', '리뷰 하나의 사진 수 (PM-117 A, PM-415 A).', 30, 'Y', '5', 'PIECE', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V92'),
(103402, 1731, 'REVIEW_POLICY', 'REVIEW_VIDEO_MAX_CNT', '리뷰 영상 최대 개수', 'Review Video Maximum Count', '영상은 이번 범위에서 받지 않아 0이다 (PM-117 A, PM-415 A).', 40, 'Y', '0', 'PIECE', 'INTEGER', '0', '5', 'SYSTEM', 'FLYWAY:V92'),
(103403, 1731, 'REVIEW_POLICY', 'REVIEW_REPORT_HIDE_CNT', '신고 누적 자동 숨김 기준', 'Review Report Hide Count', '지금 판의 유효한 글 신고를 한 서로 다른 회원 수가 이 값 이상이면 자동 숨김 (PM-428 A, PM-429 C) (PM-125 A, PM-415 A, PM-422 A).', 50, 'Y', '5', 'COUNT', 'INTEGER', '2', '100', 'SYSTEM', 'FLYWAY:V92'),
(103404, 1731, 'REVIEW_POLICY', 'REVIEW_AGGREGATE_INTERVAL', '상품 리뷰 캐시 갱신 주기', 'Review Aggregate Interval', '상품 판매 상세 리뷰 캐시 DB 배치 주기 (PM-131 A, PM-415 A).', 60, 'N', '10', 'MINUTE', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V92'),
(103405, 1731, 'REVIEW_POLICY', 'REVIEW_DELETED_CONTENT_RETENTION', '삭제 리뷰 내용 보관 기간', 'Deleted Review Content Retention', '작성자가 지운 리뷰의 글을 비우기까지. 사진은 바로 파기하므로 해당하지 않는다 (415-사진 A) (PM-123 A, PM-415 A).', 70, 'N', '30', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103406, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_PERIOD', '권리침해 임시조치 기간', 'Review Temporary Measure Period', '숨김 시각부터 임시조치 종료까지. 정보통신망법 44조의2 4항 상한 30일 이하 (리뷰 노출 제한 CK) (PM-143 A, PM-415 A).', 80, 'Y', '30', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V92'),
(103407, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_ALERT_DAYS', '임시조치 만료 사전 알림 일수', 'Review Temporary Measure Alert Days', '임시조치 만료 이 일수 전부터 매일 승인 권한자 모두에게 알림 (PM-432 보류의 경보 부분) (PM-144 A, PM-415 A).', 90, 'Y', '3', 'DAY', 'INTEGER', '1', '29', 'SYSTEM', 'FLYWAY:V92'),
(103408, 1731, 'REVIEW_POLICY', 'REVIEW_HIDDEN_MEDIA_RETENTION', '숨김 리뷰 미디어 파일 보관 기간', 'Hidden Review Media Retention', '신고 누적이나 관리자가 숨긴 사진의 파일을 지우기까지, 숨긴 때부터. 이의신청 기간보다 짧으면 안 된다 (서버 검사). 권리침해는 지우기로 판단하면 바로 지운다 (PM-436 A).', 100, 'N', '90', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V92'),
(103439, 1731, 'REVIEW_POLICY', 'REVIEW_MEDIA_MAX_SIZE', '리뷰 사진 최대 크기', 'Review Media Maximum Size', '사진 한 장의 크기 상한 (PM-415 A).', 110, 'Y', '10', 'MEGABYTE', 'INTEGER', '1', '20', 'SYSTEM', 'FLYWAY:V92'),
(103440, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_FIRST_ALERT_DAYS', '임시조치 첫 만료 알림 일수', 'Review Temporary Measure First Alert Days', '만료 이 일수 전에 심사할 수 있는 관리자에게 다시 알리고 첫 화면에 보인다 (PM-432 보류).', 120, 'Y', '7', 'DAY', 'INTEGER', '1', '29', 'SYSTEM', 'FLYWAY:V92'),
(103441, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_ESCALATION_DAYS', '임시조치 최고 관리자 이관 일수', 'Review Temporary Measure Escalation Days', '만료 이 일수 전에 최고 관리자 모두에게 이관한다. 기한이 지나도 저절로 공개하거나 지우지 않고, 판단할 때까지 매일 알린다 (PM-432 보류).', 130, 'Y', '1', 'DAY', 'INTEGER', '1', '29', 'SYSTEM', 'FLYWAY:V92'),
(103442, 1731, 'REVIEW_POLICY', 'REVIEW_OBJECTION_PERIOD', '리뷰 이의신청 기간', 'Review Objection Period', '숨긴 때부터 이 일수 안에 이의를 낼 수 있다. 화면에 마지막 날을 보인다. 법률 검토 항목 (PM-436 A).', 140, 'N', '90', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V92'),
(103443, 1731, 'REVIEW_POLICY', 'REVIEW_REJECTED_MEDIA_RETENTION', '이의 기각 리뷰 미디어 보관 기간', 'Rejected Review Media Retention', '이의를 기각한 때부터 숨긴 사진의 파일을 지우기까지 (PM-436 A).', 150, 'N', '30', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103444, 1731, 'REVIEW_POLICY', 'REVIEW_ADMIN_DELETED_MEDIA_RETENTION', '관리자 삭제 리뷰 미디어 보관 기간', 'Administrator Deleted Review Media Retention', '관리자가 삭제를 확정한 때부터 사진의 파일을 지우기까지. 권리침해로 지우는 사진은 바로 지운다 (PM-436 A).', 160, 'N', '30', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103445, 1731, 'REVIEW_POLICY', 'REVIEW_REMOVED_MEDIA_HOLD_PERIOD', '뺀 사진 예외 보존 최대 기간', 'Removed Review Media Hold Period', '작성자가 뺀 사진은 바로 지운다. 권리침해로 가려 두었거나 처리 전 신고·이의가 있는 사진만 처리가 끝날 때까지, 늦어도 뺀 날부터 이 일수까지 둔다 (PM-434 A).', 170, 'N', '30', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V92'),
(103446, 1731, 'REVIEW_POLICY', 'REVIEW_FALSE_REPORT_LIMIT', '허위 신고 제외 기준 횟수', 'Review False Report Limit', '집계 기간 안에 허위로 확정된 신고가 이 횟수 이상인 회원의 신고는 자동 숨김에 세지 않는다. 단순 기각은 세지 않고, 신고는 계속 받아 담당자에게 보인다 (PM-428 A).', 180, 'Y', '3', 'COUNT', 'INTEGER', '2', '20', 'SYSTEM', 'FLYWAY:V92'),
(103447, 1731, 'REVIEW_POLICY', 'REVIEW_FALSE_REPORT_PERIOD', '허위 신고 집계 기간', 'Review False Report Period', '허위로 확정된 신고를 세는 최근 기간 (1년) (PM-428 A).', 190, 'Y', '12', 'MONTH', 'INTEGER', '1', '36', 'SYSTEM', 'FLYWAY:V92'),
(103448, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_GUARD_YN', '도움돼요 조작 방지 사용 여부', 'Review Helpful Guard Flag', '도움돼요 조작 규칙으로 누름을 집계에서 뺄지. 독립 검증 전까지 N (PM-435 A).', 200, 'Y', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103449, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_BURST_MEMBER_CNT', '도움돼요 몰림 기준 회원 수', 'Helpful Burst Member Count', '한 리뷰에 몰림 시간 안에 누른 회원이 이 수 이상이고 새 회원 비율을 넘으면 새 회원의 누름을 뺀다 (PM-435 A).', 210, 'Y', '30', 'COUNT', 'INTEGER', '5', '1000', 'SYSTEM', 'FLYWAY:V92'),
(103450, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_BURST_MINUTES', '도움돼요 몰림 시간', 'Helpful Burst Minutes', '몰림을 보는 시간 (PM-435 A).', 220, 'Y', '60', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V92'),
(103451, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_NEW_MEMBER_DAYS', '도움돼요 새 회원 기준 기간', 'Helpful New Member Days', '가입한 뒤 이 일수 안의 회원을 새 회원으로 본다 (PM-435 A).', 230, 'Y', '7', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103452, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_NEW_MEMBER_RATE', '도움돼요 새 회원 비율 한도', 'Helpful New Member Rate', '몰린 회원 중 새 회원의 비율이 이 값을 넘으면 해당한다 (PM-435 A).', 240, 'Y', '50', 'PERCENT', 'INTEGER', '1', '99', 'SYSTEM', 'FLYWAY:V92'),
(103453, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_DAILY_LIMIT', '회원별 하루 도움돼요 한도', 'Daily Helpful Limit Per Member', '한 회원이 하루에 이 수를 넘겨 누른 것을 뺀다 (PM-435 A).', 250, 'Y', '100', 'COUNT', 'INTEGER', '10', '10000', 'SYSTEM', 'FLYWAY:V92'),
(103454, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_TOGGLE_LIMIT', '도움돼요 되풀이 한도', 'Helpful Toggle Limit', '한 리뷰에 누름과 취소를 이 횟수를 넘겨 되풀이하면 그 누름을 뺀다 (PM-435 A).', 260, 'Y', '10', 'COUNT', 'INTEGER', '2', '1000', 'SYSTEM', 'FLYWAY:V92');

-- REVIEW_DETAIL_RATING_ITEM 세부 평가 항목 (IM-1353 A). ATTR1 = 묻는 관리 분류 대분류, ATTR2 = 고를 수 있는 값
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1730, 'REVIEW_DETAIL_RATING_ITEM', '리뷰 세부 평가 항목', 'Review Detail Rating Item', 'PRM', '관리 분류 대분류', 'TEXT', '값 목록', 'TEXT', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '리뷰 DETAIL_RATING_JSON의 항목. 값이 목록에 있는지, 그 상품에 묻는 항목인지는 서버가 검사한다 (PM-114 A, IM-1353 A)', 'SYSTEM', 'FLYWAY:V92');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103395, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'THICKNESS', '두께', 'Thickness', '값: THIN,MEDIUM,THICK (IM-1353 A)', 10, 'N', 'OUTER,TOP,BOTTOM,ONEPIECE,JUMPSUIT', 'THIN,MEDIUM,THICK', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103396, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'STRETCH', '신축성', 'Stretch', '값: NONE,SLIGHT,YES (IM-1353 A)', 20, 'N', 'OUTER,TOP,BOTTOM,ONEPIECE,JUMPSUIT', 'NONE,SLIGHT,YES', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103397, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'SHEERNESS', '비침', 'Sheerness', '값: NONE,SLIGHT,HIGH (IM-1353 A)', 30, 'N', 'OUTER,TOP,BOTTOM,ONEPIECE,JUMPSUIT', 'NONE,SLIGHT,HIGH', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103398, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'WEIGHT_FEEL', '무게감', 'Weight Feel', '값: LIGHT,MEDIUM,HEAVY (IM-1353 A)', 40, 'N', 'OUTER', 'LIGHT,MEDIUM,HEAVY', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92');

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103649, 1581, 'STATUS_HIST_TARGET', 'PRM_REVIEW', '리뷰', 'Review', '리뷰 상태 REVIEW_STATUS_CD (리뷰 PM-121 A). 보관: 원래 행과 같이, 주문 10년 삭제의 리뷰 단계가 함께 지운다 (SY-57 A)', 120, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92');

-- 메뉴와 권한 (AD-56 A): 숨기기·신고 처리 = WRITE, 이의 심사·삭제 확정 = APPROVE
INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(110, 'PRM_REVIEW', 'READ', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92'),
(111, 'PRM_REVIEW', 'WRITE', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92'),
(112, 'PRM_REVIEW', 'APPROVE', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92');
-- 역할: 1 최고 관리자 READ·WRITE·APPROVE / 3 MD READ / 7 고객 응대 READ·WRITE / 8 개인정보 보호 담당 READ·APPROVE
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 110, 'SYSTEM', 'FLYWAY:V92'),
(1, 111, 'SYSTEM', 'FLYWAY:V92'),
(1, 112, 'SYSTEM', 'FLYWAY:V92'),
(3, 110, 'SYSTEM', 'FLYWAY:V92'),
(7, 110, 'SYSTEM', 'FLYWAY:V92'),
(7, 111, 'SYSTEM', 'FLYWAY:V92'),
(8, 110, 'SYSTEM', 'FLYWAY:V92'),
(8, 112, 'SYSTEM', 'FLYWAY:V92');

-- 배치 작업
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(80, 'PRM_REVIEW_AGGREGATE', '리뷰 캐시 집계 (상품 판매 상세 리뷰 캐시 5개)', '리뷰 캐시 집계 (상품 판매 상세 리뷰 캐시 5개) (리뷰 PM-131 A·PM-132 A, BT-46 A)', 'PRM', 'DB_EVENT', 'Y', 5, 3, '10분마다', 10, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V92'),
(81, 'PRM_REVIEW_PURGE', '리뷰 정리 (작성자 삭제 내용 비움, 사진 파일 삭제)', '리뷰 정리 (작성자 삭제 내용 비움, 사진 파일 삭제) (리뷰 PM-123 A, PM-139 A, PM-434 A, PM-436 A, BT-46 A·BT-47 A. 임시조치가 만료돼도 저절로 지우지 않는다 (PM-432 보류))', 'PRM', 'APPLICATION', 'Y', 60, 10, '매일 03:50', 1440, 'Y', 0, 'Y', 'SYSTEM', 'FLYWAY:V92'),
(82, 'PRM_REVIEW_DAILY_CHECK', '리뷰 매일 검증 (포토 여부·신고·도움돼요 수, 세대 묶음 키, SKU 소속)', '리뷰 매일 검증 (포토 여부·신고·도움돼요 수, 세대 묶음 키, SKU 소속) (리뷰 PM-118 A, PM-120 A, PM-132 A, BT-46 A)', 'PRM', 'APPLICATION', 'Y', 60, 10, '매일 06:30', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V92'),
(83, 'PRM_REVIEW_HELPFUL_APPLY', '도움돼요 수 반영 (새로 누르거나 취소한 것을 모아서 셈)', '도움돼요 수 반영 (새로 누르거나 취소한 것을 모아서 셈) (리뷰 PM-409 A. 조작 방지 규칙 3개는 REVIEW_HELPFUL_GUARD_YN이 Y일 때만 거른다 (PM-435 A))', 'PRM', 'APPLICATION', 'Y', 5, 3, '1분마다', 1, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V92'),
(84, 'PRM_REVIEW_TEMP_MEASURE_MONITOR', '권리침해 임시조치 기한 알림 (7일 전, 3일 전부터 매일, 1일 전 최고 관리자 이관, 지난 것은 매일)', '권리침해 임시조치 기한 알림 (7일 전, 3일 전부터 매일, 1일 전 최고 관리자 이관, 지난 것은 매일) (리뷰 PM-143 A, PM-432 보류의 경보. 공개하거나 지우지 않는다)', 'PRM', 'APPLICATION', 'Y', 10, 5, '매일 09:15', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V92');

-- 알림 문구 (NT-45 A, NT-46 A, PM-126 A, PM-143 A, PM-432 보류의 경보)
INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(110, 'PRM_REVIEW_OBJECTION_RESULT', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'review_objection_result_v1', NULL, '[예시몰] #{상품명} 상품평의 이의제기 결과: #{처리결과}. 사유: #{처리사유}', 'SYSTEM', 'FLYWAY:V92'),
(111, 'PRM_REVIEW_OBJECTION_RESULT', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_review_objection_result_v1', '[예시몰] 이의제기 결과 안내', '[예시몰] #{상품명} 상품평의 이의제기 결과: #{처리결과}. 사유: #{처리사유}', 'SYSTEM', 'FLYWAY:V92'),
(112, 'PRM_REVIEW_RIGHTS_ACTION', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'review_rights_action_v1', NULL, '[예시몰] #{상품명} 상품평이 권리침해 신고로 #{종료일}까지 임시로 가려졌습니다. 이의가 있으면 그 전에 내 상품평에서 다시 게시를 요청할 수 있습니다.', 'SYSTEM', 'FLYWAY:V92'),
(113, 'PRM_REVIEW_RIGHTS_ACTION', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_review_rights_action_v1', '[예시몰] 상품평 임시조치 안내', '[예시몰] #{상품명} 상품평이 권리침해 신고로 #{종료일}까지 임시로 가려졌습니다. 이의가 있으면 그 전에 내 상품평에서 다시 게시를 요청할 수 있습니다.', 'SYSTEM', 'FLYWAY:V92'),
(114, 'PRM_REVIEW_TEMP_MEASURE_EXPIRING', 'EMAIL', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', NULL, NULL, '[상품평] 판단을 기다리는 임시조치 #{대상건수}건', '<p>기한이 다가오거나 지난 권리침해 임시조치가 #{대상건수}건 있습니다. 가장 이른 종료일은 #{가장이른종료일}입니다. 저절로 공개되거나 지워지지 않으니 상품평 관리에서 판단해 주세요.</p>', 'SYSTEM', 'FLYWAY:V92');
