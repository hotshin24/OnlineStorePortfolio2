# 공통코드(CMM) 도메인 자체 코드 (SYS_CODE) PDF용 HTML과 code_ids_cmm.json을 만든다 (2026-12-05 공통코드 컬럼 검토 CM-1~CM-25).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 code_ids_prd.json> <배송 code_ids_dlv.json> <주문 code_ids_ord.json> <결제 code_ids_pay.json> <재고 code_ids_inv.json> <WMS code_ids_wms.json>
# <정의서 출력 폴더>에 cmm.html과 code_ids_cmm.json을 쓴다. common/render.py가 같은 폴더의 code_ids_cmm.json을 읽는다.
# 번호는 WMS 블록(그룹 1521~1523, 값 102281~102300) 다음 블록에서 받고 시작 번호를 고정한다(CMM_FIRST_G·C, 재고 IC-489 A와 같은 방식).
# 그룹: 소유 도메인(OWNER_DOMAIN_CD), 추가 속성 값 형식(ATTR1~5_TYPE_CD 5개 컬럼이 함께 씀, CM-8 A), 정책값 단위(컬럼 없음, 정책 그룹 ATTR2_VAL이 참조, CM-17 A).
# 도메인 정책 그룹 4개(주문·결제·배송·재고, data.py POLICY_GROUPS, CM-26~CM-30)는 그룹 1544~, 값 102341~(값 자리 102460까지).
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY_UNIT, POLICY_GROUPS, POLICY_LATE
import importlib.util
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 3단계 운영 기반 2026-12-15)
def _dom_phase(d):  # 정책값 차수 = 쓰는 테이블 차수 (CM-18 A)
    sp = importlib.util.spec_from_file_location(f'_{d}_data', os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', d, 'data.py'))
    m = importlib.util.module_from_spec(sp); sys.path.insert(0, os.path.dirname(sp.origin)); sp.loader.exec_module(m); sys.path.pop(0)
    return {t['t']: _PP.tphase(t['t'], m.PHASE) for t in m.T}
TPH = {}
for _d in ('ord', 'pay', 'dlv', 'inv'): TPH.update(_dom_phase(_d))
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[5], encoding='utf-8')); ORD = _ORDJ['groups']
_PAYJ = json.load(open(sys.argv[6], encoding='utf-8')); PAY = _PAYJ['groups']
INV = json.load(open(sys.argv[7], encoding='utf-8'))['groups']
WMS = json.load(open(sys.argv[8], encoding='utf-8'))['groups']

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
        for c in cs:
            if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
SAME = {f'ATTR{i}_TYPE_CD': 'ATTR1_TYPE_CD' for i in range(2, 6)}  # 같은 그룹을 함께 쓰는 컬럼 (CM-8 A)
GROUP_NAME = {'ATTR1_TYPE_CD': 'ATTR_VALUE_TYPE'}
for c, s in SAME.items(): assert CODES[c] == CODES[s], (c, s)

G = []  # (그룹 코드, 대표 컬럼, 한글, 영문, 쓰는 컬럼, CHECK, 차수, 값[(코드, 한글, 영문, 설명, 정렬)], 그룹 설명)
for col in USES:
    if col in SAME: continue
    ucols = USES[col] + [(t, c) for rc, s in SAME.items() if s == col for t, c in USES[rc]]
    gc = GROUP_NAME.get(col, col[:-3])
    ko = re.sub(r'\s*코드$', '', USES[col][0][1][1]); en = re.sub(r'\s*Code$', '', USES[col][0][1][2])
    if gc == 'ATTR_VALUE_TYPE': ko, en = '추가 속성 값 형식', 'Additional Attribute Value Type'
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    ph = _PP.earliest(cphase(t, c[0]) for t, c in ucols)
    G.append((gc, col, ko, en, ', '.join(f'`{t}.{c[0]}`' for t, c in ucols), ck, ph, list(CODES[col]), ''))
G.append(('POLICY_UNIT', None, '정책값 단위', 'Policy Value Unit', '도메인 정책 그룹(`MEMBER_POLICY` 등)의 `SYS_CODE.ATTR2_VAL` (CM-17 A, 컬럼 없음)', 'N', '1차',
          [(c, k, e, d, n * 10) for n, (c, k, e, d) in enumerate(POLICY_UNIT, 1)], ''))
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 2)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS))
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash}'
ALL = (list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values())
       + [{'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}])
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# 시작 번호 고정: WMS 블록 값 자리(102300) 다음. 값이 36개라 20 단위 블록 2개(102301~102340)를 받는다.
CMM_FIRST_G, CMM_FIRST_C = 1541, 102301
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~ 등)는 뺀다 (2026-12-06)
MG = max(v['gid'] for v in ALL if v['gid'] < CMM_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < CMM_FIRST_C)
CMM_LAST_C = 102340
g, c = CMM_FIRST_G, CMM_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
from data import _DOMS, OWNER_DOMAIN_RETIRED
for x in G:
    GID[x[0]] = g; g += 1
    if x[0] == 'OWNER_DOMAIN':  # 뺀 소유 도메인 값의 번호 자리는 비워 둔다 (DG-7 C, 기존 번호 그대로)
        for d in _DOMS:
            if d[0] not in OWNER_DOMAIN_RETIRED: CODEID[(x[0], d[0])] = c
            c += 1
        continue
    for v in x[7]: CODEID[(x[0], v[0])] = c; c += 1
assert c - 1 <= CMM_LAST_C, f'공통코드 값이 블록 값 자리({CMM_LAST_C})를 넘음: 다음 빈 블록에서 받게 고친다'
LG, LC = g - 1, c - 1
# 도메인 정책 그룹 (CM-15 A~CM-18 A, CM-26~CM-30): 그룹은 이어서, 값은 공통 값 자리(102340) 다음 블록에서 받는다.
CMM_POLICY_FIRST_C, CMM_POLICY_LAST_C = 102341, 102460
UNIT_NM = {u[0]: u[1] for u in POLICY_UNIT}
PG_ = []  # (그룹, 한글, 영문, 소유, 값 행, 그룹 ID)
pc = CMM_POLICY_FIRST_C
for gc, ko, en, own, rows in POLICY_GROUPS:
    assert gc not in GID
    GID[gc] = g; g += 1
    for r in rows:
        for t in r[9]: assert t in TPH, (gc, r[0], t)
        assert r[5] is None or r[5] in UNIT_NM, r
        if (gc, r[0]) in POLICY_LATE: continue
        CODEID[(gc, r[0])] = pc; pc += 1
    PG_.append((gc, ko, en, own, rows))
assert pc == 102422, pc  # 늦은 정책값 앞 마지막 번호 102421 그대로
for k in POLICY_LATE:
    CODEID[k] = pc; pc += 1
assert pc - 1 <= CMM_POLICY_LAST_C, f'정책값이 블록({CMM_POLICY_LAST_C})을 넘음'
assert g - 1 <= 1560, '공통코드 그룹 블록(1541~1560)을 넘음'
LG = g - 1; PLC = pc - 1
def pphase(r): return r[12] or _PP.earliest(TPH[t] for t in r[9])
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= LG)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= CMM_POLICY_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 공통코드 블록(그룹 {G0}~{LG}, 값 {C0}~{CMM_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'
assert MC < 900001 and MG < 9001, 'CM-10 A: 설계 블록은 AUTO_INCREMENT 시작값(그룹 9001, 값 900001) 아래여야 한다'
COLMAP = {}
for x in G:
    if x[1]: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, src in SAME.items(): COLMAP[col] = dict(COLMAP[src])
assert set(COLMAP) == set(CODES), set(CODES) ^ set(COLMAP)

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정|가정)\]', r'<span class="warn">[\1]</span>', s)
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p): return html.escape(p).replace('_', '_<wbr>')
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
CKS = '<td class="ck">☐</td><td class="memo"></td>'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'prd', 'style.css'), encoding='utf-8').read()
NV = LC - C0 + 1; NP = PLC - CMM_POLICY_FIRST_C + 1; NPU = sum(1 for _g in PG_ for r in _g[4] if r[3] == '')
body = ('<h1>공통코드 (SYS_CODE) — 공통코드 도메인 자체 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-13 · 공통코드 컬럼 검토 CM-1~CM-57 기준 · 테이블 구조는 <code>운영기반_컬럼정의서_검토용.pdf</code></div>'
        f'<div class="box">공통코드 자체 그룹 {len(G)}개(값 {NV}개, 소유 <code>SYS</code>, CM-3 B) · 도메인 정책 그룹 {len(PG_)}개(값 {NP}개, 그중 값 [미정] {NPU}개, 소유는 그 도메인, CM-15 A) · 다른 그룹 재사용 없음</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 그룹은 <code>CODE_GROUP_ID</code>, 값은 <code>CODE_ID</code>로 알려 주면 된다.<br>'
        '· 정렬 칸은 10 단위다 (CM-5 B). 다른 도메인 공통코드 PDF의 1 단위 정렬은 그 도메인을 다시 열 때 바꾼다 (반영 방법 R-B B).<br>'
        '· 도메인 정책 그룹(주문·결제·배송·재고)은 3장에 있다 (CM-18 A, 정책값 목록 확인 CM-26~CM-30). 회원 <code>MEMBER_POLICY</code>·상품 <code>PRODUCT_POLICY</code>는 각 도메인 공통코드 PDF에 있다.<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2 class="g t">1. 공통코드 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += (f'<div class="box">· 회원·상품·배송·주문·결제·재고·WMS 코드(마지막 그룹 {MG}, 마지막 값 {MC}, WMS 블록 값 자리는 102300까지) 뒤 블록에서 번호를 받는다 (시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리는 1560까지), 자체 그룹 값 <code>CODE_ID</code> {C0}~{LC}(값 자리는 {CMM_LAST_C}까지), 정책 그룹 값 {CMM_POLICY_FIRST_C}~{PLC}(값 자리는 {CMM_POLICY_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:16%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:35%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + '<th>값 CHECK</th><th>차수</th><th>쓰는 곳 (<code>SYS_CODE_GROUP_COLUMN</code> 행)</th>' + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals, gd in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">SYS</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
for gc, ko, en, own, rows in PG_:
    ph = _PP.earliest(pphase(r) for r in rows)
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">{own}</td><td class="n">N</td><td class="n">{ph}</td>'
             f'<td>{il("컬럼 없음 (애플리케이션·배치 판단 로직). 쓰는 테이블은 3장 값 행 설명")}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += '<h2 class="g t">2. 코드 값 (SYS_CODE 행)</h2>'
for gc, col, ko, en, cols, ck, ph, vals, gd in G:
    body += (f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {GID[gc]} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
             '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:17%"><col style="width:21%"><col style="width:32%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
             + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
             + th('SORT_SN','정렬') + '<th>차수</th>' + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for v in vals:
        body += (f'<tr><td class="n">{CODEID[(gc, v[0])]}</td><td class="n">{GID[gc]}</td><td class="p">{pn(v[0])}</td><td>{ln(v[1], v[2])}</td><td>{il(v[3])}</td>'
                 f'<td class="n">{v[4]}</td><td class="n">{ph}</td><td class="n">Y</td>{CKS}</tr>')
    body += '</table></div>'
body += '<h2 class="g t">3. 도메인 정책 그룹 (CM-15 A~CM-18 A, CM-26~CM-30)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성: <code>ATTR1_NM</code> 정책값(형식 <code>TEXT</code>), <code>ATTR2_NM</code> 단위(<code>CODE</code>, 참조 <code>POLICY_UNIT</code>), '
         '<code>ATTR3_NM</code> 값 형식(<code>CODE</code>, 참조 <code>ATTR_VALUE_TYPE</code>), <code>ATTR4_NM</code> 허용 최소, <code>ATTR5_NM</code> 허용 최대 (CM-17 A).<br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다(CM-26 A, {NPU}개). [예]는 원본에 예시로만 나온 값이다. 관리자 화면 값 수정 허용 여부 <code>ADMIN_VALUE_EDIT_YN</code>은 삭제에 쓰는 보관 기간과 웹훅 중복 방지 규칙 버전만 N이고 나머지는 Y다(CM-19 A, 구현 IM-571 B).<br>'
         '· 결제 수단별 결제 기한은 수단마다 키(CM-27 A), 결제 실패 집계 3개는 회원에서 옮김(CM-28 B, 회원 행 삭제는 회원을 다시 열 때), 재고 감시 기준 3개는 정책 그룹(CM-29 A), 초 단위 <code>SECOND</code>(CM-30 A), 비율은 퍼센트 숫자(CM-31 A).<br>'
         '· 차수는 쓰는 테이블의 차수를 따르고, 테이블은 1차라도 기능이 2차인 것(추가 결제, 배송 추적, 송장번호 이름 잠금, 입고 차수 이동)은 2차다 (CM-18 A).</div>')
for gc, ko, en, own, rows in PG_:
    nu = sum(1 for r in rows if r[3] == '')
    body += (f'<h3>CODE_GROUP_ID {GID[gc]} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· 소유 {own} · 값 {len(rows)}개 (그중 [미정] {nu}개)</span></h3>'
             '<table style="table-layout:fixed"><colgroup><col style="width:6%"><col style="width:16%"><col style="width:16%"><col style="width:7%"><col style="width:6%"><col style="width:6%"><col style="width:5%"><col style="width:24%"><col style="width:4%"><col style="width:3%"><col style="width:3%"><col style="width:4%"></colgroup><tr>'
             + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
             + th('ATTR4_VAL','최소~최대') + th('CODE_DESC','설명 (쓰는 테이블, 근거)') + th('SORT_SN','정렬') + '<th>차수</th><th>확정</th><th>메모</th></tr>')
    for n, r in enumerate(rows, 1):
        k, rko, ren, v, ex, u, ty, mn, mx, uses, basis, desc, _ph = r
        vv = '[미정]' if v == '' else (v + (' [예]' if ex else ''))
        rng = (mn or '') + ('~' if (mn or mx) else '') + (mx or '')
        d = (desc + '. ' if desc else '') + '쓰는 곳: ' + ', '.join(f'`{t}`' for t in uses) + f' ({basis})'
        body += (f'<tr><td class="n">{CODEID[(gc, k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il(vv)}</td>'
                 f'<td class="n">{pn(u) if u else "-"}</td><td class="n">{pn(ty)}</td><td class="n">{rng or "-"}</td><td>{il(d)}</td><td class="n">{n * 10}</td><td class="n">{pphase(r)}</td>{CKS}</tr>')
    body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 공통코드 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp.update({x[0]: {'gid': GID[x[0]], 'codes': {r[0]: CODEID[(x[0], r[0])] for r in x[4]}} for x in PG_})
json.dump({'groups': _grp, 'col_codes': COLMAP},
          open(os.path.join(OUT, 'code_ids_cmm.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G), 'values', NV, 'policy groups', len(PG_), 'policy values', NP, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC, CMM_POLICY_FIRST_C, PLC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
