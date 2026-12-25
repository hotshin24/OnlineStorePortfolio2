-- V141__scm_supply_seed.sql: 운영자재 품목의 데이터 변경 대상 2개
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 창고 WC-123 A, WC-126 A. 부자재 등록은 발주 메뉴, 운영자재는 재고 메뉴의 권한을 쓴다(새 권한 없음).

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103691, 1601, 'DATA_CHANGE_TARGET', 'DCT_0089', '운영자재 품목 · 사용 여부', 'Operating Supply Item · Use Flag', '창고 WC-123 A, WC-126 A', 890, 'N', 'SCM_SUPPLY_ITEM', 'USE_YN', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V141'),
(103692, 1601, 'DATA_CHANGE_TARGET', 'DCT_0090', '운영자재 품목 · 사용 중지 사유', 'Operating Supply Item · Stop Reason', '창고 WC-123 A, WC-126 A', 900, 'N', 'SCM_SUPPLY_ITEM', 'ITEM_STOP_REASON_CD', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V141');
