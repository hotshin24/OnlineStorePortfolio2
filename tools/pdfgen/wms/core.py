# 창고 본 설계(4차, 차수-7 A) 테이블 19개 (2026-12-12, WC-129~WC-194). wms/data.py가 끝에서 이 파일의 install()을 불러 T·TABLE_GROUPS·CODES·CONFIRM에 더한다.
# 질문 원문은 wms/orig/10~21. 이름은 모두 후보이고 모두 4차다 (WC-194 A, 차수-7 A). 재고·배송·생산·소싱 테이블은 FK, 재고 원장은 이 작업 헤더를 값으로 가리킨다 (WC-139 A).
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
ID = 'BIGINT'; TS = 'DATETIME(6)'
def yn(p, ko, en, d, desc, ck='CK (Y/N)'): return (p, ko, en, 'CHAR(1)', 'N', f"'{d}'", ck, desc)
def fk(p, ko, en, target, null='N', desc='', extra=''): return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)
def cd(p, ko, en, null='N', desc='', n=30, ck='CK (값 목록)', d=''): return (p, ko, en, f'VARCHAR({n})', null, f"'{d}'" if d else '', ck, desc)
def ts(p, ko, en, desc='', null='Y', ck=''): return (p, ko, en, TS, null, '', ck, desc)
def q(p, ko, en, desc='', null='N', ck='CK (>= 0)', d='0'): return (p, ko, en, 'INT', null, d if null == 'N' else '', ck, desc)
def txt(p, ko, en, n, desc='', null='Y', ck=''): return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)
def js(p, ko, en, desc=''): return (p, ko, en, 'JSON', 'Y', '', '', desc)
def adm(p, ko, en, desc='', null='Y'): return fk(p, ko, en, 'SYS_ADMIN_USER', null, desc)
def pk(p, ko, en): return (p, ko + ' 고유 식별 번호', en + ' Unique Identifier', ID, 'N', '', 'PK', '')
def ver(): return ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (>= 0)', '관리자 화면 저장과 작업 확정 때 1 올리고 `WHERE ROW_VER = ?`로 동시 수정을 막는다.')
PKD = '대리 PK `AUTO_INCREMENT`'
NODEL = '지우지 않는다. 완료한 작업은 고치지 않고 정정 작업을 새로 만든다 (WC-143 A). 보관 기간이 지나면 배치가 줄 → 헤더 순으로 지운다 (WC-193 A)'
K3 = '작업 완료(취소) + 정책값 `WAREHOUSE_POLICY.WORK_RECORD_RETENTION_PERIOD` 36개월 (WC-193 A)'
K5 = '거래 종료 + 60개월(해외 협력사 84개월), 생산·소싱 거래 서류와 같은 기준. 판매 상품 생산 입고가 아닌 입고는 완료 + 60개월 (WC-193 A)'
K10 = '결산 확정 + 정산 정책값 `SETTLEMENT_POLICY.LEDGER_RETENTION_PERIOD` 120개월, 장부와 같은 기준 (WC-193 A)'
ITEMS = '`(SKU_ID IS NOT NULL) + (FREEBIE_ITEM_ID IS NOT NULL) + (SUPPLY_ITEM_ID IS NOT NULL)'
def items(null_note=''):
    x = '품목 칸 3개 중 정확히 하나 (CHECK, WC-130 A).' + null_note
    return [fk('SKU_ID', 'SKU 식별 번호', 'SKU Identifier', 'PRD_SKU', 'Y', '판매 상품. ' + x, 'CK (테이블 수준)'),
            fk('FREEBIE_ITEM_ID', '사은품 품목 식별 번호', 'Free Gift Item Identifier', 'SCM_FREEBIE_ITEM', 'Y', '사은품.', 'CK (테이블 수준)'),
            fk('SUPPLY_ITEM_ID', '운영자재 품목 식별 번호', 'Operating Supply Item Identifier', 'SCM_SUPPLY_ITEM', 'Y', '포장재·수선 부자재.', 'CK (테이블 수준)')]
_KEYEX = "CASE WHEN SKU_ID IS NOT NULL THEN CONCAT('SKU:', SKU_ID) WHEN FREEBIE_ITEM_ID IS NOT NULL THEN CONCAT('FREEBIE:', FREEBIE_ITEM_ID) ELSE CONCAT('SUPPLY:', SUPPLY_ITEM_ID) END"
def itemkey(use): return ('ITEM_KEY_VAL', '품목 키 (생성)', 'Item Key Value (Generated)', 'VARCHAR(40)', 'N', '', '생성 컬럼 (STORED)' + use[0],
                          f'`GENERATED ALWAYS AS ({_KEYEX}) STORED`. ' + use[1])
def workno(p, ko, en, pre): return (p, ko, en, 'VARCHAR(20)', 'N', '', 'UK, CK (형식)',
    f'`{pre}` + 연월일 6자리 + `-` + 그날 순번 4자리 (CK `^{pre}[0-9]{{6}}-[0-9]{{4}}$`). 서버가 `GET_LOCK`으로 매긴다. 지시서와 화면이 같은 번호를 쓴다 (WC-142 A). 예: `{pre}261212-0031`.')
def status(col='WORK_STATUS_CD', ko='작업 상태 코드', en='Work Status Code', desc=''):
    return cd(col, ko, en, d='WAITING', desc=desc or '대기, 진행 중, 완료, 취소 (WC-140 B). 바꾼 기록은 공통 상태 이력 `SYS_STATUS_HIST`에 남긴다.', ck='CK (값 목록), CK (테이블 수준)')
def worktime(st='WORK_STATUS_CD'):
    return ('진행', [
  ts('STARTED_AT', '작업 시작 일시', 'Work Started At', '처음 시작한 시각.'),
  ts('COMPLETED_AT', '작업 완료 일시', 'Work Completed At', f'`{st} = COMPLETED`이면 필수, 아니면 NULL (CHECK).', ck='CK (테이블 수준)'),
  ts('CANCELED_AT', '작업 취소 일시', 'Work Canceled At', f'`{st} = CANCELED`이면 필수, 아니면 NULL (CHECK).', ck='CK (테이블 수준)'),
  txt('CANCEL_REASON_CN', '작업 취소 사유', 'Work Cancel Reason', 167, '취소하면 필수 (CHECK).', ck='CK (테이블 수준)'), ver()])
def assign(target_desc='이 시각까지 끝낸다. 화면은 우선순위, 목표 시각 순으로 보인다 (WC-141 A).'):
    return ('담당·순서', [
  cd('WORK_PRIORITY_CD', '작업 우선순위 코드', 'Work Priority Code', n=20, d='NORMAL', desc='긴급, 보통, 낮음 (WC-141 A).'),
  ts('TARGET_AT', '작업 목표 일시', 'Work Target At', target_desc),
  adm('ASSIGNED_ADMIN_USER_ID', '작업 담당 관리자 식별 번호', 'Assigned Administrator Identifier', '둘이 나눠 할 일은 작업을 나눈다. 실제로 움직인 사람은 줄과 선반 이동 기록에 남는다 (WC-141 A).'),
  ts('ASSIGNED_AT', '담당 배정 일시', 'Assigned At', '담당 관리자와 함께 NULL / NOT NULL (CHECK).', ck='CK (테이블 수준)')])
def wck(st='WORK_STATUS_CD'):
    return [f"`({st} = 'COMPLETED') = (COMPLETED_AT IS NOT NULL)` (WC-140 B)", f"`({st} = 'CANCELED') = (CANCELED_AT IS NOT NULL)`이고 취소이면 `CANCEL_REASON_CN IS NOT NULL` (WC-140 B)",
            '`(ASSIGNED_ADMIN_USER_ID IS NULL) = (ASSIGNED_AT IS NULL)` (WC-141 A)']
def orig(t, p, ko): return fk(f'ORIGINAL_{p}', f'정정 대상 {ko} 식별 번호', f'Original {t} Identifier', 'SCM_' + t.upper().replace(' ', '_'), 'Y',
    '잘못 완료한 작업을 바로잡는 정정 작업이면 그 원래 작업. 반대 수량 줄과 맞는 수량 줄을 넣고 재고 원장 정정·재기록을 같은 트랜잭션에서 남긴다 (WC-143 A). 자기 참조.')
def rev(p, ko, en, t): return fk(f'REVERSED_{p}', f'취소하는 {ko} 식별 번호', f'Reversed {en} Identifier', t, 'Y', '정정 작업의 반대 수량 줄이면 원래 줄. 한 줄은 한 번만 취소한다 (UK). 이 값이 있으면 수량은 0 이하다 (CHECK, WC-143 A).', 'UK')
W = fk('WAREHOUSE_ID', '창고 식별 번호', 'Warehouse Identifier', 'SCM_WAREHOUSE', 'N', '이 창고 담당 범위가 있는 관리자만 처리한다 (WC-189 A).')
CONF = lambda d: cd('CONFIRM_METHOD_CD', '확인 방법 코드', 'Confirmation Method Code', 'Y', n=20, desc='바코드 스캔 또는 수기. 스캔 한 번마다의 기록은 남기지 않는다 (WC-142 A). ' + d)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False); kw.setdefault('pk', PKD); kw.setdefault('part', '없음'); kw.setdefault('delete', NODEL)
    T.append(kw)

# ---- 재고 위치
table(t='SCM_ZONE', ko='구역 (창고 안 구역)', en='Warehouse Zone',
 desc='(창고, 구역 코드)마다 1행. 구역의 이름, 종류, 층, 피킹 순서를 한 곳에서 고친다 (WC-168 A). 로케이션은 지금 있는 창고 ID + 구역 코드로 가리킨다(복합 FK는 4차). '
      '피킹 작업을 구역별로 나누고(WC-160 A), 인기 상품 피킹 구역의 대표 로케이션만 보충 대상이 된다(WC-169 A). 예: 이천 `A` 1층 인기 상품 피킹, `B` 2층 일반 보관, `R` 입고장, `P` 포장장.',
 basis='WC-9 C, WC-160 A, WC-168 A, WC-169 A, 선행 4(마스터 논리 삭제)', delete='논리 삭제 (마스터, 선행 4). 로케이션이 있는 구역은 지우지 않고 사용 중지만 한다. 구역 코드는 같은 창고에서 재사용하지 않는다', keep='-', ldel=True,
 cols=[
 ('식별', [pk('ZONE_ID', '구역', 'Zone'), fk('WAREHOUSE_ID', '창고 식별 번호', 'Warehouse Identifier', 'SCM_WAREHOUSE', 'N', '', 'UK'),
  ('ZONE_CD', '구역 코드', 'Zone Code', 'VARCHAR(5)', 'N', '', 'UK, CK (형식)', '로케이션 구역 코드와 같은 값과 형식 (영문 대문자·숫자 1~5자, WC-7 A). 예: `A`.'),
  txt('ZONE_NM', '구역 이름', 'Zone Name', 34, '화면과 지시서에 보이는 이름. 예: 1층 인기 상품.', 'N')]),
 ('성격', [cd('ZONE_KIND_CD', '구역 종류 코드', 'Zone Kind Code', desc='인기 상품 피킹, 일반 보관, 입고장, 포장장, 보류, 불량 (WC-168 A), 고객 물품 (WC-147 A 반영 해석). 로케이션 용도와 맞는지는 앱 검사 + 매일 검증.'),
  q('FLOOR_VAL', '층', 'Floor', '지하는 음수. 예: 2.', 'Y', ''), q('PICK_SEQUENCE_SN', '구역 피킹 순서', 'Zone Pick Sequence', '작은 구역부터 돈다 (WC-161 A).', 'Y', 'CK (>= 1)')]),
 ('사용 상태', [yn('USE_YN', '사용 여부', 'Use Flag', 'Y', 'N이면 새 로케이션을 만들 수 없다. 사용 중인 로케이션이 있으면 N으로 바꿀 수 없다(앱 검사).'), ts('USE_STATUS_CHANGED_AT', '구역 사용 상태 변경 일시', 'Zone Use Status Changed At', '등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다.', 'N')]),
 ],
 idx=['UK `UK_SCM_ZONE_WAREHOUSE_ID_ZONE_CD` (`WAREHOUSE_ID`, `ZONE_CD`) (창고 FK 인덱스를 겸하고 로케이션 복합 FK의 부모, WC-168 A)'],
 check=["`REGEXP_LIKE(ZONE_CD, '^[A-Z0-9]{1,5}$')` (WC-7 A, WC-168 A)"])

table(t='SCM_STOCK_LOT', ko='로트 (입고 차수와 제조연월이 같은 물건 묶음)', en='Stock Lot',
 desc='입고 예정 × 제조연월마다 1행 (WC-131 A, 재고 1-4 A). 여러 선반이 같은 로트를 가리켜 제조연월을 한 곳만 고치고 리콜 범위를 바로 찾는다. 창고를 옮겨도 로트는 그대로다 (WC-171 A). '
      '라벨을 읽을 수 없는 반품·기초 재고·되묶은 세트는 품목마다 하나인 "로트 미상" 행을 쓴다 (WC-132 A). 세트를 풀어 나온 낱개 로트는 원래 세트 로트를 가리키고 제조연월을 이어받는다 (WC-183 A). '
      '예: 코트 M 2차분 100벌 중 80벌은 202609, 20벌은 202610 → 로트 2행.',
 basis='재고 1-4 A, IC-26 B, 상품 L15 B·PC-147 A·34 B, WC-131 A~WC-133 B, WC-183 A, WC-186 A, WC-187 A, WC-193 A',
 delete='선반 재고·작업 줄이 가리키는 동안 지우지 않는다. 보관 기간이 지나면 배치가 지운다 (WC-193 A)', keep='마지막 출고 일시 + 정책값 `WAREHOUSE_POLICY.LOT_RETENTION_PERIOD` 120개월. 미상 로트는 지우지 않는다 (WC-193 A)',
 cols=[
 ('식별', [pk('STOCK_LOT_ID', '로트', 'Stock Lot'),
  ('STOCK_LOT_NO', '로트 번호', 'Stock Lot Number', 'VARCHAR(20)', 'N', '', 'UK, CK (형식)', '`LT` + 연월일 6자리 + `-` + 순번 4자리. 로트 라벨에 찍는다 (WC-131 A). 예: `LT261220-0003`.'),
  *items(), itemkey((', UK', '선반 재고의 복합 FK가 이 값을 함께 가리켜 로트와 다른 품목이 선반 행에 적히는 것을 막는다 (WC-129 A).')),
  yn('UNKNOWN_LOT_YN', '로트 미상 여부', 'Unknown Lot Flag', 'N', 'Y이면 입고 차수와 제조연월을 모르는 물건이고 품목마다 1행이다 (함수 UK). 피킹 때 가장 먼저 꺼낸다 (WC-132 A, WC-161 A).', 'CK (Y/N), CK (테이블 수준)')]),
 ('출처', [fk('INBOUND_PLAN_ID', '입고 예정 식별 번호', 'Inbound Plan Identifier', 'INV_INBOUND_PLAN', 'Y', '이 로트가 처음 들어온 입고 예정. 생산·소싱 발주는 입고 예정에서 찾는다. 미상과 낱개 로트는 NULL (CHECK, WC-131 A).', 'CK (테이블 수준)'),
  fk('SOURCE_SET_LOT_ID', '원래 세트 로트 식별 번호', 'Source Set Lot Identifier', 'SCM_STOCK_LOT', 'Y', '세트를 풀어 나온 낱개 로트면 그 세트의 로트 (자기 참조). 같은 세트 로트에서 나온 짝만 원래 로트로 되묶는다 (WC-183 A).', 'UK, CK (테이블 수준)'),
  ('MANUFACTURED_YM', '제조연월', 'Manufactured Year-Month', 'VARCHAR(6)', 'Y', '', 'CK (YYYYMM)', '라벨의 제조연월. 미상 로트는 NULL (CHECK). 상품 화면 제조연월(고시)은 선반 수량이 있는 로트의 가장 빠른 값이다 (WC-187 A, 상품 L15 B).'),
  ts('FIRST_RECEIVED_AT', '처음 입고 일시', 'First Received At', '재고 나이와 선입선출의 보조 기준 (재고 IC-26 B).'), ts('LAST_SHIPPED_AT', '마지막 출고 일시', 'Last Shipped At', '출발·처분 확정 때 고친다. 보관 기간의 기산이다 (WC-193 A).')]),
 ('출고 중지', [yn('SHIPMENT_STOP_YN', '출고 중지 여부', 'Shipment Stop Flag', 'N', 'Y이면 선반을 옮기지 않아도 피킹 대상에서 빠진다 (WC-133 B). 켜는 트랜잭션에서 재고 보류 건도 만들어 정상 수량을 보류로 옮기고 새 주문을 막는다(반영 해석). 창고 책임자만 바꾼다 (WC-189 A).', 'CK (Y/N), CK (테이블 수준)'),
  txt('SHIPMENT_STOP_REASON_CN', '출고 중지 사유', 'Shipment Stop Reason', 167, '중지이면 필수 (CHECK). 예: 단추 불량 의심.', ck='CK (테이블 수준)'), ts('SHIPMENT_STOP_CHANGED_AT', '출고 중지 변경 일시', 'Shipment Stop Changed At', '켜거나 끈 시각. 이전 값은 데이터 변경 로그.')]),
 ('실측', [q('UNIT_WEIGHT_GRAM_VAL', '한 개 실측 무게 (그램)', 'Unit Weight in Grams', '첫 입고 검수 때 한 벌을 잰다. 포장 확인의 예상 무게에 쓰고, 없으면 같은 SKU의 가장 최근 로트 값 (WC-186 A). 예: 코트 M 1250.', 'Y', 'CK (> 0)'),
  q('WIDTH_MM_VAL', '포장 가로 (mm)', 'Packed Width in Millimeters', '', 'Y', 'CK (> 0)'), q('LENGTH_MM_VAL', '포장 세로 (mm)', 'Packed Length in Millimeters', '', 'Y', 'CK (> 0)'), q('HEIGHT_MM_VAL', '포장 높이 (mm)', 'Packed Height in Millimeters', '', 'Y', 'CK (> 0)'),
  ts('MEASURED_AT', '실측 일시', 'Measured At', '무게와 치수 중 하나라도 있으면 필수 (CHECK).', ck='CK (테이블 수준)')]),
 ('동시 수정', [ver()]),
 ],
 idx=['UK `UK_SCM_STOCK_LOT_STOCK_LOT_NO` (`STOCK_LOT_NO`)', 'UK `UK_SCM_STOCK_LOT_STOCK_LOT_ID_ITEM_KEY_VAL` (`STOCK_LOT_ID`, `ITEM_KEY_VAL`) (선반 재고 복합 FK의 부모, WC-129 A)',
      "UK 함수 인덱스: `UK_SCM_STOCK_LOT_UNKNOWN_ITEM` `((CASE WHEN UNKNOWN_LOT_YN = 'Y' THEN ITEM_KEY_VAL END))` (품목마다 미상 로트 하나, WC-132 A, MY-8 A)",
      "UK 함수 인덱스: `UK_SCM_STOCK_LOT_PLAN_MANUFACTURED` `((CASE WHEN INBOUND_PLAN_ID IS NOT NULL THEN CONCAT(INBOUND_PLAN_ID, ':', COALESCE(MANUFACTURED_YM, '')) END))` (입고 예정 × 제조연월 하나, WC-131 A)",
      'UK `UK_SCM_STOCK_LOT_SOURCE_SET_LOT_ID_SKU_ID` (`SOURCE_SET_LOT_ID`, `SKU_ID`) (세트 로트 × 구성 SKU 하나, 자기 참조 FK 인덱스를 겸함, WC-183 A)',
      'IX `IX_SCM_STOCK_LOT_SKU_ID_MANUFACTURED_YM` (`SKU_ID`, `MANUFACTURED_YM`) (제조연월 계산·선입선출, FK, WC-161 A, WC-187 A)', 'IX `IX_SCM_STOCK_LOT_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`, FK)', 'IX `IX_SCM_STOCK_LOT_SUPPLY_ITEM_ID` (`SUPPLY_ITEM_ID`, FK)',
      'IX `IX_SCM_STOCK_LOT_INBOUND_PLAN_ID` (`INBOUND_PLAN_ID`, FK)'],
 check=[ITEMS + ' = 1` (WC-130 A)',
  "`UNKNOWN_LOT_YN = 'Y'`이면 `INBOUND_PLAN_ID`, `SOURCE_SET_LOT_ID`, `MANUFACTURED_YM`이 모두 NULL. N이면 `INBOUND_PLAN_ID`와 `SOURCE_SET_LOT_ID` 중 정확히 하나 NOT NULL (WC-131 A, WC-132 A, WC-183 A)",
  "`REGEXP_LIKE(STOCK_LOT_NO, '^LT[0-9]{6}-[0-9]{4}$')` (WC-131 A)", "`SHIPMENT_STOP_YN = 'N' OR (SHIPMENT_STOP_REASON_CN IS NOT NULL AND SHIPMENT_STOP_CHANGED_AT IS NOT NULL)` (WC-133 B)",
  '`(UNIT_WEIGHT_GRAM_VAL IS NULL AND WIDTH_MM_VAL IS NULL AND LENGTH_MM_VAL IS NULL AND HEIGHT_MM_VAL IS NULL) OR MEASURED_AT IS NOT NULL` (WC-186 A)'])

table(t='SCM_LOCATION_STOCK', ko='선반 재고 (선반에 놓인 로트별 수량)', en='Location Stock',
 desc='(로케이션, 로트)마다 1행 (WC-129 A). "어느 선반에 무엇이 몇 개"의 현재 값이고 판매 가능 수량의 근거는 아니다 (재고 1-1 A). 재고가 바뀌는 확정은 재고 현재고 다음에 이 행을 ID 순으로 잠그고 한 트랜잭션에서 함께 고친다 (WC-138 A). '
      '꺼낸 물건은 포장장 로케이션 행으로 옮겨 두고 출발할 때 뺀다. 그래서 (창고, 품목)별 선반 합계는 언제나 재고 실물 합계와 같아야 한다 (WC-179 A). 고객 물품은 넣지 않는다 (WC-147 A). 예: `A-01-03` 코트 M 1차분 6벌 + 2차분 2벌 = 2행.',
 basis='재고 1-1 A, 1-8 A, IC-360 B, WC-129 A, WC-130 A, WC-134 A, WC-138 A, WC-178 A, WC-179 A', delete='수량이 0이 된 행은 남기고, 정책값 `WAREHOUSE_POLICY.EMPTY_LOCATION_STOCK_RETENTION_PERIOD`가 지나면 정리 배치가 지운다 (WC-129 A, WC-191 A)', keep='-',
 cols=[
 ('식별', [pk('LOCATION_STOCK_ID', '선반 재고', 'Location Stock'), fk('LOCATION_ID', '로케이션 식별 번호', 'Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'N', '창고는 로케이션에서 읽는다.', 'UK'),
  ('STOCK_LOT_ID', '로트 식별 번호', 'Stock Lot Identifier', ID, 'N', '', 'FK → `SCM_STOCK_LOT`, UK', '품목 키와 함께 복합 FK (`STOCK_LOT_ID`, `ITEM_KEY_VAL`) → 로트 UK (WC-129 A).'),
  *items(' 로트의 품목 사본.'), itemkey((', 복합 FK', '로트의 품목 키와 같아야 한다 (WC-129 A).'))]),
 ('수량', [q('ON_HAND_QTY', '선반 수량', 'On-Hand Quantity', '이 선반에 실제로 있는 수량. 0 이상 (CHECK).'),
  q('PICK_RESERVED_QTY', '피킹 예정 수량', 'Pick Reserved Quantity', '피킹·선반 이동을 지시할 때 늘리고 꺼내면 선반 수량과 함께 줄인다. 선반 수량보다 클 수 없다 (CHECK, WC-134 A). 예: 2벌 남은 선반에 2벌을 지시하면 다음 작업자는 다른 선반으로 간다.', ck='CK (>= 0), CK (테이블 수준)'),
  ts('EMPTIED_AT', '비워진 일시', 'Emptied At', '선반 수량이 0이 된 시각. 다시 채워지면 비운다 (CHECK).', ck='CK (테이블 수준)')]),
 ('실사', [ts('LAST_COUNTED_AT', '마지막 실사 일시', 'Last Counted At', '차이가 없어도 실사를 확정할 때 고친다. 품목의 마지막 실사는 그 품목 선반 행 중 가장 오래된 값이다 (WC-178 A, 재고 IC-21 B·IC-392 A). 센 적이 없으면 NULL이고 생성 일시부터 센다.')]),
 ('동시 수정', [ver()]),
 ],
 idx=['UK `UK_SCM_LOCATION_STOCK_LOCATION_ID_STOCK_LOT_ID` (`LOCATION_ID`, `STOCK_LOT_ID`) (WC-129 A)', 'IX `IX_SCM_LOCATION_STOCK_STOCK_LOT_ID_ITEM_KEY_VAL` (`STOCK_LOT_ID`, `ITEM_KEY_VAL`) (로트 복합 FK)',
      'IX `IX_SCM_LOCATION_STOCK_SKU_ID` (`SKU_ID`, FK) (품목의 선반 찾기)', 'IX `IX_SCM_LOCATION_STOCK_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`, FK)', 'IX `IX_SCM_LOCATION_STOCK_SUPPLY_ITEM_ID` (`SUPPLY_ITEM_ID`, FK)', 'IX `IX_SCM_LOCATION_STOCK_LAST_COUNTED_AT` (`LAST_COUNTED_AT`) (순환 실사 대상, WC-175 A)',
      '여러 행 조건 (애플리케이션 검사 + 매일 검증 배치): 로케이션 혼적 규칙(WC-136 A)과 적치 한도(WC-150 A). (창고, 품목)별 합계 = 재고 실물 합계는 재고 대사가 본다 (WC-179 A)'],
 check=[ITEMS + ' = 1` (WC-130 A)', '`PICK_RESERVED_QTY <= ON_HAND_QTY` (WC-134 A)', '`(ON_HAND_QTY = 0) = (EMPTIED_AT IS NOT NULL)` (WC-129 A)'])

table(t='SCM_STOCK_MOVEMENT', ko='선반 이동 기록 (선반 수량이 바뀐 기록)', en='Stock Movement Log',
 desc='움직임 1번 = 1행: 어느 로트가 어디서 어디로 몇 개 갔나 (WC-170 A). 들어올 때는 나온 선반이, 나갈 때는 들어간 선반이 NULL이다. 위치 변화만 답하고 재고 수량의 근거는 재고 원장이다 (재고 1-3 A). 고치거나 지우지 않고 정정은 반대 행으로 한다. '
      '예: 니트 31벌 `B-05-02` → `A-02-01` 보충, 니트 3벌 `A-02-01` → 포장장 `P-01-01` 피킹, 출발 때 `P-01-01` → NULL.',
 basis='재고 1-3 A, MY-7 A, WC-137 A, WC-166 B, WC-170 A, WC-179 A, WC-193 A', delete='고치지 않는다. 보관 기간이 지나면 배치가 나눠 지운다 (WC-193 A)', part='없음 (작업 줄을 FK로 가리켜 파티션을 둘 수 없음, MY-7 A, WC-193 A)', keep='움직인 일시 + 정책값 `WAREHOUSE_POLICY.WORK_RECORD_RETENTION_PERIOD` 36개월 (WC-193 A)',
 cols=[
 ('식별', [pk('STOCK_MOVEMENT_ID', '선반 이동 기록', 'Stock Movement'), fk('STOCK_LOT_ID', '로트 식별 번호', 'Stock Lot Identifier', 'SCM_STOCK_LOT', 'N', '품목은 로트에서 읽는다.'),
  cd('STOCK_MOVEMENT_REASON_CD', '선반 이동 사유 코드', 'Stock Movement Reason Code', desc='사유마다 나온 선반·들어간 선반·근거 칸이 정해진다 (CHECK, WC-170 A).', ck='CK (값 목록), CK (테이블 수준)')]),
 ('이동', [fk('FROM_LOCATION_ID', '나온 로케이션 식별 번호', 'From Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '밖에서 들어온 물건이면 NULL.', 'CK (테이블 수준)'), fk('TO_LOCATION_ID', '들어간 로케이션 식별 번호', 'To Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '밖으로 나간 물건이면 NULL.', 'CK (테이블 수준)'),
  q('MOVED_QTY', '이동 수량', 'Moved Quantity', '1 이상. 방향은 두 로케이션이 말한다.', ck='CK (>= 1)', d=''), ts('MOVED_AT', '이동 일시', 'Moved At', '', 'N'), adm('MOVED_ADMIN_USER_ID', '이동 작업 관리자 식별 번호', 'Moved By Administrator Identifier', '배치가 쓴 행(포장재 하루 차감)은 NULL.')]),
 ('근거 작업', [fk('RECEIPT_LINE_ID', '입고 줄 식별 번호', 'Receipt Line Identifier', 'SCM_RECEIPT_LINE', 'Y', '입고장에 들어온 물건. 근거 칸은 정확히 하나, 포장재 차감은 0개 (CHECK).', 'CK (테이블 수준)'),
  fk('RELOCATION_LINE_ID', '선반 이동 작업 줄 식별 번호', 'Relocation Line Identifier', 'SCM_RELOCATION_LINE', 'Y', '적치, 보충, 자리 정리, 되돌리기.', 'CK (테이블 수준)'), fk('PICKING_LINE_ID', '피킹 줄 식별 번호', 'Picking Line Identifier', 'SCM_PICKING_LINE', 'Y', '피킹(선반 → 포장장)과 출발(포장장 → 밖).', 'CK (테이블 수준)'),
  fk('STOCKTAKE_LINE_ID', '실사 줄 식별 번호', 'Stocktake Line Identifier', 'SCM_STOCKTAKE_LINE', 'Y', '실사 조정과 첫 선반 재고.', 'CK (테이블 수준)'), fk('DISPOSAL_WORK_LINE_ID', '처분 줄 식별 번호', 'Disposal Work Line Identifier', 'SCM_DISPOSAL_WORK_LINE', 'Y', '', 'CK (테이블 수준)'),
  fk('SET_WORK_ID', '세트 작업 식별 번호', 'Set Work Identifier', 'SCM_SET_WORK', 'Y', '세트 풀기·되묶기.', 'CK (테이블 수준)'), ('PACKAGING_USAGE_DT', '포장재 사용 일자', 'Packaging Usage Date', 'DATE', 'Y', '', 'CK (테이블 수준)', '포장재 하루 차감이면 사용 일자 (WC-166 B).')]),
 ('정정', [fk('REVERSED_STOCK_MOVEMENT_ID', '취소하는 선반 이동 기록 식별 번호', 'Reversed Stock Movement Identifier', 'SCM_STOCK_MOVEMENT', 'Y', '잘못된 기록을 되돌리는 행이면 원래 행. 두 로케이션이 서로 바뀐다. 한 행은 한 번만 취소한다 (UK, WC-170 A).', 'UK')]),
 ],
 idx=['UK `UK_SCM_STOCK_MOVEMENT_REVERSED_STOCK_MOVEMENT_ID` (`REVERSED_STOCK_MOVEMENT_ID`)', 'IX `IX_SCM_STOCK_MOVEMENT_STOCK_LOT_ID_MOVED_AT` (`STOCK_LOT_ID`, `MOVED_AT`) (FK)', 'IX `IX_SCM_STOCK_MOVEMENT_FROM_LOCATION_ID_MOVED_AT` (`FROM_LOCATION_ID`, `MOVED_AT`) (FK)', 'IX `IX_SCM_STOCK_MOVEMENT_TO_LOCATION_ID_MOVED_AT` (`TO_LOCATION_ID`, `MOVED_AT`) (FK)',
      'IX `IX_SCM_STOCK_MOVEMENT_MOVED_AT` (`MOVED_AT`) (보관 기한 삭제)', *[f'IX `IX_SCM_STOCK_MOVEMENT_{c}` (`{c}`, FK)' for c in ('MOVED_ADMIN_USER_ID', 'RECEIPT_LINE_ID', 'RELOCATION_LINE_ID', 'PICKING_LINE_ID', 'STOCKTAKE_LINE_ID', 'DISPOSAL_WORK_LINE_ID', 'SET_WORK_ID')]],
 check=['`FROM_LOCATION_ID IS NOT NULL OR TO_LOCATION_ID IS NOT NULL`이고 둘 다 있으면 서로 다르다 (WC-170 A)',
  "근거 칸 6개(`RECEIPT_LINE_ID`, `RELOCATION_LINE_ID`, `PICKING_LINE_ID`, `STOCKTAKE_LINE_ID`, `DISPOSAL_WORK_LINE_ID`, `SET_WORK_ID`) 중 NOT NULL 개수 = 1, 사유가 `PACKAGING_USE`이면 0이고 `PACKAGING_USAGE_DT IS NOT NULL` (WC-166 B, WC-170 A)",
  "사유별 근거: `RECEIVING`은 입고 줄, `PUTAWAY`·`REPLENISHMENT`·`REARRANGEMENT`·`PICK_RETURN`은 선반 이동 작업 줄, `PICKING`·`DEPARTURE`는 피킹 줄, `STOCKTAKE`·`INITIAL`은 실사 줄, `DISPOSAL`은 처분 줄, `SET_BREAKDOWN`·`SET_ASSEMBLY`는 세트 작업 (WC-170 A)"])

# ---- 입고·검수
table(t='SCM_RECEIPT', ko='입고 작업 (도착 1번)', en='Warehouse Receipt',
 desc='도착 1번 = 1행 (WC-145 A). 도착 전에 관리자가 입고 예정 여러 건을 골라 입고 지시로 먼저 만들고 그 ID를 재고 입고 예정 `PLANNED_RECEIPT_ID`(재고 IC-535 A, 전 이름 `WMS_INBOUND_ORDER_ID`)에 적는다. 예고 없이 온 물건은 도착 때 만든다 (WC-144 A, 재고 IC-447 A). '
      '생산·소싱 납품 수령 기록이 이 행을 가리키고, 수령 일시와 수량은 이 행과 줄이 원본이다. 재고 원장 `RECEIPT_ID`가 이 ID다 (WC-139 A). 예: 코트 100벌이 60벌·40벌로 두 번 오면 2행.',
 basis='재고 IC-94 A, IC-105 A, IC-107 A, IC-447 A, 7-3 A, 생산·소싱 WC-261 A, WC-137 A, WC-139 A~WC-147 A, WC-171 A, WC-193 A', keep=K5,
 cols=[
 ('식별', [pk('RECEIPT_ID', '입고 작업', 'Receipt'), workno('RECEIPT_NO', '입고 번호', 'Receipt Number', 'RC'), W,
  cd('RECEIPT_TYPE_CD', '입고 종류 코드', 'Receipt Type Code', desc='생산, 사은품·운영자재 구매, 창고 이동, 고객 반품, 택배 반송, 고객 직접 반품, 기타 (WC-146 A). 종류마다 근거 칸을 CHECK로 지킨다.', ck='CK (값 목록), CK (테이블 수준)'), status()]),
 ('근거', [fk('PICKUP_WAYBILL_ID', '회수 운송장 식별 번호', 'Pickup Waybill Identifier', 'DLV_PICKUP_WAYBILL', 'Y', '고객 반품이면 필수, 아니면 NULL (CHECK).', 'CK (테이블 수준)'), fk('RETURNED_WAYBILL_ID', '반송된 출고 운송장 식별 번호', 'Returned Waybill Identifier', 'DLV_SHIPMENT_WAYBILL', 'Y', '택배 반송이면 필수, 아니면 NULL (CHECK).', 'CK (테이블 수준)'),
  txt('INCOMING_WAYBILL_NO', '도착한 택배 송장번호', 'Incoming Waybill Number', 30, '우리가 부르지 않은 택배(고객 직접 반품, 협력사 택배). 값만 적는다.'), orig('Receipt', 'RECEIPT_ID', '입고 작업')]),
 ('도착', [('EXPECTED_ARRIVAL_DT', '도착 예정 일자', 'Expected Arrival Date', 'DATE', 'Y', '', '', '입고 지시로 먼저 만들 때 (WC-144 A).'), ts('ARRIVED_AT', '도착 일시', 'Arrived At', '수령 일시의 원본. 진행 중·완료이면 필수 (CHECK). 하도급 검사 통지 10일의 기산이다 (생산·소싱 WC-261 A).', ck='CK (테이블 수준)'), q('ARRIVED_BOX_CNT', '도착 상자 수', 'Arrived Box Count', '', 'Y')]),
 assign(), worktime(),
 ],
 idx=['UK `UK_SCM_RECEIPT_RECEIPT_NO` (`RECEIPT_NO`)', 'IX `IX_SCM_RECEIPT_WAREHOUSE_ID_WORK_STATUS_CD` (`WAREHOUSE_ID`, `WORK_STATUS_CD`, `TARGET_AT`) (작업 목록, FK)', 'IX `IX_SCM_RECEIPT_ARRIVED_AT` (`ARRIVED_AT`)', *[f'IX `IX_SCM_RECEIPT_{c}` (`{c}`, FK)' for c in ('PICKUP_WAYBILL_ID', 'RETURNED_WAYBILL_ID', 'ORIGINAL_RECEIPT_ID', 'ASSIGNED_ADMIN_USER_ID')]],
 check=wck() + ["`REGEXP_LIKE(RECEIPT_NO, '^RC[0-9]{6}-[0-9]{4}$')` (WC-142 A)", "`(RECEIPT_TYPE_CD = 'CUSTOMER_RETURN') = (PICKUP_WAYBILL_ID IS NOT NULL)`이고 `(RECEIPT_TYPE_CD = 'CARRIER_RETURN') = (RETURNED_WAYBILL_ID IS NOT NULL)` (WC-146 A)",
  "`WORK_STATUS_CD NOT IN ('IN_PROGRESS', 'COMPLETED') OR ARRIVED_AT IS NOT NULL` (WC-145 A)"])

table(t='SCM_RECEIPT_LINE', ko='입고 줄 (품목별 도착 수량)', en='Warehouse Receipt Line',
 desc='입고 작업 × 품목·입고 예정마다 1행. 예정 수량, 실제로 센 수량, 받은 수량을 따로 둔다 (WC-148 A). 예정보다 많거나 주문하지 않은 품목은 "처리 대기"로 남기고 생산 담당이 정한 뒤 받거나 돌려보낸다. '
      '누가 보냈는지 모르는 물건, 수선품, 반품 거절분처럼 회사 재고가 아닌 고객 물품은 이 줄에 보관 로케이션과 설명을 적고 선반 재고에는 넣지 않는다 (WC-147 A, WC-154 A, WC-185 A). '
      '예: 코트 M 예정 100, 센 수량 103, 받은 수량 100 + 처리 대기 줄 3.',
 basis='재고 7-3 A, 3-8 A, IC-105 A, IC-107 A, IC-444 A, 클레임 CL-26 A, WC-137 A, WC-143 A, WC-147 A, WC-148 A, WC-173 A, WC-182 A, WC-185 A, WC-193 A, WC-197 A, WC-198 B, WC-266 A', keep=K5 + '. 고객 물품의 설명·사진은 반출 뒤 정리 배치가 NULL로 바꾼다 (WC-193 A). 법적 절차 처리 결과는 지우지 않는다 (WC-266 A)',
 cols=[
 ('식별', [pk('RECEIPT_LINE_ID', '입고 줄', 'Receipt Line'), fk('RECEIPT_ID', '입고 작업 식별 번호', 'Receipt Identifier', 'SCM_RECEIPT', 'N', '', 'UK'), q('RECEIPT_LINE_SN', '입고 줄 순번', 'Receipt Line Sequence Number', '', ck='UK, CK (>= 1)', d=''),
  cd('RECEIPT_LINE_HANDLING_CD', '입고 줄 처리 구분 코드', 'Receipt Line Handling Code', d='RECEIVE', desc='받음, 처리 대기, 미입고 반송, 미확인, 고객 물품 (WC-147 A, WC-148 A, WC-185 A). 받음만 재고와 선반 재고에 들어간다.', ck='CK (값 목록), CK (테이블 수준)')]),
 ('품목', items(' 미확인·고객 물품은 품목을 모르면 모두 NULL일 수 있다.') + [fk('INBOUND_PLAN_ID', '입고 예정 식별 번호', 'Inbound Plan Identifier', 'INV_INBOUND_PLAN', 'Y', '생산·구매·창고 이동 입고에서 받으면 필수(헤더 종류와 함께 앱 검사 + 매일 검증). 재고에는 입고 예정별 수량으로 알린다 (재고 IC-105 A).')]),
 ('수량', [q('PLANNED_QTY', '예정 수량', 'Planned Quantity', '지시 때 입고 예정에서 복사. 예고 없이 온 물건은 NULL.', 'Y'), q('COUNTED_QTY', '센 수량', 'Counted Quantity', '실제로 도착한 수량 (WC-148 A).', ck='CK (테이블 수준)'),
  q('RECEIVED_QTY', '받은 수량', 'Received Quantity', '재고에 넣은 수량. 센 수량 이하 (CHECK). 초과분은 입고 예정 수량을 늘린 뒤 받는다 (재고 IC-444 A).', ck='CK (테이블 수준)'), txt('CARTON_NO', '이동 상자 번호', 'Transfer Carton Number', 30, '창고 이동이면 피킹 줄에 적은 상자 번호. 찍으면 그 상자의 줄이 열린다 (WC-173 A).'),
  rev('RECEIPT_LINE_ID', '입고 줄', 'Receipt Line', 'SCM_RECEIPT_LINE')]),
 ('초과·오배송 처리', [adm('DECIDED_ADMIN_USER_ID', '처리 결정 관리자 식별 번호', 'Decided By Administrator Identifier', '처리 대기 줄을 받거나 돌려보내기로 정한 생산 담당. 수락하면 발주 변경 뒤 받는다 (WC-148 A, 생산·소싱 WC-226 A).'), ts('DECIDED_AT', '처리 결정 일시', 'Decided At', '결정 관리자와 함께 NULL / NOT NULL (CHECK).', ck='CK (테이블 수준)')]),
 ('고객 물품', [('UNIDENTIFIED_INBOUND_NO', '미확인 입고 번호', 'Unidentified Inbound Number', 'VARCHAR(13)', 'Y', '', 'UK, CK (형식), CK (테이블 수준)', '미확인이면 필수 (CHECK). 형식 CK `^UI[0-9]{6}-[0-9]{4}$`(클레임 CL-99 A). `UI` + 연월일 6자리 + `-` + 순번 4자리. 클레임 상품의 미확인 입고 번호가 이 값이다 (클레임 CL-26 A, WC-147 A). 예: `UI261212-0002`.'),
  fk('CLAIM_ITEM_ID', '연결된 클레임 상품 식별 번호', 'Linked Claim Item Identifier', 'CLM_CLAIM_ITEM', 'Y', '회수 운송장으로 온 고객 반품과 수선품의 클레임 상품 (WC-154 A, WC-185 A). 미확인 입고는 비워 두고 클레임 상품의 미확인 입고 번호로만 잇는다(한 입고를 여러 상품 행에 나눔, 클레임 CL-100 A).'),
  fk('KEEPING_LOCATION_ID', '고객 물품 보관 로케이션 식별 번호', 'Customer Goods Keeping Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '용도가 고객 물품 보관인 로케이션(앱 검사). 수선처로 나가 있으면 NULL이고 위치는 클레임 수선처로 안다 (WC-185 A).'),
  txt('GOODS_DESC', '고객 물품 설명', 'Customer Goods Description', 167, '겉모습과 상자 표시. 보낸 사람 이름·전화번호는 적지 않는다. 반출 뒤 NULL (WC-193 A). 예: 회색 니트 1벌, 메모 없음.'), js('GOODS_PHOTO_JSON', '고객 물품 사진 목록', 'Customer Goods Photo List', '경로, 크기, 해시, 올린 일시·관리자. 반출 뒤 NULL (WC-147 A, WC-193 A).'),
  ts('RELEASED_AT', '고객 물품 반출 일시', 'Customer Goods Released At', '고객에게 돌려보냈거나 회사 재고로 옮긴 시각 (WC-185 A). 회사 재고로 옮기는 것은 클레임 상품의 미확인 입고 번호로 연결되고 반품 검수가 끝난 경우만이다(앱 검사 + 매일 검증, 클레임 CL-100 A·CL-101 A). 그 밖의 반출은 고객 반송(반출 운송장)과 시스템 밖 법적 절차(결과 칸)뿐이다 (WC-198 B, WC-266 A). 주인을 못 찾은 물품은 법적 절차를 밟지 않으면 반출하지 않고 계속 보관한다 (WC-197 A).'), fk('RELEASED_WAYBILL_ID', '고객 물품 반출 운송장 식별 번호', 'Released Waybill Identifier', 'DLV_SHIPMENT_WAYBILL', 'Y', '고객에게 보낸 운송장 (WC-185 A).'),
  txt('LEGAL_DISPOSAL_RESULT_DESC', '법적 절차 처리 결과', 'Legal Disposal Result Description', 167, '주인을 끝내 찾지 못해 시스템 밖 법적 절차(법원 허가 자조매각·공탁, 민법 490조)로 내보냈으면 그 결과. 법원 허가 번호, 매각 금액, 공탁 번호를 적고 사람 이름·연락처는 적지 않는다. 값이 있으면 반출 일시가 있고 반출 운송장은 NULL (CHECK). 정리 배치가 지우지 않고 행 보관 기간까지 남긴다 (WC-266 A).', ck='CK (테이블 수준)'),
  ts('GOODS_INFO_PURGED_AT', '고객 물품 정보 파기 일시', 'Customer Goods Information Purged At', '정리 배치가 설명과 사진을 지운 시각. 개인정보 보유 공통 컬럼 4개는 두지 않고 이 칸으로 대신한다(고객 물품 줄이 하루 몇 건이라, 반영 해석).')]),
 ],
 idx=['UK `UK_SCM_RECEIPT_LINE_RECEIPT_ID_RECEIPT_LINE_SN` (`RECEIPT_ID`, `RECEIPT_LINE_SN`)', 'UK `UK_SCM_RECEIPT_LINE_REVERSED_RECEIPT_LINE_ID` (`REVERSED_RECEIPT_LINE_ID`)', 'UK `UK_SCM_RECEIPT_LINE_UNIDENTIFIED_INBOUND_NO` (`UNIDENTIFIED_INBOUND_NO`)',
      'IX `IX_SCM_RECEIPT_LINE_RECEIPT_LINE_HANDLING_CD` (`RECEIPT_LINE_HANDLING_CD`, `DECIDED_AT`) (처리 대기·미확인 감시)', *[f'IX `IX_SCM_RECEIPT_LINE_{c}` (`{c}`, FK)' for c in ('SKU_ID', 'FREEBIE_ITEM_ID', 'SUPPLY_ITEM_ID', 'INBOUND_PLAN_ID', 'CLAIM_ITEM_ID', 'KEEPING_LOCATION_ID', 'RELEASED_WAYBILL_ID', 'DECIDED_ADMIN_USER_ID')]],
 check=[ITEMS + " <= 1`이고 처리 구분이 `UNIDENTIFIED`, `CUSTOMER_GOODS`가 아니면 = 1 (WC-130 A, WC-147 A)",
  '`REVERSED_RECEIPT_LINE_ID IS NULL`이면 `0 <= RECEIVED_QTY AND RECEIVED_QTY <= COUNTED_QTY`, NOT NULL이면 `COUNTED_QTY <= RECEIVED_QTY AND RECEIVED_QTY <= 0` (WC-143 A, WC-148 A)',
  "처리 구분이 `RECEIVE`가 아니면 `RECEIVED_QTY = 0` (WC-147 A, WC-148 A)", "`RECEIPT_LINE_HANDLING_CD <> 'UNIDENTIFIED' OR (UNIDENTIFIED_INBOUND_NO IS NOT NULL AND KEEPING_LOCATION_ID IS NOT NULL)` (WC-147 A)", "`REGEXP_LIKE(UNIDENTIFIED_INBOUND_NO, '^UI[0-9]{6}-[0-9]{4}$')` (NULL이면 통과, 클레임 CL-99 A)", '`(DECIDED_ADMIN_USER_ID IS NULL) = (DECIDED_AT IS NULL)` (WC-148 A)',
  "`LEGAL_DISPOSAL_RESULT_DESC IS NULL OR (RECEIPT_LINE_HANDLING_CD IN ('UNIDENTIFIED', 'CUSTOMER_GOODS') AND RELEASED_AT IS NOT NULL AND RELEASED_WAYBILL_ID IS NULL)` (WC-266 A)"])

table(t='SCM_RECEIPT_INSPECTION', ko='입고 검수 작업', en='Receipt Inspection',
 desc='입고 작업의 검수 1번 = 1행. 생산·구매 입고는 표본, 택배 반송·창고 이동은 전수가 기본이다. 표본 불량이 기준을 넘으면 같은 작업을 전수로 바꾼다 (WC-152 A). 완료할 때마다 재고 원장·검수 줄·선반 재고를 한 트랜잭션에서 저장하고 적치 작업을 만들며 기다리던 확보를 바로 할당한다. '
      '부족분 정리는 마지막 도착분까지 끝나 입고 예정을 마감할 때 한 번만 한다 (WC-158 A, 재고 IC-481 A). 고객 반품의 검수 값은 클레임 상품이 갖고 이 테이블에는 만들지 않는다 (WC-154 A). 재고 원장 `RECEIPT_INSPECTION_ID`가 이 ID다.',
 basis='재고 IC-94 A, IC-114 A, IC-440 B, IC-481 A, 클레임 CL-27 A·CL-29 A, 생산·소싱 WC-227 A, WC-137 A, WC-139 A~WC-143 A, WC-152 A~WC-158 A', keep=K5,
 cols=[
 ('식별', [pk('RECEIPT_INSPECTION_ID', '입고 검수 작업', 'Receipt Inspection'), workno('INSPECTION_NO', '검수 번호', 'Inspection Number', 'IN'), fk('RECEIPT_ID', '입고 작업 식별 번호', 'Receipt Identifier', 'SCM_RECEIPT', 'N', '창고와 종류는 입고 작업에서 읽는다.'), status(), orig('Receipt Inspection', 'RECEIPT_INSPECTION_ID', '입고 검수 작업')]),
 ('방법', [cd('RECEIPT_INSPECTION_METHOD_CD', '입고 검수 방법 코드', 'Receipt Inspection Method Code', n=20, desc='전수 / 표본 (WC-152 A).', ck='CK (값 목록), CK (테이블 수준)'),
  ('SAMPLE_RT', '표본 비율 (%)', 'Sample Rate', 'DECIMAL(4,1)', 'Y', '', 'CK (0~100), CK (테이블 수준)', '표본으로 시작했으면 필수. 그때 정책값 `WAREHOUSE_POLICY.RECEIPT_SAMPLE_RT` 사본 (WC-152 A).'), ('ACCEPTABLE_DEFECT_RT', '표본 불량 허용 비율 (%)', 'Acceptable Defect Rate', 'DECIMAL(4,1)', 'Y', '', 'CK (0~100), CK (테이블 수준)', '표본 불량이 이 비율을 넘으면 전수로 바꾼다. 정책값 사본 (WC-152 A).'),
  ts('SWITCHED_TO_FULL_AT', '전수 전환 일시', 'Switched to Full Inspection At', '표본에서 전수로 바꾼 시각. 있으면 방법은 전수 (CHECK).', ck='CK (테이블 수준)')]),
 assign('도착 일시 + 종류별 정책값으로 자동 계산하고 관리자가 고칠 수 있다. 하도급 발주이면 법정 통지 기한(수령 뒤 10일)보다 늦게 정할 수 없다(앱 검사). 넘기면 알린다 (WC-155 A, 재고 IC-440 B).'), worktime(),
 ],
 idx=['UK `UK_SCM_RECEIPT_INSPECTION_INSPECTION_NO` (`INSPECTION_NO`)', 'IX `IX_SCM_RECEIPT_INSPECTION_WORK_STATUS_CD_TARGET_AT` (`WORK_STATUS_CD`, `TARGET_AT`) (지연 감시)', *[f'IX `IX_SCM_RECEIPT_INSPECTION_{c}` (`{c}`, FK)' for c in ('RECEIPT_ID', 'ORIGINAL_RECEIPT_INSPECTION_ID', 'ASSIGNED_ADMIN_USER_ID')]],
 check=wck() + ["`REGEXP_LIKE(INSPECTION_NO, '^IN[0-9]{6}-[0-9]{4}$')` (WC-142 A)", "`RECEIPT_INSPECTION_METHOD_CD = 'FULL' OR (SAMPLE_RT IS NOT NULL AND ACCEPTABLE_DEFECT_RT IS NOT NULL AND SWITCHED_TO_FULL_AT IS NULL)` (WC-152 A)"])

table(t='SCM_RECEIPT_INSPECTION_LINE', ko='입고 검수 줄 (품목·로트별 결과)', en='Receipt Inspection Line',
 desc='입고 줄 × 로트마다 1행. 정상 + 불량 + 보류 = 검수한 수량이다 (CHECK, WC-153 A). 불량 사유별 수량과 사진은 JSON이고 사유 값은 재고 불량 사유 그룹이다 (재고 IC-114 A, WC-156 A). 로트 라벨 스캔 결과도 이 줄에 남긴다 (WC-157 A, 상품 PC-147 A). '
      '예: 코트 M 40벌 = 정상 36 + 불량 3(단추 2, 오염 1) + 보류 1.',
 basis='재고 IC-105 A, IC-114 A, 상품 PC-147 A, WC-131 A, WC-143 A, WC-153 A, WC-156 A, WC-157 A', keep=K5,
 cols=[
 ('식별', [pk('RECEIPT_INSPECTION_LINE_ID', '입고 검수 줄', 'Receipt Inspection Line'), fk('RECEIPT_INSPECTION_ID', '입고 검수 작업 식별 번호', 'Receipt Inspection Identifier', 'SCM_RECEIPT_INSPECTION', 'N', '', 'UK'), fk('RECEIPT_LINE_ID', '입고 줄 식별 번호', 'Receipt Line Identifier', 'SCM_RECEIPT_LINE', 'N', '품목과 입고 예정은 입고 줄에서 읽는다.', 'UK'),
  fk('STOCK_LOT_ID', '로트 식별 번호', 'Stock Lot Identifier', 'SCM_STOCK_LOT', 'N', '라벨 제조연월로 로트를 찾거나 만든다. 로트 품목 = 입고 줄 품목은 앱 검사 + 매일 검증 (WC-131 A).', 'UK')]),
 ('결과', [q('INSPECTED_QTY', '검수한 수량', 'Inspected Quantity', '이 줄이 책임지는 전체 수량. 표본이면 열어 보지 않은 물건도 포함한다.', ck='CK (테이블 수준)', d=''), q('NORMAL_QTY', '정상 수량', 'Normal Quantity', '', ck='CK (테이블 수준)'), q('DEFECTIVE_QTY', '불량 수량', 'Defective Quantity', '재고 원장은 불량 사유마다 1행 (WC-153 A).', ck='CK (테이블 수준)'),
  q('HOLD_QTY', '보류 수량', 'Hold Quantity', '확인이 더 필요한 수량. 재고 보류 건을 만든다.', ck='CK (테이블 수준)'), q('OPENED_QTY', '열어 본 수량', 'Opened Quantity', '실제로 열어 확인한 수량. 전수이면 검수한 수량과 같다(앱 검사). 예: 100벌 중 10.', 'Y'),
  js('DEFECT_REASON_JSON', '불량 사유별 수량', 'Defect Reason Quantities', '재고 불량 사유 그룹 값별 수량. 합계 = 불량 수량(앱 검사). 예: {"HARDWARE":2,"STAIN":1} (WC-153 A).'), js('DEFECT_PHOTO_JSON', '불량 사진 목록', 'Defect Photo List', '경로, 크기, 해시, 올린 일시·관리자, 불량 사유. 생산 입고에서 불량이 1 이상이면 1장 이상 필수(앱 검사, WC-156 A).')]),
 ('라벨 확인', [q('LABEL_SCANNED_QTY', '라벨 스캔 수량', 'Label Scanned Quantity', '로트 라벨 바코드를 찍어 본 수량 (WC-157 A).'), q('LABEL_FAILED_QTY', '라벨 스캔 실패 수량', 'Label Scan Failed Quantity', '잘못 붙은 라벨. 고쳐 다시 찍으면 줄인다. 남은 실패 수량은 불량 + 보류 이하여야 완료된다 (CHECK, WC-157 A).', ck='CK (>= 0), CK (테이블 수준)'),
  ts('LABEL_SCANNED_AT', '라벨 확인 일시', 'Label Scanned At', '스캔 수량이 1 이상이면 필수 (CHECK).', ck='CK (테이블 수준)')]),
 ('정정', [rev('RECEIPT_INSPECTION_LINE_ID', '입고 검수 줄', 'Receipt Inspection Line', 'SCM_RECEIPT_INSPECTION_LINE')]),
 ],
 idx=['UK 함수 인덱스: `UK_SCM_RECEIPT_INSPECTION_LINE_TARGET` `(RECEIPT_INSPECTION_ID, RECEIPT_LINE_ID, STOCK_LOT_ID, (COALESCE(REVERSED_RECEIPT_INSPECTION_LINE_ID, 0)))` (검수 작업 안에서 입고 줄 × 로트 하나, 정정 작업은 반대 줄과 맞는 줄)', 'UK `UK_SCM_RECEIPT_INSPECTION_LINE_REVERSED` (`REVERSED_RECEIPT_INSPECTION_LINE_ID`)',
      'IX `IX_SCM_RECEIPT_INSPECTION_LINE_RECEIPT_LINE_ID` (`RECEIPT_LINE_ID`, FK)', 'IX `IX_SCM_RECEIPT_INSPECTION_LINE_STOCK_LOT_ID` (`STOCK_LOT_ID`, FK)'],
 check=['`NORMAL_QTY + DEFECTIVE_QTY + HOLD_QTY = INSPECTED_QTY` (WC-153 A)', '`REVERSED_RECEIPT_INSPECTION_LINE_ID IS NULL`이면 네 수량 모두 0 이상, NOT NULL이면 모두 0 이하 (WC-143 A)',
  '`REVERSED_RECEIPT_INSPECTION_LINE_ID IS NOT NULL OR LABEL_FAILED_QTY <= DEFECTIVE_QTY + HOLD_QTY`이고 `LABEL_FAILED_QTY <= LABEL_SCANNED_QTY` (WC-157 A)', '`LABEL_SCANNED_QTY = 0 OR LABEL_SCANNED_AT IS NOT NULL` (WC-157 A)'])

# ---- 피킹·포장
table(t='SCM_PICKING', ko='피킹 작업', en='Picking Work',
 desc='작업자 한 명이 한 번 도는 피킹 = 1행. 배송의 작업 지시 트랜잭션에서 만들고 배송 상태는 바꾸지 않는다 (WC-160 A). 기본은 카트 칸마다 주문 하나(10~20건), 할인 행사 때만 총량 피킹이다 (WC-159 A). 부산 → 이천 이동도 이 작업을 "창고 이동" 종류로 쓴다 (WC-171 A). 예: `PK261212-0031` 이천 A 구역 주문 15건, 목표 15:00.',
 basis='재고 IC-358 C, 배송 3-1 A, WC-137 A, WC-140 B~WC-143 A, WC-159 A, WC-160 A, WC-171 A, WC-193 A', keep=K3,
 cols=[
 ('식별', [pk('PICKING_ID', '피킹 작업', 'Picking'), workno('PICKING_NO', '피킹 번호', 'Picking Number', 'PK'), W, cd('PICKING_TYPE_CD', '피킹 종류 코드', 'Picking Type Code', n=20, desc='고객 출고 / 창고 이동 (WC-171 A). 줄의 대상 칸과 맞는지는 앱 검사 + 매일 검증.'),
  status(desc='대기, 진행 중, 완료, 취소. 하루 수백 건이라 공통 상태 이력에 남기지 않고 이 행의 일시와 작업자만 본다 (WC-140 B).')]),
 ('방식', [cd('PICKING_METHOD_CD', '피킹 방식 코드', 'Picking Method Code', n=20, d='CART_SLOT', desc='카트 칸 / 총량. 총량도 줄은 주문별로 나뉘고 화면만 합계로 보인다 (WC-159 A).'), fk('ZONE_ID', '구역 식별 번호', 'Zone Identifier', 'SCM_ZONE', 'Y', '한 구역만 도는 작업이면 채운다 (WC-160 A).'),
  fk('PACKING_LOCATION_ID', '포장장 로케이션 식별 번호', 'Packing Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'N', '꺼낸 물건을 옮겨 둘 자리. 용도가 포장 대기인 로케이션(앱 검사, WC-179 A).'), txt('CART_NO', '카트 번호', 'Cart Number', 20, '카트 칸 방식에서 쓰는 카트.')]),
 assign('택배 마감 시간대는 이 시각으로 거른다 (WC-160 A). 예: 15:00.'), worktime(),
 ],
 idx=['UK `UK_SCM_PICKING_PICKING_NO` (`PICKING_NO`)', 'IX `IX_SCM_PICKING_WAREHOUSE_ID_WORK_STATUS_CD` (`WAREHOUSE_ID`, `WORK_STATUS_CD`, `TARGET_AT`) (작업 목록, FK)', *[f'IX `IX_SCM_PICKING_{c}` (`{c}`, FK)' for c in ('ZONE_ID', 'PACKING_LOCATION_ID', 'ASSIGNED_ADMIN_USER_ID')]],
 check=wck() + ["`REGEXP_LIKE(PICKING_NO, '^PK[0-9]{6}-[0-9]{4}$')` (WC-142 A)"])

table(t='SCM_PICKING_LINE', ko='피킹 줄 (꺼낼 선반과 수량)', en='Picking Line',
 desc='출고 요청 상품(또는 이동 입고 예정) × 선반·로트마다 1행. 지시 때 로트 순서(미상 → 제조연월 이른 것), 한 선반에서 다 채울 수 있는 곳, 피킹 순번 순으로 선반을 고른다 (WC-161 A). 작업자가 같은 품목의 다른 선반에서 꺼냈으면 실제 선반을 적는다. '
      '선반에 없으면 다른 선반 줄을 새로 만들고, 적치를 기다리는 물건이 있으면 적치 대기로 두고, 어디에도 없을 때만 결품으로 등록한다 (WC-162 A). 꺼내는 트랜잭션에서 선반 재고를 포장장으로 옮기고 출발할 때 포장장에서 뺀다 (WC-179 A).',
 basis='재고 1-4 A, 4-7 A, IC-518 B, 배송 DC-2 A·DC-64 A·DC-79 C·DC-175 A, WC-134 A, WC-159 A~WC-163 A, WC-165 A, WC-167 A, WC-171 A, WC-173 A, WC-179 A', keep=K3,
 cols=[
 ('식별', [pk('PICKING_LINE_ID', '피킹 줄', 'Picking Line'), fk('PICKING_ID', '피킹 작업 식별 번호', 'Picking Identifier', 'SCM_PICKING', 'N', '', 'UK'), q('PICKING_LINE_SN', '피킹 줄 순번', 'Picking Line Sequence Number', '걷는 순서.', ck='UK, CK (>= 1)', d=''),
  cd('PICKING_LINE_STATUS_CD', '피킹 줄 상태 코드', 'Picking Line Status Code', d='WAITING', desc='대기, 적치 대기, 꺼냄, 다른 선반으로 바꿈, 결품, 사은품 부족, 취소, 되돌림, 출발 (WC-162 A, WC-163 A, WC-167 A).', ck='CK (값 목록), CK (테이블 수준)')]),
 ('대상', [fk('SHIPMENT_REQUEST_ITEM_ID', '출고 요청 상품 식별 번호', 'Shipment Request Item Identifier', 'DLV_SHIPMENT_REQUEST_ITEM', 'Y', '고객 출고. 사은품 줄도 같다 (WC-160 A, WC-167 A). 이동 입고 예정과 둘 중 하나 (CHECK). 줄 합계 ≤ 요청 남은 수량은 앱 검사.', 'CK (테이블 수준)'),
  fk('TRANSFER_INBOUND_PLAN_ID', '이동 입고 예정 식별 번호', 'Transfer Inbound Plan Identifier', 'INV_INBOUND_PLAN', 'Y', '창고 이동 (WC-171 A).', 'CK (테이블 수준)'), fk('REPLACED_PICKING_LINE_ID', '바꾸기 전 피킹 줄 식별 번호', 'Replaced Picking Line Identifier', 'SCM_PICKING_LINE', 'Y', '선반에 없어 다른 선반 줄을 새로 만들었으면 앞 줄. 비어 있던 선반은 이상 선반 실사로 올린다 (WC-162 A).')]),
 ('지시', [fk('INSTRUCTED_LOCATION_ID', '지시 로케이션 식별 번호', 'Instructed Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '적치 대기이면 NULL (CHECK).', 'CK (테이블 수준)'), fk('INSTRUCTED_STOCK_LOT_ID', '지시 로트 식별 번호', 'Instructed Stock Lot Identifier', 'SCM_STOCK_LOT', 'Y', '', 'CK (테이블 수준)'), q('INSTRUCTED_QTY', '지시 수량', 'Instructed Quantity', '', ck='CK (>= 1)', d=''),
  q('CART_SLOT_SN', '카트 칸 번호', 'Cart Slot Number', '카트 칸 방식 (WC-159 A). 예: 3.', 'Y', 'CK (>= 1)'), q('PLANNED_BOX_SN', '예정 박스 순번', 'Planned Box Sequence Number', '묶음 불가 상품은 다른 순번을 받는다. 수량이 두 박스로 갈리면 줄도 나눈다 (WC-165 A, 배송 DC-175 A).', 'Y', 'CK (>= 1)'),
  ('RECOMMENDED_BOX_SIZE_CD', '추천 박스 규격 코드', 'Recommended Box Size Code', 'VARCHAR(20)', 'Y', '', 'CK (값 목록)', '상품 박스 규격으로 계산한 추천. 실제 쓴 박스는 운송장에 남는다 (WC-165 A, 배송 DC-178 A). 공유 그룹 `BOX_SIZE`.')]),
 ('꺼냄', [fk('PICKED_LOCATION_ID', '꺼낸 로케이션 식별 번호', 'Picked Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '', 'CK (테이블 수준)'), fk('PICKED_STOCK_LOT_ID', '꺼낸 로트 식별 번호', 'Picked Stock Lot Identifier', 'SCM_STOCK_LOT', 'Y', '', 'CK (테이블 수준)'), q('PICKED_QTY', '꺼낸 수량', 'Picked Quantity', '지시 수량 이하 (CHECK).', ck='CK (>= 0), CK (테이블 수준)'),
  CONF('꺼냈으면 필수 (CHECK).'), ts('PICKED_AT', '꺼낸 일시', 'Picked At', '', ck='CK (테이블 수준)'), adm('PICKED_ADMIN_USER_ID', '꺼낸 관리자 식별 번호', 'Picked By Administrator Identifier'), ts('SORTED_AT', '분류 확인 일시', 'Sorted At', '총량 피킹에서 주문별로 나눈 시각 (WC-159 A).'), adm('SORTED_ADMIN_USER_ID', '분류 관리자 식별 번호', 'Sorted By Administrator Identifier'),
  ts('DEPARTED_AT', '출발 일시', 'Departed At', '배송 출발 확정(또는 이동 출발)과 같은 트랜잭션. 포장장 선반 재고를 함께 뺀다 (WC-179 A).', ck='CK (테이블 수준)'), txt('CARTON_NO', '이동 상자 번호', 'Transfer Carton Number', 30, '창고 이동에서 담은 상자 (WC-173 A).')]),
 ('결품', [q('SHORTAGE_QTY', '결품 수량', 'Shortage Quantity', '어느 선반에도 없던 수량. 상태가 결품이면 1 이상 (CHECK).', ck='CK (>= 0), CK (테이블 수준)'), ('SHORTAGE_NOTICE_NO', '결품 통지 번호', 'Shortage Notice Number', 'VARCHAR(40)', 'Y', '', 'UK, CK (테이블 수준)', '결품이면 필수. 피킹 번호 + 줄 순번에서 하이픈을 뺀 값 (WC-162 A). 배송 결품 처리 키 `DLV_PICK:{출고 요청 상품 ID}:{결품 통지 번호}`의 뒷부분이다. 예: `PK2612120031L03`.')]),
 ],
 idx=['UK `UK_SCM_PICKING_LINE_PICKING_ID_PICKING_LINE_SN` (`PICKING_ID`, `PICKING_LINE_SN`)', 'UK `UK_SCM_PICKING_LINE_SHORTAGE_NOTICE_NO` (`SHORTAGE_NOTICE_NO`)',
      *[f'IX `IX_SCM_PICKING_LINE_{c}` (`{c}`, FK)' for c in ('SHIPMENT_REQUEST_ITEM_ID', 'TRANSFER_INBOUND_PLAN_ID', 'REPLACED_PICKING_LINE_ID', 'INSTRUCTED_LOCATION_ID', 'INSTRUCTED_STOCK_LOT_ID', 'PICKED_LOCATION_ID', 'PICKED_STOCK_LOT_ID', 'PICKED_ADMIN_USER_ID', 'SORTED_ADMIN_USER_ID')]],
 check=['`(SHIPMENT_REQUEST_ITEM_ID IS NULL) <> (TRANSFER_INBOUND_PLAN_ID IS NULL)` (WC-160 A, WC-171 A)', '`PICKED_QTY + SHORTAGE_QTY <= INSTRUCTED_QTY` (WC-162 A)',
  '`(PICKED_QTY = 0) = (PICKED_AT IS NULL)`이고 꺼냈으면 `PICKED_LOCATION_ID`, `PICKED_STOCK_LOT_ID`, `PICKED_ADMIN_USER_ID`, `CONFIRM_METHOD_CD` 모두 NOT NULL (WC-161 A)',
  "`(PICKING_LINE_STATUS_CD = 'SHORTAGE') = (SHORTAGE_QTY >= 1)`이고 `(SHORTAGE_QTY >= 1) = (SHORTAGE_NOTICE_NO IS NOT NULL)` (WC-162 A). 지시보다 적게 꺼낸 나머지는 새 줄로 나눈다", "`(INSTRUCTED_LOCATION_ID IS NULL) = (INSTRUCTED_STOCK_LOT_ID IS NULL)`이고 `PICKING_LINE_STATUS_CD <> 'WAITING' OR INSTRUCTED_LOCATION_ID IS NOT NULL` (WC-161 A)",
  "`(PICKING_LINE_STATUS_CD = 'DEPARTED') = (DEPARTED_AT IS NOT NULL)`이고 출발이면 `PICKED_QTY >= 1` (WC-179 A)"])

table(t='SCM_PACK_VERIFICATION', ko='포장 확인 기록 (박스 확인 1번)', en='Pack Verification Log',
 desc='운송장(박스) × 확인 순번마다 1행. 배송 운송장은 마지막 확인 결과만 갖고, 줄별 스캔 내역과 앞선 확인 기록은 여기에 남는다 (WC-164 A, 배송 DC-77 B). 고객이 빠졌다고 할 때 누락을 가리는 근거다 (배송 DC-37 A). 담은 수량을 고쳐 다시 확인하면 새 행을 만든다 (배송 DC-155 A). '
      '예: 코트 M 2벌(한 벌 1,250g) 박스가 1,400g이면 화면이 누락을 알린다.',
 basis='배송 DC-37 A, DC-77 B, DC-155 A, DC-205 A, WC-137 A, WC-164 A, WC-186 A', delete='고치지 않는다. 보관 기간이 지나면 배치가 지운다 (WC-193 A)', keep='확인 일시 + 정책값 `WAREHOUSE_POLICY.WORK_RECORD_RETENTION_PERIOD` 36개월 (WC-193 A)',
 cols=[
 ('식별', [pk('PACK_VERIFICATION_ID', '포장 확인 기록', 'Pack Verification'), fk('WAYBILL_ID', '운송장 식별 번호', 'Waybill Identifier', 'DLV_SHIPMENT_WAYBILL', 'N', '', 'UK'), q('PACK_VERIFICATION_SN', '포장 확인 순번', 'Pack Verification Sequence Number', '1부터. 가장 큰 순번이 운송장의 포장 확인 칸과 같다(매일 검증).', ck='UK, CK (>= 1)', d='')]),
 ('확인', [cd('PACK_VERIFICATION_METHOD_CD', '박스 포장 확인 방식 코드', 'Box Packing Verification Method Code', desc='배송 그룹을 같이 쓴다. 한 줄이라도 수기이면 수기 (배송 DC-77 B, DC-205 A).'), js('PACKED_LINE_JSON', '줄별 확인 내역', 'Packed Line Details', '출고 요청 상품 ID, 로트 ID, 스캔 수량, 수기 수량 목록 (WC-164 A). 예: [{"requestItemId":6,"lotId":12,"scanned":2,"manual":0}].'),
  ts('VERIFIED_AT', '포장 확인 일시', 'Verified At', '', 'N'), adm('VERIFIED_ADMIN_USER_ID', '포장 확인 관리자 식별 번호', 'Verified By Administrator Identifier', '', 'N')]),
 ('무게', [q('MEASURED_WEIGHT_GRAM_VAL', '잰 박스 무게 (그램)', 'Measured Box Weight in Grams', '확인할 때마다의 무게. 같은 트랜잭션에서 운송장 `WEIGHT_GRAM_VAL`에는 마지막 값만 적는다 (반영 해석).', 'Y', 'CK (> 0)'), q('EXPECTED_WEIGHT_GRAM_VAL', '예상 박스 무게 (그램)', 'Expected Box Weight in Grams', '로트 실측 무게 × 수량의 합 (WC-186 A). 실측이 없는 품목이 있으면 NULL. 차이가 정책값을 넘으면 화면이 알리고 막지는 않는다.', 'Y', 'CK (> 0)')]),
 ],
 idx=['UK `UK_SCM_PACK_VERIFICATION_WAYBILL_ID_PACK_VERIFICATION_SN` (`WAYBILL_ID`, `PACK_VERIFICATION_SN`)', 'IX `IX_SCM_PACK_VERIFICATION_VERIFIED_ADMIN_USER_ID` (`VERIFIED_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_PACK_VERIFICATION_VERIFIED_AT` (`VERIFIED_AT`) (보관 기한 삭제)'])

# ---- 선반 이동 작업
table(t='SCM_RELOCATION', ko='선반 이동 작업 (적치·보충·정리·되돌리기)', en='Relocation Work',
 desc='창고 안에서 선반을 옮기는 지시 1건 = 1행. 유형 코드로 적치, 보충, 자리 정리, 되돌리기를 함께 담는다 (WC-149 A). 검수를 완료하면 적치 작업이 자동으로 생기고, 보충은 배치가 대표 로케이션이 인기 상품 피킹 구역에 있고 남은 수량이 적치 한도의 정책값 비율 아래인 상품에 만든다 (WC-169 A). '
      '꺼낸 주문이 취소되면 되돌리기 작업이 끝날 때 재고 할당을 푼다 (WC-163 A). 예: 니트 M 한도 40벌 중 9벌 남음 → 31벌 보충.',
 basis='재고 4-7 A, 배송 DC-2 A, WC-137 A, WC-140 B~WC-143 A, WC-149 A~WC-151 A, WC-154 A, WC-163 A, WC-169 A', keep=K3,
 cols=[
 ('식별', [pk('RELOCATION_ID', '선반 이동 작업', 'Relocation'), workno('RELOCATION_NO', '선반 이동 번호', 'Relocation Number', 'MV'), W, cd('RELOCATION_TYPE_CD', '선반 이동 유형 코드', 'Relocation Type Code', n=20, desc='적치, 보충, 자리 정리, 되돌리기 (WC-149 A).'), status(),
  fk('RECEIPT_INSPECTION_ID', '적치 근거 입고 검수 식별 번호', 'Source Receipt Inspection Identifier', 'SCM_RECEIPT_INSPECTION', 'Y', '검수 완료로 생긴 적치이면 채운다. 고객 반품 적치는 줄의 입고 줄로 잇는다 (WC-154 A).')]),
 assign(), worktime(),
 ],
 idx=['UK `UK_SCM_RELOCATION_RELOCATION_NO` (`RELOCATION_NO`)', 'IX `IX_SCM_RELOCATION_WAREHOUSE_ID_WORK_STATUS_CD` (`WAREHOUSE_ID`, `WORK_STATUS_CD`, `TARGET_AT`) (작업 목록, FK)', 'IX `IX_SCM_RELOCATION_RECEIPT_INSPECTION_ID` (`RECEIPT_INSPECTION_ID`, FK)', 'IX `IX_SCM_RELOCATION_ASSIGNED_ADMIN_USER_ID` (`ASSIGNED_ADMIN_USER_ID`, FK)',
      '여러 행 조건 (애플리케이션 검사): 같은 피킹 선반·품목에 끝나지 않은 보충 작업이 있으면 또 만들지 않는다 (WC-169 A)'],
 check=wck() + ["`REGEXP_LIKE(RELOCATION_NO, '^MV[0-9]{6}-[0-9]{4}$')` (WC-142 A)"])

table(t='SCM_RELOCATION_LINE', ko='선반 이동 작업 줄', en='Relocation Work Line',
 desc='로트 × 나온 선반 × 추천 선반마다 1행. 적치 추천은 ① 대표 로케이션 ② 같은 품목이 이미 있는 선반 ③ 같은 구역의 빈 선반 순이고 혼적 규칙과 적치 한도를 넘으면 다음으로 간다 (WC-150 A). 추천 선반과 실제로 넣은 선반을 모두 남긴다. '
      '기다리던 주문이 있으면 그 수량만큼 출고 대기 선반(보관·피킹 용도)을 추천한다 (WC-151 A). 예: 코트 M 38벌 = `A-01-03` 8벌 + 빈 선반 30벌.',
 basis='WC-136 A, WC-149 A~WC-151 A, WC-154 A, WC-163 A, WC-172 A', keep=K3,
 cols=[
 ('식별', [pk('RELOCATION_LINE_ID', '선반 이동 작업 줄', 'Relocation Line'), fk('RELOCATION_ID', '선반 이동 작업 식별 번호', 'Relocation Identifier', 'SCM_RELOCATION', 'N', '', 'UK'), q('RELOCATION_LINE_SN', '선반 이동 줄 순번', 'Relocation Line Sequence Number', '', ck='UK, CK (>= 1)', d=''), fk('STOCK_LOT_ID', '로트 식별 번호', 'Stock Lot Identifier', 'SCM_STOCK_LOT', 'N')]),
 ('지시', [fk('FROM_LOCATION_ID', '나온 로케이션 식별 번호', 'From Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'N', '적치는 검수장, 보충은 보관 선반, 되돌리기는 포장장.'), fk('RECOMMENDED_LOCATION_ID', '추천 로케이션 식별 번호', 'Recommended Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '맞는 선반을 못 찾으면 NULL (WC-150 A).'), q('INSTRUCTED_QTY', '지시 수량', 'Instructed Quantity', '', ck='CK (>= 1)', d='')]),
 ('결과', [fk('TO_LOCATION_ID', '들어간 로케이션 식별 번호', 'To Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '실제로 넣은 선반 (WC-149 A).', 'CK (테이블 수준)'), q('MOVED_QTY', '옮긴 수량', 'Moved Quantity', '지시 수량 이하. 선반 여러 곳에 나눠 넣으면 줄을 나눈다.', ck='CK (>= 0), CK (테이블 수준)'), CONF('옮겼으면 필수 (CHECK).'), ts('MOVED_AT', '옮긴 일시', 'Moved At', '', ck='CK (테이블 수준)'), adm('MOVED_ADMIN_USER_ID', '옮긴 관리자 식별 번호', 'Moved By Administrator Identifier')]),
 ('근거', [fk('RECEIPT_LINE_ID', '입고 줄 식별 번호', 'Receipt Line Identifier', 'SCM_RECEIPT_LINE', 'Y', '고객 반품 적치이면 그 입고 줄 (WC-154 A).'), fk('PICKING_LINE_ID', '되돌리는 피킹 줄 식별 번호', 'Returned Picking Line Identifier', 'SCM_PICKING_LINE', 'Y', '되돌리기이면 취소된 피킹 줄 (WC-163 A).')]),
 ],
 idx=['UK `UK_SCM_RELOCATION_LINE_RELOCATION_ID_RELOCATION_LINE_SN` (`RELOCATION_ID`, `RELOCATION_LINE_SN`)', *[f'IX `IX_SCM_RELOCATION_LINE_{c}` (`{c}`, FK)' for c in ('STOCK_LOT_ID', 'FROM_LOCATION_ID', 'RECOMMENDED_LOCATION_ID', 'TO_LOCATION_ID', 'MOVED_ADMIN_USER_ID', 'RECEIPT_LINE_ID', 'PICKING_LINE_ID')]],
 check=['`MOVED_QTY <= INSTRUCTED_QTY`이고 `(MOVED_QTY = 0) = (MOVED_AT IS NULL)`, 옮겼으면 `TO_LOCATION_ID`, `MOVED_ADMIN_USER_ID`, `CONFIRM_METHOD_CD` 모두 NOT NULL (WC-149 A)', '`TO_LOCATION_ID IS NULL OR TO_LOCATION_ID <> FROM_LOCATION_ID`'])

# ---- 실사
table(t='SCM_STOCKTAKE', ko='실사 작업', en='Stocktake Work',
 desc='실사 1건 = 1행. 순환, 이상 선반, 전수를 종류 코드로 나누고 전수는 구역마다 작업을 나눈다 (WC-174 A). 매일 새벽 배치가 등급별 주기를 가장 많이 넘긴 선반부터 하루 한도만큼 순환 실사를 만들고, 결품·대사 차이가 난 선반은 바로 이상 선반 실사로 만든다 (WC-175 A). '
      '선반 재고를 처음 넣는 창고 전환도 전수 실사로 한다 (WC-188 A). 재고 실사 조정의 선택 값 `WMS_COUNT:` ID가 이 작업이다 (재고 IC-91 A).',
 basis='재고 1-8 A, IC-4 A, IC-21 B, IC-91 A, WC-137 A, WC-140 B, WC-142 A, WC-174 A~WC-178 A, WC-188 A, WC-189 A', keep=K3,
 cols=[
 ('식별', [pk('STOCKTAKE_ID', '실사 작업', 'Stocktake'), workno('STOCKTAKE_NO', '실사 번호', 'Stocktake Number', 'ST'), W, cd('STOCKTAKE_TYPE_CD', '실사 종류 코드', 'Stocktake Type Code', n=20, desc='순환, 이상 선반, 전수 (WC-174 A).'),
  status('STOCKTAKE_STATUS_CD', '실사 상태 코드', 'Stocktake Status Code', '공통 4개에 재실사 대기와 확정 대기를 더한다 (WC-140 B, 반영 해석). 바꾼 기록은 공통 상태 이력.')]),
 ('대상', [fk('ZONE_ID', '구역 식별 번호', 'Zone Identifier', 'SCM_ZONE', 'Y', '구역별 전수 실사 (WC-174 A).'), fk('PICKING_LINE_ID', '계기 피킹 줄 식별 번호', 'Triggering Picking Line Identifier', 'SCM_PICKING_LINE', 'Y', '꺼내려던 선반이 비어 있어 생긴 이상 선반 실사 (WC-162 A).'), fk('STOCK_EXCEPTION_ID', '계기 재고 예외 식별 번호', 'Triggering Stock Exception Identifier', 'INV_STOCK_EXCEPTION', 'Y', '재고·창고 대사 차이로 생긴 이상 선반 실사 (WC-175 A).')]),
 assign(), ('확정', [adm('CONFIRMED_ADMIN_USER_ID', '실사 확정 관리자 식별 번호', 'Confirmed By Administrator Identifier', '창고 책임자. 완료이면 필수 (CHECK, WC-189 A).')]), worktime('STOCKTAKE_STATUS_CD'),
 ],
 idx=['UK `UK_SCM_STOCKTAKE_STOCKTAKE_NO` (`STOCKTAKE_NO`)', 'IX `IX_SCM_STOCKTAKE_WAREHOUSE_ID_STOCKTAKE_STATUS_CD` (`WAREHOUSE_ID`, `STOCKTAKE_STATUS_CD`, `TARGET_AT`) (작업 목록, FK)', *[f'IX `IX_SCM_STOCKTAKE_{c}` (`{c}`, FK)' for c in ('ZONE_ID', 'PICKING_LINE_ID', 'STOCK_EXCEPTION_ID', 'ASSIGNED_ADMIN_USER_ID', 'CONFIRMED_ADMIN_USER_ID')]],
 check=wck('STOCKTAKE_STATUS_CD') + ["`REGEXP_LIKE(STOCKTAKE_NO, '^ST[0-9]{6}-[0-9]{4}$')` (WC-142 A)", "`STOCKTAKE_STATUS_CD <> 'COMPLETED' OR CONFIRMED_ADMIN_USER_ID IS NOT NULL` (WC-189 A)"])

table(t='SCM_STOCKTAKE_LINE', ko='실사 줄 (선반·로트별 센 수량)', en='Stocktake Line',
 desc='실사 작업 × 로케이션 × 로트마다 1행. 장부에 없던 물건을 찾으면 줄을 더한다 (WC-174 A). 세기 시작한 줄의 선반은 새 피킹·보충 대상에서 빠지고, 장부 수량은 그때 복사해 세는 사람에게 보이지 않는다 (WC-176 A, WC-177 A). '
      '차이가 나면 다른 작업자가 한 번 더 세고 두 번째 수량으로 확정한다. 품목 합계가 같으면 선반 수량만 고치고, 다르면 재고 예외로 넘겨 승인된 실사 조정과 같은 트랜잭션에서 선반 수량도 고친다. 예: 장부 9, 첫 번째 8, 두 번째 8 → 확정 8.',
 basis='재고 IC-21 B, IC-91 A, IC-110 A, WC-174 A, WC-176 A~WC-178 A', keep=K3,
 cols=[
 ('식별', [pk('STOCKTAKE_LINE_ID', '실사 줄', 'Stocktake Line'), fk('STOCKTAKE_ID', '실사 작업 식별 번호', 'Stocktake Identifier', 'SCM_STOCKTAKE', 'N', '', 'UK'), fk('LOCATION_ID', '로케이션 식별 번호', 'Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'N', '', 'UK'), fk('STOCK_LOT_ID', '로트 식별 번호', 'Stock Lot Identifier', 'SCM_STOCK_LOT', 'N', '', 'UK')]),
 ('장부', [q('BOOK_QTY', '장부 수량', 'Book Quantity', '세기 시작할 때 선반 수량 사본. 장부에 없던 물건은 0. 세는 화면에는 보이지 않는다 (WC-176 A, WC-177 A). 선반 재고를 처음 넣는 전환 실사는 장부가 없어 NULL이다 (WC-188 A, 반영 해석).', 'Y', 'CK (>= 0), CK (테이블 수준)'), ts('COUNT_STARTED_AT', '세기 시작 일시', 'Count Started At', '이 시각부터 확정까지 그 선반은 새 피킹·보충에서 빠진다 (WC-176 A).', ck='CK (테이블 수준)')]),
 ('센 수량', [q('FIRST_COUNTED_QTY', '첫 번째 센 수량', 'First Counted Quantity', '', 'Y', 'CK (>= 0), CK (테이블 수준)'), ts('FIRST_COUNTED_AT', '첫 번째 센 일시', 'First Counted At', '', ck='CK (테이블 수준)'), adm('FIRST_COUNTED_ADMIN_USER_ID', '첫 번째 센 관리자 식별 번호', 'First Counted By Administrator Identifier'),
  q('SECOND_COUNTED_QTY', '두 번째 센 수량', 'Second Counted Quantity', '첫 수량이 장부와 다를 때만 (WC-177 A).', 'Y', 'CK (>= 0), CK (테이블 수준)'), ts('SECOND_COUNTED_AT', '두 번째 센 일시', 'Second Counted At', '', ck='CK (테이블 수준)'), adm('SECOND_COUNTED_ADMIN_USER_ID', '두 번째 센 관리자 식별 번호', 'Second Counted By Administrator Identifier', '첫 번째와 다른 사람 (CHECK, WC-177 A).')]),
 ('확정', [q('CONFIRMED_QTY', '확정 수량', 'Confirmed Quantity', '두 번째가 있으면 두 번째, 없으면 첫 번째 (CHECK).', 'Y', 'CK (>= 0), CK (테이블 수준)'), ts('LINE_CONFIRMED_AT', '줄 확정 일시', 'Line Confirmed At', '이 시각을 선반 재고 마지막 실사 일시에 적는다. 차이가 없어도 적는다 (WC-178 A).', ck='CK (테이블 수준)'),
  fk('STOCK_EXCEPTION_ID', '넘긴 재고 예외 식별 번호', 'Raised Stock Exception Identifier', 'INV_STOCK_EXCEPTION', 'Y', '품목 합계가 달라 재고 예외로 넘긴 줄 (WC-177 A).')]),
 ],
 idx=['UK `UK_SCM_STOCKTAKE_LINE_STOCKTAKE_ID_LOCATION_ID_STOCK_LOT_ID` (`STOCKTAKE_ID`, `LOCATION_ID`, `STOCK_LOT_ID`) (WC-174 A)', *[f'IX `IX_SCM_STOCKTAKE_LINE_{c}` (`{c}`, FK)' for c in ('LOCATION_ID', 'STOCK_LOT_ID', 'FIRST_COUNTED_ADMIN_USER_ID', 'SECOND_COUNTED_ADMIN_USER_ID', 'STOCK_EXCEPTION_ID')]],
 check=['`COUNT_STARTED_AT IS NOT NULL OR (BOOK_QTY IS NULL AND FIRST_COUNTED_QTY IS NULL)` (WC-176 A). 전환 실사가 아닌데 장부 수량이 NULL인 줄은 앱 검사 + 매일 검증이 막는다', '`FIRST_COUNTED_QTY`, `FIRST_COUNTED_AT`, `FIRST_COUNTED_ADMIN_USER_ID`는 함께 NULL / NOT NULL. 두 번째 3개도 같다 (WC-177 A)',
  '`SECOND_COUNTED_QTY IS NULL OR (FIRST_COUNTED_QTY IS NOT NULL AND SECOND_COUNTED_ADMIN_USER_ID <> FIRST_COUNTED_ADMIN_USER_ID)` (WC-177 A)',
  '`(CONFIRMED_QTY IS NULL) = (LINE_CONFIRMED_AT IS NULL)`이고 확정했으면 `FIRST_COUNTED_QTY IS NOT NULL AND CONFIRMED_QTY = COALESCE(SECOND_COUNTED_QTY, FIRST_COUNTED_QTY) AND (BOOK_QTY IS NULL OR FIRST_COUNTED_QTY = BOOK_QTY OR SECOND_COUNTED_QTY IS NOT NULL)` (WC-177 A)'])

# ---- 처분
table(t='SCM_DISPOSAL_WORK', ko='처분 작업 (폐기·업체 반품·매각·수선 복귀)', en='Disposal Work',
 desc='처분 1건 = 1행. 배송을 거치지 않고 창고에서 끝낸다 (재고 7-4 A). 종류 코드는 재고 원장 처분 사유와 같은 값이고, 사은품·운영자재도 같은 작업에 담는다 (WC-180 A). 폐기와 일괄 매각은 수량과 상관없이 요청자와 다른 관리자의 승인과 증빙이 있어야 한다 (WC-181 A). '
      '업체 반품은 생산 담당이 만든 반품·차감 건을 가리켜 실물을 내보낸다 (WC-182 A). 재고 원장 `DISPOSAL_WORK_ID`가 이 ID다 (WC-139 A). 예: 불량 니트 30벌 폐기 → 승인 → 폐기 확인서 → 재고 −30.',
 basis='재고 7-4 A, IC-97 A, IC-104 A, 생산·소싱 WC-226 A·WC-228 A·WC-262 A, WC-137 A, WC-139 A~WC-143 A, WC-180 A~WC-182 A, WC-189 A, WC-193 A, WC-197 A, WC-200 A', keep=K10,
 cols=[
 ('식별', [pk('DISPOSAL_WORK_ID', '처분 작업', 'Disposal Work'), workno('DISPOSAL_NO', '처분 번호', 'Disposal Number', 'DP'), W, cd('DISPOSAL_TYPE_CD', '처분 종류 코드', 'Disposal Type Code', n=20, desc='폐기, 업체 반품, 일괄 매각, 수선 복귀 (WC-180 A).', ck='CK (값 목록), CK (테이블 수준)'),
  status('DISPOSAL_STATUS_CD', '처분 상태 코드', 'Disposal Status Code', '공통 4개에 승인 대기와 반려를 더한다 (WC-140 B, 반영 해석). 바꾼 기록은 공통 상태 이력.'), txt('DISPOSAL_REASON_CN', '처분 사유', 'Disposal Reason', 334, '예: 2025년 겨울 불량 니트, 수선 불가.', 'N'), orig('Disposal Work', 'DISPOSAL_WORK_ID', '처분 작업')]),
 ('요청·승인', [adm('REQUESTED_ADMIN_USER_ID', '처분 요청 관리자 식별 번호', 'Requested By Administrator Identifier', '', 'N'), adm('APPROVED_ADMIN_USER_ID', '처분 승인 관리자 식별 번호', 'Approved By Administrator Identifier', '창고 책임자. 요청 관리자와 같을 수 없다 (CHECK, WC-181 A, WC-189 A).'), ts('APPROVED_AT', '처분 승인 일시', 'Approved At', '폐기·매각을 진행하거나 완료하려면 필수 (CHECK).', ck='CK (테이블 수준)'), txt('REJECT_REASON_CN', '처분 반려 사유', 'Reject Reason', 167, '반려이면 필수 (CHECK).', ck='CK (테이블 수준)')]),
 ('반출·증빙', [fk('VENDOR_RETURN_ID', '업체 반품·차감 식별 번호', 'Vendor Return Identifier', 'SCM_VENDOR_RETURN', 'Y', '업체 반품이면 필수, 아니면 NULL (CHECK). 생산·소싱 승인이 먼저다 (WC-182 A).', 'CK (테이블 수준)'), fk('DISPOSAL_VENDOR_ID', '처분 업체 식별 번호', 'Disposal Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', '폐기 처리 업체 또는 매수 업체.'),
  ('SALE_AMT', '매각 금액', 'Bulk Sale Amount', 'DECIMAL(15,0)', 'Y', '', 'CK (>= 0), CK (테이블 수준)', '일괄 매각을 완료하려면 매수 업체와 함께 필수 (CHECK, WC-181 A). 부가가치세 포함 금액. 과세 공급이고(부가가치세법 9조) 공급가액·부가세·세금계산서는 아래 그룹에 둔다 (WC-200 A). 공급가액은 정산 처분 매출, 장부가는 매출원가로 넣는다 (정산 WC-269 A, WC-270 A, [확인 필요: 회계]).'),
  js('EVIDENCE_JSON', '처분 증빙 목록', 'Disposal Evidence List', '종류(폐기 확인서, 매각 인수증, 반품 인수증), 경로, 크기, 해시, 올린 일시·관리자. 폐기·매각·업체 반품을 완료하려면 필수 (CHECK, WC-181 A).'), ts('CARRIED_OUT_AT', '반출 일시', 'Carried Out At', '물건이 창고를 떠난 시각. 수선 복귀는 NULL.')]),
 ('세금계산서', [('SALE_SUPPLY_AMT', '매각 공급가액', 'Bulk Sale Supply Amount', 'DECIMAL(15,0)', 'Y', '', 'CK (>= 0), CK (테이블 수준)', '일괄 매각을 완료하려면 필수, 매각이 아니면 NULL (CHECK). 공급가액 + 부가세 = 매각 금액 (CHECK, WC-200 A). 예: 1000000.'),
  ('SALE_VAT_AMT', '매각 부가가치세', 'Bulk Sale VAT Amount', 'DECIMAL(15,0)', 'Y', '', 'CK (>= 0), CK (테이블 수준)', '공급가액과 함께 채운다 (WC-200 A). 예: 100000.'),
  txt('TAX_INVOICE_APPROVAL_NO', '세금계산서 승인번호', 'Tax Invoice Approval Number', 30, '매수 업체에 발급한 전자세금계산서 승인번호. 값이 있으면 UK. 발급 일자와 함께 NULL / NOT NULL, 매각이 아니면 NULL (CHECK). 매수 업체가 사업자라 발급한다(부가가치세법 32조, 소매업 면제 시행령 71조 1항 2호는 받는 쪽이 요구하지 않을 때만, WC-200 A).', ck='UK, CK (테이블 수준)'),
  ('TAX_INVOICE_ISSUED_DT', '세금계산서 발급 일자', 'Tax Invoice Issued Date', 'DATE', 'Y', '', 'CK (테이블 수준)', '작성 일자는 공급시기인 인도일(반출 일자, 부가가치세법 15조 1항 1호)이다 (WC-200 A). 정산 월 부가세가 이 일자의 달로 일반 매출 세금계산서 행에 묶는다 (정산 WC-271 A).')]),
 assign(), worktime('DISPOSAL_STATUS_CD'),
 ],
 idx=['UK `UK_SCM_DISPOSAL_WORK_DISPOSAL_NO` (`DISPOSAL_NO`)', 'UK `UK_SCM_DISPOSAL_WORK_TAX_INVOICE_APPROVAL_NO` (`TAX_INVOICE_APPROVAL_NO`) (WC-200 A)', 'IX `IX_SCM_DISPOSAL_WORK_WAREHOUSE_ID_DISPOSAL_STATUS_CD` (`WAREHOUSE_ID`, `DISPOSAL_STATUS_CD`) (작업 목록, FK)', *[f'IX `IX_SCM_DISPOSAL_WORK_{c}` (`{c}`, FK)' for c in ('VENDOR_RETURN_ID', 'DISPOSAL_VENDOR_ID', 'ORIGINAL_DISPOSAL_WORK_ID', 'REQUESTED_ADMIN_USER_ID', 'APPROVED_ADMIN_USER_ID', 'ASSIGNED_ADMIN_USER_ID')]],
 check=wck('DISPOSAL_STATUS_CD') + ["`REGEXP_LIKE(DISPOSAL_NO, '^DP[0-9]{6}-[0-9]{4}$')` (WC-142 A)", '`(APPROVED_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL)`이고 `APPROVED_ADMIN_USER_ID IS NULL OR APPROVED_ADMIN_USER_ID <> REQUESTED_ADMIN_USER_ID` (WC-181 A)',
  "`DISPOSAL_TYPE_CD NOT IN ('DISPOSAL', 'BULK_SALE') OR DISPOSAL_STATUS_CD NOT IN ('IN_PROGRESS', 'COMPLETED') OR APPROVED_AT IS NOT NULL` (WC-181 A)", "`DISPOSAL_STATUS_CD <> 'COMPLETED' OR DISPOSAL_TYPE_CD = 'REPAIR_RETURN' OR EVIDENCE_JSON IS NOT NULL` (WC-181 A)",
  "`DISPOSAL_STATUS_CD <> 'COMPLETED' OR DISPOSAL_TYPE_CD <> 'BULK_SALE' OR (SALE_AMT IS NOT NULL AND DISPOSAL_VENDOR_ID IS NOT NULL)`이고 매각이 아니면 `SALE_AMT IS NULL` (WC-181 A)", "`(DISPOSAL_TYPE_CD = 'VENDOR_RETURN') = (VENDOR_RETURN_ID IS NOT NULL)` (WC-182 A)", "`DISPOSAL_TYPE_CD = 'BULK_SALE' OR (SALE_SUPPLY_AMT IS NULL AND SALE_VAT_AMT IS NULL AND TAX_INVOICE_APPROVAL_NO IS NULL AND TAX_INVOICE_ISSUED_DT IS NULL)`이고 `(SALE_SUPPLY_AMT IS NULL) = (SALE_VAT_AMT IS NULL)`이고 `(TAX_INVOICE_APPROVAL_NO IS NULL) = (TAX_INVOICE_ISSUED_DT IS NULL)` (WC-200 A)", "`DISPOSAL_STATUS_CD <> 'COMPLETED' OR DISPOSAL_TYPE_CD <> 'BULK_SALE' OR (SALE_SUPPLY_AMT IS NOT NULL AND SALE_SUPPLY_AMT + SALE_VAT_AMT = SALE_AMT)` (WC-200 A)", "`DISPOSAL_STATUS_CD <> 'REJECTED' OR REJECT_REASON_CN IS NOT NULL` (WC-181 A)"])

table(t='SCM_DISPOSAL_WORK_LINE', ko='처분 작업 줄', en='Disposal Work Line',
 desc='로트 × 선반마다 1행. 재고 원장은 작업 × 품목으로 1행이라 줄이 더 잘게 나뉠 수 있다 (WC-139 A, 재고 IC-104 A). 재고에 넣지 않고 돌려보내는 초과·오배송분은 입고 줄을 가리키고 재고 원장을 쓰지 않는다 (WC-182 A). 예: 불량 코트 M 5벌 = `D-01-01` 3벌 + `D-01-02` 2벌.',
 basis='재고 IC-104 A, WC-139 A, WC-143 A, WC-180 A, WC-182 A', keep=K10,
 cols=[
 ('식별', [pk('DISPOSAL_WORK_LINE_ID', '처분 작업 줄', 'Disposal Work Line'), fk('DISPOSAL_WORK_ID', '처분 작업 식별 번호', 'Disposal Work Identifier', 'SCM_DISPOSAL_WORK', 'N', '', 'UK'), q('DISPOSAL_WORK_LINE_SN', '처분 줄 순번', 'Disposal Work Line Sequence Number', '', ck='UK, CK (>= 1)', d='')]),
 ('대상', [fk('STOCK_LOT_ID', '로트 식별 번호', 'Stock Lot Identifier', 'SCM_STOCK_LOT', 'Y', '입고 줄과 둘 중 하나 (CHECK).', 'CK (테이블 수준)'), fk('FROM_LOCATION_ID', '나온 로케이션 식별 번호', 'From Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '로트와 함께 NULL / NOT NULL (CHECK). 정상·불량은 이 로케이션 용도로 안다.', 'CK (테이블 수준)'), fk('RECEIPT_LINE_ID', '미입고 입고 줄 식별 번호', 'Unreceived Receipt Line Identifier', 'SCM_RECEIPT_LINE', 'Y', '재고에 넣지 않은 초과·오배송분 (WC-182 A). 처리 구분이 미입고 반송인 입고 줄만 가리킨다. 미확인·고객 물품 줄은 회사 것이 아니라 처분하지 않는다(앱 검사 + 매일 검증, WC-197 A).', 'CK (테이블 수준)'),
  fk('TO_LOCATION_ID', '복귀 로케이션 식별 번호', 'Restored Location Identifier', 'SCM_WAREHOUSE_LOCATION', 'Y', '수선 복귀이면 정상으로 돌아간 선반(앱 검사).')]),
 ('수량', [q('DISPOSED_QTY', '처분 수량', 'Disposed Quantity', '1 이상. 정정의 반대 줄이면 −1 이하 (CHECK, WC-143 A).', ck='CK (테이블 수준)', d=''), rev('DISPOSAL_WORK_LINE_ID', '처분 줄', 'Disposal Work Line', 'SCM_DISPOSAL_WORK_LINE')]),
 ],
 idx=['UK `UK_SCM_DISPOSAL_WORK_LINE_DISPOSAL_WORK_ID_LINE_SN` (`DISPOSAL_WORK_ID`, `DISPOSAL_WORK_LINE_SN`)', 'UK `UK_SCM_DISPOSAL_WORK_LINE_REVERSED` (`REVERSED_DISPOSAL_WORK_LINE_ID`)', *[f'IX `IX_SCM_DISPOSAL_WORK_LINE_{c}` (`{c}`, FK)' for c in ('STOCK_LOT_ID', 'FROM_LOCATION_ID', 'RECEIPT_LINE_ID', 'TO_LOCATION_ID')]],
 check=['`(STOCK_LOT_ID IS NULL) = (FROM_LOCATION_ID IS NULL)`이고 `(STOCK_LOT_ID IS NULL) <> (RECEIPT_LINE_ID IS NULL)` (WC-182 A)', '`REVERSED_DISPOSAL_WORK_LINE_ID IS NULL`이면 `DISPOSED_QTY >= 1`, NOT NULL이면 `DISPOSED_QTY <= -1` (WC-143 A)'])

# ---- 세트 가공
table(t='SCM_SET_WORK', ko='세트 작업 (풀기·되묶기)', en='Set Breakdown and Assembly Work',
 desc='세트 풀기·되묶기 1건 = 1행 (WC-183 A). 구성품은 상품 세트 구성에서 읽고 재고 원장은 같은 요청 키로 묶인다 (재고 IC-374 A, IC-503 A). 선반 변화는 이동 기록에 남는다. 풀면 구성 SKU마다 원래 세트 로트를 가리키는 낱개 로트를 쓰고, 같은 세트 로트에서 나온 짝만 원래 로트로 되묶는다. 아니면 세트의 미상 로트로 넣는다. '
      '예: 파자마 세트 3벌 풀기 → 상의 3장, 하의 3장, 제조연월 202609 그대로.',
 basis='상품 PC-105 A, PC-159 A, PC-162 A, PC-164 A, 재고 IC-373 A~IC-378 C, IC-502 A~IC-505 A, WC-137 A, WC-140 B, WC-142 A, WC-143 A, WC-183 A, WC-184 A', keep=K3,
 cols=[
 ('식별', [pk('SET_WORK_ID', '세트 작업', 'Set Work'), workno('SET_WORK_NO', '세트 작업 번호', 'Set Work Number', 'SW'), W, cd('SET_WORK_DIRECTION_CD', '세트 작업 방향 코드', 'Set Work Direction Code', n=20, desc='풀기 / 되묶기 (WC-183 A).'), status(), orig('Set Work', 'SET_WORK_ID', '세트 작업')]),
 ('대상', [fk('SET_SKU_ID', '세트 SKU 식별 번호', 'Set SKU Identifier', 'PRD_SKU', 'N', '재고 구성 유형이 세트인 SKU(앱 검사). 구성 행은 (세트 SKU, 구성 SKU)로 찾는다 (상품 PC-162 A).'), fk('SET_STOCK_LOT_ID', '세트 로트 식별 번호', 'Set Stock Lot Identifier', 'SCM_STOCK_LOT', 'N', '풀 세트의 로트, 또는 되묶어 넣을 로트.'), q('SET_QTY', '세트 수량', 'Set Quantity', '', ck='CK (>= 1)', d=''),
  ('STOCK_REQUEST_KEY_VAL', '재고 요청 키', 'Inventory Request Key Value', 'VARCHAR(64)', 'N', '', 'UK', '재고 원장 세트 사유 4개의 중복 방지 키에 든 요청 키 (재고 IC-374 A). 이 값으로 원장 행을 찾는다.')]),
 ('기준과 결과', [fk('SET_WORK_STANDARD_ID', '적용한 세트 가공 기준 식별 번호', 'Applied Set Work Standard Identifier', 'SCM_SET_WORK_STANDARD', 'N', '작업할 때의 버전 (WC-184 A).'), js('CHECK_RESULT_JSON', '검수 결과', 'Check Results', '기준의 검수 항목별 합격·불합격. 완료하려면 필수 (CHECK).'), js('LABEL_RESULT_JSON', '구성품별 라벨 처리 결과', 'Component Label Results', '구성 SKU별 실제 라벨 처리, 순서, 스캔 수량 (상품 PC-159 A, PC-164 A).')]),
 assign(), worktime(),
 ],
 idx=['UK `UK_SCM_SET_WORK_SET_WORK_NO` (`SET_WORK_NO`)', 'UK `UK_SCM_SET_WORK_STOCK_REQUEST_KEY_VAL` (`STOCK_REQUEST_KEY_VAL`)', 'IX `IX_SCM_SET_WORK_WAREHOUSE_ID_WORK_STATUS_CD` (`WAREHOUSE_ID`, `WORK_STATUS_CD`) (FK)', *[f'IX `IX_SCM_SET_WORK_{c}` (`{c}`, FK)' for c in ('SET_SKU_ID', 'SET_STOCK_LOT_ID', 'SET_WORK_STANDARD_ID', 'ORIGINAL_SET_WORK_ID', 'ASSIGNED_ADMIN_USER_ID')]],
 check=wck() + ["`REGEXP_LIKE(SET_WORK_NO, '^SW[0-9]{6}-[0-9]{4}$')` (WC-142 A)", "`WORK_STATUS_CD <> 'COMPLETED' OR CHECK_RESULT_JSON IS NOT NULL` (WC-183 A)"])

table(t='SCM_SET_WORK_STANDARD', ko='세트 가공 기준 (라벨·포장·검수 사양)', en='Set Work Standard',
 desc='전체 기본 1벌과 스타일별 예외를 버전으로 둔다 (WC-184 A). 바꾸면 새 버전을 만들고 작업은 그때 쓴 버전을 가리킨다. 구성품마다 라벨을 유지할지 새로 붙일지는 상품 세트 구성이 갖고, 여기에는 라벨 서식·포장 방법·검수 항목·스캔 필수·짝맞춤 규칙을 둔다. '
      '예: 기본 v1(낱개는 투명 봉투, 스캔 필수), 내의 세트 예외 v1(되묶을 때 상자).',
 basis='상품 PC-159 A, PC-162 A, PC-164 A, 재고 IC-377 B, WC-183 A, WC-184 A', delete='고치거나 지우지 않고 새 버전을 만든다. 작업이 가리키지 않는 끝난 버전만 보관 기간 뒤 지운다', keep='적용 종료 + 정책값 `WAREHOUSE_POLICY.WORK_RECORD_RETENTION_PERIOD` 36개월 (WC-193 A)',
 cols=[
 ('식별', [pk('SET_WORK_STANDARD_ID', '세트 가공 기준', 'Set Work Standard'), fk('STYLE_ID', '예외 스타일 식별 번호', 'Exception Style Identifier', 'PRD_STYLE', 'Y', 'NULL이면 전체 기본 기준.', 'UK'), q('STANDARD_VERSION_SN', '기준 버전 번호', 'Standard Version Number', '', ck='UK, CK (>= 1)', d='')]),
 ('포장·라벨', [txt('LABEL_FORMAT_CN', '라벨 서식', 'Label Format', 334, '낱개 라벨에 찍는 항목과 크기. 예: 상품명, 사이즈, 바코드, 제조연월, 40 × 60mm.', 'N'), txt('BREAKDOWN_PACKING_CN', '풀기 후 낱개 포장 방법', 'Breakdown Packing Method', 334, '예: 투명 봉투에 한 장씩.', 'N'), txt('ASSEMBLY_PACKING_CN', '되묶기 내부 포장 방법', 'Assembly Packing Method', 334, '예: 상의를 위로 접어 세트 봉투.', 'N')]),
 ('검수·규칙', [js('BREAKDOWN_CHECK_JSON', '풀기 후 검수 항목', 'Breakdown Check Items', '항목 키와 문구 목록.'), js('ASSEMBLY_CHECK_JSON', '되묶기 전 검수 항목', 'Assembly Check Items', '항목 키와 문구 목록.'), yn('BREAKDOWN_SCAN_REQUIRED_YN', '풀기 스캔 필수 여부', 'Breakdown Scan Required Flag', 'Y', 'Y이면 새 라벨을 모두 찍어야 완료된다(앱 검사).'), yn('ASSEMBLY_SCAN_REQUIRED_YN', '되묶기 스캔 필수 여부', 'Assembly Scan Required Flag', 'Y', ''),
  yn('SAME_SET_LOT_REQUIRED_YN', '같은 세트 로트 짝맞춤 필수 여부', 'Same Set Lot Required Flag', 'Y', 'Y이면 같은 세트 로트에서 나온 짝만 되묶는다. 원단 색이 다른 상·하의가 섞이는 것을 막는다 (WC-183 A).')]),
 ('적용', [ts('APPLY_START_AT', '적용 시작 일시', 'Apply Start At', '', 'N'), ts('APPLY_END_AT', '적용 종료 일시', 'Apply End At', '새 버전을 만들 때 채운다. NULL이면 지금 쓰는 버전.', ck='CK (테이블 수준)')]),
 ],
 idx=['UK 함수 인덱스: `UK_SCM_SET_WORK_STANDARD_STYLE_VERSION` `((COALESCE(STYLE_ID, 0)), STANDARD_VERSION_SN)` (WC-184 A)', 'UK 함수 인덱스: `UK_SCM_SET_WORK_STANDARD_CURRENT` `((CASE WHEN APPLY_END_AT IS NULL THEN COALESCE(STYLE_ID, 0) END))` (지금 쓰는 버전은 대상마다 하나, WC-184 A, MY-8 A)', 'IX `IX_SCM_SET_WORK_STANDARD_STYLE_ID` (`STYLE_ID`, FK)'],
 check=['`APPLY_END_AT IS NULL OR APPLY_END_AT > APPLY_START_AT` (WC-184 A)'])

GROUPS = [
 ('선반 재고와 로트', ['SCM_ZONE', 'SCM_STOCK_LOT', 'SCM_LOCATION_STOCK', 'SCM_STOCK_MOVEMENT']),
 ('입고와 검수', ['SCM_RECEIPT', 'SCM_RECEIPT_LINE', 'SCM_RECEIPT_INSPECTION', 'SCM_RECEIPT_INSPECTION_LINE']),
 ('피킹과 포장', ['SCM_PICKING', 'SCM_PICKING_LINE', 'SCM_PACK_VERIFICATION']),
 ('선반 이동 작업', ['SCM_RELOCATION', 'SCM_RELOCATION_LINE']),
 ('실사', ['SCM_STOCKTAKE', 'SCM_STOCKTAKE_LINE']),
 ('처분', ['SCM_DISPOSAL_WORK', 'SCM_DISPOSAL_WORK_LINE']),
 ('세트 가공', ['SCM_SET_WORK', 'SCM_SET_WORK_STANDARD']),
]
assert sorted(x['t'] for x in T) == sorted(n for g, ns in GROUPS for n in ns) and len(T) == 19

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
CODES = {
 'MIXED_ITEM_RULE_CD': vals(('SINGLE_ITEM', '품목 하나만', 'Single Item Only', '코트처럼 사이즈를 헷갈리기 쉬운 상품 (WC-136 A)'), ('SAME_STYLE', '같은 스타일만', 'Same Style Only', '한 스타일의 컬러·사이즈만 함께'), ('FREE', '자유', 'Free', '양말·머플러 같은 작은 상품. 기본값')),
 'ZONE_KIND_CD': vals(('FAST_PICKING', '인기 상품 피킹', 'Fast-Moving Picking', '대표 로케이션이 여기 있는 상품만 보충 대상 (WC-169 A)'), ('GENERAL_STORAGE', '일반 보관', 'General Storage', '보관하면서 바로 꺼내기도 함'), ('RECEIVING', '입고장', 'Receiving Dock', '도착분과 검수 대기'), ('PACKING', '포장장', 'Packing Area', '꺼낸 물건을 두고 포장하는 곳 (WC-179 A)'), ('HOLD', '보류', 'Hold', ''), ('DEFECTIVE', '불량', 'Defective', ''), ('CUSTOMER_GOODS', '고객 물품', 'Customer Goods', '미확인 입고, 수선품, 반품 거절분 (WC-147 A, WC-185 A)')),
 'STOCK_MOVEMENT_REASON_CD': vals(('RECEIVING', '입고', 'Receiving', '밖 → 입고장'), ('PUTAWAY', '적치', 'Putaway', '검수장 → 선반'), ('REPLENISHMENT', '보충', 'Replenishment', '보관 선반 → 피킹 선반'), ('REARRANGEMENT', '자리 정리', 'Rearrangement', '선반 → 선반'), ('PICKING', '피킹', 'Picking', '선반 → 포장장'), ('PICK_RETURN', '되돌리기', 'Pick Return', '포장장 → 선반 (WC-163 A)'),
   ('DEPARTURE', '출발', 'Departure', '포장장 → 밖. 배송 출발, 창고 이동 출발'), ('STOCKTAKE', '실사 조정', 'Stocktake', '확정 수량과의 차이'), ('INITIAL', '첫 선반 재고', 'Initial Location Stock', '창고 전환 때 전수 실사 (WC-188 A)'), ('DISPOSAL', '처분', 'Disposal', '폐기·업체 반품·매각은 선반 → 밖, 수선 복귀는 불량 선반 → 선반'), ('SET_BREAKDOWN', '세트 풀기', 'Set Breakdown', ''), ('SET_ASSEMBLY', '세트 되묶기', 'Set Assembly', ''), ('PACKAGING_USE', '포장재 사용', 'Packaging Use', '하루 일괄 차감. 근거 작업 없음 (WC-166 B)')),
 'WORK_STATUS_CD': vals(('WAITING', '대기', 'Waiting', ''), ('IN_PROGRESS', '진행 중', 'In Progress', ''), ('COMPLETED', '완료', 'Completed', '고치지 않는다 (WC-143 A)'), ('CANCELED', '취소', 'Canceled', '사유 필수')),
 'WORK_PRIORITY_CD': vals(('URGENT', '긴급', 'Urgent', ''), ('NORMAL', '보통', 'Normal', '기본값'), ('LOW', '낮음', 'Low', '')),
 'CONFIRM_METHOD_CD': vals(('SCAN', '스캔', 'Scan', ''), ('MANUAL', '수기', 'Manual', '스캔하지 못해 손으로 확인')),
 'RECEIPT_TYPE_CD': vals(('PRODUCTION', '생산 입고', 'Production', '협력사 납품. 재고 생산 입고 원장'), ('SUPPLY_PURCHASE', '사은품·운영자재 구매', 'Non-Sale Item Purchase', '재고 구매 입고 원장'), ('TRANSFER', '창고 이동', 'Warehouse Transfer', '부산 → 이천 도착분 (WC-171 A)'), ('CUSTOMER_RETURN', '고객 반품', 'Customer Return', '회수 운송장 필수. 검수 값은 클레임 상품 (WC-154 A)'), ('CARRIER_RETURN', '택배 반송', 'Carrier Return', '반송된 출고 운송장 필수. 재고 반송 입고 (재고 IC-94 A)'), ('DIRECT_RETURN', '고객 직접 반품', 'Direct Customer Return', '고객이 직접 보낸 반품. 미확인 입고 포함 (재고 IC-107 A)'), ('OTHER', '기타', 'Other', '')),
 'RECEIPT_LINE_HANDLING_CD': vals(('RECEIVE', '받음', 'Receive', '재고와 선반 재고에 넣음'), ('PENDING', '처리 대기', 'Pending Decision', '초과·다른 품목. 생산 담당이 정할 때까지 (WC-148 A)'), ('RETURN_UNRECEIVED', '미입고 반송', 'Return Unreceived', '재고에 넣지 않고 업체에 돌려보냄. 처분 작업 줄이 가리킴 (WC-182 A)'), ('UNIDENTIFIED', '미확인', 'Unidentified', '누가 보냈는지 모르는 물건 (WC-147 A)'), ('CUSTOMER_GOODS', '고객 물품', 'Customer Goods', '수선품, 반품 거절분 (WC-185 A)')),
 'RECEIPT_INSPECTION_METHOD_CD': vals(('FULL', '전수', 'Full Inspection', '모두 열어 봄'), ('SAMPLE', '표본', 'Sample Inspection', '일부만 열어 전체를 판정')),
 'PICKING_TYPE_CD': vals(('CUSTOMER_SHIPMENT', '고객 출고', 'Customer Shipment', ''), ('TRANSFER', '창고 이동', 'Warehouse Transfer', '(WC-171 A)')),
 'PICKING_METHOD_CD': vals(('CART_SLOT', '카트 칸', 'Cart Slot', '칸마다 주문 하나. 기본값'), ('TOTAL', '총량', 'Total Picking', '품목 합계를 꺼내 포장장에서 나눔. 행사 때')),
 'PICKING_LINE_STATUS_CD': vals(('WAITING', '대기', 'Waiting', ''), ('PUTAWAY_WAITING', '적치 대기', 'Waiting for Putaway', '검수는 끝났지만 아직 선반에 없음. 결품이 아님 (WC-162 A 반영 해석)'), ('PICKED', '꺼냄', 'Picked', '포장장에 있음'), ('SWITCHED', '다른 선반으로 바꿈', 'Switched to Another Location', '새 줄이 이 줄을 가리킴'), ('SHORTAGE', '결품', 'Shortage', '어느 선반에도 없음. 배송 결품 등록'), ('FREEBIE_SHORT', '사은품 부족', 'Free Gift Short', '관리자가 대체 사은품 또는 나중에 따로 보내기를 정함 (WC-167 A)'), ('CANCELED', '취소', 'Canceled', '꺼내기 전 취소'), ('RETURNED', '되돌림', 'Returned', '꺼낸 뒤 취소되어 선반에 돌려놓음 (WC-163 A)'), ('DEPARTED', '출발', 'Departed', '')),
 'RECOMMENDED_BOX_SIZE_CD': None,  # 상품 공유 그룹 BOX_SIZE (data.py BOX_SIZE_CD와 같은 목록)
 'PACK_VERIFICATION_METHOD_CD': vals(('BARCODE_SCAN', '바코드 검수', 'Barcode Scan', '박스 안 모든 줄을 스캔으로 확인 (배송 DC-77 B)'), ('MANUAL_COUNT', '수기 실물 확인', 'Manual Count', '한 줄이라도 눈으로 세었음')),  # 배송 그룹 재사용
 'RELOCATION_TYPE_CD': vals(('PUTAWAY', '적치', 'Putaway', ''), ('REPLENISHMENT', '보충', 'Replenishment', ''), ('REARRANGEMENT', '자리 정리', 'Rearrangement', ''), ('PICK_RETURN', '되돌리기', 'Pick Return', '취소된 주문의 꺼낸 물건')),
 'STOCKTAKE_TYPE_CD': vals(('CYCLE', '순환', 'Cycle Count', '배치가 매일 만듦'), ('EXCEPTION', '이상 선반', 'Exception Count', '결품·대사 차이가 난 선반'), ('FULL', '전수', 'Full Count', '결산, 창고 전환')),
 'STOCKTAKE_STATUS_CD': vals(('WAITING', '대기', 'Waiting', ''), ('IN_PROGRESS', '진행 중', 'In Progress', ''), ('RECOUNT_WAITING', '재실사 대기', 'Waiting for Recount', '차이 난 줄을 다른 작업자가 다시 셈'), ('CONFIRM_WAITING', '확정 대기', 'Waiting for Confirmation', '창고 책임자 확정을 기다림'), ('COMPLETED', '완료', 'Completed', ''), ('CANCELED', '취소', 'Canceled', '')),
 'DISPOSAL_TYPE_CD': vals(('DISPOSAL', '폐기', 'Disposal', '승인·증빙 필수'), ('VENDOR_RETURN', '업체 반품', 'Vendor Return', '생산·소싱 반품·차감 건 필수'), ('BULK_SALE', '일괄 매각', 'Bulk Sale', '승인·증빙·매각 금액 필수'), ('REPAIR_RETURN', '수선 복귀', 'Repair Return', '불량 → 정상. 물건이 남아 승인하지 않음')),
 'DISPOSAL_STATUS_CD': vals(('WAITING', '대기', 'Waiting', ''), ('APPROVAL_WAITING', '승인 대기', 'Waiting for Approval', '폐기·매각'), ('REJECTED', '반려', 'Rejected', '끝난 상태. 다시 올리려면 새 작업'), ('IN_PROGRESS', '진행 중', 'In Progress', ''), ('COMPLETED', '완료', 'Completed', ''), ('CANCELED', '취소', 'Canceled', '')),
 'SET_WORK_DIRECTION_CD': vals(('BREAKDOWN', '풀기', 'Breakdown', ''), ('ASSEMBLY', '되묶기', 'Assembly', '')),
}
USAGE_NEW = [('PACKING_WAITING', '포장 대기', 'Packing Waiting', '꺼낸 물건을 두는 포장장. 피킹 대상에서 빠진다. `ATTR1` = `NORMAL` (WC-179 A, WC-8 A)'),
             ('CUSTOMER_GOODS', '고객 물품 보관', 'Customer Goods', '미확인 입고·수선품·반품 거절분. 회사 재고가 아니라 `ATTR1`은 비우고 재고 대사에서 뺀다 (WC-147 A, WC-185 A)')]

# 정책 그룹 WAREHOUSE_POLICY (소유 SCM): (키, 한글, 영문, 값(비우면 [미정]), 단위, 근거, 설명)
POLICY = [
 ('RECEIPT_SAMPLE_RT', '입고 표본 검수 비율', 'Receipt Sample Rate', '10', 'PERCENT', 'WC-152 A', '생산·구매 입고에서 열어 볼 비율 [예]'),
 ('RECEIPT_ACCEPTABLE_DEFECT_RT', '표본 불량 허용 비율', 'Acceptable Sample Defect Rate', '4', 'PERCENT', 'WC-152 A', '표본 불량이 이 비율을 넘으면 전수로 바꾼다. 이 값만으로 합격을 정하지 않고 품목의 검사 기준과 표본 크기를 함께 보고 사람이 정한다 (기준값-4차 A)'),
 ('INSPECTION_TARGET_PRODUCTION', '생산·구매 입고 검수 목표 시간', 'Production Inspection Target Hours', '48', 'HOUR', 'WC-155 A', '도착 일시부터 [예]'),
 ('INSPECTION_TARGET_RETURN', '반송·창고 이동 검수 목표 시간', 'Return Inspection Target Hours', '24', 'HOUR', 'WC-155 A', '도착 일시부터 [예]'),
 ('UNIDENTIFIED_ALERT_DAYS', '미확인 입고 알림 일수', 'Unidentified Inbound Alert Days', '7', 'DAY', 'WC-147 A', '이 일수가 지나도 클레임과 잇지 못하면 알린다 [예]'),
 ('REPLENISHMENT_RT', '보충 시작 비율', 'Replenishment Start Rate', '30', 'PERCENT', 'WC-169 A', '피킹 선반 수량이 적치 한도의 이 비율 아래면 보충 [예]'),
 ('STOCKTAKE_CYCLE_A_DAYS', 'A등급 실사 주기', 'Grade A Stocktake Cycle Days', '30', 'DAY', 'WC-175 A', '[예]'),
 ('STOCKTAKE_CYCLE_B_DAYS', 'B등급 실사 주기', 'Grade B Stocktake Cycle Days', '90', 'DAY', 'WC-175 A', '[예]'),
 ('STOCKTAKE_CYCLE_C_DAYS', 'C등급 실사 주기', 'Grade C Stocktake Cycle Days', '180', 'DAY', 'WC-175 A', '사은품·운영자재도 이 주기 [예]'),
 ('STOCKTAKE_DAILY_LOCATION_CNT', '하루 순환 실사 선반 수', 'Daily Stocktake Location Count', '20', 'PIECE', 'WC-175 A', '창고마다 [예]'),
 ('PACK_WEIGHT_TOLERANCE_RT', '포장 무게 허용 차이 비율', 'Packing Weight Tolerance Rate', '5', 'PERCENT', 'WC-186 A', '예상 무게와 이 비율 넘게 다르면 화면이 알린다 (기준값-4차 A)'),
 ('WORK_RECORD_RETENTION_PERIOD', '창고 작업 기록 보관 기간', 'Work Record Retention Period', '36', 'MONTH', 'WC-193 A', '피킹·포장·이동·실사·세트 작업 [예]'),
 ('RECEIPT_RETENTION_PERIOD', '입고·검수 기록 보관 기간', 'Receipt Retention Period', '60', 'MONTH', 'WC-193 A', '거래 종료 뒤. 해외 협력사는 생산·소싱 84개월 [예]'),
 ('LOT_RETENTION_PERIOD', '로트 보관 기간', 'Lot Retention Period', '120', 'MONTH', 'WC-193 A', '마지막 출고 뒤 [예]'),
 ('EMPTY_LOCATION_STOCK_RETENTION_PERIOD', '빈 선반 재고 행 보관 기간', 'Empty Location Stock Retention Period', '30', 'DAY', 'WC-129 A', '수량 0인 행을 지우기까지. 가리키는 행, 이동 중 재고, 끝나지 않은 작업이 없고 이동 기록이 남아 있을 때만 지운다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (기준값-4차 A)'),
 ('UNIDENTIFIED_RECHECK_DAYS', '미확인 물품 재확인 주기', 'Unidentified Goods Recheck Cycle Days', '30', 'DAY', 'WC-199 A', '첫 알림 뒤에도 클레임과 잇지 못한 미확인 입고를 이 주기마다 고객센터에 다시 대조하라고 알린다 [예]'),
 ('UNIDENTIFIED_LONG_KEEP_DAYS', '미확인 물품 장기 보관 기준', 'Unidentified Goods Long Keep Days', '365', 'DAY', 'WC-199 A', '입고부터 이 일수가 지나면 법무 검토를 알린다. 처분은 하지 않는다(WC-197 A) [예]'),
]
import os as _po, sys as _ps; _ps.path.insert(0, _po.path.join(_po.path.dirname(_po.path.abspath(__file__)), '..', 'util')); import policy_range as _PR4  # 허용 범위 (기준값-4차 A)
POLICY = [r[:6] + ((r[6] + (_PR4.note('WAREHOUSE_POLICY', r[0]) if ('WAREHOUSE_POLICY', r[0]) in _PR4.RANGE else '')),) + r[7:] for r in POLICY]
CONFIRM = [
 ('본 설계 테이블 이름', '19개 모두 후보다 (WC-194 A). 재고 원장의 `RECEIPT_ID`, `RECEIPT_INSPECTION_ID`, `DISPOSAL_WORK_ID`와 맞는 이름이다.', '테이블 19개'),
 ('본 설계 정책값', '정책 그룹 `WAREHOUSE_POLICY` 17개(WC-199 A로 2개 더함) 중 값 [미정] 3개(표본 불량 허용 비율, 포장 무게 허용 차이 비율, 빈 선반 행 보관 기간), 나머지는 [예]다.', '`WAREHOUSE_POLICY`'),
 ('다른 도메인 반영 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 창고 넘김 줄이 모두 반영됐다 (WC-267 A, 재고 IC-533~IC-536, 배송 DC-223~DC-228, 시스템 SY-68, 관리자 AD-35, 배치 BT-53, 알림 NT-51~NT-53, 통계 ST-40, 상품 PC-342~PC-343, 클레임 CL-99~CL-102).', '정책명세 넘김 사항'),
]

def install(d):
    """wms/data.py의 T, TABLE_GROUPS, CODES, CODE_PHASE, CONFIRM, PHASE_COL에 본 설계를 더한다."""
    by = {t['t']: t for t in d['T']}
    def grp(t, g): return [c for n, c in by[t]['cols'] if n == g][0]
    L = by['SCM_WAREHOUSE_LOCATION']
    L['cols'].append(('배치 규칙', [
      cd('MIXED_ITEM_RULE_CD', '혼적 규칙 코드', 'Mixed Item Rule Code', n=20, d='FREE', desc='이 선반에 함께 둘 수 있는 범위. 같은 품목의 다른 로트는 언제나 함께 둔다. 적치를 저장할 때 검사한다 (WC-136 A, WC-172 A). 4차부터 쓴다.'),
      q('CAPACITY_QTY', '적치 한도 수량', 'Capacity Quantity', '이 선반에 둘 수 있는 개수. NULL이면 검사하지 않는다. 주로 두는 상품 기준으로 관리자가 넣는다 (WC-150 A, WC-172 A). 4차부터 쓴다. 예: 코트 30, 양말 300.', 'Y', 'CK (>= 1)'),
      q('PICK_SEQUENCE_SN', '피킹 순번', 'Pick Sequence Number', '구역 안에서 도는 순서. 작은 것부터 (WC-161 A, WC-172 A). 4차부터 쓴다.', 'Y', 'CK (>= 1)')]))
    z = grp('SCM_WAREHOUSE_LOCATION', '위치 구성'); i = [c[0] for c in z].index('ZONE_CD'); c = z[i]
    z[i] = c[:7] + (c[7] + ' 4차에 (`WAREHOUSE_ID`, `ZONE_CD`)가 구역 `SCM_ZONE` UK를 복합 FK로 가리킨다 (WC-168 A).',)
    L['idx'].insert(1, '복합 FK `FK_SCM_LOCATION_ZONE_CD` (`WAREHOUSE_ID`, `ZONE_CD`) → `SCM_ZONE` (`WAREHOUSE_ID`, `ZONE_CD`) (제약은 4차, 인덱스 `IX_SCM_LOCATION_WAREHOUSE_ID_ZONE_CD`, WC-168 A)')
    L['desc'] = L['desc'].replace('피킹 순번·적치 한도 같은 물리 속성과 (로케이션, 품목, 입고 차수)별 수량은 4차 WMS 본 설계에서 정한다 (WC-9 C).', '혼적 규칙·적치 한도·피킹 순번은 4차부터 쓰고(WC-172 A), 선반별 수량은 선반 재고 `SCM_LOCATION_STOCK`이 갖는다 (WC-129 A).')
    assert 'WC-172 A' in L['desc']
    L['basis'] += ', WC-136 A, WC-168 A, WC-172 A'
    u = grp('SCM_WAREHOUSE_LOCATION', '용도·사용'); c = u[0]; assert c[0] == 'LOCATION_USAGE_CD'
    u[0] = c[:7] + (c[7] + ' 4차에 포장 대기와 고객 물품 보관을 더한다 (WC-147 A, WC-179 A).',)
    grp('SCM_WAREHOUSE', '역할·사용').append(ts('LOCATION_STOCK_STARTED_AT', '선반 재고 관리 시작 일시', 'Location Stock Started At', '이 창고가 선반 재고를 쓰기 시작한 시각. NULL이면 1차 방식(창고 합계와 대표 로케이션)으로 움직인다. 전수 실사 합계가 재고와 같을 때만 채운다. 부산 먼저, 이천 나중 (WC-188 A). 4차부터 쓴다.'))
    by['SCM_WAREHOUSE']['basis'] += ', WC-188 A'
    for t, cs in (('SCM_WAREHOUSE_LOCATION', ('MIXED_ITEM_RULE_CD', 'CAPACITY_QTY', 'PICK_SEQUENCE_SN')), ('SCM_WAREHOUSE', ('LOCATION_STOCK_STARTED_AT',))):
        for x in cs: d['PHASE_COL'][(t, x)] = '1차 생성 (4차 사용)'  # 차수-8 A
    d['T'].extend(T); d['TABLE_GROUPS'].extend(GROUPS)
    lu = d['CODES']['LOCATION_USAGE_CD']
    for v in USAGE_NEW:
        lu.append(v + (len(lu) + 1,)); d['CODE_PHASE'][('LOCATION_USAGE_CD', v[0])] = '4차'
    for k, v in CODES.items(): d['CODES'][k] = v if v is not None else list(d['CODES']['BOX_SIZE_CD'])
    d['CONFIRM'][:] = [c for c in d['CONFIRM'] if c[0] != '2차 WMS 본 설계'] + CONFIRM
