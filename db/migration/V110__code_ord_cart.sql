-- V110__code_ord_cart.sql: 공통코드 그룹 0개, 값 0개, 사용 칸 3개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 위와 같음, 공통코드 CM-9 A·CM-13 A

SET NAMES utf8mb4;

-- 그룹을 쓰는 업무 컬럼 (CM-13 A, CM-14 A)
INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1321, 'ORD_CART', 'ADDED_SOURCE_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V110'),
(1183, 'ORD_CART', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V110'),
(1183, 'ORD_CART', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V110');
