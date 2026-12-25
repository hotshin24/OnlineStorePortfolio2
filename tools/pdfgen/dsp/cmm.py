# 전시(마케팅·전시 묶음, 접두어 PRM) 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_dsp.json을 만든다 (2026-12-07 전시 설계, PM-50~PM-100, prm/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> <sys> <bat> <ntf> <clm> <프로모션 prm>
# <정의서 출력 폴더>에 cmm.html과 code_ids_dsp.json을 쓴다. dsp/render.py가 같은 폴더의 code_ids_dsp.json을 읽는다.
# 번호는 시스템 늦은 블록 4(값 103181~103220) 다음 블록에서 받고 시작 번호를 고정한다(DSP_FIRST_G·C): 그룹 1701~1720, 값 103221~103360.
# 전시 정책 그룹 DISPLAY_POLICY(CM-15 A~CM-17 A 형식)도 같은 블록에서 받는다.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY, LATE_VALS, LATE_VALS3
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[5], encoding='utf-8')); ORD = _ORDJ['groups']
_PAYJ = json.load(open(sys.argv[6], encoding='utf-8')); PAY = _PAYJ['groups']
INV = json.load(open(sys.argv[7], encoding='utf-8'))['groups']
WMS = json.load(open(sys.argv[8], encoding='utf-8'))['groups']
CMMJ = json.load(open(sys.argv[9], encoding='utf-8'))['groups']
ADMJ = json.load(open(sys.argv[10], encoding='utf-8')); ADM = ADMJ['groups']
SYSG = json.load(open(sys.argv[11], encoding='utf-8'))['groups']
BATG = json.load(open(sys.argv[12], encoding='utf-8'))['groups']
NTFG = json.load(open(sys.argv[13], encoding='utf-8'))['groups']
CLMG = json.load(open(sys.argv[14], encoding='utf-8'))['groups']
PRMG = json.load(open(sys.argv[15], encoding='utf-8'))['groups']

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 4단계 마케팅·전시·고객 지원 2026-12-15)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
      for c in cs:
        if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
# 다른 도메인 그룹 재사용 (원래 번호): 대상 성별·아웃박스 상태는 상품 그룹, 포함·제외는 프로모션 그룹
PRD_REUSE = {'TARGET_GENDER_CD': 'TARGET_GENDER', 'AUTO_TARGET_GENDER_CD': 'TARGET_GENDER', 'OUTBOX_PROCESS_STATUS_CD': 'OUTBOX_PROCESS_STATUS'}
PRM_REUSE = {'INCLUSION_TYPE_CD': 'DISCOUNT_TARGET_INCLUSION'}
SAME = {}  # 전시 안 재사용
GROUP_NAME = {'DEFAULT_SORT_METHOD_CD': 'DISPLAY_SORT_METHOD', 'STOP_REASON_CD': 'DISPLAY_CATEGORY_STOP_REASON', 'RULE_CONDITION_TYPE_CD': 'DISPLAY_RULE_CONDITION_TYPE',
              'MAPPING_SOURCE_CD': 'DISPLAY_MAPPING_SOURCE', 'MAPPING_EVENT_SOURCE_CD': 'DISPLAY_MAPPING_EVENT_SOURCE', 'COMPOSITION_METHOD_CD': 'EXHIBITION_COMPOSITION_METHOD',
              'PAGE_TYPE_CD': 'DISPLAY_PAGE_TYPE', 'SECTION_TYPE_CD': 'DISPLAY_SECTION_TYPE', 'CONTENT_TYPE_CD': 'EDITORIAL_CONTENT_TYPE', 'AUDIENCE_TYPE_CD': 'DISPLAY_AUDIENCE_TYPE',
              'DICTIONARY_TYPE_CD': 'SEARCH_DICTIONARY_TYPE', 'BLOCKED_REASON_CD': 'BLOCKED_KEYWORD_REASON', 'DICTIONARY_STATUS_CD': 'SEARCH_DICTIONARY_STATUS', 'MATCH_METHOD_CD': 'KEYWORD_MATCH_METHOD'}
MBR_REUSE, PAY_REUSE = PRD_REUSE, PRM_REUSE
for c, g in PRD_REUSE.items(): assert list(PRD[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in PRM_REUSE.items(): assert list(PRMG[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, s in SAME.items(): assert [v[0] for v in CODES[s]] == [v[0] for v in CODES[c]], (c, s)

def vph(col, code): return _PP.earliest([CODE_PHASE.get((col, code), cphase(t, c[0])) for t, c in USES[col]]) if col else DPH  # 값 차수는 기능 차수 (차수-8 A)
DPH = '3차'  # 컬럼 없는 그룹·정책 그룹 차수

G = []
for col in USES:
    if col in MBR_REUSE or col in PAY_REUSE or col in SAME: continue
    gc = GROUP_NAME.get(col, col[:-3])
    uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    ucols = uses + [(t, c) for rc, s in SAME.items() if s == col for t, c in USES[rc]]
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    cols = ', '.join(f'`{t}.{c[0]}`' for t, c in ucols)
    G.append((gc, col, ko, en, cols, ck, _PP.earliest(cphase(t, c[0]) for t, c in ucols), [(v[0], v[1], v[2], v[3], v[4]) for v in CODES[col]]))
assert len({x[0] for x in G}) == len(G)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS) | set(CMMJ) | set(ADM) | set(SYSG) | set(BATG) | set(NTFG) | set(CLMG) | set(PRMG) | {'DISPLAY_POLICY'})
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = (list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values())
       + list(CMMJ.values()) + list(ADM.values()) + list(SYSG.values()) + list(BATG.values()) + list(NTFG.values()) + list(CLMG.values()) + list(PRMG.values())
       + [{'gid': 0, 'codes': ADMJ['added_values']}, {'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}])
MG = max(v['gid'] for v in ALL if v['gid'] < 1701); MC = max(x for v in ALL for x in v['codes'].values() if x < 103221)  # 자기 블록 앞 번호만
# 시작 번호 고정: 프로모션 그룹(1681~1700) 다음, 시스템 늦은 블록 4 값 자리(103220) 다음.
PRM_FIRST_G, PRM_FIRST_C = 1701, 103221
PRM_LAST_G, PRM_LAST_C = 1720, 103360
g, c = PRM_FIRST_G, PRM_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
NEW3 = ('PUBLISH_CHANGE_REASON', 'PUBLISH_END_REASON', 'BLOCKED_KEYWORD_REASON', 'SEARCH_DICTIONARY_STATUS', 'KEYWORD_MATCH_METHOD', 'BANNER_LAYOUT')  # 2026-12-25 PM-406 A로 새로 생긴 그룹. 기존 번호를 지키려고 3차 새 블록에서 받는다
for x in G:
    if x[0] in NEW3: continue
    GID[x[0]] = g; g += 1
    if x[1] == 'CONTENT_TYPE_CD':   # 스냅·영상을 빼도 번호 자리는 비워 둔다 (PM-404 B)
        CODEID[(x[0], 'LOOK')], CODEID[(x[0], 'MAGAZINE')] = c + 1, c + 2; c += 4; continue
    if x[1] == 'SECTION_TYPE_CD':   # 콘텐츠 목록을 빼도 번호 자리는 비워 둔다 (PM-199 A)
        for v, k in (('BANNER', 0), ('PRODUCT_LIST', 1), ('EXHIBITION_LIST', 2), ('TEXT', 4), ('AUTO', 5)): CODEID[(x[0], v)] = c + k
        c += 6; continue
    for v in x[7]:
        if (x[1], v[0]) in LATE_VALS + LATE_VALS3 + [('AUDIENCE_TYPE_CD', 'MEMBER_TAG')]: continue
        CODEID[(x[0], v[0])] = c; c += 1
PGID = g; g += 1
for r in POLICY:
    CODEID[('DISPLAY_POLICY', r[0])] = c; c += 1
assert c - 1 <= PRM_LAST_C, f'전시 코드 값이 블록 값 자리({PRM_LAST_C})를 넘음'
assert g - 1 <= PRM_LAST_G, f'전시 그룹 블록({PRM_FIRST_G}~{PRM_LAST_G})을 넘음'
LG, LC = g - 1, c - 1
LATE_FIRST_C = 103361  # 리뷰 블록 첫 값 자리 (리뷰 PM-142 A, rvw/cmm.py는 103362부터)
for k, (col, v) in enumerate(LATE_VALS):
    gname = next(x[0] for x in G if x[1] == col)
    CODEID[(gname, v)] = LATE_FIRST_C + k
# 3차 새 블록 (2026-12-25, 2번이 나눔: 그룹 2071~2100, 값 105401~105560 가운데 전시가 2076~2080, 105421~105440을 쓴다)
_g3, _c3 = 2076, 105421
for (col, v) in LATE_VALS3:
    CODEID[(next(x[0] for x in G if x[1] == col), v)] = _c3; _c3 += 1
for x in G:
    if x[0] in NEW3 and x[1] not in ('BLOCKED_REASON_CD', 'DICTIONARY_STATUS_CD', 'MATCH_METHOD_CD', 'BANNER_LAYOUT_CD'):
        GID[x[0]] = _g3; _g3 += 1
        for v in x[7]: CODEID[(x[0], v[0])] = _c3; _c3 += 1
GID['BLOCKED_KEYWORD_REASON'] = 2167   # 9번 몫 그룹 2161~2220, 값 106001~106400 (PM-419 A)
for _k, _v in enumerate(('PROFANITY', 'SEXUAL', 'HATE', 'ILLEGAL_ADVERTISEMENT')): CODEID[('BLOCKED_KEYWORD_REASON', _v)] = 106034 + _k
CODEID[('EDITORIAL_CONTENT_TYPE', 'LOOKBOOK')] = 106038
GID['BANNER_LAYOUT'] = 2170   # PM-199 A
CODEID[('DISPLAY_AUDIENCE_TYPE', 'MEMBER_TAG')] = 106102   # C-401 A
for _k, _v in enumerate(('HERO', 'IMAGE_LEFT', 'IMAGE_RIGHT', 'TILE')): CODEID[('BANNER_LAYOUT', _v)] = 106046 + _k
GID['SEARCH_DICTIONARY_STATUS'], GID['KEYWORD_MATCH_METHOD'] = 2168, 2169   # IM-1421 A
for _k, _v in enumerate((('SEARCH_DICTIONARY_STATUS', 'REVIEW_REQUESTED'), ('SEARCH_DICTIONARY_STATUS', 'ACTIVE'), ('SEARCH_DICTIONARY_STATUS', 'REJECTED'), ('SEARCH_DICTIONARY_STATUS', 'ENDED'), ('KEYWORD_MATCH_METHOD', 'EXACT_WORD'), ('KEYWORD_MATCH_METHOD', 'CONTAINS'))): CODEID[_v] = 106039 + _k
assert _g3 - 1 <= 2080 and _c3 - 1 <= 105440, '전시 3차 블록을 넘음'
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= PRM_LAST_G)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= PRM_LAST_C or LATE_FIRST_C <= x < LATE_FIRST_C + len(LATE_VALS))
assert not _og and not _oc, f'다른 도메인 번호가 전시 블록(그룹 {G0}~{PRM_LAST_G}, 값 {C0}~{PRM_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'

COLMAP = {}
for x in G: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, gname in PRD_REUSE.items(): COLMAP[col] = dict(PRD[gname]['codes'])
for col, gname in PRM_REUSE.items(): COLMAP[col] = dict(PRMG[gname]['codes'])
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
NV = len(CODEID)
NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이고, 다른 도메인과 겹치기 쉬운 이름은 `DISPLAY_`·`EXHIBITION_`·`SEARCH_` 접두어를 붙였다(`GROUP_NAME`, 생성기가 14개 도메인 그룹 이름과 겹치지 않는지 검사).'),
 ('다른 도메인 재사용', '편입 규칙 성별은 상품 `TARGET_GENDER`, 편입 아웃박스 상태는 상품 `OUTBOX_PROCESS_STATUS`, 포함·제외는 프로모션 `DISCOUNT_TARGET_INCLUSION`을 재사용해 원래 번호를 쓴다. 메인의 신상품 줄 성별도 `TARGET_GENDER`를 쓴다.'),
 ('정책값 [미정]', f'전시 정책 그룹 `DISPLAY_POLICY` 값 {NPV}개는 모두 제안값이고 {NPU}개는 값을 정하지 않아 `ATTR1_VAL`을 비웠다 (CM-26 A).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 전시 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-07 · 전시 컬럼 검토 PM-50~PM-100 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 + 전시 정책 그룹 1개 · 새 코드 값 {NV - NPV}개 + 정책값 {NPV}개 · 다른 도메인 그룹 재사용 3개(상품 <code>TARGET_GENDER</code>·<code>OUTBOX_PROCESS_STATUS</code>, 프로모션 <code>DISCOUNT_TARGET_INCLUSION</code>, 원래 번호)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 모든 테이블이 3차라 그룹 차수는 모두 3차다 (PM-92 A, 차수-2 A).<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 전시 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드·관리자·시스템·배치·알림·클레임·프로모션 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 시스템 늦은 블록 4 값 자리 103220까지)를 넣은 뒤, 전시 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 {PRM_LAST_G}까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {PRM_LAST_C}까지). 다 매긴 뒤 더한 값 {len(LATE_VALS)}개(공지 유형 <code>REVIEW_POLICY</code>, 리뷰 PM-142 A)는 기존 번호를 지키려고 리뷰 블록 첫 자리 {LATE_FIRST_C}에서 받았다.</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">PRM</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("DISPLAY_POLICY")}</td><td>{ln("전시 정책 기준값", "Display Policy Threshold")}</td><td class="ty">PRM</td><td class="n">N</td><td class="n">3차</td>'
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
body += '<h2 class="g t">3. 전시 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A). <br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 나머지는 질문 표·예시의 값이다.</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · DISPLAY_POLICY — 전시 정책 기준값 <span style="font-weight:400;color:#666">· 소유 PRM · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("DISPLAY_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{"DECIMAL" if u == "PERCENT" else "INTEGER"}</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 전시 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['DISPLAY_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('DISPLAY_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {}}, open(os.path.join(OUT, 'code_ids_dsp.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
