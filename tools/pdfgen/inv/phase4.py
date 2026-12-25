# 운영자재 4차: 현재고, 원장, 월말 기록 (10번 2026-12-25). inv/data.py 끝에서 실행한다. 4차 표 3개만 고친다.
# 사용자 승인 2026-12-25 09:57 (1번 창): IC-601 A(필요한 칸만), IC-602 A. 사은품 월말 기록 IC-550 A와 이름과 규칙을 맞춘다.
# 창고 이동은 IC-603 A (사용자 2026-12-25 11:54)
import p4_core as _P4
_SS, _SL, _SM = (_P4.by(T)['INV_SUPPLY_' + n] for n in ('STOCK', 'LEDGER', 'MONTHLY_SNAPSHOT'))
_SS['cols'] += [('운영', [
  ('ORDER_LOT_QTY', '1회 구매 수량', 'Order Lot Quantity', 'INT', 'Y', '', 'CK (1 이상)', '리오더 기준에 닿았을 때 살 수량 (IC-601 A).'),
  ('WAREHOUSE_LOCATION_ID', '대표 로케이션 식별 번호', 'Warehouse Location Identifier', 'BIGINT', 'Y', '', 'FK → `SCM_WAREHOUSE_LOCATION`', '하루 포장재 사용량을 뺄 선반. 같은 창고의 선반인지는 앱 검사 (IC-601 A).'),
  ('LAST_COUNTED_AT', '마지막 실사 일시', 'Last Counted At', 'DATETIME(6)', 'Y', '', '', '세어 보니 맞았으면 원장 행이 생기지 않아 여기에만 남는다 (IC-601 A).'),
  ('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (0 이상)', '관리자가 리오더 기준, 구매 수량, 선반을 고칠 때 1 올린다. 수량 변경은 올리지 않는다 (IC-601 A).')])]
_SS['idx'].append('IX `IX_INV_SUPPLY_STOCK_WAREHOUSE_LOCATION_ID` (`WAREHOUSE_LOCATION_ID`, FK)')
_P4.rename(_SL, {a + '_ADMIN_USER_ID': a + '_BY_ADMIN_USER_ID' for a in ('REQUESTED', 'APPROVED')})
_P4.edit(_SL, 'DISPOSAL_WORK_ID', add='업체 반품과 매각도 이 칸을 쓴다 (IC-602 A).')
_S = "(CASE WHEN REVERSED_SUPPLY_LEDGER_ID IS NULL THEN NORMAL_DELTA_QTY ELSE -NORMAL_DELTA_QTY END)"
_SL['check'] = [
 "`(RECEIPT_ID IS NOT NULL) = (SUPPLY_LEDGER_REASON_CD = 'PURCHASE_INBOUND') AND (CLAIM_ITEM_ID IS NOT NULL) = (SUPPLY_LEDGER_REASON_CD = 'REPAIR_MATERIAL_USE') AND (DISPOSAL_WORK_ID IS NOT NULL) = (SUPPLY_LEDGER_REASON_CD IN ('DISPOSAL', 'VENDOR_RETURN', 'BULK_SALE')) AND (STOCK_EXCEPTION_ID IS NOT NULL) = (SUPPLY_LEDGER_REASON_CD = 'STOCKTAKE_ADJUSTMENT')` (사유마다 재고를 바꾼 처리 하나. 포장재 사용과 기초 재고는 모두 비움, IC-602 A)",
 "`NORMAL_DELTA_QTY <> 0`",
 f"`SUPPLY_LEDGER_REASON_CD = 'STOCKTAKE_ADJUSTMENT' OR (SUPPLY_LEDGER_REASON_CD IN ('PURCHASE_INBOUND', 'OPENING_STOCK', 'TRANSFER_IN') AND {_S} > 0) OR (SUPPLY_LEDGER_REASON_CD NOT IN ('PURCHASE_INBOUND', 'OPENING_STOCK', 'TRANSFER_IN') AND {_S} < 0)` (사유별 방향. 정정 행은 반대)",
 "`(INBOUND_PLAN_ID IS NOT NULL) = (SUPPLY_LEDGER_REASON_CD = 'PURCHASE_INBOUND')`",
 "`BUSINESS_DT <= DATE(CREATED_AT)`",
 "`(SUPPLY_LEDGER_REASON_CD = 'STOCKTAKE_ADJUSTMENT') = (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL) AND (REQUESTED_BY_ADMIN_USER_ID IS NULL) = (APPROVAL_THRESHOLD_QTY IS NULL) AND (REQUESTED_BY_ADMIN_USER_ID IS NULL) = (ADJUSTMENT_DETAIL_REASON_CD IS NULL)` (실사 조정이면 요청자, 기준 수량, 세부 사유 필수, IC-118 A)",
 "`(APPROVED_BY_ADMIN_USER_ID IS NULL OR (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID)) AND (APPROVAL_THRESHOLD_QTY IS NULL OR ABS(NORMAL_DELTA_QTY) <= APPROVAL_THRESHOLD_QTY OR APPROVED_BY_ADMIN_USER_ID IS NOT NULL)` (자기 승인 금지, 기준을 넘으면 승인 필수, IC-111 A)",
 f"`ADJUSTMENT_DETAIL_REASON_CD IS NULL OR (ADJUSTMENT_DETAIL_REASON_CD IN ('LOSS', 'DAMAGE') AND {_S} < 0) OR (ADJUSTMENT_DETAIL_REASON_CD = 'FOUND' AND {_S} > 0) OR ADJUSTMENT_DETAIL_REASON_CD NOT IN ('LOSS', 'DAMAGE', 'FOUND')` (IC-113 A)",
 "`REVERSED_SUPPLY_LEDGER_ID IS NULL OR REASON_NOTE_CN IS NOT NULL` (정정이면 사유)",
 '테이블 간 조건 (앱 검사 + 매일 검증, IC-526 A, IC-602 A): 포장재 사용은 포장재 품목만, 수선 사용은 수선 부자재만. 업체 반품, 매각, 폐기는 처분 작업의 종류와 같아야 하고, 처분 작업 줄의 수량 합계와 원장 증감이 같아야 한다. 업체 반품은 업체 반품·차감 건과 매입 원장의 줄어든 금액까지 이어져야 한다. 정정 행은 원래 행과 사유, 현재고, 수량이 같다']
_SL['cols'].append(('창고 이동', [
  ('STOCK_TRANSFER_NO', '재고 이동 번호', 'Stock Transfer Number', 'VARCHAR(13)', 'Y', '', 'CK (형식), CK (테이블 수준)', '`TF` + 연월일 6자리 + `-` + 순번 4자리. 이동 하나의 보냄, 받음, 분실 정리, 파손 폐기, 정정이 모두 같은 번호를 갖는다 (IC-603 A).'),
  ('COUNTERPART_SUPPLY_STOCK_ID', '상대 창고의 운영자재 현재고 식별 번호', 'Counterpart Supply Stock Identifier', 'BIGINT', 'Y', '', 'FK → `INV_SUPPLY_STOCK`, CK (테이블 수준)', '보낸 줄이면 받을 창고, 받은 줄이면 보낸 창고. 같은 품목의 다른 창고인지는 앱 검사 (IC-603 A).')]))
_SL['check'] += ["`(SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN')) = (COUNTERPART_SUPPLY_STOCK_ID IS NOT NULL) AND (COUNTERPART_SUPPLY_STOCK_ID IS NULL OR COUNTERPART_SUPPLY_STOCK_ID <> SUPPLY_STOCK_ID)` (상대는 다른 현재고, IC-603 A)",
 "`(SUPPLY_LEDGER_REASON_CD NOT IN ('TRANSFER_OUT', 'TRANSFER_IN') OR STOCK_TRANSFER_NO IS NOT NULL) AND (STOCK_TRANSFER_NO IS NULL OR SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN', 'STOCKTAKE_ADJUSTMENT', 'DISPOSAL'))` (이동 줄은 번호 필수, IC-603 A)",
 "`STOCK_TRANSFER_NO IS NULL OR STOCK_TRANSFER_NO REGEXP '^TF[0-9]{6}-[0-9]{4}$'` (IC-603 A)",
 '창고 이동 (IC-603 A): 받음, 분실 정리, 취소는 보낸 줄을 `FOR UPDATE`로 먼저 잠그고, 같은 트랜잭션에서 받은 합 + 이번 수량 ≤ 보낸 수량을 확인한 뒤에만 넣는다. 넘으면 그 트랜잭션을 거절한다. 매일 검증은 덧붙인 확인일 뿐이다. 취소는 받은 줄이 하나도 없을 때 보낸 줄의 정정 행 하나로만 한다']
_SL['idx'] += ['IX `IX_INV_SUPPLY_LEDGER_STOCK_TRANSFER_NO` (`STOCK_TRANSFER_NO`)', 'IX `IX_INV_SUPPLY_LEDGER_COUNTERPART_SUPPLY_STOCK_ID` (`COUNTERPART_SUPPLY_STOCK_ID`, FK)']
_P4.edit(_SL, 'LEDGER_KEY_VAL', add='창고 이동은 `TRANSFER_OUT:{이동 번호}`(이동마다 한 번), `TRANSFER_IN:{이동 번호}:{요청 키}`(같은 요청을 두 번 보내도 한 번) (IC-603 A).')
_P4.take(_SM, ['MONTH_INBOUND_QTY', 'MONTH_USE_QTY', 'MONTH_DISPOSAL_QTY', 'MONTH_ADJUST_QTY'])
_m = lambda n, ko, en, d: (n, ko, en, 'INT', 'N', '0', '', d + ' 앞 달의 잘못을 이번 달에 되돌리면 음수가 될 수 있다 (IC-601 A, IC-550 A와 같은 규칙).')
_SM['cols'] = [(g, cs) for g, cs in _SM['cols'] if cs] + [('월 수불', [
  ('OPENING_NORMAL_QTY', '월초 정상 수량', 'Opening Normal Quantity', 'INT', 'N', '0', 'CK (0 이상)', '앞 달 월말 수량. 행 하나로 월말 수량을 검산한다 (IC-601 A).'),
  _m('MONTH_INITIAL_STOCK_QTY', '월 기초 재고 입력 수량', 'Month Initial Stock Quantity', '산 것과 처음 넣은 것을 가른다.'),
  _m('MONTH_PURCHASE_QTY', '월 구매 입고 수량', 'Month Purchase Quantity', '구매 금액과 맞춘다.'),
  _m('MONTH_PACKAGING_USE_QTY', '월 포장재 사용 수량', 'Month Packaging Use Quantity', '운반비로 보낸다 (WC-59 A). 쓴 수량을 양수로 적는다.'),
  _m('MONTH_REPAIR_USE_QTY', '월 수선 사용 수량', 'Month Repair Use Quantity', '수선비로 보낸다 (WC-59 A). 쓴 수량을 양수로 적는다.'),
  _m('MONTH_SCRAP_QTY', '월 폐기 수량', 'Month Scrap Quantity', '손실로 잡는 수량. 양수로 적는다.'),
  _m('MONTH_VENDOR_RETURN_QTY', '월 업체 반품 수량', 'Month Vendor Return Quantity', '업체에서 돌려받을 금액의 근거라 폐기와 나눈다 (IC-602 A). 양수로 적는다.'),
  _m('MONTH_BULK_SALE_QTY', '월 매각 수량', 'Month Bulk Sale Quantity', '판 금액과 맞춘다 (IC-602 A). 양수로 적는다.'),
  _m('MONTH_TRANSFER_NET_QTY', '월 창고 이동 순증감 수량', 'Month Warehouse Transfer Net Quantity', '받은 수 − 보낸 수. 모든 창고를 더한 값이 0이 아니면 그만큼 이동 중이다 (IC-603 A).'),
  _m('MONTH_ADJUST_NORMAL_QTY', '월 실사 조정 수량', 'Month Stocktake Adjustment Quantity', '찾은 것은 +, 잃은 것은 −.')])]
_SM['check'] = ['`NORMAL_QTY >= 0`', '`OPENING_NORMAL_QTY >= 0`',
 '`NORMAL_QTY = OPENING_NORMAL_QTY + MONTH_INITIAL_STOCK_QTY + MONTH_PURCHASE_QTY - MONTH_PACKAGING_USE_QTY - MONTH_REPAIR_USE_QTY - MONTH_SCRAP_QTY - MONTH_VENDOR_RETURN_QTY - MONTH_BULK_SALE_QTY + MONTH_ADJUST_NORMAL_QTY + MONTH_TRANSFER_NET_QTY` (행 하나로 검산, IC-601 A)']
_n = max(v[4] for v in CODES['SUPPLY_LEDGER_REASON_CD'])
CODES['SUPPLY_LEDGER_REASON_CD'] = list(CODES['SUPPLY_LEDGER_REASON_CD']) + [
 ('VENDOR_RETURN', '업체 반품', 'Vendor Return', '정상 −. 재고를 바꾼 처리는 창고 처분 작업. 손실이 아니라 매입 원장에서 줄어든 금액과 이어진다. `ATTR1` 매입 차감, `ATTR2` N (IC-602 A)', _n + 1),
 ('BULK_SALE', '매각', 'Bulk Sale', '정상 −. 재고를 바꾼 처리는 창고 처분 작업. `ATTR1` 매각 원가, `ATTR2` N. 정산 표가 생기기 전에는 서버가 막는다 (IC-602 A)', _n + 2),
 ('TRANSFER_OUT', '창고 이동 보냄', 'Warehouse Transfer Out', '정상 −. 다른 창고로 보냄. 회사 재고는 그대로라 비용이 아니다. `ATTR1` 해당 없음, `ATTR2` N (IC-603 A)', _n + 3),
 ('TRANSFER_IN', '창고 이동 받음', 'Warehouse Transfer In', '정상 +. 부분 도착이면 도착마다 한 줄. `ATTR1` 해당 없음, `ATTR2` N (IC-603 A)', _n + 4)]
for _t, _b in ((_SS, 'IC-601 A'), (_SL, 'IC-602 A, IC-603 A'), (_SM, 'IC-601 A, IC-602 A')): _t['basis'] += ', ' + _b
P4_COUNT = {'INV_SUPPLY_STOCK': 16, 'INV_SUPPLY_LEDGER': 25, 'INV_SUPPLY_MONTHLY_SNAPSHOT': 20}
for _n, _k in P4_COUNT.items(): assert _P4.count(_P4.by(T)[_n]) == _k, (_n, _P4.count(_P4.by(T)[_n]), _k)
