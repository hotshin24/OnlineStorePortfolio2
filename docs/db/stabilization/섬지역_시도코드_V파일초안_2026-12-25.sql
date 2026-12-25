-- 초안이다. db/migration에 넣지 않았다. V 번호와 CODE_ID(@로 적은 4개)는 2번 세션이 정한다.
-- ①은 STB-108, ②는 대기-57이 A일 때만 넣는다. 기존 V 파일과 기존 행(29 광주광역시, 46 전라남도)은 바꾸지 않는다.
-- 출처: 행정안전부 법정동 코드 전체 자료, 우정사업본부 범위 주소 DB (2026-12-25 확인, 섬지역_공식자료_대기-57_2026-12-25.md)
SET NAMES utf8mb4;

-- ① 시도: 전라남도(46)와 광주광역시(29)가 폐지되고 전남광주통합특별시(12)가 생겼다. 옛 코드는 이미 저장된 주소가 쓰므로 남긴다.
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(@SIDO_12, 1005, 'SIDO', '12', '전남광주통합특별시', 'Jeonnam-Gwangju', '옛 광주광역시(29)와 전라남도(46)를 합친 시도. 옛 코드는 그전에 저장한 주소에 남아 있다', 125, 'Y', 'SYSTEM', 'FLYWAY:V__');

-- ② 배송되는지 확인하지 못한 섬 지역. 신안군은 옛 법정동 코드로 온 주소도 막으려고 두 행이다.
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(@ONGJIN, 1981, 'REMOTE_AREA_POSTAL_CODE', 'ONGJIN', '옹진군', 'Ongjin', '인천광역시 옹진군 전체. 배송 가능 여부와 배송비를 확인하지 못한 지역', 30, 'N', 'ISLAND_MOUNTAIN', '23100', '23136', '인천광역시 옹진군,인천 옹진군', '28720', 'SYSTEM', 'FLYWAY:V__'),
(@SINAN, 1981, 'REMOTE_AREA_POSTAL_CODE', 'SINAN', '신안군', 'Sinan', '전남광주통합특별시 신안군 전체. 배송 가능 여부와 배송비를 확인하지 못한 지역', 40, 'N', 'ISLAND_MOUNTAIN', '58800', '58866', '전남광주통합특별시 신안군,전남광주 신안군,전라남도 신안군,전남 신안군', '12870', 'SYSTEM', 'FLYWAY:V__'),
(@SINAN_OLD, 1981, 'REMOTE_AREA_POSTAL_CODE', 'SINAN_OLD', '신안군 (옛 법정동 코드)', 'Sinan (Former Code)', '신안군의 옛 법정동 코드로 온 주소. 구간은 신안군 행과 같다', 50, 'N', 'ISLAND_MOUNTAIN', '58800', '58866', '전라남도 신안군,전남 신안군', '46910', 'SYSTEM', 'FLYWAY:V__');
