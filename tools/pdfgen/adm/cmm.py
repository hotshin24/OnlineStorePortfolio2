# 관리자(ADM) 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_adm.json을 만든다 (2026-12-05 관리자 최소 설계, AD-1~AD-21, 2026-12-06 법률 검토 AD-24~AD-29).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 code_ids_prd.json> <배송 code_ids_dlv.json> <주문 code_ids_ord.json> <결제 code_ids_pay.json> <재고 code_ids_inv.json> <WMS code_ids_wms.json> <공통 code_ids_cmm.json>
# <정의서 출력 폴더>에 cmm.html과 code_ids_adm.json을 쓴다. adm/render.py가 같은 폴더의 code_ids_adm.json을 읽는다.
# 번호는 공통코드 블록(그룹 1541~1560, 값 102301~102460) 다음 블록에서 받고 시작 번호를 고정한다(ADM_FIRST_G·C, 재고 IC-489 A와 같은 방식).
# 관리자 정책 그룹 ADMIN_POLICY(CM-15 A~CM-17 A 형식)도 같은 블록에서 받는다.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[5], encoding='utf-8'))
ORD = _ORDJ['groups']
_PAYJ = json.load(open(sys.argv[6], encoding='utf-8'))
PAY = _PAYJ['groups']
INV = json.load(open(sys.argv[7], encoding='utf-8'))['groups']
WMS = json.load(open(sys.argv[8], encoding='utf-8'))['groups']
CMMJ = json.load(open(sys.argv[9], encoding='utf-8'))['groups']
REUSE = {}

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 3단계 운영 기반 2026-12-15)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
      for c in cs:
        if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
PII_COL, PII_GROUP = 'PII_RETENTION_REASON_CD', 'PII_RETENTION_REASON'  # 회원 그룹 1007에 더하는 값 (결제와 같은 방식)
assert set(CODES) - set(USES) == {PII_COL} and set(USES) <= set(CODES), set(CODES) ^ set(USES)
# 다른 도메인 그룹 재사용 (원래 번호)
PRD_REUSE = {}
ADM_SAME = {c: g + '_CD' for c, g in REUSE.items() if c not in PRD_REUSE}  # ADM 안 재사용 (지금 없음, 같은 이름 컬럼은 CODES 키 하나를 함께 씀)
GROUP_NAME = {}
GROUP_NAME.update({'LOCK_REASON_CD': 'ADMIN_LOCK_REASON', 'SCOPE_TYPE_CD': 'ADMIN_SCOPE_TYPE', 'SESSION_END_REASON_CD': 'ADMIN_SESSION_END_REASON'})  # 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109): 컬럼 이름은 그대로, 그룹 코드만
for c, g in PRD_REUSE.items(): assert list(PRD[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, s in ADM_SAME.items(): assert [v[0] for v in CODES[s]] == [v[0] for v in CODES[c]], (c, s)

def vph(col, code):  # 값 차수: 정의서와 같은 기준(CODE_PHASE가 있으면 그 값, 없으면 그 값을 쓰는 컬럼 중 가장 빠른 차수), 표시는 1차·2차만
    ps = [CODE_PHASE.get((col, code), cphase(t, c[0])) for t, c in USES[col]]
    return _PP.earliest(ps)

# 새 그룹 (문서 순서 = 컬럼이 처음 나오는 순서)
G = []
for col in USES:
    if col in PRD_REUSE or col in ADM_SAME: continue
    gc = GROUP_NAME.get(col, col[:-3])
    uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    ucols = uses + [(t, c) for rc, s in ADM_SAME.items() if s == col for t, c in USES[rc]]
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    ph = _PP.earliest(cphase(t, c[0]) for t, c in ucols)
    cols = ', '.join(f'`{t}.{c[0]}`' for t, c in ucols)
    G.append((gc, col, ko, en, cols, ck, ph, [(v[0], v[1], v[2], v[3], v[4]) for v in CODES[col]]))
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 2)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS) | set(CMMJ) | {'ADMIN_POLICY'})
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values()) + list(CMMJ.values()) + [{'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}]
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# 시작 번호 고정: 공통코드 정책 값 자리(102460) 다음 20 단위 블록 3개(값 102461~102520, 정책 그룹 값 포함). 다른 도메인이 코드를 더하면 이 블록 뒤에서 받아야 하고, 겹치면 아래 assert로 멈춘다.
ADM_FIRST_G, ADM_FIRST_C = 1561, 102461
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~ 등)는 뺀다 (2026-12-06)
MG = max(v['gid'] for v in ALL if v['gid'] < ADM_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < ADM_FIRST_C)
# 2026-12-06 법률 검토(AD-24 A, AD-25 A)로 더한 값 1개·정책값 3개는 첫 블록 값 자리(102520)가 모자라 알림·시스템 늦은 블록(~102820) 다음 늦은 블록(102821~102840)에서 받는다. 기존 번호는 그대로다.
ADM_LATE_VALS = [('ACCESS_RIGHT_CHANGE_REASON_CD', 'PERIODIC_REVIEW')]
ADM_LATE_POLICY = ['PASSWORD_MIN_LENGTH', 'PASSWORD_MIN_CHAR_TYPES', 'PERMISSION_REVIEW_CYCLE']
ADM_LATE_VALS2 = [('PERMISSION_ACTION_CD', 'EXPORT'), ('ACCESS_RIGHT_CHANGE_TYPE_CD', 'ROLE_RESUMED')]  # 통계 ST-38 B·관리자 AD-52 A (2026-12-10): 늦은 블록에서 정책값 뒤 번호(기존 번호 그대로)
ADM_LATE2_FIRST_C, ADM_LATE2_LAST_C = 102821, 102840
ADM_LATE_LAST_C = 102520
g, c = ADM_FIRST_G, ADM_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
for x in G:
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[1], v[0]) in ADM_LATE_VALS or (x[1], v[0]) in ADM_LATE_VALS2: continue
        CODEID[(x[0], v[0])] = c; c += 1
_GN = {x[1]: x[0] for x in G}
for v in CODES[PII_COL]:
    CODEID[(PII_GROUP, v[0])] = c; c += 1
# 관리자 정책 그룹 (CM-15 A 형식 `{도메인}_POLICY`, ATTR1 값, ATTR2 단위)
PGID = g; g += 1
for r in POLICY:
    if r[0] in ADM_LATE_POLICY: continue
    CODEID[('ADMIN_POLICY', r[0])] = c; c += 1
_lc = ADM_LATE2_FIRST_C
for col, code in ADM_LATE_VALS:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = _lc; _lc += 1
for k in ADM_LATE_POLICY:
    assert any(r[0] == k for r in POLICY), k
    CODEID[('ADMIN_POLICY', k)] = _lc; _lc += 1
for col, code in ADM_LATE_VALS2:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = _lc; _lc += 1
assert _lc - 1 <= ADM_LATE2_LAST_C, '관리자 늦은 블록 값 자리를 넘음'
_ol = sorted(x for v in ALL for x in v['codes'].values() if ADM_LATE2_FIRST_C <= x < _lc)
assert not _ol, f'다른 도메인 번호가 관리자 늦은 블록과 겹침: {_ol}'
assert c - 1 <= ADM_LATE_LAST_C, f'관리자 코드 값이 블록 값 자리({ADM_LATE_LAST_C})를 넘음: 다음 빈 블록에서 받게 고친다'
assert g - 1 <= 1580, '관리자 그룹 블록(1561~1580)을 넘음'
LG, LC = g - 1, c - 1
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= LG)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= ADM_LATE_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 관리자 블록(그룹 {G0}~{LG}, 값 {C0}~{LC})과 겹침: 그룹 {_og}, 값 {_oc}. 그 도메인 생성기에서 관리자 블록 뒤 번호를 받게 고친다'

COLMAP = {}
for x in G: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, gname in PRD_REUSE.items(): COLMAP[col] = dict(PRD[gname]['codes'])
for col, src in ADM_SAME.items(): COLMAP[col] = dict(COLMAP[src])
COLMAP[PII_COL] = {v[0]: CODEID[(PII_GROUP, v[0])] for v in CODES[PII_COL]}
assert set(COLMAP) == set(CODES), set(CODES) ^ set(COLMAP)

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정|가정|예)\]', r'<span class="warn">[\1]</span>', s)
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p): return html.escape(p).replace('_', '_<wbr>')
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
CKS = '<td class="ck">☐</td><td class="memo"></td>'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'prd', 'style.css'), encoding='utf-8').read()
NV = LC - C0 + 1
NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다. 다른 도메인 그룹 이름과 겹치지 않는다(생성기가 검사). `ADMIN_SCOPE_TYPE`·`REVOCATION_REASON`은 두 테이블이 함께 쓴다(같은 이름 컬럼).'),
 ('권한 동작 ATTR1', '`PERMISSION_ACTION`의 `ATTR1`은 개인정보 권한 여부(Y/N)다: 다운로드·개인정보 마스킹 해제만 Y (AD-9 A). 자료 내려받기 `EXPORT`(통계 ST-38 B, 늦은 블록 번호)는 N. 점검 때 개인정보 권한 보유자를 뽑는 데 쓴다. 값 설명 끝에 적었다.'),
 ('개인정보 보유 사유 값', '관리자 퇴사 값 `ADMIN_RETIRED` 1개는 회원 그룹 `PII_RETENTION_REASON`(1007)에 더하는 값으로 관리자 블록에서 번호를 받았다 (결제와 같은 방식). 회원 공통코드 문서의 그룹 설명에 관리자 컬럼을 더해야 한다 (회원 도메인을 다시 열 때).'),
 ('정책값', f'관리자 정책 그룹 `ADMIN_POLICY` 값 {NPV}개 중 [미정]은 {NPU}개다. 구현 설정값으로 [예]였던 값은 공통코드 CM-51 A로 확정했다 (CM-40 A).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 관리자 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-05 · 관리자 컬럼 검토 AD-1~AD-55 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>, CM-1~CM-30)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 + 관리자 정책 그룹 1개 · 새 코드 값 {NV - NPV}개(회원 그룹 <code>PII_RETENTION_REASON</code>에 더한 값 1개 포함) + 정책값 {NPV}개 · 다른 도메인 그룹 재사용 없음</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 모든 테이블이 1차라 그룹·값 차수는 모두 1차다.<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 관리자 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 공통코드 정책 값 자리는 102460까지)를 넣은 뒤, 관리자 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (재고 IC-489 A와 같은 방식, 시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 1580까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {ADM_LATE_LAST_C}까지), 늦은 블록 {ADM_LATE2_FIRST_C}~{_lc - 1}(2026-12-06 법률 검토 AD-24 A·AD-25 A, 끝에 2026-12-10 통계 ST-38 B의 `EXPORT`와 2026-12-15 AD-52 A의 `ROLE_RESUMED`, 값 자리 {ADM_LATE2_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">SYS</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("ADMIN_POLICY")}</td><td>{ln("관리자 정책 기준값", "Administrator Policy Threshold")}</td><td class="ty">SYS</td><td class="n">N</td><td class="n">1차</td>'
         f'<td>{il("컬럼 없음 (애플리케이션·배치 판단 로직). 쓰는 테이블은 3장 값 행 설명 (CM-15 A)")}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += '<h2 class="g t">2. 코드 값 (SYS_CODE 행)</h2>'
def vtable(gid, gc, ko, ck, col, rows):
    s = f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {gid} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    s += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:19%"><col style="width:21%"><col style="width:31%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
          + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
          + th('SORT_SN','정렬') + '<th>차수</th>' + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for cid, cd, k, e, d, sn in rows:
        s += (f'<tr><td class="n">{cid}</td><td class="n">{gid}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
              f'<td class="n">{sn}</td><td class="n">{vph(col, cd)}</td><td class="n">Y</td>{CKS}</tr>')
    return s + '</table></div>'
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += vtable(GID[gc], gc, ko, ck, col, [(CODEID[(gc, v[0])], v[0], v[1], v[2], v[3], v[4]) for v in vals])
body += '<h2 class="g t">3. 관리자 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A).<br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 구현 제안값이던 [예]는 공통코드 CM-51 A로 확정했다. 허용 범위가 있으면 설명 끝에 적었고(CM-56 A) 시드의 <code>ATTR4_VAL</code>·<code>ATTR5_VAL</code>이 된다. 삭제에 쓰는 보관 기간은 관리자 화면 값 수정 허용 여부가 N이다 (구현 IM-571 B).</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · ADMIN_POLICY — 관리자 정책 기준값 <span style="font-weight:400;color:#666">· 소유 SYS · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("ADMIN_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v + (" [예]" if "[예]" in desc else ""))}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">INTEGER</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 관리자 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['ADMIN_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('ADMIN_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {f'{PII_GROUP}.{v[0]}': CODEID[(PII_GROUP, v[0])] for v in CODES[PII_COL]}}, open(os.path.join(OUT, 'code_ids_adm.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
