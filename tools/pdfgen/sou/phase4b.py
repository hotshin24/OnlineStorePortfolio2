# 생산·소싱 4차 다음 줄 4개 표: 입고 원가, 매입 원장, 업체 반품, 지급 건 (10번 2026-12-25). data.py 끝에서 phase4.py 다음에 실행한다.
# 사용자 승인 2026-12-25 08:26 (1번 창): WC-436 조건부 A, WC-407 A, WC-408 A, WC-411 A. 조건 원문은 docs/db/2-4차구현/01_승인묶음.md
_RC, _LG, _VR, _SP = (_B4['SCM_' + n] for n in ('RECEIPT_COST', 'PURCHASE_LEDGER', 'VENDOR_RETURN', 'SUPPLIER_PAYMENT'))
def _aft(t, name, new):
    """name 칸 바로 뒤에 새 칸을 넣는다."""
    for _g, cs in t['cols']:
        for i, c in enumerate(cs):
            if c[0] == name: cs[i + 1:i + 1] = new; return
    raise AssertionError((t['t'], name))
# --- 입고 원가: 도착 1번(입고 줄)마다 1행 (WC-407 A)
_aft(_RC, 'INBOUND_PLAN_ID', [fk('RECEIPT_LINE_ID', '창고 입고 줄 식별 번호', 'Receipt Line Identifier', 'SCM_RECEIPT_LINE', 'Y', 'UK, CK (테이블 수준)', '원가의 단위. 한 입고 예정이 두 번에 나눠 도착하면 행이 두 개라 앞 달에 확정한 원가를 고치지 않는다 (WC-407 A).'),
  fk('CARGO_SHIPMENT_ITEM_ID', '선적 상품 식별 번호', 'Cargo Shipment Item Identifier', 'SCM_CARGO_SHIPMENT_ITEM', 'Y', desc='이 도착분의 환율과 관세를 읽을 선적 상품. 해외 조달을 열 때부터 쓰고 국내 원화는 비운다 (WC-407 A).')])
_P4.swap(_RC, 'check', "`(INBOUND_PLAN_ID IS NULL) <>", "`(RECEIPT_LINE_ID IS NULL) <> (MATERIAL_LEDGER_ID IS NULL) AND (RECEIPT_LINE_ID IS NULL) = (INBOUND_PLAN_ID IS NULL)` (대상 하나, WC-407 A)")
_RC['check'] += ["`RECEIPT_QTY > 0 AND CONFIRMED_UNIT_COST_AMT = ROUND(TOTAL_COST_AMT / RECEIPT_QTY, 4)` (단가 = 합계 ÷ 수량)",
                 "`CURRENCY_CD <> 'KRW' OR GOODS_FOREIGN_AMT = GOODS_KRW_AMT` (원화는 두 금액이 같음)"]
_P4.edit(_RC, 'RECEIPT_QTY', dflt='', add='입고 줄에서 받기로 한 수량. 검수 불량도 값을 치르는 동안은 들어간다.')
_P4.swap(_RC, 'idx', 'UK `UK_SCM_RECEIPT_COST_INBOUND_PLAN_ID`', 'IX `IX_SCM_RECEIPT_COST_INBOUND_PLAN_ID` (`INBOUND_PLAN_ID`, FK)')
_RC['idx'] += ['UK `UK_SCM_RECEIPT_COST_RECEIPT_LINE_ID` (`RECEIPT_LINE_ID`) (도착 1번에 원가 1행, WC-407 A)', 'IX `IX_SCM_RECEIPT_COST_CARGO_SHIPMENT_ITEM_ID` (`CARGO_SHIPMENT_ITEM_ID`, FK)']
_RC['desc'] += ' 입고를 완료할 때 임시로 만들고, 그 입고 줄의 검수를 모두 마친 트랜잭션이 확정한다. 확정한 행은 고치지 않는다 (WC-407 A).'
# --- 매입 확정 원장
_P4.rename(_LG, {'SHIPMENT_ITEM_ID': 'CARGO_SHIPMENT_ITEM_ID', 'DEDUCTION_NOTICE_FILE_PATH_VAL': 'DEDUCTION_NOTICE_FILE_URL'})
_aft(_LG, 'INBOUND_PLAN_ID', [fk('RECEIPT_LINE_ID', '창고 입고 줄 식별 번호', 'Receipt Line Identifier', 'SCM_RECEIPT_LINE', 'Y', 'CK (테이블 수준)', '국내 매입 확정의 단위. 키는 `CONFIRM:RECEIPT:{입고 줄 ID}`라 같은 도착을 두 번 넣지 못한다 (WC-407 A).')])
_P4.swap(_LG, 'check', "`PURCHASE_LEDGER_EVENT_CD <> 'CONFIRM' OR", "`PURCHASE_LEDGER_EVENT_CD <> 'CONFIRM' OR ((RECEIPT_LINE_ID IS NOT NULL) + (CARGO_SHIPMENT_ITEM_ID IS NOT NULL) + (MATERIAL_LEDGER_ID IS NOT NULL) = 1 AND FOREIGN_AMT >= 0 AND LEDGER_QTY > 0)` (확정 대상 하나, WC-407 A)")
_LG['check'] += ["`RECEIPT_LINE_ID IS NULL OR INBOUND_PLAN_ID IS NOT NULL` (입고 줄이 있으면 입고 예정도)",
                 "`CURRENCY_CD <> 'KRW' OR (EXCHANGE_RATE_VAL IS NULL AND FOREIGN_AMT = KRW_AMT)` (원화는 두 금액이 같음)",
                 "`CURRENCY_CD = 'KRW' OR EXCHANGE_RATE_VAL IS NOT NULL` (외화는 환율 필수)"]
_P4.swap(_LG, 'idx', 'IX `IX_SCM_PURCHASE_LEDGER_ORIGINAL`', 'UK `UK_SCM_PURCHASE_LEDGER_ORIGINAL` (`ORIGINAL_PURCHASE_LEDGER_ID`) (한 행은 한 번만 정정)')
_LG['idx'].append('IX `IX_SCM_PURCHASE_LEDGER_RECEIPT_LINE_ID` (`RECEIPT_LINE_ID`, FK)')
_LG['desc'] += (' 정정은 원래 행의 금액과 수량을 그대로 뒤집은 행이고, 바른 값은 새 확정·차감 행으로 다시 넣는다. 원래 행이 지급 건에 담기지 않았을 때는 둘을 같은 지급에 담고, 이미 지급했으면 다음 지급에 담는다. '
                '지급 건 번호는 비어 있을 때만 채우는 조건부 UPDATE라 한 행이 두 지급에 들어가지 않는다 (WC-407 A, WC-436 조건부 A).')
# --- 업체 반품·차감 (WC-411 A)
_P4.rename(_VR, {'RETURN_REASON_DESC': 'RETURN_REASON_CN', 'PROCESSED_ADMIN_USER_ID': 'PROCESSED_BY_ADMIN_USER_ID'})
_aft(_VR, 'VENDOR_RETURN_ID', [('VENDOR_RETURN_NO', '업체 반품 번호', 'Vendor Return Number', 'VARCHAR(12)', 'N', '', 'UK, CK (형식)', '협력사와 주고받는 번호. `VR` + YYMM + `-` + 순번 4자리. 예: `VR2612-0001` (WC-411 A).'),
  cd('VENDOR_RETURN_STATUS_CD', '업체 반품 상태 코드', 'Vendor Return Status Code', d="'DRAFT'", ck='CK (값 목록), CK (테이블 수준)', desc='작성 → 승인 → 반출됨 → 완료, 또는 취소. 승인 전에는 재고도 대금도 줄지 않는다. 취소는 창고가 내보내기 전까지만 (WC-411 A).')])
_VR['cols'].append(('승인', [adm('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', '작성한 관리자와 달라야 한다 (WC-411 A).'),
  ts('APPROVED_AT', '승인 일시', 'Approved At', '이 값이 있어야 창고가 처분 작업을 만들 수 있다 (WC-411 A).'),
  txt('CANCEL_REASON_CN', '취소 사유', 'Cancel Reason', 167, '취소일 때만 (WC-411 A).')]))
_VR['cols'].append(('협력사 수령', [cnt('SUPPLIER_RECEIVED_QTY', '협력사가 받은 수량', 'Supplier Received Quantity', '협력사가 받았다고 알려 온 수량. 내보낸 수량과 다를 수 있어 따로 적는다. 0도 뜻이 있어(하나도 못 받음) 모르면 비운다 (WC-411 A의 2026-12-25 조건).', null='Y'),
  ts('SUPPLIER_RECEIVED_AT', '협력사 수령 일시', 'Supplier Received At', '받은 수량과 함께 채운다.'),
  txt('QTY_DIFFERENCE_RESOLUTION_CN', '수량 차이 처리 내용', 'Quantity Difference Resolution', 334, '받은 수량이 내보낸 수량과 다를 때 어떻게 정리했는지. 예: "운송 중 1장 분실, 2장 값만 깎기로 합의" (2026-12-25 조건).'),
  ('AGREED_DEDUCTION_AMT', '합의한 최종 차감 금액 (거래 통화)', 'Agreed Deduction Amount', UNIT, 'Y', '', 'CK (0 이상)', '수량이 달라 깎을 금액을 바꿨을 때만. 매입 원장은 처음 차감 행을 뒤집고 이 금액으로 다시 넣는다 (2026-12-25 조건).'),
  adm('DIFFERENCE_APPROVED_BY_ADMIN_USER_ID', '수량 차이 승인 관리자 식별 번호', 'Difference Approved By Administrator Identifier', '차이 처리를 승인한 사람. 작성한 관리자와 달라야 한다 (2026-12-25 조건).')]))
_VR['cols'].append(('동시 수정', [rowver()])); _P4.edit(_VR, 'ROW_VER', typ=_BIG)
_VR['check'] += ["`VENDOR_RETURN_NO REGEXP '^VR[0-9]{4}-[0-9]{4}$'`",
 "`(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> PROCESSED_BY_ADMIN_USER_ID)` (작성 ≠ 승인, WC-411 A)",
 "`VENDOR_RETURN_STATUS_CD NOT IN ('APPROVED', 'CARRIED_OUT', 'COMPLETED') OR APPROVED_AT IS NOT NULL` (승인 없이 반출·완료 불가)",
 "`VENDOR_RETURN_STATUS_CD NOT IN ('APPROVED', 'CARRIED_OUT', 'COMPLETED') OR DEDUCTION_AMT = 0 OR SUPPLIER_AGREED_AT IS NOT NULL` (깎으려면 협력사 합의)",
 "`(VENDOR_RETURN_STATUS_CD = 'CANCELED') = (CANCEL_REASON_CN IS NOT NULL)`",
 "`(SUPPLIER_RECEIVED_QTY IS NULL) = (SUPPLIER_RECEIVED_AT IS NULL) AND (SUPPLIER_RECEIVED_QTY IS NULL OR VENDOR_RETURN_STATUS_CD IN ('CARRIED_OUT', 'COMPLETED'))` (내보낸 뒤에만 수령)",
 "`VENDOR_RETURN_STATUS_CD <> 'COMPLETED' OR VENDOR_RETURN_TYPE_CD = 'DEDUCT_ONLY' OR (SUPPLIER_RECEIVED_QTY IS NOT NULL AND (SUPPLIER_RECEIVED_QTY = RETURN_QTY OR (QTY_DIFFERENCE_RESOLUTION_CN IS NOT NULL AND DIFFERENCE_APPROVED_BY_ADMIN_USER_ID IS NOT NULL)))` (받은 수량이 같거나, 차이를 승인받아 정리해야 완료)",
 "`DIFFERENCE_APPROVED_BY_ADMIN_USER_ID IS NULL OR DIFFERENCE_APPROVED_BY_ADMIN_USER_ID <> PROCESSED_BY_ADMIN_USER_ID`",
 "`AGREED_DEDUCTION_AMT IS NULL OR DIFFERENCE_APPROVED_BY_ADMIN_USER_ID IS NOT NULL` (깎을 금액을 바꾸려면 승인)"]
_VR['idx'] += ['UK `UK_SCM_VENDOR_RETURN_VENDOR_RETURN_NO` (`VENDOR_RETURN_NO`)', 'IX `IX_SCM_VENDOR_RETURN_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`, FK)',
               'IX `IX_SCM_VENDOR_RETURN_DIFFERENCE_APPROVED_BY_ADMIN_USER_ID` (`DIFFERENCE_APPROVED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_VENDOR_RETURN_VENDOR_RETURN_STATUS_CD` (`VENDOR_RETURN_STATUS_CD`) (승인 대기, 수령 확인 대기 목록)']
# --- 지급 건 (WC-408 A, WC-432 A, WC-436 조건부 A)
_P4.rename(_SP, {'LATE_DAY_CNT': 'OVERDUE_DAY_CNT', 'REQUESTED_ADMIN_USER_ID': 'REQUESTED_BY_ADMIN_USER_ID', 'APPROVED_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID', 'PAID_ADMIN_USER_ID': 'PAID_BY_ADMIN_USER_ID'})
_aft(_SP, 'PAYMENT_KRW_AMT', [('LEDGER_TOTAL_KRW_AMT', '근거 매입 원장 원화 합계', 'Ledger Total Won Amount', WON, 'N', '0', '', '이 지급에 담은 원장 행의 합계(부가세 제외). 선급과 지연 이자는 0 (WC-408 A).')])
_aft(_SP, 'VAT_AMT', [txt('VAT_BASIS_CN', '세액 근거와 정정 사유', 'VAT Basis and Correction Reason', 334, '세액이 공급가액의 10%(원 미만 버림)와 다르거나 수정 세금계산서를 받았을 때 그 까닭. 세금계산서에 적힌 세액을 그대로 쓴다 (WC-408 A의 2026-12-25 조건). [확인 필요: 세무]')])
_aft(_SP, 'TRANSFER_REFERENCE_NO', [js('TRANSFER_ATTEMPT_JSON', '끝난 송금 시도 기록', 'Finished Transfer Attempts',
  '실패하거나 은행이 돌려보낸 시도마다 하나: 이체 번호, 시작·끝 일시, 시작한 사람, 결과, 까닭, 확인한 사람. 다시 보낼 번호를 받을 때 앞 번호가 여기 남는다. 지우거나 고치지 않고 뒤에만 더한다 (WC-436의 2026-12-25 조건).')])
_P4.edit(_SP, 'TRANSFER_REFERENCE_NO', typ='VARCHAR(50)', cons='UK, CK (테이블 수준)', add='처음은 지급 번호 그대로, 돌아온 것을 확인하고 다시 보낼 때만 끝에 `-2`, `-3`을 붙인다. 송금 화면으로 넘어가기 전에 저장한다 (WC-432 A).')
_P4.edit(_SP, 'PAID_AT', add='관리자가 은행 화면에서 나간 것을 확인한 일시. 은행 내역과 자동으로 맞춘 것은 상태가 `RECONCILED`로 따로 보인다 (WC-436의 2026-12-25 조건).')
_P4.edit(_SP, 'ROW_VER', typ=_BIG)
_OPEN = "SUPPLIER_PAYMENT_STATUS_CD NOT IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED')"
_P4.swap(_SP, 'check', "`(SUPPLIER_PAYMENT_STATUS_CD = 'PAID') =", "`(SUPPLIER_PAYMENT_STATUS_CD IN ('PAID', 'RECONCILED')) = (PAID_AT IS NOT NULL)`")
_P4.swap(_SP, 'check', "`SUPPLIER_PAYMENT_STATUS_CD NOT IN ('APPROVED', 'PAID')", "`SUPPLIER_PAYMENT_STATUS_CD NOT IN ('APPROVED', 'SENDING', 'RESULT_UNKNOWN', 'FAILED', 'PAID', 'RECONCILED') OR APPROVED_AT IS NOT NULL` (승인 없이 송금·완료 불가, WC-268 A)")
_SP['check'] += [
 "`CURRENCY_CD <> 'KRW' OR PAYMENT_KRW_AMT IS NULL OR PAYMENT_FOREIGN_AMT = PAYMENT_KRW_AMT` (원화는 두 금액이 같음)",
 "`CURRENCY_CD <> 'KRW' OR SUPPLIER_PAYMENT_STATUS_CD IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED') OR PAYMENT_KRW_AMT IS NOT NULL` (요청하려면 원화 금액 필수)",
 "`CURRENCY_CD <> 'KRW' OR SUPPLIER_PAYMENT_TYPE_CD NOT IN ('BALANCE', 'MONTHLY') OR SUPPLIER_PAYMENT_STATUS_CD IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED') OR (EVIDENCE_TYPE_CD IS NOT NULL AND SUPPLY_AMT IS NOT NULL AND VAT_AMT IS NOT NULL AND SUPPLY_AMT = LEDGER_TOTAL_KRW_AMT AND PAYMENT_KRW_AMT = SUPPLY_AMT + VAT_AMT)` (국내 대금: 원장 합계 = 공급가액, 보낼 돈 = 공급가액 + 세액. 세액을 비우면 요청할 수 없음, WC-408 A)",
 "`EVIDENCE_TYPE_CD IS NULL OR EVIDENCE_TYPE_CD <> 'INVOICE_EXEMPT' OR VAT_AMT IS NULL OR VAT_AMT = 0` (면세 계산서는 세액 0)",
 "`EVIDENCE_TYPE_CD IS NULL OR EVIDENCE_TYPE_CD <> 'TAX_INVOICE' OR SUPPLY_AMT IS NULL OR VAT_AMT IS NULL OR VAT_AMT = FLOOR(SUPPLY_AMT / 10) OR VAT_BASIS_CN IS NOT NULL` (10%와 다르면 까닭 필수)",
 "`SUPPLIER_PAYMENT_STATUS_CD <> 'PAID' OR PAID_BY_ADMIN_USER_ID IS NOT NULL` (사람이 확인한 완료는 확인한 사람 필수)",
 "`PAID_BY_ADMIN_USER_ID IS NULL OR (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND PAID_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID)` (요청 ≠ 완료 확인, WC-436 조건부 A)",
 "`(SUPPLIER_PAYMENT_STATUS_CD IN ('SENDING', 'RESULT_UNKNOWN', 'FAILED', 'PAID', 'RECONCILED')) = (TRANSFER_REFERENCE_NO IS NOT NULL)` (이체 번호는 보내기 시작할 때부터)",
 "`TRANSFER_REFERENCE_NO IS NULL OR (TRANSFER_REFERENCE_NO REGEXP '^SP[0-9]{4}-[0-9]{4}(-[0-9]{1,2})?$' AND LEFT(TRANSFER_REFERENCE_NO, 11) = SUPPLIER_PAYMENT_NO)` (다른 종류의 돈과 번호가 겹치지 않음, WC-432 A)",
 "`TRANSFER_REFERENCE_NO IS NULL OR TRANSFER_REFERENCE_NO = SUPPLIER_PAYMENT_NO OR TRANSFER_ATTEMPT_JSON IS NOT NULL` (두 번째 번호를 쓰려면 앞 시도의 기록 필수)",
 "`SUPPLIER_PAYMENT_STATUS_CD <> 'FAILED' OR TRANSFER_ATTEMPT_JSON IS NOT NULL` (실패하면 시도 기록 필수)"]
_P4.swap(_SP, 'idx', 'IX `IX_SCM_SUPPLIER_PAYMENT_TRANSFER_REFERENCE_NO`', 'UK `UK_SCM_SUPPLIER_PAYMENT_TRANSFER_REFERENCE_NO` (`TRANSFER_REFERENCE_NO`) (WC-432 A)')
_SP['desc'] += (' 국내 원화부터 연다. 상태는 작성 → 협력사 확인 → 지급 요청 → 승인 → 송금 중 → 지급 완료(사람이 확인) → 은행 대사 완료다. 결과를 모르면 결과 불명으로 두고 다시 보내지 않는다. '
                '은행에서 나가지 않았거나 돌아온 것을 확인하면 실패로 바꾸고, 협력사 확인으로 돌아가 요청과 승인을 다시 받는다. 사람이 확인한 완료는 저절로 은행 대사 완료가 되지 않는다 (WC-436 조건부 A, 2026-12-25).')
for _t, _b in ((_RC, 'WC-407 A, WC-436 조건부 A'), (_LG, 'WC-407 A, WC-436 조건부 A'), (_VR, 'WC-411 A, WC-436 조건부 A'), (_SP, 'WC-408 A, WC-432 A, WC-436 조건부 A')): _t['basis'] += ', ' + _b
CODES['VENDOR_RETURN_STATUS_CD'] = vals(('DRAFT', '작성', 'Draft', ''), ('APPROVED', '승인', 'Approved', '창고가 처분 작업을 만들 수 있음'), ('CARRIED_OUT', '반출됨', 'Carried Out', '재고와 대금이 줄어드는 때. 반품 없이 차감은 거치지 않음'), ('COMPLETED', '완료', 'Completed', '협력사가 받은 수량까지 확인'), ('CANCELED', '취소', 'Canceled', '내보내기 전까지만'))
_i = len(CODES['SUPPLIER_PAYMENT_STATUS_CD'])
P4_LATE_VALS2 = [('SUPPLIER_PAYMENT_STATUS', v) for v in ('SENDING', 'RESULT_UNKNOWN', 'FAILED', 'RECONCILED')]  # 번호는 새 그룹 뒤에서 받아 앞 번호를 지킨다
_pv = [v[:4] for v in CODES['SUPPLIER_PAYMENT_STATUS_CD']]
_pn = [('SENDING', '송금 중', 'Sending', '이체 번호를 받고 은행 화면에서 보내는 중. 다른 사람이 또 보내지 못함'), ('RESULT_UNKNOWN', '결과 불명', 'Result Unknown', '나갔는지 모름. 은행에서 확인할 때까지 다시 보내지 않음'),
       ('FAILED', '송금 실패', 'Transfer Failed', '나가지 않았거나 돌아온 것을 은행에서 확인함')]
_k = [v[0] for v in _pv].index('PAID'); _pv[_k + 1:_k + 1] = [('RECONCILED', '은행 대사 완료', 'Reconciled', '은행 내역과 맞춤. 정산을 열 때부터')]; _pv[_k:_k] = _pn
_pv = [('PAID', '지급 완료 (사람 확인)', 'Paid', '요청자가 아닌 관리자가 은행 화면에서 확인') if v[0] == 'PAID' else v for v in _pv]
CODES['SUPPLIER_PAYMENT_STATUS_CD'] = vals(*_pv)
P4_LATE_GROUPS += ('VENDOR_RETURN_STATUS_CD',)
P4_COUNT2 = {'SCM_RECEIPT_COST': 25, 'SCM_PURCHASE_LEDGER': 33, 'SCM_VENDOR_RETURN': 32, 'SCM_SUPPLIER_PAYMENT': 40}
for _n, _k in P4_COUNT2.items(): assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
