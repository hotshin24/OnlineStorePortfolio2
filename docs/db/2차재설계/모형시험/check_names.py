# 확정·초안 문서의 표와 글에 나오는 테이블·컬럼 이름이 설계 원본이나 새 칸 목록에 있는지, 새 칸 이름이 명명 기준(00_conventions.md 3장)에 맞는지 찾는다.
# 사용: python3 docs/db/2차재설계/모형시험/check_names.py
import io, contextlib, os, re, collections
with contextlib.redirect_stdout(io.StringIO()):
    import check_drafts as C
D = C.D
TB = set(C.T); COL = collections.defaultdict(set)
for f in ('common', 'ntf', 'dsp', 'rvw', 'stat', 'sou', 'aidb'):
    for t in C.M._load(f).T: C.T[t['t']] = dict(ko=t['ko'], biz=C.M.biz_cols(t), com=[]); TB.add(t['t'])
for t, d in C.T.items():
    for c in [x[0] for x in d['biz']] + d['com']: COL[c].add(t)
DOC = ['확정설계_마케팅전시.md', '확정설계_배송.md', '확정설계_회원.md', '초안_회원.md', '초안_재고.md', '초안_결제.md', '초안_주문_사은품품목.md']
new = {}; txt = {}
for f in DOC:
    s = txt[f] = open(os.path.join(D, f), encoding='utf-8').read()
    for r in C.rows(s):
        if r[0] not in COL: new.setdefault(r[0], (f, r[1], r[2]))
pre = ('MBR_', 'PRD_', 'ORD_', 'PAY_', 'INV_', 'DLV_', 'SYS_', 'PRM_', 'CLM_', 'SCM_')
print('== 원본에 없는 테이블 이름')
for f in DOC:
    for x, n in collections.Counter(re.findall(r'`((?:%s)[A-Z0-9_]+)`' % '|'.join(pre), txt[f])).items():
        if x not in TB: print(' ', f, x, n)
print('== FK 대상이 없는 것')
for f in DOC:
    for l in txt[f].split('\n'):
        for x in re.findall(r'FK\s*→\s*`([A-Z0-9_]+)`', l):
            if x not in TB: print(' ', f, x, '|', l[:110])
print('== 글에만 나오는 모르는 이름 (표에도 원본에도 없음)')
for f in DOC:
    for x, n in collections.Counter(re.findall(r'`([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)`', txt[f])).items():
        if x.endswith(C.SUF) and x not in COL and x not in new and x not in TB: print(' ', f, x, n)
BADW = {'DAY(기간 말고 기한)': r'^$', 'CHECKED': r'_CHECKED_', 'SHIPPING': r'SHIPPING', 'ACCUMULAT': r'ACCUMULAT', 'RETRACT': r'RETRACT', 'COMPARE': r'COMPARE(_|$)', 'CARRIER': r'(?<!MOBILE_)CARRIER',
        'RESHIP': r'RESHIP(_|$)', 'INVOICE(운송장)': r'INVOICE', 'MTD·AVG 약어': r'(^|_)(MTD|AVG|CNTR|PREV|EVAL|CALC|ALLOC|AUTH|BG|CS|RECON|PCT)(_|$)', 'FAIL': r'(^|_)FAIL(_|$)', '사유_DESC': r'REASON_DESC$',
        '역할ADMIN': r'(?<!_BY)(?<!RESPONSIBLE)(?<!OWNER)(?<!TARGET)_ADMIN_USER_ID$', 'REVOKE_REASON': r'(REVOKE|SUSPEND)_REASON', '단위 없는 크기': r'(SIZE|WIDTH|HEIGHT|WEIGHT)_VAL$', '밀리초_CNT': r'MILLISECOND_CNT$', '시각 WITHDRAW': r'WITHDRAW'}
print('== 새 칸 이름 중 명명 기준에서 볼 것 (새 칸 %d개)' % len(new))
for k, p in BADW.items():
    for x, v in sorted(new.items()):
        if re.search(p, x): print(f'  [{k}] {x} | {v[1]} | {v[0]}')
print('== 57개 테이블에 원래 있던 칸 중 명명 기준에서 볼 것')
import json
plan = [w[0] for w in C.WANT] + [t for t in C.T if t.startswith('PRM_') and any(t in txt[f] for f in DOC[:1])] + [t for t in C.T if t.startswith('DLV_') and t in txt[DOC[1]]] + ['MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT', 'MBR_SANCTION']
P1 = {t['t'] for _p, _f, _m, ts in C.M.load_all() for t in ts}
for k, p in BADW.items():
    for t in dict.fromkeys(plan):
        if t in P1 and t not in ('MBR_SAVED_PAYMENT_METHOD', 'PAY_CASH_RECEIPT', 'PAY_PAYMENT_SUPPLEMENT'): continue
        for c in C.T[t]['biz']:
            if re.search(p, c[0]): print(f'  [{k}] {t}.{c[0]} | {c[1]}' + (' (1차)' if t in P1 else ''))
