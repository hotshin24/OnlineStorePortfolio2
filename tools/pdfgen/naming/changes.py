#!/usr/bin/env python3
"""1차 명명 통합 변경 목록 생성기 (명명 NS-113).

사용: python3 tools/pdfgen/naming/changes.py <출력 폴더>   (저장소: docs/db/naming)

입력은 두 가지뿐이다.
  1. 명명규칙 결정 기록 tools/pdfgen/naming/build.py 의 표 (NS-27~NS-113). 승인의 유일한 근거다.
  2. 기준 커밋 BASE 의 db/migration V1~V12(테이블·제약)와 V18 이후(공통코드 시드). git show 로만 읽는다 (작업 폴더는 읽지 않음).
기존 86개 테이블 범위는 SCOPE86_REF(이전 기준) 에 있던 테이블·코드 ID 로 정하고, 값은 모두 BASE 에서 읽는다.
신규 5개 테이블(클레임 4·회원 배송지 1)은 BASE 에서 같은 방식으로 읽어 연계 적용·제외 목록에만 넣는다.

출력: approved_changes.json (원본), approved_changes.tsv·pending_changes.tsv (JSON에서 변환), README.md.
목록 파일은 손으로 고치지 않는다. 결정 기록을 고친 뒤 다시 만든다.
한 행 = 한 변경 대상(칸, 제약·인덱스, 공통코드 그룹·값, 사용 컬럼 매핑). 같은 대상의 물리명·논리명·길이 등은 한 행의 '변경 속성' 목록에 모은다.
"""
import importlib.util, json, re, subprocess, sys, os, csv, collections, glob

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..'))
BASE = '278b6957'  # 통합 기준 커밋 (2026-12-21 확정, 기능·스키마 기준)
SCOPE86_REF = '249641e9'  # 기존 86개 테이블 범위를 정한 이전 기준 (범위 판정에만 씀)
NEW_T_EXPECT = ['CLM_CLAIM', 'CLM_CLAIM_ITEM', 'CLM_CLAIM_SETTLEMENT', 'CLM_CLAIM_STATUS_HIST', 'MBR_DELIVERY_ADDRESS']
sys.path.insert(0, os.path.join(ROOT, 'tools', 'pdfgen', 'util'))
import mysql  # noqa: E402  정렬 규칙·약어 사전 (읽기만 한다)

spec = importlib.util.spec_from_file_location('nb', os.path.join(ROOT, 'tools', 'pdfgen', 'naming', 'build.py'))
nb = importlib.util.module_from_spec(spec); spec.loader.exec_module(nb)
DN = {'MBR': '회원', 'PRD': '상품', 'ORD': '주문', 'PAY': '결제', 'INV': '재고', 'DLV': '배송', 'SCM': '공급·정산', 'SYS': '운영 기반', 'CLM': '고객 지원'}
dn = lambda t: DN.get(t[:3], '')
unq = lambda s: str(s).strip().strip('`')


def git(path, ref=BASE):
    return subprocess.run(['git', '-C', ROOT, 'show', f'{ref}:{path}'], capture_output=True, text=True, check=True).stdout


def vfiles(ref, lo, hi):
    names = subprocess.run(['git', '-C', ROOT, 'ls-tree', '--name-only', ref, 'db/migration/'], capture_output=True, text=True, check=True).stdout.split()
    return sorted((f for f in names if re.search(r'/V(\d+)__', f) and lo <= int(re.search(r'/V(\d+)__', f).group(1)) <= hi),
                  key=lambda f: int(re.search(r'/V(\d+)__', f).group(1)))


def schema(texts):
    T, CON, IDX = {}, [], []
    for s in texts:
        for m in re.finditer(r'CREATE TABLE (\w+) \((.*?)\n\)([^;]*);', s, re.S):
            t = m.group(1); cols = {}; T[t] = {'cols': cols}
            cm = re.search(r"COMMENT\s*=\s*'([^|']*)", m.group(3)); T[t]['logical'] = cm.group(1).strip() if cm else ''
            for line in m.group(2).split('\n'):
                line = line.strip().rstrip(',')
                if not line: continue
                mc = re.match(r'CONSTRAINT (\w+) (PRIMARY KEY|UNIQUE|FOREIGN KEY|CHECK)\s*(.*)', line)
                if mc: CON.append({'t': t, 'name': mc.group(1), 'kind': mc.group(2), 'body': mc.group(3)}); continue
                mi = re.match(r'(UNIQUE INDEX|INDEX|UNIQUE KEY|KEY) (\w+) (.*)', line)
                if mi: IDX.append({'t': t, 'name': mi.group(2), 'kind': mi.group(1), 'body': mi.group(3)}); continue
                mcol = re.match(r'(\w+) (\w+(?:\([^)]*\))?)(.*)', line)
                if mcol:
                    cmt = re.search(r"COMMENT '((?:[^']|'')*)'", mcol.group(3))
                    cols[mcol.group(1)] = {'type': mcol.group(2), 'bin': 'utf8mb4_bin' in mcol.group(3),
                                           'logical': cmt.group(1).split(' | ')[0].replace("''", "'") if cmt else ''}
        for m in re.finditer(r'ALTER TABLE (\w+) ADD CONSTRAINT (\w+) (FOREIGN KEY|UNIQUE|CHECK)\s*([^;]*);', s):
            CON.append({'t': m.group(1), 'name': m.group(2), 'kind': m.group(3), 'body': m.group(4)})
        for m in re.finditer(r'CREATE (UNIQUE )?INDEX (\w+) ON (\w+) ([^;]*);', s):
            IDX.append({'t': m.group(3), 'name': m.group(2), 'kind': (m.group(1) or '') + 'INDEX', 'body': m.group(4)})
    return T, CON, IDX


def tuples(body):
    out, i, n = [], 0, len(body)
    while i < n:
        if body[i] != '(': i += 1; continue
        vals, cur, i, inq, isstr = [], '', i + 1, False, False
        while True:
            c = body[i]
            if inq:
                if c == "'" and i + 1 < n and body[i + 1] == "'": cur += "'"; i += 2; continue
                if c == "'": inq = False; i += 1; continue
                cur += c; i += 1; continue
            if c == "'": inq = True; isstr = True; cur = ''; i += 1; continue
            if c in ',)':
                v = cur if isstr else cur.strip(); vals.append(None if (not isstr and v == 'NULL') else v)
                cur, isstr = '', False; i += 1
                if c == ')': break
                continue
            cur += c; i += 1
        out.append(vals)
    return out


def seed(texts):
    res = {'SYS_CODE_GROUP': [], 'SYS_CODE': [], 'SYS_CODE_GROUP_COLUMN': []}
    for s in texts:
        for m in re.finditer(r'INSERT INTO (SYS_CODE_GROUP_COLUMN|SYS_CODE_GROUP|SYS_CODE) \(([^)]*)\) VALUES\n(.*?);\n', s, re.S):
            cols = [c.strip() for c in m.group(2).split(',')]
            res[m.group(1)] += [dict(zip(cols, v)) for v in tuples(m.group(3))]
    return res


# ---------------------------------------------------------------- 기준 스키마
TA, CONA, IDXA = schema([git(f) for f in vfiles(BASE, 1, 12)])          # 기준 커밋 전체 (91개)
T86 = set(schema([git(f, SCOPE86_REF) for f in vfiles(SCOPE86_REF, 1, 12)])[0])
NEW_T = sorted(set(TA) - T86); assert NEW_T == NEW_T_EXPECT and T86 <= set(TA), NEW_T
refd = lambda x: (re.search(r'REFERENCES (\w+)', x['body']) or [None, None])[1]
T = {t: TA[t] for t in TA if t in T86}
CON = [x for x in CONA if x['t'] in T and refd(x) not in NEW_T]               # 기존 테이블이 신규 테이블을 가리키는 FK는 연계 범위
IDX = [x for x in IDXA if x['t'] in T]
SDA = seed([git(f) for f in vfiles(BASE, 18, 99)])                        # 기준 커밋 공통코드 시드 전체 (V18 이후)
SD86 = seed([git(f, SCOPE86_REF) for f in vfiles(SCOPE86_REF, 18, 25)])  # 범위 판정용 ID 목록만 쓴다
OLD_IDS = {int(c['CODE_ID']) for c in SD86['SYS_CODE']}; OLD_GIDS = {int(g['CODE_GROUP_ID']) for g in SD86['SYS_CODE_GROUP']}
SD = {'SYS_CODE_GROUP': [g for g in SDA['SYS_CODE_GROUP'] if int(g['CODE_GROUP_ID']) in OLD_GIDS],
      'SYS_CODE': [c for c in SDA['SYS_CODE'] if int(c['CODE_ID']) in OLD_IDS],
      'SYS_CODE_GROUP_COLUMN': [r for r in SDA['SYS_CODE_GROUP_COLUMN'] if r['TABLE_NM'] in T]}
G = {int(g['CODE_GROUP_ID']): g for g in SD['SYS_CODE_GROUP']}
GC = {g['CODE_GROUP_CD']: int(g['CODE_GROUP_ID']) for g in SD['SYS_CODE_GROUP']}
C = {int(c['CODE_ID']): c for c in SD['SYS_CODE']}
assert (len(T), sum(len(x['cols']) for x in T.values()), len(G), len(C), len(SD['SYS_CODE_GROUP_COLUMN'])) == (86, 2628, 284, 1826, 532)

# ---------------------------------------------------------------- 결정 기록에서 이름 지도
tab, tabdec, tabko = {}, {}, {}
for no, dom, q, a, extra, rows in nb.NAMES:
    for cur, fin, ko, judge in rows:
        assert cur in T, cur
        tab[cur] = fin; tabdec[cur] = no; tabko[cur] = ko
inv_tab = {v: k for k, v in tab.items()}
cur_t = lambda t: t if t in T else inv_tab[t]
col = {}  # (지금 테이블, 지금 컬럼) -> (확정 컬럼, 결정, 결정에 적힌 한글명)
for x in nb.COLS:
    for r in x[7]:
        t = cur_t(r[0]); assert r[1] in T[t]['cols'], (x[0], r)
        assert (t, r[1]) not in col, ('물리명 결정 중복', t, r[1]); col[(t, r[1])] = (r[2], x[0], r[3])
rev = {(t, v[0]): c for (t, c), v in col.items()}
logi = {}  # (지금 테이블, 지금 컬럼) -> [(결정, 지금 한글명, 확정 한글명)] 결정 순서대로
for no, dom, f, rows, keep in nb.LOGICAL:
    if no in nb.LOGICAL_REVIEW: continue  # 확정 검토 대상은 근거가 아님 (NS-57 -> NS-110)
    for r in rows:
        t = cur_t(r[0]); c = rev.get((t, r[1]), r[1]); assert c in T[t]['cols'], (no, r)
        assert r[2] == T[t]['cols'][c]['logical'], ('지금 한글명이 DDL과 다름', no, r)
        logi.setdefault((t, c), []).append((no, r[2], r[3]))
COMMON = {unq(r[0]): (r[1], 'NS-93') for r in next(x for x in nb.RULES if x[0] == 'NS-93')[2] if r[0].startswith('`')}
CC = {'PII_RETENTION_REASON_CD', 'PII_RETENTION_BASE_DT', 'PII_RETENTION_END_DT', 'PII_PURGED_AT', 'CREATED_BY_TYPE_CD', 'CREATED_BY', 'CREATED_AT',
      'UPDATED_BY_TYPE_CD', 'UPDATED_BY', 'UPDATED_AT', 'DELETED_BY_TYPE_CD', 'DELETED_BY', 'DELETED_AT'}
# 길이 (NS-100 13개, NS-76 2개). 표의 값은 결정 기록과 같고 지금 타입을 확인한다
LENGTH = [(t, 'PII_RETENTION_REASON_CD', 30, 40, 'NS-100') for t in ('PAY_PAYMENT', 'PAY_PAYMENT_CANCEL', 'PAY_CASH_RECEIPT', 'DLV_SHIPMENT', 'SYS_ADMIN_USER', 'SYS_PII_ARCHIVE', 'MBR_MEMBER', 'ORD_ORDER_DETAIL', 'ORD_ORDER_RECORD')] + [
    ('MBR_SAVED_PAYMENT_METHOD', 'CARD_COMPANY_CD', 10, 20, 'NS-100'), ('PAY_PAYMENT', 'PAYMENT_FAILURE_REASON_CD', 30, 40, 'NS-100'),
    ('PAY_PAYMENT', 'RESULT_CONFIRM_ROUTE_CD', 20, 30, 'NS-100'), ('PAY_PAYMENT', 'ABNORMAL_PREV_CONFIRM_ROUTE_CD', 20, 30, 'NS-100'),
    ('INV_STOCK_EXCEPTION', 'STOCK_EXCEPTION_TYPE_CD', 30, 40, 'NS-76'), ('INV_RECONCILIATION_RUN', 'RECONCILIATION_TYPE_CD', 30, 40, 'NS-76')]
for t, c, a, b, _ in LENGTH: assert T[t]['cols'][c]['type'] == f'VARCHAR({a})', (t, c)
# 승인된 제약·인덱스 전용 약어 (NS-31 SDCH_ID, NS-56 SDCT·CV, NS-60 ACB_OISH_ID, NS-69 MCR·SOURCE_SRI, NS-85 SDC_BY·CRQC_BY). util/mysql.py 에는 실제 반영 때 더한다
PHRASE = {}
for n, t_, rs, u, e in nb.RULES:
    if '약어' in t_:  # NS-56, NS-60, NS-69, NS-85
        for r in rs:
            if '_' in unq(r[1]): PHRASE[unq(r[1])] = unq(r[0])
for k in nb.KEYS:
    if k[0] == 'NS-31':
        for full, _, ab, _ in k[6]:
            if full == 'STYLE_DISPLAY_CONTENT_HIST_ID': PHRASE[full] = ab
EXPLICIT = {'CK_SCM_WAREHOUSE_CARRIER_CUSTOMER': ('CK_SCM_WAREHOUSE_COURIER_CUSTOMER', 'NS-81'),
            'CK_SYS_EXTERNAL_VENDOR_USE_STOP_REASON': ('CK_SYS_EXTERNAL_VENDOR_STOP_REASON', 'NS-90'),
            'UK_SYS_NOTIFICATION_TEMPLATE_TYPE_CHANNEL_VERSION_NO': ('UK_SYS_NOTIFICATION_TEMPLATE_TYPE_CHANNEL_VER', 'NS-90')}


def short(full, table):
    if len(full) <= 64: return full, ''
    try: return mysql.short_name(full, table), '기존 약어 사전'
    except AssertionError: pass
    pre, part = full[:3], full[3 + len(table) + 1:]
    for k, v in sorted(PHRASE.items(), key=lambda kv: -len(kv[0])): part = re.sub(rf'(^|_){k}(?=_|$)', rf'\g<1>{v}', part)
    s = pre + table + '_' + part
    if len(s) > 64: s = pre + table + '_' + '_'.join(mysql.ABBR.get(w, w) for w in part.split('_'))
    if len(s) > 64:
        for k, v in mysql.ABBR_PHRASE.items(): part = re.sub(rf'(^|_){k}(?=_|$)', rf'\g<1>{v}', part)
        s = pre + table + '_' + '_'.join(mysql.ABBR.get(w, w) for w in part.split('_'))
    assert len(s) <= 64, (full, s)
    return s, '승인된 약어 (NS-31·NS-56·NS-60·NS-69·NS-85)'


RPHRASE = {v: k for k, v in mysql.ABBR_PHRASE.items()}
RWORD = {v: k for k, v in mysql.ABBR.items()}


def expand(rest):
    """약어로 줄인 이름 뒤쪽을 원래 단어로 되돌린다 (구 약어 먼저, 그다음 단어 약어)."""
    for v, k in sorted(RPHRASE.items(), key=lambda kv: -len(kv[0])): rest = re.sub(rf'(?<=_){v}(?=_|$)', k, rest)
    return '_'.join(RWORD.get(w, w) for w in rest.split('_'))


def derive(t, name, body=''):
    """제약·인덱스 확정 이름. 테이블·컬럼 결정을 따르고 64자를 넘으면 약어로 줄인다."""
    if name in EXPLICIT: return EXPLICIT[name][0], EXPLICIT[name][1]
    ft = tab.get(t, t); pfx = name[:3]
    if not name[3:].startswith(t + '_') and name[3:] != t: return name, ''
    rest = name[3 + len(t):]
    exp = expand(rest)
    if exp != rest and len(pfx + t + exp) > 64:
        try:
            if mysql.short_name(pfx + t + exp, t) == name: rest = exp  # 지금 이름이 약어로 줄인 이름
        except AssertionError: pass
    ren = sorted(((c, v[0]) for (tt, c), v in col.items() if tt == t), key=lambda x: -len(x[0]))
    new = rest
    if ren:
        rx = re.compile(r'(?<=_)(' + '|'.join(re.escape(c) for c, _ in ren) + r')(?=_|$)')
        mp = dict(ren); new = rx.sub(lambda m: mp[m.group(1)], rest)
    if ft == t and new == rest: return name, ''
    return short(pfx + ft + new, ft)


# ---------------------------------------------------------------- 공통코드 결정
grp, val = {}, {}
def gadd(gid, field, v, no): d = grp.setdefault(int(gid), {'cd': None, 'ko': None, 'dec': [], 'attr': []}); d[field] = v; d['dec'].append(no)
def vadd(cid, field, v, no): d = val.setdefault(int(cid), {'cd': None, 'ko': None, 'desc': None, 'dec': [], 'attr': [], 'over': ''}); d[field] = v; d['dec'].append(no)
def vfind(gcd, code):
    r = [i for i, c in C.items() if c['CODE_CD'] == code and (gcd is None or gcd in c['CODE_GROUP_CD'])]
    assert len(r) == 1, (gcd, code, r); return r[0]
for src in (nb._C96, nb._B96, nb._E96):
    for r in src: gadd(r[0], 'cd', unq(r[2]), 'NS-96')
for no, t_, u, parts, cond in nb.DESIGN:
    for sub, hd, w, rs in parts:
        if no in ('NS-71', 'NS-76', 'NS-86', 'NS-90') and re.search(r'^공통코드 그룹 이름 \d+개', sub):
            for r in rs: gadd(r[0], 'cd', unq(r[2]), no)
        elif no == 'NS-71' and re.search(r'^공통코드 값 \d+개', sub):
            for r in rs: vadd(r[1], 'cd', unq(r[3]), no)
        elif no == 'NS-76' and re.search(r'^공통코드 값 \d+개', sub):
            for r in rs: vadd(vfind(re.search(r'`(\w+)`', r[0]).group(1), unq(r[1])), 'cd', unq(r[2]), no)
        elif no in ('NS-86', 'NS-90') and re.search(r'^공통코드 값', sub):
            for r in rs:
                for i in re.findall(r'\d{6}', r[2]): vadd(i, 'cd', unq(r[1]), no)
# NS-53 그룹·값 (NS-53 컬럼 결정 본문 표, build.py "함께 바꿀 코드 그룹·값")
NS53_TXT = next(x for x in nb.COLS if x[0] == 'NS-53')
for a, b in [('PRE_LAUNCH_DROP_REASON', 'PRE_LAUNCH_CANCEL_REASON'), ('PRICE_WITHDRAWAL_REASON', 'PRICE_REVOCATION_REASON'), ('PREORDER_SUSPEND_REASON', 'PREORDER_SUSPENSION_REASON'),
             ('WITHDRAWAL_RESTRICTION', 'CONSUMER_WITHDRAWAL_RESTRICTION'), ('DISPLAY_CONTENT_TYPE', 'STYLE_DISPLAY_CONTENT_TYPE'), ('SALE_SUSPEND_REASON', 'SALE_SUSPENSION_REASON'),
             ('PRICE_END_CHANGE_TYPE', 'PRICE_APPLY_END_CHANGE_TYPE'), ('PRICE_END_CHANGE_REASON', 'PRICE_APPLY_END_CHANGE_REASON'), ('PRICE_END_CHANGE_STATUS', 'PRICE_APPLY_END_CHANGE_STATUS'),
             ('PRICE_END_CHANGE_FAILURE_REASON', 'PRICE_APPLY_END_CHANGE_FAILURE_REASON')]:
    gadd(GC[a], 'cd', b, 'NS-53')
for g, code, fin, no in [('STYLE_STAGE', 'DROPPED', 'PRE_LAUNCH_CANCELED', 'NS-53'), ('PRICE_END_CHANGE_STATUS', 'WITHDRAWN', 'REVOKED', 'NS-53'),
                         ('PRICE_WITHDRAWAL_REASON', 'DISCOUNT_BASIS_AUTO_WITHDRAWN', 'DISCOUNT_BASIS_AUTO_REVOKED', 'NS-53'), ('DISPLAY_CONTENT_TYPE', 'WITHDRAWAL_NOTICE', 'CONSUMER_WITHDRAWAL_NOTICE', 'NS-53'),
                         ('MEDIA_USAGE_STOP_REASON', 'RIGHTS_WITHDRAWN', 'RIGHTS_REVOKED', 'NS-53'), ('EXTERNAL_AUTHENTICATION_TYPE', 'SOCIAL_LOGIN_EVENT', 'SOCIAL_ACCOUNT_EVENT', 'NS-50'),
                         (None, 'RETRACT', 'REVOKE', 'NS-61')]:
    vadd(vfind(g, code), 'cd', fin, no)
for r in nb._V97: vadd(r[1], 'cd', unq(r[3]), 'NS-97')
assert val[102227]['cd'] == 'CANCELED'; vadd(102227, 'cd', 'ABORTED', 'NS-97'); val[102227]['over'] = 'NS-76 CANCELED'  # NS-97 본문: 102227은 ABORTED로 다시 정함
for r in nb._K98: gadd(r[0], 'ko', r[3], 'NS-98')
for r in nb._W98: vadd(r[0], 'ko', r[3], 'NS-98')
for r in nb._K104: vadd(r[1], 'cd', unq(r[3]), 'NS-104')
for r in nb._N105: vadd(r[1], 'ko', r[4], 'NS-105')
for r in nb._D106: vadd(r[1], 'desc', r[3], 'NS-106')
grp.setdefault(1289, {'cd': None, 'ko': None, 'dec': [], 'attr': []}); grp[1289]['owner'] = 'SYS'; grp[1289]['dec'].append('NS-101')
CHECK_FLAG = {('SYS_PII_ACCESS_LOG_SUBJECT', 'SUBJECT_TYPE_CD'), ('DLV_SHIPMENT_REQUEST_ITEM', 'TARGET_TYPE_CD'), ('DLV_SHIPMENT_REQUEST_ITEM', 'RESHIP_BASIS_CD'),
              ('DLV_WAYBILL_ITEM', 'SHORTAGE_CAUSE_CD'), ('DLV_WAYBILL_ITEM', 'DAMAGE_CAUSE_CD')}  # NS-101 ③

# ---------------------------------------------------------------- 항목 만들기
F = ['키', '대상 종류', '소속 도메인', '적용 차수', '현재 테이블명', '확정 테이블명', '현재 컬럼명', '확정 컬럼명', '현재 논리명', '확정 논리명',
     '그룹 ID', '코드 ID', '현재 코드값', '확정 코드값', '현재 타입', '확정 타입', '보존할 정렬', '현재 제약 이름', '확정 제약 이름', '제약 식 변경',
     '현재 참조 문자열', '확정 참조 문자열', '변경 속성', '유효 결정 번호', '재정의된 이전 결정', '적용 범위', '승인 상태', '반영 상태', '검증 상태', '비고']
def item(**k):
    d = {f: '' for f in F}; d.update({'적용 차수': '1차', '적용 범위': '기존 86개 테이블', '승인 상태': '승인', '반영 상태': '미반영', '검증 상태': '목록 생성 검증 완료 (DDL·시드·구현·DB 검증 전)'}); d['변경 속성'] = []; d.update(k); return d
items = []
for t in T:
    if t in tab and tab[t] != t:
        items.append(item(키=f'TABLE:{t}', **{'대상 종류': '테이블', '소속 도메인': dn(t), '현재 테이블명': t, '확정 테이블명': tab[t], '확정 논리명': tabko[t], '변경 속성': ['테이블명'], '유효 결정 번호': tabdec[t]}))
lenmap = {(t, c): (a, b, no) for t, c, a, b, no in LENGTH}
coll = 0
for t, x in T.items():
    for c, v in x['cols'].items():
        attrs, decs, over = [], [], ''
        fc = col.get((t, c), (c,))[0]; cur = v['logical']; ko = cur
        if (t, c) in col: attrs.append('컬럼 물리명'); decs.append(col[(t, c)][1])
        if c in CC:
            if c in COMMON: ko = COMMON[c][0]; decs.append('NS-93')
        elif (t, c) in logi:
            hist = logi[(t, c)]; ko = hist[-1][2]; decs.append(hist[-1][0])
            prev = [f'{n} "{k}"' for n, _, k in hist[:-1] if k != ko]
            if (t, c) in col and col[(t, c)][2] != ko: prev.insert(0, f'{col[(t, c)][1]} "{col[(t, c)][2]}"')
            over = ', '.join(prev)
        elif (t, c) in col: ko = col[(t, c)][2]
        if ko != cur: attrs.append('논리명')
        ty = fty = v['type']
        if (t, c) in lenmap:
            a, b, no = lenmap[(t, c)]; fty = f'VARCHAR({b})'; attrs.append('길이'); decs.append(no)
        keepcoll = ''
        if (t, c) in col and v['type'].startswith(('VARCHAR', 'CHAR')) and mysql.binary_collation(c, v['type']) != mysql.binary_collation(fc, v['type']):
            keepcoll = 'utf8mb4_bin 유지' if v['bin'] else '기본 정렬 유지'; decs.append('NS-70'); coll += 1
        if not attrs and not keepcoll: continue
        items.append(item(키=f'COLUMN:{t}.{c}', **{'대상 종류': '공통 컬럼' if c in CC else '컬럼', '소속 도메인': dn(t), '현재 테이블명': t, '확정 테이블명': tab.get(t, t),
                       '현재 컬럼명': c, '확정 컬럼명': fc, '현재 논리명': cur, '확정 논리명': ko, '현재 타입': ty, '확정 타입': fty, '보존할 정렬': keepcoll,
                       '변경 속성': attrs, '유효 결정 번호': ', '.join(dict.fromkeys(d for d in decs if d)), '재정의된 이전 결정': over,
                       '비고': '정렬은 바꾸지 않는다 (지금 정렬 보존)' if keepcoll else ''}))
assert coll == 14, coll
# 공통코드 그룹 ID별 바뀌는 값 (CHECK 식 판정용)
gcol = collections.defaultdict(set)
for r in SD['SYS_CODE_GROUP_COLUMN']: gcol[(r['TABLE_NM'], r['COLUMN_NM'])].add(int(r['CODE_GROUP_ID']))
gval = collections.defaultdict(set)
for i, d in val.items():
    if d['cd']: gval[int(C[i]['CODE_GROUP_ID'])].add(C[i]['CODE_CD'])
def expr_reason(t, body):
    w = []
    if any(tt == t and re.search(r'\b' + c + r'\b', body) for (tt, c) in col): w.append('컬럼')
    m = re.search(r'REFERENCES (\w+) \(([^)]*)\)', body)
    if m and (tab.get(m.group(1), m.group(1)) != m.group(1) or any((m.group(1), p.strip()) in col for p in m.group(2).split(','))): w.append('참조 부모')
    if any(re.search(r"'" + re.escape(v) + r"'", body) for c in T[t]['cols'] if re.search(r'\b' + c + r'\b', body) for g in gcol.get((t, c), ()) for v in gval[g]): w.append('코드값')
    return w
cons = 0; finals = collections.Counter()
for x in CON + IDX:
    t, n, k = x['t'], x['name'], x['kind']; fn, how = derive(t, n, x['body']); w = expr_reason(t, x['body'])
    finals[(tab.get(t, t), fn)] += 1
    if k == 'PRIMARY KEY' and fn == n and not w: continue
    if fn == n and not w: continue
    attrs = (['제약 이름'] if fn != n else []) + (['제약 식'] if w else [])
    if fn != n: cons += 1
    items.append(item(키=f'CONSTRAINT:{t}.{n}', **{'대상 종류': '인덱스' if 'KEY' in k or 'INDEX' in k else '제약', '소속 도메인': dn(t), '현재 테이블명': t, '확정 테이블명': tab.get(t, t),
                   '현재 제약 이름': n, '확정 제약 이름': fn, '제약 식 변경': '·'.join(w), '변경 속성': attrs,
                   '유효 결정 번호': EXPLICIT[n][1] if n in EXPLICIT else '테이블·컬럼·코드값 결정을 따름', '비고': f'{k}' + (f', {how}' if how else '') + (f', {len(fn)}자' if fn != n else '')}))
assert not [k for k, v in finals.items() if v > 1], '확정 제약 이름 중복'
# 사용 컬럼 매핑 (참조 문자열, NS-102·NS-112) + CHECK 표시 (NS-101)
for r in SD['SYS_CODE_GROUP_COLUMN']:
    t, c, g = r['TABLE_NM'], r['COLUMN_NM'], int(r['CODE_GROUP_ID'])
    tc, cc, fl = tab.get(t, t) != t, (t, c) in col, (t, c) in CHECK_FLAG
    if not (tc or cc or fl): continue
    attrs = (['참조 테이블명'] if tc else []) + (['참조 컬럼명'] if cc else []) + (['CHECK 표시 N→Y'] if fl else [])
    items.append(item(키=f'MAPPING:{t}.{c}', **{'대상 종류': '공통코드 사용 컬럼', '소속 도메인': dn(t), '현재 테이블명': t, '확정 테이블명': tab.get(t, t), '현재 컬럼명': c, '확정 컬럼명': col.get((t, c), (c,))[0],
                   '그룹 ID': str(g), '현재 참조 문자열': f'{t}.{c}', '확정 참조 문자열': f'{tab.get(t, t)}.{col.get((t, c), (c,))[0]}', '변경 속성': attrs,
                   '유효 결정 번호': ', '.join(x for x in ['NS-112' if (tc or cc) else '', 'NS-101' if fl else ''] if x),
                   '비고': '반영 키는 (TABLE_NM, COLUMN_NM). 매핑 ID는 입력 순서로 바뀜. 그룹 ID 보존' + ('. NS-102 원문 컬럼 표에 없던 행 (NS-112 정정)' if tc and cc else '')}))
# 공통코드 그룹
for gid, d in sorted(grp.items()):
    g = G[gid]; attrs = (['그룹 코드'] if d['cd'] else []) + (['그룹 한글명'] if d['ko'] else []) + (['소유 도메인 DLV→SYS'] if d.get('owner') else [])
    items.append(item(키=f'CODE_GROUP:{gid}', **{'대상 종류': '공통코드 그룹', '소속 도메인': DN.get(g['OWNER_DOMAIN_CD'], g['OWNER_DOMAIN_CD']), '그룹 ID': str(gid),
                   '현재 코드값': g['CODE_GROUP_CD'], '확정 코드값': d['cd'] or g['CODE_GROUP_CD'], '현재 논리명': g['CODE_GROUP_NM'], '확정 논리명': d['ko'] or g['CODE_GROUP_NM'],
                   '변경 속성': attrs, '유효 결정 번호': ', '.join(dict.fromkeys(d['dec'])), '비고': '그룹 ID 그대로'}))
# 공통코드 값·정책 키 + 참조 문자열 값 (데이터 변경 대상 ATTR, 상태 이력 대상·업무 참조 유형 값)
for i, c in C.items():
    d = val.get(i, {'cd': None, 'ko': None, 'desc': None, 'dec': [], 'attr': [], 'over': ''})
    attrs, decs = [], list(d['dec'])
    ref_cur = ref_fin = ''
    if c['CODE_GROUP_CD'] == 'DATA_CHANGE_TARGET' and c.get('ATTR1_VAL'):
        t, cn = c['ATTR1_VAL'], c.get('ATTR2_VAL')
        if tab.get(t, t) != t or (t, cn) in col:
            ref_cur, ref_fin = f'{t}.{cn}', f'{tab.get(t, t)}.{col.get((t, cn), (cn,))[0]}'; attrs.append('ATTR 참조 문자열'); decs.append('NS-102')
    if c['CODE_GROUP_CD'] in ('STATUS_HIST_TARGET', 'BUSINESS_REF_TYPE') and tab.get(c['CODE_CD'], c['CODE_CD']) != c['CODE_CD']:
        d = dict(d, cd=tab[c['CODE_CD']]); decs.append('NS-102')
    if not (d['cd'] or d['ko'] or d['desc'] or d.get('add') or attrs): continue
    pol = c['CODE_GROUP_CD'].endswith('_POLICY')
    attrs = (['정책 키' if pol else '코드값'] if d['cd'] else []) + (['한글명'] if d['ko'] else []) + (['설명'] if d['desc'] else []) + (['값 추가 (시드 누락)'] if d.get('add') else []) + attrs
    items.append(item(키=f'CODE:{i}', **{'대상 종류': '정책 키' if pol else '공통코드 값', '소속 도메인': DN.get(G[int(c['CODE_GROUP_ID'])]['OWNER_DOMAIN_CD'], ''), '그룹 ID': c['CODE_GROUP_ID'], '코드 ID': str(i),
                   '현재 코드값': f"{c['CODE_GROUP_CD']}.{c['CODE_CD']}", '확정 코드값': d['cd'] or c['CODE_CD'], '현재 논리명': c['CODE_NM'], '확정 논리명': d['ko'] or c['CODE_NM'],
                   '현재 참조 문자열': ref_cur, '확정 참조 문자열': ref_fin, '변경 속성': attrs, '유효 결정 번호': ', '.join(dict.fromkeys(decs)), '재정의된 이전 결정': d['over'],
                   '비고': ('확정 설명: ' + d['desc'] if d['desc'] else '') + ('정책값·단위·허용 범위·수정 가능 여부 그대로' if pol else '코드 ID·정렬·ATTR 그대로')}))
for i, code in ((101041, 'ADMIN_TERMS_VIOLATION'), (101042, 'ADMIN_FRAUD'), (101052, 'ADMIN_IDENTITY_MISUSE')):
    assert i not in C
    items.append(item(키=f'CODE:{i}', **{'대상 종류': '공통코드 값', '소속 도메인': '회원', '그룹 ID': '1123', '코드 ID': str(i), '확정 코드값': code, '변경 속성': ['값 추가 (시드 누락)'],
                   '유효 결정 번호': 'NS-101', '비고': '설계(cmm/cmm.py)에 있고 시드에 없음. ddl/codes.py가 합쳐진 CHECK의 값을 읽도록 고친 뒤 다시 생성 (손 SQL 금지)'}))

# ---------------------------------------------------------------- 신규 테이블 연계 적용 (2026-12-21 승인, 원문 orig/88)
# 최신 91개 테이블 범위. 신규 테이블(클레임 4·회원 배송지 1)도 기준 커밋 BASE 에서 읽는다 (2026-12-21 기준 확정).
LINK_BASIS = '실제 반영 준비 승인 2026-12-21 (orig/88)'
linked = []
def link(**k): d = item(**k); d['적용 범위'] = '최신 91개 테이블 (신규 테이블 연계)'; d['승인 상태'] = '연계 적용 승인'; d['검증 상태'] = '목록 생성 검증 완료 (기준 커밋 대조, DDL·구현 검증 전)'; return d
WT, WCON = TA, CONA
for t in NEW_T:
    for c in ('CREATED_BY', 'UPDATED_BY', 'DELETED_BY', 'PII_RETENTION_BASE_DT', 'PII_RETENTION_END_DT'):
        if c in WT[t]['cols'] and WT[t]['cols'][c]['logical'] != COMMON[c][0]:
            linked.append(link(키=f'COLUMN:{t}.{c}', **{'대상 종류': '공통 컬럼', '소속 도메인': dn(t), '현재 테이블명': t, '확정 테이블명': t, '현재 컬럼명': c, '확정 컬럼명': c,
                                 '현재 논리명': WT[t]['cols'][c]['logical'], '확정 논리명': COMMON[c][0], '변경 속성': ['논리명'], '유효 결정 번호': 'NS-93, ' + LINK_BASIS}))
    if 'PII_RETENTION_REASON_CD' in WT[t]['cols']:
        ty = WT[t]['cols']['PII_RETENTION_REASON_CD']['type']
        assert ty == 'VARCHAR(30)', (t, ty)
        linked.append(link(키=f'COLUMN:{t}.PII_RETENTION_REASON_CD', **{'대상 종류': '공통 컬럼', '소속 도메인': dn(t), '현재 테이블명': t, '확정 테이블명': t,
                             '현재 컬럼명': 'PII_RETENTION_REASON_CD', '확정 컬럼명': 'PII_RETENTION_REASON_CD', '현재 타입': ty, '확정 타입': 'VARCHAR(40)', '변경 속성': ['길이'],
                             '유효 결정 번호': 'NS-100, ' + LINK_BASIS, '비고': '보유 사유 공통코드 그룹 1007을 기존 칸과 같이 쓰므로 길이를 맞춘다'}))
for x in WCON:
    if x['kind'] == 'FOREIGN KEY' and x['t'] in T and re.search(r'REFERENCES (\w+)', x['body']).group(1) not in T:
        fn, how = derive(x['t'], x['name'], x['body'])
        if fn != x['name']:
            linked.append(link(키=f'CONSTRAINT:{x["t"]}.{x["name"]}', **{'대상 종류': '제약', '소속 도메인': dn(x['t']), '현재 테이블명': x['t'], '확정 테이블명': tab.get(x['t'], x['t']),
                                 '현재 제약 이름': x['name'], '확정 제약 이름': fn, '변경 속성': ['제약 이름'], '유효 결정 번호': 'NS-66, ' + LINK_BASIS, '비고': 'FOREIGN KEY ' + x['body'][:80]}))
# 기존 테이블이 신규 테이블을 가리키는 FK (기준 커밋에서 생김): 연계 대상이거나 이름 그대로
XFK = [(x['t'], x['name'], derive(x['t'], x['name'], x['body'])[0]) for x in CONA if x['kind'] == 'FOREIGN KEY' and x['t'] in T and refd(x) in NEW_T]
assert sorted(n for _, n, f in XFK if f == n) == ['FK_MBR_MEMBER_DETAIL_DEFAULT_DELIVERY_ADDRESS_ID'] and len(XFK) == 3, XFK
LC = collections.Counter(tuple(d['변경 속성']) for d in linked)
assert (LC[('논리명',)], LC[('길이',)], LC[('제약 이름',)]) == (12, 1, 2), LC
assert [d['현재 테이블명'] for d in linked if d['변경 속성'] == ['길이']] == ['CLM_CLAIM_SETTLEMENT']

# ---------------------------------------------------------------- 제외·보류 (실제 반영하지 않음)
pending = []
def pend(**k): d = item(**k); d['적용 범위'] = k.get('적용 범위', '반영 제외'); d['승인 상태'] = k.get('승인 상태', '승인 범위 밖'); d['반영 상태'] = '반영 대상 아님'; return d
for t in NEW_T:
    pending.append(pend(키=f'EXCLUDE:TABLE:{t}', **{'대상 종류': '신규 테이블 업무 명명', '소속 도메인': dn(t), '현재 테이블명': t, '확정 테이블명': t, '변경 속성': [],
                         '승인 상태': '승인 범위 밖', '검증 상태': '해당 없음', '비고': '클레임·회원 배송지 자체의 테이블·업무 컬럼 명명 검토는 승인 범위 밖 (공통 컬럼 논리명·길이만 연계 적용)'}))
pending.append(pend(키='EXCLUDE:CODE:100564', **{'대상 종류': '신규 정책값', '소속 도메인': '회원', '그룹 ID': '1055', '코드 ID': '100564', '확정 코드값': 'DELIVERY_ADDRESS_MAX_COUNT', '변경 속성': [],
                     '유효 결정 번호': '회원 C-311 A', '승인 상태': '명명 변경 아님 (신규 값)', '검증 상태': '해당 없음',
                     '비고': '회원 배송지 작업의 새 값. 명명 변경 공통코드 값 61행·정책 키 29개에 넣지 않는다'}))
for k in nb.KEYS:
    for t_, x, y, kd in k[5]:
        if t_ in T or t_ in inv_tab: continue  # 1차 테이블의 참조 컬럼은 위 컬럼 항목에 있다
        pending.append(pend(키=f'LATER:REF:{t_}.{x}', **{'대상 종류': '후속 차수 참조 컬럼', '적용 차수': '2~4차', '현재 테이블명': t_, '확정 테이블명': t_, '현재 컬럼명': x, '확정 컬럼명': y,
                             '변경 속성': ['컬럼 물리명'], '유효 결정 번호': k[0], '승인 상태': '승인 (후속 차수에 적용)', '검증 상태': '해당 차수 설계 때'}))

for full, ab, why in (('DISPLAY_CONTENT_TYPE_CD', 'DCT', 'NS-31 약어. NS-56 SDCT가 대신함'), ('RETURNED_QTY_CONFIRMED_ADMIN_USER_ID', 'RQC_ADMIN_USER_ID', 'NS-39 약어. 컬럼 이름이 바뀌어 NS-85 CRQC_BY_ADMIN_USER_ID가 대신함'),
                     ('AUTO_CONFIRM_BASIS_STATUS_HIST_ID', 'ACB_SH_ID', '주문 OC-293 A 약어. NS-60 ACB_OISH_ID가 대신함'), ('WAREHOUSE_LOCATION_ID', 'WL_ID', 'NS-47 약어. 4차 실사 줄 UNIQUE에만 씀')):
    pending.append(pend(키=f'ABBR:{ab}', **{'대상 종류': '제약 이름 약어', '적용 차수': '4차' if ab == 'WL_ID' else '1차 목록에 쓰지 않음', '현재 컬럼명': full, '확정 컬럼명': ab, '변경 속성': [],
                         '유효 결정 번호': why.split(' ')[0].rstrip('.'), '승인 상태': '후속 차수' if ab == 'WL_ID' else '다른 결정이 대신함', '검증 상태': '해당 없음', '비고': why}))

# ---------------------------------------------------------------- 기준 범위 확정 집계 (2026-12-21 정정, orig/88)
assert cons == 501, cons  # 두 세션 공통 494 + 1번만 3 + 2번만 4
CODE_AFTER = len(C) + sum(1 for d in items if '값 추가 (시드 누락)' in d['변경 속성'])
assert CODE_AFTER == 1829, CODE_AFTER
flags = collections.Counter(r.get('CHECK_CONSTRAINT_YN') for r in SD['SYS_CODE_GROUP_COLUMN'])
FLAG_AFTER = (flags['Y'] + len(CHECK_FLAG), flags['N'] - len(CHECK_FLAG))
assert FLAG_AFTER == (504, 28), (flags, FLAG_AFTER)
# 최신 91개 범위 공통코드 값 (기준 커밋 V18 이후 전체)
WSD = SDA
WCODE = len(WSD['SYS_CODE']); WNEW = sorted(set(int(c['CODE_ID']) for c in WSD['SYS_CODE']) - set(C))
LATEST_AFTER = WCODE + (CODE_AFTER - len(C))
assert WNEW[:1] == [100564] and len(WNEW) == 94 and LATEST_AFTER == 1923, (WNEW[:3], len(WNEW), LATEST_AFTER)
WFLAG = collections.Counter(r.get('CHECK_CONSTRAINT_YN') for r in SDA['SYS_CODE_GROUP_COLUMN'])

# ---------------------------------------------------------------- 검증
keys = [d['키'] for d in items + linked + pending]; assert len(keys) == len(set(keys)), '키 중복'
for d in items:
    same = (d['현재 테이블명'], d['현재 컬럼명'], d['현재 논리명'], d['현재 코드값'], d['현재 타입'], d['현재 제약 이름'], d['현재 참조 문자열']) == (d['확정 테이블명'], d['확정 컬럼명'], d['확정 논리명'], d['확정 코드값'] if d['현재 코드값'] else '', d['확정 타입'], d['확정 제약 이름'], d['확정 참조 문자열'])
    assert d['변경 속성'] or d['보존할 정렬'], d['키']
    assert not (same and not d['변경 속성'] and not d['보존할 정렬']), d['키']
    assert 'NS-57' not in d['유효 결정 번호'].replace('NS-57 ', ''), d['키']
fin_by_target = collections.defaultdict(set)
for d in items:
    if d['대상 종류'] in ('컬럼', '공통 컬럼'): fin_by_target[(d['확정 테이블명'], d['확정 컬럼명'])].add(d['확정 논리명'])
assert all(len(v) == 1 for v in fin_by_target.values())

# ---------------------------------------------------------------- 집계
def cnt(pred): return collections.Counter(d['소속 도메인'] for d in items if pred(d))
dom_order = ['회원', '상품', '주문', '결제', '재고', '배송', '공급·정산', '운영 기반']
TAB = cnt(lambda d: d['대상 종류'] == '테이블'); PHY = cnt(lambda d: '컬럼 물리명' in d['변경 속성'])
BIZ = cnt(lambda d: d['대상 종류'] == '컬럼' and '논리명' in d['변경 속성']); COM = cnt(lambda d: d['대상 종류'] == '공통 컬럼' and '논리명' in d['변경 속성'])
summary = {
    '도메인별': [{'도메인': k, '테이블명 변경': TAB[k], '컬럼 물리명 변경': PHY[k], '업무 논리명 변경': BIZ[k], '공통 논리명 변경': COM[k]} for k in dom_order],
    '변경 속성 전체': sum(len(d['변경 속성']) for d in items),
    '변경 속성별': dict(collections.Counter(a for d in items for a in d['변경 속성'])),
    '목록 행 (= 고유 변경 대상)': len(items),
    '대상 종류별': dict(collections.Counter(d['대상 종류'] for d in items)),
    '정렬 보존 예외': sum(1 for d in items if d['보존할 정렬']), '정렬 변경 승인': 0,
    '정렬 보존만 있는 행': sum(1 for d in items if d['보존할 정렬'] and not d['변경 속성']),
    '제약·인덱스 이름 변경': cons, '제약·인덱스 식만 변경': sum(1 for d in items if d['변경 속성'] == ['제약 식']),
    '승인 밖 항목': len(pending), '승인 밖 종류별': dict(collections.Counter(d['대상 종류'] for d in pending)),
    '연계 적용 행': len(linked), '연계 적용 속성별': dict(collections.Counter(a for d in linked for a in d['변경 속성'])),
    '길이 변경': {'기존 86개 승인': sum(1 for d in items if '길이' in d['변경 속성']), '신규 연계': sum(1 for d in linked if '길이' in d['변경 속성'])},
    '공통코드 값 수': {'기준': len(C), '기존 범위 반영 뒤': CODE_AFTER, '기준 커밋 최신 범위': WCODE, '기준 커밋 신규 값 수': len(WNEW), '최신 범위 반영 뒤': LATEST_AFTER},
    'CHECK 표시 기준 커밋 최신 범위 (반영 전)': {'Y': WFLAG['Y'], 'N': WFLAG['N'], '행': sum(WFLAG.values())},
    '기준 커밋 테이블': {'기존 범위': len(T), '신규': len(NEW_T), '합계': len(TA), '신규 테이블': NEW_T},
    '기존 테이블 → 신규 테이블 FK': [{'테이블': t, '제약': n, '확정 이름': f} for t, n, f in XFK],
    'CHECK 표시 기존 범위 반영 뒤': {'Y': FLAG_AFTER[0], 'N': FLAG_AFTER[1]},
}
summary['합계'] = {k: sum(r[k] for r in summary['도메인별']) for k in ('테이블명 변경', '컬럼 물리명 변경', '업무 논리명 변경', '공통 논리명 변경')}
summary['합계']['논리명 변경 전체'] = summary['합계']['업무 논리명 변경'] + summary['합계']['공통 논리명 변경']


def main(out):
    import hashlib, datetime
    os.makedirs(out, exist_ok=True)
    head = subprocess.run(['git', '-C', ROOT, 'rev-parse', '--short=8', 'HEAD'], capture_output=True, text=True).stdout.strip()
    dirty = subprocess.run(['git', '-C', ROOT, 'status', '--porcelain', '--', 'db/migration', 'backend', 'frontend', 'tools/pdfgen'], capture_output=True, text=True).stdout.splitlines()
    now = datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S')
    data = {'설명': '1차 명명 통합 변경 목록 (명명 NS-113). 결정 기록이 승인 근거이고 이 파일은 그 파생 자료다. 손으로 고치지 않는다.',
            '생성 시각': now, '기준 커밋': BASE, '생성 때 HEAD': head,
            '유효 결정': 'NS-1~NS-113 (NS-57은 NS-110으로 확정, 검토 원문은 근거 아님) + 실제 반영 준비 승인 2026-12-21 (집계 정정·연계 적용, orig/88)',
            '집계': summary, 'approved': items, 'linked': linked, 'pending': pending}
    jp = os.path.join(out, 'approved_changes.json')
    with open(jp, 'w', encoding='utf-8') as fh: json.dump(data, fh, ensure_ascii=False, indent=1)
    sha = hashlib.sha256(open(jp, 'rb').read()).hexdigest()
    src = json.load(open(jp, encoding='utf-8'))
    tsv = (('approved_changes.tsv', src['approved'] + src['linked']), ('pending_changes.tsv', src['pending']))
    for name, rows_ in tsv:
        with open(os.path.join(out, name), 'w', encoding='utf-8-sig', newline='') as fh:
            w = csv.writer(fh, delimiter='\t'); w.writerow(F)
            for d in rows_: w.writerow([', '.join(d[f]) if isinstance(d[f], list) else d[f] for f in F])
    for name, rows_ in tsv:  # JSON ↔ TSV 대조 (칸 전체)
        rows = list(csv.reader(open(os.path.join(out, name), encoding='utf-8-sig'), delimiter='\t'))[1:]
        assert len(rows) == len(rows_), name
        for r, d in zip(rows, rows_): assert r == [', '.join(d[f]) if isinstance(d[f], list) else d[f] for f in F], (name, d['키'])
    s = summary
    tbl = '\n'.join(f"| {r['도메인']} | {r['테이블명 변경']} | {r['컬럼 물리명 변경']} | {r['업무 논리명 변경']} | {r['공통 논리명 변경']} |" for r in s['도메인별'])
    h = s['합계']; sc = s['공통코드 값 수']
    dirty_line = (f'작업 폴더에 커밋되지 않은 파일 {len(dirty)}개가 있었으나 생성기는 작업 폴더를 읽지 않는다(모든 입력은 `git show {BASE}`).' if dirty
                  else '생성 때 작업 폴더에 커밋되지 않은 구현 파일이 없었다.')
    readme = f"""# 1차 명명 통합 변경 목록

명명규칙 결정 기록(`tools/pdfgen/naming/build.py` → `docs/pdf/결정/명명규칙결정/명명규칙_결정기록.pdf`)이 승인의 유일한 근거다.
이 폴더의 파일은 그 결정 기록과 기준 커밋 스키마에서 생성한 파생 자료이고, 손으로 고치지 않는다 (명명 NS-113).

## 생성

```bash
python3 tools/pdfgen/naming/changes.py docs/db/naming
```

- 생성 시각: {now}
- `approved_changes.json` SHA-256: `{sha}`
- **통합 기준 커밋: `{BASE}`** (2026-12-21 확정, 기능·스키마 기준. 2번·3번·6번 세션은 이 커밋의 V 파일을 "현재 값"으로 본다)
- 기준 커밋 스키마: 테이블 {len(TA)} = 기존 범위 {len(T)} + 신규 {len(NEW_T)} ({', '.join(NEW_T)})
- 기존 86개 범위: 테이블 86, 컬럼 2,628, 공통코드 그룹 284·값 1,826·사용 컬럼 532. 범위(어느 테이블·코드 ID가 기존인가)는 이전 기준 `{SCOPE86_REF}`로 판정하고, 현재 값은 모두 `{BASE}`에서 읽는다. 두 커밋 사이 기존 86개 테이블의 컬럼·인덱스·한글명은 같다.
- 생성 때 HEAD: `{head}`. {dirty_line}
- 입력: 결정 기록 표(NS-27~NS-113)와 기준 커밋의 `db/migration` V1~V12·V18 이후(`git show`).
- 유효 결정: NS-1~NS-113 (NS-57은 근거로 쓰지 않고 NS-110이 확정). 집계 정정과 연계 적용은 2026-12-21 실제 반영 준비 승인(`tools/pdfgen/naming/orig/88_실제반영_통합관리_지시.md`, 결정 기록 원문 장)이고 새 결정 번호가 아니다.

## 파일

| 파일 | 내용 |
|---|---|
| `approved_changes.json` | 원본. `approved`(기존 86개 테이블 반영 대상), `linked`(최신 91개 범위 신규 테이블 연계 적용), `pending`(제외·보류), `집계` |
| `approved_changes.tsv` | JSON `approved` + `linked`를 표로 (`적용 범위` 칸으로 구분) |
| `pending_changes.tsv` | JSON `pending`을 표로 |

한 행 = 한 변경 대상이다. 같은 칸의 물리명·논리명·길이 변경은 한 행의 `변경 속성`에 모은다. 찾는 키는 테이블·컬럼·그룹 ID·코드 ID·(TABLE_NM, COLUMN_NM)이다. 같은 옛 이름이 다른 테이블에서는 그대로인 경우가 있어 문자열 일괄 치환을 쓰지 않는다.

## 기존 86개 테이블 반영 대상

| 도메인 | 테이블명 변경 | 컬럼 물리명 변경 | 업무 논리명 변경 | 공통 논리명 변경 |
|---|---:|---:|---:|---:|
{tbl}
| 합계 | {h['테이블명 변경']} | {h['컬럼 물리명 변경']} | {h['업무 논리명 변경']} | {h['공통 논리명 변경']} |

- 컬럼 논리명 변경 전체: {h['논리명 변경 전체']:,}
- 변경 속성 전체: {s['변경 속성 전체']:,} / 목록 행 = 고유 변경 대상: {s['목록 행 (= 고유 변경 대상)']:,}
- 대상 종류별 행: {', '.join(f'{k} {v}' for k, v in s['대상 종류별'].items())}
- 속성별: {', '.join(f'{k} {v}' for k, v in s['변경 속성별'].items())}
- 제약·인덱스: 이름 변경 {s['제약·인덱스 이름 변경']} (두 세션 공통 494, 1번 세션만 3, 2번 세션만 4), 이름은 그대로이고 식만 변경 {s['제약·인덱스 식만 변경']}
- 길이 변경 {s['길이 변경']['기존 86개 승인']} (NS-100 13, NS-76 2)
- 정렬 보존 예외 {s['정렬 보존 예외']}개 (변경이 아니라 지금 정렬을 지키는 항목, 정렬 변경 0)
- 공통코드 값 수: 기준 {sc['기준']:,} → 반영 뒤 {sc['기존 범위 반영 뒤']:,} (회원 직권 탈퇴 사유 3개 추가)
- CHECK 표시: 반영 뒤 Y {s['CHECK 표시 기존 범위 반영 뒤']['Y']}, N {s['CHECK 표시 기존 범위 반영 뒤']['N']} (NS-101 정정 5개)

## 신규 테이블 연계 적용 (최신 91개 범위)

기존 결정을 신규 테이블에 잇는 것만 승인했다. 행 {s['연계 적용 행']}: {', '.join(f'{k} {v}' for k, v in s['연계 적용 속성별'].items())}.
- 공통 컬럼 논리명 12 (NS-93), 결제→클레임 FK 이름 2 (NS-66 컬럼 이름을 따름), `CLM_CLAIM_SETTLEMENT.PII_RETENTION_REASON_CD` `VARCHAR(30)` → `VARCHAR(40)` 1 (보유 사유 그룹 1007을 기존 칸과 같이 씀, NS-100)
- 제약·인덱스 이름은 기존 501 + 연계 2 = 503.
- 연계 행의 현재 값은 기준 커밋 `{BASE}` 기준이다.
- 기존 테이블이 신규 테이블을 가리키는 FK {len(s['기존 테이블 → 신규 테이블 FK'])}개: 결제→클레임 2개는 위 연계 이름 변경, `FK_MBR_MEMBER_DETAIL_DEFAULT_DELIVERY_ADDRESS_ID`는 규칙대로 지어도 이름이 같아 변경 없음.
- 공통코드 값: 기준 커밋 최신 범위 {sc['기준 커밋 최신 범위']:,} (기존 1,826 + 신규 {sc['기준 커밋 신규 값 수']}: 배송지 정책값 100564 1 + 클레임 V27 93) → 반영 뒤 {sc['최신 범위 반영 뒤']:,} (기존 범위 3개 추가). 기준 커밋에서 회원 정책값 5개의 정렬 순번이 100564 때문에 밀렸으나 명명 변경과 무관하다.
- CHECK 표시(반영 전, 최신 범위): Y {s['CHECK 표시 기준 커밋 최신 범위 (반영 전)']['Y']}, N {s['CHECK 표시 기준 커밋 최신 범위 (반영 전)']['N']} / {s['CHECK 표시 기준 커밋 최신 범위 (반영 전)']['행']}행. 신규 범위 표시는 명명 변경 대상이 아니다.

## 제외·보류 ({s['승인 밖 항목']}행)

{', '.join(f'{k} {v}' for k, v in s['승인 밖 종류별'].items())}
- 신규 테이블 5개 자체의 테이블·업무 컬럼 명명은 승인 범위 밖이다.
- 정책값 100564 `DELIVERY_ADDRESS_MAX_COUNT`는 회원 C-311 A의 새 값이라 명명 변경 61행·정책 키 29개에 넣지 않는다.
- 후속 차수 참조 컬럼 25, 1차에 쓰지 않는 약어 4는 해당 차수 때 적용한다.

## 상태

- 반영 상태: 모두 **미반영**. 설계, DDL·시드, 백엔드, 프론트엔드, DB 무결성 검증, 회귀 시험 모두 아직 하지 않았다.
- 검증 상태: 생성기가 결정 기록·기준 스키마와 대조한 것만 완료다(키 중복, 같은 대상의 다른 최종 이름, 바뀌지 않는 행, 확정 제약 이름 중복과 64자, 제약 501·공통코드 값 1,829·CHECK 표시 504/28, 연계 15건, JSON ↔ TSV 칸 전체).
- 회원 인덱스 `IX_MBR_MEMBER_DETAIL_MBR_NM_MOB_PHN_NUMBER_LST_4_DGT_HASH`의 최종 이름은 승인 약어와 DDL 생성기 결과를 대조해 검증한다.

## 실제 반영 전 선행 조건

- (완료) 클레임·회원 배송지·주문 조회 작업 커밋과 기준 커밋 확정: `{BASE}`.
- `util/mysql.py`에 승인된 약어(NS-31 `SDCH_ID`, NS-56 `SDCT`·`CV`, NS-60 `ACB_OISH_ID`, NS-69 `MCR_ADMIN_USER_ID`·`SOURCE_SRI_ID`, NS-85 `SDC_BY_ADMIN_USER_ID`·`CRQC_BY_ADMIN_USER_ID`)와 정렬 예외 14개를 먼저 넣는다.
- 시드 생성기 `ddl/codes.py`가 합쳐진 CHECK의 허용 값을 읽도록 고친다 (값 추출과 CHECK 표시 판정을 따로 시험).
- 공통코드 검증은 `CODE_ID`별로 승인된 칸만 "확정값과 같음", 나머지(그룹 ID, 코드 ID, 정렬, ATTR, 정책값·단위·허용 범위, 수정 가능 여부)는 "이전과 같음"으로 본다.
"""
    open(os.path.join(out, 'README.md'), 'w', encoding='utf-8').write(readme)
    print(json.dumps(summary, ensure_ascii=False, indent=1)); print('SHA-256', sha, now)


if __name__ == '__main__':
    main(sys.argv[1])
