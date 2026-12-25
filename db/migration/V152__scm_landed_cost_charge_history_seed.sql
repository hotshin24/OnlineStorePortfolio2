-- V152__scm_landed_cost_charge_history_seed.sql: 부대비 청구의 증빙 번호와 줄 번호를 데이터 변경 대상에 더함
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 사용자 승인 2026-12-25 11:18 부대비줄번호 A, 조건 "중복 방지 및 변경 이력을 검증하라". 중복은 V136의 유일 키가 막는다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105917, 1601, 'DATA_CHANGE_TARGET', 'DCT_0174', '부대비 청구 · 청구 증빙 번호', 'Landed Cost Charge · Evidence Number', '생산·소싱 WC-414 A', 1740, 'N', 'SCM_LANDED_COST_CHARGE', 'EVIDENCE_NO', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V152'),
(105918, 1601, 'DATA_CHANGE_TARGET', 'DCT_0175', '부대비 청구 · 청구서 줄 번호', 'Landed Cost Charge · Evidence Line Sequence', '생산·소싱 WC-414 A', 1750, 'N', 'SCM_LANDED_COST_CHARGE', 'EVIDENCE_LINE_SN', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V152');
