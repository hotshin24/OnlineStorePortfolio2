# 배송 2차의 CHECK를 두 길로 판정해 비교한다 (23번, 독립 검증).
#   길 1: 이 파일의 rule_* 함수. 확정설계_배송.md 2-9, 3-9, 10-9, 11-9장의 글만 보고 23번이 썼다.
#   길 2: 8번이 만든 V 파일(CREATE TABLE)의 CHECK SQL. 대응 파일 sql_dlv.py도 읽지만, 값 목록과 "0 이상"은 생성기가 자동으로 만들어 V 파일에만 있다.
# 바른 행 몇 개에서 칸 하나 또는 둘을 바꾼 행을 모두 만들어, 두 길의 "통과/거절"이 같은지 본다. NULL이 끼어 CHECK를 빠져나가는 것도 여기서 잡힌다.
# 이어서 CHECK를 하나씩 빼 보아(변이 시험) 이 행들이 그 CHECK가 빠진 것을 알아채는지 센다.
# 모형 시험이다: SQLite로 식만 계산한다. FK, UK, 타입, 생성 칸의 MySQL 동작, 동시 실행은 보지 않는다.
# 사용: python3 check_diff.py [V 파일(.sql) 또는 sql_dlv.py] [--tsv 폴더]   안 주면 db/migration에서 이 테이블들을 만드는 V 파일을 찾는다
import itertools, os, re, runpy, sqlite3, sys
R = os.path.abspath(os.path.join(os.path.dirname(__file__), '../../../..'))
A = [a for a in sys.argv[1:] if not a.startswith('--')]
TSV = A.pop() if '--tsv' in sys.argv else None
def find():
    M = os.path.join(R, 'db/migration')
    for x in sorted(os.listdir(M)):
        if x.endswith('.sql') and not x.startswith('.') and 'CREATE TABLE DLV_PICKUP_WAYBILL_ITEM ' in open(os.path.join(M, x), encoding='utf-8').read(): return os.path.join(M, x)
    sys.exit('배송 2차 V 파일이 아직 없음. 경로를 주세요')
SRC = A[0] if A else find()

def load():
    if SRC.endswith('.py'):
        out = {}
        for (t, k, h), v in runpy.run_path(SRC)['ROWS'].items():
            for x in v or []:
                if x[0] == 'CK': out.setdefault(t, {})[x[1]] = x[2]
        return out
    s = open(SRC, encoding='utf-8').read(); out = {}
    for t, body in re.findall(r'CREATE TABLE (\w+) \((.*?)\n\) ENGINE', s, re.S):
        out[t] = {m[0]: m[1] for m in re.findall(r'CONSTRAINT (CK_\w+) CHECK \((.*)\),?$', body, re.M)}
    # 같은 폴더의 뒤 번호 V 파일이 제약을 바꾸면 그것까지 반영한다
    num = lambda f: int(re.match(r'V(\d+)__', f)[1]) if re.match(r'V(\d+)__.*\.sql$', f) else -1
    me = os.path.basename(SRC); d = os.path.dirname(os.path.abspath(SRC))
    for f in sorted((x for x in os.listdir(d) if num(x) > num(me) >= 0), key=num):
        q = open(os.path.join(d, f), encoding='utf-8').read()
        for t, body in re.findall(r'ALTER TABLE (\w+)\s+(.*?);\s*$', q, re.S | re.M):
            if t not in out: continue
            for k in re.findall(r'DROP (?:CHECK|CONSTRAINT) (\w+)', body): out[t].pop(k, None)
            for k, e in re.findall(r'ADD CONSTRAINT (CK_\w+) CHECK \((.*)\)\s*,?\s*$', body, re.M): out[t][k] = e
    return out
T1, T2, T3 = '2026-12-10 09:00:00', '2026-12-12 09:00:00', '2026-12-14 09:00:00'
D0, D1, D2, D3 = '2026-12-05', '2026-12-10', '2026-12-20', '2027-12-05'
n = lambda *v: all(x is None for x in v)
f = lambda *v: all(x is not None for x in v)
same = lambda *v: n(*v) or f(*v)
le = lambda a, b: a is None or b is None or a <= b

# ---------------------------------------------------------------- 배송 사고 (출고·회수 같은 모양)
def rule_accident(r):
    t, s, bad = r['ACCIDENT_TYPE_CD'], r['ACCIDENT_STATUS_CD'], []
    g = lambda c, ok: ok or bad.append(c)
    base, notice, notified = r['DEADLINE_BASE_DT'], r['COURIER_NOTICE_DEADLINE_DT'], r['COURIER_NOTIFIED_AT']
    claim, claimed = r['COMPENSATION_CLAIM_AMT'], r['COMPENSATION_CLAIMED_AT']
    dec, code, appr = r['COMPENSATION_DECIDED_AT'], r['COMPENSATION_DECISION_CD'], r['COMPENSATION_APPROVED_AMT']
    rec, recat, close = r['COMPENSATION_RECEIVED_AMT'], r['COMPENSATION_RECEIVED_AT'], r['ACCIDENT_CLOSE_REASON_CD']
    after = ['COURIER_NOTIFIED', 'COURIER_ACCEPTED', 'COMPENSATION_CLAIMED', 'COMPENSATION_DECIDED']
    g('C1', t not in ('PARTIAL_LOSS', 'DAMAGE') or f(base, notice))
    g('C2', notice is None or (base is not None and notice > base))
    g('C3', same(r['COURIER_CASE_NO'], r['COURIER_CASE_ACCEPTED_AT']) and (s not in after[1:] or f(r['COURIER_CASE_NO'])))
    g('C4', s not in after or f(notified))
    g('C5', s != 'CLOSED' or n(r['NEXT_FOLLOWUP_AT']))
    g('C6', same(base, r['LIABILITY_EXPIRY_DT']) and (base is None or r['LIABILITY_EXPIRY_DT'] is None or r['LIABILITY_EXPIRY_DT'] > base))
    g('C7', t != 'TOTAL_LOSS' or f(base))
    g('C8', same(r['PROOF_SUBMITTED_AT'], r['COMPENSATION_DUE_DT']) and (n(r['PROOF_SUBMITTED_AT']) or n(r['COMPENSATION_DUE_DT']) or r['COMPENSATION_DUE_DT'] > r['PROOF_SUBMITTED_AT'][:10]))
    rq, du, su = r['SUPPLEMENT_REQUESTED_AT'], r['SUPPLEMENT_DUE_DT'], r['SUPPLEMENT_SUBMITTED_AT']
    g('C9', (n(du, su) or f(rq)) and (su is None or (rq is not None and su >= rq)))
    g('C10', (claim is None or claim >= 1) and (claimed is None or f(claim)) and (s not in after[2:] or f(claimed)))
    g('C11', same(dec, code, appr) and (s != after[3] or f(dec)) and (f(claimed) or n(dec, code, appr, rec)))
    g('C12', code is None or (f(claim, appr) and {'APPROVED_FULL': appr == claim, 'APPROVED_PARTIAL': f(claim, appr) and 0 < appr < claim,
                              'REJECTED': appr == 0 and f(r['REJECT_REASON'])}.get(code, False)))
    g('C13', same(rec, recat) and (rec is None or (appr is not None and 0 <= rec <= appr)))
    g('C14', n(r['OBJECTION_AT']) or f(dec))
    g('C15', (s == 'CLOSED') == f(close))
    g('C16', {'SETTLEMENT_CONFIRMED': f(rec, appr) and rec == appr and rec > 0, 'REJECTION_ACCEPTED': code == 'REJECTED', 'LIABILITY_EXPIRED': f(r['LIABILITY_EXPIRY_DT'])}.get(close, True))
    g('C17', close not in ('NO_LOSS', 'DUPLICATE_CASE') or rec in (None, 0))
    d = lambda c: r[c] and r[c][:10]
    g('C18', le(d('DETECTED_AT'), d('COURIER_NOTIFIED_AT')) and le(d('COURIER_NOTIFIED_AT'), d('COURIER_CASE_ACCEPTED_AT')) and le(d('COURIER_NOTIFIED_AT'), d('COMPENSATION_CLAIMED_AT'))
      and le(d('COMPENSATION_CLAIMED_AT'), d('COMPENSATION_DECIDED_AT')) and le(d('COMPENSATION_CLAIMED_AT'), d('OBJECTION_AT')) and le(d('COMPENSATION_CLAIMED_AT'), d('COMPENSATION_RECEIVED_AT')))
    g('ROW_VER', r['ROW_VER'] >= 0)
    return bad
AT = [None, T1, T2, T3]; AMT = [None, 0, 1, 50000, 100000]
ACC = {'ACCIDENT_TYPE_CD': ['TOTAL_LOSS', 'PARTIAL_LOSS', 'DAMAGE', 'DELAY', 'MISDELIVERY'],
       'ACCIDENT_STATUS_CD': ['RECEIVED', 'COURIER_NOTIFIED', 'COURIER_ACCEPTED', 'COMPENSATION_CLAIMED', 'COMPENSATION_DECIDED', 'CLOSED'],
       'DETECTED_AT': AT[1:], 'COURIER_CASE_NO': [None, 'C1'], 'COURIER_CASE_ACCEPTED_AT': AT, 'NEXT_FOLLOWUP_AT': AT[:2], 'COURIER_NOTICE_DEADLINE_DT': [None, D0, D1, D2],
       'COURIER_NOTIFIED_AT': AT, 'DEADLINE_BASE_DT': [None, D0, D1], 'LIABILITY_EXPIRY_DT': [None, D0, D3], 'COMPENSATION_CLAIM_AMT': AMT, 'COMPENSATION_CLAIMED_AT': AT,
       'PROOF_SUBMITTED_AT': AT, 'COMPENSATION_DUE_DT': [None, D1, D2], 'SUPPLEMENT_REQUESTED_AT': AT, 'SUPPLEMENT_DUE_DT': [None, D2], 'SUPPLEMENT_SUBMITTED_AT': AT,
       'COMPENSATION_DECIDED_AT': AT, 'COMPENSATION_DECISION_CD': [None, 'APPROVED_FULL', 'APPROVED_PARTIAL', 'REJECTED'], 'COMPENSATION_APPROVED_AMT': AMT, 'REJECT_REASON': [None, '포장 불량'],
       'OBJECTION_AT': AT, 'COMPENSATION_RECEIVED_AMT': AMT, 'COMPENSATION_RECEIVED_AT': AT,
       'ACCIDENT_CLOSE_REASON_CD': [None, 'SETTLEMENT_CONFIRMED', 'REJECTION_ACCEPTED', 'CLAIM_WITHDRAWN', 'NO_LOSS', 'LIABILITY_EXPIRED', 'DUPLICATE_CASE'], 'ROW_VER': [-1, 0]}
b0 = dict({k: None for k in ACC}, ACCIDENT_TYPE_CD='DAMAGE', ACCIDENT_STATUS_CD='RECEIVED', DETECTED_AT=T1, DEADLINE_BASE_DT=D0, COURIER_NOTICE_DEADLINE_DT=D2, LIABILITY_EXPIRY_DT=D3, ROW_VER=0)
b1 = dict(b0, ACCIDENT_STATUS_CD='COMPENSATION_CLAIMED', COURIER_NOTIFIED_AT=T1, COURIER_CASE_NO='C1', COURIER_CASE_ACCEPTED_AT=T1, COMPENSATION_CLAIM_AMT=100000, COMPENSATION_CLAIMED_AT=T2, PROOF_SUBMITTED_AT=T2, COMPENSATION_DUE_DT=D2)
b2 = dict(b1, ACCIDENT_STATUS_CD='COMPENSATION_DECIDED', COMPENSATION_DECIDED_AT=T3, COMPENSATION_DECISION_CD='APPROVED_PARTIAL', COMPENSATION_APPROVED_AMT=50000)
b3 = dict(b2, ACCIDENT_STATUS_CD='CLOSED', COMPENSATION_RECEIVED_AMT=50000, COMPENSATION_RECEIVED_AT=T3, ACCIDENT_CLOSE_REASON_CD='SETTLEMENT_CONFIRMED')
b4 = dict(b0, ACCIDENT_STATUS_CD='CLOSED', ACCIDENT_CLOSE_REASON_CD='NO_LOSS', ACCIDENT_TYPE_CD='DELAY', DEADLINE_BASE_DT=None, COURIER_NOTICE_DEADLINE_DT=None, LIABILITY_EXPIRY_DT=None)

# ---------------------------------------------------------------- 회수 요청 상품
# ④는 DC-268 A(2026-12-25 사용자 확정)로 바뀐 식: 다 왔으면 완료, 덜 왔으면 모두 접수했거나 취소한 뒤에만
def rule_item(r):
    bad = []; g = lambda c, ok: ok or bad.append(c)
    req, can, bk, pu, rb, arr, na, ex, lost, dmg = (r[c] for c in ('REQUEST_QTY', 'CANCELED_QTY', 'BOOKED_QTY', 'PICKED_UP_QTY', 'REBOOKED_QTY', 'ARRIVED_QTY', 'NOT_ARRIVED_QTY', 'EXCESS_ARRIVED_QTY', 'COURIER_LOST_QTY', 'COURIER_DAMAGED_QTY'))
    s = r['PICKUP_REQUEST_ITEM_STATUS_CD']; done = s == 'COMPLETED'
    g('대상 하나', n(r['SKU_ID']) != n(r['FREEBIE_ITEM_ID']))
    g('0 이상', req >= 1 and min(can, bk, pu, rb, arr, na, ex, lost, dmg, r['ROW_VER']) >= 0)
    g('①', can + bk <= req); g('집화<=접수', pu <= bk); g('②', can + arr + na <= req); g('③', ex == 0 or can + arr == req)
    g('④', not done or (can + arr + na == req and can < req and (na == 0 or can + bk == req))); g('⑤', (s == 'CANCELED') == (can == req)); g('⑥', done or na == 0)
    g('분실<=미도착', not done or lost <= na); g('훼손<=도착+초과', dmg <= arr + ex)
    a, b = r['FIRST_ARRIVED_AT'], r['LAST_ARRIVED_AT']; g('도착 일시', (arr + ex >= 1) == f(a) and same(a, b) and le(a, b))
    g('취소 짝', (can >= 1) == f(r['LAST_CANCELED_AT']) and same(r['LAST_CANCELED_AT'], r['LAST_CANCEL_REASON_CD']))
    h = r['EXCESS_HANDLING_CD']; g('초과 처리', same(h, r['EXCESS_HANDLED_AT'], r['EXCESS_HANDLED_BY_ADMIN_USER_ID']) and (h is None or ex >= 1) and (not done or ex == 0 or f(h)))
    return bad
Q = [-1, 0, 1, 2, 3]
ITEM = {'SKU_ID': [None, 1], 'FREEBIE_ITEM_ID': [None, 1], 'PICKUP_REQUEST_ITEM_STATUS_CD': ['WAITING', 'IN_PROGRESS', 'EXCEPTION_CHECKING', 'COMPLETED', 'CANCELED'], 'REQUEST_QTY': [0, 1, 2, 3],
        **{c: Q for c in ('CANCELED_QTY', 'BOOKED_QTY', 'PICKED_UP_QTY', 'REBOOKED_QTY', 'ARRIVED_QTY', 'NOT_ARRIVED_QTY', 'EXCESS_ARRIVED_QTY', 'COURIER_LOST_QTY', 'COURIER_DAMAGED_QTY')},
        'FIRST_ARRIVED_AT': AT, 'LAST_ARRIVED_AT': AT, 'LAST_CANCELED_AT': AT[:2], 'LAST_CANCEL_REASON_CD': [None, 'OTHER'], 'EXCESS_HANDLING_CD': [None, 'RETURN_TO_CUSTOMER'], 'EXCESS_HANDLED_AT': AT[:2], 'EXCESS_HANDLED_BY_ADMIN_USER_ID': [None, 7], 'ROW_VER': [-1, 0]}
i0 = dict({k: 0 for k in ITEM}, SKU_ID=1, PICKUP_REQUEST_ITEM_STATUS_CD='WAITING', REQUEST_QTY=3, **{c: None for c in ('FREEBIE_ITEM_ID', 'FIRST_ARRIVED_AT', 'LAST_ARRIVED_AT', 'LAST_CANCELED_AT', 'LAST_CANCEL_REASON_CD', 'EXCESS_HANDLING_CD', 'EXCESS_HANDLED_AT', 'EXCESS_HANDLED_BY_ADMIN_USER_ID')})
i1 = dict(i0, PICKUP_REQUEST_ITEM_STATUS_CD='IN_PROGRESS', BOOKED_QTY=3, PICKED_UP_QTY=2, ARRIVED_QTY=2, FIRST_ARRIVED_AT=T1, LAST_ARRIVED_AT=T2)
i2 = dict(i1, PICKUP_REQUEST_ITEM_STATUS_CD='COMPLETED', PICKED_UP_QTY=3, NOT_ARRIVED_QTY=1, COURIER_LOST_QTY=1)
i3 = dict(i1, PICKUP_REQUEST_ITEM_STATUS_CD='COMPLETED', PICKED_UP_QTY=3, ARRIVED_QTY=3, EXCESS_ARRIVED_QTY=1, EXCESS_HANDLING_CD='RETURN_TO_CUSTOMER', EXCESS_HANDLED_AT=T2, EXCESS_HANDLED_BY_ADMIN_USER_ID=7)
i4 = dict(i0, PICKUP_REQUEST_ITEM_STATUS_CD='CANCELED', CANCELED_QTY=3, LAST_CANCELED_AT=T1, LAST_CANCEL_REASON_CD='OTHER')

# ---------------------------------------------------------------- 회수 운송장 상품
def rule_line(r):
    bad = []; g = lambda c, ok: ok or bad.append(c)
    bk, ct, lost, np, ob, dmg = (r[c] for c in ('BOOKED_QTY', 'COUNTED_QTY', 'COURIER_LOST_QTY', 'NOT_PACKED_QTY', 'OTHER_BOX_QTY', 'COURIER_DAMAGED_QTY'))
    short = 0 if ct is None else max(0, bk - ct)
    g('접수 1 이상', bk >= 1); g('센 수 0 이상', ct is None or ct >= 0); g('0 이상', min(lost, np, ob, dmg, r['ROW_VER']) >= 0)
    g('세기 짝', same(ct, r['COUNT_METHOD_CD'], r['COUNTED_AT'], r['COUNTED_BY_ADMIN_USER_ID'])); g('박스 분실이면 0', r['COUNT_METHOD_CD'] != 'BOX_LOST' or ct == 0)
    g('원인<=부족', lost + np + ob <= short); g('훼손<=센 수', dmg <= (ct or 0))
    g('차이 확정', same(r['DIFFERENCE_RESOLVED_AT'], r['DIFFERENCE_RESOLVED_BY_ADMIN_USER_ID']) and (n(r['DIFFERENCE_RESOLVED_AT']) or (f(ct) and lost + np + ob == short)))
    la, da = r['LOSS_PICKUP_WAYBILL_ACCIDENT_ID'], r['DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID']
    g('분실 사고', la is None or lost >= 1); g('훼손 사고', da is None or dmg >= 1); g('두 사고 다름', n(la) or n(da) or la != da)
    p = r['PREVIOUS_COUNTED_QTY']; g('정정', same(p, r['COUNT_CORRECTED_AT'], r['COUNT_CORRECTED_BY_ADMIN_USER_ID'], r['COUNT_CORRECTION_REASON_CN']) and (p is None or (f(ct) and p != ct and p >= 0)))
    g('이전 박스', r['PREVIOUS_PICKUP_WAYBILL_ID'] is None or r['PREVIOUS_PICKUP_WAYBILL_ID'] != r['PICKUP_WAYBILL_ID'])
    return bad
LINE = {'PICKUP_WAYBILL_ID': [1], 'PREVIOUS_PICKUP_WAYBILL_ID': [None, 1, 2], 'BOOKED_QTY': [0, 1, 2, 3], 'COUNTED_QTY': [None] + Q, 'COUNT_METHOD_CD': [None, 'BARCODE_SCAN', 'BOX_LOST'], 'COUNTED_AT': AT[:2], 'COUNTED_BY_ADMIN_USER_ID': [None, 7],
        **{c: [-1, 0, 1, 2] for c in ('COURIER_LOST_QTY', 'NOT_PACKED_QTY', 'OTHER_BOX_QTY', 'COURIER_DAMAGED_QTY')}, 'DIFFERENCE_RESOLVED_AT': AT[:2], 'DIFFERENCE_RESOLVED_BY_ADMIN_USER_ID': [None, 7],
        'LOSS_PICKUP_WAYBILL_ACCIDENT_ID': [None, 71, 72], 'DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID': [None, 71, 72], 'PREVIOUS_COUNTED_QTY': [None, -1, 0, 1, 2], 'COUNT_CORRECTED_AT': AT[:2], 'COUNT_CORRECTED_BY_ADMIN_USER_ID': [None, 7], 'COUNT_CORRECTION_REASON_CN': [None, '다시 셈'], 'ROW_VER': [-1, 0]}
l0 = dict({k: None for k in LINE}, PICKUP_WAYBILL_ID=1, BOOKED_QTY=3, COURIER_LOST_QTY=0, NOT_PACKED_QTY=0, OTHER_BOX_QTY=0, COURIER_DAMAGED_QTY=0, ROW_VER=0)
l1 = dict(l0, COUNTED_QTY=1, COUNT_METHOD_CD='BARCODE_SCAN', COUNTED_AT=T1, COUNTED_BY_ADMIN_USER_ID=7)
l2 = dict(l1, COURIER_LOST_QTY=1, NOT_PACKED_QTY=1, COURIER_DAMAGED_QTY=1, DIFFERENCE_RESOLVED_AT=T1, DIFFERENCE_RESOLVED_BY_ADMIN_USER_ID=7, LOSS_PICKUP_WAYBILL_ACCIDENT_ID=71, DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID=72)
l3 = dict(l1, PREVIOUS_COUNTED_QTY=2, COUNT_CORRECTED_AT=T1, COUNT_CORRECTED_BY_ADMIN_USER_ID=7, COUNT_CORRECTION_REASON_CN='다시 셈')

TABLES = [('DLV_WAYBILL_ACCIDENT', rule_accident, ACC, [b0, b1, b2, b3, b4]), ('DLV_PICKUP_WAYBILL_ACCIDENT', rule_accident, ACC, [b0, b1, b2, b3, b4]),
          ('DLV_PICKUP_REQUEST_ITEM', rule_item, ITEM, [i0, i1, i2, i3, i4]), ('DLV_PICKUP_WAYBILL_ITEM', rule_line, LINE, [l0, l1, l2, l3])]

# 목록에 없는 코드 값은 어디서든 거절해야 한다
BADCODE = '없는값'
for _t, _r, dom, _b in TABLES[1:]:
    for c in dom:
        if c.endswith('_CD'): dom[c] = dom[c] + [BADCODE]
def judge(rule, r): return rule(r) + (['코드 값'] if BADCODE in r.values() else [])

def rows(dom, bases):
    seen = set()
    for b in bases:
        for a, c in itertools.combinations_with_replacement(dom, 2):
            for x in dom[a]:
                for y in (dom[c] if c != a else [x]):
                    r = dict(b); r[a] = x; r[c] = y; k = tuple(r[z] for z in dom)
                    if k not in seen: seen.add(k); yield r

def main():
    CKS = load(); fail = 0
    print('CHECK 원본:', SRC)
    for t, rule, dom, bases in TABLES:
        cks = {k: e for k, e in CKS.get(t, {}).items() if not k.endswith('BY_TYPE_CD') and '_EXPECTED_COMPENSATION_METHOD' not in k and '_DETECTION_METHOD' not in k and '_DETECTED_BY_CD' not in k}
        if not cks: print(f'\n== {t}: CHECK를 찾지 못함 (미검증)'); fail += 1; continue
        col = {c: c for c in dom}
        if 'REJECT_REASON' in dom:                       # 확정 이름은 앞의 것 (NS-117). next가 바뀔 때까지 옛 이름도 받는다
            col['REJECT_REASON'] = next(x for x in ('COMPENSATION_REJECTION_REASON_CN', 'COMPENSATION_REJECT_REASON_DESC') if any(x in e for e in cks.values()))
        used = lambda e: set(re.findall(r'\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\b', re.sub(r"'[^']*'", '', e)))
        gen = {'SHORTAGE_QTY': 'CASE WHEN COUNTED_QTY < BOOKED_QTY THEN BOOKED_QTY - COUNTED_QTY WHEN COUNTED_QTY IS NULL THEN NULL ELSE 0 END',
               'EXCESS_QTY': 'CASE WHEN COUNTED_QTY > BOOKED_QTY THEN COUNTED_QTY - BOOKED_QTY WHEN COUNTED_QTY IS NULL THEN NULL ELSE 0 END'}
        skip = {k: used(e) - set(col.values()) - set(gen) - {'LAST_DAY', 'REGEXP_LIKE'} for k, e in cks.items() if used(e) - set(col.values()) - set(gen) - {'LAST_DAY', 'REGEXP_LIKE'}}
        ex = {k: re.sub(r'\bDATE\(', 'date(', e) for k, e in cks.items() if k not in skip}
        d = sqlite3.connect(':memory:'); d.create_function('GREATEST', -1, lambda *v: None if None in v else max(v)); d.create_function('REGEXP_LIKE', 3, lambda x, p, m: None if x is None else int(bool(re.search(p, x)))); d.create_function('LAST_DAY', 1, lambda x: x and '%s-%02d' % (x[:7], __import__('calendar').monthrange(int(x[:4]), int(x[5:7]))[1])); d.create_function('DAYOFMONTH', 1, lambda x: x and int(x[8:10])); d.create_function('DAY', 1, lambda x: x and int(x[8:10])); d.create_function('REGEXP', 2, lambda p, x: None if x is None or p is None else int(bool(re.search(p, x)))); d.create_function('LEAST', -1, lambda *v: None if None in v else min(v))
        cn = list(dom); d.execute('create table t(%s%s)' % (','.join(col[c] for c in cn), ''.join(f', {g} generated always as ({e}) virtual' for g, e in gen.items()) if t == 'DLV_PICKUP_WAYBILL_ITEM' else ''))
        data = list(rows(dom, bases)); d.executemany('insert into t(%s) values(%s)' % (','.join(col[c] for c in cn), ','.join('?' * len(cn))), [[r[c] for c in cn] for r in data])
        names = list(ex); res = d.execute('select %s from t order by rowid' % ','.join('(%s)' % ex[k] for k in names)).fetchall()
        for b in bases: assert not judge(rule, b), ('바른 행이 아님', judge(rule, b))
        diff = []; caught = {k: 0 for k in names}; okn = 0
        for r, v in zip(data, res):
            mine = judge(rule, r); hit = [k for k, x in zip(names, v) if x == 0]          # NULL(모름)은 CHECK를 통과한다
            okn += not mine
            if bool(mine) != bool(hit): diff.append((r, mine, hit, [k for k, x in zip(names, v) if x is None]))
            if len(hit) == 1 and mine: caught[hit[0]] += 1
        print(f'\n== {t}: 행 {len(data):,}개 (통과해야 함 {okn:,}, 거절해야 함 {len(data) - okn:,}), CHECK {len(names)}개, 판정이 다른 행 {len(diff):,}')
        if skip: print('   비교에서 뺀 CHECK:', {k: sorted(v) for k, v in skip.items()})
        groups = {}
        for r, m, h, u in diff: groups.setdefault((tuple(m), tuple(h)), []).append((r, u))
        for (m, h), l in sorted(groups.items(), key=lambda x: -len(x[1]))[:12]:
            r, u = l[0]; b = min(bases, key=lambda b: sum(b[c] != r[c] for c in dom))
            print(f'   {len(l)}행: 23번 {"거절 " + ",".join(m) if m else "통과"} / SQL {"거절 " + ",".join(h) if h else "통과"}   예: ' + ', '.join(f'{c}={r[c]}' for c in dom if r[c] != b[c]) + (f'  [NULL로 빠져나감: {u}]' if m and u else ''))
        miss = [k for k, c in caught.items() if not c]
        print(f'   변이 시험: CHECK를 하나씩 뺄 때 알아채는 것 {len(names) - len(miss)}/{len(names)}' + (f', 못 알아챔: {miss}' if miss else ''))
        fail += len(diff)
        if TSV:
            os.makedirs(TSV, exist_ok=True)
            with open(os.path.join(TSV, t + '.tsv'), 'w', encoding='utf-8') as fp:
                fp.write('\t'.join(cn + ['EXPECTED', 'RULES']) + '\n')
                for r in data: m = judge(rule, r); fp.write('\t'.join(['\\N' if r[c] is None else str(r[c]) for c in cn] + ['REJECT' if m else 'ACCEPT', ','.join(m)]) + '\n')
    print('\n결과:', '모두 같음' if not fail else '다른 곳이 있음'); return bool(fail)
if __name__ == '__main__': sys.exit(main())
