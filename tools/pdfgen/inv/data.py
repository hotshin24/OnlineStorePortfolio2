# 재고(INV) 도메인 테이블·컬럼 정의 (제안, 컬럼 검토 전)
# 근거: 재고 결정 (2026-11-27, 대화로 결정. 축 8개 결정 52개 + 후속 2개, 테이블 T-1~T-11, 컬럼 검토 IC-1~, 2026-12-02 세트 풀기 IC-373~IC-380). 테이블 14개 (IC-10 B로 확보 해제·전환 이력, IC-43 B·IC-47 B로 사은품·운영자재 테이블 6개 추가). 결정 기록은 inv/decision.py.
# 테이블 물리명 7개는 T-10 A에서 골랐고 나머지는 후보다. 확정 칸 체크는 컬럼 검토에서 사용자가 확정한 것만 한다 (2026-11-28 사용자 지시). 컬럼은 모두 제안이고 컬럼 검토(IC-n)에서 정한다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
QTY = 'INT'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def ref(p, ko, en, null='Y', desc='', extra=''):
    # FK를 걸지 않는 식별자 (다른 도메인 ID, 파티션을 제거하는 테이블의 ID, 2-4 A)
    return (p, ko, en, ID, null, '', 'IX (FK 없음)' + (', ' + extra if extra else ''), desc)

def adm(p, ko, en, null='Y', desc=''):
    # 관리자 FK (IC-513 A, 2026-12-07): 관리자 행은 지우지 않으므로(관리자 AD-28 A) FK를 건다. MySQL이 FK 인덱스를 만든다
    return (p, ko, en, ID, null, '', 'FK → `SYS_ADMIN_USER`', desc)

def refn(p, ko, en, null='Y', desc=''):
    # FK도 인덱스도 두지 않는 식별자 (건수가 적어 조회는 다른 인덱스로 좁힘, IC-116 A)
    return (p, ko, en, ID, null, '', 'FK 없음 (인덱스 없음)', desc)

def qty(p, ko, en, desc='', d='0', ck='CK (>= 0)', null='N', t=QTY):
    return (p, ko, en, t, null, d, ck, desc)

def dqty(p, ko, en, desc=''):
    # 원장 증감 (부호 있음)
    return (p, ko, en, QTY, 'N', '0', '', desc)

def cd(p, ko, en, null='N', desc='', n=30, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

def rowver():
    return ('ROW_VER','행 버전','Row Version (Optimistic Lock)','BIGINT','N','0','CK (>= 0)',
            '갱신할 때마다 1 늘린다. `WHERE ROW_VER = :읽은 값`으로 갱신해 0건이면 다시 읽는다. 관리자가 상태를 바꾸는 테이블에만 둔다. 대사 배치가 확인 중 예외를 다시 찾아 마지막 실행·수량을 고칠 때도 1 올린다. 그 사이 화면에서 저장한 관리자는 0건이 되어 다시 읽는다 (IC-493 A).')

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

WH = 'FK 예정 → `SCM_WAREHOUSE` (후보)'
FRB = 'FK → `SCM_FREEBIE_ITEM`'  # IC-525 A (2026-12-12): 창고 WC-101~WC-128로 마스터가 생겨 FK (전에는 "FK 예정 (후보)")
SUP = 'FK → `SCM_SUPPLY_ITEM`'  # IC-525 A
ADM = '관리자 `SYS_ADMIN_USER.ADMIN_USER_ID` FK (관리자 AD-1 A, IC-513 A).'

# =========================================================== 1. 현재고
table(t='INV_STOCK', ko='현재고 (창고별 판매 상품 수량)', en='Stock on Hand',
 desc='(창고, SKU)마다 1행. 판매 상품만 센다 (IC-42 B). 사은품·운영자재는 전용 현재고에서 센다 (IC-43 B). 판매 가능 수량의 원천이다 (1-1 A). 수량 구분 6개를 컬럼으로 갖고 (3-1 A, 3-2 A), 모든 변경은 "지금 값 ± 증감" UPDATE 한 문장으로만 한다 (2-6 A). '
      'SKU를 등록할 때 창고마다 수량 0으로 만든다 (2-2 A). 지우지 않는 재고 수량 행이다 (T-4 A, IC-62 C). 원장·확보·입고 예정·스냅샷·예외가 이 행 ID 하나로 창고와 품목을 가리킨다 (1-6 A).',
 basis='1-1 A, 1-2 A, 1-6 A, 2-2 A, 2-6 A, 2-7 A, 3-1 A~3-3 A, 4-12 A, 5-1 B, 5-3 A, T-4 A, T-10 A, IC-1 A~IC-4 A, IC-17 A~IC-25 A, IC-30 B~IC-32 B, IC-41 A, IC-42 B, IC-50 A~IC-53 C, IC-56 A, IC-61 A, IC-62 C, IC-71 A~IC-77 A, IC-79 A, IC-80 A, IC-351 B~IC-357 C',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='지우지 않는다. 단종돼도 수량 0 행으로 남긴다. 판매 중지는 상품 SKU의 판매 상태가 맡고, 사용 여부·삭제 컬럼을 두지 않는다 (T-4 A). 예외: 승인 전 스타일을 삭제할 때 수량 0이고 원장·확보·입고 예정·재고 예외·스냅샷이 없는 행은 함께 지운다 (IC-545 A). 선행 4의 다섯 유형 어디에도 들지 않는 재고 수량 행이다 (IC-62 C)',
 part='없음', keep='보존 기간 없음 (지우지 않음, T-4 A)',
 cols=[
 ('식별', [
  ('STOCK_ID','현재고 ID','Stock on Hand Unique Identifier',ID,'N','','PK',
   '원장·확보·입고 예정·스냅샷·예외가 이 ID를 FK로 가리킨다 (1-6 A). 한 트랜잭션에서 여러 행을 고칠 때는 이 ID 오름차순으로 UPDATE한다 (4-12 A).'),
  fk('WAREHOUSE_ID','창고 ID','Warehouse Identifier','SCM_WAREHOUSE','N','창고 정의서 (IC-381 A, WC-1~WC-12)',
     'NOT NULL (1-6 A). 창고는 2곳이다: 출고 센터 1곳, 보관 센터 1곳 (IC-351 B). 창고 마스터 `SCM_WAREHOUSE`에 FK를 건다 (IC-352 B). 창고 마스터는 창고 도메인(공급·정산 `SCM`) 1차 테이블이고 정의는 창고 정의서에 있다 (IC-381 A, 창고 WC-1~WC-12, IC-517 A). '
     '두 창고 행 모두 판매에 쓴다: 남은 수량·품절은 SKU의 모든 창고 행 합계로 보고, 확보는 출고 센터 행부터 본다 (IC-355 B, IC-356 A). FK 인덱스는 UK (`SKU_ID`, `WAREHOUSE_ID`)가 맡지 못하므로 창고별 조회가 생기면 더한다.'),
  fk('WAREHOUSE_LOCATION_ID','대표 창고 로케이션 ID','Representative Location Identifier (Default Storage and Picking Location)','SCM_WAREHOUSE_LOCATION','Y','창고 정의서 (IC-381 A, WC-1~WC-12)',
     '이 (창고, SKU)의 기본 보관·피킹 선반 1곳 (IC-353 재확인 A). 같은 창고의, 보관·피킹 용도의, 사용 중인 로케이션이어야 한다(테이블 간 조건이라 애플리케이션 검사 + 매일 검증 배치, IC-354 A). '
     '선반별 수량은 담지 않는다: 한 SKU가 두 선반에 나뉘어 있어도 이 행은 대표 1곳만 가리키고, 선반별 수량은 WMS 설계 때 WMS가 갖는다 (1-1 A 유지). 지정 전이면 NULL. '
     '바꾸면 공통 데이터 변경 로그(`SYS_DATA_CHANGE_LOG`)의 지정 항목으로 이전·이후 값, 행위자, 일시를 남긴다 (IC-357 C). 예: 이천 니트 L은 `A-01-03`, 부산 니트 L은 `R-10-01`.'),
  fk('SKU_ID','SKU ID','SKU Identifier','PRD_SKU','N','',
     '판매 상품 (IC-42 B). 상품 마스터라 FK를 건다. 사은품·운영자재는 이 테이블에 없다 (IC-43 B).'),
  ('STYLE_COMPOSITION_TYPE_CD','스타일 구성 유형 코드','Stock Composition Type Code','VARCHAR(20)','N','','CK (값 목록)',
   '단품 / 멀티팩 / 세트 (IC-41 A, IC-379 A, 한글 이름 IC-396 B). 기본값을 두지 않아 행을 만들 때 반드시 넘긴다. 빠뜨리면 NOT NULL 위반으로 드러난다 (IC-76 A). 묶어서 생산·입고한 상품(티셔츠 2팩, 파자마 상하의 세트)도 SKU 1개를 수량 1로 센다 (상품 15 D). '
   '2026-12-02 IC-379 A로 상품 스타일 구성 유형(PC-95 B)과 같은 값 3개로 맞췄다: 2팩은 멀티팩(같은 상품 여러 개), 파자마 세트는 세트(서로 다른 구성품)다. 2026-12-03 IC-396 B로 한글 이름을 멀티팩·세트로 바꿨다(상품 쪽 이름은 상품 도메인 때 맞춤). '
   '현재고 행을 만들 때(2-2 A) 스타일 값을 복사하고, 스타일 값을 바꾸면 같은 트랜잭션에서 그 SKU들의 현재고 값도 고친다(애플리케이션). 세트 풀기·되묶기 대상은 `SET` 행뿐이다 (IC-373 A, IC-377 B).'),
 ]),
 ('판매 가능·품절', [
  ('AVAILABLE_QTY','판매 가능 수량','Available Quantity (Generated)',QTY,'N','','생성 컬럼 (VIRTUAL), CK (>= 0)',
   '**새로 확보할 수 있는 수량 = 정상 − 예약 − 할당. 아직 어느 주문이나 출고 요청에도 잡히지 않은 정상 재고이고, 재발송·결품 대체가 이 수량을 기준으로 확보한다. 예: 정상 10 − 예약 2 − 할당 3 = 5개.**\n'
   '`GENERATED ALWAYS AS (NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY) VIRTUAL` (3-3 A). CHECK >= 0이 초과 판매를 막는 마지막 방어선이다. '
   '재발송·결품 대체는 `AVAILABLE_QTY >= :수량`을 조건으로 할당을 더하는 UPDATE 한 문장이다 (5-1 B). 일반 주문은 아래 `GENERAL_ORDERABLE_QTY`를 쓴다. 예: 정상 10, 예약 2, 할당 3이면 5.'),
  ('GENERAL_ORDERABLE_QTY','일반 주문 가능 수량','General Orderable Quantity (Generated)',QTY,'N','','생성 컬럼 (VIRTUAL)',
   '**일반 고객이 지금 주문할 수 있는 수량 = 판매 가능 − 안전 재고, 최소 0. 고객 화면의 품절과 "n개 남음"도 이 값을 기준으로 본다. 예: 판매 가능 5 − 안전 재고 2 = 3개.**\n'
   '`GENERATED ALWAYS AS (GREATEST(NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY - SAFETY_STOCK_QTY, 0)) VIRTUAL` (IC-23 A). 식은 다른 생성 컬럼을 가리키지 않고 원래 컬럼으로 쓴다 (MY-10 A). '
   '일반 주문 확보는 `GENERAL_ORDERABLE_QTY >= :수량`을 조건으로 예약을 더하는 UPDATE 한 문장이다 (5-1 B). 품절 표시, "n개 남음"(5-3 A, 5-4 A), 품절 시작 일시 CK가 모두 이 값을 쓴다. '
   '예: 정상 10, 예약 2, 할당 3, 안전 재고 2이면 3. 4개 주문은 0행 갱신으로 거절된다.'),
  ('SOLD_OUT_AT','품절 시작 일시','Sold Out Since',TS,'Y','','',
   '일반 주문이 처음 가능해진 뒤(`FIRST_GENERAL_ORDERABLE_AT` NOT NULL, IC-71 A) 일반 주문 가능 수량이 0이 되는 UPDATE에서 채우고, 양수로 돌아오면 비운다. 품절인 채로 수량만 바뀌면 처음 시각을 유지한다. 확보·출고·입고뿐 아니라 안전 재고를 고치는 UPDATE도 같다 (IC-1 A, IC-17 A). '
   '일반 주문이 처음 가능해지기 전(첫 입고분이 검수 대기에 있는 동안 포함)은 NULL이라 품절 기간에 들어가지 않는다. 예: 11/1 등록, 12/1 첫 입고 100개가 검수 대기, 12/3 검수 합격이면 12/3 전은 NULL (IC-71 A). '
   '품절 판정은 조회 때 계산 그대로이고(5-3 A) 이 값은 품절 기간·판매 기회 손실을 보는 기록이다. 품절 전환을 상품 검색 색인에 알리는 일은 상품 넘김 사항. 수량을 바꾸는 UPDATE가 같은 문장에서 고친다 (IC-73 A, 품절 시작 일시 CHECK, IC-80 A).'),
  ('FIRST_GENERAL_ORDERABLE_AT','최초 일반 주문 가능 일시','First Sellable At',TS,'Y','','',
   '일반 주문 가능 수량이 처음 양수가 되는 UPDATE에서 한 번만 채우고 바꾸지 않는다 (IC-71 A). 재고상 일반 주문이 처음 가능해진 시각이고(상품의 판매 상태와는 별개, IC-80 A) 품절 시작 일시의 기준이다. '
   'CHECK는 NULL만 막으므로 갱신 경로가 `COALESCE(FIRST_GENERAL_ORDERABLE_AT, CURRENT_TIMESTAMP(6))`로만 채운다(백엔드 넘김, IC-80 A). 시스템 오픈 때 기초 재고는 이전 시스템의 판매 개시일, 없으면 오픈 시각으로 채운다 (IC-79 A). '
   '예: 12/1 첫 생산 입고(검수 대기)에는 NULL, 12/3 검수 합격으로 정상 98이 되면 12/3. 첫 입고 전 예약 판매 기간은 NULL이다.'),
 ]),
 ('실물 수량', [
  ('PHYSICAL_TOTAL_QTY','실물 재고 합계 수량','Physical Total Quantity (Generated)','INT','N','','생성 컬럼 (VIRTUAL)',
   '**창고에 실제로 있는 이 SKU의 총량 = 정상 + 검수 대기 + 불량 + 보류. 판매할 수 있는지와 관계없이 센다. 예: 10 + 3 + 1 + 2 = 16개.**\n'
   '`GENERATED ALWAYS AS (NORMAL_QTY + INSPECTION_PENDING_QTY + DEFECTIVE_QTY + HOLD_QTY) VIRTUAL` (IC-50 A, IC-51 A). 창고에 있는 판매 상품 전부다(보유 수량). INV·WMS 대사(1-8 A, IC-12 A)와 내부 대사 ④(IC-7 A)가 이 값을 쓴다. '
   '구성 4개와 합 모두 `INT`다 (MY-2 A, 전에는 구성 `NUMBER(7)`·합 `NUMBER(8)`). 구성 4개가 각각 CHECK >= 0이라 따로 CK를 두지 않는다. 예: 정상 10, 검수 대기 3, 불량 1, 보류 2이면 16.'),
  qty('NORMAL_QTY','정상 수량','Normal (Sellable) Quantity','**정상 판정을 받은 실물. 결제 대기로 예약됐거나 출고용으로 할당된 상품도 실제로 출고되기 전까지 여기에 포함된다. 예: 10개(그중 예약 2, 할당 3).**\n판매할 수 있는 실물. 예약·할당은 이 안에서 잡는다 (3-2 A).'),
  qty('INSPECTION_PENDING_QTY','검수 대기 수량','Inspection Pending Quantity','**생산 입고·반품·반송으로 도착해 검수 판정을 기다리는 실물. 검수 결과에 따라 정상 또는 불량으로 옮긴다. 예: 새로 도착한 니트 3개.**\n생산 입고 도착분과 반품 도착분 (6-3 B, 7-2 A), 반송 도착분 (IC-94 A). 검수를 마치면 정상·불량으로 옮긴다.'),
  qty('DEFECTIVE_QTY','불량 수량','Defective Quantity','**불량 판정이 끝난 실물. 수선 뒤 정상으로 돌리거나 폐기·업체 반품·일괄 매각으로 처리한다. 예: 1개.**\n수선해 정상으로 돌리거나 폐기·업체 반품·일괄 매각한다 (3-7 C, 7-4 A). 자사몰에서 B급으로 팔지 않는다.'),
  qty('HOLD_QTY','보류 수량','Hold Quantity','**품질 확인이나 촬영 등으로 정상 재고에서 잠시 빼 둔 실물. 진행 중인 보류 건의 남은 수량을 모두 더한 값이다. 검수 대기는 새로 도착해 첫 판정을 기다리는 것이고, 보류는 이미 정상에 들어온 것을 빼 둔 것이다. 보류 2개가 불량으로 판정되면 보류 −2, 불량 +2로 실물 합계는 그대로다. 예: 2개.**\n'
      '품질 확인, 촬영 대기 등으로 잠시 팔지 않는 실물. 진행 중 보류 건(`INV_STOCK_HOLD`)의 남은 수량 합계와 같다 (IC-52 C, 내부 대사 ⑤). 사유, 시작 일시, 해제 예정일은 보류 건에 있다. '
      '판매 가능 수량(정상 − 예약 − 할당)까지만 보류할 수 있다. 예약·할당은 풀지 않는다 (IC-72 A, IC-28 B).'),
 ]),
 ('확보 수량', [
  qty('RESERVED_QTY','예약 수량','Reserved Quantity',
      '**정상 재고 중 결제를 기다리는 주문이 먼저 잡아 둔 수량. 결제가 끝나면 할당으로 옮겨 간다. 예: 2개.**\n'
      '결제를 기다리는 주문이 잡은 정상 재고. 진행 중인 예약 상태 확보 행(입고 예정에 배정되지 않은 것)의 남은 수량 합계와 같다 (2-3 C, 8-3 A ②).'),
  qty('ALLOCATED_QTY','할당 수량','Allocated Quantity',
      '**정상 재고 중 결제가 끝난 주문이나 비주문 출고 요청에 배정된 수량. 실제로 출고하면 정상과 할당이 함께 줄어든다. 예: 3개.**\n'
      '결제를 마쳤거나 주문 없이 출고 요청이 잡은 정상 재고 (4-5 A, 4-10 A). 출고하면 정상과 함께 줄어든다 (1-5 A). 할당 상태 확보 행의 남은 수량 합계와 같다.'),
  ('STOCK_QUANTITY_CHANGED_AT','재고 수량 변경 일시','Stock Quantity Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '**실물 수량 4개(정상, 검수 대기, 불량, 보류), 예약, 할당, 안전 재고 중 하나라도 바뀔 때 갱신하는 시각. 결제 완료로 예약이 할당으로 옮겨 갈 때도 갱신된다. 예: 결제 완료 시각.**\n'
   '수량 7개(실물 4, 예약, 할당, 안전 재고) 중 하나라도 바꾸는 UPDATE에서 같은 문장으로 고친다 (IC-24 A). 일 스냅샷 대상은 그날 원장 변화가 있었거나 이 값이 그날 안인 행이다. '
   '등급·리오더 기준·수동 지정 여부만 바꾼 UPDATE는 고치지 않는다. 예: 등급 배치가 3만 행의 등급만 바꾼 날에는 스냅샷이 늘지 않는다. '
   '확보 수량 그룹 끝에 두지만 실물 수량을 바꿀 때도 고친다 (IC-32 B). 이름은 금액 잔액과 헷갈리지 않게 재고 수량으로 했다 (IC-61 A).'),
 ]),
 ('재고 관리 기준', [
  qty('SAFETY_STOCK_QTY','안전 재고 수량','Safety Stock Quantity',
      '**일반 고객 주문에 열지 않고 남겨 두는 수량. 판매 가능 수량에서 이만큼을 뺀 것이 일반 주문 가능 수량이고, 재발송·결품 대체는 이 수량까지 쓸 수 있다. 특정 실물을 따로 빼 두는 것이 아니라 숫자로만 남긴다(실물을 빼 두려면 보류). 예: 2개이면 판매 가능 5개 중 3개만 일반 주문에 열린다.**\n'
      '일반 주문이 쓰지 못하고 남겨 두는 수량 (5-1 B). 새 행은 재고 등급 기준의 기본 안전 재고 수량(등급이 없으면 등급 없음 행)으로 채운다 (IC-4 A, IC-309 A, IC-312 A). 관리자가 고치면 수동 지정 여부가 Y가 되고, N이면 등급이 바뀔 때 새 기본값으로 바뀐다 (IC-19 A). CHECK(판매 가능 >= 0)에는 넣지 않아 재발송은 안전 재고까지 쓴다. 이 값, 수동 지정 여부, 수동 지정 종료일이 바뀌면 같은 트랜잭션에서 안전 재고 변경 이력에 1행을 넣는다 (IC-53 C, IC-130 A). 이력의 변경 시점 판매 가능 수량은 같은 트랜잭션에서 UPDATE 직후 이 행을 다시 읽어 받는다 (IC-123 A, MySQL에 `RETURNING`이 없어 IC-406 A).'),
  yn('SAFETY_STOCK_MANUAL_YN','안전 재고 수동 지정 여부','Safety Stock Manually Set Flag','N',
     '관리자가 안전 재고를 고치면 Y (IC-19 A). N이면 월 등급 배치가 등급이 바뀐 행의 안전 재고를 새 등급 기본값으로 바꾼다. 예: A(10)에서 C로 떨어지면 N인 행은 C 기본값 2로 바뀐다. 기본값으로 되돌리면 N으로 돌린다. '
     '재고 등급 기준에 새 버전을 만들면 N인 행에도 새 기본값을 적용한다(적용 시작일이 오늘이면 그 작업, 미래면 그날 일 배치, IC-128 A, IC-315 A). 등급 배치와 기본값 적용의 UPDATE는 WHERE에 대상 등급과 N을 다시 걸어, 그사이 관리자가 고친 행을 건너뛴다. 같은 기본값의 일괄 적용은 한 번에 하나만 돌린다(배치 잠금, IC-132 A).'),
  ('SAFETY_STOCK_MANUAL_END_DT','안전 재고 수동 지정 종료일','Safety Stock Manual Setting End Date','DATE','Y','','',
   '행사처럼 기간을 정해 안전 재고를 올릴 때 관리자가 넣는다 (IC-129 B). 이 날이 지나면(종료일 < 오늘) 일 배치가 이력(사유 수동 지정 만료 복귀, 행위자 `BATCH`, IC-134 A)을 넣고 수동 지정 N, 종료일 NULL로 돌린다. 지난 날짜는 넣을 수 없고 같은 트랜잭션의 이력 CK가 막는다 (IC-135 A). '
   '수동 지정 N이면 NULL (CK). 예: 12/1 패딩 L을 5 → 20으로 올리며 종료일 12/31을 넣으면 1/1 배치가 5로 되돌린다. NULL이면 사람이 되돌릴 때까지 유지. 이 값이 바뀌어도 안전 재고 변경 이력에 1행을 넣는다 (IC-130 A). 자동 복귀 UPDATE는 WHERE에 수동 지정 Y와 종료일 < 오늘을 다시 걸어, 배치가 읽은 뒤 관리자가 연장한 행을 건너뛴다 (IC-132 A). '
   '2026-11-28 IC-129 B로 확정 테이블에 더한 컬럼이라 확정 칸은 비워 둔다.'),
  ('REORDER_POINT_QTY','리오더 기준 수량','Reorder Point Quantity',QTY,'Y','','CK (>= 0)',
   '**다시 생산·발주를 걸어야 하는지 알려 주는 경보 기준 수량. 판매 가능 수량에 곧 들어올 입고 예정(입고 기간 안, 아직 확보되지 않은 남은 수량)을 더한 값이 이 값 이하가 되면 재고 예외 "리오더 기준 도달"을 만든다. 판매를 막지 않고 알리기만 한다(판매를 막는 것은 안전 재고). 비우면 감시하지 않는다. 예: 기준 10개에 판매 가능 5개, 입고 기간 안 입고 예정이 없으면 5 <= 10이라 경보.**\n'
   'NULL이면 감시하지 않는다(시즌 한정 상품 등). 판매 가능 + Σ GREATEST(예정일이 오늘 + 입고 기간 안인 진행 중 입고 예정의 예정 − 검수 양품 − 검수 불량 − 확보, 0) <= 이 값이면 배치가 재고 예외 `LOW_STOCK`(신호 9)을 만든다 (IC-3 A, IC-8 A, IC-20 B). '
   '입고 기간은 공통코드 정책값 `STOCK_POLICY.REORDER_LEAD_DAYS_SALE`·`STOCK_POLICY.REORDER_LEAD_DAYS_SUPPLY`(판매 상품, 사은품·운영자재). 예: 판매 가능 2, 기준 10, 60일 뒤 입고 100, 입고 기간 30일이면 2 <= 10이라 경보. '
   '이미 발주한 상품은 다시 잡히지 않는다. 사은품·운영자재는 각 전용 현재고의 리오더 기준을 쓴다 (IC-49 C). 안전 재고(판매를 막는 값)와 다르다. 새 행은 재고 등급 기준의 기본 리오더 기준 수량(등급이 없으면 등급 없음 행)으로 채운다 (IC-309 A).'),
  yn('REORDER_POINT_MANUAL_YN','리오더 기준 수동 지정 여부','Reorder Point Manually Set Flag','N',
     '관리자가 리오더 기준을 고치면 Y (IC-19 A). 안전 재고와 따로 다룬다.'),
  cd('STOCK_GRADE_CD','재고 등급 코드','Stock Grade Code (ABC)','Y',n=10,
     desc='월 마감 배치가 상품 `PRD_SKU_SALES_DAILY_STAT`의 지난 3개월 판매로 다시 매긴다 (IC-4 A). 판매 이력이 없는 새 행은 NULL. '
          '등급별 안전 재고·리오더 기준 기본값은 재고 등급 기준 `INV_STOCK_GRADE_STANDARD`의 오늘 유효한 행에서 가져와(IC-309 A), 새 행과, 등급이 바뀐 행 중 수동 지정 여부가 N인 값에 적용한다 (5-1 B, IC-19 A). 등급이 NULL이면 등급 없음(`NONE`) 행을 쓴다 (IC-312 A). 처분 후보 추출에 쓰고, 순환 실사는 WMS가 이 등급과 WMS 실사 기록으로 뽑는다 (IC-21 B). '
          '등급이 NULL(판매 이력 없음)로 바뀌면 수동 지정 여부가 N인 안전 재고는 등급 없는 행의 공통 기본값으로 바꾸고 이력 사유는 등급 없음 기본값이다 (IC-77 B). '
          '등급은 SKU 단위로 매기고 같은 SKU의 창고 행에 같은 값을 넣는다. 산정 규칙(계산 기준, 관측 개월, 판매 수량 기준, 비교 범위, 동점, 최소 SKU 수, 신상품 유예)은 재고 등급 기준의 그 달 유효한 A·B·C 묶음 값 (IC-453 C~IC-457 A). '
          '바로 바꾸지 않고 후보가 상향·하향 연속 개월 수만큼 이어져야 바꾼다 (IC-458 A). 보관 센터 행은 보관 센터 기본값을 쓴다 (IC-459 A).'),
  ('STOCK_GRADE_EVALUATION_YM','재고 등급 산정 연월','Stock Grade Evaluation Year-Month','VARCHAR(6)','Y','','CK (YYYYMM)',
   '등급 배치가 이 행을 산정한 연월 (IC-25 A). 산정 연월이 있는데 등급이 NULL이면 판매 이력 없음, 산정 연월이 NULL이면 아직 매기지 않은 새 행이다(신상품 산정 유예로 뺀 행 포함, IC-457 A). 다른 행보다 오래됐으면 배치가 빠뜨린 것이다. 월 배치는 이 값이 산정할 달인 행을 건너뛰어 재실행해도 다시 세지 않고, 빠진 달이 있으면 마지막 산정 연월 다음 달부터 한 달씩 차례로 돈다 (IC-469 A). 예: `202611`.'),
  cd('STOCK_GRADE_CANDIDATE_CD','재고 등급 후보 코드','Stock Grade Candidate Code','Y',n=10,
     desc='월 등급 배치가 산정한 등급이 지금 등급과 다를 때 그 후보 (IC-458 A). 판매 이력 없음 후보는 `NONE`. 후보가 지금 등급(NULL이면 `NONE`)과 같아지거나 확정되면 NULL. '
          '값 목록은 재고 등급 기준 `STANDARD_GRADE_CD`(A, B, C, 등급 없음)를 다시 쓴다(값을 고치면 이 CK도 함께). 예: B 니트가 11월 A 후보 → A, 연속 1.'),
  ('STOCK_GRADE_CANDIDATE_MONTH_CNT','재고 등급 후보 연속 개월 수','Stock Grade Candidate Consecutive Month Count','INT','Y','','CK (>= 1)',
   '같은 후보가 이어진 달 수. 후보와 함께 채우거나 비운다 (CK). 직전 달 산정에서도 같은 후보였을 때만 1을 더하고, 같은 달 재실행은 세지 않는다 (IC-469 A). 이 값이 상향·하향 확정 개월 수(재고 등급 기준)에 이르면 등급을 바꾸고 둘 다 NULL로 (IC-458 A). 다른 후보가 나오면 1부터.'),
 ]),
 ('입출고·사용 이력', [
  ('LAST_PRODUCTION_INBOUND_AT','마지막 생산 입고 일시','Last Production Inbound At',TS,'Y','','',
   '생산 입고 원장과 같은 트랜잭션에서 갱신한다 (IC-1 A). 재입고 주기를 본다. 반품 입고는 넣지 않는다. 품절 시작 일시의 기준은 `FIRST_GENERAL_ORDERABLE_AT`으로 바뀌었다 (IC-71 A). 시스템 오픈 때 기초 재고는 이전 시스템의 마지막 생산 입고 일시를 옮기고, 없으면 NULL이다 (IC-79 A).'),
  ('LAST_OUTBOUND_AT','마지막 실물 출고 일시','Last Physical Outbound At',TS,'Y','','',
   '마지막으로 실물이 나간 일시. 판매·재발송·비주문 출고 원장과 같은 트랜잭션에서 갱신한다 (IC-1 A). 포장재 사용·수선 사용은 운영자재로 옮겨 넣지 않는다 (IC-22 A → IC-42 B). 처분(폐기, 업체 반품, 매각)은 넣지 않는다. '
   '장기 체류·장기 미사용 추출, 이월·처분 판단에 쓴다. 원장(사업연도 신고기한 + 5년)이 지워져도 남는다. 예: 3개월 동안 팔리지 않은 니트는 이 값이 3개월 전이다. '
   '출고마다 바뀌는 값이라 인덱스를 두지 않고, 월 추출 배치가 테이블 전체를 읽는다 (IC-75 A). 장기 재고 검토 목록은 등급별 장기 무출고 검토 기준 일수(재고 등급 기준)로 뽑는다 (IC-462 A). 시스템 오픈 때 기초 재고는 이전 시스템 값을 옮기고, 없으면 NULL이다 (IC-79 A).'),
 ]),
 ],
 idx=['UK `UK_INV_STOCK_SKU_WAREHOUSE` (`SKU_ID`, `WAREHOUSE_ID`) (IC-42 B로 SKU만 남아 일반 UK). SKU만으로 찾는 조회(상품 상세의 창고 합계)와 `PRD_SKU` FK 인덱스를 이 UK가 맡는다 (IC-74 A)',
      'IX `WAREHOUSE_LOCATION_ID` (FK, 로케이션을 지우거나 사용 중지하기 전 검사, IC-353 재확인 A)',
      'UK (`STOCK_ID`, `SKU_ID`): 입고 예정 복합 FK 2개가 가리키는 키. 현재고 ID가 PK라 중복은 생기지 않고, 이동의 출발·도착 현재고가 같은 SKU임을 DB가 막는다 (IC-366 A)',
      '`LAST_OUTBOUND_AT`에는 인덱스를 두지 않는다 (IC-75 A). 오래된 보류 감시는 보류 건 테이블에서 한다 (IC-56 A)'],
 check=[        '`AVAILABLE_QTY >= 0` (3-3 A). 수량 컬럼 7개는 각각 >= 0 (2-6 A). 생성 컬럼 3개는 세지 않는다',
        '`FIRST_GENERAL_ORDERABLE_AT IS NOT NULL AND GENERAL_ORDERABLE_QTY = 0`이면 `SOLD_OUT_AT` NOT NULL, 아니면 NULL (IC-1 A, IC-17 A, IC-71 A). `FIRST_GENERAL_ORDERABLE_AT`이 NULL이면 조건이 거짓이라 `SOLD_OUT_AT`은 NULL이어야 한다. '
        '이 CK를 건다: 수량·안전 재고를 바꾸는 모든 UPDATE가 같은 문장에서 `SOLD_OUT_AT`, `FIRST_GENERAL_ORDERABLE_AT`, `STOCK_QUANTITY_CHANGED_AT`을 고친다. 어디서 모아 고칠지는 백엔드 설계 때 정한다 (IC-73 A, 넘김 사항)',
        '`GENERAL_ORDERABLE_QTY > 0`이면 `FIRST_GENERAL_ORDERABLE_AT` NOT NULL (한 번 채우면 비우지 않음, IC-71 A)',
        '`SAFETY_STOCK_MANUAL_YN = \'Y\' OR SAFETY_STOCK_MANUAL_END_DT IS NULL` (수동 지정 N이면 종료일 NULL, IC-129 B)',
        '`STOCK_GRADE_CANDIDATE_CD`와 `STOCK_GRADE_CANDIDATE_MONTH_CNT`는 둘 다 NULL이거나 둘 다 NOT NULL. 후보는 `COALESCE(STOCK_GRADE_CD, NONE)`과 달라야 한다 (IC-458 A)'])

# =========================================================== 2. 수불 원장
table(t='INV_STOCK_LEDGER', ko='수불 원장 (실물 수량 변화 1건)', en='Stock Ledger',
 desc='재고 원장이라고도 부른다(같은 테이블). 판매 상품 현재고의 실물 쪽 수량(정상, 검수 대기, 불량, 보류)이 바뀐 사건 1건에 1행 (2-3 C). 사은품·운영자재는 전용 원장 (IC-43 B). 예약·할당 변화는 확보 테이블이 갖는다. 현재고 UPDATE와 같은 트랜잭션에서 INSERT하고 (2-1 A), 고치거나 지우지 않는다. '
      '잘못 넣은 행은 같은 사유의 반대 행으로 정정한다 (T-6 B, 선행 4). 재고를 바꾼 처리 기록은 종류마다 컬럼을 두고 사유에 맞는 하나만 채운다 (2-4 A). 수불부와 회계 구분은 사유별 합계로 낸다 (7-8 A). 재고를 바꾼 처리 기록은 원장 행을 만드는 처리이고, 관련 기록(이 출고가 처리한 출고 요청, 조정 수량을 센 창고 실사, 이 입고·검수가 속한 입고 예정)은 그 처리와 함께 보는 요청·실사·계획으로 원장은 이 단위로 회계·누계를 센다 (IC-109 A). 1행의 단위는 (재고를 바꾼 처리 1건, 현재고 1개, 사유 1개, 생산 입고·입고 검수는 입고 예정 1개, 출고 3사유는 출고 요청 1건)이고, 처리 안의 상품 줄 상세는 처리 테이블에 남는다. '
      '매일 검증은 처리 줄 합계와 원장 증감을 이 단위로 맞춰 본다. 줄 단위 처리 ID는 두지 않고, 창고 작업은 헤더 ID 그대로·클레임은 클레임 상품 ID다 (IC-101 C, IC-105 A, 창고 WC-139 A, IC-533 A). '
      '1차 재고는 기초 재고 사유로 들어온다 (IC-79 A, 1차-8 A, IC-82 A). 실제 사건 시각 컬럼은 두지 않는다: 날짜 귀속은 업무 일자가, '
      '검수 대기 적체 판정은 처리 시각(`CREATED_AT`)이 맡고, 실제 시각은 처리 테이블에서 읽는다 (IC-2 B, IC-90 B). '
      '변경 후 수량(보유, 보류, 불량 등)은 저장하지 않고 수불부 조회가 계산한다: 1차는 기초 재고부터의 원장 누계, 2차부터는 가장 가까운 일 스냅샷 + 그 사이 원장 (8-1 A, IC-100 A).',
 basis='1-3 A, 1-5 A, 1-7 A, 2-1 A, 2-3 C~2-5 A, 2-7 A, 3-6 A, 3-8 A, 6-3 B, 6-5 A, 7-1 A~7-4 A, 7-7 A, 7-8 A, 8-2 C, 8-6 C, 8-8 후속 B, T-5 A, T-6 B, T-10 A, IC-5 A, IC-6 A, IC-46 A, IC-82 A~IC-89 A, IC-90 B, IC-91 A~IC-93 A, IC-94 A~IC-100 A, IC-101 C, IC-102 A~IC-122 A, IC-291 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (원장, 선행 4). 정정은 반대 행으로 한다 (T-6 B). 업무 일자가 속한 사업연도의 신고기한 + 5년이 지나면 그 해 행을 매일 배치가 나눠서 DELETE한다 (8-6 C, IC-291 A, IC-400 A로 파티션 제거에서 바뀜). 지울 달의 말일 이후 일 스냅샷이 있을 때만 지우고, 없으면(1차는 기초 재고부터 누계) 건너뛰고 배치 실행 이력과 알림을 남긴다 (IC-289 A). 1차에는 일 스냅샷이 없어 원장을 지우지 않고, 원장 정리는 2차에 일 스냅샷과 함께 재고 보관 정리 작업 `INV_RETENTION_PURGE`의 단계로 둔다(첫 삭제 대상 2032-05보다 먼저 2차를 연다, IC-548 A). 원장의 출고 ID·출고 요청 ID는 FK 없는 값 참조라, 비주문 출고 정리(신고기한 + 5년)와 주문 10년 삭제가 출고·출고 요청을 지우면 1차에는 지우지 않는 원장 행이 없는 행을 가리킬 수 있다. 이것은 의도된 설계다: 원장 행은 SKU·현재고·수량·사유·업무 일자와 처리 키(출고·요청 번호가 글자로 남음)를 스스로 가진다. 대조는 대상이 남아 있을 때만 하고, 2차 원장 정리 때 원장 보존 기준을 출고 보존 기준과 맞춘다 (구현 IM-968 A)',
 part='없음 (IC-400 A, 8-6 C 변경). MySQL은 파티션 테이블에 FK를 걸 수도 받을 수도 없고 모든 UK에 파티션 키가 들어가야 해서(MY-7 A), FK 5개(현재고, 보류 건, 재고 예외, 입고 예정, 이동 입고 예정)와 UK 2개(중복 방지 키, 정정 대상)를 업무 일자와 상관없이 지키려고 파티션을 두지 않는다. 1년에 약 1,000만 행 [가정] (8-6 용량 추정). 주문 OC-254 A, 결제 PYC-151 A와 같다',
 keep='업무 일자가 속한 사업연도의 법인세 신고기한(공통코드 정책값 `STOCK_POLICY.CORPORATE_TAX_FILING_DUE`, 12월 결산이면 다음 해 4월 30일, 외부감사 법인 신고기한 연장 1개월까지 넣음, 공통코드 CM-52 A) + 5년 (IC-291 A, 국세기본법 85조의3 2항·법인세법 116조 1항의 기산점) [확인 필요: 세무, 결손금 이월 공제 때 더 긴 보존(법인세법 116조 1항 단서)과 수불 원장이 장부·증빙에 해당하는지]',
 cols=[
 ('식별', [
  ('STOCK_LEDGER_ID','수불 원장 ID','Stock Ledger Unique Identifier',ID,'N','','PK',''),
  fk('STOCK_ID','현재고 ID','Stock on Hand Identifier','INV_STOCK','N','',
     '창고와 품목은 현재고 행에서 읽는다 (1-6 A). 수불 조회는 현재고와 조인 한 번이다.'),
  cd('STOCK_LEDGER_REASON_CD','수불 사유 코드','Stock Ledger Reason Code',
     desc='27개. 창고 이동 출고·입고는 1-7 A로 자리만 두었다가 IC-358 C로 열었다. 세트 풀기 출고·입고와 되묶기 출고·입고 4개는 2026-12-02 IC-373 A·IC-377 B로 더했다 (7-1 A, 기초 재고 IC-82 A, 반송 입고·검수 IC-94 A, 불량 해제 IC-98 A, 고객 직접 반품 입고 IC-107 A). 값마다 1차에 쓸 수 있는지 차수 칸에 표시한다(재고를 바꾼 처리가 1차에 없는 사유는 2차, IC-96 A). 포장재 사용·수선 사용은 운영자재 원장으로 옮겼다 (IC-46 A). 사유마다 채울 처리 컬럼과 버킷별 증감 방향을 테이블 수준 CK로 묶는다. 회계 구분은 코드의 `ATTR1` (7-8 A).'
     ' 가마감 달에 넣을 수 있는지는 `ATTR2`(Y/N, IC-264 A). Y는 고객·택배 쪽에서 늦게 확정되는 일과 월말 실사 10개(판매 출고, 재발송 출고, 비주문 출고, 반품 입고, 고객 직접 반품 입고, 반품 검수, 반송 입고, 반송 검수, 실사 조정, 1차 고객 철회 반품 IC-544 A)이고 나머지 17개는 N이다 (IC-277 A, 세트 풀기·되묶기 4개는 IC-373 A·IC-377 B로 N). 비주문 출고(협찬, 촬영 샘플)도 배송 출고 요청 → 택배 출고 확정 경로라 출고 확정이 늦게 들어오는 것이 판매 출고와 같아 Y다.'),
  ref('REVERSED_STOCK_LEDGER_ID','정정 대상 원장 ID','Wrong Stock Ledger Identifier Canceled by This Row',  # IC-318 A: 이름만 바꿈
      desc='**잘못 넣은 원장 행을 반대 부호로 취소하는 행(정정 행)에, 그 잘못 넣은 행의 ID를 넣는다. 예: 95장 출고를 원장 9001에 −100으로 넣었다면 +100을 넣는 취소 행에 9001.**\nNOT NULL이면 정정 행이다. 원래 행과 같은 사유를 쓰고 증감은 모두 반대다 (T-6 B). 한 행은 한 번만 정정한다 (UK, IC-92 A, IC-400 A). FK 없이 둔다 (T-6 B. 당시 이유는 원장 파티션 제거였고, IC-400 A로 파티션을 없앤 뒤에도 값 참조 그대로, IC-408 C). '
           '원래 행과 같은 현재고·사유인지는 애플리케이션이 검사한다. 마감한 달의 행을 정정하면 정정 행의 업무 일자는 미마감 달이나 마감 수정한 달이고, 가마감 달은 정정 행의 사유(원래 행과 같음)가 가마감 입력 가능일 때만 넣는다 (8-2 C, IC-264 A). '
           '행의 뜻(방향이 모두 반대)을 바꾸고 CHECK 3개가 이 값을 보므로 사유 바로 다음에 둔다 (IC-93 A).', extra='UK'),
  ('REPOSTED_FROM_STOCK_LEDGER_ID','재기록 원본 원장 ID','Wrong Stock Ledger Identifier Re-entered by This Row',ID,'Y','','FK 없음 (인덱스 없음)',  # IC-318 A: 이름만 바꿈
   '**잘못 넣은 원장 행을 취소한 뒤 맞는 값으로 다시 넣는 행(재기록 행)에, 그 잘못 넣은 행의 ID를 넣는다. 예: 9001(−100)을 취소한 뒤 −95를 다시 넣는 행에 9001. 취소 행에는 채우지 않는다.**\n'
   'NOT NULL이면 재기록 행이다: 정정한 원래 행을 올바른 값으로 다시 넣은 행 (IC-88 A). 예: 출고 95장을 원장 9001에 −100으로 넣었다면, 정정 행 +100(키 `REVERSAL:9001`) 뒤에 '
   '재기록 행 −95(키 `REPOST:9001`)가 9001을 가리킨다. 키 UK로 잘못 넣은 행 하나에 재기록은 한 번이다. 원래 행에서 재기록 행을 찾을 때는 키 UK를 쓰므로 인덱스를 두지 않는다. '
   '이 행이 취소하는 잘못 입력 원장 ID(`REVERSED_STOCK_LEDGER_ID`)와 함께 채울 수 없다 (CK, IC-117 A). 원래 행이 이미 정정됐는지, 같은 현재고·사유인지는 애플리케이션이 검사한다. 재고를 바꾼 처리 컬럼은 원래 행과 같다. 정정 행과 같은 트랜잭션에서 넣고 현재고에는 두 행의 순증감을 한 번 반영한다 (IC-89 A). 출고 사유면 확보도 같은 순차이로 한 번 고친다: 덜 나갔으면 출고 되돌림(요청 키 `LEDGER_REV:{정정 원장 ID}:`), 더 나갔으면 진행 중 확보에서 출고 차감, 0이면 그대로 (IC-286 A). '
   '입고 예정을 가리키는 사유(생산 입고, 입고 검수, 창고 이동 입고)면 입고 예정 행을 먼저 잠그고(입고 예정 → 현재고 순) 입고 수량·검수 누계에 같은 순차이를 반영한다. 걸리는 CHECK가 있으면 정정 전체가 실패하고, 확보 정리를 먼저 한다 (IC-474 A). '
   'MySQL은 CHECK를 문마다 검사하므로 정정 후 값을 먼저 계산해 입고 수량·검수 누계·종료 사유·첫·마지막 도착 일시·검수 완료 일시를 UPDATE 하나로 바꾼다(정리 전에 종료한 차수도, IC-482 A). 수량 정리까지 마친 차수는 같은 트랜잭션에서 정리를 되돌리고 정정한 뒤 종료 사유를 다시 정하고 정리를 다시 하며 상태는 완료 그대로다 (IC-478 A). 재고 예외를 가리키는 창고 이동 입고 행(분실 정리 행)과 그 짝인 이동 중 분실 실사 조정 행의 정정은 누계를 고치지 않는다 (IC-479 A). '
   'FK 없이 둔다 (당시 이유는 원장 파티션 제거였고, IC-400 A로 파티션을 없앤 뒤에도 값 참조 그대로, IC-408 C).'),
  ('LEDGER_KEY_VAL','원장 중복 방지 키','Stock Ledger Idempotency Key Value','VARCHAR(100)','N','','UK',
   '형식 (2-5 A): ① 처리 기록이 있는 사유는 `{사유 코드}:{처리 ID}:{현재고 ID}` (IC-102 A). 출고 3사유는 출고 요청마다 1행이라 `{사유 코드}:{출고 ID}:{출고 요청 ID}:{현재고 ID}` (IC-106 A, 최대 78자). '
   '예: 주문 티셔츠와 교환 재발송 티셔츠를 한 박스(출고 5501)로 합포장하면 `SALES_SHIPMENT:5501:7001:1001`과 `RESHIP_SHIPMENT:5501:7002:1001`로 갈린다(배송 DC-24 B). '
   '② 생산 입고·입고 검수는 끝에 입고 예정 ID를 붙여 입고 예정마다 1행이다: `{사유 코드}:{처리 ID}:{현재고 ID}:{입고 예정 ID}` (IC-105 A, 최대 78자. 모든 형식 중 가장 긴 키도 78자, IC-115 A). '
   '③ 처리 기록이 없거나 처리 하나가 여러 행을 만드는 사유(보류 설정·해제, 불량 전환, 불량 해제)는 `{사유 코드}:{요청 키}:{현재고 ID}`. 요청 키는 관리자 요청마다 화면이 한 번 발급하는 UUID(36자)라 이중 클릭·재시도를 막는다 (IC-103 A). 고객 직접 반품 입고는 클레임 상품마다 미확인 입고 연결이 한 번이라 `DIRECT_RETURN_INBOUND:{클레임 상품 ID}:{현재고 ID}`다(클레임 CL-26 A, IC-509 A, 전에는 연결 요청 키 IC-119 A). '
   '2·3차의 반송 검수는 `RETURNED_INSPECTION:WAYBILL:{운송장 ID}:{현재고 ID}`다(4차 키의 입고 검수 ID와 운송장 ID가 같은 숫자여도 겹치지 않게 `WAYBILL`을 넣음, 차수-14 A). 1~3차 고객 철회 반품은 `WITHDRAW_RETURN:{주문 상품 ID}:{순번}:{현재고 ID}`(순번은 그 주문 상품의 반품 확인 차례, IC-544 A, 차수-13 A). 세트 풀기 출고·입고와 되묶기 출고·입고도 이 형식이고, 한 번의 풀기·되묶기는 세트 행과 낱개 행이 모두 같은 요청 키를 써서 그 키로 묶인다 (IC-374 A). '
   '한 요청으로 SKU 여러 개를 처리하면(예: 셔츠 M 3벌과 니트 L 2벌을 한 번에 불량 전환) 원장은 현재고마다 1행이라 끝에 현재고 ID를 붙인다 (IC-122 A, 최대 78자). '
   '④ 정정 `REVERSAL:{원래 원장 ID}`, 재기록 `REPOST:{원래 원장 ID}`(IC-88 A), 기초 재고 `OPENING:{현재고 ID}`(IC-82 A). '
   '⑤ 피킹 결품 실사 조정은 결품 처리 키 뒤에 현재고 ID를 붙인 `DLV_PICK:{출고 요청 상품 ID}:{WMS 결품 통지 번호}:{현재고 ID}`다. 같은 결품 통지가 다시 오면 이 UK와 재고 해제 이력 UK가 함께 막는다. 그 뒤 실물을 찾아 늘리는 초과 발견 조정은 ① 형식(처리 ID = 현장 발견 재고 예외 ID)이다 (IC-518 B, IC-522 A). '
   '같은 키로 두 번 넣으면 UK 위반으로 처리 전체가 되돌아간다. 원장에 파티션이 없어 업무 일자와 상관없이 한 번만이다 (IC-400 A).'),
  ('BUSINESS_DT','업무일','Business Date','DATE','N','','',
   '수불부·특정 날짜 수량·내부 대사 ①이 쓰는 날짜 (8-2 C). 처리 일시(`CREATED_AT`)보다 늦을 수 없다 (CK). 미마감 달(또는 승인받아 마감 수정한 달)만 넣을 수 있고, 가마감 달은 가마감 입력 가능 사유만 넣을 수 있다(IC-264 A). 애플리케이션이 월 마감 테이블로 검사한다.'),
 ]),
 ('실물 증감', [
  dqty('NORMAL_DELTA_QTY','정상 수량 증감','Normal Quantity Delta','부호 있음. 사유별 방향은 CK (예: 판매 출고는 <= 0).'),
  dqty('INSPECTION_PENDING_DELTA_QTY','검수 대기 수량 증감','Inspection Pending Quantity Delta','생산 입고·반품 입고·고객 직접 반품 입고·반송 입고는 +, 입고 검수·반품 검수·반송 검수는 − (6-3 B, 7-2 A, IC-94 A).'),
  dqty('DEFECTIVE_DELTA_QTY','불량 수량 증감','Defective Quantity Delta','검수·불량 전환은 +, 수선 복귀·불량 해제·처분은 − (7-4 A, IC-98 A). 처분은 정상 ≤ 0, 불량 ≤ 0, 하나 이상 < 0 (IC-97 A, IC-104 A).'),
  dqty('HOLD_DELTA_QTY','보류 수량 증감','Hold Quantity Delta','보류 설정은 +, 보류 해제는 − (3-6 A).'),
  ('PHYSICAL_TOTAL_DELTA_QTY','실물 재고 증감 수량','Physical Total Quantity Delta (Generated)','INT','N','','생성 컬럼 (VIRTUAL)',
   '`GENERATED ALWAYS AS (NORMAL_DELTA_QTY + INSPECTION_PENDING_DELTA_QTY + DEFECTIVE_DELTA_QTY + HOLD_DELTA_QTY) VIRTUAL` (IC-87 A). 현재고 `PHYSICAL_TOTAL_QTY`의 짝이고, 증감 4개와 합 모두 `INT`다 (MY-2 A). '
   '상태 이동 사유(입고 검수, 반품 검수, 반송 검수, 보류 설정, 보류 해제, 불량 전환, 불량 해제, 수선 복귀)는 0이어야 한다 (CK). 예: 입고 검수에서 검수 대기 −95, 정상 +93, 불량 +1이면 −1이라 막힌다. '
   '내부 대사 ④, 스냅샷 월 누계, 수불부의 사유별 실물 합계가 이 값을 쓴다.'),
 ]),
 ('재고를 바꾼 처리와 관련 기록', [  # IC-319 A
  ref('SHIPMENT_ID','원인 출고 ID','Stock-Changing Delivery Shipment Identifier',
      desc='판매 출고·재발송 출고·비주문 출고 (1-5 A). 배송 출고 행을 만드는 트랜잭션에서 넣는다. 출고 원인은 배송 출고 요청의 원인 코드에서 옮겨 사유를 고른다 (7-1 A). 합포장 출고는 출고 요청마다 행을 나눈다 (IC-106 A). 고객 철회 반품은 그 주문 상품을 내보낸 출고다 (IC-544 A, 차수-13 A). '
           '보존 기간이 지나 출고가 먼저 지워지면 이 값은 없는 행을 가리킬 수 있고, 이것은 의도된 설계다. 대조는 대상이 남아 있을 때만 한다 (구현 IM-968 A).'),
  ref('WAYBILL_ID','원인 운송장 ID','Stock-Changing Waybill Identifier (Pickup or Returned Shipment)',
      desc='반품 입고는 회수 운송장(배송 완료 = 창고 도착 처리와 같은 트랜잭션, 7-2 A), 반송 입고는 수령 거절·주소 불명으로 반송 완료(`COURIER_RETURNED`)된 출고 운송장(반송 완료 처리와 같은 트랜잭션, IC-94 A). 창고 입고 검수 작업(4차)이 없는 2·3차의 반송 검수도 같은 출고 운송장을 채운다 (차수-14 A). 어느 운송장인지는 사유로 정해진다: 반품 입고면 회수 운송장 `DLV_PICKUP_WAYBILL`, 반송 입고·반송 검수면 출고 운송장 `DLV_SHIPMENT_WAYBILL`. 컬럼은 하나로 두고, 재고 매일 검증이 사유에 맞는 운송장 테이블에 그 ID가 있는지 대조한다 (배송 DC-94 B, IC-539 A). 결정 원문의 "배송 패키지 ID"는 배송 DC-61 A로 운송장이 됐다.'),
  ref('CLAIM_ITEM_ID','원인 클레임 상품 ID','Stock-Changing Claim Item Identifier',
      desc='반품 검수 (7-2 A). 클레임은 검수 결과 테이블을 따로 두지 않고 클레임 상품 행에 검수 수량을 두므로 처리 ID는 클레임 상품 `CLM_CLAIM_ITEM`(이름 후보) ID다. 값 참조, FK 없음 (클레임 CL-29 A·CL-39 A, IC-507 A, 전 이름 `CLAIM_INSPECTION_ID`).'),
  ref('RECEIPT_ID','원인 창고 입고 작업 ID','Stock-Changing Warehouse Receipt Identifier',
      desc='생산 입고 (도착, 6-3 B)와 고객 직접 반품 입고 (창고 미확인 입고를 클레임에 연결할 때, IC-107 A, 4차부터). 대상은 창고 입고 작업 `SCM_RECEIPT`(4차).'+' 값 참조이고 FK는 걸지 않는다(창고 작업 행은 36개월 뒤 지워지고 원장은 더 오래 남음, 창고 WC-139 A·WC-193 A). 창고 매일 검증이 작업 행이 남아 있는 동안 같은 현재고·수량인지 대조한다 (IC-533 A).'+' 계획은 아래 `INBOUND_PLAN_ID`에 따로 남는다 (T-5 A).'),
  ref('RECEIPT_INSPECTION_ID','원인 입고 검수 작업 ID','Stock-Changing Warehouse Receipt Inspection Identifier',
      desc='입고 검수 (6-3 B)와 4차부터의 반송 검수 (IC-94 A, 반송 박스도 창고 입고 검수로 기록. 2·3차의 반송 검수는 이 칸을 비우고 `WAYBILL_ID`를 채움, 차수-14 A). 대상은 창고 입고 검수 작업 `SCM_RECEIPT_INSPECTION`(4차).'+' 값 참조이고 FK는 걸지 않는다(창고 작업 행은 36개월 뒤 지워지고 원장은 더 오래 남음, 창고 WC-139 A·WC-193 A). 창고 매일 검증이 작업 행이 남아 있는 동안 같은 현재고·수량인지 대조한다 (IC-533 A).'),
  ref('DISPOSAL_WORK_ID','원인 창고 처분 작업 ID','Stock-Changing Warehouse Disposal Work Identifier',
      desc='수선 복귀, 폐기, 업체 반품, 일괄 매각 (7-4 A). 화물 출고는 배송을 거치지 않는다. 폐기 증빙은 창고 처분 작업에 둔다. 대상은 창고 처분 작업 `SCM_DISPOSAL_WORK`(4차).'+' 값 참조이고 FK는 걸지 않는다(창고 작업 행은 36개월 뒤 지워지고 원장은 더 오래 남음, 창고 WC-139 A·WC-193 A). 창고 매일 검증이 작업 행이 남아 있는 동안 같은 현재고·수량인지 대조한다 (IC-533 A).'),
  fk('STOCK_HOLD_ID','원인 보류 건 ID','Stock-Changing Stock Hold Case Identifier','INV_STOCK_HOLD','Y','',
     '보류 설정, 보류 해제, 보류에서의 불량 전환(보류 증감 ≠ 0) (IC-55 A, IC-86 A). 같은 INV 안이라 FK다 (2-4 A). (`STOCK_HOLD_ID`, `STOCK_ID`)가 보류 건 UK1을 가리키는 복합 FK라 다른 현재고의 보류 건을 가리킬 수 없다 (IC-297 A, FK는 2차). '
     '보류 건의 해제 누계를 같은 트랜잭션에서 고치고, 보류 설정을 정정·재기록하면 보류 건의 보류 수량을 고친다 (IC-54 A, IC-294 A).'),
  fk('STOCK_EXCEPTION_ID','원인 재고 예외 ID','Stock-Changing Stock Exception Identifier','INV_STOCK_EXCEPTION','Y','',
     '실사 조정 (7-7 A, 8-8 후속 B). 이동 중 분실을 정리하는 창고 이동 입고 행도 대사 ⑥ 예외를 채운다 (IC-362 B). 피킹 결품 실사 조정과 그 뒤 초과 발견 조정은 결품 트랜잭션이 만들거나 덧붙인 현장 발견 예외를 채운다 (IC-518 B, IC-522 A). 대사 차이·현장 발견 예외 행이 조정 요청 역할을 한다. 같은 INV 안이라 FK다 (2-4 A). 예외는 파티션이 없어 FK를 걸 수 있다 (T-2 A, MY-7 A).'),
  ('SHIPMENT_REQUEST_ID','관련 출고 요청 ID','Shipment Request Identifier Fulfilled by This Shipment',ID,'Y','','FK 없음 (인덱스 없음)',
   '판매·재발송·비주문 출고이면 NOT NULL, 다른 사유이면 NULL (CK, IC-106 A). 합포장 출고는 출고 요청마다 행을 나눈다. 회계 구분을 정하는 값(재발송의 클레임 귀책, 비주문 유형)이 출고 요청에 있어 7-8 A가 행 단위로 작동한다. '
   '예: 교환 재발송(고객 귀책)과 사고 재발송(회사 귀책) 티셔츠가 한 박스로 나가면 원장 2행. 다른 도메인이라 FK 없이 두고, 조회는 출고 ID 인덱스로 찾아 이 값으로 거른다. 재고를 바꾼 처리가 아니라 관련 기록이라 "처리는 정확히 하나" CK에 넣지 않는다. 정정·재기록 행은 원래 행과 같은 값. '
   '값의 출처: 출고 처리 트랜잭션이 출고 → 운송장 상품 → 출고 요청 상품을 따라 요청과 요청별·SKU별 수량을 구해 넣는다. 화면이나 호출 값으로 받지 않는다. 배송 ID라 DB 제약으로 맞는지 검사할 수 없어, 매일 검증이 (출고, 출고 요청, 현재고, 사유) 단위로 배송과 맞춰 본다 (IC-120 A). '
   '보존 기간이 지나 출고 요청이 먼저 지워지면 이 값은 없는 행을 가리킬 수 있고, 이것은 의도된 설계다. 대조는 대상이 남아 있을 때만 한다 (구현 IM-968 A).'),
  refn('STOCKTAKE_ID','관련 창고 실사 작업 ID','Warehouse Stocktake Identifier That Counted the Adjusted Quantity',
      desc='실사 조정에서 실물을 센 창고 실사 작업 `SCM_STOCKTAKE`(4차, 값 참조, IC-533 A) (1-3 A). 재고를 바꾼 처리는 재고 예외 ID(필수)이고 이 컬럼은 선택이라 "처리는 정확히 하나" CK에 넣지 않는다. '
           '실사가 없는 예외(대사 차이, 현장 발견)의 조정이면 NULL. 실사 조정이 아니면 NULL (CK, IC-91 A). 인덱스는 두지 않는다: 실사에서 원장으로는 재고 예외 FK 인덱스로 찾는다 (IC-116 A).'),
  fk('INBOUND_PLAN_ID','관련 입고 예정 ID','Inbound Plan Identifier This Receipt or Inspection Belongs To','INV_INBOUND_PLAN','Y','',
     '사유가 생산 입고, 입고 검수, 창고 이동 입고이면 NOT NULL, 다른 사유이면 NULL (CK, T-5 A, IC-6 A로 입고 검수 추가, IC-358 C로 창고 이동 입고 추가). '
     '창고 이동 입고는 도착 창고 행의 이동 입고 예정을 가리킨다. 창고 이동 출고 행은 출발 창고 행이라 이 컬럼은 NULL이고, 이동 출고 입고 예정 `TRANSFER_INBOUND_PLAN_ID`가 그 이동을 가리킨다 (IC-365 B). 입고 검수 원장은 이 차수의 검수 누계를 함께 고친다. 원가 경로 "입고 원장 → 입고 예정 → SCM 발주 라인" (6-5 A). 예정 없이 들어온 물건은 관리자가 입고 예정을 먼저 등록한다 (6-1 A). 한 입고에 같은 SKU가 입고 예정 여러 개로 들어오면 입고 예정마다 원장 1행이고 키 끝에 이 ID를 붙인다 (IC-105 A). '
     'FK는 복합 (`INBOUND_PLAN_ID`, `STOCK_ID`) → 입고 예정 UK (`INBOUND_PLAN_ID`, `STOCK_ID`)로 걸어 다른 SKU의 입고 예정을 속한 입고 예정으로 적지 못하게 한다. 이 값이 NULL이면 복합 FK는 검사하지 않는다 (IC-199 A).'),
  fk('TRANSFER_INBOUND_PLAN_ID','창고 이동 입고 예정 ID','Transfer Inbound Plan Identifier This Transfer-Out Belongs To','INV_INBOUND_PLAN','Y','',
     '사유가 창고 이동 출고이면 NOT NULL, 아니면 NULL (CK, IC-365 B). 출발 창고 행의 이동 출고가 도착 창고의 이동 입고 예정을 가리킨다. '
     'FK는 복합 (`TRANSFER_INBOUND_PLAN_ID`, `STOCK_ID`) → 입고 예정 UK (`INBOUND_PLAN_ID`, `FROM_STOCK_ID`)로 걸어, 이 원장 행의 현재고가 그 이동의 출발 현재고가 아니면 막는다 (IC-199 A와 같은 방식). '
     '내부 대사 ⑥은 이 컬럼으로 이동마다 출발 원장 합계를 낸다 (IC-361 B). 예: 입고 예정 #501(부산 201 → 이천 101) → 부산 행 원장 (501, 201).'),
 ]),
 ('세부 사유·승인', [
  cd('ADJUSTMENT_DETAIL_REASON_CD','실사 조정 세부 사유 코드','Stocktake Adjustment Detail Reason Code','Y',
     desc='사유가 실사 조정이면 NOT NULL, 다른 사유이면 NULL (CK, 7-7 A). 감모손실과 입력 오류를 나눈다.'),
  cd('DEFECT_REASON_CD','불량 사유 코드','Defect Reason Code','Y',
     desc='불량 전환이면 NOT NULL, 아니면 NULL (CK, IC-114 A). 오염·파손·봉제·원단·인쇄·부자재·기타. 정상에서의 불량 전환은 처리 기록이 없어 원장이 유일한 기록이라, 원인별·SKU별 불량 집계와 공장 반품 근거로 쓴다. 사유 설명 필수는 그대로다(IC-5 A). WMS 입고 검수와 클레임 반품 검수도 같은 공통코드 그룹을 쓴다(넘김). 정정 행은 원래 행과 같은 값.'),
  adm('REQUESTED_BY_ADMIN_USER_ID','조정 요청 관리자 ID','Adjustment Requesting Administrator Identifier',
      desc='실사 조정을 요청한 관리자. 사유가 실사 조정이면 NOT NULL, 아니면 NULL (CK, IC-110 A). 피킹 결품 실사 조정은 결품을 등록한 관리자다(IC-521 A). 승인 관리자와 같으면 막는다(자기 승인 금지 CK). 승인이 필요한 조정은 승인 트랜잭션에서 원장을 넣어 `CREATED_BY`가 승인자라, 요청자는 이 컬럼에만 남는다. 정정 행은 원래 행과 같은 값. ' + ADM),
  adm('APPROVED_BY_ADMIN_USER_ID','조정 승인 관리자 ID','Adjustment Approving Administrator Identifier',
      desc='실사 조정의 비교 수량이 적용 승인 기준 수량을 넘으면 필수 (7-7 A). 피킹 결품 실사 조정은 승인 없이 넣고 사후 확인한다(IC-521 A). 결품 뒤 찾아 늘리는 초과 발견 조정에는 기준이 그대로 걸린다(IC-522 A). 기준을 행에 복사해 CHECK가 검사한다 (IC-111 A). 요청 관리자와 같을 수 없다 (IC-110 A). 실사 조정이 아니면 NULL (CK, IC-118 A). FK라 MySQL이 인덱스를 만든다 (IC-116 A의 인덱스 없음을 IC-513 A로 바꿈). 승인과 원장 반영이 같은 트랜잭션이라 승인 시각은 `CREATED_AT`이다 (IC-112 A). ' + ADM),
  qty('APPROVAL_THRESHOLD_QTY','적용 승인 기준 수량','Applied Approval Threshold Quantity',
      '원장을 넣는 순간의 실사 조정 승인 기준 수량(공통코드 정책값 `STOCK_POLICY.STOCKTAKE_APPROVAL_QTY`)을 복사하고 고치지 않는다. 사유가 실사 조정이면 NOT NULL, 아니면 NULL (CK, IC-111 A). 정책값이 10개에서 20개로 바뀌어도 당시 기준이 남는다. '
      '비교 수량(늘어난 수량 합과 줄어든 수량 합의 절대값 중 큰 값)이 이 값을 넘으면 승인 관리자 NOT NULL (CK). 예: 정상 −15, 불량 +15면 비교 수량 15, 기준 10이면 승인 필수. 금액 기준은 원가가 없어 쓰지 않는다(6-5 A). 정정 행은 원래 행과 같은 값.',d='',null='Y',t='INT'),
  ('REASON_NOTE_CN','사유 메모','Reason Note','VARCHAR(167)','Y','','',
   '관리자가 처리하는 사유(보류 설정, 보류 해제, 불량 전환, 불량 해제)와 정정 행이면 NOT NULL (CK, IC-5 A, IC-16 A, IC-98 A). 보류 사유 "기타"의 메모는 보류 건으로 옮겼다 (IC-55 A). 정정 행에는 정정 이유를 적는다(예: "수량 입력 오류, 송장 기준 95개"). 다른 사유는 선택. 예: "고객 불만 3건으로 보풀 확인", "B-11 선반에서 오염 발견". '
   '실사 조정은 재고 예외의 처리 내용이 같은 역할이라 필수가 아니다. 길이는 바이트 기준(한글 약 160자)이고 단위는 공통 규칙(주문 OC-115)을 따른다.'),
 ]),
 ],
 idx=['IX (`STOCK_ID`, `BUSINESS_DT`) (수불부 조회: 현재고 + 기간)',
      'IX `INBOUND_PLAN_ID`, `STOCK_EXCEPTION_ID`, `STOCK_HOLD_ID` (FK, 입고 예정·예외·보류 건 삭제 전 검사, T-2 A, T-3 A, IC-57 A, IC-92 A)',
      'IX `TRANSFER_INBOUND_PLAN_ID` (FK, 입고 예정 삭제 전 검사와 내부 대사 ⑥의 이동별 출발 합계, IC-365 B)',
      'IX 재고를 바꾼 처리 컬럼 6개 (값 참조, 처리에서 원장을 찾는 조회와 매일 검증. 업무 일자를 모르는 조회다, IC-92 A)',
      'UK `LEDGER_KEY_VAL`, UK `REVERSED_STOCK_LEDGER_ID` (업무 일자와 상관없이 한 번만, IC-92 A, IC-400 A)',
      'IX `BUSINESS_DT` (월 마감 행 수·증감 합계 대조(IC-253 A, IC-329 A)와 신고기한 + 5년 삭제 배치가 그 달·그 해 행만 읽는다. 파티션을 없애 반영 때 더한 인덱스, IC-400 A, IC-409 A로 둠)'],
 check=['사유별 재고를 바꾼 처리: 처리 컬럼 8개(`SHIPMENT_ID`~`STOCK_EXCEPTION_ID`) 중 사유에 맞는 하나만 NOT NULL, 나머지는 NULL (2-4 A). 보류 설정·보류 해제는 `STOCK_HOLD_ID`, 불량 전환은 보류 증감 ≠ 0이면 `STOCK_HOLD_ID`이고 = 0(정상에서의 전환, 처리 기록 없음, 행위자는 `CREATED_BY`)이면 모두 NULL '
        '(IC-55 A, IC-85 A, IC-86 A). 기초 재고와 불량 해제는 모두 NULL (IC-82 A, IC-98 A). 반송 입고는 `WAYBILL_ID`, 반송 검수는 `WAYBILL_ID`(2·3차)와 `RECEIPT_INSPECTION_ID`(4차부터) 중 정확히 하나 (IC-94 A, 차수-14 A). 고객 직접 반품 입고는 `RECEIPT_ID` (IC-107 A). 창고 이동 출고·입고는 모두 NULL이고, 이동 중 분실을 정리하는 이동 입고만 `STOCK_EXCEPTION_ID` (WMS 이동 작업 연결은 WMS 설계 때, IC-358 C, IC-362 B, IC-367 A). 세트 풀기 출고·입고와 되묶기 출고·입고는 모두 NULL (IC-373 A, IC-377 B). 고객 철회 반품은 `SHIPMENT_ID` (IC-544 A). 정정 행과 재기록 행은 원래 행과 같은 처리 컬럼을 채운다 (IC-88 A)',
        '사유별 증감 방향: 사유마다 + / − / 0인 버킷을 고정한다. `REVERSED_STOCK_LEDGER_ID`가 NOT NULL이면 방향을 모두 반대로 본다 (T-6 B). 기초 재고는 정상·불량 >= 0, 검수 대기·보류 = 0 (IC-82 A). 처분 3사유(폐기, 업체 반품, 일괄 매각)는 정상 ≤ 0, 불량 ≤ 0, 둘 중 하나 이상 < 0, 검수 대기·보류 = 0이라 한 작업에 섞인 정상·불량을 한 행에 담는다 (IC-97 A, IC-104 A, 7-4 A 변경). '
        '반송 입고와 고객 직접 반품 입고는 검수 대기 +, 반송 검수는 검수 대기 −·정상 +·불량 + (IC-94 A). 불량 해제는 불량 −·정상 + (IC-98 A). '
        '창고 이동 출고는 정상·불량 ≤ 0이고 하나 이상 < 0, 창고 이동 입고는 정상·불량 ≥ 0이고 하나 이상 > 0, 둘 다 검수 대기·보류 = 0: 보류는 해제한 뒤, 검수 대기는 검수를 끝낸 뒤 옮긴다 (IC-358 C, IC-367 A). 세트 풀기 출고(세트 행)와 되묶기 출고(낱개 행)는 정상 ≤ 0, 세트 풀기 입고(낱개 행)와 되묶기 입고(세트 행)는 정상 ≥ 0, 넷 다 검수 대기·불량·보류 = 0 (IC-373 A, IC-375 A, IC-377 B). 고객 철회 반품은 정상·불량 ≥ 0이고 하나 이상 > 0, 검수 대기·보류 = 0 (IC-544 A)',
        '증감 4개가 모두 0인 행은 막는다',
        '상태 이동 사유(입고 검수, 반품 검수, 반송 검수, 보류 설정, 보류 해제, 불량 전환, 불량 해제, 수선 복귀)는 `PHYSICAL_TOTAL_DELTA_QTY` = 0. 정정 행도 합이 0이라 같은 식으로 통과한다 (IC-87 A, IC-94 A, IC-98 A)',
        '사유가 생산 입고, 입고 검수, 창고 이동 입고이면 `INBOUND_PLAN_ID` NOT NULL, 아니면 NULL (T-5 A, IC-6 A, IC-358 C. 창고 이동 출고는 NULL, IC-365 B)',
        '사유가 창고 이동 출고이면 `TRANSFER_INBOUND_PLAN_ID` NOT NULL, 아니면 NULL (IC-365 B)',
        '보류 설정·보류 해제·불량 전환·불량 해제이거나 정정 행(`REVERSED_STOCK_LEDGER_ID` NOT NULL)이면 `REASON_NOTE_CN` NOT NULL (IC-5 A, IC-16 A, IC-55 A, IC-98 A)',
        '사유가 판매·재발송·비주문 출고이면 `SHIPMENT_REQUEST_ID` NOT NULL, 아니면 NULL (IC-106 A)',
        '`REVERSED_STOCK_LEDGER_ID IS NULL OR REPOSTED_FROM_STOCK_LEDGER_ID IS NULL` (한 행이 정정 행이면서 재기록 행일 수 없다. 둘 다 채우면 방향 CHECK가 재기록 값을 반대로 읽는다. 재기록 행이 다시 틀리면 그 재기록 행을 정정한다, IC-117 A)',
        '`ADJUSTMENT_DETAIL_REASON_CD`는 실사 조정일 때만 NOT NULL. `STOCKTAKE_ID`는 실사 조정이 아니면 NULL (IC-91 A)',
        '세부 사유가 피킹 결품 `PICK_SHORTAGE`이면 `LEDGER_KEY_VAL LIKE \'DLV_PICK:%\'`이고 `STOCK_EXCEPTION_ID` NOT NULL (IC-518 B, IC-520 A)',
        '사유가 실사 조정이면 `REQUESTED_BY_ADMIN_USER_ID`, `APPROVAL_THRESHOLD_QTY` NOT NULL. 실사 조정이 아니면 이 둘과 `APPROVED_BY_ADMIN_USER_ID`가 모두 NULL이다: 다른 사유 행에 승인자가 있으면 막는다 (IC-110 A, IC-111 A, IC-118 A)',
        '`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID` (자기 승인 금지, IC-110 A). 승인 관리자가 NULL(기준 이하)이면 통과한다',
        '실사 조정이고 `GREATEST(GREATEST(NORMAL_DELTA_QTY,0) + GREATEST(INSPECTION_PENDING_DELTA_QTY,0) + GREATEST(DEFECTIVE_DELTA_QTY,0) + GREATEST(HOLD_DELTA_QTY,0), -(LEAST(NORMAL_DELTA_QTY,0) + LEAST(INSPECTION_PENDING_DELTA_QTY,0) + LEAST(DEFECTIVE_DELTA_QTY,0) + LEAST(HOLD_DELTA_QTY,0))) > APPROVAL_THRESHOLD_QTY`이면 `APPROVED_BY_ADMIN_USER_ID` NOT NULL. 비교 수량은 늘어난 합과 줄어든 합(절대값) 중 큰 값이라 버킷 사이 이동을 한 번만 센다. 정정 행은 부호만 반대라 같은 값으로 통과한다 (IC-111 A). 세부 사유가 피킹 결품이면 이 검사를 하지 않는다(적용 기준 수량은 그대로 복사, 기준을 넘는 결품은 매일 검증이 재고 예외 목록에 올려 관리자가 사후 확인, IC-521 A)',
        '실사 조정 세부 사유가 분실·파손·이동 중 분실·피킹 결품이면 `PHYSICAL_TOTAL_DELTA_QTY` < 0 (이동 중 분실 IC-362 B, 피킹 결품 IC-520 A), 초과 발견이면 > 0. 입력 오류 정정·원인 불명은 제한 없음. 정정 행은 반대로 본다 (IC-113 A)',
        '사유가 불량 전환이면 `DEFECT_REASON_CD` NOT NULL, 아니면 NULL (IC-114 A)',
        '`BUSINESS_DT <= DATE(CREATED_AT)` (8-2 C)'])  # 창고 이동 자리만 CK 행은 IC-358 C로 지움

# =========================================================== 2-1. 보류 건
table(t='INV_STOCK_HOLD', ko='보류 건 (판매 상품을 잠시 팔지 않는 건)', en='Stock Hold Case',
 desc='판매 상품 현재고의 보류 1건마다 1행 (IC-52 C, 3-6 A 변경). 예: 12/1 니트 L 20개를 보풀 확인으로 보류. 현재고의 `HOLD_QTY`는 진행 중 보류 건의 남은 수량 합계다(내부 대사 ⑤). '
      '일부 해제와 불량 전환은 누계 컬럼으로 남기고, 해제 하나하나의 기록은 원장 행이 이 건을 가리켜 남긴다 (IC-54 A, IC-55 A). 보류 설정·해제·불량 전환 원장, 현재고 UPDATE와 같은 트랜잭션에서 고친다. '
      '보류 수량은 그때의 판매 가능 수량(정상 − 예약 − 할당)까지다. 넘으면 판매 가능 CHECK가 막고, 예약·할당을 풀지 않는다. 예: 정상 10, 예약 8이면 2개까지 (IC-72 A). '
      '보류를 시작한 경로와 보류 계기 문서, 담당·검토 일정을 함께 둔다 (2026-12-02 IC-294~IC-308). 매일 대사가 건별로 원장과 맞춰 본다: 보류 설정 원장 순합계 = 보류 수량, 보류 해제 합계 = 정상 해제 수량, 불량 전환 합계 = 불량 전환 수량 (IC-298 B).',
 basis='3-6 A, IC-5 A, IC-28 B, IC-52 C, IC-54 A, IC-55 A, IC-56 A, IC-57 A, IC-72 A, IC-294 A~IC-308 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='상태로 처리한다. 종결 + 5년이 지나고 가리키는 원장 행과 재고 예외가 없는 행을 매일 배치가 나눠서 DELETE한다 (IC-57 A, IC-349 A, 입고 예정 T-3 A와 같은 방식)',
 part='없음 (보류는 드물다)', keep='종결 + 5년, 가리키는 원장·재고 예외가 없을 때까지 (IC-57 A, IC-349 A)',
 cols=[
 ('식별', [
  ('STOCK_HOLD_ID','보류 건 고유 식별 번호','Stock Hold Case Unique Identifier',ID,'N','','PK, UK1','원장의 보류 설정·해제·불량 전환 행이 (`STOCK_HOLD_ID`, `STOCK_ID`) 복합 FK로 가리킨다 (IC-55 A, IC-297 A).'),
  fk('STOCK_ID','현재고 식별 번호','Stock on Hand Identifier','INV_STOCK','N','UK1','보류한 판매 상품 현재고 행. UK1은 원장 복합 FK의 대상이라 다른 현재고의 보류 건을 가리키는 원장 행을 막는다 (IC-297 A, IC-199 A와 같은 방식).'),
  cd('HOLD_REASON_CD','보류 사유 코드','Hold Reason Code',desc='품질 확인, 촬영 대기, 기타 (3-6 A). 원장에서 이 테이블로 옮겼다 (IC-55 A). 왜 막는지(해제 판단 기준)이고, 어디서 시작했는지는 발생 경로 코드다.'),
  cd('HOLD_ORIGIN_TYPE_CD','보류 발생 경로 코드','Hold Origin Type Code',desc='창고 현장 발견, 고객 불만, 입고 검수, 반품 검수, 촬영 요청, 로트 출고 중지(IC-534 A, 2차), 기타 (IC-299 A). 사유와 따로 둔다. 예: 고객 불만 + 품질 확인.'),
  cd('HOLD_STATUS_CD','보류 상태 코드','Hold Status Code',desc='진행 / 종결 (IC-54 A). 남은 수량이 0이 되는 UPDATE에서 종결로 바꾼다. 진행 ⇔ 남은 수량 > 0 (CK, IC-296 A).'),
 ]),
 ('수량', [
  ('REMAINING_HOLD_QTY','남은 보류 수량 (생성 컬럼)','Remaining Hold Quantity (Generated)',QTY,'N','','생성 컬럼 (VIRTUAL), CK (>= 0)',
   '`GENERATED ALWAYS AS (HOLD_QTY - RELEASED_NORMAL_QTY - DEFECT_TRANSFERRED_QTY) VIRTUAL` (IC-54 A). 진행 중 건의 합이 현재고 `HOLD_QTY`와 같다(내부 대사 ⑤). 예: 20 − 18 − 2 = 0이면 종결.'),
  qty('HOLD_QTY','보류 수량','Hold Quantity','보류를 설정한 수량. 보류 설정 원장을 정정·재기록할 때만 같은 트랜잭션에서 재기록 수량으로 고친다(처음 값은 원장의 원래 행과 정정 행에 남는다). '
      '정정 뒤 남은 수량이 음수면 거절한다 (IC-294 A). 예: 20개 등록, 정상 해제 10·불량 전환 2 뒤 18개로 바로잡으면 보류 수량 18, 남은 수량 6. 더 보류할 물건은 새 건으로 만든다 (IC-295 A).', d='', ck='CK (> 0)'),
  qty('RELEASED_NORMAL_QTY','정상 해제 수량','Released to Normal Quantity','보류 해제(보류 −, 정상 +) 원장의 누계 (IC-54 A).'),
  qty('DEFECT_TRANSFERRED_QTY','불량 전환 수량','Transferred to Defective Quantity','보류에서의 불량 전환(보류 −, 불량 +) 원장의 누계 (IC-54 A).'),
 ]),
 ('보류 계기 문서', [  # IC-321 A
  fk('CS_INQUIRY_ID','보류 계기가 된 고객 문의 식별 번호','Hold-Triggering Customer Inquiry Identifier','CLM_INQUIRY','Y','IX',
     desc='1:1 문의 `CLM_INQUIRY`를 가리키는 FK (고객센터 CL-53 A, IC-523 A). 발생 경로가 고객 불만이 아니면 NULL (CK). 고객 불만이면 보류 건을 만드는 트랜잭션이 필수로 확인하고(앱 검사, IC-300 A의 필수 CHECK를 IC-523 A로 바꿈. 문의가 3차라 2차에는 문의 ID 없이 만들고 접수 경로·내용을 보류 사유 상세에 적으며, 필수 검사는 3차부터 켠다, 차수-12 A), '
          '문의가 종료 + 3년에 파기되면 문의 파기 배치가 이 칸을 NULL로 바꾼다(보류 건은 종결 + 5년까지 남음). 예: 보풀 신고 문의 5521.'),
  ref('RECEIPT_INSPECTION_ID','보류 계기가 된 입고 검수 식별 번호','Hold-Triggering Receipt Inspection Identifier',
      desc='발생 경로가 입고 검수이면 필수, 그 밖에는 NULL (CK, IC-300 A). 검수에서 불량이 나와 같은 입고분 중 이미 정상에 들어간 실물을 막을 때. 원장과 같은 이름이고 대상은 창고 입고 검수 작업 `SCM_RECEIPT_INSPECTION`(값 참조, IC-533 A).'),
  ref('CLAIM_ITEM_ID','보류 계기가 된 반품 검수 클레임 상품 식별 번호','Hold-Triggering Return Inspection Claim Item Identifier',
      desc='발생 경로가 반품 검수이면 필수, 그 밖에는 NULL (CK, IC-300 A). 원장과 같은 이름이고 값은 검수한 클레임 상품 ID다 (클레임 CL-29 A, IC-507 A, 전 이름 `CLAIM_INSPECTION_ID`).'),
  ref('STOCK_LOT_ID','보류 계기가 된 로트 식별 번호','Hold-Triggering Stock Lot Identifier',
      desc='창고 로트 `SCM_STOCK_LOT`(4차)의 출고 중지를 켜는 트랜잭션이 보류 건을 만들 때 채운다 (창고 WC-133 B, IC-534 A). 발생 경로가 로트 출고 중지이면 필수, 그 밖에는 NULL (CK). 값 참조, FK 없음(로트 보관 기간이 다름). '
           '보류 수량은 그 로트의 그 창고 선반 수량 중 할당되지 않은 수량이고, 할당분은 피킹에서만 빠진다. 출고 중지를 끄는 트랜잭션이 이 보류 건을 정상 해제로, 불량 판정이면 불량 전환으로 닫는다. 예: 코트 블랙 M 로트 LT261220-0003 이천 40장.'),
 ]),
 ('기간', [
  ('HOLD_STARTED_AT','보류 시작 일시','Hold Started At',TS,'N','','',
   '보류 설정 원장과 같은 트랜잭션에서 채운다. 현재고의 근사값 `HOLD_SINCE_AT`(IC-2 B)을 대신한다 (IC-56 A).'),
  ('EXPECTED_RELEASE_DT','해제 예정일','Expected Release Date','DATE','Y','','',
   '지나면 오래된 보류(신호 6)로 본다. NULL이면 시작 일시 + 기준 일수(정책값 `STOCK_POLICY.STALE_HOLD_DAYS`)로 본다 (IC-56 A). 예: 촬영 대기 12/20. 바꿀 때마다 변경 횟수를 1 올린다 (IC-303 A).'),
  ('INITIAL_EXPECTED_RELEASE_DT','최초 해제 예정일','Initial Expected Release Date','DATE','Y','','',
   '등록 때 해제 예정일을 복사하고 바꾸지 않는다. 등록 때 미정이었으면 NULL이고 나중에 일정을 잡아도 NULL이다 (IC-303 A). 예: 처음 12/4, 지금 12/20.'),
  qty('EXPECTED_RELEASE_CHANGE_CNT','해제 예정일 변경 횟수','Expected Release Date Change Count','등록 뒤 해제 예정일을 바꾼 횟수. 미정에서 일정을 잡은 것도 센다 (IC-303 A). 예: 12/4 → 12/10 → 12/20이면 2.', t='INT'),
  ('CLOSED_AT','종결 일시','Closed At',TS,'Y','','','상태가 종결이면 NOT NULL (CK). 시작 일시보다 이를 수 없다 (CK, IC-296 A). 보존 기간의 기준이다 (IC-57 A).'),
 ]),
 ('담당·검토', [
  adm('OWNER_ADMIN_USER_ID','담당 관리자 식별 번호','Owner Administrator Identifier',desc='보류를 확인하고 풀 담당자 (3-6 B 안의 담당). 배정 일시와 짝 (CK, IC-304 A). ' + ADM),
  ('OWNER_ASSIGNED_AT','현재 담당 배정 일시','Current Owner Assigned At',TS,'Y','','',
   '지금 담당이 배정된 시각. 담당을 바꿀 때마다 갱신한다. 담당 관리자와 함께 NULL이거나 함께 NOT NULL (CK, IC-304 A). 예: 12/1 시작 건을 12/5 10:00에 넘겨받음.'),
  ('NEXT_REVIEW_AT','다음 검토 예정 일시','Next Review Due At',TS,'Y','','IX',
   '담당자가 다시 볼 시각. 등록·검토 때 잡는다. 해제 예정일이 미정이어도 검토 대기열에 올린다 (IC-305 A). 예: 세탁 시험 결과 확인 12/6 10:00.'),
  ('HOLD_PRIORITY_CD','보류 처리 우선순위 코드','Hold Priority Code','VARCHAR(20)','N',"'NORMAL'",'CK (값 목록)','일반 / 긴급 (IC-305 A). 예: 여러 주문에서 같은 이염 신고가 들어온 건은 긴급.'),
  ('LAST_REVIEWED_AT','마지막 검토 일시','Last Reviewed At',TS,'Y','','',
   '담당자가 검토 결과를 저장한 시각. 수량이 바뀌지 않는 "계속 보류" 판단을 남긴다(원장에는 남지 않음). 마지막 검토 관리자와 함께 NULL이거나 함께 NOT NULL (CK, IC-306 B).'),
  adm('LAST_REVIEWED_ADMIN_USER_ID','마지막 검토 관리자 식별 번호','Last Reviewed Administrator Identifier',desc='마지막으로 검토한 관리자. 지금 담당과 다를 수 있다 (IC-306 B). ' + ADM),
  ('LAST_REVIEW_NOTE_CN','마지막 검토 메모','Last Review Note','VARCHAR(167)','Y','','',
   '마지막 검토에서 보류를 이어간 이유 (IC-306 B). 예: "세탁 후 이염 재확인 필요".'),
  ('RELEASE_CRITERIA_CN','해제 판단 기준','Release Criteria','VARCHAR(167)','Y','','',
   '무엇을 확인하면 해제하는지. 담당이 바뀌어도 인수인계된다 (IC-306 B). 예: "샘플 3개 세탁 후 이염 없음 확인".'),
  ('HOLD_NOTE_CN','보류 메모','Hold Note','VARCHAR(167)','N','','',
   '모든 보류 건에 적는다(목록에서 건을 구분하는 제목 역할, IC-302 A, IC-5 A의 "기타이면 필수"를 넓힘). 해제 때의 설명은 원장의 사유 설명에 적는다. 예: "고객 불만 3건으로 보풀 확인".'),
 ]),
 ('동시 수정 감지', [
  ('ROW_VER','행 버전','Row Version','BIGINT','N','0','',
   '관리자 화면 수정(담당, 해제 예정일, 다음 검토, 우선순위, 검토 기록)은 `WHERE ROW_VER = 읽은 값`으로 저장하고 1 올린다. 수량 갱신도 1 올린다 (IC-308 A).'),
 ]),
 ],
 idx=['IX `STOCK_ID` (FK, 현재고의 진행 중 보류 건 조회와 내부 대사 ⑤)',
      'UK1 (`STOCK_HOLD_ID`, `STOCK_ID`) (원장 복합 FK의 대상, IC-297 A)',
      'IX (`HOLD_STATUS_CD`, `EXPECTED_RELEASE_DT`) (오래된 보류 감시, IC-56 A)',
      'IX (`HOLD_STATUS_CD`, `NEXT_REVIEW_AT`) (검토 대기열, IC-305 A)',
      'IX `CS_INQUIRY_ID` (FK, 문의 파기 배치가 비울 행 찾기, IC-523 A), `RECEIPT_INSPECTION_ID`, `CLAIM_ITEM_ID`, `STOCK_LOT_ID` (보류 계기 문서로 묶어 보기, FK 없음, IC-300 A, IC-301 A, 이름은 IC-507 A, 로트는 IC-534 A)'],
 check=['`REMAINING_HOLD_QTY >= 0`. 수량 3개는 각각 >= 0이고 `HOLD_QTY > 0`',
        '진행 ⇔ `REMAINING_HOLD_QTY > 0` AND `CLOSED_AT` IS NULL, 종결 ⇔ `REMAINING_HOLD_QTY = 0` AND `CLOSED_AT` IS NOT NULL (IC-296 A)',
        '`CLOSED_AT >= HOLD_STARTED_AT` (종결 일시가 NULL이면 통과, IC-296 A)',
        '`EXPECTED_RELEASE_DT >= DATE(HOLD_STARTED_AT)`, `INITIAL_EXPECTED_RELEASE_DT >= DATE(HOLD_STARTED_AT)` (각각 NULL이면 통과)',
        '`EXPECTED_RELEASE_CHANGE_CNT >= 0`',
        '발생 경로와 보류 계기 문서 (IC-300 A, IC-523 A, IC-534 A): 고객 불만이 아니면 `CS_INQUIRY_ID` NULL, 입고 검수면 `RECEIPT_INSPECTION_ID`만, 반품 검수면 `CLAIM_ITEM_ID`만, 로트 출고 중지면 `STOCK_LOT_ID`만 NOT NULL(이름은 IC-507 A), 창고 현장 발견·촬영 요청·기타면 넷 다 NULL. 고객 불만일 때 `CS_INQUIRY_ID` 필수는 앱 검사(문의 파기 뒤 NULL이 되므로 CHECK에 두지 않음)',
        '`OWNER_ADMIN_USER_ID`와 `OWNER_ASSIGNED_AT`은 함께 NULL이거나 함께 NOT NULL (IC-304 A)',
        '`LAST_REVIEWED_AT`과 `LAST_REVIEWED_ADMIN_USER_ID`는 함께 NULL이거나 함께 NOT NULL (IC-306 B)'])

# =========================================================== 2-2. 안전 재고 변경 이력
table(t='INV_SAFETY_STOCK_HIST', ko='안전 재고 변경 이력', en='Safety Stock Change History',
 desc='판매 상품 현재고의 안전 재고, 수동 지정 여부, 수동 지정 종료일 중 하나라도 바뀔 때마다 1행 (IC-53 C, IC-58 A, IC-130 A). "왜 8이 됐나"를 사유, 적용 등급, 수동 지정 여부의 변화로 답한다 (IC-59 A). "이 변경 때문에 품절이 됐나"는 변경 시점 판매 가능 수량으로(IC-123 A), "한 번의 작업으로 바뀐 행"은 변경 작업 키로(IC-124 A) 답한다. 값·수동 지정 여부·종료일이 모두 그대로인 행은 남기지 않는다 (IC-125 A, IC-130 A). '
      '현재고 UPDATE와 같은 트랜잭션에서 넣고 고치지 않는다. 변경자는 시스템 컬럼(`CREATED_BY_TYPE_CD`: 관리자 `ADMIN`, 등급 배치 `BATCH`)이 남긴다. 리오더 기준은 남기지 않는다 (IC-58 A).',
 basis='5-1 B, IC-4 A, IC-19 A, IC-53 C, IC-58 A, IC-59 A, IC-60 A, IC-77 B, IC-123 A~IC-125 A, IC-126 C, IC-127 B, IC-128 A, IC-129 B, IC-130 A~IC-132 A, IC-133 A~IC-135 A, IC-136 B, IC-137 A, IC-138 B, IC-140 B~IC-141 B, IC-142 A~IC-146 A, IC-147 B, IC-148 A, IC-149 A, IC-410 A, IC-411 B, IC-412 A~IC-415 A, IC-416 B(IC-512 A로 변경), IC-417 A~IC-421 A, IC-512 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (이력). 생성 + 5년이 지난 행을 매일 배치가 나눠서 DELETE한다 (IC-60 A, IC-402 A로 파티션 제거에서 바뀜)',
 part='없음 (IC-402 A, IC-60 A 변경). 1년에 약 2만 4천 행이라 행 단위 삭제로 충분하고, 현재고 FK와 작업 키 UK (`STOCK_ID`, `CHANGE_OPERATION_KEY_VAL`)를 생성 일시와 상관없이 지키려고 파티션을 두지 않는다 (MY-7 A, 회원 C-235 B와 같음)', keep='생성 + 5년 (IC-60 A, 일 스냅샷과 같은 기간)',
 cols=[
 ('식별', [
  ('SAFETY_STOCK_HIST_ID','안전 재고 변경 이력 고유 식별 번호','Safety Stock Change History Unique Identifier',ID,'N','','PK',''),
  fk('STOCK_ID','현재고 식별 번호','Stock on Hand Identifier','INV_STOCK'),
  cd('SAFETY_STOCK_CHANGE_REASON_CD','안전 재고 변경 사유 코드','Safety Stock Change Reason Code',
     desc='신규 행 기본값, 등급 기본값 적용, 등급 없음 기본값, 기본값 변경 적용, 관리자 수정, 기본값 복귀, 수동 지정 만료 복귀, 작업 원복 8개 (IC-59 A, IC-77 B, IC-128 A, IC-133 A, IC-134 A).'),
  ('CHANGE_OPERATION_KEY_VAL','변경 작업 키','Change Operation Key','VARCHAR(50)','N','','',
   '한 번의 작업이 만든 행은 같은 값이다 (IC-124 A). 관리자 요청(단건, 일괄 수정, 기본값 복귀, 작업 원복)은 화면이 요청마다 발급하는 UUID(36자, 원장 요청 키와 같은 방식). 기본값 변경 적용은 적용 시작일이 오늘이든 미래든 `GRADE_STD:{기준 ID}:`이다(재고 등급 기준 행 등록 자체는 이 이력을 만들지 않는다, IC-315 A, IC-420 A). 등급 배치는 `GRADE_BATCH:{실행 연월}:{실행 순번}`, 수동 지정 종료 배치는 `MANUAL_END_BATCH:{실행 일자}:{실행 순번}`, 신규 행 기본값은 `NEW_ROW:{SKU ID}`. '
   '예: 12/1 겨울 행사 대비 300건 일괄 상향은 모두 같은 UUID라, 같은 시간대의 단건 수정과 갈리고 그 300건만 되돌릴 수 있다. 되돌릴 때는 그 작업 뒤(생성 일시) 다른 변경 이력이 없는 현재고만 되돌린다(예: 12/5 따로 25로 고친 패딩 L은 건너뜀, IC-132 A). 원복 작업도 요청 하나가 UUID 하나이고, 되돌린 작업의 키는 원복 대상 작업 키에 남는다 (IC-133 A). 이관할 수동 값이 있으면 신규 행 기본값 + 관리자 수정 두 행으로 넣고, 관리자 수정 행의 키는 `MIGRATION:{실행 일자}`로 한다 (IC-137 A).'
   ' 같은 현재고에 같은 작업 키는 한 번만이다(UK (`STOCK_ID`, 이 값), IC-288 B, IC-402 A). 늦게 다시 온 같은 요청은 UK 위반을 받아 기존 처리로 응답하므로, 그사이 다른 관리자가 고친 값을 덮어쓰지 않는다. 작업 단위 조회도 이 UK를 쓴다. 배치 키 형식은 위 형식 그대로 쓴다 (IC-514 A).'),
  cd('SAFETY_STOCK_CHANGE_CHANNEL_CD','안전 재고 변경 경로 코드','Safety Stock Change Channel Code','Y',
     desc='관리자 작업이 들어온 경로: 단건 화면, 조건 선택 일괄, 파일 업로드 일괄, 이관 (IC-419 A). 사유가 관리자 수정·기본값 복귀·작업 원복이면 NOT NULL, 자동 사유(신규 행, 등급 배치, 기본값 변경 적용, 만료 복귀)는 NULL (CK). 이관 행(관리자 수정, 행위자 `BATCH`, IC-137 A)은 이관. '
          '예: 아우터 조건으로 고른 일괄 수정에 셔츠가 섞인 것(관리자 변경 사유 적용 대상 선택 오류)은 조건 선택 일괄 행만 모아 본다.'),
  ('BULK_SOURCE_ROW_NO','일괄 업로드 원본 행 번호','Bulk Upload Source Row Number','INT','Y','','CK (>= 1)',
   '파일 업로드 일괄이면 업로드 파일의 줄 번호(머리글 다음 줄이 1), 그 밖에는 NULL (CK, IC-419 A). 예: 12/1 엑셀 300줄 일괄 상향 중 147번째 줄의 패딩 L이 5가 아니라 50으로 들어간 것을 원본 파일과 대조한다.'),
 ]),
 ('안전 재고 값', [
  qty('BEFORE_SAFETY_STOCK_QTY','이전 안전 재고 수량','Before Safety Stock Quantity','신규 행 기본값이면 NULL, 아니면 NOT NULL (CK).', d='', null='Y'),
  qty('AFTER_SAFETY_STOCK_QTY','새 안전 재고 수량','After Safety Stock Quantity','바뀐 뒤의 값. 예: 5 → 8의 8.', d=''),
  qty('AVAILABLE_QTY_AT_CHANGE','변경 시점 판매 가능 수량','Available Quantity at Change',
      '현재고 UPDATE 직후 같은 트랜잭션에서 그 행을 다시 읽어(`AVAILABLE_QTY`) 넣는다 (IC-123 A, IC-406 A). 신규 행 기본값이면 0 (CK, IC-131 A: 현재고 행은 수량 0으로 만들어지므로, 기초 재고를 먼저 넣는 순서 실수를 잡는다). 변경 전후 일반 주문 가능 수량은 GREATEST(이 값 − 이전·새 안전 재고, 0)이다. '
      '예: 판매 가능 8에서 안전 재고 2 → 10이면 일반 주문 가능 6 → 0이라, 이 변경이 품절을 만들었다고 행 하나로 안다. 품절 시작 일시는 다시 입고되면 지워지므로 여기 남긴다.', d=''),
 ]),
 ('변경 당시 재고 구성', [  # IC-410 A, IC-411 B, IC-412 A (2026-12-05)
  qty('NORMAL_QTY_AT_CHANGE','변경 시점 정상 수량','Normal Quantity at Change',
      '변경 시점 판매 가능 수량과 같은 시점(현재고 UPDATE 직후 같은 트랜잭션에서 다시 읽기, IC-406 A)의 `NORMAL_QTY` (IC-410 A). 정상 − 예약 − 할당 = 변경 시점 판매 가능 수량 (CK). 신규 행 기본값이면 0 (CK). '
      '예: 판매 가능이 똑같이 8이어도 (가) 정상 12, 예약 0, 할당 4와 (나) 정상 30, 예약 10, 할당 12를 가린다. (나)는 결제 대기 10장이 만료되면 다시 팔 수 있다.', d=''),
  qty('RESERVED_QTY_AT_CHANGE','변경 시점 예약 수량','Reserved Quantity at Change','같은 시점의 `RESERVED_QTY`(결제 대기 주문이 잡은 수량, 풀리면 돌아온다) (IC-410 A). 신규 행 기본값이면 0 (CK).', d=''),
  qty('ALLOCATED_QTY_AT_CHANGE','변경 시점 할당 수량','Allocated Quantity at Change','같은 시점의 `ALLOCATED_QTY`(결제 완료·출고 요청에 배정된 수량, 나갈 물량) (IC-410 A). 신규 행 기본값이면 0 (CK).', d=''),
  qty('OTHER_WAREHOUSE_ORDERABLE_QTY_AT_CHANGE','변경 시점 다른 창고 일반 주문 가능 수량 합계','Other Warehouse General Orderable Quantity at Change',
      '같은 SKU의 다른 창고 현재고 행 일반 주문 가능 수량 합계 (IC-412 A). 고객 화면의 남은 수량·품절은 모든 창고 합계로 보므로(IC-355 B) 이 변경이 고객 품절을 만들었는지 답한다. 같은 트랜잭션에서 다른 창고 행을 `FOR SHARE`로 읽어 합산하고, 다른 창고 행이 없으면 0. '
      '여러 창고를 한 작업으로 함께 바꾸면 NULL이고 같은 작업 키 행을 모아 본다. 예: 패딩 L 이천 6 → 0이어도 부산이 4면 고객 화면은 10 → 4라 품절이 아니다. 부산이 0이었으면 이 변경이 고객 품절을 만들었다.', d='', null='Y'),
  ('BEFORE_SOLD_OUT_AT','변경 전 품절 시작 일시','Before Sold Out Since',TS,'Y','','',
   '변경 직전 이 현재고 행의 `SOLD_OUT_AT`. 품절이 아니었거나 신규 행이면 NULL (IC-411 B). 현재고 값은 다시 판매 가능해지면 지워지므로 여기 남긴다. '
   '변경 후 품절 시작 일시는 저장하지 않고 계산한다: 최초 판매 가능 일시가 있고 변경 후 일반 주문 가능(GREATEST(변경 시점 판매 가능 − 새 안전 재고, 0))이 0이면 이 값, 이 값이 NULL이면 이 행의 `CREATED_AT`, 0보다 크면 NULL(현재고 품절 시작 일시 CK와 같은 규칙). '
   '예: 09:10부터 품절이던 니트 M 이천을 14:00에 8 → 2로 내려 판매를 재개하면 이 값은 09:10이라 4시간 50분 품절이 남는다.'),
 ]),
 ('수동 지정 여부·종료일', [
  ('BEFORE_MANUAL_YN','이전 수동 지정 여부','Before Manually Set Flag',YN,'Y','','CK (Y/N)','신규 행 기본값이면 NULL. 기본값 복귀와 수동 지정 만료 복귀는 Y (IC-19 A, IC-134 A).'),
  ('AFTER_MANUAL_YN','새 수동 지정 여부','After Manually Set Flag',YN,'N','','CK (Y/N)','관리자 수정이면 Y, 등급 기본값 적용·등급 없음 기본값·기본값 변경 적용·기본값 복귀·수동 지정 만료 복귀·신규 행 기본값이면 N (IC-128 A, IC-134 A). 작업 원복은 대상 작업 행의 이전 수동 지정 여부와 같다 (IC-133 A).'),
  ('BEFORE_MANUAL_END_DT','이전 수동 지정 종료일','Before Manual Setting End Date','DATE','Y','','',
   '바뀌기 전 현재고의 안전 재고 수동 지정 종료일 (IC-130 A). 종료일이 없었거나 신규 행이면 NULL. 이전 수동 지정 여부가 N이면 NULL (CK, 현재고 CK와 같은 규칙).'),
  ('AFTER_MANUAL_END_DT','새 수동 지정 종료일','After Manual Setting End Date','DATE','Y','','',
   '바뀐 뒤의 종료일 (IC-130 A). 새 수동 지정 여부가 N이면 NULL (CK). 지난 날짜는 넣을 수 없다(`>= DATE(CREATED_AT)`, 오늘은 허용, CK, IC-135 A). 현재고는 오늘 날짜를 CHECK에 쓸 수 없어 같은 트랜잭션의 이 행이 대신 막는다. 관리자가 종료일만 직접 고쳐도 1행이고 사유는 관리자 수정(메모 필수)이다. 그 작업을 원복하면 작업 원복이다(예: 12/22 "12/20 연장 원복"은 1/15 → 12/31, 값 그대로, IC-133 A). '
   '예: 12/1 패딩 L 5 → 20, 종료일 12/31(이전 NULL, 새 12/31) → 12/20 종료일만 1/15로 연장(값 20 → 20, Y → Y, 12/31 → 1/15, 메모 "행사 연장") → 1/16 배치 수동 지정 만료 복귀(20 → 5, Y → N, 1/15 → NULL, IC-134 A).'),
 ]),
 ('변경 이유·당시 기준', [  # IC-321 A
  cd('APPLIED_STOCK_GRADE_CD','적용 재고 등급 코드','Applied Stock Grade Code','Y',n=10,
     desc='등급 기본값 적용이면 NOT NULL (CK). 기본값 복귀, 수동 지정 만료 복귀, 수동 지정 N으로 되돌린 작업 원복, 신규 행 기본값, 기본값 변경 적용은 그때 등급이 있으면 채운다(등급 없음이면 NULL). 예: B → A로 올라 A 기본값 8을 적용.'),
  cd('BEFORE_STOCK_GRADE_CD','이전 재고 등급 코드','Before Stock Grade Code','Y',n=10,
     desc='등급 기본값 적용·등급 없음 기본값이면 현재고를 고치기 전 등급(판매 이력 없음이었으면 NULL). 다른 사유이면 NULL (CK, IC-126 C). 예: B → A면 B, C → 판매 이력 없음이면 C. '
          '안전 재고가 바뀐 행에만 남아 등급 이력으로는 불완전하다. 등급 추세는 2차 재고 스냅샷에 등급을 넣을지 그 테이블 검토 때 본다(진행메모).'),
  ('STOCK_GRADE_EVAL_YM_AT_CHANGE','변경 시점 재고 등급 산정 연월','Stock Grade Evaluation Year-Month at Change','VARCHAR(6)','Y','','CK (YYYYMM)',
   '변경 시점 현재고의 `STOCK_GRADE_EVALUATION_YM`을 복사한다. 아직 산정하지 않았으면 NULL (IC-413 A). 적용 등급이 NULL인 행이 "산정했는데 판매 이력 없음"인지 "아직 산정 전"인지 가린다. '
   '예: 12/3 관리자 수정 두 행이 모두 적용 등급 NULL이어도 니트 M은 202611(판매 이력 없음), 11/20 등록한 신상 코트는 NULL(산정 전).'),
  qty('POLICY_DEFAULT_SAFETY_STOCK_QTY','변경 당시 정책 기본 안전 재고 수량','Policy Default Safety Stock Quantity at Change',
      '넣는 순간 그 행에 적용되는 정책 기본값(재고 등급 기준의 등급 기본값, 등급 없으면 등급 없음 행)을 복사한다 (IC-127 B, IC-309 A). 어느 버전 행에서 왔는지는 적용 등급과 변경 일시로 찾는다 (IC-314 B). 관리자 수정과 수동 지정 Y로 되돌린 작업 원복이 아닌 사유는 새 안전 재고 수량과 같다 (CK, IC-133 A). '
      '예: A등급 기본값 8일 때 관리자가 7 → 10으로 올리면 8이 남아 정책보다 2개 더 잡았음을 안다. 나중에 기본값을 12로 바꿔도 당시 판단이 남는다.', d=''),
  cd('ADMIN_CHANGE_REASON_CD','관리자 변경 사유 코드','Administrator Change Reason Code','Y',
     desc='관리자가 왜 바꿨나를 고르는 업무 사유 (IC-136 B). 관리자 수정·작업 원복·기본값 복귀이면 NOT NULL, 다른 사유이면 NULL (CK, IC-146 A). 메모는 관리자 수정·작업 원복에서 필수이고, 기본값 복귀는 기타를 골랐을 때만 필수다 (CK, IC-149 A). 작업 원복 행은 원래 작업의 이유가 아니라 되돌리는 이유를 고른다 (IC-145 A). '
          '예: 12/1 기획전 대비 상향 → 기획전 대비, 12/5 기획전 취소로 원복 → 운영 계획 철회, 12/3 생산 지연으로 상향 → 입고 차질 대비, 5를 50으로 잘못 넣은 것을 고침 → 입력 오류 정정, 이관 → 기타(집계 때 작업 키 `MIGRATION:`으로 뺀다, IC-147 B). 분기 말 "기획전 때문에 올린 건"을 바로 센다. '
          '특정 실물을 빼 두는 품질 확인·촬영 대기는 안전 재고가 아니라 보류(보류 사유 품질 확인, 촬영 대기)로 처리한다 (IC-148 A).'),
  ('REVERTED_OPERATION_KEY_VAL','원복 대상 작업 키','Reverted Operation Key','VARCHAR(50)','Y','','',
   '작업 원복이 되돌린 작업의 변경 작업 키 (IC-133 A). 작업 원복이면 NOT NULL, 아니면 NULL (CK). 인덱스는 두지 않는다. 대상은 관리자 작업(관리자 수정, 기본값 복귀)만이고 자동 작업은 되돌리지 않는다(애플리케이션 검사). '
   '되돌리는 값은 대상 행의 이전 수동 지정 여부로 정한다: Y였으면 이전 값과 이전 종료일, N이었으면 지금 기본값·N·종료일 NULL. 그 작업 뒤 다른 변경이 있거나 옛 종료일이 이미 지난 현재고는 건너뛴다. '
   '예: 12/1 일괄 상향(UUID a1…)을 12/10 원복하면 패딩 L(5 → 20, N → Y)은 20 → 8(그사이 바뀐 기본값), Y → N이고 이 컬럼은 a1…이다. 니트 M(7 → 15, Y → Y)은 15 → 7, Y 유지.'),
  ('CHANGE_NOTE_CN','변경 메모','Change Note','VARCHAR(167)','Y','','','관리자 수정·작업 원복이면 NOT NULL (CK, IC-59 A, IC-133 A). 예: "겨울 행사 대비 상향", 종료일만 바꾸면 "행사 연장, 1/15까지" (IC-130 A), 원복이면 "12/1 일괄 상향 취소".'),
 ]),
 ('조정 근거', [  # IC-414 A, IC-415 A, IC-417 A, IC-418 A (2026-12-05)
  ('SAFETY_USAGE_WINDOW_START_AT','안전 재고 사용량 집계 시작 일시','Safety Stock Usage Window Start At',TS,'Y','','',
   '관리자가 판단에 쓴 안전 재고 사용량 집계 기간의 시작 (IC-414 A). 집계 3개는 함께 NULL이거나 함께 값이고 시작 < 끝 (CK). 관리자 변경 사유가 고객 대응 확보분 조정이면 필수 (CK), 다른 사유는 선택. '
   '예: 12/5 10:00 니트 M 이천 5 → 12, 근거 "11/28 10:00 ~ 12/5 10:00 교환·재발송에 안전 재고 9장 사용".'),
  ('SAFETY_USAGE_WINDOW_END_AT','안전 재고 사용량 집계 종료 일시','Safety Stock Usage Window End At',TS,'Y','','',
   '집계 기간의 끝. 끝 시각은 기간에 넣지 않는다(시작 <= 확보 일시 < 끝) (IC-414 A).'),
  qty('SAFETY_STOCK_USED_QTY_IN_WINDOW','집계 기간 안전 재고 사용 수량','Safety Stock Used Quantity in Window',
      '같은 현재고의 출고용 재고 확보 행 중 확보 일시가 집계 기간 안인 행의 `SAFETY_STOCK_USED_QTY` 합계를 화면이 계산해 넣은 값 (IC-414 A). 확보 순간 값이라 그 뒤 해제된 확보도 들어간다. 0이면 0. 확보 행과 다시 맞는지는 매일 검증이 본다. '
      '예: 같은 7일 셔츠 S는 0장이라 5 → 3으로 내렸다.', d='', null='Y'),
  fk('RELATED_INBOUND_PLAN_ID','관련 입고 예정 식별 번호','Related Inbound Plan Identifier','INV_INBOUND_PLAN',null='Y',extra='IX',
     desc='입고 차질 대비 조정의 근거가 된 입고 예정 한 건 (IC-415 A). 관리자 변경 사유가 입고 차질 대비일 때만 값이 있고, 한 건으로 특정하지 못하면 NULL (CK). 같은 현재고의 입고 예정인지는 애플리케이션 검사 + 매일 검증. '
          '이 행이 가리키는 입고 예정은 삭제 배치가 지우지 않는다(입고 예정 삭제 조건). 예: 12/3 니트 M 2차 입고(ID 42) 지연 우려로 5 → 15.'),
  ('INBOUND_PLANNED_DT_AT_CHANGE','변경 시점 입고 예정일','Inbound Planned Date at Change','DATE','Y','','',
   '관련 입고 예정의 그때 `PLANNED_DT` 복사 (IC-415 A). 입고 예정일은 밀리면 덮어쓰므로 당시 판단을 여기 남긴다. 관련 입고 예정 ID와 함께 NULL이거나 함께 값 (CK). 예: 12/3에 12/28이었는데 1/2에 1/5로 바뀌어도 12/28이 남는다.'),
  qty('INBOUND_UNRECEIVED_QTY_AT_CHANGE','변경 시점 입고 미도착 수량','Inbound Unreceived Quantity at Change',
      '관련 입고 예정의 그때 예정 수량 − 입고 수량 (IC-415 A). 관련 입고 예정 ID와 함께 NULL이거나 함께 값 (CK). 예: 60장 중 0장 도착이면 60, 40장 도착 뒤라면 20.', d='', null='Y'),
  ('PLANNED_RELEASE_AT','단계 오픈 해제 예정 일시','Planned Release At',TS,'Y','','',
   '단계 오픈 물량(관리자 변경 사유 `STAGED_RELEASE`)으로 묶은 물량을 다음에 풀 예정 시각 (IC-417 A). 해제 예정 수량과 함께 NULL이거나 함께 값이고, 관리자 변경 사유가 단계 오픈 물량일 때만 값이 있다 (CK). '
   '예정만 바꿔도(값 그대로) 관리자 수정 1행을 넣을 수 있다(변경 없음 CK의 예외). 지금 유효한 예정은 그 현재고의 마지막 단계 오픈 행이고, 예정 시각이 지났는데 안전 재고가 그대로인 행을 매일 점검한다. 시각에 맞춰 내리는 것은 관리자다(IC-143 A). '
   '예: 12/1 패딩 M 2 → 302(12/10 20:00에 100장), 12/8 12/11 20:00으로 미룸(302 그대로), 12/11 20:00 302 → 202(다음 12/15 20:00에 200장).'),
  ('PLANNED_RELEASE_QTY','단계 오픈 해제 예정 수량','Planned Release Quantity','INT','Y','','CK (>= 1)',
   '해제 예정 일시에 풀 수량 (IC-417 A). 예: 안전 재고 302 중 20:00에 100장만 풀고 202는 다음 오픈과 고객 대응을 위해 둔다.'),
  ref('RELATED_STOCK_EXCEPTION_ID','관련 재고 예외 식별 번호','Related Stock Exception Identifier',
      desc='재고 불일치 대비 조정의 근거가 된 재고 예외 (IC-418 A, IC-144 A 변경). 관리자 변경 사유가 재고 불일치 대비이면 NOT NULL, 아니면 NULL (CK). FK 없이 값 참조: 조정으로 이어지지 않은 재고 예외는 처리 완료 + 1년 뒤 지워지지만 이 이력은 5년 남는다. '
           '같은 현재고의 예외인지는 저장 때 애플리케이션이 확인한다. 매일 점검이 "처리가 끝난 예외인데 안전 재고를 내리지 않은 행"을 찾는다. 예: 12/3 재고 예외 77번(장부 차이 5장)으로 3 → 8, 12/7 조정 완료인데 12/20에도 8.'),
  ref('RELATED_EXHIBITION_ID','관련 기획전 식별 번호','Related Exhibition Identifier',
      desc='기획전 대비 상향(관리자 변경 사유 `PROMOTION_PREP`)의 대상 기획전 (프로모션 PM-32 A, IC-512 A, IC-416 B 변경). 기획전 대비가 아니면 NULL(CK), 기획전 대비라도 기획전이 정해지기 전이면 NULL 허용. '
           'FK 없이 기획전 `PRM_EXHIBITION`의 값 참조(전시 PM-88 A, IC-524 A): 기획전은 종료 + 6개월 뒤 지울 수 있고 이력은 그 뒤에도 남으므로 FK를 걸지 않는다. 재고 매일 점검이 기획전 행이 남아 있는 동안 있는지 대조한다. 기획전별 상향 행 집계에 쓴다. 예: 12/1 겨울 아우터 기획전 7 대비 코트 BK-M 5 → 15.'),
 ]),
 ],
 idx=['UK `UK_INV_SAFETY_STOCK_HIST_STOCK_ID_CHANGE_OPERATION_KEY_VAL` (`STOCK_ID`, `CHANGE_OPERATION_KEY_VAL`) (같은 작업의 재요청 막기, 생성 일시와 상관없이 한 번만, IC-288 B, IC-402 A)', 'IX (`STOCK_ID`, `CREATED_AT`) (현재고별 변경 경위 조회)', 'IX `IX_INV_SAFETY_STOCK_HIST_RELATED_INBOUND_PLAN_ID` (`RELATED_INBOUND_PLAN_ID`) (FK, IC-415 A)'],
 check=['신규 행 기본값이면 이전 안전 재고·이전 수동 지정 여부·이전 종료일이 NULL. 아니면 이전 안전 재고·이전 수동 지정 여부 NOT NULL(이전 종료일은 종료일이 없었으면 NULL, IC-130 A)',
        '등급 기본값 적용이면 이전·새 수동 지정 여부가 모두 N이고 `APPLIED_STOCK_GRADE_CD` NOT NULL, `CREATED_BY_TYPE_CD = \'BATCH\'` (IC-138 B)',
        '등급 없음 기본값이면 이전·새 수동 지정 여부가 모두 N이고 `APPLIED_STOCK_GRADE_CD` NULL, `CREATED_BY_TYPE_CD = \'BATCH\'` (IC-77 B, IC-138 B)',
        '관리자 수정이면 새 수동 지정 여부 Y와 `CHANGE_NOTE_CN` NOT NULL. 기본값 복귀이면 이전 Y, 새 N이고 `CREATED_BY_TYPE_CD = \'ADMIN\'` (관리자만, IC-134 A)',
        '수동 지정 만료 복귀이면 `CREATED_BY_TYPE_CD = \'BATCH\'`, 이전 Y, 새 N, `BEFORE_MANUAL_END_DT IS NOT NULL AND BEFORE_MANUAL_END_DT < DATE(CREATED_AT)` (종료일 전 자동 복귀를 막는다, IC-134 A)',
        '작업 원복이면 `REVERTED_OPERATION_KEY_VAL`·`CHANGE_NOTE_CN` NOT NULL이고 `CREATED_BY_TYPE_CD = \'ADMIN\'` (관리자만, IC-138 B), 아니면 `REVERTED_OPERATION_KEY_VAL` NULL (IC-133 A). 관리자 수정에는 행위자 CK를 걸지 않는다(이관 행이 `BATCH`, IC-137 A)',
        '관리자 수정·작업 원복·기본값 복귀이면 `ADMIN_CHANGE_REASON_CD` NOT NULL, 아니면 NULL (IC-136 B, IC-146 A)',
        '`ADMIN_CHANGE_REASON_CD <> \'OTHER\' OR CHANGE_NOTE_CN IS NOT NULL` (기타면 메모 필수. 사유가 NULL인 자동 사유 행은 비교가 UNKNOWN이라 통과. 실제로 걸리는 것은 메모가 선택인 기본값 복귀 + 기타, IC-149 A)',
        '`AFTER_MANUAL_END_DT IS NULL OR AFTER_MANUAL_END_DT >= DATE(CREATED_AT)` (지난 날짜 종료일 금지, 오늘은 허용, IC-135 A)',
        '안전 재고 수량 2개는 각각 >= 0 (이전 값이 NULL이면 통과)',
        '`BEFORE_SAFETY_STOCK_QTY IS NULL OR BEFORE_SAFETY_STOCK_QTY <> AFTER_SAFETY_STOCK_QTY OR BEFORE_MANUAL_YN <> AFTER_MANUAL_YN OR NOT (BEFORE_MANUAL_END_DT <=> AFTER_MANUAL_END_DT)` (값·수동 지정 여부·종료일이 모두 그대로인 행을 막는다. 종료일은 NULL이 될 수 있어 `<>` 대신 NULL 안전 비교 `<=>`로 비교한다: NULL끼리는 같고 NULL과 날짜는 다르다. 신규 행은 이전 값이 NULL이라 통과, 기본값 복귀 5 → 5·Y → N, 값 고정 N → Y, 종료일만 연장은 통과, IC-125 A, IC-130 A). '
        '예외 하나를 더한다: `OR (SAFETY_STOCK_CHANGE_REASON_CD = \'ADMIN_EDIT\' AND ADMIN_CHANGE_REASON_CD = \'STAGED_RELEASE\' AND PLANNED_RELEASE_AT IS NOT NULL)` (단계 오픈 해제 예정만 바꾼 행, IC-417 A)',
        '`AFTER_MANUAL_YN = \'Y\' OR AFTER_MANUAL_END_DT IS NULL`, `BEFORE_MANUAL_YN = \'Y\' OR BEFORE_MANUAL_END_DT IS NULL` (수동 지정 N이면 종료일 NULL, 현재고 CK와 같은 규칙. 이전 수동 지정 여부가 NULL인 신규 행은 이전 종료일도 NULL이라 통과, IC-130 A)',
        '신규 행 기본값이면 `AVAILABLE_QTY_AT_CHANGE = 0` (IC-131 A)',
        '신규 행 기본값이면 `NORMAL_QTY_AT_CHANGE`·`RESERVED_QTY_AT_CHANGE`·`ALLOCATED_QTY_AT_CHANGE` = 0이고 `BEFORE_SOLD_OUT_AT` NULL (IC-410 A, IC-411 B)',
        '`NORMAL_QTY_AT_CHANGE - RESERVED_QTY_AT_CHANGE - ALLOCATED_QTY_AT_CHANGE = AVAILABLE_QTY_AT_CHANGE` (IC-410 A)',
        '안전 재고 사용량 집계 3개(`SAFETY_USAGE_WINDOW_START_AT`, `SAFETY_USAGE_WINDOW_END_AT`, `SAFETY_STOCK_USED_QTY_IN_WINDOW`)는 모두 NULL이거나 모두 NOT NULL이고 `SAFETY_USAGE_WINDOW_START_AT < SAFETY_USAGE_WINDOW_END_AT` (IC-414 A)',
        '`ADMIN_CHANGE_REASON_CD IS NULL OR ADMIN_CHANGE_REASON_CD <> \'CS_RESERVE_ADJUSTMENT\' OR SAFETY_USAGE_WINDOW_START_AT IS NOT NULL` (고객 대응 확보분 조정이면 집계 필수, 다른 사유는 선택, IC-414 A)',
        '`RELATED_INBOUND_PLAN_ID`·`INBOUND_PLANNED_DT_AT_CHANGE`·`INBOUND_UNRECEIVED_QTY_AT_CHANGE`는 모두 NULL이거나 모두 NOT NULL이고, 값이 있으면 `ADMIN_CHANGE_REASON_CD IS NOT NULL AND ADMIN_CHANGE_REASON_CD = \'REPLENISHMENT_DISRUPTION\'` (관리자 변경 사유가 NULL이면 막는다, IC-415 A)',
        '`PLANNED_RELEASE_AT`·`PLANNED_RELEASE_QTY`는 함께 NULL이거나 함께 NOT NULL이고, 값이 있으면 `ADMIN_CHANGE_REASON_CD IS NOT NULL AND ADMIN_CHANGE_REASON_CD = \'STAGED_RELEASE\'` (IC-417 A)',
        '`(ADMIN_CHANGE_REASON_CD <=> \'STOCK_DISCREPANCY_BUFFER\') = (RELATED_STOCK_EXCEPTION_ID IS NOT NULL)` (재고 불일치 대비이면 재고 예외 필수, 아니면 NULL. 관리자 변경 사유가 NULL인 자동 사유 행은 왼쪽이 거짓이라 예외 ID도 NULL이어야 한다, IC-418 A)',
        '`RELATED_EXHIBITION_ID IS NULL OR (ADMIN_CHANGE_REASON_CD IS NOT NULL AND ADMIN_CHANGE_REASON_CD = \'PROMOTION_PREP\')` (기획전 ID는 기획전 대비 행에만. 관리자 변경 사유가 NULL인 자동 사유 행은 기획전 ID NULL만 통과, IC-512 A)',
        '사유가 관리자 수정·기본값 복귀·작업 원복이면 `SAFETY_STOCK_CHANGE_CHANNEL_CD` NOT NULL, 아니면 NULL. `(SAFETY_STOCK_CHANGE_CHANNEL_CD <=> \'BULK_FILE\') = (BULK_SOURCE_ROW_NO IS NOT NULL)` (파일 업로드 일괄이면 줄 번호 필수, 아니면 NULL, IC-419 A)',
        '신규 행 기본값이면 `AFTER_MANUAL_YN = \'N\'` (IC-125 A)',
        '기본값 변경 적용이면 이전·새 수동 지정 여부가 모두 N (IC-128 A)',
        '관리자 수정이 아니고 새 수동 지정 여부가 Y인 작업 원복도 아니면 `POLICY_DEFAULT_SAFETY_STOCK_QTY = AFTER_SAFETY_STOCK_QTY` (IC-127 B, IC-133 A: 수동 지정 N으로 되돌린 원복은 지금 기본값이어야 한다)',
        '등급 기본값 적용·등급 없음 기본값·계산값 적용이 아니면 `BEFORE_STOCK_GRADE_CD` NULL (IC-126 C, 계산값 적용은 IC-460 A)',
        '계산값 적용이면 이전·새 수동 지정 여부가 모두 N이고 `APPLIED_STOCK_GRADE_CD` NOT NULL, `CREATED_BY_TYPE_CD = \'BATCH\'` (IC-460 A)'])

# =========================================================== 3. 출고용 재고 확보
table(t='INV_STOCK_COMMITMENT', ko='출고용 재고 확보 (주문 상품·출고 요청 상품별 판매 상품 확보 건과 상태)', en='Stock Commitment',
 desc='판매 상품의 주문 상품 1개, 주문 없는 출고 요청 상품 1개마다 1행 (4-2 A, 4-10 A). 사은품 확보는 사은품 현재고의 예약 수량과 주문 부가 정보의 사은품 컬럼으로 한다 (IC-45 C, 주문 OC-139 A, IC-395 A). 실물을 잡으면 예약 → 할당 → 종결, 예약 판매는 입고 예정 예약 → 입고 대기 → 할당 → 종결로 진행한다. 출고 때 실물이 모자라면 입고 대기나(고객 동의 시) 차수 배정 대기로 옮긴다. 주문 없는 출고 요청은 할당으로 시작한다 (6-2 A, 4-8 B, 4-10 A, IC-176 B, IC-177 B, IC-189 A). '
      '현재고의 예약·할당 수량의 근거다 (2-3 C). 이름은 결제 대기와 결제 완료의 확보를 모두 담아 COMMITMENT(약속한 재고)로 했다 (T-10 A, IC-189 A).',
 basis='1-2 A, 1-6 A, 2-3 C, 4-2 A, 4-3 A, 4-5 A, 4-7 A~4-10 A, 4-12 A, 5-9 A, 6-2 A, 6-4 B, 8-3 A, 8-9 B, 8-9 후속 A, T-1 A, T-10 A, IC-9 A, IC-10 B, IC-45 C, IC-150 A~IC-160 A, IC-164 A~IC-198 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (상태로 처리). 확보 일시 + 5년이 지나고 종결된 행을 매일 배치가 나눠서 DELETE한다. 같은 확보의 확보 해제·전환 이력을 먼저, 확보를 나중에 지운다. 진행 중(종결이 아닌) 행은 지우지 않는다 (8-9 후속 A, IC-403 A로 파티션 제거에서 바뀜). 주문 상품 ID·출고 요청 상품 ID는 FK 없는 값 참조라, 결제 만료 주문(만료 + 30일 삭제)이나 취소·비주문 출고 요청(5년 뒤 정리)이 먼저 지워지면 종결된 확보가 없는 행을 가리킬 수 있다. 이것은 의도된 설계다: 8-9 B가 결제 이탈 확보까지 5년 남기기로 했고, 확보는 회계 근거가 아니며 재고 대사는 진행 중 확보만 본다. 매일 검증이나 대조를 넣을 때는 대상이 남아 있을 때만 비교하고, 보존 기간 뒤 대상이 지워진 값 참조는 정상으로 본다 (구현 IM-967 A)',
 part='없음 (IC-403 A, 8-9 후속 A 변경). 확보 해제·전환 이력이 FK로 가리키고, 진행 중 확보 1행 UK 2개(주문 상품, 출고 요청 상품)를 확보 일시와 상관없이 지키려고 파티션을 두지 않는다 (MY-7 A, 주문 OC-254 A와 같음). 1년에 약 700만 행 [가정] (8-6 용량 추정)',
 keep='확보 일시 + 5년 (8-9 B, 8-9 후속 A)',
 cols=[
 ('식별', [
  ('STOCK_COMMITMENT_ID','재고 확보 ID','Stock Commitment Unique Identifier',ID,'N','','PK',''),
  fk('STOCK_ID','현재고 ID','Stock on Hand Identifier','INV_STOCK','N','','창고와 품목은 현재고 행에서 읽는다 (1-6 A).'),
  ref('ORDER_ITEM_ID','주문 상품 ID','Target Order Item Identifier',
      desc='판매 상품 주문. 대상 2개 중 정확히 하나 (CK, 4-2 A, IC-45 C로 사은품 제외). 주문 쪽 ID라 FK 없음 (주문 10-10 C). '
           '보존 기간이 지나 주문 상품이 먼저 지워지면 종결된 확보의 이 값은 없는 행을 가리킬 수 있고, 이것은 의도된 설계다. 대조는 대상이 남아 있을 때만 한다 (구현 IM-967 A).'),
  ref('SHIPMENT_REQUEST_ITEM_ID','출고 요청 상품 ID','Target Shipment Request Item Identifier',
      desc='주문 없는 확보: 교환·사고·반송·출고 누락 재발송, 비주문 출고 (4-10 A). 수선 재발송은 고객 물건이라 확보하지 않는다 (3-8 A, 4-10 A, IC-160 A). 출고 요청을 만들 때 바로 할당으로 잡는다. 원인은 출고 요청의 원인 코드가 갖는다. '
           '요청 상품마다 진행 중 확보는 1행이다(함수 UK, IC-152 A). 재시도로 할당이 두 번 잡히면 판매 가능 수량이 바로 잘못 줄어서다. '
           '보존 기간이 지나 출고 요청 상품이 먼저 지워지면 종결된 확보의 이 값은 없는 행을 가리킬 수 있고, 이것은 의도된 설계다. 대조는 대상이 남아 있을 때만 한다 (구현 IM-967 A).'),
 ]),
 ('상태·입고 예정', [
  cd('STOCK_COMMITMENT_STATUS_CD','재고 확보 상태 코드','Stock Commitment Status Code',
     desc='예약, 입고 예정 예약, 할당, 입고 대기, 차수 배정 대기, 종결 (4-3 A, 6-2 A, IC-176 B, IC-177 B). 상태는 수량이 묶인 곳을 나타낸다(현재고 예약, 입고 예정 확보, 현재고 할당, 입고 예정 확보, 묶이지 않음, 없음). 예약 → 할당은 결제 완료 트랜잭션에서 (4-5 A). '
          '허용 전이와 막을 전이는 정책명세 "상태 전이"와 코드 값 설명에 있고, 이전 상태는 갱신 경로가 WHERE에 걸어 지키고(IC-178 A), 지나온 흔적(벗어나도 남는 최초 할당 일시, 마지막 입고 대기·차수 배정 대기 일시, 확보를 만들 때 배정한 입고 예정)으로 막을 수 있는 전이는 CHECK가 막는다(IC-191 A~IC-193 A). 종결 → 다른 상태는 종결 ⇔ 남은 수량 0과 수량 상대값 증가로 이미 막힌다. 상태 이력 테이블은 두지 않는다. 일반 흐름은 일시 그룹의 시각들로(IC-165 B, IC-166 B), 해제·입고 대기 전환·차수 이동은 확보 해제·전환 이력으로 본다 (IC-10 B). '
          '행 버전 없이 상태 조건부 UPDATE(`WHERE 상태 = :읽은 상태`)로 고치고 0행이면 다시 읽는다. 수량은 `SHIPPED_QTY = SHIPPED_QTY + :n`처럼 상대값으로 고치고, 남은 확보 수량 CHECK와 요청 키 UK가 초과·중복을 막는다 (IC-158 A, 현재고 2-6 A와 같은 방식). '
          '입고 예정 ID를 읽고 판단하는 갱신(해제, 차수 이동, 예약·할당 전환)은 `AND INBOUND_PLAN_ID <=> :읽은 차수`도 조건에 넣는다. 차수 이동은 상태가 그대로라 상태만으로는 옛 차수를 읽은 처리를 막지 못해서다(IC-168 A). '
          '결제 대기 예약의 만료 시각은 복사하지 않고 주문의 결제 기한을 읽는다 (IC-159 A).'),
  fk('INBOUND_PLAN_ID','현재 배정 입고 예정 ID','Currently Assigned Inbound Plan Identifier','INV_INBOUND_PLAN','Y','',
     '**실물이 아직 창고에 없는 확보가 지금 기다리는 입고 예정 차수. 다른 차수로 옮기면(재배정) 이 값을 바꾸고, 실물로 옮기거나 종결하면 비운다. 예: 예약 판매 패딩 L을 101번 차수에 배정했다가 입고 지연으로 102번에 재배정하면 102.**\n실물이 아직 없어 입고 예정에 배정된 확보 (6-2 A). 예약 판매의 결제 대기(입고 예정 예약, IC-176 B)와 결제 완료(입고 대기), 출고 때 실물이 모자라 옮긴 확보(4-8 B). 차수 배정 대기는 배정할 차수가 없어 NULL이다 (IC-181 A). '
     'NOT NULL인 확보는 현재고의 예약·할당에 넣지 않는다. 일부 출고된 확보도 배정할 수 있고, 그때는 남은 수량 전부를 배정한다 (IC-9 A). 다음 차수로 옮기면 값을 바꾼다 (5-9 A). 실물로 옮기면(할당·예약) NULL로 비우고, 종결이면 NULL이다 (CK, IC-153 A). '
     '배정·재배정과 배정된 채 해제된 차수는 확보 해제·전환 이력에 남는다 (IC-10 B, IC-153 A). '
     'FK는 복합 (`INBOUND_PLAN_ID`, `STOCK_ID`) → 입고 예정 UK (`INBOUND_PLAN_ID`, `STOCK_ID`)로 걸어 다른 SKU의 입고 예정에 배정되지 않게 한다(처음 배정, 차수 이동 모두). 이 값이 NULL이면 복합 FK는 검사하지 않는다 (IC-199 A).'),
  fk('INITIAL_INBOUND_PLAN_ID','최초 배정 입고 예정 ID','Inbound Plan Identifier Assigned at Commitment Creation','INV_INBOUND_PLAN','Y','',
     '**처음부터 입고 예정으로 잡은 확보(예약 판매)만, 행을 만들 때 배정한 차수를 남기고 바꾸지 않는다. 비어 있으면 처음엔 실물로 잡았던 확보다. 예: 101번에서 102번으로 재배정돼도 101. 실물로 잡았다가 출고 때 모자라 105번에 배정한 확보는 비어 있다.**\n행을 만들 때 배정한 입고 예정 (예약 판매). 창고 이동 전환으로 만든 결제 전 대체 행(입고 예정 예약)은 이동 입고 예정이다 (IC-359 A). 행을 만들 때 `INBOUND_PLAN_ID`와 같은 값으로 채우고 바꾸지 않는다(다른 시점 값이라 CHECK가 아니라 애플리케이션이 지킴). '
     '실물로 옮기거나 종결해 `INBOUND_PLAN_ID`가 비어도, 처음부터 실물을 잡은 확보와 입고분을 잡았던 확보를 가를 수 있게 남긴다 (IC-167 B, IC-172 A). '
     'FK는 `INBOUND_PLAN_ID`와 같이 복합 (`INITIAL_INBOUND_PLAN_ID`, `STOCK_ID`) → 입고 예정 UK (IC-199 A).'),
 ]),
 ('수량·해제', [
  qty('COMMITTED_QTY','확보 수량','Committed Quantity','처음 잡은 수량. 늘어나는 경로는 종결 행 되돌림을 할당인 진행 중 확보에 담을 때 하나다(+n, 이력은 출고 되돌림, IC-244 A).',d='',ck='CK (>= 1)'),
  qty('SAFETY_STOCK_USED_QTY','안전 재고 사용 수량','Safety Stock Used Quantity',
      '확보 수량 중 안전 재고에서 나온 수량 (IC-164 A). 재발송·결품 대체는 안전 재고까지 쓴다 (5-1 B). 확보를 잡는 현재고 UPDATE 직후 같은 트랜잭션에서 그 행을 다시 읽어 갱신 후 값으로 `LEAST(:n, GREATEST(SAFETY_STOCK_QTY - (NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY), 0))`을 계산해 넣는다(IC-190 A, MySQL에 `RETURNING`이 없어 IC-406 A). '
      '일반 주문 가능 수량은 0 아래를 잘라내 갱신 후 값에 n을 더해도 확보 전 값이 되지 않으므로, 잘라내지 않는 판매 가능 수량을 원래 컬럼으로 쓴다. '
      '일반 주문은 조건상 늘 0이다. 확보 순간 값이라 해제해도 바꾸지 않는다. 예: 판매 가능 5, 안전 재고 3(일반 주문 가능 2)에 재발송 3장이면 갱신 후 판매 가능 2라 3 − 2 = 1. 행 합계가 안전 재고 조정(고객 대응 확보분 조정, IC-136 B)의 근거다.',
      ck='CK (>= 0, <= `COMMITTED_QTY`)'),
  qty('SHIPPED_QTY','출고 수량','Shipped Quantity','배송 출고 트랜잭션에서 늘린다 (1-5 A). 현재고의 정상·할당도 함께 줄어든다.'),
  qty('RELEASED_QTY','해제 수량','Released Quantity','결제 만료, 취소, 결품 등으로 푼 수량 (4-3 A).'),
  ('REMAINING_COMMITTED_QTY','남은 확보 수량','Remaining Committed Quantity (Generated)',QTY,'N','','생성 컬럼 (VIRTUAL), CK (>= 0)',
   '`GENERATED ALWAYS AS (COMMITTED_QTY - SHIPPED_QTY - RELEASED_QTY) VIRTUAL` (IC-150 A). 종결 ⇔ 0 (CK). 현재고 예약·할당과 입고 예정 확보 수량의 근거(내부 대사 ②③), 입고 대기 전환 수량(IC-9 A), 해제 가능 수량이 모두 이 값을 쓴다. '
   '예: 3개 확보 뒤 2개 출고, 1개 해제하면 0이고 같은 UPDATE에서 종결해야 한다(빠뜨리면 CK에 걸림).'),

  cd('RELEASE_REASON_CD','마지막 해제 사유 코드','Last Release Reason Code','Y',
     desc='해제 수량이 0보다 크면 NOT NULL (CK, 4-3 A, 5-9 A). 사유마다 쓸 수 있는 대상(주문 상품 / 출고 요청 상품)을 CK로 맞춘다 (IC-188 A). 해제가 여러 번이면 마지막 사유이고(이름은 IC-170 A), 건별 수량과 사유는 확보 해제·전환 이력에 있다 (IC-10 B).'),
 ]),
 ('일시', [
  ('COMMITTED_AT','확보 일시','Committed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '행을 만든 시각 (8-9 후속 A). 입고 대기 확보를 할당할 때 출고 기한이 같으면 이 순서로 고른다 (6-4 B). 옵션 변경(선물 옵션 변경, 출고 전 옵션 변경)으로 만든 새 행은 순서가 새로 매겨진다 (IC-197 A).'),
  ('FIRST_ALLOCATED_AT','최초 할당 일시','First Allocated At',TS,'Y','','',
   '처음 할당 상태가 된 시각 (IC-166 B). `COALESCE(FIRST_ALLOCATED_AT, CURRENT_TIMESTAMP(6))`로 한 번만 채운다. 마지막 할당 일시가 있으면 NOT NULL이고 그보다 늦지 않다 (CK, IC-172 A). 예: 12/1 할당, 12/3 입고 대기, 12/8 재할당이면 12/1.'),
  ('LAST_ALLOCATED_AT','마지막 할당 일시','Last Allocated At',TS,'Y','','',
   '마지막으로 할당 상태가 된 시각(이름은 IC-170 A). 실물이 모자랄 때 가장 늦게 할당된 확보부터 입고 대기로 옮긴다 (4-8 B). 옵션 변경으로 만든 새 행은 이 시각도 새로 매겨진다 (IC-197 A). 상태가 할당이면 NOT NULL (CK).'),
  ('LAST_WAITING_INBOUND_PLAN_AT','마지막 차수 배정 대기 일시','Last Waiting for Inbound Plan At',TS,'Y','','',
   '마지막으로 차수 배정 대기가 된 시각 (IC-181 A). 새 입고 예정이 생기면 이 순서로 입고 대기로 옮겨 차수에 배정한다. 벗어나도 남긴다(IC-171 A 방식). 상태가 차수 배정 대기이면 NOT NULL (CK).'),
  ('INBOUND_PLAN_WAIT_DUE_DT','차수 배정 대기 기한','Waiting for Inbound Plan Due Date','DATE','Y','','',
   '고객이 기다리기에 동의한 차수 배정 대기의 기한 (IC-180 A). 들어간 날 + 공통코드 정책값 `STOCK_POLICY.INBOUND_WAIT_DUE_DAYS`(예: 14일). 기한 일자 당일까지 유효하다: 새 차수 배정은 `업무 일자 <= 이 값`, 만료 배치는 `업무 일자 > 이 값`인 행만 고치고, 둘 다 조건부 UPDATE의 WHERE에 상태와 기한을 다시 넣어 먼저 고친 쪽만 성공한다 (IC-196 A). '
   '지나도록 입고 예정이 생기지 않으면 일 배치가 해제(차수 배정 대기 만료)하고 환급한다. 상태가 차수 배정 대기이면 NOT NULL (CK).'),
  ('LAST_WAITING_INBOUND_AT','마지막 입고 대기 일시','Last Waiting for Inbound At',TS,'Y','','',
   '마지막으로 입고 대기가 된 시각 (IC-165 B, IC-171 A). 예약 판매 결제 완료와 출고 때 실물 부족 전환(4-8 B)에서 채우고, 차수 이동(5-9 A)은 상태가 그대로라 바꾸지 않는다. '
   '할당·종결 뒤에도 남긴다(할당 일시와 같은 방식). 상태가 입고 대기이면 NOT NULL (CK). 오래된 입고 대기 감시는 상태 조건과 함께 쓴다(아래 인덱스).'),
  ('LAST_SHIPPED_AT','마지막 출고 반영 일시','Last Commitment Shipment Applied At',TS,'Y','','',
   '출고 수량을 늘린 마지막 시각 (IC-166 B). 배송 출고 트랜잭션에서 출고 수량과 같은 UPDATE로 고친다. 출고 수량 > 0 ⇔ NOT NULL (CK, IC-172 A). 출고 되돌림으로 출고 수량이 0이 되면 같은 UPDATE에서 NULL로 비우고, 남으면 그대로 둔다 (IC-243 A).'),
  ('LAST_RELEASED_AT','마지막 해제 일시','Last Released At',TS,'Y','','',
   '해제 수량을 늘린 마지막 시각 (IC-166 B). 마지막 해제 사유와 짝이고, 건별 시각은 확보 해제·전환 이력의 생성 일시(`CREATED_AT`)에 있다 (IC-208 A). 해제 수량 > 0 ⇔ NOT NULL (CK, IC-172 A).'),
  ('CLOSED_AT','종결 일시','Closed At',TS,'Y','','','상태가 종결이면 NOT NULL, 아니면 NULL (CK).'),
 ]),
 ],
 idx=['IX `STOCK_ID` (FK. MySQL은 FK 컬럼을 앞에 둔 인덱스가 반드시 있어야 해 둔다. 현재고는 지우지 않아(T-4 A) Oracle 때는 따로 두지 않았다, IC-403 A로 FK 유지)',
      'IX 함수 인덱스 `((CASE WHEN STOCK_COMMITMENT_STATUS_CD <> \'CLOSED\' THEN STOCK_ID END))` (진행 중 확보만, 내부 대사 ②, IC-156 A)',
      'IX 함수 인덱스 `((CASE WHEN STOCK_COMMITMENT_STATUS_CD IN (\'RESERVED\', \'RESERVED_INBOUND\') THEN COMMITTED_AT END))` (오래 남은 예약 감시, 신호 1, 결제 만료 배치. 두 예약 상태, IC-156 A, IC-176 B)',
      'IX 함수 인덱스 `((CASE WHEN STOCK_COMMITMENT_STATUS_CD = \'WAITING_INBOUND_PLAN\' THEN LAST_WAITING_INBOUND_PLAN_AT END))` (새 입고 예정에 거는 순서, 기한 만료 배치, IC-181 A)',
      'IX `INBOUND_PLAN_ID` (FK, 내부 대사 ③, 입고 때 할당 순서, 입고 예정 삭제 전 검사. 종결이면 NULL, IC-153 A, IC-156 A)',
      'IX 함수 인덱스 `((CASE WHEN STOCK_COMMITMENT_STATUS_CD = \'WAITING_INBOUND\' THEN LAST_WAITING_INBOUND_AT END))` (오래된 입고 대기 감시, IC-165 B)',
      'IX `INITIAL_INBOUND_PLAN_ID` (FK, 입고 예정 삭제 전 검사, IC-172 A)',
      'IX `ORDER_ITEM_ID`, `SHIPMENT_REQUEST_ITEM_ID` (값 참조, 종결 행까지 보는 이력 조회. 진행 중 조회는 아래 UK, IC-156 A)',
      'UK 함수 인덱스 `UNIQUE ((CASE WHEN STOCK_COMMITMENT_STATUS_CD <> \'CLOSED\' THEN ORDER_ITEM_ID END))` (주문 상품마다 진행 중 확보 1행, 4-9 A, IC-403 A)',
      'UK 함수 인덱스 `UNIQUE ((CASE WHEN STOCK_COMMITMENT_STATUS_CD <> \'CLOSED\' THEN SHIPMENT_REQUEST_ITEM_ID END))` (출고 요청 상품마다 진행 중 확보 1행, IC-152 A, IC-403 A)',
      'IX `COMMITTED_AT` (확보 일시 + 5년 삭제 배치. 파티션을 없애 반영 때 더한 인덱스, IC-403 A, IC-409 A로 둠)',
      '함수 인덱스는 조회가 같은 CASE 식을 써야 탄다 (백엔드 넘김, IC-156 A)'],
 check=['대상 2개(`ORDER_ITEM_ID`, `SHIPMENT_REQUEST_ITEM_ID`) 중 정확히 하나만 NOT NULL (4-2 A, 4-10 A, IC-45 C)',
        '`REMAINING_COMMITTED_QTY >= 0`. 종결 ⇔ `REMAINING_COMMITTED_QTY = 0` (양방향: 종결이면 0, 0이면 종결. 4-3 A, IC-150 A)',
        '입고 예정 예약·입고 대기이면 `INBOUND_PLAN_ID` NOT NULL, 예약·할당·차수 배정 대기·종결이면 NULL (6-2 A, IC-153 A, IC-176 B, IC-181 A)',
        '차수 배정 대기이면 `LAST_WAITING_INBOUND_PLAN_AT`, `INBOUND_PLAN_WAIT_DUE_DT` NOT NULL. 다른 상태는 값이 있어도 통과 (IC-180 A, IC-181 A)',
        '할당이면 `LAST_ALLOCATED_AT` NOT NULL. 종결이면 `CLOSED_AT` NOT NULL, 아니면 NULL',
        '`RELEASED_QTY > 0`이면 `RELEASE_REASON_CD` NOT NULL',
        '사유별 대상 (IC-188 A, IC-240 A): 결제 만료·결제 실패·새 주문으로 대체·주문 취소·선물 옵션 변경·출고 전 옵션 변경·선물 거절·선물 입력 기한 경과·차수 배정 대기 만료이면 `ORDER_ITEM_ID` NOT NULL, 출고 요청 취소이면 `SHIPMENT_REQUEST_ITEM_ID` NOT NULL, 결품·관리자 정정·공급 곤란·창고 이동 전환은 둘 다(공급 곤란은 IC-240 A로 옮김, 창고 이동 전환 IC-359 A). `RELEASE_REASON_CD`가 NULL이면 통과',
        '`RELEASED_QTY > 0` ⇔ `LAST_RELEASED_AT` NOT NULL. `SHIPPED_QTY > 0` ⇔ `LAST_SHIPPED_AT` NOT NULL (IC-172 A)',
        '`LAST_ALLOCATED_AT`이 NOT NULL이면 `FIRST_ALLOCATED_AT` NOT NULL이고 `FIRST_ALLOCATED_AT <= LAST_ALLOCATED_AT`. `LAST_ALLOCATED_AT`이 NULL이면 `FIRST_ALLOCATED_AT`도 NULL (IC-172 A)',
        '입고 대기이면 `LAST_WAITING_INBOUND_AT` NOT NULL. 다른 상태는 NULL이어도 값이 남아 있어도 통과 (IC-171 A)',
        '`SAFETY_STOCK_USED_QTY BETWEEN 0 AND COMMITTED_QTY` (IC-164 A)',
        '예약·입고 예정 예약이면 `FIRST_ALLOCATED_AT`, `LAST_WAITING_INBOUND_AT`, `LAST_WAITING_INBOUND_PLAN_AT`이 모두 NULL이고 `SHIPPED_QTY = 0` (결제가 끝난 확보는 예약으로 돌아가지 않음, IC-191 A)',
        '`SHIPPED_QTY > 0`이면 `FIRST_ALLOCATED_AT` NOT NULL (출고는 할당에서만, 1-5 A, IC-191 A)',
        '입고 예정 예약이면 `INITIAL_INBOUND_PLAN_ID` NOT NULL (처음부터 입고분을 잡은 행만, IC-192 A)',
        '`INITIAL_INBOUND_PLAN_ID`가 NOT NULL이면 `ORDER_ITEM_ID` NOT NULL이고 `SAFETY_STOCK_USED_QTY = 0` (예약 판매는 주문만, 현재고를 쓰지 않음, IC-192 A)',
        '예약·입고 예정 예약이면 `SAFETY_STOCK_USED_QTY = 0` (일반 주문 가능 수량 조건으로만 잡음, IC-192 A)',
        '예약·입고 예정 예약·차수 배정 대기이면 `ORDER_ITEM_ID` NOT NULL (출고 요청 상품은 할당으로 시작, 차수 배정 대기는 주문 상품만, IC-193 A)',
        '차수 배정 대기이면 `FIRST_ALLOCATED_AT` 또는 `LAST_WAITING_INBOUND_AT`이 NOT NULL (결제를 마친 할당·입고 대기만 진입, IC-179 A, IC-193 A)'])

# =========================================================== 3-2. 출고용 재고 확보 해제·전환 이력
table(t='INV_STOCK_COMMITMENT_EVENT', ko='출고용 재고 확보 해제·전환 이력 (일반 흐름이 아닌 해제와 전환)', en='Stock Commitment Release and Transition History',
 desc='확보 행에 일반 흐름(예약 → 할당 → 출고)이 아닌 해제·전환이 있을 때마다 1행 (IC-10 B): 부분·전체 해제, 출고 되돌림(IC-235 A), 할당에서 입고 대기로 전환(4-8 B), 입고 차수 이동(5-9 A), 차수 배정 대기 전환(IC-181 A), 차수 배정 대기 기한 연장(IC-237 A), 입고분의 실물 전환(IC-205 A), 다른 실물로 조기 할당(IC-236 A). '
      '해제·전환 전·후 확보 상태로 어느 칸에서 뺐는지와 이 해제·전환으로 종결됐는지를 행에서 본다 (IC-201 A). 해제·전환 일시는 생성 일시(`CREATED_AT`)다 (IC-208 A). '
      '선물 옵션 변경은 해제(사유 선물 옵션 변경) 행에 새 확보 행을 함께 적는다 (4-9 A). 확보 행 갱신과 같은 트랜잭션에서 넣고, 요청 키 UK로 같은 요청의 재시도가 두 번 반영되지 않게 막는다. '
      '일반 흐름의 경과는 확보 행의 일시 그룹(확보, 최초·마지막 할당, 마지막 출고 등 8개)으로 본다.',
 basis='4-3 A, 4-8 B, 4-9 A, 5-9 A, 8-9 후속 A, IC-10 B, IC-201 A~IC-248 A, IC-422 A, IC-423 A, IC-426 A~IC-433 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (거래 기록). 확보를 지우는 매일 배치가 같은 확보의 이력을 먼저 지운다 (IC-403 A, 보존 기간은 확보와 같음)',
 part='없음 (IC-403 A, IC-209 A 변경). MySQL에는 참조 파티션이 없고 확보도 파티션을 두지 않는다. 확보 FK와 처리 키 UK를 유지한다 (MY-7 A)',
 keep='확보와 같이 확보 일시 + 5년 (8-9 B, IC-10 B)',
 cols=[
 ('식별', [
  ('STOCK_COMMITMENT_EVENT_ID','확보 해제·전환 이력 ID','Stock Commitment Release/Transition Unique Identifier',ID,'N','','PK',''),
  fk('STOCK_COMMITMENT_ID','재고 확보 ID','Stock Commitment Identifier','INV_STOCK_COMMITMENT','N','',
     '처리한 확보 행. 확보를 지우는 배치가 이 이력을 먼저 지운다 (IC-403 A).'),
  cd('STOCK_COMMITMENT_EVENT_TYPE_CD','해제·전환 유형 코드','Release/Transition Type Code',
     desc='해제, 출고 되돌림, 입고 대기 전환, 입고 차수 이동, 차수 배정 대기 전환, 차수 배정 대기 기한 연장, 실물 전환, 실물 조기 할당, 현재고 재배정(자리만) (IC-10 B, IC-181 A, IC-205 A, IC-235 A~IC-238 A).'),
  ('EVENT_KEY_VAL','해제·전환 중복 방지 키','Release/Transition Request Key (Retry Deduplication)','VARCHAR(100)','N','','UK (`STOCK_COMMITMENT_ID`, `EVENT_KEY_VAL`)',
   '요청한 쪽이 만든 키 (예: `CLM:클레임 ID:처리 차수`). 주문에서 시작한 해제(결제 만료·실패, 새 주문으로 대체 등)는 같은 트랜잭션에서 만든 주문 상품 상태 이력 행을 가리킨다: `ORD_HIST:{주문 상품 상태 이력 ID}:` (IC-220 B, 배치 실행 ID만으로는 어느 주문 상태 변경과 짝인지 못 찾음). '
   '차수 배정 대기 전환은 주문 쪽 동의 기록을 가리킨다: `ORD_CONSENT:{주문 동의 ID}:` (IC-224 A, 동의 기한은 그 기록에 있다, IC-217 B). 두 접두어 이름은 주문 설계 때 맞춘다 (IC-175 A). 같은 키로 다시 오면 UK 위반으로 확보 행 갱신까지 함께 롤백한다. '
   '상태가 할당 그대로인 부분 해제의 재시도를 상태 비교로는 가를 수 없어서 둔다 (IC-10 B). '
   '입고 대기 전환과 결품 해제는 접두어로 원인을 가른다: 피킹 결품 `DLV_PICK:출고 요청 상품 ID:WMS 결품 통지 번호`(배송 DC-106~DC-114, 주문 OC-321, 결제 PYC-156과 같은 형식, IC-432 A), 실사 부족 `WMS_COUNT:실사 ID:차수` (IC-187 A로 해제에도). '
   '공급 곤란 해제는 차수 취소 `PLAN_CANCEL:{입고 예정 ID}:`, 검수 양품 부족 `INSPECT_SHORT:{입고 예정 ID}:`, 실물 전환은 `WMS_INSPECT:{입고 예정 ID}:`로 시작한다 (IC-205 A, IC-206 A). 검수 키의 ID 자리는 검수를 마감한 입고 예정 ID다(차수마다 마감 한 번이라 다시 돌려도 같은 키, 2차 WMS 검수 테이블이 생기면 그때 다시 정함, IC-481 A). '
   '결품 해제를 출고 요청 상품 줄에서 찾을 때는 ① 출고 요청 상품 ID가 이 줄인 확보(재발송·비주문)가 있으면 그것, ② 없으면 줄의 주문 상품 ID로 잡은 확보(주문 출고), ③ 찾은 확보의 해제·전환 이력 중 같은 요청 키 행 순서로 찾는다. 일반 주문 확보는 출고 요청 상품 칸이 비어 줄 ID로 바로 찾으면 놓치고, 재발송 줄을 주문 상품 ID로 찾으면 원래 확보를 잘못 고른다 (IC-483 A). '
   '출고 요청 취소는 `DLV_REQ:{출고 요청 상품 ID}:{취소 뒤 누적 취소 수량}`(누적 취소 수량은 배송 `CANCELED_QTY`, 늘기만 해서 취소마다 키가 다름, IC-538 A), 차수 배정 대기 만료 배치는 `WAIT_EXPIRE:{배치 실행 ID}:`(`SYS_BATCH_RUN.BATCH_RUN_ID`, IC-514 A), 차수 배정 대기에서 새 차수로 거는 입고 대기 전환은 `PLAN_ASSIGN:{입고 예정 ID}:`, '
   '예정일 지연·MD 재배정의 입고 차수 이동은 `PLAN_DELAY:{입고 예정 ID}:`, 관리자가 직접 옮기면 `ADMIN:{화면 요청 UUID}` (IC-229 A). '
   '출고 되돌림은 같은 트랜잭션의 원장 반대 행 `LEDGER_REV:{반대 원장 ID}:` (IC-235 A), 차수 배정 대기 기한 연장은 새 동의 기록 `ORD_CONSENT:{주문 동의 ID}:` (IC-237 A), 실물 조기 할당은 `EARLY:` 뒤에 실물이 생긴 원천 키 `RELEASED:{해제·전환 이력 ID}:`, `RETURN_INSPECT:{클레임 상품 ID}:`(클레임 CL-29 A, IC-508 A), `STOCK_ADJ:{원장 ID}:`, `LEDGER_REV:`를 붙인다(예: `EARLY:LEDGER_REV:9001:`, 같은 트랜잭션에서 같은 행을 되돌리고 조기 할당해도 키가 겹치지 않음, IC-236 A, IC-242 A). 관리자 정정의 `RECON:`과 출고 되돌림의 `LEDGER_REV:`는 CK가 지킨다 (IC-228 B, IC-245 A). 관리자 정정은 `RECON:{재고 예외 ID}:` (IC-185 A). 집계는 접두어로 하고(이관 `MIGRATION:`과 같은 방식, IC-147 B), 접두어 값은 WMS·배송 설계 때 그 도메인 ID 이름에 맞춘다 (IC-175 A).'),
 ]),
 ('해제·전환 전·후', [
  cd('BEFORE_STATUS_CD','해제·전환 전 확보 상태 코드','Commitment Status Before Release/Transition Code',
     desc='해제·전환 직전 확보 행의 상태 (IC-201 A). 어느 칸에서 뺐는지 정한다: 예약은 현재고 예약, 할당은 현재고 할당, 입고 예정 예약·입고 대기는 입고 예정 확보 수량, 차수 배정 대기는 줄일 칸이 없다. 종결일 수 없다 (CK). 해제·전환 유형별 허용 값과 해제·전환 전 차수는 CK가 맞춘다.'),
  fk('FROM_INBOUND_PLAN_ID','변경 전 배정 입고 예정 ID','Inbound Plan Assigned Before Release/Transition Identifier','INV_INBOUND_PLAN','Y','',
     '해제·전환 전에 배정돼 있던 차수. 해제·전환 전 상태가 입고 대기·입고 예정 예약이면 NOT NULL, 예약·할당·차수 배정 대기이면 NULL (CK, IC-201 A). 값은 확보 UPDATE의 WHERE에 건 읽은 차수를 그대로 쓴다 (IC-168 A, IC-207 A). 입고 예정에 배정된 확보를 해제하면(공급 곤란, 예약 판매 결제 만료·취소 등) 늘 그 차수를 채운다. 종결하면 확보 행의 입고 예정 ID가 비므로 배정돼 있던 차수는 여기에만 남는다 (IC-153 A).'),
  cd('AFTER_STATUS_CD','해제·전환 후 확보 상태 코드','Commitment Status After Release/Transition Code',
     desc='해제·전환 직후 확보 행의 상태 (IC-201 A). 해제이면 해제·전환 전과 같거나(부분 해제) 종결(전체 해제)이라, 이 해제·전환으로 종결됐는지를 따로 두지 않고 이 값으로 본다.'),
  fk('TO_INBOUND_PLAN_ID','신규 배정 입고 예정 ID','Newly Assigned Inbound Plan Identifier','INV_INBOUND_PLAN','Y','',
     '입고 대기 전환·입고 차수 이동이면 NOT NULL, 해제·출고 되돌림·차수 배정 대기 전환·기한 연장·실물 전환·실물 조기 할당이면 NULL (CK). 뜻은 "이 해제·전환으로 새로 건 차수"이고, 부분 해제 뒤에도 같은 차수에 걸려 있어도 NULL이다(어느 차수에서 뺐는지는 해제·전환 전 차수, 아직 걸려 있는지는 해제·전환 후 상태로 본다, IC-211 A). 값은 확보 UPDATE 직후 같은 트랜잭션에서 다시 읽은 `INBOUND_PLAN_ID`를 쓴다 (IC-406 A). 두 차수 모두 확보 행의 복합 FK(IC-199 A)를 통과한 값이라 SKU가 맞는다 (IC-207 A).'),
 ]),
 ('수량·해제 사유', [
  qty('EVENT_QTY','해제·전환 수량','Released or Transitioned Commitment Quantity','해제 수량, 출고 되돌림으로 되돌린 출고 수량(종결 행 되돌림이면 이 행에 더한 확보 수량, IC-235 A, IC-244 A), 또는 입고 대기 전환·입고 차수 이동·차수 배정 대기 전환·기한 연장·실물 전환·실물 조기 할당으로 옮긴 남은 수량 전부 (IC-9 A, IC-213 A, IC-231 A, IC-236 A, IC-237 A). 관리자 정정은 남은 수량 전부다 (IC-226 A). 부호 없는 값이고, 칸별 증감(현재고 예약·할당, 전·새 차수 확보 수량)은 유형·해제·전환 전후 상태·현재고 반영 여부로 정해져 컬럼으로 두지 않는다(계산표는 정책명세, IC-234 A).',d='',ck='CK (>= 1)'),
  qty('BEFORE_REMAINING_COMMITTED_QTY','해제·전환 직전 남은 확보 수량','Remaining Committed Quantity Before Release/Transition',
      '확보 행을 잠그고 읽은 직전 `REMAINING_COMMITTED_QTY` (IC-422 A). 출고 되돌림에서 받을 진행 중 확보가 없어 새 확보 행(할당)을 만들었으면 0. '
      '예: 니트 M 5장 확보에서 2장 출고 뒤 관리자 A가 1장 해제하면 3 → 2, 이어서 B가 2장 해제하면 2 → 0 (출고는 이 이력에 남지 않아 이 값이 없으면 B가 몇 장 남은 상태에서 시작했는지 모른다).', d=''),
  qty('AFTER_REMAINING_COMMITTED_QTY','해제·전환 직후 남은 확보 수량','Remaining Committed Quantity After Release/Transition',
      '확보 UPDATE 직후 같은 트랜잭션에서 다시 읽은 `REMAINING_COMMITTED_QTY` (IC-422 A, IC-406 A). 해제는 직전 − 수량, 출고 되돌림은 직전 + 수량, 나머지 전환은 직전 = 직후 = 수량(남은 수량 전부를 옮김) (CK). 해제·전환 후 상태가 종결이면 0, 아니면 1 이상 (CK).', d=''),
  cd('RELEASE_REASON_CD','해제 사유 코드','Release Reason Code','Y',
     desc='해제이면 NOT NULL, 아니면 NULL (CK). 확보 행에는 마지막 사유만 남고 건별 사유는 이 행에 남는다 (IC-10 B).'),
  ref('RELATED_STOCK_COMMITMENT_ID','관련 재고 확보 ID','Related Stock Commitment Identifier (Replacement or Original)',
      desc='해제 사유가 선물 옵션 변경·출고 전 옵션 변경·창고 이동 전환이면 NOT NULL이고 새로 만든 대체 확보 행 (CK, 4-9 A, IC-182 A, IC-359 A). 창고 이동 전환이면 저장 때 두 확보가 같은 주문 상품(또는 출고 요청 상품)을 가리키는지, 원래 확보의 현재고가 이동의 출발 현재고이고 대체 확보의 현재고·차수가 이동의 도착 현재고·입고 예정인지 애플리케이션이 검사하고 매일 검증이 다시 본다(IC-468 A). '
           '그 이동은 대체 확보에 해제·전환 이력이 있으면 첫 이력의 해제·전환 전 차수(생성 상태에서 출발해 CHECK가 늘 채움), 이력이 없을 때만 대체 확보의 지금 차수로 찾는다(IC-467 A, 차수 이동 뒤에도 맞게 순서를 바꿈 IC-475 A). 출고 되돌림이면 종결된 확보의 출고를 되돌릴 때만 채우고 그 원래 종결 행이다: NOT NULL이면 종결 행 되돌림(이 행의 확보 수량 +n), NULL이면 이 행 안의 되돌림(출고 −n) (IC-244 A). '
           '원래 행은 되돌린 운송장 상품 줄(`REVERSED_SHIPMENT_WAYBILL_ID`, `REVERSED_SHIPMENT_REQUEST_ITEM_ID`)의 출고에 쓴 재고 확보 ID(배송 `DLV_SHIPMENT_WAYBILL_ITEM.STOCK_COMMITMENT_ID`, DC-75 A, IC-285 A 넘김의 답)다 (IC-430 A, 가장 최근 종결 행으로 찾던 임시 규칙은 없앴다). 그 밖의 유형·사유는 NULL (CK). '
           'FK 없이 값 참조로 둔다: 출고 되돌림은 더 늦게 만든 확보의 이력이 더 이른 확보를 가리켜, FK를 걸면 이른 확보의 5년 삭제가 막힌다 (IC-431 A, IC-408 C와 같은 이유, IC-403 A로 파티션은 없어졌다). 없는 확보를 가리키는지는 매일 검증이 본다.'),
  ('REVERSED_SHIPMENT_WAYBILL_ID','되돌린 출고 운송장 ID','Reversed Shipment Waybill Identifier',ID,'Y','','IX (FK 없음, 다음 컬럼과 복합)',
   '출고 되돌림이 되돌린 배송 운송장 상품 줄의 운송장 (`DLV_SHIPMENT_WAYBILL_ITEM` 복합 PK의 첫 컬럼, 다른 도메인 값 참조, IC-423 A). 유형이 출고 되돌림이고 배송이 줄을 특정해 되돌리면 다음 컬럼과 함께 NOT NULL, 그 밖에는 둘 다 NULL (CK). '
   '저장 때 그 줄의 출고에 쓴 확보 ID가 이 행의 확보(행 안 되돌림)나 관련 확보(종결 행 되돌림)와 같은지 애플리케이션이 확인하고 매일 검증이 다시 본다. 예: 출고 1의 니트 M 2장을 W1·W2에 1장씩 보내고 W1 포장 누락분 1장을 되돌림 → W1.'),
  ('REVERSED_SHIPMENT_REQUEST_ITEM_ID','되돌린 출고 요청 상품 ID','Reversed Shipment Request Item Identifier',ID,'Y','','FK 없음 (위 복합 IX)',
   '되돌린 운송장 상품 줄의 출고 요청 상품 (복합 PK의 둘째 컬럼, IC-423 A). 합포장 운송장에 같은 SKU 줄이 둘(주문분, 교환 재발송분)이어도 줄을 가린다. NULL 조건은 앞 컬럼과 같다 (CK).'),

 ]),
 ('관리자 정정', [
  ('BUCKET_QTY_REDUCED_YN','현재고·입고 예정 확보 수량 차감 여부','Stock Quantity Applied Flag',YN,'Y','','CK (Y/N)',
   '관리자 정정에서 IC-200 A로 판정한 결과 (IC-202 A). Y: 현재고 예약·할당(또는 입고 예정 확보 수량)도 줄임, N: 확보 행만 고침. 어느 칸인지는 해제·전환 전 상태로 본다. 관리자 정정이면 NOT NULL, 다른 해제와 해제가 아닌 해제·전환은 NULL (CK, 보통 해제는 늘 함께 줄인다). 해제·전환 전이 차수 배정 대기이면 줄일 칸이 없어 N (CK). 1차부터 대사 ②③ 예외의 관리자 정정에 쓴다 (IC-541 A).'),
  qty('CHECKED_BUCKET_QTY','정정 판단 기준 수량','Checked Bucket Quantity at Correction',
      '관리자 정정 때 현재고 행을 잠그고 읽은 현재고 예약·할당 칸(해제·전환 전이 입고 대기·입고 예정 예약이면 입고 예정 확보 수량) 값 (IC-215 A, IC-200 A). '
      '관리자 정정이고 해제·전환 전이 차수 배정 대기가 아니면 NOT NULL, 그 밖에는 NULL (CK). 반영 Y이면 이 값 − 진행 중 확보 합계 = 해제·전환 수량, N이면 두 값이 같다 (CK). 1차부터 대사 ②③ 예외의 관리자 정정에 쓴다 (IC-541 A).', d='', null='Y'),
  qty('OTHER_ACTIVE_COMMITTED_QTY','다른 진행 중 확보 수량 합계','Other Active Committed Quantity at Correction',
      '같은 칸의 진행 중 확보 합계에서 이 확보 행을 뺀 값 (IC-215 A). NULL 조건은 정정 판단 현재고 칸 수량과 같다 (CK). 진행 중 확보 인덱스로 구한다 (IC-156 A). 1차부터 대사 ②③ 예외의 관리자 정정에 쓴다 (IC-541 A).', d='', null='Y'),
  adm('APPROVED_BY_ADMIN_USER_ID','정정 승인 관리자 ID','Correction Approving Administrator Identifier',
       desc='관리자 정정이 현재고(또는 입고 예정 확보 수량)를 줄이면(반영 Y) 판매 가능 수량이 늘어나므로 다른 관리자의 승인을 받는다 (IC-214 A, 원장 실사 조정 7-7 A와 같은 목적). '
            '관리자 정정이고 반영 Y이면 NOT NULL, 관리자 정정이 아니면 NULL (CK). 정정과 승인이 같은 트랜잭션이라 정정한 관리자가 생성 행위자(`CREATED_BY`)이고, 원장처럼 요청 관리자 컬럼을 두지 않고 생성 행위자와 비교해 자기 승인을 CK로 막는다 (IC-247 A, 원장은 요청 관리자와 비교, IC-110 A). 관리자의 `CREATED_BY`는 관리자 ID 숫자 문자열 그대로다(선행 결정 8). 1차부터 대사 ②③ 예외의 관리자 정정에 쓴다 (IC-541 A). ' + ADM),
  ('EVENT_NOTE_CN','해제·전환 메모','Release/Transition Note (Required for Administrator Correction)','VARCHAR(167)','Y','','',
   '관리자 정정의 판단 근거 (IC-203 A). 해제 사유가 관리자 정정이면 `TRIM(EVENT_NOTE_CN) IS NOT NULL` (CK), 다른 해제·전환은 선택. 1차부터 대사 ②③ 예외의 관리자 정정에 쓴다 (IC-541 A).'),
 ]),
 ('입고 차수·검수·조기 할당 판단 근거', [  # IC-426 A~IC-429 A (2026-12-05), 1차 생성 (2차 사용)
  cd('INBOUND_PLAN_MOVE_REASON_CD','입고 차수 이동 사유 코드','Inbound Plan Move Reason Code','Y',
     desc='입고 차수 이동을 왜 했는지 (IC-426 A): 입고 지연, 검수 양품 부족, 앞선 확보 미충족(순서 때문에 함께 넘김, IC-213 A), 관리자 재배정. 유형이 입고 차수 이동이면 NOT NULL, 아니면 NULL (CK). '
          '요청 키 접두어는 원인 문서를 가리키는 역할로 그대로 두고(IC-229 A), 사유와 접두어가 맞는지(지연·관리자 재배정은 `PLAN_DELAY:`·`ADMIN:`, 검수 두 사유는 `WMS_INSPECT:`)는 애플리케이션이 지킨다. 1차 생성 (2차 사용).'),
  qty('BEFORE_REMAINING_INSPECTED_NORMAL_QTY','판단 직전 남은 검수 양품 수량','Inspection Normal Quantity Left at Decision',
      '검수 트랜잭션에서 이 확보를 판단하기 직전에 남아 있던 양품 수량 (IC-427 A). 실물 전환과 검수 사유(검수 양품 부족, 앞선 확보 미충족)의 입고 차수 이동이면 NOT NULL (CK), 검수 양품 부족 키(`INSPECT_SHORT:`)의 공급 곤란 해제도 NOT NULL (CK, IC-485 A). 그 밖에는 NULL (CK). '
      '실물 전환이면 수량 <= 이 값 (CK). 예: 양품 5장, 순서 C(2) → A(3) → B(1)이면 C 5, A 3, B 0. 1차부터 창고 이동 실물 전환과 검수 양품 부족 공급 곤란 해제에 쓰고, 입고 차수 이동은 2차 (IC-472 A).', d='', null='Y'),
  refn('BLOCKING_STOCK_COMMITMENT_ID','선행 미충족 확보 ID','Blocking Prior Stock Commitment Identifier',
       desc='자기 수량은 채울 수 있었지만 앞선 확보를 다 채우지 못해 함께 다음 차수로 넘긴 행(IC-213 A)의 그 앞선 확보 (IC-428 A). 입고 차수 이동 사유가 앞선 확보 미충족이면 NOT NULL, 아니면 NULL (CK). 자기 확보와 다르다 (CK). '
            '같은 SKU·같은 검수의 앞선 확보인지는 애플리케이션이 확인한다. FK 없이 값 참조: 앞선 확보가 더 일찍 확보돼 5년 삭제도 먼저 와서 FK면 삭제가 막힌다(IC-431 A와 같은 이유). 예: 양품 2장, 앞 주문 A 3장(확보 812), 뒤 주문 B 1장 → B 행에 812. 1차 생성 (2차 사용).'),
  qty('BEFORE_EARLY_ALLOCATION_GENERAL_ORDERABLE_QTY','조기 할당 직전 일반 주문 가능 수량','General Orderable Quantity Before Early Allocation',
      '실물 조기 할당 직전 현재고 행을 잠그고 읽은 `GENERAL_ORDERABLE_QTY` (판매 가능 − 안전 재고, IC-429 A). 유형이 실물 조기 할당이면 NOT NULL이고 수량 <= 이 값 (CK, 안전 재고 침범 방지), 그 밖에는 NULL (CK). '
      '예: 판매 가능 4, 안전 재고 2이면 2라 입고 대기 주문 3장은 조기 할당하지 않는다. 1차 생성 (2차 사용).', d='', null='Y'),
 ]),
 ],
 idx=['UK (`STOCK_COMMITMENT_ID`, `EVENT_KEY_VAL`) (재시도 이중 반영 방지). 앞 컬럼이 확보 ID라 확보별 조회, FK 검사, 확보 삭제 배치를 겸한다. 따로 두던 IX `STOCK_COMMITMENT_ID`는 뺐다 (IC-232 A)',
      'IX `FROM_INBOUND_PLAN_ID`, `TO_INBOUND_PLAN_ID` (FK, 입고 예정 삭제 전 검사)',
      'IX `CREATED_AT` (주문의 통지 판정이 새 이력을 읽고(IC-218 C), 기간별 집계, IC-223 A)',
      'IX (`REVERSED_SHIPMENT_WAYBILL_ID`, `REVERSED_SHIPMENT_REQUEST_ITEM_ID`) (값 참조, 운송장 줄의 되돌림 조회, IC-423 A)'],
 check=['해제이면 `RELEASE_REASON_CD` NOT NULL, `TO_INBOUND_PLAN_ID` NULL. 해제가 아니면 `RELEASE_REASON_CD` NULL',
        '입고 대기 전환이면 `TO_INBOUND_PLAN_ID` NOT NULL (해제·전환 전 차수는 해제·전환 전 상태 CK가 NULL로 막는다, IC-201 A)',
        '입고 차수 이동이면 둘 다 NOT NULL이고 서로 다름',
        '출고 되돌림·차수 배정 대기 전환·기한 연장·실물 전환·실물 조기 할당이면 `TO_INBOUND_PLAN_ID` NULL (해제·전환 전 차수는 해제·전환 전 상태 CK가 맞춘다, IC-181 A, IC-205 A, IC-235 A~IC-237 A)',
        '`RELEASE_REASON_CD`가 `GIFT_OPTION_CHANGED`, `OPTION_CHANGED`, `WAREHOUSE_TRANSFER`이면 `RELATED_STOCK_COMMITMENT_ID` NOT NULL (창고 이동 전환 IC-359 A). 유형이 출고 되돌림이면 NULL이어도 값이 있어도 통과하되, 값이 있으면 해제·전환 전 상태가 `ALLOCATED` (종결 행 되돌림은 할당인 진행 중 확보에 담음). 그 밖에는 NULL (4-9 A, IC-182 A, IC-244 A)',
        '유형이 `SHIPMENT_REVERSAL`이면 `EVENT_KEY_VAL LIKE \'LEDGER_REV:%\'` (원장 반대 행과 짝, 재고 안에서 이름이 확정된 접두어, IC-245 A, IC-228 B)',
        '해제·전환 유형별 해제·전환 전·후 상태 (IC-201 A, IC-205 A, IC-235 A~IC-237 A): 해제는 해제·전환 전이 종결이 아니고 해제·전환 후는 해제·전환 전과 같거나 `CLOSED`, 출고 되돌림은 `ALLOCATED`·`WAITING_INBOUND`·`WAITING_INBOUND_PLAN` → 같은 상태, 입고 대기 전환은 `ALLOCATED`·`WAITING_INBOUND_PLAN` → `WAITING_INBOUND`, 입고 차수 이동은 `WAITING_INBOUND`·`RESERVED_INBOUND` → 같은 상태, '
        '차수 배정 대기 전환은 `ALLOCATED`·`WAITING_INBOUND` → `WAITING_INBOUND_PLAN`, 기한 연장은 `WAITING_INBOUND_PLAN` → 같은 상태, 실물 전환은 `WAITING_INBOUND` → `ALLOCATED` 또는 `RESERVED_INBOUND` → `RESERVED`, 실물 조기 할당은 `WAITING_INBOUND`·`WAITING_INBOUND_PLAN` → `ALLOCATED`. 현재고 재배정(자리만)은 허용 값에서 뺀다 (IC-238 A)',
        '해제·전환 전 상태가 `WAITING_INBOUND`·`RESERVED_INBOUND`이면 `FROM_INBOUND_PLAN_ID` NOT NULL, `RESERVED`·`ALLOCATED`·`WAITING_INBOUND_PLAN`이면 NULL (IC-153 A를 DB가 지킴, IC-201 A)',
        '해제 사유가 `ADMIN_CORRECTION`이면 `BUCKET_QTY_REDUCED_YN` NOT NULL, 아니면 NULL. 해제·전환 전 상태가 `WAITING_INBOUND_PLAN`이면 `BUCKET_QTY_REDUCED_YN`은 NULL이거나 N (IC-202 A)',
        '해제 사유가 `ADMIN_CORRECTION`이면 `TRIM(EVENT_NOTE_CN) IS NOT NULL`. NULL이면 막는다 (IC-203 A)',
        '해제 사유가 `ADMIN_CORRECTION`이면 `AFTER_STATUS_CD = \'CLOSED\'` (남은 수량 전부 해제, 판정 CK와 해제·전환 수량이 맞게, IC-226 A)',
        '해제 사유별 해제·전환 전 상태 (IC-227 A): `PAYMENT_EXPIRED`·`PAYMENT_FAILED`·`REPLACED_BY_NEW_ORDER`는 `RESERVED`·`RESERVED_INBOUND`, `OUT_OF_STOCK`은 `RESERVED`·`ALLOCATED`, `SUPPLY_UNAVAILABLE`은 `RESERVED_INBOUND`·`WAITING_INBOUND`, '
        '`INBOUND_PLAN_WAIT_EXPIRED`는 `WAITING_INBOUND_PLAN`, `SHIPMENT_REQUEST_CANCELED`는 `ALLOCATED`·`WAITING_INBOUND`(IC-193 A), `GIFT_REJECTED`·`GIFT_TIMEOUT`·`GIFT_OPTION_CHANGED`·`OPTION_CHANGED`는 결제를 마친 `ALLOCATED`·`WAITING_INBOUND`·`WAITING_INBOUND_PLAN`(옵션 변경을 어느 상태까지 허용할지는 주문 규칙), `ORDER_CANCELED`·`ADMIN_CORRECTION`은 종결 외 모두, `WAREHOUSE_TRANSFER`는 `RESERVED`·`ALLOCATED` (IC-359 A)',
        '해제 사유가 `ADMIN_CORRECTION`이면 `EVENT_KEY_VAL LIKE \'RECON:%\'` (재고 예외를 찾는 길, IC-185 A, IC-228 B. 다른 도메인 이름이 들어가는 접두어는 정책명세 규칙으로 둔다)',
        '해제 사유가 `GIFT_OPTION_CHANGED`, `OPTION_CHANGED`, `WAREHOUSE_TRANSFER`이면 `AFTER_STATUS_CD = \'CLOSED\'` (원래 행을 종결한 뒤 새 확보, 4-9 A, IC-182 A, IC-212 A, 창고 이동 전환 IC-359 A)',
        '`RELATED_STOCK_COMMITMENT_ID <> STOCK_COMMITMENT_ID` (자기 참조 금지, NULL이면 통과, IC-212 A)',
        '해제 사유가 `ADMIN_CORRECTION`이고 `BUCKET_QTY_REDUCED_YN = \'Y\'`이면 `APPROVED_BY_ADMIN_USER_ID` NOT NULL. 관리자 정정이 아니면 NULL (IC-214 A)',
        '`CREATED_BY_TYPE_CD <> \'ADMIN\' OR APPROVED_BY_ADMIN_USER_ID IS NULL OR CAST(APPROVED_BY_ADMIN_USER_ID AS CHAR) <> CREATED_BY` (자기 승인 금지, 문자열 비교라 형 변환 오류 없음, IC-247 A)',
        '해제 사유가 `ADMIN_CORRECTION`이고 해제·전환 전 상태가 `WAITING_INBOUND_PLAN`이 아니면 `CHECKED_BUCKET_QTY`, `OTHER_ACTIVE_COMMITTED_QTY` 둘 다 NOT NULL, 그 밖에는 둘 다 NULL (IC-215 A)',
        '`BUCKET_QTY_REDUCED_YN = \'Y\'`이면 `CHECKED_BUCKET_QTY - OTHER_ACTIVE_COMMITTED_QTY = EVENT_QTY`, `N`이고 두 값이 NOT NULL이면 `CHECKED_BUCKET_QTY = OTHER_ACTIVE_COMMITTED_QTY` (IC-200 A 판정과 숫자 일치, IC-215 A)',
        '해제이면 `AFTER_REMAINING_COMMITTED_QTY = BEFORE_REMAINING_COMMITTED_QTY - EVENT_QTY`, 출고 되돌림이면 `= BEFORE_REMAINING_COMMITTED_QTY + EVENT_QTY`, 그 밖의 유형이면 `BEFORE_REMAINING_COMMITTED_QTY = EVENT_QTY AND AFTER_REMAINING_COMMITTED_QTY = EVENT_QTY` (IC-422 A)',
        '`(AFTER_STATUS_CD = \'CLOSED\') = (AFTER_REMAINING_COMMITTED_QTY = 0)` (종결 ⇔ 남은 0, IC-422 A)',
        '`REVERSED_SHIPMENT_WAYBILL_ID`·`REVERSED_SHIPMENT_REQUEST_ITEM_ID`는 함께 NULL이거나 함께 NOT NULL이고, 값이 있으면 유형이 `SHIPMENT_REVERSAL` (IC-423 A)',
        '`(STOCK_COMMITMENT_EVENT_TYPE_CD = \'INBOUND_PLAN_MOVE\') = (INBOUND_PLAN_MOVE_REASON_CD IS NOT NULL)` (IC-426 A)',
        '유형이 `TO_ON_HAND`이거나 입고 차수 이동 사유가 `INSPECTION_SHORTFALL`·`PRIOR_COMMITMENT_BLOCKED`이거나, 유형이 `RELEASE`이고 해제 사유가 `SUPPLY_UNAVAILABLE`이고 `EVENT_KEY_VAL LIKE \'INSPECT_SHORT:%\'`이면 '
        '`BEFORE_REMAINING_INSPECTED_NORMAL_QTY` NOT NULL (검수 양품 부족 해제 IC-485 A, 다른 해제는 NULL 허용), 유형이 `TO_ON_HAND`·`INBOUND_PLAN_MOVE`·`RELEASE`가 아니면 NULL. 유형이 `TO_ON_HAND`이면 `EVENT_QTY <= BEFORE_REMAINING_INSPECTED_NORMAL_QTY` (IC-427 A)',
        '`(INBOUND_PLAN_MOVE_REASON_CD <=> \'PRIOR_COMMITMENT_BLOCKED\') = (BLOCKING_STOCK_COMMITMENT_ID IS NOT NULL)`, `BLOCKING_STOCK_COMMITMENT_ID <> STOCK_COMMITMENT_ID` (NULL이면 통과, IC-428 A)',
        '`(STOCK_COMMITMENT_EVENT_TYPE_CD = \'EARLY_ON_HAND\') = (BEFORE_EARLY_ALLOCATION_GENERAL_ORDERABLE_QTY IS NOT NULL)`, 값이 있으면 `EVENT_QTY <= BEFORE_EARLY_ALLOCATION_GENERAL_ORDERABLE_QTY` (IC-429 A)'])

# =========================================================== 4. 입고 예정
table(t='INV_INBOUND_PLAN', ko='입고 예정 (품목별 입고 차수)', en='Inbound Plan',
 desc='(판매 상품·사은품·운영자재 현재고 행 중 하나, 입고 차수)마다 1행 (6-1 A, IC-49 C). 대상 현재고 3개 중 정확히 하나를 채운다. 예약 판매 한도와 예정일 고지, 실물이 모자랄 때 기다릴 수 있는지를 판단하는 근거다 (6-2 A, 4-8 B). '
      '창고 간 이동 1건도 도착 창고 행의 입고 예정(유형 창고 이동, 출발 현재고)으로 만든다: 출발 때 출발 창고 행에 창고 이동 출고, 도착 검수 때 도착 창고 행에 창고 이동 입고를 남기고, 이동 중 수량 = 출발 원장 합계 − 도착 원장 합계다 (IC-358 C). 차수 상태와 관계없이 기준 시각까지 출발한 모든 이동을 그 시각까지의 원장으로 세고 도착에는 분실 정리 행도 넣는다 (IC-484 A). 1차에는 창고 이동 유형만 쓰고 생산 입고는 2차다 (IC-363 재확인 A). '
      '생산·소싱 발주가 확정되면 그 트랜잭션이 만들고(IC-531 A, 2차), 1차에는 관리자가 직접 등록한다. 생산 입고 원장이 이 행을 가리켜 원가 경로가 이어진다 (T-5 A, 6-5 A). 예약 판매 확보와 입고 검수 누계는 판매 상품 행에만 쓴다 (CK). '
      '사은품·운영자재 행은 리오더 판정에서 오는 중인 물량을 빼는 데 쓴다 (IC-49 C). '
      '차수를 닫을 때(완료·취소) 원인을 종료 사유로, 미입고 잔량의 처분(취소·다음 차수로 이월·이동 중 분실)과 그 정리를 마친 시각을 따로 남긴다. 접수를 닫은 뒤 분실을 정리하는 창고 이동처럼 종료와 정리 시각이 다를 수 있다 (IC-435 A, IC-436 A).',
 basis='4-8 B, 5-9 A, 6-1 A~6-5 A, 8-3 A, T-3 A, T-5 A, T-9 A, T-10 A, T-11 A, IC-6 A, IC-8 A, IC-49 C, IC-358 C, IC-359 A, IC-363 재확인 A, IC-365 B, IC-366 A, IC-371 A, IC-434 A~IC-436 A, IC-437 B, IC-438 B, IC-439 A, IC-440 B, IC-441 A~IC-448 A, IC-466 B, IC-471 A, IC-473 A, IC-474 A, IC-477 A~IC-479 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (상태로 처리). 완료·취소 + 5년이 지나고 가리키는 확보·원장·확보 해제·전환 이력·안전 재고 변경 이력·재고 예외가 없는 행을 재고 보관 정리 작업 `INV_RETENTION_PURGE`(매일 04:30, 재고 예외·대사 실행 다음 단계)가 나눠서 DELETE한다 (T-3 A, 선행 11, 안전 재고 변경 이력은 IC-415 A, 재고 예외와 작업은 배치 BT-76 A). 다른 입고 예정이 잔량을 넘긴 차수로 가리키는 행은 가리키는 행을 먼저 지운다(복합 자기 FK, IC-437 B). 같은 트랜잭션에서 이 행을 대상으로 한 `SYS_STATUS_HIST` 행도 함께 지운다 (시스템 SY-76 A)',
 part='없음 (T-3 A). 확보·원장이 FK로 가리키는 부모라 파티션을 둘 수 없다 (MY-7 A, 당시 이유는 파티션 제거의 ORA-02266)',
 keep='종료 일시(`CLOSED_AT`) + 5년, 가리키는 확보·원장이 없을 때 (T-3 A)',
 cols=[
 ('식별', [
  ('INBOUND_PLAN_ID','입고 예정 ID','Inbound Plan Unique Identifier',ID,'N','','PK',''),
  cd('INBOUND_PLAN_TYPE_CD','입고 예정 유형 코드','Inbound Plan Type Code',
     desc='생산·구매 입고 / 창고 이동 (IC-358 C). 기본값을 두지 않아 입고 예정을 만드는 경로(생산·소싱 발주 확정, 창고 이동, 사은품·운영자재 구매)마다 유형을 적는다 (IC-371 A). 창고 이동은 판매 상품만이다 (CK).', n=20),
  fk('STOCK_ID','판매 상품 현재고 ID','Stock on Hand Identifier','INV_STOCK','Y','',
     '판매 상품 입고(생산), 창고 이동이면 도착 창고 행. 대상 현재고 3개 중 정확히 하나 (CK, IC-49 C, IC-358 C).'),
  fk('FROM_STOCK_ID','출발 창고 현재고 ID','From Stock on Hand Identifier (Warehouse Transfer)','INV_STOCK','Y','',
     '창고 이동이면 NOT NULL이고 출발 창고 행, 생산·구매 입고이면 NULL (CK, IC-358 C). 판매 상품 현재고와 다른 행이어야 하고(CK), 같은 SKU인지는 `SKU_ID` 복합 FK가 막는다(같은 SKU의 다른 현재고는 다른 창고, IC-366 A). 이동 출고 원장의 복합 FK가 가리키는 키다 (IC-365 B). 예: 부산 니트 L → 이천 니트 L.'),
  ('SKU_ID','SKU ID','SKU Identifier (Sellable Product)',ID,'Y','','복합 FK 2개 (아래 제약 행)',
   '판매 상품 현재고(`STOCK_ID`)가 NOT NULL이면 NOT NULL, 아니면 NULL (CK, IC-366 A). 복합 FK (`STOCK_ID`, `SKU_ID`)와 (`FROM_STOCK_ID`, `SKU_ID`) → 현재고 UK (`STOCK_ID`, `SKU_ID`)로 걸어 '
   '도착·출발 현재고가 같은 SKU임을 DB가 보장한다. 생산 입고에서도 입고 예정의 SKU를 현재고와 맞춘다. 예: 부산 니트 L(현재고 201) → 이천 패딩 M(현재고 105)은 SKU가 달라 막힌다.'),
  fk('FREEBIE_STOCK_ID','사은품 현재고 ID','Free Gift Stock Identifier','INV_FREEBIE_STOCK','Y','',
     '사은품 구매 입고 (IC-49 C).'),
  fk('SUPPLY_STOCK_ID','운영자재 현재고 ID','Operating Supply Stock Identifier','INV_SUPPLY_STOCK','Y','',
     '포장재·수선 부자재 구매 입고 (IC-49 C).'),
  ('INBOUND_ROUND_SN','입고 차수','Inbound Round Number','INT','N','','CK (>= 1)',
   '같은 대상 현재고 행 안에서 1부터 매긴다. 대상마다 UK (대상 ID, 차수) (IC-399 A). WMS의 입고 차수(로트, 1-4 A)와는 다른 번호이고 맞추지 않는다. 창고 입고 지시와는 `PLANNED_RECEIPT_ID`로 잇는다 (IC-447 A, IC-535 A).'),
  fk('PURCHASE_ORDER_LINE_ID','발주 라인 ID','Purchase Order Line Identifier','SCM_PURCHASE_ORDER_LINE','Y','',
      '생산·소싱 발주 확정 트랜잭션이 만들면 채운다 (6-1 A, 생산·소싱 WC-223 A). 관리자가 직접 등록하거나 창고 이동이면 NULL (창고 이동은 CK, IC-358 C). '
      '발주 라인 `SCM_PURCHASE_ORDER_LINE`(생산·소싱, 4차)을 가리키고, 부모가 4차라 FK 제약은 4차에 건다 (1차-6 A, IC-530 A, 차수-8 A). 매입 단가는 이 경로로 생산·소싱 입고 원가에서 읽는다 (6-5 A, 생산·소싱 WC-236 A). 예: 발주 라인 9002(코트 블랙 M 300장)의 1차 200장·2차 100장 두 행이 같은 값.'),
  ref('PLANNED_RECEIPT_ID','입고 지시 작업 ID','Planned Warehouse Receipt Identifier',
      desc='창고가 도착 전에 입고 지시로 먼저 만든 대기 상태 입고 작업 `SCM_RECEIPT`(4차)의 ID (IC-447 A, 창고 WC-144 A, IC-535 A, 전 이름 `WMS_INBOUND_ORDER_ID`). 첫 지시만 적고, 나눠 도착한 다음 입고 작업은 입고 줄 `SCM_RECEIPT_LINE` → 입고 예정 FK로 찾는다. 창고 이동처럼 지시 없이 생기는 차수는 NULL. '
           '재고 입고 차수 번호는 창고 번호와 맞추지 않는다(확인 사항 "입고 차수 번호"를 닫음). 값 참조이고 FK는 걸지 않는다(입고 작업은 60개월 뒤 지워짐, 창고 WC-193 A). 예: 발주 라인 9002의 2차 50장 → 입고 작업 RC261218-0004의 ID.'),
 ]),
 ('상태', [
  cd('INBOUND_PLAN_STATUS_CD','입고 예정 상태 코드','Inbound Plan Status Code',desc='예정, 일부 입고, 완료, 취소 (6-1 A).'),
  cd('INBOUND_PLAN_CLOSE_REASON_CD','입고 차수 종료 사유 코드','Inbound Round Close Reason Code','Y',
     desc='완료·취소로 닫은 원인 (IC-435 A). 완료·취소이면 NOT NULL, 아니면 NULL (CK). 잔량을 취소했는지 넘겼는지(처분)는 잔량 정리 수량이 맡는다 (IC-436 A). '
          '상태·수량 조합은 CK: 취소는 계획 철회·기타, 완료는 나머지. 전량 입고는 입고 = 예정, 계획 철회는 입고 0, 공급 수량 부족은 생산·구매 입고, 이동 도착 차이는 창고 이동만. 예: 부산 → 이천 5장 중 4장 도착으로 완료 → 이동 도착 차이.'),
 ]),
 ('일정', [
  ('PLANNED_DT','현재 입고 예정일','Current Planned Inbound Date','DATE','N','','',
   '고객 고지와 출고 기한 판단에 쓰는 날짜. 밀리면 고치고, 배정된 확보 전부에 지연 통지를 한다 (5-9 A).'),
  ('INITIAL_PLANNED_DT','최초 입고 예정일','First Planned Inbound Date','DATE','N','','',
   '처음 등록한 예정일. 고치지 않는다. 지연 일수 = 현재 − 최초 (T-9 A, 배송 DC-56 A와 같은 방식).'),
  cd('DELAY_REASON_CD','입고 지연 사유 코드','Inbound Delay Reason Code','Y',
     desc='마지막 예정일 변경의 사유 (T-9 A). 현재 예정일이 최초보다 늦으면 NOT NULL (CK). 중간 변경 경로는 관리자 작업 로그로 본다.'),
  ('LAST_PLANNED_DT_CHANGED_AT','마지막 입고 예정일 변경 일시','Last Planned Inbound Date Changed At',TS,'Y','','',
   '현재 예정일을 실제로 바꿀 때마다 그 시각으로 고친다. 바꾼 적 없으면 NULL (IC-441 A). 예정일이 최초값으로 돌아와도 바뀐 적이 있음을 알고 작업 로그(T-9 A)를 찾는다. '
   '예: 12/20 → 12/27 → 12/20이면 현재 = 최초이고 마지막 변경 시각이 남는다(그 사이 지연 통지 2번, 5-9 A). 공급처가 예정일을 확답한 일시와 다음 확인 예정은 생산·소싱 납기 확인 기록 `SCM_DELIVERY_CONFIRMATION`이 갖고, 납기 변경 트랜잭션이 이 행의 현재 예정일·지연 사유·마지막 변경 일시를 함께 고친다 (생산·소싱 WC-225 A, IC-531 A).'),
  ('TRANSFER_ARRIVAL_DUE_AT','창고 이동 도착 확인 기한 일시','Warehouse Transfer Arrival Due At',TS,'Y','','',
   '창고 이동이 출발하는 트랜잭션에서 출발 일시 + 공통코드 정책값 `STOCK_POLICY.TRANSFER_ARRIVAL_DUE_HOURS`(시간)으로 채운다 (IC-438 B). 생산·구매 입고이면 NULL (CK). 출발 전 NULL·출발 뒤 NOT NULL과 기한 > 출발 일시는 애플리케이션 검사(출발 일시는 이동 출고 원장 '
   '`TRANSFER_OUT:{입고 예정 ID}:{현재고 ID}`의 시각, 행에 두지 않음). 기한이 지나도 입고 수량이 0이면 감시 신호. 예: 11/21 10:00 부산 출발, 기한 11/21 18:00 → 18시가 지나면 그날 저녁 운송사 확인.'),
 ]),
 ('수량', [
  qty('PLANNED_QTY','현재 입고 예정 수량','Planned Quantity','현재 예정 수량. 생산·소싱 발주 변경과 다른 차수의 잔량 이월로 바뀐다(발주 라인 수량 = 입고 예정 합계 + 취소, 생산·소싱 WC-224 A). 예정보다 많이 받으려면 받기 전에 관리자가 이 값을 늘린다(초과분 수락은 매입 수량 변경, 원래 값은 최초 예정 수량, 받지 않을 초과분은 공장 반송으로 생산·소싱 `UNRECEIVED_RETURN`, WC-226 A). '
      '입고 수량 ≤ 예정 (CK, IC-444 A). 예: 100장 예정에 103장이 오면 예정을 103으로 늘린 뒤 받는다.',d='',ck='CK (>= 1)'),
  qty('INITIAL_PLANNED_QTY','최초 입고 예정 수량','Initial Planned Inbound Quantity',
      '만들 때 예정 수량과 같은 값을 넣고 고치지 않는다 (IC-434 A, T-9 A 최초 예정일과 같은 방식). 공장 납품 충족률과 감소량(최초 − 현재)을 본다. 중간 경로는 작업 로그. 예: 100장 등록 → 공장 원단 부족으로 80장 → 최초 100, 현재 80, 입고 70.',d='',ck='CK (>= 1)'),
  qty('RECEIVED_QTY','입고 수량','Received Quantity','도착 때 늘린다 (6-3 B, 생산 입고 원장과 같은 트랜잭션). 입고 계열 원장을 정정·재기록하면 같은 트랜잭션에서 순차이를 반영한다(검수 누계도, IC-474 A). 창고 이동이면 출발 수량 − 분실 확정 수량을 넘지 못한다 (CK, IC-466 B).'),
  qty('TRANSFER_SHIPPED_QTY','창고 이동 출발 수량 (캐시)','Warehouse Transfer Shipped Quantity',
      '창고 이동에서 출발 창고가 실제로 내보낸 수량 (IC-466 B). 창고 이동 출고 원장(`TRANSFER_INBOUND_PLAN_ID`가 이 행, 정정 행 포함)의 합계를 같은 트랜잭션에서 고친 캐시다: 출발과 출발 정정 트랜잭션이 이 행을 잠그고 늘리거나 줄인다(출발은 도착 확인 기한도 이 행에 넣음, IC-438 B). 생산·구매 입고는 0 (CK). '
      '도착 트랜잭션은 이 행을 잠근 뒤 입고를 늘려, 입고 + 분실 확정 ≤ 출발 수량 CK가 원장·현재고·확보를 고치기 전에 초과 입고를 막는다. 정리하면 입고 + 분실 = 출발 수량, 취소 = 예정 − 출발 수량 (CK). 원장 합계와 같은지는 내부 대사 ⑥이 본다. '
      '예: 니트 10장 이동에 부산 8장 출발 → 8. 이천에서 9장을 넣으면 9 > 8이라 막힌다.'),
  qty('COMMITTED_QTY','확보 수량','Committed Quantity',
      '판매 상품 행만 쓴다(사은품·운영자재 행은 0, CK). 이 차수에 배정된 진행 중 확보(`INBOUND_PLAN_ID`가 이 행)의 남은 수량(확보 − 출고 − 해제) 합계 (6-2 A, 내부 대사 ③, IC-9 A). 현재고처럼 증감 UPDATE 한 문장으로만 바꾼다. '
      '새 예약 판매 한도는 GREATEST(LEAST(COALESCE(예약 판매 허용 수량, 예정), 예정) − 입고 − 확보, 0)이고(IC-443 A, 허용 수량이 NULL이면 IC-8 A 식과 같음) 차수 신규 예약 중지가 있으면 0이며, 애플리케이션이 차수 행을 잠그고 검사한다(IC-442 A). 도착했지만 검수 전인 수량은 기존 확보만 받치고 새 예약에는 열지 않는다 (IC-8 A). 창고 이동은 출발 수량 − 분실 − 검수 누계를 넘지 못한다 (CK, IC-473 A). 검수 양품이 이동 확보보다 적으면 검수 마감 트랜잭션에서 출고 기한이 이른 순으로 줄 세워 넘는 확보를 뒤에서부터 공급 곤란 해제한 뒤 남은 확보를 실물 전환하고 차수를 닫는다 (IC-471 A).'),
  qty('INSPECTED_NORMAL_QTY','검수 양품 수량 누계','Inspected Normal Quantity (Cumulative)',
      '판매 상품 행만 쓴다(사은품·운영자재는 구매 입고에 검수 단계가 없어 0) [확인 필요]. 입고 검수 원장과 같은 트랜잭션에서 늘린다 (IC-6 A). 차수별 불량률, 업체 반품·매입 차감(생산·소싱 업체 반품·차감 `SCM_VENDOR_RETURN` WC-228 A, 매입 원장 차감 행 WC-243 A)의 근거. 원장(입고 검수, 이 차수)의 정상 증감 합계와 같다.'),
  qty('INSPECTED_DEFECTIVE_QTY','검수 불량 수량 누계','Inspected Defective Quantity (Cumulative)',
      '입고 검수 원장과 같은 트랜잭션에서 늘린다 (IC-6 A). 입고 − 양품 − 불량 = 아직 검수하지 않은 수량.'),
 ]),
 ('종료', [
  ('CLOSED_AT','종료 일시','Closed At (Completed / Canceled)',TS,'Y','','',
   '상태가 완료·취소이면 NOT NULL, 아니면 NULL (CK). 보존 기간의 기산점 (T-3 A). 미입고 잔량 정리는 이 뒤에 따로 마칠 수 있다(`QTY_SETTLED_AT`, IC-436 A).'),
  qty('UNRECEIVED_CANCELED_QTY','미입고 취소 수량','Canceled Unreceived Quantity',
      '잔량 정리 때 받지 않기로 한 수량 (IC-436 A). 정리 전 NULL. 예정보다 적게 출발한 창고 이동 수량도 여기에 넣는다. 계획 철회 취소면 예정 전체. 예: 100장 예정·70장 입고에서 20장 이월, 10장 취소 → 10.',d='',null='Y'),
  qty('ROLLED_OVER_QTY','미입고 이월 수량','Unreceived Quantity Rolled Over to Next Round',
      '잔량 정리 때 다음 차수로 넘긴 수량 (IC-436 A). 정리 전 NULL. 받은 차수의 예정 수량을 같은 수량만큼 늘리는 것과 같은 트랜잭션이고, 재시도로 두 번 더하지 않게 이 행을 잠그고 NULL일 때만 채운다. '
      '창고 이동과 사은품·운영자재 행은 0 (CK, IC-437 B). 1차 창고 이동은 늘 0.',d='',null='Y'),
  qty('TRANSFER_LOST_QTY','이동 중 분실 확정 수량','Confirmed In-Transit Lost Quantity',
      '창고 이동에서 출발했지만 도착하지 않아 분실로 정리한 수량 (IC-436 A, IC-362 B). 정리 전 NULL, 생산·구매 입고는 0 (CK). 분실 정리 원장(`TRANSFER_IN:EXC:{재고 예외 ID}:{현재고 ID}`) 합계와 같은지, 입고 + 이 값 ≤ 출발 수량은 CK, 정리하면 같다 (IC-466 B). '
      '분실 정리 행은 입고·검수 누계를 고치지 않는다. 예: 부산 5장 출발, 이천 4장 도착 → 1.',d='',null='Y'),
  ('QTY_SETTLED_AT','잔량 정리 완료 일시','Inbound Round Quantity Settled At',TS,'Y','','',
   '미입고 잔량의 처분(취소·이월·분실)과 원장 대조를 마친 시각 (IC-436 A). 차이를 조사 중이면 NULL. 수량 3개와 함께 채우거나 비우고, 종료 일시 이후이며, 정리하면 예정 − 입고 = 취소 + 이월 + 분실이다 (CK). '
   '차이 없이 닫으면 종료 일시와 같은 시각. 예: 11/22 15:00 4장 도착으로 완료, 11/23 11:00 분실 1장 정리.'),
  ('ROLLED_TO_INBOUND_PLAN_ID','이월 대상 입고 예정 ID','Inbound Plan Identifier Remainder Rolled To',ID,'Y','','복합 FK (아래 제약 행)',
   '이월 수량이 1 이상이면 NOT NULL, 0이거나 정리 전이면 NULL (CK, IC-437 B). 복합 자기 FK (`ROLLED_TO_INBOUND_PLAN_ID`, `STOCK_ID`) → 이 테이블 UK (`INBOUND_PLAN_ID`, `STOCK_ID`)로 같은 현재고(같은 SKU·창고)의 차수만 가리킨다(IC-199 A의 UK를 다시 씀). '
   '사은품·운영자재 행은 이월하지 않는다(남으면 취소 + 새 차수). 자기 행이 아닌지와 받은 차수 번호가 더 큰지는 애플리케이션 검사 + 매일 검증(MySQL은 `AUTO_INCREMENT` 컬럼을 CHECK에 쓸 수 없다). 한 차수의 잔량을 여러 차수로 나누지 않는다. 예: 니트 L 2차(501) 잔량 20 → 3차(502).'),
 ]),
 ('도착·검수 시각', [
  ('FIRST_RECEIVED_AT','최초 도착 일시','First Received At',TS,'Y','','',
   '처음 도착(입고 수량을 처음 늘린) 시각. 생산 입고·이동 입고·구매 입고 원장과 같은 트랜잭션 (IC-439 A). 입고 0이면 NULL, 1 이상이면 NOT NULL (CK). 원장 시각과 같은지 매일 검증. 공장 첫 납품이 예정일을 지켰는지 본다.'),
  ('LAST_RECEIVED_AT','마지막 도착 일시','Last Received At',TS,'Y','','',
   '도착할 때마다 고친다 (IC-439 A). 첫 도착 ≤ 마지막 (CK). 분실 정리 행은 도착이 아니라 고치지 않는다. 예: 12/10 60장, 12/12 40장 → 첫 12/10, 마지막 12/12.'),
  ('INSPECTION_COMPLETED_AT','검수 완료 일시','Inspection Completed At',TS,'Y','','',
   '도착분 검수를 다 끝낸(입고 = 양품 + 불량이 된) 시각 (IC-439 A). 새로 도착하면 NULL로 돌린다. 값이 있으면 입고 ≥ 1이고 입고 = 양품 + 불량 (CK)이라 검수 단계가 없는 사은품·운영자재 행은 늘 NULL. '
   '창고 이동은 도착 검수 때 이동 입고 원장을 한 번에 남겨 마지막 도착 시각과 같다. 검수 완료 목표 시각은 WMS 입고 검수 작업에 둔다 (IC-440 B).'),
 ]),
 ('예약 판매', [
  qty('PREORDER_OPEN_QTY','예약 판매 허용 수량','Preorder Open Quantity',
      '예정 수량 중 예약 판매에 여는 수량 (IC-443 A). NULL이면 예정 전체. 판매 상품의 생산 입고 행만 (CK). 새 예약 한도 = GREATEST(LEAST(COALESCE(이 값, 예정), 예정) − 입고 − 확보, 0)이고 예약 트랜잭션에서 차수 행을 잠그고 애플리케이션이 검사한다. '
      '예: 예정 100, 허용 85 → 85장까지 예약, 15장은 검수 뒤 일반 판매. 예정이 80으로 줄면 LEAST로 80.',d='',null='Y'),
  ('PREORDER_SUSPENDED_AT','예약 접수 중지 일시','Inbound Round New Preorder Suspended At',TS,'Y','','',
   '이 차수에만 새 예약을 막은 시각 (IC-442 A). 다시 열면 NULL. 사유와 함께 채우거나 비우고, 판매 상품의 생산 입고 행만이다 (CK). 새 예약 배정은 차수 행을 잠근 뒤 상품 컬러·SKU 중지(상품 PC-130 A, PC-141 A)와 이 값을 모두 확인하고 막힌 차수는 건너뛴다. '
   '이미 잡힌 확보는 그대로. 중지·재개 이력은 `SYS_STATUS_HIST`. 예: 니트 L 2차(12/20, 납기 불확실)만 막고 새 예약은 3차(1/10)에 배정.'),
  cd('PREORDER_SUSPENSION_REASON_CD','예약 접수 중지 사유 코드','Inbound Round New Preorder Suspend Reason Code','Y',
     desc='상품 그룹 `PREORDER_SUSPENSION_REASON`(입고 지연, 품질 확인 중, 기타)을 다시 쓴다 (IC-442 A). 중지 일시와 함께 채우거나 비운다 (CK).'),
 ]),
 ('담당·행 버전', [
  adm('OWNER_ADMIN_USER_ID','담당 관리자 ID','Owner Administrator Identifier',desc='이 차수를 맡은 관리자 (IC-446 A, 보류 건 IC-304 A와 같은 방식). 관리자가 등록하면 등록 때, 생산·소싱 발주 확정이 자동 등록하면 배정 전 NULL (IC-531 A). 배정 일시와 짝 (CK). 인계 이력은 작업 로그. '
      '예: 부산 → 이천 이동의 분실 조사는 물류 담당, 니트 L 2차 생산 입고 지연은 MD. ' + ADM),
  ('OWNER_ASSIGNED_AT','담당 배정 일시','Owner Assigned At',TS,'Y','','','담당을 배정하거나 바꾼 시각. 담당과 함께 채우거나 비운다 (CK, IC-446 A).'),
  ('ROW_VER','행 버전','Row Version','BIGINT','N','0','CK (>= 0)',
   '상태와 관리자 화면이 고치는 컬럼(예정일·예정 수량·지연 사유, 종료 사유, 잔량 정리, 예약 중지, 허용 수량, 담당, 도착 기한)을 바꿀 때 1 올린다. 입고·확보·검수 누계의 증감 UPDATE는 올리지 않는다 (IC-445 A). '
   '관리자 저장은 `WHERE ROW_VER = 읽은 값`이고 같은 트랜잭션에서 수량 조건을 다시 확인한다. 예: 취소 화면을 열어 둔 사이 20장이 도착해 일부 입고가 되면(상태 변경으로 버전이 오름) 저장이 0건.'),
 ]),
 ],
 idx=['UK 3개: (`STOCK_ID`, `INBOUND_ROUND_SN`), (`FREEBIE_STOCK_ID`, `INBOUND_ROUND_SN`), (`SUPPLY_STOCK_ID`, `INBOUND_ROUND_SN`) (일반 복합 UK. 한 행에는 대상 ID 하나만 있고 MySQL은 NULL이 든 행을 UK 비교에서 빼므로 다른 대상의 행끼리 막지 않는다. IC-399 A, IC-49 C의 함수 기반 UK에서 바뀜, MY-8 A)',
      'UK (`INBOUND_PLAN_ID`, `STOCK_ID`): 판매 상품 확보와 수불 원장의 복합 FK가 가리키는 키. 입고 예정 ID가 PK라 중복은 생기지 않고, 다른 SKU의 입고 예정에 걸거나 근거로 적는 것을 DB가 막는다 (IC-199 A)',
      'UK (`INBOUND_PLAN_ID`, `FROM_STOCK_ID`): 수불 원장 이동 출고의 복합 FK (`TRANSFER_INBOUND_PLAN_ID`, `STOCK_ID`)가 가리키는 키 (IC-365 B). 생산 입고 행은 `FROM_STOCK_ID`가 NULL이라 UK 검사에서 빠진다',
      '복합 FK (`STOCK_ID`, `SKU_ID`) → `INV_STOCK` UK (`STOCK_ID`, `SKU_ID`), 복합 FK (`FROM_STOCK_ID`, `SKU_ID`) → 같은 UK (도착·출발 현재고가 같은 SKU, IC-366 A). 어느 한 컬럼이 NULL이면 검사하지 않는다',
      'IX `FREEBIE_STOCK_ID`, `SUPPLY_STOCK_ID`, `FROM_STOCK_ID` (FK). 복합 FK (`STOCK_ID`, `SKU_ID`)·(`FROM_STOCK_ID`, `SKU_ID`)는 MySQL이 FK 컬럼을 앞에 둔 인덱스를 요구해 IX (`STOCK_ID`, `SKU_ID`)·(`FROM_STOCK_ID`, `SKU_ID`)를 둔다 (FK를 만들 때 없으면 MySQL이 저절로 만든다)',
      'IX `PURCHASE_ORDER_LINE_ID` (FK, 제약 2차, IC-530 A)',
      '복합 자기 FK (`ROLLED_TO_INBOUND_PLAN_ID`, `STOCK_ID`) → 이 테이블 UK (`INBOUND_PLAN_ID`, `STOCK_ID`): 잔량을 같은 현재고의 차수로만 넘김 (IC-437 B). 어느 한 컬럼이 NULL이면 검사하지 않는다. MySQL이 요구하는 FK 인덱스 IX (`ROLLED_TO_INBOUND_PLAN_ID`, `STOCK_ID`)를 둔다',
      'IX `PLANNED_RECEIPT_ID` (값 참조, IC-447 A, 이름은 IC-535 A)', 'IX `OWNER_ADMIN_USER_ID` (FK, 담당자별 미결 목록, IC-446 A, IC-513 A)',
      'IX (`INBOUND_PLAN_STATUS_CD`, `PLANNED_DT`) (예정일 지난 미입고 감시, 신호 4)'],
 check=['대상 3개(`STOCK_ID`, `FREEBIE_STOCK_ID`, `SUPPLY_STOCK_ID`) 중 정확히 하나만 NOT NULL (IC-49 C)',
        '`STOCK_ID`가 NULL이면 `COMMITTED_QTY`, `INSPECTED_NORMAL_QTY`, `INSPECTED_DEFECTIVE_QTY`가 0 (예약 판매·입고 검수는 판매 상품만, IC-49 C)',
        '창고 이동이면 `STOCK_ID`, `FROM_STOCK_ID` NOT NULL, `STOCK_ID <> FROM_STOCK_ID`, `PURCHASE_ORDER_LINE_ID` NULL. 생산·구매 입고이면 `FROM_STOCK_ID` NULL (IC-358 C, IC-366 A)',
        '`STOCK_ID`가 NOT NULL이면 `SKU_ID` NOT NULL, NULL이면 `SKU_ID` NULL (IC-366 A)',
        '창고 이동이면 `COMMITTED_QTY <= GREATEST(TRANSFER_SHIPPED_QTY - COALESCE(TRANSFER_LOST_QTY, 0) - INSPECTED_NORMAL_QTY - INSPECTED_DEFECTIVE_QTY, 0)` (이동 확보는 실제로 실린 수량까지, 출발 트랜잭션은 출발 수량까지만 확보를 넘김, IC-473 A)',
        '`COMMITTED_QTY <= GREATEST(PLANNED_QTY - INSPECTED_NORMAL_QTY - INSPECTED_DEFECTIVE_QTY, 0)` (6-2 A, IC-8 A). 검수 양품이 확보보다 적으면 남는 확보는 5-9 A로 다음 차수에 옮기거나 해제한 뒤 검수 누계를 늘린다',
        '`PLANNED_DT > INITIAL_PLANNED_DT`이면 `DELAY_REASON_CD` NOT NULL (T-9 A)',
        '`INSPECTED_NORMAL_QTY + INSPECTED_DEFECTIVE_QTY <= RECEIVED_QTY` (IC-6 A)',
        '완료·취소이면 `CLOSED_AT` NOT NULL, 아니면 NULL. 취소·완료이면 `COMMITTED_QTY = 0` (배정된 확보를 다음 차수로 옮기거나 해제한 뒤, 5-9 A)',
        '창고 이동이 아니면 `TRANSFER_SHIPPED_QTY = 0`. 창고 이동이면 `TRANSFER_SHIPPED_QTY <= PLANNED_QTY`이고 `RECEIVED_QTY + COALESCE(TRANSFER_LOST_QTY, 0) <= TRANSFER_SHIPPED_QTY` (실제 출발보다 많이 입고하지 못함, 분실 정리 전 NULL은 0으로 봄, IC-466 B)',
        '창고 이동이고 `QTY_SETTLED_AT`이 NOT NULL이면 `RECEIVED_QTY + TRANSFER_LOST_QTY = TRANSFER_SHIPPED_QTY`이고 `UNRECEIVED_CANCELED_QTY = PLANNED_QTY - TRANSFER_SHIPPED_QTY` (출발하지 않은 수량만 취소, 정리 전 NULL은 통과, IC-466 B)',
        '`RECEIVED_QTY <= PLANNED_QTY`: 초과분은 받기 전에 예정 수량을 늘린다 (IC-444 A, 확인 사항 "예정보다 많은 입고"를 닫음)',
        '완료·취소이면 `INBOUND_PLAN_CLOSE_REASON_CD` NOT NULL, 아니면 NULL. 취소이면 사유 `PLAN_REVOKED`·`OTHER`, 완료이면 그 밖. `FULL_RECEIPT`이면 생산·구매 입고는 `RECEIVED_QTY = PLANNED_QTY`, 창고 이동은 `RECEIVED_QTY = TRANSFER_SHIPPED_QTY`, `PLAN_REVOKED`이면 `RECEIVED_QTY = 0`, `SUPPLY_SHORTAGE`는 생산·구매 입고, `TRANSFER_SHORTAGE`는 창고 이동이고 `RECEIVED_QTY < TRANSFER_SHIPPED_QTY` (사유가 NULL이면 조합 검사는 통과, IC-435 A, 창고 이동은 출발 수량 기준 IC-477 A)',
        '잔량 정리 4개(`UNRECEIVED_CANCELED_QTY`, `ROLLED_OVER_QTY`, `TRANSFER_LOST_QTY`, `QTY_SETTLED_AT`)는 모두 NULL이거나 모두 NOT NULL. `QTY_SETTLED_AT`이 NOT NULL이면 `CLOSED_AT IS NOT NULL AND QTY_SETTLED_AT >= CLOSED_AT AND PLANNED_QTY - RECEIVED_QTY = UNRECEIVED_CANCELED_QTY + ROLLED_OVER_QTY + TRANSFER_LOST_QTY`. 생산·구매 입고이면 분실 0, 창고 이동이면 이월 0 (정리 전 NULL은 통과, IC-436 A)',
        '`ROLLED_OVER_QTY > 0`이면 `ROLLED_TO_INBOUND_PLAN_ID` NOT NULL, 아니면(0·NULL) NULL. `STOCK_ID`가 NULL(사은품·운영자재)이면 `ROLLED_OVER_QTY`는 0 또는 NULL (IC-437 B)',
        '생산·구매 입고이면 `TRANSFER_ARRIVAL_DUE_AT` NULL (IC-438 B)',
        '`RECEIVED_QTY = 0`이면 `FIRST_RECEIVED_AT`·`LAST_RECEIVED_AT` NULL, 1 이상이면 둘 다 NOT NULL이고 `FIRST_RECEIVED_AT <= LAST_RECEIVED_AT`. `INSPECTION_COMPLETED_AT`이 NOT NULL이면 `RECEIVED_QTY >= 1 AND RECEIVED_QTY = INSPECTED_NORMAL_QTY + INSPECTED_DEFECTIVE_QTY` (NULL이면 통과, IC-439 A)',
        '`PREORDER_SUSPENDED_AT`과 `PREORDER_SUSPENSION_REASON_CD`는 둘 다 NULL이거나 둘 다 NOT NULL. NOT NULL이면 `STOCK_ID` NOT NULL이고 생산·구매 입고 (IC-442 A)',
        '`PREORDER_OPEN_QTY`가 NOT NULL이면 `STOCK_ID` NOT NULL이고 생산·구매 입고 (NULL이면 통과, IC-443 A)',
        '`OWNER_ADMIN_USER_ID`와 `OWNER_ASSIGNED_AT`은 둘 다 NULL이거나 둘 다 NOT NULL (IC-446 A)'])

# =========================================================== 5. 재고 스냅샷
table(t='INV_STOCK_SNAPSHOT', ko='재고 스냅샷 (판매 상품 일별·월말 수량)', en='Stock Snapshot',
 desc='매일 마감 시각에 그날 원장 변화가 있었거나 수량이 바뀐(현재고 `STOCK_QUANTITY_CHANGED_AT`이 그날 0시 이후, 다음 날 포함) 행만, 월말에는 모든 행을 남긴다 (8-1 A, IC-14 A, IC-24 A, IC-78 A). '
      '배치가 마감 시각보다 늦게 돌면 실물 4개는 읽은 값에서 마감 시각 이후 원장(업무 일자가 다음 날인 행)을 빼서 마감 시각 값으로 되돌리고, 예약·할당·안전 재고는 읽은 시점 값을 남기며 읽은 시각을 `CAPTURED_AT`에 둔다 (IC-78 A). 예약·할당·안전 재고만 바뀐 날도 남고, 등급·기준만 바뀐 날은 남지 않는다. 그 달의 사유별 누계 수불을 함께 남겨 월말 행이 10년짜리 월 수불부가 된다 (IC-7 A). 특정 날짜 수량은 그 날 이전의 가장 가까운 스냅샷 + 그 사이 원장(업무 일자)으로 계산하며, 원장이 실물만 담으므로 실물 4개에만 해당한다 (IC-80 A). '
      '늦게 돈 행은 실물(마감 시각)과 예약·할당·안전 재고(`CAPTURED_AT`)의 시점이 달라 이 행에서 판매 가능을 계산하지 않는다. 예: 자정 정상 10·예약 8, 00:05 정상 15·예약 12이면 행에는 정상 10, 예약 12가 남는다 (IC-80 A). '
      '월 마감을 수정하면 그 달 이후 스냅샷의 실물 4개와 월 누계 6개(IC-380 A)만 원장으로 다시 계산해 고치고, 예약·할당·안전 재고는 당시 값을 둔다. 그 뒤 내부 대사 ①④를 그 달부터 다시 돌린다 (8-2 C, IC-15 A). '
      '그래서 스냅샷에는 판매 가능 CHECK를 두지 않는다(정정한 실물이 당시 예약보다 적을 수 있다). MySQL Event Scheduler 저장 프로시저가 만든다 (선행 11, MY-12 A). 사은품·운영자재는 월말 스냅샷 테이블을 따로 둔다 (IC-47 B).',
 basis='8-1 A, 8-2 C, 8-3 A, 8-6 C, T-10 A, T-11 A, IC-7 A, IC-14 A, IC-15 A, IC-24 A, IC-78 A, IC-292 A',
 pk='복합 PK (`STOCK_SNAPSHOT_ID` `AUTO_INCREMENT`, `SNAPSHOT_DT`): MySQL은 파티션 키가 PK에 들어가야 한다 (IC-405 A)', cache='-',
 delete='일 스냅샷: 5년이 지난 파티션에서 월말이 아닌 행을 나눠서 DELETE. 월말 스냅샷: 그 달 월 마감 행의 결산 확정 일시 + 10년이 지나면 파티션 제거하고, 결산 확정하지 않은 달은 지우지 않는다 (8-6 C, IC-292 A). 마감 수정한 달의 다시 계산은 행을 지우지 않고 실물·월 누계 컬럼만 갱신한다 (IC-15 A)',
 part='스냅샷 일자(`SNAPSHOT_DT`) 월 `RANGE COLUMNS` 파티션 (8-6 C, IC-404 A). MySQL Event Scheduler가 매월 3개월 앞 파티션을 만들고 `MAXVALUE` 파티션을 안전망으로 둔다 (IC-405 A, 회원 C-237 A와 같음). 아무도 가리키지 않는 이력이라 파티션을 유지하고, 현재고 FK는 걸지 않는다 (MY-7 A)',
 keep='일 스냅샷 5년, 월말 스냅샷은 그 달 월 마감 행의 결산 확정 일시(`FINALIZED_AT`) + 10년 (IC-292 A, 상법 33조 2항의 장부 폐쇄일 기산). 결산 확정하지 않은 달은 지우지 않는다 (8-6 C, 기말 재고 수량은 장부 성격) [확인 필요: 세무·회계, 월말 스냅샷이 상법 33조 상업장부에 해당하는지]',
 cols=[
 ('식별', [
  ('STOCK_SNAPSHOT_ID','재고 스냅샷 고유 식별 번호','Stock Snapshot Unique Identifier',ID,'N','','PK',''),
  ('STOCK_ID','현재고 식별 번호','Stock on Hand Identifier',ID,'N','','FK 없음 (UK 앞자리)','현재고 행. MySQL 파티션 테이블이라 FK를 걸지 않는다 (IC-404 A, MY-7 A). 스냅샷 배치가 현재고에서 읽어 만들어 없는 ID가 들어가지 않고, 매일 검증 배치가 확인한다. 현재고 행은 지우지 않는다 (T-4 A).'),
  ('SNAPSHOT_DT','스냅샷 일자','Snapshot Date','DATE','N','','PK2, 파티션 키','마감 시각 기준 하루 (마감 시각은 공통코드 정책값 `STOCK_POLICY.DAILY_CLOSING_TIME`). (`STOCK_ID`, `SNAPSHOT_DT`) UK. 파티션 키라 PK에 들어간다 (IC-405 A).'),
  yn('MONTH_END_YN','월말 스냅샷 여부','Month-End Snapshot Flag','N','Y면 모든 현재고 행을 남긴 월말 행이고 결산 확정 + 10년 보존한다 (8-6 C, IC-292 A).'),
  ('CAPTURED_AT','읽은 일시','Captured At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '배치가 현재고를 실제로 읽은 시각 (IC-78 A). 예약·할당·안전 재고는 이 시각의 값이다. 예: 마감 0시, 배치 00:05이면 00:05. 실물 4개는 원장으로 마감 시각 값으로 되돌려 이 값과 상관없다.'),
 ]),
 ('실물 수량', [
  qty('NORMAL_QTY','정상 수량','Normal Quantity'),
  qty('INSPECTION_PENDING_QTY','검수 대기 수량','Inspection Pending Quantity'),
  qty('DEFECTIVE_QTY','불량 수량','Defective Quantity'),
  qty('HOLD_QTY','보류 수량','Hold Quantity'),
 ]),
 ('확보 수량', [
  qty('RESERVED_QTY','예약 수량','Reserved Quantity'),
  qty('ALLOCATED_QTY','할당 수량','Allocated Quantity'),
 ]),
 ('안전 재고', [
  qty('SAFETY_STOCK_QTY','안전 재고 수량','Safety Stock Quantity','그날의 안전 재고 (8-1 A).'),
 ]),
 ('월 누계 수불', [
  qty('MTD_INBOUND_QTY','월 누계 입고 수량','Month-to-Date Inbound Quantity',
      '그 달 1일부터 스냅샷 일자까지 생산 입고·반품 입고·고객 직접 반품 입고·반송 입고·기초 재고 합계 (IC-7 A, IC-84 A, IC-94 A, IC-107 A). 기초 재고는 1차에 입고 대신 쓰는 경로라 입고로 센다. 월말 행에서는 그 달 전체 합계라 10년 보존되는 월 수불부가 된다. 정정 행은 원래 사유에 넣어 순액이다.'),
  qty('MTD_OUTBOUND_QTY','월 누계 출고 수량','Month-to-Date Outbound Quantity','판매·재발송·비주문 출고로 나간 수 (양수로 적음, IC-7 A).'),
  qty('MTD_DISPOSAL_QTY','월 누계 처분 수량','Month-to-Date Disposal Quantity','폐기·업체 반품·일괄 매각으로 나간 수 (양수로 적음, IC-7 A).'),
  ('MTD_ADJUST_QTY','월 누계 조정 수량','Month-to-Date Adjustment Quantity',QTY,'N','0','',
   '실사 조정의 증감 합계 (부호 있음, IC-7 A). 포장재 사용·수선 사용은 운영자재 원장으로 옮겼다 (IC-46 A). 검수·보류·불량 전환·수선 복귀 같은 상태 이동은 실물 합계를 바꾸지 않아(원장 CK, IC-87 A) 넣지 않는다. '
   '내부 대사 ④: 전월말 실물 합계 + 입고 − 출고 − 처분 + 조정 + 창고 이동 + 세트 전환 = 당월말 실물 합계 (IC-380 A).'),
  ('MTD_TRANSFER_NET_QTY','월 누계 창고 이동 순증감 수량','Month-to-Date Warehouse Transfer Net Quantity',QTY,'N','0','',
   '그 달 1일부터 스냅샷 일자까지 창고 이동 출고(−)와 창고 이동 입고(+)의 실물 합계 증감 (부호 있음, IC-380 A, IC-358 C). 회사 안 이동이라 입고·출고에 넣지 않는다. 예: 부산 코트 행 11월 이동 출고 5 → −5.'),
  ('MTD_SET_CONVERSION_NET_QTY','월 누계 세트 전환 순증감 수량','Month-to-Date Set Conversion Net Quantity',QTY,'N','0','',
   '그 달 1일부터 스냅샷 일자까지 세트 풀기 출고·되묶기 출고(−)와 세트 풀기 입고·되묶기 입고(+)의 실물 합계 증감 (부호 있음, IC-380 A, IC-373 A, IC-377 B). 예: 세트 행 풀기 3 → −3, 상의 행 +3.'),
 ]),
 ],
 idx=['UK (`STOCK_ID`, `SNAPSHOT_DT`) (파티션 키가 들어 있어 MySQL에서도 그대로 성립한다. 현재고별 조회도 겸한다, IC-404 A)'],
 check=['수량 7개와 월 누계 입고·출고·처분은 각각 >= 0. 월 누계 조정·창고 이동·세트 전환은 부호 있음 (IC-7 A, IC-380 A)'])

# =========================================================== 6. 재고 월 마감
table(t='INV_MONTHLY_CLOSING', ko='재고 월 마감', en='Inventory Monthly Closing',
 desc='한 달에 1행 (회사 단위, T-11 A). 판매 상품 수불 원장, 사은품 원장, 운영자재 원장 3개를 함께 막는다 (IC-47 B). 마감한 달에는 원장 업무 일자를 넣을 수 없고, 승인을 받아 마감 수정하면(수정 입력 허용) 넣을 수 있다 (8-2 C, IC-260 B). 수정 입력 허용 달을 재마감하면 그 달 이후 스냅샷(사은품·운영자재 월말 스냅샷 포함)을 다시 계산한다. '
      '행은 매월 20일부터 말일까지 매일 배치가 다음 달 행이 없으면 미마감으로 만들고(IC-276 A), 행이 없는 달은 원장을 넣을 수 없다 (IC-250 A). 원장 입력과 상태 변경(가마감, 가마감 취소, 마감, 마감 수정, 결산 확정)의 경합은 행 잠금 규칙으로 막는다: 원장 입력은 그 달 행을 `SELECT … FOR SHARE`(두 달이면 연월 오름차순), 상태 변경은 모든 행을 연월 순서로 `SELECT … FOR UPDATE` (IC-249 A, IC-249 재확인 A의 테이블 잠금을 IC-407 A로 바꿈. MySQL에는 테이블 잠금 모드가 없다). 마감은 앞 달부터, 마감 수정은 가장 최근 마감 달만 한다 (IC-257 A). 늦은 처리를 거르는 가마감(IC-264 A, 거칠지는 선택, IC-267 A)과, 회계 결산이 끝나 되돌리지 않는 결산 확정(IC-265 A)이 있다. '
      '상태가 바뀔 때마다 `SYS_STATUS_HIST`에 1행을 남긴다 (IC-256 A, 선행 6). 회계 마감과 맞추는 일은 정산 넘김 사항이다.',
 basis='8-2 C, T-10 A, T-11 A, IC-47 B, IC-249 A~IC-259 B, IC-292 A',
 pk='대리 PK `AUTO_INCREMENT` + 마감 연월 UK', cache='-',
 delete='삭제하지 않는다 (상태로 처리). 결산 확정 일시 + 10년이 지난 행은 일 배치가 그 달 월말 스냅샷(사은품·운영자재 포함)을 지운 뒤 지운다 (IC-292 A)', part='없음 (1년에 12행)',
 keep='결산 확정 일시 + 10년, 결산 확정하지 않은 달은 지우지 않음 (IC-258 A, IC-292 A, 월말 스냅샷과 같음) [확인 필요: 세무·회계, 상법 33조 상업장부 해당 여부, 월말 스냅샷과 같이]',
 cols=[
 ('식별', [
  ('MONTHLY_CLOSING_ID','재고 월 마감 고유 식별 번호','Inventory Monthly Closing Unique Identifier',ID,'N','','PK',''),
  ('CLOSING_YM','마감 연월','Closing Year-Month','VARCHAR(6)','N','','UK, CK (YYYYMM)','예: `202612`. 회사 단위라 창고 컬럼이 없다 (T-11 A). 행은 매월 20일부터 말일까지 매일 배치가 다음 달 행이 없으면 미마감으로 만들고(있으면 UK에 걸려 아무것도 하지 않음), 말일 배치까지 실패하면 알린다 (IC-250 A, IC-276 A). 첫 달은 기초 재고를 넣을 때 만들고, 테이블에서 가장 이른 달이 첫 달이다. 첫 달보다 앞 달의 행은 만들 수 없다 (IC-272 A). 행이 없는 달은 원장을 넣을 수 없다.'),
 ]),
 ('상태', [
  cd('MONTHLY_CLOSING_STATUS_CD','월 마감 상태 코드','Monthly Closing Status Code',desc='미마감, 가마감, 마감, 수정 입력 허용, 결산 확정 (8-2 C, IC-262 A, IC-264 A, IC-265 A). 전이: 미마감 → 가마감·마감, 가마감 → 마감·미마감(가마감 취소), 마감 → 수정 입력 허용·결산 확정, 수정 입력 허용 → 마감, 결산 확정은 끝 (IC-267 A). 원장은 "행이 있고 미마감·수정 입력 허용"인 달은 모든 사유, 가마감 달은 원장 사유 코드의 `ATTR2`가 Y(가마감 입력 가능)인 사유만 넣고, 판정은 원장 3개가 같은 공통 조회로 한다(입력 가능 여부 생성 컬럼은 두지 않음, IC-259 B).'),
 ]),
 ('마감', [
  ('CLOSED_AT','마감 일시','Closed At',TS,'Y','','','마지막으로 마감한 시각. 마감·수정 입력 허용·결산 확정이면 NOT NULL, 미마감·가마감이면 NULL (CK, IC-252 A).'),
  ('FIRST_CLOSED_AT','최초 마감 일시','First Closed At',TS,'Y','','',
   '처음 마감한 시각. 처음 마감할 때 채우고 고치지 않는다. 마감 지연 지표("익월 N영업일 안에 마감했나")와 회계에 넘긴 기준 시점은 이 값으로 본다. 마감·수정 입력 허용·결산 확정이면 NOT NULL이고 마감 일시 이하, 미마감·가마감이면 NULL (CK, IC-252 A, T-9 A의 최초 예정일과 같은 방식).'),
  adm('CLOSED_ADMIN_USER_ID','마감 관리자 식별 번호','Closing Administrator Identifier',desc='마지막으로 마감한 관리자. 마감·수정 입력 허용·결산 확정이면 NOT NULL (CK, IC-252 A). ' + ADM),
  qty('CLOSED_LEDGER_ROW_CNT','마감 대조 원장 행 수','Closed Ledger Row Count',
      '마감할 때 `COUNT`로 센 그 달 업무 일자의 판매 상품 수불 원장 행 수 (IC-253 A). 거래가 없는 달은 0 (IC-274 A). 재마감하면 새로 센다. 마감·수정 입력 허용·결산 확정이면 NOT NULL, 미마감·가마감이면 NULL (CK). 마감한 달의 행은 정상이라면 바뀌지 않으므로(정정은 미마감 달 업무 일자) 일 배치(MySQL Event Scheduler)가 마감·결산 확정 달을 다시 세어 다르면 재고 예외를 열기 전에는 배치 실행 이력과 알림, 연 뒤에는 재고 예외로 남긴다 (IC-329 A). 원장의 업무 일자 인덱스로 그 달 행만 읽는다 (IC-400 A). 원장 행이 남아 있는 달(IC-291 A의 보존 기간 이내)만 다시 세고, 대조값은 10년 남겨 월 수불부의 근거로 쓴다 (IC-274 A).',
      d='', null='Y', ck='CK (>= 0)', t='BIGINT'),
  qty('CLOSED_LEDGER_NET_QTY','마감 대조 원장 실물 증감 합계','Closed Ledger Net Physical Quantity',
      '같은 행들의 실물 4칸 증감 합계(정상 + 검수 대기 + 불량 + 보류, 부호 있음) (IC-253 A). `COALESCE(SUM(...), 0)`으로 세어 거래가 없는 달은 0 (계산식이라 CHECK의 일괄 NVL 금지와 무관, IC-274 A). NULL 조건과 대조 방식은 행 수와 같다. 사은품·운영자재 원장은 월말 스냅샷이 사유별 수불을 남기므로 대조값을 두지 않는다.',
      d='', null='Y', ck='', t='BIGINT'),
  qty('OPEN_EXCEPTION_CNT','마감 때 확인 중 재고 예외 수','Open Stock Exception Count at Closing',
      '마감할 때 그 달까지 감지되어 확인 중인 재고 예외 수 (IC-254 A). 재고 예외를 열기 전에는 NULL (IC-329 A). 0보다 크면 마감 메모 필수 (CK). 미마감·가마감이면 NULL (CK, IC-275 A). 확인 중 예외가 있어도 마감은 막지 않는다.',
      d='', null='Y', ck='CK (>= 0)', t='INT'),
  ('CLOSING_NOTE_CN','마감 메모','Closing Note','VARCHAR(334)','Y','','',
   '미해결 차이를 안고 마감한 근거 등 (IC-254 A). 확인 중 재고 예외 수가 0보다 크면 `TRIM(CLOSING_NOTE_CN) IS NOT NULL` (CK, 예외 수가 NULL이면 통과). 미마감·가마감이면 NULL (CK, IC-275 A, 가마감 중 미결 사항은 상태 이력이나 관리자 작업 로그). 재마감하면 새 메모로 덮어쓴다(이전 메모는 상태 이력).'),
  ('PRE_CLOSED_AT','가마감 일시','Pre-Closed At',TS,'Y','','','마지막으로 가마감한 시각 (IC-264 A). 가마감이면 NOT NULL, 미마감이면 NULL(가마감 취소 때 비움, 경위는 상태 이력). 마감한 뒤에는 마지막 가마감 값을 남긴다 (CK). 최초 마감 일시보다 앞이어야 한다(둘 중 하나가 NULL이면 통과, CK, IC-269 A). 가마감을 거치지 않고 마감한 달은 NULL (IC-267 A).'),
  adm('PRE_CLOSED_ADMIN_USER_ID','가마감 관리자 식별 번호','Pre-Closing Administrator Identifier',desc='마지막으로 가마감한 관리자 (IC-264 A). NULL 조건은 가마감 일시와 같다: 상태와 상관없이 둘 다 있거나 둘 다 없다 (CK, IC-281 A). ' + ADM),
 ]),
 ('결산 확정', [
  ('FINALIZED_AT','결산 확정 일시','Finalized At',TS,'Y','','','회계 결산(법인세 신고·감사)이 끝나 이 달을 잠근 시각 (IC-265 A). 결산 확정이면 NOT NULL이고 마감 일시보다 뒤, 아니면 NULL (CK). 되돌리지 않으며, 그 뒤 찾은 오류 중 원장 오기는 같은 사유의 정정·재기록 행을 미마감 달 업무 일자로 넣는다. 원장 없이 실물이 다른 차이는 실사 조정을 열기 전에는 원장으로 넣지 않고 마감 메모·관리자 작업 로그에 남겨 실사 조정을 열 때 넣는다 (IC-287 A, IC-329 A). 앞 달이 결산 확정이어야(첫 달은 예외, IC-272 A), 재계산 대기가 아니어야(CK, IC-271 A, IC-283 A), 같은 달 정산 월 마감 `SCM_SETTLEMENT_MONTHLY_CLOSING`이 결산 확정이어야(앱 검사 + 매일 검증, IC-528 A) 확정할 수 있다. 관리자가 화면에서 확정한다 (IC-270 A, IC-329 A).'),
  adm('FINALIZED_ADMIN_USER_ID','결산 확정 관리자 식별 번호','Finalizing Administrator Identifier',desc='결산 확정한 관리자 (IC-265 A). 결산 확정이면 NOT NULL, 아니면 NULL (CK). 누가 언제 확정을 요청하는지는 정산 넘김. ' + ADM),
 ]),
 ('마감 수정', [
  qty('CLOSING_REVISION_CNT','마감 수정 횟수','Closing Revision Count',
      '이 달을 마감 수정한 횟수 (IC-252 A). 마감 수정을 승인할 때 `CLOSING_REVISION_CNT + 1`(상대값). 관리자 작업 로그(3년)가 지워진 뒤에도 10년 남는다. 미마감·가마감이면 0, 수정 입력 허용이면 1 이상, 0이면 수정 입력 허용 일시 NULL (CK). 확정본 버전은 두지 않는다(마감 상태에서 마감 수정 횟수 + 1과 같음).',
      d='0', null='N', ck='CK (>= 0)', t='INT'),
  ('CLOSING_REVISION_REASON_CN','마감 수정 사유','Closing Revision Reason','VARCHAR(334)','Y','','','상태가 수정 입력 허용이면 NOT NULL (CK). 재마감해도 마지막 마감 수정 사유를 남긴다. 이전 마감 수정 사유는 상태 이력(`SYS_STATUS_HIST`)으로 본다 (IC-256 A).'),
  adm('CLOSING_REVISION_REQUESTED_ADMIN_USER_ID','마감 수정 요청 관리자 식별 번호','Closing Revision Requesting Administrator Identifier',
      desc='마감 수정을 요청한 관리자 (IC-251 A). 수정 입력 허용이면 NOT NULL이고 승인 관리자와 같을 수 없다 (자기 승인 금지 CK, 원장 실사 조정 IC-110 A와 같은 방식). 승인과 수정 입력 허용은 한 트랜잭션이라 요청 일시는 두지 않는다(관리자 작업 로그). ' + ADM),
  adm('CLOSING_REVISION_APPROVED_ADMIN_USER_ID','마감 수정 승인 관리자 식별 번호','Closing Revision Approving Administrator Identifier',desc='상태가 수정 입력 허용이면 NOT NULL (CK). 요청 관리자와 같을 수 없다 (IC-251 A). ' + ADM),
  ('REVISION_ALLOWED_AT','수정 입력 허용 일시','Revision Allowed At',TS,'Y','','','마지막으로 수정 입력을 허용한 시각. 상태가 수정 입력 허용이면 NOT NULL이고 마감 일시보다 뒤, 재마감하면 마감 일시가 이 값보다 뒤 (CK, IC-252 A). 마감 수정 횟수가 0이면 NULL.'),
  ('SNAPSHOT_RECALCULATED_AT','스냅샷 재계산 완료 일시','Snapshot Recalculated At',TS,'Y','','',
   '재마감한 뒤 그 달 이후 스냅샷 재계산이 끝난 시각 (IC-255 A). 마감 수정 횟수가 0이면 NULL (CK). 마감 상태이고 마감 수정 횟수 1 이상이며 이 값이 NULL이거나 마감 일시보다 앞이면 "재계산 대기"로 보고, 내부 대사 ①④는 그 달부터 건너뛰며 결산 확정도 할 수 없다 (IC-271 A). 재고 스냅샷을 아직 만들지 않는 동안에는 다시 계산할 스냅샷이 없으므로 재마감 트랜잭션이 이 값을 재마감 시각(= 마감 일시)으로 바로 채운다 (IC-271 재확인 A, IC-329 A). '
   '두 컬럼에는 한 번 읽은 같은 시각을 넣는다(`CURRENT_TIMESTAMP(6)`을 두 문장에서 따로 부르면 결산 확정 CHECK에 막힘, IC-283 A). 스냅샷을 만든 뒤에는 재계산 배치가 스냅샷 반영과 이 값 기록을 한 트랜잭션에서 하고, 그 앞에서 시작 때 읽은 마감 수정 횟수·마감 일시가 그대로인지 확인해 다르면 반영하지 않는다.'),
 ]),
 ],
 check=['미마감·가마감이면 `CLOSED_AT`, `FIRST_CLOSED_AT`, `CLOSED_ADMIN_USER_ID`, `CLOSED_LEDGER_ROW_CNT`, `CLOSED_LEDGER_NET_QTY`, `REVISION_ALLOWED_AT`, `OPEN_EXCEPTION_CNT`, `CLOSING_NOTE_CN` 모두 NULL이고 `CLOSING_REVISION_CNT = 0` (한 번도 마감하지 않음, IC-252 A, IC-275 A)',
        '마감·수정 입력 허용·결산 확정이면 `CLOSED_AT`, `FIRST_CLOSED_AT`, `CLOSED_ADMIN_USER_ID`, `CLOSED_LEDGER_ROW_CNT`, `CLOSED_LEDGER_NET_QTY` NOT NULL이고 `FIRST_CLOSED_AT <= CLOSED_AT` (IC-252 A, IC-253 A)',
        '수정 입력 허용이면 `CLOSING_REVISION_REASON_CN`, `CLOSING_REVISION_REQUESTED_ADMIN_USER_ID`, `CLOSING_REVISION_APPROVED_ADMIN_USER_ID`, `REVISION_ALLOWED_AT` NOT NULL이고 `CLOSING_REVISION_CNT >= 1`, `REVISION_ALLOWED_AT > CLOSED_AT` (마감한 적이 있어야 마감 수정, IC-251 A, IC-252 A)',
        '마감·결산 확정이고 `REVISION_ALLOWED_AT`이 NOT NULL이면 `CLOSED_AT > REVISION_ALLOWED_AT` (수정 입력 허용 뒤 재마감, IC-252 A)',
        '`CLOSING_REVISION_CNT = 0`이면 `REVISION_ALLOWED_AT`, `SNAPSHOT_RECALCULATED_AT`, `CLOSING_REVISION_REASON_CN`, `CLOSING_REVISION_REQUESTED_ADMIN_USER_ID`, `CLOSING_REVISION_APPROVED_ADMIN_USER_ID` 모두 NULL, '
         '`CLOSING_REVISION_CNT > 0`이면 `REVISION_ALLOWED_AT`, `TRIM(CLOSING_REVISION_REASON_CN)`, `CLOSING_REVISION_REQUESTED_ADMIN_USER_ID`, `CLOSING_REVISION_APPROVED_ADMIN_USER_ID` NOT NULL. 재계산 완료 일시는 2차 재계산 전에 NULL일 수 있어 1 이상 쪽 조건에서 뺀다 (IC-252 A, IC-255 A, IC-282 A)',
        '`CLOSING_REVISION_REQUESTED_ADMIN_USER_ID IS NULL OR CLOSING_REVISION_APPROVED_ADMIN_USER_ID IS NULL OR CLOSING_REVISION_REQUESTED_ADMIN_USER_ID <> CLOSING_REVISION_APPROVED_ADMIN_USER_ID` (자기 승인 금지, IC-251 A)',
        '`OPEN_EXCEPTION_CNT > 0`이면 `TRIM(CLOSING_NOTE_CN) IS NOT NULL`. 예외 수가 NULL이거나 0이면 통과 (IC-254 A)',
        '가마감이면 `PRE_CLOSED_AT`, `PRE_CLOSED_ADMIN_USER_ID` NOT NULL, 미마감이면 둘 다 NULL (IC-264 A). 상태와 상관없이 `(PRE_CLOSED_AT IS NULL AND PRE_CLOSED_ADMIN_USER_ID IS NULL) OR (PRE_CLOSED_AT IS NOT NULL AND PRE_CLOSED_ADMIN_USER_ID IS NOT NULL)` (마감 뒤에 남긴 값도 짝, IC-281 A)',
        '결산 확정이면 `FINALIZED_AT`, `FINALIZED_ADMIN_USER_ID` NOT NULL이고 `FINALIZED_AT > CLOSED_AT`, 결산 확정이 아니면 둘 다 NULL (IC-265 A)',
        '`PRE_CLOSED_AT IS NULL OR FIRST_CLOSED_AT IS NULL OR PRE_CLOSED_AT < FIRST_CLOSED_AT`. 둘 중 하나가 NULL이면 통과 (가마감은 미마감에서만 들어가 늘 최초 마감보다 앞, IC-269 A)',
        "`MONTHLY_CLOSING_STATUS_CD <> 'FINALIZED' OR CLOSING_REVISION_CNT = 0 OR (SNAPSHOT_RECALCULATED_AT IS NOT NULL AND SNAPSHOT_RECALCULATED_AT >= CLOSED_AT)`. 재계산 완료 일시가 NULL이면 `IS NOT NULL`에서 거짓이라 막힌다(비교만 두면 UNKNOWN이라 통과하므로 따로 적음). 마감 일시는 결산 확정이면 CHECK 2가 NOT NULL로 묶는다 (재계산 대기면 결산 확정 불가, IC-271 A, IC-283 A, IC-283 재확인 A)"],
 idx=['UK `UK_INV_MONTHLY_CLOSING_CLOSING_YM` (`CLOSING_YM`) (달마다 1행, 행 생성 배치의 중복을 막음, IC-276 A)'])
# 1년에 12행이라 관리자 컬럼에 인덱스를 두지 않는다 (원장·해제·전환 이력과 같은 표기)
T[-1]['cols'] = [(g, [c[:6] + ('FK 없음 (인덱스 없음)',) + c[7:] if c[6] == 'IX (FK 없음)' and c[0].endswith('_ADMIN_ID') else c for c in cs]) for g, cs in T[-1]['cols']]

# =========================================================== 7. 재고 예외
table(t='INV_STOCK_EXCEPTION', ko='재고 예외 (대사 차이·감시 신호)', en='Stock Exception',
 desc='대사 차이(INV·WMS, 내부 대사 ①~⑤)와 현장 발견, 감시 신호 1건마다 1행 (8-8 B, 8-8 후속 B, T-8 A). 판매 상품, 사은품, 운영자재 현재고 모두 대상이다 (IC-48 A). 배치가 신호마다 행을 만들고 담당자가 처리한다. 자동으로 수량을 고치지 않는다 (1-8 A, 8-3 A). '
      '대사 차이·현장 발견 행은 실사 조정의 요청 역할을 하고, 조정 원장이 이 행을 가리킨다 (7-7 A). 결정 원문의 "대사 차이 테이블"은 이 테이블에 합쳤다. 장부·비교·차이 수량 6개는 현재고 실물 합계를 받으므로 같은 `INT`다 (IC-70 A, MY-2 A로 `NUMBER(8)`에서 바뀜). '
      '대사 유형 행은 처음 찾은 대사 실행과 마지막으로 찾은 대사 실행을 가리킨다. 확인 중인 같은 차이를 다음 대사가 다시 찾으면 새 행을 만들지 않고 마지막 실행 ID와 마지막 수량 2개만 고친다 (IC-66 C, IC-68 C).',
 basis='1-8 A, 2-4 A, 2-7 A, 7-7 A, 8-3 A, 8-8 B, 8-8 후속 B, T-1 A, T-2 A, T-8 A, T-10 A, IC-3 A, IC-7 A, IC-11 A~IC-13 A, IC-48 A, IC-49 C, IC-63 B, IC-66 C~IC-68 C, IC-70 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (상태로 처리). 처리 완료 + 1년이 지나고 가리키는 원장이 없는 행을 재고 보관 정리 작업 `INV_RETENTION_PURGE`(매일 04:30)가 첫 단계로 나눠서 DELETE한다 (T-2 A, 배치 BT-76 A). 조정으로 이어진 행은 원장(사업연도 신고기한 + 5년, IC-291 A)이 지워진 뒤에야 지워진다',
 part='없음 (T-2 A). 원장이 FK로 가리키는 부모라 파티션을 둘 수 없고(MY-7 A, 당시 이유는 ORA-02266), 하루 수십 건이라 행 단위로 충분하다',
 keep='조정으로 이어진 행: 가리키는 원장이 지워질 때까지 (IC-291 A). 나머지: 처리 완료 + 1년 (T-2 A)',
 cols=[
 ('식별', [
  ('STOCK_EXCEPTION_ID','재고 예외 ID','Stock Exception Unique Identifier',ID,'N','','PK',''),
  cd('STOCK_EXCEPTION_TYPE_CD','재고 예외 유형 코드','Stock Exception Type Code',
     desc='대사 8개(창고 이동 ⑥ IC-361 B, 사은품 예약 ⑦ IC-537 A), 현장 발견, 감시 신호 6개 (T-8 A, IC-3 A, IC-7 A, IC-52 C). 신호 3번(입고 대기 기한 위험)은 배송 출고 요청의 예외 수동 처리로, 신호 8번(반복 확보 실패)은 애플리케이션 로그로 본다. 유형마다 대상 컬럼이 정해져 있다 (`ATTR1`).', n=40),
 ]),
 ('대상', [
  fk('STOCK_ID','대상 판매 상품 현재고 ID','Target Stock on Hand Identifier','INV_STOCK','Y','',
     'INV·WMS 대사, 내부 대사 ①②④⑤, 현장 발견, 검수 대기 적체, 오래된 보류, 재입고 수요, 리오더 기준 도달 (T-1 A, IC-3 A).'),
  fk('STOCK_HOLD_ID','대상 보류 건 ID','Target Stock Hold Identifier','INV_STOCK_HOLD','Y','',
     '내부 대사 ⑤의 보류 건별 차이(수량 구분 보류 설정, 정상 해제, 불량 전환)만 NOT NULL, 그 밖은 NULL (CK, IC-298 B, IC-349 A). 이때 `STOCK_ID`도 그 보류 건의 현재고로 채운다(같은지는 애플리케이션이 지킴). '
     '대상 5개의 "하나만" 규칙에는 들지 않는 보조 대상이다. 예: 니트 L 보류 건 A의 정상 해제 누계가 원장보다 1 많고 B의 불량 전환 누계가 1 적으면 두 행이 따로 생긴다.'),
  fk('FREEBIE_STOCK_ID','대상 사은품 현재고 ID','Target Free Gift Stock Identifier','INV_FREEBIE_STOCK','Y','',
     'INV·WMS 대사, 현장 발견, 리오더 기준 도달 (IC-48 A, IC-49 C).'),
  fk('SUPPLY_STOCK_ID','대상 운영자재 현재고 ID','Target Operating Supply Stock Identifier','INV_SUPPLY_STOCK','Y','',
     'INV·WMS 대사, 현장 발견, 리오더 기준 도달 (IC-48 A, IC-49 C).'),
  ref('STOCK_COMMITMENT_ID','대상 재고 확보 ID','Target Stock Commitment Identifier',
      desc='만료가 지났는데 남은 예약 (신호 1). FK 없이 둔다 (T-1 A. 당시 이유는 확보 파티션 제거였고, IC-403 A로 확보 파티션을 없앤 뒤에도 값 참조 그대로, IC-408 C). 없는 ID가 들어가지 않게 애플리케이션이 막는다.'),
  fk('INBOUND_PLAN_ID','대상 입고 예정 ID','Target Inbound Plan Identifier','INV_INBOUND_PLAN','Y','',
     '내부 대사 ③, 예정일이 지났는데 입고되지 않음 (신호 4) (T-1 A).'),
 ]),
 ('상태', [
  cd('STOCK_EXCEPTION_STATUS_CD','재고 예외 상태 코드','Stock Exception Status Code',
     desc='확인 중 → 조정 완료 / 조정 없음 (대사·현장 발견, 7-7 A), 확인 중 → 처리 완료 (감시 신호).'),
  ('DETECTED_AT','감지 일시','Detected At',TS,'N','CURRENT_TIMESTAMP(6)','','배치가 찾은 시각 (현장 발견이면 등록 시각).'),
 ]),
 ('대사 실행', [
  fk('FIRST_RECONCILIATION_RUN_ID','최초 발견 대사 실행 ID','First Detecting Reconciliation Run Identifier','INV_RECONCILIATION_RUN','Y','',
     '이 차이를 처음 찾은 대사 실행. 대사 유형만 NOT NULL (CK), 만든 뒤 바꾸지 않는다 (IC-66 C).'),
  fk('LAST_RECONCILIATION_RUN_ID','마지막 발견 대사 실행 ID','Last Detecting Reconciliation Run Identifier','INV_RECONCILIATION_RUN','Y','',
     '확인 중인 이 차이를 마지막으로 다시 찾은 대사 실행. 대사 유형만 NOT NULL (CK). 처음에는 처음 찾은 실행과 같고, 다시 찾을 때마다 고친다. 새 실행의 (기준일, 비교 기준 시각)이 지금 가리키는 실행보다 늦을 때만 고친다(UPDATE 조건, IC-344 A). '
     '같은 대사의 최근 실행보다 오래됐으면 차이가 사라졌을 수 있다 (예: 11/28 처음, 11/29 마지막, 11/30 대사에서는 차이 없음) (IC-66 C).'),
 ]),
 ('대사 수량', [
  cd('RECONCILIATION_BUCKET_CD','대사 비교 수량 구분 코드','Reconciliation Compared Bucket Code','Y',
     desc='대사 유형만 NOT NULL (CK). INV·WMS 대사는 실물 합계(판매 상품은 `PHYSICAL_TOTAL_QTY`(IC-50 A), 사은품은 정상 + 불량, 운영자재는 정상, 1-8 A, IC-12 A, IC-48 A), 내부 대사 ①은 실물 버킷별, ②는 예약·할당, ③은 입고 예정 확보 (8-3 A), ④는 실물 합계 (IC-7 A), ⑤는 보류 (IC-52 C). '
     '⑤는 보류 건별로 보류 설정·정상 해제·불량 전환도 비교한다 (IC-298 B, IC-349 A). ⑥은 이동 입고 예정마다 이동 출고·이동 입고 (IC-361 B). 같은 대상의 버킷별 차이는 행이 따로다 (IC-11 A).'),
  ('RECONCILIATION_DT','대사 기준일','Reconciliation Base Date','DATE','Y','','',
   '비교한 재고의 날짜(업무 일자). 대사 유형만 NOT NULL (CK, IC-13 A). 장부 수량은 이 날짜 기준 값이다. 마감 수정 뒤 지난 날짜를 다시 대사하면 기준일과 감지 일시가 다르다(예: 기준일 11/30, 감지 12/1). UK에는 넣지 않는다. 처음 찾은 대사 실행의 기준일과 같은 값으로 넣고 바꾸지 않는다 (같은지는 애플리케이션이 지킴, IC-67 A).'),
  qty('FIRST_BOOK_QTY','최초 장부 수량','INV Book Quantity','처음 찾았을 때 현재고(또는 입고 예정) 행의 값. 대사 유형만 NOT NULL (CK). 다시 찾아도 바꾸지 않는다 (IC-68 C).',d='',ck='CK (>= 0)',null='Y',t='INT'),
  qty('FIRST_COMPARED_QTY','최초 비교 수량','Compared Quantity',
      '처음 찾았을 때의 비교 값. INV·WMS 대사는 WMS 선반 합계, 내부 대사는 스냅샷 + 원장 또는 확보 행 합계로 다시 계산한 값. 대사 유형만 NOT NULL (CK). 다시 찾아도 바꾸지 않는다 (IC-68 C).',d='',ck='CK (>= 0)',null='Y',t='INT'),
  ('FIRST_DIFFERENCE_QTY','최초 차이 수량','Difference Quantity (Generated)','INT','Y','','생성 컬럼 (VIRTUAL)',
   '`FIRST_COMPARED_QTY - FIRST_BOOK_QTY`. 처음 찾았을 때의 차이. 실사 조정 원장은 이 값을 보고 담당자가 실제로 센 차이로 넣는다 (2-6 A, 7-7 A). 대사 유형이 아니면 NULL.'),
  qty('LAST_BOOK_QTY','마지막 장부 수량','Last INV Book Quantity','마지막으로 찾은 대사 실행 때의 장부 수량. 대사 유형만 NOT NULL (CK). 처음에는 `FIRST_BOOK_QTY`와 같고, 다시 찾을 때마다 고친다 (IC-68 C).',d='',ck='CK (>= 0)',null='Y',t='INT'),
  qty('LAST_COMPARED_QTY','마지막 비교 수량','Last Compared Quantity','마지막으로 찾은 대사 실행 때의 비교 수량. 대사 유형만 NOT NULL (CK). 예: 11/28 처음 INV 10·WMS 9, 11/29 다시 찾아 INV 15·WMS 13이면 이 값은 13 (IC-68 C).',d='',ck='CK (>= 0)',null='Y',t='INT'),
  ('LAST_DIFFERENCE_QTY','마지막 차이 수량','Last Difference Quantity (Generated)','INT','Y','','생성 컬럼 (VIRTUAL)',
   '`LAST_COMPARED_QTY - LAST_BOOK_QTY`. 위 예에서 −2 (처음 차이는 −1). 대사 유형이 아니면 NULL (IC-68 C).'),
  ('FIRST_WMS_LOCATION_QTY_JSON','최초 발견 WMS 로케이션별 수량','Per-Location Quantities at First Detection','JSON','Y','','CK',
   'INV·WMS 대사 유형만 채우고 다른 유형은 NULL (CK, IC-360 B). WMS가 준 그때의 로케이션별 수량. 처음 값만 남기고 다시 찾아도 바꾸지 않는다 (IC-68 C와 같은 방식). '
   'INV·WMS 대사여도 WMS가 선반별 수량을 주지 못하면 NULL (1차는 WMS가 없어 늘 NULL, 제안). 예: `[{"loc":"A-01-03","qty":19},{"loc":"C-05-02","qty":12}]`.'),
 ]),
 ('처리', [
  adm('PROCESSED_BY_ADMIN_USER_ID','처리 관리자 ID','Handling Administrator Identifier',desc='처리 완료·조정 완료·조정 없음이면 NOT NULL (CK). ' + ADM),
  ('PROCESSED_AT','처리 일시','Handled At',TS,'Y','','','처리를 마친 시각. 확인 중이 아니면 NOT NULL (CK). 보존 기간의 기산점 (T-2 A).'),
  ('HANDLING_CN','처리 내용','Handling Content','VARCHAR(667)','Y','','','확인 결과와 조치. 조정 없음이면 이유를 적는다 (7-7 A). 피킹 결품 현장 발견 예외는 결품마다 "결품 n개 (결품 처리 키)"를 덧붙인다. 수량의 원본은 같은 키의 실사 조정 원장이라 이 칸은 확인할 일을 적는 곳이다. 찾으면 초과 발견 조정 수량, 못 찾으면 그 사실을 적고 종결한다 (IC-519 A, IC-522 A).'),
 ]),
 ('동시 갱신', [rowver()]),
 ],
 idx=['IX `STOCK_ID`, `STOCK_HOLD_ID`, `FREEBIE_STOCK_ID`, `SUPPLY_STOCK_ID`, `INBOUND_PLAN_ID`, `FIRST_RECONCILIATION_RUN_ID`, `LAST_RECONCILIATION_RUN_ID` (FK), `STOCK_COMMITMENT_ID` (값 참조)',
      'IX (`STOCK_EXCEPTION_STATUS_CD`, `DETECTED_AT`) (미처리 목록, 신호 5)',
      'UK 함수 인덱스: 확인 중일 때만 (유형, 대상 ID, 보류 건 ID, 대사 비교 수량 구분) (같은 대상·유형·버킷의 확인 중 행을 하나로, 배치가 매일 다시 찾아도 새로 만들지 않음). 수량 구분·보류 건 ID가 NULL이면 식 안에서 `COALESCE`로 고정 값으로 바꾼다 (IC-11 A, IC-349 A, MY-8 A)'],
 check=['대상 5개(`STOCK_ID`, `FREEBIE_STOCK_ID`, `SUPPLY_STOCK_ID`, `STOCK_COMMITMENT_ID`, `INBOUND_PLAN_ID`) 중 유형에 맞는 하나만 NOT NULL (T-1 A, IC-48 A, 선행 6). 유형-대상 조합은 CK로 고정한다',
        '대사 유형이면 `FIRST_RECONCILIATION_RUN_ID`, `LAST_RECONCILIATION_RUN_ID`, `RECONCILIATION_BUCKET_CD`, `RECONCILIATION_DT`, `FIRST_BOOK_QTY`, `FIRST_COMPARED_QTY`, `LAST_BOOK_QTY`, `LAST_COMPARED_QTY` NOT NULL, 아니면 모두 NULL (8-8 후속 B, IC-13 A, IC-66 C, IC-68 C)',
        '수량 구분이 `HOLD_SET`·`HOLD_RELEASE`·`HOLD_TO_DEFECT`이면 유형이 내부 대사 ⑤이고 `STOCK_HOLD_ID`·`STOCK_ID` NOT NULL, 그 밖이면 `STOCK_HOLD_ID` NULL (IC-349 A)',
        '조정 완료·조정 없음은 대사·현장 발견 유형만, 처리 완료는 감시 신호 유형만 (7-7 A)',
        'INV·WMS 대사 유형이 아니면 `FIRST_WMS_LOCATION_QTY_JSON` NULL (IC-360 B)',
        '수량 구분이 `TRANSFER_SHIPPED`·`TRANSFER_RECEIVED`이면 유형이 내부 대사 ⑥이고 `INBOUND_PLAN_ID` NOT NULL (IC-361 B)',
        '확인 중이 아니면 `PROCESSED_BY_ADMIN_USER_ID`, `PROCESSED_AT` NOT NULL'])

# =========================================================== 7-1. 재고 대사 실행
table(t='INV_RECONCILIATION_RUN', ko='재고 대사 실행 (대사 1회의 결과)', en='Stock Reconciliation Run',
 desc='(대사 유형, 대상 종류) 대사를 한 번 돌릴 때마다 1행 (IC-63 B, IC-64 A). INV·WMS 대사는 판매 상품·사은품·운영자재가 각각 1행이고, 내부 대사는 유형마다 1행이라 매일 밤 8행(⑥ 창고 이동 포함, IC-361 B), 월말에는 ④까지 9행이다. '
      '차이 0건인 실행도 남아 "그날 대사했다"는 증빙이 되고, 결과 판정으로 대상 없음·일부 비교를 가른다 (IC-333 A, IC-335 A). 같은 날 다시 돌리면 행이 따로 생기고, 같은 요청의 재전달은 중복 방지 키가, 같은 대사의 동시 실행은 실행 중 UK가 막는다 (IC-336 A). '
      '차이 행은 재고 예외에 남고 처음·마지막으로 찾은 실행 ID로 이 행을 가리킨다 (IC-66 C). 완료와 재고 예외 등록·갱신은 한 트랜잭션에서 커밋하고, 롤백되면 별도 트랜잭션으로 실패(결과 저장 실패)로 남긴다 (IC-343 A). '
      '기술적인 실행 성공·실패와 오류 로그는 배치 실행 이력(`BAT`, 선행 11)이 맡는다. '
      '최근 결과는 같은 (유형, 대상) 중 범위 `ALL`이고 완료된 실행에서 기준일이 가장 늦고, 같으면 비교 기준 시각이 가장 늦은 것이다. 일부·실패 실행은 최근 결과를 대신하지 않는다 (IC-344 A).',
 basis='1-8 A, 8-3 A, 8-8 후속 B, IC-48 A, IC-63 B~IC-66 C, IC-69 A, IC-332 A~IC-348 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (실행 기록). 기준일 + 5년이 지나고 가리키는 재고 예외가 없는 행을 재고 보관 정리 작업 `INV_RETENTION_PURGE`(매일 04:30)가 재고 예외 다음 단계로 나눠서 DELETE한다 (IC-69 A, 배치 BT-76 A). 재실행 대상은 값 참조라 삭제를 막지 않는다 (IC-337 A)',
 part='없음 (IC-69 A). 재고 예외가 FK로 가리키는 부모이고, 1년에 약 3,000행이다',
 keep='기준일 + 5년, 가리키는 재고 예외가 있으면 그 행이 지워질 때까지 (IC-69 A, 일 스냅샷과 같은 기간)',
 cols=[
 ('식별', [
  ('RECONCILIATION_RUN_ID','재고 대사 실행 ID','Stock Reconciliation Run Unique Identifier',ID,'N','','PK',''),
  cd('RECONCILIATION_TYPE_CD','대사 유형 코드','Reconciliation Type Code',
     desc='재고 예외 유형 중 대사 8개(INV·WMS 대사, 내부 대사 ①~⑦)만 쓴다 (CK, ⑥ IC-361 B, ⑦ IC-537 A). 값은 `STOCK_EXCEPTION_TYPE_CD`와 같다 (IC-64 A).', n=40),
  cd('RECONCILIATION_TARGET_CD','대사 대상 종류 코드','Reconciliation Target Kind Code',
     desc='판매 상품 현재고, 사은품 현재고, 운영자재 현재고, 입고 예정. 유형-대상 조합은 CK로 고정한다: INV·WMS 대사는 현재고 3종, 내부 대사 ①②④⑤는 판매 상품 현재고, ③⑥은 입고 예정, ⑦은 사은품 현재고 (IC-64 A, IC-361 B, IC-537 A). '
          '⑤의 보류 건별 비교도 판매 상품 현재고 실행 1행이 맡는다 (IC-349 A).', n=20),
  ('RECONCILIATION_DT','대사 기준일','Reconciliation Base Date','DATE','N','','',
   '비교한 재고의 날짜(업무 일자, IC-13 A와 같은 뜻). 마감 수정 뒤 지난 날짜를 다시 대사하면 실행 일시와 다르다. UK에 넣지 않는다 (같은 날 다시 돌린 실행은 행이 따로).'),
  cd('RECONCILIATION_SCOPE_CD','대사 비교 범위 코드','Reconciliation Scope Code',
     desc='전체 / SKU 지정 / 스타일 지정 / 창고 지정 (IC-339 A, 창고 지정 IC-369 A). 일부 대사(예: 차이 난 SKU 3개만 실사 뒤 재대사, 부산 실사 뒤 부산만 재대사)는 전체 대사의 최근 결과를 대신하지 않는다 (IC-344 A). 창고 + SKU를 함께 지정하지는 않는다. 동시 실행 UK가 범위 코드 단위라 두 창고 지정 실행은 같은 때 돌지 못한다 (IC-369 A).', n=20),
  ('RECONCILIATION_RUN_KEY_VAL','대사 실행 중복 방지 키','Reconciliation Run Request Idempotency Key','VARCHAR(100)','N','','UK',
   '실행을 요청할 때 정하는 키 (IC-336 A). 정기 `SCHED:유형:대상:기준일`, 수동 `MANUAL:관리자 ID:요청 시각`, 재실행 `RETRY:재실행 대상 ID:요청 시각`, 재마감 뒤 재대사 `RECLOSE:마감 연월:마감 수정 횟수:유형:대상`. '
   '응답을 못 받은 스케줄러가 같은 요청을 다시 보내면 UK 위반으로 기존 행을 찾아 돌려준다. 의도한 재실행은 새 키를 쓴다.'),
 ]),
 ('실행 상태', [
  cd('RECONCILIATION_RUN_STATUS_CD','대사 실행 상태 코드','Reconciliation Run Status Code',
     desc='실행 중 → 완료 / 실패 (IC-65 B). 끝난 행은 바꾸지 않는다. 완료는 재고 예외 등록·갱신과 한 트랜잭션에서 커밋하므로 "완료 = 결과 반영됨"이다 (IC-343 A).', n=20),
  ('RUN_OUTCOME_CD','대사 결과 판정 코드','Reconciliation Run Outcome Code (Generated)','VARCHAR(20)','Y','','생성 컬럼 (VIRTUAL) (값 목록)',
   '완료일 때 예정 0 → `NO_TARGET`, 미비교 > 0 → `PARTIAL`, 차이 > 0 → `DIFFERENCE_FOUND`, 그 밖 → `MATCHED`. 실행 중·실패면 NULL (IC-335 A). '
   '식: `CASE WHEN RECONCILIATION_RUN_STATUS_CD = COMPLETED THEN CASE WHEN EXPECTED_COMPARISON_CNT = 0 THEN NO_TARGET WHEN SKIPPED_COMPARISON_CNT > 0 THEN PARTIAL WHEN DIFFERENCE_CNT > 0 THEN DIFFERENCE_FOUND ELSE MATCHED END END`. '
   '예: 사은품이 없는 날의 사은품 INV·WMS 대사는 `NO_TARGET`, 예정 1,000·비교 980이면 `PARTIAL`.'),
  ('STARTED_AT','시작 일시','Started At',TS,'N','CURRENT_TIMESTAMP(6)','','대사를 시작한 시각.'),
  ('COMPARISON_CUTOFF_AT','대사 수량 비교 기준 시각','Reconciliation Comparison Cutoff At',TS,'Y','','',
   '장부와 비교 값을 읽기 시작한 시각 (IC-340 A). INV와 WMS는 같은 DB라 한 번의 읽기로 같은 시점 값을 읽는다. 한 번 읽은 값을 넣는다. 완료면 NOT NULL, 시작 일시보다 이를 수 없다 (CK, NULL이면 통과). '
   '예: 01:00 시작, 01:04:30 비교. 차이를 다시 맞춰 볼 때 원장을 이 시각까지로 자른다.'),
  ('ENDED_AT','종료 일시','Ended At',TS,'Y','','','완료·실패이면 NOT NULL (CK). 예: 21:00:00 시작, 21:03:10 종료.'),
 ]),
 ('결과 건수', [
  ('EXPECTED_COMPARISON_CNT','예정 비교 건수','Expected Comparison Count','INT','Y','','CK (>= 0)',
   '비교해야 했던 (대상, 수량 구분) 건수 (IC-333 A). INV 장부 쪽 목록(현재고 행 × 수량 구분, 범위 안)에서 센다. 비교 상대에 실제로 있는 행에서 세면 빠진 것을 잡지 못한다. 완료이면 NOT NULL (CK). '
   '예: 판매 상품 1,000 SKU의 INV·WMS 대사는 1,000.'),
  ('ACTUAL_COMPARISON_CNT','실제 비교 건수','Compared Count','INT','Y','','CK (>= 0)',
   '실제로 비교한 (대상, 수량 구분) 건수 (IC-332 A). 차이 건수와 단위가 같다. 예: 판매 상품 1,000개의 내부 대사 ①은 4,000(실물 4개 수량 구분), ②는 2,000(예약·할당). 완료이면 NOT NULL (CK).'),
  ('SKIPPED_COMPARISON_CNT','미비교 건수','Skipped Comparison Count','INT','Y','','CK (>= 0)',
   '예정 중 비교하지 못한 건수 (IC-333 A). 완료이면 NOT NULL이고 예정 = 비교 + 미비교 (CK). 예: SKU 매핑이 확인되지 않은 신상품 20개 → 예정 1,000, 비교 980, 미비교 20.'),
  ('DIFFERENCE_CNT','차이 건수','Difference Count','INT','Y','','CK (>= 0)',
   '차이가 난 (대상, 수량 구분) 수. 새 예외와 다시 찾은 확인 중 예외를 모두 센다. 완료이면 NOT NULL (CK), 비교 건수 이하.'),
  ('NEW_EXCEPTION_CNT','새 예외 건수','New Exception Count','INT','Y','','CK (>= 0)',
   '차이 중 재고 예외 행을 새로 만든 수. 완료이면 NOT NULL (CK), 차이 건수 이하. 다시 찾은 건수는 차이 건수 − 새 예외 건수이고, 이 식은 완료에만 쓴다. 예: 차이 3, 새 예외 1이면 2건은 확인 중 예외를 다시 찾은 것 (IC-65 B). '
   '실패면 반영된 예외가 없으므로 반드시 NULL (CK, IC-346 A).'),
  ('COUNTERPART_ONLY_CNT','WMS에만 있는 대상 수','Counterpart Only Target Count','INT','Y','','CK (>= 0)',
   'WMS 선반에는 있는데 INV 현재고 행이 없는 대상 수 (IC-334 A). 매핑 오류·등록 누락이다. INV에만 있는 경우는 WMS 선반 합계 0인 차이라 차이 건수로 센다(현재고 행은 SKU 등록 때 창고마다 생김, 2-2 A). '
   'INV·WMS 대사 완료면 NOT NULL, 내부 대사는 늘 NULL (CK). 예: 선반에 사은품 902번 5개, 사은품 현재고에 902번 행 없음 → 1.'),
  ('MAX_ABS_DIFFERENCE_QTY','최대 절대 차이 수량','Maximum Absolute Difference Quantity','BIGINT','Y','','CK (>= 0)',
   '차이 난 (대상, 수량 구분) 중 |비교 − 장부|의 최댓값 (IC-347 A). 완료면 NOT NULL (차이 0이면 0), 합계 이하 (CK). 예: 니트 L −1, 패딩 M −40이면 40.'),
  ('TOTAL_ABS_DIFFERENCE_QTY','절대 차이 수량 합계','Total Absolute Difference Quantity','BIGINT','Y','','CK (>= 0)',
   '차이의 절댓값 합계 (IC-347 A). 수량 구분이 다른 차이를 더하는 값이라 추세를 보는 참고용이다. 완료면 NOT NULL (차이 0이면 0). 위 예에서 41.'),
 ]),
 ('비교 조건', [
  ('COMPARISON_RULE_VER','대사 비교 규칙 버전','Reconciliation Comparison Rule Version','VARCHAR(30)','N','','',
   '이 실행이 쓴 비교 규칙 판 (IC-342 A). 애플리케이션 상수를 실행 시작 때 넣는다 (예: `2027.03-1`). 규칙을 바꾸면 버전을 올린다. 예: 보류 건별 대사(IC-298 B)를 배포한 뒤 ⑤의 비교 건수가 300 → 1,200으로 늘어난 이유를 가른다.'),
  ('SCOPE_FILTER_JSON','대사 대상 조건','Partial Reconciliation Scope Filter','JSON','Y','','',
   '범위가 `ALL`이면 NULL, 아니면 NOT NULL (CK, IC-339 A). 예: `{"sku_ids":[4,7,9]}`, `{"style_ids":[12]}`, `{"warehouse_id":2}`(창고 지정, IC-369 A). 내용은 애플리케이션이 검사한다.'),
  ('OPEN_WAREHOUSE_WORK_CNT','진행 중 창고 작업 수','Open Warehouse Work Count at Cutoff','INT','Y','','CK (>= 0)',
   '비교 기준 시각에 대상 창고의 작업 헤더 7종(입고, 입고 검수, 피킹, 선반 이동, 실사, 처분, 세트 작업) 중 상태가 진행 중(대기·완료·취소 제외, 창고 WC-140 B)인 행 수 (IC-341 A, 창고 WC-179 A, IC-536 A, 전 이름 `OPEN_WAREHOUSE_WORK_CNT`). 포장장 대기 로케이션의 수량은 세지 않는다(선반 수량에 이미 있음). 선반은 먼저 바뀌고 원장은 작업이 끝날 때 쌓여(피킹 완료 → 출고 확정, 입고 검수 중) 생기는 시차의 단서다. '
   'INV·WMS 대사 완료면 NOT NULL, 내부 대사는 늘 NULL (CK). 예: 니트 L 차이 −1, 그 시각 피킹 1건(출고 확정 전)·선반 이동 1건·입고 검수 1건이면 3.'),
 ]),
 ('실행 계기', [
  cd('EXECUTION_TRIGGER_CD','대사 실행 계기 코드','Reconciliation Execution Trigger Code',
     desc='정기 / 수동 / 실패 재실행 / 재마감 뒤 재대사 (IC-337 A). 예: 11/28 사은품 대사 실패를 11/29에 다시 돌리면 `RETRY`, 11월 재마감 뒤 11/30 기준 ④를 다시 돌리면 `AFTER_RECLOSE`.', n=20),
  ref('RETRY_OF_RECONCILIATION_RUN_ID','재실행 대상 대사 실행 ID','Retried Reconciliation Run Identifier',
      desc='계기가 실패 재실행이면 다시 돌린 실행, 아니면 NULL (CK, IC-337 A). FK를 걸지 않는다: 재실행이 이어질 때마다 앞 실행을 지울 수 없게 되기 때문이다 (IC-69 A).'),
  ('APPLIED_CLOSING_REVISION_CNT','대사에 적용한 월 마감 수정 횟수','Applied Monthly Closing Revision Count','INT','Y','','CK (>= 0)',
   '기준일이 속한 달의 월 마감 행이 마감·결산 확정이면 그 행의 마감 수정 횟수, 그 밖에는 NULL (IC-338 A). 다른 테이블 값이라 애플리케이션이 실행 시작 때 채운다. '
   '예: 11월 첫 마감 뒤 12/1의 11/30 기준 ④는 0, 12/5 재마감 뒤 12/6의 ④는 1.'),
  ref('BATCH_RUN_ID','배치 실행 ID','Batch Run Identifier',
      desc='이 대사를 돌린 배치 실행 (IC-348 A, 선행 11). 계기가 정기·재마감 뒤 재대사이면 NOT NULL (CK), 수동·재실행은 NULL 허용. 오류 스택으로 바로 가고, 한 배치가 만든 대사를 묶어 본다. 배치 실행 이력 `SYS_BATCH_RUN.BATCH_RUN_ID` 값 참조, FK 없음 (배치 BT-20 A·BT-21 A). 전 이름 `BATCH_EXECUTION_ID`를 다른 도메인과 같은 이름으로 바꿨다 (IC-514 A).'),
 ]),
 ('실패', [
  cd('FAILURE_REASON_CD','대사 실패 사유 코드','Reconciliation Failure Reason Code','Y',
     desc='실패면 NOT NULL, 아니면 NULL (CK, IC-345 A). 원인별로 세고 재실행할 건을 고른다. 단계는 배치 실행 이력의 오류 위치가 맡는다.'),
  ('FAILURE_CN','실패 내용','Failure Content','VARCHAR(667)','Y','','','실패이면 NOT NULL (CK). 구체적 상황을 적는다. 예: "예외 저장 중 교착(MySQL 오류 1213)으로 롤백". 오류 스택은 배치 실행 이력에 둔다.'),
 ]),
 ],
 idx=['IX (`RECONCILIATION_DT`, `RECONCILIATION_TYPE_CD`, `RECONCILIATION_TARGET_CD`) (기준일별 실행 조회, 최근 실행 찾기, IC-344 A)',
      'UK `RECONCILIATION_RUN_KEY_VAL` (같은 실행 요청의 재전달, IC-336 A)',
      'UK 함수 인덱스: 실행 중일 때만 (`RECONCILIATION_TYPE_CD`, `RECONCILIATION_TARGET_CD`, `RECONCILIATION_SCOPE_CD`) (같은 대사의 동시 실행 막기, 전체 대사와 일부 대사는 함께 돌 수 있음, IC-336 A, IC-339 A)',
      'IX `RETRY_OF_RECONCILIATION_RUN_ID`, `BATCH_RUN_ID` (값 참조, IC-337 A, IC-348 A, IC-514 A)'],
 check=['`RECONCILIATION_TYPE_CD`는 대사 8개 값만, 유형-대상 조합 고정 (⑥ = 입고 예정, IC-361 B, ⑦ = 사은품 현재고, IC-537 A)',
        '실행 중이면 `ENDED_AT`, 건수 5개(예정, 비교, 미비교, 차이, 새 예외), `COUNTERPART_ONLY_CNT`, `MAX_ABS_DIFFERENCE_QTY`, `TOTAL_ABS_DIFFERENCE_QTY`, `OPEN_WAREHOUSE_WORK_CNT`, `FAILURE_REASON_CD`, `FAILURE_CN` 모두 NULL (IC-346 A)',
        '완료이면 `ENDED_AT`, `COMPARISON_CUTOFF_AT`, 건수 5개, `MAX_ABS_DIFFERENCE_QTY`, `TOTAL_ABS_DIFFERENCE_QTY` NOT NULL, `EXPECTED_COMPARISON_CNT` = `ACTUAL_COMPARISON_CNT` + `SKIPPED_COMPARISON_CNT`, '
        '`NEW_EXCEPTION_CNT` <= `DIFFERENCE_CNT` <= `ACTUAL_COMPARISON_CNT`, `MAX_ABS_DIFFERENCE_QTY` <= `TOTAL_ABS_DIFFERENCE_QTY`, `FAILURE_REASON_CD`·`FAILURE_CN` NULL (IC-65 B, IC-332 A, IC-333 A, IC-346 A, IC-347 A)',
        '실패이면 `ENDED_AT`, `FAILURE_REASON_CD`, `FAILURE_CN` NOT NULL, `NEW_EXCEPTION_CNT` NULL. 예정·비교·미비교·차이는 계산한 데까지 채울 수 있다 (IC-345 A, IC-346 A)',
        'INV·WMS 대사 완료이면 `COUNTERPART_ONLY_CNT`, `OPEN_WAREHOUSE_WORK_CNT` NOT NULL, 내부 대사이면 둘 다 NULL (IC-334 A, IC-341 A)',
        '`COMPARISON_CUTOFF_AT` >= `STARTED_AT` (NULL이면 통과, IC-340 A)',
        '`RECONCILIATION_SCOPE_CD` = `ALL`이면 `SCOPE_FILTER_JSON` NULL, 아니면 NOT NULL (IC-339 A)',
        '`EXECUTION_TRIGGER_CD` = `RETRY`이면 `RETRY_OF_RECONCILIATION_RUN_ID` NOT NULL, 아니면 NULL (IC-337 A)',
        '`EXECUTION_TRIGGER_CD`가 `SCHEDULED`·`AFTER_RECLOSE`이면 `BATCH_RUN_ID` NOT NULL (IC-348 A, IC-514 A)'])

# =========================================================== 8. 사은품 현재고
table(t='INV_FREEBIE_STOCK', ko='사은품 현재고 (창고별 사은품 수량)', en='Free Gift Stock',
 desc='(창고, 사은품)마다 1행 (IC-42 B, IC-43 B). 주문 사은품으로 주는 품목(예: 에코백)을 센다. 판매 상품 현재고와 같이 "지금 값 ± 증감" UPDATE 한 문장으로만 바꾼다 (2-6 A). '
      '주문이 사은품을 잡으면 `GENERAL_ISSUABLE_QTY >= 수량`을 조건으로 예약을 늘리고(IC-383 A), 0행이면 주문에 사은품을 채우지 않고 주문을 진행한다 (5-6 A, IC-45 C). '
      '확보 기록은 주문 부가 정보(`ORD_ORDER_SUPPLEMENT`)의 사은품 컬럼이 맡는다 (주문 OC-139 A, IC-395 A). '
      '증정 운영 상태, 안전 재고, 소진·입출고 시각, 대표 로케이션은 판매 상품 현재고와 같은 이름과 갱신 규칙을 쓴다 (IC-382 A~IC-389 A).',
 basis='1-1 A, 2-6 A, 5-6 A, IC-42 B~IC-45 C, IC-48 A, IC-49 C, IC-62 C, IC-382 A~IC-395 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='지우지 않는다. 쓰지 않는 사은품도 수량 0 행으로 남긴다 (T-4 A와 같은 재고 수량 행, IC-62 C). 운영을 끝낸 사은품은 증정 종료 상태로 둔다 (IC-382 A, IC-394 B)',
 part='없음', keep='보존 기간 없음 (지우지 않음)',
 cols=[
 ('식별', [
  ('FREEBIE_STOCK_ID','사은품 현재고 고유 식별 번호','Free Gift Stock Unique Identifier',ID,'N','','PK',
   '사은품 원장·월말 스냅샷·입고 예정·재고 예외가 이 ID를 FK로 가리킨다.'),
  fk('WAREHOUSE_ID','창고 식별 번호','Warehouse Identifier','SCM_WAREHOUSE','N','창고 정의서 (IC-381 A, WC-1~WC-12)','창고는 2곳이다 (IC-351 B). 창고 마스터에 FK를 건다 (IC-352 B). 창고 마스터 정의는 WMS 정의서에 있다 (IC-381 A, WMS WC-1~WC-12).'),
  fk('LOCATION_ID','대표 로케이션 식별 번호 (기본 보관·피킹 위치)','Representative Location Identifier (Default Storage and Picking Location)','SCM_WAREHOUSE_LOCATION','Y','창고 정의서 (IC-381 A, WC-1~WC-12)',
     '**이 사은품을 집어 올 기본 선반 1곳.** 이 (창고, 사은품)의 기본 보관·피킹 선반 (IC-389 A, 판매 상품 IC-353 재확인 A와 같은 방식). '
     '같은 창고의, 보관·피킹 용도의, 사용 중인 로케이션이어야 한다(테이블 간 조건이라 애플리케이션 검사 + 매일 검증 배치). '
     '선반별 수량은 담지 않는다. 지정 전이면 NULL. FK 제약은 이 테이블과 같은 2차에 만든다. 예: 이천 에코백은 `A-01-03`.'),
  ('FREEBIE_ITEM_ID','사은품 식별 번호','Free Gift Item Identifier',ID,'N','',FRB,
   '사은품 품목 마스터 `SCM_FREEBIE_ITEM`(창고, 2차, WC-101~WC-128)을 가리킨다 (상품 M-12 C, IC-40 B, IC-525 A). 사용 여부 N인 품목에는 새 현재고 행을 만들지 않는다(앱 검사, 창고 WC-123 A). 판매 상품을 사은품으로 주는 일은 없다 (주문 4-4 A).'),
 ]),
 ('증정 가능·소진', [
  ('GENERAL_ISSUABLE_QTY','신규 증정 가능 수량 (생성 컬럼)','General Issuable Quantity (Generated)',QTY,'N','','생성 컬럼 (VIRTUAL)',
   '**새 주문이 지금 잡을 수 있는 사은품 수 = 증정 중이면 정상 − 예약 − 안전 재고(최소 0), 일시 중지·종료면 0. 예: 정상 120, 예약 20, 안전 재고 10이면 90.**\n'
   '`GENERATED ALWAYS AS (CASE WHEN FREEBIE_ISSUE_STATUS_CD = ACTIVE THEN GREATEST(NORMAL_QTY - RESERVED_QTY - SAFETY_STOCK_QTY, 0) ELSE 0 END) VIRTUAL` (DDL에서는 값에 따옴표, IC-383 A). '
   '생성 컬럼 식은 다른 생성 컬럼을 가리키지 않고 원래 컬럼으로 쓴다 (MY-10 A). 주문 예약 UPDATE의 조건이다 (`GENERAL_ISSUABLE_QTY >= 수량`).'),
  ('AVAILABLE_QTY','증정 가능 수량 (생성 컬럼)','Available Quantity (Generated)',QTY,'N','','생성 컬럼 (VIRTUAL), CK (>= 0)',
   '**정상 중 아직 예약되지 않은 수. 안전 재고와 증정 운영 상태는 보지 않는다. 예: 정상 120, 예약 20이면 100.**\n'
   '`GENERATED ALWAYS AS (NORMAL_QTY - RESERVED_QTY) VIRTUAL`. 누락 재발송 조건(`AVAILABLE_QTY >= 수량`, 안전 재고까지 쓴다, IC-383 A)과 리오더 판정(IC-49 C)에 쓴다.'),
  ('DEPLETED_AT','소진 시작 일시','Depleted Since',TS,'Y','','CK (테이블 수준)',
   '**신규 증정에 쓸 수량이 바닥난 시각.** 최초 증정 가능 일시가 채워진 뒤 정상 − 예약 − 안전 재고가 0 이하가 되는 UPDATE에서 채우고, 양수가 되면 비운다. 소진인 채로 수량만 바뀌면 처음 시각을 유지한다 '
   '(IC-386 A, 판매 상품 `SOLD_OUT_AT`과 같은 방식). 증정 운영 상태는 보지 않는다: 일시 중지는 소진이 아니고 `ISSUE_STATUS_CHANGED_AT`으로 본다. 예: 4/10 15:00에 마지막 1개가 예약되면 그 시각.'),
  ('FIRST_ISSUABLE_AT','최초 증정 가능 일시','First Issuable At',TS,'Y','','CK (테이블 수준)',
   '정상 − 예약 − 안전 재고가 처음 양수가 되는 UPDATE에서 한 번만 채우고 바꾸지 않는다 (IC-386 A, 판매 상품 `FIRST_GENERAL_ORDERABLE_AT`과 같은 방식). '
   '소진 시작 일시의 기준이라 첫 입고 전 행을 소진으로 세지 않는다. 예: 3/2 10:00 첫 구매 입고.'),
 ]),
 ('증정 운영 상태', [
  ('FREEBIE_ISSUE_STATUS_CD','사은품 증정 운영 상태 코드','Free Gift Issue Status Code','VARCHAR(20)','N',"'ACTIVE'",'CK (값 목록)',
   '**이 창고에서 이 사은품을 새 주문에 줄지.** 증정 중 / 일시 중지 / 증정 종료 (IC-382 A). 중지·종료면 신규 증정 가능 수량이 0이다. '
   '중지해도 기존 예약은 자동으로 풀지 않고, 출고할지 해제할지 운영자가 처리한다. 상태 이력은 `SYS_STATUS_HIST`에 남긴다 (공통 결정 6). 새 행은 증정 중. '
   '예: 오염 신고로 품질 확인하는 3일 동안 일시 중지.'),
  cd('ISSUE_STOP_REASON_CD','사은품 증정 중지 사유 코드','Free Gift Issue Stop Reason Code',null='Y',
     desc='실사 중 / 품질 확인 / 창고 작업 중단 / 품목 운영 종료 / 기타 (IC-382 A). 일시 중지·종료면 NOT NULL, 증정 중이면 NULL (CK). 예: 부산 실사 중이라 일시 중지.'),
  ('ISSUE_STOP_REASON_DESC','사은품 증정 중지 사유 설명','Free Gift Issue Stop Reason Description','VARCHAR(167)','Y','','CK (테이블 수준)',
   '사유가 기타면 NOT NULL (CK). 다른 사유에도 적을 수 있다 (IC-382 A). 예: "협력사 봉제 불량 회신 대기".'),
  ('ISSUE_STATUS_CHANGED_AT','증정 운영 상태 변경 일시','Issue Status Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '행을 만들 때와 증정 운영 상태가 바뀔 때만 고친다 (IC-382 A). 예: 10:00에 중지했으면 그 전에 잡힌 예약이 출고 확인 대상이다.'),
 ]),
 ('실물 수량', [
  ('PHYSICAL_TOTAL_QTY','실물 합계 수량 (생성 컬럼)','Physical Total Quantity (Generated)','INT','N','','생성 컬럼 (VIRTUAL)',
   '**창고에 실제로 있는 사은품 수 = 정상 + 불량. 예약분도 창고 안에 있으므로 포함한다. 예: 정상 120, 불량 3이면 123.**\n'
   '`GENERATED ALWAYS AS (NORMAL_QTY + DEFECTIVE_QTY) VIRTUAL` (IC-384 A, 판매 상품 IC-50 A와 같은 이름). INV·WMS 대사의 사은품 실물 범위(IC-48 A)가 이 값이다.'),
  qty('NORMAL_QTY','정상 수량','Normal Quantity','줄 수 있는 실물 (IC-44 B). 예약은 이 안에서 잡는다.'),
  qty('DEFECTIVE_QTY','불량 수량','Defective Quantity','반품으로 돌아온 오염품 등. 폐기·업체 반품 전까지 센다 (IC-44 B). '
      '검수 대기·보류 수량은 두지 않는다: 반품은 받을 때 정상·불량으로 판정하고, 의심분은 일시 중지(IC-382 A)나 불량 전환으로 처리한다 (IC-385 A).'),
  ('DEFECTIVE_SINCE_AT','불량 보관 시작 일시','Defective Since',TS,'Y','','CK (테이블 수준)',
   '불량이 0에서 양수가 되는 UPDATE에서 채우고, 0이 되면 비운다. 불량이 남아 있는 동안 더 들어오거나 일부 처분돼도 처음 시각을 유지한다 (IC-387 A). '
   '개별 불량품의 나이가 아니라 불량이 끊이지 않은 기간이다. 오래된 불량의 처분 누락을 찾는다. 예: 1/5 반품으로 불량 3개가 생겨 4월까지 폐기하지 않았다면 1/5.'),
 ]),
 ('예약 수량', [
  qty('RESERVED_QTY','예약 수량','Reserved Quantity',
      '주문이 잡았지만 아직 출고하지 않은 수 (IC-45 C). 주문 때 +, 출고 때 정상과 함께 −, 취소·결제 만료 때 −. 확보 기록은 주문 부가 정보의 사은품 컬럼이다 (주문 OC-139 A). '
      '같은 주문의 만료·취소 통지가 두 번 와도 한 번만 줄이도록 주문 부가 정보에 사은품 현재고 ID와 예약 상태(예약 중·출고·해제)를 두고, 예약 중에서 처음 바뀐 1행일 때만 이 칸을 줄인다 (주문 OC-362 A~OC-364 A). 내부 대사 ⑦이 예약 중 수량 합계와 맞춘다 (IC-537 A).'),
  ('STOCK_QUANTITY_CHANGED_AT','재고 수량 변경 일시','Stock Quantity Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '정상·불량·예약·안전 재고 중 하나라도 바꾸는 UPDATE에서 같은 문장으로 고친다 (IC-386 A, 판매 상품 IC-24 A와 같은 방식). '
   '예약 변화는 원장에 남지 않으므로(IC-45 C) 수량이 마지막으로 움직인 때는 이 값으로 본다. 리오더 기준·증정 운영 상태만 바꾸면 고치지 않는다. 예: 결제 만료로 예약 1개가 풀린 시각.'),
 ]),
 ('재고 관리 기준', [
  qty('SAFETY_STOCK_QTY','안전 재고 수량','Safety Stock Quantity',
      '**신규 증정에 열지 않고 남겨 두는 수량.** 누락 재발송은 이 수량까지 쓸 수 있다 (IC-383 A, 판매 상품 5-1 B와 같은 방식). '
      '실물을 따로 빼 두는 것이 아니라 숫자로만 남긴다. 새 행은 0. 예: 10이면 정상 120, 예약 20 중 90만 신규 주문에 열린다.'),
  ('REORDER_POINT_QTY','리오더 기준 수량','Reorder Point Quantity',QTY,'Y','','CK (>= 0)',
   'NULL이면 감시하지 않는다. 증정 가능 + Σ 입고 기간 안 진행 중 입고 예정의 남은 수량(예정 − 입고, 음수면 0) <= 이 값이면 `LOW_STOCK` 예외 (IC-49 C, IC-20 B). '
   '입고 기간은 정책값 `STOCK_POLICY.REORDER_LEAD_DAYS_SUPPLY`이고(IC-390 A), 발주 수량은 SCM이 정한다(IC-391 A). 예: 정상 120, 예약 20, 기준 200이면 경보.'),
 ]),
 ('입출고 이력', [
  ('LAST_INBOUND_AT','마지막 구매 입고 일시','Last Purchase Inbound At',TS,'Y','','',
   '구매 입고 원장과 같은 트랜잭션에서 고친다. 반품 입고는 넣지 않는다 (IC-388 B, 판매 상품 IC-1 A와 같은 방식). 재발주 주기를 본다. 예: 2/20.'),
  ('LAST_OUTBOUND_AT','마지막 증정 출고 일시','Last Gift Outbound At',TS,'Y','','',
   '주문 출고 원장과 같은 트랜잭션에서 고친다. 폐기·업체 반품은 넣지 않는다 (IC-388 B). 예약은 쌓이는데 이 값이 오래된 행은 출고가 막힌 것이다. '
   '반품 회수 시각은 배송의 회수 운송장에서 본다.'),
 ]),
 ],
 idx=['UK `UK_INV_FREEBIE_STOCK_WAREHOUSE_FREEBIE_ITEM` (`WAREHOUSE_ID`, `FREEBIE_ITEM_ID`)',
      'IX `LOCATION_ID` (FK, 로케이션을 지우거나 사용 중지하기 전 검사, IC-389 A)',
      'IX `IX_INV_FREEBIE_STOCK_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`) (FK, 품목을 지우기 전 검사, IC-525 A)'],
 check=['`AVAILABLE_QTY >= 0` (정상 >= 예약, IC-45 C). 수량 4개(정상, 불량, 예약, 안전 재고)는 각각 >= 0. 생성 컬럼 3개는 세지 않는다',
        '`FREEBIE_ISSUE_STATUS_CD` = ACTIVE이면 `ISSUE_STOP_REASON_CD` NULL, 아니면 NOT NULL (IC-382 A)',
        '`ISSUE_STOP_REASON_CD` = ETC이면 `ISSUE_STOP_REASON_DESC` NOT NULL. 사유가 NULL이면 조건이 거짓이라 설명은 NULL이어도 통과한다 (IC-382 A)',
        '`FIRST_ISSUABLE_AT IS NOT NULL AND NORMAL_QTY - RESERVED_QTY - SAFETY_STOCK_QTY <= 0`이면 `DEPLETED_AT` NOT NULL, 아니면 NULL. `FIRST_ISSUABLE_AT`이 NULL이면 조건이 거짓이라 `DEPLETED_AT`은 NULL이어야 한다 (IC-386 A, 판매 상품과 같은 CK)',
        '`NORMAL_QTY - RESERVED_QTY - SAFETY_STOCK_QTY > 0`이면 `FIRST_ISSUABLE_AT` NOT NULL (한 번 채우면 비우지 않음, IC-386 A)',
        '`DEFECTIVE_QTY > 0`이면 `DEFECTIVE_SINCE_AT` NOT NULL, 0이면 NULL (IC-387 A)'])

# =========================================================== 9. 사은품 원장
table(t='INV_FREEBIE_LEDGER', ko='사은품 원장 (사은품 수량 변화 1건)', en='Free Gift Ledger',
 desc='사은품 현재고의 정상·불량이 바뀐 사건 1건에 1행 (IC-43 B, IC-46 A). 예약 변화는 남기지 않는다(주문 부가 정보의 사은품 컬럼이 기록, IC-45 C, IC-395 A). 현재고 UPDATE와 같은 트랜잭션에서 넣고, 고치거나 지우지 않는다. '
      '규칙은 판매 상품 수불 원장과 같다: 업무 일자, 같은 사유의 반대 행 정정, 월 마감 (8-2 C, T-6 B, IC-46 A).',
 basis='2-1 A, 2-5 A, 7-7 A, 8-2 C, 8-6 C, T-6 B, IC-43 B, IC-44 B, IC-46 A, IC-48 A, IC-49 C, IC-291 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (원장). 정정은 반대 행으로 한다. 업무 일자가 속한 사업연도의 신고기한 + 5년이 지나면 그 해 행을 매일 배치가 나눠서 DELETE한다 (IC-46 A, IC-291 A, IC-401 A로 파티션 제거에서 바뀜)',
 part='없음 (IC-401 A, IC-46 A 변경). 행이 적어 파티션으로 얻는 것이 적고, FK 3개와 UK 2개(중복 방지 키, 정정 대상)를 업무 일자와 상관없이 지키려고 파티션을 두지 않는다 (MY-7 A)',
 keep='업무 일자가 속한 사업연도의 법인세 신고기한(공통코드 정책값 `STOCK_POLICY.CORPORATE_TAX_FILING_DUE`, 12월 결산이면 다음 해 4월 30일, 외부감사 법인 신고기한 연장 1개월까지 넣음, 공통코드 CM-52 A) + 5년 (IC-46 A, IC-291 A, 국세기본법 85조의3 2항·법인세법 116조 1항의 기산점) [확인 필요: 세무, 결손금 이월 공제 때 더 긴 보존(법인세법 116조 1항 단서)과 수불 원장이 장부·증빙에 해당하는지]',
 cols=[
 ('식별', [
  ('FREEBIE_LEDGER_ID','사은품 원장 고유 식별 번호','Free Gift Ledger Unique Identifier',ID,'N','','PK',''),
  fk('FREEBIE_STOCK_ID','사은품 현재고 식별 번호','Free Gift Stock Identifier','INV_FREEBIE_STOCK','N','','창고와 사은품은 현재고 행에서 읽는다.'),
  cd('FREEBIE_LEDGER_REASON_CD','사은품 수불 사유 코드','Free Gift Ledger Reason Code',
     desc='9개 (IC-46 A, 기초 재고는 IC-497 A). 사유마다 채울 재고를 바꾼 처리 컬럼과 증감 방향을 테이블 수준 CK로 묶는다. 회계 구분은 코드의 `ATTR1`. 가마감 입력 가능은 `ATTR2` (IC-264 A): '
          'Y 4개는 주문 출고, 반품 입고(정상), 반품 입고(불량), 실사 조정이고, N 5개는 구매 입고, 불량 전환, 폐기, 업체 반품, 기초 재고다 (IC-496 A, 판매 상품 IC-277 A와 같은 기준).'),
  ('LEDGER_KEY_VAL','원장 중복 방지 키','Free Gift Ledger Idempotency Key Value','VARCHAR(100)','N','','UK',
   '사유별 형식: `SHIP:{출고 ID}:{사은품 현재고 ID}` 등 (2-5 A와 같은 방식). 기초 재고는 `OPENING:{사은품 현재고 ID}`로 현재고 행마다 1회다 (IC-497 A). 2·3차의 구매 입고·폐기·업체 반품은 `{사유 코드}:{요청 키}:{사은품 현재고 ID}`다(요청 키는 관리자 요청마다 화면이 한 번 발급하는 UUID, 차수-15 A). 업무 일자와 상관없이 한 번만이다 (IC-401 A).'),
  ('BUSINESS_DT','업무 일자','Business Date','DATE','N','','','미마감 달(또는 마감 수정한 달)만 넣을 수 있고, 가마감 달은 가마감 입력 가능 사유만 (IC-264 A, 8-2 C, IC-47 B).'),
 ]),
 ('실물 증감', [
  dqty('NORMAL_DELTA_QTY','정상 수량 증감','Normal Quantity Delta','부호 있음. 예: 구매 입고 +1,000, 주문 출고 −1.'),
  dqty('DEFECTIVE_DELTA_QTY','불량 수량 증감','Defective Quantity Delta','반품 입고(불량)·불량 전환은 +, 폐기·업체 반품은 −.'),
 ]),
 ('재고를 바꾼 처리', [  # IC-321 A
  ref('RECEIPT_ID','재고를 바꾼 창고 입고 작업 식별 번호','Stock-Changing Warehouse Receipt Identifier',desc='구매 입고. 창고 입고 작업이 4차라 2·3차에는 비우고(근거는 속한 입고 예정), 4차부터 필수다(앱 검사, 차수-15 A). 대상은 창고 입고 작업 `SCM_RECEIPT` (값 참조, IC-533 A).'),
  ref('SHIPMENT_ID','재고를 바꾼 배송 출고 식별 번호','Stock-Changing Delivery Shipment Identifier',desc='주문 출고. 배송 출고 트랜잭션에서 넣는다 (1-5 A와 같은 방식).'),
  ref('WAYBILL_ID','재고를 바꾼 회수 운송장 식별 번호','Stock-Changing Pickup Waybill Identifier',desc='반품 입고(정상·불량). 검수 대기 없이 검수 결과로 바로 넣는다 (IC-44 B).'),
  ref('DISPOSAL_WORK_ID','재고를 바꾼 창고 처분 작업 식별 번호','Stock-Changing Warehouse Disposal Work Identifier',desc='폐기, 업체 반품. 창고 처분 작업이 4차라 2·3차에는 비우고 사유 설명을 적으며, 4차부터 필수다(앱 검사, 차수-15 A). 대상은 창고 처분 작업 `SCM_DISPOSAL_WORK` (값 참조, IC-533 A).'),
  fk('STOCK_EXCEPTION_ID','재고를 바꾼 재고 예외 식별 번호','Stock-Changing Stock Exception Identifier','INV_STOCK_EXCEPTION','Y','','실사 조정 (7-7 A, IC-48 A).'),
 ]),
 ('속한 입고 예정', [  # IC-321 A
  fk('INBOUND_PLAN_ID','이 입고가 속한 입고 예정 식별 번호','Inbound Plan Identifier This Receipt Belongs To','INV_INBOUND_PLAN','Y','',
     '구매 입고이면 NOT NULL (CK, IC-49 C, T-5 A와 같은 방식, IC-498 A). 계획 없는 급한 구매도 입고 예정을 먼저 만든다. 구매 입고는 검수 없이 바로 정상이다. 오는 중인 물량을 리오더 판정에서 빼고, 입고 수량을 늘린다.'),
 ]),
 ('정정', [
  ref('REVERSED_FREEBIE_LEDGER_ID','이 행이 취소하는 잘못 입력 원장 식별 번호','Wrong Free Gift Ledger Identifier Canceled by This Row',  # IC-318 A
      desc='**잘못 넣은 원장 행을 반대 부호로 취소하는 행(정정 행)에, 그 잘못 넣은 행의 ID를 넣는다.**\nNOT NULL이면 정정 행이다. 원래 행과 같은 사유, 증감은 반대 (T-6 B와 같은 방식). 한 행은 한 번만 정정한다 (UK). FK 없이 값으로 둔다 (IC-408 C, 판매 상품 원장과 같음).', extra='UK'),
 ]),
 ('세부 사유·승인', [
  cd('ADJUSTMENT_DETAIL_REASON_CD','실사 조정 세부 사유 코드','Stocktake Adjustment Detail Reason Code','Y',desc='사유가 실사 조정이면 NOT NULL (CK, 7-7 A).'),
  cd('DEFECT_REASON_CD','불량 사유 코드','Defect Reason Code','Y',desc='불량 전환이면 NOT NULL (CK, IC-114 A, 판매 상품 원장과 같은 방식).'),
  adm('REQUESTED_ADMIN_USER_ID','조정 요청 관리자 식별 번호','Adjustment Requesting Administrator Identifier',desc='실사 조정이면 NOT NULL (CK, IC-110 A, 판매 상품 원장과 같은 방식). ' + ADM),
  adm('APPROVED_ADMIN_USER_ID','조정 승인 관리자 식별 번호','Adjustment Approving Administrator Identifier',desc='실사 조정의 비교 수량이 적용 승인 기준 수량을 넘으면 필수, 요청 관리자와 같을 수 없다 (7-7 A, IC-110 A, IC-111 A). ' + ADM),
  qty('APPROVAL_THRESHOLD_QTY','적용 승인 기준 수량','Applied Approval Threshold Quantity','실사 조정이면 NOT NULL, 넣는 순간의 정책값 `STOCK_POLICY.STOCKTAKE_APPROVAL_QTY` 복사 (CK, IC-111 A, 판매 상품 원장과 같은 방식).',d='',null='Y',t='INT'),
  ('REASON_NOTE_CN','사유 설명','Reason Note','VARCHAR(167)','Y','','','불량 전환과 정정 행, 처분 작업 번호가 없는 폐기·업체 반품이면 NOT NULL (CK, IC-5 A·IC-16 A와 같은 방식, 차수-15 A). 예: 젖은 파우치 30개 폐기.'),
 ]),
 ],
 idx=['IX (`FREEBIE_STOCK_ID`, `BUSINESS_DT`)', 'IX `INBOUND_PLAN_ID`, `STOCK_EXCEPTION_ID` (FK)', 'IX 재고를 바꾼 처리 컬럼 4개 (값 참조)',
      'UK `LEDGER_KEY_VAL`, UK `REVERSED_FREEBIE_LEDGER_ID` (업무 일자와 상관없이 한 번만, IC-401 A)'],
 check=['사유별 재고를 바꾼 처리: 처리 컬럼 5개 중 사유에 맞는 하나만 NOT NULL. 구매 입고(`RECEIPT_ID`)와 폐기·업체 반품(`DISPOSAL_WORK_ID`)은 그 칸이 NULL이어도 되고 다른 처리 컬럼은 모두 NULL이다(2·3차에는 창고 작업이 없음, 4차부터 앱 검사로 필수, 차수-15 A). 불량 전환과 기초 재고(IC-497 A)는 모두 NULL', '폐기·업체 반품이고 `DISPOSAL_WORK_ID`가 NULL이면 `REASON_NOTE_CN` NOT NULL (차수-15 A)', '사유별 증감 방향 고정. 정정 행은 반대', '증감 2개가 모두 0인 행은 막는다',
        '구매 입고이면 `INBOUND_PLAN_ID` NOT NULL, 아니면 NULL', '`BUSINESS_DT <= DATE(CREATED_AT)`',
        '실사 조정이면 `REQUESTED_ADMIN_USER_ID`, `APPROVAL_THRESHOLD_QTY` NOT NULL. 실사 조정이 아니면 이 둘과 `APPROVED_ADMIN_USER_ID` 모두 NULL (IC-118 A). 자기 승인 금지. 비교 수량(정상·불량의 늘어난 합과 줄어든 합 중 큰 값) > 기준이면 `APPROVED_ADMIN_USER_ID` NOT NULL (IC-110 A, IC-111 A)',
        '세부 사유가 분실·파손이면 정상 + 불량 증감 < 0, 초과 발견이면 > 0. 정정 행(`REVERSED_FREEBIE_LEDGER_ID` NOT NULL)은 반대로 본다 (IC-113 A, IC-115 A)', '불량 전환이면 `DEFECT_REASON_CD` NOT NULL, 아니면 NULL (IC-114 A)'])

# =========================================================== 10. 사은품 월말 스냅샷
table(t='INV_FREEBIE_MONTHLY_SNAPSHOT', ko='사은품 월말 스냅샷 (월말 수량과 월 수불)', en='Free Gift Month-End Snapshot',
 desc='월 마감 때 사은품 현재고 행마다 1행 (IC-47 B). 월말 수량과 그 달의 사유별 수불을 남겨, 원장이 지워진 뒤에도 결산 확정 + 10년짜리 월 수불부가 된다 (8-6 C와 같은 기준). '
      '월 마감을 수정하면 그 달 이후 행을 원장으로 다시 계산한다 (8-2 C, IC-15 A와 같은 방식).',
 basis='8-2 C, 8-6 C, IC-7 A, IC-15 A, IC-47 B, IC-292 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='그 달 월 마감 행의 결산 확정 일시 + 10년이 지난 행을 일 배치가 나눠서 DELETE한다 (행이 적어 파티션 없음, IC-292 A)',
 part='없음 (사은품 수 × 12행/년)', keep='결산 확정 + 10년 (IC-47 B, IC-292 A, 판매 상품 월말 스냅샷과 같음) [확인 필요: 세무·회계, 상법 33조 상업장부 해당 여부]',
 cols=[
 ('식별', [
  ('FREEBIE_MONTHLY_SNAPSHOT_ID','사은품 월말 스냅샷 고유 식별 번호','Free Gift Month-End Snapshot Unique Identifier',ID,'N','','PK',''),
  fk('FREEBIE_STOCK_ID','사은품 현재고 식별 번호','Free Gift Stock Identifier','INV_FREEBIE_STOCK'),
  ('SNAPSHOT_YM','스냅샷 연월','Snapshot Year-Month','VARCHAR(6)','N','','CK (YYYYMM)','마감한 달. (`FREEBIE_STOCK_ID`, `SNAPSHOT_YM`) UK.'),
 ]),
 ('월말 수량', [
  qty('NORMAL_QTY','정상 수량','Normal Quantity'),
  qty('DEFECTIVE_QTY','불량 수량','Defective Quantity'),
 ]),
 ('월 수불', [
  qty('MONTH_INBOUND_QTY','월 입고 수량','Monthly Inbound Quantity','구매 입고 + 반품 입고 (IC-7 A와 같은 방식).'),
  qty('MONTH_OUTBOUND_QTY','월 출고 수량','Monthly Outbound Quantity','주문 출고 (양수로 적음).'),
  qty('MONTH_DISPOSAL_QTY','월 처분 수량','Monthly Disposal Quantity','폐기 + 업체 반품 (양수로 적음).'),
  ('MONTH_ADJUST_QTY','월 조정 수량','Monthly Adjustment Quantity',QTY,'N','0','','실사 조정 합계 (부호 있음). 전월말 + 입고 − 출고 − 처분 + 조정 = 당월말.'),
 ]),
 ],
 idx=['UK (`FREEBIE_STOCK_ID`, `SNAPSHOT_YM`)'],
 check=['수량과 월 입고·출고·처분은 각각 >= 0. 월 조정은 부호 있음'])

# =========================================================== 11. 운영자재 현재고
table(t='INV_SUPPLY_STOCK', ko='운영자재 현재고 (창고별 포장재·수선 부자재 수량)', en='Operating Supply Stock',
 desc='(창고, 운영자재)마다 1행 (IC-42 B, IC-43 B). 포장재(택배 박스 등)와 수선 부자재(단추, 실)를 센다. 주문이 잡지 않으므로 예약 수량이 없다. '
      '줄어드는 것은 포장재 사용(하루 사용량 일괄)과 수선 사용(수선 건마다), 폐기, 실사 조정이다 (T-7 A, IC-46 A).',
 basis='1-1 A, 2-6 A, T-7 A, IC-22 A, IC-42 B~IC-44 B, IC-46 A, IC-48 A, IC-49 C',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='지우지 않는다. 쓰지 않는 자재도 수량 0 행으로 남긴다',
 part='없음', keep='보존 기간 없음 (지우지 않음)',
 cols=[
 ('식별', [
  ('SUPPLY_STOCK_ID','운영자재 현재고 고유 식별 번호','Operating Supply Stock Unique Identifier',ID,'N','','PK',
   '운영자재 원장·월말 스냅샷·입고 예정·재고 예외가 이 ID를 FK로 가리킨다.'),
  fk('WAREHOUSE_ID','창고 식별 번호','Warehouse Identifier','SCM_WAREHOUSE','N','창고 정의서 (IC-381 A, WC-1~WC-12)','창고는 2곳이다 (IC-351 B). 창고 마스터에 FK를 건다 (IC-352 B). 창고 마스터 정의는 WMS 정의서에 있다 (IC-381 A, WMS WC-1~WC-12).'),
  ('SUPPLY_ITEM_ID','운영자재 식별 번호','Operating Supply Item Identifier',ID,'N','',SUP,'운영자재 품목 마스터 `SCM_SUPPLY_ITEM`(창고, 4차, WC-101~WC-128)을 가리킨다 (IC-40 B, IC-525 A). 사용 여부 N인 품목에는 새 현재고 행을 만들지 않는다(앱 검사, 창고 WC-123 A).'),
 ]),
 ('수량', [
  qty('NORMAL_QTY','정상 수량','Normal Quantity','쓸 수 있는 수 (IC-44 B). 못 쓰는 것은 바로 폐기 원장으로 뺀다. 예: 비에 젖은 박스 50개.'),
 ]),
 ('리오더', [
  ('REORDER_POINT_QTY','리오더 기준 수량','Reorder Point Quantity',QTY,'Y','','CK (>= 0)',
   'NULL이면 감시하지 않는다. 정상 + Σ 입고 기간 안 진행 중 입고 예정의 남은 수량(예정 − 입고) <= 이 값이면 `LOW_STOCK` 예외 (IC-49 C, IC-20 B). 예: 택배 박스(소) 정상 2,000, 기준 3,000이면 경보.'),
 ]),
 ('사용 시각', [
  ('LAST_USED_AT','마지막 사용 일시','Last Used At',TS,'Y','','',
   '포장재 사용·수선 사용 원장과 같은 트랜잭션에서 원장 기록 일시로 갱신한다 (IC-22 A의 뜻을 옮김, IC-499 A). 구매 입고·폐기·실사 조정·기초 재고는 넣지 않는다. 포장재 일 집계는 다음 날 새벽에 들어온 시각이다. '
   '장기 미사용 자재를 뽑는다. 원장이 보존 기간 뒤 지워져도 남는다. 예: 지난 시즌 전용 박스는 폐기가 있어도 8월 사용 일시 그대로다.'),
 ]),
 ],
 idx=['UK `UK_INV_SUPPLY_STOCK_WAREHOUSE_SUPPLY_ITEM` (`WAREHOUSE_ID`, `SUPPLY_ITEM_ID`)',
      'IX `IX_INV_SUPPLY_STOCK_SUPPLY_ITEM_ID` (`SUPPLY_ITEM_ID`) (FK, 품목을 지우기 전 검사, IC-525 A)'],
 check=['`NORMAL_QTY >= 0`'])

# =========================================================== 12. 운영자재 원장
table(t='INV_SUPPLY_LEDGER', ko='운영자재 원장 (운영자재 수량 변화 1건)', en='Operating Supply Ledger',
 desc='운영자재 현재고의 정상 수량이 바뀐 사건 1건에 1행 (IC-43 B, IC-46 A). 포장재 사용은 하루 사용량을 일괄로, 수선 사용은 수선 건마다 넣는다 (T-7 A). '
      '규칙은 판매 상품 수불 원장과 같다: 업무 일자, 같은 사유의 반대 행 정정, 월 마감 (8-2 C, T-6 B, IC-46 A).',
 basis='2-1 A, 2-5 A, 3-8 A, 7-7 A, 8-2 C, 8-6 C, T-6 B, T-7 A, IC-43 B, IC-46 A, IC-48 A, IC-49 C, IC-291 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않는다 (원장). 정정은 반대 행으로 한다. 업무 일자가 속한 사업연도의 신고기한 + 5년이 지나면 그 해 행을 매일 배치가 나눠서 DELETE한다 (IC-46 A, IC-291 A, IC-401 A로 파티션 제거에서 바뀜)',
 part='없음 (IC-401 A, IC-46 A 변경). 포장재는 하루 1행이라 행이 적어 파티션으로 얻는 것이 적고, FK 3개와 UK 2개(중복 방지 키, 정정 대상)를 업무 일자와 상관없이 지키려고 파티션을 두지 않는다 (MY-7 A)',
 keep='업무 일자가 속한 사업연도의 법인세 신고기한(공통코드 정책값 `STOCK_POLICY.CORPORATE_TAX_FILING_DUE`, 12월 결산이면 다음 해 4월 30일, 외부감사 법인 신고기한 연장 1개월까지 넣음, 공통코드 CM-52 A) + 5년 (IC-46 A, IC-291 A, 국세기본법 85조의3 2항·법인세법 116조 1항의 기산점) [확인 필요: 세무, 결손금 이월 공제 때 더 긴 보존(법인세법 116조 1항 단서)과 수불 원장이 장부·증빙에 해당하는지]',
 cols=[
 ('식별', [
  ('SUPPLY_LEDGER_ID','운영자재 원장 고유 식별 번호','Operating Supply Ledger Unique Identifier',ID,'N','','PK',''),
  fk('SUPPLY_STOCK_ID','운영자재 현재고 식별 번호','Operating Supply Stock Identifier','INV_SUPPLY_STOCK','N','','창고와 자재는 현재고 행에서 읽는다.'),
  cd('SUPPLY_LEDGER_REASON_CD','운영자재 수불 사유 코드','Operating Supply Ledger Reason Code',
     desc='6개 (IC-46 A, 기초 재고는 IC-497 A). 사유마다 채울 재고를 바꾼 처리 컬럼과 증감 방향을 테이블 수준 CK로 묶는다. 회계 구분은 코드의 `ATTR1`. 가마감 입력 가능은 `ATTR2` (IC-264 A): '
          'Y 2개는 포장재 사용(운송장 박스 규격 수로 다음 날 일괄 차감, IC-527 A·IC-529 A), 실사 조정이고, N 4개는 구매 입고, 수선 사용, 폐기, 기초 재고다 (IC-496 A, 판매 상품 IC-277 A와 같은 기준).'),
  ('LEDGER_KEY_VAL','원장 중복 방지 키','Operating Supply Ledger Idempotency Key Value','VARCHAR(100)','N','','UK',
   '사유별 형식: `PACK:{사용 일자}:{운영자재 현재고 ID}`(하루 한 번, IC-529 A, 창고 WC-166 B), `REPAIR:{클레임 상품 ID}:{운영자재 현재고 ID}`(수선 클레임 상품마다 부자재 하나에 1행, 클레임 CL-29 A·CL-30 A, IC-511 A) 등. 기초 재고는 `OPENING:{운영자재 현재고 ID}`로 현재고 행마다 1회다 (IC-497 A). 업무 일자와 상관없이 한 번만이다 (IC-401 A).'),
  ('BUSINESS_DT','업무 일자','Business Date','DATE','N','','','미마감 달(또는 마감 수정한 달)만 넣을 수 있고, 가마감 달은 가마감 입력 가능 사유만 (IC-264 A, 8-2 C, IC-47 B).'),
 ]),
 ('실물 증감', [
  dqty('NORMAL_DELTA_QTY','정상 수량 증감','Normal Quantity Delta','부호 있음. 예: 포장재 사용 −380, 수선 사용 −2.'),
 ]),
 ('재고를 바꾼 처리', [  # IC-321 A
  ref('RECEIPT_ID','재고를 바꾼 창고 입고 작업 식별 번호','Stock-Changing Warehouse Receipt Identifier',desc='구매 입고. 대상은 창고 입고 작업 `SCM_RECEIPT` (값 참조, IC-533 A).'),
  ref('CLAIM_ITEM_ID','재고를 바꾼 클레임 상품 식별 번호','Stock-Changing Claim Item Identifier',desc='수선 사용 (3-8 A, T-7 A). 수선은 클레임 유형이고 처리 ID는 수선 클레임 상품 `CLM_CLAIM_ITEM`(이름 후보) ID다. 값 참조, FK 없음 (클레임 CL-29 A·CL-30 A, IC-511 A, 전 이름 `CLAIM_REPAIR_ID`).'),
  ref('DISPOSAL_WORK_ID','재고를 바꾼 창고 처분 작업 식별 번호','Stock-Changing Warehouse Disposal Work Identifier',desc='폐기. 대상은 창고 처분 작업 `SCM_DISPOSAL_WORK` (값 참조, IC-533 A).'),
  fk('STOCK_EXCEPTION_ID','재고를 바꾼 재고 예외 식별 번호','Stock-Changing Stock Exception Identifier','INV_STOCK_EXCEPTION','Y','','실사 조정 (7-7 A, IC-48 A).'),
 ]),
 ('속한 입고 예정', [  # IC-321 A
  fk('INBOUND_PLAN_ID','이 입고가 속한 입고 예정 식별 번호','Inbound Plan Identifier This Receipt Belongs To','INV_INBOUND_PLAN','Y','',
     '구매 입고이면 NOT NULL (CK, IC-49 C, T-5 A와 같은 방식, IC-498 A). 계획 없는 급한 구매도 입고 예정을 먼저 만든다. 구매 입고는 검수 없이 바로 정상이다.'),
 ]),
 ('정정', [
  ref('REVERSED_SUPPLY_LEDGER_ID','이 행이 취소하는 잘못 입력 원장 식별 번호','Wrong Operating Supply Ledger Identifier Canceled by This Row',  # IC-318 A
      desc='**잘못 넣은 원장 행을 반대 부호로 취소하는 행(정정 행)에, 그 잘못 넣은 행의 ID를 넣는다.**\nNOT NULL이면 정정 행이다. 원래 행과 같은 사유, 증감은 반대 (T-6 B와 같은 방식). 한 행은 한 번만 정정한다 (UK). FK 없이 값으로 둔다 (IC-408 C, 판매 상품 원장과 같음).', extra='UK'),
 ]),
 ('세부 사유·승인', [
  cd('ADJUSTMENT_DETAIL_REASON_CD','실사 조정 세부 사유 코드','Stocktake Adjustment Detail Reason Code','Y',desc='사유가 실사 조정이면 NOT NULL (CK, 7-7 A).'),
  adm('REQUESTED_ADMIN_USER_ID','조정 요청 관리자 식별 번호','Adjustment Requesting Administrator Identifier',desc='실사 조정이면 NOT NULL (CK, IC-110 A, 판매 상품 원장과 같은 방식). ' + ADM),
  adm('APPROVED_ADMIN_USER_ID','조정 승인 관리자 식별 번호','Adjustment Approving Administrator Identifier',desc='실사 조정의 비교 수량이 적용 승인 기준 수량을 넘으면 필수, 요청 관리자와 같을 수 없다 (7-7 A, IC-110 A, IC-111 A). ' + ADM),
  qty('APPROVAL_THRESHOLD_QTY','적용 승인 기준 수량','Applied Approval Threshold Quantity','실사 조정이면 NOT NULL, 넣는 순간의 정책값 `STOCK_POLICY.STOCKTAKE_APPROVAL_QTY` 복사 (CK, IC-111 A, 판매 상품 원장과 같은 방식).',d='',null='Y',t='INT'),
  ('REASON_NOTE_CN','사유 설명','Reason Note','VARCHAR(167)','Y','','','정정 행이면 NOT NULL (CK, IC-16 A와 같은 방식).'),
 ]),
 ],
 idx=['IX (`SUPPLY_STOCK_ID`, `BUSINESS_DT`)', 'IX `INBOUND_PLAN_ID`, `STOCK_EXCEPTION_ID` (FK)', 'IX 재고를 바꾼 처리 컬럼 3개 (값 참조, IC-529 A로 포장재 사용 집계를 뺌)',
      'UK `LEDGER_KEY_VAL`, UK `REVERSED_SUPPLY_LEDGER_ID` (업무 일자와 상관없이 한 번만, IC-401 A)'],
 check=['사유별 재고를 바꾼 처리: 처리 컬럼 4개 중 사유에 맞는 하나만 NOT NULL. 기초 재고(IC-497 A)와 포장재 사용(IC-529 A)은 모두 NULL', '사유별 증감 방향 고정. 정정 행은 반대', '증감이 0인 행은 막는다',
        '구매 입고이면 `INBOUND_PLAN_ID` NOT NULL, 아니면 NULL', '`BUSINESS_DT <= DATE(CREATED_AT)`',
        '실사 조정이면 `REQUESTED_ADMIN_USER_ID`, `APPROVAL_THRESHOLD_QTY` NOT NULL. 실사 조정이 아니면 이 둘과 `APPROVED_ADMIN_USER_ID` 모두 NULL (IC-118 A). 자기 승인 금지. `ABS(NORMAL_DELTA_QTY)` > 기준이면 `APPROVED_ADMIN_USER_ID` NOT NULL (IC-110 A, IC-111 A)',
        '세부 사유가 분실·파손이면 정상 증감 < 0, 초과 발견이면 > 0. 정정 행(`REVERSED_SUPPLY_LEDGER_ID` NOT NULL)은 반대로 본다 (IC-113 A, IC-115 A)',
        '테이블 간 조건 (애플리케이션 검사 + 매일 검증 배치, IC-526 A): 포장재 사용이면 현재고의 운영자재 품목 종류 대분류(`SUPPLY_ITEM_TYPE` `ATTR1`)가 `PACKAGING`, 수선 사용이면 `REPAIR_MATERIAL` (창고 WC-114 A). 정정 행은 원래 행의 사유를 따른다'])

# =========================================================== 13. 운영자재 월말 스냅샷
table(t='INV_SUPPLY_MONTHLY_SNAPSHOT', ko='운영자재 월말 스냅샷 (월말 수량과 월 수불)', en='Operating Supply Month-End Snapshot',
 desc='월 마감 때 운영자재 현재고 행마다 1행 (IC-47 B). 월말 수량과 그 달의 사유별 수불을 남겨 10년짜리 월 수불부가 된다. 월 마감을 수정하면 그 달 이후 행을 원장으로 다시 계산한다.',
 basis='8-2 C, 8-6 C, IC-7 A, IC-15 A, IC-47 B, IC-292 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='그 달 월 마감 행의 결산 확정 일시 + 10년이 지난 행을 일 배치가 나눠서 DELETE한다 (행이 적어 파티션 없음, IC-292 A)',
 part='없음 (자재 수 × 12행/년)', keep='결산 확정 + 10년 (IC-47 B, IC-292 A) [확인 필요: 세무·회계, 상법 33조 상업장부 해당 여부]',
 cols=[
 ('식별', [
  ('SUPPLY_MONTHLY_SNAPSHOT_ID','운영자재 월말 스냅샷 고유 식별 번호','Operating Supply Month-End Snapshot Unique Identifier',ID,'N','','PK',''),
  fk('SUPPLY_STOCK_ID','운영자재 현재고 식별 번호','Operating Supply Stock Identifier','INV_SUPPLY_STOCK'),
  ('SNAPSHOT_YM','스냅샷 연월','Snapshot Year-Month','VARCHAR(6)','N','','CK (YYYYMM)','마감한 달. (`SUPPLY_STOCK_ID`, `SNAPSHOT_YM`) UK.'),
 ]),
 ('월말 수량', [
  qty('NORMAL_QTY','정상 수량','Normal Quantity'),
 ]),
 ('월 수불', [
  qty('MONTH_INBOUND_QTY','월 입고 수량','Monthly Inbound Quantity','구매 입고.'),
  qty('MONTH_USE_QTY','월 사용 수량','Monthly Use Quantity','포장재 사용 + 수선 사용 (양수로 적음).'),
  qty('MONTH_DISPOSAL_QTY','월 폐기 수량','Monthly Disposal Quantity','양수로 적음.'),
  ('MONTH_ADJUST_QTY','월 조정 수량','Monthly Adjustment Quantity',QTY,'N','0','','실사 조정 합계 (부호 있음). 전월말 + 입고 − 사용 − 폐기 + 조정 = 당월말.'),
 ]),
 ],
 idx=['UK (`SUPPLY_STOCK_ID`, `SNAPSHOT_YM`)'],
 check=['수량과 월 입고·사용·폐기는 각각 >= 0. 월 조정은 부호 있음'])

# =========================================================== 18. 재고 등급 기준 (2026-12-02 IC-309~IC-317)
table(t='INV_STOCK_GRADE_STANDARD', ko='재고 등급 기준 (등급별 판정 비율과 안전 재고·리오더 기준 기본값)', en='Stock Grade Standard',
 desc='재고 등급(A·B·C)과 등급 없음마다, 적용 기간마다 1행 (IC-309 A, IC-310 A). 등급을 매기는 판매 상위 누적 비율과, 현재고 새 행·등급이 바뀐 행에 넣는 안전 재고·리오더 기준 기본값을 이름 있는 컬럼으로 둔다. 공통코드 `ATTR1`~`ATTR3`에 두던 값을 옮겼고 공통코드 그룹 `STOCK_GRADE_CD`는 두지 않는다 (IC-313 B). '
      '값을 바꾸면 기존 행의 적용 종료일을 새 시작일 전날로 채우고 새 행을 만든다. 지난 버전 행은 고치지 않는다(안전 재고 변경 이력이 적용 등급과 변경 일시로 그때 유효한 행을 찾기 때문, IC-314 B). 같은 등급의 적용 기간은 겹치지 않는다(애플리케이션 검사 + 매일 검증). '
      '적용 시작일이 오늘이면 등록 작업이, 미래면 그날 일 배치가 수동 지정 N인 현재고에 새 기본값을 적용한다(사유 기본값 변경 적용, 작업 키 `GRADE_STD:{기준 ID}:`, IC-315 A). '
      '1차에는 등급 없음 행만 새 현재고 행 기본값에 쓰고, A·B·C 행은 2차 월 등급 배치부터 쓴다 (IC-317 A). 예: A 상위 20%·안전 재고 10·리오더 30, 등급 없음 안전 재고 0·리오더 NULL(값은 정책값 [가정]). '
      'A·B·C는 늘 같은 적용 시작일로 한 트랜잭션에서 함께 발행하고(A 값만 바꿔도 B·C를 같은 값으로 새 버전), 같은 시작일의 A·B·C가 한 산정 규칙 묶음이다. 등급 산정 규칙 값은 세 행에 같은 값으로 둔다. 등급 없음은 따로 버전을 낸다 (IC-453 C). '
      '개정마다 직전 버전·사유·승인·재검토 예정일을 남기고(IC-449 A~IC-452 A), 기본값을 현재고에 다 적용하면 적용 완료 일시·바꾼 행 수를 채운다(지난 버전 행 수정 금지의 예외, IC-463 A).',
 basis='IC-4 A 변경, IC-309 A~IC-317 A, 5-1 B, IC-19 A, IC-77 B, IC-128 A, IC-449 A~IC-452 A, IC-453 C, IC-454 A~IC-465 A, 규칙 4(마스터 테이블), 회원 `MBR_GRADE`와 같은 구조',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='논리 삭제 (마스터, 선행 4). 버전 행은 지우지 않고 적용 종료일·사용 여부로 끝낸다',
 part='없음 (등급 4개 × 버전)', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('STOCK_GRADE_STANDARD_ID','재고 등급 기준 ID','Stock Grade Standard Unique Identifier',ID,'N','','PK',''),
  ('STANDARD_GRADE_CD','기준 등급 코드','Standard Grade Code','VARCHAR(10)','N','','CK (값 목록), UK1',
   'A, B, C와 등급 없음(`NONE`). 현재고·안전 재고 변경 이력의 등급 컬럼은 A·B·C와 NULL(판매 이력 없음)을 쓰고, 기본값을 찾을 때만 NULL을 `NONE`으로 읽는다 (IC-312 A). 같은 등급의 여러 버전이 공유한다.'),
  ('GRADE_NM','등급 이름','Grade Name','VARCHAR(34)','N','','','화면 표시용. 예: "A 등급 (상위 판매)".'),
  ('SORT_SN','정렬 순서','Sort Sequence','INT','N','','CK (>= 1)','A 1, B 2, C 3, 등급 없음 4.'),
 ]),
 ('적용 기간·사용', [
  ('APPLY_START_DT','적용 시작일','Apply Start Date','DATE','N','','UK1','이 버전이 유효해지는 날. 미래 날짜로 미리 등록할 수 있다 (IC-315 A).'),
  ('APPLY_END_DT','적용 종료일','Apply End Date','DATE','Y','','','NULL이면 계속 유효. 새 버전을 만들 때 새 시작일 전날로 채운다. 시작일보다 이를 수 없다 (CK).'),
  yn('USE_YN','사용 여부','Use Flag','Y','N이면 기본값 적용·등급 판정에 쓰지 않는다 (선행 4).'),
 ]),
 ('기준값', [
  ('SALES_TOP_CUMULATIVE_RT','판매 상위 누적 비율 상한','Sales Top Cumulative Rate Upper Bound (Percent)','DECIMAL(5,2)','Y','','CK (0~100)',
   '이 등급 구간의 상한. 비율은 계산 기준(`GRADE_BAND_BASIS_CD`)대로 SKU 순위 비율이나 판매 수량 누계 비율이고, 판매 수량 누계면 경계 규칙(포함 전 누계 < 상한, 포함 후 누계 ≤ 상한)으로 비교한다 (IC-454 A). 위 등급 상한을 넘고 이 값 안이면 이 등급. '
   '예: A 20, B 50, C 100, 판매량 60·20·10·7·3장을 판매 수량 누계 포함 전으로 보면 60장 SKU만 A. 등급 없음이면 NULL, A·B·C면 NOT NULL (CK). 같은 묶음 안 0 < A < B < C = 100은 발행 때 앱 검사 + 매일 검증 (IC-453 C). '
   '지금까지의 설명 "누적 비율이 이 값 이하"는 판매 수량 누계로 읽으면 판매 1위가 C가 되어 고쳤다(IC-454 A).'),
  ('DEFAULT_SAFETY_STOCK_QTY','기본 안전 재고 수량','Default Safety Stock Quantity',QTY,'N','0','CK (>= 0)',
   '출고 센터의 새 현재고 행과, 등급이 바뀐 행·기준이 바뀐 행 중 안전 재고 수동 지정 N인 행에 넣는 값 (5-1 B, IC-19 A). 보관 센터 행은 보관 센터 기본값을 쓴다 (IC-459 A). '
   '안전 재고 산정 방식이 판매 일수 기준이면 관측 기간 판매가 0인 SKU에 넣는 값이다 (IC-460 A).'),
  ('DEFAULT_REORDER_POINT_QTY','기본 리오더 기준 수량','Default Reorder Point Quantity',QTY,'Y','','CK (>= 0)',
   '출고 센터의 새 현재고 행과, 리오더 기준 수동 지정 N인 행에 넣는 값. NULL이면 감시하지 않는다 (IC-3 A, IC-19 A). 보관 센터 행은 보관 센터 기본값 (IC-459 A). 산정 방식이 조달 소요 기준이면 쓰지 않는다 (IC-461 A).'),
  qty('STORAGE_DEFAULT_SAFETY_STOCK_QTY','보관 센터 기본 안전 재고 수량','Storage Center Default Safety Stock Quantity',
      '보관 센터(고객 출고를 하지 않는 창고, IC-351 B)의 새 현재고 행과 수동 지정 N인 행에 넣는 안전 재고 (IC-459 A). 창고 역할은 창고 마스터에서 읽는다. 남은 수량·품절은 두 창고 일반 주문 가능 합계로 보므로, 0이면 교환 대비분이 출고 센터에만 남는다. '
      '예: 코트 BK-M A 등급, 이천 정상 20·부산 10, 출고 센터 기본 5·보관 센터 0이면 15 + 10 = 25가 일반 주문에 열린다. 안전 재고 계산값(IC-460 A)은 보관 센터 행에 넣지 않는다.'),
  qty('STORAGE_DEFAULT_REORDER_POINT_QTY','보관 센터 기본 리오더 기준 수량','Storage Center Default Reorder Point Quantity',
      '보관 센터의 새 현재고 행과 리오더 기준 수동 지정 N인 행에 넣는 값. NULL이면 감시하지 않아, 리오더 경보를 출고 센터 행 하나로 모은다 (IC-459 A). 리오더 계산값(IC-461 A)은 넣지 않는다.',d='',null='Y'),
  ('NO_OUTBOUND_REVIEW_DAY_CNT','장기 무출고 검토 기준 일수','No-Outbound Review Day Count','INT','Y','','CK (>= 1)',
   '마지막 출고(`INV_STOCK.LAST_OUTBOUND_AT`, 출고가 없던 행은 `FIRST_GENERAL_ORDERABLE_AT`) 뒤 이 일수가 지난 이 등급 행을 월 추출 배치(IC-75 A)가 장기 재고 검토(정리 판매·처분 후보) 목록에 올린다. NULL이면 뽑지 않는다 (IC-462 A, IC-311 A 변경). '
   '등급마다 다른 값이고 등급 없음 행도 쓸 수 있다. 예: C 90, B 120, A NULL → 마지막 출고 8/20인 C 코트 CM-M은 11/18 목록에 오른다.'),
 ]),
 ('등급 산정 규칙 (A·B·C 공통, IC-453 C)', [
  cd('GRADE_BAND_BASIS_CD','등급 구간 비율 계산 기준 코드','Grade Band Basis Code','Y',
     desc='상한 비율을 SKU 순위 비율로 셀지 판매 수량 누계 비율로 셀지 (IC-454 A). A·B·C NOT NULL, 등급 없음 NULL (CK). 예: 판매량 60·20·10·7·3장이면 SKU 순위 비율은 20·40·60·80·100%.'),
  cd('CUMULATIVE_BOUNDARY_RULE_CD','누계 경계 비교 규칙 코드','Cumulative Boundary Rule Code','Y',
     desc='판매 수량 누계 비율일 때만 NOT NULL (CK, IC-454 A). 포함 전 누계 < 상한이면 그 등급(1위 60장은 포함 전 0%라 A), 포함 후 누계 ≤ 상한이면 그 등급(1위가 60%라 C).'),
  ('SALES_LOOKBACK_MONTH_CNT','판매 실적 관측 개월 수','Sales Lookback Month Count','INT','Y','','CK (1~24)',
   '산정 연월을 포함한 직전 N개 달력월의 판매로 산정한다 (IC-455 A, IC-4 A의 "지난 3개월"). A·B·C NOT NULL, 등급 없음 NULL (CK). 예: 산정 연월 202611, 3이면 2026-09-01~11-30.'),
  cd('SALES_MEASURE_CD','등급 산정 판매 수량 기준 코드','Sales Measure Code','Y',
     desc='판매 집계 `PRD_SKU_SALES_DAILY_STAT`의 주문 수량으로 볼지, 주문 − 취소 − 반품인 순판매 수량으로 볼지 (IC-455 A). A·B·C NOT NULL, 등급 없음 NULL (CK). 예: 주문 100, 취소 20, 반품 15 → 100 또는 65. 취소·반품은 발생일(취소 처리 일시, 반품 완료 일시) 행에 잡힌다(상품 PC-337 A).'),
  cd('GRADE_COHORT_SCOPE_CD','등급 비교 대상 범위 코드','Grade Cohort Scope Code','Y',
     desc='전체 판매 SKU를 한 집단으로 비교할지 관리 분류 중분류마다 따로 비교할지 (IC-456 A). A·B·C NOT NULL, 등급 없음 NULL (CK). 등급은 SKU 단위로 매기고 같은 SKU의 창고 행에 같은 등급을 넣는다. 예: 3개월 40장 코트는 전체에서는 C, 아우터 중분류에서는 A.'),
  cd('SALES_TIE_RULE_CD','판매 수량 동점 처리 규칙 코드','Sales Tie Rule Code','Y',
     desc='구간 경계에서 판매량이 같은 SKU의 처리 (IC-456 A). A·B·C NOT NULL, 등급 없음 NULL (CK). 동점 동일 등급이면 같은 판매량은 같은 순위·누계, SKU 번호순이면 번호가 작은 SKU가 앞. 예: 니트 NV-M·NV-L 둘 다 40장.'),
  ('MIN_COHORT_SKU_CNT','최소 비교 SKU 수','Minimum Cohort SKU Count','INT','Y','','CK (>= 2)',
   '중분류 비교일 때 판매 SKU가 이보다 적은 중분류는 전체 SKU 집단에 넣어 계산한다 (IC-457 A). NULL이면 제한 없음. 전체 SKU 비교이거나 등급 없음이면 NULL (CK). 예: 5이고 니트 베스트 중분류가 2개면 전체 집단으로.'),
  ('NEW_SKU_GRACE_DAY_CNT','신상품 산정 유예 일수','New SKU Grade Grace Day Count','INT','Y','','CK (>= 1)',
   '그 SKU의 창고 행 중 가장 이른 최초 판매 가능 일시(`FIRST_GENERAL_ORDERABLE_AT`)부터 산정 연월 말일까지 이 일수가 안 되면 이번 달 산정에서 뺀다. 그 행은 산정 연월·등급을 비운 채(아직 매기지 않은 행, IC-25 A) 등급 없음 기본값을 쓴다 (IC-457 A). '
   'NULL이면 유예 없음, 등급 없음 NULL (CK). 외부 검토 이름 `MIN_DAYS_SINCE_FIRST_SELLABLE`은 분류어 규칙(끝에 `_CNT`)으로 바꿨다. 예: 30일, 11/28 판매 시작한 코트 CM-L은 11월 산정에서 빠짐.'),
  ('GRADE_UP_CONFIRM_MONTH_CNT','등급 상향 확정 연속 개월 수','Grade Upgrade Confirm Month Count','INT','Y','','CK (>= 1)',
   '더 높은 등급 후보가 이 개월 수만큼 이어져야 올린다 (IC-458 A). 1이면 즉시. A·B·C NOT NULL, 등급 없음 NULL (CK). 등급이 없던 행이 처음 등급을 받을 때는 바로 정한다. 후보와 연속 개월은 현재고 `STOCK_GRADE_CANDIDATE_CD`·`STOCK_GRADE_CANDIDATE_MONTH_CNT`. '
   '예: 2이고 B 니트가 11월 행사로 A 후보, 12월 B 후보면 B 유지.'),
  ('GRADE_DOWN_CONFIRM_MONTH_CNT','등급 하향 확정 연속 개월 수','Grade Downgrade Confirm Month Count','INT','Y','','CK (>= 1)',
   '더 낮은 등급(판매 이력 없음 포함) 후보가 이 개월 수만큼 이어져야 내린다 (IC-458 A). 1이면 즉시. A·B·C NOT NULL, 등급 없음 NULL (CK). 예: 2이고 A 코트가 11월 품절로 판매 0이면 11월에는 A 유지, 안전 재고도 그대로.'),
 ]),
 ('안전 재고·리오더 자동 계산', [
  ('SAFETY_STOCK_METHOD_CD','안전 재고 산정 방식 코드','Safety Stock Method Code','VARCHAR(30)','N',"'FIXED_QTY'",'CK (값 목록)',
     '고정 수량(기본 안전 재고 그대로)이나 판매 일수 기준(일평균 판매 × 목표 일수, 올림) (IC-460 A). 기본 고정 수량, 등급 없음은 고정 수량만 (CK). 판매 일수 기준이면 월 등급 배치가 수동 지정 N인 출고 센터 행에 SKU별 계산값을 넣고 이력 사유는 계산값 적용이다. '
          '일평균은 관측 개월 수·판매 수량 기준(IC-455 A)으로 낸다.'),
  ('SAFETY_STOCK_COVER_DAY_VAL','안전 재고 목표 판매 일수','Safety Stock Cover Days Value','DECIMAL(5,2)','Y','','CK (> 0)',
   '판매 일수 기준이면 NOT NULL, 고정 수량이면 NULL (CK, IC-460 A). 일수라 소수가 있어 `_CNT` 대신 `_VAL`. 예: 2.5일, 일평균 4장 → 10.'),
  qty('SAFETY_STOCK_MIN_QTY','자동 산정 안전 재고 최소 수량','Calculated Safety Stock Minimum Quantity','판매 일수 기준일 때만 값(고정 수량이면 NULL, CK). 계산값이 이보다 작으면 이 값. NULL이면 하한 없음 (IC-460 A). 예: 2이면 계산값 1 → 2.',d='',null='Y'),
  qty('SAFETY_STOCK_MAX_QTY','자동 산정 안전 재고 최대 수량','Calculated Safety Stock Maximum Quantity','판매 일수 기준일 때만 값(CK). 계산값이 이보다 크면 이 값. 최소 ≤ 최대 (CK, 어느 한쪽이 NULL이면 통과, IC-460 A). 예: 20이면 행사로 계산값 100 → 20.',d='',null='Y'),
  ('REORDER_POINT_METHOD_CD','리오더 기준 산정 방식 코드','Reorder Point Method Code','VARCHAR(30)','N',"'FIXED_QTY'",'CK (값 목록)',
     '고정 수량(기본 리오더 기준 그대로, NULL이면 감시 안 함)이나 조달 소요 기준(올림(일평균 판매 × 조달 일수) + 그 행 안전 재고) (IC-461 A). 기본 고정 수량, 등급 없음은 고정 수량만 (CK). 감시 안 함 값은 두지 않는다(기본 리오더 NULL이 이미 그 뜻, IC-3 A). '
          '계산값은 수동 지정 N인 출고 센터 행에 넣는다. 경보 판정의 입고 기간은 IC-20 B 정책값 `STOCK_POLICY.REORDER_LEAD_DAYS_SALE` 그대로.'),
  ('REORDER_CALCULATION_LEAD_DAY_CNT','리오더 산정 기준 조달 일수','Reorder Calculation Lead Day Count','INT','Y','','CK (>= 1)',
   '조달 소요 기준이면 NOT NULL, 아니면 NULL (CK, IC-461 A). 등급별 고정 입력값이고 품목별 실제 리드타임(IC-20 B, 생산·소싱 협력사 약정 리드타임과 실제 조회 WC-229 A)과 별개다. 예: 일평균 3장, 14일, 안전 재고 6 → 48.'),
 ]),
 ('개정·승인', [
  ('PREVIOUS_STOCK_GRADE_STANDARD_ID','직전 재고 등급 기준 ID','Previous Grade Standard Identifier',ID,'Y','','복합 FK (아래 제약 행)',
   '이 버전이 대체한 같은 등급의 버전 (IC-449 A). 최초 등록이면 NULL, 아니면 NOT NULL (CK, 개정 사유와 짝). 복합 자기 FK (`PREVIOUS_STOCK_GRADE_STANDARD_ID`, `STANDARD_GRADE_CD`) → UK2 (`STOCK_GRADE_STANDARD_ID`, `STANDARD_GRADE_CD`)로 다른 등급을 가리키지 못한다. '
   '자기 행이 아닌지는 앱 검사 + 매일 검증(MySQL은 `AUTO_INCREMENT` 컬럼을 CHECK에 쓸 수 없다). 시작 전 미래 버전을 정정하면 정정 버전이 그 미래 버전을 가리킨다. 예: A 5 → 8(ID 5)이 ID 1을 가리킴.'),
  cd('GRADE_STANDARD_CHANGE_REASON_CD','등급 기준 개정 사유 코드','Grade Standard Change Reason Code',
     desc='이 버전을 만든 주된 사유 (IC-450 A). 최초 등록, 등급 구간 변경, 기본 수량 조정, 산정 방식 변경, 입력 오류 정정, 기타. 여러 가지를 함께 바꾸면 주된 것 하나를 고르고 나머지는 상세에. 묶음 발행(IC-453 C)의 A·B·C 세 행은 같은 사유. 외부 검토 이름 `CHANGE_REASON_CD`에 테이블 뜻을 붙였다.'),
  ('GRADE_STANDARD_CHANGE_REASON_CN','등급 기준 개정 상세 사유','Grade Standard Change Reason Content','VARCHAR(334)','Y','','',
   '사유가 기타·입력 오류 정정이면 NOT NULL (CK, IC-450 A). 예: "옵션 교환 증가로 A 안전 재고 5 → 8, 한 달 시험".'),
  adm('APPROVED_BY_ADMIN_USER_ID','승인 관리자 ID','Approved Administrator Identifier',desc='등록자와 다른 관리자가 승인한 버전만 행으로 만든다(승인 전은 화면의 결재 요청) (IC-451 A). 최초 등록이 아니면 NOT NULL (CK). 승인자 ≠ 등록자(`CREATED_BY`)는 앱 검사. ' + ADM),
  ('APPROVED_AT','승인 일시','Approved At',TS,'Y','','','승인 관리자와 함께 채우거나 비운다 (CK, IC-451 A). 예: 2/21 승인, 3/1 적용.'),
  ('REVIEW_DUE_DT','재검토 예정일','Review Due Date','DATE','Y','','',
   '시험 운영하는 기준을 다시 볼 날 (IC-452 A). 적용 시작일 이후 (CK, NULL이면 통과). 지나도 같은 버전이 유효하면 관리자 화면 "재검토 지난 기준"에 나온다. 예: 겨울 C 안전 재고 1 → 3, 2027-02-28 재검토.'),
 ]),
 ('기본값 적용 완료', [
  ('DEFAULTS_APPLIED_AT','기본값 적용 완료 일시','Defaults Applied At',TS,'Y','','',
   '이 버전의 기본값을 수동 지정 N인 현재고에 다 적용한 트랜잭션에서 채운다 (IC-463 A). 일 배치는 시작일 ≤ 오늘이고 이 값이 NULL인 버전을 적용하므로, 빠진 날은 다음 배치가 잡고 다시 돌아도 두 번 적용하지 않는다. '
   '지난 버전 행 수정 금지(IC-314 B)의 예외(이 컬럼과 바꾼 행 수만). 생성 일시 이후 (CK). 예: 3/1 배치가 돌지 않아 3/2 02:10에 적용.'),
  ('DEFAULTS_APPLIED_STOCK_CNT','기본값 적용 현재고 건수','Defaults Applied Stock Row Count','INT','Y','','CK (>= 0)',
   '적용으로 실제 값이 바뀐 현재고 행 수 (IC-463 A). 적용 완료 일시와 함께 채우거나 비운다 (CK). 0이면 "적용했지만 바뀐 행 없음". 안전 재고 변경 이력이 없는 1차에도 결과가 남는다. 예: 214.'),
 ]),
 ],
 idx=['UK1 (`STANDARD_GRADE_CD`, `APPLY_START_DT`) (같은 등급의 같은 시작일 버전은 하나)',
      'UK2 (`STOCK_GRADE_STANDARD_ID`, `STANDARD_GRADE_CD`): 복합 자기 FK가 가리키는 키 (IC-449 A)',
      '복합 자기 FK (`PREVIOUS_STOCK_GRADE_STANDARD_ID`, `STANDARD_GRADE_CD`) → UK2: 직전 버전은 같은 등급만 (IC-449 A). NULL이면 검사하지 않는다. MySQL이 요구하는 FK 인덱스 IX (`PREVIOUS_STOCK_GRADE_STANDARD_ID`, `STANDARD_GRADE_CD`)를 둔다',
      '여러 행 조건 (발행 때 앱 검사 + 매일 검증, IC-453 C): A·B·C는 같은 적용 시작일로 함께 있고, 같은 시작일 세 행의 등급 산정 규칙 10개 값이 같으며, 0 < A 상한 < B 상한 < C 상한 = 100. 직전 버전은 자기 행이 아니다 (IC-449 A)',
      '여러 행 조건 (애플리케이션 검사 + 매일 검증): 같은 등급의 적용 기간(시작일 ~ 종료일, 종료일 NULL은 계속)은 겹치지 않는다. 지난 버전 행(종료일이 오늘보다 이른 행)은 고치지 않는다 (IC-314 B)'],
 check=['`APPLY_END_DT >= APPLY_START_DT` (종료일이 NULL이면 통과)',
        '`STANDARD_GRADE_CD = NONE` ⇔ `SALES_TOP_CUMULATIVE_RT` IS NULL (IC-312 A)',
        '`GRADE_STANDARD_CHANGE_REASON_CD = INITIAL` ⇔ `PREVIOUS_STOCK_GRADE_STANDARD_ID` IS NULL. 사유가 기타·입력 오류 정정이면 `GRADE_STANDARD_CHANGE_REASON_CN` NOT NULL (IC-449 A, IC-450 A)',
        '`APPROVED_BY_ADMIN_USER_ID`와 `APPROVED_AT`은 둘 다 NULL이거나 둘 다 NOT NULL. 사유가 최초 등록이 아니면 NOT NULL (IC-451 A)',
        '`REVIEW_DUE_DT >= APPLY_START_DT` (NULL이면 통과, IC-452 A)',
        '등급 없음이면 등급 산정 규칙 10개 NULL. A·B·C이면 계산 기준·관측 개월·판매 수량 기준·비교 범위·동점 규칙·상향·하향 개월 NOT NULL. `CUMULATIVE_BOUNDARY_RULE_CD` NOT NULL ⇔ `GRADE_BAND_BASIS_CD = SALES_QTY_SHARE`. `MIN_COHORT_SKU_CNT`는 `GRADE_COHORT_SCOPE_CD = MID_CATEGORY`일 때만 값 (IC-454 A~IC-458 A)',
        '등급 없음이면 두 산정 방식은 고정 수량. 안전 재고가 판매 일수 기준 ⇔ `SAFETY_STOCK_COVER_DAY_VAL` NOT NULL, 고정 수량이면 최소·최대 NULL, `SAFETY_STOCK_MIN_QTY <= SAFETY_STOCK_MAX_QTY` (어느 한쪽이 NULL이면 통과) (IC-460 A)',
        '리오더가 조달 소요 기준 ⇔ `REORDER_CALCULATION_LEAD_DAY_CNT` NOT NULL (IC-461 A)',
        '`DEFAULTS_APPLIED_AT`과 `DEFAULTS_APPLIED_STOCK_CNT`는 둘 다 NULL이거나 둘 다 NOT NULL, `DEFAULTS_APPLIED_AT >= CREATED_AT` (IC-463 A)'])

TABLE_GROUPS = [
 ('수량·원장', ['INV_STOCK', 'INV_STOCK_LEDGER', 'INV_STOCK_HOLD', 'INV_SAFETY_STOCK_HIST']),
 ('확보·입고 예정', ['INV_STOCK_COMMITMENT', 'INV_STOCK_COMMITMENT_EVENT', 'INV_INBOUND_PLAN']),
 ('마감·대사', ['INV_STOCK_SNAPSHOT', 'INV_MONTHLY_CLOSING', 'INV_STOCK_EXCEPTION', 'INV_RECONCILIATION_RUN']),
 ('기준', ['INV_STOCK_GRADE_STANDARD']),  # IC-309 A
 ('사은품·운영자재', ['INV_FREEBIE_STOCK', 'INV_FREEBIE_LEDGER', 'INV_FREEBIE_MONTHLY_SNAPSHOT', 'INV_SUPPLY_STOCK', 'INV_SUPPLY_LEDGER', 'INV_SUPPLY_MONTHLY_SNAPSHOT']),  # 2026-12-02 사용자 지시: 기준 뒤로
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
CODES = {
 'STOCK_LEDGER_REASON_CD': vals(
   ('PRODUCTION_INBOUND','생산 입고','Production Inbound','입고. 검수 대기 +. 재고를 바꾼 처리 WMS 입고, 속한 입고 예정 필수 (6-3 B, T-5 A). `ATTR1` 해당 없음'),
   ('INBOUND_INSPECTION','입고 검수','Inbound Inspection','입고. 검수 대기 −, 정상 +, 불량 +. 재고를 바꾼 처리 WMS 입고 검수, 속한 입고 예정 필수 (6-3 B, IC-6 A). `ATTR1` 해당 없음'),
   ('RETURN_INBOUND','반품 입고','Return Inbound','입고. 검수 대기 +. 재고를 바꾼 처리 회수 운송장 (7-2 A). `ATTR1` 해당 없음'),
   ('DIRECT_RETURN_INBOUND','고객 직접 반품 입고','Customer-Sent Return Inbound','입고. 검수 대기 +. 고객이 다른 택배로 직접 보낸 반품(배송 운송장 없음, DC-35 B)을 WMS가 미확인 입고로 받아 두었다가 클레임에 연결할 때 넣는다(7-3 A). 재고를 바꾼 처리 WMS 입고. 키는 `DIRECT_RETURN_INBOUND:{클레임 상품 ID}:{현재고 ID}`(클레임 상품마다 미확인 입고 연결은 한 번이라, 클레임 CL-26 A, IC-509 A. 전에는 연결 요청 키, IC-119 A, IC-122 A). 검수는 반품 검수. `ATTR1` 해당 없음 (IC-107 A)'),
   ('RETURN_INSPECTION','반품 검수','Return Inspection','입고. 검수 대기 −, 정상 +, 불량 +. 재고를 바꾼 처리 클레임 상품 (7-2 A, IC-507 A). `ATTR1` 해당 없음'),
   ('COURIER_RETURN_INBOUND','반송 입고','Returned Parcel Inbound','입고. 검수 대기 +. 재고를 바꾼 처리 반송 완료(`COURIER_RETURNED`)된 출고 운송장, 반송 완료 처리와 같은 트랜잭션. 키 `RETURNED_INBOUND:{운송장 ID}:{현재고 ID}` (IC-102 A). 수령 거절·주소 불명 반송은 회수가 아니라 출고의 상태다(배송 세부 2-8). `ATTR1` 해당 없음 (IC-94 A)'),
   ('COURIER_RETURN_INSPECTION','반송 검수','Returned Parcel Inspection','입고. 검수 대기 −, 정상 +, 불량 + (실물 합계 증감 0). 재고를 바꾼 처리는 2·3차에 반송된 출고 운송장(키 `RETURNED_INSPECTION:WAYBILL:{운송장 ID}:{현재고 ID}`, 관리자가 검수 결과를 넣음, 차수-14 A), 4차부터 창고 입고 검수. `ATTR1` 해당 없음 (IC-94 A)'),
   ('CONSUMER_WITHDRAWAL_RETURN','고객 청약철회 반품','Customer Withdrawal Return','입고. 정상 +, 불량 +(각 0 이상, 하나 이상 > 0), 검수 대기·보류 0. 1차에 클레임·회수 없이 고객이 직접 보낸 청약철회 반품을 관리자 반품 확인 트랜잭션이 넣는다(주문 OC-371 A). 재고를 바꾼 처리 그 주문 상품을 내보낸 출고 `SHIPMENT_ID`. 키 `WITHDRAW_RETURN:{주문 상품 ID}:{순번}:{현재고 ID}`. 2차에 클레임이 생기면 택배 회수 반품은 반품 입고·검수로 옮기고, 고객이 직접 보낸 반품(불량·교환 포함)은 창고 입고가 열리는 4차 전까지 클레임 검수 결과 등록 트랜잭션이 이 사유로 넣는다 (차수-13 A). `ATTR1` 매출원가 되돌림 (IC-544 A)'),
   ('SALES_SHIPMENT','판매 출고','Sales Shipment','출고. 정상 −. 재고를 바꾼 처리 배송 출고 (1-5 A). `ATTR1` 매출원가'),
   ('RESHIP_SHIPMENT','재발송 출고','Reshipment','출고. 정상 −. 재고를 바꾼 처리 배송 출고. 교환·사고·반송·누락·수선 재발송. `ATTR1` 클레임 귀책에 따름 (7-8 A)'),
   ('NON_ORDER_SHIPMENT','비주문 출고','Non-Order Shipment','출고. 정상 −. 재고를 바꾼 처리 배송 출고. 회계 구분은 배송 `NON_ORDER_TYPE_CD`의 `ATTR` (7-8 A)'),
   ('HOLD_SET','보류 설정','Hold Set','상태 이동. 정상 −, 보류 +. 재고를 바꾼 처리 보류 건(사유는 보류 건에, IC-52 C, IC-55 A). `ATTR1` 해당 없음'),
   ('HOLD_RELEASE','보류 해제','Hold Release','상태 이동. 보류 −, 정상 +. 재고를 바꾼 처리 보류 건, 정상 해제 누계를 함께 고침 (IC-54 A, IC-55 A). `ATTR1` 해당 없음'),
   ('DEFECT_TRANSFER','불량 전환','Defect Transfer','상태 이동. 정상(또는 보류) −, 불량 +. 선반에서 불량을 발견. 보류에서면 재고를 바꾼 처리 보류 건(불량 전환 누계를 함께 고침), 정상에서면 처리 기록 없음 (IC-55 A). `ATTR1` 해당 없음'),
   ('DEFECT_RELEASE','불량 해제','Defect Release','상태 이동. 불량 −, 정상 + (실물 합계 증감 0). 수선 없이 재검수로 불량 판정을 되돌림(예: 조명 탓에 오염으로 오인). 처리 기록 없음, 사유 설명 필수, 행위자는 `CREATED_BY`. 입력 실수는 정정(T-6 B)으로 한다. `ATTR1` 해당 없음 (IC-98 A)'),
   ('REPAIR_RETURN','수선 복귀','Repair Return','상태 이동. 불량 −, 정상 +. 재고를 바꾼 처리 WMS 처분 작업 (7-4 A). `ATTR1` 해당 없음'),
   ('DISPOSAL','폐기','Disposal','처분. 정상·불량 −, 한 작업에 섞이면 한 행 (IC-97 A, IC-104 A, 팔리지 않은 정상품 포함). 재고를 바꾼 처리 WMS 처분 작업. `ATTR1` 폐기손실 [확인 필요: 재고 폐기 손금 증빙]'),
   ('VENDOR_RETURN','업체 반품','Vendor Return','처분. 정상·불량 −, 한 작업에 섞이면 한 행 (IC-97 A, IC-104 A, 과잉 입고분 공장 반품 포함). 재고를 바꾼 처리 WMS 처분 작업. `ATTR1` 해당 없음 (매입 차감은 SCM·회계)'),
   ('BULK_SALE','일괄 매각','Bulk Sale','처분. 정상·불량 −, 한 작업에 섞이면 한 행 (IC-97 A, IC-104 A, C등급 이월 정상품 포함). 재고를 바꾼 처리 WMS 처분 작업. `ATTR1` 매출원가'),
   ('STOCKTAKE_ADJUSTMENT','실사 조정','Stocktake Adjustment','그 밖. 버킷별 ±. 재고를 바꾼 처리 재고 예외, 세부 사유 필수 (7-7 A). `ATTR1` 감모손실'),
   ('OPENING_STOCK','기초 재고','Opening Stock','그 밖. 정상 +, 불량 +(각 0 이상), 검수 대기·보류 0. 재고를 바꾼 처리 8개와 속한 입고 예정 모두 NULL. 시스템 오픈 때 품목마다 1행(IC-79 A), '
    '1차 동안은 원장이 한 건도 없는 현재고 행에 행마다 1회(1차-8 A, 현재고 행을 잠근 뒤 애플리케이션이 검사). 키 `OPENING:{현재고 ID}`. 재고 0인 품목은 원장 없이 현재고만 만들고, '
    '판매 이력이 있으면 적재 경로가 품절 시작 일시를 이전 품절일(없으면 오픈 시각)로 채운다(IC-83 A). 보류할 물건은 정상으로 넣고 2차에 보류 건으로 옮긴다. `ATTR1` 해당 없음 (IC-82 A)'),
   ('TRANSFER_OUT','창고 이동 출고','Warehouse Transfer Out','출발 창고 행. 정상·불량 −. 이동 입고 예정은 중복 방지 키로 가리킨다 (IC-358 C, 1-7 A의 자리만을 엶)'),
   ('TRANSFER_IN','창고 이동 입고','Warehouse Transfer In','도착 창고 행. 도착 검수 결과로 정상·불량 +, 이동 입고 예정 필수. 이동 중 분실 정리 행(재고 예외 필수, 바로 실사 조정 −)도 이 사유 (IC-358 C, IC-362 B)'),
   ('SET_BREAKDOWN_OUT','세트 풀기 출고','Set Breakdown Out','세트 행(재고 구성 유형 `SET`). 정상 −, 판매 가능 수량 이내(기존 CK). 처리 기록 없음, 키 `SET_BREAKDOWN_OUT:{요청 키}:{현재고 ID}` (IC-373 A, IC-374 A, IC-375 A). `ATTR1` 해당 없음, `ATTR2` N'),
   ('SET_BREAKDOWN_IN','세트 풀기 입고','Set Breakdown In','낱개 행(세트 구성의 구성 SKU, 같은 창고). 정상 + (세트 감소 × 구성 수량). 같은 요청 키 (IC-373 A, IC-376 A). `ATTR1` 해당 없음, `ATTR2` N'),
   ('SET_ASSEMBLY_OUT','되묶기 출고','Set Assembly Out','낱개 행. 정상 − (세트 증가 × 구성 수량), 판매 가능 수량 이내(기존 CK). 풀어 둔 낱개 짝을 다시 세트로 포장 (IC-377 B). `ATTR1` 해당 없음, `ATTR2` N'),
   ('SET_ASSEMBLY_IN','되묶기 입고','Set Assembly In','세트 행. 정상 +. 같은 요청 키, 같은 창고 (IC-377 B). `ATTR1` 해당 없음, `ATTR2` N')),
 'STYLE_COMPOSITION_TYPE_CD': vals(
   ('SINGLE','단품','Single','한 개 (IC-41 A). 셋업 재킷·팬츠도 각자 단품. 세트를 풀어 생긴 낱개 상의·하의도 단품 (상품 PC-106 A)'),
   ('MULTI_PACK','멀티팩','Multi Pack','같은 상품 여러 개를 한 SKU로 생산·입고. 티셔츠 2팩. 풀지 않는다 (IC-379 A, 상품 PC-95 B, 이름 IC-396 B)'),
   ('SET','세트','Set','서로 다른 구성품을 한 SKU로 생산·입고. 파자마 상하의 세트. 세트 풀기·되묶기 대상 (IC-379 A, IC-373 A, IC-377 B, 이름 IC-396 B)')),
 'FREEBIE_ISSUE_STATUS_CD': vals(
   ('ACTIVE','증정 중','Active','새 주문에 준다. 신규 증정 가능 수량 = 정상 − 예약 − 안전 재고, 최소 0 (IC-382 A, IC-383 A)'),
   ('PAUSED','일시 중지','Paused','잠시 멈춘다. 다시 증정 중으로 돌린다. 사유 필수. 예: 실사 중, 품질 확인 (IC-382 A)'),
   ('ENDED','증정 종료','Ended','이 창고에서 이 사은품을 더 주지 않는다. 사유 필수. 남은 정상 수량은 처분 대상이다. 증정 기간은 프로모션이 갖는다 (IC-382 A, IC-394 B)')),
 'ISSUE_STOP_REASON_CD': vals(
   ('STOCKTAKE','실사 중','Stocktake','선반 전수 확인 동안 (IC-382 A)'),
   ('QUALITY_CHECK','품질 확인','Quality Check','오염·불량 신고를 확인하는 동안. 기존 예약분의 출고·해제는 운영자가 따로 처리 (IC-382 A)'),
   ('WAREHOUSE_STOP','창고 작업 중단','Warehouse Operation Stop','창고 작업을 잠시 멈춤 (IC-382 A)'),
   ('ITEM_END','품목 운영 종료','Item End','이 창고에서 이 사은품 운영을 끝냄. 잔량 처분 (IC-382 A, IC-394 B)'),
   ('ETC','기타','Other','사유 설명 필수 (CK, IC-382 A)')),
 'FREEBIE_LEDGER_REASON_CD': vals(
   ('PURCHASE_INBOUND','구매 입고','Purchase Inbound','정상 +. 속한 입고 예정 필수 (IC-49 C). 재고를 바꾼 처리 창고 입고는 4차부터, 2·3차는 비움 (차수-15 A)'),
   ('ORDER_SHIPMENT','주문 출고','Order Shipment','정상 −. 재고를 바꾼 처리 배송 출고. 예약도 함께 − (IC-45 C). `ATTR1` [확인 필요: 판촉비 등]'),
   ('RETURN_INBOUND_NORMAL','반품 입고 (정상)','Return Inbound (Normal)','정상 +. 재고를 바꾼 처리 회수 운송장 (IC-44 B)'),
   ('RETURN_INBOUND_DEFECTIVE','반품 입고 (불량)','Return Inbound (Defective)','불량 +. 재고를 바꾼 처리 회수 운송장 (IC-44 B)'),
   ('DEFECT_TRANSFER','불량 전환','Defect Transfer','정상 −, 불량 +. 처리 기록 없음, 사유 설명 필수'),
   ('DISPOSAL','폐기','Disposal','불량 −. 재고를 바꾼 처리 창고 처분 작업은 4차부터, 2·3차는 비우고 사유 설명 필수 (차수-15 A)'),
   ('VENDOR_RETURN','업체 반품','Vendor Return','불량 −. 재고를 바꾼 처리 창고 처분 작업은 4차부터, 2·3차는 비우고 사유 설명 필수 (차수-15 A)'),
   ('STOCKTAKE_ADJUSTMENT','실사 조정','Stocktake Adjustment','정상·불량 ±. 재고를 바꾼 처리 재고 예외 (7-7 A, IC-48 A)'),
   ('OPENING_STOCK','기초 재고','Opening Stock','정상 +, 불량 +(각 0 이상). 재고를 바꾼 처리 5개와 속한 입고 예정 모두 NULL. 사은품 현재고 행마다 1회, 키 `OPENING:{사은품 현재고 ID}`. 2차 시작 때 이미 창고에 있는 사은품을 넣는다. `ATTR2` N (IC-497 A, 판매 상품 IC-82 A와 같은 방식)')),
 'SUPPLY_LEDGER_REASON_CD': vals(
   ('PURCHASE_INBOUND','구매 입고','Purchase Inbound','정상 +. 재고를 바꾼 처리 WMS 입고, 속한 입고 예정 필수 (IC-49 C)'),
   ('PACKAGING_USE','포장재 사용','Packaging Material Use','정상 −. 하루 사용량 일괄 차감. 재고를 바꾼 처리 칸은 비우고 키가 사용 일자 (T-7 A, IC-529 A). 품목 종류 대분류 포장재만 (IC-526 A). 박스는 운송장 박스 규격별 수를 배치 실행 때 사용 중인 그 규격 품목에서 빼고, 모자라면 0까지만 뺀다 (IC-527 A). `ATTR1` 판관비 (운반비)'),
   ('REPAIR_MATERIAL_USE','수선 사용','Repair Material Use','정상 −. 수선 건마다. 재고를 바꾼 처리 클레임 상품 (3-8 A, T-7 A, IC-511 A). 품목 종류 대분류 수선 부자재만 (IC-526 A). `ATTR1` 판관비 (수선비)'),
   ('DISPOSAL','폐기','Disposal','정상 −. 재고를 바꾼 처리 WMS 처분 작업'),
   ('STOCKTAKE_ADJUSTMENT','실사 조정','Stocktake Adjustment','정상 ±. 재고를 바꾼 처리 재고 예외 (7-7 A, IC-48 A)'),
   ('OPENING_STOCK','기초 재고','Opening Stock','정상 + (0 이상). 재고를 바꾼 처리 5개와 속한 입고 예정 모두 NULL. 운영자재 현재고 행마다 1회, 키 `OPENING:{운영자재 현재고 ID}`. 2차 시작 때 이미 창고에 있는 자재를 넣는다. `ATTR2` N (IC-497 A, 판매 상품 IC-82 A와 같은 방식)')),
 'HOLD_STATUS_CD': vals(
   ('OPEN','진행','Open','남은 보류 수량이 있다'),
   ('CLOSED','종결','Closed','남은 보류 수량이 0 (IC-54 A)')),
 'SAFETY_STOCK_CHANGE_REASON_CD': vals(
   ('NEW_ROW_DEFAULT','신규 행 기본값','New Row Default','SKU 등록 때 현재고 행을 만들며 재고 등급 기준의 기본값(새 행은 보통 등급 없음 행)을 채움 (2-2 A, IC-4 A, IC-309 A)'),
   ('GRADE_DEFAULT','등급 기본값 적용','Grade Default Applied','월 등급 배치(행위자 `BATCH`, CK)가 수동 지정 N인 행에 새 등급 기본값을 적용 (IC-19 A)'),
   ('CALCULATED_SAFETY_STOCK','계산값 적용','Calculated Safety Stock Applied','월 등급 배치(행위자 `BATCH`, CK)가 안전 재고 산정 방식이 판매 일수 기준인 등급의 수동 지정 N인 출고 센터 행에 SKU별 계산값(최소·최대 적용)을 넣음. 등급이 함께 바뀌면 이전 등급도 남긴다 (IC-460 A)'),
   ('NO_GRADE_DEFAULT','등급 없음 기본값','No-Grade Default Applied','월 등급 배치(행위자 `BATCH`, CK)에서 등급이 NULL(판매 이력 없음)이 된 수동 지정 N인 행에 재고 등급 기준의 등급 없음(`NONE`) 행 기본값을 적용. 적용 등급 NULL (IC-77 B, IC-312 A)'),
   ('POLICY_DEFAULT_CHANGE','기본값 변경 적용','Policy Default Change Applied','재고 등급 기준에 새 버전 행을 만들면 그 등급(등급 없음이면 등급 NULL)이고 수동 지정 N인 행에 새 값을 적용. 적용 시작일이 오늘이면 등록 작업(행위자 `ADMIN`), 미래면 그날 일 배치(행위자 `BATCH`)가 적용하고, 작업 키는 `GRADE_STD:{기준 ID}:`. 실제로 바뀐 행만 남긴다 (IC-128 A, IC-315 A)'),
   ('ADMIN_EDIT','관리자 수정','Administrator Edit','관리자가 값이나 수동 지정 종료일을 직접 고침(종료일만 고쳐도 해당, 원복은 작업 원복, IC-130 A). 수동 지정 Y, 메모·관리자 변경 사유 필수 (IC-136 B). 특정 실물을 빼 두는 품질 확인·촬영 대기는 이 값이 아니라 보류로 (IC-148 A)'),
   ('DEFAULT_RESTORE','기본값 복귀','Default Restored','관리자가 수동 지정을 Y에서 N으로 직접 되돌리고 등급(또는 공통) 기본값을 적용. 관리자만 (CK, IC-134 A). 관리자 변경 사유 필수, 메모는 선택(사유가 기타면 필수, IC-149 A) (IC-146 A)'),
   ('MANUAL_EXPIRED','수동 지정 만료 복귀','Manual Setting Expired','수동 지정 종료일이 지나 일 배치가 Y에서 N으로 되돌리고 기본값을 적용. 행위자 `BATCH`, 작업 키 `MANUAL_END_BATCH:…` (IC-129 B, IC-134 A)'),
   ('OPERATION_REVERT','작업 원복','Operation Reverted','관리자가 지난 관리자 작업 하나를 되돌림(행위자 `ADMIN`, CK, IC-138 B). 원복 대상 작업 키, 메모, 관리자 변경 사유 필수. 그 작업 뒤 변경이 없는 현재고만 (IC-132 A, IC-133 A)')),
 'SAFETY_STOCK_CHANGE_CHANNEL_CD': vals(  # IC-419 A (2026-12-05)
   ('SINGLE_SCREEN','단건 화면','Single Screen','관리자가 화면에서 현재고 한 행을 고침'),
   ('BULK_FILTER','조건 선택 일괄','Bulk by Filter','화면에서 조건(분류, 등급, 창고 등)으로 대상을 골라 한 번에 고침. 대상을 잘못 고르면 관리자 변경 사유 적용 대상 선택 오류로 바로잡는다'),
   ('BULK_FILE','파일 업로드 일괄','Bulk by File Upload','엑셀 등 파일을 올려 한 번에 고침. 원본 행 번호 필수 (CK)'),
   ('MIGRATION','이관','Migration','이전 시스템의 수동 값을 옮긴 관리자 수정 행(행위자 `BATCH`, 작업 키 `MIGRATION:`, IC-137 A)')),
 'ADMIN_CHANGE_REASON_CD': vals(
   ('CS_RESERVE_ADJUSTMENT','고객 대응 확보분 조정','Customer Service Reserve Adjustment','교환·재발송·결품 대체에 쓸 확보분을 늘리거나 줄임 (5-1 B가 이 업무에 안전 재고를 쓰게 함). 신상품 출시 초기의 사이즈 교환 대비 상향도 여기다(예: 공통 기본값 2인 새 패딩 L을 6으로, IC-141 B). 판단에 쓴 안전 재고 사용량 집계 기간·수량 필수 (CK, IC-414 A)'),
   ('PROMOTION_PREP','기획전 대비','Promotion Preparation','기획전 대비 상향, 행사 연장·단축에 따른 종료일 변경. 기획전 취소로 되돌리는 것은 운영 계획 철회'),
   ('STAGED_RELEASE','단계 오픈 물량','Staged Release','인기 상품을 나눠 팔 때 다음 오픈분을 묶어 둠. 오픈 시각에 관리자가 직접 내린다(종료일은 날짜뿐이라 시각을 정해 풀 수 없다). 예: 패딩 L 800장 중 300장을 2차 오픈용으로 2 → 302, 12/10 20:00에 2로 (IC-143 A). 해제 예정 일시·수량을 적고, 예정만 바꾼 행도 남긴다 (IC-417 A)'),
   ('MARKETING_RESERVE','마케팅 출고 예정분','Marketing Reserve','협찬·화보·임직원 샘플처럼 비주문 출고가 예정된 물량을 출고 요청 전에 미리 남김. 출고 요청을 만들면 바로 할당되므로(4-10 A) 그때 내린다. 예: 다음 주 협찬 30장으로 5 → 35 (IC-142 A)'),
   ('DEMAND_FORECAST_CHANGE','수요 예측 변경','Demand Forecast Change','시즌 전환이나 판매 추세 변화로 조정'),
   ('REPLENISHMENT_DISRUPTION','입고 차질 대비','Replenishment Disruption','생산·입고 날짜가 밀리거나 입고 수량이 줄어 다음 입고까지 임시 상향. 지연인지 부족인지는 생산·입고 기록이 갖는다 (IC-140 B). 근거 입고 예정을 한 건으로 특정하면 그 ID와 당시 예정일·미도착 수량을 남긴다 (IC-415 A)'),
   ('STOCK_DISCREPANCY_BUFFER','재고 불일치 대비','Stock Discrepancy Buffer','대사 차이나 현장 발견으로 장부 수량이 의심될 때, 재고 예외가 확인 중인 동안 일부를 묶어 초과 판매를 막음. 실사 조정이 끝나면 내린다. 어느 예외인지는 관련 재고 예외 ID에 (필수, CK, IC-418 A로 IC-144 A의 메모에서 바뀜)'),
   ('CLEARANCE_RELEASE','정리 판매 해제','Clearance Release','시즌 종료·단종을 앞두고 남은 물량을 일반 판매에 풀려고 하향'),
   ('PLAN_WITHDRAWAL','운영 계획 철회','Plan Withdrawal','올렸던 운영 계획(기획전, 협찬, 단계 오픈 등)이 취소되어 되돌림. 보통 작업 원복이나 기본값 복귀에 쓴다. 예: 12/5 기획전 취소로 12/1 상향을 원복 (IC-145 A)'),
   ('SCOPE_SELECTION_ERROR','적용 대상 선택 오류','Scope Selection Error','일괄 작업의 대상 SKU를 잘못 골라 바로잡음. 예: 겨울 패딩에만 올릴 것을 아우터 500개 전체에 올림. 대상은 맞고 수량·종료일을 잘못 넣었으면 입력 오류 정정 (IC-145 A)'),
   ('MANUAL_ENTRY_CORRECTION','입력 오류 정정','Manual Entry Correction','대상은 맞는데 수량이나 종료일을 잘못 넣은 것을 바로잡음. 예: 5를 50으로 넣은 것을 고침'),
   ('OTHER','기타','Other','위 사유에 맞지 않음(이관 포함, 집계 때 작업 키 `MIGRATION:`으로 뺀다, IC-147 B). 메모에 이유를 적는다(기본값 복귀에서도 필수, CK, IC-149 A)')),
 'HOLD_ORIGIN_TYPE_CD': vals(
   ('WAREHOUSE_FINDING','창고 현장 발견','Warehouse Finding','피킹·검품 중 창고에서 발견. 보류 계기 문서 없음 (IC-299 A)'),
   ('CUSTOMER_COMPLAINT','고객 불만','Customer Complaint','고객 문의를 조사하다 막음. 보류 계기 고객 문의 필수 (IC-300 A)'),
   ('RECEIPT_INSPECTION','입고 검수','Receipt Inspection','입고 검수 결과로 같은 입고분 중 정상에 들어간 실물을 막음. 보류 계기 입고 검수 필수'),
   ('RETURN_INSPECTION','반품 검수','Return Inspection','반품 검수 결과로 같은 SKU를 막음. 보류 계기 반품 검수 필수'),
   ('PHOTO_REQUEST','촬영 요청','Photo Shoot Request','촬영용으로 정상품 일부를 빼 둠. 보류 계기 문서 없음'),
   ('LOT_SHIPMENT_STOP','로트 출고 중지','Lot Shipment Stop','창고 로트의 출고 중지를 켜며 그 로트 수량을 막음. 보류 계기 로트 필수 (창고 WC-133 B, IC-534 A, 2차)'),
   ('OTHER','기타','Other','위 경로에 맞지 않음. 메모에 적는다')),
 'HOLD_PRIORITY_CD': vals(
   ('NORMAL','일반','Normal','통상 순서로 확인 (기본값, IC-305 A)'),
   ('URGENT','긴급','Urgent','담당자가 당일 확인이 필요하다고 판정. 예: 여러 주문에서 같은 이염 신고')),
 'HOLD_REASON_CD': vals(
   ('QUALITY_CHECK','품질 확인','Quality Check',''),
   ('PHOTO_SHOOT','촬영 대기','Waiting for Photo Shoot','상품 촬영용으로 빼 둔 실물'),
   ('OTHER','기타','Other','')),
 'ADJUSTMENT_DETAIL_REASON_CD': vals(
   ('LOSS','분실','Loss','도난·분실로 보이는 부족. 실물 합계 감소 (IC-113 A)'),
   ('DAMAGE','파손','Damage','실물이 없어진 파손만(부서져 버린 경우 등). 실물이 남아 있으면 불량 전환 뒤 폐기로 처분해 증빙을 남긴다(7-4 A, IC-113 A). 실물 합계 감소'),
   ('FOUND','초과 발견','Found Surplus','장부보다 실물이 많음(분실 처리한 물건을 다른 선반에서 찾음 등). 실물 합계 증가 (IC-113 A). 회계 처리 [확인 필요: 감모손실 환입인지 잡이익인지]'),
   ('INPUT_ERROR','입력 오류 정정','Input Error Correction','정정 반대 행(T-6 B)으로 잡지 못한 오래된 입력 오류'),
   ('UNKNOWN','원인 불명','Unknown Cause',''),
   ('TRANSFER_LOSS','이동 중 분실','Lost in Transfer','창고 이동에서 출발했지만 도착하지 않은 수량. 도착 창고 행에 이동 입고 +n(정리 행)과 함께 남긴다. 실물 합계 감소 (IC-362 B)'),
   ('PICK_SHORTAGE','피킹 결품','Pick Shortage','피킹에서 할당된 실물이 선반에 없음. 결품 트랜잭션에서 정상 −n, 원장 키 `DLV_PICK:`, 승인 기준 적용 안 함(사후 확인), 현장 발견 예외를 함께 엶. 대부분 위치 오류라 도난·분실 `LOSS`와 나눠 감모손실 판단에 쓴다. 실물 합계 감소 (IC-518 B, IC-520 A, IC-521 A)')),
 'DEFECT_REASON_CD': vals(
   ('STAIN','오염','Stain','얼룩, 변색, 화장품·잉크 묻음'),
   ('DAMAGE','파손·찢어짐','Damage / Tear','찢어짐, 구멍, 올 나감'),
   ('SEWING','봉제 불량','Sewing Defect','박음질 풀림, 비뚤어짐'),
   ('FABRIC','원단 불량','Fabric Defect','원단 결함, 보풀, 이염'),
   ('PRINT','인쇄·자수 불량','Print / Embroidery Defect','프린트 벗겨짐, 자수 빠짐'),
   ('HARDWARE','부자재 불량','Hardware Defect','지퍼, 단추, 스냅 불량·탈락'),
   ('OTHER','기타','Other','사유 설명에 내용을 적는다')),
 'STOCK_COMMITMENT_STATUS_CD': vals(
   ('RESERVED','예약','Reserved','실물을 잡은 결제 대기. 현재고 예약 수량에 들어가고 입고 예정 ID는 NULL (4-3 A, IC-176 B). 다음: 결제 완료 → 할당, 결제 만료·실패·주문 취소·실사 부족 결품 → 종결'),
   ('RESERVED_INBOUND','입고 예정 예약','Reserved on Inbound Plan','예약 판매로 입고 예정분을 잡은 결제 대기. 창고 이동 전환의 결제 전 대체 행도 이 상태로 만든다 (IC-359 A). 입고 예정 확보 수량에 들어가고 현재고에는 넣지 않는다 (6-2 A, IC-176 B). '
    '다음: 결제 완료 → 입고 대기, 검수가 결제보다 먼저 끝남 → 예약(입고 예정 ID 비움, IC-154 A), 양품 부족 → 다음 차수(상태 유지), 결제 만료·실패·주문 취소·공급 곤란 → 종결'),
   ('ALLOCATED','할당','Allocated','결제 완료 또는 주문 없는 출고 요청. 현재고 할당 수량에 들어간다 (4-5 A, 4-10 A). 다음: 일부 출고·해제(상태 유지), 실물·실사 부족이고 입고 예정 있음 → 입고 대기, 입고 예정 없음·고객 동의 → 차수 배정 대기, 전량 출고·해제·결품·선물 옵션 변경 → 종결'),
   ('WAITING_INBOUND','입고 대기','Waiting for Inbound','결제를 마쳤지만 실물이 없어 입고 예정에 걸림 (6-2 A, 4-8 B). 창고 이동 전환의 결제 뒤 대체 행은 이 상태로 만든다 (IC-359 A). 현재고 수량에 넣지 않는다. 다음: 검수 완료 → 할당(6-3 B, 6-4 B), 차수 이동(상태 유지), 차수 취소·다음 차수 없음·고객 동의 → 차수 배정 대기, 공급 곤란·주문 취소 → 종결'),
   ('WAITING_INBOUND_PLAN','차수 배정 대기','Waiting for Inbound Plan','결제를 마쳤지만 실물도 기다릴 입고 예정도 없어, 고객 동의를 받아 새 입고 예정을 기다림 (IC-177 B, IC-179 A, IC-180 A). 수량이 어디에도 묶이지 않아 내부 대사 ②③에서 빠진다. '
    '다음: 새 입고 예정에 걸림 → 입고 대기(IC-181 A), 기한 만료·주문 취소 → 종결. 1차에는 입고 예정이 없어 쓰지 않는다(2차 사용)'),
   ('CLOSED','종결','Closed','출고 + 해제 = 확보. 끝 상태. 다시 잡을 때는 새 행을 만든다(어느 상태로도 돌아가지 않음)')),
 'INBOUND_PLAN_MOVE_REASON_CD': vals(  # IC-426 A (2026-12-05)
   ('PLAN_DELAYED','입고 지연','Inbound Plan Delayed','배정된 차수의 예정일이 밀려 다음 차수로 옮김. 요청 키 `PLAN_DELAY:`'),
   ('INSPECTION_SHORTFALL','검수 양품 부족','Inspection Shortfall','검수 뒤 남은 양품으로 이 확보를 다 채울 수 없어 옮김(행을 나누지 않음, IC-213 A). 요청 키 `WMS_INSPECT:`, 남은 양품 필수'),
   ('PRIOR_COMMITMENT_BLOCKED','앞선 확보 미충족','Prior Commitment Blocked','자기 수량은 채울 수 있었지만 앞선 확보를 다 채우지 못해 순서를 지키려고 함께 옮김 (IC-213 A). 앞선 확보 ID 필수'),
   ('MANUAL_REASSIGNMENT','관리자 재배정','Manual Reassignment','MD·관리자가 배정 계획을 바꿔 옮김. 요청 키 `PLAN_DELAY:`(MD 재배정) 또는 `ADMIN:`')),
 'STOCK_COMMITMENT_EVENT_TYPE_CD': vals(
   ('RELEASE','해제','Release','부분·전체 해제. 해제 사유 필수 (4-3 A). 선물 옵션 변경이면 대체 확보 필수 (4-9 A)'),
   ('SHIPMENT_REVERSAL','출고 되돌림','Shipment Reversal','출고 확정 뒤 실제로 나가지 않은 수량을 되돌림. 원장 반대 행과 같은 트랜잭션, 요청 키 `LEDGER_REV:{반대 원장 ID}:`. 상태 그대로 출고 −n·남은 +n: 할당이면 현재고 할당 +n, 입고 대기면 같은 차수 확보 수량 +n(모자라면 되돌리지 않고 재고 예외), 차수 배정 대기면 칸 없음. '
    '종결 행은 되살리지 않고 같은 대상의 진행 중 확보에 담는다: 없으면 새 행(할당 n), 할당이면 확보 수량 +n, 그 밖에는 되돌리지 않고 재고 예외. 이력은 그 행에 남기고 관련 확보에 원래 종결 행을 적는다 (IC-244 A). '
    '출고 수량이 0이 되면 마지막 출고 일시를 비운다 (IC-243 A). 요청 키 접두어는 CK (IC-245 A). 되돌릴 출고를 정하는 일은 배송 (IC-235 A)'),
   ('TO_WAITING_INBOUND','입고 대기 전환','Move to Waiting for Inbound','두 경로 (IC-239 C): (1) 할당 → 입고 대기: 출고 때 실물 부족으로 현재고 할당 −n, 새 차수 +n (4-8 B, 일부 출고 뒤면 남은 수량 전부, IC-9 A). 요청 키 `DLV_PICK:`·`WMS_COUNT:`. '
    '(2) 차수 배정 대기 → 입고 대기: 새 입고 예정이 생겨 새 차수 +n만(해제·전환 전 차수 NULL, IC-181 A). 요청 키 `PLAN_ASSIGN:`. 두 경로는 해제·전환 전 상태로 가른다'),
   ('INBOUND_PLAN_MOVE','입고 차수 이동','Inbound Plan Move','다음 차수로 옮김. 입고 지연·검수 양품 부족 (5-9 A, IC-8 A). 결제를 마친 확보는 옮긴 뒤 새 약정 공급일에 고객 동의를 받고, 거절하거나 응답 기한(공통코드 정책값 `STOCK_POLICY.INBOUND_MOVE_CONSENT_DUE`)까지 답이 없으면 공급 곤란으로 해제한다. 동의 기록은 주문·배송이 갖는다 (IC-293 A)'),
   ('TO_WAITING_INBOUND_PLAN','차수 배정 대기 전환','Move to Waiting for Inbound Plan','할당·입고 대기 확보를 차수 배정 대기로 옮김. 기다릴 입고 예정이 없고 고객이 동의함 (IC-179 A, IC-181 A). 원인은 요청 키 접두어로 가른다 (IC-175 A)'),
   ('WAIT_EXTEND','차수 배정 대기 기한 연장','Inbound Plan Wait Extension','고객이 다시 동의해 차수 배정 대기 기한을 늦춤: 차수 배정 대기 → 같은 상태, 남은 수량 전부, 증감 없음. 확보 행 기한 일자를 늦추고 당기지 않는다(애플리케이션 검사). 요청 키는 새 동의 기록 `ORD_CONSENT:{주문 동의 ID}:`, 당시 기한은 동의 기록에 (IC-237 A, IC-224 A, IC-217 B). 업무 일자가 기한 일자 이하인 행만(조건부 UPDATE에서 상태와 기한 재확인, 지난 행은 배치 전이어도 만료, IC-246 A)'),
   ('TO_ON_HAND','실물 전환','Move to On-Hand Stock','검수 뒤 입고 예정에 배정된 확보를 실물로 옮김: 입고 대기 → 할당, 입고 예정 예약 → 예약. 확보 행의 입고 예정 ID가 비므로 어느 차수 입고분으로 채워졌는지를 해제·전환 전 차수로 남긴다. 요청 키는 `WMS_INSPECT:{입고 예정 ID}:` (IC-205 A, 접두어 이름은 WMS 설계 때, IC-175 A)'),
   ('EARLY_ON_HAND','실물 조기 할당','Early On-Hand Allocation','배정된 차수 입고가 아닌 다른 실물(다른 주문 해제분, 반품 검수 양품, 실사 증가, 출고 되돌림)로 결제를 마친 대기 확보를 먼저 채움: 입고 대기 → 할당(전 차수 −n), 차수 배정 대기 → 할당. '
    '실물이 생기는 트랜잭션에서 같은 SKU 대기 확보를 확보 일시 순으로, 남은 수량 전부를 채울 수 있는 행만, 일반 주문 가능 수량(안전 재고 제외) 안에서 옮긴다. 요청 키는 `EARLY:{원천 키}`(원천 `RELEASED:`, `RETURN_INSPECT:`, `STOCK_ADJ:`, `LEDGER_REV:`, IC-236 A, IC-242 A). 차수 배정 대기 행은 업무 일자가 기한 일자 이하일 때만(조건부 UPDATE에서 상태와 기한 재확인, IC-246 A)'),
   ('STOCK_REASSIGN','현재고 재배정','Stock Reassignment','자리만 남김 (IC-238 A). 창고 이동은 해제(창고 이동 전환) + 새 확보로 처리해 이 값을 쓰지 않는다 (IC-359 A). CK 허용 값에서 뺀다. 열 때 정할 것: 확보 `STOCK_ID`가 바뀌므로 입고 예정 복합 FK(IC-199 A)와의 관계, 해제·전환 전·후 현재고 ID 컬럼 필요 여부')),
 'RELEASE_REASON_CD': vals(
   ('PAYMENT_EXPIRED','결제 만료','Payment Expired','주문 3-4 A'),
   ('PAYMENT_FAILED','결제 실패','Payment Failed','PG 승인 실패·결제 취소 (주문 `PAYMENT_FAILED`)'),
   ('REPLACED_BY_NEW_ORDER','새 주문으로 대체','Replaced by New Order','같은 회원·장바구니로 새 주문을 만들어 이전 결제 대기 주문이 만료됨 (주문 `REPLACED_BY_NEW_ORDER`, OC-69 B, IC-183 A)'),
   ('ORDER_CANCELED','주문 취소','Order Canceled','작업 중 취소는 WMS 작업 취소 확인 뒤 해제 (4-7 A)'),
   ('GIFT_OPTION_CHANGED','선물 옵션 변경','Gift Option Changed','선물 수락 때 옵션 변경. 새 SKU 현재고를 먼저 잡고, 원래 행을 종결한 뒤 새 확보 행을 만든다(진행 중 확보 UK 때문, 4-9 A, IC-151 A)'),
   ('OPTION_CHANGED','출고 전 옵션 변경','Option Changed Before Shipment','출고 요청 전에 같은 가격의 다른 옵션으로 바꿈 (주문 OC-21 A). 선물 옵션 변경과 같은 순서: 새 SKU 현재고를 먼저 잡고, 원래 행을 종결한 뒤 새 확보 행을 만든다. 해제·전환 이력에 대체 확보 필수 (IC-182 A)'),
   ('GIFT_REJECTED','선물 거절','Gift Rejected','받는 사람이 선물을 거절해 주문이 취소됨 (주문 `GIFT_REJECTED`, IC-186 B)'),
   ('GIFT_TIMEOUT','선물 입력 기한 경과','Gift Timeout','받는 사람이 기한까지 배송지를 입력하지 않아 주문이 취소됨 (주문 `GIFT_TIMEOUT`, IC-186 B)'),
   ('OUT_OF_STOCK','결품','Out of Stock','출고 때 실물이 모자라고 기다릴 입고 예정이 없으며, 결제 대기이거나 고객이 차수 배정 대기에 동의하지 않음(1차는 늘 결품). 피킹 결품·실사 결품은 요청 키 접두어 `DLV_PICK:`, `WMS_COUNT:`로 가른다 (4-8 B, IC-179 A, IC-180 A, IC-187 A)'),
   ('SHIPMENT_REQUEST_CANCELED','출고 요청 취소','Shipment Request Canceled','주문 없는 출고 요청(교환·사고·반송·출고 누락 재발송, 비주문 출고)이 출고 전에 취소됨. 교환 철회인지 협찬 취소인지는 출고 요청 원인 코드로 본다 (4-10 A, IC-184 A). 교환 클레임의 철회·거절로 교환 재발송 출고 요청을 취소할 때도 이 값이다 (클레임 CL-13 A, IC-510 A)'),
   ('SUPPLY_UNAVAILABLE','공급 곤란','Supply Unavailable','예약 판매의 다음 차수가 없거나 차수가 취소됨. 결제를 마친 확보는 고객이 차수 배정 대기에 동의하지 않을 때 (5-9 A, IC-179 A). 다음 차수로 옮긴 확보에서 고객이 새 약정 공급일을 거절하거나 응답 기한까지 답이 없을 때도 (IC-293 A). 출고 요청 상품(교환 재발송 등)은 입고 대기에서 차수가 취소되고 대체 차수가 없을 때(차수 배정 대기는 주문 상품만, IC-240 A). 차수 취소인지 검수 양품 부족인지는 요청 키 접두어 `PLAN_CANCEL:`, `INSPECT_SHORT:`로 가른다. 입고 예정의 상태는 나중에 바뀌므로 근거로 쓰지 않는다 (IC-187 A, IC-206 A) 1차는 창고 이동 검수 양품 부족(`INSPECT_SHORT:`)만이고 나머지는 2차 (IC-471 A).'
   ' 이 해제는 배송 결품 처리(결품 수량, 주문 취소 수량, 결제 환불 요청)와 한 트랜잭션이고 결품 처리 키는 요청 키와 같다 (IC-476 A)'),
   ('INBOUND_PLAN_WAIT_EXPIRED','차수 배정 대기 만료','Inbound Plan Wait Expired','차수 배정 대기 기한까지 입고 예정이 생기지 않음. 일 배치가 해제하고 환급 (IC-180 A)'),
   ('WAREHOUSE_TRANSFER','창고 이동 전환','Warehouse Transfer Conversion','보관 센터 행의 확보를 이동 출발 때 종결하고 도착 창고 행에 새 확보를 만듦(결제 전이면 입고 예정 예약, 결제 뒤면 입고 대기, 이동 입고 예정). 해제·전환 이력에 대체 확보 필수, 해제·전환 후 종결 (IC-359 A)'),
   ('ADMIN_CORRECTION','관리자 정정','Administrator Correction','내부 대사 ②③이나 원천 대조에서 찾은 잘못 남은 확보를 관리자가 정리함 (8-3 A). 남은 수량 전부를 풀어 종결한다(부분 정정 없음, 수량만 틀린 확보는 원천을 고친 뒤 다시 확보, IC-226 A). 요청 키는 `RECON:{재고 예외 ID}:`로 시작한다 (IC-185 A). '
    '정정하는 트랜잭션에서 현재고 행을 잠그고 현재고 칸(또는 입고 예정 확보 수량)을 "이 행을 뺀 진행 중 확보 합계"와 비교한다: 이 행을 포함한 합계와 같으면 둘 다 줄이고, 뺀 합계와 같으면 확보 행만 고치고, 둘 다 아니면 정정하지 않고 재고 예외로 남긴다. '
    '대사 종류는 요청 키에 근거로만 남긴다 (IC-194 B, IC-200 A). 대사·재고 예외와 함께 2차 사용 (IC-195 A)')),
 'INBOUND_PLAN_TYPE_CD': vals(
   ('PRODUCTION','생산·구매 입고','Production or Purchase Inbound','판매 상품 생산 입고, 사은품·운영자재 구매 입고 (6-1 A, IC-49 C)'),
   ('TRANSFER','창고 이동','Warehouse Transfer','판매 상품의 창고 간 이동. 도착 창고 행에 만들고 출발 현재고 필수 (IC-358 C)')),
 'INBOUND_PLAN_STATUS_CD': vals(
   ('PLANNED','예정','Planned',''),
   ('PARTIALLY_RECEIVED','일부 입고','Partially Received','도착 수량이 예정보다 적음. 닫을 때 남은 수량은 다음 차수로 넘기거나 취소하고, 창고 이동은 분실로도 정리한다(잔량 정리 수량, 6-3 B, 5-9 A, IC-436 A)'),
   ('COMPLETED','완료','Completed','끝 상태'),
   ('CANCELED','취소','Canceled','끝 상태. 배정된 확보는 다음 차수로 옮기거나 공급 곤란으로 해제 (5-9 A)')),
 'INBOUND_PLAN_CLOSE_REASON_CD': vals(  # IC-435 A: 원인만, 처분(취소·이월·분실)은 잔량 정리 수량
   ('FULL_RECEIPT','전량 입고','Full Receipt','예정 수량을 모두 받고 닫음 (생산·구매 입고는 입고 = 예정, 창고 이동은 입고 = 출발 수량이고 출발하지 않은 수량은 취소 수량, 완료, IC-477 A)'),
   ('SUPPLY_SHORTAGE','공급 수량 부족','Supply Shortage','공장이 예정만큼 만들거나 보내지 못해 남은 수량을 받지 않고 닫음 (생산·구매 입고, 완료)'),
   ('TRANSFER_SHORTAGE','이동 도착 차이','Transfer Shortage','창고 이동에서 출발한 수량보다 적게 도착한 채 닫음(입고 < 출발 수량, IC-477 A). 분실 수량은 잔량 정리에서 확정 (창고 이동, 완료)'),
   ('PLAN_REVOKED','입고 계획 철회','Plan Withdrawn','받기 전에 계획을 철회 (입고 0, 취소)'),
   ('OTHER','기타','Other','위에 없는 원인. 내용은 관리자 작업 로그 (완료·취소)')),
 'PREORDER_SUSPENSION_REASON_CD': vals(  # IC-442 A: 상품 그룹 PREORDER_SUSPEND_REASON 재사용 (상품 PC-130 A)
   ('INBOUND_DELAY','입고 지연','Inbound Delay','납품일이 밀려 새 날짜가 확정되지 않음'),
   ('QUALITY_CHECK','품질 확인 중','Quality Check','입고분 품질 확인(이염·봉제 불량 의심)이 끝나지 않음'),
   ('OTHER','기타 운영 판단','Other','상세는 `SYS_STATUS_HIST` 사유 상세 (PC-130 A)')),
 'DELAY_REASON_CD': vals(
   ('PRODUCTION_DELAY','생산 지연','Production Delay',''),
   ('CARGO_SHIPMENT_DELAY','선적 지연','Shipping Delay','해외 생산'),
   ('QUALITY_ISSUE','품질 문제','Quality Issue',''),
   ('OTHER','기타','Other','')),
 'MONTHLY_CLOSING_STATUS_CD': vals(
   ('OPEN','미마감','Not Closed','아직 마감하지 않은 달. 업무 일자를 넣을 수 있다 (IC-262 A)'),
   ('PRE_CLOSED','가마감','Pre-Closed','월말 뒤 늦은 처리만 받는 단계. 원장 사유 코드의 `ATTR2`가 Y인 사유만 넣을 수 있다. 거치지 않고 바로 마감해도 되고, 가마감 취소로 미마감에 돌아갈 수 있다 (IC-264 A, IC-267 A)'),
   ('CLOSED','마감','Closed','업무 일자를 넣을 수 없다 (8-2 C)'),
   ('REVISION_ALLOWED','수정 입력 허용','Revision Allowed','마감한 달을 마감 수정 승인으로 다시 열어 업무 일자를 넣을 수 있다 (IC-260 B, IC-262 A). 재마감하면 마감으로 돌아가고 그 달 이후 스냅샷을 다시 계산한다'),
   ('FINALIZED','결산 확정','Finalized','회계 결산이 끝나 잠근 달. 업무 일자를 넣을 수 없고 마감 수정도 할 수 없으며 되돌리지 않는다. 오류는 미마감 달에 넣는다: 원장 오기는 정정·재기록, 실물 차이는 2차 실사 조정 (IC-265 A, IC-287 A)')),
 'STOCK_EXCEPTION_TYPE_CD': vals(
   ('INV_WMS_RECONCILIATION','INV·WMS 대사 차이','INV-WMS Reconciliation Difference','대사. 대상 판매 상품·사은품·운영자재 현재고 (IC-48 A). 매일 INV 실물 합계와 WMS 선반 합계 비교 (1-8 A)'),
   ('INTERNAL_RECONCILIATION_PHYSICAL','내부 대사 ① 실물','Internal Reconciliation (Physical)','대사. 대상 현재고. 실물 = 전날 스냅샷 + 당일 원장 (8-3 A)'),
   ('INTERNAL_RECONCILIATION_COMMITMENT','내부 대사 ② 확보','Internal Reconciliation (Commitment)','대사. 대상 현재고. 예약·할당 = 확보 행 남은 수량 합계'),
   ('INTERNAL_RECONCILIATION_INBOUND_PLAN','내부 대사 ③ 입고 예정','Internal Reconciliation (Inbound Plan)','대사. 대상 입고 예정. 확보 수량 = 배정된 확보 합계'),
   ('INTERNAL_RECONCILIATION_HOLD','내부 대사 ⑤ 보류','Internal Reconciliation (Hold)','대사. 대상 현재고. 보류 = 진행 중 보류 건의 남은 수량 합계 (IC-52 C). 보류 건별로 보류 설정·정상 해제·불량 전환도 맞춘다 (IC-298 B, 대상 보류 건 IC-349 A)'),
   ('INTERNAL_RECONCILIATION_TRANSFER','내부 대사 ⑥ 창고 이동','Internal Reconciliation (Warehouse Transfer)','대사. 대상 입고 예정(창고 이동). 진행 중이면 출발 원장 합계 = 출발 수량 캐시 ≤ 예정 수량이고 도착 원장 합계 ≤ 출발 원장 합계, 종결이면 출발 원장 합계 = 도착 원장 합계 (IC-361 B, IC-466 B)'),
   ('INTERNAL_RECONCILIATION_FREEBIE','내부 대사 ⑦ 사은품 예약','Internal Reconciliation (Free Gift Reservation)','대사. 대상 사은품 현재고. 예약 수량 = 주문 부가 정보에서 이 현재고를 가리키고 예약 상태가 예약 중인 사은품 수량 합계 (내부 대사 ②와 같은 방식, 주문 OC-362 A~OC-364 A, IC-537 A)'),
   ('INTERNAL_RECONCILIATION_MONTHLY','내부 대사 ④ 월 수불','Internal Reconciliation (Monthly Movement)','대사. 대상 현재고. 비교 구분 실물 합계. 전월말 실물 + 월 누계 입고 − 출고 − 처분 + 조정 + 창고 이동 + 세트 전환 = 당월말 실물 (월 마감 때, IC-7 A, IC-380 A)'),
   ('FIELD_DISCOVERY','현장 발견','Field Discovery','대상 판매 상품·사은품·운영자재 현재고 (IC-48 A). 대사 없이 창고에서 발견한 차이를 직접 등록 (7-7 A). 피킹 결품은 결품 트랜잭션이 확인 중으로 만들고(같은 현재고에 확인 중 행이 있으면 처리 내용에 덧붙임), 담당자가 위치를 다시 찾아 초과 발견 조정 또는 못 찾음으로 종결한다 (IC-518 B, IC-519 A, IC-522 A). 1차에 담당자가 직접 등록해 실사 조정(분실, 파손, 초과 발견, 입력 오류 정정, 원인 불명)으로 닫는 것도 쓴다 (IC-542 A)'),
   ('EXPIRED_RESERVATION','만료 지난 예약','Expired Reservation Remaining','신호 1. 대상 확보. 만료 배치 실패'),
   ('INSPECTION_BACKLOG','검수 대기 적체','Inspection Backlog','신호 2. 대상 현재고. 기준 일수보다 오래된 생산·반품(고객 직접 반품 포함)·반송 입고분이 아직 검수 대기 (원장 입고 행의 처리 시각으로 판정, IC-2 B, IC-90 B)'),
   ('OVERDUE_INBOUND_PLAN','예정일 지난 미입고','Overdue Inbound Plan','신호 4. 대상 입고 예정'),
   ('LONG_HOLD','오래된 보류','Long Hold','신호 6. 대상 현재고. 진행 중 보류 건의 해제 예정일이 지났거나, 해제 예정일이 없고 시작 일시 + 기준 일수가 지남 (IC-56 A)'),
   ('RESTOCK_DEMAND','재입고 수요','Restock Demand','신호 7. 대상 현재고. 살 수 있는 수가 0인데 재입고 신청이 기준 수 이상 (생산 판단 참고)'),
   ('LOW_STOCK','리오더 기준 도달','Reorder Point Reached','신호 9. 대상 현재고. 판매 가능 + 입고 기간 안 진행 중 입고 예정의 남은 수량(예정 − 검수 양품 − 검수 불량 − 확보, 음수면 0) <= `REORDER_POINT_QTY`. 사은품은 증정 가능, 운영자재는 정상에 남은 수량(예정 − 입고)을 더한다. 대상 판매 상품·사은품·운영자재 현재고 (IC-3 A, IC-8 A, IC-20 B, IC-49 C)')),
 'STANDARD_GRADE_CD': vals(
   ('A','A 등급','Grade A','판매 상위 (IC-312 A)'),
   ('B','B 등급','Grade B','중간'),
   ('C','C 등급','Grade C','하위·장기 체류'),
   ('NONE','등급 없음','No Grade','판매 이력 없음. 현재고·이력의 등급 NULL을 기본값 찾을 때 이 값으로 읽는다. 판매 상위 누적 비율은 NULL (IC-312 A)')),
 'GRADE_STANDARD_CHANGE_REASON_CD': vals(  # IC-450 A
   ('INITIAL','최초 등록','Initial','처음 넣는 버전. 직전 버전·승인 없음 (CK)'),
   ('BAND_CHANGE','등급 구간 변경','Band Change','상한 비율을 바꿈. 예: A 20 → 25%'),
   ('DEFAULT_QTY_CHANGE','기본 수량 조정','Default Quantity Change','기본 안전 재고·리오더 기준·보관 센터 기본값을 바꿈. 예: A 안전 재고 5 → 8'),
   ('CALCULATION_RULE_CHANGE','산정 방식 변경','Calculation Rule Change','등급 산정 규칙·자동 계산 방식을 바꿈. 예: 관측 3 → 6개월'),
   ('CORRECTION','입력 오류 정정','Correction','잘못 넣은 버전을 새 버전으로 바꿈. 상세 필수 (CK)'),
   ('OTHER','기타','Other','상세 필수 (CK)')),
 'GRADE_BAND_BASIS_CD': vals(  # IC-454 A
   ('SKU_COUNT_SHARE','SKU 순위 비율','SKU Count Share','판매 순위 / SKU 수. 5종 중 1위는 20%'),
   ('SALES_QTY_SHARE','판매 수량 누계 비율','Sales Quantity Share','판매 수량 누계 / 전체 판매 수량. 경계 규칙 필수 (CK)')),
 'CUMULATIVE_BOUNDARY_RULE_CD': vals(  # IC-454 A
   ('BEFORE_ACCUMULATION','포함 전 누계 기준','Before Accumulation','그 SKU를 넣기 전 누계 < 상한이면 그 등급. 1위는 0%라 늘 A'),
   ('AFTER_ACCUMULATION','포함 후 누계 기준','After Accumulation','그 SKU를 넣은 뒤 누계 ≤ 상한이면 그 등급. 1위가 60%면 C')),
 'SALES_MEASURE_CD': vals(  # IC-455 A
   ('ORDER_QTY','주문 수량','Order Quantity','판매 집계 주문 수량'),
   ('NET_QTY','순판매 수량','Net Quantity','주문 − 취소 − 반품')),
 'GRADE_COHORT_SCOPE_CD': vals(  # IC-456 A
   ('ALL_SKU','전체 판매 SKU','All SKUs','모든 판매 SKU를 한 집단으로'),
   ('MID_CATEGORY','관리 중분류별 SKU','By Middle Category','관리 분류 중분류마다 따로. 최소 비교 SKU 수 미만 중분류는 전체 집단으로 (IC-457 A)')),
 'SALES_TIE_RULE_CD': vals(  # IC-456 A
   ('SAME_SCORE_GROUP','동점 동일 등급','Same Score Group','같은 판매량은 같은 순위·누계로 보아 같은 등급'),
   ('SKU_ID_ASC','SKU 번호순','SKU ID Ascending','같은 판매량은 SKU 번호가 작은 쪽이 앞')),
 'SAFETY_STOCK_METHOD_CD': vals(  # IC-460 A
   ('FIXED_QTY','고정 수량','Fixed Quantity','기본 안전 재고 수량을 그대로 (지금 방식)'),
   ('SALES_COVER_DAYS','판매 일수 기준','Sales Cover Days','올림(일평균 판매 × 목표 일수)에 최소·최대 적용')),
 'REORDER_POINT_METHOD_CD': vals(  # IC-461 A
   ('FIXED_QTY','고정 수량','Fixed Quantity','기본 리오더 기준을 그대로. NULL이면 감시 안 함'),
   ('LEAD_TIME_DEMAND','조달 소요 기준','Lead Time Demand','올림(일평균 판매 × 표준 조달 일수) + 그 행 안전 재고')),
 'STOCK_GRADE_CD': vals(
   ('A','A 등급 (상위 판매)','Grade A (Top Sellers)','지난 3개월 판매 상위. 기준 비율과 등급별 안전 재고·리오더 기준 기본값은 재고 등급 기준 `INV_STOCK_GRADE_STANDARD`에 있다 (IC-309 A). 값 목록의 원천도 그 테이블이고 공통코드 그룹은 두지 않는다 (IC-313 B)'),
   ('B','B 등급 (중간)','Grade B (Mid Sellers)',''),
   ('C','C 등급 (하위·장기 체류)','Grade C (Slow Movers)','처분 후보·장기 체류 추출 대상 (`LAST_OUTBOUND_AT`과 함께)')),
 'STOCK_EXCEPTION_STATUS_CD': vals(
   ('CHECKING','확인 중','Checking',''),
   ('ADJUSTED','조정 완료','Adjusted','대사·현장 발견. 실사 조정 원장을 넣음 (7-7 A)'),
   ('NO_ADJUSTMENT','조정 없음','No Adjustment','대사·현장 발견. 실사 결과 INV가 맞음'),
   ('RESOLVED','처리 완료','Resolved','감시 신호')),
 'RECONCILIATION_TARGET_CD': vals(
   ('STOCK','판매 상품 현재고','Stock on Hand','INV·WMS 대사, 내부 대사 ①②④⑤'),
   ('FREEBIE_STOCK','사은품 현재고','Free Gift Stock','INV·WMS 대사 (IC-48 A), 내부 대사 ⑦ (IC-537 A)'),
   ('SUPPLY_STOCK','운영자재 현재고','Operating Supply Stock','INV·WMS 대사 (IC-48 A)'),
   ('INBOUND_PLAN','입고 예정','Inbound Plan','내부 대사 ③⑥')),
 'RECONCILIATION_RUN_STATUS_CD': vals(
   ('RUNNING','실행 중','Running',''),
   ('COMPLETED','완료','Completed','건수 3개를 채움'),
   ('FAILED','실패','Failed','실패 내용을 채움')),
 'RECONCILIATION_BUCKET_CD': vals(
   ('PHYSICAL_TOTAL','실물 합계','Physical Total','INV·WMS 대사, 내부 대사 ④. 판매 상품은 `PHYSICAL_TOTAL_QTY` (IC-12 A, IC-50 A)'),
   ('NORMAL','정상','Normal','내부 대사 ①'),
   ('INSPECTION_PENDING','검수 대기','Inspection Pending','내부 대사 ①'),
   ('DEFECTIVE','불량','Defective','내부 대사 ①'),
   ('HOLD','보류','Hold','내부 대사 ①⑤'),
   ('RESERVED','예약','Reserved','내부 대사 ②'),
   ('ALLOCATED','할당','Allocated','내부 대사 ②'),
   ('INBOUND_PLAN_COMMITTED','입고 예정 확보','Inbound Plan Committed','내부 대사 ③'),
   ('HOLD_SET','보류 설정','Hold Set','내부 대사 ⑤ 보류 건별. 보류 설정 원장 순합계 = 보류 건의 보류 수량 (IC-298 B, IC-349 A)'),
   ('HOLD_RELEASE','정상 해제','Hold Released to Normal','내부 대사 ⑤ 보류 건별. 보류 해제 원장 합계 = 정상 해제 수량 (IC-298 B, IC-349 A)'),
   ('HOLD_TO_DEFECT','불량 전환','Hold Moved to Defective','내부 대사 ⑤ 보류 건별. 보류에서의 불량 전환 원장 합계 = 불량 전환 수량 (IC-298 B, IC-349 A)'),
   ('TRANSFER_SHIPPED','이동 출고','Transfer Shipped','내부 대사 ⑥ 진행 중 이동. 장부 = 입고 예정의 출발 수량 캐시, 비교 = 출발 원장 합계. 다르거나 예정보다 많을 때 차이 (IC-361 B, IC-466 B)'),
   ('TRANSFER_RECEIVED','이동 입고','Transfer Received','내부 대사 ⑥ 종결된 이동. 장부 = 출발 원장 합계, 비교 = 도착 원장 합계(이동 중 분실 정리 행 포함) (IC-361 B, IC-362 B)')),
 'RUN_OUTCOME_CD': vals(
   ('MATCHED','일치','Matched','예정 대상을 모두 비교했고 차이 0 (IC-335 A)'),
   ('DIFFERENCE_FOUND','차이 발견','Difference Found','예정 대상을 모두 비교했고 차이 있음'),
   ('NO_TARGET','비교 대상 없음','No Target','예정 0. 예: 사은품이 없는 날의 사은품 대사, 진행 중 입고 예정이 없는 날의 내부 대사 ③'),
   ('PARTIAL','일부만 비교','Partially Compared','미비교가 1건 이상. 전부 일치로 볼 수 없다')),
 'RECONCILIATION_SCOPE_CD': vals(
   ('ALL','전체','All','대상 종류 전체 (IC-339 A). 최근 결과는 이 범위의 실행에서 고른다 (IC-344 A)'),
   ('SKU_LIST','SKU 지정','SKU List','지정한 SKU만. 조건은 `SCOPE_FILTER_JSON`'),
   ('STYLE','스타일 지정','Style','지정한 스타일의 SKU만. 조건은 `SCOPE_FILTER_JSON`'),
   ('WAREHOUSE','창고 지정','Warehouse','지정한 창고의 현재고 행만. 조건은 `SCOPE_FILTER_JSON`의 창고 ID (IC-369 A). 예: 부산 보관센터 실사 뒤 부산만 재대사')),
 'EXECUTION_TRIGGER_CD': vals(
   ('SCHEDULED','정기','Scheduled','야간 배치 (IC-337 A). 배치 실행 이력 필수'),
   ('MANUAL','수동','Manual','담당자 재점검'),
   ('RETRY','실패 재실행','Retry','실패한 실행을 다시 돌림. 재실행 대상 필수'),
   ('AFTER_RECLOSE','재마감 뒤 재대사','After Reclose','마감 수정·재마감으로 바뀐 지난 기준일을 다시 대사. 배치 실행 이력 필수')),
 'FAILURE_REASON_CD': vals(
   ('SOURCE_READ_FAILED','비교 자료 읽기 실패','Source Read Failed','장부·WMS·스냅샷·확보를 읽다 실패 (IC-345 A)'),
   ('COMPARISON_TIMEOUT','비교 시간 초과','Comparison Timeout','비교 쿼리가 제한 시간을 넘음'),
   ('RESULT_WRITE_FAILED','결과 저장 실패','Result Write Failed','완료·재고 예외를 한 트랜잭션으로 저장하다 롤백 (IC-343 A)'),
   ('ABORTED','관리자 중단','Cancelled by Administrator','관리자가 실행을 중단'),
   ('OTHER','기타','Other','실패 내용에 적음')),
}
# 같은 등급 값을 쓰는 컬럼은 값 행을 다시 펼치지 않고 원래 컬럼을 가리킨다 (결제 PYC-86 A 방식)
CODES['APPLIED_STOCK_GRADE_CD'] = CODES['STOCK_GRADE_CD']
CODES['STOCK_GRADE_CANDIDATE_CD'] = CODES['STANDARD_GRADE_CD']  # IC-458 A
CODES['BEFORE_STOCK_GRADE_CD'] = CODES['STOCK_GRADE_CD']
CODES['RECONCILIATION_TYPE_CD'] = CODES['STOCK_EXCEPTION_TYPE_CD']  # 대사 8개만 CK로 씀
CODES['BEFORE_STATUS_CD'] = CODES['AFTER_STATUS_CD'] = CODES['STOCK_COMMITMENT_STATUS_CD']  # 확보 해제·전환 이력 해제·전환 전·후 상태 (IC-201 A)
REUSE = {'APPLIED_STOCK_GRADE_CD': 'STOCK_GRADE', 'BEFORE_STOCK_GRADE_CD': 'STOCK_GRADE', 'RECONCILIATION_TYPE_CD': 'STOCK_EXCEPTION_TYPE',
         'BEFORE_STATUS_CD': 'STOCK_COMMITMENT_STATUS', 'AFTER_STATUS_CD': 'STOCK_COMMITMENT_STATUS', 'PREORDER_SUSPENSION_REASON_CD': 'PREORDER_SUSPENSION_REASON', 'STOCK_GRADE_CANDIDATE_CD': 'STANDARD_GRADE'}  # IC-442 A 상품 그룹, IC-458 A
# 2026-12-02 사용자 지시 "어떤 코드이건 값 목록 재사용으로 표기한 행들은 원래 코드값 표기하는 것처럼 수정해줘" (결제 PYC-137 B와 같은 방식):
# 값 목록 재사용·같은 이름 컬럼도 값 행을 펼친다. 대신 재사용 컬럼 설명에 원래 컬럼과 "값 목록 CK를 함께 고친다"를 적는다 (지시 규칙 4).
REUSE_NO_ROWS = {}
SAME_NAME_FOLD = False
_SAME_LIST = {  # (테이블, 컬럼) → 값 목록이 같은 원래 컬럼
 ('INV_SAFETY_STOCK_HIST', 'APPLIED_STOCK_GRADE_CD'): 'INV_STOCK.STOCK_GRADE_CD', ('INV_SAFETY_STOCK_HIST', 'BEFORE_STOCK_GRADE_CD'): 'INV_STOCK.STOCK_GRADE_CD',
 ('INV_STOCK_COMMITMENT_EVENT', 'BEFORE_STATUS_CD'): 'INV_STOCK_COMMITMENT.STOCK_COMMITMENT_STATUS_CD', ('INV_STOCK_COMMITMENT_EVENT', 'AFTER_STATUS_CD'): 'INV_STOCK_COMMITMENT.STOCK_COMMITMENT_STATUS_CD',
 ('INV_STOCK_COMMITMENT_EVENT', 'RELEASE_REASON_CD'): 'INV_STOCK_COMMITMENT.RELEASE_REASON_CD', ('INV_RECONCILIATION_RUN', 'RECONCILIATION_TYPE_CD'): 'INV_STOCK_EXCEPTION.STOCK_EXCEPTION_TYPE_CD',
 ('INV_FREEBIE_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD'): 'INV_STOCK_LEDGER.ADJUSTMENT_DETAIL_REASON_CD', ('INV_FREEBIE_LEDGER', 'DEFECT_REASON_CD'): 'INV_STOCK_LEDGER.DEFECT_REASON_CD',
 ('INV_SUPPLY_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD'): 'INV_STOCK_LEDGER.ADJUSTMENT_DETAIL_REASON_CD',
 ('INV_INBOUND_PLAN', 'PREORDER_SUSPENSION_REASON_CD'): 'PRD_STYLE_COLOR.PREORDER_SUSPENSION_REASON_CD',  # IC-442 A
 ('INV_STOCK', 'STOCK_GRADE_CANDIDATE_CD'): 'INV_STOCK_GRADE_STANDARD.STANDARD_GRADE_CD'}  # IC-458 A
for _t in T:
    for _g, _cs in _t['cols']:
        for _k, _c in enumerate(_cs):
            if (_t['t'], _c[0]) in _SAME_LIST:
                _cs[_k] = _c[:7] + (_c[7] + f' 값 목록은 `{_SAME_LIST[(_t["t"], _c[0])]}`와 같다. 값 목록 CK를 함께 고친다.',)

# 공통코드에 둘 정책값 (컬럼이 아니라 `SYS_CODE` 값·`ATTR`)
POLICY = [
 ('수불 사유 회계 구분', '`STOCK_LEDGER_REASON_CD`, `FREEBIE_LEDGER_REASON_CD`, `SUPPLY_LEDGER_REASON_CD`의 `ATTR1` (매출원가, 판관비, 감모손실, 폐기손실, 해당 없음, 클레임 귀책에 따름). 비주문 출고는 배송 `NON_ORDER_TYPE_CD`의 `ATTR` (코드 그룹 `ATTR` 그대로, 공통 CM-29 A, IC-515 A)', '7-8 A, IC-46 A'),
 ('리오더 입고 기간', '리오더 판정에 더하는 입고 예정의 범위(오늘 + n일). 판매 상품과 사은품·운영자재 2개 (예: 30일, 7일) · 키 `STOCK_POLICY.REORDER_LEAD_DAYS_SALE`·`STOCK_POLICY.REORDER_LEAD_DAYS_SUPPLY` (IC-515 A)', 'IC-20 B, IC-49 C'),
 ('남은 수량 표시 임계값', '살 수 있는 수가 이 값 이하일 때만 "n개 남음"을 보여 준다 (예: 5개) · 키 `STOCK_POLICY.LOW_REMAINING_DISPLAY_QTY` (IC-515 A)', '5-4 A'),
 ('재입고 알림 기준 수량', '살 수 있는 수가 이 값 이상이면 재입고 알림을 보낸다 (예: 3개) · 키 `STOCK_POLICY.RESTOCK_NOTIFY_MIN_QTY` (IC-515 A)', '5-5 B'),
 ('실사 조정 승인 기준 수량', '비교 수량이 이 값을 넘으면 승인 관리자 필수. 원장에 넣을 때 적용 승인 기준 수량으로 복사해 CHECK가 검사한다 · 키 `STOCK_POLICY.STOCKTAKE_APPROVAL_QTY` (IC-515 A)', '7-7 A, IC-111 A'),
 ('재고 마감 시각', '일 스냅샷과 내부 대사를 도는 시각 (예: 0시) · 키 `STOCK_POLICY.DAILY_CLOSING_TIME` (IC-515 A)', '8-1 A'),
 ('감시 기준', '검수 대기 적체 일수, 오래된 보류 일수(해제 예정일이 없는 보류 건), 재입고 수요 신청 수 · 키 `STOCK_POLICY.INSPECTION_BACKLOG_DAYS`·`STOCK_POLICY.STALE_HOLD_DAYS`·`STOCK_POLICY.RESTOCK_DEMAND_COUNT` (공통 CM-29 A로 예외 유형 `ATTR`에서 옮김, IC-515 A)', '8-8 B, IC-2 B, IC-56 A'),
 ('예외 유형별 대상', '`STOCK_EXCEPTION_TYPE_CD`의 `ATTR1`에 대상(판매 상품·사은품·운영자재 현재고, 확보, 입고 예정) (코드 그룹 `ATTR` 그대로, 공통 CM-29 A, IC-515 A)', 'T-1 A, IC-48 A'),
]

# 확정 칸은 컬럼 검토에서 사용자가 확정한 것만 넣는다. T-10 A의 선택(7개)은 결정 기록에 있다 (2026-11-28 사용자 지시)
# INV_STOCK: 2026-11-28 IC-80 뒤 사용자가 "현재고 테이블 확정 체크 해"로 이름·컬럼 전체를 확정
NAME_CONFIRMED = {'INV_STOCK', 'INV_STOCK_LEDGER', 'INV_SAFETY_STOCK_HIST', 'INV_STOCK_COMMITMENT', 'INV_STOCK_COMMITMENT_EVENT', 'INV_MONTHLY_CLOSING'}  # 수불 원장: 2026-11-28, 안전 재고 변경 이력·출고용 재고 확보·해제·전환 이력: 2026-11-29 사용자 확정 지시 (해제·전환 이력은 IC-248 A, 월 마감은 IC-279 A)
CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = {'INV_STOCK', 'INV_STOCK_LEDGER', 'INV_SAFETY_STOCK_HIST', 'INV_STOCK_COMMITMENT', 'INV_STOCK_COMMITMENT_EVENT', 'INV_MONTHLY_CLOSING'}
# 확정 테이블에 나중에 더해 아직 확정하지 않은 컬럼과, 인덱스·제약 행을 고르는 표시 문자열 (IC-129 재확인 A)
# 관리자 FK 인덱스 (IC-513 A, 2026-12-07): MySQL이 FK에 요구하는 인덱스를 테이블마다 한 행으로 적는다 (이미 IX 행이 있는 입고 예정 담당은 그 행)
def _adm_cols(t):
    out = []
    for g in t['cols']:
        for c in (g[1] if isinstance(g, tuple) and len(g) == 2 and isinstance(g[1], list) else [g]):
            if isinstance(c, tuple) and c[6] == 'FK → `SYS_ADMIN_USER`': out.append(c[0])
    return out
for _t in T:
    _a = [c for c in _adm_cols(_t) if c not in ' '.join(_t['idx'])]
    if _a: _t['idx'].append('IX ' + ', '.join(f'`{c}`' for c in _a) + ' (FK → `SYS_ADMIN_USER`, MySQL이 FK에 요구하는 인덱스, IC-513 A)')

# 1차 확정(render.py P1_CONFIRMED) 뒤 바뀐 1차 컬럼: P1_CONFIRMED가 UNCONFIRMED_COLS를 다시 체크하므로 따로 둔다 (주문·배송 P1_UNCONFIRMED_COLS와 같은 방식)
P1_UNCONFIRMED_COLS = {('INV_STOCK_LEDGER', 'CLAIM_ITEM_ID'),  # IC-507 A (2026-12-06): 이름이 바뀐 컬럼
                       # IC-513 A (2026-12-07): 값 참조 → 관리자 FK가 된 1차 컬럼
                       ('INV_STOCK_LEDGER', 'REQUESTED_BY_ADMIN_USER_ID'), ('INV_STOCK_LEDGER', 'APPROVED_BY_ADMIN_USER_ID'), ('INV_STOCK_COMMITMENT_EVENT', 'APPROVED_BY_ADMIN_USER_ID'),
                       ('INV_INBOUND_PLAN', 'OWNER_ADMIN_USER_ID'), ('INV_STOCK_EXCEPTION', 'PROCESSED_BY_ADMIN_USER_ID'), ('INV_STOCK_EXCEPTION', 'PROCESSED_AT'), ('INV_STOCK_GRADE_STANDARD', 'APPROVED_BY_ADMIN_USER_ID'),
                       ('INV_RECONCILIATION_RUN', 'BATCH_RUN_ID'),  # IC-514 A (2026-12-07): 이름이 바뀐 1차 컬럼
                       ('INV_INBOUND_PLAN', 'PLANNED_RECEIPT_ID'), ('INV_RECONCILIATION_RUN', 'OPEN_WAREHOUSE_WORK_CNT')}  # IC-535 A·IC-536 A (2026-12-13): 이름이 바뀐 1차 컬럼
UNCONFIRMED_COLS = {# 앞 17개: IC-410~IC-419, 그다음 8개: IC-422~IC-429 (2026-12-05), 맨 앞 2개: IC-458 A
                    ('INV_STOCK', 'STOCK_GRADE_CANDIDATE_CD'), ('INV_STOCK', 'STOCK_GRADE_CANDIDATE_MONTH_CNT'),
                    ('INV_STOCK_COMMITMENT_EVENT', 'BEFORE_REMAINING_COMMITTED_QTY'), ('INV_STOCK_COMMITMENT_EVENT', 'AFTER_REMAINING_COMMITTED_QTY'), ('INV_STOCK_COMMITMENT_EVENT', 'REVERSED_SHIPMENT_WAYBILL_ID'),
                    ('INV_STOCK_COMMITMENT_EVENT', 'REVERSED_SHIPMENT_REQUEST_ITEM_ID'), ('INV_STOCK_COMMITMENT_EVENT', 'INBOUND_PLAN_MOVE_REASON_CD'), ('INV_STOCK_COMMITMENT_EVENT', 'BEFORE_REMAINING_INSPECTED_NORMAL_QTY'),
                    ('INV_STOCK_COMMITMENT_EVENT', 'BLOCKING_STOCK_COMMITMENT_ID'), ('INV_STOCK_COMMITMENT_EVENT', 'BEFORE_EARLY_ALLOCATION_GENERAL_ORDERABLE_QTY'),
                    ('INV_SAFETY_STOCK_HIST', 'SAFETY_STOCK_CHANGE_CHANNEL_CD'), ('INV_SAFETY_STOCK_HIST', 'BULK_SOURCE_ROW_NO'), ('INV_SAFETY_STOCK_HIST', 'NORMAL_QTY_AT_CHANGE'), ('INV_SAFETY_STOCK_HIST', 'RESERVED_QTY_AT_CHANGE'),
                    ('INV_SAFETY_STOCK_HIST', 'ALLOCATED_QTY_AT_CHANGE'), ('INV_SAFETY_STOCK_HIST', 'OTHER_WAREHOUSE_ORDERABLE_QTY_AT_CHANGE'), ('INV_SAFETY_STOCK_HIST', 'BEFORE_SOLD_OUT_AT'), ('INV_SAFETY_STOCK_HIST', 'STOCK_GRADE_EVAL_YM_AT_CHANGE'),
                    ('INV_SAFETY_STOCK_HIST', 'SAFETY_USAGE_WINDOW_START_AT'), ('INV_SAFETY_STOCK_HIST', 'SAFETY_USAGE_WINDOW_END_AT'), ('INV_SAFETY_STOCK_HIST', 'SAFETY_STOCK_USED_QTY_IN_WINDOW'), ('INV_SAFETY_STOCK_HIST', 'RELATED_INBOUND_PLAN_ID'),
                    ('INV_SAFETY_STOCK_HIST', 'INBOUND_PLANNED_DT_AT_CHANGE'), ('INV_SAFETY_STOCK_HIST', 'INBOUND_UNRECEIVED_QTY_AT_CHANGE'), ('INV_SAFETY_STOCK_HIST', 'PLANNED_RELEASE_AT'), ('INV_SAFETY_STOCK_HIST', 'PLANNED_RELEASE_QTY'),
                    ('INV_SAFETY_STOCK_HIST', 'RELATED_STOCK_EXCEPTION_ID'), ('INV_SAFETY_STOCK_HIST', 'RELATED_EXHIBITION_ID'),  # IC-512 A
                    ('INV_STOCK', 'STYLE_COMPOSITION_TYPE_CD'), ('INV_STOCK_LEDGER', 'STOCK_HOLD_ID'), ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD'), ('INV_STOCK_LEDGER', 'STOCK_EXCEPTION_ID'), ('INV_STOCK_COMMITMENT', 'INITIAL_INBOUND_PLAN_ID'), ('INV_STOCK_LEDGER', 'INBOUND_PLAN_ID'), ('INV_STOCK_LEDGER', 'TRANSFER_INBOUND_PLAN_ID'), ('INV_STOCK', 'WAREHOUSE_ID'), ('INV_STOCK', 'WAREHOUSE_LOCATION_ID')}  # IC-352 B 창고 FK, IC-353 재확인 A 대표 로케이션 (2026-12-02)  # IC-297 A: 보류 건 복합 FK로 바뀜 (2026-12-02). IC-129 B 수동 안전 재고 종료일, IC-199 A 입고 예정 컬럼 3개는 2026-11-29 사용자 확정 지시로 확정
UNCONFIRMED_X = {('INV_STOCK_LEDGER', 'IC-544 A'), ('INV_STOCK_LEDGER', 'IC-520 A'), ('INV_STOCK_LEDGER', 'IC-521 A'),  # 2026-12-07 피킹 결품 실사 조정 CHECK
                 ('INV_RECONCILIATION_RUN', 'IC-514 A'), ('INV_STOCK_LEDGER', 'IC-513 A'), ('INV_STOCK_COMMITMENT_EVENT', 'IC-513 A'), ('INV_INBOUND_PLAN', 'IC-513 A'), ('INV_STOCK_EXCEPTION', 'IC-513 A'), ('INV_STOCK_GRADE_STANDARD', 'IC-513 A'),  # IC-513 A (2026-12-07)
                 ('INV_STOCK', 'IC-458 A'), ('INV_SAFETY_STOCK_HIST', 'IC-460 A'), ('INV_SAFETY_STOCK_HIST', 'IC-512 A'),  # IC-458 A·IC-460 A (2026-12-05)
                 ('INV_STOCK_COMMITMENT_EVENT', 'IC-422 A'), ('INV_STOCK_COMMITMENT_EVENT', 'IC-423 A'), ('INV_STOCK_COMMITMENT_EVENT', 'IC-426 A'), ('INV_STOCK_COMMITMENT_EVENT', 'IC-427 A'), ('INV_STOCK_COMMITMENT_EVENT', 'IC-428 A'), ('INV_STOCK_COMMITMENT_EVENT', 'IC-429 A'),  # IC-422~IC-429 (2026-12-05)
                 ('INV_STOCK_COMMITMENT_EVENT', 'IC-485 A'),  # IC-485 A (2026-12-05)
                 ('INV_SAFETY_STOCK_HIST', 'IC-410 A'), ('INV_SAFETY_STOCK_HIST', 'IC-414 A'), ('INV_SAFETY_STOCK_HIST', 'IC-415 A'), ('INV_SAFETY_STOCK_HIST', 'IC-417 A'), ('INV_SAFETY_STOCK_HIST', 'IC-418 A'), ('INV_SAFETY_STOCK_HIST', 'IC-419 A'),  # IC-410~IC-419 (2026-12-05)
                 ('INV_STOCK_LEDGER', 'IC-409 A'), ('INV_STOCK_COMMITMENT', 'IC-409 A'), ('INV_STOCK_COMMITMENT', 'MySQL은 FK 컬럼을 앞에 둔'), ('INV_STOCK_LEDGER', 'IC-373 A'), ('INV_STOCK', 'IC-353 재확인 A'), ('INV_STOCK', 'IC-366 A'), ('INV_STOCK_LEDGER', 'IC-365 B'), ('INV_STOCK_LEDGER', 'IC-367 A'), ('INV_STOCK_LEDGER', 'IC-358 C'), ('INV_STOCK_LEDGER', 'IC-362 B'), ('INV_STOCK_COMMITMENT', 'IC-359 A'), ('INV_STOCK_COMMITMENT_EVENT', 'IC-359 A')}  # 2026-12-02 창고 2곳으로 고친 확정 테이블의 인덱스·CHECK 행  # IC-281~IC-283 A·IC-288 B로 고친 CHECK·UK는 2026-11-29 IC-290 A로 확정
# IC-240 A 확보 CK는 IC-248 A로, IC-129 B 현재고 CK는 2026-11-29 사용자 확정 지시로 확정했다
# 확정 뒤 뜻(설명)이 바뀐 코드 값: 확정 칸을 비운다 (IC-241 A, 용어만 바뀐 값은 넣지 않음)
UNCONFIRMED_VALS = {('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'CONSUMER_WITHDRAWAL_RETURN'), ('INV_STOCK_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD', 'PICK_SHORTAGE'),  # IC-520 A (2026-12-07) 새 값
                    ('INV_STOCK_COMMITMENT', 'RELEASE_REASON_CD', 'SUPPLY_UNAVAILABLE'), ('INV_STOCK_COMMITMENT_EVENT', 'RELEASE_REASON_CD', 'SUPPLY_UNAVAILABLE'),  # IC-471 A: 1차로 연 값
                    ('INV_SAFETY_STOCK_HIST', 'SAFETY_STOCK_CHANGE_REASON_CD', 'POLICY_DEFAULT_CHANGE'), ('INV_SAFETY_STOCK_HIST', 'SAFETY_STOCK_CHANGE_REASON_CD', 'CALCULATED_SAFETY_STOCK'),  # 둘째: IC-460 A 새 값
                    # IC-414 A·IC-415 A·IC-417 A·IC-418 A (2026-12-05): 관리자 변경 사유 4개에 근거 컬럼 필수·연결이 붙어 뜻이 넓어짐
                    ('INV_SAFETY_STOCK_HIST', 'ADMIN_CHANGE_REASON_CD', 'CS_RESERVE_ADJUSTMENT'), ('INV_SAFETY_STOCK_HIST', 'ADMIN_CHANGE_REASON_CD', 'STAGED_RELEASE'),
                    ('INV_SAFETY_STOCK_HIST', 'ADMIN_CHANGE_REASON_CD', 'REPLENISHMENT_DISRUPTION'), ('INV_SAFETY_STOCK_HIST', 'ADMIN_CHANGE_REASON_CD', 'STOCK_DISCREPANCY_BUFFER'),
                    # IC-373 A·IC-377 B·IC-379 A (2026-12-02): 세트 풀기·되묶기 사유, 재고 구성 유형 값 3개
                    ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'SET_BREAKDOWN_OUT'), ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'SET_BREAKDOWN_IN'),
                    ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'SET_ASSEMBLY_OUT'), ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'SET_ASSEMBLY_IN'),
                    ('INV_STOCK', 'STYLE_COMPOSITION_TYPE_CD', 'SINGLE'), ('INV_STOCK', 'STYLE_COMPOSITION_TYPE_CD', 'MULTI_PACK'), ('INV_STOCK', 'STYLE_COMPOSITION_TYPE_CD', 'SET'),
                    # IC-358 C·IC-359 A·IC-362 B (2026-12-02): 창고 이동을 열면서 더하거나 뜻이 바뀐 값
                    ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'TRANSFER_OUT'), ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'TRANSFER_IN'),
                    ('INV_STOCK_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD', 'TRANSFER_LOSS'),
                    ('INV_STOCK_COMMITMENT', 'RELEASE_REASON_CD', 'WAREHOUSE_TRANSFER'), ('INV_STOCK_COMMITMENT_EVENT', 'RELEASE_REASON_CD', 'WAREHOUSE_TRANSFER'),
                    ('INV_STOCK_COMMITMENT', 'STOCK_COMMITMENT_STATUS_CD', 'RESERVED_INBOUND'), ('INV_STOCK_COMMITMENT', 'STOCK_COMMITMENT_STATUS_CD', 'WAITING_INBOUND'),
                    ('INV_STOCK_COMMITMENT_EVENT', 'BEFORE_STATUS_CD', 'RESERVED_INBOUND'), ('INV_STOCK_COMMITMENT_EVENT', 'BEFORE_STATUS_CD', 'WAITING_INBOUND'),
                    ('INV_STOCK_COMMITMENT_EVENT', 'AFTER_STATUS_CD', 'RESERVED_INBOUND'), ('INV_STOCK_COMMITMENT_EVENT', 'AFTER_STATUS_CD', 'WAITING_INBOUND'),
                    ('INV_STOCK_COMMITMENT_EVENT', 'STOCK_COMMITMENT_EVENT_TYPE_CD', 'STOCK_REASSIGN')}  # IC-316 A: 일 배치도 적용하게 뜻이 넓어짐(IC-315 A). IC-241 A로 비웠던 공급 곤란·관리자 정정은 IC-248 A로 확정
# 차수 (2026-11-28 1차 범위, 진행메모 "1차 범위"). 테이블 차수는 사용자 결정(1차-1~4 A)에서 나온 것이고,
# 1차 테이블 안의 컬럼 차수는 1차-4 A 기준을 적용한 제안이다(컬럼 검토에서 확정). 확정 칸과 따로 표시한다.
PHASE = {'INV_STOCK': '1차', 'INV_STOCK_LEDGER': '1차', 'INV_STOCK_COMMITMENT': '1차', 'INV_STOCK_COMMITMENT_EVENT': '1차', 'INV_STOCK_GRADE_STANDARD': '1차',  # IC-317 A: 1차 새 행 기본값(등급 없음 행)
         'INV_INBOUND_PLAN': '1차', 'INV_STOCK_EXCEPTION': '1차', 'INV_RECONCILIATION_RUN': '1차'}  # IC-363 재확인 A: 창고 2곳으로 1차 시작 (창고·로케이션 2개는 IC-381 A로 창고 도메인 1차) (입고 예정은 창고 이동 유형만)
# 나머지는 2차. 안전 재고 변경 이력·월 마감은 1차-5 A로 1차에 더했다가 2026-11-30 1차-9 B로 2차로 옮김 (확정 표시는 그대로)
# 1차 테이블에서 부모가 2차 테이블인 FK 컬럼: 컬럼은 1차에 만들고 FK 제약은 부모를 만드는 차수에 ALTER로 건다 (1차-6 A)
PHASE_COL = {('INV_STOCK_LEDGER', 'INBOUND_PLAN_ID'): '1차', ('INV_STOCK_LEDGER', 'TRANSFER_INBOUND_PLAN_ID'): '1차', ('INV_STOCK_COMMITMENT', 'LAST_WAITING_INBOUND_PLAN_AT'): '1차 생성 (2차 사용)',
             ('INV_STOCK_COMMITMENT', 'INBOUND_PLAN_WAIT_DUE_DT'): '1차 생성 (2차 사용)', ('INV_STOCK_COMMITMENT', 'INITIAL_INBOUND_PLAN_ID'): '1차',
             ('INV_STOCK_COMMITMENT', 'LAST_WAITING_INBOUND_AT'): '1차', ('INV_STOCK_LEDGER', 'STOCK_HOLD_ID'): '1차 생성 (2차 사용, FK 2차)',
             ('INV_STOCK_LEDGER', 'STOCK_EXCEPTION_ID'): '1차',
             # IC-121 A: 2차 사유만 채우는 컬럼은 1차 DDL에 컬럼·CHECK를 만들고 값은 2차부터 채운다
             ('INV_STOCK_LEDGER', 'WAYBILL_ID'): '1차 생성 (2차 사용)', ('INV_STOCK_LEDGER', 'CLAIM_ITEM_ID'): '1차 생성 (2차 사용)',
             ('INV_STOCK_LEDGER', 'RECEIPT_ID'): '1차 생성 (2차 사용)', ('INV_STOCK_LEDGER', 'RECEIPT_INSPECTION_ID'): '1차 생성 (2차 사용)',
             ('INV_STOCK_LEDGER', 'DISPOSAL_WORK_ID'): '1차 생성 (2차 사용)', ('INV_STOCK_LEDGER', 'STOCKTAKE_ID'): '1차 생성 (2차 사용)',
             ('INV_STOCK_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD'): '1차', ('INV_STOCK_LEDGER', 'REQUESTED_BY_ADMIN_USER_ID'): '1차',
             ('INV_STOCK_LEDGER', 'APPROVED_BY_ADMIN_USER_ID'): '1차', ('INV_STOCK_LEDGER', 'APPROVAL_THRESHOLD_QTY'): '1차', ('INV_STOCK_COMMITMENT', 'INBOUND_PLAN_ID'): '1차',
             ('INV_STOCK_COMMITMENT_EVENT', 'FROM_INBOUND_PLAN_ID'): '1차', ('INV_STOCK_COMMITMENT_EVENT', 'TO_INBOUND_PLAN_ID'): '1차'}  # IC-284 A (1차에는 입고 예정이 없어 늘 NULL)
# IC-363 재확인 A: 입고 예정·재고 예외가 1차가 되어 위 1차 표시 컬럼은 창고 이동(이동 입고, 이동 중 분실 정리, 대체 확보)에서 1차부터 쓴다.
# 새 1차 테이블에서 2차 테이블을 가리키는 FK 컬럼 (1차-6 A)
PHASE_COL.update({('INV_STOCK_EXCEPTION', c): '1차 생성 (2차 사용, FK 2차)' for c in ('STOCK_HOLD_ID', 'FREEBIE_STOCK_ID', 'SUPPLY_STOCK_ID')})
PHASE_COL.update({('INV_INBOUND_PLAN', c): '1차 생성 (2차 사용, FK 2차)' for c in ('FREEBIE_STOCK_ID', 'SUPPLY_STOCK_ID')})
PHASE_COL.update({('INV_INBOUND_PLAN', 'PURCHASE_ORDER_LINE_ID'): '1차 생성 (2차 사용, FK 2차)', ('INV_STOCK_EXCEPTION', 'FIRST_WMS_LOCATION_QTY_JSON'): '1차 생성 (2차 사용)'})  # 1차에는 SCM·WMS가 없음
PHASE_COL.update({('INV_STOCK_COMMITMENT_EVENT', c): '1차' for c in ('BUCKET_QTY_REDUCED_YN', 'EVENT_NOTE_CN', 'CHECKED_BUCKET_QTY', 'OTHER_ACTIVE_COMMITTED_QTY', 'APPROVED_BY_ADMIN_USER_ID')})  # IC-202·203·214·215 A, 2026-12-13 IC-541 A로 1차부터 씀 (전에는 1차 생성 (2차 사용))
PHASE_COL.update({('INV_INBOUND_PLAN', c): '1차 생성 (2차 사용)' for c in ('ROLLED_TO_INBOUND_PLAN_ID', 'PREORDER_OPEN_QTY', 'PREORDER_SUSPENDED_AT', 'PREORDER_SUSPENSION_REASON_CD', 'PLANNED_RECEIPT_ID')})  # IC-437 B, IC-442 A, IC-443 A, IC-447 A (생산 입고·WMS는 2차)
PHASE_COL.update({('INV_STOCK_GRADE_STANDARD', c): '1차 생성 (2차 사용)' for c in ('GRADE_BAND_BASIS_CD', 'CUMULATIVE_BOUNDARY_RULE_CD', 'SALES_LOOKBACK_MONTH_CNT', 'SALES_MEASURE_CD', 'GRADE_COHORT_SCOPE_CD', 'SALES_TIE_RULE_CD', 'MIN_COHORT_SKU_CNT', 'NEW_SKU_GRACE_DAY_CNT', 'GRADE_UP_CONFIRM_MONTH_CNT', 'GRADE_DOWN_CONFIRM_MONTH_CNT', 'SAFETY_STOCK_METHOD_CD', 'SAFETY_STOCK_COVER_DAY_VAL', 'SAFETY_STOCK_MIN_QTY', 'SAFETY_STOCK_MAX_QTY', 'REORDER_POINT_METHOD_CD', 'REORDER_CALCULATION_LEAD_DAY_CNT', 'NO_OUTBOUND_REVIEW_DAY_CNT')})  # IC-464 A: A·B·C 월 배치·자동 계산·장기 재고 추출은 2차
PHASE_COL.update({('INV_STOCK', c): '1차 생성 (2차 사용)' for c in ('STOCK_GRADE_CANDIDATE_CD', 'STOCK_GRADE_CANDIDATE_MONTH_CNT')})  # IC-464 A
PHASE_COL.update({('INV_STOCK_COMMITMENT_EVENT', c): '1차 생성 (2차 사용)' for c in ('INBOUND_PLAN_MOVE_REASON_CD', 'BLOCKING_STOCK_COMMITMENT_ID', 'BEFORE_EARLY_ALLOCATION_GENERAL_ORDERABLE_QTY')})  # IC-426 A~IC-429 A
PHASE_COL[('INV_STOCK_COMMITMENT_EVENT', 'BEFORE_REMAINING_INSPECTED_NORMAL_QTY')] = '1차'  # IC-472 A: 1차 창고 이동 실물 전환이 필수로 씀
# 1차 컬럼 검토 순서 (현재고는 확정)
PHASE_ORDER = ['INV_STOCK_LEDGER', 'INV_STOCK_COMMITMENT', 'INV_STOCK_COMMITMENT_EVENT', 'INV_INBOUND_PLAN', 'INV_STOCK_EXCEPTION', 'INV_RECONCILIATION_RUN']  # 1차-9 B로 월 마감·안전 재고 변경 이력 뺌, IC-363 재확인 A로 5개 더함
# 다시 물을 것(CONFIRM)의 차수. 제목으로 찾는다. 없는 제목은 2차.
# 수불 사유 값별 차수 (IC-96 A): 원천이 1차에 없는 사유(WMS, 클레임, 입고 예정, 보류 건, 재고 예외)는 2차
CODE_PHASE = {('STOCK_LEDGER_REASON_CD', v): '2차' for v in ('PRODUCTION_INBOUND', 'INBOUND_INSPECTION', 'RETURN_INBOUND', 'RETURN_INSPECTION',
              'COURIER_RETURN_INBOUND', 'COURIER_RETURN_INSPECTION', 'DIRECT_RETURN_INBOUND', 'HOLD_SET', 'HOLD_RELEASE', 'REPAIR_RETURN', 'DISPOSAL', 'VENDOR_RETURN',
              'BULK_SALE', 'STOCKTAKE_ADJUSTMENT')}
CODE_PHASE.update({('STOCK_LEDGER_REASON_CD', 'DEFECT_TRANSFER'): '1차 (보류에서는 2차)', ('STOCK_LEDGER_REASON_CD', 'TRANSFER_OUT'): '자리만',
                   ('STOCK_LEDGER_REASON_CD', 'TRANSFER_IN'): '자리만',
                   ('STOCK_COMMITMENT_STATUS_CD', 'RESERVED_INBOUND'): '2차', ('STOCK_COMMITMENT_STATUS_CD', 'WAITING_INBOUND_PLAN'): '2차',
                   ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'TO_WAITING_INBOUND_PLAN'): '2차', ('RELEASE_REASON_CD', 'INBOUND_PLAN_WAIT_EXPIRED'): '2차',
                   ('RELEASE_REASON_CD', 'ADMIN_CORRECTION'): '2차'})
# IC-210 A: 1차에 원천이 없는 값 (입고 예정 1차-2 A, 취소 1차-1 A, 주문 변경 이력 1차-6 A, 환불 근거 결제 1-3 A). 선물 3개는 주문 도메인에서 선물 주문을 1차에 열면 다시 본다
CODE_PHASE.update({('STOCK_COMMITMENT_STATUS_CD', 'WAITING_INBOUND'): '2차', ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'TO_WAITING_INBOUND'): '2차',
                   ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'INBOUND_PLAN_MOVE'): '2차', ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'TO_ON_HAND'): '2차',
                   ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'WAIT_EXTEND'): '2차', ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'EARLY_ON_HAND'): '2차', ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'STOCK_REASSIGN'): '자리만'})
CODE_PHASE.update({('RELEASE_REASON_CD', v): '2차' for v in ('SUPPLY_UNAVAILABLE', 'ORDER_CANCELED', 'OPTION_CHANGED', 'GIFT_OPTION_CHANGED', 'GIFT_REJECTED', 'GIFT_TIMEOUT')})
CODE_PHASE[('RELEASE_REASON_CD', 'SUPPLY_UNAVAILABLE')] = '1차 (창고 이동 양품 부족만)'  # IC-471 A
# 2026-12-13 IC-540 A~IC-542 A: 구현이 1차로 쓰는 것을 설계 차수에 맞춤 (handoff/orig_2026-12-13-drift.md)
CODE_PHASE[('RELEASE_REASON_CD', 'ADMIN_CORRECTION')] = '1차 (대사 ②③ 예외 정정만)'  # IC-541 A
CODE_PHASE[('STOCK_EXCEPTION_TYPE_CD', 'OVERDUE_INBOUND_PLAN')] = '1차 (창고 이동 도착 기한만)'  # IC-540 A
CODE_PHASE.update({('STOCK_EXCEPTION_TYPE_CD', v): '2차' for v in ('EXPIRED_RESERVATION', 'RESTOCK_DEMAND', 'LOW_STOCK')})  # IC-540 A: 나머지 감시 신호는 2차 (정책명세 감시 신호 조와 맞춤)
CODE_PHASE[('STOCK_EXCEPTION_TYPE_CD', 'FIELD_DISCOVERY')] = '1차'  # IC-542 A (전에는 1차 (피킹 결품만))
CODE_PHASE[('STOCK_LEDGER_REASON_CD', 'STOCKTAKE_ADJUSTMENT')] = '1차 (판매 상품 현재고, WMS 실사 제외)'  # IC-542 A (전에는 1차 (이동 중 분실, 피킹 결품과 그 초과 발견만))
CODE_PHASE.update({('ADJUSTMENT_DETAIL_REASON_CD', v): '1차' for v in ('LOSS', 'DAMAGE', 'FOUND', 'INPUT_ERROR', 'UNKNOWN')})  # IC-542 A

CODE_PHASE.update({('STANDARD_GRADE_CD', v): '2차' for v in ('A', 'B', 'C')})
CODE_PHASE.update({('INBOUND_PLAN_CLOSE_REASON_CD', 'SUPPLY_SHORTAGE'): '2차'})
CODE_PHASE.update({(c, v): '2차' for c, vs in (('GRADE_BAND_BASIS_CD', ('SKU_COUNT_SHARE', 'SALES_QTY_SHARE')), ('CUMULATIVE_BOUNDARY_RULE_CD', ('BEFORE_ACCUMULATION', 'AFTER_ACCUMULATION')),
    ('SALES_MEASURE_CD', ('ORDER_QTY', 'NET_QTY')), ('GRADE_COHORT_SCOPE_CD', ('ALL_SKU', 'MID_CATEGORY')), ('SALES_TIE_RULE_CD', ('SAME_SCORE_GROUP', 'SKU_ID_ASC')),
    ('SAFETY_STOCK_METHOD_CD', ('SALES_COVER_DAYS',)), ('REORDER_POINT_METHOD_CD', ('LEAD_TIME_DEMAND',)), ('STOCK_GRADE_CANDIDATE_CD', ('A', 'B', 'C', 'NONE')),
    ('SAFETY_STOCK_CHANGE_REASON_CD', ('CALCULATED_SAFETY_STOCK',))) for v in vs})  # IC-464 A: 방식 기본값 FIXED_QTY와 개정 사유는 1차  # IC-435 A: 생산·구매 입고는 2차  # IC-317 A: 1차는 등급 없음 행만
PHASE_Q = {'다른 도메인 이름 [닫힘]': '1차', '보류 건·안전 재고 이력 컬럼': '1차'}  # 수량 타입은 IC-495 A로 닫음
# 다른 도메인 문서에서 오는 값. 재고는 외부 업체 값이 없다.
EXTERNAL_SOURCED = set()

CONFIRM = [
 ('다른 도메인 이름 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 창고 작업은 창고 본 설계 테이블 값 참조(창고 WC-139 A, IC-533 A), 클레임은 클레임 상품 ID(IC-507 A), 관리자는 `SYS_ADMIN_USER` FK(IC-513 A), 발주 라인은 FK(IC-530 A)로 모두 정했다. 테이블 이름 자체는 테이블 이름 확정 때.', '원천·참조 컬럼'),
 ('보류 건·안전 재고 이력 컬럼', '보류 건 컬럼은 2026-12-02 IC-294~IC-308로 보강했다(업무 13 → 27, 보류 수량은 정정 때만 고침, 발생 경로·보류 계기 문서, 담당·검토 일정, 행 버전). 이름은 후보이고 확정 검토 전이다. 안전 재고 변경 이력은 2026-11-29 확정했다.', '`INV_STOCK_HOLD`'),
 ('사은품·운영자재 테이블 컬럼', 'IC-42 B~IC-49 C로 더한 6개 테이블의 컬럼은 모두 제안이다 (판매 상품 테이블과 같은 방식으로 적음). 이름 6개도 후보.', '`INV_FREEBIE_*`, `INV_SUPPLY_*`'),
]

# IC-363 재확인 A (2026-12-02): 창고 이동을 1차에 연다. 1차에 원천이 없는 값(WMS, SCM, 보류 건, 월 마감, 사은품·운영자재)은 2차, 일부 용도만 1차인 값은 "1차 (…만)" (IC-372 A)
CODE_PHASE.update({('STOCK_LEDGER_REASON_CD', 'TRANSFER_OUT'): '1차', ('STOCK_LEDGER_REASON_CD', 'TRANSFER_IN'): '1차',
                   ('STOCK_LEDGER_REASON_CD', 'STOCKTAKE_ADJUSTMENT'): '1차 (이동 중 분실, 피킹 결품과 그 초과 발견만)',  # IC-518 B, IC-522 A (2026-12-07)
                   ('STOCK_COMMITMENT_STATUS_CD', 'RESERVED_INBOUND'): '1차 (창고 이동 전환만)', ('STOCK_COMMITMENT_STATUS_CD', 'WAITING_INBOUND'): '1차 (창고 이동 전환만)',
                   ('STOCK_COMMITMENT_EVENT_TYPE_CD', 'TO_ON_HAND'): '1차 (창고 이동만)', ('INBOUND_PLAN_TYPE_CD', 'PRODUCTION'): '2차'})
CODE_PHASE.update({('ADJUSTMENT_DETAIL_REASON_CD', v): '2차' for v in ('LOSS', 'DAMAGE', 'FOUND', 'INPUT_ERROR', 'UNKNOWN')})
CODE_PHASE.update({('ADJUSTMENT_DETAIL_REASON_CD', 'PICK_SHORTAGE'): '1차', ('ADJUSTMENT_DETAIL_REASON_CD', 'FOUND'): '1차 (피킹 결품 예외의 초과 발견만)'})  # IC-520 A, IC-522 A (2026-12-07)
for _c in ('STOCK_EXCEPTION_TYPE_CD', 'RECONCILIATION_TYPE_CD'):
    CODE_PHASE.update({(_c, v): '2차' for v in ('INV_WMS_RECONCILIATION', 'INTERNAL_RECONCILIATION_MONTHLY', 'INTERNAL_RECONCILIATION_HOLD', 'INTERNAL_RECONCILIATION_FREEBIE', 'FIELD_DISCOVERY', 'INSPECTION_BACKLOG', 'LONG_HOLD')})
CODE_PHASE[('STOCK_EXCEPTION_TYPE_CD', 'FIELD_DISCOVERY')] = '1차 (피킹 결품만)'  # IC-518 B (2026-12-07): 피킹 결품 확인 업무
CODE_PHASE.update({('RECONCILIATION_TARGET_CD', v): '2차' for v in ('FREEBIE_STOCK', 'SUPPLY_STOCK')})
CODE_PHASE.update({('RECONCILIATION_BUCKET_CD', v): '2차' for v in ('PHYSICAL_TOTAL', 'HOLD_SET', 'HOLD_RELEASE', 'HOLD_TO_DEFECT')})
# IC-540 A~IC-542 A: 1차로 열거나 뜻이 바뀐 값·컬럼은 확정 칸을 비움 (사용자가 확정할 때까지)
UNCONFIRMED_VALS |= {('INV_STOCK_COMMITMENT', 'RELEASE_REASON_CD', 'ADMIN_CORRECTION'), ('INV_STOCK_COMMITMENT_EVENT', 'RELEASE_REASON_CD', 'ADMIN_CORRECTION'),
                     ('INV_STOCK_EXCEPTION', 'STOCK_EXCEPTION_TYPE_CD', 'OVERDUE_INBOUND_PLAN'), ('INV_STOCK_EXCEPTION', 'STOCK_EXCEPTION_TYPE_CD', 'FIELD_DISCOVERY'),
                     ('INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'STOCKTAKE_ADJUSTMENT')} | {('INV_STOCK_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD', v) for v in ('LOSS', 'DAMAGE', 'FOUND', 'INPUT_ERROR', 'UNKNOWN')}
P1_UNCONFIRMED_COLS |= {('INV_STOCK_COMMITMENT_EVENT', c) for c in ('BUCKET_QTY_REDUCED_YN', 'EVENT_NOTE_CN', 'CHECKED_BUCKET_QTY', 'OTHER_ACTIVE_COMMITTED_QTY', 'APPROVED_BY_ADMIN_USER_ID')}  # IC-541 A

# 2026-12-13 차수-1 B~차수-10 A: 1차가 아닌 값과 "1차 생성 (n차 사용)" 컬럼을 기능의 차수로 다시 매긴다 (차수-8 A).
# 생산 입고·입고 예정 예약·WMS 작업(입고·검수·처분·실사·선반)·리오더·운영자재는 4차(차수-2 A, 차수-6 A, 차수-7 A), 재입고 수요는 3차(차수-10 A), 나머지는 2차
_LATER4 = {('STOCK_LEDGER_REASON_CD', v) for v in ('PRODUCTION_INBOUND', 'INBOUND_INSPECTION', 'DIRECT_RETURN_INBOUND', 'REPAIR_RETURN', 'DISPOSAL', 'VENDOR_RETURN', 'BULK_SALE')}
_LATER4 |= {('STOCK_COMMITMENT_STATUS_CD', 'WAITING_INBOUND_PLAN')} | {('STOCK_COMMITMENT_EVENT_TYPE_CD', v) for v in ('TO_WAITING_INBOUND_PLAN', 'TO_WAITING_INBOUND', 'INBOUND_PLAN_MOVE', 'WAIT_EXTEND', 'EARLY_ON_HAND')}
_LATER4 |= {('RELEASE_REASON_CD', 'INBOUND_PLAN_WAIT_EXPIRED'), ('INBOUND_PLAN_CLOSE_REASON_CD', 'SUPPLY_SHORTAGE'), ('INBOUND_PLAN_TYPE_CD', 'PRODUCTION'), ('REORDER_POINT_METHOD_CD', 'LEAD_TIME_DEMAND'), ('RECONCILIATION_TARGET_CD', 'SUPPLY_STOCK')}
_LATER4 |= {(c, v) for c in ('STOCK_EXCEPTION_TYPE_CD', 'RECONCILIATION_TYPE_CD') for v in ('EXPIRED_RESERVATION', 'LOW_STOCK', 'INV_WMS_RECONCILIATION')}
_LATER3 = {(c, 'RESTOCK_DEMAND') for c in ('STOCK_EXCEPTION_TYPE_CD', 'RECONCILIATION_TYPE_CD')}
for _k in list(CODE_PHASE):
    if CODE_PHASE[_k] == '2차' and _k in _LATER4: CODE_PHASE[_k] = '4차'
    elif CODE_PHASE[_k] == '2차' and _k in _LATER3: CODE_PHASE[_k] = '3차'
# 2026-12-20: 같은 값 목록을 쓰는 다른 컬럼에도 값 차수를 맞춘다(확보 이력의 이전·이후 상태, 대사 유형). 전에는 1차로 나오고 확정 칸도 체크됐다 (사용자 지시로 고침)
for _c in ('BEFORE_STATUS_CD', 'AFTER_STATUS_CD'): CODE_PHASE[(_c, 'WAITING_INBOUND_PLAN')] = '4차'
for _v in ('EXPIRED_RESERVATION', 'LOW_STOCK', 'RESTOCK_DEMAND'): CODE_PHASE[('RECONCILIATION_TYPE_CD', _v)] = CODE_PHASE[('STOCK_EXCEPTION_TYPE_CD', _v)]
_COL4 = {('INV_STOCK_LEDGER', c) for c in ('RECEIPT_ID', 'RECEIPT_INSPECTION_ID', 'DISPOSAL_WORK_ID', 'STOCKTAKE_ID')}
_COL4 |= {('INV_STOCK_EXCEPTION', c) for c in ('SUPPLY_STOCK_ID', 'FIRST_WMS_LOCATION_QTY_JSON')} | {('INV_INBOUND_PLAN', c) for c in ('SUPPLY_STOCK_ID', 'PURCHASE_ORDER_LINE_ID', 'ROLLED_TO_INBOUND_PLAN_ID', 'PREORDER_OPEN_QTY', 'PREORDER_SUSPENDED_AT', 'PREORDER_SUSPENSION_REASON_CD', 'PLANNED_RECEIPT_ID')}
_COL4 |= {('INV_STOCK_COMMITMENT', c) for c in ('LAST_WAITING_INBOUND_PLAN_AT', 'INBOUND_PLAN_WAIT_DUE_DT')} | {('INV_STOCK_COMMITMENT_EVENT', c) for c in ('INBOUND_PLAN_MOVE_REASON_CD', 'BLOCKING_STOCK_COMMITMENT_ID', 'BEFORE_EARLY_ALLOCATION_GENERAL_ORDERABLE_QTY')}
_COL4 |= {('INV_STOCK_GRADE_STANDARD', c) for c in ('REORDER_POINT_METHOD_CD', 'REORDER_CALCULATION_LEAD_DAY_CNT')}
for _k in _COL4:
    assert '2차' in PHASE_COL[_k], _k
    PHASE_COL[_k] = PHASE_COL[_k].replace('2차 사용', '4차 사용').replace('FK 2차', 'FK 4차')
# 2차 7개 (IC-550~IC-555)는 phase2.py가 위 정의를 고쳐 만든다 (2026-12-25)
import os
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'phase2.py', 'exec'))

# 4차 운영자재 3개 표 (2026-12-25, IC-601 A, IC-602 A)
import os as _os4, sys as _sys4
_sys4.path.insert(0, _os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), '..', 'util'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4.py'), encoding='utf-8').read(), 'inv/phase4.py', 'exec'))
