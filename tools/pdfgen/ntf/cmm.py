# 알림(NTF) 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_ntf.json을 만든다 (2026-12-05 알림 최소 설계, NT-1~NT-37, bat/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 code_ids_prd.json> <배송 code_ids_dlv.json> <주문 code_ids_ord.json> <결제 code_ids_pay.json> <재고 code_ids_inv.json> <WMS code_ids_wms.json> <공통 code_ids_cmm.json> <관리자 code_ids_adm.json> <배치 code_ids_bat.json> [<시스템 code_ids_sys.json>]
# <정의서 출력 폴더>에 cmm.html과 code_ids_ntf.json을 쓴다. ntf/render.py가 같은 폴더의 code_ids_ntf.json을 읽는다.
# 번호는 배치(BAT) 블록(그룹 1621~1640, 값 102681~102720, bat/cmm.py의 BAT_FIRST_G·C) 다음 블록에서 받고 시작 번호를 고정한다(NTF_FIRST_G·C).
# 알림 정책 그룹 NOTIFICATION_POLICY(CM-15 A~CM-17 A 형식)도 같은 블록에서 받는다. 시스템 json은 있으면 겹침 검사에 넣는다.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import LATE_TYPES12, LATE_TYPES11, LATE_TYPES10, LATE_TYPES9, T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY, LATE_TYPES, LATE_TYPES2, LATE_REF_TYPES2, LATE_TYPES3, LATE_REF_TYPES3, LATE_TYPES4, LATE_REF_TYPES4, LATE_TYPES5, LATE_TYPES6, LATE_TYPES7, LATE_REF_TYPES7, LATE_REF_TYPES9, LATE_TYPES8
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
ADMJ = json.load(open(sys.argv[10], encoding='utf-8'))
ADM = ADMJ['groups']
BATG = json.load(open(sys.argv[11], encoding='utf-8'))['groups']
SYSG = json.load(open(sys.argv[12], encoding='utf-8'))['groups'] if len(sys.argv) > 12 else {}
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
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
# 다른 도메인 그룹 재사용 (원래 번호)
CMM_REUSE = {}  # 다른 도메인 그룹 재사용 없음
PRD_REUSE = CMM_REUSE
ADM_SAME = {c: g + '_CD' for c, g in REUSE.items() if c not in PRD_REUSE}  # NTF 안 재사용 (지금 없음, 같은 이름 컬럼(알림 종류, 채널)은 CODES 키 하나를 함께 씀)
GROUP_NAME = {'FAILURE_REASON_CD': 'NOTIFICATION_FAILURE_REASON'}  # 결제 그룹 FAILURE_REASON과 이름이 겹쳐 그룹 이름만 바꾼다 (컬럼 이름 그대로)
GROUP_NAME.update({'BUSINESS_REF_TYPE_CD': 'NOTIFICATION_BUSINESS_REF_TYPE', 'RECIPIENT_TYPE_CD': 'NOTIFICATION_RECIPIENT_TYPE', 'SUPPRESS_REASON_CD': 'NOTIFICATION_SUPPRESSION_REASON', 'TEMPLATE_APPROVAL_STATUS_CD': 'NOTIFICATION_TEMPLATE_APPROVAL_STATUS'})  # 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109): 컬럼 이름은 그대로, 그룹 코드만
for c, g in PRD_REUSE.items(): assert list(CMMJ[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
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
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS) | set(CMMJ) | set(ADM) | set(BATG) | set(SYSG) | {'NOTIFICATION_POLICY'})
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values()) + list(CMMJ.values()) + list(ADM.values()) + list(BATG.values()) + list(SYSG.values()) + [{'gid': 0, 'codes': ADMJ['added_values']}, {'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}]
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다(블록 뒤 늦은 블록 번호는 뺌)
MG = max(v['gid'] for v in ALL if v['gid'] < 1641); MC = max(x for v in ALL for x in v['codes'].values() if x < 102721)
# 시작 번호 고정: 배치 값 자리(102720) 다음 20 단위 블록 4개(값 102721~102800, 정책 그룹 값 포함). 다른 도메인이 코드를 더하면 이 블록 뒤에서 받아야 하고, 겹치면 아래 assert로 멈춘다.
NTF_FIRST_G, NTF_FIRST_C = 1641, 102721
# 늦은 값: 2026-12-06 법률 검토로 더한 알림 종류 3개(NT-29 A~NT-31 A)와 정책값 1개(NT-36 A, POLICY 끝). 기존 번호가 밀리지 않게 정책 그룹 값 뒤에서 받는다.
ADM_LATE_VALS = [('NOTIFICATION_TYPE_CD', t) for t in LATE_TYPES]
ADM_LATE_LAST_C = 102800
# 늦은 값 2: 2026-12-06 클레임 넘김(NT-38 A~NT-40 A) 알림 종류 7개와 업무 참조 유형 1개. 알림 블록이 차서 프로모션 블록(값 103001~103140, prm/cmm.py) 다음 블록에서 받는다
LATE_VALS2 = [('NOTIFICATION_TYPE_CD', t) for t in LATE_TYPES2] + [('BUSINESS_REF_TYPE_CD', t) for t in LATE_REF_TYPES2]
LATE_VALS2 += [('NOTIFICATION_TYPE_CD', t) for t in LATE_TYPES3] + [('BUSINESS_REF_TYPE_CD', t) for t in LATE_REF_TYPES3]  # NT-41 A, NT-42 A (103149~)
LATE2_FIRST_C, LATE2_LAST_C = 103141, 103160
# 늦은 값 3 (2026-12-10 NT-48 A): 운영 기반 넘김 받기의 알림 종류 12개와 업무 참조 유형 3개. 고객센터 블록(103640까지)·시스템 늦은 블록 5(103641~103700) 다음
LATE_VALS3 = [('NOTIFICATION_TYPE_CD', t) for t in LATE_TYPES4] + [('BUSINESS_REF_TYPE_CD', t) for t in LATE_REF_TYPES4] + [('NOTIFICATION_TYPE_CD', t) for t in LATE_TYPES5 + LATE_TYPES6]  # NT-49 A (103716), NT-50 A (103717~103719)
LATE3_FIRST_C, LATE3_LAST_C = 103701, 103720
LATE_FIXED = {('BUSINESS_REF_TYPE_CD', t): 105902 + n for n, t in enumerate(LATE_REF_TYPES9)} | {('NOTIFICATION_TYPE_CD', t): 105903 + n for n, t in enumerate(LATE_TYPES9)} | {('NOTIFICATION_TYPE_CD', t): 106641 + n for n, t in enumerate(LATE_TYPES10)} | {('NOTIFICATION_TYPE_CD', t): 106658 + n for n, t in enumerate(LATE_TYPES11)} | {('NOTIFICATION_TYPE_CD', t): 104653 + n for n, t in enumerate(LATE_TYPES12)}; LATE_FIXED['RECIPIENT_TYPE_CD', 'GUEST_INQUIRER'] = 106021; LATE_FIXED['NOTIFICATION_TYPE_CD', 'CLM_PRIVACY_REQUEST_RECEIVED'] = 106087  # 시스템 그룹에 뒤 차수가 더하는 값의 자리 105901~105940 (2번이 나눔, 회원 C-402 A)
LATE_VALS4 = [('NOTIFICATION_TYPE_CD', t) for t in LATE_TYPES7] + [('BUSINESS_REF_TYPE_CD', t) for t in LATE_REF_TYPES7] + [('NOTIFICATION_TYPE_CD', t) for t in LATE_TYPES8]  # NT-51 A (2026-12-13): 늦은 블록 3이 103720 하나만 남아 생산·소싱·시스템 늦은 블록 8(104640까지) 다음 블록
LATE4_FIRST_C, LATE4_LAST_C = 104641, 104660
g, c = NTF_FIRST_G, NTF_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
for x in G:
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[1], v[0]) in ADM_LATE_VALS or (x[1], v[0]) in LATE_VALS2 or (x[1], v[0]) in LATE_VALS3 or (x[1], v[0]) in LATE_VALS4 or (x[1], v[0]) in LATE_FIXED: continue
        CODEID[(x[0], v[0])] = c; c += 1
_GN = {x[1]: x[0] for x in G}
# 알림 정책 그룹 (CM-15 A 형식 `{도메인}_POLICY`, ATTR1 값, ATTR2 단위)
PGID = g; g += 1
for r in POLICY:
    CODEID[('NOTIFICATION_POLICY', r[0])] = c; c += 1
for col, code in ADM_LATE_VALS:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = c; c += 1
assert c - 1 <= ADM_LATE_LAST_C, f'알림 코드 값이 블록 값 자리({ADM_LATE_LAST_C})를 넘음: 다음 빈 블록에서 받게 고친다'
assert g - 1 <= 1660, '알림 그룹 블록(1641~1660)을 넘음'
LG, LC = g - 1, c - 1
c2 = LATE2_FIRST_C
for col, code in LATE_VALS2:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = c2; c2 += 1
assert c2 - 1 <= LATE2_LAST_C, f'알림 늦은 값 2가 블록({LATE2_FIRST_C}~{LATE2_LAST_C})을 넘음'
_oc2 = sorted(x for v in ALL for x in v['codes'].values() if LATE2_FIRST_C <= x <= LATE2_LAST_C)
assert not _oc2, f'다른 도메인 번호가 알림 늦은 값 2 블록과 겹침: {_oc2}'
c3 = LATE3_FIRST_C
for col, code in LATE_VALS3:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = c3; c3 += 1
assert c3 - 1 <= LATE3_LAST_C, f'알림 늦은 값 3이 블록({LATE3_FIRST_C}~{LATE3_LAST_C})을 넘음'
_oc3 = sorted(x for v in ALL for x in v['codes'].values() if LATE3_FIRST_C <= x <= LATE3_LAST_C)
assert not _oc3, f'다른 도메인 번호가 알림 늦은 값 3 블록과 겹침: {_oc3}'
c4 = LATE4_FIRST_C
for col, code in LATE_VALS4:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = c4; c4 += 1
assert c4 - 1 <= LATE4_LAST_C, f'알림 늦은 값 4가 블록({LATE4_FIRST_C}~{LATE4_LAST_C})을 넘음'
_oc4 = sorted(x for v in ALL for x in v['codes'].values() if LATE4_FIRST_C <= x <= LATE4_LAST_C)
assert not _oc4, f'다른 도메인 번호가 알림 늦은 값 4 블록과 겹침: {_oc4}'
for (col, code), _id in LATE_FIXED.items():
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = _id
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= LG)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= ADM_LATE_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 알림 블록(그룹 {G0}~{LG}, 값 {C0}~{LC})과 겹침: 그룹 {_og}, 값 {_oc}. 그 도메인 생성기에서 알림 블록 뒤 번호를 받게 고친다'

COLMAP = {}
for x in G: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, gname in PRD_REUSE.items(): COLMAP[col] = dict(CMMJ[gname]['codes'])
for col, src in ADM_SAME.items(): COLMAP[col] = dict(COLMAP[src])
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
NV = LC - C0 + 1 + len(LATE_VALS2) + len(LATE_VALS3) + len(LATE_VALS4) + len(LATE_FIXED)
NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다. 다른 도메인 그룹 이름과 겹치지 않는다(생성기가 검사, 시스템 json이 있으면 시스템 그룹도). 겹치면 `GROUP_NAME`에 다른 이름을 준다.'),
 ('알림 종류 ATTR', '알림 종류 그룹 `NOTIFICATION_TYPE`의 ATTR1 광고성 Y/N, ATTR2 대체 채널 순서(쉼표), ATTR3 수신 설정 주제(회원 설정 컬럼 이름), ATTR4 우선순위 1~9, ATTR5 보관 개월(법정 통지 60, 선물 알림은 `PURGE` = 선물 받는 사람 정보 파기 때, 비면 정책값, NT-32 A~NT-34 A)은 값 설명 칸에 적었다 (NT-9 A, NT-12 A, NT-22 A, NT-23 A). 칸별 형식은 공통코드 그룹 행 ATTR 형식 칸(CM-8 A)에 적는다.'),
 ('업체 결과 코드 대응', '업체 결과 코드 → 실패 사유 대응(NT-8 A)은 업체 계약 뒤 정한다 [확인 필요: 알림 업체 계약]. 대응 그룹은 그때 더한다.'),
 ('정책값', f'알림 정책 그룹 `NOTIFICATION_POLICY` 값 {NPV}개 중 [미정]은 {NPU}개다. 구현 설정값으로 [예]였던 값은 공통코드 CM-51 A로 확정했다 (CM-40 A).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 알림 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-05 · 알림 컬럼 검토 NT-1~NT-71 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>, CM-1~CM-30)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 + 알림 정책 그룹 1개 · 새 코드 값 {NV - NPV}개 + 정책값 {NPV}개 · 다른 도메인 그룹 재사용 없음</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 테이블은 모두 1차이고, 2차 이후 알림 종류·업무 참조 유형·선물 받는 사람 값은 값 차수가 그 기능의 차수(2·3·4차, 차수 계획 차수-8 A)다.<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 알림 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드·관리자·(시스템)·배치 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 배치 블록은 그룹 1640·값 102720까지 고정)를 넣은 뒤, 알림 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (재고 IC-489 A와 같은 방식, 시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 1660까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {ADM_LATE_LAST_C}까지), 클레임·프로모션 넘김 늦은 값 {LATE2_FIRST_C}~{c2 - 1}(값 자리 {LATE2_LAST_C}까지, NT-38 A~NT-42 A), 전시·리뷰·고객센터 넘김 늦은 값 {LATE3_FIRST_C}~{c3 - 1}(값 자리 {LATE3_LAST_C}까지, NT-44 A~NT-50 A), 창고 본 설계·법률 검토 넘김 늦은 값 {LATE4_FIRST_C}~{c4 - 1}(값 자리 {LATE4_LAST_C}까지, NT-51 A~NT-52 A).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">SYS</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("NOTIFICATION_POLICY")}</td><td>{ln("알림 정책 기준값", "Notification Policy Threshold")}</td><td class="ty">SYS</td><td class="n">N</td><td class="n">1차</td>'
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
body += '<h2 class="g t">3. 알림 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A).<br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 구현 제안값이던 [예]는 공통코드 CM-51 A로 확정했다. 허용 범위가 있으면 설명 끝에 적었고(CM-56 A) 시드의 <code>ATTR4_VAL</code>·<code>ATTR5_VAL</code>이 된다. 삭제에 쓰는 보관 기간은 관리자 화면 값 수정 허용 여부가 N이다 (구현 IM-571 B).</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · NOTIFICATION_POLICY — 알림 정책 기준값 <span style="font-weight:400;color:#666">· 소유 SYS · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("NOTIFICATION_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v + (" [예]" if "[예]" in desc else ""))}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{"TIME" if u == "TIME_OF_DAY" else "INTEGER"}</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 알림 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['NOTIFICATION_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('NOTIFICATION_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {}}, open(os.path.join(OUT, 'code_ids_ntf.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
