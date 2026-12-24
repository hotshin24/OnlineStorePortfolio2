# 4차 70개 재설계 초안의 변경 목록 (10번 세션). 설계 원본(tools/pdfgen)은 읽기만 한다. 모두 초안이고 확정된 것이 아니다.
# add 튜플: (물리명, 한글 논리명, 타입, NULL, 기본값, 제약, 필요한 이유)
S = {}
def T(n, dom, drop=(), add=(), prob=(), chk=(), idx=(), q=(), mod=(), note=''):
    assert n not in S, n
    S[n] = dict(dom=dom, drop=list(drop), add=list(add), prob=list(prob), chk=list(chk), idx=list(idx), q=list(q), mod=dict(mod), note=note)
Q = lambda n, k, why, null='N', d='0', c='CK (>= 0)': (n, k, 'INT', null, d if null == 'N' else '', c, why)
A = lambda n, k, why, null='N', d='0', c='': (n, k, 'DECIMAL(15,0)', null, d if null == 'N' else '', c, why)
D = lambda n, k, why, null='Y', c='': (n, k, 'DATE', null, '', c, why)
TS = lambda n, k, why, null='Y', c='': (n, k, 'DATETIME(6)', null, '', c, why)
ADM = lambda n, k, why, null='Y', c='': (n, k, 'BIGINT', null, '', 'FK → `SYS_ADMIN_USER`' + (', ' + c if c else ''), why)
CD = lambda n, k, why, null='N', d='', c='CK (값 목록)': (n, k, 'VARCHAR(30)', null, d, c, why)
CN = lambda n, k, why, null='Y', l=334, c='': (n, k, f'VARCHAR({l})', null, '', c, why)
FK = lambda n, k, t, why, null='Y', c='': (n, k, 'BIGINT', null, '', f'FK → `{t}`' + (', ' + c if c else ''), why)
RV = ('ROW_VER', '행 버전', 'BIGINT', 'N', '0', 'CK (>= 0)', '두 관리자가 함께 고칠 때 앞 사람 값이 사라지지 않게')

# ───────── 운영자재
O = '운영자재'
T('SCM_SUPPLY_ITEM', O, add=[RV], prob=['관리자가 고치는 마스터인데 행 버전이 없다. 2차 초안 기준 사은품 품목은 행 버전을 더했다'])
T('INV_SUPPLY_STOCK', O, q=['IC-601'], add=[
  ('ORDER_LOT_QTY', '1회 구매 수량', 'INT', 'Y', '', 'CK (>= 1)', '리오더 기준에 닿았을 때 얼마나 살지. 지금은 언제 살지만 있다'),
  FK('WAREHOUSE_LOCATION_ID', '대표 로케이션 식별 번호', 'SCM_WAREHOUSE_LOCATION', '하루 포장재 차감이 어느 선반에서 빠질지. 지금은 선반을 고를 근거가 없다'),
  Q('RECENT_30_DAY_USE_QTY', '최근 30일 사용 수량 (캐시)', '며칠 치가 남았는지, 리오더 기준이 맞는지'),
  TS('STOCK_QUANTITY_CHANGED_AT', '재고 수량 변경 일시', '재고 대사가 바뀐 행만 고름. 판매 상품 현재고와 같은 규칙'),
  TS('SHORTAGE_STARTED_AT', '부족 시작 일시', '박스가 떨어져 포장이 멈춘 기간'),
  TS('LAST_INBOUND_AT', '마지막 입고 일시', '구매 주기 확인'),
  TS('LAST_COUNTED_AT', '마지막 실사 일시', '실사 대상 고르기 (WC-178 A와 같은 기준)'), RV],
  chk=['`(SHORTAGE_STARTED_AT IS NULL) = (NORMAL_QTY > 0)`'],
  prob=['전체 12개로 기준 미달', '하루 포장재를 차감할 선반을 정할 값이 없다', '리오더 기준만 있고 사는 수량이 없다'])
T('INV_SUPPLY_LEDGER', O, q=['IC-602', 'IC-603'], add=[],
  prob=['창고 처분 작업은 운영자재도 업체 반품·매각할 수 있는데(WC-180 A) 원장 사유는 폐기뿐이다', '창고가 2곳인데 박스를 이천에서 부산으로 옮길 사유가 없다'],
  chk=['사유 값 추가 후보: 업체 반품, 일괄 매각 (IC-602)', '창고 이동을 두기로 하면 사유 2개(보냄, 받음)를 더하고 두 행을 한 트랜잭션에 넣는다. 키 `TRANSFER:{요청 키}:{OUT 또는 IN}:{현재고 ID}`. 입고 예정은 만들지 않는다. 입고 예정의 창고 이동은 판매 상품만이고 CHECK가 막는다 (IC-358 C, IC-371 A). 선반 이동 기록에도 같은 사유가 필요하다 (IC-603)'])
T('INV_SUPPLY_MONTHLY_SNAPSHOT', O, q=['IC-601', 'IC-603', 'WC-425'], drop=['MONTH_INBOUND_QTY', 'MONTH_USE_QTY', 'MONTH_DISPOSAL_QTY', 'MONTH_ADJUST_QTY'], add=[
  Q('OPENING_QTY', '월초 수량', '행 하나로 월말 수량을 검산'),
  Q('MONTH_OPENING_STOCK_QTY', '월 기초 재고 입력 수량', '산 것과 처음 넣은 것을 가름', c=''),
  Q('MONTH_PURCHASE_QTY', '월 구매 입고 수량', '구매 원가 대조', c=''),
  Q('MONTH_PACKAGING_USE_QTY', '월 포장재 사용 수량', '운반비로 보냄 (WC-59 A)', c=''),
  Q('MONTH_REPAIR_USE_QTY', '월 수선 사용 수량', '수선비로 보냄 (WC-59 A). 지금은 포장재와 합쳐 있어 계정을 나눌 수 없다', c=''),
  Q('MONTH_DISPOSED_QTY', '월 처분 수량', '폐기·업체 반품·매각', c=''),
  Q('MONTH_TRANSFER_NET_QTY', '월 창고 이동 순증감 수량', '창고 두 곳의 차이를 설명. 원장에 이동 사유를 더할 때만 둔다 (IC-603). 두지 않으면 이 표는 19개가 된다', c=''),
  Q('MONTH_STOCKTAKE_NET_QTY', '월 실사 조정 수량', '잃거나 찾은 수량 (부호 있음)', c=''),
  FK('MONTHLY_CLOSING_ID', '재고 월 마감 식별 번호', 'INV_MONTHLY_CLOSING', '어느 마감에서 만든 값인지, 보관 기산', 'N'),
  TS('CALCULATED_AT', '계산 일시', '마감 수정 뒤 다시 계산했는지', 'N')],
  chk=['`NORMAL_QTY = OPENING_QTY + MONTH_OPENING_STOCK_QTY + MONTH_PURCHASE_QTY - MONTH_PACKAGING_USE_QTY - MONTH_REPAIR_USE_QTY - MONTH_DISPOSED_QTY + MONTH_TRANSFER_NET_QTY + MONTH_STOCKTAKE_NET_QTY`', '월 수량 칸에는 `>= 0`을 걸지 않는다. 앞 달 오류를 이번 달에 되돌리면 음수가 되기 때문이다'],
  prob=['전체 14개로 기준 미달', '월 입고·사용·폐기의 `>= 0` 때문에, 마감한 달의 오류를 다음 달에 정정하면 저장이 막힐 수 있다 (2차 초안 기준 IC-551과 같은 문제)', '포장재와 수선 사용이 한 칸이라 운반비와 수선비를 나눌 수 없다', '월초 수량이 없어 행만 보고 검산할 수 없다'])

# ───────── 창고
W = '창고'
T('SCM_ZONE', W, q=['WC-404'], add=[
  CD('ZONE_STOP_REASON_CD', '구역 사용 중지 사유 코드', '로케이션(WC-10 A)·창고 품목(WC-123 A)과 같은 방식으로 멈춘 까닭', 'Y', c='CK (값 목록), CK (사용 여부와 짝)'),
  CN('ZONE_STOP_REASON_CN', '구역 사용 중지 상세 사유', '사유가 기타일 때', l=167),
  ('MAX_PICKER_CNT', '동시 피킹 작업 인원 한도', 'INT', 'Y', '', 'CK (>= 1)', '할인 행사 때 한 구역에 피킹 작업을 몰아 주지 않게'), RV],
  chk=["`(USE_YN = 'N') = (ZONE_STOP_REASON_CD IS NOT NULL)`"], prob=['전체 18개로 기준 미달', '사용 중지 사유가 없다', '행 버전이 없다'])
T('SCM_STOCK_LOT', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_LOCATION_STOCK', W, q=['WC-403'], add=[
  FK('COUNTING_STOCKTAKE_LINE_ID', '세는 중인 실사 줄 식별 번호', 'SCM_STOCKTAKE_LINE', '실사 중인 선반을 피킹 지시에서 빼는 조건을 이 행 하나의 UPDATE로 판단'),
  TS('FIRST_STOCKED_AT', '처음 놓인 일시', '오래 묵은 선반 재고 찾기, 같은 제조연월일 때 먼저 꺼낼 순서'),
  TS('LAST_MOVED_AT', '마지막 이동 일시', '움직이지 않는 선반 찾기, 자리 정리 대상')],
  chk=['피킹 지시 UPDATE 조건: `COUNTING_STOCKTAKE_LINE_ID IS NULL AND ON_HAND_QTY - PICK_RESERVED_QTY >= 지시 수량`', '실사 시작 UPDATE 조건: `COUNTING_STOCKTAKE_LINE_ID IS NULL`. 이미 잡힌 피킹이 있으면 끝난 뒤 센다'],
  prob=['전체 18개로 기준 미달', '"세기 시작한 선반은 피킹에서 뺀다"(WC-176 A)를 실사 줄 조회로 판단해, 실사 시작과 피킹 지시가 동시에 오면 둘 다 통과할 수 있다'])
T('SCM_STOCK_MOVEMENT', W, q=['WC-401'], add=[
  ('CLAIM_ITEM_ID', '부자재를 쓴 수선 클레임 상품 식별 번호', 'BIGINT', 'Y', '', 'IX (값 참조), CK (사유와 짝)', '수선에 쓴 부자재가 선반에서 나간 근거. 운영자재 원장 키와 같은 대상')],
  chk=["사유 값에 수선 사용 `REPAIR_MATERIAL_USE`를 더하고, 이 사유면 근거 작업 칸 6개는 모두 NULL, `CLAIM_ITEM_ID`는 NOT NULL"],
  prob=['운영자재 원장에는 수선 사용이 있는데 선반 이동 사유에는 없다. 단추를 쓰면 재고는 줄고 선반은 그대로라, 재고와 선반의 합계가 같아야 한다는 규칙(WC-179 A)이 깨진다'])
T('SCM_RECEIPT', W, q=['WC-402'],
  idx=["함수 UK `((CASE WHEN ORIGINAL_RECEIPT_ID IS NULL AND WORK_STATUS_CD <> 'CANCELED' THEN PICKUP_WAYBILL_ID END))`", '반송된 출고 운송장(`RETURNED_WAYBILL_ID`)에도 같은 함수 UK'],
  prob=['고객 반품 상자 하나를 두 사람이 동시에 찍으면 입고 작업이 두 건 생긴다. 회수 운송장 칸에 일반 인덱스만 있다'])
T('SCM_RECEIPT_LINE', W, q=['WC-407'], add=[
  FK('CARGO_SHIPMENT_ITEM_ID', '도착한 선적 상품 식별 번호', 'SCM_SHIPMENT_ITEM', '해외 생산품이 어느 B/L로 왔는지. 입고 원가의 환율과 관세가 B/L마다 다르다')],
  prob=['한 납품을 두 배로 나눠 실을 수 있는데(WC-233 A) 도착 줄에서 어느 배인지 알 수 없다'])
T('SCM_RECEIPT_INSPECTION', W, prob=['더할 이유가 있는 칸을 찾지 못했다', '같은 입고를 두 검수 작업이 함께 완료할 수 있다. 칸이 아니라 입고 작업 행을 먼저 잠그는 순서로 막는다 (검증계획 C-3)'], note='유지')
T('SCM_RECEIPT_INSPECTION_LINE', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_PICKING', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_PICKING_LINE', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_PACK_VERIFICATION', W, q=['WC-404'], add=[
  CD('VERIFICATION_RESULT_CD', '포장 확인 결과 코드', '통과·수량 다름·무게 다름. 지금은 틀린 확인도 기록이 맞은 확인과 구분되지 않는다'),
  Q('EXPECTED_ITEM_QTY', '담아야 할 상품 수량', '누락 신고 때 그때 기준을 다시 봄', c='CK (>= 1)', d=''),
  Q('VERIFIED_ITEM_QTY', '확인한 상품 수량', '담아야 할 수량과의 차이'),
  ('WEIGHT_TOLERANCE_GRAM_VAL', '적용 무게 허용 차이 (그램)', 'INT', 'Y', '', 'CK (>= 0)', '정책값이 바뀌어도 그때 판정을 설명'),
  CN('OVERRIDE_REASON_CN', '차이를 두고 통과한 사유', '경고를 무시하고 보낸 상자의 책임 근거', l=167),
  CN('REVERIFICATION_REASON_CN', '다시 확인한 사유', '두 번째 확인부터 왜 열었는지', l=167)],
  chk=["`VERIFICATION_RESULT_CD <> 'PASSED' OR VERIFIED_ITEM_QTY = EXPECTED_ITEM_QTY`", '`PACK_VERIFICATION_SN = 1 OR REVERIFICATION_REASON_CN IS NOT NULL`', "`VERIFICATION_RESULT_CD <> 'PASSED_WITH_WARNING' OR OVERRIDE_REASON_CN IS NOT NULL`"],
  prob=['전체 15개로 기준 미달', '누락 분쟁의 근거인데 확인 결과가 없고, 무게 경고를 무시하고 보냈는지 알 수 없다'])
T('SCM_RELOCATION', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_RELOCATION_LINE', W, prob=['더할 이유가 있는 칸을 찾지 못했다 (20개)'], note='유지')
T('SCM_STOCKTAKE', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_STOCKTAKE_LINE', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_DISPOSAL_WORK', W, q=['WC-405'],
  chk=["매각 정정 작업(`ORIGINAL_DISPOSAL_WORK_ID` 있음)이면 매각 금액 3칸은 **바른 최종 금액**이고 0을 허용한다. 되돌리는 금액은 손실·조정 원장이 원래 행을 가리켜 만든다", '정정 작업의 세금계산서 칸에는 수정세금계산서 번호를 적는다'],
  prob=['매각을 잘못 완료했을 때 금액을 되돌릴 방법이 없다. 매각 금액은 0 이상이어야 하고 정산 조정 원장의 매각 행은 음수여야만 한다'])
T('SCM_DISPOSAL_WORK_LINE', W, q=['WC-404'], add=[
  CD('DISPOSED_STOCK_STATUS_CD', '처분 당시 재고 상태 코드', '정상·불량. 지금은 로케이션 용도로 알아내는데 용도는 나중에 바뀔 수 있다', 'Y'),
  CD('DEFECT_REASON_CD', '불량 사유 코드', '재고 불량 사유 그룹. 폐기 손실을 원인별로 봄', 'Y'),
  TS('CARRIED_OUT_AT', '줄 반출 일시', '한 작업을 며칠에 나눠 내보낼 때. 매각의 공급시기는 인도일이다'),
  ADM('CARRIED_OUT_BY_ADMIN_USER_ID', '반출 관리자 식별 번호', '실제로 내보낸 사람 (WC-141 A)'),
  ('STOCK_LEDGER_KEY_VAL', '재고 원장 키', 'VARCHAR(100)', 'Y', '', 'IX (값 참조)', '판매 상품·사은품·운영자재 원장 중 어느 행이 이 줄을 반영했는지')],
  chk=['`(CARRIED_OUT_AT IS NULL) = (CARRIED_OUT_BY_ADMIN_USER_ID IS NULL)`'],
  prob=['전체 15개로 기준 미달', '내보낸 사람과 시각이 줄에 없다. 줄마다 실제 작업자를 남긴다는 규칙(WC-141 A)과 다르다', '정상품을 폐기했는지 불량품을 폐기했는지 나중에 알 수 없게 될 수 있다'])
T('SCM_SET_WORK', W, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_SET_WORK_STANDARD', W, q=['WC-404'], add=[
  CN('CHANGE_REASON_CN', '기준 변경 사유', '새 버전을 만든 까닭', 'N'),
  ADM('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', '라벨 표시를 바꾸는 기준이라 창고 책임자의 확인이 필요'),
  TS('APPROVED_AT', '승인 일시', '승인 전 기준은 작업에 쓰지 못함')],
  chk=['`(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL)`'], prob=['전체 19개로 기준 미달', '낱개 라벨 서식을 바꾸는 기준인데 누가 확인했는지 없다'])

# ───────── 생산·소싱
P = '생산·소싱'
T('SCM_SUPPLIER', P, prob=['더할 이유가 있는 칸을 찾지 못했다. 38개라 2칸만 남았다', '받는 계좌를 저장하지 않는다. 계좌를 바꿔치기한 송금을 시스템이 막지 못한다 (WC-428)'], q=['WC-428'], note='유지')
T('SCM_MATERIAL', P, q=['WC-415'], drop=['DEFAULT_SUPPLIER_VENDOR_ID'], add=[
  TS('USE_STATUS_CHANGED_AT', '사용 상태 변경 일시', '언제부터 못 쓰는지 (운영자재 품목과 같은 방식)', 'N'),
  CD('MATERIAL_STOP_REASON_CD', '부자재 사용 중지 사유 코드', '공급 종료, 품질 문제 등', 'Y'),
  CN('MATERIAL_STOP_REASON_CN', '부자재 사용 중지 상세 사유', '기타일 때', l=167),
  FK('SUBSTITUTE_MATERIAL_ID', '대체 부자재 식별 번호', 'SCM_MATERIAL', '단종된 지퍼 대신 쓸 것. 리오더 때 자재 명세를 고칠 근거')],
  chk=["`(USE_YN = 'N') = (MATERIAL_STOP_REASON_CD IS NOT NULL)`", '`SUBSTITUTE_MATERIAL_ID`가 자기 자신이 아닌지는 앱 검사 (자동 증가 칸이라 CHECK 불가)'],
  prob=['전체 19개로 기준 미달', '기본 공급처가 부자재 행과 단가 행 두 곳에 있어 서로 다를 수 있다. 단가 행 하나만 남긴다'])
T('SCM_STYLE_BOM', P, q=['WC-430'], add=[
  CD('FABRIC_PART_CD', '원단 부위 코드', '겉감·안감·충전재·배색/부속. 3차 초안 기준 스타일 원단과 같은 공통코드 그룹 `FABRIC_PART`. 고객에게 보이는 소재와 실제 쓰는 원단을 매일 대조', 'Y', c='CK (값 목록), CK (자재 구분과 짝)')],
  chk=["`(MATERIAL_TYPE_CD = 'FABRIC') = (FABRIC_PART_CD IS NOT NULL)`", '매일 검증: 자재 명세의 (스타일, 부위, 원단)이 3차 스타일 원단에 있는지. 3차 행의 컬러가 비어 있으면 모든 컬러로 본다'],
  prob=['사용 부위가 자유 글("겉감", "앞판 겉감")이라, 상품 고시에 적은 소재와 공장에 준 원단이 같은지 자동으로 대조할 수 없다'])
T('SCM_MATERIAL_PRICE', P, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_MATERIAL_LEDGER', P, idx=['UK (`ORIGINAL_MATERIAL_LEDGER_ID`) (한 행은 한 번만 정정. 지금은 키 형식에만 기대고 있다)'],
  chk=['입고·지급·반납 키의 순번은 화면이 보낸 요청 키로 바꾼다. 서버가 새 순번을 매기면 다시 보낸 요청이 다른 키가 되어 두 번 들어간다'],
  prob=['키의 "입고 순번"을 누가 매기는지 정하지 않았다. 재시도 때 두 번 들어갈 수 있다'])
T('SCM_MATERIAL_STOCK', P, q=['WC-410'], add=[
  ('LOT_NO', '염색 로트 번호', 'VARCHAR(30)', 'N', "'NONE'", 'UK', '같은 블랙이라도 염색 로트가 다르면 색이 달라 한 옷에 섞지 못한다. 로트가 없는 자재는 NONE'),
  A('STOCK_COST_AMT', '재고 금액', '평균 단가만 두면 반올림이 쌓여 원장 금액 합계와 벌어진다', c='CK (>= 0)'),
  TS('LAST_INBOUND_AT', '마지막 입고 일시', '오래 남은 원단 찾기'),
  TS('LAST_USED_AT', '마지막 사용 일시', '공장에 남은 자재 회수 대상'),
  TS('LAST_COUNTED_AT', '마지막 실사 일시', '공장 보관분 확인 주기')],
  chk=['`STOCK_QTY > 0 OR STOCK_COST_AMT = 0` (다 쓰면 금액도 0. 남는 끝전은 마지막 사용 행이 가져감)'],
  idx=['UK에 `LOT_NO`를 더함'],
  prob=['전체 17개로 기준 미달', '원장에는 로트가 있는데 현재고에는 없다. 불합격 로트가 몇 미터 남았는지 알 수 없다', '재고 금액이 없어 이동평균의 끝전 차이가 쌓인다'])
T('SCM_STYLE_TARGET_COST', P, q=['WC-415'], drop=['TARGET_COST_RT'], add=[
  A('EXPECTED_LANDED_COST_AMT', '예상 부대비', '해외 생산의 운임·관세. 확정 원가에는 따로 있는데 목표에는 기타에 섞여 비교할 수 없다', c='CK (>= 0)'),
  CD('PRODUCTION_METHOD_CD', '전제 생산 방식 코드', '임가공과 완사입은 원단비 구성이 다르다'),
  ADM('REQUESTED_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', '작성자와 승인자가 같은지 가리려면 필요', 'N'),
  CN('VERSION_REASON_CN', '버전 작성 사유', '왜 목표를 바꿨는지', 'N')],
  chk=['`TARGET_COST_AMT = FABRIC_COST_AMT + TRIM_COST_AMT + LABOR_COST_AMT + EXPECTED_LANDED_COST_AMT + OTHER_COST_AMT`', '`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID`'],
  prob=['전체 19개로 기준 미달', '발주는 작성자와 결재자가 달라야 하는데 목표 원가는 막지 않는다', '원가율은 두 금액으로 계산되는 값이다'])
T('SCM_SET_COST_ALLOCATION', P, q=['WC-412'], add=[
  ('COMPONENT_QTY', '구성 수량', 'INT', 'N', '', 'CK (>= 1)', '같은 양말 3켤레 세트처럼 한 구성이 여러 개일 때 비율을 한 개 값으로 나눔'),
  CD('ALLOCATION_BASIS_CD', '배분 근거 코드', '낱개 판매가 비율, 목표 원가 비율, 직접 입력'),
  A('BASIS_UNIT_AMT', '배분 근거 금액 (1개)', '비율을 다시 계산해 볼 수 있게', 'Y', c='CK (>= 0)'),
  CD('ALLOCATION_STATUS_CD', '배분 상태 코드', '작성·승인. 승인 전 비율은 풀기에 쓰지 않음', d="'DRAFT'"),
  ADM('REQUESTED_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', '매출원가를 바꾸는 값', 'N'),
  ADM('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', '작성자와 다른 사람'),
  TS('APPROVED_AT', '승인 일시', '언제부터 쓸 수 있었는지'),
  CN('ALLOCATION_REASON_CN', '배분 사유', '직접 입력이거나 비율을 바꿀 때')],
  chk=["`(ALLOCATION_STATUS_CD = 'APPROVED') = (APPROVED_AT IS NOT NULL)`", '`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID`', '승인은 같은 세트·시작일의 행을 모두 잠그고 비율 합계 100, 잔차 귀속 1행을 확인한 뒤 한 번에 바꾼다'],
  prob=['전체 12개로 기준 미달', '비율이 구성 전체 몫인지 한 개 몫인지 적혀 있지 않다. 같은 구성이 2개 이상이면 원가가 틀린다', '매출원가를 바꾸는 값인데 승인도 근거도 없다'])
T('SCM_PRODUCTION_PLAN', P, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
MOVED = ['PROVIDED_MATERIAL_JSON', 'INSPECTION_METHOD_DESC', 'PAYMENT_METHOD_DESC', 'DEDUCTION_CONDITION_JSON', 'QUOTATION_FILE_JSON', 'PRICE_LINKAGE_CD', 'PRICE_LINKAGE_REASON_DESC', 'PRICE_LINKAGE_JSON']
T('SCM_PURCHASE_ORDER', P, q=['WC-406', 'WC-429'], drop=MOVED, add=[],
  chk=['발주 확정은 발주 행을 잠근 뒤, 하도급 적용이면 서면 조건이 채워진 발주서 버전이 있는지 확인한다 (앱 검사 + 매일 검증)'],
  prob=['전체 45개로 상한을 넘는다', '입고가 없으면 취소할 수 있는데, 선급금을 보냈는지와 배가 떠나 대금이 확정됐는지는 보지 않는다 (WC-429)', '서면 조건 8칸은 변경 발주서를 새로 줄 때마다 바뀔 수 있는데 발주에는 마지막 값만 남는다. 예전 발주서에 어떤 감액 조건이 있었는지는 파일을 열어야 안다'])
T('SCM_PURCHASE_ORDER_LINE', P, q=['WC-416', 'WC-430'], add=[
  ('FABRIC_COMPOSITION_VER', '발주 때 원단 혼용률 버전', 'INT', 'Y', '', 'CK (>= 1), CK (원단 줄이면 필수)', '3차 초안 기준 원단 혼용률 버전의 사본. 혼용률이 바뀌기 전에 산 원단을 가려냄'),
  ('ORDER_UNIT_CONVERSION_QTY', '발주 단위 1개의 재고 단위 수량', 'DECIMAL(12,4)', 'N', '1', 'CK (> 0)', '박스 3묶음 발주 = 300개 입고. 지금은 발주 수량과 입고 예정 수량이 같아야 해서 묶음으로 살 수 없다'),
  CD('ORDER_UNIT_CD', '발주 단위 코드', '단가가 붙는 단위. 재고 단위와 다를 수 있음')],
  chk=['`발주 수량 × 환산 수량 = 입고 예정 수량 합계 + 취소 수량 × 환산 수량`으로 규칙(WC-224 A)을 바꾼다 (앱 검사 + 매일 검증)'],
  prob=['운영자재 재고 단위는 개·롤·장인데 발주 라인 단위에는 롤·장이 없다. 실을 롤로 사면 넣을 값이 없다', '두 테이블의 `STOCK_UNIT_CD`가 이름은 같고 값 목록이 다르다'])
T('SCM_PURCHASE_ORDER_CHANGE', P, q=['WC-415'], add=[
  CD('CHANGE_STATUS_CD', '발주 변경 상태 코드', '요청·합의·결재·반영·반려. 지금은 일시 3개로 짐작한다', d="'REQUESTED'"),
  ADM('REQUESTED_BY_ADMIN_USER_ID', '요청 등록 관리자 식별 번호', '결재자와 다른 사람인지 가리려면 필요', 'N'),
  TS('REQUEST_RECEIVED_AT', '변경 요청 접수 일시', '협력사가 원가 조정을 신청하면 협의를 시작할 기한의 기산', 'N'),
  ('AMOUNT_CHANGE_AMT', '발주 금액 증감 (거래 통화)', 'DECIMAL(18,4)', 'N', '0', '', '변경 한 건이 예산에 준 영향'),
  CN('REJECTION_REASON_CN', '반려 사유', '받아들이지 않은 신청의 기록')],
  chk=["`(CHANGE_STATUS_CD = 'APPLIED') = (APPLIED_AT IS NOT NULL)`", "`(CHANGE_STATUS_CD = 'REJECTED') = (REJECTION_REASON_CN IS NOT NULL)`", '`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID`'],
  prob=['전체 18개로 기준 미달', '발주는 자기 결재를 막는데 확정 뒤 단가 변경은 막지 않는다', '반려한 변경을 적을 곳이 없다'])
T('SCM_PURCHASE_ORDER_DOCUMENT', P, q=['WC-406'], add=[
  ('PROVIDED_MATERIAL_JSON', '사급 원재료 목록', 'JSON', 'Y', '', 'CK (임가공이면 필수, 앱 검사)', '발주에서 옮김. 그 버전에 적힌 목록'),
  CN('INSPECTION_METHOD_CN', '검사 방법·시기', '발주에서 옮김'), CN('PAYMENT_METHOD_CN', '대금 지급 방법·지급기일', '발주에서 옮김'),
  ('DEDUCTION_CONDITION_JSON', '감액 조건 목록', 'JSON', 'Y', '', '', '발주에서 옮김. 차감은 위탁 때 준 버전의 조건만 쓸 수 있다'),
  ('QUOTATION_FILE_JSON', '견적서·산정 기준 서류', 'JSON', 'Y', '', '', '발주에서 옮김'),
  CD('PRICE_LINKAGE_CD', '하도급대금 연동 구분 코드', '발주에서 옮김', 'Y'), CN('PRICE_LINKAGE_REASON_CN', '미연동 합의 사유', '발주에서 옮김'),
  ('PRICE_LINKAGE_JSON', '연동 조건', 'JSON', 'Y', '', 'CK (연동이면 필수)', '발주에서 옮김'),
  ('SUBCONTRACT_ACT_APPLIED_YN', '하도급법 적용 여부', 'CHAR(1)', 'N', "'N'", 'CK (Y/N)', '발주 사본. 조건 필수 여부를 이 행의 CHECK로 지키려고'),
  CD('DOCUMENT_STATUS_CD', '발주서 상태 코드', '작성·발급·대체됨. 결재자가 발급 전 조건을 봐야 한다', d="'DRAFT'"), RV],
  mod={'FILE_PATH_VAL': 'NULL 허용 (작성 중)', 'FILE_HASH': 'NULL 허용 (작성 중)', 'ISSUED_AT': 'NULL 허용 (작성 중)', 'ISSUED_ADMIN_USER_ID': 'NULL 허용 (작성 중)', 'ISSUE_METHOD_CD': 'NULL 허용 (작성 중)', 'SIGN_METHOD_CD': 'NULL 허용 (작성 중)'},
  chk=["`DOCUMENT_STATUS_CD = 'DRAFT' OR (ISSUED_AT IS NOT NULL AND FILE_URL IS NOT NULL AND FILE_HASH IS NOT NULL)`", "`SUBCONTRACT_ACT_APPLIED_YN = 'N' OR DOCUMENT_STATUS_CD = 'DRAFT' OR (INSPECTION_METHOD_CN IS NOT NULL AND PAYMENT_METHOD_CN IS NOT NULL AND PRICE_LINKAGE_CD IS NOT NULL)`"],
  idx=["함수 UK `((CASE WHEN DOCUMENT_STATUS_CD = 'ISSUED' THEN PURCHASE_ORDER_ID END))` (지금 효력 있는 발주서는 하나)"],
  prob=['발급한 파일만 있고 그 버전의 조건 값이 없다'])
T('SCM_DELIVERY_CONFIRMATION', P, q=['WC-415'], add=[
  D('PREVIOUS_DUE_DT', '바로 앞 예정일', '며칠 밀렸는지, 지연 배상 계산의 근거'),
  ('CONFIRMED_QTY', '확답 수량', 'INT', 'Y', '', 'CK (>= 0)', '"100장 중 60장만 먼저" 같은 확답. 지금은 날짜만 적는다'),
  CD('CONFIRMATION_CHANNEL_CD', '확인 방법 코드', '전화·이메일·메신저·방문'),
  ('EVIDENCE_FILE_URL', '확인 증빙 경로', 'VARCHAR(500)', 'Y', '', '', '대금을 깎는 근거로 쓰는 행인데(WC-243 A) 증빙이 없다'),
  TS('PLAN_APPLIED_AT', '입고 예정 반영 일시', '예정일을 고치고 고객 지연 통지까지 이어졌는지')],
  prob=['전체 15개로 기준 미달', '지연 배상 차감의 근거 행인데 증빙과 원래 날짜가 없다'])
T('SCM_DELIVERY_RECEIPT', P, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_FACTORY_INSPECTION', P, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T('SCM_VENDOR_RETURN', P, q=['WC-411'], add=[
  ('VENDOR_RETURN_NO', '업체 반품 번호', 'VARCHAR(12)', 'N', '', 'UK, CK (형식)', '협력사와 주고받는 문서 번호. 발주·지급은 있다'),
  CD('VENDOR_RETURN_STATUS_CD', '업체 반품 상태 코드', '작성·승인·완료·취소. 지금은 잘못 만든 건을 거둘 방법이 없다', d="'DRAFT'"),
  ADM('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', '창고는 "생산·소싱 승인이 먼저"(WC-182 A)라고 하는데 승인 칸이 없다'),
  TS('APPROVED_AT', '승인 일시', '창고 반출을 열어 주는 조건'),
  CN('CANCEL_REASON_CN', '취소 사유', '취소한 건의 근거', l=167), RV],
  chk=["`VENDOR_RETURN_STATUS_CD NOT IN ('APPROVED', 'COMPLETED') OR APPROVED_AT IS NOT NULL`", '`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> PROCESSED_BY_ADMIN_USER_ID`', '한 발주 라인의 반품 수량 합계가 받은 수량을 넘지 않는지는 발주 라인을 잠그고 앱이 검사'],
  prob=['창고 정책이 요구하는 승인을 기록할 칸이 없다', '취소 상태가 없는데 지우지도 않는다. 잘못 만든 차감이 남는다'])
T('SCM_EXCHANGE_RATE', P, q=['WC-413'], add=[
  D('RATE_NOTICE_DT', '고시 일자', '토요일 발주는 금요일 고시를 쓴다. 적용일과 고시일이 다른 날을 가림', 'N'),
  TS('COLLECTED_AT', '수집 일시', '언제 받은 값인지', 'N'),
  ('BATCH_RUN_ID', '배치 실행 식별 번호', 'BIGINT', 'Y', '', 'IX (값 참조)', '어느 수집이 넣었는지'),
  FK('CORRECTED_EXCHANGE_RATE_ID', '정정 대상 환율 식별 번호', 'SCM_EXCHANGE_RATE', '잘못 넣은 값을 지우지 않고 바로잡음', c='UK'),
  CN('CORRECTION_REASON_CN', '정정 사유', '정정이면 필수', l=167),
  ADM('VERIFIED_BY_ADMIN_USER_ID', '확인 관리자 식별 번호', '손으로 넣은 환율은 다른 사람이 확인'),
  TS('VERIFIED_AT', '확인 일시', '확인 전 수기 환율은 쓰지 않음')],
  chk=['`(CORRECTED_EXCHANGE_RATE_ID IS NULL) = (CORRECTION_REASON_CN IS NULL)`', '`RATE_NOTICE_DT <= APPLY_START_DT`'],
  idx=['UK를 `(통화, 유형, 적용 시작일, COALESCE(CORRECTED_EXCHANGE_RATE_ID, 0))`로 바꿈. 쓰는 값은 정정되지 않은 마지막 행'],
  prob=['전체 15개로 기준 미달', '주말·공휴일에는 고시가 없는데 어느 날 값을 쓰는지 남지 않는다', '잘못 넣은 환율을 고칠 방법이 없다. 고치면 이미 복사한 값과 어긋난다'])
T('SCM_SHIPMENT', P, q=['WC-409', 'WC-427'], drop=['HS_CODE_JSON', 'CUSTOMS_VALUE_COMPOSITION_JSON'],
  chk=['선적의 과세가격·관세·수입 부가세 = 선적 상품 합계 (앱 검사 + 매일 검증)'],
  prob=['과세가격 구성과 세율을 상품별로 JSON에 두어, 합계가 맞는지 DB나 매일 검증이 보기 어렵다', '테이블 이름과 PK가 배송의 출고(`DLV_SHIPMENT.SHIPMENT_ID`)와 같은 말이다. 용어집은 해외 선적을 `CARGO_SHIPMENT`로 정했다'])
T('SCM_SHIPMENT_ITEM', P, q=['WC-409'], add=[
  ('HS_CODE_NO', '품목별 세번', 'VARCHAR(12)', 'Y', '', '', '관세율을 정하는 번호. 선적 JSON에서 옮김'),
  ('CUSTOMS_DUTY_RT', '관세율', 'DECIMAL(5,2)', 'Y', '', 'CK (0~100)', '상품마다 다르다. 선적 JSON에서 옮김'),
  A('GOODS_CUSTOMS_AMT', '과세가격 중 상품 대가', '선적 JSON에서 옮김', 'Y', c='CK (>= 0)'),
  A('FREIGHT_CUSTOMS_AMT', '과세가격 중 운임', '선적 JSON에서 옮김', 'Y', c='CK (>= 0)'),
  A('INSURANCE_CUSTOMS_AMT', '과세가격 중 보험료', '선적 JSON에서 옮김', 'Y', c='CK (>= 0)'),
  A('PROVIDED_MATERIAL_CUSTOMS_AMT', '과세가격 중 사급 자재 가산액', '공장에 준 원단 값도 과세가격에 든다', 'Y', c='CK (>= 0)'),
  A('OTHER_CUSTOMS_AMT', '과세가격 중 기타 가산액', '선적 JSON에서 옮김', 'Y', c='CK (>= 0)'),
  A('CUSTOMS_VALUE_KRW_AMT', '상품별 과세가격', '관세의 기준', 'Y', c='CK (>= 0)'),
  A('CUSTOMS_DUTY_AMT', '상품별 관세', '세율이 다른 상품의 관세를 정확히 원가에 넣음', 'Y', c='CK (>= 0)'),
  A('IMPORT_VAT_AMT', '상품별 수입 부가세', '합계 대조', 'Y', c='CK (>= 0)')],
  chk=['`CUSTOMS_VALUE_KRW_AMT IS NULL OR CUSTOMS_VALUE_KRW_AMT = GOODS_CUSTOMS_AMT + FREIGHT_CUSTOMS_AMT + INSURANCE_CUSTOMS_AMT + PROVIDED_MATERIAL_CUSTOMS_AMT + OTHER_CUSTOMS_AMT`', '과세가격이 있으면 구성 5칸, 세율, 관세, 부가세도 모두 NOT NULL'],
  prob=['전체 11개로 기준 미달', '관세를 과세가격 비율로 나눈다(WC-237 A). 세율이 다른 상품이 한 배에 있으면 원가가 틀린다'])
T('SCM_RECEIPT_COST', P, q=['WC-407'], add=[
  FK('RECEIPT_LINE_ID', '창고 입고 줄 식별 번호', 'SCM_RECEIPT_LINE', '원가의 단위를 도착 1번으로 바꿈', c='UK, CK (대상 하나)'),
  FK('CARGO_SHIPMENT_ITEM_ID', '선적 상품 식별 번호', 'SCM_SHIPMENT_ITEM', '이 도착분의 환율과 관세를 읽을 B/L')],
  idx=['UK (`INBOUND_PLAN_ID`)를 일반 인덱스로 바꾸고 UK (`RECEIPT_LINE_ID`)를 둠'],
  chk=['`(RECEIPT_LINE_ID IS NULL) <> (MATERIAL_LEDGER_ID IS NULL)`', '`(RECEIPT_LINE_ID IS NULL) = (INBOUND_PLAN_ID IS NULL)`'],
  prob=['입고 예정 1건에 원가 1행이다. 예정 240장이 10월 140장, 11월 100장으로 나눠 오면 10월 마감 때 확정한 행을 11월에 고칠 수 없고, 배마다 다른 환율도 넣을 수 없다'])
T('SCM_LANDED_COST_CHARGE', P, q=['WC-414', 'WC-421'], add=[
  CD('CHARGE_STATUS_CD', '부대비 청구 상태 코드', '받음·배분 완료·취소. 지금은 잘못 넣은 청구를 거둘 방법이 없다', d="'RECEIVED'"),
  A('VAT_AMT', '청구 부가세', '국내 운송·통관 수수료의 매입세액. 원가에는 넣지 않음', c='CK (>= 0)'),
  D('EVIDENCE_ISSUED_DT', '증빙 작성 일자', '부가세를 넣을 달'),
  CN('CANCEL_REASON_CN', '취소 사유', '취소면 필수', l=167), RV],
  idx=["함수 UK `((CASE WHEN CHARGE_STATUS_CD <> 'CANCELED' THEN CONCAT(BILLING_VENDOR_ID, ':', EVIDENCE_NO, ':', LANDED_COST_TYPE_CD) END))`"],
  chk=["`(CHARGE_STATUS_CD = 'CANCELED') = (CANCEL_REASON_CN IS NOT NULL)`"],
  prob=['같은 인보이스를 두 번 넣어도 막지 않아 원가가 두 번 든다', '지우지도 고치지도 않는데 취소 상태가 없다', '부가세 칸이 없어 청구액에 든 부가세가 원가로 들어갈 수 있다'])
T('SCM_PURCHASE_LEDGER', P, q=['WC-407', 'WC-413', 'WC-429'], add=[
  FK('RECEIPT_LINE_ID', '창고 입고 줄 식별 번호', 'SCM_RECEIPT_LINE', '국내·관세 지급 인도(DDP) 매입 확정의 단위를 도착 1번으로 바꿈')],
  idx=['UK (`ORIGINAL_PURCHASE_LEDGER_ID`) (한 행은 한 번만 정정)'],
  chk=['사건 값에 선급 반환(`PREPAYMENT_REFUND`)을 더한다 (WC-429)', '확정 키: `CONFIRM:RECEIPT:{입고 줄 ID}` (지금 `CONFIRM:INBOUND:{입고 예정 ID}`)', '선급 상계 키: `OFFSET:{선급 지급 건 ID}:{상계한 지급 건 ID}:{발주 라인 ID}` (지금은 지급 건이 없음). 한 선급의 상계 합계가 선급액을 넘지 않는지는 선급 지급 건 행을 잠그고 앱이 검사', '환율 사본은 통화 1단위당 원화로 바꿔 `DECIMAL(18,6)`에 둔다 (WC-413)'],
  prob=['국내 매입 확정 키가 입고 예정마다 하나다. 240장이 140장, 100장으로 나눠 오면 두 번째 100장의 대금을 넣을 수 없다', '선급 상계 키가 (선급, 발주 라인)마다 하나라, 나눠 온 납품의 잔금마다 선급을 조금씩 뺄 수 없다', '환율은 엔·동이 100단위인데 사본에는 단위가 적혀 있지 않다'])
T('SCM_SUPPLIER_PAYMENT', P, q=['WC-408', 'WC-432', 'WC-428', 'WC-429'], add=[
  A('LEDGER_TOTAL_KRW_AMT', '근거 매입 원장 원화 합계', '갚을 돈(부가세 제외)과 실제 보낼 돈(부가세 포함)을 나눔. 선급·지연 이자는 0')],
  idx=['UK (`TRANSFER_REFERENCE_NO`) (지금은 일반 인덱스. 다른 세 가지 이체는 이미 UK, WC-432)'],
  chk=["`CURRENCY_CD <> 'KRW' OR SUPPLIER_PAYMENT_TYPE_CD NOT IN ('BALANCE', 'MONTHLY') OR PAYMENT_KRW_AMT IS NULL OR PAYMENT_KRW_AMT = LEDGER_TOTAL_KRW_AMT + COALESCE(VAT_AMT, 0)`", '환차손익은 외화 잔금·월 정산에만 만든다. 선급은 원장 행이 없어 지금 식대로면 보낸 돈 전부가 환차손이 된다', '승인 뒤 은행이 거절하면 승인 → 협력사 확인으로 돌아가는 전이를 더한다 (WC-428)'],
  prob=['국내 협력사 대금에 부가세가 빠져 있다. 원장 합계 9,120,000원인데 세금계산서는 912,000원이 더 있다. 10,032,000원을 보내면 계좌 대사가 금액이 다르다고 본다', '국내 지급이나 외화 선급에도 환차손익 식을 쓰면 부가세나 선급금 전부가 환차손으로 잡힌다', '승인한 지급은 지급 완료로만 갈 수 있다. 계좌가 틀려 은행이 돌려보내면 고칠 길이 없다'])
T('SCM_PRODUCTION_SCHEDULE', P, q=['WC-415'], add=[
  ('STEP_SORT_SN', '공정 순서', 'INT', 'N', '', 'CK (>= 1)', '공정마다 순서가 다름 (선염은 원단 전 염색)'),
  D('INITIAL_PLANNED_DT', '처음 예정 일자', '예정을 고치면 처음 약속이 사라진다', 'N'),
  FK('STEP_SUPPLIER_VENDOR_ID', '공정 담당 협력사 식별 번호', 'SCM_SUPPLIER', '재단은 A, 봉제는 B처럼 나눠 맡길 때'),
  ('COMPLETED_QTY', '완료 수량', 'INT', 'Y', '', 'CK (>= 0)', '봉제 240장 중 150장까지 됐는지'),
  CD('DELAY_REASON_CD', '지연 사유 코드', '납기 확인과 같은 그룹', 'Y'),
  TS('LAST_CHECKED_AT', '마지막 확인 일시', '확인한 지 오래된 공정 찾기'),
  ADM('CHECKED_BY_ADMIN_USER_ID', '확인 관리자 식별 번호', '누가 확인했는지')],
  chk=['`(LAST_CHECKED_AT IS NULL) = (CHECKED_BY_ADMIN_USER_ID IS NULL)`'],
  prob=['전체 13개로 기준 미달', '예정일을 고치면 처음 약속한 날이 사라져 얼마나 밀렸는지 알 수 없다'])
T('SCM_COLOR_LOT_INSPECTION', P, q=['WC-417'], add=[
  FK('SUPPLIER_VENDOR_ID', '원단 공급 협력사 식별 번호', 'SCM_SUPPLIER', '로트 번호는 협력사가 매겨 서로 겹칠 수 있다', 'N', 'UK'),
  ('INSPECTION_SN', '판정 순번', 'INT', 'N', '1', 'UK, CK (>= 1)', '재염색 뒤 다시 잰 결과를 새 행으로')],
  idx=['UK (`FABRIC_ID`, `COLOR_ID`, `SUPPLIER_VENDOR_ID`, `LOT_NO`, `INSPECTION_SN`)'],
  prob=['(원단, 컬러, 로트)마다 하나라 다시 잴 수 없고, 지우지도 않는다', '두 협력사의 로트 번호가 같으면 저장되지 않는다'])
T('SCM_COLOR_SWATCH', P, q=['WC-415'], add=[
  D('LAST_VERIFIED_DT', '마지막 색 확인 일자', '견본은 색이 바랜다. 기준으로 쓸 수 있는지'),
  D('NEXT_VERIFICATION_DUE_DT', '다음 색 확인 기한', '컬러 마스터의 견본 검토 예정일과 같은 방식'),
  CN('SWATCH_NOTE_CN', '견본 메모', '여러 장의 차이', l=167)],
  prob=['전체 19개로 기준 미달', '색을 비교하는 기준인데 바랬는지 확인한 기록이 없다'])
T('SCM_SEASON_PLAN', P, q=['WC-415'], add=[
  ('PLANNED_STYLE_CNT', '계획 스타일 수', 'INT', 'Y', '', 'CK (>= 0)', '예산을 몇 개 디자인에 쓸지'),
  ('PLANNED_PRODUCTION_QTY', '계획 생산 수량', 'INT', 'Y', '', 'CK (>= 0)', '생산 계획 합계와 비교'),
  ADM('APPROVED_BY_ADMIN_USER_ID', '예산 승인 관리자 식별 번호', '18억 원짜리 예산인데 승인이 없다'),
  TS('APPROVED_AT', '예산 승인 일시', '승인 전에는 발주 결재에서 예산 비교를 하지 않음')],
  chk=['`(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL)`'], prob=['전체 18개로 기준 미달', '매입 예산에 승인이 없다'])

# ───────── 정산
B = '정산'; ST = 'SCM_SETTLEMENT_'
T(ST+'REVENUE_LEDGER', B, q=['WC-431'], chk=['배송비 키를 나눈다: 처음 인식, 무료배송 조건이 깨져 받은 배송비 `DELIVERY_FEE:WAIVED:{주문 ID}`, 환불 `FEE_REFUND:{원래 원장 ID}:{환불 요청 ID}`. 환불액이 0원이면 환불 요청이 없어 면제 배송비 키에는 주문 번호를 쓴다. 자세한 구분은 `보완검토_2026-12-24.md` 1장'],
  prob=['반품 때 환불에서 뺀 면제 배송비가 어느 매출인지 정하지 않았다 (주문 OC-373 B)', '배송비 키가 주문마다 하나라, 배송비를 환불하는 − 행도 넣을 수 없다'])
T(ST+'MONTHLY_REVENUE', B, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T(ST+'SHIPPING_COST_ALLOCATION', B, q=['WC-427'], prob=['이름의 `SHIPPING`은 표준 단어에서 뺀 말이다 (이름 변경 후보)'], note='유지')
T(ST+'SKU_MONTHLY_COST', B, q=['WC-425', 'WC-433'], add=[
  CD('OPENING_BASIS_CD', '월초 값 근거 코드', '앞 달 월말에서 왔는지, 정산을 처음 여는 달에 사람이 넣었는지', d="'PREVIOUS_MONTH'")],
  chk=['`INBOUND_QTY`, `INBOUND_AMT`의 `>= 0`을 뺀다', '평균 단가: 월초 + 입고 수량이 0 이하이면 앞 달 단가를 쓴다', '`CLOSING_QTY > 0 OR CLOSING_AMT = 0` (수량이 없으면 금액도 없음)'],
  prob=['마감한 달의 입고를 다음 달에 정정하면 입고 수량이 음수가 되어 저장이 막힌다', '월말 수량이 0인데 금액이 남아도 막지 않는다'])
T(ST+'ADJUSTMENT_LEDGER', B, q=['WC-405'], add=[
  ('CORRECTION_YN', '정정 행 여부', 'CHAR(1)', 'N', "'N'", 'CK (Y/N)', '손실 회수 말고는 원래 행을 가리킬 수 없다. 잘못 넣은 조정을 되돌릴 방법')],
  idx=["함수 UK `((CASE WHEN CORRECTION_YN = 'Y' THEN ORIGINAL_ADJUSTMENT_LEDGER_ID END))`"],
  chk=["`(ADJUSTMENT_TYPE_CD = 'LOSS_RECOVERY' OR CORRECTION_YN = 'Y') = (ORIGINAL_ADJUSTMENT_LEDGER_ID IS NOT NULL)`", "매각 부호: 정정이 아니면 음수, 정정이면 양수. 정정 금액 = 원래 행의 반대 (앱 검사)"],
  prob=['"반대 금액 행으로 정정한다"고 적었지만, CHECK 때문에 손실 회수가 아니면 원래 행을 가리킬 수 없고 매각의 반대 행은 저장되지 않는다'])
T(ST+'EXTERNAL_FILE', B, q=['WC-421'], add=[
  A('SUPPLY_AMT', '청구 공급가액', '택배·알림·PG 수수료의 매입세액 공제 자료', 'Y'), A('VAT_AMT', '청구 부가세', '같음', 'Y'),
  ('TAX_INVOICE_APPROVAL_NO', '세금계산서 승인번호', 'VARCHAR(30)', 'Y', '', 'UK', '청구서와 세금계산서를 잇고 두 번 공제를 막음'),
  D('TAX_INVOICE_ISSUED_DT', '세금계산서 작성 일자', '부가세를 넣을 달')],
  chk=['`(TAX_INVOICE_APPROVAL_NO IS NULL) = (TAX_INVOICE_ISSUED_DT IS NULL)`', '`(SUPPLY_AMT IS NULL) = (VAT_AMT IS NULL)`', '같은 청구를 다시 받아 앞 파일이 대체되면 세금계산서 칸을 새 파일로 옮긴다'],
  prob=['택배비·PG 수수료·알림비의 부가세를 넣을 곳이 없다'])
T(ST+'EXTERNAL_FILE_LINE', B, q=['WC-422'], chk=['차이 유형에 "두 번 청구됨"을 더한다. 한 파일 안에서 같은 송장이 두 번 나오면 둘째 줄을 이 유형으로'],
  prob=['택배사가 같은 송장을 두 번 청구하면 두 줄 모두 "맞음"이 된다'])
T(ST+'PG_TRANSACTION', B, q=['WC-418'], add=[CD('EASY_PAY_PROVIDER_CD', '간편결제 제공사 코드', '카카오페이와 네이버페이는 수수료가 다르다. 결제 그룹 `EASY_PAY_PROVIDER` 재사용', 'Y', c='CK (값 목록), CK (수단과 짝)')],
  prob=['간편결제는 모두 한 수단이라 기대 수수료가 제공사와 상관없이 같게 계산된다. 1차 결제에는 이미 제공사가 6개 있다'])
T(ST+'PG_PAYOUT', B, q=['WC-419'], add=[
  A('FEE_VAT_TOTAL_AMT', '수수료 부가세 합계', '세금계산서와 대조'),
  A('CARRIED_IN_AMT', '앞 지급일에서 넘어온 금액', '취소가 더 많던 날의 모자란 돈', c='CK (<= 0)'),
  A('CARRIED_OUT_AMT', '다음 지급일로 넘길 금액', '이날 받을 돈이 없을 때', c='CK (<= 0)'),
  A('HELD_AMT', '지급 보류 금액', 'PG가 분쟁 등으로 붙잡은 돈. 못 받은 까닭을 설명', c='CK (>= 0)')],
  chk=['`EXPECTED_PAYOUT_AMT + CARRIED_OUT_AMT = APPROVED_AMT - CANCELED_AMT - FEE_TOTAL_AMT + CARRIED_IN_AMT - HELD_AMT`', '`EXPECTED_PAYOUT_AMT >= 0 AND (EXPECTED_PAYOUT_AMT = 0 OR CARRIED_OUT_AMT = 0)`', '상태에 "이월"을 더한다. 받을 돈이 0이면 이월로 끝낸다'],
  prob=['전체 18개로 기준 미달', '취소가 승인보다 많은 날은 받을 돈이 음수인데 입금이 없어 영원히 "입금 전"으로 남는다. PG가 다음 지급에서 빼는 방식은 가정이다'])
T(ST+'PG_FEE_CONTRACT', B, q=['WC-418'], add=[CD('EASY_PAY_PROVIDER_CD', '간편결제 제공사 코드', '제공사마다 계약 수수료가 다르다', 'Y')],
  idx=['함수 UK와 기간 겹침 검사에 제공사를 더함'], prob=['간편결제 수수료를 제공사별로 적을 수 없다'])
T(ST+'BANK_TRANSACTION', B, q=['WC-422', 'WC-432', 'WC-428', 'WC-429'], chk=['맞춤 대상에 협력사 환급(`SUPPLIER_REFUND`)을 더한다 (WC-429)', '같은 협력사의 지난 지급과 상대 계좌(가린 값)가 다르면 차이 건을 만든다 (WC-428)'],
  idx=["함수 UK `((CASE WHEN BANK_DIRECTION_CD = 'WITHDRAWAL' AND MATCH_STATUS_CD = 'MATCHED' THEN CONCAT(MATCHED_TABLE_NM, ':', MATCHED_ROW_ID) END))` (지급 1건에 맞는 출금은 하나)"],
  prob=['같은 지급을 두 번 보내도 두 출금이 모두 "맞음"이 된다. 두 번째 출금은 주인 없는 출금이나 차이 건으로 드러나야 한다'])
T(ST+'RECONCILIATION_RUN', B, q=['WC-424'], add=[
  FK('SUPERSEDED_BY_SETTLEMENT_RUN_ID', '이 실행을 대신한 실행 식별 번호', 'SCM_SETTLEMENT_RECONCILIATION_RUN', '다시 돌리면 앞 실행의 미해결 차이가 남아 마감 때 두 번 세어진다', c='UK')],
  prob=['같은 기간을 다시 대사하면 앞 실행의 차이 건을 어떻게 할지 정하지 않았다'])
T(ST+'RECONCILIATION_DIFFERENCE', B, q=['WC-424'], chk=['상태에 "대체됨"을 더한다. 마감의 미해결 건수는 대체되지 않은 실행의 차이만 센다', '이미 사람이 처리한 차이는 대체하지 않고, 새 실행이 같은 대상을 만들지 않는다'],
  prob=['다시 대사하면 같은 차이가 두 건이 된다'])
T(ST+'AFFILIATE', B, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T(ST+'AFFILIATE_PAYOUT', B, q=['WC-420', 'WC-432'], add=[
  A('RETURN_COMMISSION_AMT', '반품 차감 수수료', '반품은 팔았을 때의 수수료율로 뺀다', c='CK (>= 0)'),
  TS('TRANSFER_STARTED_AT', '이체 시작 일시', '보내고 답을 못 받았을 때 다시 보내지 않고 먼저 조회. 예치금 출금과 같은 방식 (결제 PYC-213 A)')],
  chk=['`COMMISSION_AMT = 대상 매출 × 적용 수수료율(버림) - RETURN_COMMISSION_AMT` (앱 계산 + 매일 검증)', "`AFFILIATE_PAYOUT_STATUS_CD <> 'TRANSFERRING' OR (TRANSFER_STARTED_AT IS NOT NULL AND TRANSFER_REFERENCE_NO IS NOT NULL)`"],
  prob=['수수료율을 5%에서 7%로 올린 뒤 예전 주문이 반품되면, 5만 원을 주고 7만 원을 뺀다', '이체 결과를 못 받았을 때 얼마나 지났는지 알 수 없다'])
T(ST+'MONTHLY_CLOSING', B, prob=['더할 이유가 있는 칸을 찾지 못했다'], note='유지')
T(ST+'MONTHLY_BALANCE', B, q=['WC-423', 'WC-433'], drop=['INCREASE_AMT', 'DECREASE_AMT'], add=[
  FK('SETTLEMENT_CLOSING_ID', '월 정산 마감 식별 번호', 'SCM_SETTLEMENT_MONTHLY_CLOSING', '어느 마감의 값인지, 보관 기산', 'N'),
  A('EARNED_AMT', '새로 생긴 금액', '예치금 입금, 적립, 출발한 운임'), A('RESTORED_AMT', '되돌아온 금액', '주문 취소로 돌려준 사용분'),
  A('USED_AMT', '쓴 금액', '주문에 쓴 돈, 매출로 인식한 운임'), A('WITHDRAWN_AMT', '출금 금액', '예치금만. 사용과 회계 계정이 다름'),
  A('REVOKED_AMT', '회수 금액', '반품으로 거둔 적립금'), A('ADJUSTED_AMT', '조정 금액', '관리자 지급·차감 (부호 있음)'),
  A('LEDGER_TOTAL_AMT', '그 달 원천 원장 증감 합계', '이유별 금액과 대조한 값을 남김. 처음부터의 합계가 아니라 그 달 것만 더한다. 원장이 5년 뒤 지워져도 맞기 때문이다')],
  chk=['`CLOSING_BALANCE_AMT = OPENING_BALANCE_AMT + EARNED_AMT + RESTORED_AMT - USED_AMT - WITHDRAWN_AMT - REVOKED_AMT - EXPIRED_AMT + ADJUSTED_AMT`', '`LEDGER_TOTAL_AMT = CLOSING_BALANCE_AMT - OPENING_BALANCE_AMT`', '이번 달 월초 = 앞 달 월말 (매일 검증)', "`BALANCE_TYPE_CD = 'DEPOSIT' OR WITHDRAWN_AMT = 0`", '금액 칸에는 `>= 0`을 걸지 않는다 (WC-425와 같은 이유)'],
  prob=['전체 14개로 기준 미달', '감소가 사용인지 출금인지 나뉘지 않는다. 설명의 예시(사용 0.8억, 출금 0.2억)도 이 칸으로는 적을 수 없다'])
T(ST+'MONTHLY_VAT', B, q=['WC-421', 'WC-423'], add=[
  FK('SETTLEMENT_CLOSING_ID', '월 정산 마감 식별 번호', 'SCM_SETTLEMENT_MONTHLY_CLOSING', '어느 마감의 값인지, 보관 기산', 'N'),
  A('ISSUED_SUPPLY_AMT', '발급 공급가액', '취소 전 금액. 카드사·국세청 자료와 바로 비교'), A('ISSUED_VAT_AMT', '발급 부가세', '같음'),
  A('CANCELED_SUPPLY_AMT', '취소 공급가액', '취소·수정 증빙분'), A('CANCELED_VAT_AMT', '취소 부가세', '같음'), Q('CANCELED_CNT', '취소 건수', '같음')],
  chk=['`SUPPLY_AMT = ISSUED_SUPPLY_AMT - CANCELED_SUPPLY_AMT AND VAT_AMT = ISSUED_VAT_AMT - CANCELED_VAT_AMT`', '줄 구분에 경비 매입(`EXPENSE_PURCHASE`)을 더한다 (WC-421)'],
  prob=['전체 17개로 기준 미달', '매입세액이 협력사 대금과 수입 부가세뿐이다', '발급과 취소가 합쳐져 있어 카드사 자료와 건건이 비교할 수 없다'])
T(ST+'JOURNAL_SUMMARY', B, q=['WC-423'], add=[
  ('JOURNAL_LINE_SN', '전표 줄 순번', 'INT', 'N', '', 'UK, CK (>= 1)', '회계 시스템에 올린 줄과 짝을 맞춤'),
  ('EXTERNAL_ACCOUNT_NO', '회계 시스템 계정 번호', 'VARCHAR(20)', 'N', '', '', '넘길 때의 번호 사본. 공통코드의 번호는 나중에 바뀔 수 있다'),
  CD('JOURNAL_SOURCE_CD', '전기 원천 코드', '매출·원가·운임·수수료·매입·지급·조정. 틀렸을 때 볼 곳'),
  FK('EXTERNAL_VENDOR_ID', '거래처 외부 업체 식별 번호', 'SYS_EXTERNAL_VENDOR', '외상매입금은 거래처마다 잔액을 맞춘다'),
  Q('SOURCE_ROW_CNT', '원천 행 수', '빠진 행 찾기'), TS('CALCULATED_AT', '계산 일시', '마감을 취소하고 다시 만든 것인지', 'N')],
  idx=['함수 UK에 원천과 거래처를 더함'],
  prob=['전체 16개로 기준 미달', '외상매입금이 협력사별로 나뉘지 않아 거래처 잔액을 맞출 수 없다', '금액이 틀렸을 때 어느 원장을 볼지 알 수 없다'])

# 이름 변경 후보 (명명 규칙 NS). 확정은 1번과 조율한 뒤
RENAME_TABLE = {'SCM_SHIPMENT': 'SCM_CARGO_SHIPMENT', 'SCM_SHIPMENT_ITEM': 'SCM_CARGO_SHIPMENT_ITEM',
  'SCM_SETTLEMENT_SHIPPING_COST_ALLOCATION': 'SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION', 'SCM_SETTLEMENT_SKU_MONTHLY_COST': 'SCM_SETTLEMENT_ITEM_MONTHLY_COST'}
