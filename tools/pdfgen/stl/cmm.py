# 정산(공급·정산 묶음, 접두어 SCM_SETTLEMENT_) 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_stl.json을 만든다 (2026-12-12 정산 설계, WC-14~WC-72, cs/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> <sys> <bat> <ntf> <clm> <prm> <dsp> <rvw> <고객센터 cs> <통계 stat>
# <정의서 출력 폴더>에 cmm.html과 code_ids_stl.json을 쓴다. stl/render.py가 같은 폴더의 code_ids_stl.json을 읽는다.
# 번호는 통계 블록(그룹 1761~1780, 값 103721~103760)과 창고 늦은 값 블록 2(103761~103780) 다음 블록에서 받고 시작 번호를 고정한다: 그룹 1781~1820, 값 103781~104020. 다음 빈 블록은 그룹 1821, 값 104021부터.
# 회원 보유 사유 그룹 PII_RETENTION_REASON에 더하는 값 2개(WC-56 A, 운영 기반·회원 넘김)와 컬럼 CHECK 없는 그룹 2개, 정책 그룹 SETTLEMENT_POLICY도 같은 블록.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, POLICY, EXTRA_GROUPS, REUSE, PII_NEW, LATE_VALS, P4_LATE_GROUPS, P4_LATE_VALS, P4_LATE_VALS2, P4_LATE_GROUPS2, P4_LATE_VALS3, P4_LATE_VALS4, P4_FIXED_GROUPS
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
_J = [json.load(open(p, encoding='utf-8')) for p in sys.argv[3:20]]
assert len(_J) == 17, '다른 도메인 code_ids 17개(prd~stat)가 모두 있어야 한다'
PRD = _J[0]['groups']; PAY = _J[3]['groups']
_src = lambda d: {'MBR': MBR, 'PRD': PRD, 'PAY': PAY}[d]

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
        for c in cs:
            if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
for c, (d, g) in REUSE.items():  # 값 목록이 원래 그룹과 같은지
    src = _src(d)[g]['codes']
    assert list(src) == [v[0] for v in CODES[c]], (c, g, list(src), [v[0] for v in CODES[c]])
GROUP_NAME = {}  # 그룹 이름은 컬럼 이름에서 _CD를 뺀 것. 다른 도메인과 겹치면 여기에 다른 이름을 준다
for c in CODES:
    n = c[:-3]
    if n in {'ACCOUNT', 'COST'}: GROUP_NAME[c] = 'SETTLEMENT_' + n
GROUP_NAME.update({})
def vph(col, code): return DPH
DPH = '4차'  # 모든 테이블이 4차 (차수-2 A, 5단계 공급·정산 2026-12-15)
G = []
for col in USES:
    if col in REUSE: continue
    gc = GROUP_NAME.get(col, col[:-3]); uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    cols = ', '.join(f'`{t}.{c[0]}`' for t, c in uses)
    G.append((gc, col, ko, en, cols, 'Y' if any('CK' in c[6] for _, c in uses) else 'N', DPH, [(v[0], v[1], v[2], v[3], v[4]) for v in CODES[col]]))
for gc, ko, en, basis, desc, vs in EXTRA_GROUPS:  # CHECK 없는 그룹 (WC-22 A, WC-36 A)
    G.append((gc, None, ko, en, f'{desc} ({basis})', 'N', DPH, vs))
assert len({x[0] for x in G}) == len(G)
_names = set(MBR) | {n for j in _J for n in j['groups']}
_clash = ({x[0] for x in G} | {'SETTLEMENT_POLICY'}) & _names
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
_ALLG = [v['gid'] for v in MBR.values()] + [v['gid'] for j in _J for v in j['groups'].values()]
_ALLC = [x for v in MBR.values() for x in v['codes'].values()] + [x for j in _J for v in j['groups'].values() for x in v['codes'].values()]
for j in _J:
    _ALLC += list(j.get('added_values', {}).values()) + list(j.get('pii_values', {}).get('codes', {}).values())
FIRST_G, FIRST_C, LAST_G, LAST_C = 1781, 103781, 1820, 104020
assert not [x for x in _ALLG if FIRST_G <= x <= LAST_G] and not [x for x in _ALLC if FIRST_C <= x <= LAST_C], '다른 도메인 번호가 정산 블록과 겹침'
MG = max(x for x in _ALLG if x < FIRST_G); MC = max(x for x in _ALLC if x < FIRST_C)
g, c = FIRST_G, FIRST_C
GID, CODEID = {}, {}
for x in G:
    if x[1] in P4_LATE_GROUPS + P4_LATE_GROUPS2 + tuple(P4_FIXED_GROUPS): continue
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[0], v[0]) not in LATE_VALS and (x[0], v[0]) not in P4_LATE_VALS + P4_LATE_VALS2 + P4_LATE_VALS3 + P4_LATE_VALS4: CODEID[(x[0], v[0])] = c; c += 1
PGID = g; g += 1
for r in POLICY:
    if ('SETTLEMENT_POLICY', r[0]) not in LATE_VALS + P4_LATE_VALS4: CODEID[('SETTLEMENT_POLICY', r[0])] = c; c += 1
ADDID = {}
for v in PII_NEW: ADDID[v[0]] = c; c += 1
for k in LATE_VALS: CODEID[k] = c; c += 1  # WC-59~WC-66으로 나중에 더한 값 (기존 번호 그대로)
for k in P4_LATE_VALS: CODEID[k] = c; c += 1  # 2026-12-25 4차 확정
for n in P4_LATE_GROUPS:
    x = next(y for y in G if y[1] == n); GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[0], v[0]) not in P4_LATE_VALS4: CODEID[(x[0], v[0])] = c; c += 1
for k in P4_LATE_VALS2: CODEID[k] = c; c += 1  # WC-445 조건부 A
for n in P4_LATE_GROUPS2:  # IM-1603 A
    x = next(y for y in G if y[1] == n); GID[x[0]] = g; g += 1
    for v in x[7]: CODEID[(x[0], v[0])] = c; c += 1
for k in P4_LATE_VALS3: CODEID[k] = c; c += 1  # WC-458 A
for k in P4_LATE_VALS4: CODEID[k] = c; c += 1  # WC-459 B, WC-461 A
for n, (fg, fc) in P4_FIXED_GROUPS.items():  # WC-460 A
    x = next(y for y in G if y[1] == n); GID[x[0]] = fg
    for i, v in enumerate(x[7]): CODEID[(x[0], v[0])] = fc + i
assert not {q[0] for q in P4_FIXED_GROUPS.values()} & set(_ALLG) and not [i for i in _ALLC if 106684 <= i <= 106688], '번호표의 번호가 겹침'
assert c - 1 <= LAST_C and g - 1 <= LAST_G, '정산 블록을 넘음'
LG, LC = g - 1, c - 1
COLMAP = {x[1]: {v[0]: CODEID[(x[0], v[0])] for v in x[7]} for x in G if x[1]}
for col, (d, gr) in REUSE.items(): COLMAP[col] = dict(_src(d)[gr]['codes'])
COLMAP['PII_RETENTION_REASON_CD'] = dict(ADDID)

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정|가정)\]', r'<span class="warn">[\1]</span>', s)
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p): return html.escape(p).replace('_', '_<wbr>')
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
CKS = '<td class="ck">☐</td><td class="memo"></td>'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'prd', 'style.css'), encoding='utf-8').read()
NV = LC - FIRST_C + 1
NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이고, 다른 도메인과 겹치는 것만 `GROUP_NAME`으로 바꿨다(생성기가 18개 부의 그룹 이름과 겹치지 않는지 검사).'),
 ('다른 도메인 재사용', '판매 채널·결제 수단·카드사는 회원, 과세 유형은 상품 그룹을 재사용해 원래 번호를 쓴다.'),
 ('전기 계정 [제안]', '`SETTLEMENT_ACCOUNT` 18개는 반영 때 넣은 예시다 (WC-22 A). 회계 시스템 계정 번호와 목록은 [확인 필요: 회계].'),
 ('회사 계좌 [제안]', '`COMPANY_BANK_ACCOUNT` 2개는 예시다 (WC-36 A). 은행과 마스킹 계좌번호는 실제 계좌를 정할 때 `ATTR`에 넣는다.'),
 ('보유 사유 값 2개', f'`AFFILIATE_CONTRACT`·`AFFILIATE_TAX_RECORD`는 회원 그룹 `PII_RETENTION_REASON`에 더하는 값이라 번호만 정산 블록에서 받았다({", ".join(str(x) for x in ADDID.values())}, WC-56 A).'),
 ('정책값', f'정산 정책 그룹 `SETTLEMENT_POLICY` 값 {NPV}개 중 [미정] {NPU}개 (CM-26 A).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 정산 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-12 · 정산 컬럼 검토 WC-14~WC-72 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개(CHECK 없는 전기 계정·회사 계좌 그룹 포함) + 정산 정책 그룹 1개 · 새 코드 값 {NV - NPV}개(보유 사유 그룹에 더하는 2개 포함) + 정책값 {NPV}개 · 다른 도메인 그룹 재사용 4개(회원 3, 상품 1, 원래 번호)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 모든 테이블이 4차라 그룹·값 차수는 모두 4차다 (WC-15 A, 차수-2 A).<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 정산 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 6개 도메인과 창고·운영 기반·마케팅·전시·고객 지원 묶음 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 통계 블록 값 자리 103760까지)를 넣은 뒤, 정산 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {FIRST_G}~{LG}(그룹 자리 {LAST_G}까지), <code>CODE_ID</code> {FIRST_C}~{LC}(값 자리 {LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">SCM</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("SETTLEMENT_POLICY")}</td><td>{ln("정산 정책 기준값", "Settlement Policy Threshold")}</td><td class="ty">SCM</td><td class="n">N</td><td class="n">4차</td>'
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
body += ('<h2 class="g t">3. 다른 도메인 그룹에 더하는 값</h2><div class="box">회원 개인정보 보유 사유 그룹 <code>PII_RETENTION_REASON</code>(그룹 ID ' + str(MBR['PII_RETENTION_REASON']['gid']) + ')에 더한다. 회원·시스템 문서 반영은 넘김 사항이다 (WC-56 A).</div>'
         + vtable(MBR['PII_RETENTION_REASON']['gid'], 'PII_RETENTION_REASON', '개인정보 보유 사유 (회원 그룹)', 'N', 'PII_RETENTION_REASON_CD', [(ADDID[v[0]], v[0], v[1], v[2], v[3], v[4]) for v in PII_NEW]))
body += '<h2 class="g t">4. 정산 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A). <br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 나머지는 질문 표·예시의 값이다.</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · SETTLEMENT_POLICY — 정산 정책 기준값 <span style="font-weight:400;color:#666">· 소유 SCM · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("SETTLEMENT_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{"DECIMAL" if u == "PERCENT" else "YN" if k.endswith("_YN") else "INTEGER"}</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 정산 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['SETTLEMENT_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('SETTLEMENT_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {f'PII_RETENTION_REASON_CD:{v}': i for v, i in ADDID.items()}}, open(os.path.join(OUT, 'code_ids_stl.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', FIRST_G, LG, 'cid', FIRST_C, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
