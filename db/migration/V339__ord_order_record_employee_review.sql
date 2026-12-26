-- V339__ord_order_record_employee_review.sql: 주문 처리 기록의 변경 사유에 임직원 자격 확인을 더함 (손으로 씀, 15번. 번호는 1번이 정함)
-- 보류 사유는 보류할 때 처리 기록의 변경 사유에 그대로 옮겨 적는다. V330이 주문의 보류 사유에만 넣어, 자격 종료를 확정하면 처리 기록이 거절되고 확정 전체가 되돌려졌다 (26번이 찾음)
-- 근거: 회원 C-335 조건부 A, C-351 A, NS-132 A. 단일 출처는 ord/data.py와 ord/cmm.py

SET NAMES utf8mb4;

ALTER TABLE ORD_ORDER_RECORD
  DROP CHECK CK_ORD_ORDER_RECORD_CHANGE_REASON_CD,
  ADD CONSTRAINT CK_ORD_ORDER_RECORD_CHANGE_REASON_CD CHECK (CHANGE_REASON_CD IN ('CUSTOMER_REQUEST', 'RESALE_SUSPECTED', 'PAYMENT_REVIEW', 'ADDRESS_CHECK', 'ADMIN_ACTION', 'OTHER', 'ORDER_CLOSED', 'EMPLOYEE_ELIGIBILITY_REVIEW'));

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106693, 1344, 'ORDER_CHANGE_REASON', 'EMPLOYEE_ELIGIBILITY_REVIEW', '임직원 자격 확인', 'Employee Eligibility Review', '주문의 보류 사유와 같은 값. 보류할 때 처리 기록에 그대로 옮겨 적는다 (C-335 조건부 A, NS-132 A)', 80, 'Y', 'SYSTEM', 'FLYWAY:V339');
