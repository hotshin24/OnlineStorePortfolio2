# 주문 도메인 테이블 이름·컬럼 정의서 HTML. 공통코드 CODE_ID는 ord/cmm.py가 같은 출력 폴더에 먼저 만든 code_ids_ord.json에서 읽는다 (2026-12-05).
# 사용: python3 render.py <출력폴더>
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, CONFIRM, TS, TABLE_GROUPS, REUSE, CONFIRMED_GROUPS, CONFIRMED_TABLES, PHASE, PHASE_COL, UNCONFIRMED_COLS, UNCONFIRMED_VALS, P1_UNCONFIRMED_VALS, P1_UNCONFIRMED_COLS, P1_UNCONFIRMED_X, P1_UNCONFIRMED_TABLES, PHASE_VAL
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
from mysql import binary_collation as _bin  # MY-5 A: 정확 비교 문자 컬럼은 utf8mb4_bin (타입 칸에 BIN)
from mysql import check_tables as _mysql_check; _mysql_check('주문', T, sys.stderr)  # MySQL에서 만들 수 없는 설계를 경고로 찍는다 (2026-12-04 도구-1 A)
def tyb(p, ty): return ty + ' BIN' if _bin(p, ty) else ty
JSON_CODES = {}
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
missing = [(t['t'], c[0]) for t in T for c in t['cols'] if '값 목록' in c[6] and c[0] not in CODES]
assert not missing, missing
_IDJ = json.load(open(os.path.join(OUT, 'code_ids_ord.json'), encoding='utf-8')); _IDS = _IDJ['col_codes']  # ord/cmm.py (2026-12-05)
_G0 = min(v['gid'] for v in _IDJ['groups'].values()); _C0 = min(x for v in _IDJ['groups'].values() for x in v['codes'].values())
def code_id(col, code): return _IDS[col][code]

CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'style.css'), encoding='utf-8').read() + 'td.ph{text-align:center;font-size:7pt;color:#777;white-space:nowrap}td.ph.p1{color:#0b5;font-weight:700}'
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
def page(title, body): return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS}</style></head><body>{body}</body></html>'
BOX = '☐'
ON = '☑'
# 1차 확정 (2026-12-05 사용자 지시 "1차는 확정 체크해줘."): 1차 테이블에서 차수가 1차인 행(컬럼·공통 컬럼·코드 값·인덱스·제약)을 체크한다.
# 부모가 2차인 FK 컬럼도 1차다(배송 `dlv/render.py`의 `P1_CONFIRMED`와 같은 기준). `UNCONFIRMED_COLS`·`UNCONFIRMED_VALS`도 다시 체크된다. 테이블 이름 행은 그대로(이름은 후보). 끄려면 False
P1_CONFIRMED = True
def c1(t, ph): return P1_CONFIRMED and PHASE.get(t, '2차') == '1차' and ph.startswith('1차') and t not in P1_UNCONFIRMED_TABLES  # OC-376 A
# 2차 테이블의 확정 체크는 비운다 (2026-12-05 사용자 지시 "2차에 확정 체크 되어 있는건 빈칸으로 바꿔놔."). data.py의 CONFIRMED_GROUPS 기록(장바구니, 비회원 주문 상세, 주문 부가 정보)은 그대로 두고 정의서 표시만 비운다. 끄려면 False
P2_BLANK = True
def on2(t, on): return on and not (P2_BLANK and PHASE.get(t, '2차') != '1차')
def ckcell(on): return f'<td class="ck on">{ON}</td>' if on else f'<td class="ck">{BOX}</td>'
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 2026-12-13)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
def phcell(p): return f'<td class="ph{" p1" if p.startswith("1차") else ""}">{p}</td>'
assert set(PHASE) <= {t['t'] for t in T} and all(any(c[0] == k[1] for c in _by[k[0]]['cols']) for k in PHASE_COL)
for _t, _g in CONFIRMED_GROUPS: assert any(t['t'] == _t and _g in t['grp_of'].values() for t in T), (_t, _g)
assert CONFIRMED_TABLES <= {t['t'] for t in T}
SYS = [
 ('CREATED_BY_TYPE_CD','생성 행위자 유형 코드','Created By Actor Type Code','VARCHAR(20)','N','','CK (행위자 유형 6개)','MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).'),
 ('CREATED_BY','생성 행위자 식별자','Created By Actor Identifier','VARCHAR(100)','N','','','유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.'),
 ('CREATED_AT','행 생성 일시','Created At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ('UPDATED_BY_TYPE_CD','최종 수정 행위자 유형 코드','Updated By Actor Type Code','VARCHAR(20)','Y','','CK (행위자 유형 6개)','수정 전에는 NULL (규칙 1).'),
 ('UPDATED_BY','최종 수정 행위자 식별자','Updated By Actor Identifier','VARCHAR(100)','Y','','','수정 전에는 NULL (규칙 1).'),
 ('UPDATED_AT','행 최종 수정 일시','Updated At',TS,'Y','','','수정 전에는 NULL (규칙 1).'),
]
DEL = [
 ('DELETED_BY_TYPE_CD','삭제 행위자 유형 코드','Deleted By Actor Type Code','VARCHAR(20)','Y','','CK (행위자 유형 6개)','논리 삭제 테이블만 (선행 결정 4).'),
 ('DELETED_BY','삭제 행위자 식별자','Deleted By Actor Identifier','VARCHAR(100)','Y','','',''),
 ('DELETED_AT','논리 삭제 일시','Deleted At',TS,'Y','','','NULL이면 삭제되지 않은 행. 조회 시 `DELETED_AT IS NULL`.'),
]
PII = [
 ('PII_RETENTION_REASON_CD','개인정보 보유 사유 코드','Personal Information Retention Reason Code','VARCHAR(30)','Y','','CK (값 목록)','`SYS_CODE` 보유 기간 코드 (선행 결정 7).'),
 ('PII_RETENTION_BASE_DT','개인정보 보유 기간 기산 일자','Personal Information Retention Base Date','DATE','Y','','','거래 종료일 (주문 상품이 모두 끝 상태이고 진행 중 클레임이 없는 날). 결제 만료 주문은 만료일. 확정 뒤 클레임이 들어오면 비웠다가 다시 채운다 (10-9 B). 이름은 후보.'),
 ('PII_RETENTION_END_DT','개인정보 파기 예정 일자','Personal Information Retention End Date','DATE','Y','','','기산일 + 5년. 미성년 주문은 max(기산일 + 5년, min(성년 도달일 + 3년, 주문일 + 10년)) (10-2 A). 지나면 일 배치가 개인정보 컬럼만 NULL (10-1 A).'),
 ('PII_PURGED_AT','개인정보 파기 완료 일시','Personal Information Purged At',TS,'Y','','',''),
]
def full_cols(t):
    return [(x, 'b') for x in t['cols']] + ([(x, 's') for x in PII] if t['pii'] else []) + [(x, 's') for x in SYS] + ([(x, 's') for x in DEL] if t['ldel'] else [])
CMN = '공통 컬럼 (규칙 1, 8-A: 개인정보 보유 → 시스템 → 논리 삭제)'
# ---------------- 1. 테이블 이름 (후보)
rows = ''
# 2026-12-02 사용자 지시 "재고 테이블이름 pdf처럼 다른 도메인들도 첫 페이지 삽입해줘.": 앞장에 설명 없는 요약 표(재고 inv/render.py와 같은 칸)를 넣고, 기존 내용은 그 뒤 "테이블 상세"로 둔다
SHEAD = ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:24%"><col style="width:33%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:4%"><col style="width:4%"><col style="width:10%"></colgroup>'
         '<tr><th>No</th><th>물리명</th><th>논리명 (제안)</th><th>업무 컬럼</th><th>공통 컬럼</th><th>컬럼 합계</th><th>확정</th><th>차수</th><th>메모</th></tr>')
srows = ''
NHEAD = '<table style="table-layout:fixed"><colgroup><col style="width:3%"><col style="width:19%"><col style="width:21%"><col style="width:30%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:3.5%"><col style="width:3.5%"><col style="width:8%"></colgroup><tr><th>No</th><th>물리명 (후보)</th><th>논리명 (제안)</th><th>설명 (제안)</th><th>업무 컬럼</th><th>공통 컬럼</th><th>컬럼 합계</th><th>확정</th><th>차수</th><th>메모</th></tr>'
for i, t in enumerate(T, 1):
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        rows += ('</table>' if i > 1 else '') + f'<h2 class="g">{GNO[g]}. {g}</h2>' + NHEAD
        srows += ('</table>' if i > 1 else '') + f'<h2 class="g">{GNO[g]}. {g}</h2>' + SHEAD
    rows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
             f'<td>{il(t["desc"])}<br><span class="en">근거: 주문 결정 {il(t["basis"])}</span></td><td class="n">{len(t["cols"])}</td><td class="n">{len(full_cols(t)) - len(t["cols"])}</td><td class="n">{len(full_cols(t))}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
    srows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
              f'<td class="n">{len(t["cols"])}</td><td class="n">{len(full_cols(t)) - len(t["cols"])}</td><td class="n">{len(full_cols(t))}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
total = sum(len(full_cols(t)) for t in T)
totb = sum(len(t["cols"]) for t in T)
longest = sorted(T, key=lambda t: -len(t['t']))[:2]
body = ('<h1>주문 도메인 테이블 이름 (검토용)</h1>'
        + srows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>'
        + '<h2 class="t">테이블 상세</h2>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-25 · 주문 도메인 결정 1-1~10-11, 컬럼 검토 OC-1~OC-381 기준 · 물리명, 논리명, 설명 모두 후보 (확인 칸으로 검토)</div>'
        f'<div class="box">주문 도메인 결정 1-1~10-11과 컬럼 검토에서 나온 테이블 {len(T)}개다 (모두 <code>ORD_</code>). 물리명도 아직 확정하지 않았다. 확정한 행은 <b>확정</b> 칸에 표시하고, 고칠 이름이나 내용은 메모 칸에 적는다. '
        f'<b>차수</b> 칸은 확정 칸과 따로다(차수 표시는 확정이 아님). 1차 테이블 {len(PHASE)}개는 코드로 처음 구현할 범위이고(1차 범위 2026-11-28, 1차-9 B 2026-11-30), ' + _PP.NOTE_HTML + '.</div>'
        + rows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>')
body += ('<h2>공통 사항</h2><ul>'
         f'<li>모든 이름은 64자 이내 (MySQL, MY-6 A). 가장 긴 테이블 이름은 ' + ', '.join(f'<code>{t["t"]}</code>({len(t["t"])}자)' for t in longest) + '.</li>'
         '<li>대리 PK는 <code>AUTO_INCREMENT</code> (MY-1 A). 주문 ID·주문 상품 ID를 공유하는 1:1 테이블 5개는 <code>AUTO_INCREMENT</code> 없음 (10-4 A, OC-129 A, OC-130 B). 비회원 조회 시도 로그는 파티션 키를 넣은 복합 PK (로그 ID, 시도 일시)다 (OC-255 A).</li>'
         '<li><code>ORD_ORDER_RECORD</code>는 주문 변경 이력과 주문 관리자 메모를 합친 것이다 (OC-144 A).</li>'
         '<li>2026-11-25 컬럼 검토로 7개에서 9개가 되었다: 주문 변경 이력(OC-16 A, 5-5 A의 "이전 값은 감사 로그"를 바꿈), 주문 관리자 메모(OC-17 A). 같은 날 비회원 주문 조회 실패 로그(OC-87 B)를 더해 10개가 되었다'
         '(2026-12-01 성공도 남기는 시도 로그 `ORD_GUEST_LOOKUP_ATTEMPT_LOG`로 바꾸고 '
         '업무 컬럼을 7개에서 24개로 늘림, OC-174~OC-190). 2026-12-01 주문(업무 컬럼 110개)을 주문(44), 주문 상세(36, 모든 주문), 주문 부가 정보(31, 비회원·선물·미성년 주문만)로 나눠 12개가 되었고, 같은 날 주문 유입 정보를 없애고 컬럼을 주문(판매 채널·진입 경로·OS)과 주문 상세(요청 IP·UTM·유입 도메인)로 옮겨 11개가 되었다 (OC-129 A, OC-130 B, OC-136 A). 이어 주문 사은품(4-4 A)을 없애고 사은품 1종을 주문 부가 정보 컬럼으로 옮겨 10개가 되었다 (OC-139 A, 할인 배분·상태 이력은 1:N이라 유지, OC-140 A). 같은 날 주문 변경 이력과 주문 관리자 메모를 주문 처리 기록(<code>ORD_ORDER_RECORD</code>)으로 합쳐 9개가 되었다 (OC-144 A, OC-145 B. 비회원 조회 실패 로그는 주문이 없는 행과 3개월 파티션 제거 때문에 유지).'
         ' 이어 주문 상품 할인 출처별 배분을 주문 상품의 할인·사용 출처 그룹(출처마다 최대 1개)으로 합쳐 8개가 되었다 (OC-152 A, OC-153 A). 이어 주문 상세에서 회원 주문 상세(회원 스냅샷, 회원 주문만)와 비회원 주문 상세(주문자 연락처·비회원 주문, 비회원 주문만)를 나눠 10개가 되었다 (OC-227 B, OC-228 C). 이어 주문 상품(업무 컬럼 65개)을 주문 상품(33, 무엇을·어디서·몇 개·얼마에)과 주문 상품 상세(34, 할인·적립·상태·클레임 수량·공급·배송·구매 확정·행 버전)로 나눠 11개가 되었다 (OC-231 A, OC-233 B, OC-235 C). 한 주문을 여러 배송지로 보내는 기능은 운영하지 않는다 (OC-24 A).</li>'
         '<li>주문 계열 9개 테이블과 장바구니는 파티션 없이 FK로 묶는다. MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수 없어서다 (OC-254 A, 10-3 A 변경). 10년이 지난 주문은 매달 배치가 자식부터 나눠 지운다. 파티션은 비회원 조회 시도 로그 하나다 (월 단위 <code>RANGE COLUMNS</code>, Event Scheduler가 3개월 앞서 추가, <code>MAXVALUE</code>, OC-255 A).</li>'
         '<li>주문 상세·회원 주문 상세·비회원 주문 상세·주문 부가 정보(주문과 1:1), 주문 상품 상세(주문 상품과 1:1)는 사용자 지시로 나눈 규칙 5 예외다 (OC-129 A, OC-130 B, OC-228 C, OC-231 A). 3-6 B의 주문 유입 정보(1:1)는 OC-136 A로 없앴다. 주문 사은품(1:N)은 주문당 1종으로 정해 부가 정보에 합쳤다 (OC-139 A). 할인 배분(1:N)은 출처마다 주문 상품당 최대 1개로 정해 주문 상품 컬럼으로 펼쳤다 (OC-152 A, OC-153 A).</li>'
         '<li>영업일 달력(1-8 A)은 주문 도메인 테이블이 아니어서 넣지 않았다. 소속(<code>SYS</code> / <code>CMM</code>)은 결정 단계에서 정한다.</li>'
         '<li>주문 상태 이력은 두지 않고 주문 상품 상태 이력만 둔다 (7-3 C). 2026-12-01 이력에 행 버전(순서·중복 방지)과 원인 컬럼(결제, 출고 요청, 출고, 클레임, 대체 주문, FK 없는 값 참조)을 더했고 (OC-160~OC-173), 같은 날 결품 취소 사유와 원인 출고 요청 상품·배치 실행 컬럼을 더했다 (OC-191 B, OC-194 A). 상태가 아닌 값(배송지, 보류, 선물, 회원 연결, 옵션)의 변경은 주문 처리 기록의 변경 행에 남긴다.</li>'
         '<li>표 순서는 지시 규칙 8: 테이블을 관련 그룹으로 모으고, 그룹은 업무 흐름 순, 그룹 안은 중요도 순 (그룹 구성은 제안). DDL 생성 순서는 FK 순서로 따로 정한다 (8-D).</li></ul>')
open(os.path.join(OUT, 'names.html'), 'w').write(page('주문 도메인 테이블 이름', body))

# ---------------- 2. 컬럼 정의서
NOTE = ('<div class="box"><b>검토 방법</b><br>'
        '· 테이블 이름과 모든 컬럼은 <b>제안</b>이다. 확정한 컬럼은 <b>확정</b> 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 코드 값 행의 메모 칸 숫자는 공통코드 <code>CODE_ID</code>(가상 값)다(2026-12-05, <code>ord/cmm.py</code>). '
        f'주문 새 그룹은 회원·상품·배송 마지막 번호 다음 20 단위 블록(그룹 {_G0}~, 값 {_C0}~, 상품 브랜드 그룹이 1301~1302를 먼저 받아 그 다음 블록)에서 받고, 회원·상품 그룹을 다시 쓰는 컬럼(배송 장소, 공동현관 출입 방법, 과세 유형, 청약철회 제한 사유)은 원래 번호, 개인정보 보유 사유의 주문 값은 회원 그룹 <code>PII_RETENTION_REASON</code>(1007)에 더하는 값으로 주문 블록 끝 번호다.<br>'
        '· <b>1차 확정</b> (2026-12-05 사용자 지시 "1차는 확정 체크해줘."): 1차 테이블에서 차수가 1차인 행(컬럼, 공통 컬럼, 코드 값, 인덱스·제약)을 확정으로 체크했다. 테이블 이름(후보), 2차 테이블, 확인 사항은 비워 두었다. 2차 테이블에 전에 확정한 그룹(장바구니, 비회원 주문 상세·주문 부가 정보의 일부 그룹)도 체크를 비웠다(2026-12-05 사용자 지시).<br>'
        '· 노란 행: 확인이 필요한 컬럼 (설명에 빨간 표시). 결정 단계에서 정할 사항은 <code>주문_컬럼검토_결정.pdf</code>의 OC 질문에 있다.<br>'
        '· 회색 행: 공통 컬럼 (개인정보 보유 4개, 시스템 6개). 선행 결정으로 정해져 있다. 주문 도메인 테이블은 논리 삭제 테이블이 없다.<br>'
        '· MySQL 8.4 표기 (2026-12-03 DB 전환): 한글이 들어가는 문자 컬럼은 글자 수(바이트 ÷ 3, 올림, OC-249 A), 타입 칸의 <code>BIN</code>은 <code>utf8mb4_bin</code> 정렬(MY-5 A), 함수 인덱스는 <code>((식))</code>으로 적는다.<br>'
        '· NULL 칸: N = NOT NULL, Y = NULL 허용. 파기 대상 개인정보 컬럼은 NULL 허용이고 필수 여부는 애플리케이션이 검증한다 (선행 7).<br>'
        '· 코드 컬럼은 바로 아래 └ 행에 값 목록을 둔다. 코드 컬럼에는 코드 문자열을 저장한다. 값 행의 <b>관련 정보</b>는 그 값일 때 함께 채우거나 확인하는 컬럼이다 (회원 정의서와 같은 방식, <code>ord/related.py</code>, 2026-12-05).<br>'
        f'· <b>차수</b> 칸은 <b>확정</b> 칸과 따로다(차수 표시는 확정이 아님). 주문 1차 테이블 {len(PHASE)}개: ' + ', '.join(f'<code>{x}</code>' for x in PHASE) + ' (1차 범위 2026-11-28, 1차-9 B 2026-11-30). ' + _PP.NOTE_HTML + '. 1차 테이블 안에서 부모가 2차 이후인 FK 3개(주문 상품 상세·회원 주문 상세 <code>EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID</code>, 상태 이력 <code>AUTO_CONFIRM_BASIS_ORDER_RECORD_ID</code>)도 차수는 "1차"로 적는다. 컬럼과 CHECK는 1차에 만들고 FK 제약은 부모를 만드는 차수에 건다(1차-6 A, 2026-12-05 사용자 지시로 "(FK 2차)" 표시를 지움). 1차에 만들고 2차부터 쓰는 컬럼도 차수는 "1차"로 적는다(2026-12-05 사용자 지시, 전에는 "1차 생성 (2차 사용)", 결정 기록 원문의 옛 표시는 그대로). '
        '그 밖의 1차 테이블 안 컬럼 차수는 1차-4 A 기준으로 확정 검토 때 정하고, 지금은 테이블 차수로 표시했다.<br>'
        '· "테이블 간 조건" 행(주문, 주문 상세, 주문 부가 정보)은 DB CHECK가 아니다. 애플리케이션이 같은 트랜잭션에서 검사하고 매일 검증 배치가 어긋난 행을 찾는다 (OC-131 A).<br>'
        '· 정렬은 지시 규칙 8 (테이블 그룹은 남색 제목, 컬럼 그룹은 초록 줄). PK는 첫 컬럼, 공통 컬럼은 끝. 그룹 구성과 순서도 제안이다.</div>')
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
        ('설명', t['desc']), ('근거 결정', '주문 결정 ' + t['basis']),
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
        if vals: ds = (ds + ' ' if ds else '') + ('값 목록은 아래 행 (그룹 `' + REUSE[p] + '` 재사용).' if p in REUSE else 'JSON 안의 코드 값 목록은 아래 행.' if p in JSON_CODES else '값 목록은 아래 행.')
        on = (t['t'] in CONFIRMED_TABLES or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS)) and (t['t'], p) not in UNCONFIRMED_COLS
        cls = ' class="sys"' if kind == 's' else (' class="cf"' if '[확인' in ds + ck + en else '')
        secs += (f'<tr{cls}><td class="n">{i}-{k}</td><td class="p">{pn(p)}</td><td>{ln1(ko, en)}</td><td class="ty">{il(tyb(p, ty))}</td>'
                 f'<td class="n">{nl}</td><td class="p">{il(df)}</td><td class="wr">{il(ck)}</td><td>{il(ds)}</td>' + ckcell((on2(t['t'], on) or c1(t['t'], cphase(t['t'], p) if kind == 'b' else tphase(t['t']))) and (t['t'], p) not in P1_UNCONFIRMED_COLS) + phcell(cphase(t['t'], p) if kind == 'b' else tphase(t['t'])) + '<td class="memo"></td></tr>')
        for vi, v in enumerate(vals, 1):
            _c = 'cv' + (' first' if vi == 1 else '') + (' last' if vi == len(vals) else '')
            secs += (f'<tr class="{_c}"><td class="n">{i}-{k}-{vi}</td><td class="p">└ {pn(v[0])}</td><td>{ln1(v[1], v[2])}</td>'
                     f'<td colspan="5">정렬 {v[4]}' + (f' · {il(v[3])}' if v[3] else '') + _RA.box(il, _RA.items(_REL, _NUMG, t['t'], p, v[0])) + '</td>' + ckcell((on2(t['t'], on and (t['t'], p, v[0]) not in UNCONFIRMED_VALS) or c1(t['t'], PHASE_VAL.get((t['t'], p, v[0]), cphase(t['t'], p)))) and (t['t'], p, v[0]) not in P1_UNCONFIRMED_VALS and (t['t'], p) not in P1_UNCONFIRMED_COLS) + phcell(PHASE_VAL.get((t['t'], p, v[0]), cphase(t['t'], p))) + f'<td class="memo"><span class="ty">{code_id(p, v[0])}</span></td></tr>')
    secs += '</table>'
    if t['idx'] or t['check']:
        secs += '<h3>인덱스·제약 (제안)</h3><table><tr><th>No</th><th>내용</th><th>확정</th><th>차수</th><th>메모</th></tr>'
        for k, x in enumerate(t['idx'] + [f'CK (테이블 수준): {c}' for c in t['check']], 1):
            secs += f'<tr{" class=cf" if "[확인" in x else ""}><td class="n">{i}-X{k}</td><td>{il(x)}</td>' + ckcell((on2(t['t'], t['t'] in CONFIRMED_TABLES) or c1(t['t'], tphase(t['t']))) and not any(m in x for m in P1_UNCONFIRMED_X)) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>'
        secs += '</table>'
toc += f'</table><p><b>합계: 업무 컬럼 {tot_b} + 공통 컬럼 {tot_s} = {tot_b+tot_s}개</b></p>'
conf = '<h2 class="t">확인이 필요한 사항 (결정 필요)</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>대상</th><th>확정</th><th>메모</th></tr>'
for k, (a, b, c) in enumerate(CONFIRM, 1):
    conf += f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td><td>{il(c)}</td><td class="ck">{BOX}</td><td class="memo"></td></tr>'
conf += '</table>'
body = ('<h1>주문 도메인 컬럼 정의서 (제안)</h1>'
        f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-25 · 주문 도메인 결정 1-1~10-11, 컬럼 검토 OC-1~OC-381 기준 · 테이블 {len(T)}개 · 컬럼 {tot_b+tot_s}개 (업무 {tot_b} + 공통 {tot_s}) · 테이블 이름과 컬럼 모두 제안</div>'
        + NOTE + toc + conf + secs)
open(os.path.join(OUT, 'columns.html'), 'w').write(page('주문 도메인 컬럼 정의서', '<div class="colspec">' + body + '</div>'))
print(len(T), tot_b, tot_s, tot_b + tot_s)
