# 리뷰(마케팅·전시 묶음, 접두어 PRM) 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_rvw.json을 만든다 (2026-12-08 리뷰 설계, PM-101~PM-147, dsp/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> <sys> <bat> <ntf> <clm> <프로모션 prm> <전시 dsp>
# <정의서 출력 폴더>에 cmm.html과 code_ids_rvw.json을 쓴다. rvw/render.py가 같은 폴더의 code_ids_rvw.json을 읽는다.
# 번호는 전시 블록(그룹 1701~1720, 값 103221~103360) 다음 블록에서 받고 시작 번호를 고정한다: 그룹 1721~1740, 값 103362~103500.
# 값 103361은 전시 공지 유형 REVIEW_POLICY(리뷰 PM-142 A, dsp/cmm.py LATE_FIRST_C)다. 리뷰 정책 그룹 REVIEW_POLICY와 컬럼 없는 그룹 REVIEW_DETAIL_RATING_ITEM도 같은 블록.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY, EXTRA_GROUPS, LATE_VALS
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
# 재사용: 신고 사유는 리뷰 숨김 사유 그룹 (반영 해석, 리뷰 안 재사용). 미디어 숨김 사유는 같은 컬럼 이름이라 같은 그룹 (USES가 묶음)
PRD_REUSE, PRM_REUSE = {}, {}
SAME = {'REPORT_REASON_CD': 'HIDDEN_REASON_CD'}
GROUP_NAME = {'SIZE_FEEDBACK_CD': 'REVIEW_SIZE_FEEDBACK', 'REVIEW_STATUS_CD': 'REVIEW_STATUS', 'HIDDEN_REASON_CD': 'REVIEW_HIDDEN_REASON', 'OBJECTION_RESULT_CD': 'REVIEW_OBJECTION_RESULT',
              'POINT_TRIGGER_CD': 'REVIEW_POINT_TRIGGER', 'COMPENSATION_TYPE_CD': 'REVIEW_COMPENSATION_TYPE', 'MEDIA_KIND_CD': 'REVIEW_MEDIA_KIND', 'MEDIA_DISPLAY_STATUS_CD': 'REVIEW_MEDIA_DISPLAY_STATUS',
              'REPORT_RESULT_CD': 'REVIEW_REPORT_RESULT', 'WEARER_TYPE_CD': 'REVIEW_WEARER_TYPE', 'BODY_INFORMATION_PURGE_REASON_CD': 'REVIEW_BODY_INFORMATION_PURGE_REASON',
              'MODERATION_TRIGGER_CD': 'REVIEW_MODERATION_TRIGGER', 'MODERATION_STATUS_CD': 'REVIEW_MODERATION_STATUS', 'SCAN_STATUS_CD': 'REVIEW_MEDIA_SCAN_STATUS', 'REPORT_TARGET_CD': 'REVIEW_REPORT_TARGET',
              'EXCLUSION_REASON_CD': 'REVIEW_HELPFUL_EXCLUSION_REASON', 'REWARD_TYPE_CD': 'REVIEW_REWARD_TYPE', 'REWARD_STATUS_CD': 'REVIEW_REWARD_STATUS', 'REVOCATION_REASON_CD': 'REVIEW_REWARD_REVOCATION_REASON',
              'LEDGER_VERIFICATION_STATUS_CD': 'REVIEW_REWARD_LEDGER_VERIFICATION_STATUS', 'LEDGER_VERIFICATION_REASON_CD': 'REVIEW_REWARD_LEDGER_VERIFICATION_REASON'}
LATE_COLS = ['REWARD_TYPE_CD', 'REWARD_STATUS_CD', 'REVOCATION_REASON_CD', 'LEDGER_VERIFICATION_STATUS_CD', 'LEDGER_VERIFICATION_REASON_CD', 'MODERATION_TARGET_CD']  # PM-408 A: V91이 쓴 번호를 지키려고 3차 새 블록의 번호를 받는다
MBR_REUSE, PAY_REUSE = {'SALES_CHANNEL_CD': 'SALES_CHANNEL'}, PRM_REUSE  # 판매 채널은 회원 그룹을 함께 쓴다 (3차 확정 2026-12-25)
for c, gn in MBR_REUSE.items(): assert list(MBR[gn]['codes']) == [v[0] for v in CODES[c]], (c, gn)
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
for gc, ko, en, basis, desc, vs in EXTRA_GROUPS:  # 컬럼 없는 그룹 (PM-114 A)
    G.append((gc, None, ko, en, f'컬럼 없음. {desc} ({basis})', 'N', DPH, vs))
assert len({x[0] for x in G}) == len(G)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS) | set(CMMJ) | set(ADM) | set(SYSG) | set(BATG) | set(NTFG) | set(CLMG) | set(PRMG) | set(DSPG) | {'REVIEW_POLICY'})
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = (list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values())
       + list(CMMJ.values()) + list(ADM.values()) + list(SYSG.values()) + list(BATG.values()) + list(NTFG.values()) + list(CLMG.values()) + list(PRMG.values()) + list(DSPG.values())
       + [{'gid': 0, 'codes': ADMJ['added_values']}, {'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}])
MG = max(v['gid'] for v in ALL if v['gid'] < 1721); MC = max(x for v in ALL for x in v['codes'].values() if x < 103362)  # 자기 블록 앞 번호만
# 시작 번호 고정: 전시 블록(그룹 1720, 값 103360) 다음. 103361은 전시 늦은 값(PM-142 A).
PRM_FIRST_G, PRM_FIRST_C = 1721, 103362
PRM_LAST_G, PRM_LAST_C = 1740, 103500
g, c = PRM_FIRST_G, PRM_FIRST_C
G0, C0 = g, c
# 2026-12-08에 매긴 번호는 그대로 둔다. 뺀 그룹 REVIEW_POINT_TRIGGER(1725, 103381~103382)는 빈 자리다. 2026-12-25에 더한 그룹과 값은 그 뒤 번호를 받는다
FIXED = {'REVIEW_SIZE_FEEDBACK': (1721, 103362, ['SMALL', 'TRUE_TO_SIZE', 'LARGE']), 'REVIEW_STATUS': (1722, 103365, ['PUBLISHED', 'HIDDEN', 'DELETED_BY_WRITER', 'DELETED_BY_ADMIN']),
 'REVIEW_HIDDEN_REASON': (1723, 103369, ['ABUSIVE', 'PERSONAL_INFO_EXPOSED', 'ADVERTISEMENT', 'UNRELATED', 'COPYRIGHT_PORTRAIT', 'REPORT_ACCUMULATED', 'ORDER_RETURNED', 'SANCTIONED', 'RIGHTS_INFRINGEMENT_TEMP', 'OTHER']),
 'REVIEW_OBJECTION_RESULT': (1724, 103379, ['ACCEPTED', 'REJECTED']), 'REVIEW_COMPENSATION_TYPE': (1726, 103383, ['NONE', 'POINT', 'EXPERIENCE_GROUP', 'EMPLOYEE', 'OTHER']),
 'REVIEW_MEDIA_KIND': (1727, 103388, ['IMAGE', 'VIDEO']), 'REVIEW_MEDIA_DISPLAY_STATUS': (1728, 103390, ['PUBLISHED', 'HIDDEN']), 'REVIEW_REPORT_RESULT': (1729, 103392, ['PENDING', 'ACCEPTED', 'DISMISSED']),
 'REVIEW_DETAIL_RATING_ITEM': (1730, 103395, ['THICKNESS', 'STRETCH', 'SHEERNESS', 'WEIGHT_FEEL']),
 'REVIEW_POLICY': (1731, 103399, ['REVIEW_WRITE_PERIOD', 'REVIEW_MIN_BODY_LENGTH', 'REVIEW_MEDIA_MAX_CNT', 'REVIEW_VIDEO_MAX_CNT', 'REVIEW_REPORT_HIDE_CNT', 'REVIEW_AGGREGATE_INTERVAL', 'REVIEW_DELETED_CONTENT_RETENTION', 'REVIEW_TEMP_MEASURE_PERIOD', 'REVIEW_TEMP_MEASURE_ALERT_DAYS', 'REVIEW_HIDDEN_MEDIA_RETENTION'])}
GID, CODEID = {k: v[0] for k, v in FIXED.items()}, {(k, x): v[1] + i for k, v in FIXED.items() for i, x in enumerate(v[2])}
_now = {(x[0], v[0]) for x in G for v in x[7]} | {('REVIEW_POLICY', r[0]) for r in POLICY}
assert set(CODEID) <= _now, set(CODEID) - _now
CODEID[('REVIEW_REPORT_RESULT', 'CANCELED')] = 106045   # 12-25 13:13 조건 4
PGID = GID['REVIEW_POLICY']; g, c = max(GID.values()) + 1, max(v for v in CODEID.values() if v < 106000) + 1
for x in G:
    if x[1] in LATE_COLS: continue
    if x[0] not in GID: GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[0], v[0]) not in CODEID: CODEID[(x[0], v[0])] = c; c += 1
for r in POLICY:
    if ('REVIEW_POLICY', r[0]) not in CODEID: CODEID[('REVIEW_POLICY', r[0])] = c; c += 1
assert c - 1 <= PRM_LAST_C, f'리뷰 코드 값이 블록 값 자리({PRM_LAST_C})를 넘음'
assert g - 1 <= PRM_LAST_G, f'리뷰 그룹 블록({PRM_FIRST_G}~{PRM_LAST_G})을 넘음'
LG, LC = g - 1, c - 1
# 3차 새 블록 (2번이 나눔: 그룹 2071~2100, 값 105401~105560 가운데 리뷰가 2081~2085, 105441~105470을 쓴다)
_g3, _c3 = 2081, 105441
for x in G:
    if x[1] not in LATE_COLS or x[1] == 'MODERATION_TARGET_CD': continue
    GID[x[0]] = _g3; _g3 += 1
    for v in x[7]: CODEID[(x[0], v[0])] = _c3; _c3 += 1
GID['MODERATION_TARGET'] = 2166   # 9번 몫 그룹 2161~2220, 값 106001~106400 (답글-숨김 조건부 B)
for _k, _v in enumerate(('REVIEW', 'MEDIA', 'SELLER_REPLY')): CODEID[('MODERATION_TARGET', _v)] = 106031 + _k
assert _g3 - 1 <= 2085 and _c3 - 1 <= 105470, '리뷰 3차 블록을 넘음'
LATE_FIRST_C = PRM_LAST_C + 1  # 늦은 값 자리 (지금 없음)
for k, (col, v) in enumerate(LATE_VALS):
    gname = next(x[0] for x in G if x[1] == col)
    CODEID[(gname, v)] = LATE_FIRST_C + k
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= PRM_LAST_G)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= PRM_LAST_C or LATE_FIRST_C <= x < LATE_FIRST_C + len(LATE_VALS))
assert not _og and not _oc, f'다른 도메인 번호가 리뷰 블록(그룹 {G0}~{PRM_LAST_G}, 값 {C0}~{PRM_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'

COLMAP = {}
for x in G:
    if x[1]: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, src in SAME.items(): COLMAP[col] = dict(COLMAP[src])
for col, gn in MBR_REUSE.items(): COLMAP[col] = dict(MBR[gn]['codes'])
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
 ('코드 그룹 이름', '새 그룹 이름은 다른 도메인과 겹치지 않게 `REVIEW_` 접두어를 붙였다(`GROUP_NAME`, 생성기가 15개 도메인 그룹 이름과 겹치지 않는지 검사).'),
 ('리뷰 안 재사용', '신고 사유 `REPORT_REASON_CD`는 숨김 사유 그룹 `REVIEW_HIDDEN_REASON`을, 미디어 숨김 사유는 같은 컬럼 이름이라 같은 그룹을 쓴다 (반영 해석). 고객이 고를 수 있는 신고 사유 범위는 앱 검사.'),
 ('세부 평가 항목 [제안]', '`REVIEW_DETAIL_RATING_ITEM` 값 4개는 반영 때 넣은 예시다 (PM-114 A). 관리 분류별 항목·값 목록은 MD와 정한다.'),
 ('정책값 [예]', f'리뷰 정책 그룹 `REVIEW_POLICY` 값 {NPV}개는 질문 표의 제안값이고 [미정]은 {NPU}개다 (CM-26 A).'),
 ('전시 늦은 값', '값 103361은 전시 공지 유형 `REVIEW_POLICY`(리뷰 운영 정책, PM-142 A)다. 전시 공통코드 문서에 있고, 리뷰 블록은 103362부터다.'),
]
body = ('<h1>공통코드 (SYS_CODE) — 리뷰 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-08 · 리뷰 컬럼 검토 PM-101~PM-153 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개(컬럼 없는 세부 평가 항목 그룹 포함) + 리뷰 정책 그룹 1개 · 새 코드 값 {NV - NPV}개 + 정책값 {NPV}개 · 리뷰 안 재사용 1개(신고 사유 → 숨김 사유)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 모든 테이블이 3차라 그룹 차수는 모두 3차다 (PM-141 A, 차수-2 A).<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 리뷰 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드·관리자·시스템·배치·알림·클레임·프로모션·전시 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 전시 블록 값 자리 103360과 전시 늦은 값 103361까지)를 넣은 뒤, 리뷰 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 {PRM_LAST_G}까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {PRM_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">PRM</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("REVIEW_POLICY")}</td><td>{ln("리뷰 정책 기준값", "Review Policy Threshold")}</td><td class="ty">PRM</td><td class="n">N</td><td class="n">3차</td>'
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
body += '<h2 class="g t">3. 리뷰 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A). <br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 나머지는 질문 표·예시의 값이다.</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · REVIEW_POLICY — 리뷰 정책 기준값 <span style="font-weight:400;color:#666">· 소유 PRM · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("REVIEW_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{"YN" if k.endswith("_YN") else "INTEGER"}</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 리뷰 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['REVIEW_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('REVIEW_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {}}, open(os.path.join(OUT, 'code_ids_rvw.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
