# 결제 2차 12개 (2026-12-25 답 PYC-229~PYC-235, WC-432). data.py 끝에서 이 파일을 실행한다 (15번).
# 원문은 docs/db/2차재설계/확정설계_결제.md. 새 칸 이름은 NS-119 답을 기다리고 있어 V 파일은 그 뒤에 만든다. 질문 PYC-236~PYC-240은 넣지 않았다.
# 결제 부가 정보 38개는 바뀐 것이 없다. 현금영수증은 1차 테이블이라 칸 1개와 값 1개만 더한다(1차 변경 승인 PYC-232 A).
# CHECK·인덱스 SQL은 `python3 tools/pdfgen/util/p2_sql.py pay`가 ddl/next/sql_pay.py로 옮긴다.
_BY2 = {t['t']: t for t in T}
P2_SQL = {}    # {(테이블, 'ck'|'ix', 문장): [SQL 항목]}
P2_COUNT = {}  # 확정 문서의 컬럼 수 (공통 포함)

def _mod(tn, n, basis, add=(), drop=(), desc=None, check=(), idx=(), keep=False):
    """add: [(앞 칸 이름, 새 칸)]. keep=True면 있던 CHECK·인덱스를 두고 더하기만 한다(1차 테이블)"""
    t = _BY2[tn]
    for name in drop:
        for g, cs in t['cols']: cs[:] = [c for c in cs if c[0] != name]
    for after, col in add:
        g = next(cs for _, cs in t['cols'] if any(c[0] == after for c in cs)); g.insert([c[0] for c in g].index(after) + 1, col)
    for name, extra in (desc or {}).items():
        g = next(cs for _, cs in t['cols'] if any(c[0] == name for c in cs)); i = [c[0] for c in g].index(name); g[i] = g[i][:7] + ((g[i][7] + ' ' + extra).strip(),)
    t['basis'] = (t.get('basis', '') + ', ' if t.get('basis') else '') + basis
    for k, key, rows in (('ck', 'check', check), ('ix', 'idx', idx)):
        t[key] = (t[key] if keep else []) + [s for s, _ in rows]
        for s, x in rows: assert (tn, k, s) not in P2_SQL, s; P2_SQL[tn, k, s] = x
    got = sum(len(cs) for _, cs in t['cols']) + 6 + (4 if t['pii'] else 0) + (3 if t['ldel'] else 0)
    assert got == n, (tn, got, n); P2_COUNT[tn] = n

def _ck(tn, n, s, e): return (s, [('CK', f'CK_{tn}_{n}', e)])
def _ix(tn, n, cols, s='', uk=False): k = 'UK' if uk else 'IX'; return (f'{k} `{k}_{tn}_{n}` ({cols}){" " + s if s else ""}', [(k, f'{k}_{tn}_{n}', cols)])
def _app(s, *k): return (s, [(x, s) for x in (k or ('APP', 'BATCH'))])
def _c(p, ko, en, typ, desc='', null='Y', d='', ck=''): return (p, ko, en, typ, null, d, ck, desc)
_ROW = ('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (>= 0)', '화면에서 본 값과 다르면 저장하지 않는다. 고칠 때마다 1 올린다.')
_REQ = lambda ko: _c('ISSUE_REQUEST_NO', '발급 요청 번호', 'Issue Request Number', 'VARCHAR(50)', f'업체를 부르기 전에 우리가 매겨 먼저 커밋하는 번호. {ko}의 결과를 모르면 이 번호로 조회하고, 업체에 없다고 확인됐을 때만 같은 번호로 다시 보낸다. 업체가 번호 조회를 지원하지 않으면 다시 보내지 않고 담당자가 확인한다 (PYC-232 A).', 'N', '', 'UK')

# ---------------------------------------------------------------- 1. 적립금 원장 30 (PYC-229 A, PYC-230 A)
def _ledger(tn, unit, kind, accrual, accrual_txt, admin, minus, plus, ded, extra_ck, extra_ix, n):
    a = f'{kind}_TRANSACTION_TYPE_CD'; m = f'{kind}_AMT'; js = f'{kind}_DEDUCTION_JSON'; q = lambda v: '(' + ', '.join(f"'{x}'" for x in v) + ')'
    add = [('MEMBER_ID', _c('LEDGER_KEY_VAL', '원장 중복 방지 키', 'Ledger Idempotency Key', 'VARCHAR(100)', f'같은 원인의 {unit} 행은 한 번만 들어간다. 원인으로 만든다(키 형식은 결제 설계의 원장 키 표). 재시도 때 새 번호를 붙이지 않는다 (PYC-229 A).', 'N', '', 'UK')),
           ('TRANSACTION_DESC', _c('ADJUSTMENT_REASON_CN', '관리자 조정 사유', 'Administrator Adjustment Reason', 'VARCHAR(167)', '관리자가 주거나 뺀 까닭 (PYC-230 A).')),
           ('ADJUSTMENT_REASON_CN', fk('REQUESTED_BY_ADMIN_USER_ID', '조정 요청 관리자 ID', 'Adjustment Requesting Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'IX', '관리자 지급·조정이면 필수.')),
           ('REQUESTED_BY_ADMIN_USER_ID', fk('APPROVED_BY_ADMIN_USER_ID', '조정 승인 관리자 ID', 'Adjustment Approving Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'IX', '요청자와 달라야 한다. 승인이 필요한지는 같은 회원에게 최근 30일 동안 승인 없이 준 금액과 이번 금액의 합계로 서버가 회원 행을 잠근 뒤 정한다. 준 관리자가 달라도, 합쳐진 계정에서 준 것도 합계에 넣는다 (PYC-230 A).'))]
    ck = [_ck(tn, 'ACCRUAL_ROW', accrual_txt, extra_ck[0].replace('{IN}', f'{a} IN {q(accrual)}')),
          _ck(tn, 'REMAINING_RANGE', f'`REMAINING_AMT`는 0 이상 `{m}` 이하 (NULL이면 통과)', f'REMAINING_AMT BETWEEN 0 AND {m}'),
          _ck(tn, 'SIGN', f'유형별 부호: {", ".join(plus)}은 > 0, {", ".join(minus)}, ADJUSTMENT는 < 0 (조정은 빼는 데만 쓴다, 확정 설계 2장)', f"(CASE WHEN {a} IN {q(plus)} THEN {m} > 0 ELSE {m} < 0 END) IS TRUE"),
          _ck(tn, 'DEDUCTION', f'`{js}` IS NOT NULL ⇔ 유형이 {", ".join(ded)}', f'({a} IN {q(ded)}) = ({js} IS NOT NULL)'),
          _ck(tn, 'ADJUSTMENT_BASIS', '관리자 지급이나 조정 ⇔ 조정 사유와 요청 관리자 NOT NULL (PYC-230 A)', f'({admin}) = (ADJUSTMENT_REASON_CN IS NOT NULL) AND ({admin}) = (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL)'),
          _ck(tn, 'APPROVER', '승인 관리자가 있으면 요청 관리자와 다름. 요청 관리자가 없으면 승인 관리자도 없음 (PYC-230 A)', 'APPROVED_BY_ADMIN_USER_ID IS NULL OR (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID)')] + extra_ck[1:]
    _mod(tn, n, 'PYC-229 A, PYC-230 A', add, check=ck, idx=[_ix(tn, 'LEDGER_KEY_VAL', 'LEDGER_KEY_VAL', uk=True), _ix(tn, 'MEMBER_ID', 'MEMBER_ID, CREATED_AT', '(FK, 내역 조회, 최근 30일 관리자 지급 합계)')] + extra_ix)
X = 'PAY_POINT_LEDGER'
_ledger(X, '적립금', 'POINT', ('ACCRUAL', 'RESTORE_REISSUE', 'MOVE_IN'), 'ACCRUAL, RESTORE_REISSUE, MOVE_IN 행만 종류가 있다. 그 가운데 확정된 행이면 남은 금액과 유효기한 NOT NULL. 다른 유형은 셋 다 NULL (유효기한은 확정될 때 정해진다)', "POINT_TRANSACTION_TYPE_CD = 'ADJUSTMENT' OR COALESCE(POINT_ACCRUAL_REASON_CD, '') IN ('ADMIN_GRANT', 'ERROR_CORRECTION')",
        ('USE', 'EXPIRATION', 'ACCRUAL_CANCEL', 'ACCRUAL_CLAWBACK', 'MOVE_OUT', 'WITHDRAWAL_FORFEITURE', 'RETURN_SHIPPING_FEE_DEDUCTION'), ('ACCRUAL', 'USE_CANCEL', 'RESTORE_REISSUE', 'MOVE_IN'), ('USE', 'EXPIRATION', 'ACCRUAL_CLAWBACK', 'MOVE_OUT', 'ADJUSTMENT', 'WITHDRAWAL_FORFEITURE', 'RETURN_SHIPPING_FEE_DEDUCTION'),
        ["({IN}) = (POINT_KIND_CD IS NOT NULL) AND (({IN}) OR (REMAINING_AMT IS NULL AND EXPIRES_DT IS NULL)) AND (NOT ({IN}) OR POINT_LEDGER_STATUS_CD <> 'CONFIRMED' OR (REMAINING_AMT IS NOT NULL AND EXPIRES_DT IS NOT NULL))",
         _ck(X, 'CLAIM_COMPENSATION', '적립 사유가 CLAIM_COMPENSATION, DAMAGE_COMPENSATION이면 `CLAIM_ID` NOT NULL (사유가 NULL이면 통과, PYC-199 A, NS-129 A)', "COALESCE(POINT_ACCRUAL_REASON_CD, '') NOT IN ('CLAIM_COMPENSATION', 'DAMAGE_COMPENSATION') OR CLAIM_ID IS NOT NULL"),
         _ck(X, 'RETURN_FEE', '반품 배송비 차감이면 `REFUND_REQUEST_ID` NOT NULL (NS-129 A)', "POINT_TRANSACTION_TYPE_CD <> 'RETURN_SHIPPING_FEE_DEDUCTION' OR REFUND_REQUEST_ID IS NOT NULL"),
         _ck(X, 'PROMOTION_ID', '적립 사유 EVENT ⇔ `PROMOTION_ID` NOT NULL (PYC-203 A)', "(COALESCE(POINT_ACCRUAL_REASON_CD, '') = 'EVENT') = (PROMOTION_ID IS NOT NULL)"),
         _ck(X, 'ERROR_CORRECTION', '적립 사유 ERROR_CORRECTION이면 원래 거래(`ORIGINAL_POINT_LEDGER_ID`) NOT NULL (PYC-240 A)', "COALESCE(POINT_ACCRUAL_REASON_CD, '') <> 'ERROR_CORRECTION' OR ORIGINAL_POINT_LEDGER_ID IS NOT NULL"),
         _ck(X, 'STATUS_AT', '상태가 CANCELED ⇔ `CANCELED_AT` NOT NULL. 예정 상태는 ACCRUAL, USE 행만 (사용은 주문 생성 때 예약)', "(POINT_LEDGER_STATUS_CD = 'CANCELED') = (CANCELED_AT IS NOT NULL) AND (POINT_LEDGER_STATUS_CD <> 'SCHEDULED' OR POINT_TRANSACTION_TYPE_CD IN ('ACCRUAL', 'USE'))"),
         _app('한 적립에서 거둔 합계 + 환불에서 뺀 부족분은 준 금액을 넘지 않는다. 회원 행을 배타로 잠근 뒤 읽는다'), _app('같은 키인데 사람이 보낸 금액이 다르면 오류로 알리고, 서버가 계산하는 적립은 앞 결과를 돌려준다', 'APP')],
        [_ix(X, 'MEMBER_ID_EXPIRES_DT', "MEMBER_ID, (CASE WHEN POINT_LEDGER_STATUS_CD = 'CONFIRMED' AND REMAINING_AMT > 0 THEN EXPIRES_DT END)", '(함수 인덱스: 확정이고 남은 금액 > 0인 적립 행만, 차감·소멸·잔액 계산, 12-1 A, 12-5 C)'),
         _ix(X, 'DELETE_TARGET', '(CASE WHEN REMAINING_AMT = 0 THEN UPDATED_AT END)', '(함수 인덱스: 다 쓴 적립 행의 삭제 대상, 12-4 A)'),
         _ix(X, 'DEDUCTION_ACCRUAL', "(CAST(POINT_DEDUCTION_JSON->'$[*].accrualLedgerId' AS UNSIGNED ARRAY))", '(다중값 인덱스: 이 적립 건을 차감한 행 찾기, PYC-94 C)'),
         _ix(X, 'RESTORED_FROM_POINT_LEDGER_ID', 'RESTORED_FROM_POINT_LEDGER_ID', '(FK, PYC-165 B)'), _ix(X, 'ORIGINAL_POINT_LEDGER_ID', 'ORIGINAL_POINT_LEDGER_ID', '(FK, 회수 합계, PYC-165 B)')], 30)
X = 'PAY_DEPOSIT_LEDGER'
_ledger(X, '예치금', 'DEPOSIT', ('CREDIT', 'MOVE_IN'), 'CREDIT, MOVE_IN 행만 남은 금액, 재원, 입금 사유가 NOT NULL. 나머지는 NULL', "DEPOSIT_TRANSACTION_TYPE_CD = 'ADJUSTMENT' OR COALESCE(DEPOSIT_CREDIT_REASON_CD, '') IN ('ADMIN_ADJUSTMENT', 'ERROR_CORRECTION')",
        ('USE', 'WITHDRAWAL', 'OVER_REFUND_RECOVERY', 'MOVE_OUT', 'CARD_REFUND_CONVERSION'), ('CREDIT', 'USE_CANCEL', 'WITHDRAWAL_CANCEL', 'MOVE_IN', 'CARD_REFUND_CONVERSION_CANCEL'), ('USE', 'WITHDRAWAL', 'OVER_REFUND_RECOVERY', 'MOVE_OUT', 'ADJUSTMENT', 'CARD_REFUND_CONVERSION'),
        ['({IN}) = (REMAINING_AMT IS NOT NULL) AND ({IN}) = (DEPOSIT_SOURCE_TYPE_CD IS NOT NULL) AND ({IN}) = (DEPOSIT_CREDIT_REASON_CD IS NOT NULL)',
         _ck(X, 'CLAIM_CREDIT', '입금 사유가 DELAY_COMPENSATION, CLAIM_COMPENSATION이면 `CLAIM_ID` NOT NULL (사유가 NULL이면 통과, PYC-199 A)', "COALESCE(DEPOSIT_CREDIT_REASON_CD, '') NOT IN ('DELAY_COMPENSATION', 'CLAIM_COMPENSATION') OR CLAIM_ID IS NOT NULL"),
         _ck(X, 'ERROR_CORRECTION', '입금 사유 ERROR_CORRECTION이면 원래 거래(`ORIGINAL_DEPOSIT_LEDGER_ID`) NOT NULL (PYC-240 A)', "COALESCE(DEPOSIT_CREDIT_REASON_CD, '') <> 'ERROR_CORRECTION' OR ORIGINAL_DEPOSIT_LEDGER_ID IS NOT NULL"),
         _ck(X, 'WITHDRAWAL_REQUEST', '유형이 WITHDRAWAL, WITHDRAWAL_CANCEL ⇔ `DEPOSIT_WITHDRAWAL_REQUEST_ID` NOT NULL', "(DEPOSIT_TRANSACTION_TYPE_CD IN ('WITHDRAWAL', 'WITHDRAWAL_CANCEL')) = (DEPOSIT_WITHDRAWAL_REQUEST_ID IS NOT NULL)"),
         _ck(X, 'ADJUSTMENT_APPROVAL', '예치금의 관리자 지급·조정·오류 정정은 금액과 무관하게 승인 관리자 NOT NULL (AD-60 고친 A)', "(DEPOSIT_TRANSACTION_TYPE_CD <> 'ADJUSTMENT' AND COALESCE(DEPOSIT_CREDIT_REASON_CD, '') NOT IN ('ADMIN_ADJUSTMENT', 'ERROR_CORRECTION')) OR APPROVED_BY_ADMIN_USER_ID IS NOT NULL"),
         _app('출금 신청은 회원 행을 배타로 잠그고 남은 금액 안에서만 받으며, 같은 트랜잭션에서 출금 행을 넣어 잔액을 미리 뺀다 (PYC-231 A)')],
        [_ix(X, 'MEMBER_ID_SOURCE', '(CASE WHEN REMAINING_AMT > 0 THEN MEMBER_ID END), DEPOSIT_SOURCE_TYPE_CD', '(함수 인덱스: 남은 금액 > 0인 입금 행만, 12-5 C)'),
         _ix(X, 'WITHDRAWAL_ONCE', 'DEPOSIT_WITHDRAWAL_REQUEST_ID, DEPOSIT_TRANSACTION_TYPE_CD', '(출금 요청 하나에 출금 행과 출금 취소 행은 한 번씩, NULL은 여러 행, FK, PYC-231 A)', True),
         _ix(X, 'DEDUCTION_CREDIT', "(CAST(DEPOSIT_DEDUCTION_JSON->'$[*].creditLedgerId' AS UNSIGNED ARRAY))", '(다중값 인덱스: 이 입금 건을 차감한 행 찾기, PYC-94 C)'),
         _ix(X, 'ORIGINAL_DEPOSIT_LEDGER_ID', 'ORIGINAL_DEPOSIT_LEDGER_ID', '(FK, PYC-165 B)')], 27)

# ---------------------------------------------------------------- 3. 예치금 출금 요청 35 (PYC-231 A, WC-432 A)
X = 'PAY_DEPOSIT_WITHDRAWAL_REQUEST'
_mod(X, 40, 'PYC-231 A, PYC-237 A, PYC-239 A, PYC-241 A, NS-121 A, WC-432 A',
 [('WITHDRAWAL_REQUEST_TYPE_CD', _c('REQUEST_KEY_VAL', '출금 요청 중복 방지 키', 'Withdrawal Request Idempotency Key', 'VARCHAR(100)', '고객 신청은 `CUSTOMER:{회원 ID}:{화면이 만든 키}`, 탈퇴 자동 출금은 `WITHDRAWAL:{회원 ID}:{탈퇴 신청 일시}`. 같은 키로 다시 오면 새로 만들지 않고 앞 요청을 돌려준다 (PYC-231 A).', 'N', '', 'UK')),
  ('TRANSFER_REFERENCE_NO', _c('COMPANY_ACCOUNT_CD', '회사 계좌 코드', 'Company Account Code', 'VARCHAR(30)', '돈을 보낸 우리 회사 계좌. 은행 거래번호는 계좌마다 따로라 함께 있어야 한 거래를 가리킨다. 4차 은행 거래 표의 같은 칸과 맞춘다 (PYC-239 A).')),
  ('COMPANY_ACCOUNT_CD', _c('BANK_TRANSACTION_NO', '은행 거래번호', 'Bank Transaction Number', 'VARCHAR(100)', '은행이 준 번호. 은행에 물을 때와 중복 송금을 확인할 때 쓴다 (PYC-239 A).')),
  ('BANK_TRANSACTION_NO', _c('RETURNED_AMT', '반환 금액', 'Returned Amount', 'DECIMAL(15,0)',
    '은행이 되돌려보내 우리 계좌로 **반환 입금**된 금액. 고객의 반품이 아니다. 실제로 들어온 것을 은행 거래로 확인한 뒤에만 넣는다. 출금 금액보다 적으면 그 차이는 '
    '반환 수수료이고 회사가 부담한다. 예치금은 언제나 출금 금액 전부를 되돌린다. 차이의 까닭을 은행 내역으로 설명하지 못하면 금액이 얼마이든 예외를 열어 둔다 (PYC-237 A, PYC-241 A).')),
  ('RETURNED_AMT', _c('RETURNED_AT', '반환 입금 일시', 'Returned Deposit At', 'DATETIME(6)', '되돌아온 돈이 우리 계좌에 반환 입금된 때. 은행의 반환 예정 안내를 받은 때가 아니다 (PYC-237 A).')),
  ('RETURNED_AT', _c('RETURN_BANK_TRANSACTION_NO', '반환 입금의 은행 거래번호', 'Return Deposit Bank Transaction Number', 'VARCHAR(100)', '반환 입금에 은행이 준 번호. 같은 반환 입금으로 두 출금을 되돌리지 못하게 회사 계좌와 함께 UK를 둔다 (PYC-237 A, PYC-241 A).')),
  ('FAILED_AT', _c('CANCELED_AT', '출금 취소 일시', 'Withdrawal Canceled At', 'DATETIME(6)', '예치금을 되돌린 때. 이체 중에는 취소할 수 없다. 은행에 이미 보냈을 수 있기 때문이다 (PYC-231 A).'))],
 check=[_ck(X, 'STATUS_AT', '상태 COMPLETED이면 `COMPLETED_AT` NOT NULL이고, `COMPLETED_AT`이 있으면 상태는 COMPLETED 또는 FAILED(은행이 돌려보냄, 처음 보낸 때를 지우지 않음, PYC-237 A). FAILED ⇔ `FAILED_AT`, CANCELED ⇔ `CANCELED_AT` NOT NULL (PYC-231 A)', "(WITHDRAWAL_STATUS_CD <> 'COMPLETED' OR COMPLETED_AT IS NOT NULL) AND (COMPLETED_AT IS NULL OR WITHDRAWAL_STATUS_CD IN ('COMPLETED', 'FAILED')) AND (WITHDRAWAL_STATUS_CD = 'FAILED') = (FAILED_AT IS NOT NULL) AND (WITHDRAWAL_STATUS_CD = 'CANCELED') = (CANCELED_AT IS NOT NULL)"),
  _ck(X, 'TRANSFER', '상태가 TRANSFERRING, COMPLETED이면 `TRANSFER_REFERENCE_NO`와 `TRANSFER_STARTED_AT` NOT NULL. REQUESTED, CANCELED이면 둘 다 NULL (번호를 먼저 저장한 뒤 은행을 부른다, PYC-213 A, 확정 설계 4장)',
      "(CASE WHEN WITHDRAWAL_STATUS_CD IN ('TRANSFERRING', 'COMPLETED') THEN TRANSFER_REFERENCE_NO IS NOT NULL AND TRANSFER_STARTED_AT IS NOT NULL WHEN WITHDRAWAL_STATUS_CD IN ('REQUESTED', 'CANCELED') THEN TRANSFER_REFERENCE_NO IS NULL AND TRANSFER_STARTED_AT IS NULL ELSE TRUE END) IS TRUE"),
  _ck(X, 'BANK_TRANSACTION', '은행 거래번호가 있으면 회사 계좌와 이체 번호 NOT NULL (PYC-239 A)', 'BANK_TRANSACTION_NO IS NULL OR (COMPANY_ACCOUNT_CD IS NOT NULL AND TRANSFER_REFERENCE_NO IS NOT NULL)'),
  _ck(X, 'TRANSFER_REFERENCE_NO', '이체 번호는 DW + 연월 4자리 + - + 출금 요청 ID (NULL이면 통과). 환불 송금의 RT와 겹치지 않는다 (WC-432 A)', "REGEXP_LIKE(TRANSFER_REFERENCE_NO, '^DW[0-9]{4}-[0-9]+$', 'c')"),
  _ck(X, 'MANUAL_CHECK', '처리 필요 Y ⇔ 사유 NOT NULL, 완료 일시 ⇔ 처리 관리자, 완료 일시가 있으면 처리 필요 Y, 미처리 예외면 상태가 TRANSFERRING이고 `NEXT_INQUIRY_AT` NULL이거나, 상태가 COMPLETED이고 반환 입금이 기록됨(차이의 까닭을 확인하는 중) (PYC-215 A, PYC-241 A)',
      "(MANUAL_CHECK_REQUIRED_YN = 'Y') = (WITHDRAWAL_MANUAL_CHECK_REASON_CD IS NOT NULL) AND (MANUAL_CHECK_RESOLVED_AT IS NULL) = (MANUAL_CHECK_RESOLVER_ADMIN_USER_ID IS NULL) AND (MANUAL_CHECK_RESOLVED_AT IS NULL OR MANUAL_CHECK_REQUIRED_YN = 'Y') AND (MANUAL_CHECK_REQUIRED_YN = 'N' OR MANUAL_CHECK_RESOLVED_AT IS NOT NULL OR (WITHDRAWAL_STATUS_CD = 'TRANSFERRING' AND NEXT_INQUIRY_AT IS NULL) OR (WITHDRAWAL_STATUS_CD = 'COMPLETED' AND RETURNED_AMT IS NOT NULL))"),
  _ck(X, 'RETURN', '반환 금액·일시·은행 거래번호는 함께 NULL이거나 함께 NOT NULL. 있으면 완료 일시와 회사 계좌가 있고 0 < 반환 금액 <= 출금 금액 (PYC-237 A, NS-121 A)',
      "(RETURNED_AMT IS NULL AND RETURNED_AT IS NULL AND RETURN_BANK_TRANSACTION_NO IS NULL) OR (RETURNED_AMT IS NOT NULL AND RETURNED_AT IS NOT NULL AND RETURN_BANK_TRANSACTION_NO IS NOT NULL AND COMPLETED_AT IS NOT NULL AND COMPANY_ACCOUNT_CD IS NOT NULL AND RETURNED_AMT > 0 AND RETURNED_AMT <= WITHDRAWAL_AMT)"),
  _ck(X, 'RETURN_CONFIRMED', '완료했다가 최종 실패가 된 출금은 반환 입금이 기록되고 사람이 확인을 마침. 상태가 COMPLETED인데 반환 입금이 있으면 확인하는 중 (PYC-237 A, PYC-241 A)',
      "(WITHDRAWAL_STATUS_CD <> 'FAILED' OR COMPLETED_AT IS NULL OR (RETURNED_AMT IS NOT NULL AND MANUAL_CHECK_RESOLVED_AT IS NOT NULL)) AND (WITHDRAWAL_STATUS_CD <> 'COMPLETED' OR RETURNED_AMT IS NULL OR (MANUAL_CHECK_REQUIRED_YN = 'Y' AND MANUAL_CHECK_RESOLVED_AT IS NULL))"),
  _app('반환 입금은 실제 은행 거래를 확인한 뒤에만 적고, 예치금은 출금 금액 전부를 출금 취소 행 하나로 되돌린다. 차이는 회사 부담이고, 까닭을 설명하지 못한 차이는 금액과 상관없이 예외를 닫지 않는다 (PYC-241 A)'),
  _app('상태 FAILED·CANCELED이면 같은 요청의 출금 취소 원장 행이 있고 REQUESTED·TRANSFERRING·COMPLETED이면 없다 (이중 출금 방지, PYC-95 A)'),
  _app('결과를 모르면 같은 이체 번호로 조회하고, 은행에 없다고 확인됐을 때만 같은 번호로 다시 보낸다 (PYC-213 A, PYC-231 A)', 'APP')],
 idx=[_ix(X, 'REQUEST_KEY_VAL', 'REQUEST_KEY_VAL', uk=True), _ix(X, 'TRANSFER_REFERENCE_NO', 'TRANSFER_REFERENCE_NO', '(NULL 여러 개 허용, PYC-213 A)', True), _ix(X, 'BANK_TRANSACTION', 'COMPANY_ACCOUNT_CD, BANK_TRANSACTION_NO', '(같은 은행 거래는 한 출금에만, NULL은 여러 행, PYC-239 A)', True), _ix(X, 'RETURN_BANK_TRANSACTION', 'COMPANY_ACCOUNT_CD, RETURN_BANK_TRANSACTION_NO', '(같은 반환 입금으로 두 번 되돌리지 못함, NULL은 여러 행, PYC-241 A)', True), _ix(X, 'MEMBER_ID', 'MEMBER_ID', '(FK)'),
  _ix(X, 'PROCESSING_TARGET', "(CASE WHEN WITHDRAWAL_STATUS_CD IN ('REQUESTED', 'TRANSFERRING') THEN REQUESTED_AT END)", '(함수 인덱스: 처리 대상만. 최종 실패는 재처리하지 않는다, PYC-95 A)'),
  _ix(X, 'NEXT_INQUIRY_AT', 'NEXT_INQUIRY_AT', '(결과 조회 배치, PYC-215 A)'), _ix(X, 'MANUAL_CHECK_OPEN', "(CASE WHEN MANUAL_CHECK_REQUIRED_YN = 'Y' AND MANUAL_CHECK_RESOLVED_AT IS NULL THEN CREATED_AT END)", '(함수 인덱스: 미처리 예외 목록, PYC-215 A)'),
  _ix(X, 'MCR_ADMIN_USER_ID', 'MANUAL_CHECK_RESOLVER_ADMIN_USER_ID', '(FK)'), _ix(X, 'PII_RETENTION_END_DT', 'PII_RETENTION_END_DT')])

# ---------------------------------------------------------------- 4~5. 발급 2개 (PYC-232 A)
X = 'PAY_CASH_RECEIPT'
_mod(X, 37, 'PYC-232 A (1차 테이블의 칸 1개 추가 승인)', [('ORIGINAL_CASH_RECEIPT_ID', _REQ('현금영수증 발급'))], keep=True,
 check=[_app('결과를 모르면 `ISSUE_REQUEST_NO`로 조회한 뒤에만 다시 보낸다. 번호 조회를 지원하지 않는 업체면 다시 보내지 않고 `NEXT_RETRY_AT`을 비워 담당자가 확인한다 (PYC-232 A)', 'APP')], idx=[_ix(X, 'ISSUE_REQUEST_NO', 'ISSUE_REQUEST_NO', '(PYC-232 A)', True)])
X = 'PAY_TAX_INVOICE'
_mod(X, 37, 'PYC-232 A', [('TAX_INVOICE_AMENDMENT_REASON_CD', _REQ('세금계산서 발급'))],
 check=[_ck(X, 'AMENDMENT', '수정이면 `ORIGINAL_TAX_INVOICE_ID`, `TAX_INVOICE_AMENDMENT_REASON_CD` NOT NULL, 당초면 둘 다 NULL', "(TAX_INVOICE_TYPE_CD = 'AMENDED') = (ORIGINAL_TAX_INVOICE_ID IS NOT NULL) AND (TAX_INVOICE_TYPE_CD = 'AMENDED') = (TAX_INVOICE_AMENDMENT_REASON_CD IS NOT NULL)"),
  _ck(X, 'AMT_SUM', '`SUPPLY_AMT + VAT_AMT = TOTAL_AMT`', 'SUPPLY_AMT + VAT_AMT = TOTAL_AMT'), _ck(X, 'SUPPLY_SIGN', '당초 발급이면 `SUPPLY_AMT` > 0', "TAX_INVOICE_TYPE_CD <> 'ORIGINAL' OR SUPPLY_AMT > 0"),
  _ck(X, 'ISSUED', '상태가 ISSUED, TRANSMITTED이면 `NTS_APPROVAL_NO`와 `ISSUED_AT` NOT NULL, TRANSMITTED이면 `NTS_TRANSMITTED_AT`도', "TAX_INVOICE_STATUS_CD NOT IN ('ISSUED', 'TRANSMITTED') OR (NTS_APPROVAL_NO IS NOT NULL AND ISSUED_AT IS NOT NULL AND (TAX_INVOICE_STATUS_CD = 'ISSUED' OR NTS_TRANSMITTED_AT IS NOT NULL))"),
  _app('세금계산서를 요청한 주문의 결제 수단은 가상계좌·계좌이체만 (6-6 A). 테이블이 달라 주문 행을 잠그고 검사한다'), _app('상태가 UNKNOWN(결과 불명)이면 `ISSUE_REQUEST_NO`로 조회한 뒤에만 다시 보낸다 (PYC-232 A)', 'APP')],
 idx=[_ix(X, 'ORDER_ID_TAX_INVOICE_SN', 'ORDER_ID, TAX_INVOICE_SN', uk=True), _ix(X, 'ISSUE_REQUEST_NO', 'ISSUE_REQUEST_NO', '(PYC-232 A)', True), _ix(X, 'NTS_APPROVAL_NO', 'NTS_APPROVAL_NO', '(NULL 여러 개 허용)', True),
  _ix(X, 'BUYER_BUSINESS_REGISTRATION_NO', 'BUYER_BUSINESS_REGISTRATION_NO', '(B2B 응대 검색)'), _ix(X, 'ISSUE_DUE', "(CASE WHEN TAX_INVOICE_STATUS_CD IN ('REQUESTED', 'UNKNOWN', 'FAILED') THEN ISSUE_DUE_DT END)", '(함수 인덱스: 발급 전 행만, 7-6 B)'),
  _ix(X, 'PII_RETENTION_END_DT', 'PII_RETENTION_END_DT'), _ix(X, 'ORIGINAL_TAX_INVOICE_ID', 'ORIGINAL_TAX_INVOICE_ID', '(FK, PYC-165 B)')])

# ---------------------------------------------------------------- 6. 차지백 23 (PYC-233 A)
X = 'PAY_CHARGEBACK'
_mod(X, 23, 'PYC-233 A',
 [('RESPONSE_DUE_AT', cd('RESPONSE_DECISION_CD', '소명 여부 코드', 'Response Decision Code', 'Y', '소명하기로 했는지, 받아들이기로 했는지. NULL이면 아직 정하지 않음. 정하지 않은 채 기한이 지난 사건이 놓친 사건이다 (PYC-233 A).')),
  ('RESPONSE_DECISION_CD', _c('RESPONSE_DECIDED_AT', '소명 여부 결정 일시', 'Response Decided At', 'DATETIME(6)', '기한 안에 판단했는지 본다 (PYC-233 A).')), ('MEMO_CN', _ROW)],
 check=[_ck(X, 'ACCEPTED', '결과가 인용·일부 인용이면 `RECOVERED_AMT` > 0이고 `RESULT_AT` NOT NULL', "CHARGEBACK_RESULT_CD NOT IN ('ACCEPTED', 'PARTIALLY_ACCEPTED') OR (RECOVERED_AMT > 0 AND RESULT_AT IS NOT NULL)"),
  _ck(X, 'RECOVERED_AMT_LIMIT', '`RECOVERED_AMT <= DISPUTED_AMT`', 'RECOVERED_AMT <= DISPUTED_AMT'),
  _ck(X, 'RESPONSE', '결과가 소명 대기이면 `RESPONSE_DUE_AT` NOT NULL. 결과 대기이면 `RESPONSE_SUBMITTED_AT` NOT NULL (PYC-97 A)', "(CHARGEBACK_RESULT_CD <> 'RESPONSE_PENDING' OR RESPONSE_DUE_AT IS NOT NULL) AND (CHARGEBACK_RESULT_CD <> 'AWAITING_RESULT' OR RESPONSE_SUBMITTED_AT IS NOT NULL)"),
  _ck(X, 'RESPONSE_DECISION', '소명 여부 ⇔ 결정 일시. 소명을 냈으면 소명 여부는 CONTEST (PYC-233 A)', "(RESPONSE_DECISION_CD IS NULL) = (RESPONSE_DECIDED_AT IS NULL) AND (RESPONSE_SUBMITTED_AT IS NULL OR COALESCE(RESPONSE_DECISION_CD, '') = 'CONTEST')"),
  _app('이미 환불한 결제의 차지백이 인용되면 결제 행을 잠그고 취소 가능 잔액 안에서만 취소 행을 만들고, 모자라는 금액은 예외로 올린다')],
 idx=[_ix(X, 'PAYMENT_ID_PG_CASE_NO', 'PAYMENT_ID, PG_CASE_NO', '(같은 PG 사건은 한 번만, 번호가 NULL이면 막지 않음, FK, PYC-233 A)', True),
  _ix(X, 'RESPONSE_DUE', "(CASE WHEN CHARGEBACK_RESULT_CD = 'RESPONSE_PENDING' AND COALESCE(RESPONSE_DECISION_CD, 'CONTEST') = 'CONTEST' THEN RESPONSE_DUE_AT END)", '(함수 인덱스: 지금 제출해야 하는 사건만. 받아들이기로 한 사건은 뺀다, 9-3 A, PYC-97 A, PYC-233 A)'), _ix(X, 'HANDLER_ADMIN_USER_ID', 'HANDLER_ADMIN_USER_ID', '(FK)')])

# ---------------------------------------------------------------- 7. PG 호출 로그 24 (그대로)
X = 'PAY_PG_API_LOG'
_mod(X, 24, '2차 검토에서 그대로 둠', idx=[_ix(X, c, c, w) for c, w in (('PAYMENT_ID', ''), ('PAYMENT_REFUND_ID', ''), ('PG_WEBHOOK_INBOX_ID', '(PYC-189 A)'), ('CASH_RECEIPT_ID', ''), ('REQUEST_BUSINESS_NO_VAL', ''))] + [_ix(X, 'PG_CD_REQUESTED_AT', 'PG_CD, REQUESTED_AT', '(성능 집계, 7-6 B)')]
     if any(c[0] == 'PAYMENT_REFUND_ID' for _, cs in _BY2[X]['cols'] for c in cs) else [_ix(X, c, c, w) for c, w in (('PAYMENT_ID', ''), ('PAYMENT_CANCEL_ID', ''), ('PG_WEBHOOK_INBOX_ID', '(PYC-189 A)'), ('CASH_RECEIPT_ID', ''), ('REQUEST_BUSINESS_NO_VAL', ''))] + [_ix(X, 'PG_CD_REQUESTED_AT', 'PG_CD, REQUESTED_AT', '(성능 집계, 7-6 B)')])

# ---------------------------------------------------------------- 8. 대사 2개 (PYC-234 A + 공통 방안 WC-424 A)
X = 'PAY_RECONCILIATION_RUN'
_mod(X, 24, 'PYC-234 A', [('RUN_SN', _c('BATCH_RUN_ID', '배치 실행 ID', 'Batch Run Identifier', 'BIGINT', '`SYS_BATCH_RUN.BATCH_RUN_ID` 값 참조 (FK 없음). 실패한 까닭은 배치 실행 이력에 있다. 배치 이력이 먼저 지워져 값만 둔다 (PYC-234 A).', 'Y', '', 'IX (FK 없음)'))],
 check=[_ck(X, 'PG_CD', '`RECONCILIATION_TARGET_CD` = `PG` ⇔ `PG_CD` NOT NULL (7-4 A)', "(RECONCILIATION_TARGET_CD = 'PG') = (PG_CD IS NOT NULL)"),
  _ck(X, 'FINISHED_AT', '상태가 RUNNING ⇔ `FINISHED_AT` NULL', "(RECONCILIATION_RUN_STATUS_CD = 'RUNNING') = (FINISHED_AT IS NULL)")],
 idx=[_ix(X, 'TARGET', "RECONCILIATION_TARGET_CD, (COALESCE(PG_CD, '')), TRANSACTION_DT, RUN_SN", '(함수 UK: 적립금·예치금 대사는 PG 코드가 NULL이라 빈 문자열로 바꿔 넣는다, 7-4 A, PYC-149 A)', True), _ix(X, 'BATCH_RUN_ID', 'BATCH_RUN_ID')])
X = 'PAY_RECONCILIATION_MISMATCH'
_mod(X, 33, 'PYC-234 A와 공통 방안 (WC-424 A)',
 [('MISMATCH_TYPE_CD', _c('MISMATCH_KEY_VAL', '불일치 식별 키', 'Mismatch Identity Key', 'VARCHAR(255)', '대상, PG 코드, 거래번호, 유형으로 만든다. 거래번호가 없는 차이는 대상을 넣는다: 잔액 차이는 회원 번호, 합계 차이는 거래 일자 (PYC-234 A).', 'N')),
  ('MISMATCH_KEY_VAL', _c('RECURRENCE_SN', '재발 순번', 'Recurrence Sequence', 'INT', '처음은 1. 해결된 같은 차이가 다른 거래일이나 다른 파일에서 또 나오면 앞 행의 값 + 1인 새 행을 만든다. 지난 날짜를 다시 돌린 것은 재발이 아니다 (WC-424 A).', 'N', '1', 'CK (>= 1)')),
  ('RECURRENCE_SN', _c('PREVIOUS_RECONCILIATION_MISMATCH_ID', '앞 불일치 ID', 'Previous Reconciliation Mismatch Identifier', 'BIGINT', '재발이면 바로 앞에 해결한 같은 차이의 행. 같은 키인지 복합 FK가 막는다 (WC-424 A).', 'Y', '', '복합 FK (테이블 수준)')),
  ('PREVIOUS_RECONCILIATION_MISMATCH_ID', fk('LAST_RECONCILIATION_RUN_ID', '마지막으로 찾은 대사 실행 ID', 'Last Detecting Reconciliation Run Identifier', 'PAY_RECONCILIATION_RUN', 'N', 'IX', '다시 찾으면 고친다. 마지막 대사보다 옛 실행이면 "다시 찾지 못함"으로 보인다. 저절로 닫지 않는다 (PYC-234 A).')),
  ('LAST_RECONCILIATION_RUN_ID', _c('FIRST_DETECTED_AT', '처음 찾은 일시', 'First Detected At', 'DATETIME(6)', '고치지 않는다 (WC-424 A).', 'N')),
  ('FIRST_DETECTED_AT', _c('LAST_DETECTED_AT', '마지막으로 찾은 일시', 'Last Detected At', 'DATETIME(6)', '', 'N')),
  ('LAST_DETECTED_AT', _c('DETECTED_CNT', '찾은 횟수', 'Detected Count', 'INT', '같은 대사 실행을 다시 처리해도 한 번만 센다: 마지막 실행 ID가 이번 실행과 같으면 더하지 않는다 (WC-424 A).', 'N', '1', 'CK (>= 1)')),
  ('COUNTERPART_AMT', _c('FIRST_OUR_AMT', '처음 우리 금액', 'First Our Amount', 'DECIMAL(15,0)', '처음 찾았을 때의 값. 고치지 않는다 (WC-424 A).')), ('FIRST_OUR_AMT', _c('FIRST_COUNTERPART_AMT', '처음 상대 금액', 'First Counterpart Amount', 'DECIMAL(15,0)', '처음 찾았을 때의 값. 고치지 않는다 (WC-424 A).')),
  ('RESOLUTION_MEMO_CN', _ROW)],
 desc={'RECONCILIATION_RUN_ID': '처음 찾은 실행이다. 다시 찾은 실행은 마지막 실행 칸에 적는다 (PYC-234 A).', 'OUR_AMT': '지금 값. 다시 찾을 때마다 고친다.', 'COUNTERPART_AMT': '지금 값. 다시 찾을 때마다 고친다.'},
 check=[_ck(X, 'RESOLVED', '해결 상태가 자동·수동 해소 ⇔ 해결 방법과 해결 일시 NOT NULL. 미해결·처리 중이면 둘 다 NULL', "(MISMATCH_RESOLUTION_STATUS_CD IN ('AUTO_RESOLVED', 'MANUALLY_RESOLVED')) = (MISMATCH_RESOLUTION_METHOD_CD IS NOT NULL) AND (MISMATCH_RESOLUTION_STATUS_CD IN ('AUTO_RESOLVED', 'MANUALLY_RESOLVED')) = (RESOLVED_AT IS NOT NULL)"),
  _ck(X, 'RESOLVER', '`MANUALLY_RESOLVED`이면 `RESOLVER_ADMIN_USER_ID` NOT NULL', "MISMATCH_RESOLUTION_STATUS_CD <> 'MANUALLY_RESOLVED' OR RESOLVER_ADMIN_USER_ID IS NOT NULL"),
  _ck(X, 'ACCEPTED_MEMO', '차이 인정(DIFFERENCE_ACCEPTED)은 사람이 풀고 메모 필수 (WC-424 A)', "COALESCE(MISMATCH_RESOLUTION_METHOD_CD, '') <> 'DIFFERENCE_ACCEPTED' OR (MISMATCH_RESOLUTION_STATUS_CD = 'MANUALLY_RESOLVED' AND RESOLUTION_MEMO_CN IS NOT NULL)"),
  _ck(X, 'RECURRENCE', '재발 순번이 1 ⇔ 앞 불일치 NULL (WC-424 A)', '(RECURRENCE_SN = 1) = (PREVIOUS_RECONCILIATION_MISMATCH_ID IS NULL)'), _ck(X, 'DETECTED_AT', '마지막으로 찾은 일시 >= 처음 찾은 일시', 'LAST_DETECTED_AT >= FIRST_DETECTED_AT')],
 idx=[_ix(X, 'MISMATCH_KEY_VAL_RECURRENCE_SN', 'MISMATCH_KEY_VAL, RECURRENCE_SN', '(같은 재발 행은 한 번만, WC-424 A)', True),
  _ix(X, 'UNRESOLVED_KEY', "(CASE WHEN MISMATCH_RESOLUTION_STATUS_CD IN ('UNRESOLVED', 'IN_PROGRESS') THEN MISMATCH_KEY_VAL END)", '(함수 UK: 해결하지 않은 같은 불일치는 한 행만. 여러 대사가 함께 돌아도 막는다, PYC-234 A)', True),
  _ix(X, 'ID_MISMATCH_KEY_VAL', 'RECONCILIATION_MISMATCH_ID, MISMATCH_KEY_VAL', '(재발 연결의 복합 FK가 가리킴)', True),
  ('복합 FK (PREVIOUS_RECONCILIATION_MISMATCH_ID, MISMATCH_KEY_VAL) → `PAY_RECONCILIATION_MISMATCH` (RECONCILIATION_MISMATCH_ID, MISMATCH_KEY_VAL): 앞 행은 같은 차이여야 함 (WC-424 A)', [('FK', f'FK_{X}_PREVIOUS', 'PREVIOUS_RECONCILIATION_MISMATCH_ID, MISMATCH_KEY_VAL', X, 'RECONCILIATION_MISMATCH_ID, MISMATCH_KEY_VAL')]),
  _ix(X, 'PREVIOUS', 'PREVIOUS_RECONCILIATION_MISMATCH_ID, MISMATCH_KEY_VAL', '(복합 FK)'), _ix(X, 'RECONCILIATION_RUN_ID', 'RECONCILIATION_RUN_ID', '(FK)'), _ix(X, 'LAST_RECONCILIATION_RUN_ID', 'LAST_RECONCILIATION_RUN_ID', '(FK)'),
  _ix(X, 'UNRESOLVED', "(CASE WHEN MISMATCH_RESOLUTION_STATUS_CD IN ('UNRESOLVED', 'IN_PROGRESS') THEN CREATED_AT END)", '(함수 인덱스: 미해결 감시, 7-3 B)'), _ix(X, 'PG_TRANSACTION_NO', 'PG_TRANSACTION_NO'), _ix(X, 'RESOLVER_ADMIN_USER_ID', 'RESOLVER_ADMIN_USER_ID', '(FK)')])

# ---------------------------------------------------------------- 9. PG 장애 32 (PYC-234 A)
X = 'PAY_PG_INCIDENT'
_mod(X, 32, 'PYC-234 A', [('MEMO_CN', _ROW)],
 check=[_ck(X, 'ENDED_AT', '`ENDED_AT` IS NULL OR `ENDED_AT` >= `STARTED_AT`', 'ENDED_AT IS NULL OR ENDED_AT >= STARTED_AT'), _ck(X, 'ACKNOWLEDGED_AT', '`ACKNOWLEDGED_AT` IS NULL OR `ACKNOWLEDGED_AT` >= `DETECTED_AT` (PYC-114 A)', 'ACKNOWLEDGED_AT IS NULL OR ACKNOWLEDGED_AT >= DETECTED_AT'),
  _ck(X, 'FOLLOW_UP', '`FOLLOW_UP_COMPLETED_AT`이 있으면 `ENDED_AT`이 있고 그 뒤 (종료가 NULL이면 막음, PYC-114 A)', 'FOLLOW_UP_COMPLETED_AT IS NULL OR (ENDED_AT IS NOT NULL AND FOLLOW_UP_COMPLETED_AT >= ENDED_AT)'),
  _ck(X, 'OPERATIONS', '`AFFECTED_OPERATION_SCOPE_CD` = `SPECIFIED` ⇔ `AFFECTED_OPERATIONS_JSON` IS NOT NULL (PYC-115 A)', "(AFFECTED_OPERATION_SCOPE_CD = 'SPECIFIED') = (AFFECTED_OPERATIONS_JSON IS NOT NULL)"),
  _ck(X, 'EASY_PAY', '간편결제사가 있으면 결제 수단은 `EASY_PAY` (수단이 NULL이면 막음, PYC-116 B)', "AFFECTED_EASY_PAY_PROVIDER_CD IS NULL OR COALESCE(AFFECTED_PAYMENT_METHOD_CD, '') = 'EASY_PAY'"),
  _ck(X, 'EVIDENCE', '감지 방법 `AUTO_ALERT`이면 `DETECTION_EVIDENCE_JSON` IS NOT NULL (PYC-117 A)', "INCIDENT_DETECTION_METHOD_CD <> 'AUTO_ALERT' OR DETECTION_EVIDENCE_JSON IS NOT NULL"),
  _ck(X, 'ACTION', '`ENDED_AT` NOT NULL이면 `INCIDENT_ACTION_CD` <> `PENDING` (PYC-118 B)', "ENDED_AT IS NULL OR INCIDENT_ACTION_CD <> 'PENDING'"),
  _ck(X, 'PLANNED', '예정된 점검이면 감지 방법은 `PG_NOTICE` (PYC-119 A)', "INCIDENT_TYPE_CD <> 'PLANNED_MAINTENANCE' OR INCIDENT_DETECTION_METHOD_CD = 'PG_NOTICE'")],
 idx=[_ix(X, 'PG_CD_STARTED_AT', 'PG_CD, STARTED_AT'), _ix(X, 'HANDLER_ADMIN_USER_ID', 'HANDLER_ADMIN_USER_ID', '(FK)')])

# ---------------------------------------------------------------- 10. PG 성능 5분 집계 22 (PYC-235 A, 조건: 분류 불명도 따로)
X = 'PAY_PG_METRIC_5MIN'
for _, _cs in _BY2[X]['cols']:   # 기본 키는 네 칸이다. 원본에는 집계 시작 일시에만 적혀 있어, 같은 시각의 다른 결제 수단이 들어가지 않았다 (2026-12-25 MySQL 시험에서 찾음)
    _cs[:] = [c[:6] + (('PK, ' + c[6]).rstrip(', '),) + c[7:] if c[0] in ('PG_CD', 'PAYMENT_METHOD_SCOPE_CD', 'PG_API_TYPE_CD') else c for c in _cs]
def _n(p, ko, en, desc): return (p, ko, en, 'INT', 'N', '0', 'CK (>= 0)', desc)
_mod(X, 22, 'PYC-235 A',
 [('SUCCESS_CNT', _n('CUSTOMER_DECLINED_CNT', '고객 사유 거절 수', 'Customer Declined Count', '한도 초과, 잔액 부족처럼 PG 잘못이 아닌 거절. 장애 판단에서 뺀다 (PYC-235 A).')),
  ('CUSTOMER_DECLINED_CNT', _n('PG_ERROR_CNT', 'PG 오류 수', 'Payment Gateway Error Count', 'PG가 낸 오류. 장애 판단의 근거 (PYC-235 A).')), ('PG_ERROR_CNT', _n('NETWORK_ERROR_CNT', '통신 오류 수', 'Network Error Count', 'PG에 닿지 못함 (PYC-235 A).')),
  ('TIMEOUT_CNT', _n('UNCLASSIFIED_FAILURE_CNT', '분류 불명 수', 'Unclassified Failure Count', 'PG 코드 대응표에 없는 거절. 0이 아니면 대응표를 채워야 한다. PG 오류로 세지 않는다 (PYC-235 A 조건).')),
  ('UNCLASSIFIED_FAILURE_CNT', _n('RESPONDED_CNT', '응답을 받은 호출 수', 'Responded Call Count', '평균 응답 시간의 분모.')),
  ('RESPONDED_CNT', _c('TOTAL_ELAPSED_MILLISECOND_CNT', '응답 시간 합계 (밀리초)', 'Total Elapsed Milliseconds', 'BIGINT', '합계 ÷ 응답 수가 평균이다. 시간·하루 평균도 합계끼리 더해 나눈다 (PYC-235 A).', 'N', '0', 'CK (>= 0)')),
  ('TOTAL_ELAPSED_MILLISECOND_CNT', _c('MAX_ELAPSED_MILLISECOND_CNT', '가장 긴 응답 시간 (밀리초)', 'Maximum Elapsed Milliseconds', 'BIGINT', '응답이 없으면 NULL.', 'Y', '', 'CK (>= 0)'))],
 drop=['AVERAGE_ELAPSED_MILLISECOND_CNT'],
 check=[_ck(X, 'CALL_CNT_SUM', '호출 수 = 성공 + 고객 거절 + PG 오류 + 시간 초과 + 통신 오류 + 분류 불명 (PYC-235 A)', 'CALL_CNT = SUCCESS_CNT + CUSTOMER_DECLINED_CNT + PG_ERROR_CNT + TIMEOUT_CNT + NETWORK_ERROR_CNT + UNCLASSIFIED_FAILURE_CNT'),
  _ck(X, 'RESPONDED_CNT_LIMIT', '응답을 받은 호출 수 <= 호출 수', 'RESPONDED_CNT <= CALL_CNT'), _ck(X, 'ELAPSED', '응답 수가 0 ⇔ 가장 긴 시간 NULL. 가장 긴 시간 <= 합계', '(RESPONDED_CNT = 0) = (MAX_ELAPSED_MILLISECOND_CNT IS NULL) AND (MAX_ELAPSED_MILLISECOND_CNT IS NULL OR MAX_ELAPSED_MILLISECOND_CNT <= TOTAL_ELAPSED_MILLISECOND_CNT)')])
P2_COUNT['PAY_PAYMENT_SUPPLEMENT'] = 38

# ---------------------------------------------------------------- 1차 환불 상세: 이체 번호의 앞 글자 (PYC-236 A, WC-432 A)
X = 'PAY_PAYMENT_REFUND_DETAIL'
_mod(X, 39, 'PYC-236 A, PYC-253 A', keep=True,
 add=[('TRANSFER_STARTED_AT', fk('TRANSFER_REQUESTED_BY_ADMIN_USER_ID', '송금 요청 관리자 ID', 'Transfer Requesting Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'IX', '카드 취소가 거절돼 계좌 송금을 올린 관리자 (PYC-253 A).')),
      ('TRANSFER_REQUESTED_BY_ADMIN_USER_ID', fk('TRANSFER_APPROVED_BY_ADMIN_USER_ID', '송금 승인 관리자 ID', 'Transfer Approving Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'IX', '올린 관리자와 달라야 한다 (PYC-253 A).')),
      ('TRANSFER_APPROVED_BY_ADMIN_USER_ID', _c('TRANSFER_APPROVED_AT', '송금 승인 일시', 'Transfer Approved At', 'DATETIME(6)', '승인 관리자와 함께 채운다 (PYC-253 A).')),
      ('TRANSFER_APPROVED_AT', fk('REJECTED_PAYMENT_REFUND_ID', '거절된 결제 환불 ID', 'Rejected Payment Refund Identifier', 'PAY_PAYMENT_REFUND', 'Y', 'UK', '이 송금이 대신하는, PG가 거절한 카드 취소. 송금이 확정 실패하면 그 트랜잭션에서 비워 새 송금이 이어받게 한다. 결과를 모르는 송금은 비우지 않는다 (PYC-253 A).'))],
 idx=[_ix(X, 'REJECTED_PAYMENT_REFUND_ID', 'REJECTED_PAYMENT_REFUND_ID', '(거절된 취소 하나에 살아 있는 송금 하나, FK, NULL은 여러 행, PYC-253 A)', True)],
 check=[_ck(X, 'TRANSFER_APPROVER', '송금 승인 관리자와 승인 일시는 함께 NULL이거나 함께 NOT NULL. 승인이 있으면 요청 관리자가 있고 서로 다름 (PYC-253 A)',
     '(TRANSFER_APPROVED_BY_ADMIN_USER_ID IS NULL) = (TRANSFER_APPROVED_AT IS NULL) AND (TRANSFER_APPROVED_BY_ADMIN_USER_ID IS NULL OR (TRANSFER_REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND TRANSFER_APPROVED_BY_ADMIN_USER_ID <> TRANSFER_REQUESTED_BY_ADMIN_USER_ID))'),
  _ck(X, 'REJECTED_REFUND', '거절된 취소를 대신하는 송금은 요청 관리자가 있고, 이체를 시작했으면 승인도 있음. 자기 자신을 가리키지 않음. 확정 실패하면 거절된 취소만 비우므로 반대쪽은 묶지 않는다 (PYC-253 A)',
     'REJECTED_PAYMENT_REFUND_ID IS NULL OR (TRANSFER_REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND (TRANSFER_STARTED_AT IS NULL OR (TRANSFER_APPROVED_AT IS NOT NULL AND TRANSFER_STARTED_AT >= TRANSFER_APPROVED_AT)) AND REJECTED_PAYMENT_REFUND_ID <> PAYMENT_REFUND_ID)'),
  _app('송금은 가리킨 취소가 PG의 확정 거절(실패)이고 같은 결제의 것이며, 그 결제에 결과를 모르는 취소나 송금이 없을 때만 시작한다. 결제 행을 배타로 잠근 뒤 확인한다 (PYC-253 A)'),
  _ck(X, 'TRANSFER_REFERENCE_NO', '이체 번호는 RT + 연월 4자리 + - + 결제 환불 ID (NULL이면 통과). 예치금 출금의 DW와 겹치지 않는다 (PYC-236 A, WC-432 A)', "REGEXP_LIKE(TRANSFER_REFERENCE_NO, '^RT[0-9]{4}-[0-9]+$', 'c')")])

# ---------------------------------------------------------------- 빈 칸으로 규칙을 피하지 못하게 (확정 설계 2장의 표, 23번 대조 D23-29)
def _more(tn, n, s, e): _BY2[tn]['check'].append(s); P2_SQL[tn, 'ck', s] = _ck(tn, n, s, e)[1]
X = 'PAY_POINT_LEDGER'
_more(X, 'ACCRUAL_REASON', '적립 행이면 적립 사유 NOT NULL. 비면 관리자 지급의 승인 검사를 지나친다', "POINT_TRANSACTION_TYPE_CD <> 'ACCRUAL' OR POINT_ACCRUAL_REASON_CD IS NOT NULL")
_more(X, 'CONFIRMED_AT', '상태가 확정 ⇔ `CONFIRMED_AT` NOT NULL', "(POINT_LEDGER_STATUS_CD = 'CONFIRMED') = (CONFIRMED_AT IS NOT NULL)")
_more(X, 'SCHEDULED_REMAINING', '예정이면 `REMAINING_AMT` NULL. 아직 쓸 수 없는 돈이다', "POINT_LEDGER_STATUS_CD <> 'SCHEDULED' OR REMAINING_AMT IS NULL")
_more(X, 'ORIGINAL_LEDGER', '사용 취소, 거둔 행, 빼는 조정이면 원래 거래(`ORIGINAL_POINT_LEDGER_ID`) NOT NULL. 여러 거래에 걸친 조정은 거래마다 한 줄', "POINT_TRANSACTION_TYPE_CD NOT IN ('USE_CANCEL', 'ACCRUAL_CLAWBACK', 'ADJUSTMENT') OR ORIGINAL_POINT_LEDGER_ID IS NOT NULL")
_more(X, 'REISSUE_SOURCE', '유예 기한으로 다시 준 적립이면 원래 적립 건(`RESTORED_FROM_POINT_LEDGER_ID`) NOT NULL', "POINT_TRANSACTION_TYPE_CD <> 'RESTORE_REISSUE' OR RESTORED_FROM_POINT_LEDGER_ID IS NOT NULL")
_more(X, 'PURCHASE_ORDER_ITEM', '적립 사유가 구매이면 `ORDER_ITEM_ID` NOT NULL (사유가 NULL이면 통과)', "COALESCE(POINT_ACCRUAL_REASON_CD, '') <> 'PURCHASE' OR ORDER_ITEM_ID IS NOT NULL")
X = 'PAY_DEPOSIT_LEDGER'
_more(X, 'CARD_CONVERSION', '카드 환불 전환과 그 취소이면 `REFUND_REQUEST_ID` NOT NULL. 어느 환불을 위해 뺐는지 남긴다 (PYC-253 A)', "DEPOSIT_TRANSACTION_TYPE_CD NOT IN ('CARD_REFUND_CONVERSION', 'CARD_REFUND_CONVERSION_CANCEL') OR REFUND_REQUEST_ID IS NOT NULL")
_more(X, 'ORIGINAL_LEDGER', '사용 취소, 출금 취소, 카드 환불 전환 취소, 빼는 조정이면 원래 거래(`ORIGINAL_DEPOSIT_LEDGER_ID`) NOT NULL. 여러 거래에 걸친 조정은 거래마다 한 줄', "DEPOSIT_TRANSACTION_TYPE_CD NOT IN ('USE_CANCEL', 'WITHDRAWAL_CANCEL', 'ADJUSTMENT', 'CARD_REFUND_CONVERSION_CANCEL') OR ORIGINAL_DEPOSIT_LEDGER_ID IS NOT NULL")
_more(X, 'REFUND_BASIS', '환불 입금과 과다 환불 회수이면 결제 환불(`PAYMENT_CANCEL_ID`) NOT NULL', "(COALESCE(DEPOSIT_CREDIT_REASON_CD, '') <> 'REFUND_CREDIT' AND DEPOSIT_TRANSACTION_TYPE_CD <> 'OVER_REFUND_RECOVERY') OR PAYMENT_CANCEL_ID IS NOT NULL")
_more('PAY_DEPOSIT_WITHDRAWAL_REQUEST', 'TRANSFER_WATCHED', '이체 중이면 다음 조회 일시가 있거나 사람에게 넘긴 표시가 Y. 아무도 다시 보지 않는 송금을 막는다', "WITHDRAWAL_STATUS_CD <> 'TRANSFERRING' OR NEXT_INQUIRY_AT IS NOT NULL OR MANUAL_CHECK_REQUIRED_YN = 'Y'")
_more('PAY_CASH_RECEIPT', 'ISSUE_REQUEST_NO', '발급 요청 번호는 CR로 시작', "REGEXP_LIKE(ISSUE_REQUEST_NO, '^CR', 'c')")
_more('PAY_TAX_INVOICE', 'ISSUE_REQUEST_NO', '발급 요청 번호는 TI로 시작', "REGEXP_LIKE(ISSUE_REQUEST_NO, '^TI', 'c')")
_more('PAY_CHARGEBACK', 'RESULT_AT_REQUIRED', '결과가 기각, 인용, 일부 인용으로 정해지면 `RESULT_AT` NOT NULL', "CHARGEBACK_RESULT_CD NOT IN ('REJECTED', 'ACCEPTED', 'PARTIALLY_ACCEPTED') OR RESULT_AT IS NOT NULL")
_more('PAY_RECONCILIATION_MISMATCH', 'OPEN_RESOLVER', '미해결, 처리 중이면 해결한 관리자 NULL', "MISMATCH_RESOLUTION_STATUS_CD NOT IN ('UNRESOLVED', 'IN_PROGRESS') OR RESOLVER_ADMIN_USER_ID IS NULL")

# 칸의 제약 글을 도구가 읽는 말로. 규칙은 위의 테이블 수준 CHECK에 있다
_CONS = {'CK (유형별 부호)': 'CK (테이블 수준)', 'CK (0 ~ POINT_AMT)': 'CK (테이블 수준)', 'CK (0 ~ DEPOSIT_AMT)': 'CK (테이블 수준)', 'CK (차감 행만 NOT NULL)': 'CK (테이블 수준)', 'CK (부호: 당초 > 0)': 'CK (테이블 수준)',
         'CK (`PAYMENT_METHOD_CD` 값 목록)': 'CK (값 목록)', 'CK (`EASY_PAY_PROVIDER_CD` 값 목록)': 'CK (값 목록)', 'CK (일부일 때만 NOT NULL)': 'CK (테이블 수준)', 'CK (자동 감지면 NOT NULL)': 'CK (테이블 수준)', 'CK (<= CALL_CNT)': 'CK (>= 0)'}
for t in T:
    if t['t'] in P2_COUNT:
        for _, cs in t['cols']: cs[:] = [c[:6] + (_CONS.get(c[6], c[6]),) + c[7:] for c in cs]

# ---------------------------------------------------------------- 코드 값
def _addv(col, v, ko, en, desc): CODES[col] = list(CODES[col]) + [(v, ko, en, desc, len(CODES[col]) + 1)]
_addv('CASH_RECEIPT_PROCESS_STATUS_CD', 'UNKNOWN', '결과 불명', 'Unknown', '업체의 응답을 받지 못해 발급됐는지 모름. 발급 요청 번호로 조회하고, 확인하기 전에는 다시 보내지 않는다 (PYC-236 A)')
_addv('POINT_ACCRUAL_REASON_CD', 'ERROR_CORRECTION', '오류 정정', 'Error Correction', '덜 준 적립금을 채움. 원래 거래를 가리키고, 관리자 지급과 같은 승인 규칙을 따른다 (PYC-240 A)')
_addv('DEPOSIT_CREDIT_REASON_CD', 'ERROR_CORRECTION', '오류 정정', 'Error Correction', '덜 준 예치금을 채움. 원래 거래를 가리키고, 언제나 다른 관리자의 승인을 받는다 (PYC-240 A, AD-60)')
_addv('TAX_INVOICE_STATUS_CD', 'UNKNOWN', '결과 불명', 'Unknown', '업체의 응답을 받지 못해 발급됐는지 모름. 발급 요청 번호로 조회한다 (PYC-232 A)')
_addv('MISMATCH_RESOLUTION_METHOD_CD', 'DIFFERENCE_ACCEPTED', '차이 인정', 'Difference Accepted', '원인을 알고 그대로 두기로 함. 담당자의 메모가 필수 (WC-424 A)')
CODES['RESPONSE_DECISION_CD'] = [('CONTEST', '소명', 'Contest', '소명 자료를 낸다 (PYC-233 A)', 1), ('CONCEDE', '받아들임', 'Concede', '소명하지 않고 받아들인다 (PYC-233 A)', 2)]
_addv('MISMATCH_RESOLUTION_STATUS_CD', 'IN_PROGRESS', '처리 중', 'In Progress', '담당자가 확인하는 중. 미해결과 같이 한 행만 둔다 (WC-424 A)')

_addv('DEPOSIT_TRANSACTION_TYPE_CD', 'CARD_REFUND_CONVERSION', '카드 환불 전환', 'Card Refund Conversion', '− (탈퇴할 때 카드성 예치금을 원래 카드 취소나 계좌 송금으로 돌려주려고 뺌, PYC-253 A)')
_addv('DEPOSIT_TRANSACTION_TYPE_CD', 'CARD_REFUND_CONVERSION_CANCEL', '카드 환불 전환 취소', 'Card Refund Conversion Cancel', '+ (돈이 나가기 전에 탈퇴를 철회해 되돌림, PYC-253 A)')
for _col in ('PAYMENT_REFUND_REASON_CD', 'REFUND_EXECUTION_REASON_CD'):
    _addv(_col, 'WITHDRAWAL_DEPOSIT_REFUND', '탈퇴 예치금 환불', 'Withdrawal Deposit Refund', '탈퇴할 때 남은 카드성 예치금을 돌려줌. 예치금으로 바꿀 때 매출에서 이미 뺐으므로 매출 통계와 정산에서 다시 빼지 않는다 (PYC-253 A)')
_addv('REFUND_HOLD_REASON_CD', 'TRANSFER_APPROVAL_PENDING', '송금 승인 대기', 'Transfer Approval Pending', '카드 취소가 거절돼 계좌 송금의 승인을 기다림 (PYC-253 A)')

# ---------------------------------------------------------------- 이름 (NS-119 답 대기)
# 답이 A면 'A', B면 'B'로 바꾸고 V 파일을 만든다. 답 전에는 시험할 때만 환경 변수 P2_PAY_NAMES로 준다. 두 안 모두 구조와 CHECK는 같다.
P2_NAMES = 'B'  # NS-119의 답
_REN = {'PAYMENT_CANCEL_ID': 'PAYMENT_REFUND_ID', 'PG_RESULT_CD': 'PG_RESULT_CODE_RAW_VAL', 'VENDOR_RESULT_CD': 'VENDOR_RESULT_CODE_RAW_VAL', 'MANUAL_CHECK_RESOLVER_ADMIN_USER_ID': 'MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID',
        'HANDLER_ADMIN_USER_ID': 'RESPONSIBLE_ADMIN_USER_ID', 'RESOLVER_ADMIN_USER_ID': 'RESOLVED_BY_ADMIN_USER_ID', 'PROMOTION_ID': 'DISCOUNT_POLICY_ID'}
if P2_NAMES == 'B':
    _REN.update({'PAY_DEPOSIT_WITHDRAWAL_REQUEST': 'PAY_DEPOSIT_PAYOUT_REQUEST', 'DEPOSIT_WITHDRAWAL_REQUEST_ID': 'DEPOSIT_PAYOUT_REQUEST_ID', 'WITHDRAWAL_REQUEST_TYPE_CD': 'PAYOUT_REQUEST_TYPE_CD', 'WITHDRAWAL_STATUS_CD': 'PAYOUT_STATUS_CD',
                 'WITHDRAWAL_AMT': 'PAYOUT_AMT', 'WITHDRAWAL_MANUAL_CHECK_REASON_CD': 'PAYOUT_MANUAL_CHECK_REASON_CD', 'WITHDRAWAL_CANCEL': 'PAYOUT_CANCEL', 'WITHDRAWAL': 'PAYOUT', 'WITHDRAWAL_REQUEST': 'PAYOUT_REQUEST', 'WITHDRAWAL_ONCE': 'PAYOUT_ONCE'})
if P2_NAMES:
    assert P2_NAMES in ('A', 'B'), P2_NAMES
    import re as _re
    # 제약 이름은 CK_{테이블}_{칸} 모양이라 밑줄 뒤도 바꾼다. 긴 이름부터. 회원 탈퇴 자동 출금(MEMBER_WITHDRAWAL_AUTO)과 탈퇴 소멸(WITHDRAWAL_FORFEITURE)의 WITHDRAWAL은 탈퇴라 그대로 둔다
    _rx = _re.compile(r'(?<![A-Z])(?<!MEMBER_)(' + '|'.join(sorted(_REN, key=len, reverse=True)) + r')(?![A-Z0-9])(?!_FORFEITURE|_DEPOSIT_REFUND)(?!:\{회원 ID\}:\{탈퇴)')
    def _rn(x):
        if isinstance(x, str): return _rx.sub(lambda m: _REN[m[1]], x)
        if isinstance(x, (list, tuple)): return type(x)(_rn(y) for y in x)
        return x
    _names = set(P2_COUNT) - {'PAY_PAYMENT_SUPPLEMENT', 'PAY_CASH_RECEIPT', 'PAY_PAYMENT_REFUND_DETAIL'}
    for t in T:
        if t['t'] in _names:
            for k in list(t): t[k] = _rn(t[k])
    P2_SQL = {(_rn(a), b, _rn(c)) if a in _names else (a, b, c): _rn(v) if a in _names else v for (a, b, c), v in P2_SQL.items()}
    P2_COUNT = {_rn(k): v for k, v in P2_COUNT.items()}
    if P2_NAMES == 'B':
        for k in ('WITHDRAWAL_REQUEST_TYPE_CD', 'WITHDRAWAL_STATUS_CD', 'WITHDRAWAL_MANUAL_CHECK_REASON_CD'): CODES[_REN[k]] = CODES.pop(k)
        CODES['DEPOSIT_TRANSACTION_TYPE_CD'] = _rn(CODES['DEPOSIT_TRANSACTION_TYPE_CD'])
        PHASE = {_rn(k): v for k, v in PHASE.items()}
        TABLE_GROUPS = _rn(TABLE_GROUPS)
    PG_SOURCED = {_rn(x) if x[0] in _names else x for x in PG_SOURCED}; REUSE_ORIGIN = {k: _rn(v) if v[0] in _names else v for k, v in REUSE_ORIGIN.items()}

# 코드 값이 칸보다 길면 저장할 때 1406으로 거절된다 (2026-12-25 결재 필요 사유 33자가 30자 칸에 있던 것을 23번이 찾음)
for _t in T:
    for _, _cs in _t['cols']:
        for _c in _cs:
            if _c[3].startswith('VARCHAR(') and _c[0] in CODES:
                _long = [v[0] for v in CODES[_c[0]] if len(v[0]) > int(_c[3][8:-1])]
                assert not _long, (_t['t'], _c[0], _c[3], _long)
