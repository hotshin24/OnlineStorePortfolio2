-- V157__code_scm_supply_transfer.sql: 공통코드 그룹 0개, 값 2개, 사용 칸 0개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 위와 같음, 공통코드 CM-9 A

SET NAMES utf8mb4;

-- SUPPLY_LEDGER_REASON 운영자재 수불 사유 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104593, 1502, 'SUPPLY_LEDGER_REASON', 'TRANSFER_OUT', '창고 이동 보냄', 'Warehouse Transfer Out', '정상 −. 다른 창고로 보냄. 회사 재고는 그대로라 비용이 아니다. ATTR1 해당 없음, ATTR2 N (IC-603 A)', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V157'),
(104594, 1502, 'SUPPLY_LEDGER_REASON', 'TRANSFER_IN', '창고 이동 받음', 'Warehouse Transfer In', '정상 +. 부분 도착이면 도착마다 한 줄. ATTR1 해당 없음, ATTR2 N (IC-603 A)', 100, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V157');
