# 클레임(CLM) 도메인 테이블 이름·컬럼 정의서 HTML (bat/render.py에서 가져옴, 2026-12-06 CL-1~CL-42). 공통코드 CODE_ID는 clm/cmm.py가 같은 출력 폴더에 먼저 만든 code_ids_clm.json에서 읽는다.
# 사용: python3 render.py <출력폴더>
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, CONFIRM, TS, TABLE_GROUPS, CONFIRMED_GROUPS, CONFIRMED_TABLES, PHASE, PHASE_COL, CODE_PHASE
from col_review import C as _AC
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
from mysql import check_tables as _mysql_check; _mysql_check('클레임', T, sys.stderr)  # MySQL에서 만들 수 없는 설계를 경고로 찍는다 (도구-1 A)
import p4_strict; sys.path.append(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'stl')); import phase4_record; T[:] = phase4_record.basis(p4_strict.show(T))  # 실제 DB와 같은 검사로 보이고 4차 결정 번호를 근거에 더한다 (10번)
from mysql import binary_collation as _bin  # MY-5 A
def tyb(p, ty, tn=None): return ty + ' BIN' if _bin(p, ty, tn) else ty  # tn: 테이블 (정렬 보존 예외는 테이블·컬럼 짝)
NAC = len(_AC)
OUT = sys.argv[1]
_by = {t['t']: t for t in T}
_order = [n for g, ns in TABLE_GROUPS for n in ns]
assert sorted(_order) == sorted(_by), set(_by) ^ set(_order)
T[:] = [_by[n] for n in _order]
TGRP = {n: g for g, ns in TABLE_GROUPS for n in ns}
GNO = {g: k for k, (g, ns) in enumerate(TABLE_GROUPS, 1)}
GFIRST = {ns[0] for g, ns in TABLE_GROUPS}
for t in T:
    t['grp_of'] = {c[0]: g for g, cs in t['cols'] for c in cs}
    t['cols'] = [c for g, cs in t['cols'] for c in cs]
    assert len({c[0] for c in t['cols']}) == len(t['cols']), t['t']
    for c in t['cols']: assert len(c) == 8, (t['t'], c[0])
PII = [  # 정산 상세만 (CL-40 A, CL-41 A)
 ('PII_RETENTION_REASON_CD','개인정보 보유 사유 코드','Personal Information Retention Reason Code','VARCHAR(40)','Y','','CK (값 목록)','`SYS_CODE` 보유 기간 코드 (선행 결정 7). 값은 회원 그룹 `PII_RETENTION_REASON`(1007)의 환불 계좌 사본 `REFUND_ACCOUNT_SNAPSHOT`(회원 43-4) 재사용. 환불 계좌를 받은 행만 채운다.'),
 ('PII_RETENTION_BASE_DT','개인정보 보유 기산일','Personal Information Retention Base Date','DATE','Y','','','클레임 완료 일자 (CL-40 A).'),
 ('PII_RETENTION_END_DT','개인정보 보유 만료일','Personal Information Retention End Date','DATE','Y','','','개인정보 보유 기간의 마지막 날. 만료일을 직접 기준으로 사용하는 경우 다음 날부터 파기 대상에 포함된다. 실제 파기 기준과 처리 방식은 테이블별 확정 정책을 따른다. 완료 + 5년(정책값 `REFUND_ACCOUNT_RETENTION_PERIOD`). 지나면 일 배치가 계좌 마스킹 값·예금주를 NULL (선행 7, 회원 43-4, CL-40 A).'),
 ('PII_PURGED_AT','개인정보 파기 완료 일시','Personal Information Purged At',TS,'Y','','','파기 배치가 환불 계좌 값을 비운 시각. 계좌번호 암호문은 환불 완료 때 이미 NULL.'),
]
CODES = dict(CODES); CODES['PII_RETENTION_REASON_CD'] = [('REFUND_ACCOUNT_SNAPSHOT', '환불 계좌 사본', 'Refund Account Snapshot', '회원 43-4. 기산 = 클레임 완료, 5년 (전자상거래법 시행령 6조)', 1)]
missing = [(t['t'], c[0]) for t in T for c in t['cols'] + (PII if t['pii'] else []) if '값 목록' in c[6] and c[0] not in CODES]
assert not missing, missing
for (col, code) in CODE_PHASE: assert any(v[0] == code for v in CODES[col]), (col, code)
_IDS = json.load(open(os.path.join(OUT, 'code_ids_clm.json'), encoding='utf-8'))['col_codes']
assert set(_IDS) == set(CODES), set(_IDS) ^ set(CODES)
def code_id(col, code): return str(_IDS[col][code])

CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'ord', 'style.css'), encoding='utf-8').read() + 'td.ph{text-align:center;font-size:7pt;color:#777;white-space:nowrap}td.ph.p1{color:#0b5;font-weight:700}'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
def ln1(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p):  # 줄바꿈 없는 투명 사본을 겹쳐 PDF 검색이 되게 한다 (2026-12-03 방식)
    e = html.escape(p)
    if '_' not in p: return e
    return f'<span class="pw"><span class="ps">{e}</span>' + e.replace('_', '_<wbr>') + '</span>'
CSS += ('\n.pw { position:relative; } .ps { position:absolute; left:0; top:0; white-space:nowrap; font-size:2px; line-height:1; color:rgba(255,255,255,0.01); }')
def page(title, body): return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS}</style></head><body>{body}</body></html>'
BOX, ON = '☐', '☑'
def ckcell(on): return f'<td class="ck on">{ON}</td>' if on else f'<td class="ck">{BOX}</td>'
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 4단계 마케팅·전시·고객 지원 2026-12-15)
import confirm_mark as _CM  # 확인 사항 표: 닫힌 항목은 확정 칸 체크 (2026-12-20)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
def vphase(t, c, v): return CODE_PHASE.get((c, v), cphase(t, c))
def phcell(p): return f'<td class="ph{" p1" if p.startswith("1차") else ""}">{p.split(" ")[0]}</td>'  # "2차 생성 (4차 사용)"은 칸에 2차만, 쓰는 차수는 설명에
SYS = [
 ('CREATED_BY_TYPE_CD','생성 행위자 유형 코드','Created By Actor Type Code','VARCHAR(20)','N','','CK (행위자 유형 6개)','MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).'),
 ('CREATED_BY','생성 행위자 식별 값','Created By Actor Identifier','VARCHAR(100)','N','','','유형에 따른 회원 ID, 관리자 ID, 업체 코드 등. 고객 신청은 `MEMBER`·`GUEST`, 대리 접수·검수는 `ADMIN`, 자동 철회·파기는 `BATCH` + 작업 코드, 결제 결과 반영은 `SYSTEM`.'),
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
def full_cols(t):
    return [(x, 'b') for x in t['cols']] + ([(x, 'p') for x in PII] if t['pii'] else []) + [(x, 's') for x in SYS] + ([(x, 's') for x in DEL] if t['ldel'] else [])
CMN = '공통 컬럼 (규칙 1, 8-A: 개인정보 보유 → 시스템 → 논리 삭제)'
META = ('자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-06 · 클레임 컬럼 검토 CL-1~CL-%d, 주문 1-1 A, 선행결정 4·6·7·8 기준' % NAC)
# ---------------- 1. 테이블 이름 (후보)
SHEAD = ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:24%"><col style="width:33%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:4%"><col style="width:4%"><col style="width:10%"></colgroup>'
         '<tr><th>No</th><th>물리명</th><th>논리명 (제안)</th><th>업무 컬럼</th><th>공통 컬럼</th><th>컬럼 합계</th><th>확정</th><th>차수</th><th>메모</th></tr>')
NHEAD = ('<table style="table-layout:fixed"><colgroup><col style="width:3%"><col style="width:19%"><col style="width:21%"><col style="width:30%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:3.5%"><col style="width:3.5%"><col style="width:8%"></colgroup>'
         '<tr><th>No</th><th>물리명 (후보)</th><th>논리명 (제안)</th><th>설명</th><th>업무</th><th>공통</th><th>합계</th><th>확정</th><th>차수</th><th>메모</th></tr>')
rows = srows = ''
for i, t in enumerate(T, 1):
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        rows += ('</table>' if i > 1 else '') + f'<h2 class="g">{GNO[g]}. {g}</h2>' + NHEAD
        srows += ('</table>' if i > 1 else '') + f'<h2 class="g">{GNO[g]}. {g}</h2>' + SHEAD
    nb, nf = len(t['cols']), len(full_cols(t))
    rows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
             f'<td>{il(t["desc"])}<br><span class="en">근거: {il(t["basis"])}</span></td><td class="n">{nb}</td><td class="n">{nf - nb}</td><td class="n">{nf}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
    srows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
              f'<td class="n">{nb}</td><td class="n">{nf - nb}</td><td class="n">{nf}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
total = sum(len(full_cols(t)) for t in T); totb = sum(len(t['cols']) for t in T)
body = ('<h1>클레임 도메인 테이블 이름 (검토용)</h1>'
        + srows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>'
        + '<h2 class="t">테이블 상세</h2>'
        f'<div class="meta">{META} · 물리명, 논리명, 설명 모두 후보 (확인 칸으로 검토)</div>'
        f'<div class="box">클레임(CLM) 도메인은 결제 뒤 고객 취소·반품·교환·수선·보증 환급·고객 보상을 맡고, 테이블 {len(T)}개 모두 1차다 (주문 1-1 A, CL-1~CL-42. 처음에는 2차였고(CL-42 A) 2026-12-20 고객 반품 신청을 1차로 당기며 바뀌었다, CL-107 A, 차수-20 A). 1차에는 반품만 쓰고 교환·수선·보증 환급·고객 보상은 2차부터 쓴다. '
        '클레임 정산 상세는 클레임과 1:1 공유 PK다 (CL-41 A, 규칙 5 예외). 결제 환불 요청·추가 결제는 클레임에 FK(2차), 배송·주문·재고는 값 참조다 (CL-38 A, CL-39 A). 확정한 행은 <b>확정</b> 칸에 표시하고, 고칠 이름이나 내용은 메모 칸에 적는다. <b>차수</b> 칸은 확정 칸과 따로다.</div>'
        + rows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>')
body += ('<h2>공통 사항</h2><ul>'
         '<li>모든 이름은 64자 이내 (MySQL, MY-6 A). 대리 PK는 <code>BIGINT AUTO_INCREMENT</code>다 (MY-1 A).</li>'
         '<li>클레임은 지우지 않고 상태 코드로 끝낸다. 주문 10년 삭제 배치가 주문보다 먼저 상태 이력 → 클레임 상품 → 정산 상세 → 클레임 순으로 지운다. 파티션은 없다 (MY-7 A, CL-40 A).</li>'
         '<li>표 순서는 지시 규칙 8 (8-C A).</li></ul>')
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import build_state  # 만든 것 / 설계만 있는 것 (2026-12-25)
page = build_state.wrap(page, T)
open(os.path.join(OUT, 'names.html'), 'w').write(page('클레임 도메인 테이블 이름', body))

# ---------------- 2. 컬럼 정의서
NOTE = ('<div class="box"><b>검토 방법</b><br>'
        '· 테이블 이름과 모든 컬럼은 <b>제안</b>이다. 확정한 컬럼은 <b>확정</b> 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 아직 사용자가 확정한 행은 없다. 코드 값 행의 메모 칸 숫자는 공통코드 <code>CODE_ID</code>다(<code>공통코드_SYS_CODE_고객지원.pdf</code>).<br>'
        '· 노란 행: 확인이 필요한 컬럼 (설명에 빨간 표시). 결정 경위는 <code>고객지원_컬럼검토_결정.pdf</code>의 CL 질문에 있다.<br>'
        '· 회색 행: 공통 컬럼 (개인정보 보유 4개는 정산 상세만, 시스템 6개).<br>'
        '· MySQL 8.4 표기: 한글이 들어가는 문자 컬럼은 글자 수(바이트 ÷ 3, MY-3 B), 타입 칸의 <code>BIN</code>은 <code>utf8mb4_bin</code> 정렬(MY-5 A), 함수 인덱스는 <code>((식))</code>으로 적는다.<br>'
        '· NULL 칸: N = NOT NULL, Y = NULL 허용. 코드 컬럼은 바로 아래 └ 행에 값 목록을 둔다. 재사용 그룹(회원 <code>ACTOR_TYPE</code>·<code>PII_RETENTION_REASON</code>, 상품 <code>TAXATION_TYPE</code>, 클레임 안 <code>CLAIM_REASON</code>·<code>CLAIM_STATUS</code>)도 값 행을 펼친다. 은행 코드는 표준 코드라 펼치지 않는다.<br>'
        '· 정책값(법정 기간·이율, 회수·승인·추가 결제 기한, 사진 장수, 보관 기간)은 공통코드 <code>CLAIM_POLICY</code> 그룹에 있다 (CM-15 A). 상태 전이표는 정책명세 부록에 있다 (CL-7 A).<br>'
        '· 테이블 간 조건은 인덱스·제약 표에 "테이블 간 조건"으로 적고 애플리케이션 검사 + 매일 검증 <code>CLM_DAILY_CHECK</code>로 지킨다 (CL-39 A).<br>'
        '· <b>차수</b> 칸은 <b>확정</b> 칸과 따로다. 4개 테이블 모두 1차 (차수-20 A, 전에는 CL-42 A로 2차). 교환·수선·보상처럼 2차부터 쓰는 칸과 값도 1차 테이블 안에 있다.<br>'
        '· 정렬은 지시 규칙 8 (컬럼 그룹은 초록 줄). PK는 첫 컬럼, 공통 컬럼은 끝.</div>')
toc = '<h2>목차</h2>'
THEAD = '<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:33%"><col style="width:34%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:7%"></colgroup><tr><th>No</th><th>테이블</th><th>논리명</th><th>업무 컬럼</th><th>공통 컬럼</th><th>합계</th><th>차수</th></tr>'
secs = ''; tot_b = tot_s = 0
for i, t in enumerate(T, 1):
    fc = full_cols(t); nb = len(t['cols']); ns = len(fc) - nb; tot_b += nb; tot_s += ns
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        toc += ('</table>' if i > 1 else '') + f'<h3>{GNO[g]}. {g}</h3>' + THEAD
        secs += f'<h2 class="g pb">{GNO[g]}. {g}</h2>'
    toc += f'<tr><td class="n">{i}</td><td class="p">{t["t"]}</td><td>{ln1(t["ko"], t["en"])}</td><td class="n">{nb}</td><td class="n">{ns}</td><td class="n">{nb+ns}</td>' + phcell(tphase(t["t"])) + '</tr>'
    secs += f'<h2{"" if t["t"] in GFIRST else " class=t"}>{i}. {t["t"]}</h2>'
    secs += '<table class="info">' + f'<tr><td>논리명</td><td>{ln1(t["ko"], t["en"])}</td></tr>' + ''.join(f'<tr><td>{a}</td><td>{il(b)}</td></tr>' for a, b in [
        ('설명', t['desc']), ('근거 결정', t['basis']), ('PK', t['pk']), ('삭제 방식', t['delete']), ('파티션', t['part']), ('보유 기간', t['keep']), ('차수', tphase(t['t']))]) + '</table>'
    secs += ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:15%"><col style="width:15%"><col style="width:10.5%"><col style="width:3%"><col style="width:4.5%"><col style="width:7.5%"><col style="width:28.5%"><col style="width:3%"><col style="width:3.5%"><col style="width:5.5%"></colgroup>'
             '<tr><th>No</th><th>물리명</th><th>논리명</th><th>타입</th><th>NULL</th><th>기본값</th><th>제약</th><th>설명</th><th>확정</th><th>차수</th><th>메모</th></tr>')
    prev = None
    for k, ((p, ko, en, ty, nl, df, ck, ds), kind) in enumerate(fc, 1):
        g = t['grp_of'][p] if kind == 'b' else CMN
        if g != prev:
            secs += f'<tr class="grp"><td colspan="11">{il(g)}</td></tr>'; prev = g
        vals = CODES.get(p, []) if ('값 목록' in ck) else []
        if vals: ds = (ds + ' ' if ds else '') + '값 목록은 아래 행.'
        on = t['t'] in CONFIRMED_TABLES or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS)
        cls = ' class="sys"' if kind in ('s', 'p') else (' class="cf"' if '[확인' in ds + ck + en else '')
        ph = cphase(t['t'], p) if kind == 'b' else tphase(t['t'])
        secs += (f'<tr{cls}><td class="n">{i}-{k}</td><td class="p">{pn(p)}</td><td>{ln1(ko, en)}</td><td class="ty">{il(tyb(p, ty, t['t']))}</td>'
                 f'<td class="n">{nl}</td><td class="p">{il(df)}</td><td class="wr">{il(ck)}</td><td>{il(ds)}</td>' + ckcell(on) + phcell(ph) + '<td class="memo"></td></tr>')
        for vi, v in enumerate(vals, 1):
            _c = 'cv' + (' first' if vi == 1 else '') + (' last' if vi == len(vals) else '')
            secs += (f'<tr class="{_c}"><td class="n">{i}-{k}-{vi}</td><td class="p">└ {pn(v[0])}</td><td>{ln1(v[1], v[2])}</td>'
                     f'<td colspan="5">정렬 {v[4]}' + (f' · {il(v[3])}' if v[3] else '') + '</td>' + ckcell(on) + phcell(vphase(t['t'], p, v[0])) + f'<td class="memo"><span class="ty">{code_id(p, v[0])}</span></td></tr>')
    secs += '</table>'
    if t['idx'] or t['check']:
        secs += '<h3>인덱스·제약 (제안)</h3><table><tr><th>No</th><th>내용</th><th>확정</th><th>차수</th><th>메모</th></tr>'
        for k, x in enumerate(t['idx'] + [f'CK (테이블 수준): {c}' for c in t['check']], 1):
            secs += f'<tr{" class=cf" if "[확인" in x else ""}><td class="n">{i}-X{k}</td><td>{il(x)}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>'
        secs += '</table>'
toc += f'</table><p><b>합계: 업무 컬럼 {tot_b} + 공통 컬럼 {tot_s} = {tot_b+tot_s}개</b></p>'
conf = '<h2 class="t">확인이 필요한 사항 (결정 필요)</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>대상</th><th>확정</th><th>메모</th></tr>'
for k, (a, b, c) in enumerate(CONFIRM, 1):
    conf += f'<tr class="cf"><td class="n">Q{k}</td><td>{il(_CM.txt(a))}</td><td>{il(_CM.txt(b))}</td><td>{il(c)}</td>{_CM.cell(a, b)}<td class="memo"></td></tr>'
conf += '</table>'
body = ('<h1>클레임 도메인 컬럼 정의서 (제안)</h1>'
        f'<div class="meta">{META} · 테이블 {len(T)}개 · 컬럼 {tot_b+tot_s}개 (업무 {tot_b} + 공통 {tot_s}) · 테이블 이름과 컬럼 모두 제안</div>'
        + NOTE + toc + conf + secs)
open(os.path.join(OUT, 'columns.html'), 'w').write(page('클레임 도메인 컬럼 정의서', '<div class="colspec">' + body + '</div>'))
print(len(T), tot_b, tot_s, tot_b + tot_s)
