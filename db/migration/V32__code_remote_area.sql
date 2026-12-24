-- V32__code_remote_area.sql: 배송할 수 없는 지역의 우편번호 구간 (STB-47 A, 2026-12-24 사용자 확정). 손으로 쓴 파일이다. 기존 V 파일은 바꾸지 않는다.
-- 출처: 우정사업본부 우편번호 고시파일 https://www.epost.go.kr/search/zipcode/areacdAddressDown.jsp (자료 기준 2026-12-07, 고시 2026-12-08, 2026-12-24 확인)
--   zipcode_DB.zip      SHA-256 3629a820c4b679f01e93ed67dfd1fa911311b6ee4a184c463d53ee31d9bcb389
--   areacd_rangeaddr_DB.zip SHA-256 d917a1692f6288902c37544ad9743ebc15fc3b748a455143741717b3da370151
-- 확인: 제주특별자치도의 우편번호 511개는 모두 63000~63644, 울릉군의 41개는 모두 40200~40240이고 두 구간에 다른 지역의 번호가 없다.
-- 그 밖의 섬: 공식 도서산간 목록을 찾지 못해 넣지 않았다. 확인되면 같은 그룹에 행을 더한다 (제주와 울릉 밖의 섬은 아직 막히지 않음).
SET NAMES utf8mb4;

INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR1_REF_GROUP_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR4_REF_GROUP_CD, ATTR5_NM, ATTR5_TYPE_CD, ATTR5_REF_GROUP_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1981, 'REMOTE_AREA_POSTAL_CODE', '배송 제한 지역 우편번호 구간', 'Undeliverable Area Postal Code Range', 'DLV', '도서산간 구분', 'CODE', 'REMOTE_AREA', '시작 우편번호', 'TEXT', NULL, '끝 우편번호', 'TEXT', NULL, '주소 앞부분', 'TEXT', NULL, '법정동 코드 앞자리', 'TEXT', NULL, '1차에는 도서산간으로 배송하지 않는다 (차수 결정 1차-9 B). 주문, 결제 시작, 배송지 변경, 비주문 출고가 이 구간의 우편번호, 이 앞부분(쉼표로 나눔)으로 시작하는 도로명·지번 주소, 이 앞자리의 법정동 코드를 거절한다. 출처는 우정사업본부 우편번호 고시파일(2026-12-07 기준). 행이 하나도 없거나 값이 틀리면 통과시키지 않고 모두 거절한다', 'SYSTEM', 'FLYWAY:V32');

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104961, 1981, 'REMOTE_AREA_POSTAL_CODE', 'JEJU', '제주특별자치도', 'Jeju', '제주시와 서귀포시 전체 (추자면, 우도면 포함)', 10, 'N', 'JEJU', '63000', '63644', '제주특별자치도,제주 제주시,제주 서귀포시', '50', 'SYSTEM', 'FLYWAY:V32'),
(104962, 1981, 'REMOTE_AREA_POSTAL_CODE', 'ULLEUNG', '울릉군', 'Ulleung', '경상북도 울릉군 전체 (독도 포함)', 20, 'N', 'ISLAND_MOUNTAIN', '40200', '40240', '경상북도 울릉군,경북 울릉군', '47940', 'SYSTEM', 'FLYWAY:V32');
