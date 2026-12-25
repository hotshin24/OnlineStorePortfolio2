import os as _o2, sys as _s2; _s2.path.insert(0, _o2.path.join(_o2.path.dirname(_o2.path.abspath(__file__)), '..', 'util')); from shared_groups import SHARED_SYS, SEED_NOTE, owner as _own, fmt as _fmt
# 상품 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_prd.json을 만든다.
# 사용: python3 cmm.py <출력.html> <회원 code_ids.json>
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, REUSE, GROUP_NAME, NEW_GROUPS_EXTRA, ATTRS, TABLE_GROUPS, JSON_CODES, FILE_CODES, POLICY_GROUPS
OUT, MBR_IDS = sys.argv[1], json.load(open(sys.argv[2], encoding='utf-8'))

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
# PC-294 A: 판매 상세는 스타일에서 옮긴 컬럼이라 번호를 매길 때 스타일 바로 뒤에 둔다(콘텐츠보다 앞, 옮기기 전 CODE_ID를 그대로 지킴)
ORDER.remove(_by['PRD_STYLE_SALE_DETAIL']); ORDER.insert(ORDER.index(_by['PRD_STYLE']) + 1, _by['PRD_STYLE_SALE_DETAIL'])
USES = {}
for t in ORDER:
    for g, cs in t['cols']:
        for c in cs:
            if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
            if c[0] in JSON_CODES: USES.setdefault(JSON_CODES[c[0]], []).append((t['t'], c))
            if c[0] in FILE_CODES: USES.setdefault(c[0], []).append((t['t'], c))
JSON_NAME = {'FIBER_CD': ('섬유 소재', 'Fiber Material'), 'CARE_SYMBOL_CD': ('세탁·취급 기호', 'Care Symbol'), 'MEASUREMENT_PART_CD': ('측정 부위', 'Measurement Part')}
# 새 그룹 (문서 순서 = 컬럼이 처음 나오는 순서)
G = []
for col, uses in USES.items():
    if col in REUSE: continue
    if col in FILE_CODES:
        fg = FILE_CODES[col]
        G.append((fg[0], fg[1], fg[2], ', '.join(f'`{t}.{c[0]}`' for t, c in uses) + ' 외 생산·소싱 도메인', 'N', [], [])); continue
    gc = GROUP_NAME.get(col, col[:-3])
    _dup = next((i for i, y in enumerate(G) if y[0] == gc), None)
    if _dup is not None:  # 이름이 다른 컬럼이 같은 상품 그룹을 함께 씀 (소분류 기본 박스 규격 → BOX_SIZE, PC-220 A)
        y = G[_dup]; G[_dup] = (y[0], y[1], y[2], y[3] + ', ' + ', '.join(f'`{t}.{c[0]}`' for t, c in uses), y[4], y[5], y[6]); continue
    ko = re.sub(r'\s*코드$', '', uses[0][1][1]); en = re.sub(r'\s*Code$', '', uses[0][1][2])
    if col in JSON_NAME and not any(c[0] == col for _, c in uses): ko, en = JSON_NAME[col]
    at, av = ATTRS.get(col, ([], {}))
    vals = [(v[0], v[1], v[2], v[3], av.get(v[0], [''] * len(at))) for v in CODES[col]]
    G.append((gc, ko, en, ', '.join(f'`{t}.{c[0]}`' + (' (JSON 안의 값)' if c[0] in JSON_CODES else '') for t, c in uses), 'N' if all(c[0] in JSON_CODES for _, c in uses) else 'Y', at, vals))
    if col == 'SIZE_SYSTEM_CD':
        for gc2, ko2, en2, d2, vs in NEW_GROUPS_EXTRA:
            G.append((gc2, ko2, en2, d2 + ' · `PRD_SKU.SIZE_CD` 등', 'N', [], [(v[0], v[1], v[2], v[3], []) for v in vs]))
for gc2, ko2, en2, d2, at2, vs in POLICY_GROUPS:
    G.append((gc2, ko2, en2, d2, 'N', at2, [(v[0], v[1], v[2], v[3], v[4]) for v in vs]))
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 1)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
assert not ({x[0] for x in G} & set(MBR_IDS)), {x[0] for x in G} & set(MBR_IDS)
# 가상 ID: 회원 도메인 마지막 번호 다음 CACHE 20 블록부터 (V4 마이그레이션 가정)
def nxt_block(last, start, cache=20): return start + ((last - start) // cache + 1) * cache
# 회원 V5(2026-11-30 C-131·C-135, 그룹 1121~·값 101041~)는 상품 뒤에 넣었으므로 상품 시작값 계산에서 뺀다
MG = max(v['gid'] for v in MBR_IDS.values() if v['gid'] < 1081); MC = max(x for v in MBR_IDS.values() for x in v['codes'].values() if x < 100601)
g, c = nxt_block(MG, 1001), nxt_block(MC, 100001)
G0, C0 = g, c
GID, CODEID, FSTART = {}, {}, {}
# 나중에 더한 상품 그룹: 기존 상품 ID와 회원 V5(그룹 1121~1122, 값 101041~101058)를 밀지 않게 회원 마지막 번호 뒤 블록에서 받는다 (2026-11-30 PC-95 B)
PRD_LATE = ['STYLE_COMPOSITION_TYPE', 'PREORDER_SUSPENSION_REASON']  # PC-130 A 그룹도 늦은 블록 (2026-12-04)
PRD_LATE_VALS = [('MEDIA_TYPE', 'SWATCH')]  # 기존 그룹에 나중에 더한 값: 뒤 값 ID를 밀지 않게 늦은 블록에서 받는다 (PC-134 A)
# 두 번째 늦은 블록 (2026-12-04 PC-153~PC-165): 첫 늦은 블록의 값 자리(101061~101080)가 회원 V6(101081~) 앞에서 모자라 회원 V7(그룹 1181~1183, 값 101101~101119) 뒤 블록에서 받는다.
# 회원이 V8 블록을 더하면 이 블록(그룹 1201~, 값 101121~) 뒤에서 받는다 (cmm/cmm.py PRD_LATE2_FIRST_G·PRD_LATE2_FIRST_C)
PRD_LATE2 = ['SET_COMPONENT_ROLE', 'BREAKDOWN_LABEL_ACTION', 'REPACK_LABEL_ACTION']
PRD_LATE2_VALS = [('PRICE_CHANGE_REASON', 'EXTRA_PRICE_CHANGE')]
# 같은 블록에서 위 값 뒤에 이어 받는 그룹 (2026-12-04 PC-167~PC-178 A, 미디어 종류·검수·중지·계보, 외부 게시 건): 그룹 1204~, 값 101135~. 위 두 목록 뒤에 붙여 기존 ID를 밀지 않는다.
PRD_LATE3 = ['MEDIA_KIND', 'MEDIA_FILE_REVIEW_STATUS', 'MEDIA_USAGE_STOP_REASON', 'MEDIA_DERIVATIVE_TYPE',
             'MEDIA_USAGE_PURPOSE', 'MEDIA_USAGE_CHANNEL', 'MEDIA_USAGE_PLACEMENT', 'MEDIA_USAGE_STATUS', 'MEDIA_TAKEDOWN_REASON',
             # PC-182~PC-189 A (2026-12-04): 가격 종료 변경 유형·사유·처리 상태·반영하지 않은 사유, 할인 한도 출처 (그룹 1213~1217, 값 101174~)
             'PRICE_APPLY_END_CHANGE_TYPE', 'PRICE_APPLY_END_CHANGE_REASON', 'PRICE_APPLY_END_CHANGE_STATUS', 'PRICE_APPLY_END_CHANGE_FAILURE_REASON', 'DISCOUNT_LIMIT_SOURCE',
             # PC-197·PC-199·PC-200 A (2026-12-04): 표시 대상 범위, 표시 내용 변경 사유, 표시 종료 사유 (그룹 1218~1220)
             'STYLE_DISPLAY_SCOPE', 'STYLE_DISPLAY_CHANGE_REASON', 'STYLE_DISPLAY_END_REASON']
# 같은 블록에서 위 그룹들 뒤에 이어 받는 기존 그룹의 새 값 (2026-12-04 PC-205 A 표시 내용 유형 4개)
PRD_LATE3_VALS = [('STYLE_DISPLAY_CONTENT_TYPE', 'FUNCTIONAL_CLAIM'), ('STYLE_DISPLAY_CONTENT_TYPE', 'PRODUCT_NAME'), ('STYLE_DISPLAY_CONTENT_TYPE', 'MEDIA_GALLERY'), ('STYLE_DISPLAY_CONTENT_TYPE', 'SIZE_GUIDE')]
# 같은 블록에서 위 값 뒤에 이어 받는 그룹 (2026-12-04 PC-213 A 관리 분류 사용 중지 사유, 그룹 1221, 값 101211~). PRD_LATE3에 넣으면 위 값 ID가 밀린다.
PRD_LATE4 = ['CATEGORY_STOP_REASON']
# PC-222·PC-226 A (2026-12-05): 브랜드 행 구분, 브랜드 사용 중지 사유. PRD_LATE4 뒤 값 자리(101216~101220)가 5개뿐이고 101221부터는 배송 블록(그룹 1241~1289, 값 101221~101466)이라
# 배송 블록 다음 20 단위 블록(그룹 1301~, 값 101481~)에서 받는다. 배송 블록 시작은 dlv/cmm.py가 고정한다(DLV_FIRST_G·DLV_FIRST_C), 겹치면 그쪽 assert로 멈춘다
PRD_LATE5 = ['BRAND_TYPE', 'BRAND_STOP_REASON',
             # PC-240·PC-241 A (2026-12-05): 시즌 운영 상태, 시즌 마감·취소 사유 (그룹 1303~1304, 값 101488~101496). 이 블록은 주문 블록(그룹 1321~, 값 101501~, ord/cmm.py ORD_FIRST_G·C) 앞까지
             'SEASON_STATUS', 'SEASON_END_REASON']
PRD_LATE5_FIRST_G, PRD_LATE5_FIRST_C = 1301, 101481
# PC-251·PC-257·PC-259·PC-261·PC-262 A (2026-12-05): 컬러 마스터 보강 그룹 7개(값 24개). PRD_LATE5 남은 값 자리(101497~101500)가 4개뿐이라
# 결제 블록(그룹 1361~1429, 값 101661~101984, pay/cmm.py PAY_FIRST_G·C) 다음 20 단위 블록(그룹 1441~1460, 값은 24개라 두 블록 102001~102040)에서 받는다. 결제가 이 번호까지 자라면 pay/cmm.py 겹침 검사로 멈춘다
PRD_LATE6 = ['COLOR_PALETTE_TYPE', 'COLOR_LIGHTNESS_BAND', 'COLOR_SATURATION_BAND', 'COLOR_UNDERTONE', 'COLOR_STOP_REASON', 'EXTERNAL_COLOR_STANDARD', 'COLOR_MEASUREMENT_CONDITION']
PRD_LATE6_FIRST_G, PRD_LATE6_FIRST_C = 1441, 102001
# PC-267 A (2026-12-05): 기존 그룹에 더한 할인 근거 변경 값 2개. 같은 블록에서 컬러 값 뒤(102025~)에 받는다
PRD_LATE6_VALS = [('PRICE_REVOCATION_REASON', 'DISCOUNT_BASIS_CHANGED'), ('PRICE_APPLY_END_CHANGE_FAILURE_REASON', 'DISCOUNT_BASIS_CHANGED'),
                  ('PRICE_REVOCATION_REASON', 'DISCOUNT_BASIS_AUTO_REVOKED'),  # PC-279 A: 102027
                  ('PRICE_REVOCATION_REASON', 'APPLY_PERIOD_EXPIRED')]  # PC-290 A: 102028
PRD_LATE7 = ['SALE_SUSPENSION_REASON']  # PC-346 A
PRD_LATE7_VALS = [('PRODUCT_POLICY', 'NOTICE_REGULATION_REVISION_DT'),  # 공통 CM-40 A
                  ('SEARCH_INDEX_EVENT_TYPE', 'SOLD_OUT')]  # PC-348 A: 102036
# PC-401 A (2026-12-25): 원단 조직·중지 사유, 기능성 표시 상태·중지 사유. 9번의 3차 새 블록(그룹 2171~2174, 값 106057~106076)에서 받는다
PRD_P3 = ['FABRIC_STRUCTURE', 'FABRIC_STOP_REASON', 'FUNCTIONAL_CLAIM_STATUS', 'FUNCTIONAL_CLAIM_STOP_REASON']
for x in G:
    if x[0] in PRD_LATE7 or x[0] in PRD_P3: continue
    if x[0] in PRD_LATE or x[0] in PRD_LATE2 or x[0] in PRD_LATE3 or x[0] in PRD_LATE4 or x[0] in PRD_LATE5 or x[0] in PRD_LATE6: continue
    GID[x[0]] = g; g += 1
    if not x[6]:
        n = next(f[3] for f in FILE_CODES.values() if f[0] == x[0]); FSTART[x[0]] = c; c += n; continue
    for v in x[6]:
        if (x[0], v[0]) in PRD_LATE_VALS or (x[0], v[0]) in PRD_LATE2_VALS or (x[0], v[0]) in PRD_LATE3_VALS or (x[0], v[0]) in PRD_LATE6_VALS or (x[0], v[0]) in PRD_LATE7_VALS: continue
        CODEID[(x[0], v[0])] = c; c += 1
LG, LC = g - 1, c - 1
# 회원 V6(2026-12-02 C-193 B, 그룹 1161~·값 101081~)는 이 블록 뒤에 넣었으므로 계산에서 뺀다 (cmm/cmm.py PRD_LATE_LAST_G·PRD_LATE_LAST_C)
lg = nxt_block(max(max(v['gid'] for v in MBR_IDS.values() if v['gid'] < 1141), LG), 1001); lc = nxt_block(max(max(x for v in MBR_IDS.values() for x in v['codes'].values() if x < 101061), LC), 100001)
NLATE = 0
for gc0 in PRD_LATE:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
for gc0, v0 in PRD_LATE_VALS:
    CODEID[(gc0, v0)] = lc; lc += 1; NLATE += 1
assert lc - 1 < 101081, '상품 첫 늦은 블록이 회원 V6 값과 겹침'
lg = nxt_block(max(v['gid'] for v in MBR_IDS.values() if v['gid'] < 1201), 1001); lc = nxt_block(max(x for v in MBR_IDS.values() for x in v['codes'].values() if x < 101121), 100001)
for gc0 in PRD_LATE2:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
for gc0, v0 in PRD_LATE2_VALS:
    CODEID[(gc0, v0)] = lc; lc += 1; NLATE += 1
for gc0 in PRD_LATE3:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
for gc0, v0 in PRD_LATE3_VALS:
    CODEID[(gc0, v0)] = lc; lc += 1; NLATE += 1
for gc0 in PRD_LATE4:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
assert lg - 1 < 1241 and lc - 1 < 101221, '상품 두 번째 늦은 블록이 배송 블록과 겹침'
lg, lc = PRD_LATE5_FIRST_G, PRD_LATE5_FIRST_C
for gc0 in PRD_LATE5:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
assert lg - 1 < 1321 and lc - 1 < 101501, '상품 PRD_LATE5 블록이 주문 블록(그룹 1321~, 값 101501~)과 겹침'
lg, lc = PRD_LATE6_FIRST_G, PRD_LATE6_FIRST_C
for gc0 in PRD_LATE6:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
for gc0, v0 in PRD_LATE6_VALS:
    CODEID[(gc0, v0)] = lc; lc += 1; NLATE += 1
# PC-346 A·공통 CM-40 A (2026-12-13): 판매 중지 사유 그룹 1개(1448, 값 102029~102034)와 상품 정책 그룹에 더한 값 1개(102035). 같은 블록에서 위 값 뒤에 받는다
for gc0 in PRD_LATE7:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
for gc0, v0 in PRD_LATE7_VALS:
    CODEID[(gc0, v0)] = lc; lc += 1; NLATE += 1
assert lg - 1 < 1461 and lc - 1 < 102041, '상품 PRD_LATE6 블록이 그룹 1441~1460·값 102001~102040을 넘음'
lg, lc = 2171, 106057
for gc0 in PRD_P3:
    x = next(y for y in G if y[0] == gc0); GID[gc0] = lg; lg += 1
    for v in x[6]: CODEID[(gc0, v[0])] = lc; lc += 1; NLATE += 1
assert lg == 2175 and lc == 106077, (lg, lc)
REUSED = [(gname, [col for col, gg in REUSE.items() if gg == gname]) for gname in sorted(set(REUSE.values()))]
SIZE_REUSE = ['TOP_SIZE', 'BOTTOM_SIZE', 'WAIST_SIZE', 'SHOE_SIZE']

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정|가정|예)\]', r'<span class="warn">[\1]</span>', s)
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p): return html.escape(p).replace('_', '_<wbr>')
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
CKS = '<td class="ck">☐</td><td class="memo"></td>'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'style.css'), encoding='utf-8').read()

CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다. 판매 상태만 회원·주문 상태와 구분하려고 `PRODUCT_SALE_STATUS`로 했다.'),
 ('회원 문서 수정', '컬럼 검토 PC-14 A로 `FIT`, `TOP_SIZE`, `BOTTOM_SIZE`, `WAIST_SIZE`, `SHOE_SIZE`를 함께 쓴다. 회원 공통코드 문서에서 소유 도메인 `MBR` → `CMM`, 그룹 이름의 “평소” 삭제, 설명에 상품 컬럼 추가, `FIT` CHECK 적용 Y를 반영해야 한다 (지시 때).'),
 ('사이즈 값 범위', '회원 사이즈 그룹은 회원이 고르는 값 범위다. 상품 사이즈(예: XXS, 3XL, 빅사이즈)가 더 넓으면 값을 추가해야 한다.'),
 ('결정에 없던 값', '컬러 계열, 섬유 소재, 세탁 기호, 측정 부위, 박스 규격, 두께감·신축성·비침·안감 단계, 가격 변경 사유 값은 결정 항목이 아니었다.'),
 ('세탁 기호 목록', 'KS K ISO 3758 기호 전체와 대조해 확정해야 한다.'),
 ('추가 속성', '관계 유형의 양방향 여부, 측정 부위별 사이즈 체계, 사이즈 체계의 값 그룹을 `ATTR1`에 담는 방식.'),
]
body = ('<h1>공통코드 (SYS_CODE) — 상품 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-24 · 상품 도메인 결정 1~53, 컬럼 검토 G-1·M-1~M-13·PC-1~PC-358, 법률 검토 L13~L18 기준 · 테이블 구조는 공통코드 정의서(<code>운영기반_컬럼정의서_검토용.pdf</code>)에 있다 · 그룹과 값은 모두 제안</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 · 새 코드 값 {LC - C0 + 1 + NLATE - sum(f[3] for f in FILE_CODES.values())}개 (국가 코드 파일 적재 제외) · 회원 도메인 그룹 재사용 {len(REUSED) + len(SIZE_REUSE)}개</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 그룹은 <code>CODE_GROUP_ID</code>, 값은 <code>CODE_ID</code>로 알려 주면 된다.<br>'
        '· 코드 저장 방식 A (2026-11-22): 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 노란 행 / 빨간 표시: 결정 항목에 없던 제안이거나 확인이 필요한 것.<br>· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
# 1. 그룹
body += '<h2 class="g t">1. 상품 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += (f'<div class="box">{il(SEED_NOTE)}</div>' '<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원 도메인 코드(그룹 1001~{MG}, 값 100001~{MC})를 넣은 뒤, 상품 도메인 마이그레이션(V4 가정)이 DB 재시작 뒤 새 캐시 블록(CACHE 20)에서 번호를 받는다고 가정했다.<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}, <code>CODE_ID</code> {C0}~{LC}.</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:16%"><col style="width:18%"><col style="width:6%"><col style="width:6%"><col style="width:11%"><col style="width:25%"><col style="width:4%"><col style="width:3%"><col style="width:6%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + th('ATTR1~5_NM','추가 속성 의미') + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, ko, en, cols, ck, attrs, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">{next((f[4] for f in FILE_CODES.values() if f[0] == gc), None) or ("SYS" if gc in SHARED_SYS else "MBR" if all(u.startswith("`MBR_") for u in cols.split(", ")) else "PRD")}</td><td class="n">{ck}</td>'
             f'<td>{"<br>".join(f"ATTR{i+1}_NM: {il(x)}" for i, x in enumerate(attrs))}</td><td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
# 2. 재사용
body += '<div style="page-break-inside:avoid"><h2>2. 회원 도메인 그룹 재사용 (새 행 없음)</h2><table style="table-layout:fixed"><colgroup><col style="width:6%"><col style="width:12%"><col style="width:44%"><col style="width:27%"><col style="width:4%"><col style="width:7%"></colgroup><tr><th>그룹 ID</th><th>그룹 코드</th><th>상품 도메인에서 쓰는 곳</th><th>회원 문서에서 바꾼 것</th><th>확정</th><th>메모</th></tr>'
for gname, cols in REUSED:
    body += f'<tr class="cf"><td class="n">{MBR_IDS[gname]["gid"]}</td><td class="p">{gname}</td><td>{il(", ".join(f"`PRD_STYLE.{c}`" for c in cols))}</td><td>소유 도메인 <code>CMM</code>, CHECK 적용 Y (PC-14 A, 2026-11-24 회원 공통코드 문서에 반영)</td>{CKS}</tr>'
for gname in SIZE_REUSE:
    body += f'<tr class="cf"><td class="n">{MBR_IDS[gname]["gid"]}</td><td class="p">{gname}</td><td>사이즈 체계 <code>{gname}</code>인 분류의 <code>PRD_SKU.SIZE_CD</code>, <code>PRD_STYLE_COLOR.FITTING_SIZE_CD</code>, <code>PRD_STYLE_CONTENT.SIZE_MEASUREMENT_JSON</code>의 사이즈 키</td><td>소유 도메인 <code>CMM</code>, 그룹 이름에서 “평소” 삭제 (PC-14 A). 값을 넓히고(상의·하의 XXS·3XL, 허리 41~44인치, 신발 210·215·305·310mm) “회원 선택 가능 여부” 속성(상의·하의 ATTR1, 허리·신발 ATTR2)으로 회원 화면 노출을 구분 (R-7 C). 2026-11-24 회원 공통코드 문서에 반영</td>{CKS}</tr>'
body += '</table></div>'
# 3. 값
body += '<h2 class="g t">3. 코드 값 (SYS_CODE 행)</h2>'
for gc, ko, en, cols, ck, attrs, vals in G:
    nA = len(attrs); aw = 8 if nA < 4 else 5; w = 37 - aw * nA
    if gc in FSTART:
        body += f'<div><h3>CODE_GROUP_ID {GID[gc]} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3><p>ISO 3166-1 alpha-2 국가 코드를 파일로 적재한다 (컬럼 검토 PC-15 A). 값은 문서에 나열하지 않는다. <code>CODE_ID</code> {FSTART[gc]}~{FSTART[gc]+249} 차지 <span class="warn">[가정]</span>.</p></div>'; continue
    body += f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {GID[gc]} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    body += ('<table style="table-layout:fixed"><colgroup><col style="width:6%"><col style="width:7%"><col style="width:16%"><col style="width:18%">' + f'<col style="width:{w}%">' + ''.join(f'<col style="width:{aw}%">' for _ in attrs) +
             '<col style="width:5%"><col style="width:4%"><col style="width:3%"><col style="width:4%"></colgroup><tr>'
             + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
             + ''.join(th(f'ATTR{i+1}_VAL', a) for i, a in enumerate(attrs)) + th('SORT_SN','정렬') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for vi, (cd, k, e, d, av) in enumerate(vals, 1):
        cf = ' class="cf"' if '[확인' in d else ''
        body += (f'<tr{cf}><td class="n">{CODEID[(gc, cd)]}</td><td class="n">{GID[gc]}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
                 + ''.join(f'<td class="p">{pn(a)}</td>' for a in av) + f'<td class="n">{vi}</td><td class="n">Y</td>{CKS}</tr>')
    body += '</table></div>'
open(OUT, 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 상품 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
ids = {gc: {'gid': GID[gc], 'codes': {v[0]: CODEID[(gc, v[0])] for v in vals}} for gc, ko, en, cols, ck, attrs, vals in G if gc not in FSTART}
for gname, _ in REUSED: ids[gname] = MBR_IDS[gname]
json.dump({'groups': ids, 'col_group': {col: (REUSE.get(col) or GROUP_NAME.get(col, col[:-3])) for col in CODES}},
          open(os.path.join(os.path.dirname(os.path.abspath(OUT)), 'code_ids_prd.json'), 'w'), ensure_ascii=False)
print('groups', len(G), 'values', LC - C0 + 1 + NLATE, 'gid', G0, LG, 'cid', C0, LC, 'late', {k: GID[k] for k in PRD_LATE + PRD_LATE2 + PRD_LATE3}, {k: CODEID[k] for k in PRD_LATE_VALS + PRD_LATE2_VALS})
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(OUT)  # DB에 들어 있는 값 수 (2026-12-25)
