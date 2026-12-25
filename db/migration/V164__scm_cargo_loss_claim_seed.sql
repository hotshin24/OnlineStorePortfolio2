-- V164__scm_cargo_loss_claim_seed.sql: 해외 운송 손실 청구의 상태 이력 대상 1개
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: WC-453 A (2026-12-25 12:46 승인). 번호 105922는 10번과 2번이 정함.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105922, 1581, 'STATUS_HIST_TARGET', 'SCM_CARGO_LOSS_CLAIM', '해외 운송 손실 청구', 'Cargo Loss Claim', '청구 상태 (생산·소싱 WC-453 A). 보관: 원래 행과 같이. 4차', 540, 'N', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V164');
