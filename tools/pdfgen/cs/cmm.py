# 고객센터(고객 지원 묶음, 접두어 CLM) 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_cs.json을 만든다 (2026-12-08 고객센터 설계, CL-43~CL-91(CL-86~CL-91은 법률 검토, 늦은 번호 LATE_COLS·LATE_VALS), rvw/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> <sys> <bat> <ntf> <clm> <프로모션 prm> <전시 dsp> <리뷰 rvw>
# <정의서 출력 폴더>에 cmm.html과 code_ids_cs.json을 쓴다. cs/render.py가 같은 폴더의 code_ids_cs.json을 읽는다.
# 번호는 리뷰 블록(그룹 1721~1740, 값 103361~103500) 다음 블록에서 받고 시작 번호를 고정한다: 그룹 1741~1760, 값 103501~103640.
# 주문 접수 경로 그룹에 더하는 값 EMAIL(CL-47 A, 주문 넘김)과 고객센터 정책 그룹 INQUIRY_POLICY, 컬럼 없는 그룹 INQUIRY_TYPE도 같은 블록.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY, EXTRA_GROUPS, REUSE, LATE_ADD, LATE_COLS, LATE_VALS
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
DSPG = json.load(open(sys.argv[16], encoding='utf-8'))['groups']
RVWG = json.load(open(sys.argv[17], encoding='utf-8'))['groups']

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
assert set(CODES) == set(USES) - {'PII_RETENTION_REASON_CD'}, set(CODES) ^ set(USES)
USES['PII_RETENTION_REASON_CD'] = [(t, ('PII_RETENTION_REASON_CD', '개인정보 보유 사유 코드', 'Personal Information Retention Reason Code', '', '', '', 'CK (값 목록)', '')) for t in ('CLM_INQUIRY', 'CLM_INQUIRY_APPLICANT', 'CLM_PRODUCT_QNA')]
PII_VALUES = ['INQUIRY_RECORD']
# 다른 도메인 그룹 재사용(원래 번호): 판매 채널·동의 항목·보유 사유는 회원, 접수 경로는 주문 처리 기록 그룹 + EMAIL(고객센터 블록 번호, CL-47 A)
MBR_REUSE = {c: g for c, (d, g) in REUSE.items() if d == 'MBR'}; MBR_REUSE['PII_RETENTION_REASON_CD'] = 'PII_RETENTION_REASON'
ORD_REUSE = {c: g for c, (d, g) in REUSE.items() if d == 'ORD'}
for c, g in MBR_REUSE.items():
    if c == 'PII_RETENTION_REASON_CD': assert set(PII_VALUES) <= set(MBR[g]['codes']), PII_VALUES
    else: assert list(MBR[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in ORD_REUSE.items():
    assert list(ORD[g]['codes']) == [v[0] for v in CODES[c] if (c, v[0]) not in LATE_ADD], (c, g)
SAME = {'LAST_MESSAGE_WRITER_TYPE_CD': 'WRITER_TYPE_CD'}
GROUP_NAME = {'INQUIRY_KIND_CD': 'INQUIRY_KIND', 'RESULT_NOTIFICATION_CHANNEL_CD': 'INQUIRY_RESULT_NOTICE_CHANNEL', 'APPLICANT_TYPE_CD': 'INQUIRY_APPLICANT_TYPE', 'IDENTITY_VERIFICATION_METHOD_CD': 'INQUIRY_IDENTITY_VERIFICATION_METHOD', 'REVIEW_STATUS_CD': 'CUSTOMER_CONTENT_REVIEW_STATUS', 'INQUIRY_STATUS_CD': 'INQUIRY_STATUS', 'CLOSE_REASON_CD': 'INQUIRY_CLOSE_REASON',
              'PRIVACY_REQUEST_TYPE_CD': 'PRIVACY_REQUEST_TYPE', 'REQUESTER_TYPE_CD': 'PRIVACY_REQUESTER_TYPE', 'PRIVACY_RESULT_CD': 'PRIVACY_REQUEST_RESULT', 'RIGHTS_ACTION_CD': 'INQUIRY_RIGHTS_ACTION', 'ABUSIVE_REASON_CD': 'INQUIRY_ABUSIVE_REASON', 'WRITER_TYPE_CD': 'INQUIRY_WRITER_TYPE',
              'FILE_FORMAT_CD': 'INQUIRY_FILE_FORMAT', 'SYSTEM_EVENT_CD': 'INQUIRY_SYSTEM_EVENT', 'QUESTION_TYPE_CD': 'PRODUCT_QNA_QUESTION_TYPE', 'HIDDEN_REASON_CD': 'PRODUCT_QNA_HIDDEN_REASON', 'EVIDENCE_KIND_CD': 'INQUIRY_EVIDENCE_KIND', 'SCAN_STATUS_CD': 'INQUIRY_ATTACHMENT_SCAN_STATUS', 'DOCUMENT_KIND_CD': 'POLICY_DOCUMENT_KIND'}
PAY_REUSE = ORD_REUSE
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
for gc, ko, en, basis, desc, vs in EXTRA_GROUPS:  # 컬럼 없는 그룹 (CL-75 A)
    G.append((gc, None, ko, en, f'컬럼 없음. {desc} ({basis})', 'N', DPH, vs))
assert len({x[0] for x in G}) == len(G)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS) | set(CMMJ) | set(ADM) | set(SYSG) | set(BATG) | set(NTFG) | set(CLMG) | set(PRMG) | set(DSPG) | set(RVWG) | {'REVIEW_POLICY'})
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = (list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values())
       + list(CMMJ.values()) + list(ADM.values()) + list(SYSG.values()) + list(BATG.values()) + list(NTFG.values()) + list(CLMG.values()) + list(PRMG.values()) + list(DSPG.values()) + list(RVWG.values())
       + [{'gid': 0, 'codes': ADMJ['added_values']}, {'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}])
MG = max(v['gid'] for v in ALL if v['gid'] < 1741); MC = max(x for v in ALL for x in v['codes'].values() if x < 103501)  # 자기 블록 앞 번호만
# 시작 번호 고정: 리뷰 블록(그룹 1740, 값 103500) 다음.
PRM_FIRST_G, PRM_FIRST_C = 1741, 103501
PRM_LAST_G, PRM_LAST_C = 1760, 103640
g, c = PRM_FIRST_G, PRM_FIRST_C
G0, C0 = g, c
# 2026-12-08에 매긴 번호는 그대로 둔다. 아직 열지 않은 그룹(신청인·개인정보 요구·권리침해·악성·증빙·검사)과 값(HEIC·PDF, 정책값 3개)의 번호는 비워 두고, 여는 때 같은 번호로 넣는다. 2026-12-25에 더한 그룹과 값은 그 뒤 번호를 받는다
RESERVED = {'INQUIRY_KIND': (1741, 103501, ['GENERAL', 'RIGHTS_INFRINGEMENT', 'AFTER_SERVICE', 'PRIVACY_REQUEST']), 'INQUIRY_RESULT_NOTICE_CHANNEL': (1742, 103505, ['SMS', 'EMAIL']),
 'INQUIRY_STATUS': (1743, 103507, ['RECEIVED', 'IN_PROGRESS', 'WAITING_CUSTOMER', 'ANSWERED', 'CLOSED', 'WITHDRAWN']), 'INQUIRY_CLOSE_REASON': (1744, 103513, ['ANSWER_PERIOD_PASSED', 'NO_CUSTOMER_RESPONSE', 'AGENT_CLOSED', 'DUPLICATE_SPAM']),
 'PRIVACY_REQUEST_TYPE': (1745, 103517, ['VIEW', 'CORRECTION', 'DELETION', 'PROCESSING_SUSPENSION', 'CONSENT_WITHDRAWAL']), 'INQUIRY_RIGHTS_ACTION': (1746, 103522, ['DELETED', 'TEMP_MEASURE', 'NO_ACTION']),
 'INQUIRY_ABUSIVE_REASON': (1747, 103525, ['VERBAL_ABUSE', 'REPEATED', 'FALSE_REPORT', 'SPAM']), 'INQUIRY_WRITER_TYPE': (1748, 103529, ['CUSTOMER', 'AGENT', 'SYSTEM']), 'INQUIRY_FILE_FORMAT': (1749, 103532, ['JPG', 'PNG', 'HEIC', 'PDF']),
 'INQUIRY_EVIDENCE_KIND': (1750, 103536, ['POWER_OF_ATTORNEY', 'FAMILY_RELATION_CERT', 'ID_CARD_COPY', 'OTHER']), 'INQUIRY_ATTACHMENT_SCAN_STATUS': (1751, 103540, ['PENDING', 'PASSED', 'BLOCKED']),
 'POLICY_DOCUMENT_KIND': (1752, 103543, ['TERMS_OF_SERVICE', 'PRIVACY_POLICY', 'PRIVACY_NOTICE', 'CONSENT_NOTICE', 'LEGAL_GUARDIAN_NOTICE']),
 'INQUIRY_TYPE': (1753, 103548, ['DELIVERY', 'DELIVERY_STATUS', 'DELIVERY_ADDRESS_CHANGE', 'DELIVERY_SHORTAGE_DAMAGE', 'ORDER_PAYMENT', 'ORDER_CHANGE', 'PAYMENT_REFUND', 'CLAIM', 'RETURN', 'EXCHANGE', 'PRODUCT', 'PRODUCT_INFO', 'AFTER_SERVICE', 'MEMBER', 'ACCOUNT', 'BENEFIT',
                                 'PRIVACY_RIGHTS', 'PRIVACY_REQUEST', 'RIGHTS_INFRINGEMENT', 'ETC', 'OTHER_INQUIRY']),
 'INQUIRY_POLICY': (1754, 103570, ['INQUIRY_REOPEN_PERIOD', 'INQUIRY_NO_RESPONSE_CLOSE_PERIOD', 'INQUIRY_SATISFACTION_PERIOD', 'INQUIRY_DEADLINE_ALERT_HOURS', 'INQUIRY_ATTACHMENT_MAX_CNT', 'INQUIRY_ATTACHMENT_MAX_SIZE', 'INQUIRY_SENSITIVE_EVIDENCE_RETENTION', 'PRIVACY_REQUEST_LEGAL_DAYS']),
 'PRIVACY_REQUESTER_TYPE': (1755, 103579, ['SELF', 'LEGAL_REPRESENTATIVE', 'DELEGATE']), 'PRIVACY_REQUEST_RESULT': (1756, 103582, ['ACCEPTED', 'PARTIALLY_LIMITED', 'DEFERRED', 'REFUSED'])}
GID, CODEID = {k: v[0] for k, v in RESERVED.items()}, {(k, x): v[1] + i for k, v in RESERVED.items() for i, x in enumerate(v[2])}
CODEID[('PRIVACY_REQUEST_TYPE', 'TRANSMISSION')] = 103578
ADDID = {('REQUEST_CHANNEL_CD', 'EMAIL'): 103569}  # ord/cmm.py OTHER_BLOCK_VALS의 EMAIL 번호와 맞춤 (주문 OC-356 A)
assert len(set(CODEID.values()) | set(ADDID.values())) == len(CODEID) + 1
PGID = GID['INQUIRY_POLICY']; g, c = max(GID.values()) + 1, max(CODEID.values()) + 1
# 3차 새 블록 (2번이 나눔: 9번 몫 그룹 2161~2220, 값 106001~106400 가운데 고객센터가 2161~2165, 106001~106020을 쓴다). V96이 쓴 번호를 지키려고 따로 받는다
_g3, _c3 = 2161, 106001
# CL-229 A, CL-231 A: 뒤에 더한 확인 방법 2개와 정책값 3개는 9번의 다음 빈 번호에서
_E3 = {('IDENTITY_VERIFICATION_METHOD', 'RECORD_MATCH'): 106081, ('IDENTITY_VERIFICATION_METHOD', 'DELIVERY_ADDRESS_MAIL'): 106082, ('INQUIRY_POLICY', 'PRIVACY_OBJECTION_WAIT_DAYS'): 106083, ('INQUIRY_POLICY', 'PRIVACY_RESULT_VIEW_DAYS'): 106084, ('INQUIRY_POLICY', 'GUEST_PRIVACY_ALTERNATIVE_YN'): 106085, ('INQUIRY_POLICY', 'INQUIRY_PDF_ENABLED_YN'): 106108, ('INQUIRY_POLICY', 'INQUIRY_PDF_MAX_PAGE_CNT'): 106109}
for x in G:
    if x[1] not in ('APPLICANT_TYPE_CD', 'IDENTITY_VERIFICATION_METHOD_CD', 'REVIEW_STATUS_CD'): continue
    GID[x[0]] = _g3; _g3 += 1
    for v in x[7]:
        if v[0] in ('RECORD_MATCH', 'DELIVERY_ADDRESS_MAIL'): continue
        CODEID[(x[0], v[0])] = _c3; _c3 += 1
for x in G:   # 상담 평가 (CL-224 A). 앞의 번호를 지키려고 따로 돈다
    if x[1] != 'ABUSE_REASON_CD': continue
    GID[x[0]] = _g3; _g3 += 1
    for v in x[7]: CODEID[(x[0], v[0])] = _c3; _c3 += 1
assert _g3 - 1 <= 2165 and _c3 - 1 <= 106020, '고객센터 3차 블록을 넘음'
CODEID.update({(next(x[0] for x in G if x[1] == 'IDENTITY_VERIFICATION_METHOD_CD') if k[0] == 'IDENTITY_VERIFICATION_METHOD' else k[0], k[1]): v for k, v in _E3.items()})
for x in G:
    if x[0] not in GID: GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[0], v[0]) not in CODEID: CODEID[(x[0], v[0])] = c; c += 1
for r in POLICY:
    if ('INQUIRY_POLICY', r[0]) not in CODEID: CODEID[('INQUIRY_POLICY', r[0])] = c; c += 1
assert c - 1 <= PRM_LAST_C and g - 1 <= PRM_LAST_G, '고객센터 블록을 넘음'
LG, LC = g - 1, c - 1
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= PRM_LAST_G)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= PRM_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 고객센터 블록(그룹 {G0}~{PRM_LAST_G}, 값 {C0}~{PRM_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'

COLMAP = {}
for x in G:
    if x[1]: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, src in SAME.items(): COLMAP[col] = dict(COLMAP[src])
for col, g in MBR_REUSE.items():
    COLMAP[col] = {k: MBR[g]['codes'][k] for k in (PII_VALUES if col == 'PII_RETENTION_REASON_CD' else MBR[g]['codes'])}
for col, g in ORD_REUSE.items():
    COLMAP[col] = {**ORD[g]['codes'], **{v: ADDID[(c2, v)] for c2, v in LATE_ADD if c2 == col}}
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
 ('코드 그룹 이름', '새 그룹 이름은 다른 도메인과 겹치지 않게 `INQUIRY_`·`PRIVACY_REQUEST_`·`POLICY_DOCUMENT_` 접두어를 붙였다(`GROUP_NAME`, 생성기가 16개 도메인 그룹 이름과 겹치지 않는지 검사).'),
 ('다른 도메인 재사용', '판매 채널 `SALES_CHANNEL`(1001)·동의 항목 `CONSENT_ITEM`·개인정보 보유 사유 `PII_RETENTION_REASON`(1007)의 `INQUIRY_RECORD`는 회원, 접수 경로는 주문 처리 기록 `REQUEST_CHANNEL` 그룹을 재사용해 원래 번호를 쓴다 (CL-47 A). 문의 안에서는 마지막 메시지 작성자 유형이 메시지 작성자 유형 그룹을 쓴다.'),
 ('주문 그룹에 더하는 값', f'접수 경로 이메일 `EMAIL`은 주문 그룹 `REQUEST_CHANNEL`에 더하는 값이라 번호를 고객센터 블록에서 받았다({ADDID[("REQUEST_CHANNEL_CD", "EMAIL")]}, CL-47 A). 주문 정의서·CHECK에 더하는 것은 주문 넘김이고, 공유 그룹이 되어 소유가 `SYS`로 바뀐다(CM-3 B).'),
 ('문의 유형 [제안]', '`INQUIRY_TYPE` 대·중 값은 반영 때 넣은 예시다 (CL-75 A). 처리 기한은 상담 조직을 정할 때 정한다. 담당 팀은 개인정보 요구·권리침해 요청이 개인정보 보호 담당 `PRIVACY_OFFICER`, 나머지가 고객 응대 `CUSTOMER_SERVICE` (관리자 AD-30 A).'),
 ('정책값', f'고객센터 정책 그룹 `INQUIRY_POLICY` 값 {NPV}개 중 [미정] {NPU}개 (CM-26 A). 첨부 크기 단위는 메가바이트 `MEGABYTE` (공통코드 CM-38 A).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 고객센터 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-08 · 고객센터 컬럼 검토 CL-43~CL-106 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개(컬럼 없는 문의 유형 그룹 포함) + 고객센터 정책 그룹 1개 · 새 코드 값 {NV - NPV}개(주문 그룹에 더하는 <code>EMAIL</code> 1개 포함) + 정책값 {NPV}개 · 다른 도메인 그룹 재사용 4개(회원 3, 주문 1, 원래 번호)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 모든 테이블이 3차라 그룹 차수는 모두 3차다 (CL-85 A, 차수-5 B).<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 고객센터 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드·관리자·시스템·배치·알림·클레임·프로모션·전시·리뷰 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 리뷰 블록 값 자리 103500까지)를 넣은 뒤, 고객센터 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 {PRM_LAST_G}까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {PRM_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">CLM</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("INQUIRY_POLICY")}</td><td>{ln("고객센터 정책 기준값", "Inquiry Policy Threshold")}</td><td class="ty">CLM</td><td class="n">N</td><td class="n">3차</td>'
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
body += ('<h2 class="g t">3. 다른 도메인 그룹에 더하는 값</h2><div class="box">주문 처리 기록 접수 경로 그룹 <code>REQUEST_CHANNEL</code>(그룹 ID ' + str(ORD['REQUEST_CHANNEL']['gid']) + ')에 더한다. 주문 정의서·CHECK 반영은 주문 넘김 (CL-47 A).</div>'
         + vtable(ORD['REQUEST_CHANNEL']['gid'], 'REQUEST_CHANNEL', '접수 경로 (주문 그룹)', 'Y', 'REQUEST_CHANNEL_CD', [(ADDID[(c2, v)], v, k, e, d, sn) for c2, v in LATE_ADD for (vv, k, e, d, sn) in CODES[c2] if vv == v]))
body += '<h2 class="g t">4. 고객센터 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A). <br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 나머지는 질문 표·예시의 값이다.</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · INQUIRY_POLICY — 고객센터 정책 기준값 <span style="font-weight:400;color:#666">· 소유 CLM · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("INQUIRY_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{"DECIMAL" if u == "PERCENT" else "INTEGER"}</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 고객센터 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['INQUIRY_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('INQUIRY_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {f'{c}:{v}': i for (c, v), i in ADDID.items()}}, open(os.path.join(OUT, 'code_ids_cs.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
