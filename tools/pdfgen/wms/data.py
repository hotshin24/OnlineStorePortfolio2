# WMS(창고·입출고 작업) 도메인 테이블·컬럼 정의 (제안, 확정 전). 1차는 창고·로케이션 마스터 2개만 (1차 전제 "WMS 없음, 창고·로케이션 마스터만 최소 설계").
# 근거: 재고 IC-351 B~IC-372 A(창고 2곳), IC-381 A(정의를 WMS로 넘김), 배송 DC-66 A, WMS 컬럼 검토 WC-1~WC-12 (2026-12-05). 테이블 이름은 후보다.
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
 delete='논리 삭제 (마스터, 선행 4). 현재고·출고 요청이 가리키는 창고는 지우지 않고 사용 여부 N으로 멈춘다(WC-6 A). 지우기 전 창고 코드를 `SYS_RESERVED_KEY`(유형 `WAREHOUSE_CD`, 시스템 SY-14 A)로 옮긴다 (WC-1 A)',
 part='없음 (2행)', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('WAREHOUSE_ID','창고 고유 식별 번호','Warehouse Unique Identifier',ID,'N','','PK',''),
  ('WAREHOUSE_CD','창고 코드','Warehouse Code','VARCHAR(10)','N','','UK, CK (형식)',
   '업무에서 부르는 창고 코드. 영문 대문자 3자 + 숫자 2자 (CK `REGEXP_LIKE(WAREHOUSE_CD, \'^[A-Z]{3}[0-9]{2}$\')`). 로케이션 라벨의 앞부분이 된다. 재사용하지 않고, 지우기 전 `SYS_RESERVED_KEY`(유형 `WAREHOUSE_CD`, 시스템 SY-14 A)로 옮긴다 (WC-1 A, 선행 4). 예: `ICH01` 이천, `BSN01` 부산.'),
  ('WAREHOUSE_NM','창고 이름','Warehouse Name','VARCHAR(34)','N','','','관리자 화면에 보이는 이름. 예: 이천 출고 센터.'),
 ]),
 ('역할·사용', [
  cd('WAREHOUSE_ROLE_CD','창고 역할 코드','Warehouse Role Code',desc='출고 센터 / 보관 센터 (재고 IC-351 B). 사용 중인 출고 센터는 1곳 (함수 UK, IC-368 A, MY-8 A). 확보는 출고 센터 행부터 보므로(IC-356 A) 출고 센터를 늘리려면 이 UK와 확보 순서, 당일 출고 마감 시각의 위치(WC-4 A)를 다시 정한다.'),
  yn('CUSTOMER_SHIPMENT_YN','고객 출고 가능 여부','Customer Shipment Allowed Flag','N','Y이면 이 창고에서 고객 출고 요청을 처리한다. 보관 센터는 N (CK, 재고 IC-351 B). Y이면 택배사 고객 코드 필수 (CK, WC-5 A).'),
  yn('USE_YN','사용 여부','Use Flag','Y',
     'N으로 바꾸려면 이 창고의 모든 현재고·사은품 현재고·운영자재 현재고의 실물·예약·할당이 0이고, 진행 중인 확보·입고 예정·출고 요청·회수가 없어야 한다(애플리케이션 검사, 창고 행을 `FOR UPDATE`로 잠근 트랜잭션). '
     'N이면 새 현재고 행, 입고 예정, 출고 요청을 만들 수 없다. 출고 센터 교체는 한 트랜잭션에서 옛 센터 N → 새 센터 Y (WC-6 A).'),
  ('USE_STATUS_CHANGED_AT','창고 사용 상태 변경 일시','Warehouse Use Status Changed At',TS,'N','','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다. 주소만 고쳐 `UPDATED_AT`이 바뀌어도 그대로다. 지난 중지·재개는 데이터 변경 감사 로그에서 찾는다 (WC-6 A, 상품 PC-213 A와 같은 방식).'),
 ]),
 ('주소·연락처', [
  ('WAYBILL_SENDER_NM','송장 표시 이름 (보내는 사람)','Waybill Sender Display Name','VARCHAR(34)','N','',
   '','출고 송장의 보내는 사람 이름. 회수 접수의 받는 사람 이름으로도 쓴다 (WC-2 A). 예: ○○몰 이천센터. 회사 정보라 평문이다(선행 5 암호화 대상 아님).'),
  ('POSTAL_CODE_VAL','창고 우편번호','Warehouse Postal Code','VARCHAR(5)','N','','CK (숫자 5자리)','`REGEXP_LIKE(POSTAL_CODE_VAL, \'^[0-9]{5}$\')` (WC-2 A).'),
  ('ROAD_ADDR','창고 도로명 주소','Warehouse Road Name Address','VARCHAR(100)','N','','','출고 송장의 보내는 곳, 회수 도착지 주소 (WC-2 A). 평문. 바꾸면 데이터 변경 감사 로그에 이전·이후 값을 남긴다.'),
  ('DETAIL_ADDR','창고 상세 주소','Warehouse Detail Address','VARCHAR(100)','Y','','','동·층·호 등. 회사 주소라 평문 (WC-2 A).'),
  ('REPRESENTATIVE_PHONE_NUMBER_VAL','창고 대표 전화번호','Warehouse Representative Phone Number','VARCHAR(20)','N','','CK (형식)',
   '송장에 찍는 보내는 사람 전화번호. 숫자와 하이픈만 (`REGEXP_LIKE(REPRESENTATIVE_PHONE_NUMBER_VAL, \'^[0-9-]{8,20}$\')`, WC-2 A). 담당자 개인 휴대폰은 넣지 않는다.'),
 ]),
 ('택배 집화', [
  ('CARRIER_CUSTOMER_CD','택배사 고객 코드 (집화지)','Carrier Customer Code for Pickup Site','VARCHAR(30)','Y','','',
   '택배사가 발송지(집화지)마다 준 고객 코드. 송장 발급 API에 넣는다. 고객 출고 가능 Y이면 필수 (CK, WC-5 A). 택배사는 1곳이다 (선행 13). [확인 필요: 택배사 계약 코드 형식·자리수]'),
  ('CARRIER_PICKUP_BRANCH_CD','택배사 집화 영업소 코드','Carrier Pickup Branch Code','VARCHAR(30)','Y','','','관할 집화 영업소 (WC-5 A). [확인 필요: 택배사 계약]'),
 ]),
 ('담당', [
  ('RESPONSIBLE_ADMIN_ID','창고 운영 담당 관리자 식별 번호','Warehouse Responsible Administrator Identifier',ID,'Y','',f'FK → {ADM}',
   '창고 운영 책임자 한 명. 재고 대사 차이·예외 알림을 받는다. 권한 범위(누가 어느 창고 작업을 하는지)는 관리자 담당 범위 매핑이 맡는다(선행 16). 상품 마스터와 같은 이름 (WC-3 A, 상품 PC-229 A). 변경 기록은 감사 로그.'),
 ]),
 ],
 idx=['UK `UK_SCM_WAREHOUSE_WAREHOUSE_CD` (`WAREHOUSE_CD`) (재사용 금지, WC-1 A)',
      'UK 함수 인덱스: `UK_SCM_WAREHOUSE_ACTIVE_FULFILLMENT` `((CASE WHEN WAREHOUSE_ROLE_CD = \'FULFILLMENT\' AND USE_YN = \'Y\' AND DELETED_AT IS NULL THEN 1 END))` (사용 중인 출고 센터 1곳, 재고 IC-351 B, IC-368 A, MY-8 A)',
      'IX `IX_SCM_WAREHOUSE_RESPONSIBLE_ADMIN_ID` (`RESPONSIBLE_ADMIN_ID`, FK)'],
 check=['창고 역할이 보관 센터이면 `CUSTOMER_SHIPMENT_YN = \'N\'` (재고 IC-351 B)',
        '`CUSTOMER_SHIPMENT_YN = \'Y\'`이면 `CARRIER_CUSTOMER_CD IS NOT NULL` (WC-5 A). 고객 출고가 N이면 NULL이어도 된다 (창고 이동 박스를 택배로 보내면 채움)'])

# =========================================================== 2. 로케이션
table(t='SCM_LOCATION', ko='로케이션 (창고 안 선반 위치)', en='Warehouse Location',
 desc='(창고, 로케이션 코드)마다 1행 (재고 IC-354 A). 1차에 재고가 로케이션에서 쓰는 것은 "어느 창고의, 어떤 용도 선반인가"뿐이다. 현재고의 대표 로케이션이 FK로 가리킨다 (재고 IC-353 재확인 A). '
      '구역·열·단·칸을 따로 입력하고 로케이션 코드는 그 값으로 만드는 생성 컬럼이다 (WC-7 A). 용도는 2차 INV·WMS 대사 때 재고 수량 구분과 짝을 맞춘다 (WC-8 A). '
      '피킹 순번·적치 한도 같은 물리 속성과 (로케이션, 품목, 입고 차수)별 수량은 2차 WMS 본 설계에서 정한다 (WC-9 C). 예: 이천 `A-01-03` 보관·피킹, `Q-01-01` 검수 대기, `D-01-01` 불량, `R-01-01` 반품 입고.',
 basis='재고 1-1 A, IC-353 재확인 A, IC-354 A, IC-357 C, IC-381 A, WC-7 A~WC-12 A, 선행 4(마스터 논리 삭제)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4). 현재고 대표 로케이션이 가리키는 로케이션은 지우지 않고, 사용 중지도 대표 지정을 먼저 바꾼 뒤에만 한다 (WC-10 A). 같은 창고에서 로케이션 코드는 재사용하지 않는다',
 part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('LOCATION_ID','로케이션 고유 식별 번호','Location Unique Identifier',ID,'N','','PK',''),
  fk('WAREHOUSE_ID','창고 식별 번호','Warehouse Identifier','SCM_WAREHOUSE','N','UK',''),
  ('LOCATION_CD','로케이션 코드 (생성)','Location Code (Generated)','VARCHAR(30)','N','','생성 컬럼 (STORED), UK',
   '`GENERATED ALWAYS AS (CONCAT_WS(\'-\', ZONE_CD, AISLE_CD, LEVEL_CD, BIN_CD)) STORED`. 칸이 NULL이면 빠진다. UK에 쓰므로 `STORED` (MY-10 A). 창고 안에서 고유 (WC-7 A, IC-354 A). 예: `A-01-03`, `B-12-02-1`.'),
 ]),
 ('위치 구성', [
  ('ZONE_CD','구역 코드','Zone Code','VARCHAR(5)','N','','CK (형식)','영문 대문자·숫자 1~5자 (`REGEXP_LIKE(ZONE_CD, \'^[A-Z0-9]{1,5}$\')`). 2차 실사 구역 배정에 쓴다 (WC-7 A). 예: `A`, `R`.'),
  ('AISLE_CD','열 코드','Aisle Code','VARCHAR(5)','N','','CK (형식)','구역과 같은 형식 (WC-7 A). 예: `01`.'),
  ('LEVEL_CD','단 코드','Level Code','VARCHAR(5)','N','','CK (형식)','구역과 같은 형식 (WC-7 A). 예: `03`.'),
  ('BIN_CD','칸 코드','Bin Code','VARCHAR(5)','Y','','CK (형식)','칸으로 나눈 선반만. NULL 허용, 값이 있으면 구역과 같은 형식 (WC-7 A). 예: 소형 잡화 선반 `1`.'),
 ]),
 ('용도·사용', [
  cd('LOCATION_USAGE_CD','로케이션 용도 코드','Location Usage Code',desc='보관·피킹, 검수 대기, 보류, 불량, 반품 입고 (재고 IC-354 A). 대응하는 재고 수량 구분은 `SYS_CODE`의 `ATTR1`(재고 대사 버킷 값)이다 (WC-8 A). 현재고 대표 로케이션은 보관·피킹만 (애플리케이션 검사 + 매일 검증).'),
  yn('USE_YN','사용 여부','Use Flag','Y','N이면 대표 로케이션으로 새로 지정하지 않는다 (선행 4). 대표 로케이션으로 지정된 현재고가 있으면 N으로 바꿀 수 없다(애플리케이션 검사 + 매일 검증, WC-10 A).'),
  ('USE_STATUS_CHANGED_AT','로케이션 사용 상태 변경 일시','Location Use Status Changed At',TS,'N','','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다 (WC-10 A).'),
  cd('LOCATION_STOP_REASON_CD','로케이션 사용 중지 사유 코드','Location Stop Reason Code','Y','`USE_YN = N`일 때만 값, Y이면 NULL (CHECK). 다시 쓰면 비운다 (WC-10 A).', n=30),
  ('LOCATION_STOP_REASON_CN','로케이션 사용 중지 상세 사유','Location Stop Reason Content','VARCHAR(334)','Y','','','사유가 `OTHER`면 필수 (CHECK). 다시 쓰면 비운다 (WC-10 A). 예: 12월 실사 뒤 C 구역 선반 교체.'),
 ]),
 ],
 idx=['UK `UK_SCM_LOCATION_WAREHOUSE_ID_LOCATION_CD` (`WAREHOUSE_ID`, `LOCATION_CD`) (창고 FK 인덱스를 겸함, 재고 IC-354 A, WC-7 A)',
      '여러 행 조건 (애플리케이션 검사 + 매일 검증 배치): 현재고 대표 로케이션은 그 현재고와 같은 창고의, 보관·피킹 용도의, 사용 중이고 지우지 않은 로케이션 (재고 IC-354 A). 대표 로케이션으로 쓰이는 로케이션은 사용 중지하지 않는다 (WC-10 A)'],
 check=['`USE_YN = \'N\'`이면 `LOCATION_STOP_REASON_CD IS NOT NULL`, `USE_YN = \'Y\'`이면 중지 사유 코드와 상세 사유 모두 NULL (WC-10 A)',
        '`LOCATION_STOP_REASON_CD = \'OTHER\'`이면 `LOCATION_STOP_REASON_CN IS NOT NULL` (WC-10 A)'])

TABLE_GROUPS = [
 ('창고·로케이션', ['SCM_WAREHOUSE', 'SCM_LOCATION']),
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
}
# 코드 값 차수 (WC-12 A): 재고 흐름을 따른다. 보류·반품 입고는 재고 2차. 나머지는 테이블 차수(1차)
CODE_PHASE = {('LOCATION_USAGE_CD', 'HOLD'): '2차', ('LOCATION_USAGE_CD', 'RETURN_RECEIVING'): '2차'}

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '2개 모두 후보 (`SCM_WAREHOUSE`, `SCM_LOCATION`). 재고·배송이 이 이름으로 FK를 걸고 있어, 바꾸면 두 도메인 정의서·ERD를 함께 고친다.', '테이블 2개'),
 ('택배사 계약 값', '택배사 고객 코드·집화 영업소 코드의 형식·자리수는 택배사 계약 뒤 확인한다 (WC-5 A). 배송 `CONFIRM`의 택배사 계약·API 항목과 함께 본다.', '`CARRIER_CUSTOMER_CD`, `CARRIER_PICKUP_BRANCH_CD`'),
 ('관리자 FK', '담당 관리자 FK의 대상 `SYS_ADMIN_USER`는 관리자 도메인 최소 설계에서 이름을 확정한다 (WC-3 A).', '`RESPONSIBLE_ADMIN_ID`'),
 ('2차 WMS 본 설계', '선반별 재고((로케이션, 품목, 입고 차수)별 수량), 입고·검수·피킹·처분·실사 작업, 구역 테이블, 로케이션 물리 속성(피킹 순번, 혼적 허용, 적치 한도, WC-9 C)은 2차 WMS 도메인 설계에서 정한다. 재고 넘김 사항(선입선출 피킹, 제조연월, 작업 취소, 처분 증빙)과 상품 넘김(라벨·포장 사양)도 그때 본다.', '2차'),
]

PHASE = {'SCM_WAREHOUSE': '1차', 'SCM_LOCATION': '1차'}
PHASE_COL = {}
