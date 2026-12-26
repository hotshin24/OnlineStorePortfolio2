-- V57__dlv_accident_values.sql: 배송 사고가 쓰는 정책값 3개, 상태 이력 대상 2개, 데이터 변경 대상 12개, 회수 원인 3개의 내부 목표 영업일 수
-- tools/pdfgen/dlv/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 배송 DC-242 A (2026-12-24 승인), 시스템 SY-64 A·SY-65 A, 차수-16 A, 배송 DC-272 A (2026-12-25 승인)

SET NAMES utf8mb4;

-- DELIVERY_POLICY 정책값: 사고를 등록할 때 이 값으로 기한을 계산해 저장한다. 세 값은 가정이다
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102432, 1546, 'DELIVERY_POLICY', 'ACCIDENT_NOTICE_PERIOD', '배송 사고 통지 기간', 'Accident Notice Period', '일부 멸실·훼손의 통지 기한 = 기산 일자 + 이 일수. 가정한 값이다. 택배 표준약관(2020-06-05)의 숫자를 참고했고 우리 계약으로 확인한 값이 아니다. 이미 등록한 사고의 날짜는 바뀌지 않는다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (DC-242 A).', 130, 'N', '14', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V57'),
(102433, 1546, 'DELIVERY_POLICY', 'COMPENSATION_DUE_PERIOD', '택배사 우선 배상 기간', 'Compensation Due Period', '배상 기한 = 서류 제출일 + 이 일수. 가정한 값이다. 택배 표준약관(2020-06-05)의 숫자를 참고했고 우리 계약으로 확인한 값이 아니다. 이미 등록한 사고의 날짜는 바뀌지 않는다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (DC-242 A).', 140, 'N', '30', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V57'),
(102434, 1546, 'DELIVERY_POLICY', 'COURIER_LIABILITY_PERIOD', '택배사 책임 소멸 기간', 'Courier Liability Period', '책임 소멸 일자 = 기산 일자 + 이 개월 수. 가정한 값이다. 택배 표준약관(2020-06-05)의 숫자를 참고했고 우리 계약으로 확인한 값이 아니다. 이미 등록한 사고의 날짜는 바뀌지 않는다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (DC-242 A).', 150, 'N', '12', 'MONTH', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V57');

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104061, 1581, 'STATUS_HIST_TARGET', 'DLV_WAYBILL_ACCIDENT', '출고 운송장 사고', 'Waybill Accident', '사고 처리 상태 ACCIDENT_STATUS_CD (배송 DC-212 A). 보관: 원래 행과 같이, 운송장을 지울 때 함께 지움 (SY-64 A). 2차', 200, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V57'),
(104062, 1581, 'STATUS_HIST_TARGET', 'DLV_PICKUP_WAYBILL_ACCIDENT', '회수 운송장 사고', 'Pickup Waybill Accident', '사고 처리 상태 ACCIDENT_STATUS_CD (배송 DC-212 A). 보관: 원래 행과 같이, 회수 운송장을 지울 때 함께 지움 (SY-64 A). 2차', 210, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V57');

-- DATA_CHANGE_TARGET 데이터 변경 로그 대상 항목
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104063, 1601, 'DATA_CHANGE_TARGET', 'DCT_0099', '출고 사고 · 담당 관리자', 'Waybill Accident · Responsible Administrator', '배송 DC-209 A, SY-65 A', 990, 'N', 'DLV_WAYBILL_ACCIDENT', 'RESPONSIBLE_ADMIN_USER_ID', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104064, 1601, 'DATA_CHANGE_TARGET', 'DCT_0100', '출고 사고 · 배상 결정 일시', 'Waybill Accident · Compensation Decided At', '배송 DC-216 A, SY-65 A', 1000, 'N', 'DLV_WAYBILL_ACCIDENT', 'COMPENSATION_DECIDED_AT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104065, 1601, 'DATA_CHANGE_TARGET', 'DCT_0101', '출고 사고 · 배상 결정 코드', 'Waybill Accident · Compensation Decision', '배송 DC-216 A, SY-65 A', 1010, 'N', 'DLV_WAYBILL_ACCIDENT', 'COMPENSATION_DECISION_CD', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104066, 1601, 'DATA_CHANGE_TARGET', 'DCT_0102', '출고 사고 · 승인 배상액', 'Waybill Accident · Approved Compensation Amount', '배송 DC-216 A, SY-65 A', 1020, 'N', 'DLV_WAYBILL_ACCIDENT', 'COMPENSATION_APPROVED_AMT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104067, 1601, 'DATA_CHANGE_TARGET', 'DCT_0103', '출고 사고 · 보완 요청 일시', 'Waybill Accident · Supplement Requested At', '배송 DC-214 B, SY-65 A', 1030, 'N', 'DLV_WAYBILL_ACCIDENT', 'SUPPLEMENT_REQUESTED_AT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104068, 1601, 'DATA_CHANGE_TARGET', 'DCT_0104', '회수 사고 · 담당 관리자', 'Pickup Waybill Accident · Responsible Administrator', '배송 DC-209 A, SY-65 A', 1040, 'N', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'RESPONSIBLE_ADMIN_USER_ID', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104069, 1601, 'DATA_CHANGE_TARGET', 'DCT_0105', '회수 사고 · 배상 결정 일시', 'Pickup Waybill Accident · Compensation Decided At', '배송 DC-216 A, SY-65 A', 1050, 'N', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_DECIDED_AT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104070, 1601, 'DATA_CHANGE_TARGET', 'DCT_0106', '회수 사고 · 배상 결정 코드', 'Pickup Waybill Accident · Compensation Decision', '배송 DC-216 A, SY-65 A', 1060, 'N', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_DECISION_CD', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104071, 1601, 'DATA_CHANGE_TARGET', 'DCT_0107', '회수 사고 · 승인 배상액', 'Pickup Waybill Accident · Approved Compensation Amount', '배송 DC-216 A, SY-65 A', 1070, 'N', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_APPROVED_AMT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104072, 1601, 'DATA_CHANGE_TARGET', 'DCT_0108', '회수 사고 · 보완 요청 일시', 'Pickup Waybill Accident · Supplement Requested At', '배송 DC-214 B, SY-65 A', 1080, 'N', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'SUPPLEMENT_REQUESTED_AT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104699, 1601, 'DATA_CHANGE_TARGET', 'DCT_0155', '출고 사고 · 배상 받은 금액', 'Waybill Accident · Compensation Received Amount', '배송 DC-217 A, 차수-16 A', 1550, 'N', 'DLV_WAYBILL_ACCIDENT', 'COMPENSATION_RECEIVED_AMT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57'),
(104700, 1601, 'DATA_CHANGE_TARGET', 'DCT_0156', '회수 사고 · 배상 받은 금액', 'Pickup Waybill Accident · Compensation Received Amount', '배송 DC-217 A, 차수-16 A', 1560, 'N', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_RECEIVED_AMT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V57');

-- PICKUP_REASON 회수 접수의 내부 목표 영업일 수 (V51이 넣은 행). 고객 약속이나 법정 기한이 아니다
UPDATE SYS_CODE SET ATTR1_VAL = '1', CODE_DESC = '출고 요청 원인에서 옮김 (DC-91 A). 내부 목표 영업일 수 ATTR1 = 1. 회사 안에서 밀린 일을 찾는 목표의 처음 값이고 고객 약속이나 법정 기한이 아니다 (DC-272 A)', UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY:V57', UPDATED_AT = CURRENT_TIMESTAMP(6) WHERE CODE_GROUP_CD = 'PICKUP_REASON' AND CODE_CD = 'RETURN_PICKUP';
UPDATE SYS_CODE SET ATTR1_VAL = '1', CODE_DESC = '교환 재발송 출고 요청이 기다릴 수 있음 (DC-34 A, DC-92 A). 내부 목표 영업일 수 ATTR1 = 1. 회사 안에서 밀린 일을 찾는 목표의 처음 값이고 고객 약속이나 법정 기한이 아니다 (DC-272 A)', UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY:V57', UPDATED_AT = CURRENT_TIMESTAMP(6) WHERE CODE_GROUP_CD = 'PICKUP_REASON' AND CODE_CD = 'EXCHANGE_PICKUP';
UPDATE SYS_CODE SET ATTR1_VAL = '1', CODE_DESC = '클레임 유형 "수선"을 따라감 (DC-39 B). 내부 목표 영업일 수 ATTR1 = 1. 회사 안에서 밀린 일을 찾는 목표의 처음 값이고 고객 약속이나 법정 기한이 아니다 (DC-272 A)', UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY:V57', UPDATED_AT = CURRENT_TIMESTAMP(6) WHERE CODE_GROUP_CD = 'PICKUP_REASON' AND CODE_CD = 'REPAIR_PICKUP';
