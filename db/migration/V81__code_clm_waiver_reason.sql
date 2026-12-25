-- V81__code_clm_waiver_reason.sql: 공통코드 그룹 0개, 값 1개, 사용 칸 0개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 클레임 CL-217 A, 이름 NS-120 A (2026-12-25 승인), 공통코드 CM-9 A

SET NAMES utf8mb4;

-- CLAIM_SHIPPING_FEE_WAIVER_REASON 배송비 면제 사유 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102946, 1668, 'CLAIM_SHIPPING_FEE_WAIVER_REASON', 'SAME_PICKUP_CHARGED', '같은 회수에서 이미 부과', 'Already Charged in Same Pickup', '한 박스로 보낸 다른 클레임에서 배송비를 받음. 2차부터 (배송 DC-261 A, CL-217 A)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V81');
