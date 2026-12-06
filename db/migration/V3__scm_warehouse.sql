-- V3__scm_warehouse.sql: WMS 1차 테이블 2개 (tools/pdfgen/ddl/gen.py가 wms 단일 출처에서 생성, 손으로 고치지 않는다)
-- 구현 결정 IM-4 A·IM-8 A·IM-10~IM-15. 정식 배포 전까지 다시 생성해 덮어쓴다.

CREATE TABLE SCM_WAREHOUSE (
  WAREHOUSE_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '창고 고유 식별 번호 | Warehouse Unique Identifier',
  WAREHOUSE_CD VARCHAR(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '창고 코드 | Warehouse Code | 업무에서 부르는 창고 코드. 영문 대문자 3자 + 숫자 2자 (CK REGEXP_LIKE(WAREHOUSE_CD, ''^[A-Z]{3}[0-9]{2}$'')). 로케이션 라벨의 앞부분이 된다. 재사용하지 않고, 지우기 전 SYS_RESERVED_KEY(유형 WAREHOUSE_CD, 시스템 SY-14 A)로 옮긴다 (WC-1 A, 선행 4). 예: ICH01 이천, BSN01 부산.',
  WAREHOUSE_NM VARCHAR(34) NOT NULL COMMENT '창고 이름 | Warehouse Name | 관리자 화면에 보이는 이름. 예: 이천 출고 센터.',
  WAREHOUSE_ROLE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '창고 역할 코드 | Warehouse Role Code | 출고 센터 / 보관 센터 (재고 IC-351 B). 사용 중인 출고 센터는 1곳 (함수 UK, IC-368 A, MY-8 A). 확보는 출고 센터 행부터 보므로(IC-356 A) 출고 센터를 늘리려면 이 UK와 확보 순서, 당일 출고 마감 시각의 위치(WC-4 A)를 다시 정한다.',
  CUSTOMER_SHIPMENT_YN CHAR(1) NOT NULL DEFAULT 'N' COMMENT '고객 출고 가능 여부 | Customer Shipment Allowed Flag | Y이면 이 창고에서 고객 출고 요청을 처리한다. 보관 센터는 N (CK, 재고 IC-351 B). Y이면 택배사 고객 코드 필수 (CK, WC-5 A).',
  USE_YN CHAR(1) NOT NULL DEFAULT 'Y' COMMENT '사용 여부 | Use Flag | N으로 바꾸려면 이 창고의 모든 현재고·사은품 현재고·운영자재 현재고의 실물·예약·할당이 0이고, 진행 중인 확보·입고 예정·출고 요청·회수가 없어야 한다(애플리케이션 검사, 창고 행을 FOR UPDATE로 잠근 트랜잭션). N이면 새 현재고 행, 입고 예정, 출고 요청을 만들 수 없다. 출고 센터 교체는 한 트랜잭션에서 옛 센터 N → 새 센터 Y (WC-6 A).',
  USE_STATUS_CHANGED_AT DATETIME(6) NOT NULL COMMENT '창고 사용 상태 변경 일시 | Warehouse Use Status Changed At | 등록 때와 USE_YN이 실제로 바뀔 때만 기록한다. 주소만 고쳐 UPDATED_AT이 바뀌어도 그대로다. 지난 중지·재개는 데이터 변경 감사 로그에서 찾는다 (WC-6 A, 상품 PC-213 A와 같은 방식).',
  WAYBILL_SENDER_NM VARCHAR(34) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '송장 표시 이름 (보내는 사람) | Waybill Sender Display Name | 출고 송장의 보내는 사람 이름. 회수 접수의 받는 사람 이름으로도 쓴다 (WC-2 A). 예: ○○몰 이천센터. 회사 정보라 평문이다(선행 5 암호화 대상 아님).',
  POSTAL_CODE_VAL VARCHAR(5) NOT NULL COMMENT '창고 우편번호 | Warehouse Postal Code | REGEXP_LIKE(POSTAL_CODE_VAL, ''^[0-9]{5}$'') (WC-2 A).',
  ROAD_ADDR VARCHAR(100) NOT NULL COMMENT '창고 도로명 주소 | Warehouse Road Name Address | 출고 송장의 보내는 곳, 회수 도착지 주소 (WC-2 A). 평문. 바꾸면 데이터 변경 감사 로그에 이전·이후 값을 남긴다.',
  DETAIL_ADDR VARCHAR(100) NULL COMMENT '창고 상세 주소 | Warehouse Detail Address | 동·층·호 등. 회사 주소라 평문 (WC-2 A).',
  REPRESENTATIVE_PHONE_NUMBER_VAL VARCHAR(20) NOT NULL COMMENT '창고 대표 전화번호 | Warehouse Representative Phone Number | 송장에 찍는 보내는 사람 전화번호. 숫자와 하이픈만 (REGEXP_LIKE(REPRESENTATIVE_PHONE_NUMBER_VAL, ''^[0-9-]{8,20}$''), WC-2 A). 담당자 개인 휴대폰은 넣지 않는다.',
  CARRIER_CUSTOMER_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '택배사 고객 코드 (집화지) | Carrier Customer Code for Pickup Site | 택배사가 발송지(집화지)마다 준 고객 코드. 송장 발급 API에 넣는다. 고객 출고 가능 Y이면 필수 (CK, WC-5 A). 택배사는 1곳이다 (선행 13). [확인 필요: 택배사 계약 코드 형식·자리수]',
  CARRIER_PICKUP_BRANCH_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '택배사 집화 영업소 코드 | Carrier Pickup Branch Code | 관할 집화 영업소 (WC-5 A). [확인 필요: 택배사 계약]',
  RESPONSIBLE_ADMIN_ID BIGINT NULL COMMENT '창고 운영 담당 관리자 식별 번호 | Warehouse Responsible Administrator Identifier | 창고 운영 책임자 한 명. 재고 대사 차이·예외 알림을 받는다. 권한 범위(누가 어느 창고 작업을 하는지)는 관리자 담당 범위 매핑이 맡는다(선행 16). 상품 마스터와 같은 이름 (WC-3 A, 상품 PC-229 A). 변경 기록은 감사 로그.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  DELETED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '삭제 행위자 유형 코드 | Deleted By Actor Type Code | 논리 삭제 테이블만 (선행 결정 4).',
  DELETED_BY VARCHAR(100) NULL COMMENT '삭제 행위자 식별자 | Deleted By Actor Identifier',
  DELETED_AT DATETIME(6) NULL COMMENT '논리 삭제 일시 | Deleted At | NULL이면 삭제되지 않은 행. 조회 시 DELETED_AT IS NULL.',
  CONSTRAINT PK_SCM_WAREHOUSE PRIMARY KEY (WAREHOUSE_ID),
  CONSTRAINT CK_SCM_WAREHOUSE_WAREHOUSE_ROLE_CD CHECK (WAREHOUSE_ROLE_CD IN ('FULFILLMENT', 'STORAGE')),
  CONSTRAINT CK_SCM_WAREHOUSE_CUSTOMER_SHIPMENT_YN CHECK (CUSTOMER_SHIPMENT_YN IN ('Y', 'N')),
  CONSTRAINT CK_SCM_WAREHOUSE_USE_YN CHECK (USE_YN IN ('Y', 'N')),
  CONSTRAINT CK_SCM_WAREHOUSE_POSTAL_CODE_VAL CHECK (POSTAL_CODE_VAL REGEXP '^[0-9]{5}$'),
  CONSTRAINT CK_SCM_WAREHOUSE_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SCM_WAREHOUSE_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SCM_WAREHOUSE_DELETED_BY_TYPE_CD CHECK (DELETED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='창고 | Warehouse | 창고마다 1행. 창고 2곳의 역할(출고 센터, 보관 센터)을 DB가 알게 해 판매·확보·이동 규칙의 근거로 쓴다 (재고 IC-351 B, IC-352 B). 재고의 현재고·사은품 현재고·운영자재 현재고, 배송의 출고 요청·출고(출고 창고)와 회수 요청·회수(도착 창고)가 FK로 가리킨다 (재고 1-6 A, 배송 DC-66 A). 송장의 보내는 곳과 회수 도착지 주소, 택배사 집화 고객 코드를 이 행에서 읽는다 (WC-2 A, WC-5 A). 예: 이천 출고 센터 ICH01, 부산 보관 센터 BSN01.';

CREATE TABLE SCM_LOCATION (
  LOCATION_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '로케이션 고유 식별 번호 | Location Unique Identifier',
  WAREHOUSE_ID BIGINT NOT NULL COMMENT '창고 식별 번호 | Warehouse Identifier',
  LOCATION_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin GENERATED ALWAYS AS (CONCAT_WS('-', ZONE_CD, AISLE_CD, LEVEL_CD, BIN_CD)) STORED NOT NULL COMMENT '로케이션 코드 (생성) | Location Code (Generated) | GENERATED ALWAYS AS (CONCAT_WS(''-'', ZONE_CD, AISLE_CD, LEVEL_CD, BIN_CD)) STORED. 칸이 NULL이면 빠진다. UK에 쓰므로 STORED (MY-10 A). 창고 안에서 고유 (WC-7 A, IC-354 A). 예: A-01-03, B-12-02-1.',
  ZONE_CD VARCHAR(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '구역 코드 | Zone Code | 영문 대문자·숫자 1~5자 (REGEXP_LIKE(ZONE_CD, ''^[A-Z0-9]{1,5}$'')). 2차 실사 구역 배정에 쓴다 (WC-7 A). 예: A, R.',
  AISLE_CD VARCHAR(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '열 코드 | Aisle Code | 구역과 같은 형식 (WC-7 A). 예: 01.',
  LEVEL_CD VARCHAR(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '단 코드 | Level Code | 구역과 같은 형식 (WC-7 A). 예: 03.',
  BIN_CD VARCHAR(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '칸 코드 | Bin Code | 칸으로 나눈 선반만. NULL 허용, 값이 있으면 구역과 같은 형식 (WC-7 A). 예: 소형 잡화 선반 1.',
  LOCATION_USAGE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '로케이션 용도 코드 | Location Usage Code | 보관·피킹, 검수 대기, 보류, 불량, 반품 입고 (재고 IC-354 A). 대응하는 재고 수량 구분은 SYS_CODE의 ATTR1(재고 대사 버킷 값)이다 (WC-8 A). 현재고 대표 로케이션은 보관·피킹만 (애플리케이션 검사 + 매일 검증).',
  USE_YN CHAR(1) NOT NULL DEFAULT 'Y' COMMENT '사용 여부 | Use Flag | N이면 대표 로케이션으로 새로 지정하지 않는다 (선행 4). 대표 로케이션으로 지정된 현재고가 있으면 N으로 바꿀 수 없다(애플리케이션 검사 + 매일 검증, WC-10 A).',
  USE_STATUS_CHANGED_AT DATETIME(6) NOT NULL COMMENT '로케이션 사용 상태 변경 일시 | Location Use Status Changed At | 등록 때와 USE_YN이 실제로 바뀔 때만 기록한다 (WC-10 A).',
  LOCATION_STOP_REASON_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '로케이션 사용 중지 사유 코드 | Location Stop Reason Code | USE_YN = N일 때만 값, Y이면 NULL (CHECK). 다시 쓰면 비운다 (WC-10 A).',
  LOCATION_STOP_REASON_CN VARCHAR(334) NULL COMMENT '로케이션 사용 중지 상세 사유 | Location Stop Reason Content | 사유가 OTHER면 필수 (CHECK). 다시 쓰면 비운다 (WC-10 A). 예: 12월 실사 뒤 C 구역 선반 교체.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  DELETED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '삭제 행위자 유형 코드 | Deleted By Actor Type Code | 논리 삭제 테이블만 (선행 결정 4).',
  DELETED_BY VARCHAR(100) NULL COMMENT '삭제 행위자 식별자 | Deleted By Actor Identifier',
  DELETED_AT DATETIME(6) NULL COMMENT '논리 삭제 일시 | Deleted At | NULL이면 삭제되지 않은 행. 조회 시 DELETED_AT IS NULL.',
  CONSTRAINT PK_SCM_LOCATION PRIMARY KEY (LOCATION_ID),
  CONSTRAINT CK_SCM_LOCATION_LOCATION_USAGE_CD CHECK (LOCATION_USAGE_CD IN ('STORAGE_PICKING', 'INSPECTION_PENDING', 'HOLD', 'DEFECTIVE', 'RETURN_RECEIVING')),
  CONSTRAINT CK_SCM_LOCATION_USE_YN CHECK (USE_YN IN ('Y', 'N')),
  CONSTRAINT CK_SCM_LOCATION_LOCATION_STOP_REASON_CD CHECK (LOCATION_STOP_REASON_CD IN ('RACK_REMOVED', 'LAYOUT_CHANGED', 'DAMAGED_REPAIR', 'OTHER')),
  CONSTRAINT CK_SCM_LOCATION_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SCM_LOCATION_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SCM_LOCATION_DELETED_BY_TYPE_CD CHECK (DELETED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='로케이션 (창고 안 선반 위치) | Warehouse Location | (창고, 로케이션 코드)마다 1행 (재고 IC-354 A). 1차에 재고가 로케이션에서 쓰는 것은 "어느 창고의, 어떤 용도 선반인가"뿐이다. 현재고의 대표 로케이션이 FK로 가리킨다 (재고 IC-353 재확인 A). 구역·열·단·칸을 따로 입력하고 로케이션 코드는 그 값으로 만드는 생성 컬럼이다 (WC-7 A). 용도는 2차 INV·WMS 대사 때 재고 수량 구분과 짝을 맞춘다 (WC-8 A). 피킹 순번·적치 한도 같은 물리 속성과 (로케이션, 품목, 입고 차수)별 수량은 2차 WMS 본 설계에서 정한다 (WC-9 C). 예: 이천 A-01-03 보관·피킹, Q-01-01 검수 대기, D-01-01 불량, R-01-01 반품 입고.';

-- FK (같은 도메인·앞 도메인 부모)
ALTER TABLE SCM_WAREHOUSE ADD CONSTRAINT FK_SCM_WAREHOUSE_RESPONSIBLE_ADMIN_ID FOREIGN KEY (RESPONSIBLE_ADMIN_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SCM_LOCATION ADD CONSTRAINT FK_SCM_LOCATION_WAREHOUSE_ID FOREIGN KEY (WAREHOUSE_ID) REFERENCES SCM_WAREHOUSE (WAREHOUSE_ID);
