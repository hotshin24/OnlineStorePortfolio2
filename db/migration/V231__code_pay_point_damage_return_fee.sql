-- V231__code_pay_point_damage_return_fee.sql: 공통코드 그룹 0개, 값 2개, 사용 칸 0개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: NS-129 A, PYC-247 A, 공통코드 CM-9 A·CM-13 A (V215의 값)

SET NAMES utf8mb4;

-- POINT_TRANSACTION_TYPE 적립금 거래 유형 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105251, 1393, 'POINT_TRANSACTION_TYPE', 'RETURN_SHIPPING_FEE_DEDUCTION', '반품 배송비 차감', 'Return Shipping Fee Deduction', '− 환불로 되돌린 적립금에서 고객이 낼 반품 배송비를 뺀다. 손해 배상으로 준 적립 건에서는 빼지 않는다. 키 RETURN_FEE:{환불 요청 번호} (PYC-247 A, NS-129 A)', 120, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V231');

-- POINT_ACCRUAL_REASON 적립 사유 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105250, 1396, 'POINT_ACCRUAL_REASON', 'DAMAGE_COMPENSATION', '손해 배상', 'Damage Compensation', '우리 책임으로 고객이 입은 손해를 갚은 적립금. 반품 배송비로 빼지 않고 탈퇴로 없애지 않는다. CLAIM_ID 필수 (NS-129 A, PYC-247 A)', 80, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V231');
