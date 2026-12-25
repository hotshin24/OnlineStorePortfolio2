# 클레임(CLM) 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_clm.json을 만든다 (2026-12-06 클레임 설계, CL-1~CL-42, bat/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 prd> <배송 dlv> <주문 ord> <결제 pay> <재고 inv> <WMS wms> <공통 cmm> <관리자 adm> <시스템 sys> <배치 bat> <알림 ntf>
# <정의서 출력 폴더>에 cmm.html과 code_ids_clm.json을 쓴다. clm/render.py가 같은 폴더의 code_ids_clm.json을 읽는다.
# 번호는 관리자 늦은 블록(값 102821~102840, adm/cmm.py) 다음 블록에서 받고 시작 번호를 고정한다(CLM_FIRST_G·C): 그룹 1661~1680, 값 102841~102980.
# 클레임 정책 그룹 CLAIM_POLICY(CM-15 A~CM-17 A 형식)도 같은 블록에서 받는다.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY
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
# 개인정보 보유 공통 컬럼 (정산 상세, pii=True)
USES['PII_RETENTION_REASON_CD'] = [('CLM_CLAIM_SETTLEMENT', ('PII_RETENTION_REASON_CD', '개인정보 보유 사유 코드', 'Personal Information Retention Reason Code', '', '', '', 'CK (값 목록)', ''))]
assert set(CODES) | {'PII_RETENTION_REASON_CD'} == set(USES), set(CODES) ^ set(USES)
# 다른 도메인 그룹 재사용 (원래 번호): 회원 행위자 유형·개인정보 보유 사유, 상품 과세 구분
MBR_REUSE = {'WITHDRAWAL_ACTOR_TYPE_CD': 'ACTOR_TYPE', 'PII_RETENTION_REASON_CD': 'PII_RETENTION_REASON'}
PRD_REUSE = {'TAXATION_TYPE_CD': 'TAXATION_TYPE'}
PII_VALUES = ['REFUND_ACCOUNT_SNAPSHOT']  # 회원 43-4 환불 계좌 사본 값 (회원 그룹 1007, 원래 번호)
SAME = {'CONFIRMED_REASON_CD': 'CUSTOMER_REASON_CD', 'BEFORE_STATUS_CD': 'CLAIM_STATUS_CD', 'AFTER_STATUS_CD': 'CLAIM_STATUS_CD'}  # 클레임 안 재사용
GROUP_NAME = {'CUSTOMER_REASON_CD': 'CLAIM_REASON', 'WITHDRAWAL_REASON_CD': 'CLAIM_WITHDRAWAL_REASON', 'REJECTION_REASON_CD': 'CLAIM_REJECTION_REASON',
              'STATUS_CHANGE_REASON_CD': 'CLAIM_STATUS_CHANGE_REASON', 'ITEM_RESULT_CD': 'CLAIM_ITEM_RESULT', 'FAULT_PARTY_CD': 'CLAIM_FAULT_PARTY',
              'PICKUP_METHOD_CD': 'CLAIM_PICKUP_METHOD', 'APPLICANT_TYPE_CD': 'CLAIM_APPLICANT_TYPE', 'SHIPPING_FEE_WAIVER_REASON_CD': 'CLAIM_SHIPPING_FEE_WAIVER_REASON',
              'WITHDRAWAL_BASIS_CD': 'CLAIM_REQUEST_BASIS', 'DEADLINE_JUDGMENT_CD': 'CLAIM_DEADLINE_JUDGMENT', 'RESTRICTION_JUDGMENT_CD': 'WITHDRAWAL_RESTRICTION_JUDGMENT'}
for c, g in MBR_REUSE.items():
    if c == 'PII_RETENTION_REASON_CD': assert set(PII_VALUES) <= set(MBR[g]['codes']), PII_VALUES
    else: assert list(MBR[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in PRD_REUSE.items(): assert list(PRD[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, s in SAME.items(): assert [v[0] for v in CODES[s]] == [v[0] for v in CODES[c]], (c, s)

def vph(col, code): return _PP.earliest([CODE_PHASE.get((col, code), cphase(t, c[0])) for t, c in USES[col]]) if col else DPH  # 값 차수는 기능 차수 (차수-8 A)
DPH = '2차'  # 컬럼 없는 그룹·정책 그룹 차수

G = []
for col in USES:
    if col in MBR_REUSE or col in PRD_REUSE or col in SAME: continue
    gc = GROUP_NAME.get(col, col[:-3])
    uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    ucols = uses + [(t, c) for rc, s in SAME.items() if s == col for t, c in USES[rc]]
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    cols = ', '.join(f'`{t}.{c[0]}`' for t, c in ucols)
    G.append((gc, col, ko, en, cols, ck, _PP.earliest(cphase(t, c[0]) for t, c in ucols), [(v[0], v[1], v[2], v[3], v[4]) for v in CODES[col]]))
assert len({x[0] for x in G}) == len(G)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS) | set(CMMJ) | set(ADM) | set(SYSG) | set(BATG) | set(NTFG) | {'CLAIM_POLICY'})
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = (list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values())
       + list(CMMJ.values()) + list(ADM.values()) + list(SYSG.values()) + list(BATG.values()) + list(NTFG.values())
       + [{'gid': 0, 'codes': ADMJ['added_values']}, {'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}])
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# 시작 번호 고정: 알림 그룹(1641~1660) 다음, 관리자 늦은 블록 값 자리(102840) 다음.
CLM_FIRST_G, CLM_FIRST_C = 1661, 102841
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~ 등)는 뺀다 (2026-12-06)
MG = max(v['gid'] for v in ALL if v['gid'] < CLM_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < CLM_FIRST_C)
CLM_LAST_G, CLM_LAST_C = 1680, 102980
g, c = CLM_FIRST_G, CLM_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
LATE_CODES = [('CLAIM_SHIPPING_FEE_WAIVER_REASON', 'SAME_PICKUP_CHARGED')] + [('CLAIM_STATUS_CHANGE_REASON', 'LOST_CLAIM_' + x) for x in ('REVIEW_REQUESTED', 'APPROVED', 'REJECTED', 'OBJECTED')]  # 나중에 더한 값: 정책값 뒤 번호를 받아 앞 번호를 지킨다 (CL-217 A, CL-220 A)
CLM_FIXED = {'RETURN_PROCESS_TYPE': (2261, 106689)}  # 클레임 블록의 그룹 번호가 다 차서 2번의 번호표에서 받음 (WC-466 A)
for x in G:
    if x[0] in CLM_FIXED:
        GID[x[0]] = CLM_FIXED[x[0]][0]
        for i, v in enumerate(x[7]): CODEID[(x[0], v[0])] = CLM_FIXED[x[0]][1] + i
        continue
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[0], v[0]) in LATE_CODES: continue
        CODEID[(x[0], v[0])] = c; c += 1
PGID = g; g += 1
for r in POLICY:
    CODEID[('CLAIM_POLICY', r[0])] = c; c += 1
for k in LATE_CODES:
    CODEID[k] = c; c += 1
assert c - 1 <= CLM_LAST_C, f'클레임 코드 값이 블록 값 자리({CLM_LAST_C})를 넘음'
assert g - 1 <= CLM_LAST_G, f'클레임 그룹 블록({CLM_FIRST_G}~{CLM_LAST_G})을 넘음'
LG, LC = g - 1, c - 1
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= CLM_LAST_G)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= CLM_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 클레임 블록(그룹 {G0}~{CLM_LAST_G}, 값 {C0}~{CLM_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'

COLMAP = {}
for x in G: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
COLMAP['WITHDRAWAL_ACTOR_TYPE_CD'] = dict(MBR['ACTOR_TYPE']['codes'])
COLMAP['PII_RETENTION_REASON_CD'] = {k: MBR['PII_RETENTION_REASON']['codes'][k] for k in PII_VALUES}
for col, gname in PRD_REUSE.items(): COLMAP[col] = dict(PRD[gname]['codes'])
for col, src in SAME.items(): COLMAP[col] = dict(COLMAP[src])
assert set(COLMAP) == set(CODES) | {'PII_RETENTION_REASON_CD'}, set(CODES) ^ set(COLMAP)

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
NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이고, 다른 도메인과 겹치기 쉬운 이름은 `CLAIM_` 접두어를 붙였다(`GROUP_NAME`, 생성기가 12개 도메인 그룹 이름과 겹치지 않는지 검사).'),
 ('다른 도메인 재사용', '철회 행위자 유형은 회원 `ACTOR_TYPE`(1183), 개인정보 보유 사유는 회원 `PII_RETENTION_REASON`(1007)의 환불 계좌 사본 값(회원 43-4), 과세 구분은 상품 `TAXATION_TYPE`을 재사용해 원래 번호를 쓴다. 클레임 안에서는 확정 사유가 `CLAIM_REASON`, 이력의 이전·다음 상태가 `CLAIM_STATUS`를 함께 쓴다.'),
 ('정책값 [미정]', f'클레임 정책 그룹 `CLAIM_POLICY` 값 {NPV}개 중 {NPU}개는 값을 정하지 않아 `ATTR1_VAL`을 비웠다 (CM-26 A). 법정 기간·이율은 법 조문 값이다.'),
]
body = ('<h1>공통코드 (SYS_CODE) — 클레임 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-06 · 클레임 컬럼 검토 CL-1~CL-42, CL-107~CL-116 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 + 클레임 정책 그룹 1개 · 새 코드 값 {NV - NPV}개 + 정책값 {NPV}개 · 다른 도메인 그룹 재사용 3개(회원 <code>ACTOR_TYPE</code>·<code>PII_RETENTION_REASON</code>, 상품 <code>TAXATION_TYPE</code>, 원래 번호)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 테이블 4개는 1차이고(차수-20 A, 전에는 CL-42 A로 2차), 교환·수선·보상에만 쓰는 그룹은 "1차 생성 (2차 사용)"이다.<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 클레임 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드·관리자·시스템·배치·알림 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 관리자 늦은 블록 값 자리 102840까지)를 넣은 뒤, 클레임 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 {CLM_LAST_G}까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {CLM_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">CLM</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("CLAIM_POLICY")}</td><td>{ln("클레임 정책 기준값", "Claim Policy Threshold")}</td><td class="ty">CLM</td><td class="n">N</td><td class="n">2차</td>'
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
body += '<h2 class="g t">3. 클레임 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A). 영업일 수는 단위 <code>DAY</code>로 적고 이름에 "영업일"을 둔다.<br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 법정 값(7일, 3개월, 30일, 3영업일, 연 15%)은 관리자 화면에서 고치지 않는다.</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · CLAIM_POLICY — 클레임 정책 기준값 <span style="font-weight:400;color:#666">· 소유 CLM · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("CLAIM_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{"DECIMAL" if u == "PERCENT" else "INTEGER"}</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 클레임 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['CLAIM_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('CLAIM_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {}}, open(os.path.join(OUT, 'code_ids_clm.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
