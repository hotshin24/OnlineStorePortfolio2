import sys, os, re, html
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, CONFIRM, TS, SEED
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True)
from order import TABLE_GROUPS, COL_GROUPS, REF_BEFORE, CONFIRMED_GROUPS, PHASE, PHASE_COL, PHASE_VAL
P1 = '--phase1' in sys.argv[2:]  # 1차 테이블만 담은 판 (재고와 같은 방식, 2026-11-29 사용자 지시)
SUF = ' 1차' if P1 else ''
FS = '_p1' if P1 else ''
_by = {t['t']: t for t in T}
_order = [n for g, ns in TABLE_GROUPS for n in ns]
assert sorted(_order) == sorted(_by), set(_by) ^ set(_order)
TGRP = {n: g for g, ns in TABLE_GROUPS for n in ns}
GNO = {g: k for k, (g, ns) in enumerate(TABLE_GROUPS, 1)}
GFIRST = {ns[0] for g, ns in TABLE_GROUPS}
for t in T:
    cm = {c[0]: c for c in t['cols']}
    names = [n for g, ns in COL_GROUPS[t['t']] for n in ns]
    assert sorted(names) == sorted(cm), (t['t'], set(cm) ^ set(names))
    t['grp_of'] = {n: g for g, ns in COL_GROUPS[t['t']] for n in ns}
    t['cols'] = [cm[n] for n in names]
T[:] = [_by[n] for n in _order]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 2026-12-13)
import confirm_mark as _CM  # 확인 사항 표: 닫힌 항목은 확정 칸 체크 (2026-12-20)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
def vphase(t, c, v): return PHASE_VAL.get((t, c, v), cphase(t, c))
# 1차 확정 (2026-12-03 사용자 지시 "1차 확정 체크해."): 1차 테이블에서 차수가 1차인 행(컬럼·공통 컬럼·코드 값·인덱스·제약)은 확정 칸을 체크한다.
# 1차 생성 (2차 사용)·FK 2차 컬럼도 1차다. 차수가 2차인 코드 값은 체크하지 않는다 (재고 IC-280 B와 같은 기준). 끄려면 False
P1_CONFIRMED = True
P1_UNCONFIRMED_TABLES = getattr(__import__('data'), 'P1_UNCONFIRMED_TABLES', set())  # C-288 A
def c1(t, ph): return P1_CONFIRMED and tphase(t) == '1차' and ph.startswith('1차') and t not in P1_UNCONFIRMED_TABLES
UNCONFIRMED_X = getattr(__import__('data'), 'UNCONFIRMED_X', set())  # C-246 A
P1_UNCONFIRMED_VALS = getattr(__import__('data'), 'P1_UNCONFIRMED_VALS', set())  # C-296 B
for _k in PHASE_COL: assert any(t['t'] == _k[0] and any(c[0] == _k[1] for c in t['cols']) for t in T), _k
_ALLT = list(T)
if P1:
    T[:] = [t for t in T if tphase(t['t']) == '1차']
    TABLE_GROUPS = [(g, [n for n in ns if tphase(n) == '1차']) for g, ns in TABLE_GROUPS]
    TABLE_GROUPS = [(g, ns) for g, ns in TABLE_GROUPS if ns]
    TGRP = {n: g for g, ns in TABLE_GROUPS for n in ns}
    GNO = {g: k for k, (g, ns) in enumerate(TABLE_GROUPS, 1)}
    GFIRST = {ns[0] for g, ns in TABLE_GROUPS}
CODE_MAP = {}
CODE_KEY = {}
for key, vals in CODES.items():
    k = key.split(' (')[0]
    cols = [c.strip() for c in k.split('/')]
    hit = 0
    for t in _ALLT:
        for c in t['cols']:
            if c[0] in cols:
                CODE_MAP[(t['t'], c[0])] = vals; CODE_KEY[(t['t'], c[0])] = key; hit += 1
    assert hit, key
# 값을 SYS_CODE에만 둔 컬럼(CHECK 없는 그룹)도 정의서에 값 행을 그린다 (지시 규칙 4, 2026-11-30). 값 출처는 cmm/cmm.py 하나(code_values.json).
# 큰 표준 목록(은행, 카드사, 시도, 시군구)은 값 행 대신 참조 행 한 줄 (C-153 A).
import json as _json0
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
from mysql import check_tables as _mysql_check; _mysql_check('회원', T, sys.stderr)  # MySQL에서 만들 수 없는 설계를 경고로 찍는다 (2026-12-04 도구-1 A)
from mysql import binary_collation as _bin  # MY-5 A: 정확 비교 문자 컬럼은 utf8mb4_bin (타입 칸에 BIN)
def tyb(p, ty, tn=None): return ty + ' BIN' if _bin(p, ty, tn) else ty  # tn: 테이블 (정렬 보존 예외는 테이블·컬럼 짝)
_CV = _json0.load(open(os.path.join(OUT, 'code_values.json'), encoding='utf-8'))
CMM_BIG = {'BANK', 'CARD_COMPANY', 'SIDO', 'SIGUNGU'}
CMM_REF = {}
_cmm_hits = {}
for _gc, _g in _CV.items():
    if _gc == 'MEMBER_TAG': continue   # 태그는 관리자가 화면에서 만들고 공통코드에 두지 않는다 (C-401 A, C-224 변경)
    for _tb, _col in re.findall(r'`(MBR_[A-Z_]+)\.([A-Z_]+)`', _g['cols']):
        if (_tb, _col) in CODE_MAP: continue
        _cmm_hits.setdefault((_tb, _col), []).append(_gc)
for (_tb, _col), _gcs in _cmm_hits.items():
    if any(g in CMM_BIG for g in _gcs):
        CMM_REF[(_tb, _col)] = [(g, _CV[g]['ko'], len(_CV[g]['vals'])) for g in _gcs]; continue
    _vals = []
    for g in _gcs:  # 한 컬럼이 여러 그룹을 쓰면(선호 대상 코드) 그룹 이름을 설명 앞에 붙인다
        for n, v in enumerate(_CV[g]['vals'], 1):
            _vals.append((v[0], v[1], v[2], (f'{g} · ' if len(_gcs) > 1 else '') + v[3], n, g))
    CODE_MAP[(_tb, _col)] = _vals; CODE_KEY[(_tb, _col)] = 'CMM:' + '/'.join(_gcs)
CODE_MAP = {k: v for k, v in CODE_MAP.items() if k[0] in {t['t'] for t in T}}
for _k in PHASE_VAL:  # 1차 판(--phase1)은 2차 테이블을 그리지 않으므로 지금 그리는 테이블의 값만 본다 (2026-12-13, 결제 PYC-216 A 값이 2차 저장 결제수단에 있어 멈추던 것)
    if _k[0] in {t['t'] for t in T}: assert any(x[0] == _k[2] for x in CODE_MAP.get(_k[:2], [])), _k
_missing = [(t['t'], c[0]) for t in T for c in t['cols'] if '값 목록' in c[6] and (t['t'], c[0]) not in CODE_MAP]
print('CK 값 목록인데 값 없음:', _missing)
print('값 목록 매핑 컬럼 수:', len(CODE_MAP), '/ 코드 그룹 수:', len(CODES))


CSS = """
.pw { position:relative; } .ps { position:absolute; left:0; top:0; white-space:nowrap; font-size:2px; line-height:1; color:rgba(255,255,255,0.01); } /* 물리명 검색용 투명 사본 (2026-12-03) */
@page { size: A4 landscape; margin: 12mm 10mm; }
h1, h2, h3, h4 { font-weight:400 !important; } /* AppleGothic에 굵은 글꼴이 없어 Chrome 흉내 굵기로 그린 큰 제목은 PDF 검색이 끊김 (2026-12-01) */
body { font-family: 'AppleGothic', 'Apple SD Gothic Neo', sans-serif; font-size: 8.4pt; color:#222; line-height:1.4; }
h1 { font-size: 16pt; margin:0 0 4px; border-bottom: 3px solid #1f4e79; padding-bottom:6px; color:#1f4e79; }
.meta { color:#666; font-size:8pt; margin-bottom:10px; }
h2 { font-size: 12pt; margin:14px 0 4px; color:#1f4e79; page-break-after: avoid; }
h2.t { page-break-before: always; }
h3 { font-size: 10pt; margin:10px 0 4px; page-break-after: avoid; }
table { border-collapse: collapse; width:100%; margin:3px 0 8px; }
tr { page-break-inside: avoid; }
th, td { border:1px solid #bbb; padding:2px 4px; vertical-align:top; text-align:left; }
th { background:#eef2f7; font-weight:600; }
td.n { text-align:center; color:#666; white-space:nowrap; }
td.p { font-family: Monaco, monospace; font-size:7.6pt; overflow-wrap:anywhere; }
td.ph{text-align:center;font-size:7pt;color:#777;white-space:nowrap}td.ph.p1{color:#0b5;font-weight:700}
.en { color:#555; } .ok { color:#1a7f37; font-weight:600; } td.ck.on { color:#1a7f37; }
td.ty { font-family: Monaco, monospace; font-size:7.6pt; white-space:nowrap; }
td.wr { overflow-wrap:anywhere; }
td.ck { text-align:center; width:26px; font-size:11pt; color:#888; }
td.memo { width:90px; } .colspec td.memo { white-space:nowrap; }
tr.sys td { background:#f6f6f6; color:#555; }
h2.g { font-size:14pt; color:#fff; background:#1f4e79; padding:4px 8px; margin:16px 0 6px; page-break-after: avoid; }
h2.g.pb { page-break-before: always; }
tr.cv td { background:#eaf2fa; font-size:7.8pt; border-top:1px dashed #b9cde3; border-bottom:1px dashed #b9cde3; }
tr.cv td:first-child { border-left:4px solid #3d6fa8; }
tr.cv.first td { border-top:1px solid #3d6fa8; }
tr.cv.last td { border-bottom:2px solid #3d6fa8; }
tr.cv td.p { padding-left:14px; }
.rel { margin-top:4px; border:1px solid #c5d6ea; border-left:4px solid #3d6fa8; background:#fff; border-radius:2px; padding:3px 6px 3px 7px; }
.rel .rh { font-size:7.4pt; font-weight:700; color:#3d6fa8; letter-spacing:0.5px; margin-bottom:1px; }
.rel ul { margin:0; padding-left:12px; } .rel li { margin:0; font-size:7.8pt; color:#333; }
tr.grp td { background:#dde7f3; font-weight:700; color:#1f4e79; }
.colspec tr.grp td { background:#e2f0e6; color:#1d5e3a; border-top:2px solid #3f8f5f; }
tr.cf td { background:#fff6e0; }
tr.ref td { background:#f7f5ee; font-size:7.8pt; border-top:2px dashed #a08a3c; border-bottom:2px dashed #a08a3c; }
tr.ref td:first-child { border-left:4px solid #a08a3c; color:#7a6420; font-weight:700; }
tr.ref ul { margin:2px 0 0; padding-left:14px; } tr.ref li { margin:1px 0; }
.info td:first-child { width:110px; background:#f3f6fa; font-weight:600; }
code { font-family: Monaco, monospace; font-size:7.6pt; background:#f1f1f1; padding:0 2px; }
.box { border:1px solid #c9d6e6; background:#f6f9fc; padding:6px 10px; margin:6px 0; }
.warn { color:#b03a00; font-weight:600; }
"""

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    s = re.sub(r'\s*\[확정 [^\]]*\]', '', s)
    return re.sub(r'\[(확인 필요[^\]]*|제안: 결정 항목 아님)\]', r'<span class="warn">[\1]</span>', s)

BOX = '☐'
def phcell(p):  # 차수 칸은 1차·2차만 적는다. 1차 안의 구분은 테이블 정보 표 차수 줄과 공통코드 PDF 값의 차수 칸 (C-226, 2026-12-03 사용자 지시)
    return f'<td class="ph{" p1" if p.startswith("1차") else ""}">{"1차" if p.startswith("1차") else p}</td>'
# SYS_CODE 가상 CODE_ID (공통코드 PDF와 같은 값): 값 목록이 같은 코드 그룹을 찾아 연결
import json as _json
_IDS = _json.load(open(os.path.join(OUT, 'code_ids.json'), encoding='utf-8'))  # cmm/cmm.py가 먼저 만든다
def _cid(vals, v):  # 공통코드에서 온 값은 그룹을 알고 있다
    return f'<span class="ty">{_IDS[v[5]]["codes"][v[0]]}</span>' if len(v) > 5 else _code_id(vals, v[0])
def _code_id(vals, code):
    keys = [v[0] for v in vals]
    for g in _IDS.values():
        if list(g['codes']) == keys:
            return f'<span class="ty">{g["codes"][code]}</span>'
    raise KeyError(keys)
def ln(ko, en):
    return f'{il(ko)}<br><span class="en">({il(en)})</span>'
def ln1(ko, en):  # 컬럼정의서: 한 줄에 들어가면 한 줄, 아니면 영문 논리명 전체를 다음 줄로
    return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p):  # 물리명·코드 값: 보이는 글자는 _ 뒤에서 줄을 바꾸고, 줄바꿈 없는 투명 사본을 겹쳐 PDF 검색이 되게 한다 (2026-12-03)
    e = html.escape(p)
    if '_' not in p: return e
    return f'<span class="pw"><span class="ps">{e}</span>' + e.replace('_', '_<wbr>') + '</span>'
def page(title, body):
    return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS}</style></head><body>{body}</body></html>'

SYS = [
 ('CREATED_BY_TYPE_CD','생성 행위자 유형 코드','Created By Actor Type Code','VARCHAR(20)','N','','CK (행위자 유형 6개)','MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).'),
 ('CREATED_BY','생성 행위자 식별 값','Created By Actor Identifier','VARCHAR(100)','N','','','유형에 따른 회원 ID, 관리자 ID, 업체 코드, 비회원 주문번호 등.'),
 ('CREATED_AT','행 생성 일시','Created At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ('UPDATED_BY_TYPE_CD','최종 수정 행위자 유형 코드','Updated By Actor Type Code','VARCHAR(20)','Y','','CK (행위자 유형 6개)','수정 전에는 NULL (규칙 1).'),
 ('UPDATED_BY','최종 수정 행위자 식별 값','Updated By Actor Identifier','VARCHAR(100)','Y','','','수정 전에는 NULL (규칙 1).'),
 ('UPDATED_AT','행 최종 수정 일시','Updated At',TS,'Y','','','수정 전에는 NULL (규칙 1).'),
]
DEL = [
 ('DELETED_BY_TYPE_CD','삭제 행위자 유형 코드','Deleted By Actor Type Code','VARCHAR(20)','Y','','CK (행위자 유형 6개)','논리 삭제 테이블만 (선행 결정 4).'),
 ('DELETED_BY','삭제 행위자 식별 값','Deleted By Actor Identifier','VARCHAR(100)','Y','','',''),
 ('DELETED_AT','논리 삭제 일시','Deleted At',TS,'Y','','','NULL이면 삭제되지 않은 행. 조회 시 `DELETED_AT IS NULL`.'),
]
_PII40 = {'MBR_MEMBER', 'PAY_PAYMENT', 'PAY_PAYMENT_REFUND', 'PAY_CASH_RECEIPT', 'DLV_SHIPMENT'}  # 명명 NS-100: 1차 보유 테이블의 보유 사유 VARCHAR(40)
_p40 = lambda t, xs: [x[:3] + ('VARCHAR(40)',) + x[4:] if x[0] == 'PII_RETENTION_REASON_CD' and t['t'] in _PII40 else x for x in xs]
PII = [
 ('PII_RETENTION_REASON_CD','개인정보 보유 사유 코드','Personal Information Retention Reason Code','VARCHAR(30)','Y','','','`SYS_CODE` 보유 기간 코드 (선행 결정 7).'),
 ('PII_RETENTION_BASE_DT','개인정보 보유 기산일','Personal Information Retention Base Date','DATE','Y','','','탈퇴 확정일 등.'),
 ('PII_RETENTION_END_DT','개인정보 보유 만료일','Personal Information Retention End Date','DATE','Y','','','개인정보 보유 기간의 마지막 날. 만료일을 직접 기준으로 사용하는 경우 다음 날부터 파기 대상에 포함된다. 실제 파기 기준과 처리 방식은 테이블별 확정 정책을 따른다.'),
 ('PII_PURGED_AT','개인정보 파기 완료 일시','Personal Information Purged At',TS,'Y','','',''),
]

def full_cols(t):
    c = [(x, 'b') for x in t['cols']]
    if t['pii']: c += [(x, 's') for x in _p40(t, PII)]
    c += [(x, 's') for x in SYS]
    if t['ldel']: c += [(x, 's') for x in DEL]
    return c
# 공통 컬럼의 행위자 유형도 값 행을 그린다 (C-227 A, 공통코드 ACTOR_TYPE). 업무 컬럼(RELEASED_BY_TYPE_CD)은 CODES에서 이미 연결됨
_ACTOR_KEY = 'CREATED_BY_TYPE_CD / UPDATED_BY_TYPE_CD / DELETED_BY_TYPE_CD / RELEASED_BY_TYPE_CD'
for _t in T:
    for (_x, _k) in full_cols(_t):
        if _k == 's' and _x[0] in ('CREATED_BY_TYPE_CD', 'UPDATED_BY_TYPE_CD', 'DELETED_BY_TYPE_CD'):
            CODE_MAP[(_t['t'], _x[0])] = CODES[_ACTOR_KEY]; CODE_KEY[(_t['t'], _x[0])] = _ACTOR_KEY

# ---------------- 1. 테이블 이름 PDF
rows = ''
# 2026-12-02 사용자 지시 "재고 테이블이름 pdf처럼 다른 도메인들도 첫 페이지 삽입해줘.": 앞장에 설명 없는 요약 표(재고 inv/render.py와 같은 칸)를 넣고, 기존 내용은 그 뒤 "테이블 상세"로 둔다
SHEAD = ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:24%"><col style="width:33%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:4%"><col style="width:4%"><col style="width:10%"></colgroup>'
         '<tr><th>No</th><th>물리명</th><th>논리명 (제안)</th><th>업무 컬럼</th><th>공통 컬럼</th><th>컬럼 합계</th><th>확정</th><th>차수</th><th>메모</th></tr>')
srows = ''
NHEAD = '<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:22%"><col style="width:24%"><col style="width:50%"></colgroup><tr><th>No</th><th>물리명 (확정)</th><th>논리명 (제안)</th><th>설명 (제안)</th></tr>'  # 2026-12-16 앞장 정리: 테이블 설명 표 (재고 inv/render.py DHEAD와 같은 칸)
for i, t in enumerate(T, 1):
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        rows += ('</table>' if i > 1 else '') + f'<h3>{GNO[g]}. {g}</h3>' + NHEAD
        srows += ('</table>' if i > 1 else '') + f'<h2 class="g">{GNO[g]}. {g}</h2>' + SHEAD
    rows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
             f'<td>{il(t["desc"])}<br><span class="en">근거: {il(t["basis"])}</span></td></tr>')
    srows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
              f'<td class="n">{len(t["cols"])}</td><td class="n">{len(full_cols(t)) - len(t["cols"])}</td><td class="n">{len(full_cols(t))}</td><td class="ck">{BOX}</td>' + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
total = sum(len(full_cols(t)) for t in T)
totb = sum(len(t["cols"]) for t in T)
body = (f'<h1>회원 도메인 테이블 이름 (확정){SUF}</h1>'
        + srows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>'
        + '<h2 class="t">테이블 설명</h2>' + rows + '</table>' + '<h2 class="t">문서 안내</h2>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-23 (법률 검토·컬럼 검토 반영) · 물리명은 B-1~B-14 결정과 이후 추가 결정으로 확정 · 논리명과 설명은 제안 (확인 칸으로 검토)</div>'
        f'<div class="box">' + (f'1차 판: 회원 테이블 {len(_ALLT)}개 중 차수가 1차인 {len(T)}개만 담았다 (1차 범위, 2026-11-28). 전체는 <code>회원_테이블이름_확정.pdf</code>.<br>' if P1 else '') + f'물리명 {len(_ALLT)}개 중 {len(_ALLT)-4}개는 확정했다. 2026-11-24 상품 도메인에서 추가하고 2026-12-25 발매 알림과 합친 <code>MBR_PRODUCT_NOTIFICATION_REQUEST</code>, 2026-12-02 회원 테이블에서 나눈 <code>MBR_MEMBER_DETAIL</code>(C-188 B, C-191 A), 본인인증 로그와 소셜 로그를 합친 <code>MBR_EXTERNAL_IDENTITY_LOG</code>(C-193 B, C-196 A), 리프레시 토큰과 기기를 합친 <code>MBR_DEVICE_SESSION</code>(C-205 A, C-206 A)은 나중에 이름을 정했다(2026-12-21 명명 결정). '
        '확정한 행은 <b>확정</b> 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. <b>차수</b> 칸은 확정 칸과 따로다(차수 표시는 확정이 아님). 1차 테이블은 코드로 처음 구현할 범위이고(1차 범위, 2026-11-28), ' + _PP.NOTE_HTML + '.</div>'
        )
B = [('B-1','로그인 계정','A','MBR_LOGIN_ACCOUNT'),('B-2','배송지','B','MBR_DELIVERY_ADDRESS'),('B-3','위시리스트 (2026-12-02 C-212 A로 대리 PK)','B','MBR_WISHLIST_ITEM'),
     ('B-4','최근 본 상품','B','MBR_RECENTLY_VIEWED_ITEM'),('B-5','저장 결제수단','B','MBR_SAVED_PAYMENT_METHOD'),('B-6','제재','A','MBR_SANCTION'),
     ('B-7','외부 광고 전송 이력','C (재확인 C)','MBR_ADVERTISING_PLATFORM_SHARE_HIST'),('B-8','회원-태그 매핑','A','MBR_MEMBER_TAG'),
     ('B-9','임직원 할인 한도','B','MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'),('B-10','등급 이력','B','MBR_MEMBER_GRADE_CHANGE_HIST'),
     ('B-11','계정 병합 이력','B','MBR_ACCOUNT_MERGE_HIST'),('B-12','동의 이력 (2026-12-02 C-198 A로 동의 현재 상태와 합침)','A','MBR_CONSENT_HIST'),('B-13','본인인증 로그 (2026-12-02 C-193 B로 소셜 로그와 합침)','A','MBR_IDENTITY_VERIFICATION_LOG'),
     ('B-14','나머지 7개 (2026-12-02 C-205 A로 리프레시 토큰과 기기를 합침)','A (제안대로)','MBR_MEMBER, MBR_REFRESH_TOKEN, MBR_DEVICE, MBR_GRADE, MBR_TAG, MBR_PREFERENCE, MBR_PROFILE_IMAGE'),
     ('L9 후속 3-1','동의 현재 상태 (2026-11-22 추가, 2026-12-02 C-198 A로 동의 이력을 합침)','A','MBR_CONSENT'),
     ('C-20','가입 유입 경로 (2026-11-23 회원 테이블에서 분리)','A (후보 이름 그대로)','MBR_JOIN_ATTRIBUTION'),
     ('C-52','소셜 로그인 연결·해제·실패 로그 (2026-11-23 추가, 2026-12-02 C-193 B로 본인인증 로그와 합침)','B (선택지에 적은 이름)','MBR_SOCIAL_LOGIN_LOG'),
     ('C-88','미성년 회원 법정대리인 구매 동의 (2026-11-23 추가)','B (선택지에 적은 이름)','MBR_LEGAL_GUARDIAN_CONSENT'),
     ('C-402','상품 알림 신청: 재입고(상품 결정 36-1)와 발매(C-249 A)를 합침','사용자 승인 (2026-12-25)','MBR_PRODUCT_NOTIFICATION_REQUEST'),
     ('C-170','회원 자격·실적, 회원 개인 설정 (2026-11-30 회원 테이블에서 분리, C-168 C)','A','MBR_MEMBER_ELIGIBILITY, MBR_MEMBER_SETTING'),
     ('C-191','회원 연락처·로그인 상세 (2026-12-02 회원 테이블에서 분리, C-188 B)','A (이름 후보)','MBR_MEMBER_DETAIL'),
     ('C-196','회원 외부 인증 연동 로그 (2026-12-02 본인인증 로그와 소셜 로그를 합침, C-193 B)','A (이름 후보)','MBR_EXTERNAL_IDENTITY_LOG'),
     ('C-199','회원 약관·개인정보·광고 동의 및 변경 기록 (2026-12-02 동의 현재 상태와 동의 이력을 합침, C-198 A)','A (확정 이름 유지)','MBR_CONSENT'),
     ('C-206','회원 로그인 기기 및 세션 토큰 (2026-12-02 리프레시 토큰과 기기를 합침, C-205 A)','A (이름 후보)','MBR_DEVICE_SESSION')]
body += '<h2>이름 결정 기록</h2><table><tr><th>질문</th><th>대상</th><th>선택</th><th>확정 이름</th></tr>' + ''.join(
    f'<tr><td>{a}</td><td>{b}</td><td>{c}</td><td class="p">{d}</td></tr>' for a, b, c, d in B) + '</table>'
body += ('<h2>공통 사항</h2><ul><li>모든 이름은 64자 이내 (MySQL, MY-6 A). 가장 긴 테이블 이름은 <code>MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT</code>(34자), <code>MBR_ADVERTISING_PLATFORM_SHARE_HIST</code>(35자).</li>'
         '<li>대리 PK는 <code>AUTO_INCREMENT</code> (MY-1 A). 외부 인증 연동 로그는 파티션 키를 넣은 복합 PK (로그 ID, 발생 일시)다 (C-236 A). 복합 PK인 <code>MBR_MEMBER_TAG</code>, <code>MBR_RECENTLY_VIEWED_ITEM</code>과 회원 PK를 공유하는 <code>MBR_JOIN_ATTRIBUTION</code>(C-21), <code>MBR_MEMBER_ELIGIBILITY</code>, <code>MBR_MEMBER_SETTING</code>(C-168 C), <code>MBR_MEMBER_DETAIL</code>(C-188 B)은 <code>AUTO_INCREMENT</code> 없음.</li>'
         '<li>표 순서는 지시 규칙 8: 테이블을 관련 그룹으로 모으고, 그룹도 그룹 안도 중요도 순이다 (8-C A, 2026-11-30 C-122 A로 다시 정렬, 그룹 구성과 순서는 제안). DDL 생성 순서는 FK 순서로 따로 정한다 (8-D).</li><li>B-7 C는 PK 컬럼 이름에 약어 <code>AD</code>가 들어가 재확인했고, 풀어 쓴 C로 확정.</li></ul>')
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import build_state  # 만든 것 / 설계만 있는 것 (2026-12-25)
page = build_state.wrap(page, T)
open(os.path.join(OUT, f'names{FS}.html'), 'w').write(page('회원 도메인 테이블 이름', body))

# ---------------- 2. 컬럼 정의 PDF
NOTE = ('<div class="box"><b>검토 방법</b><br>'
        '· 테이블 이름과 모든 컬럼은 <b>제안</b>이다. 확정한 컬럼은 <b>확정</b> 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 코드 값 행의 메모 칸에는 공통코드 <code>CODE_ID</code> 값(숫자)을 미리 적어 두었다. 확정 칸은 사용자가 컬럼 검토에서 직접 확정한 컬럼만 ☑이고, 코드 값 행은 그 컬럼이 확정된 것만 ☑이다 (2026-11-30 C-124 A로 근거 없는 표시 20개를 비움, 이번 결정으로 바뀐 2개는 C-123 A로 비움). 2026-12-03 사용자 지시 "1차 확정 체크해."로 1차 테이블에서 차수가 1차인 행(컬럼·공통 컬럼·코드 값·인덱스·제약, 1차 생성 (2차 사용)·FK 2차 포함)을 모두 ☑로 바꿨다. 2차 테이블과 차수가 2차인 코드 값은 비워 둔다. 같은 날 DB 전환 회원 적용(C-229~C-237)으로 내용이 바뀐 1차 행 16개(길이를 줄인 컬럼 8개, 외부 인증 연동 로그 PK·FK 4개, 로그인 수단·기기 세션 UK와 그 컬럼 4개)도 확정을 유지한다 (C-239 B). 2026-12-11 C-288 A로 1차로 당긴 가입 유입 경로 <code>MBR_JOIN_ATTRIBUTION</code>은 1차 확정 뒤의 일이라 확정 칸을 비워 둔다.<br>'
        '· <b>차수</b> 칸은 <b>확정</b> 칸과 따로다(차수 표시는 확정이 아님). 회원 1차 테이블: ' + ', '.join(f'<code>{x}</code>' for x in PHASE) + ' (1차 범위, 2026-11-28). ' + _PP.NOTE_HTML + '. 1차 테이블 안의 컬럼 차수는 세 가지다: "1차"는 1차 흐름이 채우는 컬럼, "1차 생성 (2차 사용)"은 1차에 만들고 NOT NULL·기본값·CHECK도 1차에 확정하지만 1차 흐름에서는 채우지 않는 컬럼(C-121 A 72개 + 직권 탈퇴 처리 관리자 C-131 A + 휴면 해제 일시 C-136 A = 74개, 탈퇴 구분 코드는 C-142 A로 1차), "1차 (FK 2차)"는 부모가 2차 이후 테이블인 FK 컬럼이다(컬럼과 CHECK는 1차, FK 제약은 부모를 만드는 차수, 1차-6 A). 원클릭 카드 컬럼은 "1차 생성 (2차 사용, FK 2차)"다(1차-9 B). 기본 배송지 컬럼은 배송지 주소록을 1차로 당기며(2026-12-20 C-311 A) 1차부터 쓴다. 탈퇴는 1차, 휴면은 2차다(C-120 A). 코드 값의 차수는 그 컬럼을 따르고, 인덱스·제약 행은 FK 2차 컬럼의 인덱스만 그 컬럼 차수이고 나머지는 테이블 차수다. 2026-12-13 차수-8 A로 "1차 생성 (2차 사용)" 가운데 리뷰·재입고·위시 가격 알림·개인화·문의 제한 컬럼 7개는 그 기능의 차수인 "1차 생성 (3차 사용)"이다. 표의 차수 칸에는 차수만 적고, 1차 안의 구분은 테이블 정보 표의 차수 줄(컬럼 목록)과 공통코드 PDF(<code>공통코드_SYS_CODE_회원도메인.pdf</code>) 코드 값의 차수 칸에 적는다 (C-226, 2026-12-03).<br>'
        '· MySQL 8.4 표기 (2026-12-03 DB 전환): 문자 길이 <code>VARCHAR(n)</code>은 글자 수다. 한글이 들어가는 컬럼 24개는 Oracle 바이트 수를 3으로 나눠(올림) 줄였고, 영문·숫자만 들어가는 컬럼은 숫자 그대로다 (MY-3 B, C-229 A~C-231 A). 타입 칸의 <code>BIN</code>은 <code>utf8mb4_bin</code> 정렬 (MY-5 A). <b>함수 UK·함수 IX</b>는 MySQL 함수 인덱스(<code>UNIQUE ((식))</code>)로 만들고, 조회 SQL은 인덱스와 같은 식을 써야 인덱스를 탄다 (MY-8 A, C-232 A).<br>'
        '· 노란 행: 결정 항목에 없던 제안 컬럼이거나 확인이 필요한 컬럼 (설명에 빨간 표시).<br>'
        '· 회색 행: 공통 컬럼 (시스템 6개, 논리 삭제 3개, 개인정보 보유 4개). 선행 결정으로 정해져 있다.<br>'
        '· NULL 칸: N = NOT NULL, Y = NULL 허용. 파기 대상 개인정보 컬럼은 선행 결정 7에 따라 NULL 허용.<br>'
        '· 코드 컬럼은 바로 아래 └ 행에 값 목록(코드, 논리명, 정렬, 설명)을 둔다. 번호는 컬럼 번호 뒤에 붙는다 (예: 1-3-1). 같은 이름의 코드 컬럼이 다른 테이블에 다시 나와도 값 행을 펼치고, 설명에 처음 나온 컬럼과 "값 목록 CK를 함께 고친다"를 적는다 (지시 규칙 4, 결제 PYC-137 B를 회원에 적용, 2026-12-03). 코드 컬럼에는 코드 문자열을 저장한다 (사용자 결정 A, 2026-11-21).<br>'
        '· 정렬은 지시 규칙 8을 따른다: 테이블·컬럼을 관련 그룹으로 모으고 (테이블 그룹은 남색 제목, 컬럼 그룹은 표 안의 초록 줄, 코드 값은 파란 └ 행), 그룹도 그룹 안도 중요도 순이고 합칠 수 있는 그룹은 합쳤다 (8-C A, C-122 A). PK는 첫 컬럼, 공통 컬럼은 끝. 그룹 구성과 순서도 제안이다.</div>')
toc = '<h2>목차</h2>'
THEAD = '<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:33%"><col style="width:34%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:7%"></colgroup><tr><th>No</th><th>테이블</th><th>논리명</th><th>업무 컬럼</th><th>공통 컬럼</th><th>합계</th><th>차수</th></tr>'
# 상태값별 관련 정보 위치 (회원 계정 상태)
_NUM = {}
for _i, _t in enumerate(T, 1):
    for _k, ((_p, *_), _kind) in enumerate(full_cols(_t), 1):
        _NUM[(_t['t'], _p)] = f'{_i}-{_k}'
if P1:  # 1차 판: 2차 테이블 컬럼은 번호 대신 차수로 가리킨다
    for _t in _ALLT:
        if _t not in T:
            for (_p, *_), _kind in full_cols(_t): _NUM[(_t['t'], _p)] = tphase(_t['t'])
_TNO = {_t['t']: _i for _i, _t in enumerate(T, 1)}
def _ref(tb, c): return f'`{c}` ({_NUM[(tb, c)]})'
_M = 'MBR_MEMBER'
import related as _rel
_rel.check(set(_NUM), CODES)
def _fmt(tb, c, cur):
    return f'`{c}` ({_NUM[(tb, c)]})' if tb == cur else f'`{tb}.{c}` ({_NUM[(tb, c)]})'
def _related(tb, col, code):
    xs = _rel.items(CODE_KEY.get((tb, col)), code, lambda t2, c2: _fmt(t2, c2, tb))
    if not xs: return ''
    return '<div class="rel"><div class="rh">관련 정보</div><ul>' + ''.join(f'<li>{il(x)}</li>' for x in xs) + '</ul></div>'
secs = ''
tot_b = tot_s = 0
FOLD_FIRST = {}  # 같은 이름 코드 컬럼의 처음 위치 (PYC-86 A)
SAME_NAME_FOLD = False  # PYC-86 A 접기를 PYC-137 B로 되돌림 (회원 2026-12-03)
for i, t in enumerate(T, 1):
    fc = full_cols(t); nb = len(t['cols']); ns = len(fc) - nb; tot_b += nb; tot_s += ns
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        toc += ('</table>' if i > 1 else '') + f'<h3>{GNO[g]}. {g}</h3>' + THEAD
        secs += f'<h2 class="g pb">{GNO[g]}. {g}</h2>'
    toc += f'<tr><td class="n">{i}</td><td class="p">{t["t"]}</td><td>{ln1(t["ko"], t["en"])}</td><td class="n">{nb}</td><td class="n">{ns}</td><td class="n">{nb+ns}</td>' + phcell(tphase(t['t'])) + '</tr>'
    secs += f'<h2{"" if t["t"] in GFIRST else " class=t"}>{i}. {t["t"]}</h2>'
    secs += '<table class="info">' + f'<tr><td>논리명</td><td>{ln1(t["ko"], t["en"])}</td></tr>' + ''.join(f'<tr><td>{a}</td><td>{il(b)}</td></tr>' for a, b in [
        ('설명', t['desc']), ('근거 결정', t['basis']), ('차수', tphase(t['t']) + ''.join(f' · {lb}: ' + ', '.join(f'`{c}`' for (tt, c), v in PHASE_COL.items() if tt == t['t'] and v == lb) for lb in dict.fromkeys(v for (tt, c), v in PHASE_COL.items() if tt == t['t']))),
        ('PK', t['pk']), ('삭제 방식', t['delete']), ('파티션', t['part']), ('보유 기간', t['keep'])]) + '</table>'
    secs += ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:15%"><col style="width:15%"><col style="width:8%"><col style="width:3%"><col style="width:4.5%"><col style="width:7.5%"><col style="width:31%"><col style="width:3%"><col style="width:3.5%"><col style="width:5.5%"></colgroup>'
             '<tr><th>No</th><th>물리명</th><th>논리명</th><th>타입</th><th>NULL</th><th>기본값</th><th>제약</th><th>설명</th>'
             '<th>확정</th><th>차수</th><th>메모</th></tr>')
    prev = None
    for k, ((p, ko, en, ty, nl, df, ck, ds), kind) in enumerate(fc, 1):
        g = t['grp_of'].get(p, '공통 컬럼 (규칙 1, 8-A: 개인정보 보유 → 시스템 → 논리 삭제)') if kind == 'b' else '공통 컬럼 (규칙 1, 8-A: 개인정보 보유 → 시스템 → 논리 삭제)'
        if g != prev:
            secs += f'<tr class="grp"><td colspan="11">{il(g)}</td></tr>'; prev = g
        if (t['t'], p) in REF_BEFORE:
            _rt, _rl = REF_BEFORE[(t['t'], p)]
            _sub = lambda s_: re.sub(r'\{([A-Z_]+)\.([A-Z_]+)\}', lambda m: _fmt(m.group(1), m.group(2), t['t']), s_)
            secs += (f'<tr class="ref"><td class="n">참고</td><td colspan="10"><b>{il(_sub(_rt))}</b><ul>' + ''.join(f'<li>{il(_sub(x))}</li>' for x in _rl) + '</ul></td></tr>')
        _fold = None; _same = False
        if (t['t'], p) in CODE_MAP or (t['t'], p) in CMM_REF:
            ds = (ds + ' ' if ds else '') + '값 목록은 아래 행.'
            if (t['t'], p) not in CODE_MAP: pass
            elif p in FOLD_FIRST and FOLD_FIRST[p][0] != t['t'] and CODE_KEY[(t['t'], p)] == CODE_KEY.get((FOLD_FIRST[p][0], p)):
                # 같은 이름 코드 컬럼도 값 행을 펼친다 (지시 규칙 4, 결제 PYC-137 B를 회원에 적용, 2026-12-03 사용자 지시). 접기는 SAME_NAME_FOLD = True
                _same = True  # 관련 정보는 처음 나온 컬럼의 값 행에만 단다
                if SAME_NAME_FOLD: _fold = FOLD_FIRST[p]
                else: ds = ds[:-len('값 목록은 아래 행.')] + f'값 목록은 {FOLD_FIRST[p][1]} `{FOLD_FIRST[p][0]}.{p}`와 같고, 값 목록 CK를 함께 고친다. 값 목록은 아래 행.'
            else: FOLD_FIRST.setdefault(p, (t['t'], f'{i}-{k}'))
        cls = ' class="sys"' if kind == 's' else (' class="cf"' if re.search(r'\[(확인 필요|제안: 결정)', ds + ck + en) or '[확인' in ck else '')
        secs += (f'<tr{cls}><td class="n">{i}-{k}</td><td class="p">{pn(p)}</td><td>{ln1(ko, en)}</td><td class="ty">{il(tyb(p, ty, t['t']))}</td>'
                 f'<td class="n">{nl}</td><td class="p">{il(df)}</td><td class="wr">{il(ck)}</td><td>{il(ds)}</td>' + (f'<td class="ck on">☑</td>' if '[확정' in ds or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS) or c1(t['t'], cphase(t['t'], p) if kind == 'b' else tphase(t['t'])) else f'<td class="ck">{BOX}</td>') + phcell(cphase(t['t'], p) if kind == 'b' else tphase(t['t'])) + '<td class="memo"></td></tr>')
        if (t['t'], p) in CMM_REF:
            secs += (f'<tr class="cv first last"><td class="n">{i}-{k}-↺</td><td class="p">↺ 공통코드 값 목록</td>'
                     '<td colspan="6">값 목록은 공통코드 ' + ', '.join(f'<code>{g}</code> 그룹({il(ko2)}, ' + (f'값 {n}개' if n else '값은 시드 파일로 적재') + ')' for g, ko2, n in CMM_REF[(t['t'], p)])
                     + '에 있다. 표준 목록이라 값 행을 늘어놓지 않고 공통코드 PDF(<code>공통코드_SYS_CODE_회원도메인.pdf</code>)에 둔다.</td>'
                     + (f'<td class="ck on">☑</td>' if (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS) or c1(t['t'], cphase(t['t'], p)) else f'<td class="ck">{BOX}</td>') + phcell(cphase(t['t'], p)) + '<td class="memo"></td></tr>')
        if _fold:
            secs += (f'<tr class="cv first last"><td class="n">{i}-{k}-↺</td><td class="p">↺ 같은 컬럼의 값 목록</td>'
                     f'<td colspan="6">같은 이름 컬럼의 값 목록 (값 {len(CODE_MAP[(t["t"], p)])}개) · 값 행은 <b>{_fold[1]} ({_fold[0]})</b> <code>{p}</code> 아래에 있다 (PYC-86 A).</td>'
                     + (f'<td class="ck on">☑</td>' if (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS) or c1(t['t'], cphase(t['t'], p)) else f'<td class="ck">{BOX}</td>') + phcell(cphase(t['t'], p)) + '<td class="memo"></td></tr>')
        for vi, v in enumerate([] if _fold else CODE_MAP.get((t['t'], p), []), 1):
            _vals = CODE_MAP.get((t['t'], p), [])
            _c = 'cv' + (' first' if vi == 1 else '') + (' last' if vi == len(_vals) else '')
            secs += (f'<tr class="{_c}"><td class="n">{i}-{k}-{vi}</td><td class="p">└ {pn(v[0])}</td><td>{ln1(v[1], v[2])}</td>'
                     f'<td colspan="5">정렬 {v[4]}' + (f' · {il(v[3])}' if re.sub(r'\s*\[확정[^\]]*\]', '', v[3]).strip() else '') + ('' if _same else _related(t['t'], p, v[0])) + '</td>' + ('<td class="ck on">☑</td>' if ('[확정' in v[3] and '[확정' in ds) or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS) or (c1(t['t'], vphase(t['t'], p, v[0])) and (t['t'], p, v[0]) not in P1_UNCONFIRMED_VALS) else f'<td class="ck">{BOX}</td>') + phcell(vphase(t['t'], p, v[0])) + f'<td class="memo">{_cid(_vals, v)}</td></tr>')
    secs += '</table>'
    if t['idx'] or t['check']:
        secs += '<h3>인덱스·제약 (제안)</h3><table><tr><th>No</th><th>내용</th><th>확정</th><th>차수</th><th>메모</th></tr>'
        _c2 = {c: v for (tt, c), v in PHASE_COL.items() if tt == t['t'] and 'FK 2차' in v}
        for k, x in enumerate(t['idx'] + [f'CK (테이블 수준): {c}' for c in t['check']], 1):
            _ph = next((v for c, v in _c2.items() if c in x), tphase(t['t'])) if tphase(t['t']) == '1차' and x.startswith('IX') else tphase(t['t'])
            secs += f'<tr><td class="n">{i}-X{k}</td><td>{il(x)}</td>' + ('<td class="ck on">☑</td>' if c1(t['t'], _ph) and not any(u in x for u in UNCONFIRMED_X) else f'<td class="ck">{BOX}</td>') + phcell(_ph) + '<td class="memo"></td></tr>'
        secs += '</table>'
    if t['t'] in SEED and t['t'] != 'MBR_TAG':  # 초기 데이터 (C-163 A). 태그의 처음 8행은 쓰지 않는다 (C-401 A 조건, V305)
        _cap, _hd, _rows = SEED[t['t']]
        secs += (f'<h3>초기 데이터 (제안 값)</h3><p>{il(_cap)}</p><table><tr>' + ''.join(f'<th>{pn(x) if x.isupper() else il(x)}</th>' for x in _hd) + '</tr>'
                 + ''.join('<tr>' + ''.join(f'<td>{il(v)}</td>' for v in r) + '</tr>' for r in _rows) + '</table>')
toc += f'</table><p><b>합계: 업무 컬럼 {tot_b} + 공통 컬럼 {tot_s} = {tot_b+tot_s}개</b></p>'

conf = '<h2 class="t">확인이 필요한 사항 (결정 필요)</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>대상</th><th>확정</th><th>메모</th></tr>'
for k, (a, b, c) in enumerate(CONFIRM, 1):
    conf += f'<tr class="cf"><td class="n">Q{k}</td><td>{il(_CM.txt(a))}</td><td>{il(_CM.txt(b))}</td><td>{il(c)}</td>{_CM.cell(a, b)}<td class="memo"></td></tr>'
conf += '</table>'

codes = '<h2 class="t">코드 값 목록 (제안)</h2><p>CHECK 제약을 거는 코드와 <code>SYS_CODE</code>에 담을 값. 정렬은 표시 순서.</p>'
for k, (col, vals) in enumerate([(c_, v_) for c_, v_ in CODES.items() if not P1 or c_ in set(CODE_KEY[k_] for k_ in CODE_MAP)], 1):
    codes += f'<h3>C{k}. {il(col)}</h3><table><tr><th>코드</th><th>한글명</th><th>영문명</th><th>설명</th><th>정렬</th><th>확정</th><th>메모</th></tr>'
    for v in vals:
        codes += f'<tr><td class="p">{v[0]}</td><td>{il(v[1])}</td><td>{il(v[2])}</td><td>{il(v[3])}</td><td class="n">{v[4]}</td><td class="ck">{BOX}</td><td class="memo"></td></tr>'
    codes += '</table>'

body = (f'<h1>회원 도메인 컬럼 정의서 (제안){SUF}</h1>'
        f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-23 (법률 검토 L1~L12, 컬럼 검토 C-1~C-99 반영), 2026-11-24 재입고 알림 신청 추가 (상품 컬럼 검토 R-1~R-9) · 테이블 {len(T)}개{" (1차, 전체 " + str(len(_ALLT)) + "개)" if P1 else ""} · 컬럼 {tot_b+tot_s}개 (업무 {tot_b} + 공통 {tot_s}) · 테이블 이름과 컬럼 모두 제안</div>'
        + NOTE + toc + conf + secs)
open(os.path.join(OUT, f'columns{FS}.html'), 'w').write(page('회원 도메인 컬럼 정의서', '<div class="colspec">' + body + '</div>'))
print(tot_b, tot_s, tot_b + tot_s)
