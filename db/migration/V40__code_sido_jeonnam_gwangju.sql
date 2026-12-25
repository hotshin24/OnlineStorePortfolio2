-- V40__code_sido_jeonnam_gwangju.sql: 새 시도 코드 12 전남광주통합특별시 (STB-108). 손으로 쓴 파일이다. 기존 V 파일은 바꾸지 않는다.
-- 생성기 밖의 값: 회원 공통코드 생성기(tools/pdfgen/cmm/cmm.py)에는 이 값이 없다. 생성기로 회원 공통코드 문서를 만들면 이 값이 빠지므로 함께 적는다.
-- 출처: 행정안전부 행정표준코드관리시스템 법정동 코드 전체 자료 https://www.code.go.kr/etc/codeFullDown.do (2026-12-25 받음)
--   SHA-256 cfa86808d3abea2244cd6d566374149b34ea3ec69abd810fd7ee9f9e0c3a2d85
-- 확인: 29 광주광역시와 46 전라남도는 "폐지", 12 전남광주통합특별시는 "존재". 옛 코드는 그전에 저장한 주소의 시도 코드에 남아 있어 지우거나 고치지 않는다.
SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104963, 1005, 'SIDO', '12', '전남광주통합특별시', 'Jeonnam-Gwangju', '옛 광주광역시(29)와 전라남도(46)를 합친 시도. 옛 코드는 그전에 저장한 주소에 남아 있다', 125, 'Y', 'SYSTEM', 'FLYWAY:V40');
