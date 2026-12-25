"""정산 DB(V314, V316~)의 독립 확인. 17번 세션이 설계 글(확정_다시열기와결제구분, 확정_반품금액상세, 확정_짝계정과회계기준)만 보고 썼다. 27번의 neg_*.sql은 보지 않았다.
X: DB가 막아야 함 / R: DB가 막거나 매일 확인 규칙이 찾아야 함 / S: 저장돼야 함 / L: 막지 못해도 되는 것(글에 한계로 적혔거나 글에 없는 것). 결과만 보인다
"막음"은 제약 오류(1048, 1062, 1364, 1451, 1452, 3819)만 센다. 그 밖의 오류는 시험 무효이고 실패다. 표나 칸이 아직 없는 묶음은 "못 돌림"으로 따로 센다.
사용: python3 tools/pdfgen/ddl/next/s17_settle_check.py (Docker, GitHub에서)"""
import os, re, subprocess, sys, threading, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
BLOCK = {'1048', '1062', '1364', '1451', '1452', '3819'}
RO, MC, RL, AR, AL = 'SCM_SETTLEMENT_CLOSING_REOPENING', 'SCM_SETTLEMENT_MONTHLY_CLOSING', 'SCM_SETTLEMENT_REVENUE_LEDGER', 'SCM_SETTLEMENT_ADJUSTMENT_REQUEST', 'SCM_SETTLEMENT_ADJUSTMENT_LEDGER'
PS, PG = 'CLM_POST_SALE_REFUND_DETAIL', 'PAY_PAYMENT_PROCESSING'
m = V.start(); one = lambda q: m.run(q)[0].strip()
COLS = {}
def cols(t):
    """{칸: 생성 칸인가}. 표가 없으면 빈 것"""
    if t not in COLS: COLS[t] = [l.split('\t') for l in one(f"SELECT COLUMN_NAME, GENERATION_EXPRESSION <> '', EXTRA LIKE '%auto_increment%' FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '{t}' ORDER BY ORDINAL_POSITION;").split('\n') if l]
    return COLS[t]
def q(v): return 'NULL' if v is None else str(v) if isinstance(v, (int, float)) else v[1:] if v.startswith('=') else "'" + v.replace('\\', '\\\\').replace("'", "''") + "'"
def clone(t, where, **o):
    """있는 행을 베껴 몇 칸만 바꾼다. 자동 번호는 비우고 생성 칸은 뺀다"""
    cs = [c for c, g, _a in cols(t) if g == '0']; bad = set(o) - set(cs)
    if bad: raise KeyError(f'{t}에 없는 칸 {sorted(bad)}')
    auto = {c for c, _g, a in cols(t) if a == '1'}
    return f"INSERT INTO {t} ({', '.join(cs)}) SELECT {', '.join(q(o[c]) if c in o else 'NULL' if c in auto else c for c in cs)} FROM (SELECT * FROM {t} WHERE {where} LIMIT 1) z;"
def upd(t, where, **o):
    bad = set(o) - {c for c, *_ in cols(t)}
    if bad: raise KeyError(f'{t}에 없는 칸 {sorted(bad)}')
    return f"UPDATE {t} SET {', '.join(f'{k} = {q(v)}' for k, v in o.items())} WHERE {where};"
C = []
def case(kind, name, *sql): C.append((GROUP, kind, name, sql))   # sql은 글 또는 부르면 글을 주는 것(칸이 없으면 KeyError)
L_ = lambda f, *a, **k: (lambda: f(*a, **k))

# ─────────── 1. 달 다시 열기 (WC-460 A)
GROUP = '다시 열기'
AFT = dict(AFTER_NET_REVENUE_AMT=303636, AFTER_COST_OF_SALES_AMT=98000, AFTER_EXPENSE_AMT=119050, AFTER_DEBIT_TOTAL_AMT=551050, AFTER_ACCOUNT_AMT_JSON='{"LOSS": 1}')
AP = dict(CLOSING_REOPENING_STATUS_CD='APPROVED', DECIDED_BY_ADMIN_USER_ID=12, DECIDED_AT='2026-12-03 12:00:00')
RC = dict(AP, CLOSING_REOPENING_STATUS_CD='RECLOSED', AFTER_CLOSING_VERSION_NO=2, RECLOSED_AT='2026-12-04 10:00:00', RECLOSED_BY_ADMIN_USER_ID=9, **AFT)
def pol(d):   # 회계 기준 칸(WC-474 A)이 있으면 함께 채운다
    return dict(d, AFTER_ACCOUNTING_POLICY_VER='TEMP-1') if any(c == 'AFTER_ACCOUNTING_POLICY_VER' for c, *_ in cols(RO)) and d.get('RECLOSED_AT') and 'AFTER_ACCOUNTING_POLICY_VER' not in d else d
ro = lambda base, **o: (lambda: upd(RO, 'CLOSING_REOPENING_ID = 2', **pol(dict(base, **o))))
case('S', '다른 사람의 승인', ro(AP)); case('S', '다시 가마감', ro(RC)); case('S', '배치가 준비한 다시 가마감(사람 없음)', ro(RC, RECLOSED_BY_ADMIN_USER_ID=None))
case('S', '본인이 거둠', ro(AP, CLOSING_REOPENING_STATUS_CD='WITHDRAWN', DECIDED_BY_ADMIN_USER_ID=9, DECISION_REASON_CN='잘못 올림'))
case('X', '자기 승인', ro(AP, DECIDED_BY_ADMIN_USER_ID=9)); case('X', '자기 반려', ro(AP, CLOSING_REOPENING_STATUS_CD='REJECTED', DECIDED_BY_ADMIN_USER_ID=9, DECISION_REASON_CN='아님'))
case('X', '자기 승인한 것을 다시 가마감으로 바로 적음', ro(RC, DECIDED_BY_ADMIN_USER_ID=9)); case('X', '남이 거둠', ro(AP, CLOSING_REOPENING_STATUS_CD='WITHDRAWN', DECISION_REASON_CN='대신'))
case('X', '까닭 없이 반려', ro(AP, CLOSING_REOPENING_STATUS_CD='REJECTED')); case('X', '까닭 없이 거둠', ro(AP, CLOSING_REOPENING_STATUS_CD='WITHDRAWN', DECIDED_BY_ADMIN_USER_ID=9))
case('L', '빈 글자를 까닭으로 반려', ro(AP, CLOSING_REOPENING_STATUS_CD='REJECTED', DECISION_REASON_CN='')); case('L', '빈 글자를 요청 사유로', ro({}, REQUEST_REASON_CN=' '))
case('X', '승인한 때가 없음', ro(AP, DECIDED_AT=None)); case('X', '승인한 사람이 없음', ro(AP, DECIDED_BY_ADMIN_USER_ID=None)); case('X', '승인 대기인데 판단한 사람이 있음', ro(AP, CLOSING_REOPENING_STATUS_CD='REQUESTED'))
case('X', '한 달에 진행 중인 요청 둘', L_(clone, RO, 'CLOSING_REOPENING_ID = 2', REOPENING_SN=3))
case('X', '열린 달에 또 요청', ro(AP), L_(clone, RO, 'CLOSING_REOPENING_ID = 1', REOPENING_SN=3, CLOSING_REOPENING_STATUS_CD='REQUESTED', DECIDED_BY_ADMIN_USER_ID=None, DECIDED_AT=None, DECISION_REASON_CN=None))
case('X', '같은 달의 같은 순번', L_(clone, RO, 'CLOSING_REOPENING_ID = 1')); case('L', '순번을 건너뜀(1, 2 다음 9)', L_(clone, RO, 'CLOSING_REOPENING_ID = 1', REOPENING_SN=9)); case('X', '순번 0', L_(clone, RO, 'CLOSING_REOPENING_ID = 1', REOPENING_SN=0))
case('X', '버전을 둘 올림', ro(RC, AFTER_CLOSING_VERSION_NO=3)); case('X', '버전이 그대로', ro(RC, AFTER_CLOSING_VERSION_NO=1)); case('X', '다시 가마감인데 뒤 버전이 없음', ro(RC, AFTER_CLOSING_VERSION_NO=None))
for k in AFT: case('X', f'다시 가마감인데 {k}만 없음', ro(RC, **{k: None})); case('X', f'승인만 했는데 {k}가 있음', ro(AP, **{k: AFT[k]}))
case('X', '승인만 했는데 뒤 버전이 있음', ro(AP, AFTER_CLOSING_VERSION_NO=2)); case('X', '다시 가마감한 때가 없음', ro(RC, RECLOSED_AT=None)); case('X', '승인 상태인데 다시 가마감한 때와 뒤 값이 있음', ro(RC, CLOSING_REOPENING_STATUS_CD='APPROVED'))
case('X', '승인만 했는데 다시 가마감한 사람이 있음', ro(AP, RECLOSED_BY_ADMIN_USER_ID=9)); case('X', '요청보다 앞선 승인', ro(AP, DECIDED_AT='2026-12-03 11:19:59')); case('X', '승인보다 앞선 다시 가마감', ro(RC, RECLOSED_AT='2026-12-03 11:59:59'))
for s in ('FINALIZED', 'OPEN', ''): case('X', f'열기 전 상태가 {s or "빈 글자"}', ro({}, BEFORE_CLOSING_STATUS_CD=s))
case('X', '열기 전 버전 0', ro({}, BEFORE_CLOSING_VERSION_NO=0)); case('X', '열기 전 계정별 금액이 배열', ro({}, BEFORE_ACCOUNT_AMT_JSON='[]')); case('X', '열기 전 계정별 금액이 JSON의 null', ro({}, BEFORE_ACCOUNT_AMT_JSON='null'))
case('X', '뒤 계정별 금액이 JSON의 null', ro(RC, AFTER_ACCOUNT_AMT_JSON='null')); case('X', '증빙이 빈 목록', ro({}, EVIDENCE_JSON='[]')); case('X', '증빙이 목록이 아님', ro({}, EVIDENCE_JSON='{"path": "a"}')); case('X', '증빙이 JSON의 null', ro({}, EVIDENCE_JSON='null'))
case('L', '증빙 목록에 경로 없는 빈 것', ro({}, EVIDENCE_JSON='[{}]')); case('X', '없는 달', ro({}, SETTLEMENT_CLOSING_ID=999)); case('X', '없는 관리자의 승인', ro(AP, DECIDED_BY_ADMIN_USER_ID=99999))
for k in ('BEFORE_NET_REVENUE_AMT', 'BEFORE_EXPENSE_AMT', 'BEFORE_ACCOUNT_AMT_JSON', 'REQUESTED_BY_ADMIN_USER_ID'): case('X', f'{k}가 빔', ro({}, **{k: None}))
OPEN = "UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = 'OPEN', PRE_CLOSED_AT = NULL WHERE SETTLEMENT_CLOSING_ID = 2;"
case('R', '승인했는데 달은 가마감 그대로', ro(AP)); case('R', '달만 열고 요청은 승인 대기', OPEN)
case('R', '요청이 본 버전과 달의 버전이 다름', "UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_VERSION_NO = 5 WHERE SETTLEMENT_CLOSING_ID = 2;")
case('R', '다시 가마감했는데 달의 버전은 1', ro(RC)); case('R', '뒤 금액이 전기 자료와 다름', ro(RC, AFTER_NET_REVENUE_AMT=1), "UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_VERSION_NO = 2 WHERE SETTLEMENT_CLOSING_ID = 2;")
case('R', '회계에 넘긴 달을 열어 달라는 요청', L_(clone, RO, 'CLOSING_REOPENING_ID = 2', SETTLEMENT_CLOSING_ID=1, REOPENING_SN=1, BEFORE_CLOSING_STATUS_CD='CLOSED'))
case('R', '회계에 넘긴 달의 승인', L_(clone, RO, 'CLOSING_REOPENING_ID = 2', SETTLEMENT_CLOSING_ID=1, REOPENING_SN=1, BEFORE_CLOSING_STATUS_CD='CLOSED', **AP))
case('R', '뒤의 달이 가마감인데 앞 달이 열려 있음', "UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = 'OPEN', PRE_CLOSED_AT = NULL, PRE_CLOSED_BY_ADMIN_USER_ID = NULL, CLOSED_AT = NULL, CLOSED_BY_ADMIN_USER_ID = NULL, OPEN_DIFFERENCE_CNT = NULL, HANDED_OVER_AT = NULL, HANDED_OVER_BY_ADMIN_USER_ID = NULL WHERE SETTLEMENT_CLOSING_ID = 1;")
case('R', '승인할 때의 앞 금액이 계정별 금액과 다름', ro(AP, BEFORE_EXPENSE_AMT=1), OPEN); case('R', '앞 계정별 금액의 합이 0이 아님(차변과 대변이 다름)', ro(AP, BEFORE_ACCOUNT_AMT_JSON='{"LOSS": 5}'), OPEN)
case('X', '가마감인데 마감 버전 0', "UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_VERSION_NO = 0 WHERE SETTLEMENT_CLOSING_ID = 2;")
case('X', '없던 마감 버전 음수', OPEN, "UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_VERSION_NO = -1 WHERE SETTLEMENT_CLOSING_ID = 2;")
case('X', '다시 열기 기록이 있는 달을 지움', "DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE SETTLEMENT_CLOSING_ID = 2;")
case('R', '회계에 넘긴 때만 지우고 달을 엶', upd_ := (lambda: upd(MC, 'SETTLEMENT_CLOSING_ID = 1', HANDED_OVER_AT=None, HANDED_OVER_BY_ADMIN_USER_ID=None, SETTLEMENT_CLOSING_STATUS_CD='PRE_CLOSED', CLOSED_AT=None, CLOSED_BY_ADMIN_USER_ID=None, OPEN_DIFFERENCE_CNT=None)))

# ─────────── 2. 정산 전 판매의 반품 (WC-461 A)과 원장의 연결
GROUP = '매출 원장'
PO = dict(REVENUE_EVENT_CD='PRE_OPENING_RETURN', LEDGER_KEY_VAL='PRE_OPENING_RETURN:9001', ORIGINAL_REVENUE_LEDGER_ID=None, ORDER_ITEM_STATUS_HIST_ID=11, CLAIM_ITEM_ID=1, REFUND_REQUEST_ID=None)
rl = lambda **o: L_(clone, RL, 'REVENUE_LEDGER_ID = 3', **o)
case('S', '정산 전 판매의 반품', rl(**PO)); case('S', '배송 완료 되돌림(클레임 없음)', rl(**dict(PO, CLAIM_ITEM_ID=None, LEDGER_KEY_VAL='PRE_OPENING_REVERSAL:11')))
case('R', '여는 때 이미 매출 줄이 있는 상품에 정산 전 반품', rl(**PO)); case('X', '원래 매출 줄을 가리킴', rl(**dict(PO, ORIGINAL_REVENUE_LEDGER_ID=2))); case('X', '배송 완료 이력이 없음', rl(**dict(PO, ORDER_ITEM_STATUS_HIST_ID=None)))
for n in (0, 1): case('X', f'수량 {n}', rl(**dict(PO, RECOGNIZED_QTY=n)))
case('X', '금액이 +', rl(**dict(PO, GROSS_SALES_AMT=109000, NET_REVENUE_AMT=109000, VAT_AMT=9909, SUPPLY_REVENUE_AMT=99091))); case('X', '원가가 +', rl(**dict(PO, COST_AMT=22250))); case('X', '부가세만 +', rl(**dict(PO, VAT_AMT=9909, SUPPLY_REVENUE_AMT=-118909)))
case('X', '환불 요청은 있는데 클레임 상품이 없음', rl(**dict(PO, CLAIM_ITEM_ID=None, REFUND_REQUEST_ID=1))); case('X', '비용 구분이 있음', rl(**dict(PO, FEE_TYPE_CD='BASE'))); case('X', '주문 상품이 없음', rl(**dict(PO, ORDER_ITEM_ID=None)))
case('X', '같은 키 두 번', rl(**PO), rl(**PO)); case('R', '이력이 다른 주문 상품의 것', rl(**dict(PO, ORDER_ITEM_STATUS_HIST_ID=5))); case('R', '이력이 없는 번호', rl(**dict(PO, ORDER_ITEM_STATUS_HIST_ID=999999))); case('R', '이력이 배송 완료가 아님', rl(**dict(PO, ORDER_ITEM_STATUS_HIST_ID=8)))
case('R', '클레임 상품이 다른 주문 상품의 것', rl(**dict(PO, CLAIM_ITEM_ID=2))); case('R', '산 것보다 많이 반품', rl(**dict(PO, RECOGNIZED_QTY=-50))); case('R', '주문 번호가 주문 상품의 주문과 다름', rl(**dict(PO, ORDER_ID=2)))
case('R', '반품이 다른 주문 상품의 매출 줄을 가리킴', L_(upd, RL, 'REVENUE_LEDGER_ID = 3', ORIGINAL_REVENUE_LEDGER_ID=1)); case('R', '반품이 반품 줄을 가리킴', rl(LEDGER_KEY_VAL='RETURN:9002', ORIGINAL_REVENUE_LEDGER_ID=3))
case('R', '판 것보다 많이 반품(같은 매출 줄에 두 번)', rl(LEDGER_KEY_VAL='RETURN:9003')); case('R', '원래 인식 연월이 원래 줄과 다름', L_(upd, RL, 'REVENUE_LEDGER_ID = 3', ORIGINAL_RECOGNITION_YM='202610')); case('X', '자기 자신을 가리키는 없는 원장', rl(LEDGER_KEY_VAL='RETURN:9004', ORIGINAL_REVENUE_LEDGER_ID=987654))
N = lambda d: dict(LEDGER_KEY_VAL='RETURN:9005', DISCOUNT_AMT=d, NET_REVENUE_AMT=-109000 - d, VAT_AMT=0, SUPPLY_REVENUE_AMT=-109000 - d, TAXATION_TYPE_CD='TAX_EXEMPT')
case('S', '반품 줄의 할인 +2원(마지막 회차의 끝수)', rl(**N(2))); case('S', '반품 줄의 할인 +1,000원', rl(**N(1000))); case('X', '반품 줄의 할인 +1,001원', rl(**N(1001)))
case('X', '배송 완료 되돌림의 할인 +2원', rl(**dict(N(2), REVENUE_EVENT_CD='RECOGNITION_REVERSAL'))); case('X', '반품에 클레임 상품이 없음', rl(LEDGER_KEY_VAL='RETURN:9006', CLAIM_ITEM_ID=None))
case('X', '순매출이 식과 1원 다름', rl(**dict(PO, NET_REVENUE_AMT=-109001, SUPPLY_REVENUE_AMT=-99092))); case('R', '가마감한 달에 줄이 더 들어옴', rl(LEDGER_KEY_VAL='CORRECT:2:1', REVENUE_EVENT_CD='CORRECTION', RECOGNIZED_QTY=0, GROSS_SALES_AMT=0, NET_REVENUE_AMT=0, VAT_AMT=0, SUPPLY_REVENUE_AMT=0, COST_AMT=0))

# ─────────── 3. 조정의 짝 계정과 승인 (WC-472 A)
GROUP = '조정과 짝 계정'
has = lambda t, c: any(x == c for x, *_ in cols(t))
case('X', '승인한 요청이 다른 원장 줄을 가리킴', L_(upd, AR, 'ADJUSTMENT_REQUEST_ID = 1', ADJUSTMENT_LEDGER_ID=2)); case('X', '승인인데 원장 번호가 빔', L_(upd, AR, 'ADJUSTMENT_REQUEST_ID = 1', ADJUSTMENT_LEDGER_ID=None))
for k, v in dict(LEDGER_KEY_VAL='MANUAL:20261120-99', ADJUSTMENT_TYPE_CD='OTHER', ADJUSTMENT_AMT=300001, ADJUSTMENT_YM='202612', ORIGINAL_YM='202609', ACCOUNT_CD='LOSS').items():
    case('X', f'승인 뒤 요청의 {k}를 바꿈', L_(upd, AR, 'ADJUSTMENT_REQUEST_ID = 1', **{k: v})); case('X', f'승인 뒤 원장의 {k}를 바꿈', L_(upd, AL, 'ADJUSTMENT_LEDGER_ID = 1', **{k: v})); case('X', f'승인한 요청의 {k}를 비움', L_(upd, AR, 'ADJUSTMENT_REQUEST_ID = 1', **{k: None}))
case('X', '승인된 원장 줄을 지움', f'DELETE FROM {AL} WHERE ADJUSTMENT_LEDGER_ID = 1;'); case('R', '요청 없이 들어온 원장 줄', L_(clone, AL, 'ADJUSTMENT_LEDGER_ID = 1', LEDGER_KEY_VAL='MANUAL:20261120-77'))
case('R', '승인한 요청을 지움', f'DELETE FROM {AR} WHERE ADJUSTMENT_REQUEST_ID = 1;'); case('X', '원장의 자기 승인', L_(upd, AL, 'ADJUSTMENT_LEDGER_ID = 1', APPROVED_BY_ADMIN_USER_ID=9)); case('R', '원장의 승인자가 요청의 승인자와 다름', L_(upd, AL, 'ADJUSTMENT_LEDGER_ID = 1', APPROVED_BY_ADMIN_USER_ID=7))
case('X', '한 원장 줄을 두 요청이 가리킴', L_(clone, AR, 'ADJUSTMENT_REQUEST_ID = 1', ADJUSTMENT_REQUEST_NO='AR2611-0099'))
GROUP = '짝 계정 칸'
CA = 'COUNTER_ACCOUNT_CD'
for t, w in ((AR, 'ADJUSTMENT_REQUEST_ID = 1'), (AL, 'ADJUSTMENT_LEDGER_ID = 1')):
    case('X', f'{t}: 상대 계정이 빔', L_(upd, t, w, **{CA: None})); case('X', f'{t}: 두 계정이 같음', L_(upd, t, w, **{CA: '=ACCOUNT_CD'})); case('X', f'{t}: 승인 뒤 상대 계정을 바꿈', L_(upd, t, w, **{CA: 'CASH'})); case('X', f'{t}: 없는 계정', L_(upd, t, w, **{CA: 'NO_SUCH_ACCOUNT'}))
case('X', '요청 없는 줄에서 두 계정이 같음', L_(clone, AL, 'ADJUSTMENT_LEDGER_ID = 1', LEDGER_KEY_VAL='MANUAL:20261120-78', **{CA: '=ACCOUNT_CD'}))
def both_wrong():
    a = one(f"SELECT CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND CHECK_CLAUSE LIKE '%{CA}%in (%' LIMIT 1;"); vals = re.findall(r"'([A-Z_]+)\\*'", a)
    now = one(f'SELECT CONCAT(ACCOUNT_CD, ",", {CA}) FROM {AL} WHERE ADJUSTMENT_LEDGER_ID = 2;').split(','); v = next(x for x in vals if x not in now)
    return f'SET FOREIGN_KEY_CHECKS = 0; ' + upd(AR, 'ADJUSTMENT_LEDGER_ID = 2', **{CA: v}) + upd(AL, 'ADJUSTMENT_LEDGER_ID = 2', **{CA: v}) + ' SET FOREIGN_KEY_CHECKS = 1;'
case('R', '서버가 정하는 유형에서 요청과 원장의 짝이 똑같이 틀림', both_wrong)

# ─────────── 4. 회계 기준 버전 (WC-473 A, WC-474 A)
GROUP = '회계 기준 버전'
AV = 'ACCOUNTING_POLICY_VER'; mc = lambda i, **o: L_(upd, MC, f'SETTLEMENT_CLOSING_ID = {i}', **o)
for v in ('TEMP-1', 'TEMP-12', 'V1', 'V12'): case('S', f'가마감한 달의 버전 {v}', mc(2, **{AV: v}))
case('X', '가마감인데 버전이 빔', mc(2, **{AV: None}))
for v in ('temp-1', 'v1', 'TMP-1', '', 'V', 'V1a', 'TEMP-', 'TEMP-1 ', ' V1', 'V1\n', 'TEMP-1\n', 'V-1', 'TEMP-A', 'V1;TEMP-1'): case('X', f'이름이 {v!r}', mc(2, **{AV: v}))
for v in ('V0', 'V01', 'TEMP-0'): case('L', f'이름이 {v}', mc(2, **{AV: v}))
case('S', '검토가 끝난 기준의 달을 회계에 넘김', mc(1, **{AV: 'V1'})); case('X', '임시 기준의 달이 회계에 넘어감', mc(1, **{AV: 'TEMP-1'})); case('X', '버전이 없는 달이 회계에 넘어감', mc(1, **{AV: None}))
case('X', '임시 기준으로 결산 확정', mc(1, **{AV: 'TEMP-1'}, SETTLEMENT_CLOSING_STATUS_CD='FINALIZED', FINALIZED_AT='2028-03-31 10:00:00', FINALIZED_BY_ADMIN_USER_ID=12)); case('X', '줄바꿈이 붙은 V1로 결산 확정', mc(1, **{AV: 'V1\n'}, SETTLEMENT_CLOSING_STATUS_CD='FINALIZED', FINALIZED_AT='2028-03-31 10:00:00', FINALIZED_BY_ADMIN_USER_ID=12))
case('X', '열린 달에 버전이 있음', OPEN, mc(2, **{AV: 'TEMP-1'})); case('R', '가마감한 달의 버전 글자만 TEMP에서 V1로', mc(2, **{AV: 'TEMP-1'}), mc(2, **{AV: 'V1'}))
case('R', '앞 달이 임시 기준인데 뒤 달을 V1로 회계에 넘김', L_(upd, MC, 'SETTLEMENT_CLOSING_ID = 1', HANDED_OVER_AT=None, HANDED_OVER_BY_ADMIN_USER_ID=None, **{AV: 'TEMP-1'}), mc(2, **{AV: 'V1'}, SETTLEMENT_CLOSING_STATUS_CD='CLOSED', CLOSED_AT='2026-12-05 16:00:00', CLOSED_BY_ADMIN_USER_ID=12, OPEN_DIFFERENCE_CNT=0, HANDED_OVER_AT='2026-12-06 10:00:00', HANDED_OVER_BY_ADMIN_USER_ID=9))
B, A = 'BEFORE_' + AV, 'AFTER_' + AV
case('S', '기준을 바꿔 다시 가마감', ro(RC, **{B: 'TEMP-1', A: 'V1'})); case('X', '다시 가마감인데 뒤 기준이 없음', ro(RC, **{A: None})); case('X', '승인만 했는데 뒤 기준이 있음', ro(AP, **{A: 'V1'})); case('X', '앞 기준이 빔', ro({}, **{B: None}))
for v in ('temp-1', '', 'V1\n', 'OLD'): case('X', f'앞 기준의 이름이 {v!r}', ro({}, **{B: v})); case('X', f'뒤 기준의 이름이 {v!r}', ro(RC, **{A: v}))

# ─────────── 5. 결제의 연결 구분 (WC-462 A)
GROUP = '결제 구분'
E = 'PG_ENVIRONMENT_CD'; case('S', '실제', L_(upd, PG, 'PAYMENT_ID = 1', **{E: 'LIVE'})); case('X', '빔', L_(upd, PG, 'PAYMENT_ID = 1', **{E: None}))
for v in ('live', 'TEST', '', 'REAL', 'FAKE '): case('X', f'값이 {v!r}', L_(upd, PG, 'PAYMENT_ID = 1', **{E: v}))
def nodef():
    if not has(PG, E): raise KeyError(E)
    cs = [c for c, g, _a in cols(PG) if g == '0' and c != E]; return f"CREATE TEMPORARY TABLE K AS SELECT * FROM {PG} WHERE PAYMENT_ID = 1; DELETE FROM {PG} WHERE PAYMENT_ID = 1; INSERT INTO {PG} ({', '.join(cs)}) SELECT {', '.join(cs)} FROM K;"
case('X', '구분을 빠뜨리고 저장', nodef)

# ─────────── 6. 판매 후 환불 상세 (WC-465~473)
GROUP = '환불 상세'
AMT0 = dict(COUPON_DISCOUNT_AMT=0, OTHER_DISCOUNT_AMT=0, POINT_RESTORE_AMT=0, DEPOSIT_RESTORE_AMT=0, ROUNDING_DIFF_AMT=0, WAIVED_DELIVERY_FEE_DEDUCTION_AMT=0, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, REMOTE_AREA_FEE_DEDUCTION_AMT=0, POINT_SHORTAGE_DEDUCTION_AMT=0, ORIGINAL_DELIVERY_FEE_REFUND_AMT=0)
ARR = dict(AMT0, REFUND_PROCESS_KEY_VAL='WITHDRAW:2:1', CORRECTION_SN=0, REFUND_PROCESS_TYPE_CD='ARRIVAL', ORDER_ITEM_ID=2, CLAIM_ITEM_ID=1, RETURN_SN=1, SOURCE_SHIPMENT_WAYBILL_ID=None, SOURCE_SHIPMENT_REQUEST_ITEM_ID=None, REFUNDED_QTY=1, GROSS_SALES_AMT=109000, ITEM_REFUND_AMT=109000,
           RETURN_DELIVERY_FEE_DEDUCTION_AMT=3000, PAYMENT_REFUND_AMT=106000, REFUND_REQUEST_ID=1, ARRIVED_DT='2026-11-19', REFUND_CONFIRMED_AT='2026-11-20 16:00:00', CONFIRMED_BY_ADMIN_USER_ID=7, CONFIRMED_REASON_CD='SIMPLE_CHANGE_OF_MIND', PREVIOUS_POST_SALE_REFUND_DETAIL_ID=None, CORRECTION_REASON_CN=None,
           CREATED_BY_TYPE_CD='ADMIN', CREATED_BY='7')
LOST = dict(ARR, REFUND_PROCESS_KEY_VAL='WITHDRAW_LOST:1', REFUND_PROCESS_TYPE_CD='COURIER_LOST', RETURN_SN=0, ARRIVED_DT=None, CONFIRMED_BY_ADMIN_USER_ID=None, CREATED_BY_TYPE_CD='BATCH', CREATED_BY='DLV_PICKUP')
REV = dict(LOST, REFUND_PROCESS_KEY_VAL='WITHDRAW_LOST:1:REVIEW', REFUND_PROCESS_TYPE_CD='LOSS_REVIEWED', CONFIRMED_BY_ADMIN_USER_ID=7, CREATED_BY_TYPE_CD='ADMIN')
MIS = dict(ARR, REFUND_PROCESS_KEY_VAL='MISSING_REFUND:1:2:1', REFUND_PROCESS_TYPE_CD='MISSING_AFTER_PURCHASE_CONFIRM', CLAIM_ITEM_ID=None, CONFIRMED_REASON_CD=None, RETURN_SN=0, ARRIVED_DT=None, SOURCE_SHIPMENT_WAYBILL_ID=1, SOURCE_SHIPMENT_REQUEST_ITEM_ID=2, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, PAYMENT_REFUND_AMT=109000)
def raw(d):
    bad = set(d) - {c for c, *_ in cols(PS)}
    if bad: raise KeyError(f'{PS}에 없는 칸 {sorted(bad)}')
    return f"INSERT INTO {PS} ({', '.join(d)}) VALUES ({', '.join(q(v) for v in d.values())});"
ps = lambda base, **o: (lambda: raw(dict(base, **o)))
for nm, b in (('도착', ARR), ('회수 중 분실(배치)', LOST), ('심사로 받아들인 분실', REV), ('구매 확정 뒤 미수령', MIS)): case('S', nm, ps(b))
case('S', '끝수 −11원(열두 벌의 마지막)', ps(ARR, ROUNDING_DIFF_AMT=-11, ITEM_REFUND_AMT=109011, PAYMENT_REFUND_AMT=106011)); ZERO = dict(ARR, ITEM_REFUND_AMT=0, GROSS_SALES_AMT=0, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, PAYMENT_REFUND_AMT=0, REFUND_REQUEST_ID=None); ZERO2 = dict(ARR, RETURN_DELIVERY_FEE_DEDUCTION_AMT=109000, PAYMENT_REFUND_AMT=0, REFUND_REQUEST_ID=None)
case('S', '환불 0원은 환불 요청 없이', ps(ZERO2)); case('S', '돈은 0원이고 적립금만 돌려줌(요청 있음)', ps(ARR, GROSS_SALES_AMT=3000, POINT_RESTORE_AMT=3000, ITEM_REFUND_AMT=0, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, PAYMENT_REFUND_AMT=0))
PREV = f'=(SELECT * FROM (SELECT MAX(POST_SALE_REFUND_DETAIL_ID) FROM {PS} WHERE CORRECTION_SN = 0) z)'; COR = dict(CORRECTION_SN=1, PREVIOUS_POST_SALE_REFUND_DETAIL_ID=PREV, CORRECTION_REASON_CN='배송비를 빠뜨림')
case('S', '정정: 0원이던 반품 배송비를 채움', ps(ARR, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, PAYMENT_REFUND_AMT=109000), ps(ARR, **COR)); case('S', '정정: 요청 없던 0원 줄을 1,000원으로(요청은 빈 채)', ps(ZERO2), ps(ZERO2, RETURN_DELIVERY_FEE_DEDUCTION_AMT=108000, PAYMENT_REFUND_AMT=1000, **COR))
for nm, b, k in (('도착: 주문 상품이 다름', ARR, 'WITHDRAW:1:1'), ('도착: 순번이 다름', ARR, 'WITHDRAW:2:2'), ('도착: 끝에 글자', ARR, 'WITHDRAW:2:1x'), ('도착: 줄바꿈', ARR, 'WITHDRAW:2:1\n'), ('도착: 소문자', ARR, 'withdraw:2:1'), ('도착인데 분실의 키', ARR, 'WITHDRAW_LOST:1'), ('분실: 클레임 상품이 다름', LOST, 'WITHDRAW_LOST:2'), ('분실인데 심사의 키', LOST, 'WITHDRAW_LOST:1:REVIEW'), ('심사인데 분실의 키', REV, 'WITHDRAW_LOST:1'),
                  ('미수령: 상자가 다름', MIS, 'MISSING_REFUND:2:2:1'), ('미수령: 상품 줄이 다름', MIS, 'MISSING_REFUND:1:1:1'), ('미수령: 누계 0', MIS, 'MISSING_REFUND:1:2:0'), ('미수령: 누계 앞의 0', MIS, 'MISSING_REFUND:1:2:01'), ('미수령: 누계 없음', MIS, 'MISSING_REFUND:1:2:'), ('미수령: 끝에 글자', MIS, 'MISSING_REFUND:1:2:1:9'), ('미수령: 줄바꿈', MIS, 'MISSING_REFUND:1:2:1\n'), ('미수령: 소문자', MIS, 'missing_refund:1:2:1')): case('X', '키 ' + nm, ps(b, REFUND_PROCESS_KEY_VAL=k))
case('X', '도착인데 클레임 상품이 빔', ps(ARR, CLAIM_ITEM_ID=None)); case('X', '도착인데 클레임 상품과 확정 사유가 함께 빔', ps(ARR, CLAIM_ITEM_ID=None, CONFIRMED_REASON_CD=None)); case('X', '분실인데 클레임 상품이 빔', ps(LOST, CLAIM_ITEM_ID=None, CONFIRMED_REASON_CD=None)); case('X', '심사한 분실인데 클레임 상품이 빔', ps(REV, CLAIM_ITEM_ID=None, CONFIRMED_REASON_CD=None))
case('X', '도착인데 확정 사유가 빔', ps(ARR, CONFIRMED_REASON_CD=None)); case('X', '미수령인데 클레임 상품이 있음', ps(MIS, CLAIM_ITEM_ID=1)); case('X', '미수령인데 확정 사유가 있음', ps(MIS, CONFIRMED_REASON_CD='DEFECTIVE'))
case('X', '도착인데 상자가 있음', ps(ARR, SOURCE_SHIPMENT_WAYBILL_ID=1, SOURCE_SHIPMENT_REQUEST_ITEM_ID=2)); case('X', '미수령인데 상자만 빔(복합 FK를 건너뜀)', ps(MIS, SOURCE_SHIPMENT_WAYBILL_ID=None)); case('X', '미수령인데 상품 줄만 빔(복합 FK를 건너뜀)', ps(MIS, SOURCE_SHIPMENT_REQUEST_ITEM_ID=None)); case('X', '미수령인데 둘 다 빔', ps(MIS, SOURCE_SHIPMENT_WAYBILL_ID=None, SOURCE_SHIPMENT_REQUEST_ITEM_ID=None)); case('X', '도착인데 상품 줄만 있음', ps(ARR, SOURCE_SHIPMENT_REQUEST_ITEM_ID=2))
case('X', '다른 주문의 상자', ps(MIS, SOURCE_SHIPMENT_WAYBILL_ID=2, REFUND_PROCESS_KEY_VAL='MISSING_REFUND:2:2:1')); case('X', '다른 주문의 상자와 그 상자의 상품 줄', ps(MIS, SOURCE_SHIPMENT_WAYBILL_ID=2, SOURCE_SHIPMENT_REQUEST_ITEM_ID=4, REFUND_PROCESS_KEY_VAL='MISSING_REFUND:2:4:1'))
case('X', '같은 상자의 다른 상품 줄', ps(MIS, SOURCE_SHIPMENT_REQUEST_ITEM_ID=1, REFUND_PROCESS_KEY_VAL='MISSING_REFUND:1:1:1')); case('X', '주문 상품이 빈 사은품 줄', ps(MIS, SOURCE_SHIPMENT_REQUEST_ITEM_ID=3, REFUND_PROCESS_KEY_VAL='MISSING_REFUND:1:3:1')); case('X', '없는 상자', ps(MIS, SOURCE_SHIPMENT_WAYBILL_ID=999, REFUND_PROCESS_KEY_VAL='MISSING_REFUND:999:2:1')); case('X', '주문 상품이 빔', ps(MIS, ORDER_ITEM_ID=None))
for k in ('WAIVED_DELIVERY_FEE_DEDUCTION_AMT', 'RETURN_DELIVERY_FEE_DEDUCTION_AMT', 'REMOTE_AREA_FEE_DEDUCTION_AMT', 'POINT_SHORTAGE_DEDUCTION_AMT'): case('X', f'미수령인데 고객 부담 {k}', ps(MIS, **{k: 1000, 'PAYMENT_REFUND_AMT': 108000}))
case('X', '상품 환불액이 식과 1원 다름', ps(ARR, ITEM_REFUND_AMT=108999, PAYMENT_REFUND_AMT=105999)); case('X', '실제 환불액이 식과 1원 다름', ps(ARR, PAYMENT_REFUND_AMT=106001)); case('X', '뺀 금액이 상품 환불액보다 많음(처음 배송비로 메움)', ps(ARR, RETURN_DELIVERY_FEE_DEDUCTION_AMT=110000, ORIGINAL_DELIVERY_FEE_REFUND_AMT=3000, PAYMENT_REFUND_AMT=2000))
case('X', '끝수 +11', ps(ARR, ROUNDING_DIFF_AMT=11, ITEM_REFUND_AMT=108989, PAYMENT_REFUND_AMT=105989)); case('X', '끝수 −1,001', ps(ARR, ROUNDING_DIFF_AMT=-1001, ITEM_REFUND_AMT=110001, PAYMENT_REFUND_AMT=107001)); case('R', '끝수 −900(한 벌뿐인 주문)', ps(ARR, ROUNDING_DIFF_AMT=-900, ITEM_REFUND_AMT=109900, PAYMENT_REFUND_AMT=106900))
for k in AMT0:
    if k == 'ROUNDING_DIFF_AMT': continue
    s = 1 if k in ('COUPON_DISCOUNT_AMT', 'OTHER_DISCOUNT_AMT', 'POINT_RESTORE_AMT', 'DEPOSIT_RESTORE_AMT') else 0; d = -1000
    n = dict(ARR, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, **{}) ; n[k] = d; n['ITEM_REFUND_AMT'] = 109000 - (d if s else 0); n['PAYMENT_REFUND_AMT'] = n['ITEM_REFUND_AMT'] - (0 if s else d if k != 'ORIGINAL_DELIVERY_FEE_REFUND_AMT' else -d); case('X', f'{k}가 음수', ps(n))
for k in list(AMT0) + ['GROSS_SALES_AMT', 'ITEM_REFUND_AMT', 'PAYMENT_REFUND_AMT', 'REFUND_CONFIRMED_AT', 'REFUNDED_QTY', 'RETURN_SN', 'CORRECTION_SN', 'REFUND_PROCESS_TYPE_CD', 'REFUND_PROCESS_KEY_VAL']: case('X', f'{k}가 NULL', ps(ARR, **{k: None}))
for n in (0, -1): case('X', f'환불 수량 {n}', ps(ARR, REFUNDED_QTY=n))
case('X', '도착인데 도착 일자가 없음', ps(ARR, ARRIVED_DT=None)); case('X', '분실인데 도착 일자가 있음', ps(LOST, ARRIVED_DT='2026-11-19')); case('X', '미수령인데 도착 일자가 있음', ps(MIS, ARRIVED_DT='2026-11-19')); case('X', '도착인데 순번 0', ps(ARR, RETURN_SN=0, REFUND_PROCESS_KEY_VAL='WITHDRAW:2:0')); case('X', '분실인데 순번 1', ps(LOST, RETURN_SN=1)); case('X', '미수령인데 순번 1', ps(MIS, RETURN_SN=1))
case('X', '도착을 배치가 확정(사람 없음)', ps(ARR, CONFIRMED_BY_ADMIN_USER_ID=None, CREATED_BY_TYPE_CD='BATCH')); case('X', '분실을 사람이 적었는데 확정한 사람이 없음', ps(LOST, CREATED_BY_TYPE_CD='ADMIN')); case('X', '심사한 분실에 확정한 사람이 없음', ps(REV, CONFIRMED_BY_ADMIN_USER_ID=None, CREATED_BY_TYPE_CD='BATCH')); case('X', '미수령에 확정한 사람이 없음', ps(MIS, CONFIRMED_BY_ADMIN_USER_ID=None, CREATED_BY_TYPE_CD='BATCH')); case('X', '없는 관리자가 확정', ps(ARR, CONFIRMED_BY_ADMIN_USER_ID=99999))
case('X', '돌려줄 돈이 있는데 환불 요청이 없음', ps(ARR, REFUND_REQUEST_ID=None)); case('X', '적립금만 돌려주는데 환불 요청이 없음', ps(ARR, GROSS_SALES_AMT=3000, POINT_RESTORE_AMT=3000, ITEM_REFUND_AMT=0, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, PAYMENT_REFUND_AMT=0, REFUND_REQUEST_ID=None)); case('X', '예치금만 돌려주는데 환불 요청이 없음', ps(ARR, GROSS_SALES_AMT=3000, DEPOSIT_RESTORE_AMT=3000, ITEM_REFUND_AMT=0, RETURN_DELIVERY_FEE_DEDUCTION_AMT=0, PAYMENT_REFUND_AMT=0, REFUND_REQUEST_ID=None)); case('X', '돌려줄 것이 없는데 환불 요청이 있음', ps(ZERO2, REFUND_REQUEST_ID=1)); case('X', '없는 환불 요청', ps(ARR, REFUND_REQUEST_ID=99999))
case('X', '처음 줄에 정정 사유', ps(ARR, CORRECTION_REASON_CN='x')); case('X', '정정인데 앞 줄이 없음', ps(ARR), ps(ARR, CORRECTION_SN=1, CORRECTION_REASON_CN='x')); case('X', '정정인데 사유가 없음', ps(ARR), ps(ARR, **dict(COR, CORRECTION_REASON_CN=None))); case('X', '처음 줄이 앞 줄을 가리킴', ps(ARR), ps(LOST, PREVIOUS_POST_SALE_REFUND_DETAIL_ID=PREV)); case('X', '정정 순번 −1', ps(ARR), ps(ARR, **dict(COR, CORRECTION_SN=-1)))
case('X', '같은 처리의 처음 줄 두 번', ps(ARR), ps(ARR)); case('X', '같은 줄을 두 번 정정(갈라짐, 순번 1과 2)', ps(ARR), "SET @p = LAST_INSERT_ID();", ps(ARR, **dict(COR, PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@p')), ps(ARR, **dict(COR, CORRECTION_SN=2, PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@p'))); case('X', '같은 순번의 정정 두 번', ps(ARR), "SET @p = LAST_INSERT_ID();", ps(ARR, **dict(COR, PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@p')), "SET @r = LAST_INSERT_ID();", ps(ARR, **dict(COR, PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@r')))
case('X', '다른 처리의 줄을 정정', ps(LOST), "SET @p = LAST_INSERT_ID();", ps(ARR, **dict(COR, PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@p'))); case('X', '없는 줄을 정정', ps(ARR, **dict(COR, PREVIOUS_POST_SALE_REFUND_DETAIL_ID=999999))); case('X', '정정된 앞 줄을 지움', ps(ARR), "SET @p = LAST_INSERT_ID();", ps(ARR, **dict(COR, PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@p')), f'DELETE FROM {PS} WHERE POST_SALE_REFUND_DETAIL_ID = @p;')
case('R', '정정 순번을 건너뜀(0 다음 2)', ps(ARR), ps(ARR, **dict(COR, CORRECTION_SN=2))); case('R', '정정하며 처리 유형을 바꿈(도착 → 분실)', ps(LOST), ps(REV, **dict(COR, REFUND_PROCESS_KEY_VAL='WITHDRAW_LOST:1'))); case('R', '관리 계정이 만든 순환', ps(ARR), "SET @p = LAST_INSERT_ID();", ps(ARR, **dict(COR, PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@p')), "SET @r = LAST_INSERT_ID();", lambda: upd(PS, 'POST_SALE_REFUND_DETAIL_ID = @p', PREVIOUS_POST_SALE_REFUND_DETAIL_ID='=@r', CORRECTION_SN=2, CORRECTION_REASON_CN='순환'))
case('R', '정정하며 환불 요청을 다른 것으로', ps(ARR), ps(ARR, REFUND_REQUEST_ID=2, **COR)); case('R', '정정하며 환불 요청을 비움', ps(ARR), ps(ARR, REFUND_REQUEST_ID=None, **COR)); case('R', '다른 처리의 환불 요청', ps(ARR, REFUND_REQUEST_ID=3)); case('R', '다른 주문의 환불 요청', ps(ARR, REFUND_REQUEST_ID='=(SELECT MAX(REFUND_REQUEST_ID) FROM PAY_REFUND_REQUEST WHERE ORDER_ID <> 1)'))
case('R', '신청 상품이 다른 주문 상품의 것', ps(ARR, CLAIM_ITEM_ID=2)); case('R', '실제 환불액이 환불 요청의 금액과 다름', ps(ARR, RETURN_DELIVERY_FEE_DEDUCTION_AMT=5000, PAYMENT_REFUND_AMT=104000)); case('R', '산 것보다 많은 반품', ps(ARR, REFUNDED_QTY=5, GROSS_SALES_AMT=545000, ITEM_REFUND_AMT=545000, PAYMENT_REFUND_AMT=542000)); case('R', '판매 금액이 주문 단가 × 수량과 다름', ps(ARR, GROSS_SALES_AMT=50000, ITEM_REFUND_AMT=50000, PAYMENT_REFUND_AMT=47000))
case('R', '확인된 미수령이 없는데 미수령 환불', ps(MIS)); case('R', '키의 누계 수량이 환불 수량보다 작음', ps(MIS, REFUNDED_QTY=3, GROSS_SALES_AMT=327000, ITEM_REFUND_AMT=327000, PAYMENT_REFUND_AMT=327000)); case('R', '반품과 분실로 같은 상품을 두 번 환불', ps(ARR), ps(LOST)); case('R', '심사 전후로 같은 분실을 두 번 환불', ps(LOST), ps(REV))
case('L', '정산에 없는 상세(원장 줄 없음)', ps(ARR)); case('L', '도착일이 확정한 때보다 뒤', ps(ARR, ARRIVED_DT='2027-01-01'))

# ─────────── 실행
ran = {}; fail = []; note = []; skip = {}
def rules():
    """매일 확인 규칙 {이름: 어긋난 수}. NOTICE_도 담는다"""
    return dict(l.split('\t')[:2] for l in RULE_OUT(m.run(RULES)[0]).split('\n') if '\t' in l)
RULE_OUT = lambda s: s
RULES = ''.join(open(os.path.join(HERE, f), encoding='utf-8').read() + '\n' for f in ('check_p4_money.sql',))
def run(sql, with_rules):
    s = 'SET NAMES utf8mb4; START TRANSACTION; ' + ' '.join(sql) + (" SELECT '##RULES##'; " + RULES if with_rules else '') + ' ROLLBACK;'
    o, e = m.run(s); code = (re.search(r'ERROR (\d+)', ' '.join(e)) or [None, ''])[1]; return o.split('##RULES##')[-1] if with_rules else o, e, code
try:
    er = [(os.path.basename(f), e) for f in sorted(VN.vfiles(), key=lambda f: int(os.path.basename(f)[1:].split('__')[0])) for e in m.run(open(f, encoding='utf-8').read())[1][:2]]; print('V 파일 오류', er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; print(f'예시 자료 {n}행, 오류', e[:3])
    if er or e: sys.exit('바탕이 만들어지지 않아 시험하지 않음')
    # 바탕이 내가 생각한 것과 같은지. 다르면 엉뚱한 까닭으로 막힌 것을 "막음"으로 세게 된다
    for t, c, want in (('CLM_CLAIM_ITEM', 'CLAIM_ITEM_ID = 1 AND ORDER_ITEM_ID = 2', 1), ('CLM_CLAIM_ITEM', 'CLAIM_ITEM_ID = 2 AND ORDER_ITEM_ID <> 2', 1), ('DLV_SHIPMENT_REQUEST_ITEM', 'SHIPMENT_REQUEST_ITEM_ID = 2 AND ORDER_ITEM_ID = 2', 1), ('DLV_SHIPMENT_REQUEST_ITEM', 'SHIPMENT_REQUEST_ITEM_ID = 3 AND ORDER_ITEM_ID IS NULL', 1), ('DLV_SHIPMENT_WAYBILL_ITEM', 'SHIPMENT_WAYBILL_ID = 1 AND SHIPMENT_REQUEST_ITEM_ID IN (1, 2, 3)', 3),
                       ('DLV_SHIPMENT_WAYBILL_ITEM', 'SHIPMENT_WAYBILL_ID = 2 AND SHIPMENT_REQUEST_ITEM_ID = 4', 1), ('ORD_ORDER_ITEM_STATUS_HIST', "ORDER_ITEM_STATUS_HIST_ID = 11 AND ORDER_ITEM_ID = 2 AND NEW_ORDER_ITEM_STATUS_CD = 'DELIVERED'", 1), (RL, "REVENUE_LEDGER_ID = 3 AND REVENUE_EVENT_CD = 'RETURN' AND ORDER_ITEM_ID = 2", 1), (RO, "CLOSING_REOPENING_ID = 2 AND CLOSING_REOPENING_STATUS_CD = 'REQUESTED'", 1), ('PAY_REFUND_REQUEST', 'REFUND_REQUEST_ID = 1 AND ORDER_ID = 1', 1)):
        g, e = m.run(f'SELECT COUNT(*) FROM {t} WHERE {c};'); print('바탕' if g.strip() == str(want) else '바탕이 다름', t, c, g.strip(), e[:1] if e else '')
    base, e, _c = run([], True); base = dict(l.split('\t')[:2] for l in base.split('\n') if '\t' in l); print(f'규칙 {len(base)}개, 바탕에서 이미 걸린 것:', {k: v for k, v in base.items() if v != '0'}, e[:2])
    for g, kind, name, sql in C:
        try: s = [x() if callable(x) else x for x in sql]
        except KeyError as x: skip.setdefault(g, []).append((name, str(x)[:120])); continue
        o, e, code = run(s, kind in 'RSL'); ran[g] = ran.get(g, 0) + 1
        now = dict(l.split('\t')[:2] for l in o.split('\n') if '\t' in l) if kind in 'RSL' else {}; hit = sorted(k for k, v in now.items() if v != base.get(k)); con = (re.search(r"constraint '?`?(\w+)|CONSTRAINT `(\w+)`|for key '([\w.]+)'|[Cc]olumn '(\w+)' cannot be null|Field '(\w+)'", ' '.join(e)) or [''])[0][-90:]
        if code and code not in BLOCK: fail.append(('무효', g, name, e[0][:260])); r = f'무효 {e[0][:200]}'
        elif kind == 'X': r = f'막음 {code} {con}' if code else '저장됨'; (fail.append(('뚫림', g, name, '')) if not code else None)
        elif kind == 'S': r = f'막힘 {code} {con}' if code else '저장됨' + (f' (규칙: {", ".join(hit)})' if hit else ''); (fail.append(('옳은 값이 막힘', g, name, con)) if code else None)
        elif kind == 'R': r = f'막음 {code} {con}' if code else f'규칙이 찾음: {", ".join(hit)}' if hit else '아무도 못 찾음'; (fail.append(('못 찾음', g, name, '')) if not code and not hit else None)
        else: r = f'막음 {code} {con}' if code else '저장됨' + (f', 규칙이 찾음: {", ".join(hit)}' if hit else ', 아무도 못 찾음'); note.append((g, name, r))
        print(('×' if fail and fail[-1][1:3] == (g, name) else '·' if kind == 'L' else '○'), f'[{g}] {kind} {name} → {r}', flush=True)
    # 동시에: 같은 요청을 두 사람이 승인, 같은 줄을 두 사람이 정정
    def both(a, b):
        r = [None, None]
        def go(i, s, w): time.sleep(0.4 * i); r[i] = m.run('SET TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; ' + s + (' DO SLEEP(1); ' if w else '') + ' COMMIT;')
        t = [threading.Thread(target=go, args=x) for x in ((0, a, True), (1, b, False))]; [x.start() for x in t]; [x.join() for x in t]; return r
    if cols(PS):
        try:
            r = both(raw(ARR), raw(ARR)); n = one(f'SELECT COUNT(*) FROM {PS};'); ok = n == '1' and '1062' in str(r[1][1]); print('○' if ok else '×', '동시: 같은 도착을 두 번 →', n, r[1][1][:1]); ok or fail.append(('동시', '환불 상세', '같은 도착', str(r)))
            f = lambda sn: raw(dict(ARR, **dict(COR, CORRECTION_SN=sn))); r = both(f(1), f(2)); n = one(f'SELECT COUNT(*) FROM {PS} WHERE CORRECTION_SN > 0;'); ok = n == '1' and '1062' in str(r[1][1]); print('○' if ok else '×', '동시: 같은 줄을 두 사람이 정정(순번 1과 2) →', n, r[1][1][:1]); ok or fail.append(('동시', '환불 상세', '정정', str(r)))
        except KeyError as x: skip.setdefault('동시', []).append(('환불 상세', str(x)))
    a = lambda who: upd(RO, "CLOSING_REOPENING_ID = 2 AND CLOSING_REOPENING_STATUS_CD = 'REQUESTED'", **dict(AP, DECIDED_BY_ADMIN_USER_ID=who)) + ' SELECT ROW_COUNT();'
    r = both(a(12), a(7)); ok = [x[0].strip() for x in r] == ['1', '0']; print('○' if ok else '×', '동시: 같은 요청을 두 사람이 승인 →', r); ok or fail.append(('동시', '다시 열기', '승인', str(r)))
    # 앱 계정: 환불 상세는 고치거나 지울 수 없고, 결제 구분은 바꿀 수 없다. 권한은 배포 때 도는 콜백이 준다
    cb = open(os.path.join(V.ROOT, 'db', 'callback', 'afterMigrate__app_grants.sql'), encoding='utf-8').read(); ph = set(re.findall(r'\$\{(\w+)\}', cb)); print('콜백의 자리표시:', ph)
    m.run("CREATE USER IF NOT EXISTS 'shop_app'@'%' IDENTIFIED BY 'x-Check-17';", db=None); e = m.run(re.sub(r'\$\{\w+\}', 'shop_app', cb))[1]; print('권한 콜백 오류', e[:2])
    def app(s): r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD=x-Check-17', V.NAME, 'mysql', '-ushop_app', '-N', '--default-character-set=utf8mb4', V.DB], input=s.encode(), capture_output=True); return ' '.join(l for l in r.stderr.decode().splitlines() if 'Warning' not in l)
    e = app(f'SELECT COUNT(*) FROM {MC};'); print('앱 계정으로 읽기:', e or '됨')
    todo = [(f'UPDATE {PS} SET CORRECTION_REASON_CN = CORRECTION_REASON_CN;', True, cols(PS)), (f'DELETE FROM {PS};', True, cols(PS)), (f"UPDATE {PG} SET {E} = 'LIVE' WHERE PAYMENT_ID = 1;", True, has(PG, E)), (f'DELETE FROM {PG} WHERE PAYMENT_ID = 1;', True, has(PG, E)), (f'START TRANSACTION; SELECT PAYMENT_ID FROM {PG} WHERE PAYMENT_ID = 1 FOR UPDATE; UPDATE {PG} SET UPDATED_AT = NOW(6) WHERE PAYMENT_ID = 1; ROLLBACK;', False, has(PG, E)),
            (f'START TRANSACTION; DELETE FROM {RO} WHERE CLOSING_REOPENING_ID = 1; ROLLBACK;', None, True), (f'START TRANSACTION; UPDATE {RL} SET NET_REVENUE_AMT = NET_REVENUE_AMT; ROLLBACK;', None, True), (f'START TRANSACTION; DELETE FROM {AL} WHERE ADJUSTMENT_LEDGER_ID = 4; ROLLBACK;', None, True)]
    for s, deny, has_it in todo:
        if not has_it: skip.setdefault('앱 권한', []).append((s[:60], '표나 칸이 없음')); continue
        e = app(s); denied = bool(re.search(r'ERROR (1142|1143|1370)', e)); ok = deny is None or denied == deny and (denied or not e); print('·' if deny is None else '○' if ok else '×', '앱 계정:', s[:110], '→', e[:140] or '됨'); ok or fail.append(('앱 권한', '', s[:90], e[:200]))
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('\n=== 묶음별 돌린 수', ran, '합', sum(ran.values())); print('=== 못 돌림(표나 칸이 아직 없음)', {k: len(v) for k, v in skip.items()}, [v[0] for v in skip.values()])
print('=== 참고(L)'); [print('  ', *x) for x in note]; print(f'=== 어긋난 것 {len(fail)}개'); [print('  ', *x) for x in fail]
sys.exit(1 if fail else 0)
