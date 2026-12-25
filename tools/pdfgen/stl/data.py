# 정산(옛 STL, 공급·정산 묶음 접두어 SCM_SETTLEMENT_) 테이블·컬럼 정의 (제안, 확정 전). 매출 인식, 대사, 비용, 지급, 세무 집계, 원가, 월 마감 (모두 4차, 차수-2 A).
# 근거: 정산 컬럼 검토 WC-14~WC-58 (2026-12-11~12, WC-53~WC-58은 법률 검토). 질문 원문은 stl/orig/*.md. 테이블 이름은 모두 후보다.
# WC-59~WC-63(2026-12-12 정산 넘김 받기)의 원문은 handoff/orig_2026-12-12b.md, WC-64~WC-66(배송 사고 넘김 받기)은 handoff/orig_2026-12-12c.md. 그때 더한 공통코드 값은 기존 번호를 지키려고 LATE_VALS에 적는다.
# 다른 도메인 테이블은 읽기만 한다(WC-17 A). 예외는 배송 사고 2개의 받은 금액·갱신 일시 두 칸뿐이다(WC-64 A). 거래 행(주문 상품, 결제, 취소, 운송장, 클레임 상품)은 값 참조 + 매일 검증, 마스터(외부 업체, 관리자, 브랜드)와 정산끼리는 FK (WC-50 A).
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
import os, importlib.util
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
WON = 'DECIMAL(15,0)'
UNIT = 'DECIMAL(18,4)'
P = 'SCM_SETTLEMENT_'

def yn(p, ko, en, d, desc, ck='CK (Y/N)'):
    return (p, ko, en, YN, 'N', f"'{d}'", ck, desc)
def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)
def ref(p, ko, en, null='Y', desc='', extra=''):
    return (p, ko, en, ID, null, '', '값 참조 (FK 없음)' + (', ' + extra if extra else ''), desc)
def cd(p, ko, en, null='N', desc='', n=30, ck='CK (값 목록)', d=''):
    return (p, ko, en, f'VARCHAR({n})', null, d, ck, desc)
def ts(p, ko, en, desc, null='Y', ck=''):
    return (p, ko, en, TS, null, '', ck, desc)
def dt(p, ko, en, desc, null='Y', ck=''):
    return (p, ko, en, 'DATE', null, '', ck, desc)
def ym(p, ko, en, desc, null='N', ck='CK (YYYYMM 형식)'):
    return (p, ko, en, 'VARCHAR(6)', null, '', ck, desc)
def won(p, ko, en, desc, null='N', ck='', d='0'):
    return (p, ko, en, WON, null, d if null == 'N' else '', ck, desc)
def won0(p, ko, en, desc, null='N'):
    return won(p, ko, en, desc, null, 'CK (0 이상)')
def cnt(p, ko, en, desc, null='N'):
    return (p, ko, en, 'INT', null, '0' if null == 'N' else '', 'CK (0 이상)', desc)
def rowver():
    return ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (0 이상)', '관리자 화면 저장 때 1 올리고 `WHERE ROW_VER = ?`로 동시 수정을 막는다. 배치 UPDATE는 올리지 않는다.')

_ADM = '관리자는 지우지 않으므로 FK (WC-50 A).'
_BOOK = '결산 확정 일시 + 10년 (장부, 상법 33조, WC-49 A)'
_RECON = '신고 기한 + 5년 (대사 자료, 국세기본법 85조의3 2항, WC-49 A)'
_CH = '주문 판매 채널 사본. 회원 `SALES_CHANNEL` 재사용, 값 목록 CK를 함께 고친다.'
_TX = '주문 상품 과세 구분 사본. 상품 `TAXATION_TYPE` 재사용, 값 목록 CK를 함께 고친다.'
T = []
def table(**kw):
    kw['t'] = P + kw['t']
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

# =========================================================== 1. 매출 인식 원장
table(t='REVENUE_LEDGER', ko='매출 인식 원장', en='Settlement Revenue Ledger',
 desc='주문 상품 × 매출 사건 1건 = 1행 (WC-19 C). 배송 완료되면 + 행, 반품·배송 완료 되돌림은 생긴 달에 − 행을 넣고, 이미 넣은 행의 매출 금액은 고치지 않는다(규칙 4). 월 매출, 원가, 마진, 제휴 수수료를 모두 이 행에서 더한다. '
      '예: 코트 110,000원을 1-02 배송 완료 → 1월 인식 행(할인 13,200원, 순매출 96,800원), 2-05 반품 → 2월 −96,800원 행.',
 basis='선행 4, WC-17 A~WC-21 A(WC-18 B, WC-19 C), WC-31 A, WC-32 A, WC-46 A, WC-48 A~WC-50 A, WC-62 A, WC-63 B',
 pk='대리 PK `REVENUE_LEDGER_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='지우지 않고 반대 금액 행으로 정정 (선행 4, WC-21 A)', part='없음 (정산 테이블이 FK로 가리키고 보관이 결산 확정 기준이라 행 단위, MY-7 A)', keep=_BOOK,
 cols=[
 ('식별', [
  ('REVENUE_LEDGER_ID', '매출 인식 원장 고유 식별 번호', 'Revenue Ledger Unique Identifier', ID, 'N', '', 'PK', '운임 배분이 FK로 가리킨다.'),
  ('LEDGER_KEY_VAL', '원장 중복 방지 키', 'Ledger Idempotency Key', 'VARCHAR(100)', 'N', '', 'UK',
   '같은 사건을 두 번 넣지 않게 한다(배치 재실행). 형식: `RECOGNIZE:{주문 상품 상태 이력 ID}`, `REVERSE:{이력 ID}`, `RETURN:{클레임 상품 ID}`, `DELIVERY_FEE:{주문 ID}`, `CLAIM_FEE:{클레임 ID}`, `RESHIP_COST:{운송장 ID}:{출고 요청 상품 ID}`, `PICKUP_COST:{회수 운송장 ID}:{회수 요청 상품 ID}`, `CORRECT:{원래 원장 ID}:{순번}`.'),
  cd('REVENUE_EVENT_CD', '매출 사건 코드', 'Revenue Event Code', ck='CK (값 목록), CK (테이블 수준)', desc='무슨 일로 생긴 행인지 (WC-19 C). 배송비는 그 주문의 첫 배송 완료 때, 클레임 비용은 클레임 완료 때 인식한다 (WC-62 A).'),
  ym('RECOGNITION_YM', '인식 연월', 'Recognition Year Month', '이 금액이 들어가는 정산 달. 보통 사건이 생긴 달이고, 그 달이 이미 마감됐으면 열린 달 (WC-21 A, WC-48 A).'),
  ts('OCCURRED_AT', '사건 발생 일시', 'Occurred At', '배송 완료 일시(WC-18 B), 반품 완료 일시 등 원천 시각.', null='N'),
  ym('ORIGINAL_RECOGNITION_YM', '원래 인식 연월', 'Original Recognition Year Month', '되돌림·정정이면 처음 인식한 달. 처음 인식 행은 배송 완료된 달이다. 보통 인식 연월과 같고, 가마감한 달의 일을 다음 열린 달에 넣으면 앞 달이다. 원래 달 기준 반품률과 수정 신고 대상을 찾는다 (WC-21 A, WC-48 A).'),
  fk('ORIGINAL_REVENUE_LEDGER_ID', '원래 원장 식별 번호', 'Original Revenue Ledger Identifier', P + 'REVENUE_LEDGER', 'Y', extra='CK (테이블 수준)', desc='되돌림·반품·정정·재발송 운임·회수 운임 행이면 처음 인식 행 (CHECK).'),
 ]),
 ('금액', [
  ('RECOGNIZED_QTY', '인식 수량', 'Recognized Quantity', 'INT', 'N', '0', '', '배송 완료 판정 필요 수량(주문 − 취소). 되돌림·반품은 음수. 배송비·클레임 비용·재발송 운임·회수 운임 행은 0. 결품으로 취소된 수량은 인식하지 않는다.'),
  won('GROSS_SALES_AMT', '상품 판매 금액', 'Gross Sales Amount', '주문 단가 × 인식 수량 (부가세 포함). 배송비 행은 고객이 낸 배송비.'),
  won('DISCOUNT_AMT', '할인 차감 금액', 'Discount Amount', '쿠폰·프로모션·결제 수단 행사·등급·임직원 할인 합계. 주문 상품 상세 금액을 인식 수량만큼 나눈다(버림, 마지막 수량에서 나머지 보정) (WC-20 A).'),
  won('POINT_USED_AMT', '적립금 사용 차감 금액', 'Point Used Amount', '구매 적립분 + 기타 적립분 사용액. 회계 매출에서는 둘 다 뺀다 (WC-20 A). 부가세 신고는 다르게 계산한다 (WC-42 A).'),
  won('NET_REVENUE_AMT', '순매출 (부가세 포함)', 'Net Revenue Amount including VAT', '판매 금액 − 할인 − 적립금 (CHECK, WC-20 A). 예치금 사용분은 결제 수단이라 빼지 않는다. 제휴 수수료 대상 금액이다.', ck='CK (테이블 수준)'),
  won('VAT_AMT', '순매출 안의 부가세', 'Value Added Tax within Net Revenue', '과세 상품이면 순매출 ÷ 11, 원 미만의 처리(버림, 반올림)는 정책값이고 회계 검토 뒤 확정 (미확정, WC-459 B), 면세면 0. 회계 매출용 분리이고 신고 금액은 부가세 신고 집계가 기준이다.', ck='CK (테이블 수준)'),
  won('SUPPLY_REVENUE_AMT', '순매출 (부가세 제외)', 'Net Revenue Amount excluding VAT', '순매출 − 부가세 (CHECK). 마진 계산과 회계 전기에 쓴다. 예: 88,000원이면 80,000원 (WC-46 A).', ck='CK (테이블 수준)'),
 ]),
 ('원가·운임', [
  ('UNIT_COST_AMT', '적용 단위 원가', 'Applied Unit Cost Amount', UNIT, 'Y', '', 'CK (0 이상)', 'SKU 월 총평균 단가 사본. 월 마감 준비가 채운다(입고 단가가 생기기 전에는 NULL). 반품·되돌림 행은 처음 인식 행의 단가를 쓴다 (WC-45 A, WC-46 A). 소수 4자리라 원화 `_AMT` 타입의 예외다.'),
  won('COST_AMT', '매출원가', 'Cost of Goods Sold Amount', '단위 원가 × 인식 수량, 원 단위 반올림. 반품 행은 음수 (WC-46 A).', null='Y'),
  won('FREIGHT_COST_AMT', '배분 운임', 'Allocated Freight Cost Amount', '운임 배분에서 이 행에 붙은 금액 합계 (WC-31 A, WC-46 A). 반품 차감 행에는 회수 운임이 들어간다 (WC-63 B). 월 마감 준비가 채운다.', null='Y', ck='CK (0 이상)'),
  ts('COST_FILLED_AT', '원가·운임 확정 일시', 'Cost Filled At', '월 마감 준비가 마지막으로 채운 시각. 마감한 달의 행은 더 고치지 않는다 (WC-48 A).'),
 ]),
 ('집계 차원', [
  cd('SALES_CHANNEL_CD', '판매 채널 코드', 'Sales Channel Code', n=20, desc=_CH),
  cd('TAXATION_TYPE_CD', '과세 구분 코드', 'Taxation Type Code', n=20, desc=_TX + ' 배송비·클레임 비용 행은 과세.'),
  fk('BRAND_ID', '브랜드 식별 번호', 'Brand Identifier', 'PRD_BRAND', 'Y', extra='CK (테이블 수준)', desc='상품 행이면 필수 (CHECK). 인식 때의 스타일 브랜드.'),
  ref('STYLE_ID', '스타일 식별 번호', 'Style Identifier', desc='상품별 마진 조회.'),
  ref('SKU_ID', 'SKU 식별 번호', 'Stock Keeping Unit Identifier', desc='SKU 월 원가와 맞춘다.'),
  fk('AFFILIATE_ID', '제휴처 식별 번호', 'Affiliate Identifier', P + 'AFFILIATE', 'Y', desc='담은 경로가 제휴이면 주문 상품 `AFFILIATE_ID` 사본. 주문이 먼저 지워져도 지급 근거가 남는다 (WC-38 A).'),
 ]),
 ('원천', [
  ref('ORDER_ID', '주문 식별 번호', 'Order Identifier', null='N', desc='주문은 주문 일시 + 10년에 먼저 지워질 수 있어 값 참조 (WC-49 A, WC-50 A).'),
  ('ORDER_NO', '주문번호 사본', 'Order Number Copy', 'VARCHAR(15)', 'N', '', '', '주문이 지워진 뒤에도 장부에서 거래를 찾는다 (WC-49 A).'),
  ref('ORDER_ITEM_ID', '주문 상품 식별 번호', 'Order Item Identifier', desc='배송비·클레임 비용 행이면 NULL (CHECK).', extra='CK (테이블 수준)'),
  ref('ORDER_ITEM_STATUS_HIST_ID', '근거 상태 이력 식별 번호', 'Basis Order Item Status History Identifier', desc='인식·되돌림의 근거인 배송 완료 판정 이력 (WC-18 B).'),
  ref('CLAIM_ITEM_ID', '근거 클레임 상품 식별 번호', 'Basis Claim Item Identifier', desc='반품 행의 근거. 차지백 인용 취소는 여기 넣지 않고 손실·조정 원장에 넣는다 (WC-28 A).', extra='CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_REVENUE_LEDGER_LEDGER_KEY_VAL` (`LEDGER_KEY_VAL`) (배치 재실행 중복 방지)',
      'IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_YM_BRAND` (`RECOGNITION_YM`, `BRAND_ID`) (월 집계)',
      'IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_YM_SKU` (`RECOGNITION_YM`, `SKU_ID`) (월 원가)',
      'IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_AFFILIATE_YM` (`AFFILIATE_ID`, `RECOGNITION_YM`) (제휴 수수료, FK)',
      'IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_ORDER_ITEM_ID` (`ORDER_ITEM_ID`)', 'IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_ORDER_NO` (`ORDER_NO`)',
      'IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_BRAND_ID` (`BRAND_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_ORIGINAL` (`ORIGINAL_REVENUE_LEDGER_ID`, FK)'],
 check=['`NET_REVENUE_AMT = GROSS_SALES_AMT - DISCOUNT_AMT - POINT_USED_AMT` (WC-20 A)',
        '`SUPPLY_REVENUE_AMT = NET_REVENUE_AMT - VAT_AMT AND (TAXATION_TYPE_CD <> \'TAX_EXEMPT\' OR VAT_AMT = 0)` (WC-46 A)',
        '`(REVENUE_EVENT_CD NOT IN (\'DELIVERY_FEE\', \'CLAIM_FEE\') OR ORDER_ITEM_ID IS NULL) AND (REVENUE_EVENT_CD IN (\'DELIVERY_FEE\', \'CLAIM_FEE\', \'CORRECTION\') OR ORDER_ITEM_ID IS NOT NULL) AND (ORDER_ITEM_ID IS NULL OR BRAND_ID IS NOT NULL)` (상품 행은 주문 상품·브랜드 필수)',
        '`REVENUE_EVENT_CD NOT IN (\'RECOGNITION_REVERSAL\', \'RETURN\', \'CORRECTION\', \'RESHIP_COST\', \'PICKUP_COST\') OR ORIGINAL_REVENUE_LEDGER_ID IS NOT NULL` (처음 인식 행 필수)',
        '`REVENUE_EVENT_CD <> \'RETURN\' OR CLAIM_ITEM_ID IS NOT NULL` (반품 근거 필수)',
        '`REVENUE_EVENT_CD NOT IN (\'RESHIP_COST\', \'PICKUP_COST\') OR (RECOGNIZED_QTY = 0 AND NET_REVENUE_AMT = 0)` (재발송·회수 운임 행은 매출 없음, 반영 해석 4, WC-63 B)',
        '`ORIGINAL_RECOGNITION_YM <= RECOGNITION_YM` (원래 달은 늦을 수 없음)'])

# =========================================================== 2. 월 매출 집계
table(t='MONTHLY_REVENUE', ko='월 매출 집계', en='Settlement Monthly Revenue',
 desc='인식 연월 × 판매 채널 × 브랜드 × 과세 구분 1행. 매출 인식 원장을 더해 만들고 마감하면 고치지 않는다 (WC-19 C). 예: 2027-01, 앱, 브랜드 A, 과세, 순매출(부가세 제외) 18억 원, 매출원가 6억 원, 배분 운임 0.6억 원.',
 basis='WC-19 C, WC-46 A, WC-48 A', pk='대리 PK `MONTHLY_REVENUE_ID` `AUTO_INCREMENT`. 업무 키는 함수 UK (배송비 행은 브랜드가 없음)',
 delete='마감 전에는 다시 집계할 때 그 달 행을 지우고 다시 넣는다. 마감 뒤에는 지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('MONTHLY_REVENUE_ID', '월 매출 집계 고유 식별 번호', 'Monthly Revenue Unique Identifier', ID, 'N', '', 'PK', ''),
  ym('RECOGNITION_YM', '인식 연월', 'Recognition Year Month', '원장 인식 연월.'),
  cd('SALES_CHANNEL_CD', '판매 채널 코드', 'Sales Channel Code', n=20, desc=_CH),
  fk('BRAND_ID', '브랜드 식별 번호', 'Brand Identifier', 'PRD_BRAND', 'Y', desc='배송비·클레임 비용 매출은 NULL.'),
  cd('TAXATION_TYPE_CD', '과세 구분 코드', 'Taxation Type Code', n=20, desc=_TX),
 ]),
 ('매출', [
  won('NET_REVENUE_AMT', '순매출 (부가세 포함)', 'Net Revenue Amount including VAT', '그 달 원장 합계.', ck='CK (테이블 수준)'),
  won('SUPPLY_REVENUE_AMT', '순매출 (부가세 제외)', 'Net Revenue Amount excluding VAT', '회계 매출. 전기 자료가 이 값을 쓴다 (WC-22 A).', ck='CK (테이블 수준)'),
  won('VAT_AMT', '순매출 안의 부가세', 'Value Added Tax within Net Revenue', ''),
  won('GROSS_SALES_AMT', '상품 판매 금액', 'Gross Sales Amount', ''),
  won('DISCOUNT_AMT', '할인 차감 금액', 'Discount Amount', ''),
  won('POINT_USED_AMT', '적립금 사용 차감 금액', 'Point Used Amount', ''),
  won('RETURN_REVENUE_AMT', '반품·되돌림 순매출', 'Returned Net Revenue Amount', '순매출 안에 든 반품·배송 완료 되돌림 합계(0 이하). 반품률을 본다 (WC-21 A).', ck='CK (0 이하)'),
 ]),
 ('비용·수량', [
  won('COST_AMT', '매출원가', 'Cost of Goods Sold Amount', '원가가 아직 없으면 NULL (WC-46 A).', null='Y'),
  won('FREIGHT_COST_AMT', '배분 운임', 'Allocated Freight Cost Amount', 'WC-46 A.', null='Y', ck='CK (0 이상)'),
  ('RECOGNIZED_QTY', '순 인식 수량', 'Net Recognized Quantity', 'INT', 'N', '0', '', '인식 − 되돌림·반품. 반품이 더 많은 달은 음수일 수 있다.'),
  cnt('LEDGER_ROW_CNT', '원장 행 수', 'Ledger Row Count', '마감한 뒤 원장과 맞는지 매일 검증이 대조한다.'),
  ts('AGGREGATED_AT', '집계 일시', 'Aggregated At', '마지막으로 다시 집계한 시각.', null='N'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_MONTHLY_REVENUE_DIMENSION` ((`RECOGNITION_YM`), (`SALES_CHANNEL_CD`), (COALESCE(`BRAND_ID`, 0)), (`TAXATION_TYPE_CD`)) (함수 UK, MY-8 A)',
      'IX `IX_SCM_SETTLEMENT_MONTHLY_REVENUE_BRAND_ID` (`BRAND_ID`, FK)'],
 check=['`NET_REVENUE_AMT = GROSS_SALES_AMT - DISCOUNT_AMT - POINT_USED_AMT AND SUPPLY_REVENUE_AMT = NET_REVENUE_AMT - VAT_AMT`'])

# =========================================================== 3. 운임 배분
table(t='SHIPPING_COST_ALLOCATION', ko='운임 배분 (출고·회수)', en='Settlement Shipping Cost Allocation',
 desc='출고 운송장 × 출고 요청 상품 또는 회수 운송장 × 회수 요청 상품 1행. 운송장 운임(기본 + 할증)을 담은 상품에 나눈 결과다 (WC-31 A, WC-63 B). 예: 운임 3,100원, 코트 239,000원과 니트 89,000원 → 코트 2,259원, 니트 841원(끝전은 금액이 큰 코트에). 니트 반품 회수 운임 3,000원은 니트 반품 차감 줄에.',
 basis='WC-31 A, WC-32 A, WC-46 A, WC-50 A, WC-63 B', pk='대리 PK `SHIPPING_COST_ALLOCATION_ID` `AUTO_INCREMENT`. 업무 키는 (출고 운송장, 출고 요청 상품) UK와 (회수 운송장, 회수 요청 상품) UK',
 delete='마감 전 달이면 다시 계산해 덮어쓴다. 마감 뒤에는 지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('SHIPPING_COST_ALLOCATION_ID', '운임 배분 고유 식별 번호', 'Shipping Cost Allocation Unique Identifier', ID, 'N', '', 'PK', ''),
  ref('WAYBILL_ID', '출고 운송장 식별 번호', 'Waybill Identifier', desc='배송 `DLV_SHIPMENT_WAYBILL`. 회수 운임 행이면 NULL (CHECK). 같은 운송장 행의 배분 운임 합계 = 운송장 운임 (매일 검증, 회수도 같음).', extra='UK, CK (테이블 수준)'),
  ref('SHIPMENT_REQUEST_ITEM_ID', '출고 요청 상품 식별 번호', 'Shipment Request Item Identifier', desc='배송 `DLV_SHIPMENT_REQUEST_ITEM`. 회수 운임 행이면 NULL (CHECK).', extra='UK, CK (테이블 수준)'),
  ref('PICKUP_WAYBILL_ID', '회수 운송장 식별 번호', 'Pickup Waybill Identifier', desc='배송 `DLV_PICKUP_WAYBILL`. 회수 운임 행이면 필수 (CHECK, WC-63 B).', extra='UK, CK (테이블 수준)'),
  ref('PICKUP_REQUEST_ITEM_ID', '회수 요청 상품 식별 번호', 'Pickup Request Item Identifier', desc='배송 `DLV_PICKUP_REQUEST_ITEM`. 회수 운임 행이면 필수 (CHECK, WC-63 B).', extra='UK, CK (테이블 수준)'),
  ('TRACKING_NO', '운송장 번호 사본', 'Tracking Number Copy', 'VARCHAR(30)', 'N', '', '', '택배 청구 줄과 맞춰 본다.'),
 ]),
 ('배분', [
  cd('FREIGHT_TARGET_CD', '운임 귀속 구분 코드', 'Freight Target Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='주문 출고, 재발송(원래 주문 상품 줄에 붙임), 비주문 출고(비용 계정) (WC-32 A), 회수(원래 주문 상품 줄에 붙임, WC-63 B).'),
  won0('ALLOCATED_FREIGHT_AMT', '배분 운임', 'Allocated Freight Amount', '원 단위 버림. 끝전은 배분 기준 금액이 가장 큰 줄(같으면 출고 요청 상품 ID가 작은 줄)에 더한다 (WC-31 A).'),
  won0('ALLOCATION_BASIS_AMT', '배분 기준 금액', 'Allocation Basis Amount', '담은 수량(회수는 접수 수량) × 주문 단가. 운송장의 모든 줄이 0원이면(비주문) 담은 수량 비율로 나눈다 (반영 해석).'),
  ('PACKED_QTY', '담은 수량', 'Packed Quantity', 'INT', 'N', '', 'CK (1 이상)', '운송장 상품 담은 수량 사본. 회수는 회수 접수 수량 사본.'),
  cd('RESHIP_CAUSE_CD', '재발송 원인 코드', 'Reshipment Cause Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='재발송이면 필수, 아니면 NULL (CHECK). 출고 요청 원인에서 옮긴다 (WC-32 A).'),
  cd('ACCOUNT_CD', '비용 계정 코드', 'Expense Account Code', 'Y', ck='CK (테이블 수준)', desc='비주문 출고면 필수 (CHECK). 배송 비주문 유형 공통코드 `ATTR1`의 계정을 복사한다(배송 DC-206 A). 공통코드 그룹 `SETTLEMENT_ACCOUNT`.'),
 ]),
 ('귀속', [
  ym('SHIPPED_YM', '출발 연월', 'Shipped Year Month', '출발 확정한 달. 회수는 기사가 수거한 달.'),
  ym('COST_YM', '비용 인식 연월', 'Cost Recognition Year Month', '주문 출고는 그 줄의 매출을 인식한 달, 비주문은 출발한 달 (WC-46 A), 회수는 반품 차감 행(교환·수선·반품 거절은 회수 운임 행)이 들어간 달 (WC-63 B). NULL이면 아직 배송 완료·클레임 완료가 아닌 미인식 운임이고 월 잔액에 따로 보인다.', null='Y'),
  ref('ORDER_ITEM_ID', '귀속 주문 상품 식별 번호', 'Attributed Order Item Identifier', desc='주문 출고·재발송·회수이면 필수 (CHECK). 재발송·회수는 원래 주문 상품.', extra='CK (테이블 수준)'),
  fk('REVENUE_LEDGER_ID', '귀속 매출 인식 원장 식별 번호', 'Attributed Revenue Ledger Identifier', P + 'REVENUE_LEDGER', 'Y', desc='운임을 붙인 원장 행. 원래 줄의 달이 이미 마감됐으면 재발송이 나간 달에 새로 넣은 재발송 운임 행 (반영 해석 4). 회수는 반품 차감 행, 반품이 아니면 새 회수 운임 행 (WC-63 B).'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_SHIPPING_COST_ALLOCATION_WAYBILL_ITEM` (`WAYBILL_ID`, `SHIPMENT_REQUEST_ITEM_ID`) (회수 행은 둘 다 NULL이라 걸리지 않음)',
      'UK `UK_SCM_SETTLEMENT_SHIPPING_COST_ALLOCATION_PICKUP_ITEM` (`PICKUP_WAYBILL_ID`, `PICKUP_REQUEST_ITEM_ID`) (WC-63 B)',
      'IX `IX_SCM_SETTLEMENT_SHIPPING_COST_ALLOCATION_ORDER_ITEM_ID` (`ORDER_ITEM_ID`)',
      'IX `IX_SCM_SETTLEMENT_SHIPPING_COST_ALLOCATION_COST_YM` (`COST_YM`, `SHIPPED_YM`) (미인식 운임 조회)',
      'IX `IX_SCM_SETTLEMENT_SHIPPING_COST_ALLOCATION_LEDGER_ID` (`REVENUE_LEDGER_ID`, FK)'],
 check=['`(FREIGHT_TARGET_CD = \'RESHIP\') = (RESHIP_CAUSE_CD IS NOT NULL)` (WC-32 A)',
        '`(FREIGHT_TARGET_CD = \'PICKUP\') = (PICKUP_WAYBILL_ID IS NOT NULL) AND (PICKUP_WAYBILL_ID IS NULL) = (PICKUP_REQUEST_ITEM_ID IS NULL) '
        'AND (WAYBILL_ID IS NULL) = (SHIPMENT_REQUEST_ITEM_ID IS NULL) AND (WAYBILL_ID IS NULL) = (PICKUP_WAYBILL_ID IS NOT NULL)` (출고와 회수 운송장 중 하나, WC-63 B)',
        '`(FREIGHT_TARGET_CD = \'NON_ORDER\') = (ACCOUNT_CD IS NOT NULL) AND (FREIGHT_TARGET_CD = \'NON_ORDER\') = (ORDER_ITEM_ID IS NULL)` (비주문은 계정, 나머지는 주문 상품)',
        '`COST_YM IS NULL OR COST_YM >= SHIPPED_YM` (비용 달은 출발한 달보다 빠르지 않음)'])

# =========================================================== 4. 품목 월 원가 (SKU·사은품·운영자재)
table(t='SKU_MONTHLY_COST', ko='품목 월 원가 (상품·사은품·운영자재)', en='Settlement Item Monthly Cost',
 desc='원가 연월 × 품목(SKU, 사은품, 운영자재 중 하나) 1행. 월 총평균 단가와 매출원가, 월말 재고 금액이다 (WC-45 A, WC-60 A). 수량은 재고 월 누계, 입고 금액은 생산·소싱의 확정 단가(관세·운임 포함)에서 온다. '
      '예: 니트 L 월초 10장 200,000원 + 입고 90장 2,025,000원 → 평균 22,250원, 60장 판매 → 매출원가 1,335,000원, 월말 40장 890,000원. 에코백을 11월에 1,000개(개당 4,000원) 사서 12월에 300개 쓰면 12월 비용 1,200,000원.',
 basis='재고 IC-7 A·IC-29 D·IC-47 B, WC-45 A~WC-47 A, WC-59 A, WC-60 A', pk='대리 PK `SKU_MONTHLY_COST_ID` `AUTO_INCREMENT`. 업무 키는 함수 UK (연월, 품목) (WC-60 A로 복합 PK에서 바꿈)',
 delete='마감 전에는 다시 계산해 덮어쓴다. 마감 뒤에는 지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('SKU_MONTHLY_COST_ID', '품목 월 원가 고유 식별 번호', 'Item Monthly Cost Unique Identifier', ID, 'N', '', 'PK', ''),
  ym('COST_YM', '원가 연월', 'Cost Year Month', '재고 월 마감과 같은 달.', ck='UK, CK (YYYYMM 형식)'),
  ref('SKU_ID', 'SKU 식별 번호', 'Stock Keeping Unit Identifier', desc='판매 상품이면. 창고 구분 없이 회사 전체 수량 (창고 이동은 원가를 바꾸지 않음). 세 품목 칸 중 정확히 하나 (CHECK, WC-60 A).', extra='UK, CK (테이블 수준)'),
  ref('FREEBIE_ITEM_ID', '사은품 품목 식별 번호', 'Free Gift Item Identifier', desc='사은품이면. 창고 `SCM_FREEBIE_ITEM` (WC-60 A).', extra='UK, CK (테이블 수준)'),
  ref('SUPPLY_ITEM_ID', '운영자재 품목 식별 번호', 'Operating Supply Item Identifier', desc='포장재·수선 부자재면. 창고 `SCM_SUPPLY_ITEM` (WC-60 A).', extra='UK, CK (테이블 수준)'),
 ]),
 ('평균 단가', [
  ('AVERAGE_UNIT_COST_AMT', '월 총평균 단가', 'Monthly Average Unit Cost Amount', UNIT, 'N', '0', 'CK (0 이상)', '(월초 금액 + 입고 금액) ÷ (월초 수량 + 입고 수량). 수량이 0이면 앞 달 단가 (WC-45 A).'),
 ]),
 ('수량·금액', [
  cnt('OPENING_QTY', '월초 수량', 'Opening Quantity', '앞 달 월말 수량.'),
  won0('OPENING_AMT', '월초 금액', 'Opening Amount', '앞 달 월말 금액.'),
  cnt('INBOUND_QTY', '입고 수량', 'Inbound Quantity', '생산·구매 입고 합계.'),
  won0('INBOUND_AMT', '입고 금액', 'Inbound Amount', '그 달 재고 생산·구매 입고 원장 행마다 (수량 × 그 입고 예정·자재 입고 행의 생산·소싱 입고 원가 `SCM_RECEIPT_COST.CONFIRMED_UNIT_COST_AMT`)의 합. 원 미만 반올림, 끝수는 금액이 가장 큰 행. '
   '상품·사은품·운영자재 모두 같은 경로 (WC-67 A, 생산·소싱 WC-236 A·WC-238 A·WC-239 A). 예: 200 × 98,400 + 100 × 99,000(임시 확정) = 29,580,000원.'),
  ('SOLD_QTY', '순 판매 수량', 'Net Sold Quantity', 'INT', 'N', '0', '', '그 달 매출 인식 원장의 인식 수량 합계. 반품이 더 많으면 음수. 사은품·운영자재는 0 (CHECK).'),
  won('COST_OF_GOODS_SOLD_AMT', '매출원가', 'Cost of Goods Sold Amount', '원장 원가 합계. 반품은 처음 인식 단가로 되돌린다 (WC-46 A).'),
  ('OTHER_OUT_QTY', '기타 순 출고 수량', 'Net Other Outbound Quantity', 'INT', 'N', '0', '', '폐기, 실사 조정, 비주문 출고, 재발송 등. 사은품 주문 출고와 운영자재 사용도 여기 든다. 실사 초과면 음수.'),
  won('OTHER_OUT_AMT', '기타 순 출고 금액', 'Net Other Outbound Amount', '기타 순 출고 수량 × 평균 단가와 원 단위 끝전, 반품 단가 차이. 쓴 달의 비용이다 (WC-60 A). 전기 자료에는 재고 원장 사유별 수량 × 단가를 사유 공통코드의 계정으로 나눠 넣는다: 사은품 주문 출고 판매촉진비, 포장재 운반비, 수선 부자재 수선비, 폐기·실사 부족 잡손실 (WC-59 A), 비주문 출고는 비주문 유형의 계정 (배송 DC-206 A).'),
  cnt('CLOSING_QTY', '월말 수량', 'Closing Quantity', '월초 + 입고 − 판매 − 기타 (CHECK). 출발했지만 배송 완료 전인 수량은 아직 우리 재고라 여기 든다.'),
  cnt('IN_TRANSIT_QTY', '월말 배송 중 수량', 'In Transit Quantity at Month End', '월말 수량 중 창고를 떠났지만 매출로 인식하지 않은 수량. 재고 월 마감 수량과의 차이를 설명한다 (WC-18 B). 사은품·운영자재는 나간 달에 비용이라 0 (CHECK).'),
  won0('CLOSING_AMT', '월말 재고 금액', 'Closing Inventory Amount', '월초 + 입고 − 매출원가 − 기타 (CHECK). 회계 재고자산 금액이다.'),
  ts('CALCULATED_AT', '계산 일시', 'Calculated At', '', null='N'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_SKU_MONTHLY_COST_ITEM` ((`COST_YM`), (COALESCE(`SKU_ID`, 0)), (COALESCE(`FREEBIE_ITEM_ID`, 0)), (COALESCE(`SUPPLY_ITEM_ID`, 0))) (함수 UK, WC-60 A)',
      'IX `IX_SCM_SETTLEMENT_SKU_MONTHLY_COST_SKU_ID` (`SKU_ID`, `COST_YM`)', 'IX `IX_SCM_SETTLEMENT_SKU_MONTHLY_COST_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`, `COST_YM`)',
      'IX `IX_SCM_SETTLEMENT_SKU_MONTHLY_COST_SUPPLY_ITEM_ID` (`SUPPLY_ITEM_ID`, `COST_YM`)'],
 check=['`(SKU_ID IS NOT NULL) + (FREEBIE_ITEM_ID IS NOT NULL) + (SUPPLY_ITEM_ID IS NOT NULL) = 1` (품목은 정확히 하나, WC-60 A)',
        '`SKU_ID IS NOT NULL OR (SOLD_QTY = 0 AND COST_OF_GOODS_SOLD_AMT = 0 AND IN_TRANSIT_QTY = 0)` (사은품·운영자재는 매출원가 없음, WC-60 A)',
        '`CLOSING_QTY = OPENING_QTY + INBOUND_QTY - SOLD_QTY - OTHER_OUT_QTY AND IN_TRANSIT_QTY <= CLOSING_QTY`',
        '`CLOSING_AMT = OPENING_AMT + INBOUND_AMT - COST_OF_GOODS_SOLD_AMT - OTHER_OUT_AMT`'])

# =========================================================== 5. 손실·조정 원장
table(t='ADJUSTMENT_LEDGER', ko='손실·조정 원장', en='Settlement Adjustment Ledger',
 desc='매출 원장에 넣지 않는 손실·보상·마감 뒤 조정 1건 = 1행 (WC-28 A, WC-48 A, 반영 해석 1). 비용·손실은 양수, 회수·수익은 음수. 예: 3월 차지백 인용 코트 239,000원 손실, 2월에 넣은 1월 택배비 누락 300,000원(원래 달 1월).',
 basis='결제 5-7 A·9-3 A, WC-28 A, WC-33 A, WC-45 A, WC-48 A, WC-51 A, WC-55 A, WC-270 A',
 pk='대리 PK `ADJUSTMENT_LEDGER_ID` `AUTO_INCREMENT`', delete='지우지 않고 반대 금액 행으로 정정 (선행 4)', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('ADJUSTMENT_LEDGER_ID', '손실·조정 원장 고유 식별 번호', 'Adjustment Ledger Unique Identifier', ID, 'N', '', 'PK', ''),
  ('LEDGER_KEY_VAL', '원장 중복 방지 키', 'Ledger Idempotency Key', 'VARCHAR(100)', 'N', '', 'UK', '예: `CHARGEBACK:{차지백 ID}`, `COMPENSATION:{WAYBILL 또는 PICKUP}:{사고 ID}:{순번}`(배상 수익, 나눠 받으면 순번마다 1행, WC-65 A), `LANDED_COST:{부대비 청구 ID}`(늦은 부대비, WC-68 A), `FX:{지급 건 ID}`(환차손익, WC-69 A), `BULK_SALE:{처분 작업 ID}`(창고 일괄 매각, WC-270 A), `MANUAL:{요청 화면 키}`.'),
  cd('ADJUSTMENT_TYPE_CD', '조정 유형 코드', 'Adjustment Type Code', ck='CK (값 목록), CK (테이블 수준)', desc='무슨 금액인지.'),
 ]),
 ('금액·달', [
  won('ADJUSTMENT_AMT', '조정 금액', 'Adjustment Amount', '비용·손실 +, 회수·수익 −. 0은 넣지 않는다.', ck='CK (0 아님)'),
  won('BOOK_VALUE_AMT', '장부가 금액', 'Book Value Amount', '창고 일괄 매각(`BULK_SALE`)에서 판 재고의 장부가(월 총평균 원가 × 수량, 매출원가로 뺌). 일괄 매각이면 필수, 아니면 NULL (CHECK, WC-269 A, WC-270 A). 예: 니트 200벌 × 12,000원 = 2,400,000.', null='Y', ck='CK (>= 0), CK (테이블 수준)'),
  ym('ADJUSTMENT_YM', '반영 연월', 'Adjustment Year Month', '넣을 때 열려 있는 정산 달 (WC-48 A). 일괄 매각은 인도일(반출 일자)의 달 (WC-270 A).'),
  ym('ORIGINAL_YM', '원래 연월', 'Original Year Month', '원래 들어갔어야 할 달. 수정 신고 금액을 이 달로 찾는다 (WC-47 A, WC-48 A).'),
  cd('ACCOUNT_CD', '전기 계정 코드', 'Posting Account Code', ck='', desc='공통코드 그룹 `SETTLEMENT_ACCOUNT` 값 (CHECK 없음, 관리자가 더하는 그룹). 계정 이름은 [확인 필요: 회계].'),
 ]),
 ('원인', [
  ('SOURCE_TABLE_NM', '원천 테이블 물리명', 'Source Table Physical Name', 'VARCHAR(64)', 'Y', '', 'CK (테이블 수준)', '예: `PAY_CHARGEBACK`, `PAY_PAYMENT_REFUND`, `DLV_WAYBILL_ACCIDENT`, `DLV_PICKUP_WAYBILL_ACCIDENT`, `SCM_SETTLEMENT_AFFILIATE_PAYOUT`, `SCM_DISPOSAL_WORK`(일괄 매각) (값 참조, WC-50 A, WC-65 A, WC-270 A).'),
  ref('SOURCE_ROW_ID', '원천 행 식별 번호', 'Source Row Identifier', desc='원천 테이블 ⇔ 원천 행 (CHECK).', extra='CK (테이블 수준)'),
  fk('RECONCILIATION_DIFFERENCE_ID', '근거 차이 건 식별 번호', 'Basis Reconciliation Difference Identifier', P + 'RECONCILIATION_DIFFERENCE', 'Y', desc='대사 차이를 처리하며 만든 조정이면 그 차이 건.'),
  fk('ORIGINAL_ADJUSTMENT_LEDGER_ID', '원래 조정 식별 번호', 'Original Adjustment Ledger Identifier', P + 'ADJUSTMENT_LEDGER', 'Y', extra='CK (테이블 수준)', desc='손실 회수이면 처음 손실 행 (CHECK).'),
  ('REASON_CN', '조정 사유', 'Adjustment Reason Content', 'VARCHAR(334)', 'N', '', '', '관리자 입력. 자동 생성이면 원천 설명.'),
  ts('OCCURRED_AT', '발생 일시', 'Occurred At', '차지백 결과 일시, 회수 포기 확정 일시, 배상 받은 일시 등.', null='N'),
 ]),
 ('승인', [
  fk('REQUEST_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requesting Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='배치가 만든 행이면 NULL. ' + _ADM),
  fk('APPROVER_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approving Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='재무 승인자. 요청자와 다른 사람 (CHECK, WC-51 A). 승인된 뒤에만 행을 넣는다 (반영 해석). 환차손익(`FOREIGN_EXCHANGE_DIFFERENCE`)은 계산 값이라 승인 없이 배치가 넣어 NULL이고, 창고 일괄 매각(`BULK_SALE`)도 창고 처분 승인이 근거라 NULL, 다른 유형은 NOT NULL (CHECK, WC-69 A, WC-270 A).'),
  ts('APPROVED_AT', '승인 일시', 'Approved At', '승인 관리자와 함께 NULL / NOT NULL (CHECK, WC-69 A).', null='Y', ck='CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_LEDGER_KEY_VAL` (`LEDGER_KEY_VAL`)', 'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_YM_TYPE` (`ADJUSTMENT_YM`, `ADJUSTMENT_TYPE_CD`)',
      'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_ORIGINAL_YM` (`ORIGINAL_YM`) (수정 신고 대상)', 'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_DIFFERENCE_ID` (`RECONCILIATION_DIFFERENCE_ID`, FK)',
      'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_ORIGINAL_ID` (`ORIGINAL_ADJUSTMENT_LEDGER_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_REQUEST_ADMIN` (`REQUEST_ADMIN_USER_ID`, FK)',
      'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_APPROVER_ADMIN` (`APPROVER_ADMIN_USER_ID`, FK)'],
 check=['`REQUEST_ADMIN_USER_ID IS NULL OR REQUEST_ADMIN_USER_ID <> APPROVER_ADMIN_USER_ID` (WC-51 A)',
        '`(SOURCE_TABLE_NM IS NULL) = (SOURCE_ROW_ID IS NULL)`',
        '`(ADJUSTMENT_TYPE_CD IN (\'FOREIGN_EXCHANGE_DIFFERENCE\', \'BULK_SALE\')) = (APPROVER_ADMIN_USER_ID IS NULL) AND (APPROVER_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL)` (환차손익·일괄 매각만 승인 없음, WC-69 A, WC-270 A)',
        '`(ADJUSTMENT_TYPE_CD = \'BULK_SALE\') = (BOOK_VALUE_AMT IS NOT NULL) AND (ADJUSTMENT_TYPE_CD <> \'BULK_SALE\' OR (ADJUSTMENT_AMT < 0 AND SOURCE_TABLE_NM = \'SCM_DISPOSAL_WORK\'))` (일괄 매각은 장부가 필수·수익 음수·원천 처분 작업, WC-270 A)',
        '`(ADJUSTMENT_TYPE_CD = \'LOSS_RECOVERY\') = (ORIGINAL_ADJUSTMENT_LEDGER_ID IS NOT NULL) AND (ADJUSTMENT_TYPE_CD <> \'LOSS_RECOVERY\' OR ADJUSTMENT_AMT < 0)` (회수는 처음 손실의 반대 금액)',
        '`ORIGINAL_YM <= ADJUSTMENT_YM AND (ADJUSTMENT_TYPE_CD <> \'CLOSED_MONTH_ADJUSTMENT\' OR ORIGINAL_YM < ADJUSTMENT_YM)` (마감 뒤 조정은 지난 달 것, WC-48 A)'])

# =========================================================== 6. 외부 자료 파일
table(t='EXTERNAL_FILE', ko='외부 정산 자료 파일', en='Settlement External File',
 desc='PG 정산 파일, 택배·알림·외부 적립 청구서, 은행 거래 내역 파일 1개 = 1행 (WC-24 A, 반영 해석 2). 고쳐서 다시 올리면 차수가 하나 오르고 앞 파일은 대체됨이 된다. 예: 택배 2027-01 청구서 1차 90,000줄 2억 8천만 원, 2차 89,990줄.',
 basis='WC-24 A, WC-25 C, WC-27 A, WC-36 A', pk='대리 PK `EXTERNAL_FILE_ID` `AUTO_INCREMENT`',
 delete='대사 자료 보관 기한이 지나면 행(줄·PG 건별 내역)부터 지우고 지운다 (WC-49 A)', part='없음', keep=_RECON,
 cols=[
 ('식별', [
  ('EXTERNAL_FILE_ID', '외부 자료 파일 고유 식별 번호', 'External File Unique Identifier', ID, 'N', '', 'PK', ''),
  cd('EXTERNAL_FILE_TYPE_CD', '외부 자료 종류 코드', 'External File Type Code', ck='CK (값 목록), CK (테이블 수준)', desc='PG 정산은 PG 정산 건별 내역에, 은행은 회사 계좌 거래 내역에, 나머지는 외부 자료 행에 푼다 (WC-24 A).'),
  fk('EXTERNAL_VENDOR_ID', '보낸 업체 식별 번호', 'Sending Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', extra='CK (테이블 수준)', desc='PG, 택배사, 알림 업체, 간편결제사. 은행 거래 내역만 NULL (CHECK).'),
  dt('PERIOD_START_DT', '자료 기간 시작 일자', 'Period Start Date', 'PG는 정산 대상일, 청구서는 그 달 1일.', null='N'),
  dt('PERIOD_END_DT', '자료 기간 종료 일자', 'Period End Date', '', null='N', ck='CK (테이블 수준)'),
  ('FILE_SN', '파일 차수', 'File Sequence', 'INT', 'N', '1', 'CK (1 이상)', '같은 종류·업체·기간을 다시 받으면 1씩 오른다 (WC-27 A).'),
  cd('EXTERNAL_FILE_STATUS_CD', '파일 처리 상태 코드', 'External File Status Code', n=20, desc='받음 → 적재 완료 / 적재 실패, 다음 차수가 적재되면 대체됨. 대체된 파일의 줄은 대사에서 뺀다.', d="'RECEIVED'"),
 ]),
 ('파일', [
  ('FILE_NM', '파일명', 'File Name', 'VARCHAR(255)', 'N', '', '', '받은 이름 그대로.'),
  ('FILE_HASH', '파일 해시', 'File Hash', 'BINARY(32)', 'N', '', '', 'SHA-256. 같은 파일을 두 번 올리면 UK가 막는다.'),
  ('FILE_URL', '파일 저장 경로', 'File Storage Path', 'VARCHAR(500)', 'N', '', '', '비공개 저장소. 내려받기는 재무 권한과 작업 로그 (WC-51 A).'),
  cnt('LINE_CNT', '자료 줄 수', 'Line Count', '적재한 줄 수.', null='Y'),
  won('TOTAL_AMT', '자료 합계 금액', 'Total Amount', '파일에 적힌 합계 또는 줄 합계.', null='Y'),
 ]),
 ('수집', [
  cd('COLLECTION_ROUTE_CD', '수집 경로 코드', 'Collection Route Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='관리자가 올렸는지, 배치가 받았는지.'),
  fk('UPLOAD_ADMIN_USER_ID', '올린 관리자 식별 번호', 'Uploading Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='관리자가 올린 파일이면 필수 (CHECK). ' + _ADM),
  ts('RECEIVED_AT', '받은 일시', 'Received At', '', null='N'),
  ts('LOADED_AT', '적재 완료 일시', 'Loaded At', ''),
  ('LOAD_ERROR_CN', '적재 실패 내용', 'Load Error Content', 'VARCHAR(334)', 'Y', '', '', '형식 오류가 난 줄 번호와 이유.'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_EXTERNAL_FILE_PERIOD_SN` ((`EXTERNAL_FILE_TYPE_CD`), (COALESCE(`EXTERNAL_VENDOR_ID`, 0)), (`PERIOD_START_DT`), (`FILE_SN`)) (함수 UK, MY-8 A)',
      'UK `UK_SCM_SETTLEMENT_EXTERNAL_FILE_FILE_HASH` (`EXTERNAL_FILE_TYPE_CD`, `FILE_HASH`) (같은 파일 두 번 막음)',
      'IX `IX_SCM_SETTLEMENT_EXTERNAL_FILE_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_EXTERNAL_FILE_UPLOAD_ADMIN` (`UPLOAD_ADMIN_USER_ID`, FK)'],
 check=['`(EXTERNAL_FILE_TYPE_CD = \'BANK_STATEMENT\') = (EXTERNAL_VENDOR_ID IS NULL)`', '`PERIOD_END_DT >= PERIOD_START_DT`',
        '`(COLLECTION_ROUTE_CD = \'ADMIN_UPLOAD\') = (UPLOAD_ADMIN_USER_ID IS NOT NULL)`'])

# =========================================================== 7. 외부 자료 행
table(t='EXTERNAL_FILE_LINE', ko='외부 정산 자료 행', en='Settlement External File Line',
 desc='택배·알림·외부 적립 청구서의 한 줄 = 1행 (WC-24 A). 맞출 때 쓰는 키와 금액만 컬럼이고 나머지 칸은 JSON이다. 예: 송장 `612345678901` 중형 3,600원, 알림톡 120,000건 합계, 배상 상계 −89,000원.',
 basis='WC-24 A, WC-30 A, WC-33 A, WC-34 A', pk='대리 PK `EXTERNAL_FILE_LINE_ID` `AUTO_INCREMENT`. 업무 키는 (파일, 줄 번호) UK',
 delete='대사 자료 보관 기한이 지나면 나눠서 DELETE (WC-49 A)', part='없음 (차이 건이 값으로 가리키고 파일 FK가 있음)', keep=_RECON,
 cols=[
 ('식별', [
  ('EXTERNAL_FILE_LINE_ID', '외부 자료 행 고유 식별 번호', 'External File Line Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('EXTERNAL_FILE_ID', '외부 자료 파일 식별 번호', 'External File Identifier', P + 'EXTERNAL_FILE', extra='UK'),
  ('LINE_SN', '줄 번호', 'Line Sequence', 'INT', 'N', '', 'UK, CK (1 이상)', '파일 안 순서.'),
  cd('FILE_LINE_KIND_CD', '자료 줄 구분 코드', 'File Line Kind Code', ck='CK (값 목록), CK (테이블 수준)', desc='운임, 배상 상계, 알림 채널 합계, 외부 적립 합계, 기타.'),
 ]),
 ('청구 내용', [
  ('MATCH_KEY_VAL', '대사 키', 'Matching Key', 'VARCHAR(100)', 'Y', '', 'CK (테이블 수준)', '운임·상계는 송장번호, 알림은 채널 코드, 외부 적립은 행사 코드. 상계 줄의 키 형식은 [확인 필요: 택배사 계약] (WC-33 A).'),
  won('BILLED_AMT', '청구 금액', 'Billed Amount', '상계 줄은 음수 (CHECK).', ck='CK (테이블 수준)'),
  cnt('BILLED_CNT', '청구 건수', 'Billed Count', '알림 채널 합계 줄의 건수. 운임 줄은 1.'),
  won0('BASE_FREIGHT_AMT', '청구 기본 운임', 'Billed Base Freight Amount', '운임 줄만.', null='Y'),
  won0('SURCHARGE_FREIGHT_AMT', '청구 할증 운임', 'Billed Surcharge Freight Amount', '제주·도서산간. 운임 줄만.', null='Y'),
  ('BILLED_BOX_SIZE_VAL', '청구 박스 규격', 'Billed Box Size Value', 'VARCHAR(30)', 'Y', '', '', '택배사 표기 그대로. 운송장 박스 규격과 비교한다 (WC-30 A).'),
  ('LINE_DETAIL_JSON', '자료 줄 원문', 'Line Detail JSON', 'JSON', 'Y', '', '', '위 컬럼에 없는 칸(접수일, 도착지 등). 받는 사람 이름·전화는 넣지 않는다 (적재 때 뺌).'),
 ]),
 ('대사 결과', [
  cd('MATCH_STATUS_CD', '맞춤 상태 코드', 'Match Status Code', n=20, desc='우리 기록과 맞춘 결과. 다르면 차이 건이 생긴다.', d="'UNMATCHED'"),
  ('MATCHED_TABLE_NM', '맞춘 테이블 물리명', 'Matched Table Physical Name', 'VARCHAR(64)', 'Y', '', 'CK (테이블 수준)', '예: `DLV_SHIPMENT_WAYBILL`, `DLV_PICKUP_WAYBILL`, 배상 상계 줄은 `DLV_WAYBILL_ACCIDENT`, `DLV_PICKUP_WAYBILL_ACCIDENT` (값 참조, WC-64 A).'),
  ref('MATCHED_ROW_ID', '맞춘 행 식별 번호', 'Matched Row Identifier', extra='CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_EXTERNAL_FILE_LINE_FILE_SN` (`EXTERNAL_FILE_ID`, `LINE_SN`) (FK 인덱스를 겸함)',
      'IX `IX_SCM_SETTLEMENT_EXTERNAL_FILE_LINE_MATCH_KEY` (`FILE_LINE_KIND_CD`, `MATCH_KEY_VAL`) (송장번호로 맞춤, WC-30 A)',
      'IX `IX_SCM_SETTLEMENT_EXTERNAL_FILE_LINE_MATCHED_ROW` (`MATCHED_TABLE_NM`, `MATCHED_ROW_ID`)'],
 check=['`FILE_LINE_KIND_CD <> \'COMPENSATION_OFFSET\' OR BILLED_AMT < 0` (상계는 음수, WC-33 A)',
        '`FILE_LINE_KIND_CD = \'OTHER\' OR MATCH_KEY_VAL IS NOT NULL`', '`(MATCHED_TABLE_NM IS NULL) = (MATCHED_ROW_ID IS NULL)`'])

# =========================================================== 8. PG 정산 건별 내역
table(t='PG_TRANSACTION', ko='PG 정산 건별 내역', en='Settlement PG Transaction',
 desc='PG 정산 파일의 승인·취소 1건 = 1행 (WC-25 C). 계약으로 계산한 기대 수수료와 비교한다 (WC-35 A). 예: 1-03 신한카드 3개월 무이자 100,000원, 수수료 3,000원 + 부가세 300원, 지급 96,700원, 기대 수수료와 같음.',
 basis='결제 1-6 A·6-9 A·10-2 A, WC-24 A, WC-25 C, WC-29 A, WC-35 A, WC-50 A', pk='대리 PK `PG_TRANSACTION_ID` `AUTO_INCREMENT`',
 delete='대사 자료 보관 기한이 지나면 나눠서 DELETE (WC-49 A)', part='없음 (PG 지급 합계·파일 FK)', keep=_RECON,
 cols=[
 ('식별', [
  ('PG_TRANSACTION_ID', 'PG 정산 건별 내역 고유 식별 번호', 'PG Transaction Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('EXTERNAL_VENDOR_ID', 'PG 업체 식별 번호', 'PG Vendor Identifier', 'SYS_EXTERNAL_VENDOR', extra='UK'),
  ('PG_TRANSACTION_NO', 'PG 거래번호', 'PG Transaction Number', 'VARCHAR(200)', 'N', '', 'UK', '결제 `PAY_PAYMENT.PG_TRANSACTION_NO`와 맞춘다.'),
  cd('PG_TRANSACTION_TYPE_CD', 'PG 거래 구분 코드', 'PG Transaction Type Code', n=20, ck='UK, CK (값 목록), CK (테이블 수준)', desc='승인 / 취소.'),
  ('PG_CANCEL_TRANSACTION_NO', 'PG 취소 거래번호', 'PG Cancel Transaction Number', 'VARCHAR(100)', 'Y', '', 'UK, CK (테이블 수준)', '취소면 필수 (CHECK). 결제 취소 `PG_CANCEL_TRANSACTION_NO`와 맞춘다.'),
  fk('EXTERNAL_FILE_ID', '받은 파일 식별 번호', 'Source External File Identifier', P + 'EXTERNAL_FILE', desc='다시 받은 파일이면 새 파일로 바꾼다.'),
 ]),
 ('금액', [
  won('TRANSACTION_AMT', '거래 금액', 'Transaction Amount', '승인 +, 취소 −.', ck='CK (테이블 수준)'),
  won('FEE_AMT', '수수료', 'Fee Amount', '부가세 제외. 무이자 분담분을 포함한다. 취소로 돌려받으면 −.'),
  won('FEE_VAT_AMT', '수수료 부가세', 'Fee Value Added Tax Amount', ''),
  won('PAYOUT_AMT', '지급 예정 금액', 'Payout Amount', '거래 금액 − 수수료 − 수수료 부가세 (CHECK).', ck='CK (테이블 수준)'),
  won('INTEREST_FREE_SHARE_AMT', '무이자 가맹점 분담 금액', 'Interest Free Share Amount', '수수료 안에 든 무이자 분담분. PG가 나눠 주지 않으면 NULL (결제 10-2 A).', null='Y'),
 ]),
 ('수수료 확인', [
  fk('PG_FEE_CONTRACT_ID', '적용 수수료 계약 식별 번호', 'Applied PG Fee Contract Identifier', P + 'PG_FEE_CONTRACT', 'Y', desc='거래일에 유효한 계약. 없으면 NULL이고 차이 건 (WC-35 A).'),
  ('APPLIED_FEE_RT', '적용 수수료율', 'Applied Fee Rate', 'DECIMAL(5,3)', 'Y', '', 'CK (0~100)', '계약 값 사본, 퍼센트. 계약이 바뀌어도 지난 계산을 다시 본다 (반영 해석 5). 예: `2.000`.'),
  ('APPLIED_INTEREST_FREE_RT', '적용 무이자 분담률', 'Applied Interest Free Share Rate', 'DECIMAL(5,3)', 'Y', '', 'CK (0~100)', '할부 개월의 분담률 사본. 무이자가 아니면 NULL. 예: `1.000`.'),
  won('EXPECTED_FEE_AMT', '기대 수수료', 'Expected Fee Amount', '거래 금액 × (수수료율 + 분담률) + 건당 수수료, 부가세 제외. 수수료와 다르면 차이 건.', null='Y'),
 ]),
 ('거래 정보', [
  ts('TRANSACTED_AT', '거래 일시', 'Transacted At', '승인·취소 시각.', null='N'),
  dt('PAYOUT_DUE_DT', '지급 예정 일자', 'Payout Due Date', 'PG 파일의 지급일.'),
  fk('PG_PAYOUT_ID', 'PG 지급 합계 식별 번호', 'PG Payout Identifier', P + 'PG_PAYOUT', 'Y', desc='같은 PG·상점·지급일 합계 행. 지급 보류 중이면 NULL.'),
  ('PG_MID_VAL', 'PG 상점 아이디', 'PG Merchant Identifier', 'VARCHAR(50)', 'N', '', '', '결제 처리 정보 MID와 맞춘다.'),
  cd('PAYMENT_METHOD_CD', '결제 수단 코드', 'Payment Method Code', n=20, desc='회원 `PAYMENT_METHOD` 재사용, 값 목록 CK를 함께 고친다.'),
  cd('CARD_COMPANY_CD', '카드 발급사 코드', 'Card Issuer Code', 'Y', n=20, desc='카드 결제만. 회원 `CARD_COMPANY` 재사용, 값 목록 CK를 함께 고친다.'),
  cnt('INSTALLMENT_MONTH_CNT', '할부 개월 수', 'Installment Month Count', '일시불 0.'),
 ]),
 ('결제대금예치', [
  yn('ESCROW_YN', '결제대금예치 여부', 'Escrow Yes or No', 'N', '가상계좌·계좌이체의 예치 거래 (결제 6-9 A, WC-29 A).', ck='CK (Y/N), CK (테이블 수준)'),
  cd('ESCROW_PAYOUT_STATUS_CD', '예치 지급 상태 코드', 'Escrow Payout Status Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='예치면 필수 (CHECK). 구매 확정 등록 뒤 정책값 `ESCROW_PAYOUT_DUE_DAYS`가 지나도 지급되지 않으면 차이 건 (WC-29 A).'),
 ]),
 ('우리 기록', [
  ref('PAYMENT_ID', '맞춘 결제 식별 번호', 'Matched Payment Identifier', desc='못 찾으면 NULL이고 차이 건.'),
  ref('PAYMENT_CANCEL_ID', '맞춘 결제 취소 식별 번호', 'Matched Payment Cancel Identifier', desc='취소 행만.'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_PG_TRANSACTION_TRANSACTION` ((`EXTERNAL_VENDOR_ID`), (`PG_TRANSACTION_NO`), (`PG_TRANSACTION_TYPE_CD`), (COALESCE(`PG_CANCEL_TRANSACTION_NO`, \'\'))) (함수 UK, 부분 취소마다 1행)',
      'IX `IX_SCM_SETTLEMENT_PG_TRANSACTION_PG_PAYOUT_ID` (`PG_PAYOUT_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_PG_TRANSACTION_EXTERNAL_FILE_ID` (`EXTERNAL_FILE_ID`, FK)',
      'IX `IX_SCM_SETTLEMENT_PG_TRANSACTION_PG_FEE_CONTRACT_ID` (`PG_FEE_CONTRACT_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_PG_TRANSACTION_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, `TRANSACTED_AT`, FK)',
      'IX `IX_SCM_SETTLEMENT_PG_TRANSACTION_PAYMENT_ID` (`PAYMENT_ID`)', 'IX `IX_SCM_SETTLEMENT_PG_TRANSACTION_ESCROW_STATUS` (`ESCROW_PAYOUT_STATUS_CD`) (밀린 예치 지급)'],
 check=['`PAYOUT_AMT = TRANSACTION_AMT - FEE_AMT - FEE_VAT_AMT`',
        '`(PG_TRANSACTION_TYPE_CD = \'CANCEL\') = (PG_CANCEL_TRANSACTION_NO IS NOT NULL) AND (CASE WHEN PG_TRANSACTION_TYPE_CD = \'CANCEL\' THEN TRANSACTION_AMT <= 0 ELSE TRANSACTION_AMT >= 0 END)`',
        '`(ESCROW_YN = \'Y\') = (ESCROW_PAYOUT_STATUS_CD IS NOT NULL)` (WC-29 A)'])

# =========================================================== 9. PG 지급 합계
table(t='PG_PAYOUT', ko='PG 지급 합계', en='Settlement PG Payout',
 desc='PG × 상점 × 지급일 1행. 건별 내역을 더한 금액과 회사 계좌 입금을 맞춘다 (WC-25 C). 예: 토스 1-07 지급 예정 1억 1,450만 원(승인 1억 2천만 − 취소 300만 − 수수료 250만), 실제 입금 1억 1,450만 원 일치.',
 basis='WC-25 C, WC-36 A', pk='대리 PK `PG_PAYOUT_ID` `AUTO_INCREMENT`. 업무 키는 (PG, 상점, 지급일) UK', delete='대사 자료 보관 기한 뒤 DELETE', part='없음', keep=_RECON,
 cols=[
 ('식별', [
  ('PG_PAYOUT_ID', 'PG 지급 합계 고유 식별 번호', 'PG Payout Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('EXTERNAL_VENDOR_ID', 'PG 업체 식별 번호', 'PG Vendor Identifier', 'SYS_EXTERNAL_VENDOR', extra='UK'),
  ('PG_MID_VAL', 'PG 상점 아이디', 'PG Merchant Identifier', 'VARCHAR(50)', 'N', '', 'UK', ''),
  dt('PAYOUT_DT', '지급 일자', 'Payout Date', '', null='N', ck='UK'),
  cd('PG_PAYOUT_STATUS_CD', 'PG 지급 상태 코드', 'PG Payout Status Code', n=20, desc='입금 전, 입금 일치, 금액 다름.', ck='CK (값 목록), CK (테이블 수준)', d="'EXPECTED'"),
 ]),
 ('금액', [
  won('EXPECTED_PAYOUT_AMT', '지급 예정 합계', 'Expected Payout Amount', '건별 내역 지급 예정 금액 합계와 같다 (CHECK, 건별 합계는 매일 검증).', ck='CK (테이블 수준)'),
  won('DEPOSITED_AMT', '실제 입금 금액', 'Deposited Amount', '회사 계좌 거래 내역에서 맞춘 입금. 입금 전이면 NULL (WC-36 A).', null='Y', ck='CK (테이블 수준)'),
  won0('APPROVED_AMT', '승인 합계', 'Approved Amount', ''),
  won0('CANCELED_AMT', '취소 합계', 'Canceled Amount', '양수로 적는다.'),
  won('FEE_TOTAL_AMT', '수수료 합계 (부가세 포함)', 'Fee Total Amount including VAT', ''),
  cnt('TRANSACTION_CNT', '거래 건수', 'Transaction Count', ''),
  ts('MATCHED_AT', '입금 대사 일시', 'Matched At', '입금과 맞춘 시각.'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_PG_PAYOUT_VENDOR_MID_DT` (`EXTERNAL_VENDOR_ID`, `PG_MID_VAL`, `PAYOUT_DT`) (FK 인덱스를 겸함)', 'IX `IX_SCM_SETTLEMENT_PG_PAYOUT_STATUS_DT` (`PG_PAYOUT_STATUS_CD`, `PAYOUT_DT`) (입금 안 된 지급)'],
 check=['`EXPECTED_PAYOUT_AMT = APPROVED_AMT - CANCELED_AMT - FEE_TOTAL_AMT`',
        '`(PG_PAYOUT_STATUS_CD = \'EXPECTED\') = (DEPOSITED_AMT IS NULL) AND (PG_PAYOUT_STATUS_CD <> \'MATCHED\' OR DEPOSITED_AMT = EXPECTED_PAYOUT_AMT)`'])

# =========================================================== 10. PG 수수료 계약
table(t='PG_FEE_CONTRACT', ko='PG 수수료 계약', en='Settlement PG Fee Contract', ldel=True,
 desc='PG × 결제 수단 × 카드사 × 적용 기간 1행 (WC-35 A). 예: 토스 카드 신한 2.000%, 무이자 3개월 가맹점 분담 1.000%, 2027-01-01부터. 계약이 바뀌면 앞 행을 끝내고 새 행을 만든다.',
 basis='결제 1-5 A·10-2 A, WC-35 A', pk='대리 PK `PG_FEE_CONTRACT_ID` `AUTO_INCREMENT`', delete='논리 삭제 (마스터, 선행 4). 건별 내역이 가리키면 사용 종료만', part='없음', keep='삭제 뒤 1년, 건별 내역이 가리키는 동안은 남김',
 cols=[
 ('식별', [
  ('PG_FEE_CONTRACT_ID', 'PG 수수료 계약 고유 식별 번호', 'PG Fee Contract Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('EXTERNAL_VENDOR_ID', 'PG 업체 식별 번호', 'PG Vendor Identifier', 'SYS_EXTERNAL_VENDOR'),
  cd('PAYMENT_METHOD_CD', '결제 수단 코드', 'Payment Method Code', n=20, desc='회원 `PAYMENT_METHOD` 재사용, 값 목록 CK를 함께 고친다.'),
  cd('CARD_COMPANY_CD', '카드 발급사 코드', 'Card Issuer Code', 'Y', n=20, desc='NULL이면 카드사 구분 없이 적용. 카드사 지정 행이 먼저다.'),
  dt('APPLY_START_DT', '적용 시작 일자', 'Apply Start Date', '같은 (PG, 수단, 카드사)의 기간은 겹치지 않는다 (앱 검사, WC-35 A).', null='N'),
  dt('APPLY_END_DT', '적용 종료 일자', 'Apply End Date', 'NULL이면 계속.', ck='CK (테이블 수준)'),
 ]),
 ('조건', [
  ('FEE_RT', '수수료율', 'Fee Rate', 'DECIMAL(5,3)', 'N', '', 'CK (0~100)', '퍼센트, 부가세 제외. 값은 [확인 필요: PG 계약].'),
  won0('FIXED_FEE_AMT', '건당 고정 수수료', 'Fixed Fee Amount per Transaction', '가상계좌 등. 없으면 0.'),
  ('INTEREST_FREE_SHARE_JSON', '무이자 개월별 가맹점 분담률', 'Interest Free Share Rate by Month JSON', 'JSON', 'Y', '', '', '예: `{"3": 1.0, "6": 1.8}`. 가맹점 부담 무이자가 없으면 NULL (결제 10-2 A).'),
  ('CONTRACT_MEMO_CN', '계약 메모', 'Contract Memo Content', 'VARCHAR(334)', 'Y', '', '', '계약서 번호, 변경 이유.'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_PG_FEE_CONTRACT_APPLY_START` ((CASE WHEN `DELETED_AT` IS NULL THEN CONCAT(`EXTERNAL_VENDOR_ID`, \':\', `PAYMENT_METHOD_CD`, \':\', COALESCE(`CARD_COMPANY_CD`, \'\'), \':\', `APPLY_START_DT`) END)) (함수 UK, 삭제된 행은 뺌)',
      'IX `IX_SCM_SETTLEMENT_PG_FEE_CONTRACT_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, `PAYMENT_METHOD_CD`, `APPLY_START_DT`, FK)'],
 check=['`APPLY_END_DT IS NULL OR APPLY_END_DT >= APPLY_START_DT`'])

# =========================================================== 11. 회사 계좌 거래 내역
table(t='BANK_TRANSACTION', ko='회사 계좌 거래 내역', en='Settlement Bank Transaction',
 desc='회사 은행 계좌의 실제 입금·출금 1건 = 1행 (WC-36 A). PG 입금, 예치금 출금, 계좌 송금 환불, 제휴 지급을 이 행과 맞춘다. 나간 돈은 모두 여기서 매일 건별로 맞추므로 주인 없는 출금도 드러난다 (WC-37 B). '
      '예: 1-07 출금 70,000원이 어느 요청과도 맞지 않으면 차이 건 "주인 없는 출금".',
 basis='결제 5-4 A·7-4 A·12-4 A, WC-36 A, WC-37 B, WC-49 A, WC-52 A, WC-57 A', pk='대리 PK `BANK_TRANSACTION_ID` `AUTO_INCREMENT`. 업무 키는 (회사 계좌, 은행 거래번호) UK',
 delete='신고 기한 + 5년이 지나면 행째로 DELETE. 적요의 이름도 이때 함께 없어진다 (WC-57 A)', part='없음', keep=_RECON + '. 장부인지 전표류인지는 [확인 필요: 회계]',
 cols=[
 ('식별', [
  ('BANK_TRANSACTION_ID', '회사 계좌 거래 고유 식별 번호', 'Bank Transaction Unique Identifier', ID, 'N', '', 'PK', ''),
  cd('COMPANY_ACCOUNT_CD', '회사 계좌 코드', 'Company Bank Account Code', ck='UK', desc='공통코드 그룹 `COMPANY_BANK_ACCOUNT` 값 (CHECK 없음, 관리자가 더하는 그룹). `ATTR`에 은행, 마스킹 계좌번호, 용도 (WC-36 A).'),
  ('BANK_TRANSACTION_NO', '은행 거래번호', 'Bank Transaction Number', 'VARCHAR(100)', 'N', '', 'UK', '은행이 주는 거래 고유 번호. 파일에 없으면 거래 일시·금액·잔액을 이어 만든 값 [확인 필요: 은행 계약].'),
  ts('TRANSACTED_AT', '거래 일시', 'Transacted At', '', null='N'),
 ]),
 ('거래', [
  cd('BANK_DIRECTION_CD', '입출금 구분 코드', 'Bank Direction Code', n=20, desc=''),
  won('TRANSACTION_AMT', '거래 금액', 'Transaction Amount', '입금·출금 모두 양수.', ck='CK (1 이상)'),
  won('BALANCE_AFTER_AMT', '거래 후 잔액', 'Balance After Amount', '은행이 주면 채운다. 앞뒤 거래의 잔액이 이어지는지로 빠진 거래를 찾는다.', null='Y'),
  ('BANK_SUMMARY_CN', '적요', 'Bank Summary Content', 'VARCHAR(100)', 'Y', '', '', '은행 적요 그대로. 고객 이름이 들어올 수 있어 개인정보다. 평문으로 두고 행과 함께 지운다 (WC-57 A, 이름은 컬럼 암호화 대상이 아님 C-72).'),
  ('COUNTERPART_ACCOUNT_MASKED_VAL', '상대 계좌 마스킹 값', 'Counterpart Account Masked Value', 'VARCHAR(50)', 'Y', '', '', '받을 때 가려서 저장한다. 전체 번호는 저장하지 않는다 (WC-57 A). 예: `국민 123456-**-***234`.'),
  ('TRANSFER_REFERENCE_NO', '이체 참조 번호', 'Transfer Reference Number', 'VARCHAR(50)', 'Y', '', '', '우리가 보낸 이체의 번호. 예치금 출금 요청·제휴 지급과 이 번호로 맞춘다. 계좌 송금 환불은 결제 취소 행에 같은 칸이 필요하다(결제 넘김, WC-37 B).'),
 ]),
 ('대사', [
  cd('MATCH_STATUS_CD', '맞춤 상태 코드', 'Match Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='외부 자료 행과 같은 그룹.', d="'UNMATCHED'"),
  cd('BANK_MATCH_TARGET_CD', '맞춘 대상 구분 코드', 'Bank Match Target Code', 'Y', ck='CK (값 목록), CK (테이블 수준)', desc='맞춤이면 필수 (CHECK).'),
  ('MATCHED_TABLE_NM', '맞춘 테이블 물리명', 'Matched Table Physical Name', 'VARCHAR(64)', 'Y', '', 'CK (테이블 수준)', '값 참조 (WC-36 A). 예: `PAY_DEPOSIT_WITHDRAWAL_REQUEST`, `SCM_SUPPLIER_PAYMENT`(협력사 대금, WC-70 A), 택배사 배상 입금이면 `DLV_WAYBILL_ACCIDENT` 또는 `DLV_PICKUP_WAYBILL_ACCIDENT` (WC-66 A). 업체 대금처럼 우리 행이 없으면 NULL.'),
  ref('MATCHED_ROW_ID', '맞춘 행 식별 번호', 'Matched Row Identifier', extra='CK (테이블 수준)', desc='은행이 여러 이체를 한 줄로 합쳐 적는지는 [확인 필요: 은행 계약].'),
  ts('MATCHED_AT', '맞춘 일시', 'Matched At', ''),
 ]),
 ('수집', [
  cd('COLLECTION_ROUTE_CD', '수집 경로 코드', 'Collection Route Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='파일 업로드 또는 자동 수집. 외부 자료 파일과 같은 그룹.'),
  fk('EXTERNAL_FILE_ID', '받은 파일 식별 번호', 'Source External File Identifier', P + 'EXTERNAL_FILE', 'Y', extra='CK (테이블 수준)', desc='파일로 올렸으면 필수 (CHECK), 은행 API면 NULL.'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_BANK_TRANSACTION_ACCOUNT_NO` (`COMPANY_ACCOUNT_CD`, `BANK_TRANSACTION_NO`)', 'IX `IX_SCM_SETTLEMENT_BANK_TRANSACTION_ACCOUNT_AT` (`COMPANY_ACCOUNT_CD`, `TRANSACTED_AT`)',
      'IX `IX_SCM_SETTLEMENT_BANK_TRANSACTION_STATUS_AT` (`MATCH_STATUS_CD`, `TRANSACTED_AT`) (안 맞은 거래)', 'IX `IX_SCM_SETTLEMENT_BANK_TRANSACTION_TRANSFER_REF` (`TRANSFER_REFERENCE_NO`)',
      'IX `IX_SCM_SETTLEMENT_BANK_TRANSACTION_MATCHED_ROW` (`MATCHED_TABLE_NM`, `MATCHED_ROW_ID`)', 'IX `IX_SCM_SETTLEMENT_BANK_TRANSACTION_EXTERNAL_FILE_ID` (`EXTERNAL_FILE_ID`, FK)'],
 check=['`(MATCHED_TABLE_NM IS NULL) = (MATCHED_ROW_ID IS NULL) AND (MATCH_STATUS_CD <> \'MATCHED\' OR BANK_MATCH_TARGET_CD IS NOT NULL)`',
        '`(COLLECTION_ROUTE_CD = \'ADMIN_UPLOAD\') = (EXTERNAL_FILE_ID IS NOT NULL)`'])

# =========================================================== 12. 대사 실행
table(t='RECONCILIATION_RUN', ko='정산 대사 실행', en='Settlement Reconciliation Run',
 desc='대사를 한 번 돌릴 때마다 1행 (WC-27 A). 배치와 관리자 업로드를 같은 모양으로 남긴다. 예: 2-03 재무 담당이 택배 1월 청구서로 1차 대사, 우리 89,988건·청구 90,000건, 차이 15건. 결제의 PG 거래 대사(`PAY_RECONCILIATION_RUN`)와는 다른 일이다.',
 basis='결제 1-6 A, 배치 BT-21 A, WC-23 A, WC-27 A', pk='대리 PK `SETTLEMENT_RUN_ID` `AUTO_INCREMENT` (결제 대사 실행의 `RECONCILIATION_RUN_ID`와 헷갈리지 않게 이름을 다르게 함)',
 delete='대사 자료 보관 기한 뒤 차이 건부터 DELETE', part='없음', keep=_RECON,
 cols=[
 ('식별', [
  ('SETTLEMENT_RUN_ID', '정산 대사 실행 고유 식별 번호', 'Settlement Reconciliation Run Unique Identifier', ID, 'N', '', 'PK', '차이 건이 FK로 가리킨다.'),
  cd('RECONCILIATION_KIND_CD', '대사 종류 코드', 'Reconciliation Kind Code', desc='무엇과 무엇을 맞췄는지.'),
  fk('EXTERNAL_VENDOR_ID', '상대 업체 식별 번호', 'Counterpart Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', desc='통계·계좌·예치 대사처럼 업체가 없거나 여럿이면 NULL.'),
  dt('PERIOD_START_DT', '대상 기간 시작 일자', 'Period Start Date', '', null='N'),
  dt('PERIOD_END_DT', '대상 기간 종료 일자', 'Period End Date', '', null='N', ck='CK (테이블 수준)'),
  ('RUN_SN', '실행 차수', 'Run Sequence', 'INT', 'N', '1', 'CK (1 이상)', '같은 대상을 다시 돌리면 1씩 오른다.'),
  cd('SETTLEMENT_RUN_STATUS_CD', '실행 상태 코드', 'Run Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='', d="'RUNNING'"),
 ]),
 ('결과', [
  cnt('DIFFERENCE_CNT', '차이 건수', 'Difference Count', '이 실행이 만든 차이 건 수.'),
  won('DIFFERENCE_AMT', '차이 금액 합계', 'Difference Amount', '상대 − 우리.'),
  cnt('OUR_CNT', '우리 건수', 'Our Count', '', null='Y'),
  won('OUR_AMT', '우리 금액 합계', 'Our Amount', '', null='Y'),
  cnt('COUNTERPART_CNT', '상대 건수', 'Counterpart Count', '', null='Y'),
  won('COUNTERPART_AMT', '상대 금액 합계', 'Counterpart Amount', '', null='Y'),
 ]),
 ('실행', [
  ts('STARTED_AT', '시작 일시', 'Started At', '', null='N'),
  ts('FINISHED_AT', '종료 일시', 'Finished At', '실행 중이면 NULL (CHECK).', ck='CK (테이블 수준)'),
  fk('EXTERNAL_FILE_ID', '대사에 쓴 파일 식별 번호', 'External File Identifier', P + 'EXTERNAL_FILE', 'Y', desc='파일명·해시는 파일 행에 있다 (반영 해석 2).'),
  fk('RUN_ADMIN_USER_ID', '실행 관리자 식별 번호', 'Run Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='관리자가 돌린 실행만. 배치 실행과 정확히 하나 (CHECK).'),
  ref('BATCH_RUN_ID', '배치 실행 식별 번호', 'Batch Run Identifier', desc='`SYS_BATCH_RUN.BATCH_RUN_ID` 값 참조 (BT-21 A).', extra='CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_RECONCILIATION_RUN_PERIOD_SN` ((`RECONCILIATION_KIND_CD`), (COALESCE(`EXTERNAL_VENDOR_ID`, 0)), (`PERIOD_START_DT`), (`RUN_SN`)) (함수 UK, 업체 없는 대사도 막음, 반영 해석 3)',
      'IX `IX_SCM_SETTLEMENT_RECONCILIATION_RUN_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_RECONCILIATION_RUN_EXTERNAL_FILE_ID` (`EXTERNAL_FILE_ID`, FK)',
      'IX `IX_SCM_SETTLEMENT_RECONCILIATION_RUN_RUN_ADMIN_USER_ID` (`RUN_ADMIN_USER_ID`, FK)'],
 check=['`PERIOD_END_DT >= PERIOD_START_DT`', '`(SETTLEMENT_RUN_STATUS_CD = \'RUNNING\') = (FINISHED_AT IS NULL)`', '`(RUN_ADMIN_USER_ID IS NULL) <> (BATCH_RUN_ID IS NULL)`'])

# =========================================================== 13. 대사 차이 건
table(t='RECONCILIATION_DIFFERENCE', ko='정산 대사 차이 건', en='Settlement Reconciliation Difference',
 desc='대사에서 맞지 않은 1건 = 1행이고, 통계 순매출과의 월 차이 항목도 여기 둔다 (WC-23 A, WC-26 A). 예: 송장 `612345678901` 우리 소형 3,100원 / 청구 중형 3,600원, 차이 500원, 택배사에 정정 요청. '
      '통계 대사 예: 1월 배송 완료 전 주문 +4억 원(설명됨).',
 basis='통계 ST-19 A, WC-23 A, WC-26 A, WC-29 A, WC-30 A, WC-33 A~WC-35 A, WC-37 B', pk='대리 PK `RECONCILIATION_DIFFERENCE_ID` `AUTO_INCREMENT`',
 delete='대사 자료 보관 기한 뒤 DELETE. 손실·조정 원장이 가리키면 그 장부의 기한까지 남긴다', part='없음', keep=_RECON,
 cols=[
 ('식별', [
  ('RECONCILIATION_DIFFERENCE_ID', '대사 차이 건 고유 식별 번호', 'Reconciliation Difference Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('SETTLEMENT_RUN_ID', '대사 실행 식별 번호', 'Settlement Reconciliation Run Identifier', P + 'RECONCILIATION_RUN', desc='대사 종류·업체·기간은 실행 행에서 읽는다.'),
  cd('DIFFERENCE_TYPE_CD', '차이 유형 코드', 'Difference Type Code', desc='`STAT_`로 시작하는 값은 통계 대사 항목 (WC-23 A).'),
  cd('DIFFERENCE_STATUS_CD', '처리 상태 코드', 'Difference Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='월 마감 때 미해결(미처리·처리 중) 건수를 센다 (WC-48 A).', d="'OPEN'"),
 ]),
 ('차이', [
  won('DIFFERENCE_AMT', '차이 금액', 'Difference Amount', '상대 − 우리. 통계 대사는 통계 − 정산. 건수 차이만 있으면 0.'),
  won('OUR_AMT', '우리 금액', 'Our Amount', '우리 기록이 없으면 NULL.', null='Y'),
  won('COUNTERPART_AMT', '상대 금액', 'Counterpart Amount', '상대 자료에 없으면 NULL.', null='Y'),
  ('OUR_VAL', '우리 값', 'Our Value', 'VARCHAR(100)', 'Y', '', '', '금액이 아닌 비교 값. 예: 박스 규격 `S`, 건수 `8200`.'),
  ('COUNTERPART_VAL', '상대 값', 'Counterpart Value', 'VARCHAR(100)', 'Y', '', '', '예: `중형`, `8000`.'),
 ]),
 ('대상', [
  ('TARGET_TABLE_NM', '대상 테이블 물리명', 'Target Table Physical Name', 'VARCHAR(64)', 'Y', '', 'CK (테이블 수준)', '우리 쪽 행 또는 자료 행 (값 참조, WC-26 A). 월 합계 차이면 NULL.'),
  ref('TARGET_ROW_ID', '대상 행 식별 번호', 'Target Row Identifier', extra='CK (테이블 수준)'),
 ]),
 ('처리', [
  cd('DIFFERENCE_RESOLUTION_CD', '처리 방법 코드', 'Difference Resolution Code', 'Y', ck='CK (값 목록), CK (테이블 수준)', desc='해결이면 필수 (CHECK). 손실 처리면 손실·조정 원장 행이 이 건을 가리킨다.'),
  fk('HANDLER_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Handling Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='해결이면 필수 (CHECK). ' + _ADM),
  ts('RESOLVED_AT', '해결 일시', 'Resolved At', '', ck='CK (테이블 수준)'),
  ('HANDLING_MEMO_CN', '처리 메모', 'Handling Memo Content', 'VARCHAR(334)', 'Y', '', '', ''),
  rowver(),
 ]),
 ],
 idx=['IX `IX_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_RUN_ID` (`SETTLEMENT_RUN_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_STATUS_TYPE` (`DIFFERENCE_STATUS_CD`, `DIFFERENCE_TYPE_CD`) (미해결 목록)',
      'IX `IX_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_TARGET` (`TARGET_TABLE_NM`, `TARGET_ROW_ID`)', 'IX `IX_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_HANDLER` (`HANDLER_ADMIN_USER_ID`, FK)'],
 check=['`(TARGET_TABLE_NM IS NULL) = (TARGET_ROW_ID IS NULL)`',
        '`(DIFFERENCE_STATUS_CD = \'RESOLVED\') = (RESOLVED_AT IS NOT NULL) AND (DIFFERENCE_STATUS_CD = \'RESOLVED\') = (DIFFERENCE_RESOLUTION_CD IS NOT NULL) AND (DIFFERENCE_STATUS_CD <> \'RESOLVED\' OR HANDLER_ADMIN_USER_ID IS NOT NULL)`',
        '`DIFFERENCE_STATUS_CD <> \'EXPLAINED\' OR DIFFERENCE_TYPE_CD LIKE \'STAT\\_%\'` (설명됨은 통계 항목만)'])

# =========================================================== 14. 제휴처
table(t='AFFILIATE', ko='제휴처 (크리에이터·제휴 사이트)', en='Settlement Affiliate', pii=True, ldel=True,
 desc='링크로 주문을 데려오는 크리에이터·제휴 사이트 1곳 = 1행 (WC-38 A). 주문 상품 `AFFILIATE_ID`가 가리킨다(주문 넘김, FK 제약 4차). 예: 크리에이터 "민지"(개인, 수수료 5.00%), "코디랩"(개인사업자, 7.00%).',
 basis='주문 OC-34 B·OC-36 B·OC-46 C, 선행 5·7, WC-38 A, WC-50 A, WC-53 A~WC-56 A', pk='대리 PK `AFFILIATE_ID` `AUTO_INCREMENT`. 업무 키는 제휴처 코드 UK',
 delete='논리 삭제하되 주문·원장·지급 대장이 가리키면 행은 남긴다 (WC-50 A). 개인정보는 아래 보유 기간대로 먼저 지운다', part='없음',
 keep='계좌번호·연락처는 마지막 지급과 이월 정리 뒤 바로 NULL, 이름·주민등록번호는 `SYS_PII_ARCHIVE`로 옮겨 신고 기한 + 5년 뒤 파기 (WC-56 A)',
 cols=[
 ('식별', [
  ('AFFILIATE_ID', '제휴처 고유 식별 번호', 'Affiliate Unique Identifier', ID, 'N', '', 'PK', ''),
  ('AFFILIATE_CD', '제휴처 코드', 'Affiliate Code', 'VARCHAR(20)', 'N', '', 'UK, CK (영문 대문자·숫자 4~20자)', '제휴 링크에 들어가는 값. 재사용 금지라 지울 때 `SYS_RETIRED_KEY`로 옮긴다(시스템 넘김). 예: `MINJI01`.'),
  ('AFFILIATE_NM', '제휴처 표시 이름', 'Affiliate Display Name', 'VARCHAR(67)', 'N', '', '', '활동명·사이트 이름. 실명이 아니어도 된다.'),
  cd('AFFILIATE_KIND_CD', '제휴처 구분 코드', 'Affiliate Kind Code', n=20, desc='크리에이터 / 제휴 사이트.'),
  cd('AFFILIATE_TYPE_CD', '제휴처 사업자 유형 코드', 'Affiliate Business Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='사업자등록 없는 개인이면 원천징수, 개인사업자·법인이면 세금계산서를 받는다 (WC-53 A, WC-54 A).'),
  cd('AFFILIATE_STATUS_CD', '제휴 상태 코드', 'Affiliate Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='중지·종료면 새 주문에 붙이지 않는다(앱 검사). 종료 뒤에도 남은 지급과 반품 차감은 이어진다.', d="'ACTIVE'"),
 ]),
 ('계약·수수료', [
  dt('CONTRACT_START_DT', '계약 시작 일자', 'Contract Start Date', '', null='N'),
  dt('CONTRACT_END_DT', '계약 종료 일자', 'Contract End Date', '종료 상태면 필수 (CHECK).', ck='CK (테이블 수준)'),
  ('COMMISSION_RT', '현재 수수료율', 'Current Commission Rate', 'DECIMAL(5,2)', 'N', '', 'CK (0~100)', '퍼센트. 대상은 순매출(부가세 포함) [확인 필요: 제휴 계약]. 지난 달에 쓴 값은 지급 대장에 사본이 남는다 (반영 해석 5).'),
  ym('COMMISSION_START_YM', '현재 수수료율 적용 시작 연월', 'Commission Start Year Month', ''),
  ('NEXT_COMMISSION_RT', '다음 수수료율', 'Next Commission Rate', 'DECIMAL(5,2)', 'Y', '', 'CK (0~100), CK (테이블 수준)', '바꿀 값을 미리 넣는다. 적용 달 지급 계산 때 현재 값으로 옮긴다 (반영 해석).'),
  ym('NEXT_COMMISSION_START_YM', '다음 수수료율 적용 시작 연월', 'Next Commission Start Year Month', '다음 수수료율 ⇔ NOT NULL (CHECK).', null='Y', ck='CK (YYYYMM 형식), CK (테이블 수준)'),
 ]),
 ('세무 정보', [
  ('LEGAL_NM', '실명 또는 상호', 'Legal Name', 'VARCHAR(67)', 'Y', '', 'CK (테이블 수준)', '원천징수·세금계산서에 쓰는 이름. 평문 + 저장 암호화 (선행 5, C-72). 분리 보관 뒤 NULL (WC-56 A).'),
  ('BUSINESS_REGISTRATION_NO', '사업자등록번호', 'Business Registration Number', 'VARCHAR(10)', 'Y', '', 'CK (테이블 수준)', '개인사업자·법인만, 하이픈 없는 10자리 (CHECK).'),
  ('RESIDENT_REGISTRATION_NUMBER_ENC', '주민등록번호 암호문', 'Resident Registration Number Ciphertext', 'VARBINARY(42)', 'Y', '', 'CK (테이블 수준)',
   '사업자등록 없는 개인만 (CHECK, WC-53 A). 숫자 13자리 + 29바이트, AES-256-GCM·KMS (개인정보 보호법 24조의2 2항). 지급명세서 파일을 만들 때 재무 승인자만 풀고 접속 기록을 남긴다. 수집 근거 조문은 [확인 필요: 법무].'),
 ]),
 ('지급 계좌·연락처', [
  cd('BANK_CD', '지급 계좌 은행 코드', 'Payout Bank Code', 'Y', n=20, ck='CK (테이블 수준)', desc='회원 은행 그룹 `BANK` 재사용 (값 목록은 회원 공통코드).'),
  ('ACCOUNT_NUMBER_ENC', '지급 계좌번호 암호문', 'Payout Account Number Ciphertext', 'VARBINARY(59)', 'Y', '', 'CK (테이블 수준)', 'AES-256-GCM (선행 5). 은행·예금주와 함께 채운다 (CHECK).'),
  ('MASKED_ACCOUNT_NUMBER_VAL', '마스킹 지급 계좌번호', 'Masked Payout Account Number', 'VARCHAR(30)', 'Y', '', '', '화면 표시용.'),
  ('ACCOUNT_HOLDER_NM', '지급 계좌 예금주 이름', 'Payout Account Holder Name', 'VARCHAR(50)', 'Y', '', 'CK (테이블 수준)', ''),
  ('MOBILE_PHONE_NUMBER_ENC', '연락 휴대폰 번호 암호문', 'Contact Mobile Phone Number Ciphertext', 'VARBINARY(49)', 'Y', '', '', 'AES-256-GCM (선행 5).'),
  ('EMAIL_ENC', '연락 이메일 암호문', 'Contact Email Ciphertext', 'VARBINARY(283)', 'Y', '', '', 'AES-256-GCM (선행 5). 지급 안내를 보낸다.'),
 ]),
 ('보관', [
  ts('PII_ARCHIVED_AT', '개인정보 분리 보관 일시', 'Personal Information Archived At', '이름·주민등록번호를 `SYS_PII_ARCHIVE`로 옮긴 시각. 계약 종료, 남은 지급 0, 이월 정리가 모두 끝난 때 (WC-55 A, WC-56 A).', ck='CK (테이블 수준)'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_AFFILIATE_AFFILIATE_CD` (`AFFILIATE_CD`) (재사용 금지)', 'IX `IX_SCM_SETTLEMENT_AFFILIATE_STATUS` (`AFFILIATE_STATUS_CD`, `AFFILIATE_NM`)',
      'IX `IX_SCM_SETTLEMENT_AFFILIATE_PII_RETENTION_END_DT` (`PII_RETENTION_END_DT`) (파기 배치)'],
 check=['`(AFFILIATE_TYPE_CD = \'INDIVIDUAL\') = (BUSINESS_REGISTRATION_NO IS NULL)` (개인사업자·법인은 사업자등록번호 필수)',
        '`AFFILIATE_TYPE_CD = \'INDIVIDUAL\' OR RESIDENT_REGISTRATION_NUMBER_ENC IS NULL` (WC-53 A)',
        '`PII_ARCHIVED_AT IS NULL OR (LEGAL_NM IS NULL AND RESIDENT_REGISTRATION_NUMBER_ENC IS NULL AND ACCOUNT_NUMBER_ENC IS NULL AND ACCOUNT_HOLDER_NM IS NULL AND MOBILE_PHONE_NUMBER_ENC IS NULL AND EMAIL_ENC IS NULL)` (옮긴 뒤에는 비움, WC-56 A)',
        '`PII_ARCHIVED_AT IS NOT NULL OR LEGAL_NM IS NOT NULL`',
        '`(BANK_CD IS NULL) = (ACCOUNT_NUMBER_ENC IS NULL) AND (BANK_CD IS NULL) = (ACCOUNT_HOLDER_NM IS NULL)`',
        '`(NEXT_COMMISSION_RT IS NULL) = (NEXT_COMMISSION_START_YM IS NULL) AND (NEXT_COMMISSION_START_YM IS NULL OR NEXT_COMMISSION_START_YM > COMMISSION_START_YM)`',
        '`(AFFILIATE_STATUS_CD <> \'ENDED\' OR CONTRACT_END_DT IS NOT NULL) AND (CONTRACT_END_DT IS NULL OR CONTRACT_END_DT >= CONTRACT_START_DT)`'])

# =========================================================== 15. 제휴 지급 대장
table(t='AFFILIATE_PAYOUT', ko='제휴 지급 대장', en='Settlement Affiliate Payout',
 desc='제휴처 × 지급 대상 달 1행. 수수료 계산, 이월, 원천징수, 승인, 송금, 신고 기록이다 (WC-38 A, WC-54 A, WC-55 A). 예: "민지" 1월 대상 매출 3,000,000원 × 5% = 150,000원, 소득세 4,500원, 지방소득세 450원, 실지급 145,050원(2-10). '
      '2월 −10,000원은 지급 0원으로 이월, 3월 40,000원이면 30,000원이 지급 대상.',
 basis='WC-38 A, WC-51 A, WC-54 A, WC-55 A', pk='대리 PK `AFFILIATE_PAYOUT_ID` `AUTO_INCREMENT`. 업무 키는 (제휴처, 대상 연월) UK', delete='지우지 않음(보관 기한 뒤 배치). 틀린 지급은 다음 달 조정', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('AFFILIATE_PAYOUT_ID', '제휴 지급 고유 식별 번호', 'Affiliate Payout Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('AFFILIATE_ID', '제휴처 식별 번호', 'Affiliate Identifier', P + 'AFFILIATE', extra='UK'),
  ym('PAYOUT_YM', '대상 연월', 'Payout Target Year Month', '매출 인식 원장의 인식 연월.', ck='UK, CK (YYYYMM 형식)'),
  cd('AFFILIATE_PAYOUT_STATUS_CD', '지급 상태 코드', 'Affiliate Payout Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='계산 → 승인 요청 → 승인 → 송금 중 → 지급 완료 / 송금 실패(다시 승인 상태로). 지급 대상이 0원이면 이월로 끝난다.', d="'CALCULATED'"),
 ]),
 ('수수료', [
  won('COMMISSION_AMT', '이번 달 수수료', 'Commission Amount', '(대상 매출 − 반품 차감) × 수수료율, 원 단위 버림. 반품이 많으면 음수.'),
  won('TARGET_REVENUE_AMT', '대상 매출', 'Target Revenue Amount', '그 달 배송 완료로 인식한 순매출(부가세 포함).', ck='CK (0 이상)'),
  won('RETURN_REVENUE_AMT', '반품 차감 매출', 'Returned Revenue Amount', '그 달 반품·되돌림 순매출, 양수로 적는다 (WC-21 A).', ck='CK (0 이상)'),
  ('COMMISSION_RT', '적용 수수료율', 'Applied Commission Rate', 'DECIMAL(5,2)', 'N', '', 'CK (0~100)', '계산 때의 제휴처 값 사본 (반영 해석 5).'),
  won('CARRIED_IN_AMT', '앞 달에서 넘어온 금액', 'Carried In Amount', '앞 달 지급 대장의 넘길 금액, 0 이하 (WC-55 A).', ck='CK (0 이하)'),
  won('PAYABLE_AMT', '지급 대상 금액', 'Payable Amount', '수수료 + 넘어온 금액이 0보다 크면 그 금액, 아니면 0 (CHECK).', ck='CK (0 이상), CK (테이블 수준)'),
  won('CARRIED_OUT_AMT', '다음 달로 넘길 금액', 'Carried Out Amount', '마이너스면 그 금액, 아니면 0 (CHECK, WC-55 A). 계약이 끝나고 남으면 손실·조정 원장으로.', ck='CK (0 이하), CK (테이블 수준)'),
 ]),
 ('세금·실지급', [
  won('NET_PAYOUT_AMT', '실지급액', 'Net Payout Amount', '지급 대상 + 수수료 부가세 − 소득세 − 지방소득세 (CHECK).', ck='CK (0 이상), CK (테이블 수준)'),
  cd('AFFILIATE_TYPE_CD', '지급 당시 사업자 유형 코드', 'Affiliate Business Type Code at Payout', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='제휴처 값 사본.'),
  ('INCOME_TAX_RT', '적용 소득세율', 'Applied Income Tax Rate', 'DECIMAL(5,2)', 'N', '0', 'CK (0~100)', '개인 3.00 (소득세법 129조 1항 3호), 사업자 0. 사업소득인지는 [확인 필요: 세무].'),
  won0('INCOME_TAX_AMT', '원천징수 소득세', 'Withheld Income Tax Amount', '지급 대상 × 세율. 끝전 처리 [확인 필요: 세무]. 사업소득은 1,000원 미만도 징수한다 (소득세법 86조 1호, 시행령 149조의3).'),
  won0('LOCAL_INCOME_TAX_AMT', '원천징수 지방소득세', 'Withheld Local Income Tax Amount', '소득세 × 정책값 `LOCAL_INCOME_TAX_RT`(10%) [확인 필요: 세무]. 내는 곳이 달라 따로 둔다 (WC-54 A).'),
  won0('COMMISSION_VAT_AMT', '수수료 부가세', 'Commission Value Added Tax Amount', '세금계산서를 받는 사업자에게만 (CHECK).'),
  ('PURCHASE_TAX_INVOICE_NO', '받은 세금계산서 승인번호', 'Purchase Tax Invoice Number', 'VARCHAR(30)', 'Y', '', 'CK (테이블 수준)', '개인사업자·법인. 승인 요청 전에 확인한다(앱 검사).'),
 ]),
 ('승인·송금', [
  fk('REQUEST_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requesting Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='재무 담당 `FINANCE` (WC-51 A).'),
  ts('REQUESTED_AT', '승인 요청 일시', 'Requested At', ''),
  fk('APPROVER_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approving Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='재무 승인자 `FINANCE_APPROVER`. 요청자와 다른 사람 (CHECK).'),
  ts('APPROVED_AT', '승인 일시', 'Approved At', '', ck='CK (테이블 수준)'),
  ('TRANSFER_REFERENCE_NO', '이체 참조 번호', 'Transfer Reference Number', 'VARCHAR(50)', 'Y', '', 'UK', '은행에 보낸 번호. 계좌 거래 내역과 맞춘다 (WC-37 B). 제휴 지급 송금은 정산이 보낸다 (WC-52 A).'),
  ts('PAID_AT', '지급 완료 일시', 'Paid At', '지급 완료 ⇔ NOT NULL (CHECK). 원천징수 귀속 달의 기준.', ck='CK (테이블 수준)'),
  ('TRANSFER_FAILURE_REASON_CN', '송금 실패 사유', 'Transfer Failure Reason Content', 'VARCHAR(167)', 'Y', '', '', '마지막 실패.'),
 ]),
 ('신고 기록', [
  ts('WITHHOLDING_TAX_PAID_AT', '원천징수 세금 납부 일시', 'Withholding Tax Paid At', '지급한 달의 다음 달 10일까지 (소득세법 128조 1항). 재무 담당이 채우고, 기한이 지나면 매일 검증이 알린다 (WC-54 A).', ck='CK (테이블 수준)'),
  ts('PAYMENT_STATEMENT_SUBMITTED_AT', '간이지급명세서 제출 일시', 'Payment Statement Submitted At', '지급한 달의 다음 달 말일까지 (소득세법 164조의3 1항). 개인만.', ck='CK (테이블 수준)'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_AFFILIATE_PAYOUT_AFFILIATE_ID_PAYOUT_YM` (`AFFILIATE_ID`, `PAYOUT_YM`) (FK 인덱스를 겸함)', 'UK `UK_SCM_SETTLEMENT_AFFILIATE_PAYOUT_TRANSFER_REFERENCE_NO` (`TRANSFER_REFERENCE_NO`)',
      'IX `IX_SCM_SETTLEMENT_AFFILIATE_PAYOUT_STATUS_YM` (`AFFILIATE_PAYOUT_STATUS_CD`, `PAYOUT_YM`)', 'IX `IX_SCM_SETTLEMENT_AFFILIATE_PAYOUT_PAID_AT` (`PAID_AT`) (신고 대상 달)',
      'IX `IX_SCM_SETTLEMENT_AFFILIATE_PAYOUT_REQUEST_ADMIN` (`REQUEST_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_AFFILIATE_PAYOUT_APPROVER_ADMIN` (`APPROVER_ADMIN_USER_ID`, FK)'],
 check=['`PAYABLE_AMT + CARRIED_OUT_AMT = COMMISSION_AMT + CARRIED_IN_AMT AND (PAYABLE_AMT = 0 OR CARRIED_OUT_AMT = 0)` (WC-55 A)',
        '`NET_PAYOUT_AMT = PAYABLE_AMT + COMMISSION_VAT_AMT - INCOME_TAX_AMT - LOCAL_INCOME_TAX_AMT`',
        '`(AFFILIATE_TYPE_CD = \'INDIVIDUAL\' AND COMMISSION_VAT_AMT = 0 AND PURCHASE_TAX_INVOICE_NO IS NULL) OR (AFFILIATE_TYPE_CD <> \'INDIVIDUAL\' AND INCOME_TAX_AMT = 0 AND LOCAL_INCOME_TAX_AMT = 0 AND WITHHOLDING_TAX_PAID_AT IS NULL AND PAYMENT_STATEMENT_SUBMITTED_AT IS NULL)` (WC-54 A)',
        '`REQUEST_ADMIN_USER_ID IS NULL OR APPROVER_ADMIN_USER_ID IS NULL OR REQUEST_ADMIN_USER_ID <> APPROVER_ADMIN_USER_ID` (WC-51 A)',
        '`(APPROVER_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (AFFILIATE_PAYOUT_STATUS_CD NOT IN (\'APPROVED\', \'TRANSFERRING\', \'PAID\') OR (APPROVED_AT IS NOT NULL AND REQUEST_ADMIN_USER_ID IS NOT NULL))`',
        '`(AFFILIATE_PAYOUT_STATUS_CD = \'PAID\') = (PAID_AT IS NOT NULL) AND (AFFILIATE_PAYOUT_STATUS_CD <> \'CARRIED_OVER\' OR PAYABLE_AMT = 0)`'])

# =========================================================== 16. 월 정산 마감
table(t='MONTHLY_CLOSING', ko='월 정산 마감', en='Settlement Monthly Closing',
 desc='정산 달 1개 = 1행 (WC-48 A). 같은 달 재고 월 마감이 끝나야 마감할 수 있고, 회계에 자료를 넘기기 전까지만 마감을 취소할 수 있다. 예: 2027-01은 2-05 마감, 2-06 회계 전달, 2028-03-31 결산 확정.',
 basis='재고 8-2 C·IC-265 A·IC-292 A, WC-47 A, WC-48 A, WC-49 A, WC-51 A', pk='대리 PK `SETTLEMENT_CLOSING_ID` `AUTO_INCREMENT` (재고 `MONTHLY_CLOSING_ID`와 헷갈리지 않게 함). 업무 키는 마감 연월 UK', delete='지우지 않음(보관 기한 뒤 배치)', part='없음', keep=_BOOK,
 cols=[
 ('식별·상태', [
  ('SETTLEMENT_CLOSING_ID', '월 정산 마감 고유 식별 번호', 'Settlement Closing Unique Identifier', ID, 'N', '', 'PK', ''),
  ym('CLOSING_YM', '마감 연월', 'Closing Year Month', '매월 1일 배치가 그 달 행을 만든다.', ck='UK, CK (YYYYMM 형식)'),
  cd('SETTLEMENT_CLOSING_STATUS_CD', '정산 마감 상태 코드', 'Settlement Closing Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='미마감 → 가마감 → 마감 → 결산 확정 (WC-48 A). 결산 확정은 되돌리지 않는다 (WC-47 A).', d="'OPEN'"),
 ]),
 ('마감', [
  ts('CLOSED_AT', '마감 일시', 'Closed At', '마감·결산 확정이면 NOT NULL (CHECK).', ck='CK (테이블 수준)'),
  fk('CLOSE_ADMIN_USER_ID', '마감 승인 관리자 식별 번호', 'Closing Approver Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='재무 승인자 (WC-51 A).'),
  ts('PRE_CLOSED_AT', '가마감 일시', 'Pre Closed At', '월 집계·원가·운임·잔액·신고 자료를 만든 시각.', ck='CK (테이블 수준)'),
  fk('PRE_CLOSE_ADMIN_USER_ID', '가마감 관리자 식별 번호', 'Pre Closing Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc='재무 담당. 마감 승인자와 다른 사람 (CHECK). 배치가 준비했으면 NULL.', extra='CK (테이블 수준)'),
  cnt('OPEN_DIFFERENCE_CNT', '마감 때 미해결 차이 건수', 'Open Difference Count at Closing', '마감하는 순간 세어 복사한다.', null='Y'),
  ('CLOSING_NOTE_CN', '마감 메모', 'Closing Note Content', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)', '미해결 차이 건이 남아 있으면 필수 (CHECK, WC-48 A).'),
 ]),
 ('회계 전달·취소', [
  ts('HANDED_OVER_AT', '회계 전달 일시', 'Handed Over At', '전기 자료를 처음 회계에 넘긴 시각. 이 뒤에는 마감을 취소할 수 없다 (WC-48 A).', ck='CK (테이블 수준)'),
  fk('HAND_OVER_ADMIN_USER_ID', '회계 전달 관리자 식별 번호', 'Hand Over Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc=''),
  cnt('CLOSE_CANCEL_CNT', '마감 취소 횟수', 'Close Cancel Count', '취소하면 가마감으로 돌아가고 마감 칸을 비운다. 이전 값은 범용 상태 이력에 남는다.'),
  ('CLOSE_CANCEL_REASON_CN', '마지막 마감 취소 사유', 'Last Close Cancel Reason Content', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)', '취소 횟수가 1 이상이면 필수 (CHECK).'),
 ]),
 ('결산 확정', [
  ts('FINALIZED_AT', '결산 확정 일시', 'Finalized At', '법인세 신고·감사가 끝난 뒤 그 사업연도 달을 앞 달부터 확정한다. 장부 보관 10년의 기산이고, 재고는 이 달이 확정된 뒤에만 확정한다 (WC-47 A, 재고 넘김).', ck='CK (테이블 수준)'),
  fk('FINALIZE_ADMIN_USER_ID', '결산 확정 관리자 식별 번호', 'Finalizing Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='재무 승인자.'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_MONTHLY_CLOSING_CLOSING_YM` (`CLOSING_YM`)', 'IX `IX_SCM_SETTLEMENT_MONTHLY_CLOSING_CLOSE_ADMIN` (`CLOSE_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_MONTHLY_CLOSING_PRE_CLOSE_ADMIN` (`PRE_CLOSE_ADMIN_USER_ID`, FK)',
      'IX `IX_SCM_SETTLEMENT_MONTHLY_CLOSING_HAND_OVER_ADMIN` (`HAND_OVER_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_MONTHLY_CLOSING_FINALIZE_ADMIN` (`FINALIZE_ADMIN_USER_ID`, FK)'],
 check=['`(SETTLEMENT_CLOSING_STATUS_CD IN (\'CLOSED\', \'FINALIZED\')) = (CLOSED_AT IS NOT NULL) AND (CLOSED_AT IS NULL) = (CLOSE_ADMIN_USER_ID IS NULL) AND (CLOSED_AT IS NULL) = (OPEN_DIFFERENCE_CNT IS NULL)`',
        '`(SETTLEMENT_CLOSING_STATUS_CD = \'OPEN\') = (PRE_CLOSED_AT IS NULL)`',
        '`(SETTLEMENT_CLOSING_STATUS_CD = \'FINALIZED\') = (FINALIZED_AT IS NOT NULL) AND (FINALIZED_AT IS NULL) = (FINALIZE_ADMIN_USER_ID IS NULL)`',
        '`(HANDED_OVER_AT IS NULL) = (HAND_OVER_ADMIN_USER_ID IS NULL) AND (HANDED_OVER_AT IS NULL OR CLOSED_AT IS NOT NULL) AND (FINALIZED_AT IS NULL OR HANDED_OVER_AT IS NOT NULL)` (넘긴 달은 마감 취소 불가)',
        '`COALESCE(OPEN_DIFFERENCE_CNT, 0) = 0 OR CLOSING_NOTE_CN IS NOT NULL` (WC-48 A)',
        '`CLOSE_CANCEL_CNT = 0 OR CLOSE_CANCEL_REASON_CN IS NOT NULL`',
        '`PRE_CLOSE_ADMIN_USER_ID IS NULL OR CLOSE_ADMIN_USER_ID IS NULL OR PRE_CLOSE_ADMIN_USER_ID <> CLOSE_ADMIN_USER_ID` (WC-51 A)'])

# =========================================================== 17. 월 잔액
table(t='MONTHLY_BALANCE', ko='월 잔액', en='Settlement Monthly Balance',
 desc='잔액 연월 × 잔액 종류 1행. 예치금·적립금 부채와 아직 매출로 인식하지 않은 운임이다 (WC-40 A, WC-46 A). 예: 2027-01 예치금 월초 3억 + 증가 1억 − 감소 1억(사용 0.8억, 출금 0.2억) − 소멸 0 = 월말 3억 원.',
 basis='결제 9-3 A, WC-20 A, WC-40 A, WC-46 A, WC-58 A', pk='복합 PK (`BALANCE_YM`, `BALANCE_TYPE_CD`)', delete='마감 전에는 다시 계산해 덮어쓴다. 마감 뒤에는 지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ym('BALANCE_YM', '잔액 연월', 'Balance Year Month', '', ck='PK, CK (YYYYMM 형식)'),
  cd('BALANCE_TYPE_CD', '잔액 종류 코드', 'Balance Type Code', ck='PK, CK (값 목록)', desc='법정 보고용이 아니라 회계용이다. 예치금을 다른 회사 상품에도 쓰게 되면 선불전자지급수단인지 다시 검토한다 (WC-58 A).'),
 ]),
 ('금액', [
  won('CLOSING_BALANCE_AMT', '월말 잔액', 'Closing Balance Amount', '월초 + 증가 − 감소 − 소멸 (CHECK). 원천 원장 합계와 같은지 월 마감 준비가 대조한다.', ck='CK (테이블 수준)'),
  won('OPENING_BALANCE_AMT', '월초 잔액', 'Opening Balance Amount', '앞 달 월말 잔액.'),
  won0('INCREASE_AMT', '증가 금액', 'Increase Amount', '입금·적립·출발한 운임.'),
  won0('DECREASE_AMT', '감소 금액', 'Decrease Amount', '사용·출금·취소·매출로 인식한 운임.'),
  won0('EXPIRED_AMT', '소멸 금액', 'Expired Amount', '적립금 유효기한 소멸. 다른 종류는 0.'),
  ts('CALCULATED_AT', '계산 일시', 'Calculated At', '', null='N'),
 ]),
 ],
 check=['`CLOSING_BALANCE_AMT = OPENING_BALANCE_AMT + INCREASE_AMT - DECREASE_AMT - EXPIRED_AMT`'])

# =========================================================== 18. 월 부가세 신고 집계
table(t='MONTHLY_VAT', ko='월 부가세 신고 집계', en='Settlement Monthly Value Added Tax',
 desc='귀속 월 × 과세 구분 × 증빙 구분 × 줄 구분 1행. 세무 담당에게 넘길 자료다 (WC-41 A). 매출 줄(매출세액)과 매입 줄(수입 매입, 국내 매입의 매입세액, WC-71 A)을 함께 둔다. 귀속 월은 증빙 발급일 기준이라 회계 매출과 다를 수 있다 (WC-43 A). 예: 2027-01 과세 카드전표 공급가액 330억 원 + 부가세 33억 원. '
      '110,000원 니트에 쿠폰 11,000원·구매 적립금 2,200원을 쓰면 과세 금액 96,800원(공급가액 88,000원).',
 basis='주문 OC-19 A·OC-26 A·OC-28 A, 결제 6-5 A, WC-41 A~WC-44 A, WC-61 A, WC-71 A', pk='복합 PK (`VAT_YM`, `TAXATION_TYPE_CD`, `VAT_EVIDENCE_TYPE_CD`, `VAT_LINE_KIND_CD`)', delete='마감 전에는 다시 계산해 덮어쓴다. 마감 뒤에는 지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ym('VAT_YM', '귀속 연월', 'Value Added Tax Year Month', '카드전표·현금영수증은 발급일(카드는 승인일), 세금계산서는 작성 일자, 증빙 없는 금액은 배송 완료일의 달, 무상 제공은 출발한 달 (부가가치세법 15조·17조 1항·36조 5항, WC-43 A). 최종 기준 [확인 필요: 세무].', ck='PK, CK (YYYYMM 형식)'),
  cd('TAXATION_TYPE_CD', '과세 구분 코드', 'Taxation Type Code', n=20, ck='PK, CK (값 목록), CK (테이블 수준)', desc='상품 `TAXATION_TYPE` 재사용, 값 목록 CK를 함께 고친다. 영세율은 없다(해외 판매 없음).'),
  cd('VAT_EVIDENCE_TYPE_CD', '증빙 구분 코드', 'VAT Evidence Type Code', n=20, ck='PK, CK (값 목록)', desc='한 주문을 나눠 냈으면 결제 수단별 금액 비율로 나눈다.'),
  cd('VAT_LINE_KIND_CD', '신고 줄 구분 코드', 'VAT Line Kind Code', ck='PK, CK (값 목록), CK (테이블 수준)', desc='일반 매출 / 임직원 할인 차액 (WC-44 A) / 무상 제공 (협찬·보상품, WC-61 A) / 수입 매입·국내 매입 (매입세액, 신고 합계 포함 Y, 과세 구분 과세, WC-71 A).'),
 ]),
 ('금액', [
  won('SUPPLY_AMT', '공급가액', 'Supply Amount', '취소·반품은 취소 증빙일의 달에 뺀다. 쿠폰·할인과 구매 적립금은 빼고 예치금은 넣는다 (시행령 61조, WC-42 A). 무상 제공 줄은 나간 물건의 시가에서 부가세를 나눈 값이다. 주문에 딸려 나간 사은품은 어느 줄에도 넣지 않는다 (부가가치세법 10조 5항 단서, WC-61 A) [확인 필요: 세무].'),
  won('VAT_AMT', '부가세', 'Value Added Tax Amount', '면세면 0 (CHECK).', ck='CK (테이블 수준)'),
  ('TRANSACTION_CNT', '건수', 'Transaction Count', 'INT', 'N', '0', 'CK (0 이상)', ''),
  won('OTHER_POINT_AMT', '기타 적립금 결제 금액', 'Other Point Payment Amount', '이 행 안의 리뷰·이벤트·보상 적립금 사용액(부가세 포함). 세무 판단이 바뀌면 이 금액만큼 고친다 (WC-42 A).'),
  yn('OTHER_POINT_TAXABLE_YN', '기타 적립금 과세 포함 여부', 'Other Point Taxable Yes or No', 'Y', '계산 때의 정책값 `OTHER_POINT_TAXABLE_YN` 사본 (WC-42 A).'),
  yn('INCLUDED_IN_TOTAL_YN', '신고 합계 포함 여부', 'Included in Total Yes or No', 'Y', '임직원 할인 차액 줄은 정책값 `EMPLOYEE_DISCOUNT_VAT_YN`, 무상 제공 줄은 `FREE_SUPPLY_VAT_YN`을 복사한다. 세무 확인 전에는 N (WC-44 A, WC-61 A).', ck='CK (Y/N), CK (테이블 수준)'),
  ts('CALCULATED_AT', '계산 일시', 'Calculated At', '', null='N'),
 ]),
 ],
 check=['`TAXATION_TYPE_CD <> \'TAX_EXEMPT\' OR VAT_AMT = 0`', '`VAT_LINE_KIND_CD NOT IN (\'SALES\', \'IMPORT_PURCHASE\', \'DOMESTIC_PURCHASE\') OR INCLUDED_IN_TOTAL_YN = \'Y\'` (일반 매출과 매입 줄은 늘 포함, WC-71 A)',
        '`VAT_LINE_KIND_CD NOT IN (\'IMPORT_PURCHASE\', \'DOMESTIC_PURCHASE\') OR TAXATION_TYPE_CD = \'TAXABLE\'` (매입 줄은 과세, WC-71 A)',
        '`(VAT_LINE_KIND_CD = \'IMPORT_PURCHASE\') = (VAT_EVIDENCE_TYPE_CD = \'IMPORT_TAX_INVOICE\')` (수입 매입은 수입세금계산서, WC-71 A)'])

# =========================================================== 19. 회계 전기 자료
table(t='JOURNAL_SUMMARY', ko='회계 전기 자료', en='Settlement Journal Summary',
 desc='전기 연월 × 계정 × 차변·대변 × 차원 1행. 회계 시스템에 넘기는 월 요약이고 엑셀·CSV로 내려받는다 (WC-22 A). 분개·원장은 두지 않는다 (WC-14 B). '
      '생산·소싱 매입 확정 원장(매입·차감·선급 상계, 발생 일시의 달)과 지급 완료 지급 건(지급·지연 이자, 지급 완료 일시의 달)도 계정별로 넣는다. 계정은 매입 원장 사건·지급 건 유형 공통코드 `ATTR1`(계정)·`ATTR2`(차대) (WC-72 A). 예: 2027-01 상품 매출(과세) 대변 41억 원, 지급수수료 차변 1억 원.',
 basis='WC-14 B, WC-22 A, WC-28 A, WC-40 A, WC-46 A, WC-48 A, WC-72 A', pk='대리 PK `JOURNAL_SUMMARY_ID` `AUTO_INCREMENT`. 업무 키는 함수 UK', delete='마감 취소 때 그 달 행을 지우고 다시 만든다. 회계에 넘긴 뒤에는 지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('JOURNAL_SUMMARY_ID', '회계 전기 자료 고유 식별 번호', 'Journal Summary Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('SETTLEMENT_CLOSING_ID', '월 정산 마감 식별 번호', 'Settlement Closing Identifier', P + 'MONTHLY_CLOSING', desc='전기 연월은 마감 행에서 읽는다. 가마감 때 만든다.'),
  cd('ACCOUNT_CD', '전기 계정 코드', 'Posting Account Code', ck='', desc='공통코드 그룹 `SETTLEMENT_ACCOUNT` 값. `ATTR`에 회계 시스템 계정 번호 [확인 필요: 회계].'),
  cd('DEBIT_CREDIT_CD', '차대 구분 코드', 'Debit Credit Code', n=10, desc=''),
 ]),
 ('금액', [
  won('JOURNAL_AMT', '전기 금액', 'Journal Amount', '0보다 큰 값만 행으로 만든다. 한 달의 차변 합계 = 대변 합계 (매일 검증).', ck='CK (1 이상)'),
  ('JOURNAL_DESC', '적요', 'Journal Description', 'VARCHAR(167)', 'Y', '', '', '예: "1월분 택배비 누락 조정".'),
 ]),
 ('차원', [
  cd('SALES_CHANNEL_CD', '판매 채널 코드', 'Sales Channel Code', 'Y', n=20, desc='매출·매출원가 계정만. 회원 `SALES_CHANNEL` 재사용, 값 목록 CK를 함께 고친다.'),
  fk('BRAND_ID', '브랜드 식별 번호', 'Brand Identifier', 'PRD_BRAND', 'Y', desc='매출·매출원가 계정만.'),
  cd('TAXATION_TYPE_CD', '과세 구분 코드', 'Taxation Type Code', 'Y', n=20, desc='매출 계정만. 상품 `TAXATION_TYPE` 재사용, 값 목록 CK를 함께 고친다.'),
  ym('ORIGINAL_YM', '원래 연월', 'Original Year Month', '마감 뒤 조정이면 원래 달 (WC-48 A). 아니면 NULL.', null='Y'),
 ]),
 ],
 idx=['UK `UK_SCM_SETTLEMENT_JOURNAL_SUMMARY_DIMENSION` ((`SETTLEMENT_CLOSING_ID`), (`ACCOUNT_CD`), (`DEBIT_CREDIT_CD`), (COALESCE(`SALES_CHANNEL_CD`, \'\')), (COALESCE(`BRAND_ID`, 0)), (COALESCE(`TAXATION_TYPE_CD`, \'\')), (COALESCE(`ORIGINAL_YM`, \'\'))) (함수 UK)',
      'IX `IX_SCM_SETTLEMENT_JOURNAL_SUMMARY_CLOSING_ID` (`SETTLEMENT_CLOSING_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_JOURNAL_SUMMARY_BRAND_ID` (`BRAND_ID`, FK)'])

TABLE_GROUPS = [
 ('매출·원가', [P + x for x in ('REVENUE_LEDGER', 'MONTHLY_REVENUE', 'SHIPPING_COST_ALLOCATION', 'SKU_MONTHLY_COST', 'ADJUSTMENT_LEDGER')]),
 ('대사', [P + x for x in ('EXTERNAL_FILE', 'EXTERNAL_FILE_LINE', 'PG_TRANSACTION', 'PG_PAYOUT', 'PG_FEE_CONTRACT', 'BANK_TRANSACTION', 'RECONCILIATION_RUN', 'RECONCILIATION_DIFFERENCE')]),
 ('지급', [P + x for x in ('AFFILIATE', 'AFFILIATE_PAYOUT')]),
 ('마감·보고', [P + x for x in ('MONTHLY_CLOSING', 'MONTHLY_BALANCE', 'MONTHLY_VAT', 'JOURNAL_SUMMARY')]),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
def _load(d):  # 재사용 그룹 값은 원래 도메인 단일 출처에서 읽는다 (값이 바뀌면 함께 바뀜)
    sp = importlib.util.spec_from_file_location(d + '_data_for_stl', os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', d, 'data.py'))
    m = importlib.util.module_from_spec(sp); sp.loader.exec_module(m); return m.CODES
_PAY, _PRD = _load('pay'), _load('prd')
_PM = [(a, b, c, d, i) for i, (a, b, c, d, *_x) in enumerate(_PAY['PAYMENT_METHOD_CD'], 1)]
_CC = [(a, b, c, d, i) for i, (a, b, c, d, *_x) in enumerate(_PAY['CARD_COMPANY_CD'], 1)]
_TT = [(a, b, c, d, i) for i, (a, b, c, d, *_x) in enumerate(_PRD['TAXATION_TYPE_CD'], 1)]
CODES = {
 'REVENUE_EVENT_CD': vals(
   ('RECOGNITION', '매출 인식', 'Recognition', '배송 완료 판정 (WC-18 B)'),
   ('RECOGNITION_REVERSAL', '배송 완료 되돌림', 'Recognition Reversal', '관리자 정정, 미수령 확정으로 배송 완료가 풀림. 다시 배송 완료되면 새 인식 행'),
   ('RETURN', '반품 차감', 'Return', '반품 완료. 생긴 달에 뺀다 (WC-21 A)'),
   ('CORRECTION', '정정', 'Correction', '매출 금액이 틀렸을 때 차이만큼 (선행 4, 반영 해석 1)'),
   ('RESHIP_COST', '재발송 운임', 'Reshipment Cost', '원래 줄이 마감된 달일 때만 (반영 해석 4)'),
   ('PICKUP_COST', '회수 운임', 'Pickup Cost', '교환·수선·반품 거절처럼 반품 차감 행이 없는 회수의 운임. 원래 주문 상품 줄을 가리킴 (WC-63 B)'),
   ('DELIVERY_FEE', '배송비', 'Delivery Fee', '고객이 낸 배송비 − 배송비 할인. 그 주문의 첫 배송 완료 때 전액. 환불하면 음수 (WC-62 A)'),
   ('CLAIM_FEE', '클레임 비용 수입', 'Claim Fee', '고객 부담 반품·교환 배송비, 수선비. 클레임 완료 때 (WC-62 A)')),
 'SALES_CHANNEL_CD': vals(('PC', 'PC', 'PC', ''), ('MOBILE_WEB', '모바일 웹', 'Mobile Web', ''), ('APP', '앱', 'App', '')),
 'TAXATION_TYPE_CD': _TT,
 'FREIGHT_TARGET_CD': vals(('ORDER_ITEM', '주문 출고', 'Order Item', '매출을 인식한 줄에 붙임'), ('RESHIP', '재발송', 'Reshipment', '원래 주문 상품 줄에 원인과 함께'), ('NON_ORDER', '비주문 출고', 'Non Order', '협찬·샘플·보상품. 비용 계정으로'), ('PICKUP', '회수', 'Pickup', '반품·교환·수선 회수 운송장. 원래 주문 상품 줄에 (WC-63 B)')),
 'RESHIP_CAUSE_CD': vals(
   ('EXCHANGE', '교환', 'Exchange', '배송 `EXCHANGE_RESHIPMENT`'), ('ACCIDENT', '배송 사고', 'Accident', '배송 `ACCIDENT_RESHIPMENT`'), ('RETURNED', '반송', 'Returned', '배송 `COURIER_RETURN_RESHIPMENT`'),
   ('MISSING', '출고 누락', 'Missing', '배송 `MISSING_ITEM_RESHIPMENT`'), ('REPAIR', '수선', 'Repair', '배송 `REPAIR_RESHIPMENT`')),
 'ADJUSTMENT_TYPE_CD': vals(
   ('CHARGEBACK_LOSS', '차지백 손실', 'Chargeback Loss', '결제 차지백 인용 (결제 9-3 A). 매출 차감으로 세지 않음 (WC-28 A)'),
   ('REFUND_OVERPAYMENT_LOSS', '과다 환불 손실', 'Refund Overpayment Loss', '회수 포기 확정 (결제 5-7 A)'),
   ('LOSS_RECOVERY', '손실 회수', 'Loss Recovery', '처음 손실 행 필수, 음수'),
   ('COURIER_COMPENSATION', '택배사 배상', 'Courier Compensation', '배상 받은 금액, 음수. 운임 비용과 따로 본다 (WC-33 A). 금액 = 사고 행 받은 금액 누계 − 이 원장에 이미 넣은 합계, 줄면 반대 행 (WC-65 A)'),
   ('AFFILIATE_CARRYOVER_LOSS', '제휴 이월 손실', 'Affiliate Carryover Loss', '계약 종료 때 남은 마이너스 수수료 (WC-55 A)'),
   ('INVENTORY_VALUATION', '재고 평가 차이', 'Inventory Valuation Difference', '재고 마감 수정, 사업연도 총평균과의 연말 차이 (WC-45 A, WC-48 A)'),
   ('CLOSED_MONTH_ADJUSTMENT', '마감 뒤 조정', 'Closed Month Adjustment', '지난 달에 빠진 비용 등. 원래 달 필수 (WC-48 A)'),
   ('OTHER', '기타', 'Other', ''),
   ('LATE_LANDED_COST', '늦은 부대비', 'Late Landed Cost', '입고 원가 확정 뒤 온 부대비 청구. 키 `LANDED_COST:{부대비 청구 ID}`, 금액 = 청구 원화 − 임시 확정 때 그 유형 배분 합계(음수 가능), 청구를 받은 달, 계정 매출원가. 확정된 달의 월 원가는 다시 계산하지 않음 (WC-68 A, 생산·소싱 WC-238 A)'),
   ('FOREIGN_EXCHANGE_DIFFERENCE', '환차손익', 'Foreign Exchange Difference', '외화 지급 건이 계좌 대사로 지급 완료되는 달에 1행. 키 `FX:{지급 건 ID}`, 금액 = 지급 원화 − 그 지급 건을 가리키는 매입 원장 행 원화 합계(+ 손실, − 이익), 계정 외환차손·외환차익. 승인 없이 자동 (WC-69 A)'),
   ('BULK_SALE', '창고 일괄 매각', 'Warehouse Bulk Sale', '창고 처분 작업의 일괄 매각 1건 = 1행. 키 `BULK_SALE:{처분 작업 ID}`, 금액 = −공급가액(수익), 장부가 금액 필수, 계정 처분 매출, 인도일(반출 일자)의 달, 창고 처분 승인이 근거라 정산 승인 없이 자동 (WC-269 A, WC-270 A, 창고 WC-181 A·WC-200 A)')),
 'EXTERNAL_FILE_TYPE_CD': vals(
   ('PG_SETTLEMENT', 'PG 정산', 'PG Settlement', '매일'), ('COURIER_BILL', '택배 청구서', 'Courier Bill', '월'), ('NOTIFICATION_BILL', '알림 업체 청구서', 'Notification Bill', '월'),
   ('EASY_PAY_PROMOTION_BILL', '외부 적립 청구서', 'Easy Pay Promotion Bill', '간편결제사, 월 (결제 10-3 B)'), ('BANK_STATEMENT', '은행 거래 내역', 'Bank Statement', '업체 NULL')),
 'EXTERNAL_FILE_STATUS_CD': vals(('RECEIVED', '받음', 'Received', ''), ('LOADED', '적재 완료', 'Loaded', ''), ('FAILED', '적재 실패', 'Failed', ''), ('SUPERSEDED', '대체됨', 'Superseded', '다음 차수로 바뀜')),
 'COLLECTION_ROUTE_CD': vals(('ADMIN_UPLOAD', '관리자 업로드', 'Administrator Upload', '파일 행과 올린 관리자 필수'), ('AUTO_COLLECT', '자동 수집', 'Automatic Collection', '배치가 업체·은행 연동으로 받음')),
 'FILE_LINE_KIND_CD': vals(
   ('FREIGHT', '운임', 'Freight', '송장 1장 (WC-30 A)'), ('COMPENSATION_OFFSET', '배상 상계', 'Compensation Offset', '음수 (WC-33 A)'), ('NOTIFICATION_CHANNEL', '알림 채널 합계', 'Notification Channel Total', '채널별 건수·금액 (WC-34 A)'),
   ('PROMOTION', '외부 적립 합계', 'Promotion Total', '행사별 (결제 10-3 B)'), ('OTHER', '기타', 'Other', '기본료 등')),
 'MATCH_STATUS_CD': vals(('UNMATCHED', '안 맞춤', 'Unmatched', ''), ('MATCHED', '맞음', 'Matched', ''), ('DIFFERENT', '다름', 'Different', '대상은 찾았으나 값이 다름'), ('EXCLUDED', '대상 아님', 'Excluded', '대사하지 않는 줄·계좌 간 이체')),
 'PG_TRANSACTION_TYPE_CD': vals(('APPROVAL', '승인', 'Approval', ''), ('CANCEL', '취소', 'Cancel', '부분 취소마다 1행')),
 'PAYMENT_METHOD_CD': _PM,
 'CARD_COMPANY_CD': _CC,
 'ESCROW_PAYOUT_STATUS_CD': vals(('HELD', '예치 중', 'Held', '구매 확정 전'), ('PAYABLE', '지급 대기', 'Payable', '구매 확정 등록됨'), ('PAID', '지급됨', 'Paid', '')),
 'PG_PAYOUT_STATUS_CD': vals(('EXPECTED', '입금 전', 'Expected', ''), ('MATCHED', '입금 일치', 'Matched', ''), ('MISMATCHED', '금액 다름', 'Mismatched', '차이 건 생성')),
 'BANK_DIRECTION_CD': vals(('DEPOSIT', '입금', 'Deposit', ''), ('WITHDRAWAL', '출금', 'Withdrawal', '')),
 'BANK_MATCH_TARGET_CD': vals(
   ('PG_PAYOUT', 'PG 지급', 'PG Payout', 'PG 지급 합계'), ('DEPOSIT_WITHDRAWAL', '예치금 출금', 'Deposit Withdrawal', '결제 예치금 출금 요청'), ('REFUND_TRANSFER', '계좌 송금 환불', 'Refund Transfer', '결제 취소 (환불 방법 계좌 송금)'),
   ('AFFILIATE_PAYOUT', '제휴 지급', 'Affiliate Payout', '제휴 지급 대장'), ('VENDOR_BILL', '업체 대금', 'Vendor Bill', '택배·알림·외부 적립 청구'), ('SUPPLIER_PAYMENT', '생산 협력사 대금', 'Supplier Payment', '생산·소싱 지급 건. 이체 참조 번호 = 지급 번호로 맞추고 승인된 지급 건이고 금액이 지급 원화와 같으면 지급 완료, 아니면 차이 건 (WC-39 A, WC-70 A, WC-268 A)'),
   ('COMPANY_TRANSFER', '회사 계좌 간 이체', 'Company Transfer', ''),
   ('COURIER_COMPENSATION', '택배사 배상', 'Courier Compensation', '택배사가 보낸 배상 입금. 맞춘 테이블은 출고 또는 회수 사고, 맞춘 행은 사고 ID (WC-66 A). 우리가 낸 업체 대금과 나눈다'), ('OTHER', '기타', 'Other', '세금, 이자 등')),
 'RECONCILIATION_KIND_CD': vals(
   ('PG_FEE', 'PG 정산·수수료', 'PG Fee', '건별 (WC-25 C, WC-35 A)'), ('PG_DEPOSIT', 'PG 입금', 'PG Deposit', '지급 합계 ↔ 회사 계좌'), ('ESCROW_PAYOUT', '결제대금예치 지급', 'Escrow Payout', 'WC-29 A'),
   ('BANK_WITHDRAWAL', '회사 계좌 출금', 'Bank Withdrawal', '예치금 출금·송금 환불·제휴 지급 (WC-37 B)'), ('COURIER_BILL', '택배 청구', 'Courier Bill', '운송장 단위 + 배상 상계 (WC-30 A, WC-33 A)'),
   ('NOTIFICATION_BILL', '알림 청구', 'Notification Bill', '채널 건수 (WC-34 A)'), ('EASY_PAY_PROMOTION', '외부 적립 청구', 'Easy Pay Promotion', ''), ('STATISTICS', '통계 순매출', 'Statistics', '월 (WC-23 A)')),
 'SETTLEMENT_RUN_STATUS_CD': vals(('RUNNING', '실행 중', 'Running', ''), ('COMPLETED', '완료', 'Completed', '차이가 있어도 끝까지 돌면 완료'), ('FAILED', '실패', 'Failed', '')),
 'DIFFERENCE_TYPE_CD': vals(
   ('AMOUNT_MISMATCH', '금액 다름', 'Amount Mismatch', ''), ('FEE_MISMATCH', '수수료 다름', 'Fee Mismatch', '계약 수수료와 다름 (WC-35 A)'), ('FEE_CONTRACT_MISSING', '수수료 계약 없음', 'Fee Contract Missing', ''),
   ('BOX_SIZE_MISMATCH', '박스 규격 다름', 'Box Size Mismatch', 'WC-30 A'), ('COUNT_MISMATCH', '건수 다름', 'Count Mismatch', '알림 채널 건수가 정책값 비율을 넘음 (WC-34 A)'),
   ('ONLY_COUNTERPART', '상대에만 있음', 'Only Counterpart', ''), ('ONLY_OURS', '우리에만 있음', 'Only Ours', '완료로 적힌 이체가 계좌에 없는 것 포함'),
   ('COMPENSATION_MISMATCH', '배상 상계 다름', 'Compensation Mismatch', 'WC-33 A. 사고에 맞춰진 합계가 승인 배상액을 넘거나, 이미 종결된 사고에 새로 맞춰진 줄 (WC-64 A)'), ('ESCROW_OVERDUE', '예치 지급 지연', 'Escrow Overdue', 'WC-29 A'), ('UNIDENTIFIED_WITHDRAWAL', '주인 없는 출금', 'Unidentified Withdrawal', 'WC-37 B'),
   ('STAT_NOT_DELIVERED', '통계: 배송 완료 전', 'Statistics Not Delivered', '이 달 결제, 아직 매출 인식 전'), ('STAT_PRIOR_PAYMENT', '통계: 지난 달 결제분', 'Statistics Prior Payment', '지난 달 결제, 이 달 인식'),
   ('STAT_POINT_USED', '통계: 적립금 사용', 'Statistics Point Used', '정산만 뺌 (WC-20 A)'), ('STAT_RETURN_TIMING', '통계: 반품 반영일', 'Statistics Return Timing', ''), ('STAT_OTHER', '통계: 기타', 'Statistics Other', '과세 구분, 배송비 등'),
   ('STAT_UNEXPLAINED', '통계: 설명 안 되는 차이', 'Statistics Unexplained', '남은 금액. 처리 대상 (WC-23 A)')),
 'DIFFERENCE_STATUS_CD': vals(('OPEN', '미처리', 'Open', ''), ('IN_PROGRESS', '처리 중', 'In Progress', '업체에 확인 중 등'), ('RESOLVED', '해결', 'Resolved', '방법·담당·일시 필수'), ('EXPLAINED', '설명됨', 'Explained', '통계 대사 항목 (처리할 것 없음)')),
 'DIFFERENCE_RESOLUTION_CD': vals(
   ('OUR_RECORD_FIXED', '우리 기록 고침', 'Our Record Fixed', ''), ('COUNTERPART_CORRECTED', '상대가 고침', 'Counterpart Corrected', '정정 청구·재입금'), ('LOSS_POSTED', '손실·조정 처리', 'Loss Posted', '손실·조정 원장 행 생성'),
   ('ACCEPTED', '차이 인정', 'Accepted', '청구가 맞음, 소액'), ('NEXT_PERIOD_MATCHED', '다음 기간에 맞음', 'Next Period Matched', '하루 늦은 입금 등')),
 'AFFILIATE_KIND_CD': vals(('CREATOR', '크리에이터', 'Creator', ''), ('PARTNER_SITE', '제휴 사이트', 'Partner Site', '')),
 'AFFILIATE_TYPE_CD': vals(('INDIVIDUAL', '개인', 'Individual', '사업자등록 없음. 원천징수·지급명세서'), ('SOLE_PROPRIETOR', '개인사업자', 'Sole Proprietor', '세금계산서'), ('CORPORATION', '법인', 'Corporation', '세금계산서')),
 'AFFILIATE_STATUS_CD': vals(('ACTIVE', '활동', 'Active', ''), ('SUSPENDED', '중지', 'Suspended', '새 주문에 붙이지 않음'), ('ENDED', '종료', 'Ended', '계약 종료 일자 필수')),
 'AFFILIATE_PAYOUT_STATUS_CD': vals(
   ('CALCULATED', '계산됨', 'Calculated', ''), ('REQUESTED', '승인 요청', 'Requested', '재무 담당'), ('APPROVED', '승인', 'Approved', '재무 승인자'), ('TRANSFERRING', '송금 중', 'Transferring', '은행에 보냄, 결과 대기'),
   ('PAID', '지급 완료', 'Paid', ''), ('CARRIED_OVER', '이월', 'Carried Over', '지급 대상 0원 (WC-55 A)')),
 'SETTLEMENT_CLOSING_STATUS_CD': vals(('OPEN', '미마감', 'Open', ''), ('PRE_CLOSED', '가마감', 'Pre Closed', '집계 완료, 확인 중'), ('CLOSED', '마감', 'Closed', '회계 전달 전에만 취소'), ('FINALIZED', '결산 확정', 'Finalized', '되돌리지 않음 (WC-47 A)')),
 'BALANCE_TYPE_CD': vals(('DEPOSIT', '예치금', 'Deposit', ''), ('POINT_CONFIRMED', '적립금 확정', 'Confirmed Point', ''), ('POINT_EXPECTED', '적립금 예정', 'Expected Point', ''), ('UNRECOGNIZED_FREIGHT', '미인식 운임', 'Unrecognized Freight', '출발했지만 배송 완료 전이거나, 회수했지만 클레임 완료 전 (WC-46 A, WC-63 B)')),
 'VAT_EVIDENCE_TYPE_CD': vals(('CARD_SLIP', '카드전표', 'Card Slip', '승인일'), ('CASH_RECEIPT', '현금영수증', 'Cash Receipt', '발급일'), ('TAX_INVOICE', '세금계산서', 'Tax Invoice', '작성 일자'), ('NONE', '증빙 없음', 'None', '예치금 등, 배송 완료일'),
   ('IMPORT_TAX_INVOICE', '수입세금계산서', 'Import Tax Invoice', '세관장이 발급, 수입 신고 수리 일자 (WC-71 A)')),
 'VAT_LINE_KIND_CD': vals(('SALES', '일반 매출', 'Sales', ''), ('EMPLOYEE_DISCOUNT', '임직원 할인 차액', 'Employee Discount', '시가 − 판매가 (부가가치세법 10조 4항·29조 4항, [확인 필요: 세무])'),
   ('FREE_SUPPLY', '무상 제공', 'Free Supply', '협찬·보상품의 시가 (부가가치세법 10조 5항, WC-61 A, [확인 필요: 세무])'),
   ('IMPORT_PURCHASE', '수입 매입', 'Import Purchase', '매입세액. 생산·소싱 선적 행의 수입 부가세·수입세금계산서, 수입 신고 수리 일자의 달 (WC-71 A, 생산·소싱 WC-234 A, [확인 필요: 세무])'),
   ('DOMESTIC_PURCHASE', '국내 매입', 'Domestic Purchase', '매입세액. 생산·소싱 지급 건의 세금계산서 공급가액·세액, 작성 일자의 달 (WC-71 A, 생산·소싱 WC-245 A, [확인 필요: 세무])')),
 'DEBIT_CREDIT_CD': vals(('DEBIT', '차변', 'Debit', ''), ('CREDIT', '대변', 'Credit', '')),
}
CODE_PHASE = {}
# 2026-12-12 정산 넘김 받기(WC-59~WC-63)로 더한 값. 기존 번호를 지키려고 stl/cmm.py가 보유 사유 값 다음에 이 순서로 번호를 매긴다
LATE_VALS = [('REVENUE_EVENT', 'PICKUP_COST'), ('FREIGHT_TARGET', 'PICKUP'), ('VAT_LINE_KIND', 'FREE_SUPPLY'), ('SETTLEMENT_ACCOUNT', 'SALES_PROMOTION_EXPENSE'), ('SETTLEMENT_ACCOUNT', 'REPAIR_EXPENSE'), ('SETTLEMENT_POLICY', 'FREE_SUPPLY_VAT_YN'),
             ('BANK_MATCH_TARGET', 'COURIER_COMPENSATION'),  # 이 1개는 2026-12-12 배송 사고 넘김 받기 WC-66 A
             ('ADJUSTMENT_TYPE', 'LATE_LANDED_COST'), ('ADJUSTMENT_TYPE', 'FOREIGN_EXCHANGE_DIFFERENCE'), ('VAT_EVIDENCE_TYPE', 'IMPORT_TAX_INVOICE'), ('VAT_LINE_KIND', 'IMPORT_PURCHASE'), ('VAT_LINE_KIND', 'DOMESTIC_PURCHASE')]
LATE_VALS += [('SETTLEMENT_ACCOUNT', c) for c in ('ACCOUNTS_PAYABLE', 'PREPAYMENT', 'BANK_DEPOSIT', 'INTEREST_EXPENSE', 'FOREIGN_EXCHANGE_LOSS', 'FOREIGN_EXCHANGE_GAIN', 'VAT_RECEIVABLE')]  # 2026-12-12 생산·소싱 넘김 받기 WC-68 A~WC-72 A
LATE_VALS += [('ADJUSTMENT_TYPE', 'BULK_SALE'), ('SETTLEMENT_ACCOUNT', 'BULK_SALE_SALES')]  # 2026-12-13 정산 넘김 정리 WC-269 A·WC-270 A
REUSE = {'SALES_CHANNEL_CD': ('MBR', 'SALES_CHANNEL'), 'PAYMENT_METHOD_CD': ('MBR', 'PAYMENT_METHOD'), 'CARD_COMPANY_CD': ('MBR', 'CARD_COMPANY'), 'TAXATION_TYPE_CD': ('PRD', 'TAXATION_TYPE')}
PII_NEW = vals(('AFFILIATE_CONTRACT', '제휴 계약 정보', 'Affiliate Contract', '제휴처 행의 계좌번호·연락처. 기산은 마지막 지급·이월 정리 확인일, 기간 0일 (WC-56 A)'),
               ('AFFILIATE_TAX_RECORD', '제휴 원천징수 기록', 'Affiliate Tax Record', '분리 보관한 이름·주민등록번호. 신고 기한 + 60개월 (국세기본법 85조의3 2항, WC-56 A). 기산 [확인 필요: 세무]'))

# 컬럼 CHECK가 없는 공통코드 그룹 (관리자 화면에서 값을 더한다). 값은 모두 [제안]
EXTRA_GROUPS = [
 ('SETTLEMENT_ACCOUNT', '전기 계정', 'Settlement Account', 'WC-22 A, WC-32 A, WC-59 A',
  '회계 전기 자료·손실·조정 원장·운임 배분의 `ACCOUNT_CD`. `ATTR1` 회계 시스템 계정 번호 [확인 필요: 회계], `ATTR2` 보통 차대 구분. 값은 [제안]',
  vals(('PRODUCT_SALES', '상품 매출', 'Product Sales', '대변'), ('DELIVERY_FEE_SALES', '배송비 매출', 'Delivery Fee Sales', '대변'), ('VAT_PAYABLE', '부가세 예수금', 'VAT Payable', '대변'), ('COST_OF_GOODS_SOLD', '매출원가', 'Cost of Goods Sold', '차변'),
       ('INVENTORY', '재고자산', 'Inventory', '차변'), ('FREIGHT_EXPENSE', '운반비', 'Freight Expense', '차변. 출고·회수 운임, 포장재, 기타 비주문 출고 (WC-59 A, WC-63 B)'), ('PAYMENT_FEE', '지급수수료 (PG)', 'Payment Fee', '차변'), ('NOTIFICATION_EXPENSE', '통신비 (알림)', 'Notification Expense', '차변'),
       ('AFFILIATE_COMMISSION', '제휴 수수료', 'Affiliate Commission', '차변'), ('ADVERTISING_EXPENSE', '광고선전비', 'Advertising Expense', '차변. 협찬 물건값과 출고 운임 (배송 DC-206 A)'), ('SAMPLE_EXPENSE', '견본비', 'Sample Expense', '차변. 임직원 샘플 물건값과 출고 운임 (배송 DC-206 A)'),
       ('CUSTOMER_COMPENSATION', '고객 보상비', 'Customer Compensation', '차변. 보상품 물건값과 출고 운임 (배송 DC-206 A)'),
       ('SALES_PROMOTION_EXPENSE', '판매촉진비', 'Sales Promotion Expense', '차변. 주문에 딸려 나간 사은품 (WC-59 A)'), ('REPAIR_EXPENSE', '수선비', 'Repair Expense', '차변. 수선에 쓴 부자재 (WC-59 A)'), ('LOSS', '잡손실·대손', 'Loss', '차변. 차지백·과다 환불, 재고·사은품·운영자재 폐기와 실사 부족 (WC-59 A)'), ('COMPENSATION_INCOME', '배상 수익', 'Compensation Income', '대변. 택배사 배상'),
       ('DEPOSIT_LIABILITY', '예치금 부채', 'Deposit Liability', '대변'), ('POINT_LIABILITY', '적립금 부채', 'Point Liability', '대변'), ('WITHHOLDING_TAX_PAYABLE', '원천세 예수금', 'Withholding Tax Payable', '대변'), ('RECEIVABLE', '미수금 (PG)', 'Receivable', '차변'),
       ('ACCOUNTS_PAYABLE', '외상매입금', 'Accounts Payable', '대변. 생산·소싱 매입 확정 (WC-72 A)'), ('PREPAYMENT', '선급금', 'Prepayment', '차변. 선급 지급, 선급 상계 때 대변 (WC-72 A)'),
       ('BANK_DEPOSIT', '보통예금', 'Bank Deposit', '대변. 협력사 지급 (WC-72 A)'), ('INTEREST_EXPENSE', '이자비용', 'Interest Expense', '차변. 하도급 지연 이자 (WC-72 A)'),
       ('FOREIGN_EXCHANGE_LOSS', '외환차손', 'Foreign Exchange Loss', '차변. 환차손 (WC-69 A)'), ('FOREIGN_EXCHANGE_GAIN', '외환차익', 'Foreign Exchange Gain', '대변. 환차익 (WC-69 A)'),
       ('VAT_RECEIVABLE', '부가세 대급금', 'VAT Receivable', '차변. 매입세액 (WC-72 A)'),
       ('BULK_SALE_SALES', '처분 매출', 'Bulk Sale Sales', '대변. 창고 일괄 매각의 공급가액, 장부가는 매출원가로. 상품 매출과 나눠 일반 판매 통계·순매출에 넣지 않음 [확인 필요: 회계] (WC-269 A)'))),
 ('COMPANY_BANK_ACCOUNT', '회사 계좌', 'Company Bank Account', 'WC-36 A',
  '회사 계좌 거래 내역 `COMPANY_ACCOUNT_CD`. `ATTR1` 은행 코드, `ATTR2` 마스킹 계좌번호, `ATTR3` 용도. 전체 계좌번호는 두지 않는다. 값은 [제안]',
  vals(('OPERATING', '운영 계좌', 'Operating Account', 'PG 입금, 업체 대금'), ('REFUND', '환불·출금 계좌', 'Refund Account', '예치금 출금, 계좌 송금 환불, 제휴 지급'))),
]

# 정산 정책값 (공통코드 정책 그룹 `SETTLEMENT_POLICY`, CM-15 A·CM-17 A). (코드, 한글, 영문, 값, 단위, 근거, 설명). 값 ''는 [미정] (CM-26 A). 단위 ''이고 값 Y/N이면 형식 YN
POLICY = [
 ('ESCROW_PAYOUT_DUE_DAYS', '결제대금예치 지급 확인 일수', 'Escrow Payout Due Days', '7', 'DAY', 'WC-29 A', '구매 확정 등록 뒤 이 일수가 지나도 지급이 없으면 차이 건. 내부 처리 목표이고 줄 돈을 늦출 근거가 아니다 (기준값-4차 A) [확인 필요: PG 계약]'),
 ('NOTIFICATION_COUNT_DIFF_RT', '알림 청구 건수 차이 허용 비율', 'Notification Count Difference Rate', '1', 'PERCENT', 'WC-34 A', '이 비율을 넘으면 차이 건. 경고 기준일 뿐이고 이하인 차이도 정상으로 처리하지 않고 건수를 남긴다 (기준값-4차 A)'),
 ('BANK_MATCH_WAIT_DAYS', '계좌 대사 대기 일수', 'Bank Match Wait Days', '3', 'DAY', 'WC-37 B', '완료로 적힌 이체가 이 일수 안에 계좌에 없으면 차이 건. 내부 처리 목표이고 줄 돈을 늦출 근거가 아니다 (기준값-4차 A)'),
 ('OTHER_POINT_TAXABLE_YN', '기타 적립금 과세 포함 여부', 'Other Point Taxable', 'Y', '', 'WC-42 A', 'Y면 리뷰·이벤트·보상 적립금 사용액을 과세 금액에 넣는다. 세무 확인 뒤 바꾸면 그 뒤 마감하는 달부터 [확인 필요: 세무]'),
 ('EMPLOYEE_DISCOUNT_VAT_YN', '임직원 할인 차액 과세 포함 여부', 'Employee Discount VAT', 'N', '', 'WC-44 A', 'N이면 차액을 줄로만 보이고 합계에 넣지 않는다. 실제 운영 전에 세무 확인을 마친다 [확인 필요: 세무]'),
 ('FREE_SUPPLY_VAT_YN', '무상 제공 과세 포함 여부', 'Free Supply VAT', 'N', '', 'WC-61 A', 'N이면 협찬·보상품의 시가를 줄로만 보이고 합계에 넣지 않는다. 실제 운영 전에 세무 확인을 마친다 [확인 필요: 세무]'),
 ('WITHHOLDING_INCOME_TAX_RT', '사업소득 원천징수 세율', 'Withholding Income Tax Rate', '3', 'PERCENT', 'WC-54 A', '소득세법 129조 1항 3호 [예]'),
 ('LOCAL_INCOME_TAX_RT', '지방소득세 비율', 'Local Income Tax Rate', '10', 'PERCENT', 'WC-54 A', '소득세의 10% [확인 필요: 세무]'),
 ('LEDGER_RETENTION_PERIOD', '정산 장부 보관 기간', 'Settlement Ledger Retention Period', '120', 'MONTH', 'WC-49 A', '결산 확정 일시 뒤 (상법 33조 10년) [예]'),
 ('RECONCILIATION_RETENTION_PERIOD', '정산 대사 자료 보관 기간', 'Settlement Reconciliation Retention Period', '60', 'MONTH', 'WC-49 A', '신고 기한 뒤 (국세기본법 85조의3 2항 5년) [예]'),
]
import os as _po, sys as _ps; _ps.path.insert(0, _po.path.join(_po.path.dirname(_po.path.abspath(__file__)), '..', 'util')); import policy_range as _PR4  # 허용 범위 (기준값-4차 A)
POLICY = [r[:6] + ((r[6] + (_PR4.note('SETTLEMENT_POLICY', r[0]) if ('SETTLEMENT_POLICY', r[0]) in _PR4.RANGE else '')),) + r[7:] for r in POLICY]

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '19개 모두 후보 (모두 4차, WC-15 A·차수-2 A, 이름 규칙은 WC-16 A). `SCM_SETTLEMENT_SKU_MONTHLY_COST`는 사은품·운영자재도 담게 됐지만(WC-60 A) 이름은 그대로 두었다.', '테이블 19개'),
 ('회계 확인', '매출 인식 시점·적립금 차감(WC-18 B, WC-20 A), 전기 계정 목록(WC-22 A), 손실·배상 계정(WC-28 A, WC-33 A), 창고 일괄 매각의 처분 매출 계정(WC-269 A), 판매촉진비·수선비와 비주문 물건값 계정(WC-59 A, 배송 DC-206 A), 계좌 거래 내역이 장부인지 전표류인지(WC-49 A) [확인 필요: 회계].', '`SETTLEMENT_ACCOUNT`, 보유 기간'),
 ('세무 확인', '공급 시기(WC-43 A), 신고서 칸 구성(WC-41 A), 기타 적립금(WC-42 A), 임직원 할인 차액(WC-44 A, 운영 전 필수), 사은품·협찬·보상품(WC-61 A, 운영 전 필수), 신고한 재고 평가 방법(WC-45 A), 크리에이터 소득 구분과 세율·끝전(WC-54 A), 보관 기산(WC-56 A) [확인 필요: 세무].', '`SCM_SETTLEMENT_MONTHLY_VAT`, `SCM_SETTLEMENT_AFFILIATE_PAYOUT`'),
 ('법무 확인', '크리에이터 주민등록번호를 저장할 법령 근거 조문 [확인 필요: 법무] (WC-53 A).', '`RESIDENT_REGISTRATION_NUMBER_ENC`'),
 ('외부 계약', 'PG 정산 파일 형식·수수료율·예치 지급일(WC-25 C, WC-29 A, WC-35 A), 택배 청구서 상계 줄 키(WC-33 A), 알림 과금 기준(WC-34 A), 은행 거래 수집·합계 이체(WC-36 A, WC-37 B, WC-52 A), 제휴 수수료 대상 금액(WC-38 A) [확인 필요].', '대사 테이블, 제휴'),
 ('정책값', '`SETTLEMENT_POLICY` 10개 중 3개가 [미정] (CM-26 A).', '`SETTLEMENT_POLICY`'),
 ('입고 단가 [닫힘]', '2026-12-20 닫음: 생산·소싱 입고 원가의 확정 단가에서 받고, 없으면 결산 확정을 막는다 (WC-67 A). 원래 내용: '
  '원가 칸은 생산·소싱의 확정 매입 단가가 생긴 뒤 채운다 (WC-45 A, WC-46 A). 사은품·운영자재 단가도 같다 (WC-60 A).', '`SCM_SETTLEMENT_SKU_MONTHLY_COST`'),
 ('다른 도메인 반영 [닫힘]', '2026-12-20 닫음: 넘긴 일이 모두 반영됐다: 결제 PYC-212~PYC-214, 주문 OC-360, 배송 DC-206, 재고 IC-528, 관리자 AD-32~AD-33, 배치 BT-49~BT-50, 시스템 SY-62~SY-63, 회원 C-289, 생산·소싱 WC-236 A~WC-245 A.', '정책명세 넘김 사항'),
 ('4차 DDL', '모두 4차라 1차 DDL에 없다. DDL 대응 파일은 4차 구현 때 만든다 (WC-15 A, 차수-2 A).', '구현 4차'),
]

PHASE = {t['t']: '4차' for t in T}  # 차수-2 A
PHASE_COL = {}
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase4.py'), encoding='utf-8').read(), 'phase4.py', 'exec'))  # 4차 확정 (2026-12-25)
