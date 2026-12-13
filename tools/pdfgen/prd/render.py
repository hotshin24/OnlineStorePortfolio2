# 상품 도메인 테이블 이름·컬럼 정의서 HTML. cmm.py가 같은 폴더에 만든 code_ids_prd.json을 읽는다.
# 사용: python3 render.py <출력폴더>
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import CATEGORY_SEED, PHASE, PHASE_COL, PHASE_COL_BASIS, PHASE_VAL
from data import T, CODES, CONFIRM, TS, TABLE_GROUPS, REUSE, JSON_CODES, CONFIRMED_GROUPS, CONFIRMED_TABLES, UNCONFIRMED_COLS, UNCONFIRMED_VALS, UNCONFIRMED_X, P1_UNCONFIRMED_COLS, P1_UNCONFIRMED_X, P1_UNCONFIRMED_TABLES
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
from mysql import check_tables as _mysql_check; _mysql_check('상품', T, sys.stderr)  # MySQL에서 만들 수 없는 설계를 경고로 찍는다 (2026-12-04 도구-1 A)
from mysql import binary_collation as _bin  # MY-5 A: 정확 비교 문자 컬럼은 utf8mb4_bin (타입 칸에 BIN)
def tyb(p, ty): return ty + ' BIN' if _bin(p, ty) else ty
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
_IDS = json.load(open(os.path.join(OUT, 'code_ids_prd.json'), encoding='utf-8'))
def code_id(col, code): return _IDS['groups'][_IDS['col_group'][JSON_CODES.get(col, col)]]['codes'][code]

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
CSS += ('\n.pw { position:relative; } .ps { position:absolute; left:0; top:0; white-space:nowrap; font-size:2px; line-height:1; color:rgba(255,255,255,0.01); }')
def page(title, body): return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS}</style></head><body>{body}</body></html>'
BOX = '☐'
ON = '☑'
CAT_LEVEL = {'LARGE_CATEGORY_CD': 1, 'MIDDLE_CATEGORY_CD': 2, 'SMALL_CATEGORY_CD': 3}
def cat_vals(col):  # 관리 분류 기준 데이터를 코드 컬럼 아래 값 행으로: (코드, 한글, 영문, 설명, 정렬, 'seed')
    _cv = lambda c, v: next((x[1] for x in CODES[c] if x[0] == v), v)
    _nm = {(r['LARGE_CATEGORY_CD'], r.get('MIDDLE_CATEGORY_CD')): r['CATEGORY_NM'] for r in CATEGORY_SEED if r['CATEGORY_LEVEL_VAL'] < 3}
    out = []
    for r in CATEGORY_SEED:
        if r['CATEGORY_LEVEL_VAL'] != CAT_LEVEL[col]: continue
        lv, l, m = r['CATEGORY_LEVEL_VAL'], r['LARGE_CATEGORY_CD'], r.get('MIDDLE_CATEGORY_CD')
        if lv == 1: d = ''
        elif lv == 2: d = f'상위 `{l}` {_nm[(l, None)]} · 품번 약어 `{r["STYLE_NO_ITEM_CD"]}`'
        else: d = (f'상위 `{l}` > `{m}` {_nm[(l, m)]} · 고시 품목군 {_cv("ITEM_NOTICE_GROUP_CD", r["ITEM_NOTICE_GROUP_CD"])}'
                   f' · 사이즈 체계 {_cv("SIZE_SYSTEM_CD", r["SIZE_SYSTEM_CD"])}')
        out.append((r[col], r['CATEGORY_NM'], r['CATEGORY_ENGLISH_NM'], d, r['SORT_SN'], 'seed'))
    return out
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 2026-12-13)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
assert len(PHASE) == 16  # 1차 범위 상품 11 + PC-93 A 콘텐츠 1 + PC-108 A 세트 구성 1 + PC-120 A 가격 종료 변경 1 + PC-294 A 판매 상세 1 + PC-334 A 판매 일 집계 1
def phshow(p): return '1차' if p.startswith('1차') else p  # PC-318 A: 차수 칸은 1차·2차만 (자세한 차수는 `PHASE_COL`, 테이블 머리 차수 줄)
def phcell(p): return f'<td class="ph{" p1" if p.startswith("1차") else ""}">{phshow(p)}</td>'
def vphase(t, c, v): return PHASE_VAL.get((t, c, v), cphase(t, c))  # PC-312 A
def _use(t, c): return re.search(r'(\d차) 사용', PHASE_COL[(t, c)]).group(1)  # 차수-8 A
def tphase_line(t):  # 테이블 머리 차수 줄 (PC-318 A)
    l2 = [c for (tt, c) in PHASE_COL if tt == t]
    vv = [f'{c} = {v}' for (tt, c, v) in PHASE_VAL if tt == t]
    by = {}
    for c in l2: by.setdefault(re.search(r'(\d차) 사용', PHASE_COL[(t, c)]).group(1), []).append(c)  # 차수-8 A: 사용 차수별
    return tphase(t) + ''.join(f' · 1차 생성 · {m} 사용 {len(cs)}개 (' + ', '.join(f'`{c}`' for c in cs) + ')' for m, cs in sorted(by.items())) + (' · 2차부터 쓰는 값: ' + ', '.join(f'`{x}`' for x in vv) if vv else '')
# 1차 확정 (2026-12-05 사용자 지시 "상품 컬럼정의서 확정 1차 체크, 2차에 체크되어 있는건 빈칸으로 변경"): 1차 테이블에서 차수가 1차인 행(컬럼·공통 컬럼·코드 값·인덱스·제약)을 체크한다.
# `UNCONFIRMED_COLS`·`UNCONFIRMED_VALS`·`UNCONFIRMED_X`도 다시 체크된다(주문 `ord/render.py`의 `P1_CONFIRMED`와 같은 기준). 테이블 이름 행은 그대로(이름은 후보). 끄려면 False
P1_CONFIRMED = True
def c1(t, ph): return P1_CONFIRMED and PHASE.get(t, '2차') == '1차' and ph.startswith('1차') and t not in P1_UNCONFIRMED_TABLES
# 2차 테이블의 확정 체크는 비운다(같은 지시). data.py의 CONFIRMED_TABLES·CONFIRMED_GROUPS 기록은 그대로 두고 정의서 표시만 비운다. 끄려면 False
P2_BLANK = True
def on2(t, on): return on and not (P2_BLANK and PHASE.get(t, '2차') != '1차')
def ckcell(on): return f'<td class="ck on">{ON}</td>' if on else f'<td class="ck">{BOX}</td>'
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
def full_cols(t):
    return [(x, 'b') for x in t['cols']] + [(x, 's') for x in SYS] + ([(x, 's') for x in DEL] if t['ldel'] else [])
CMN = '공통 컬럼 (규칙 1, 8-A: 시스템 → 논리 삭제)'
nprd = sum(1 for t in T if t['t'].startswith('PRD_'))
nmbr = len(T) - nprd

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
             f'<td>{il(t["desc"])}<br><span class="en">근거: 상품 결정 {il(t["basis"])}</span></td><td class="n">{len(t["cols"])}</td><td class="n">{len(full_cols(t)) - len(t["cols"])}</td><td class="n">{len(full_cols(t))}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
    srows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
              f'<td class="n">{len(t["cols"])}</td><td class="n">{len(full_cols(t)) - len(t["cols"])}</td><td class="n">{len(full_cols(t))}</td>' + ckcell(t['t'] in CONFIRMED_TABLES) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
total = sum(len(full_cols(t)) for t in T)
totb = sum(len(t["cols"]) for t in T)
longest = sorted(T, key=lambda t: -len(t['t']))[:2]
body = ('<h1>상품 도메인 테이블 이름 (검토용)</h1>'
        + srows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>'
        + '<h2 class="t">테이블 상세</h2>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-24 · 상품 도메인 결정 1~53, 컬럼 검토 G-1·M-1~M-13·PC-1~PC-357, 법률 검토 L13~L18 기준 · 물리명, 논리명, 설명 모두 후보 (확인 칸으로 검토)</div>'
        f'<div class="box">상품 도메인 결정 1~53에서 나온 테이블 {len(T)}개다 (<code>PRD_</code> {nprd}개, 회원 도메인에 둘 <code>MBR_</code> {nmbr}개). '
        '회원 도메인과 달리 물리명도 아직 확정하지 않았다. 확정한 행은 <b>확정</b> 칸에 표시하고, 고칠 이름이나 내용은 메모 칸에 적는다. '
        f'<b>차수</b> 칸은 확정 칸과 따로다(차수 표시는 확정이 아님). 1차 테이블 {len(PHASE)}개는 코드로 처음 구현할 범위이고(1차 범위, 2026-11-28), ' + _PP.NOTE_HTML + '.</div>'
        + rows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>')
body += ('<h2>공통 사항</h2><ul>'
         f'<li>모든 이름은 64자 이내 (MySQL, MY-6 A). 가장 긴 테이블 이름은 ' + ', '.join(f'<code>{t["t"]}</code>({len(t["t"])}자)' for t in longest) + '.</li>'
         '<li>대리 PK는 <code>AUTO_INCREMENT</code> (MY-1 A). 복합 PK 테이블(스타일 사용 원단, 세트 구성, 연관 상품, 일별 판매 집계, 회원 재입고 알림)과 스타일 PK를 공유하는 상세 콘텐츠는 <code>AUTO_INCREMENT</code> 없음. 검색 색인 아웃박스는 파티션 키를 넣은 복합 PK (이벤트 ID, 생성 일시)다 (PC-116 A).</li>'
         '<li>2026-11-24 컬럼 검토(G-1, M-1~M-13)로 28개에서 16개로 줄였고, 법률 검토 L18 C로 기능성 표시 테이블을 더해 17개다. 혼용률·세탁 기호·실측·태그는 JSON 컬럼, 안전 인증·구매 수량 제한은 스타일 컬럼으로 합쳤고, 검수 결과는 <code>SYS_STATUS_HIST</code>, 검색 동의어는 검색 엔진, 비판매 품목은 재고·창고 도메인으로 옮겼으며, 품번 채번 테이블과 사이즈 추천 결과 테이블은 두지 않는다(품번 재사용은 <code>SYS_RESERVED_KEY</code>로 막음, PC-122 A). 그 뒤 상세 콘텐츠(PC-93 A), 세트 구성(PC-105 A), 가격 종료 변경(PC-120 A) 등을 더해 지금은 ' + str(len(T)) + '개다. 기록은 <code>상품_컬럼검토_결정.pdf</code>.</li>'
         '<li>파티션은 검색 색인 아웃박스 하나만 둔다 (월 단위 <code>RANGE COLUMNS</code>, Event Scheduler가 3개월 앞서 추가, <code>MAXVALUE</code> 안전 파티션, PC-116 A). MySQL 파티션 테이블은 FK를 걸 수 없어 표시 내용 이력(PC-114 B)과 일별 판매 집계(PC-115 B)는 파티션을 없애고 FK를 지킨다 (MY-7 A).</li>'
         '<li>관리 분류(상품 결정 4), 브랜드(20), 시즌(10), 컬러(21), 원단(24)은 스타일이 1:N으로 참조하는 내부 기준 정보라 테이블로 둔다 (컬러·시즌은 컬럼 검토 M-10 A, M-11 A로 유지).</li>'
         '<li><code>MBR_RESTOCK_NOTIFICATION_REQUEST</code>는 상품 결정 36-1에서 회원 도메인에 두기로 했다. 회원 테이블 이름 문서·컬럼정의서·ERD·정책명세에는 보완 지시가 있을 때 반영한다.</li>'
         '<li>표 순서는 지시 규칙 8: 테이블을 관련 그룹으로 모으고, 그룹 안은 중요도 순. 그룹 순서는 스타일·상세 콘텐츠만 중요도 순(8-C A, PC-100 A)이고 나머지는 업무 흐름 순이다(각 테이블 확정 검토 때 재정렬). 그룹 구성은 제안. DDL 생성 순서는 FK 순서로 따로 정한다 (8-D).</li></ul>')
open(os.path.join(OUT, 'names.html'), 'w').write(page('상품 도메인 테이블 이름', body))

# ---------------- 2. 컬럼 정의서
NOTE = ('<div class="box"><b>검토 방법</b><br>'
        '· 테이블 이름과 모든 컬럼은 <b>제안</b>이다. 확정한 컬럼은 <b>확정</b> 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 1차 테이블의 1차 행(컬럼·공통 컬럼·코드 값·인덱스·제약)은 모두 확정이고 2차 행은 비워 두었다(2026-12-05 사용자 지시, 테이블 이름과 확인 사항은 비움). 코드 값 행의 메모 칸에는 공통코드 <code>CODE_ID</code> 값을 미리 적어 두었다 (<code>공통코드_SYS_CODE_상품도메인.pdf</code>, 회원 그룹 재사용 값은 회원 문서의 ID).<br>'
        '· 노란 행: 확인이 필요한 컬럼 (설명에 빨간 표시).<br>'
        '· 회색 행: 공통 컬럼 (시스템 6개, 논리 삭제 3개). 선행 결정으로 정해져 있다. 상품 도메인에는 행 단위로 파기하는 개인정보가 없어 개인정보 보유 4개 컬럼은 없다.<br>'
        '· MySQL 8.4 표기 (2026-12-03 DB 전환): 한글이 들어가는 문자 컬럼은 글자 수(바이트 ÷ 3, 올림, PC-110 A), 타입 칸의 <code>BIN</code>은 <code>utf8mb4_bin</code> 정렬(MY-5 A), NULL이 들어가는 복합 UK는 <code>COALESCE</code> 함수 UK다(PC-112 A, PC-113 A).<br>'
        '· NULL 칸: N = NOT NULL, Y = NULL 허용. 판매 등록 전에 채우면 되는 컬럼은 NULL 허용으로 두고 단계 전환 때 애플리케이션이 검증한다.<br>'
        '· 코드 컬럼은 바로 아래 └ 행에 값 목록을 둔다. 코드 컬럼에는 코드 문자열을 저장한다 (코드 저장 방식 A, 2026-11-22).<br>'
        f'· <b>차수</b> 칸은 <b>확정</b> 칸과 따로다(차수 표시는 확정이 아님). 상품 1차 테이블 {len(PHASE)}개: ' + ', '.join(f'<code>{x}</code>' for x in PHASE) + ' (1차 범위, 2026-11-28). ' + _PP.NOTE_HTML + 
        '. 1차 테이블 안에서 나중 차수부터 쓰는 컬럼 ' + str(len(PHASE_COL)) + '개(2차 ' + str(sum(1 for v in PHASE_COL.values() if '2차 사용' in v)) + ', 3차 ' + str(sum(1 for v in PHASE_COL.values() if '3차 사용' in v)) + ', 4차 ' + str(sum(1 for v in PHASE_COL.values() if '4차 사용' in v)) + 
        ', 차수-8 A)는 1차-4 A 기준으로 PC-310~PC-317(모두 A)에서 정했다: 1차에 만들고(NOT NULL·기본값·CHECK도 1차, 확정 체크 유지) 1차 흐름은 채우거나 읽지 않는다(회원 C-121 A, 재고와 같은 방식). 차수 칸에는 "1차"만 보이고 테이블 정보의 차수 줄과 설명 끝 "(2차부터 사용, PC-n A)"로 구분한다(PC-318 A). 임직원 전용 구매 대상 값 <code>EMPLOYEE</code>는 값과 CHECK를 1차에 두고 2차부터 쓰며 확정 칸을 비운다(PC-312 A).<br>'
        '· 정렬은 지시 규칙 8 (테이블 그룹은 남색 제목, 컬럼 그룹은 초록 줄, 그룹 안은 중요도 순, 그룹 순서는 스타일·상세 콘텐츠만 중요도 순(PC-100 A)이고 나머지는 업무 흐름 순). PK는 첫 컬럼, 공통 컬럼은 끝. 그룹 구성과 순서도 제안이다.</div>')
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
        ('설명', t['desc']), ('근거 결정', '상품 결정 ' + t['basis']),
        ('PK', t['pk']), ('삭제 방식', t['delete']), ('파티션', t['part']), ('보유 기간', t['keep']), ('차수', tphase_line(t['t']))]) + '</table>'
    secs += ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:15%"><col style="width:15%"><col style="width:8%"><col style="width:3%"><col style="width:4.5%"><col style="width:7.5%"><col style="width:31%"><col style="width:3%"><col style="width:3.5%"><col style="width:5.5%"></colgroup>'
             '<tr><th>No</th><th>물리명</th><th>논리명</th><th>타입</th><th>NULL</th><th>기본값</th><th>제약</th><th>설명</th><th>확정</th><th>차수</th><th>메모</th></tr>')
    prev = None
    for k, ((p, ko, en, ty, nl, df, ck, ds), kind) in enumerate(fc, 1):
        g = t['grp_of'][p] if kind == 'b' else CMN
        if g != prev:
            secs += f'<tr class="grp"><td colspan="11">{il(g)}</td></tr>'; prev = g
        vals = CODES.get(p, []) if '값 목록' in ck else CODES.get(JSON_CODES.get(p), [])
        if t['t'] == 'PRD_CATEGORY' and p in CAT_LEVEL: vals = cat_vals(p)  # 마스터 행 값 (PC-87 A, 표시 위치 PC-92 A)
        if vals: ds = (ds + ' ' if ds else '') + ('값 목록은 아래 행 (회원 도메인 그룹 `' + REUSE[p] + '` 재사용).' if p in REUSE else 'JSON 안의 코드 값 목록은 아래 행.' if p in JSON_CODES else '값 목록은 아래 행.')
        on = (t['t'] in CONFIRMED_TABLES or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS)) and (t['t'], p) not in UNCONFIRMED_COLS  # 확정 그룹에 나중에 더한 컬럼, 확정 뒤 뜻이 바뀐 컬럼은 비움 (PC-95 B, PC-120 A·PC-123 A)
        if kind == 'b' and (t['t'], p) in PHASE_COL_BASIS: ds = (ds + ' ' if ds else '') + f'({_use(t["t"], p)}부터 사용, {PHASE_COL_BASIS[(t["t"], p)]}, 차수-8 A)'
        cls = ' class="sys"' if kind == 's' else (' class="cf"' if '[확인' in ds + ck + en else '')
        secs += (f'<tr{cls}><td class="n">{i}-{k}</td><td class="p">{pn(p)}</td><td>{ln1(ko, en)}</td><td class="ty">{il(tyb(p, ty))}</td>'
                 f'<td class="n">{nl}</td><td class="p">{il(df)}</td><td class="wr">{il(ck)}</td><td>{il(ds)}</td>' + ckcell(on2(t['t'], on) or (c1(t['t'], cphase(t['t'], p) if kind == 'b' else tphase(t['t'])) and (t['t'], p) not in P1_UNCONFIRMED_COLS)) + phcell(cphase(t['t'], p) if kind == 'b' else tphase(t['t'])) + '<td class="memo"></td></tr>')
        for vi, v in enumerate(vals, 1):
            _c = 'cv' + (' first' if vi == 1 else '') + (' last' if vi == len(vals) else '')
            secs += (f'<tr class="{_c}"><td class="n">{i}-{k}-{vi}</td><td class="p">└ {pn(v[0])}</td><td>{ln1(v[1], v[2])}</td>'
                     f'<td colspan="5">정렬 {v[4]}' + (f' · {il(v[3])}' if v[3] else '') + '</td>' + ckcell(on2(t['t'], on and (t['t'], p, v[0]) not in UNCONFIRMED_VALS and (t['t'], p, v[0]) not in PHASE_VAL) or c1(t['t'], vphase(t['t'], p, v[0]))) + phcell(vphase(t['t'], p, v[0])) + f'<td class="memo">' + ('' if len(v) > 5 else f'<span class="ty">{code_id(p, v[0])}</span>') + '</td></tr>')
    secs += '</table>'
    if t['idx'] or t['check']:
        secs += '<h3>인덱스·제약 (제안)</h3><table><tr><th>No</th><th>내용</th><th>확정</th><th>차수</th><th>메모</th></tr>'
        for k, x in enumerate(t['idx'] + [f'CK (테이블 수준): {c}' for c in t['check']], 1):
            secs += f'<tr{" class=cf" if "[확인" in x else ""}><td class="n">{i}-X{k}</td><td>{il(x)}</td>' + ckcell(on2(t['t'], t['t'] in CONFIRMED_TABLES and not any(m in x for m in UNCONFIRMED_X)) or (c1(t['t'], tphase(t['t'])) and not any(m in x for m in P1_UNCONFIRMED_X))) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>'
        secs += '</table>'
toc += f'</table><p><b>합계: 업무 컬럼 {tot_b} + 공통 컬럼 {tot_s} = {tot_b+tot_s}개</b></p>'
conf = '<h2 class="t">확인이 필요한 사항 (결정 필요)</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>대상</th><th>확정</th><th>메모</th></tr>'
for k, (a, b, c) in enumerate(CONFIRM, 1):
    conf += f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td><td>{il(c)}</td><td class="ck">{BOX}</td><td class="memo"></td></tr>'
conf += '</table>'
body = ('<h1>상품 도메인 컬럼 정의서 (제안)</h1>'
        f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-24 · 상품 도메인 결정 1~53, 컬럼 검토 G-1·M-1~M-13·PC-1~PC-357, 법률 검토 L13~L18 기준 · 테이블 {len(T)}개 · 컬럼 {tot_b+tot_s}개 (업무 {tot_b} + 공통 {tot_s}) · 테이블 이름과 컬럼 모두 제안</div>'
        + NOTE + toc + conf + secs)
open(os.path.join(OUT, 'columns.html'), 'w').write(page('상품 도메인 컬럼 정의서', '<div class="colspec">' + body + '</div>'))
print(len(T), tot_b, tot_s, tot_b + tot_s)
