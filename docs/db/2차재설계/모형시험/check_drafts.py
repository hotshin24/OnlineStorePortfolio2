# 초안 30개를 설계 원본(tools/pdfgen/*/data.py)에 적용해 컬럼 수, 이름, 타입, 참조 대상을 대조한다.
# 사용: python3 docs/db/2차재설계/모형시험/check_drafts.py   (DB·네트워크 필요 없음)
# 고치지 않는다. 다른 점을 찍기만 한다. 판단은 ../검증기록_2026-12-24.md
import os, re, sys
H = os.path.dirname(os.path.abspath(__file__)); D = os.path.dirname(H)
R = os.path.dirname(os.path.dirname(os.path.dirname(D)))
sys.path.insert(0, os.path.join(R, 'tools/pdfgen/ddl')); sys.path.insert(0, os.path.join(R, 'tools/pdfgen/util'))
import model as M

SYS = [c[0] for c in M.SYS]; DEL = [c[0] for c in M.DEL]; PII = [c[0] for c in M.PII]
T = {}
for f in ('cols', 'prd', 'ord', 'pay', 'inv', 'dlv', 'adm', 'sys', 'bat', 'clm', 'cs', 'prm', 'wms', 'stl'):
    for t in M._load(f).T:
        T[t['t']] = dict(ko=t['ko'], biz=[c for c in M.biz_cols(t)],
                         com=(PII if t.get('pii') else []) + SYS + (DEL if t.get('ldel') else []))

# (테이블, 초안에 적힌 전, 후, 빼는 칸)
WANT = [
 ('MBR_ACCOUNT_MERGE_HIST', 16, 35, []), ('MBR_SAVED_PAYMENT_METHOD', 18, 34, []), ('MBR_PROFILE_IMAGE', 17, 36, []),
 ('MBR_LEGAL_GUARDIAN_CONSENT', 21, 26, []), ('MBR_MEMBER_ELIGIBILITY', 34, 38, []),
 ('MBR_MEMBER_SETTING', 37, 38, ['CONSECUTIVE_PAYMENT_FAIL_CNT', 'LAST_PAYMENT_FAILED_AT']),
 ('INV_STOCK_HOLD', 34, 34, []), ('INV_SAFETY_STOCK_HIST', 41, 40, ['AVAILABLE_QTY_AT_CHANGE']), ('INV_STOCK_SNAPSHOT', 24, 24, []),
 ('INV_MONTHLY_CLOSING', 26, 26, []), ('INV_FREEBIE_STOCK', 28, 29, []), ('INV_FREEBIE_LEDGER', 26, 27, []),
 ('INV_FREEBIE_MONTHLY_SNAPSHOT', 15, 23, None),   # 나누는 3칸은 원본에서 찾음
 ('PAY_POINT_LEDGER', 26, 30, []), ('PAY_DEPOSIT_LEDGER', 23, 27, []), ('PAY_DEPOSIT_WITHDRAWAL_REQUEST', 33, 35, []),
 ('PAY_CASH_RECEIPT', 36, 37, []), ('PAY_TAX_INVOICE', 36, 37, []), ('PAY_CHARGEBACK', 20, 23, []), ('PAY_PG_API_LOG', 24, 24, []),
 ('PAY_RECONCILIATION_RUN', 23, 24, []), ('PAY_RECONCILIATION_MISMATCH', 23, 26, []), ('PAY_PG_INCIDENT', 31, 32, []),
 ('PAY_PG_METRIC_5MIN', 16, 21, ['AVERAGE_ELAPSED_MILLISECOND_CNT']), ('PAY_PAYMENT_SUPPLEMENT', 38, 38, []),
 ('ORD_CART', 25, 25, []), ('ORD_GUEST_ORDER_DETAIL', 26, 25, ['MEMBER_LINK_METHOD_CD']), ('ORD_ORDER_SUPPLEMENT', 34, 34, []),
 ('ORD_GUEST_LOOKUP_ATTEMPT_LOG', 30, 30, []), ('SCM_FREEBIE_ITEM', 23, 27, [])]
assert len(WANT) == 30, len(WANT)

def rows(text):
    """머리 줄에 '물리명'이 있는 표의 (물리명, 논리명, 타입, NULL, 제약, 구분)"""
    out, head = [], None
    for l in text.split('\n'):
        if not l.startswith('|'): head = None; continue
        c = [x.strip() for x in l.strip().strip('|').split('|')]
        if '물리명' in c: head = c; continue
        if not head or set(l) <= set('|-: '): continue
        d = dict(zip(head, c)); n = re.findall(r'`([A-Z][A-Z0-9_]+)`', d['물리명'])
        for x in n: out.append((x, d.get('한글 논리명', ''), d.get('타입', ''), d.get('NULL', ''), d.get('제약', ''), d.get('구분', '')))
    return out

SEC = {}
for f in ('초안_회원.md', '초안_재고.md', '초안_결제.md', '초안_주문_사은품품목.md'):
    s = open(os.path.join(D, f), encoding='utf-8').read()
    for p in re.split(r'\n## ', s)[1:]: SEC[(f, p.split('\n')[0])] = p
def sec(t):
    for (f, h), p in SEC.items():
        if f'`{t}`' in h: return p
    # 제목에 테이블 이름이 없는 짝 절
    two = {'PAY_POINT_LEDGER': '3. 원장 2개', 'PAY_DEPOSIT_LEDGER': '3. 원장 2개', 'PAY_CASH_RECEIPT': '5. 발급 2개', 'PAY_TAX_INVOICE': '5. 발급 2개',
           'PAY_RECONCILIATION_RUN': '8. 대사 2개', 'PAY_RECONCILIATION_MISMATCH': '8. 대사 2개'}
    for (f, h), p in SEC.items():
        if f == '초안_결제.md' and h.startswith(two.get(t, '없음')):
            if t.endswith('_RUN'): return p.split('불일치:')[0]
            if t.endswith('_MISMATCH'): return p.split('불일치:')[1]
            return p
    return ''

SUF = ('_ID', '_NO', '_CD', '_NM', '_YN', '_AMT', '_QTY', '_CNT', '_RT', '_AT', '_DT', '_CN', '_URL', '_ENC', '_HASH', '_SN', '_VAL', '_VER', '_YM', '_JSON', '_IP', '_DESC', '_ADDR', '_BY')
TYP = {'_ID': 'BIGINT', '_AT': 'DATETIME(6)', '_DT': 'DATE', '_YN': 'CHAR(1)', '_QTY': 'INT', '_CNT': ('INT', 'BIGINT'), '_AMT': 'DECIMAL', '_JSON': 'JSON', '_HASH': 'BINARY(32)', '_ENC': 'VARBINARY', '_CD': 'VARCHAR', '_CN': ('VARCHAR', 'TEXT')}
bad = 0
def say(t, m):
    global bad; bad += 1; print(f'  [{t}] {m}')
tb = ta = 0
for t, b, a, drop in WANT:
    if t not in T: say(t, '설계 원본에 없음'); continue
    biz = [c[0] for c in T[t]['biz']]; com = T[t]['com']; n0 = len(biz) + len(com)
    rs = rows(sec(t)); names = [r[0] for r in rs]
    full = any('유지' in r[5] for r in rs)
    if full:
        gone = [c for c in biz + com if c not in names]; new = [x for x in names if x not in biz + com]; after = names
        if gone: say(t, f'원본에 있는데 최종 목록에 없음: {gone}')
        for r in rs:
            if '추가' in r[5] and r[0] in biz: say(t, f'추가라고 적었으나 이미 있음: {r[0]}')
            if '추가' not in r[5] and r[0] in new: say(t, f'유지·변경이라고 적었으나 원본에 없음: {r[0]}')
    else:
        if drop is None: drop = [c for c in biz if c.startswith('MONTH') and c != 'MONTH_OUTBOUND_QTY'] ; print(f'  ({t} 나누는 칸: {drop})')
        for c in drop:
            if c not in biz: say(t, f'빼려는 칸이 원본에 없음: {c}')
        for x in names:
            if x in biz + com: say(t, f'더하려는 칸이 이미 있음: {x}')
        new = names; after = [c for c in biz + com if c not in drop] + names
    if len(after) != len(set(after)): say(t, '이름 중복')
    if n0 != b: say(t, f'전 {b} 라고 적었으나 원본 {n0}')
    if len(after) != a: say(t, f'후 {a} 라고 적었으나 계산 {len(after)}')
    if not 20 <= len(after) <= 40: say(t, f'20~40 밖: {len(after)}')
    tb += n0; ta += len(after)
    old = {c[0]: c for c in T[t]['biz']}
    for r in rs:
        x, ko, ty, nul, ck, _ = r
        if x in com: continue
        s = next((s for s in SUF if x.endswith(s)), None)
        if not s: say(t, f'분류어 없음: {x}')
        elif ty and s in TYP and not ty.startswith(TYP[s]): say(t, f'타입: {x} {ty}')
        if x in old and ty:
            o = old[x]
            if o[3].replace(' BIN', '') != ty.replace(' AUTO_INCREMENT', '').replace(' BIN', ''): say(t, f'원본과 타입 다름: {x} 원본 {o[3]} / 초안 {ty}')
            if o[4] != nul and 'NULL' not in r[5]: say(t, f'원본과 NULL 다름: {x} 원본 {o[4]} / 초안 {nul} ({r[5]})')
        if len(x) > 64: say(t, f'64자 넘음: {x}')
print(f'30개 합계: {tb} -> {ta}, 다른 점 {bad}')
