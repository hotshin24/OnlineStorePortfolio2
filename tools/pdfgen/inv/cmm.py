import os as _o2, sys as _s2; _s2.path.insert(0, _o2.path.join(_o2.path.dirname(_o2.path.abspath(__file__)), '..', 'util')); from shared_groups import SHARED_SYS, SEED_NOTE, owner as _own, fmt as _fmt
ATTR_FMT = {'STOCK_LEDGER_REASON_CD': [(1, 'TEXT'), (2, 'YN')], 'FREEBIE_LEDGER_REASON_CD': [(1, 'TEXT'), (2, 'YN')], 'SUPPLY_LEDGER_REASON_CD': [(1, 'TEXT'), (2, 'YN')],
            'STOCK_EXCEPTION_TYPE_CD': [(1, 'TEXT')]}  # 2026-12-07 IC-516 A: ATTR1 회계 구분·대상 컬럼, ATTR2 가마감 입력 가능
# 재고 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_inv.json을 만든다
# (2026-12-05 사용자 지시 "메모에 코드 식별번호 넣어줘." → "재고만", 질문 IC-489~IC-492 답 "a, a, b, a").
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 code_ids_prd.json> <배송 code_ids_dlv.json> <주문 code_ids_ord.json> <결제 code_ids_pay.json>
# <정의서 출력 폴더>에 cmm.html과 code_ids_inv.json을 쓴다. inv/render.py가 같은 폴더의 code_ids_inv.json을 읽는다.
# IC-489 A: 다른 도메인 마지막 번호 다음 20 단위 블록, 시작 번호 고정(INV_FIRST_G·C). IC-490 A: 이름이 겹치는 그룹 2개는 그룹 이름만 STOCK_ 접두어.
# IC-491 B: 재고 구성 유형은 상품 그룹(STYLE_COMPOSITION_TYPE) 재사용, 대사 실행 상태는 새 재고 그룹 STOCK_RECONCILIATION_RUN_STATUS. IC-492 A: 재고 공통코드 PDF.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, REUSE, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[5], encoding='utf-8'))
ORD = _ORDJ['groups']
_PAYJ = json.load(open(sys.argv[6], encoding='utf-8'))
PAY = _PAYJ['groups']

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
import phase_plan as _PP  # 차수 계획표 (차수-1 B, 2026-12-20 공통코드도 정의서와 같게: 운영자재·창고 작업 4차, 리오더 3차 등)
def tphase(t): return _PP.tphase(t, PHASE)
def phshow(p): return '1차' if p.startswith('1차') else p[:2] if p[:2] in _PP.LATER else '2차'  # inv/render.py와 같음
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
      for c in cs:
        if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
# 다른 도메인 그룹 재사용 (원래 번호)
PRD_REUSE = {'PREORDER_SUSPENSION_REASON_CD': 'PREORDER_SUSPENSION_REASON',  # IC-442 A
             'STYLE_COMPOSITION_TYPE_CD': 'STYLE_COMPOSITION_TYPE'}  # IC-491 B (IC-379 A로 상품과 같게 둔 값)
INV_SAME = {c: g + '_CD' for c, g in REUSE.items() if c not in PRD_REUSE}  # 재고 안 재사용 (다른 이름 컬럼이 같은 값 목록)
GROUP_NAME = {'HOLD_REASON_CD': 'STOCK_HOLD_REASON', 'RECONCILIATION_TARGET_CD': 'STOCK_RECONCILIATION_TARGET',  # IC-490 A
              'RECONCILIATION_RUN_STATUS_CD': 'STOCK_RECONCILIATION_RUN_STATUS'}  # IC-491 B
GROUP_NAME.update({'DELAY_REASON_CD': 'INBOUND_PLAN_DELAY_REASON', 'ADJUSTMENT_DETAIL_REASON_CD': 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'RELEASE_REASON_CD': 'STOCK_COMMITMENT_RELEASE_REASON', 'RECONCILIATION_BUCKET_CD': 'STOCK_RECONCILIATION_BUCKET', 'EXECUTION_TRIGGER_CD': 'STOCK_RECONCILIATION_EXECUTION_TRIGGER', 'FAILURE_REASON_CD': 'STOCK_RECONCILIATION_FAILURE_REASON', 'RUN_OUTCOME_CD': 'STOCK_RECONCILIATION_RUN_OUTCOME', 'RECONCILIATION_SCOPE_CD': 'STOCK_RECONCILIATION_SCOPE'})  # 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109): 컬럼 이름은 그대로, 그룹 코드만
for c, g in PRD_REUSE.items(): assert list(PRD[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, s in INV_SAME.items(): assert [v[0] for v in CODES[s]] == [v[0] for v in CODES[c]], (c, s)

def vph(col, code):  # 값 차수: 정의서와 같은 기준(CODE_PHASE가 있으면 그 값, 없으면 그 값을 쓰는 컬럼 중 가장 빠른 차수), 표시는 1차~4차만
    ps = [CODE_PHASE.get((col, code), cphase(t, c[0])) for t, c in USES[col]]
    return _PP.earliest([phshow(p) for p in ps])

# 새 그룹 (문서 순서 = 컬럼이 처음 나오는 순서)
G = []
for col in USES:
    if col in PRD_REUSE or col in INV_SAME: continue
    gc = GROUP_NAME.get(col, col[:-3])
    uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    ucols = uses + [(t, c) for rc, s in INV_SAME.items() if s == col for t, c in USES[rc]]
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    ph = _PP.earliest([phshow(cphase(t, c[0])) for t, c in ucols])
    cols = ', '.join(f'`{t}.{c[0]}`' for t, c in ucols)
    G.append((gc, col, ko, en, cols, ck, ph, [(v[0], v[1], v[2], v[3], v[4]) for v in CODES[col]]))
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 2)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY))
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (IC-490 A처럼 GROUP_NAME에 STOCK_ 접두어 이름을 준다)'
ALL = list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + [{'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}]
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# IC-489 A: 시작 번호 고정. 처음 계산값(상품 늦은 블록 PRD_LATE6 그룹 1447·값 102028, 값 자리 102040까지 다음 20 단위 블록)과 같다.
# 다른 도메인이 코드를 더하면 이 블록 뒤 빈 블록에서 받아야 하고, 겹치면 아래 assert로 멈춘다.
INV_FIRST_G, INV_FIRST_C = 1461, 102041
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~, 2026-12-06 C-268 A)는 빼야 머리말이 맞는다
MG = max(v['gid'] for v in ALL if v['gid'] < INV_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < INV_FIRST_C)
# IC-497 A: 기존 그룹에 나중에 더한 값은 블록 번호가 밀리지 않게 늦은 값 목록으로 블록 끝 뒤 번호(102274~, 블록 값 자리 102280까지)를 받는다.
INV_LATE_VALS = [('FREEBIE_LEDGER_REASON_CD', 'OPENING_STOCK'), ('SUPPLY_LEDGER_REASON_CD', 'OPENING_STOCK'), ('ADJUSTMENT_DETAIL_REASON_CD', 'PICK_SHORTAGE'), ('HOLD_ORIGIN_TYPE_CD', 'LOT_SHIPMENT_STOP'), ('STOCK_EXCEPTION_TYPE_CD', 'INTERNAL_RECONCILIATION_FREEBIE'), ('STOCK_LEDGER_REASON_CD', 'CONSUMER_WITHDRAWAL_RETURN')]  # IC-544 A 102279 (2026-12-13)  # IC-520 A 102276, IC-534 A 102277, IC-537 A 102278
INV_LATE_LAST_C = 102280
# 2026-12-25 IC-602 A: 늦은 값 자리가 다 차서 창고 본 설계 블록의 끝 자리 104591~104600을 쓴다
INV_LATE_VALS2 = [('SUPPLY_LEDGER_REASON_CD', 'VENDOR_RETURN'), ('SUPPLY_LEDGER_REASON_CD', 'BULK_SALE'), ('SUPPLY_LEDGER_REASON_CD', 'TRANSFER_OUT'), ('SUPPLY_LEDGER_REASON_CD', 'TRANSFER_IN')]
INV_LATE2_FIRST_C, INV_LATE2_LAST_C = 104591, 104600
g, c = INV_FIRST_G, INV_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
for x in G:
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[1], v[0]) in INV_LATE_VALS + INV_LATE_VALS2 or v[0].startswith('COURIER_RETURN_INBOUND_'): continue  # 뒤는 INV_LATE_VALS3
        CODEID[(x[0], v[0])] = c; c += 1
_GN = {x[1]: x[0] for x in G}
for col, code in INV_LATE_VALS:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = c; c += 1
assert c - 1 <= INV_LATE_LAST_C, f'재고 늦은 값이 블록 값 자리({INV_LATE_LAST_C})를 넘음: 다음 빈 블록에서 받게 고친다'
LG, LC = g - 1, c - 1
for _k, (col, code) in enumerate(INV_LATE_VALS2): CODEID[(_GN[col], code)] = INV_LATE2_FIRST_C + _k
assert len(INV_LATE_VALS2) <= 10 and not [x for v in ALL for x in v['codes'].values() if INV_LATE2_FIRST_C <= x <= INV_LATE2_LAST_C]
# 2차에 기존 그룹에 더한 값 (IC-553 A, 2026-12-25): 재고 값 자리(102280)가 차서 15번 몫(결제 2차 블록)의 끝 105381~105390에서 받는다
INV_LATE_VALS3 = [('FREEBIE_LEDGER_REASON_CD', 'COURIER_RETURN_INBOUND_NORMAL'), ('FREEBIE_LEDGER_REASON_CD', 'COURIER_RETURN_INBOUND_DEFECTIVE')]
INV_LATE3_FIRST_C, INV_LATE3_LAST_C = 105381, 105390
for _i, (col, code) in enumerate(INV_LATE_VALS3): CODEID[(_GN[col], code)] = INV_LATE3_FIRST_C + _i
assert len(INV_LATE_VALS3) <= INV_LATE3_LAST_C - INV_LATE3_FIRST_C + 1
assert not [x for v in ALL for x in v['codes'].values() if INV_LATE3_FIRST_C <= x <= INV_LATE3_LAST_C], '재고 늦은 블록 3이 다른 번호와 겹침'
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= LG)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= INV_LATE_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 재고 블록(그룹 {G0}~{LG}, 값 {C0}~{LC})과 겹침: 그룹 {_og}, 값 {_oc}. 그 도메인 생성기에서 재고 블록 뒤 번호를 받게 고친다'

COLMAP = {}
for x in G: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, gname in PRD_REUSE.items(): COLMAP[col] = dict(PRD[gname]['codes'])
for col, src in INV_SAME.items(): COLMAP[col] = dict(COLMAP[src])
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
NV = LC - C0 + 1
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다. 다른 도메인 그룹과 이름이 겹치는 보류 사유·대사 대상은 그룹 이름만 `STOCK_HOLD_REASON`, `STOCK_RECONCILIATION_TARGET`으로 했고 컬럼 이름은 그대로다 (IC-490 A). 대사 실행 상태도 결제 그룹과 따로 `STOCK_RECONCILIATION_RUN_STATUS`로 했다 (IC-491 B). 다른 도메인 그룹 이름과 겹치지 않는다(생성기가 검사).'),
 ('상품 그룹 재사용', '재고 구성 유형은 상품 `STYLE_COMPOSITION_TYPE`(1141), 예약 중지 사유는 상품 `PREORDER_SUSPENSION_REASON`(1142)을 원래 번호로 쓴다 (IC-491 B, IC-379 A, IC-442 A). 상품이 값을 바꾸면 재고 CHECK도 함께 고친다.'),
 ('값 차수', '값 표의 차수는 정의서 코드 값 행과 같은 기준이다: 재고 결정이 값마다 정한 차수, 없으면 그 값을 쓰는 컬럼 중 가장 빠른 차수. 1차에 일부 경우만 쓰는 값(창고 이동 전환만 등)도 1차, 자리만 남긴 값은 2차로 적는다.'),
]
def vphase_cell(col, code): return vph(col, code)
body = ('<h1>공통코드 (SYS_CODE) — 재고 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-12-05 · 재고 도메인 결정(축·테이블·컬럼 검토 IC-n, 번호 IC-489~IC-492, 늦은 값 IC-497 A) 기준 · 테이블 구조는 공통코드 정의서(<code>운영기반_컬럼정의서_검토용.pdf</code>)에 있다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 · 새 코드 값 {NV}개 · '
        f'다른 그룹 재사용 컬럼 {len(PRD_REUSE) + len(INV_SAME)}개 (상품 {len(PRD_REUSE)}, 재고 안 {len(INV_SAME)})</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 그룹은 <code>CODE_GROUP_ID</code>, 값은 <code>CODE_ID</code>로 알려 주면 된다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 코드 저장 방식 A (2026-11-22): 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 노란 행 / 빨간 표시: 결정 항목에 없던 제안이거나 확인이 필요한 것.<br>· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 그룹 차수는 그 그룹을 쓰는 컬럼 중 가장 빠른 차수다. 차수는 1차~4차만 적는다(차수-2 A).<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 재고 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += (f'<div class="box">{il(SEED_NOTE)}</div>' '<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제 도메인 코드(마지막 그룹 {MG}, 마지막 값 {MC}, 상품 늦은 블록 값 자리는 102040까지)를 넣은 뒤, 재고 도메인 마이그레이션이 새 캐시 블록(20 단위)에서 번호를 받는다고 가정했다 (IC-489 A, 시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}, <code>CODE_ID</code> {C0}~{LC}.</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    cf = ' class="cf"' if col in GROUP_NAME else ''
    body += (f'<tr{cf}><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">INV</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols + (" · " + _fmt(ATTR_FMT[col]) if col in ATTR_FMT else ""))}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += ('<div style="page-break-inside:avoid"><h2>2. 다른 그룹 재사용 (새 그룹 행 없음)</h2><table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:8%"><col style="width:38%"><col style="width:17%"><col style="width:4%"><col style="width:6%"></colgroup>'
         '<tr><th>그룹 ID</th><th>그룹 코드</th><th>소유</th><th>재고 도메인에서 쓰는 곳</th><th>값 번호</th><th>확정</th><th>메모</th></tr>')
def _where(col): return ', '.join(f'`{t}.{c[0]}`' for t, c in USES[col])
for col, gname in PRD_REUSE.items():
    body += f'<tr><td class="n">{PRD[gname]["gid"]}</td><td class="p">{pn(gname)}</td><td>{_own("상품", gname)}</td><td>{il(_where(col))}</td><td>상품 공통코드 문서의 번호</td>{CKS}</tr>'
for col, src in INV_SAME.items():
    gname = GROUP_NAME.get(src, src[:-3])
    body += f'<tr><td class="n">{GID[gname]}</td><td class="p">{pn(gname)}</td><td>재고</td><td>{il(_where(col))}</td><td>이 문서 3장의 같은 그룹 번호</td>{CKS}</tr>'
body += '</table></div>'
body += '<h2 class="g t">3. 코드 값 (SYS_CODE 행)</h2>'
def vtable(gid, gc, ko, ck, col, rows):
    s = f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {gid} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    s += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:19%"><col style="width:21%"><col style="width:31%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
          + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
          + th('SORT_SN','정렬') + '<th>차수</th>' + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for cid, cd, k, e, d, sn in rows:
        cf = ' class="cf"' if '[확인' in d else ''
        s += (f'<tr{cf}><td class="n">{cid}</td><td class="n">{gid}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
              f'<td class="n">{sn}</td><td class="n">{vph(col, cd)}</td><td class="n">Y</td>{CKS}</tr>')
    return s + '</table></div>'
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += vtable(GID[gc], gc, ko, ck, col, [(CODEID[(gc, v[0])], v[0], v[1], v[2], v[3], v[4]) for v in vals])
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 재고 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
json.dump({'groups': {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}, 'col_codes': COLMAP},
          open(os.path.join(OUT, 'code_ids_inv.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G), 'values', NV, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
