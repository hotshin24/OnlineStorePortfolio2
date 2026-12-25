# 생산·소싱 4차: 다 치른 협력사에게서 돌려받는 돈과 서로 지움 (WC-446 A, 사용자 2026-12-25 12:08). 10번. data.py 끝에서 phase4g.py 다음에 실행한다.
_LG5, _SP5 = _B4['SCM_PURCHASE_LEDGER'], _B4['SCM_SUPPLIER_PAYMENT']
CODES['PURCHASE_LEDGER_EVENT_CD'] = list(CODES['PURCHASE_LEDGER_EVENT_CD']) + [('SUPPLIER_REFUND', '협력사 반환', 'Supplier Refund', '다 치른 뒤 협력사가 돌려보낸 돈. 금액은 +(남은 차감을 지움). 은행 거래마다 한 행 (WC-446 A)', len(CODES['PURCHASE_LEDGER_EVENT_CD']) + 1)]
CODES['SUPPLIER_PAYMENT_TYPE_CD'] = list(CODES['SUPPLIER_PAYMENT_TYPE_CD']) + [('NETTING', '서로 지움', 'Netting', '합이 0원인 매입 행을 돈을 보내지 않고 닫음. 송금 칸을 모두 비운다 (WC-446 A)', len(CODES['SUPPLIER_PAYMENT_TYPE_CD']) + 1)]
P4_LATE_VALS6 = [('PURCHASE_LEDGER_EVENT', 'SUPPLIER_REFUND'), ('SUPPLIER_PAYMENT_TYPE', 'NETTING')]
_P4.edit(_LG5, 'LEDGER_KEY_VAL', add='협력사 반환은 `SUPPLIER_REFUND:{받은 회사 계좌}:{은행 거래번호}`라 같은 입금을 두 번 적지 못한다 (WC-446 A).')
_LG5['desc'] += (' 협력사 반환(WC-446 A): 은행 입금 증빙이 있을 때만 넣고, 원래 지급 건과 차감 행은 고치지 않는다. 나눠 돌려주면 입금마다 한 행이다. 협력사 행을 잠그고 "반환 합 ≤ 닫지 않은 음수의 합"을 확인한다. '
  '금액은 부가세를 뺀 값이고, 돌려받은 세액은 이 행들을 닫는 서로 지움 지급 건의 세액 칸에 수정세금계산서 번호와 함께 적는다. 은행에 들어온 돈 = 반환 금액 + 세액은 정산 대사가 본다 [확인 필요: 세무].')
_LG5['check'].append("`PURCHASE_LEDGER_EVENT_CD <> 'SUPPLIER_REFUND' OR (FOREIGN_AMT > 0 AND LEDGER_QTY = 0 AND RECEIPT_LINE_ID IS NULL AND CARGO_SHIPMENT_ITEM_ID IS NULL AND MATERIAL_LEDGER_ID IS NULL)` (WC-446 A)")
_P4.swap(_LG5, 'check', "`EXCHANGE_RATE_VAL IS NULL OR PURCHASE_LEDGER_EVENT_CD IN ('PREPAYMENT_REFUND'", "`EXCHANGE_RATE_VAL IS NULL OR PURCHASE_LEDGER_EVENT_CD IN ('PREPAYMENT_REFUND', 'SUPPLIER_REFUND', 'CORRECTION') OR ABS(KRW_AMT - FOREIGN_AMT * EXCHANGE_RATE_VAL) <= 1` (원화 = 외화 × 환율. 돌려받은 돈은 실제 들어온 원화라 빼고, 정정은 원래 행을 뒤집은 값인지 서버와 매일 검증이 본다)")
_N = "SUPPLIER_PAYMENT_TYPE_CD = 'NETTING'"
_P4.edit(_SP5, 'PAYMENT_FOREIGN_AMT', cons='CK (0 이상), CK (테이블 수준)', add='서로 지움만 0이다 (WC-446 A).')
_P4.edit(_SP5, 'VAT_AMT', add='서로 지움이면 협력사가 돌려준 세액 (WC-446 A).')
_SP5['desc'] += ' 서로 지움(WC-446 A): 매입 행의 합이 0원일 때만 만들고, 요청자와 다른 관리자가 승인하면 같은 트랜잭션에서 완료한다. 송금 상태, 이체 번호, 계좌를 쓰지 않아 돈을 보내는 화면에 나오지 않는다.'
_SP5['check'] += [f"`({_N}) = (PAYMENT_FOREIGN_AMT = 0) AND (SUPPLIER_PAYMENT_TYPE_CD <> 'NETTING' OR (LEDGER_TOTAL_KRW_AMT = 0 AND SUPPLIER_PAYMENT_STATUS_CD NOT IN ('SENDING', 'RESULT_UNKNOWN', 'FAILED', 'RECONCILED') AND TRANSFER_REFERENCE_NO IS NULL AND TRANSFER_ATTEMPT_JSON IS NULL AND SUPPLIER_BANK_ACCOUNT_ID IS NULL))` (0원은 서로 지움만, 서로 지움은 송금 칸을 비움, WC-446 A)"]
_X = f"SUPPLIER_PAYMENT_TYPE_CD <> 'NETTING'"
for _a, _b in (("`(SUPPLIER_PAYMENT_STATUS_CD IN ('SENDING', 'RESULT_UNKNOWN'", f"`({_X} AND SUPPLIER_PAYMENT_STATUS_CD IN ('SENDING', 'RESULT_UNKNOWN', 'FAILED', 'PAID', 'RECONCILED')) = (TRANSFER_REFERENCE_NO IS NOT NULL)` (이체 번호는 보내기 시작할 때부터. 서로 지움은 없음)"),
               ("`SUBCONTRACT_ACT_APPLIED_YN = 'N' OR SUPPLIER_PAYMENT_TYPE_CD IN", "`SUBCONTRACT_ACT_APPLIED_YN = 'N' OR SUPPLIER_PAYMENT_TYPE_CD IN ('PREPAYMENT', 'LATE_INTEREST', 'NETTING') OR (DUE_BASE_TYPE_CD IS NOT NULL AND DUE_BASE_DT IS NOT NULL AND LEGAL_DUE_DT IS NOT NULL)` (하도급 기산, WC-263 A)"),
               ("`SUPPLIER_PAYMENT_STATUS_CD IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED') OR SUPPLIER_BANK", f"`{_N} OR SUPPLIER_PAYMENT_STATUS_CD IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED') OR SUPPLIER_BANK_ACCOUNT_ID IS NOT NULL` (요청부터는 받을 계좌 필수, WC-428 C)"),
               ("`SUPPLIER_PAYMENT_STATUS_CD NOT IN ('PAID', 'RECONCILED') OR (TRANSFER_ATTEMPT", f"`{_N} OR SUPPLIER_PAYMENT_STATUS_CD NOT IN ('PAID', 'RECONCILED') OR (TRANSFER_ATTEMPT_JSON IS NOT NULL AND JSON_LENGTH(TRANSFER_ATTEMPT_JSON) >= 1)` (은행 증거 없이 송금 완료 금지, 사용자 조건 2026-12-25 11:26)")):
    _P4.swap(_SP5, 'check', _a, _b)
assert _P4.count(_SP5) == 40, _P4.count(_SP5)
# 받은 돈의 은행 증빙 (WC-452 A, 사용자 2026-12-25 12:34): 매입 원장 33 → 34
_LG5['cols'].append(('은행 증빙', [('BANK_EVIDENCE_JSON', '은행 입금 증빙', 'Bank Evidence JSON', 'JSON', 'Y', '', 'CK (테이블 수준)',
  '협력사 반환과 선급 반환에 필수. 키: `fileRef`(비공개 저장소의 파일 번호, 공개 주소 아님), `sha256`(파일 지문), `receivedAmt`(실제 입금액, 부가세 포함), `receivedAt`(입금 시각), `companyAccountCd`(받은 회사 계좌 코드), `counterpartLast4`(보낸 계좌의 뒤 네 자리만). '
  '원장 행처럼 고치지 않는다. 파일이 틀렸으면 행을 뒤집고 새로 넣는다. 파일은 받을 때 종류, 크기, 지문을 확인하고, 재무 권한이 있는 관리자만 열며, 열 때마다 지문을 다시 비교하고 관리자 작업 로그에 남긴다 (WC-452 A).')]))
_EV = " AND ".join(f"JSON_EXTRACT(BANK_EVIDENCE_JSON, '$.{k}') IS NOT NULL" for k in ('fileRef', 'sha256', 'receivedAmt', 'receivedAt', 'companyAccountCd'))
_LG5['check'].append(f"`(PURCHASE_LEDGER_EVENT_CD IN ('SUPPLIER_REFUND', 'PREPAYMENT_REFUND')) = (BANK_EVIDENCE_JSON IS NOT NULL) AND (BANK_EVIDENCE_JSON IS NULL OR ({_EV}))` (돌려받은 돈은 은행 증빙 필수, WC-452 A)")
assert _P4.count(_LG5) == 34, _P4.count(_LG5)
