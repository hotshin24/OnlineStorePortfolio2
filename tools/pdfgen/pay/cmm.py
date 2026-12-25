import os as _o2, sys as _s2; _s2.path.insert(0, _o2.path.join(_o2.path.dirname(_o2.path.abspath(__file__)), '..', 'util')); from shared_groups import SHARED_SYS, SEED_NOTE, owner as _own, fmt as _fmt
ATTR_FMT = {'PAYMENT_FAILURE_REASON_CD': [(1, 'TEXT'), (2, 'TEXT')], 'MANUAL_CHECK_REASON_CD': [(2, 'TEXT')]}  # 2026-12-07 PYC-207 반영 때 함께 (질문 9 A): ATTR1 쓰는 상태, ATTR2 그룹. 외부 적립 행사 그룹은 PYC-204 A 그대로
# 결제 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_pay.json을 만든다
# (2026-12-05 사용자 지시 "결제 컬럼정의서 보니까 코드 식별 번호가 하나도 안 들어가 있다. 넣어라", 질문 5개 답 "a, a, a, a, a").
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 code_ids_prd.json> <배송 code_ids_dlv.json> <주문 code_ids_ord.json>
# <정의서 출력 폴더>에 cmm.html과 code_ids_pay.json을 쓴다. pay/render.py가 같은 폴더의 code_ids_pay.json을 읽는다.
# 답 1 A: 번호는 다른 도메인 마지막 번호 다음 20 단위 블록(시작 번호 고정). 답 2 A: 카드사·휴대폰 통신사는 회원 그룹 재사용(값을 회원에 맞춤),
# 결제 인증 방식은 새 그룹 `CARD_AUTHENTICATION_METHOD`. 답 3 A: API 호출 결과·서명 검증 결과는 배송 그룹 재사용, 서명 검증 대기 `PENDING`은 공통 값으로 더함.
# 답 4 A: 결제 공통코드 PDF, 재사용은 원래 번호, 개인정보 보유 사유 값은 회원 그룹 `PII_RETENTION_REASON`에 더함.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, REUSE, TABLE_GROUPS, PHASE, PHASE_COL
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[5], encoding='utf-8'))
ORD = dict(_ORDJ['groups']); ORD_PII = _ORDJ['pii_values']['codes']

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
def tphase(t): return PHASE.get(t, '2차')
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for g, cs in t['cols']:
        for c in cs:
            if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
JSON_ONLY = {'EVIDENCE_FILE_TYPE_CD': ('증빙 파일 유형', 'Evidence File Type', '`PAY_PAYMENT_SUPPLEMENT` 증빙 파일 JSON 안의 값 (PYC-96 B)')}
assert set(CODES) - set(USES) == set(JSON_ONLY) | {'PII_RETENTION_REASON_CD'}, set(CODES) - set(USES)
PII_COL, PII_GROUP = 'PII_RETENTION_REASON_CD', 'PII_RETENTION_REASON'
PII_TABLES = [t['t'] for t in ORDER if t['pii']]
# 다른 도메인 그룹 재사용 (원래 번호)
MBR_REUSE = {'PAYMENT_METHOD_CD': 'PAYMENT_METHOD', 'AFFECTED_PAYMENT_METHOD_CD': 'PAYMENT_METHOD',  # 회원 C-225 B
             'CARD_COMPANY_CD': 'CARD_COMPANY', 'CARD_ACQUIRER_CD': 'CARD_COMPANY', 'MOBILE_CARRIER_CD': 'MOBILE_CARRIER'}  # 답 2 A
DLV_REUSE = {'API_CALL_RESULT_CD': 'API_CALL_RESULT', 'SIGNATURE_VERIFICATION_RESULT_CD': 'SIGNATURE_VERIFICATION_RESULT'}  # 답 3 A
DLV_ONLY = {('API_CALL_RESULT', 'IN_PROGRESS')}  # 배송 연동 로그만 쓰는 값 (배송 DC-264 A). 결제 CHECK에는 없다
DLV_ADD = {('SIGNATURE_VERIFICATION_RESULT', 'PENDING')}  # 배송 그룹에 결제가 더하는 공통 값 (결제 블록에서 번호)
PAY_SAME = {c: g + '_CD' for c, g in REUSE.items() if c not in MBR_REUSE}  # 결제 안 재사용 (다른 이름 컬럼이 같은 값 목록)
GROUP_NAME = {'PAYMENT_AUTHENTICATION_METHOD_CD': 'PAYMENT_AUTHENTICATION_METHOD'}  # 답 2 A: 회원 본인인증 수단 그룹과 뜻이 다름
GROUP_NAME.update({'MANUAL_CHECK_REASON_CD': 'PAYMENT_MANUAL_CHECK_REASON', 'ROUTING_SCOPE_CD': 'PG_ROUTING_SCOPE', 'SETTLEMENT_METHOD_CD': 'PG_SETTLEMENT_METHOD', 'LAST_FAILURE_STAGE_CD': 'WEBHOOK_FAILURE_STAGE', 'RESPONSE_DECISION_CD': 'CHARGEBACK_RESPONSE_DECISION'})  # 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109): 컬럼 이름은 그대로, 그룹 코드만
for c, g in MBR_REUSE.items(): assert list(MBR[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in DLV_REUSE.items():
    assert [v for v in CODES[c] if (g, v[0]) not in DLV_ADD] and [v[0] for v in CODES[c] if (g, v[0]) not in DLV_ADD] == [v for v in DLV[g]['codes'] if (g, v) not in DLV_ONLY], (c, g)
for c, s in PAY_SAME.items(): assert [v[0] for v in CODES[s]] == [v[0] for v in CODES[c]], (c, s)
assert not (set(v[0] for v in CODES[PII_COL]) & (set(MBR[PII_GROUP]['codes']) | set(ORD_PII)))

# 새 그룹 (문서 순서 = 컬럼이 처음 나오는 순서)
G = []
for col in list(USES) + list(JSON_ONLY):
    if col in MBR_REUSE or col in DLV_REUSE or col in PAY_SAME or col == PII_COL: continue
    gc = GROUP_NAME.get(col, col[:-3])
    if col in JSON_ONLY:
        ko, en, cols = JSON_ONLY[col]; ck, ph = 'N', '1차'
    else:
        uses = USES[col]
        ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
        ucols = uses + [(t, c) for rc, s in PAY_SAME.items() if s == col for t, c in USES[rc]]
        ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
        ph = '1차' if any(cphase(t, c[0]).startswith('1차') for t, c in ucols) else '2차'
        cols = ', '.join(f'`{t}.{c[0]}`' for t, c in ucols)
    G.append((gc, col, ko, en, cols, ck, ph, [(v[0], v[1], v[2], v[3]) for v in CODES[col]]))
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 2)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
_clash = ({x[0] for x in G} | {'MERCHANT_FUNDED_EXTERNAL_PROMOTION'}) & (set(MBR) | set(PRD) | set(DLV) | set(ORD))
assert not _clash, _clash
ALL = list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + [{'gid': 0, 'codes': ORD_PII}]
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# 결제 블록 시작 번호는 고정한다 (배송 DLV_FIRST_G·C, 주문 ORD_FIRST_G·C와 같은 방식). 처음 계산값(주문 블록 그룹 1350·값 101660 다음 20 단위 블록)과 같다.
# 다른 도메인이 코드를 더하면 이 블록 뒤 빈 블록에서 받아야 하고, 겹치면 아래 assert로 멈춘다.
PAY_FIRST_G, PAY_FIRST_C = 1361, 101661
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~, 2026-12-06 C-268 A)는 뺀다
MG = max(v['gid'] for v in ALL if v['gid'] < PAY_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < PAY_FIRST_C)
g, c = PAY_FIRST_G, PAY_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
# 2026-12-06 PYC-198 A·PYC-199 A·PYC-202 A: 기존 그룹에 더한 값은 기존 번호를 밀지 않게 결제 블록 끝(개인정보 보유 사유 뒤, 101985~102000)에서 받는다
PAY_LATE_VALS = [('ADDITIONAL_PAYMENT_REASON', 'RETURN_DELIVERY_FEE'), ('ADDITIONAL_PAYMENT_REASON', 'REPAIR_FEE'), ('REFUND_DEDUCTION_REASON', 'RETURN_DELIVERY_FEE'), ('REFUND_DEDUCTION_REASON', 'FREEBIE_NOT_RETURNED'),
                 ('REFUND_DEDUCTION_REASON', 'MULTIPLE'), ('POINT_ACCRUAL_REASON', 'CLAIM_COMPENSATION'), ('DEPOSIT_CREDIT_REASON', 'DELAY_COMPENSATION'), ('DEPOSIT_CREDIT_REASON', 'CLAIM_COMPENSATION')]
# 2026-12-10 PYC-209 A: 뺀 값은 번호 자리를 비워 두고 다시 쓰지 않는다 (키 = (그룹, 앞 값) → 뺀 값). 뒤 번호가 밀리지 않게 그 자리를 건너뛴다
PAY_RETIRED_AFTER = {('POINT_ACCRUAL_REASON', 'PURCHASE'): 'REVIEW', ('MISMATCH_TYPE', 'RESTORE_MISSING'): 'WITHDRAWAL_DIFF'}  # WITHDRAWAL_DIFF는 2026-12-12 PYC-214 B
# 2026-12-12 PYC-215 A: 나중에 더한 새 그룹은 기존 번호를 밀지 않게 값은 늦은 값 뒤(101993~), 그룹은 결제 그룹 끝(1431~)에서 받는다
PAY_LATE_NEW = ['WITHDRAWAL_MANUAL_CHECK_REASON']
# 2026-12-13 PYC-216 A: 결제 수단 목록을 따라 쓰는 수단 범위 그룹에 생긴 외부 상품권 값은 새 그룹 값 뒤(101996)에서 받는다 (결제 수단 값 자체는 회원 그룹 1164)
PAY_LATE_VALS2 = [('PAYMENT_METHOD_SCOPE', 'GIFT_CERTIFICATE'), ('PAYMENT_REFUND_REASON', 'CUSTOMER_WITHDRAWAL_REFUND'), ('REFUND_EXECUTION_REASON', 'CUSTOMER_WITHDRAWAL_REFUND')]  # PYC-218 A 101997·101998
# 2026-12-25 결제 2차 확정 (PYC-232 A~PYC-234 A): 새 그룹과 값은 결제 2차 블록 그룹 2051~2060, 값 105241~105260에서 받는다. 더할 때는 끝에 더한다
PAY_P2_G, PAY_P2_C, PAY_P2_LAST_G, PAY_P2_LAST_C = 2051, 105241, 2060, 105260
PAY_P2_NEW = ['CHARGEBACK_RESPONSE_DECISION']
PAY_P2_VALS = [('TAX_INVOICE_STATUS', 'UNKNOWN'), ('MISMATCH_RESOLUTION_METHOD', 'DIFFERENCE_ACCEPTED'), ('MISMATCH_RESOLUTION_STATUS', 'IN_PROGRESS'), ('CASH_RECEIPT_PROCESS_STATUS', 'UNKNOWN'), ('POINT_ACCRUAL_REASON', 'ERROR_CORRECTION'), ('DEPOSIT_CREDIT_REASON', 'ERROR_CORRECTION'), ('POINT_TRANSACTION_TYPE', 'WITHDRAWAL_FORFEITURE'), ('POINT_ACCRUAL_REASON', 'DAMAGE_COMPENSATION'), ('POINT_TRANSACTION_TYPE', 'RETURN_SHIPPING_FEE_DEDUCTION'),
               ('DEPOSIT_TRANSACTION_TYPE', 'CARD_REFUND_CONVERSION'), ('DEPOSIT_TRANSACTION_TYPE', 'CARD_REFUND_CONVERSION_CANCEL'), ('PAYMENT_REFUND_REASON', 'WITHDRAWAL_DEPOSIT_REFUND'), ('REFUND_EXECUTION_REASON', 'WITHDRAWAL_DEPOSIT_REFUND'), ('REFUND_HOLD_REASON', 'TRANSFER_APPROVAL_PENDING')]  # PYC-253 A 105252~105256
if 'PAYOUT_STATUS_CD' in CODES: PAY_LATE_NEW = ['PAYOUT_MANUAL_CHECK_REASON']   # NS-119 B
PAY_FIXED = {'PG_ENVIRONMENT': (2259, 106681)}  # 결제 블록의 값 번호가 모자라 2번의 번호표에서 받음 (정산 WC-462 A)
for x in G:
    if x[0] in PAY_FIXED:
        GID[x[0]] = PAY_FIXED[x[0]][0]
        for i, v in enumerate(x[7]): CODEID[(x[0], v[0])] = PAY_FIXED[x[0]][1] + i
        continue
    if x[0] in PAY_LATE_NEW or x[0] in PAY_P2_NEW: continue
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[0], v[0]) in PAY_LATE_VALS or (x[0], v[0]) in PAY_LATE_VALS2 or (x[0], v[0]) in PAY_P2_VALS: continue
        CODEID[(x[0], v[0])] = c; c += 1
        if (x[0], v[0]) in PAY_RETIRED_AFTER: c += 1
for k in sorted(DLV_ADD): CODEID[k] = c; c += 1
for v in CODES[PII_COL]: CODEID[(PII_GROUP, v[0])] = c; c += 1
assert c == 101985, c
for k in PAY_LATE_VALS: assert any(x[0] == k[0] and any(v[0] == k[1] for v in x[7]) for x in G), k; CODEID[k] = c; c += 1
assert c == 101993, c
for gn in PAY_LATE_NEW:
    for v in next(x for x in G if x[0] == gn)[7]: CODEID[(gn, v[0])] = c; c += 1
for k in PAY_LATE_VALS2: assert any(x[0] == k[0] and any(v[0] == k[1] for v in x[7]) for x in G), k; CODEID[k] = c; c += 1
assert c - 1 <= 102000, '결제 늦은 값이 상품 PRD_LATE6 블록(102001~)과 겹침'
# 2026-12-06 PYC-204 A: 값 없는 새 그룹(관리자가 값을 더함). 기존 그룹 번호를 밀지 않게 결제 그룹 끝(1430)에서 받는다. 값은 관리자 추가 때 AUTO_INCREMENT(CM-10 A)
PAY_LATE_GROUPS = [('MERCHANT_FUNDED_EXTERNAL_PROMOTION', 'MERCHANT_FUNDED_EXTERNAL_PROMOTION_CD', '우리 부담 외부 적립 행사', 'Merchant-Funded External Accrual Promotion',
                    '`PAY_PAYMENT_SUPPLEMENT.MERCHANT_FUNDED_EXTERNAL_PROMOTION_CD` · 관리자 값 수정 허용(`ADMIN_VALUE_EDIT_YN` = Y) · `ATTR1` 간편결제사(참조 그룹 `EASY_PAY_PROVIDER`), `ATTR2` 시작일, `ATTR3` 종료일(형식 `DATE`) · 시드 값 없음 (프로모션 PM-28 A, PYC-204 A)', 'N', '2차', [])]
for x in PAY_LATE_GROUPS: GID[x[0]] = g; g += 1
for gn in PAY_LATE_NEW: GID[gn] = g; g += 1
assert g - 1 <= 1440, '결제 그룹이 상품 PRD_LATE6 그룹(1441~)과 겹침'
LG, LC = g - 1, c - 1
g, c = PAY_P2_G, PAY_P2_C
for gn in PAY_P2_NEW:
    GID[gn] = g; g += 1
    for v in next(x for x in G if x[0] == gn)[7]: CODEID[(gn, v[0])] = c; c += 1
for k in PAY_P2_VALS: assert any(x[0] == k[0] and any(v[0] == k[1] for v in x[7]) for x in G), k; CODEID[k] = c; c += 1
assert g - 1 <= PAY_P2_LAST_G and c - 1 <= PAY_P2_LAST_C, '결제 2차 블록을 넘음'
assert not [v for v in ALL if PAY_P2_G <= v['gid'] <= PAY_P2_LAST_G] and not [x for v in ALL for x in v['codes'].values() if PAY_P2_C <= x <= PAY_P2_LAST_C], '다른 도메인 번호가 결제 2차 블록과 겹침'
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= LG)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= LC)
assert not _og and not _oc, f'다른 도메인 번호가 결제 블록(그룹 {G0}~{LG}, 값 {C0}~{LC})과 겹침: 그룹 {_og}, 값 {_oc}. 그 도메인 생성기에서 결제 블록 뒤 번호를 받게 고친다'

COLMAP = {}
for x in G: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, gname in MBR_REUSE.items(): COLMAP[col] = dict(MBR[gname]['codes'])
for col, gname in DLV_REUSE.items(): COLMAP[col] = {v[0]: DLV[gname]['codes'].get(v[0]) or CODEID[(gname, v[0])] for v in CODES[col]}
for col, src in PAY_SAME.items(): COLMAP[col] = dict(COLMAP[src])
COLMAP[PII_COL] = {v[0]: CODEID[(PII_GROUP, v[0])] for v in CODES[PII_COL]}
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
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다. 결제 인증 방식만 회원 본인인증 수단 그룹(`IDENTITY_VERIFICATION_METHOD`)과 뜻이 달라 `PAYMENT_AUTHENTICATION_METHOD`로 했다 (2026-12-05 답 2 A). 다른 도메인 그룹 이름과 겹치지 않는다(생성기가 검사).'),
 ('카드사·휴대폰 통신사 값', '회원 그룹(`CARD_COMPANY` 1004, `MOBILE_CARRIER` 1024)의 값으로 맞췄다 (답 2 A): `KB` → `KB_KOOKMIN`, `NH` → `NH_NONGHYUP`, `LGU` → `LG_UPLUS`, 알뜰폰 `MVNO` → 망별 3개. PG가 주는 값은 애플리케이션이 바꿔 넣는다. PG가 알뜰폰 망을 구분해 주는지는 계약 PG 확인.'),
 ('배송 그룹 공유', 'API 호출 결과(1288)·서명 검증 결과(1289)는 배송 그룹을 함께 쓰고 소유 도메인은 `SYS`이다 (답 3 A). 결제가 더한 검증 대기 `PENDING`은 배송 CHECK에는 넣지 않는다.'),
 ('개인정보 보유 사유 값', '결제 값 2개는 회원 그룹 `PII_RETENTION_REASON`(1007)에 더하는 값으로 결제 블록 끝에서 번호를 받았다 (답 4 A). 회원 공통코드 문서의 그룹 설명에 결제 컬럼을 더해야 한다 (회원 도메인을 다시 열 때).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 결제 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-12-05 · 결제 도메인 결정(12개 분야, 컬럼 검토 PYC-n) 기준 · 테이블 구조는 공통코드 정의서(<code>운영기반_컬럼정의서_검토용.pdf</code>)에 있다 · 그룹과 값은 모두 제안</div>'
        f'<div class="box">새 코드 그룹 {len(G) + len(PAY_LATE_GROUPS)}개 · 새 코드 값 {NV}개 (배송 그룹에 더한 값 {len(DLV_ADD)}개, 회원 그룹 <code>PII_RETENTION_REASON</code>에 더한 값 {len(CODES[PII_COL])}개 포함) · '
        f'다른 그룹 재사용 컬럼 {len(MBR_REUSE) + len(DLV_REUSE) + len(PAY_SAME)}개 (회원 {len(MBR_REUSE)}, 배송 {len(DLV_REUSE)}, 결제 안 {len(PAY_SAME)})</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 그룹은 <code>CODE_GROUP_ID</code>, 값은 <code>CODE_ID</code>로 알려 주면 된다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 코드 저장 방식 A (2026-11-22): 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 노란 행 / 빨간 표시: 결정 항목에 없던 제안이거나 확인이 필요한 것.<br>· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 차수는 그 그룹을 쓰는 컬럼 중 가장 빠른 차수다.<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 결제 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += (f'<div class="box">{il(SEED_NOTE)}</div>' '<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문 도메인 코드(마지막 그룹 {MG}, 마지막 값 {MC})를 넣은 뒤, 결제 도메인 마이그레이션이 새 캐시 블록(20 단위)에서 번호를 받는다고 가정했다 (2026-12-05 답 1 A, 시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}, <code>CODE_ID</code> {C0}~{LC}.</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:3%"><col style="width:3%"><col style="width:7%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G + PAY_LATE_GROUPS:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">PAY</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols + (" · " + _fmt(ATTR_FMT[col]) if col in ATTR_FMT else ""))}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += ('<div style="page-break-inside:avoid"><h2>2. 다른 그룹 재사용 (새 그룹 행 없음)</h2><table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:8%"><col style="width:35%"><col style="width:20%"><col style="width:4%"><col style="width:6%"></colgroup>'
         '<tr><th>그룹 ID</th><th>그룹 코드</th><th>소유</th><th>결제 도메인에서 쓰는 곳</th><th>값 번호</th><th>확정</th><th>메모</th></tr>')
def _where(col): return ', '.join(f'`{t}.{c[0]}`' for t, c in USES[col])
for col, gname in MBR_REUSE.items():
    body += f'<tr><td class="n">{MBR[gname]["gid"]}</td><td class="p">{pn(gname)}</td><td>{_own("회원", gname)}</td><td>{il(_where(col))}</td><td>회원 공통코드 문서의 번호</td>{CKS}</tr>'
for col, gname in DLV_REUSE.items():
    add = [v for (g2, v) in DLV_ADD if g2 == gname]
    note = '배송 공통코드 문서의 번호' + ''.join(f', `{v}`는 {CODEID[(gname, v)]} (결제 블록에서 더함)' for v in add)
    body += f'<tr class="cf"><td class="n">{DLV[gname]["gid"]}</td><td class="p">{pn(gname)}</td><td>배송 (소유 <code>SYS</code>)</td><td>{il(_where(col))}</td><td>{il(note)}</td>{CKS}</tr>'
for col, src in PAY_SAME.items():
    gname = GROUP_NAME.get(src, src[:-3])
    body += f'<tr><td class="n">{GID[gname]}</td><td class="p">{pn(gname)}</td><td>결제</td><td>{il(_where(col))}</td><td>이 문서 3장의 같은 그룹 번호</td>{CKS}</tr>'
body += (f'<tr class="cf"><td class="n">{MBR[PII_GROUP]["gid"]}</td><td class="p">{pn(PII_GROUP)}</td><td>회원 (공통)</td><td>{il(", ".join(f"`{t}.{PII_COL}`" for t in PII_TABLES))}</td>'
         f'<td>결제 값 {len(CODES[PII_COL])}개는 결제 블록 끝 {", ".join(str(CODEID[(PII_GROUP, v[0])]) for v in CODES[PII_COL])}</td>{CKS}</tr>')
body += '</table></div>'
body += '<h2 class="g t">3. 코드 값 (SYS_CODE 행)</h2>'
def vtable(gid, gc, ko, ck, rows):
    s = f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {gid} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    s += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:20%"><col style="width:22%"><col style="width:33%"><col style="width:4%"><col style="width:3%"><col style="width:3%"><col style="width:4%"></colgroup><tr>'
          + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
          + th('SORT_SN','정렬') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for vi, (cid, cd, k, e, d, sn) in enumerate(rows, 1):
        cf = ' class="cf"' if '[확인' in d else ''
        s += (f'<tr{cf}><td class="n">{cid}</td><td class="n">{gid}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
              f'<td class="n">{sn or vi}</td><td class="n">Y</td>{CKS}</tr>')
    return s + '</table></div>'
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += vtable(GID[gc], gc, ko, ck, [(CODEID[(gc, v[0])], v[0], v[1], v[2], v[3], None) for v in vals])
for gc, col, ko, en, cols, ck, ph, vals in PAY_LATE_GROUPS:
    body += (f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {GID[gc]} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck} · 값 0개</span></h3>'
             '<div class="box">시드 값 없음. 행사가 생길 때 관리자가 값(코드, 이름, <code>ATTR1</code> 간편결제사, <code>ATTR2</code> 시작일, <code>ATTR3</code> 종료일)을 더한다 (PYC-204 A). 예: <code>NPAY_202705_5PCT</code> 네이버페이 5% 추가 적립, <code>NAVER_PAY</code>, 2027-05-01, 2027-05-31.</div></div>')
for gname, v0 in sorted(DLV_ADD):
    col = next(c for c, g2 in DLV_REUSE.items() if g2 == gname); v = next(x for x in CODES[col] if x[0] == v0)
    body += vtable(DLV[gname]['gid'], gname, '서명 검증 결과 (배송 그룹에 결제가 더하는 값만)', 'Y', [(CODEID[(gname, v0)], v[0], v[1], v[2], v[3], v[4])])
body += vtable(MBR[PII_GROUP]['gid'], PII_GROUP, '개인정보 보유 사유 (회원 그룹에 더하는 결제 값만)', 'Y',
               [(CODEID[(PII_GROUP, v[0])], v[0], v[1], v[2], v[3], None) for v in CODES[PII_COL]])
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 결제 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
json.dump({'groups': {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G + PAY_LATE_GROUPS},
           'added_values': {f'{g2}.{v}': CODEID[(g2, v)] for g2, v in DLV_ADD} | {f'{PII_GROUP}.{v[0]}': CODEID[(PII_GROUP, v[0])] for v in CODES[PII_COL]},
           'col_codes': COLMAP},
          open(os.path.join(OUT, 'code_ids_pay.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + len(PAY_LATE_GROUPS), 'values', NV, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
