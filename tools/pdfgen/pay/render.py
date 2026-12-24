# 결제 도메인 테이블 이름·컬럼 정의서 HTML (ord/render.py에서 가져옴). 공통코드 CODE_ID는 pay/cmm.py가 같은 출력 폴더에 먼저 만든 code_ids_pay.json에서 읽는다 (2026-12-05).
# 사용: python3 render.py <출력폴더>
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, CONFIRM, TS, TABLE_GROUPS, REUSE, REUSE_NO_ROWS, REUSE_ORIGIN, SAME_NAME_FOLD, CONFIRMED_GROUPS, CONFIRMED_TABLES, PG_SOURCED, PHASE, PHASE_COL
JSON_CODES = {}
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from col_review import C as _PYC
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
from mysql import check_tables as _mysql_check; _mysql_check('결제', T, sys.stderr)  # MySQL에서 만들 수 없는 설계를 경고로 찍는다 (2026-12-04 도구-1 A)
from mysql import binary_collation as _bin  # MY-5 A: 정확 비교 문자 컬럼은 utf8mb4_bin (타입 칸에 BIN)
def tyb(p, ty, tn=None): return ty + ' BIN' if _bin(p, ty, tn) else ty  # tn: 테이블 (정렬 보존 예외는 테이블·컬럼 짝)
NPYC = len([c for c in _PYC if ' ' not in c[0]])  # 재확인 항목(PYC-92 재확인)은 세지 않는다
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
    for c in t['cols']:
        assert len(c) == 8, (t['t'], c[0])
        assert len(c[0].encode()) <= 128
_pgm = PG_SOURCED - {(t['t'], c[0]) for t in T for c in t['cols']}
assert not _pgm, _pgm
missing = [(t['t'], c[0]) for t in T for c in t['cols'] if '값 목록' in c[6] and c[0] not in CODES]
assert not missing, missing
# SYS_CODE 가상 CODE_ID (2026-12-05 답 "a, a, a, a, a"): pay/cmm.py가 정의서 출력 폴더에 먼저 만든 code_ids_pay.json을 읽는다
_IDS = json.load(open(os.path.join(OUT, 'code_ids_pay.json'), encoding='utf-8'))['col_codes']
assert set(_IDS) == set(CODES), set(_IDS) ^ set(CODES)
def code_id(col, code): return str(_IDS[col][code])

RV_CSS = 'tr.rv td{background:#fff4d6;font-size:8pt;border-top:1px solid #d9a521;border-bottom:2px solid #d9a521;color:#5a4300} tr.rv td:first-child{border-left:4px solid #d9a521} tr.rv td.p{padding-left:14px;font-weight:700}'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'ord', 'style.css'), encoding='utf-8').read() + 'td.ph{text-align:center;font-size:7pt;color:#777;white-space:nowrap}td.ph.p1{color:#0b5;font-weight:700}'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
def ln1(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p):  # 물리명·코드 값: 보이는 글자는 _ 뒤에서 줄을 바꾸고, 줄바꿈 없는 투명 사본을 겹쳐 PDF 검색이 되게 한다 (2026-12-03)
    e = html.escape(p)
    if '_' not in p: return e
    return f'<span class="pw"><span class="ps">{e}</span>' + e.replace('_', '_<wbr>') + '</span>'
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
import related_auto as _RA
try:
    from related import REL as _REL  # <도메인>/related.py (손으로 적은 코드 값별 관련 정보)
except ImportError:
    _REL = {}
CSS += _RA.CSS
CSS += ('\n.pw { position:relative; } .ps { position:absolute; left:0; top:0; white-space:nowrap; font-size:2px; line-height:1; color:rgba(255,255,255,0.01); }')
def page(title, body): return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS}{RV_CSS}</style></head><body>{body}</body></html>'
BOX = '☐'
ON = '☑'
def ckcell(on): return f'<td class="ck on">{ON}</td>' if on else f'<td class="ck">{BOX}</td>'
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 2026-12-13)
import confirm_mark as _CM  # 확인 사항 표: 닫힌 항목은 확정 칸 체크 (2026-12-20)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
# 1차 확정 (2026-12-05 사용자 지시 "결제 컬럼정의서 1차는 확정 체크하고, 만약에 2차 중에 확정 체크한게 있다면 빈칸으로 바꿔줘."): 1차 테이블에서 차수가 1차인 행(컬럼·공통 컬럼·코드 값·인덱스·제약, 1차에 만들고 2차부터 쓰는 컬럼·부모가 2차인 FK 포함)은 체크하고, 차수가 2차인 행은 확정 그룹이어도 비운다. 테이블 이름 행은 그대로(이름은 후보). 끄려면 False
P1_CONFIRMED = True
UNCONFIRMED_X = getattr(__import__('data'), 'UNCONFIRMED_X', set())
UNCONFIRMED_VALS = getattr(__import__('data'), 'UNCONFIRMED_VALS', set())  # PYC-190 A
UNCONFIRMED_COLS = getattr(__import__('data'), 'UNCONFIRMED_COLS', set())  # PYC-192 A
PHASE_VAL = getattr(__import__('data'), 'PHASE_VAL', {})  # PYC-202 A
def vphase(t, c, v): return PHASE_VAL.get((t, c, v), cphase(t, c))
P1_UNCONFIRMED_TABLES = getattr(__import__('data'), 'P1_UNCONFIRMED_TABLES', set())  # PYC-224 A·PYC-225 A
def c1(t, ph): return tphase(t) == '1차' and ph.startswith('1차') and t not in P1_UNCONFIRMED_TABLES
def cf(on, t, ph): return c1(t, ph) if P1_CONFIRMED else on
def phcell(p): return f'<td class="ph{" p1" if p.startswith("1차") else ""}">{p}</td>'
assert set(PHASE) <= {t['t'] for t in T} and all(any(c[0] == k[1] for c in _by[k[0]]['cols']) for k in PHASE_COL)
for _t, _g in CONFIRMED_GROUPS: assert any(t['t'] == _t and _g in t['grp_of'].values() for t in T), (_t, _g)
assert CONFIRMED_TABLES <= {t['t'] for t in T}
SYS = [
 ('CREATED_BY_TYPE_CD','생성 행위자 유형 코드','Created By Actor Type Code','VARCHAR(20)','N','','CK (행위자 유형 6개)','MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).'),
 ('CREATED_BY','생성 행위자 식별 값','Created By Actor Identifier','VARCHAR(100)','N','','','유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.'),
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
 ('PII_RETENTION_REASON_CD','개인정보 보유 사유 코드','Personal Information Retention Reason Code','VARCHAR(30)','Y','','CK (값 목록)','`SYS_CODE` 보유 기간 코드 (선행 결정 7).'),
 ('PII_RETENTION_BASE_DT','개인정보 보유 기산일','Personal Information Retention Base Date','DATE','Y','','','행의 법정 보유 사유에 따른 기산일 (대금 결제 기록은 거래일, 국세 증빙은 법정 신고 기한). (8-6 A).'),
 ('PII_RETENTION_END_DT','개인정보 보유 만료일','Personal Information Retention End Date','DATE','Y','','','개인정보 보유 기간의 마지막 날. 만료일을 직접 기준으로 사용하는 경우 다음 날부터 파기 대상에 포함된다. 실제 파기 기준과 처리 방식은 테이블별 확정 정책을 따른다. max(이 행의 법정 기한, 주문의 파기 예정일) (8-6 A). 지나면 일 배치가 개인정보 컬럼만 NULL (선행 7).'),
 ('PII_PURGED_AT','개인정보 파기 완료 일시','Personal Information Purged At',TS,'Y','','',''),
]
def full_cols(t):
    return [(x, 'b') for x in t['cols']] + ([(x, 's') for x in _p40(t, PII)] if t['pii'] else []) + [(x, 's') for x in SYS] + ([(x, 's') for x in DEL] if t['ldel'] else [])
CMN = '공통 컬럼 (규칙 1, 8-A: 개인정보 보유 → 시스템 → 논리 삭제)'
# ---------------- 1. 테이블 이름 (후보)
rows = ''
# 2026-12-02 사용자 지시 "재고 테이블이름 pdf처럼 다른 도메인들도 첫 페이지 삽입해줘.": 앞장에 설명 없는 요약 표(재고 inv/render.py와 같은 칸)를 넣고, 기존 내용은 그 뒤 "테이블 상세"로 둔다
SHEAD = ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:24%"><col style="width:33%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:4%"><col style="width:4%"><col style="width:10%"></colgroup>'
         '<tr><th>No</th><th>물리명</th><th>논리명 (제안)</th><th>업무 컬럼</th><th>공통 컬럼</th><th>컬럼 합계</th><th>확정</th><th>차수</th><th>메모</th></tr>')
srows = ''
NHEAD = '<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:22%"><col style="width:24%"><col style="width:50%"></colgroup><tr><th>No</th><th>물리명 (후보)</th><th>논리명 (제안)</th><th>설명 (제안)</th></tr>'  # 2026-12-16 앞장 정리: 테이블 설명 표 (재고 inv/render.py DHEAD와 같은 칸)
for i, t in enumerate(T, 1):
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        rows += ('</table>' if i > 1 else '') + f'<h3>{GNO[g]}. {g}</h3>' + NHEAD
        srows += ('</table>' if i > 1 else '') + f'<h2 class="g">{GNO[g]}. {g}</h2>' + SHEAD
    rows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
             f'<td>{il(t["desc"])}<br><span class="en">근거: 결제 결정 {il(t["basis"])}</span></td></tr>')
    srows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
              f'<td class="n">{len(t["cols"])}</td><td class="n">{len(full_cols(t)) - len(t["cols"])}</td><td class="n">{len(full_cols(t))}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
total = sum(len(full_cols(t)) for t in T)
totb = sum(len(t["cols"]) for t in T)
longest = sorted(T, key=lambda t: -len(t['t']))[:2]
META = '자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-26 · 결제 도메인 결정 1-1~12-5(76개), 컬럼 검토 PYC-1~PYC-%d 기준' % NPYC
body = ('<h1>결제 도메인 테이블 이름 (검토용)</h1>'
        + srows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>'
        + '<h2 class="t">테이블 설명</h2>' + rows + '</table>' + '<h2 class="t">문서 안내</h2>'
        f'<div class="meta">{META} · 물리명, 논리명, 설명 모두 후보 (확인 칸으로 검토)</div>'
        f'<div class="box">결제 도메인 결정 76개와 컬럼 검토 PYC-1~PYC-{NPYC}에서 나온 테이블 {len(T)}개다 (모두 <code>PAY_</code>). 물리명도 아직 확정하지 않았다. 확정한 행은 <b>확정</b> 칸에 표시하고, 고칠 이름이나 내용은 메모 칸에 적는다. '
        f'<b>차수</b> 칸은 확정 칸과 따로다(차수 표시는 확정이 아님). 1차 테이블 {len(PHASE)}개는 코드로 처음 구현할 범위이고(1차 범위 2026-11-28, 1차-9 B 2026-11-30), ' + _PP.NOTE_HTML + '.</div>'
        )
body += ('<h2>공통 사항</h2><ul>'
         f'<li>모든 이름은 64자 이내 (MySQL, MY-6 A). 가장 긴 테이블 이름은 ' + ', '.join(f'<code>{t["t"]}</code>({len(t["t"])}자)' for t in longest) + '.</li>'
         '<li>대리 PK는 <code>BIGINT AUTO_INCREMENT</code>다 (MY-1 A, 시퀀스와 CACHE 규칙은 없앴다). 복합 PK인 PG 성능 5분 집계, 결제 PK를 공유하는 결제 수단 상세·결제 부가 정보·결제 처리 정보, 결제 환불 PK를 공유하는 결제 환불 상세는 <code>AUTO_INCREMENT</code>가 없다. PG 호출 요약 로그는 파티션 키가 PK에 들어가 (ID, 요청 일시) 복합 PK다 (PYC-153 A).</li>'
         '<li>17개 후보에 컬럼 검토로 3개를 더해 20개가 되었다: 카드사 가맹점 계약(PYC-1 B), PG 코드 대응(PYC-2 B), 차지백 소명 자료 파일(PYC-5 A). PG 원문 허용 목록(PYC-3 A)과 FDS 규칙(PYC-4 A)은 테이블이 아니다. 2026-11-26 정책명세를 쓰며 결정과 대조해, 후보 정리 때 빠졌던 환불 요청(1-3 A)을 더해 21개가 되었다. 2026-12-01 결제 테이블을 기본·결제 수단 상세·결제 부가 정보로 나눠 23개가 되었다 (PYC-87 B, PYC-93 A, 지시 규칙 5 예외, 결제 PK 공유). 같은 날 적립금·예치금 차감 기록 2개를 원장의 차감 내역 JSON으로 옮겨 21개, 차지백 소명 자료 파일을 사건 행의 소명 제출 내역 JSON으로 합쳐 20개, PG 설정 세 테이블(결제 수단별 PG 설정, 카드사 가맹점 계약, PG 코드 대응)을 하나로 합쳐 18개가 되었다 (PYC-94 C, PYC-96 B, PYC-99 B).</li>'
         '<li>결제 거래 테이블 10개(결제, 결제 수단 상세, 결제 부가 정보, 결제 처리 정보, 환불 요청, 결제 환불, 결제 환불 상세, 현금영수증, 세금계산서, 차지백)는 파티션 없이 FK로 묶는다. MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수 없어서다 (PYC-151 A, 11-1 A 변경, 주문 OC-254 A와 같음). 행은 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 함께 지운다. 웹훅 수신함도 파티션 없이 12개월이 지나고 처리가 끝난 행을 매일 나눠 지운다 (PYC-152 A). 파티션은 PG 호출 요약 로그와 PG 성능 5분 집계 둘이다 (월 단위 <code>RANGE COLUMNS</code>, Event Scheduler가 3개월 앞서 추가, <code>MAXVALUE</code>, PYC-153 A). 원장은 파티션 없음 (12-4 A).</li>'
         '<li>원장·로그·대사 테이블의 주문·결제 ID는 FK 없이 인덱스만 둔다. 보관 기간이 달라 지우는 시점이 맞지 않아, FK를 걸면 주문 10년 삭제와 결제 만료 주문 삭제가 막히기 때문이다 (PYC-154 A, 처음 이유는 Oracle 파티션 제거).</li>'
         '<li>적립금·예치금 잔액 컬럼은 두지 않는다. 잔액은 남은 금액 합계이고, 차감할 때 회원 행을 잠근다 (12-5 C).</li>'
         '<li>표 순서는 지시 규칙 8: 테이블을 관련 그룹으로 모으고, 그룹과 그룹 안 모두 중요도 순 (8-C A, 그룹 구성은 제안). DDL 생성 순서는 FK 순서로 따로 정한다 (8-D).</li></ul>')
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import build_state  # 만든 것 / 설계만 있는 것 (2026-12-25)
page = build_state.wrap(page, T)
open(os.path.join(OUT, 'names.html'), 'w').write(page('결제 도메인 테이블 이름', body))

# ---------------- 2. 컬럼 정의서
NOTE = ('<div class="box"><b>검토 방법</b><br>'
        '· 테이블 이름과 모든 컬럼은 <b>제안</b>이다. 확정한 컬럼은 <b>확정</b> 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. <b>1차 확정</b> (2026-12-05 사용자 지시): 1차 테이블 8개에서 차수가 1차인 행은 모두 체크했고, 2차 행은 확정 그룹이어도 비웠다. 그 뒤 더한 FK 인덱스 행(PYC-165 B)도 2026-12-05 사용자 지시로 확정했다. 테이블 이름(후보)은 체크하지 않았고, 확인이 필요한 사항은 결정이 끝난 항목만 체크했다(2026-12-20 사용자 지시). 코드 값 행의 메모 칸 숫자는 공통코드 <code>CODE_ID</code>다(<code>공통코드_SYS_CODE_결제도메인.pdf</code>, 2026-12-05). 카드사·휴대폰 통신사·결제 수단은 회원 그룹, API 호출 결과·서명 검증 결과는 배송 그룹의 번호다.<br>'
        '· 노란 행: 확인이 필요한 컬럼 (설명에 빨간 표시). 결정 단계에서 정할 사항은 아래 "확인이 필요한 사항"과 <code>결제_컬럼검토_결정.pdf</code>의 PYC 질문에 있다.<br>'
        '· 회색 행: 공통 컬럼 (개인정보 보유 4개, 시스템 6개, 논리 삭제 3개). 선행 결정으로 정해져 있다. 논리 삭제는 설정 테이블 3개와 PG 장애 기록만이다.<br>'
        '· MySQL 8.4 표기 (2026-12-03 DB 전환): 한글이 들어가는 문자 컬럼은 글자 수(바이트 ÷ 3, 올림, PYC-147 A), 타입 칸의 <code>BIN</code>은 <code>utf8mb4_bin</code> 정렬(MY-5 A), 함수 인덱스는 <code>((식))</code>으로 적는다.<br>'
        '· NULL 칸: N = NOT NULL, Y = NULL 허용. 파기 대상 개인정보 컬럼은 NULL 허용이고 필수 여부는 애플리케이션이 검증한다 (선행 7).<br>'
        '· 코드 컬럼은 바로 아래 └ 행에 값 목록을 둔다. 코드 컬럼에는 코드 문자열을 저장한다. 값 행의 <b>관련 정보</b>는 그 값일 때 함께 채우거나 확인하는 컬럼이다 (회원 정의서와 같은 방식, <code>pay/related.py</code>, 2026-12-05).<br>'
        f'· <b>굵은 번호</b>: PG사에서 오는 값 ({len(PG_SOURCED)}개). PG 응답·웹훅·거래 파일·차지백 통보로 받거나(PG를 거쳐 온 카드사·국세청 값 포함), PG 계약서·코드표에서 옮겨 적는 값이다. 카드사 가맹점번호는 카드사 직가맹 계약서에서 온다.<br>'
        f'· <b>차수</b> 칸은 <b>확정</b> 칸과 따로다(차수 표시는 확정이 아님). 결제 1차 테이블 {len(PHASE)}개: ' + ', '.join(f'<code>{x}</code>' for x in PHASE) + ' (1차 범위 2026-11-28, 1차-9 B 2026-11-30). ' + _PP.NOTE_HTML + '. 1차 테이블 안에서 부모가 2차 이후인 FK(결제 환불의 <code>SOURCE_CHARGEBACK_ID</code> → <code>PAY_CHARGEBACK</code>)는 차수 칸에 "1차"로 적고, 컬럼과 CHECK는 1차에 만들며 FK 제약은 부모를 만드는 차수에 건다(1차-6 A, 2026-12-05 사용자 지시로 "(FK 2차)" 표시를 지움). 결제 부가 정보·환불 요청의 <code>ADDRESS_CHANGE_ORDER_RECORD_ID</code>는 부모 주문 처리 기록 <code>ORD_ORDER_RECORD</code>가 1차라(주문 OC-376 A) FK 제약도 1차에 건다. 1차 테이블 안에서 2차에만 쓰는 컬럼은 1차-4 A 기준으로 확정 검토 때 정하고, 지금은 테이블 차수로 표시했다.'
        f' PG 설정의 코드 대응 컬럼 4개(<code>PG_CODE_GROUP_CD</code>, <code>PG_CODE_RAW_VAL</code>, <code>STANDARD_CODE_VAL</code>, <code>OUTBOUND_USE_YN</code>)는 1차에 만들고 코드 대응 행은 2차부터 쓴다(PYC-99 B, 1차-9 B). 차수 칸은 "1차"로 적는다(2026-12-05 사용자 지시).<br>'
        '· 정렬은 지시 규칙 8 (테이블 그룹은 남색 제목, 컬럼 그룹은 초록 줄). PK는 첫 컬럼, 공통 컬럼은 끝. 그룹 구성과 순서도 제안이다.</div>')
toc = '<h2>목차</h2>'
THEAD = '<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:33%"><col style="width:34%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:7%"></colgroup><tr><th>No</th><th>테이블</th><th>논리명</th><th>업무 컬럼</th><th>공통 컬럼</th><th>합계</th><th>차수</th></tr>'
secs = ''; tot_b = tot_s = 0; POS = {}; FIRST = {}
for i, t in enumerate(T, 1):
    fc = full_cols(t); nb = len(t['cols']); ns = len(fc) - nb; tot_b += nb; tot_s += ns
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        toc += ('</table>' if i > 1 else '') + f'<h3>{GNO[g]}. {g}</h3>' + THEAD
        secs += f'<h2 class="g pb">{GNO[g]}. {g}</h2>'
    toc += f'<tr><td class="n">{i}</td><td class="p">{t["t"]}</td><td>{ln1(t["ko"], t["en"])}</td><td class="n">{nb}</td><td class="n">{ns}</td><td class="n">{nb+ns}</td>' + phcell(tphase(t["t"])) + '</tr>'
    secs += f'<h2{"" if t["t"] in GFIRST else " class=t"}>{i}. {t["t"]}</h2>'
    secs += '<table class="info">' + f'<tr><td>논리명</td><td>{ln1(t["ko"], t["en"])}</td></tr>' + ''.join(f'<tr><td>{a}</td><td>{il(b)}</td></tr>' for a, b in [
        ('설명', t['desc']), ('근거 결정', '결제 결정 ' + t['basis']),
        ('PK', t['pk']), ('삭제 방식', t['delete']), ('파티션', t['part']), ('보유 기간', t['keep']), ('차수', tphase(t['t']))]) + '</table>'
    secs += ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:15%"><col style="width:15%"><col style="width:8%"><col style="width:3%"><col style="width:4.5%"><col style="width:7.5%"><col style="width:31%"><col style="width:3%"><col style="width:3.5%"><col style="width:5.5%"></colgroup>'
             '<tr><th>No</th><th>물리명</th><th>논리명</th><th>타입</th><th>NULL</th><th>기본값</th><th>제약</th><th>설명</th><th>확정</th><th>차수</th><th>메모</th></tr>')
    prev = None
    if '_NUMG' not in globals():  # 코드 값별 관련 정보의 정의서 번호 (util/related_auto.py, 2026-12-05)
        _NUMG = {(_t['t'], _c[0][0]): f'{_i}-{_k}' for _i, _t in enumerate(T, 1) for _k, _c in enumerate(full_cols(_t), 1)}
        _RA.check(_REL, _NUMG, CODES)
    for k, ((p, ko, en, ty, nl, df, ck, ds), kind) in enumerate(fc, 1):
        g = t['grp_of'][p] if kind == 'b' else CMN
        if g != prev:
            secs += f'<tr class="grp"><td colspan="11">{il(g)}</td></tr>'; prev = g
        vals = CODES.get(p, []) if ('값 목록' in ck) else []
        on_ = t['t'] in CONFIRMED_TABLES or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS)
        POS[(t['t'], p)] = f'{i}-{k}'
        reuse_row = ''
        same = None
        if SAME_NAME_FOLD and vals and kind == 'b' and p not in REUSE:
            if p in FIRST and FIRST[p] != t['t']: same = (FIRST[p], p)
            else: FIRST.setdefault(p, t['t'])
        if same:
            rt, rc = same; nv = len(vals); vals = []
            ds = (ds + ' ' if ds else '') + '값 목록은 아래 행.'
            reuse_row = (f'<tr class="rv"><td class="n">{i}-{k}-↺</td><td class="p">↺ 같은 컬럼의 값 목록</td>'
                         f'<td colspan="6">같은 이름 컬럼의 값 목록 (값 {nv}개) · 값 행은 <b>{POS[(rt, rc)]} ({rt})</b> <code>{rc}</code> 아래에 있다 (PYC-86 A).</td>'
                         + ckcell(cf(on_, t['t'], cphase(t['t'], p))) + phcell(cphase(t['t'], p)) + '<td class="memo"></td></tr>')
        if p in REUSE_NO_ROWS:
            rt, rc = REUSE_NO_ROWS[p]; nv = len(vals); vals = []
            ds = (ds + ' ' if ds else '') + '값 목록은 아래 행.'
            where = POS[(rt, rc)] + (' (이 테이블)' if rt == t['t'] else f' ({rt})')
            reuse_row = (f'<tr class="rv"><td class="n">{i}-{k}-↺</td><td class="p">↺ 값 목록 재사용</td>'
                         f'<td colspan="6">공통코드 그룹 <code>{REUSE[p]}</code> (값 {nv}개) · 값 행은 <b>{where}</b> <code>{rc}</code> 아래에 있다. '
                         f'값을 더하면 두 컬럼의 값 목록 CK를 함께 고친다.</td>' + ckcell(cf(on_, t['t'], cphase(t['t'], p))) + phcell(cphase(t['t'], p)) + '<td class="memo"></td></tr>')
        if vals: ds = (ds + ' ' if ds else '') + ('값 목록은 아래 행 (그룹 `' + REUSE[p] + '` 재사용' + (f', 원래 컬럼 `{REUSE_ORIGIN[p][0]}.{REUSE_ORIGIN[p][1]}`. 값을 더하면 두 컬럼의 값 목록 CK를 함께 고친다' if p in REUSE_ORIGIN else '') + ', PYC-137 B).' if p in REUSE else 'JSON 안의 코드 값 목록은 아래 행.' if p in JSON_CODES else '값 목록은 아래 행.')
        on = t['t'] in CONFIRMED_TABLES or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS)
        cls = ' class="sys"' if kind == 's' else (' class="cf"' if '[확인' in ds + ck + en else '')
        no = f'<b style="font-weight:800;color:#111">{i}-{k}</b>' if kind == 'b' and (t['t'], p) in PG_SOURCED else f'{i}-{k}'
        secs += (f'<tr{cls}><td class="n">{no}</td><td class="p">{pn(p)}</td><td>{ln1(ko, en)}</td><td class="ty">{il(tyb(p, ty, t['t']))}</td>'
                 f'<td class="n">{nl}</td><td class="p">{il(df)}</td><td class="wr">{il(ck)}</td><td>{il(ds)}</td>' + ckcell(cf(on, t['t'], cphase(t['t'], p) if kind == 'b' else tphase(t['t'])) and not (kind == 'b' and (t['t'], p) in UNCONFIRMED_COLS)) + phcell(cphase(t['t'], p) if kind == 'b' else tphase(t['t'])) + '<td class="memo"></td></tr>')
        secs += reuse_row
        for vi, v in enumerate(vals, 1):
            _c = 'cv' + (' first' if vi == 1 else '') + (' last' if vi == len(vals) else '')
            secs += (f'<tr class="{_c}"><td class="n">{i}-{k}-{vi}</td><td class="p">└ {pn(v[0])}</td><td>{ln1(v[1], v[2])}</td>'
                     f'<td colspan="5">정렬 {v[4]}' + (f' · {il(v[3])}' if v[3] else '') + _RA.box(il, _RA.items(_REL, _NUMG, t['t'], p, v[0])) + '</td>' + ckcell(cf(on, t['t'], vphase(t['t'], p, v[0])) and (t['t'], p, v[0]) not in UNCONFIRMED_VALS) + phcell(vphase(t['t'], p, v[0])) + f'<td class="memo"><span class="ty">{code_id(p, v[0])}</span></td></tr>')
    secs += '</table>'
    if t['idx'] or t['check']:
        secs += '<h3>인덱스·제약 (제안)</h3><table><tr><th>No</th><th>내용</th><th>확정</th><th>차수</th><th>메모</th></tr>'
        for k, x in enumerate(t['idx'] + [f'CK (테이블 수준): {c}' for c in t['check']], 1):
            secs += f'<tr{" class=cf" if "[확인" in x else ""}><td class="n">{i}-X{k}</td><td>{il(x)}</td>' + ckcell(cf(t['t'] in CONFIRMED_TABLES, t['t'], tphase(t['t'])) and not any(u in x for u in UNCONFIRMED_X)) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>'
        secs += '</table>'
toc += f'</table><p><b>합계: 업무 컬럼 {tot_b} + 공통 컬럼 {tot_s} = {tot_b+tot_s}개</b></p>'
conf = '<h2 class="t">확인이 필요한 사항 (결정 필요)</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>대상</th><th>확정</th><th>메모</th></tr>'
for k, (a, b, c) in enumerate(CONFIRM, 1):
    conf += f'<tr class="cf"><td class="n">Q{k}</td><td>{il(_CM.txt(a))}</td><td>{il(_CM.txt(b))}</td><td>{il(c)}</td>{_CM.cell(a, b)}<td class="memo"></td></tr>'
conf += '</table>'
body = ('<h1>결제 도메인 컬럼 정의서 (제안)</h1>'
        f'<div class="meta">{META} · 테이블 {len(T)}개 · 컬럼 {tot_b+tot_s}개 (업무 {tot_b} + 공통 {tot_s}) · 테이블 이름과 컬럼 모두 제안</div>'
        + NOTE + toc + conf + secs)
open(os.path.join(OUT, 'columns.html'), 'w').write(page('결제 도메인 컬럼 정의서', '<div class="colspec">' + body + '</div>'))
print(len(T), tot_b, tot_s, tot_b + tot_s)
