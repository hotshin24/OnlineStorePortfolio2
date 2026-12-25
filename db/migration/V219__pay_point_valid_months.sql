-- V219__pay_point_valid_months.sql: 구매 적립금을 쓸 수 있는 개월 수 (PYC-245 A, 손으로 씀, 28번. 번호는 2번이 정함)
-- 확정한 날부터 이 개월이 되는 달의 말일까지. 날짜는 적립할 때 원장에 저장하므로 값을 바꿔도 이미 준 적립금은 그대로다.
-- 값의 단일 출처는 tools/pdfgen/common/data.py의 PAYMENT_POLICY다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102438, 1545, 'PAYMENT_POLICY', 'POINT_VALID_MONTHS', '구매 적립금 유효 개월', 'Purchase Point Valid Months', '확정한 날부터 이 개월이 되는 달의 말일까지 쓴다. 날짜는 적립할 때 저장해 값을 바꿔도 이미 준 적립금은 그대로다. 행사 적립은 행사가 정한다 (PYC-245 A).', 360, 'Y', '12', 'MONTH', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V219');
