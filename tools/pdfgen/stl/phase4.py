# 정산 4차 확정 (10번 2026-12-25). data.py 끝에서 실행한다. 근거: docs/db/4차재설계/초안_정산.md, 보완검토_2026-12-24.md, 확정_정산20표.md
# 사용자 승인 (1번 창): WC-424 A+공통, WC-432 A (08:12), WC-427 A (09:57), WC-405·418~423·425·431·433 A (11:20), WC-434 A (11:18)
import sys as _sys4
_sys4.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
import p4_core as _P4
_B4 = _P4.by(T)
_t = lambda n: _B4[P + n]
_ADMN = 'SYS_ADMIN_USER'
def _add(t, g, cs):  # 그룹 끝에 칸을 더한다. 그룹이 없으면 만든다
    for i, (k, r) in enumerate(t['cols']):
        if k == g: t['cols'][i] = (k, list(r) + cs); return
    t['cols'] = list(t['cols']) + [(g, cs)]
# --- 이름 (WC-427 A)
_RT = {P + 'SHIPPING_COST_ALLOCATION': P + 'FREIGHT_COST_ALLOCATION', P + 'SKU_MONTHLY_COST': P + 'ITEM_MONTHLY_COST'}
def _rt(s):
    for a, b in _RT.items(): s = s.replace(a, b)
    return s
for _x in T:
    _x['t'] = _rt(_x['t'])
    _x['cols'] = [(g, [tuple(_rt(v) if isinstance(v, str) else v for v in c) for c in cs]) for g, cs in _x['cols']]
    for _k in ('check', 'idx'): _x[_k] = [_rt(s) for s in _x[_k]]
    for _k in ('desc', 'basis', 'pk', 'delete', 'part', 'keep'):
        if isinstance(_x.get(_k), str): _x[_k] = _rt(_x[_k])
TABLE_GROUPS = [(g, [_rt(n) for n in ns]) for g, ns in TABLE_GROUPS]
_B4 = _P4.by(T)
_P4.rename(_t('FREIGHT_COST_ALLOCATION'), {'SHIPPING_COST_ALLOCATION_ID': 'FREIGHT_COST_ALLOCATION_ID', 'WAYBILL_ID': 'SHIPMENT_WAYBILL_ID', 'RESHIP_CAUSE_CD': 'RESHIPMENT_CAUSE_CD'})
_x = _t('FREIGHT_COST_ALLOCATION')  # 회수 운송장 칸은 그대로 (rename이 이름 뒤쪽도 바꾼다)
_fx = lambda s: s.replace('PICKUP_SHIPMENT_WAYBILL_ID', 'PICKUP_WAYBILL_ID') if isinstance(s, str) else s
_x['cols'] = [(g, [tuple(_fx(v) for v in c) for c in cs]) for g, cs in _x['cols']]
for _k in ('check', 'idx'): _x[_k] = [_fx(s) for s in _x[_k]]
_t('FREIGHT_COST_ALLOCATION')['en'] = 'Settlement Freight Cost Allocation'
CODES['RESHIPMENT_CAUSE_CD'] = CODES.pop('RESHIP_CAUSE_CD')
LATE_VALS = [('RESHIPMENT_CAUSE', b) if a == 'RESHIP_CAUSE' else (a, b) for a, b in LATE_VALS]
_P4.rename(_t('ITEM_MONTHLY_COST'), {'SKU_MONTHLY_COST_ID': 'ITEM_MONTHLY_COST_ID'})
_P4.rename(_t('ADJUSTMENT_LEDGER'), {'REQUEST_ADMIN_USER_ID': 'REQUESTED_BY_ADMIN_USER_ID', 'APPROVER_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID'})
_P4.rename(_t('EXTERNAL_FILE'), {'UPLOAD_ADMIN_USER_ID': 'UPLOADED_BY_ADMIN_USER_ID'})
_P4.rename(_t('RECONCILIATION_RUN'), {'RUN_ADMIN_USER_ID': 'EXECUTED_BY_ADMIN_USER_ID'})
_P4.rename(_t('RECONCILIATION_DIFFERENCE'), {'HANDLER_ADMIN_USER_ID': 'RESPONSIBLE_ADMIN_USER_ID'})
_P4.rename(_t('AFFILIATE_PAYOUT'), {'REQUEST_ADMIN_USER_ID': 'REQUESTED_BY_ADMIN_USER_ID', 'APPROVER_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID'})
_P4.rename(_t('MONTHLY_CLOSING'), {'CLOSE_ADMIN_USER_ID': 'CLOSED_BY_ADMIN_USER_ID', 'PRE_CLOSE_ADMIN_USER_ID': 'PRE_CLOSED_BY_ADMIN_USER_ID',
                                   'HAND_OVER_ADMIN_USER_ID': 'HANDED_OVER_BY_ADMIN_USER_ID', 'FINALIZE_ADMIN_USER_ID': 'FINALIZED_BY_ADMIN_USER_ID'})
for _x in T:  # 행 버전 타입은 1차와 같게
    if any(c[0] == 'ROW_VER' for c in _P4.cols(_x)): _P4.edit(_x, 'ROW_VER', typ='BIGINT')
# --- 1. 매출 인식 원장: 배송비 구분 (WC-431 A, 35 → 37)
_x = _t('REVENUE_LEDGER')
_add(_x, '원천', [cd('FEE_TYPE_CD', '배송비·클레임 비용 구분 코드', 'Fee Type Code', 'Y', ck='CK (값 목록), CK (테이블 수준)', desc='배송비와 클레임 비용 줄이 무엇의 돈인지. 환불하고 되돌리는 줄도 원래 구분을 그대로 적는다 (WC-431 A).'),
                 ref('REFUND_REQUEST_ID', '근거 환불 요청 식별 번호', 'Source Refund Request Identifier', desc='환불로 생긴 배송비 줄이면 결제 환불 요청. 환불액이 0원이면 환불 요청이 없어 비고, 그때 키는 주문 번호로 만든다.', extra='CK (테이블 수준)')])
_x['check'] += ["`(REVENUE_EVENT_CD NOT IN ('DELIVERY_FEE', 'CLAIM_FEE') OR FEE_TYPE_CD IS NOT NULL) AND (FEE_TYPE_CD IS NULL OR REVENUE_EVENT_CD IN ('DELIVERY_FEE', 'CLAIM_FEE', 'CORRECTION'))` (배송비와 클레임 비용은 구분 필수, WC-431 A)",
 "`(REVENUE_EVENT_CD <> 'DELIVERY_FEE' OR FEE_TYPE_CD IN ('BASE', 'REMOTE_AREA', 'WAIVED_REBILL')) AND (REVENUE_EVENT_CD <> 'CLAIM_FEE' OR FEE_TYPE_CD IN ('RETURN_DELIVERY', 'EXCHANGE_DELIVERY', 'REPAIR'))` (사건과 구분의 짝)",
 "`REVENUE_EVENT_CD NOT IN ('DELIVERY_FEE', 'CLAIM_FEE') OR NET_REVENUE_AMT >= 0 OR ORIGINAL_REVENUE_LEDGER_ID IS NOT NULL` (돌려준 배송비는 원래 줄을 가리킴)",
 "`REFUND_REQUEST_ID IS NULL OR FEE_TYPE_CD IS NOT NULL`",
 "`REVENUE_EVENT_CD <> 'RECOGNITION' OR (RECOGNIZED_QTY >= 1 AND GROSS_SALES_AMT >= 0 AND DISCOUNT_AMT >= 0 AND POINT_USED_AMT >= 0 AND NET_REVENUE_AMT >= 0 AND VAT_AMT >= 0 AND (COST_AMT IS NULL OR COST_AMT >= 0))` (인식은 모두 0 이상, 2026-12-25 27번)",
 "`REVENUE_EVENT_CD NOT IN ('RECOGNITION_REVERSAL', 'RETURN') OR (RECOGNIZED_QTY <= -1 AND GROSS_SALES_AMT <= 0 AND DISCOUNT_AMT <= 0 AND POINT_USED_AMT <= 0 AND NET_REVENUE_AMT <= 0 AND VAT_AMT <= 0 AND (COST_AMT IS NULL OR COST_AMT <= 0))` (되돌림과 반품은 모두 0 이하. 정정만 부호가 자유)",
 "`REVENUE_EVENT_CD NOT IN ('DELIVERY_FEE', 'CLAIM_FEE') OR RECOGNIZED_QTY = 0` (배송비와 클레임 비용은 수량 없음)"]
_P4.edit(_x, 'LEDGER_KEY_VAL', add='배송비 키: `DELIVERY_FEE:{BASE 또는 REMOTE_AREA}:{주문 ID}:{배송 완료 이력 ID}`, `DELIVERY_FEE:WAIVED:{주문 ID}`(무료배송 조건이 깨져 받은 것, 주문마다 한 번), `CLAIM_FEE:{구분}:{클레임 ID}`, 환불 `FEE_REFUND:{원래 원장 ID}:{환불 요청 ID}`, 되돌림 `REVERSE_FEE:{원래 원장 ID}:{이력 ID}` (WC-431 A).')
_x['idx'].append('IX `IX_SCM_SETTLEMENT_REVENUE_LEDGER_REFUND_REQUEST_ID` (`REFUND_REQUEST_ID`)')
CODES['FEE_TYPE_CD'] = vals(('BASE', '기본 배송비', 'Base Delivery Fee', '처음 주문 때 낸 것'), ('REMOTE_AREA', '도서산간 추가 배송비', 'Remote Area Delivery Fee', ''), ('WAIVED_REBILL', '조건이 깨져 받은 배송비', 'Waived Fee Rebilled', '반품 뒤 무료배송 기준 아래가 돼 환불에서 뺀 것 (주문 OC-373 B)'),
  ('RETURN_DELIVERY', '반품 배송비', 'Return Delivery Fee', ''), ('EXCHANGE_DELIVERY', '교환 배송비', 'Exchange Delivery Fee', ''), ('REPAIR', '수선비', 'Repair Fee', ''))
# --- 4. 품목 월 원가 (WC-425 A, WC-433 A, 24 → 25)
_x = _t('ITEM_MONTHLY_COST')
_add(_x, '평균 단가', [cd('OPENING_BASIS_CD', '월초 값 근거 코드', 'Opening Basis Code', 'N', n=20, d="'PREVIOUS_MONTH'", desc='월초 수량과 금액이 어디서 왔는지 (WC-433 A).')])
for _n in ('INBOUND_QTY', 'INBOUND_AMT'): _P4.edit(_x, _n, cons='', add='앞 달 입고를 이번 달에 정정하면 0보다 작을 수 있다. 그때는 원래 달이 다른 정정 행이 원장에 있어야 한다(매일 검증). 월초와 월말은 0 아래로 내려가지 않는다 (WC-425 A).')
_P4.edit(_x, 'AVERAGE_UNIT_COST_AMT', add='월초 수량 + 입고 수량이 0 이하이면 앞 달 단가를 쓴다 (WC-425 A).')
_x['check'].append("`CLOSING_QTY > 0 OR CLOSING_AMT = 0` (남은 물건이 없으면 금액도 없음, WC-425 A)")
_add(_x, '평균 단가', [cd('COST_BASIS_STATUS_CD', '원가 확인 상태 코드', 'Cost Basis Status Code', 'N', n=20, desc='미확인이면 단가와 금액을 비우고 0으로 적지 않는다. 추정 승인은 처음 값 표에서 다른 관리자가 근거를 보고 승인한 단가를 쓴 품목이다. 미확인이 하나라도 있으면 그달은 가마감까지만 된다: 확정 마감 트랜잭션이 이 달의 행을 잠그고 센다 (WC-443 A).')])
_P4.edit(_x, 'AVERAGE_UNIT_COST_AMT', null='Y', dflt='', cons='CK (0 이상), CK (테이블 수준)', add='미확인이면 비운다 (WC-443 A).')
for _c in ('OPENING_AMT', 'COST_OF_GOODS_SOLD_AMT', 'OTHER_OUT_AMT', 'CLOSING_AMT'): _P4.edit(_x, _c, null='Y', dflt='', add='미확인이면 비운다 (WC-443 A).')
_x['check'].append("`(COST_BASIS_STATUS_CD = 'UNKNOWN') = (AVERAGE_UNIT_COST_AMT IS NULL) AND (AVERAGE_UNIT_COST_AMT IS NULL) = (OPENING_AMT IS NULL) AND (AVERAGE_UNIT_COST_AMT IS NULL) = (COST_OF_GOODS_SOLD_AMT IS NULL) AND (AVERAGE_UNIT_COST_AMT IS NULL) = (OTHER_OUT_AMT IS NULL) AND (AVERAGE_UNIT_COST_AMT IS NULL) = (CLOSING_AMT IS NULL)` (모르는 원가는 0이 아니라 비움, WC-443 A)")
CODES['COST_BASIS_STATUS_CD'] = vals(('CONFIRMED', '확인됨', 'Confirmed', '입고 원가나 서류로 확인'), ('ESTIMATED', '추정 승인', 'Approved Estimate', '근거 있는 추정값을 다른 관리자가 승인'), ('UNKNOWN', '미확인', 'Unknown', '단가와 금액을 비움. 확정 마감 불가'))
CODES['OPENING_BASIS_CD'] = vals(('PREVIOUS_MONTH', '앞 달 월말', 'Previous Month Closing', ''), ('OPENING_BALANCE', '처음 넣은 값', 'Opening Balance', '정산을 처음 여는 달. 처음 값 표의 승인한 줄'), ('NEW_ITEM', '새 품목', 'New Item', '월초 0'))
# --- 5. 손실·조정 원장 (WC-405 A, 23 → 24)
_x = _t('ADJUSTMENT_LEDGER')
_add(_x, '원인', [yn('CORRECTION_YN', '정정 행 여부', 'Correction Yes or No', 'N', 'Y면 원래 행을 반대 금액으로 되돌리는 줄이다. 완료한 매각과 손실은 고치거나 지우지 않고 이 줄로만 바로잡는다 (WC-405 A).')])
_P4.swap(_x, 'check', "`(ADJUSTMENT_TYPE_CD IN ('FOREIGN_EXCHANGE_DIFFERENCE', 'BULK_SALE')) = ", "`(ADJUSTMENT_TYPE_CD IN ('FOREIGN_EXCHANGE_DIFFERENCE', 'BULK_SALE') AND CORRECTION_YN = 'N') = (APPROVED_BY_ADMIN_USER_ID IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL)` (환차손익과 일괄 매각의 처음 줄만 승인 없음. 정정은 늘 승인, WC-69 A, WC-270 A, WC-405 A)")
_P4.swap(_x, 'check', "`(ADJUSTMENT_TYPE_CD = 'BULK_SALE') = (BOOK_VALUE_AMT", "`(ADJUSTMENT_TYPE_CD = 'BULK_SALE') = (BOOK_VALUE_AMT IS NOT NULL) AND (ADJUSTMENT_TYPE_CD <> 'BULK_SALE' OR (SOURCE_TABLE_NM IS NOT NULL AND SOURCE_TABLE_NM = 'SCM_DISPOSAL_WORK' AND (ADJUSTMENT_AMT < 0) = (CORRECTION_YN = 'N')))` (매각은 장부가 필수, 처음은 음수·정정은 양수, WC-270 A, WC-405 A)")
_P4.swap(_x, 'check', "`(ADJUSTMENT_TYPE_CD = 'LOSS_RECOVERY') = (ORIGINAL", "`(ADJUSTMENT_TYPE_CD = 'LOSS_RECOVERY' OR CORRECTION_YN = 'Y') = (ORIGINAL_ADJUSTMENT_LEDGER_ID IS NOT NULL) AND (ADJUSTMENT_TYPE_CD <> 'LOSS_RECOVERY' OR (ADJUSTMENT_AMT < 0) = (CORRECTION_YN = 'N'))` (회수와 정정은 원래 줄 필수, WC-405 A)")
_add(_x, '금액', [('CURRENCY_CD', '회수 통화 코드', 'Recovery Currency Code', 'CHAR(3)', 'Y', '', 'CK (테이블 수준)', '손실 회수금이나 그 수수료가 외화였을 때만. 원화로 생긴 줄은 비운다 (WC-455 A).'),
  ('FOREIGN_AMT', '회수 외화 금액', 'Recovery Foreign Amount', 'DECIMAL(18,4)', 'Y', '', 'CK (테이블 수준)', '조정 금액과 같은 부호. 환율은 두 금액에서 계산하고(조정 금액 ÷ 이 값) 적용 시점은 발생 일시(입금 일시)다. 예: 600달러가 840,000원이면 −600, −840,000, 환율 1,400 (WC-455 A).')])
_x['check'].append("`(CURRENCY_CD IS NULL) = (FOREIGN_AMT IS NULL) AND (CURRENCY_CD IS NULL OR (CURRENCY_CD <> 'KRW' AND ADJUSTMENT_TYPE_CD IN ('LOSS_RECOVERY', 'RECOVERY_FEE') AND FOREIGN_AMT <> 0 AND (FOREIGN_AMT < 0) = (ADJUSTMENT_AMT < 0)))` (외화는 회수와 그 수수료 줄에만, 부호가 같음, WC-455 A)")
_x['check'].append("`ADJUSTMENT_TYPE_CD <> 'RECOVERY_FEE' OR (SOURCE_TABLE_NM IS NOT NULL AND SOURCE_TABLE_NM = 'SCM_CARGO_LOSS_CLAIM' AND (ADJUSTMENT_AMT > 0) = (CORRECTION_YN = 'N'))` (수수료는 비용이라 양수, WC-455 A 조건)")
_x['idx'].append("UK 함수 인덱스: `UK_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_CORRECTION` `((CASE WHEN CORRECTION_YN = 'Y' THEN ORIGINAL_ADJUSTMENT_LEDGER_ID END))` (한 줄은 한 번만 정정)")
# --- 6. 받은 자료 파일: 경비 부가세 (WC-421 A, 23 → 27)
_x = _t('EXTERNAL_FILE')
_add(_x, '세금계산서', [won('SUPPLY_AMT', '청구 공급가액', 'Billed Supply Amount', '택배비, PG 수수료, 알림비의 부가세를 뺀 금액 (WC-421 A).', 'Y', 'CK (테이블 수준)'), won('VAT_AMT', '청구 부가세', 'Billed Value Added Tax', '실제로 공제되는지는 [확인 필요: 세무].', 'Y', 'CK (테이블 수준)'),
  ('TAX_INVOICE_APPROVAL_NO', '세금계산서 승인번호', 'Tax Invoice Approval Number', 'VARCHAR(30)', 'Y', '', 'UK, CK (테이블 수준)', '같은 세금계산서를 두 번 공제하지 않게 한다. 파일을 다시 받아 앞 파일이 대체되면 이 네 칸을 새 파일로 옮긴다.'),
  dt('TAX_INVOICE_ISSUED_DT', '세금계산서 작성 일자', 'Tax Invoice Issued Date', '부가세를 넣을 달.', ck='CK (테이블 수준)')])
_x['check'].append('`(SUPPLY_AMT IS NULL) = (VAT_AMT IS NULL) AND (TAX_INVOICE_APPROVAL_NO IS NULL) = (TAX_INVOICE_ISSUED_DT IS NULL) AND (TAX_INVOICE_APPROVAL_NO IS NULL OR SUPPLY_AMT IS NOT NULL)` (WC-421 A)')
_x['idx'].append('UK `UK_SCM_SETTLEMENT_EXTERNAL_FILE_TAX_INVOICE_APPROVAL_NO` (`TAX_INVOICE_APPROVAL_NO`)')
# --- 7~10. 청구 줄, PG 건별 내역·지급 합계·수수료 계약 (WC-422 A, WC-418 A, WC-419 A)
_t('EXTERNAL_FILE_LINE')['desc'] += ' 한 파일이나 여러 달에서 같은 송장을 두 번 청구하면 둘째 줄은 "다름"으로 두고 차이 건 "두 번 청구됨"을 만든다 (WC-422 A).'
_EP = lambda d: cd('EASY_PAY_PROVIDER_CD', '간편결제 제공사 코드', 'Easy Pay Provider Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)', desc=d)
_x = _t('PG_TRANSACTION'); _add(_x, '거래 정보', [_EP('간편결제면 필수. 제공사마다 수수료가 달라 기대 수수료를 제공사별로 계산한다. 결제 그룹 재사용 (WC-418 A).')])
_x['check'].append("`(PAYMENT_METHOD_CD = 'EASY_PAY') = (EASY_PAY_PROVIDER_CD IS NOT NULL)` (WC-418 A)")
_x = _t('PG_FEE_CONTRACT'); _add(_x, '식별', [_EP('간편결제 계약이면 필수. 제공사와 적용 기간마다 한 행 (WC-418 A).')])
_x['check'].append("`(PAYMENT_METHOD_CD = 'EASY_PAY') = (EASY_PAY_PROVIDER_CD IS NOT NULL)` (WC-418 A)")
_P4.swap(_x, 'idx', 'UK `UK_SCM_SETTLEMENT_PG_FEE_CONTRACT_APPLY_START`', "UK `UK_SCM_SETTLEMENT_PG_FEE_CONTRACT_APPLY_START` ((CASE WHEN `DELETED_AT` IS NULL THEN CONCAT(`EXTERNAL_VENDOR_ID`, ':', `PAYMENT_METHOD_CD`, ':', COALESCE(`CARD_COMPANY_CD`, ''), ':', COALESCE(`EASY_PAY_PROVIDER_CD`, ''), ':', `APPLY_START_DT`) END)) (함수 UK, 삭제된 행은 뺌. 기간 겹침은 저장할 때 같은 업체·수단·카드사·제공사 행을 잠그고 앱이 검사, WC-418 A)")
CODES['EASY_PAY_PROVIDER_CD'] = [(a, b, c, d, i) for i, (a, b, c, d, *_y) in enumerate(_PAY['EASY_PAY_PROVIDER_CD'], 1)]
REUSE['EASY_PAY_PROVIDER_CD'] = ('PAY', 'EASY_PAY_PROVIDER')
_x = _t('PG_PAYOUT')
_add(_x, '금액', [won('FEE_VAT_TOTAL_AMT', '수수료 부가세 합계', 'Fee Value Added Tax Total', '수수료 합계 안에 든 부가세. 세금계산서와 대조 (WC-419 A).'),
  won('CARRIED_IN_AMT', '앞 지급일에서 넘어온 금액', 'Carried In Amount', '취소가 더 많던 날의 모자란 돈. 앞 지급일의 "넘길 금액"과 같다(매일 검증).', ck='CK (0 이하)'),
  won('SHORTFALL_AMT', '모자란 금액', 'Shortfall Amount', '취소가 더 많아 PG에 돌려줘야 하는 돈. 어떻게 갚는지는 마이너스 정산 처리 방식이 말한다 (WC-419 A, WC-444 A).', ck='CK (0 이하), CK (테이블 수준)'),
  cd('NEGATIVE_SETTLEMENT_METHOD_CD', '마이너스 정산 처리 방식 코드', 'Negative Settlement Method Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)', desc='모자란 금액이 있는 날만. 다음 지급에서 뺌이면 다음 지급일의 "넘어온 금액"이 이 금액과 같아야 하고, 따로 청구면 다음 지급일의 넘어온 금액은 0이고 보낸 출금을 계좌 거래에서 맞춘다. 둘 다 하면 두 번 빼는 것이라 매일 검증이 잡고, 서버는 앞 지급 행을 잠그고 정한다. 실제 방식은 [확인 필요: PG 계약] (WC-444 A).'),
  ('NEGATIVE_SETTLEMENT_BASIS_JSON', '마이너스 정산 계약 근거', 'Negative Settlement Contract Basis JSON', 'JSON', 'Y', '', 'CK (테이블 수준)', '처리 방식을 정한 근거. 정할 때의 계약을 옮겨 적은 사본이라 계약이 바뀌어도 그대로다. 키: `contractNo`(계약 번호), `contractVersion`(버전), `clauseNo`(조항), `effectiveFrom`(그 버전의 시행일), `documentUrl`(계약 문서 경로), `documentSha256`(지문). 앞의 셋은 필수다 (WC-450 A).'),
  won('HELD_CHANGE_AMT', '지급 보류 변동 금액', 'Held Change Amount', '이날 PG가 붙잡으면 +, 풀어 주면 −. 잔액이 아니다 (WC-447 A).'),
  won('HELD_BALANCE_AMT', '지급 보류 잔액', 'Held Balance Amount', '이날까지 붙잡혀 있는 돈 = 앞 지급일의 잔액 + 이날 변동. 같은 업체와 상점의 마지막 지급 행을 잠그고 변동과 한 트랜잭션에서 적는다. 0보다 작아질 수 없어 붙잡은 것보다 많이 풀 수 없다. 앞날을 고치면 뒤 행의 잔액도 같은 트랜잭션에서 다시 적는다 (WC-447 A).', ck='CK (0 이상)')])
_P4.edit(_x, 'EXPECTED_PAYOUT_AMT', cons='CK (0 이상), CK (테이블 수준)', add='받을 돈이 음수인 날은 0으로 두고 모자란 돈을 넘긴다 (WC-419 A).')
_P4.swap(_x, 'check', '`EXPECTED_PAYOUT_AMT = APPROVED_AMT', '`EXPECTED_PAYOUT_AMT + SHORTFALL_AMT = APPROVED_AMT - CANCELED_AMT - FEE_TOTAL_AMT + CARRIED_IN_AMT - HELD_CHANGE_AMT AND (EXPECTED_PAYOUT_AMT = 0 OR SHORTFALL_AMT = 0)` (WC-419 A)')
_P4.swap(_x, 'check', "`(PG_PAYOUT_STATUS_CD = 'EXPECTED') = (DEPOSITED_AMT IS NULL)", "`(PG_PAYOUT_STATUS_CD IN ('EXPECTED', 'CARRIED_OVER')) = (DEPOSITED_AMT IS NULL) AND (PG_PAYOUT_STATUS_CD <> 'MATCHED' OR DEPOSITED_AMT = EXPECTED_PAYOUT_AMT) AND (PG_PAYOUT_STATUS_CD <> 'CARRIED_OVER' OR EXPECTED_PAYOUT_AMT = 0)` (이월은 받을 돈이 없는 날만, WC-419 A)")
def _val(c, *v): CODES[c] = list(CODES[c]) + [(a, b, e, d, len(CODES[c]) + i) for i, (a, b, e, d) in enumerate(v, 1)]
_x['check'].append('`(SHORTFALL_AMT < 0) = (NEGATIVE_SETTLEMENT_METHOD_CD IS NOT NULL)` (WC-444 A)')
_K450 = lambda k: f"JSON_TYPE(JSON_EXTRACT(NEGATIVE_SETTLEMENT_BASIS_JSON, '$.{k}')) = 'STRING' AND JSON_UNQUOTE(JSON_EXTRACT(NEGATIVE_SETTLEMENT_BASIS_JSON, '$.{k}')) <> ''"
_x['check'].append("`(NEGATIVE_SETTLEMENT_METHOD_CD IS NOT NULL AND NEGATIVE_SETTLEMENT_METHOD_CD <> 'UNDECIDED') = (NEGATIVE_SETTLEMENT_BASIS_JSON IS NOT NULL) AND (NEGATIVE_SETTLEMENT_BASIS_JSON IS NULL OR COALESCE(" + ' AND '.join(map(_K450, ('contractNo', 'contractVersion', 'clauseNo'))) + ", FALSE))` (방식을 정했으면 계약 번호, 버전, 조항이 모두 있어야 함, WC-450 A)")
CODES['NEGATIVE_SETTLEMENT_METHOD_CD'] = vals(('CARRY_OVER', '다음 지급에서 뺌', 'Carry Over', ''), ('SEPARATE_BILLING', '따로 청구', 'Separate Billing', '우리가 PG에 따로 보냄'), ('UNDECIDED', '정하지 않음', 'Undecided', '계약을 확인하기 전. 다음 지급일을 맞추지 못한 채 남아 매일 알림에 나온다'))
_val('PG_PAYOUT_STATUS_CD', ('CARRIED_OVER', '이월', 'Carried Over', '받을 돈이 0이라 입금 없이 끝남 (WC-419 A)'))
# --- 11. 회사 계좌 거래 (WC-422 A, WC-428 C, WC-429 A, WC-432 A, 23 → 24)
_x = _t('BANK_TRANSACTION')
_add(_x, '대사', [fk('PAIRED_BANK_TRANSACTION_ID', '짝이 되는 계좌 거래 식별 번호', 'Paired Bank Transaction Identifier', P + 'BANK_TRANSACTION', 'Y', 'UK, CK (테이블 수준)', '계좌가 틀려 나갔다가 되돌아온 송금의 짝. 나간 줄과 들어온 줄이 서로를 가리킨다 (WC-432 A).')])
_x['check'].append("`(MATCH_STATUS_CD = 'RETURNED') = (PAIRED_BANK_TRANSACTION_ID IS NOT NULL)` (WC-432 A)")
_x['idx'] += ["UK 함수 인덱스: `UK_SCM_SETTLEMENT_BANK_TRANSACTION_MATCHED_WITHDRAWAL` `((CASE WHEN BANK_DIRECTION_CD = 'WITHDRAWAL' AND MATCH_STATUS_CD = 'MATCHED' THEN CONCAT(MATCHED_TABLE_NM, ':', MATCHED_ROW_ID) END))` (지급 1건에 맞는 출금은 하나, WC-422 A)",
  'UK `UK_SCM_SETTLEMENT_BANK_TRANSACTION_PAIRED` (`PAIRED_BANK_TRANSACTION_ID`, FK)']
_P4.swap(_x, 'check', '`(MATCHED_TABLE_NM IS NULL) = (MATCHED_ROW_ID IS NULL) AND (MATCH_STATUS_CD', "`(MATCHED_TABLE_NM IS NULL) = (MATCHED_ROW_ID IS NULL) AND (MATCH_STATUS_CD <> 'MATCHED' OR BANK_MATCH_TARGET_CD IS NOT NULL) AND (MATCH_STATUS_CD <> 'MATCHED' OR BANK_MATCH_TARGET_CD NOT IN ('PG_PAYOUT', 'DEPOSIT_WITHDRAWAL', 'REFUND_TRANSFER', 'AFFILIATE_PAYOUT', 'SUPPLIER_PAYMENT', 'SUPPLIER_REFUND') OR MATCHED_ROW_ID IS NOT NULL)` (우리 표가 있는 대상은 행 번호까지 있어야 유일 키가 지킴, WC-422 A)")
_x['desc'] += ' 부분 지급은 지급 건이 따로라 이 유일 키와 부딪히지 않는다. 협력사 지급의 상대 계좌(가린 값)가 지급 건에 적힌 승인 계좌와 다르면 차이 건을 만든다 (WC-428 C).'
_val('MATCH_STATUS_CD', ('RETURNED', '반송됨', 'Returned', '계좌 거래만. 은행이 돌려보낸 송금과 그 입금 (WC-432 A)'))
_val('BANK_MATCH_TARGET_CD', ('SUPPLIER_REFUND', '협력사 환급', 'Supplier Refund', '취소한 발주의 선급금을 돌려받은 입금 (WC-429 A)'))
# --- 12·13. 대사 실행과 차이 건 (WC-424 A + 공통, 24 → 25, 22 → 31)
_x = _t('RECONCILIATION_RUN')
_add(_x, '실행', [fk('SUPERSEDED_BY_SETTLEMENT_RUN_ID', '이 실행을 대신한 실행 식별 번호', 'Superseded By Settlement Run Identifier', P + 'RECONCILIATION_RUN', 'Y', 'UK', '같은 기간을 다시 돌리면 앞 실행에 적는다. 앞 실행의 차이 건은 닫지 않고 같은 행을 이어 쓴다 (WC-424 A).')])
_x['idx'].append('UK `UK_SCM_SETTLEMENT_RECONCILIATION_RUN_SUPERSEDED_BY` (`SUPERSEDED_BY_SETTLEMENT_RUN_ID`, FK)')
_x = _t('RECONCILIATION_DIFFERENCE')
_add(_x, '반복·재발', [('DIFFERENCE_KEY_VAL', '차이 식별 키', 'Difference Key', 'VARCHAR(255)', 'N', '', 'UK', '`{대사 종류}:{업체 ID 또는 0}:{대상}:{차이 유형}`. 대상은 우리 행이 있으면 `표:행 번호`, 없으면 상대 거래번호, 합계 차이는 기간 시작일 (WC-424 A).'),
  fk('LAST_SETTLEMENT_RUN_ID', '마지막으로 찾은 대사 실행 식별 번호', 'Last Settlement Run Identifier', P + 'RECONCILIATION_RUN', desc='아직 나오는 차이인지 본다.'),
  ('DETECTED_CNT', '찾은 횟수', 'Detected Count', 'INT', 'N', '1', 'CK (1 이상)', '마지막 실행 번호가 다를 때만 1 올린다.'),
  ts('FIRST_DETECTED_AT', '최초 발견 일시', 'First Detected At', '고치지 않는다.', 'N'), ts('LAST_DETECTED_AT', '최근 발견 일시', 'Last Detected At', '', 'N', 'CK (테이블 수준)'),
  won('FIRST_OUR_AMT', '처음 찾은 우리 금액', 'First Our Amount', '상대가 파일을 고쳐 지금 금액이 바뀌어도 처음 값이 남는다.', 'Y'), won('FIRST_COUNTERPART_AMT', '처음 찾은 상대 금액', 'First Counterpart Amount', '', 'Y'),
  fk('PREVIOUS_RECONCILIATION_DIFFERENCE_ID', '앞서 해결한 차이 건 식별 번호', 'Previous Reconciliation Difference Identifier', P + 'RECONCILIATION_DIFFERENCE', 'Y', 'CK (테이블 수준)', '해결한 뒤 다시 생긴 차이면 앞 행.'),
  ('RECURRENCE_SN', '재발 순번', 'Recurrence Sequence Number', 'INT', 'N', '1', 'UK, CK (1 이상)', '처음이 1.')])
_x['check'] += ['`LAST_DETECTED_AT >= FIRST_DETECTED_AT`', '`(RECURRENCE_SN = 1) = (PREVIOUS_RECONCILIATION_DIFFERENCE_ID IS NULL)` (재발은 앞 행을 가리킴, WC-424 A)']
_x['idx'] += ["UK 함수 인덱스: `UK_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_OPEN_KEY` `((CASE WHEN DIFFERENCE_STATUS_CD IN ('OPEN', 'IN_PROGRESS') THEN DIFFERENCE_KEY_VAL END))` (끝나지 않은 같은 차이는 한 행)",
  'UK `UK_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_KEY_RECURRENCE` (`DIFFERENCE_KEY_VAL`, `RECURRENCE_SN`)', 'IX `IX_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_LAST_RUN_ID` (`LAST_SETTLEMENT_RUN_ID`, FK)',
  'IX `IX_SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE_PREVIOUS_ID` (`PREVIOUS_RECONCILIATION_DIFFERENCE_ID`, FK)']
_x['keep'] = '해결 일시와 최근 발견 일시 가운데 늦은 것의 신고 기한 + 5년 (대사 자료, WC-49 A, WC-424 A)'
_P4.edit(_x, 'ROW_VER', desc='담당자가 저장할 때와 배치가 금액을 고칠 때 모두 1 올린다. 담당자가 옛 금액을 보고 처리하지 않게 한다 (WC-424 A).')
_val('DIFFERENCE_TYPE_CD', ('DUPLICATE_BILLED', '두 번 청구됨', 'Duplicate Billed', '같은 송장이나 같은 거래를 다시 청구 (WC-422 A)'), ('PAYEE_ACCOUNT_MISMATCH', '받은 계좌가 다름', 'Payee Account Mismatch', '승인한 협력사 계좌와 실제로 나간 계좌가 다름 (WC-428 C)'))
# --- 15. 제휴 지급 (WC-420 A, WC-432 A, 34 → 36)
_x = _t('AFFILIATE_PAYOUT')
_add(_x, '수수료', [won0('RETURN_COMMISSION_AMT', '반품 차감 수수료', 'Return Commission Amount', '돌아온 상품을 팔았을 때의 수수료율과 금액으로 계산한 값의 합. 이번 달 율로 빼지 않는다 (WC-420 A).')])
_add(_x, '승인·송금', [ts('TRANSFER_STARTED_AT', '이체 시작 일시', 'Transfer Started At', '번호와 함께 커밋한 뒤 은행을 부른다. 답을 못 받으면 같은 번호로 먼저 조회한다 (결제 PYC-213 A와 같음).', ck='CK (테이블 수준)')])
_P4.edit(_x, 'COMMISSION_AMT', add='대상 매출 × 적용 수수료율(0 쪽으로 버림, WC-434 A) − 반품 차감 수수료 (WC-420 A).')
_P4.edit(_x, 'TRANSFER_REFERENCE_NO', cons='UK, CK (테이블 수준)', add='`AF{YYMM}-{순번 4자리}`. 은행이 돌려보낸 뒤 다시 보낼 때만 끝에 `-2` (WC-432 A).')
_x['check'] += ["`TRANSFER_REFERENCE_NO IS NULL OR REGEXP_LIKE(TRANSFER_REFERENCE_NO, '^AF[0-9]{4}-[0-9]{4}(-[2-9])?$')` (네 종류의 이체 번호가 섞이지 않음, WC-432 A)",
  "`AFFILIATE_PAYOUT_STATUS_CD <> 'TRANSFERRING' OR (TRANSFER_STARTED_AT IS NOT NULL AND TRANSFER_REFERENCE_NO IS NOT NULL)` (WC-432 A)"]
# --- 17. 월 잔액 (WC-423 A, 14 → 23)
_x = _t('MONTHLY_BALANCE'); _P4.take(_x, ['INCREASE_AMT', 'DECREASE_AMT'])
_add(_x, '식별', [('PREVIOUS_BALANCE_YM', '앞 달 연월', 'Previous Balance Year Month', 'VARCHAR(6)', 'Y', '', '복합 FK → `SCM_SETTLEMENT_MONTHLY_BALANCE` (종류, 앞 달, 앞 달 월말 금액), CK (테이블 수준)', '앞 달 행. 월초가 앞 달 월말과 다르면 저장되지 않고, 다음 달이 생긴 뒤에는 앞 달 월말을 고칠 수 없다. 첫 달만 빈다 (WC-423 A).'),
  fk('SETTLEMENT_CLOSING_ID', '월 정산 마감 식별 번호', 'Settlement Closing Identifier', P + 'MONTHLY_CLOSING', desc='어느 마감의 값인지.')])
_add(_x, '금액', [won('EARNED_AMT', '새로 생긴 금액', 'Earned Amount', '예치금 입금, 적립, 출발한 운임. 앞 달을 되돌리면 이유별 금액은 0보다 작을 수 있다 (WC-425 A).'), won('RESTORED_AMT', '되돌아온 금액', 'Restored Amount', '주문 취소로 돌려준 사용분.'),
  won('USED_AMT', '쓴 금액', 'Used Amount', '주문에 쓴 돈, 매출로 인식한 운임.'), won('WITHDRAWN_AMT', '출금 금액', 'Withdrawn Amount', '예치금만.', ck='CK (테이블 수준)'), won('REVOKED_AMT', '회수 금액', 'Revoked Amount', '반품으로 거둔 적립금.'),
  won('ADJUSTED_AMT', '조정 금액', 'Adjusted Amount', '관리자 지급·차감과 늦게 들어온 앞 달 행 (부호 있음).')])
_add(_x, '원장 대조', [won('LEDGER_TOTAL_AMT', '그 달 원천 원장 증감 합계', 'Ledger Total Amount', '원장을 따로 더한 값.', ck='CK (테이블 수준)'), cnt('LEDGER_ROW_CNT', '그 달 원천 원장 행 수', 'Ledger Row Count', '원장이 지워진 뒤에도 몇 줄이었는지 남는다.'),
  ts('LEDGER_VERIFIED_AT', '원장 확인 일시', 'Ledger Verified At', '원장을 지우기 전에 합계와 행 수가 맞는지 확인한 시각.')])
_P4.edit(_x, 'EXPIRED_AMT', cons='')
_P4.swap(_x, 'check', '`CLOSING_BALANCE_AMT = OPENING_BALANCE_AMT + INCREASE_AMT', '`CLOSING_BALANCE_AMT = OPENING_BALANCE_AMT + EARNED_AMT + RESTORED_AMT - USED_AMT - WITHDRAWN_AMT - REVOKED_AMT - EXPIRED_AMT + ADJUSTED_AMT` (WC-423 A)')
_x['check'] += ['`LEDGER_TOTAL_AMT = CLOSING_BALANCE_AMT - OPENING_BALANCE_AMT` (이유별 금액과 원장 합계가 같음)', "`BALANCE_TYPE_CD = 'DEPOSIT' OR WITHDRAWN_AMT = 0`", '`PREVIOUS_BALANCE_YM IS NULL OR PREVIOUS_BALANCE_YM < BALANCE_YM` (바로 앞 달인지는 매일 검증)']
_x['idx'] = list(_x['idx']) + ['UK `UK_SCM_SETTLEMENT_MONTHLY_BALANCE_CLOSING_VALUE` (`BALANCE_TYPE_CD`, `BALANCE_YM`, `CLOSING_BALANCE_AMT`) (다음 달이 가리킴)',
  'UK `UK_SCM_SETTLEMENT_MONTHLY_BALANCE_PREVIOUS` (`BALANCE_TYPE_CD`, `PREVIOUS_BALANCE_YM`, `OPENING_BALANCE_AMT`, FK) (앞 달을 잇는 행)', 'IX `IX_SCM_SETTLEMENT_MONTHLY_BALANCE_SETTLEMENT_CLOSING_ID` (`SETTLEMENT_CLOSING_ID`, FK)']
# --- 18. 월 부가세 (WC-421 A, WC-423 A, 17 → 23)
_x = _t('MONTHLY_VAT')
_add(_x, '식별', [fk('SETTLEMENT_CLOSING_ID', '월 정산 마감 식별 번호', 'Settlement Closing Identifier', P + 'MONTHLY_CLOSING', desc='어느 마감의 값인지.')])
_add(_x, '금액', [won('ISSUED_SUPPLY_AMT', '발급 공급가액', 'Issued Supply Amount', '취소를 빼기 전 금액. 카드사와 국세청 자료와 견준다 (WC-423 A).', ck='CK (테이블 수준)'), won('ISSUED_VAT_AMT', '발급 부가세', 'Issued Value Added Tax', '', ck='CK (테이블 수준)'),
  won('CANCELED_SUPPLY_AMT', '취소 공급가액', 'Canceled Supply Amount', '', ck='CK (테이블 수준)'), won('CANCELED_VAT_AMT', '취소 부가세', 'Canceled Value Added Tax', '', ck='CK (테이블 수준)'), cnt('CANCELED_CNT', '취소 건수', 'Canceled Count', '')])
_P4.swap(_x, 'check', "`VAT_LINE_KIND_CD NOT IN ('SALES', 'IMPORT_PURCHASE'", "`VAT_LINE_KIND_CD NOT IN ('SALES', 'IMPORT_PURCHASE', 'DOMESTIC_PURCHASE') OR INCLUDED_IN_TOTAL_YN = 'Y'` (일반 매출과 협력사·수입 매입 줄은 늘 포함. 경비 매입은 공제되는지 세무 확인 뒤 정함, WC-71 A, WC-421 A)")
_P4.swap(_x, 'check', "`VAT_LINE_KIND_CD NOT IN ('IMPORT_PURCHASE', 'DOMESTIC_PURCHASE') OR TAXATION", "`VAT_LINE_KIND_CD NOT IN ('IMPORT_PURCHASE', 'DOMESTIC_PURCHASE', 'EXPENSE_PURCHASE') OR TAXATION_TYPE_CD = 'TAXABLE'` (매입 줄은 과세, WC-71 A, WC-421 A)")
_x['check'].append('`SUPPLY_AMT = ISSUED_SUPPLY_AMT - CANCELED_SUPPLY_AMT AND VAT_AMT = ISSUED_VAT_AMT - CANCELED_VAT_AMT` (WC-423 A)')
_x['idx'] = list(_x['idx']) + ['IX `IX_SCM_SETTLEMENT_MONTHLY_VAT_SETTLEMENT_CLOSING_ID` (`SETTLEMENT_CLOSING_ID`, FK)']
_val('VAT_LINE_KIND_CD', ('EXPENSE_PURCHASE', '경비 매입', 'Expense Purchase', '택배비, PG 수수료, 알림비, 부대비 청구의 매입세액. 공제 여부 [확인 필요: 세무] (WC-421 A)'))
# --- 19. 회계 전기 자료 (WC-423 A, 16 → 22)
_x = _t('JOURNAL_SUMMARY')
_add(_x, '식별', [('JOURNAL_LINE_SN', '전표 줄 순번', 'Journal Line Sequence Number', 'INT', 'N', '', 'UK, CK (1 이상)', '회계 시스템에 올린 줄과 짝을 맞춘다 (WC-423 A).'),
  ('EXTERNAL_ACCOUNT_NO', '회계 시스템 계정 번호', 'External Account Number', 'VARCHAR(20)', 'N', '', '', '넘길 때의 번호 사본. 공통코드의 번호는 나중에 바뀔 수 있다.')])
_add(_x, '차원', [cd('JOURNAL_SOURCE_CD', '전기 원천 코드', 'Journal Source Code', desc='금액이 틀렸을 때 볼 원장.'), fk('EXTERNAL_VENDOR_ID', '거래처 외부 업체 식별 번호', 'External Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', desc='외상매입금은 거래처마다 잔액을 맞춘다.'),
  cnt('SOURCE_ROW_CNT', '원천 행 수', 'Source Row Count', '빠진 행을 찾는다.'), ts('CALCULATED_AT', '계산 일시', 'Calculated At', '', 'N')])
_P4.swap(_x, 'idx', 'UK `UK_SCM_SETTLEMENT_JOURNAL_SUMMARY_DIMENSION`', "UK `UK_SCM_SETTLEMENT_JOURNAL_SUMMARY_DIMENSION` ((`SETTLEMENT_CLOSING_ID`), (`ACCOUNT_CD`), (`DEBIT_CREDIT_CD`), (`JOURNAL_SOURCE_CD`), (COALESCE(`EXTERNAL_VENDOR_ID`, 0)), (COALESCE(`SALES_CHANNEL_CD`, '')), (COALESCE(`BRAND_ID`, 0)), (COALESCE(`TAXATION_TYPE_CD`, '')), (COALESCE(`ORIGINAL_YM`, ''))) (함수 UK, WC-423 A)")
_x['idx'] += ['UK `UK_SCM_SETTLEMENT_JOURNAL_SUMMARY_LINE_SN` (`SETTLEMENT_CLOSING_ID`, `JOURNAL_LINE_SN`)', 'IX `IX_SCM_SETTLEMENT_JOURNAL_SUMMARY_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, FK)']
CODES['JOURNAL_SOURCE_CD'] = vals(('REVENUE', '매출', 'Revenue', '매출 인식 원장'), ('COST', '원가', 'Cost', '품목 월 원가'), ('FREIGHT', '운임', 'Freight', '운임 배분'), ('FEE', '수수료', 'Fee', 'PG 건별 내역과 청구 파일'),
  ('PURCHASE', '매입', 'Purchase', '매입 확정 원장'), ('PAYMENT', '지급', 'Payment', '협력사·제휴 지급'), ('ADJUSTMENT', '조정', 'Adjustment', '손실·조정 원장'))
# --- 20. 정산을 처음 여는 달의 처음 값 (WC-433 A, 25)
_O = dict(t=P + 'OPENING_BALANCE', ko='정산 처음 값', en='Settlement Opening Balance',
 desc='정산을 처음 여는 달에 앞 달 기록 대신 쓰는 값 (WC-433 A). 품목 원가, 예치금, 적립금, 미인식 운임, PG 미입금마다 한 행이고 근거와 등록자, 승인자를 남긴다. 모르는 원가를 0원으로 넣지 않는다. 근거를 "미확인"으로 두면 단가와 금액이 빈다. '
  '승인한 행은 고치지 않고 새 행을 넣어 앞 행을 대체한다. 첫 달을 마감한 뒤에는 손실·조정 원장으로만 고친다. 예: 2028-01-01 코트 베이지 M 100벌, 단가 98,000원, 매입 증빙.',
 basis='WC-433 A, WC-425 A', pk='대리 PK `OPENING_BALANCE_ID` `AUTO_INCREMENT`', delete='지우지 않는다. 대체로만 바꾼다', part='없음', keep='첫 달의 결산 확정 일시 + 10년 (장부, WC-49 A)',
 cols=[('식별', [('OPENING_BALANCE_ID', '정산 처음 값 고유 식별 번호', 'Opening Balance Identifier', ID, 'N', '', 'PK', ''), cd('OPENING_BALANCE_TYPE_CD', '처음 값 종류 코드', 'Opening Balance Type Code', ck='CK (값 목록), CK (테이블 수준)'),
   dt('BASE_DT', '기준 일자', 'Base Date', '이 날 0시의 값.', 'N'), cd('OPENING_BALANCE_STATUS_CD', '처음 값 상태 코드', 'Opening Balance Status Code', n=20, d="'DRAFT'", ck='CK (값 목록), CK (테이블 수준)')]),
  ('대상', [ref('SKU_ID', 'SKU 식별 번호', 'SKU Identifier', extra='CK (테이블 수준)', desc='품목 원가면 셋 중 하나.'), ref('FREEBIE_ITEM_ID', '사은품 품목 식별 번호', 'Freebie Item Identifier', extra='CK (테이블 수준)'), ref('SUPPLY_ITEM_ID', '운영자재 품목 식별 번호', 'Supply Item Identifier', extra='CK (테이블 수준)'),
   fk('EXTERNAL_VENDOR_ID', 'PG사 외부 업체 식별 번호', 'External Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', 'CK (테이블 수준)', 'PG 미입금이면 필수.')]),
  ('값', [('OPENING_QTY', '처음 수량', 'Opening Quantity', 'INT', 'Y', '', 'CK (0 이상), CK (테이블 수준)', '품목 원가만. 재고 월 마감의 월말 수량을 복사하고 사람이 넣지 않는다.'), ('UNIT_COST_AMT', '처음 단가', 'Unit Cost Amount', UNIT, 'Y', '', 'CK (0 이상), CK (테이블 수준)', '품목 원가만. 미확인이면 비운다.'),
   won('OPENING_AMT', '처음 금액', 'Opening Amount', '수량 × 단가를 원 미만에서 반올림. 미확인이면 비운다.', 'Y', 'CK (0 이상), CK (테이블 수준)')]),
  ('근거', [cd('OPENING_BALANCE_BASIS_CD', '산정 근거 코드', 'Opening Balance Basis Code', n=20, ck='CK (값 목록), CK (테이블 수준)'), ('BASIS_CN', '산정 근거 내용', 'Basis Content', 'VARCHAR(334)', 'N', '', '', '어느 서류의 어느 값인지. 미확인이면 왜 모르는지.'),
   fk('EXTERNAL_FILE_ID', '근거 파일 식별 번호', 'Source File Identifier', P + 'EXTERNAL_FILE', 'Y'), cnt('SOURCE_ROW_CNT', '원천 행 수', 'Source Row Count', '원장 합계면 더한 행 수.')]),
  ('등록·승인', [fk('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier', _ADMN), fk('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', _ADMN, 'Y', 'CK (테이블 수준)', '등록한 사람이 아니어야 한다.'),
   ts('APPROVED_AT', '승인 일시', 'Approved At', '', ck='CK (테이블 수준)'), fk('SUPERSEDED_BY_OPENING_BALANCE_ID', '이 행을 대신한 처음 값 식별 번호', 'Superseded By Opening Balance Identifier', P + 'OPENING_BALANCE', 'Y', 'UK, CK (테이블 수준)')])],
 check=["`(OPENING_BALANCE_TYPE_CD = 'ITEM_COST' AND (SKU_ID IS NOT NULL) + (FREEBIE_ITEM_ID IS NOT NULL) + (SUPPLY_ITEM_ID IS NOT NULL) = 1) OR (OPENING_BALANCE_TYPE_CD <> 'ITEM_COST' AND SKU_ID IS NULL AND FREEBIE_ITEM_ID IS NULL AND SUPPLY_ITEM_ID IS NULL)` (품목 원가는 품목 하나)",
  "`(OPENING_BALANCE_TYPE_CD = 'PG_RECEIVABLE') = (EXTERNAL_VENDOR_ID IS NOT NULL)`",
  "`(OPENING_BALANCE_TYPE_CD = 'ITEM_COST') = (OPENING_QTY IS NOT NULL) AND (OPENING_BALANCE_TYPE_CD = 'ITEM_COST' OR UNIT_COST_AMT IS NULL)`",
  "`(OPENING_BALANCE_BASIS_CD = 'UNKNOWN') = (OPENING_AMT IS NULL) AND (OPENING_BALANCE_BASIS_CD <> 'UNKNOWN' OR OPENING_BALANCE_TYPE_CD = 'ITEM_COST') AND (OPENING_BALANCE_TYPE_CD <> 'ITEM_COST' OR (UNIT_COST_AMT IS NULL) = (OPENING_AMT IS NULL))` (모르면 0원이 아니라 비움, WC-433 A)",
  "`UNIT_COST_AMT IS NULL OR OPENING_AMT IS NULL OR OPENING_AMT = ROUND(OPENING_QTY * UNIT_COST_AMT, 0)`",
  "`(OPENING_BALANCE_STATUS_CD IN ('APPROVED', 'SUPERSEDED')) = (APPROVED_AT IS NOT NULL) AND (APPROVED_AT IS NULL) = (APPROVED_BY_ADMIN_USER_ID IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REGISTERED_BY_ADMIN_USER_ID)` (등록자 ≠ 승인자)",
  "`(OPENING_BALANCE_STATUS_CD = 'SUPERSEDED') = (SUPERSEDED_BY_OPENING_BALANCE_ID IS NOT NULL)`"],
 idx=["UK 함수 인덱스: `UK_SCM_SETTLEMENT_OPENING_BALANCE_CURRENT` `((CASE WHEN OPENING_BALANCE_STATUS_CD <> 'SUPERSEDED' THEN CONCAT(OPENING_BALANCE_TYPE_CD, ':', COALESCE(SKU_ID, 0), ':', COALESCE(FREEBIE_ITEM_ID, 0), ':', COALESCE(SUPPLY_ITEM_ID, 0), ':', COALESCE(EXTERNAL_VENDOR_ID, 0), ':', OPENING_BALANCE_STATUS_CD) END))` (같은 대상의 작성본과 승인본은 하나씩)",
  'UK `UK_SCM_SETTLEMENT_OPENING_BALANCE_SUPERSEDED_BY` (`SUPERSEDED_BY_OPENING_BALANCE_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_OPENING_BALANCE_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_OPENING_BALANCE_EXTERNAL_FILE_ID` (`EXTERNAL_FILE_ID`, FK)',
  'IX `IX_SCM_SETTLEMENT_OPENING_BALANCE_REGISTERED_BY` (`REGISTERED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SETTLEMENT_OPENING_BALANCE_APPROVED_BY` (`APPROVED_BY_ADMIN_USER_ID`, FK)'], pii=False, ldel=False)
T.append(_O); _B4[_O['t']] = _O; next(ns for g, ns in TABLE_GROUPS if g == '마감·보고').append(_O['t'])
CODES['OPENING_BALANCE_TYPE_CD'] = vals(('ITEM_COST', '품목 원가', 'Item Cost', ''), ('DEPOSIT', '예치금', 'Deposit', ''), ('POINT_CONFIRMED', '확정 적립금', 'Confirmed Point', ''), ('POINT_EXPECTED', '예정 적립금', 'Expected Point', ''), ('UNRECOGNIZED_FREIGHT', '미인식 운임', 'Unrecognized Freight', ''), ('PG_RECEIVABLE', 'PG 미입금', 'PG Receivable', ''))
CODES['OPENING_BALANCE_BASIS_CD'] = vals(('PURCHASE_EVIDENCE', '매입 증빙', 'Purchase Evidence', ''), ('ACCOUNTING_BOOK', '회계 장부', 'Accounting Book', ''), ('LEDGER_TOTAL', '원장 합계', 'Ledger Total', ''), ('ESTIMATE', '추정', 'Estimate', '승인 화면에 건수와 금액을 따로 보임'), ('UNKNOWN', '미확인', 'Unknown', '단가와 금액을 비움'))
CODES['OPENING_BALANCE_STATUS_CD'] = vals(('DRAFT', '작성', 'Draft', ''), ('APPROVED', '승인', 'Approved', ''), ('SUPERSEDED', '대체됨', 'Superseded', ''))
_val('ADJUSTMENT_TYPE_CD', ('TRANSIT_LOSS', '운송 중 분실 손실', 'Transit Loss', '배에서 사라진 물건. 물건값, 운임, 관세를 줄마다 나눠 적는다. 키 `TRANSIT_LOSS:{선적 상품 ID}:{GOODS 또는 FREIGHT 또는 DUTY}`. 돌려받은 관세, 보험금, 배상금은 손실 회수 줄이 이 줄을 가리킨다. 회계 처리를 검토하기 전에는 서버가 막는다 [확인 필요: 회계] (WC-445 조건부 A)'))
_val('ADJUSTMENT_TYPE_CD', ('RECOVERY_FEE', '회수 수수료', 'Recovery Fee', '손실 회수금이 들어올 때 은행이 뗀 돈, 양수. 키 `RECOVERY_FEE:{청구 번호}:{회사 계좌}:{은행 거래번호}`. 통장에 찍힌 금액 = 회수 합 − 수수료 합. 계정은 [확인 필요: 회계] (WC-455 A 조건)'))
_val('BANK_MATCH_TARGET_CD', ('CARGO_LOSS_CLAIM', '해외 운송 손실 청구', 'Cargo Loss Claim', '보험금, 관세 환급, 운송사 배상 입금 (WC-453 A)'))
# --- 조정 요청 (IM-1603 A, 사용자 2026-12-25 14:18). 승인 전에는 원장에 줄이 없다
_q = dict(t='SCM_SETTLEMENT_ADJUSTMENT_REQUEST', ko='정산 조정 요청', en='Settlement Adjustment Request',
 desc='손실·조정 원장에 넣어 달라는 요청 1건 = 1행 (IM-1603 A). 원장은 승인된 줄만 갖고 고치지 않으므로, 기다리는 것과 반려한 것은 여기에 남는다. 요청자는 로그인한 사람이고 승인자와 달라야 한다. 내용은 올린 뒤 고치지 않고, 틀리면 본인이 거두고 새로 올린다. '
  '승인은 한 트랜잭션이다: 요청 행 잠금, 열린 달 확인, 원장 줄 넣기, 요청을 승인으로. 환차손익과 창고 매각의 처음 줄은 승인 없이 계산으로 들어가므로 이 표를 쓰지 않는다. 예: 정재무가 10월 택배비 누락 300,000원을 올리고 윤승인이 승인하면 11월 원장에 한 줄이 생긴다.',
 basis='IM-1603 A, WC-51 A', pk='대리 PK `ADJUSTMENT_REQUEST_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep='만든 원장 줄과 같은 날까지. 반려와 거둠은 판단 일시 + 정책값 `RECONCILIATION_RETENTION_PERIOD`(5년)',
 cols=[
  ('식별', [
   ('ADJUSTMENT_REQUEST_ID', '조정 요청 고유 식별 번호', 'Adjustment Request Unique Identifier', 'BIGINT', 'N', '', 'PK', 'PK'),
   ('ADJUSTMENT_REQUEST_NO', '조정 요청 번호', 'Adjustment Request Number', 'VARCHAR(11)', 'N', '', 'UK, CK (형식)', '`AR` + 연월 4자리 + `-` + 순번 4자리'),
   ('ADJUSTMENT_REQUEST_STATUS_CD', '요청 상태 코드', 'Adjustment Request Status Code', 'VARCHAR(20)', 'N', "'REQUESTED'", 'CK (값 목록), CK (테이블 수준)', '승인 대기, 승인, 반려, 거둠'),
   ('LEDGER_KEY_VAL', '원장 키', 'Ledger Key Value', 'VARCHAR(100)', 'N', '', 'UK', '승인하면 원장에 들어갈 키. 같은 일의 요청이 두 개 살아 있지 못함'),
  ]),
  ('금액', [
   ('ADJUSTMENT_TYPE_CD', '조정 유형 코드', 'Adjustment Type Code', 'VARCHAR(30)', 'N', '', 'CK (값 목록), CK (테이블 수준)', '원장과 같은 값'),
   ('ADJUSTMENT_AMT', '조정 금액', 'Adjustment Amount', 'DECIMAL(15,0)', 'N', '', 'CK (테이블 수준)', '비용 +, 회수 −'),
   ('CURRENCY_CD', '회수 통화 코드', 'Recovery Currency Code', 'CHAR(3)', 'Y', '', '', '원장과 같음 (WC-455 A)'),
   ('FOREIGN_AMT', '회수 외화 금액', 'Recovery Foreign Amount', 'DECIMAL(18,4)', 'Y', '', '', '원장과 같음'),
  ]),
  ('달·계정', [
   ('ADJUSTMENT_YM', '반영 연월', 'Adjustment Year Month', 'VARCHAR(6)', 'N', '', 'CK (YYYYMM)', '요청할 때의 열린 달. 승인할 때 닫혔으면 승인을 막고 다시 올리게 함'),
   ('ORIGINAL_YM', '원래 연월', 'Original Year Month', 'VARCHAR(6)', 'N', '', 'CK (YYYYMM)', ''),
   ('ACCOUNT_CD', '계정 코드', 'Account Code', 'VARCHAR(30)', 'N', '', '', ''),
  ]),
  ('원인', [
   ('CORRECTION_YN', '정정 여부', 'Correction Yes or No', 'CHAR(1)', 'N', "'N'", 'CK (Y/N)', '원래 줄을 되돌리는 요청'),
   ('ORIGINAL_ADJUSTMENT_LEDGER_ID', '원래 조정 원장 식별 번호', 'Original Adjustment Ledger Identifier', 'BIGINT', 'Y', '', 'FK → `SCM_SETTLEMENT_ADJUSTMENT_LEDGER`, CK (테이블 수준)', '회수와 정정이면 필수'),
   ('RECONCILIATION_DIFFERENCE_ID', '근거 차이 건 식별 번호', 'Source Reconciliation Difference Identifier', 'BIGINT', 'Y', '', 'FK → `SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE`', '대사 차이에서 온 것이면'),
   ('SOURCE_TABLE_NM', '원천 테이블 물리명', 'Source Table Name', 'VARCHAR(64)', 'Y', '', '', ''),
   ('SOURCE_ROW_ID', '원천 행 식별 번호', 'Source Row Identifier', 'BIGINT', 'Y', '', '값 참조 (FK 없음), CK (테이블 수준)', ''),
   ('OCCURRED_AT', '발생 일시', 'Occurred At', 'DATETIME(6)', 'N', '', '', ''),
   ('REASON_CN', '요청 사유', 'Request Reason', 'VARCHAR(334)', 'N', '', '', ''),
   ('EVIDENCE_JSON', '증빙 파일 목록', 'Evidence Files JSON', 'JSON', 'Y', '', '', '경로, 지문, 올린 사람, 일시. 근거가 되는 행도 차이 건도 없이 사람이 올린 요청은 필수'),
  ]),
  ('요청', [
   ('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requested By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '로그인한 사람. 화면에서 고를 수 없음. 배치가 올린 요청(택배사 배상 등)만 비움'),
   ('REQUESTED_AT', '요청 일시', 'Requested At', 'DATETIME(6)', 'N', '', '', ''),
  ]),
  ('판단', [
   ('DECIDED_BY_ADMIN_USER_ID', '판단 관리자 식별 번호', 'Decided By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '승인하거나 반려한 사람. 거두면 요청한 본인'),
   ('DECIDED_AT', '판단 일시', 'Decided At', 'DATETIME(6)', 'Y', '', '', ''),
   ('DECISION_REASON_CN', '판단 사유', 'Decision Reason', 'VARCHAR(334)', 'Y', '', '', '반려와 거둠이면 필수'),
   ('ADJUSTMENT_LEDGER_ID', '만든 조정 원장 식별 번호', 'Created Adjustment Ledger Identifier', 'BIGINT', 'Y', '', 'FK → `SCM_SETTLEMENT_ADJUSTMENT_LEDGER`, UK, CK (테이블 수준)', '승인할 때 생긴 원장 줄. 한 줄은 한 요청에서만'),
   ('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (0 이상)', ''),
  ]),
 ],
 check=[
  '`ADJUSTMENT_AMT <> 0` (0원 조정은 없음, IM-1603 A)',
  '`ORIGINAL_YM <= ADJUSTMENT_YM` (원래 달은 늦을 수 없음, IM-1603 A)',
  '`(SOURCE_TABLE_NM IS NULL) = (SOURCE_ROW_ID IS NULL)` (원천은 함께, IM-1603 A)',
  "`(CURRENCY_CD IS NULL) = (FOREIGN_AMT IS NULL) AND (CURRENCY_CD IS NULL OR (CURRENCY_CD <> 'KRW' AND FOREIGN_AMT <> 0 AND (FOREIGN_AMT < 0) = (ADJUSTMENT_AMT < 0)))` (외화는 원장과 같은 규칙, IM-1603 A)",
  "`(ADJUSTMENT_TYPE_CD = 'LOSS_RECOVERY' OR CORRECTION_YN = 'Y') = (ORIGINAL_ADJUSTMENT_LEDGER_ID IS NOT NULL)` (회수와 정정은 원래 줄 필수, IM-1603 A)",
  "`(ADJUSTMENT_REQUEST_STATUS_CD = 'REQUESTED') = (DECIDED_BY_ADMIN_USER_ID IS NULL) AND (DECIDED_BY_ADMIN_USER_ID IS NULL) = (DECIDED_AT IS NULL)` (판단하기 전에만 비어 있음, IM-1603 A)",
  "`ADJUSTMENT_REQUEST_STATUS_CD NOT IN ('APPROVED', 'REJECTED') OR DECIDED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID` (자기 승인과 자기 반려 금지, IM-1603 A)",
  "`ADJUSTMENT_REQUEST_STATUS_CD <> 'WITHDRAWN' OR (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND DECIDED_BY_ADMIN_USER_ID = REQUESTED_BY_ADMIN_USER_ID)` (거두는 것은 본인만, IM-1603 A)",
  "`REQUESTED_BY_ADMIN_USER_ID IS NOT NULL OR CREATED_BY_TYPE_CD = 'BATCH'` (사람이 올린 요청은 요청자 필수, IM-1603 A)",
  "`(ADJUSTMENT_REQUEST_STATUS_CD = 'APPROVED') = (ADJUSTMENT_LEDGER_ID IS NOT NULL)` (승인과 원장 줄은 늘 함께, IM-1603 A)",
  "`ADJUSTMENT_REQUEST_STATUS_CD NOT IN ('REJECTED', 'WITHDRAWN') OR DECISION_REASON_CN IS NOT NULL` (반려와 거둠은 까닭 필수, IM-1603 A)",
  "`ADJUSTMENT_TYPE_CD <> 'FOREIGN_EXCHANGE_DIFFERENCE' AND (ADJUSTMENT_TYPE_CD <> 'BULK_SALE' OR CORRECTION_YN = 'Y')` (승인 없이 들어가는 유형은 요청하지 않음)",
  "`(EVIDENCE_JSON IS NULL OR JSON_TYPE(EVIDENCE_JSON) = 'ARRAY') AND (REQUESTED_BY_ADMIN_USER_ID IS NULL OR SOURCE_ROW_ID IS NOT NULL OR RECONCILIATION_DIFFERENCE_ID IS NOT NULL OR CORRECTION_YN = 'Y' OR (EVIDENCE_JSON IS NOT NULL AND JSON_LENGTH(EVIDENCE_JSON) >= 1))` (근거가 되는 행도 차이 건도 없이 사람이 올린 요청은 증빙 필수)",
  "`DECIDED_AT IS NULL OR DECIDED_AT >= REQUESTED_AT` (요청보다 먼저 판단할 수 없음)",
  "`REGEXP_LIKE(ADJUSTMENT_REQUEST_NO, '^AR[0-9]{4}-[0-9]{4}$')`"],
 idx=[
  'UK `UK_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_NO` (`ADJUSTMENT_REQUEST_NO`)',
  "UK 함수 인덱스: `UK_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_LIVE_KEY` `((CASE WHEN ADJUSTMENT_REQUEST_STATUS_CD IN ('REQUESTED', 'APPROVED') THEN LEDGER_KEY_VAL END))` (같은 일의 살아 있는 요청은 하나)",
  'UK `UK_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_LEDGER` (`ADJUSTMENT_LEDGER_ID`, FK) (원장 줄 하나에 요청 하나)',
  'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_STATUS_AT` (`ADJUSTMENT_REQUEST_STATUS_CD`, `REQUESTED_AT`) (승인을 기다리는 목록)',
  'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_ORIGINAL_LEDGER` (`ORIGINAL_ADJUSTMENT_LEDGER_ID`, FK)',
  'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_DIFFERENCE` (`RECONCILIATION_DIFFERENCE_ID`, FK)',
  'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_REQUESTED_BY` (`REQUESTED_BY_ADMIN_USER_ID`, FK)',
  'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_DECIDED_BY` (`DECIDED_BY_ADMIN_USER_ID`, FK)'],
 pii=False, ldel=False)
T.append(_q); _B4[_q['t']] = _q; next(ns for g, ns in TABLE_GROUPS if g == '매출·원가').append(_q['t'])
CODES['ADJUSTMENT_REQUEST_STATUS_CD'] = vals(('REQUESTED', '승인 대기', 'Requested', ''), ('APPROVED', '승인', 'Approved', '원장 줄이 생김'), ('REJECTED', '반려', 'Rejected', '까닭 필수'), ('WITHDRAWN', '거둠', 'Withdrawn', '요청한 본인만'))
# 은행 거래의 방향 (사용자 조건 2026-12-25 14:18: 번호, 금액, 방향이 맞을 때만 지급 완료)
_x = _t('BANK_TRANSACTION')
_P4.swap(_x, 'check', "`(MATCHED_TABLE_NM IS NULL) = ", _x['check'][0].replace("'SUPPLIER_PAYMENT', 'SUPPLIER_REFUND') OR MATCHED_ROW_ID", "'SUPPLIER_PAYMENT', 'SUPPLIER_REFUND', 'CARGO_LOSS_CLAIM') OR MATCHED_ROW_ID"))
_x['check'].append("`MATCH_STATUS_CD <> 'MATCHED' OR ((BANK_MATCH_TARGET_CD NOT IN ('DEPOSIT_WITHDRAWAL', 'REFUND_TRANSFER', 'AFFILIATE_PAYOUT', 'VENDOR_BILL', 'SUPPLIER_PAYMENT') OR BANK_DIRECTION_CD = 'WITHDRAWAL') AND (BANK_MATCH_TARGET_CD NOT IN ('COURIER_COMPENSATION', 'SUPPLIER_REFUND', 'CARGO_LOSS_CLAIM') OR BANK_DIRECTION_CD = 'DEPOSIT'))` (보낸 돈은 출금과, 받은 돈은 입금과만 맞음)")
# 짝이 되는 계정 셋 (WC-458 A, 2026-12-25 15:13). 실제 계정과목과 처리 기준은 회계 검토 전이라 미확정
_acc = next(k for k, x in enumerate(EXTRA_GROUPS) if x[0] == 'SETTLEMENT_ACCOUNT'); _ag = EXTRA_GROUPS[_acc]
EXTRA_GROUPS[_acc] = _ag[:5] + (vals(*[v[:4] for v in _ag[5]],
    ('ADVANCE_RECEIVED', '선수금', 'Advance Received', '대변. 결제는 받았지만 아직 매출로 인식하지 않은 돈. 배송 완료되면 매출로, 환불하면 줄어듦 [확인 필요: 회계] (WC-458 A)'),
    ('PREPAID_EXPENSE', '선급비용', 'Prepaid Expense', '차변. 상자는 나갔지만 아직 비용으로 넣지 않은 운임(월 잔액의 미인식 운임과 같은 금액) [확인 필요: 회계] (WC-458 A)'),
    ('OTHER_PAYABLE', '미지급금', 'Other Payable', '대변. 택배사, 알림 업체처럼 물건값이 아닌 청구의 줄 돈. 물건값은 외상매입금 [확인 필요: 회계] (WC-458 A)'),
    ('OTHER_INCOME', '기타 수익', 'Other Income', '대변. 고객에게 받은 수선비와 거두지 못한 적립금만큼 덜 돌려준 금액. 상품값도 배송비도 아님 [확인 필요: 회계] (WC-473 A)')),)
# 회계 기준 버전 (WC-474 A, 사용자 2026-12-25 16:20)
_x = _t('MONTHLY_CLOSING')
_add(_x, _x['cols'][0][0], [('ACCOUNTING_POLICY_VER', '회계 기준 버전', 'Accounting Policy Version', 'VARCHAR(20)', 'Y', '', 'CK (형식), CK (테이블 수준)', '그 달의 금액과 전기 자료를 만든 회계 기준. 회계 검토 전은 `TEMP-1`처럼, 검토가 끝난 것은 `V1`처럼 적는다. 기준의 내용(계정의 짝, 끝수, 매출을 빼는 때, 근거, 검토한 사람과 날)은 버전마다 서버의 파일 하나에 있고 옛 파일은 고치지 않는다. 가마감 전과 다시 연 동안에는 NULL')])
_x['check'] += ["`ACCOUNTING_POLICY_VER IS NULL OR REGEXP_LIKE(ACCOUNTING_POLICY_VER, '^(TEMP-|V)[1-9][0-9]*$')` (`TEMP-숫자`와 `V숫자`만, WC-474 A)",
 "`(SETTLEMENT_CLOSING_STATUS_CD = 'OPEN') = (ACCOUNTING_POLICY_VER IS NULL)` (열린 달은 비우고 가마감한 달은 기준이 있음. 달을 다시 열면 함께 비우고 앞 기준은 다시 열기 행에 남음, WC-474 A)",
 "`(HANDED_OVER_AT IS NULL AND FINALIZED_AT IS NULL) OR (ACCOUNTING_POLICY_VER IS NOT NULL AND REGEXP_LIKE(ACCOUNTING_POLICY_VER, '^V[1-9][0-9]*$'))` (검토가 끝난 기준만 회계 전달과 결산 확정, WC-474 A)"]
# --- 정산 달 다시 열기 (WC-460 A, 사용자 2026-12-25 15:30). 다시 열 때마다 한 줄이라 모든 버전과 앞뒤 금액이 남는다
_x = _t('MONTHLY_CLOSING')
_add(_x, _x['cols'][0][0], [('CLOSING_VERSION_NO', '마감 버전 번호', 'Closing Version Number', 'INT', 'N', '0', 'CK (0 이상), CK (테이블 수준)', '0 = 아직 가마감하지 않음. 처음 가마감하면 1, 다시 연 뒤 다시 가마감할 때마다 1씩 오른다. 줄지 않는다 (WC-460 A)')])
_x['check'].append("`SETTLEMENT_CLOSING_STATUS_CD = 'OPEN' OR CLOSING_VERSION_NO >= 1` (가마감한 달은 버전이 있음, WC-460 A)")
_AM = [('NET_REVENUE', '순매출', 'Net Revenue'), ('COST_OF_SALES', '매출원가', 'Cost of Sales'), ('EXPENSE', '비용', 'Expense'), ('DEBIT_TOTAL', '차변 합계', 'Debit Total')]
_am = lambda p, k, e, n: [(f'{p}_{c}_AMT', f'{k} {a}', f'{e} {b} Amount', 'DECIMAL(15,0)', n, '', '' if p == 'BEFORE' else 'CK (테이블 수준)', d) for (c, a, b), d in zip(_AM, (
    '부가세 제외. 상품 매출 + 배송비 매출 + 기타 수익(`PRODUCT_SALES`, `DELIVERY_FEE_SALES`, `OTHER_INCOME`). 창고 일괄 매각은 넣지 않는다', '`COST_OF_GOODS_SOLD`', '아래 12개 계정의 차변 − 대변: `FREIGHT_EXPENSE`, `PAYMENT_FEE`, `NOTIFICATION_EXPENSE`, `AFFILIATE_COMMISSION`, `ADVERTISING_EXPENSE`, `SAMPLE_EXPENSE`, `CUSTOMER_COMPENSATION`, `SALES_PROMOTION_EXPENSE`, `REPAIR_EXPENSE`, `LOSS`, `INTEREST_EXPENSE`, `FOREIGN_EXCHANGE_LOSS`. 배상 수익과 외환차익은 빼지 않는다. 앞뒤를 견주는 숫자이고 회계의 비용 분류가 아니다', '전기 자료의 차변 합. 대변 합과 같다') if p == 'BEFORE' else ('다시 가마감한 숫자. 바뀌지 않았어도 적는다', '', '', ''))]
_q = dict(t='SCM_SETTLEMENT_CLOSING_REOPENING', ko='정산 달 다시 열기', en='Settlement Closing Reopening',
 desc='가마감하거나 마감한 정산 달을 다시 열어 달라는 요청 1건 = 1행 (WC-460 A). 재무 담당이 요청하고 다른 사람이 승인해야 열린다. 승인하는 순간의 금액을 "앞"에, 다시 가마감한 순간의 금액을 "뒤"에 적으므로 여러 번 열어도 모든 버전의 숫자가 남는다. '
  '회계에 넘긴 달은 열 수 없다. 뒤의 달이 이미 가마감됐으면 뒤의 달부터 연다(월초 값은 앞 달의 월말과 같아야 하므로, WC-425 A). 예: 1월 버전 1을 가마감한 뒤 택배 청구서 17,050원이 와서 정재무가 요청하고 윤승인이 승인하면 1월이 열리고, 비용을 넣고 다시 가마감하면 버전 2가 된다.',
 basis='WC-460 A, WC-459 B, WC-48 A', pk='대리 PK `CLOSING_REOPENING_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep='월 마감과 같음 (결산 확정 + 10년)',
 cols=[
  ('식별', [
   ('CLOSING_REOPENING_ID', '다시 열기 고유 식별 번호', 'Closing Reopening Unique Identifier', 'BIGINT', 'N', '', 'PK', 'PK'),
   ('SETTLEMENT_CLOSING_ID', '정산 월 마감 식별 번호', 'Settlement Closing Identifier', 'BIGINT', 'N', '', 'FK → `SCM_SETTLEMENT_MONTHLY_CLOSING`, UK (일부)', '다시 여는 달'),
   ('REOPENING_SN', '다시 열기 순번', 'Reopening Sequence Number', 'INT', 'N', '', 'UK (일부), CK (1 이상)', '그 달의 몇 번째 요청인지. 반려하거나 거둔 요청도 센다'),
   ('CLOSING_REOPENING_STATUS_CD', '다시 열기 상태 코드', 'Closing Reopening Status Code', 'VARCHAR(20)', 'N', "'REQUESTED'", 'CK (값 목록), CK (테이블 수준)', '승인 대기, 승인(달이 열림), 반려, 거둠, 다시 가마감함'),
  ]),
  ('마감 버전', [
   ('BEFORE_CLOSING_STATUS_CD', '열기 전 마감 상태 코드', 'Before Closing Status Code', 'VARCHAR(20)', 'N', '', 'CK (테이블 수준)', '가마감 또는 마감. 정산 마감 상태 그룹의 값'),
   ('BEFORE_CLOSING_VERSION_NO', '열기 전 마감 버전 번호', 'Before Closing Version Number', 'INT', 'N', '', 'CK (1 이상)', '요청할 때 본 버전. 승인할 때 달라졌으면 승인을 막는다'),
   ('BEFORE_ACCOUNTING_POLICY_VER', '열기 전 회계 기준 버전', 'Before Accounting Policy Version', 'VARCHAR(20)', 'N', '', 'CK (형식)', '앞 금액을 만든 회계 기준. 월 마감 행에서 복사 (WC-474 A)'),
   ('AFTER_CLOSING_VERSION_NO', '다시 가마감한 버전 번호', 'After Closing Version Number', 'INT', 'Y', '', 'CK (테이블 수준)', '다시 가마감하면 앞 버전 + 1'),
   ('AFTER_ACCOUNTING_POLICY_VER', '다시 가마감한 회계 기준 버전', 'After Accounting Policy Version', 'VARCHAR(20)', 'Y', '', 'CK (형식), CK (테이블 수준)', '뒤 금액을 만든 회계 기준. 앞과 같으면 자료만 바뀐 것이고, 다르면 기준이 바뀐 것이다. 월 마감의 지금 버전과 같아야 한다 (WC-474 A)'),
  ]),
  ('요청', [
   ('REQUEST_REASON_CN', '요청 사유', 'Request Reason', 'VARCHAR(334)', 'N', '', '', '예: 1월 택배 청구서가 2월 3일에 옴'),
   ('EVIDENCE_JSON', '증빙 파일 목록', 'Evidence Files JSON', 'JSON', 'Y', '', 'CK (테이블 수준)', '경로, 지문, 올린 사람, 일시. 있으면 1개 이상'),
   ('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requested By Administrator Identifier', 'BIGINT', 'N', '', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '로그인한 재무 담당. 화면에서 고를 수 없음'),
   ('REQUESTED_AT', '요청 일시', 'Requested At', 'DATETIME(6)', 'N', '', '', ''),
  ]),
  ('판단', [
   ('DECIDED_BY_ADMIN_USER_ID', '판단 관리자 식별 번호', 'Decided By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '승인하거나 반려한 사람. 거두면 요청한 본인'),
   ('DECIDED_AT', '판단 일시', 'Decided At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)', '승인이면 달이 열린 시각'),
   ('DECISION_REASON_CN', '판단 사유', 'Decision Reason', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)', '반려와 거둠이면 필수'),
  ]),
  ('열기 전 금액', _am('BEFORE', '열기 전', 'Before', 'N') + [
   ('BEFORE_ACCOUNT_AMT_JSON', '열기 전 계정별 금액', 'Before Account Amounts JSON', 'JSON', 'N', '', 'CK (테이블 수준)', '계정 코드 → 차변 − 대변. 승인하는 트랜잭션이 전기 자료에서 다시 읽어 적는다. 요청할 때의 값과 다르면 승인을 막는다'),
  ]),
  ('다시 가마감한 금액', _am('AFTER', '다시 가마감한', 'After', 'Y') + [
   ('AFTER_ACCOUNT_AMT_JSON', '다시 가마감한 계정별 금액', 'After Account Amounts JSON', 'JSON', 'Y', '', 'CK (테이블 수준)', ''),
   ('RECLOSED_BY_ADMIN_USER_ID', '다시 가마감한 관리자 식별 번호', 'Reclosed By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '배치가 준비했으면 NULL'),
   ('RECLOSED_AT', '다시 가마감한 일시', 'Reclosed At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)', ''),
  ]),
  ('동시 수정', [('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (0 이상)', '')]),
 ],
 check=[
  "`BEFORE_CLOSING_STATUS_CD IN ('PRE_CLOSED', 'CLOSED')` (열린 달과 결산 확정한 달은 열 것이 없음)",
  "`(CLOSING_REOPENING_STATUS_CD = 'REQUESTED') = (DECIDED_BY_ADMIN_USER_ID IS NULL) AND (DECIDED_BY_ADMIN_USER_ID IS NULL) = (DECIDED_AT IS NULL)` (판단하기 전에만 비어 있음)",
  "`CLOSING_REOPENING_STATUS_CD NOT IN ('APPROVED', 'REJECTED', 'RECLOSED') OR DECIDED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID` (자기 승인과 자기 반려 금지)",
  "`CLOSING_REOPENING_STATUS_CD <> 'WITHDRAWN' OR DECIDED_BY_ADMIN_USER_ID = REQUESTED_BY_ADMIN_USER_ID` (거두는 것은 본인만)",
  "`CLOSING_REOPENING_STATUS_CD NOT IN ('REJECTED', 'WITHDRAWN') OR DECISION_REASON_CN IS NOT NULL` (반려와 거둠은 까닭 필수)",
  "`(CLOSING_REOPENING_STATUS_CD = 'RECLOSED') = (RECLOSED_AT IS NOT NULL) AND (RECLOSED_AT IS NULL) = (AFTER_CLOSING_VERSION_NO IS NULL) AND (RECLOSED_AT IS NOT NULL OR RECLOSED_BY_ADMIN_USER_ID IS NULL)` (다시 가마감하면 시각과 버전이 함께)",
  "`(RECLOSED_AT IS NULL) = (AFTER_NET_REVENUE_AMT IS NULL) AND (RECLOSED_AT IS NULL) = (AFTER_COST_OF_SALES_AMT IS NULL) AND (RECLOSED_AT IS NULL) = (AFTER_EXPENSE_AMT IS NULL) AND (RECLOSED_AT IS NULL) = (AFTER_DEBIT_TOTAL_AMT IS NULL) AND (RECLOSED_AT IS NULL) = (AFTER_ACCOUNT_AMT_JSON IS NULL)` (뒤의 금액 다섯은 함께)",
  "`(RECLOSED_AT IS NULL) = (AFTER_ACCOUNTING_POLICY_VER IS NULL)` (다시 가마감하면 기준도 함께, WC-474 A)",
  "`REGEXP_LIKE(BEFORE_ACCOUNTING_POLICY_VER, '^(TEMP-|V)[1-9][0-9]*$') AND (AFTER_ACCOUNTING_POLICY_VER IS NULL OR REGEXP_LIKE(AFTER_ACCOUNTING_POLICY_VER, '^(TEMP-|V)[1-9][0-9]*$'))` (`TEMP-숫자`와 `V숫자`만)",
  "`AFTER_CLOSING_VERSION_NO IS NULL OR AFTER_CLOSING_VERSION_NO = BEFORE_CLOSING_VERSION_NO + 1` (버전은 하나씩 오름)",
  "`(DECIDED_AT IS NULL OR DECIDED_AT >= REQUESTED_AT) AND (RECLOSED_AT IS NULL OR RECLOSED_AT >= DECIDED_AT)` (요청 → 판단 → 다시 가마감의 차례)",
  "`JSON_TYPE(BEFORE_ACCOUNT_AMT_JSON) = 'OBJECT' AND (AFTER_ACCOUNT_AMT_JSON IS NULL OR JSON_TYPE(AFTER_ACCOUNT_AMT_JSON) = 'OBJECT') AND (EVIDENCE_JSON IS NULL OR (JSON_TYPE(EVIDENCE_JSON) = 'ARRAY' AND JSON_LENGTH(EVIDENCE_JSON) >= 1))`"],
 idx=[
  'UK `UK_SCM_SETTLEMENT_CLOSING_REOPENING_CLOSING_SN` (`SETTLEMENT_CLOSING_ID`, `REOPENING_SN`) (FK 인덱스를 겸함)',
  "UK 함수 인덱스: `UK_SCM_SETTLEMENT_CLOSING_REOPENING_LIVE` `((CASE WHEN CLOSING_REOPENING_STATUS_CD IN ('REQUESTED', 'APPROVED') THEN SETTLEMENT_CLOSING_ID END))` (한 달에 진행 중인 것은 하나)",
  'IX `IX_SCM_SETTLEMENT_CLOSING_REOPENING_STATUS_AT` (`CLOSING_REOPENING_STATUS_CD`, `REQUESTED_AT`) (승인을 기다리는 목록)',
  'IX `IX_SCM_SETTLEMENT_CLOSING_REOPENING_REQUESTED_BY` (`REQUESTED_BY_ADMIN_USER_ID`, FK)',
  'IX `IX_SCM_SETTLEMENT_CLOSING_REOPENING_DECIDED_BY` (`DECIDED_BY_ADMIN_USER_ID`, FK)',
  'IX `IX_SCM_SETTLEMENT_CLOSING_REOPENING_RECLOSED_BY` (`RECLOSED_BY_ADMIN_USER_ID`, FK)'],
 pii=False, ldel=False)
T.append(_q); _B4[_q['t']] = _q; next(ns for g, ns in TABLE_GROUPS if g == '마감·보고').append(_q['t'])
CODES['CLOSING_REOPENING_STATUS_CD'] = vals(('REQUESTED', '승인 대기', 'Requested', ''), ('APPROVED', '승인', 'Approved', '달이 열려 있음'), ('REJECTED', '반려', 'Rejected', '까닭 필수'), ('WITHDRAWN', '거둠', 'Withdrawn', '요청한 본인만'), ('RECLOSED', '다시 가마감함', 'Reclosed', '새 버전이 생김'))
# --- 정산 전 판매의 반품 (WC-461 A). 없는 매출 줄을 지어내지 않고 실제 배송 완료 이력과 주문 번호를 가리킨다
_val('REVENUE_EVENT_CD', ('PRE_OPENING_RETURN', '정산 전 판매의 반품', 'Pre-Opening Sale Return', '정산을 열기 전에 배송 완료된 상품을 연 뒤에 반품하거나 배송 완료를 되돌린 것. 원래 매출 줄이 없으므로 그 배송 완료 이력을 가리킨다. 반품이면 클레임 상품도 적는다. 원가는 승인된 처음 값의 그 품목 단가 (WC-461 A)'))
_x = _t('REVENUE_LEDGER')
_P4.swap(_x, 'check', "`REVENUE_EVENT_CD NOT IN ('RECOGNITION_REVERSAL', 'RETURN') OR (RECOGNIZED_QTY <= -1", next(c for c in _x['check'] if c.startswith("`REVENUE_EVENT_CD NOT IN ('RECOGNITION_REVERSAL', 'RETURN') OR (RECOGNIZED_QTY <= -1")).replace("('RECOGNITION_REVERSAL', 'RETURN')", "('RECOGNITION_REVERSAL', 'RETURN', 'PRE_OPENING_RETURN')"))
_P4.swap(_x, 'check', '`REFUND_REQUEST_ID IS NULL OR FEE_TYPE_CD IS NOT NULL`', "`REFUND_REQUEST_ID IS NULL OR FEE_TYPE_CD IS NOT NULL OR REVENUE_EVENT_CD = 'PRE_OPENING_RETURN'` (환불 요청은 배송비 환불과 정산 전 판매의 반품에만, WC-461 A)")
_x['check'].append("`REVENUE_EVENT_CD <> 'PRE_OPENING_RETURN' OR (ORIGINAL_REVENUE_LEDGER_ID IS NULL AND ORDER_ITEM_STATUS_HIST_ID IS NOT NULL AND (REFUND_REQUEST_ID IS NULL OR CLAIM_ITEM_ID IS NOT NULL))` (원래 매출 줄은 없고 실제 배송 완료 이력은 필수, WC-461 A)")
_x['cols'] = [(g, [tuple(v.replace('`CORRECT:{원래 원장 ID}:{순번}`.', '`CORRECT:{원래 원장 ID}:{순번}`, `PRE_OPENING_RETURN:{클레임 상품 ID}`, `PRE_OPENING_REVERSAL:{되돌린 이력 ID}` (WC-461 A).')
    .replace('인식·되돌림의 근거인 배송 완료 판정 이력 (WC-18 B).', '인식·되돌림의 근거인 배송 완료 판정 이력 (WC-18 B). 정산 전 판매의 반품이면 정산을 열기 전의 그 배송 완료 이력 (WC-461 A).')
    .replace('환불로 생긴 배송비 줄이면 결제 환불 요청.', '환불로 생긴 배송비 줄과 정산 전 판매의 반품이면 결제 환불 요청. 정산 전 판매의 금액은 그 요청의 실제 환불 금액에서 읽는다 (WC-461 A).') if isinstance(v, str) else v for v in c) for c in cs]) for g, cs in _x['cols']]
assert sum('WC-461 A' in str(c) for _, cs in _x['cols'] for c in cs) == 3
# --- 회계 검토 전이라 확정하지 않은 두 규칙은 정책값으로 (WC-459 B)
POLICY += [('VAT_ROUND_HALF_UP_YN', '부가세 원 미만 반올림 여부', 'VAT Half-Up Rounding', 'N', 'NONE', 'WC-459 B', 'N = 버림, Y = 반올림. 매출 원장 줄마다 계산하고 월 합계는 줄의 합이다. 회계 검토 전이라 확정이 아니다 [확인 필요: 회계]. 이미 넣은 줄은 값을 바꿔도 다시 계산하지 않는다.'),
           ('PG_FEE_ON_PAYOUT_MONTH_YN', 'PG 수수료 입금월 인식 여부', 'PG Fee Recognized in Payout Month', 'N', 'NONE', 'WC-459 B', 'N = 거래한 달의 비용, Y = 입금된 달의 비용. 회계 검토 전이라 확정이 아니다 [확인 필요: 회계]. 가마감한 달은 바꾸지 않는다.')]
# --- 거두지 못한 적립금과 반품의 회차 (WC-467 A, WC-468 A)
_val('FEE_TYPE_CD', ('POINT_SHORTAGE', '거두지 못한 적립금', 'Point Shortage', '반품할 때 거둘 구매 적립을 고객이 이미 써서 환불에서 뺀 금액. 상품 매출은 전액 빼고 이것은 따로 적는다. 계정과 부가세는 회계 검토 전이라 미확정 [확인 필요: 회계, 세무] (WC-468 A)'))
_x = _t('REVENUE_LEDGER')
_o = next(c for c in _x['check'] if "'RETURN_DELIVERY', 'EXCHANGE_DELIVERY', 'REPAIR')" in c)
_P4.swap(_x, 'check', _o, _o.replace("'EXCHANGE_DELIVERY', 'REPAIR')", "'EXCHANGE_DELIVERY', 'REPAIR', 'POINT_SHORTAGE')"))
_x['cols'] = [(g, [tuple(v.replace('`RETURN:{클레임 상품 ID}`', '`RETURN:{판매 후 환불 상세 ID}`').replace('`PRE_OPENING_RETURN:{클레임 상품 ID}`', '`PRE_OPENING_RETURN:{판매 후 환불 상세 ID}`').replace('`CLAIM_FEE:{구분}:{클레임 ID}`', '`CLAIM_FEE:{구분}:{판매 후 환불 상세 ID}`(반품이 아닌 클레임이면 클레임 ID)')
    .replace('배송 완료 일시(WC-18 B), 반품 완료 일시 등 원천 시각.', '배송 완료 일시(WC-18 B), 반품은 검수 확정 일시나 환불 완료 일시(정책값 `RETURN_REVENUE_ON_REFUND_YN`, 미확정) 등 원천 시각 (WC-467 A).') if isinstance(v, str) else v for v in c) for c in cs]) for g, cs in _x['cols']]
assert sum('판매 후 환불 상세 ID' in str(c) for _, cs in _x['cols'] for c in cs) == 1 and sum('RETURN_REVENUE_ON_REFUND_YN' in str(c) for _, cs in _x['cols'] for c in cs) == 1
POLICY += [('RETURN_REVENUE_ON_REFUND_YN', '반품 매출 환불일 차감 여부', 'Return Revenue Deducted on Refund', 'N', 'NONE', 'WC-467 A', 'N = 검수를 확정한 날에 매출을 뺌, Y = 환불이 끝난 날에 뺌. 어느 쪽이든 도착할 때마다 따로 적는다. 회계 검토 전이라 확정이 아니다 [확인 필요: 회계].')]
P4_LATE_VALS4 = [('REVENUE_EVENT', 'PRE_OPENING_RETURN'), ('SETTLEMENT_POLICY', 'VAT_ROUND_HALF_UP_YN'), ('SETTLEMENT_POLICY', 'PG_FEE_ON_PAYOUT_MONTH_YN'), ('FEE_TYPE', 'POINT_SHORTAGE'), ('SETTLEMENT_POLICY', 'RETURN_REVENUE_ON_REFUND_YN'), ('SETTLEMENT_ACCOUNT', 'OTHER_INCOME')]  # 번호는 맨 뒤
P4_FIXED_GROUPS = {'CLOSING_REOPENING_STATUS_CD': (2260, 106684)}  # 정산 블록의 그룹 번호가 다 차서 2번의 번호표에서 받음
P4_LATE_VALS2 = [('ADJUSTMENT_TYPE', 'TRANSIT_LOSS'), ('BANK_MATCH_TARGET', 'CARGO_LOSS_CLAIM'), ('ADJUSTMENT_TYPE', 'RECOVERY_FEE')]  # 번호는 맨 뒤
P4_LATE_GROUPS = ('FEE_TYPE_CD', 'OPENING_BASIS_CD', 'JOURNAL_SOURCE_CD', 'OPENING_BALANCE_TYPE_CD', 'OPENING_BALANCE_BASIS_CD', 'OPENING_BALANCE_STATUS_CD', 'COST_BASIS_STATUS_CD', 'NEGATIVE_SETTLEMENT_METHOD_CD')
P4_LATE_VALS3 = [('SETTLEMENT_ACCOUNT', c) for c in ('ADVANCE_RECEIVED', 'PREPAID_EXPENSE', 'OTHER_PAYABLE')]  # 번호는 맨 뒤
P4_LATE_GROUPS2 = ('ADJUSTMENT_REQUEST_STATUS_CD',)  # 번호는 맨 뒤
P4_LATE_VALS = [('PG_PAYOUT_STATUS', 'CARRIED_OVER'), ('MATCH_STATUS', 'RETURNED'), ('BANK_MATCH_TARGET', 'SUPPLIER_REFUND'), ('DIFFERENCE_TYPE', 'DUPLICATE_BILLED'), ('DIFFERENCE_TYPE', 'PAYEE_ACCOUNT_MISMATCH'), ('VAT_LINE_KIND', 'EXPENSE_PURCHASE')]
PHASE = {t['t']: '4차' for t in T}
P4_COUNT = {'REVENUE_LEDGER': 37, 'MONTHLY_REVENUE': 23, 'FREIGHT_COST_ALLOCATION': 22, 'ITEM_MONTHLY_COST': 26, 'ADJUSTMENT_LEDGER': 26, 'ADJUSTMENT_REQUEST': 32, 'EXTERNAL_FILE': 27, 'EXTERNAL_FILE_LINE': 20, 'PG_TRANSACTION': 33, 'PG_PAYOUT': 25, 'PG_FEE_CONTRACT': 21, 'BANK_TRANSACTION': 24,
  'RECONCILIATION_RUN': 25, 'RECONCILIATION_DIFFERENCE': 31, 'AFFILIATE': 36, 'AFFILIATE_PAYOUT': 36, 'MONTHLY_CLOSING': 24, 'CLOSING_REOPENING': 35, 'MONTHLY_BALANCE': 23, 'MONTHLY_VAT': 23, 'JOURNAL_SUMMARY': 22, 'OPENING_BALANCE': 25}
assert len(T) == 22
_bad = {n: (_P4.count(_t(n)), k) for n, k in P4_COUNT.items() if _P4.count(_t(n)) != k}
assert not _bad, _bad

# 나눠 반품한 마지막 회차는 끝수가 음수라, 끝수를 더한 할인 칸이 몇 원 양수가 될 수 있다 (20번이 찾음, 2026-12-25). 정확한 폭은 매일 검증이 본다
_x = next(t for t in T if t['t'] == 'SCM_SETTLEMENT_REVENUE_LEDGER')
_i = next(i for i, c in enumerate(_x['check']) if c.startswith("`REVENUE_EVENT_CD NOT IN ('RECOGNITION_REVERSAL', 'RETURN', 'PRE_OPENING_RETURN')") and 'DISCOUNT_AMT <= 0' in c)
_x['check'][_i] = _x['check'][_i].replace('DISCOUNT_AMT <= 0', "DISCOUNT_AMT <= IF(REVENUE_EVENT_CD = 'RECOGNITION_REVERSAL', 0, 1000)").replace('모두 0 이하. 정정만', '모두 0 이하. 반품의 할인 칸만 끝수 때문에 몇 원 양수가 될 수 있음. 정정만')

# 미수령 환불은 신청 상품이 없는 반품 줄 (WC-469 A). 키로 가른다
_i = next(i for i, c in enumerate(_x['check']) if c.startswith("`REVENUE_EVENT_CD <> 'RETURN' OR CLAIM_ITEM_ID IS NOT NULL`"))
_x['check'][_i] = "`REVENUE_EVENT_CD <> 'RETURN' OR (CLAIM_ITEM_ID IS NULL) = (LEDGER_KEY_VAL LIKE 'MISSING_REFUND:%')` (반품은 신청 상품 필수. 구매 확정 뒤 미수령만 비고 키는 `MISSING_REFUND:{판매 후 환불 상세 ID}`, WC-469 A)"
_i = next(i for i, c in enumerate(_x['check']) if c.startswith("`REVENUE_EVENT_CD <> 'PRE_OPENING_RETURN'"))
_x['check'][_i] = _x['check'][_i].replace('(REFUND_REQUEST_ID IS NULL OR CLAIM_ITEM_ID IS NOT NULL)', "(REFUND_REQUEST_ID IS NULL OR CLAIM_ITEM_ID IS NOT NULL OR LEDGER_KEY_VAL LIKE 'PRE_OPENING_RETURN:MISSING:%')")
# 짝 계정 (WC-472 A)
for _n in ('ADJUSTMENT_REQUEST', 'ADJUSTMENT_LEDGER'):
    _x = next(t for t in T if t['t'] == 'SCM_SETTLEMENT_' + _n)
    for _, _g in _x['cols']:
        _j = next((j for j, c in enumerate(_g) if c[0] == 'ACCOUNT_CD'), None)
        if _j is not None: _g.insert(_j + 1, ('COUNTER_ACCOUNT_CD', '상대 계정 코드', 'Counter Account Code', 'VARCHAR(30)', 'N', '', 'CK (테이블 수준)', '한 금액을 적는 두 계정 중 나머지 하나 (WC-472 A). 조정 금액이 +이면 전기 계정이 차변, 상대 계정이 대변이고 −이면 반대다. 마감 뒤 조정과 기타는 요청하는 재무 담당이 고르고, 나머지 유형은 서버가 회계 기준의 짝을 적는다. 예: 11월 창고 청소비를 아직 주지 않았으면 잡손실 / 미지급금')); break
    _x['check'].append('`ACCOUNT_CD <> COUNTER_ACCOUNT_CD` (두 계정은 달라야 함, WC-472 A)')
_K = ('ADJUSTMENT_LEDGER_ID', 'LEDGER_KEY_VAL', 'ADJUSTMENT_TYPE_CD', 'ADJUSTMENT_AMT', 'ADJUSTMENT_YM', 'ORIGINAL_YM', 'ACCOUNT_CD', 'COUNTER_ACCOUNT_CD')
_KS = ', '.join(f'`{c}`' for c in _K)
next(t for t in T if t['t'] == 'SCM_SETTLEMENT_ADJUSTMENT_LEDGER')['idx'].append(f'UK `UK_SCM_SETTLEMENT_ADJUSTMENT_LEDGER_APPROVED_CONTENT` ({_KS}) (승인된 요청의 복합 FK가 가리킴)')
_x = next(t for t in T if t['t'] == 'SCM_SETTLEMENT_ADJUSTMENT_REQUEST')
_i = next(i for i, c in enumerate(_x['idx']) if '_REQUEST_LEDGER`' in c)
_x['idx'][_i] = f'UK `UK_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_LEDGER` (`ADJUSTMENT_LEDGER_ID`) (원장 줄 하나에 요청 하나)'
_x['idx'] += [f'FK `FK_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_APPROVED_CONTENT` ({_KS}) → `SCM_SETTLEMENT_ADJUSTMENT_LEDGER` ({_KS}) (복합 FK. 승인한 계정, 금액, 유형, 달이 원장과 같아야 저장되고, 승인 뒤에는 두 쪽 모두 바꿀 수 없음, WC-472 A)',
 f'IX `IX_SCM_SETTLEMENT_ADJUSTMENT_REQUEST_APPROVED_CONTENT` ({_KS}) (FK)']
_P4.edit(_x, 'ADJUSTMENT_LEDGER_ID', cons='복합 FK → `SCM_SETTLEMENT_ADJUSTMENT_LEDGER` (키, 유형, 금액, 달, 두 계정과 함께), UK, CK (테이블 수준)')
