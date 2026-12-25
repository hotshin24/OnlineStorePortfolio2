-- V41__code_remote_area_unverified.sql: 배송되는지 확인하지 못한 섬 지역을 "확인 중"으로 막는다 (대기-57 A, 2026-12-25 사용자 확정). 손으로 쓴 파일이다. 기존 V 파일은 바꾸지 않는다.
-- 확인 중인 지역은 도서산간 구분(ATTR1)을 비운다. 2차 설계의 "확인 필요 = 구분 비움"(배송 DC-265 A)과 같은 표시다. 배송 불가로 정한 것이 아니고, 추가 배송비도 정하지 않는다.
-- 군 단위로 막는 것은 임시다. 배송 여부와 비용을 확인할 수 있는 공식 자료가 생기면 섬마다 나눈다.
-- 출처: 우정사업본부 areacd_rangeaddr_DB.zip SHA-256 d917a1692f6288902c37544ad9743ebc15fc3b748a455143741717b3da370151 (자료 20261208)
--       행정안전부 법정동 코드 전체 자료 SHA-256 cfa86808d3abea2244cd6d566374149b34ea3ec69abd810fd7ee9f9e0c3a2d85 (2026-12-25 받음)
-- 확인: 옹진군 우편번호 37개는 모두 23100~23136, 신안군 67개는 모두 58800~58866이고 두 구간에 다른 시·군의 번호가 없다. 신안군은 옛 법정동 코드(46910)로 온 주소도 막으려고 두 행이다.
SET NAMES utf8mb4;

UPDATE SYS_CODE_GROUP SET CODE_GROUP_DESC = '1차에는 도서산간으로 배송하지 않는다 (차수 결정 1차-9 B, 대기-57 A). 주문, 결제 시작, 배송지 변경, 비주문 출고가 이 구간의 우편번호, 이 앞부분(쉼표로 나눔)으로 시작하는 도로명·지번 주소, 이 앞자리의 법정동 코드를 거절한다. 도서산간 구분이 비어 있으면 배송 가능 여부와 배송비를 확인 중인 지역이고, 군 단위로 막는 것은 임시 정책이다. 출처는 우정사업본부 우편번호 자료. 행이 하나도 없거나 값이 틀리면 통과시키지 않고 모두 거절한다',
       UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY:V41', UPDATED_AT = CURRENT_TIMESTAMP(6), ROW_VER = ROW_VER + 1
 WHERE CODE_GROUP_CD = 'REMOTE_AREA_POSTAL_CODE';

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104964, 1981, 'REMOTE_AREA_POSTAL_CODE', 'ONGJIN', '옹진군', 'Ongjin', '인천광역시 옹진군 전체. 배송 확인 중(배송 가능 여부와 배송비를 확인하고 있음). 임시 정책이며 공식 자료를 확보하면 섬마다 나눈다', 30, 'N', NULL, '23100', '23136', '인천광역시 옹진군,인천 옹진군', '28720', 'SYSTEM', 'FLYWAY:V41'),
(104965, 1981, 'REMOTE_AREA_POSTAL_CODE', 'SINAN', '신안군', 'Sinan', '전남광주통합특별시 신안군 전체. 배송 확인 중(배송 가능 여부와 배송비를 확인하고 있음). 임시 정책이며 공식 자료를 확보하면 섬마다 나눈다', 40, 'N', NULL, '58800', '58866', '전남광주통합특별시 신안군,전남광주 신안군,전라남도 신안군,전남 신안군', '12870', 'SYSTEM', 'FLYWAY:V41'),
(104966, 1981, 'REMOTE_AREA_POSTAL_CODE', 'SINAN_OLD', '신안군 (옛 법정동 코드)', 'Sinan (Former Code)', '신안군의 옛 법정동 코드로 온 주소. 구간과 임시 정책은 신안군 행과 같다', 50, 'N', NULL, '58800', '58866', '전라남도 신안군,전남 신안군', '46910', 'SYSTEM', 'FLYWAY:V41');
