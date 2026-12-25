# WMS(창고·입출고 작업) 도메인 테이블·컬럼 정의 (제안, 확정 전). 1차는 창고·로케이션 마스터 2개만 (1차 전제 "WMS 없음, 창고·로케이션 마스터만 최소 설계").
# 2026-12-12 WC-129~WC-194: 4차 창고 본 설계 19개 테이블은 core.py (로트, 선반 재고, 입고·검수, 피킹·포장, 선반 이동, 실사, 처분, 세트 가공).
# 근거: 재고 IC-351 B~IC-372 A(창고 2곳), IC-381 A(정의를 WMS로 넘김), 배송 DC-66 A, WMS 컬럼 검토 WC-1~WC-12 (2026-12-05). 테이블 이름은 후보다.
# 2026-12-12 WC-101~WC-128: 사은품 품목 마스터(2차)·운영자재 품목 마스터(4차, 차수-6 A) 2개(`SCM_FREEBIE_ITEM`, `SCM_SUPPLY_ITEM`, 재고 IC-40 B·상품 M-12 C가 창고로 넘긴 마스터). 정산이 WC-14~WC-52를 쓰는 중이라 WC-101부터 (WC-101 A).
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
ADM = '`SYS_ADMIN_USER`'  # PK `ADMIN_USER_ID` (관리자 AD-1 A, 질문 1 A 2026-12-07, WC-13 반영 칸)

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def cd(p, ko, en, null='N', desc='', n=20, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

# =========================================================== 1. 창고
table(t='SCM_WAREHOUSE', ko='창고', en='Warehouse',
 desc='창고마다 1행. 창고 2곳의 역할(출고 센터, 보관 센터)을 DB가 알게 해 판매·확보·이동 규칙의 근거로 쓴다 (재고 IC-351 B, IC-352 B). '
      '재고의 현재고·사은품 현재고·운영자재 현재고, 배송의 출고 요청·출고(출고 창고)와 회수 요청·회수(도착 창고)가 FK로 가리킨다 (재고 1-6 A, 배송 DC-66 A). '
      '송장의 보내는 곳과 회수 도착지 주소, 택배사 집화 고객 코드를 이 행에서 읽는다 (WC-2 A, WC-5 A). 예: 이천 출고 센터 `ICH01`, 부산 보관 센터 `BSN01`.',
 basis='재고 1-6 A, IC-351 B, IC-352 B, IC-368 A, IC-381 A, 배송 DC-66 A, WC-1 A~WC-6 A, WC-11 A, WC-12 A, 선행 4(마스터 논리 삭제)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4). 현재고·출고 요청이 가리키는 창고는 지우지 않고 사용 여부 N으로 멈춘다(WC-6 A). 지우기 전 창고 코드를 `SYS_RETIRED_KEY`(유형 `WAREHOUSE_CD`, 시스템 SY-14 A)로 옮긴다 (WC-1 A)',
 part='없음 (2행)', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('WAREHOUSE_ID','창고 ID','Warehouse Unique Identifier',ID,'N','','PK',''),
  ('WAREHOUSE_CD','창고 코드','Warehouse Code','VARCHAR(10)','N','','UK, CK (형식)',
   '업무에서 부르는 창고 코드. 영문 대문자 3자 + 숫자 2자 (CK `REGEXP_LIKE(WAREHOUSE_CD, \'^[A-Z]{3}[0-9]{2}$\')`). 로케이션 라벨의 앞부분이 된다. 재사용하지 않고, 지우기 전 `SYS_RETIRED_KEY`(유형 `WAREHOUSE_CD`, 시스템 SY-14 A)로 옮긴다 (WC-1 A, 선행 4). 예: `ICH01` 이천, `BSN01` 부산.'),
  ('WAREHOUSE_NM','창고명','Warehouse Name','VARCHAR(34)','N','','','관리자 화면에 보이는 이름. 예: 이천 출고 센터.'),
 ]),
 ('역할·사용', [
  cd('WAREHOUSE_ROLE_CD','창고 역할 코드','Warehouse Role Code',desc='출고 센터 / 보관 센터 (재고 IC-351 B). 사용 중인 출고 센터는 1곳 (함수 UK, IC-368 A, MY-8 A). 확보는 출고 센터 행부터 보므로(IC-356 A) 출고 센터를 늘리려면 이 UK와 확보 순서, 당일 출고 마감 시각의 위치(WC-4 A)를 다시 정한다.'),
  yn('CUSTOMER_SHIPMENT_YN','고객 출고 가능 여부','Customer Shipment Allowed Flag','N','Y이면 이 창고에서 고객 출고 요청을 처리한다. 보관 센터는 N (CK, 재고 IC-351 B). Y이면 택배사 고객 코드 필수 (CK, WC-5 A).'),
  yn('USE_YN','사용 여부','Use Flag','Y',
     'N으로 바꾸려면 이 창고의 모든 현재고·사은품 현재고·운영자재 현재고의 실물·예약·할당이 0이고, 진행 중인 확보·입고 예정·출고 요청·회수가 없어야 한다(애플리케이션 검사, 창고 행을 `FOR UPDATE`로 잠근 트랜잭션). '
     'N이면 새 현재고 행, 입고 예정, 출고 요청을 만들 수 없다. 출고 센터 교체는 한 트랜잭션에서 옛 센터 N → 새 센터 Y (WC-6 A).'),
  ('USE_STATUS_CHANGED_AT','사용 상태 변경 일시','Warehouse Use Status Changed At',TS,'N','','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다. 주소만 고쳐 `UPDATED_AT`이 바뀌어도 그대로다. 지난 중지·재개는 데이터 변경 감사 로그에서 찾는다 (WC-6 A, 상품 PC-213 A와 같은 방식).'),
 ]),
 ('주소·연락처', [
  ('WAYBILL_DISPLAY_NM','운송장 표시명','Waybill Sender Display Name','VARCHAR(34)','N','',
   '','출고 송장의 보내는 사람 이름. 회수 접수의 받는 사람 이름으로도 쓴다 (WC-2 A). 예: ○○몰 이천센터. 회사 정보라 평문이다(선행 5 암호화 대상 아님).'),
  ('POSTAL_CODE_VAL','우편번호','Warehouse Postal Code','VARCHAR(5)','N','','CK (숫자 5자리)','`REGEXP_LIKE(POSTAL_CODE_VAL, \'^[0-9]{5}$\')` (WC-2 A).'),
  ('ROAD_ADDR','도로명 주소','Warehouse Road Name Address','VARCHAR(100)','N','','','출고 송장의 보내는 곳, 회수 도착지 주소 (WC-2 A). 평문. 바꾸면 데이터 변경 감사 로그에 이전·이후 값을 남긴다.'),
  ('DETAIL_ADDR','상세 주소','Warehouse Detail Address','VARCHAR(100)','Y','','','동·층·호 등. 회사 주소라 평문 (WC-2 A).'),
  ('REPRESENTATIVE_PHONE_NO','대표 전화번호','Warehouse Representative Phone Number','VARCHAR(20)','N','','CK (형식)',
   '송장에 찍는 보내는 사람 전화번호. 숫자와 하이픈만 (`REGEXP_LIKE(REPRESENTATIVE_PHONE_NO, \'^[0-9-]{8,20}$\')`, WC-2 A). 담당자 개인 휴대폰은 넣지 않는다.'),
 ]),
 ('택배 집화', [
  ('COURIER_CUSTOMER_CD','택배사 고객 코드','Carrier Customer Code for Pickup Site','VARCHAR(30)','Y','','',
   '택배사가 발송지(집화지)마다 준 고객 코드. 송장 발급 API에 넣는다. 고객 출고 가능 Y이면 필수 (CK, WC-5 A). 택배사는 1곳이다 (선행 13). [확인 필요: 택배사 계약 코드 형식·자리수]'),
  ('COURIER_PICKUP_BRANCH_CD','택배사 집화 영업소 코드','Carrier Pickup Branch Code','VARCHAR(30)','Y','','','관할 집화 영업소 (WC-5 A). [확인 필요: 택배사 계약]'),
 ]),
 ('담당', [
  ('RESPONSIBLE_ADMIN_USER_ID','창고 담당 관리자 ID','Warehouse Responsible Administrator Identifier',ID,'Y','',f'FK → {ADM}',
   '창고 운영 책임자 한 명. 재고 대사 차이·예외 알림을 받는다. 권한 범위(누가 어느 창고 작업을 하는지)는 관리자 담당 범위 매핑이 맡는다(선행 16). 상품 마스터와 같은 이름 (WC-3 A, 상품 PC-229 A). 변경 기록은 감사 로그.'),
 ]),
 ],
 idx=['UK `UK_SCM_WAREHOUSE_WAREHOUSE_CD` (`WAREHOUSE_CD`) (재사용 금지, WC-1 A)',
      'UK 함수 인덱스: `UK_SCM_WAREHOUSE_ACTIVE_FULFILLMENT` `((CASE WHEN WAREHOUSE_ROLE_CD = \'FULFILLMENT\' AND USE_YN = \'Y\' AND DELETED_AT IS NULL THEN 1 END))` (사용 중인 출고 센터 1곳, 재고 IC-351 B, IC-368 A, MY-8 A)',
      'IX `IX_SCM_WAREHOUSE_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)'],
 check=['창고 역할이 보관 센터이면 `CUSTOMER_SHIPMENT_YN = \'N\'` (재고 IC-351 B)',
        '`CUSTOMER_SHIPMENT_YN = \'Y\'`이면 `COURIER_CUSTOMER_CD IS NOT NULL` (WC-5 A). 고객 출고가 N이면 NULL이어도 된다 (창고 이동 박스를 택배로 보내면 채움)'])

# =========================================================== 2. 로케이션
table(t='SCM_WAREHOUSE_LOCATION', ko='창고 로케이션 (창고 안 보관·작업 위치)', en='Warehouse Location',
 desc='(창고, 로케이션 코드)마다 1행 (재고 IC-354 A). 1차에 재고가 로케이션에서 쓰는 것은 "어느 창고의, 어떤 용도 선반인가"뿐이다. 현재고의 대표 로케이션이 FK로 가리킨다 (재고 IC-353 재확인 A). '
      '구역·열·단·칸을 따로 입력하고 로케이션 코드는 그 값으로 만드는 생성 컬럼이다 (WC-7 A). 용도는 4차 INV·WMS 대사 때 재고 수량 구분과 짝을 맞춘다 (WC-8 A). '
      '피킹 순번·적치 한도 같은 물리 속성과 (로케이션, 품목, 입고 차수)별 수량은 4차 WMS 본 설계에서 정한다 (WC-9 C). 예: 이천 `A-01-03` 보관·피킹, `Q-01-01` 검수 대기, `D-01-01` 불량, `R-01-01` 반품 입고.',
 basis='재고 1-1 A, IC-353 재확인 A, IC-354 A, IC-357 C, IC-381 A, WC-7 A~WC-12 A, 선행 4(마스터 논리 삭제)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4). 현재고 대표 로케이션이 가리키는 로케이션은 지우지 않고, 사용 중지도 대표 지정을 먼저 바꾼 뒤에만 한다 (WC-10 A). 같은 창고에서 로케이션 코드는 재사용하지 않는다',
 part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('WAREHOUSE_LOCATION_ID','창고 로케이션 ID','Location Unique Identifier',ID,'N','','PK',''),
  fk('WAREHOUSE_ID','창고 ID','Warehouse Identifier','SCM_WAREHOUSE','N','UK',''),
  ('LOCATION_CD','로케이션 코드','Location Code (Generated)','VARCHAR(30)','N','','생성 컬럼 (STORED), UK',
   '`GENERATED ALWAYS AS (CONCAT_WS(\'-\', ZONE_CD, AISLE_CD, LEVEL_CD, BIN_CD)) STORED`. 칸이 NULL이면 빠진다. UK에 쓰므로 `STORED` (MY-10 A). 창고 안에서 고유 (WC-7 A, IC-354 A). 예: `A-01-03`, `B-12-02-1`.'),
 ]),
 ('위치 구성', [
  ('ZONE_CD','구역 코드','Zone Code','VARCHAR(5)','N','','CK (형식)','영문 대문자·숫자 1~5자 (`REGEXP_LIKE(ZONE_CD, \'^[A-Z0-9]{1,5}$\')`). 4차 실사 구역 배정에 쓴다 (WC-7 A). 예: `A`, `R`.'),
  ('AISLE_CD','열 코드','Aisle Code','VARCHAR(5)','N','','CK (형식)','구역과 같은 형식 (WC-7 A). 예: `01`.'),
  ('LEVEL_CD','단 코드','Level Code','VARCHAR(5)','N','','CK (형식)','구역과 같은 형식 (WC-7 A). 예: `03`.'),
  ('BIN_CD','칸 코드','Bin Code','VARCHAR(5)','Y','','CK (형식)','칸으로 나눈 선반만. NULL 허용, 값이 있으면 구역과 같은 형식 (WC-7 A). 예: 소형 잡화 선반 `1`.'),
 ]),
 ('용도·사용', [
  cd('LOCATION_USAGE_CD','로케이션 용도 코드','Location Usage Code',desc='보관·피킹, 검수 대기, 보류, 불량, 반품 입고 (재고 IC-354 A). 대응하는 재고 수량 구분은 `SYS_CODE`의 `ATTR1`(재고 대사 버킷 값)이다 (WC-8 A). 현재고 대표 로케이션은 보관·피킹만 (애플리케이션 검사 + 매일 검증).'),
  yn('USE_YN','사용 여부','Use Flag','Y','N이면 대표 로케이션으로 새로 지정하지 않는다 (선행 4). 대표 로케이션으로 지정된 현재고가 있으면 N으로 바꿀 수 없다(애플리케이션 검사 + 매일 검증, WC-10 A).'),
  ('USE_STATUS_CHANGED_AT','사용 상태 변경 일시','Location Use Status Changed At',TS,'N','','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다 (WC-10 A).'),
  cd('LOCATION_STOP_REASON_CD','사용 중지 사유 코드','Location Stop Reason Code','Y','`USE_YN = N`일 때만 값, Y이면 NULL (CHECK). 다시 쓰면 비운다 (WC-10 A).', n=30),
  ('LOCATION_STOP_REASON_CN','사용 중지 상세 사유','Location Stop Reason Content','VARCHAR(334)','Y','','','사유가 `OTHER`면 필수 (CHECK). 다시 쓰면 비운다 (WC-10 A). 예: 12월 실사 뒤 C 구역 선반 교체.'),
 ]),
 ],
 idx=['UK `UK_SCM_WAREHOUSE_LOCATION_WAREHOUSE_ID_LOCATION_CD` (`WAREHOUSE_ID`, `LOCATION_CD`) (창고 FK 인덱스를 겸함, 재고 IC-354 A, WC-7 A)',
      '여러 행 조건 (애플리케이션 검사 + 매일 검증 배치): 현재고 대표 로케이션은 그 현재고와 같은 창고의, 보관·피킹 용도의, 사용 중이고 지우지 않은 로케이션 (재고 IC-354 A). 대표 로케이션으로 쓰이는 로케이션은 사용 중지하지 않는다 (WC-10 A)'],
 check=['`USE_YN = \'N\'`이면 `LOCATION_STOP_REASON_CD IS NOT NULL`, `USE_YN = \'Y\'`이면 중지 사유 코드와 상세 사유 모두 NULL (WC-10 A)',
        '`LOCATION_STOP_REASON_CD = \'OTHER\'`이면 `LOCATION_STOP_REASON_CN IS NOT NULL` (WC-10 A)'])

# =========================================================== 3. 사은품 품목 마스터 (2차, WC-101~WC-128)
_VND = 'SYS_EXTERNAL_VENDOR'
def _usecols(t):  # 사용 상태 그룹 (WC-123 A, 상품 브랜드·컬러 PC-227 A·PC-250 A와 같은 방식)
    return ('사용 상태', [
  yn('USE_YN','사용 여부','Use Flag','N',
     '**새로 쓸 수 있는 품목인지.** 새 행은 N(준비 중)이다. N이면 새 사은품 행사 연결, 새 창고 현재고 행, 새 주문 사은품을 막는다(애플리케이션 검사). 이미 잡힌 예약·출고·누락 재발송·운영자재 사용 원장은 막지 않는다. '
     '창고별로 지금 줄지는 재고 현재고의 운영 상태가 맡는다 (WC-123 A, 재고 IC-382 A). ' + t),
  ('USE_STATUS_CHANGED_AT','사용 상태 변경 일시','Use Status Changed At',TS,'N','CURRENT_TIMESTAMP(6)','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다. 바꾼 관리자와 이전 값은 데이터 변경 로그에 남는다 (WC-123 A, WC-126 A).'),
  cd('ITEM_STOP_REASON_CD','품목 사용 중지 사유 코드','Item Stop Reason Code','Y',
     '`USE_YN = N`이면 NOT NULL, Y이면 NULL (CHECK). 새 행은 준비 중 `PREPARING`. 두 마스터가 한 그룹을 같이 쓴다 (WC-123 A).', n=30),
  ('ITEM_STOP_REASON_CN','품목 사용 중지 상세 사유','Item Stop Reason Content','VARCHAR(334)','Y','','CK (테이블 수준)','사유가 `OTHER`면 필수 (CHECK). 다시 쓰면 비운다. 예: "협력사 생산 중단으로 파우치로 교체".'),
 ])
table(t='SCM_FREEBIE_ITEM', ko='사은품 품목 마스터', en='Free Gift Item Master',
 desc='고객에게 증정하는 비판매 품목(사은품) 1종에 1행 (상품 M-12 C, 재고 IC-40 B, WC-102 A). 컬러·사이즈가 다르면 다른 품목이다(1행 = 실물 1종, WC-106 A). '
      '재고 사은품 현재고·주문 부가 정보·배송 출고 요청 상품·회수 요청 상품·프로모션 사은품 행사가 이 행을 가리킨다(FK는 2차, WC-125 A). '
      '고객에게 보이는 이름·짧은 설명·대표 이미지와 고지 가액을 갖고, 창고별 수량과 증정 운영 상태는 재고 사은품 현재고가 맡는다 (WC-107 A~WC-109 A, WC-111 A, 재고 IC-382 A). '
      '예: 901 `FG0001` 브랜드 로고 에코백(15,000원 상당), 902 `FG0002` 파우치(대체 사은품).',
 basis='상품 M-12 C, 재고 IC-40 B, IC-382 A, 주문 OC-340 A, 클레임 CL-20 A, 프로모션 PM-22 A·PM-29 A·PM-43 A, WC-101 A~WC-128 A, WC-195 A, WC-196 A, 선행 4(마스터 논리 삭제)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4, WC-124 A). 재고 사은품 현재고·주문 부가 정보·프로모션 정책·배송 요청 상품이 가리키면 삭제를 거부하고 사용 중지만 한다(애플리케이션 검사). 지우기 전 품목 코드를 `SYS_RETIRED_KEY`(유형 `FREEBIE_ITEM_CD`)로 옮긴다 (WC-104 A)',
 part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('FREEBIE_ITEM_ID','사은품 품목 고유 식별 번호','Free Gift Item Unique Identifier',ID,'N','','PK',
   '재고 사은품 현재고, 주문 부가 정보, 배송 출고 요청 상품·회수 요청 상품, 프로모션 할인 정책의 사은품·대체 사은품이 이 ID를 가리킨다 (FK 제약은 2차, WC-125 A).'),
  ('FREEBIE_ITEM_CD','사은품 품목 코드','Free Gift Item Code','VARCHAR(10)','N','','UK, CK (형식)',
   '사람이 읽는 코드. `FG` + 순번 4자리 (CK `REGEXP_LIKE(FREEBIE_ITEM_CD, \'^FG[0-9]{4}$\')`). 서버가 지금 최대 + 1로 매기고 UK에 걸리면 다시 매긴다. 재사용하지 않고, 지우기 전 `SYS_RETIRED_KEY`(유형 `FREEBIE_ITEM_CD`)로 옮긴다 (WC-104 A). 예: `FG0001`.'),
  ('FREEBIE_ITEM_NM','사은품 관리 이름','Free Gift Item Administrative Name','VARCHAR(34)','N','','',
   '창고·관리자 화면에서 구분하는 이름 (WC-107 A). 고객에게는 보이지 않는다. 예: 에코백 아이보리 26SS 2차 입고분.'),
  ('BARCODE_VAL','사은품 바코드','Free Gift Barcode','VARCHAR(20)','Y','','UK',
   '포장 확인 스캔에 쓴다(배송 DC-155). 업체 바코드를 그대로 쓸 수 있게 형식 CHECK는 걸지 않고 애플리케이션이 검사한다(상품 IM-185 A와 같은 방식). 없으면 NULL, 값이 있으면 UK (WC-105 A).'),
 ]),
 ('고객 표시', [
  ('DISPLAY_NM','사은품 고객 표시 이름','Free Gift Display Name','VARCHAR(34)','N','','',
   '주문서·주문 상세·출고 안내·행사 화면에 보이는 이름. 행사가 끝난 뒤에도 주문 상세에 보인다 (WC-107 A). 바꾸면 데이터 변경 로그 (WC-126 A). 예: 브랜드 로고 에코백.'),
  ('DISPLAY_DESC','사은품 짧은 설명','Free Gift Short Description','VARCHAR(167)','Y','','',
   '품목 자체의 정보 한 줄(소재·크기 등). 지급 조건·유의 사항은 프로모션 정책 `NOTICE_DESC`가 맡는다 (WC-108 A, PM-43 A). 소재·크기·제조국을 따로 칸으로 두지 않는다. 상품정보 고시는 판매하는 상품에 적용되고(정보제공 고시 Ⅱ-1), 사은품 행사 표시는 부당한 표시·광고 고시 16이 맡는다 (WC-110 A, WC-195 A, 프로모션 PM-43 A). 예: 면 100%, 38 × 42cm.'),
  ('IMAGE_URL','사은품 대표 이미지 경로','Free Gift Representative Image URL','VARCHAR(500)','Y','','',
   '행사 배너·주문서 사은품 줄에 쓰는 사진 1장의 저장 경로. 바꾸면 덮어쓰고 이전 값은 데이터 변경 로그에 남는다 (WC-109 A, WC-126 A). 상품 미디어 테이블은 쓰지 않는다.'),
 ]),
 ('안전 인증', [
  ('KC_CERTIFICATION_NO','사은품 KC 인증번호','Free Gift KC Certification Number','VARCHAR(30)','Y','','',
   '전기용품·생활용품(전기용품 및 생활용품 안전관리법)이나 어린이제품(어린이제품 안전 특별법) 인증 대상인 사은품을 사 올 때 확인한 인증번호·신고번호. 인증은 제조·수입업자가 받는다. '
   '대상 품목이면 사용 여부를 Y로 바꿀 때 필수인지 애플리케이션이 검사한다. 대상인지는 관리자가 판단하고, 무상 증정이 법령상 "유통"(판매·대여)에 들어가는지는 [확인 필요: 법무] (WC-196 A). 바꾸면 데이터 변경 로그. 예: USB 미니 선풍기 `XU100123-26001`.'),
 ]),
 ('가액', [
  ('FREEBIE_VALUE_AMT','사은품 고지 가액','Free Gift Notified Value Amount','DECIMAL(15,0)','N','','CK (>= 0)',
   '**고객에게 "○○원 상당"으로 알린 1개 가액.** 매입 원가가 아니다 (WC-111 A). 주문 생성 때 주문 부가 정보 `FREEBIE_UNIT_VALUE_AMT`로 복사하고(주문 OC-340 A), 클레임 사은품 미반환 차감은 그 사본으로 계산하며(CL-20 A), '
   '프로모션은 사은품이 겹치면 이 값이 큰 것을 준다(PM-22 A). 0 이상, 0이면 미반환 차감 0원, 기본값 없음 (WC-113 A). 바꾸면 덮어쓰고 이전·이후 값은 데이터 변경 로그 (WC-112 A, WC-126 A). 예: 15000.'),
 ]),
 ('공급', [
  fk('DEFAULT_VENDOR_ID','기본 공급처 외부 업체 식별 번호','Default Supplier External Vendor Identifier',_VND,'Y','',
     '보통 사 오는 업체 (WC-118 A). 외부 업체 유형은 비판매 품목 공급처 `NON_SALE_ITEM_SUPPLIER`(WC-119 A). 매입 단가는 두지 않는다(WC-120 A). 생산·소싱 생산 협력사(유형 `PRODUCTION_SUPPLIER`) 중 부자재 역할이 Y인 업체도 가리킬 수 있다. 유형 조건은 앱 검사 + 매일 검증 (생산·소싱 WC-207 A). 예: 가나굿즈.'),
 ]),
 _usecols('예: 머그컵 903은 가액·사진이 정해지기 전이라 N(준비 중).'),
 ],
 idx=['UK `UK_SCM_FREEBIE_ITEM_FREEBIE_ITEM_CD` (`FREEBIE_ITEM_CD`) (재사용 금지, WC-104 A)',
      'UK `UK_SCM_FREEBIE_ITEM_BARCODE_VAL` (`BARCODE_VAL`) (NULL 여러 개 허용, WC-105 A)',
      'IX `IX_SCM_FREEBIE_ITEM_DEFAULT_VENDOR_ID` (`DEFAULT_VENDOR_ID`, FK, WC-118 A)',
      '여러 행 조건 (애플리케이션 검사): 사용 여부 N인 품목은 새 사은품 행사(`PRM_DISCOUNT_POLICY.FREEBIE_ITEM_ID`·`SUBSTITUTE_FREEBIE_ITEM_ID`), 새 재고 사은품 현재고 행, 새 주문 사은품에 쓰지 않는다. 가리키는 행이 있으면 삭제하지 않는다 (WC-123 A, WC-124 A)'],
 check=['`USE_YN = \'N\'`이면 `ITEM_STOP_REASON_CD IS NOT NULL`, `USE_YN = \'Y\'`이면 중지 사유 코드와 상세 사유 모두 NULL (WC-123 A)',
        '`ITEM_STOP_REASON_CD = \'OTHER\'`이면 `ITEM_STOP_REASON_CN IS NOT NULL` (WC-123 A). 사유가 NULL이면 조건이 거짓이라 통과한다',
        '`FREEBIE_VALUE_AMT >= 0` (WC-113 A)'])

# =========================================================== 4. 운영자재 품목 마스터 (4차, 차수-6 A, WC-101~WC-128)
table(t='SCM_SUPPLY_ITEM', ko='운영자재 품목 마스터 (포장재·수선 부자재)', en='Operating Supply Item Master',
 desc='창고가 쓰는 포장재(택배 박스·폴리백·완충재·테이프·라벨)와 수선 부자재(단추·실·지퍼) 1종에 1행 (재고 IC-40 B, WC-102 A). 고객에게 보이지 않는다. '
      '재고 운영자재 현재고가 이 행을 가리킨다(FK는 4차, WC-125 A). 종류의 대분류(`ATTR1`)로 운영자재 원장 사유(포장재 사용·수선 사용)를 맞게 고르는지 검사하고(WC-114 A), '
      '박스는 박스 규격으로 운송장 박스 수와 하루 포장재 사용량을 잇는다 (WC-116 A, 재고 T-7 A, 배송 DC-178 A). 특정 스타일 전용 부자재도 스타일과 잇지 않는다 (WC-117 A). '
      '예: 701 `SP0001` 택배 박스(소), 702 `SP0002` 택배 박스(중), 711 `SP0011` 코트 단추.',
 basis='재고 IC-40 B, IC-46 A, IC-495 A, IC-511 A, T-7 A, 배송 DC-178 A, WC-101 A~WC-128 A, 선행 4(마스터 논리 삭제)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4, WC-124 A). 재고 운영자재 현재고가 가리키면 삭제를 거부하고 사용 중지만 한다(애플리케이션 검사). 지우기 전 품목 코드를 `SYS_RETIRED_KEY`(유형 `SUPPLY_ITEM_CD`)로 옮긴다 (WC-104 A)',
 part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('SUPPLY_ITEM_ID','운영자재 품목 고유 식별 번호','Operating Supply Item Unique Identifier',ID,'N','','PK','재고 운영자재 현재고가 이 ID를 가리킨다 (FK 제약은 4차, WC-125 A).'),
  ('SUPPLY_ITEM_CD','운영자재 품목 코드','Operating Supply Item Code','VARCHAR(10)','N','','UK, CK (형식)',
   '`SP` + 순번 4자리 (CK `REGEXP_LIKE(SUPPLY_ITEM_CD, \'^SP[0-9]{4}$\')`). 매기는 방식·재사용 금지는 사은품 품목 코드와 같다(유형 `SUPPLY_ITEM_CD`, WC-104 A). 예: `SP0001`.'),
  ('SUPPLY_ITEM_NM','운영자재 이름','Operating Supply Item Name','VARCHAR(34)','N','','','이름 1개 (WC-107 A). 전용 부자재는 이름·설명에 적는다 (WC-117 A). 예: 택배 박스(소), 울 코트 MS26OTS001 뿔 단추.'),
 ]),
 ('종류·단위', [
  cd('SUPPLY_ITEM_TYPE_CD','운영자재 종류 코드','Operating Supply Item Type Code',
     desc='박스·폴리백·완충재·테이프·라벨(포장재)과 단추·실·지퍼·기타 부자재(수선 부자재). `SYS_CODE`의 `ATTR1`이 대분류 `PACKAGING`·`REPAIR_MATERIAL`이다. '
          '운영자재 원장 사유가 포장재 사용이면 포장재, 수선 사용이면 수선 부자재여야 한다(애플리케이션 검사 + 매일 검증, WC-114 A). 값은 [제안]이고 Flyway로 늘린다.', n=30),
  cd('STOCK_UNIT_CD','재고 단위 코드','Stock Unit Code',desc='재고 현재고·원장의 수량 단위. 개·롤·장, 정수만 (재고 수량 `INT`, IC-495 A, WC-115 A). 예: 실은 롤.'),
  ('INBOUND_PACK_QTY','입고 묶음 수량','Inbound Pack Quantity','INT','Y','','CK (>= 1)',
   '입고 묶음 1개에 든 재고 단위 수. 입고 화면이 "묶음 3 = 300개"처럼 계산을 돕는 참고값이고, 재고·원장은 재고 단위로만 센다 (WC-115 A). 예: 택배 박스 100.'),
 ]),
 ('포장재 박스', [
  ('BOX_SIZE_CD','박스 규격 코드','Box Size Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)',
   '종류가 박스 `BOX`이면 필수, 아니면 NULL (CHECK). 운송장이 실제 쓴 박스 규격(`DLV_SHIPMENT_WAYBILL.BOX_SIZE_CD`, 배송 DC-178 A)과 같은 공유 그룹 `BOX_SIZE`를 쓴다(소유 `SYS`, 상품 PC-327 A). '
   '사용 중인 품목 중 같은 규격은 하나(함수 UK)라, 하루 포장재 사용량은 그날 운송장의 규격별 수로 이 품목에서 뺀다 (WC-116 A, 재고 T-7 A). 박스를 바꿀 때는 옛 품목을 사용 중지한 뒤 새 품목을 연다. 예: 701 소, 702 중.'),
 ]),
 ('공급', [
  fk('DEFAULT_VENDOR_ID','기본 공급처 외부 업체 식별 번호','Default Supplier External Vendor Identifier',_VND,'Y','',
     '사은품 품목 마스터와 같다 (WC-118 A, WC-119 A, WC-120 A). 예: 다라포장.'),
 ]),
 _usecols('예: 지난 시즌 전용 박스는 운영 종료 `OPERATION_ENDED`로 N.'),
 ],
 idx=['UK `UK_SCM_SUPPLY_ITEM_SUPPLY_ITEM_CD` (`SUPPLY_ITEM_CD`) (재사용 금지, WC-104 A)',
      'UK 함수 인덱스: `UK_SCM_SUPPLY_ITEM_ACTIVE_BOX_SIZE` `((CASE WHEN USE_YN = \'Y\' AND DELETED_AT IS NULL THEN BOX_SIZE_CD END))` (사용 중인 박스 품목은 규격마다 하나, WC-116 A, MY-8 A)',
      'IX `IX_SCM_SUPPLY_ITEM_DEFAULT_VENDOR_ID` (`DEFAULT_VENDOR_ID`, FK, WC-118 A)',
      '여러 행 조건 (애플리케이션 검사 + 매일 검증 배치): 운영자재 원장의 포장재 사용 행은 종류 대분류가 `PACKAGING`, 수선 사용 행은 `REPAIR_MATERIAL`인 품목만 (WC-114 A). 사용 여부 N인 품목은 새 운영자재 현재고 행에 쓰지 않는다 (WC-123 A)'],
 check=['`SUPPLY_ITEM_TYPE_CD = \'BOX\'`이면 `BOX_SIZE_CD IS NOT NULL`, 아니면 `BOX_SIZE_CD IS NULL` (WC-116 A)',
        '`USE_YN = \'N\'`이면 `ITEM_STOP_REASON_CD IS NOT NULL`, `USE_YN = \'Y\'`이면 중지 사유 코드와 상세 사유 모두 NULL (WC-123 A)',
        '`ITEM_STOP_REASON_CD = \'OTHER\'`이면 `ITEM_STOP_REASON_CN IS NOT NULL` (WC-123 A)'])

TABLE_GROUPS = [
 ('창고·로케이션', ['SCM_WAREHOUSE', 'SCM_WAREHOUSE_LOCATION']),
 ('사은품·운영자재 품목', ['SCM_FREEBIE_ITEM', 'SCM_SUPPLY_ITEM']),  # 사은품 2차, 운영자재 4차 (WC-102 A, 차수-6 A)
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

CODES = {
 'WAREHOUSE_ROLE_CD': vals(
   ('FULFILLMENT','출고 센터','Fulfillment Center','고객 출고·반품 입고를 맡는 창고. 사용 중인 출고 센터는 1곳 (재고 IC-351 B, IC-368 A)'),
   ('STORAGE','보관 센터','Storage Center','생산 입고분·시즌 오프 재고를 보관하고 출고 센터로 이동만 함. 고객 출고 없음 (재고 IC-351 B)')),
 'LOCATION_USAGE_CD': vals(
   ('STORAGE_PICKING','보관·피킹','Storage and Picking','정상품 보관·피킹 선반. 현재고 대표 로케이션은 이 용도만 (재고 IC-354 A). `ATTR1` = `NORMAL` (WC-8 A)'),
   ('INSPECTION_PENDING','검수 대기','Inspection Pending','입고 검수 대기 구역(1차는 창고 이동 도착분). `ATTR1` = `INSPECTION_PENDING` (WC-8 A)'),
   ('HOLD','보류','Hold','품질 확인 보류 구역 (보류는 재고 2차). `ATTR1` = `HOLD` (WC-8 A)'),
   ('DEFECTIVE','불량','Defective','불량품 구역. `ATTR1` = `DEFECTIVE` (WC-8 A)'),
   ('RETURN_RECEIVING','반품 입고','Return Receiving','반품 회수품을 받는 구역 (반품 입고는 재고 2차). 검수 전이라 `ATTR1` = `INSPECTION_PENDING` (WC-8 A)')),
 'LOCATION_STOP_REASON_CD': vals(
   ('RACK_REMOVED','선반 철거','Rack Removed','선반을 없앰 (WC-10 A)'),
   ('LAYOUT_CHANGED','구역 재배치','Layout Changed','구역·동선을 바꿔 이 위치를 쓰지 않음'),
   ('DAMAGED_REPAIR','파손·수리','Damaged or Under Repair','선반 파손·수리 중. 수리 뒤 다시 씀'),
   ('OTHER','기타','Other','상세 사유 필수 (CHECK)')),
 'ITEM_STOP_REASON_CD': vals(
   ('PREPARING','준비 중','Preparing','등록 뒤 가액·사진 등을 갖추기 전. 새 행의 기본값 (WC-123 A)'),
   ('OPERATION_ENDED','운영 종료','Operation Ended','시즌·행사가 끝나 새로 쓰지 않음. 남은 재고는 재발송·사용에 씀'),
   ('REPLACED','대체 품목으로 교체','Replaced by Another Item','다른 품목으로 바꿈. 박스 규격 교체 등'),
   ('OTHER','기타','Other','상세 사유 필수 (CHECK)')),
 'SUPPLY_ITEM_TYPE_CD': vals(
   ('BOX','택배 박스','Shipping Box','포장재. 박스 규격 필수 (CHECK). `ATTR1` = `PACKAGING` (WC-114 A, WC-116 A)'),
   ('POLY_BAG','폴리백','Poly Bag','포장재. `ATTR1` = `PACKAGING`'),
   ('CUSHIONING','완충재','Cushioning Material','포장재. `ATTR1` = `PACKAGING`'),
   ('TAPE','테이프','Tape','포장재. `ATTR1` = `PACKAGING`'),
   ('LABEL','라벨','Label','포장재. 송장 외 안내 라벨 등. `ATTR1` = `PACKAGING`'),
   ('BUTTON','단추','Button','수선 부자재. `ATTR1` = `REPAIR_MATERIAL`'),
   ('THREAD','실','Thread','수선 부자재. `ATTR1` = `REPAIR_MATERIAL`'),
   ('ZIPPER','지퍼','Zipper','수선 부자재. `ATTR1` = `REPAIR_MATERIAL`'),
   ('OTHER_REPAIR_MATERIAL','기타 부자재','Other Repair Material','수선 부자재. `ATTR1` = `REPAIR_MATERIAL`')),
 'STOCK_UNIT_CD': vals(
   ('PIECE','개','Piece','하나씩 세는 자재 (박스, 단추)'),
   ('ROLL','롤','Roll','감긴 자재 (실, 테이프)'),
   ('SHEET','장','Sheet','낱장 자재 (라벨 시트, 완충재 시트)')),
 'BOX_SIZE_CD': vals(('SMALL','소','Small','[확인 필요: 택배사 규격]'),('MEDIUM','중','Medium',''),('LARGE','대','Large',''),('EXTRA_LARGE','특대','Extra Large','')),  # 상품 공유 그룹 BOX_SIZE 재사용 (WC-116 A, prd/data.py 값과 같게)
}
# 코드 값 차수 (WC-12 A): 재고 흐름을 따른다. 보류·반품 입고는 재고 2차. 나머지는 테이블 차수(1차)
CODE_PHASE = {('LOCATION_USAGE_CD', 'HOLD'): '2차', ('LOCATION_USAGE_CD', 'RETURN_RECEIVING'): '2차'}

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '4개 모두 후보 (`SCM_WAREHOUSE`, `SCM_WAREHOUSE_LOCATION`, `SCM_FREEBIE_ITEM`, `SCM_SUPPLY_ITEM`). 재고·배송이 창고·로케이션 이름으로 FK를 걸고 있어, 바꾸면 두 도메인 정의서·ERD를 함께 고친다. 사은품·운영자재 마스터는 재고·배송·주문·프로모션이 FK 예정으로 가리킨다 (WC-103 A).', '테이블 4개'),
 ('택배사 계약 값', '택배사 고객 코드·집화 영업소 코드의 형식·자리수는 택배사 계약 뒤 확인한다 (WC-5 A). 배송 `CONFIRM`의 택배사 계약·API 항목과 함께 본다.', '`COURIER_CUSTOMER_CD`, `COURIER_PICKUP_BRANCH_CD`'),
 ('관리자 FK [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): `SYS_ADMIN_USER.ADMIN_USER_ID` FK로 정했다 (관리자 AD-1 A).', '`RESPONSIBLE_ADMIN_USER_ID`'),
 ('사은품 KC 인증 의무', '인증 대상 사은품의 무상 증정이 전안법·어린이제품법의 "유통"(판매·대여)에 들어가 표시·인증 확인 의무가 생기는지 [확인 필요: 법무]. 지금은 인증번호 칸 하나만 두고 필수 여부는 앱 검사로 둔다 (WC-196 A). 상품정보 고시 칸은 두지 않기로 닫음 (WC-195 A).', '`SCM_FREEBIE_ITEM` `KC_CERTIFICATION_NO`'),
 ('사은품 부가가치세·비용 계정 [닫힘]', '2026-12-20 닫음: 정산에서 정했다: 사은품 증정은 판매촉진비(WC-59 A), 주문 사은품은 부가세에 넣지 않음(WC-61 A). 세무 확인은 정산 정의서 "세무 확인"에서 본다. 원래 내용: '
  '사은품 증정분 부가가치세 [확인 필요: 세무](프로모션 법률 검토), 사은품 출고 원장의 비용 계정(`ATTR1` [확인 필요: 판촉비 등])은 정산 반영 때 정한다 (WC-121 A, WC-122 A).', '`SCM_FREEBIE_ITEM`, 재고 사은품 원장'),
 ('운영자재 종류 값', '종류 9개는 [제안]이다. 운영하며 Flyway로 늘린다 (WC-114 A).', '`SUPPLY_ITEM_TYPE_CD`'),
 ('2차 WMS 본 설계', '선반별 재고((로케이션, 품목, 입고 차수)별 수량), 입고·검수·피킹·처분·실사 작업, 포장재 하루 사용량 집계(박스 규격 연결은 WC-116 A), 구역 테이블, 로케이션 물리 속성(피킹 순번, 혼적 허용, 적치 한도, WC-9 C)은 2차 WMS 도메인 설계에서 정한다. 재고 넘김 사항(선입선출 피킹, 제조연월, 작업 취소, 처분 증빙)과 상품 넘김(라벨·포장 사양)도 그때 본다.', '2차'),
]

# 데이터 변경 로그 대상 (시스템 SY-69 A, 2026-12-13): 옛 값이 `SYS_DATA_CHANGE_LOG`에 남는 창고 컬럼의 설명 끝에 표시한다 (대상 목록의 원본은 sys/data.py DCT_LATE10)
_DCL = ('USE_YN', 'RESPONSIBLE_ADMIN_USER_ID', 'WAYBILL_DISPLAY_NM', 'POSTAL_CODE_VAL', 'ROAD_ADDR', 'DETAIL_ADDR', 'REPRESENTATIVE_PHONE_NO')
for _g, _cs in next(_t for _t in T if _t['t'] == 'SCM_WAREHOUSE')['cols']:
    for _i, _c in enumerate(_cs):
        if _c[0] in _DCL: _cs[_i] = tuple(_c[:7]) + (_c[7] + ' 데이터 변경 로그 대상 (SY-69 A).',) + tuple(_c[8:])
PHASE = {'SCM_WAREHOUSE': '1차', 'SCM_WAREHOUSE_LOCATION': '1차'}
PHASE_COL = {}

# 창고 본 설계 19개 테이블(4차, 차수-7 A, WC-129~WC-194)은 core.py에 있다. 여기서 테이블·코드·확인 사항과 로케이션·창고에 4차부터 쓰는 칸을 더한다.
import os as _os, sys as _sys; _sys.path.insert(0, _os.path.dirname(_os.path.abspath(__file__)))
import importlib.util as _iu
_sp = _iu.spec_from_file_location('wms_core', _os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'core.py')); _core = _iu.module_from_spec(_sp); _sp.loader.exec_module(_core)
POLICY = _core.POLICY
_core.install(globals())

# 2차 사은품 품목 (WC-274 A)은 phase2.py가 위 정의를 고쳐 만든다 (2026-12-25)
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'phase2.py', 'exec'))
# 4차 첫 줄 표 (WC-435 조건부 A, 2026-12-25)
import os as _os4, sys as _sys4
_sys4.path.insert(0, _os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), '..', 'util'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4.py'), encoding='utf-8').read(), 'phase4.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4b.py'), encoding='utf-8').read(), 'phase4b.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4c.py'), encoding='utf-8').read(), 'phase4c.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4d.py'), encoding='utf-8').read(), 'phase4d.py', 'exec'))
