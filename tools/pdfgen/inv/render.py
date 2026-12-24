# 재고 도메인 테이블 이름·컬럼 정의서 HTML (dlv/render.py에서 가져옴). 공통코드 CODE_ID는 아직 매기지 않는다.
# 사용: python3 render.py <출력폴더> [--phase1]  (--phase1: 1차 테이블만 담은 판, 제목 뒤에 "1차")
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import UNCONFIRMED_COLS, UNCONFIRMED_X, UNCONFIRMED_VALS, P1_UNCONFIRMED_COLS
from data import T, CODES, CONFIRM, TS, TABLE_GROUPS, REUSE, REUSE_NO_ROWS, SAME_NAME_FOLD, CONFIRMED_GROUPS, CONFIRMED_TABLES, EXTERNAL_SOURCED as PG_SOURCED, POLICY, NAME_CONFIRMED, PHASE, PHASE_COL, PHASE_ORDER, PHASE_Q, CODE_PHASE
JSON_CODES = {}
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from decision import C as _DC
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
from mysql import check_tables as _mysql_check; _mysql_check('재고', T, sys.stderr)  # MySQL에서 만들 수 없는 설계를 경고로 찍는다 (2026-12-04 도구-1 A)
from mysql import binary_collation as _bin  # MY-5 A: 정확 비교 문자 컬럼은 utf8mb4_bin (타입 칸에 BIN)
def tyb(p, ty, tn=None): return ty + ' BIN' if _bin(p, ty, tn) else ty  # tn: 테이블 (정렬 보존 예외는 테이블·컬럼 짝)
NT = sum(1 for c in _DC if c[0].startswith('T-'))
NAX = len(_DC) - NT - sum(1 for c in _DC if c[0].startswith('IC-'))
NIC = sum(1 for c in _DC if c[0].startswith('IC-'))
OUT = sys.argv[1]
P1 = '--phase1' in sys.argv[2:]
SUF = ' 1차' if P1 else ''
_by = {t['t']: t for t in T}
_order = [n for g, ns in TABLE_GROUPS for n in ns]
assert sorted(_order) == sorted(_by), set(_by) ^ set(_order)
T[:] = [_by[n] for n in _order]
NUM = {t['t']: k for k, t in enumerate(T, 1)}  # 테이블 번호와 그룹 번호는 1차 판에서도 전체판과 같다
GNO = {g: k for k, (g, ns) in enumerate(TABLE_GROUPS, 1)}
if P1:  # 1차 테이블만 (1차 범위, 2026-11-28 사용자 결정)
    T[:] = [t for t in T if PHASE.get(t['t']) == '1차']
    TABLE_GROUPS = [(g, [n for n in ns if PHASE.get(n) == '1차']) for g, ns in TABLE_GROUPS]
    TABLE_GROUPS = [(g, ns) for g, ns in TABLE_GROUPS if ns]
TGRP = {n: g for g, ns in TABLE_GROUPS for n in ns}
GFIRST = {ns[0] for g, ns in TABLE_GROUPS}
for t in T:
    t['grp_of'] = {c[0]: g for g, cs in t['cols'] for c in cs}
    t['cols'] = [c for g, cs in t['cols'] for c in cs]
    assert len({c[0] for c in t['cols']}) == len(t['cols']), t['t']
    for c in t['cols']:
        assert len(c) == 8, (t['t'], c[0])
        assert len(c[0]) <= 64  # MY-6 A
_pgm = PG_SOURCED - {(t['t'], c[0]) for t in T for c in t['cols']}
assert not _pgm, _pgm
missing = [(t['t'], c[0]) for t in T for c in t['cols'] if '값 목록' in c[6] and c[0] not in CODES]
assert not missing, missing
# SYS_CODE 가상 CODE_ID (2026-12-05 IC-489~IC-492 답 "a, a, b, a"): inv/cmm.py가 정의서 출력 폴더에 먼저 만든 code_ids_inv.json을 읽는다
_IDS = json.load(open(os.path.join(OUT, 'code_ids_inv.json'), encoding='utf-8'))['col_codes']
assert set(_IDS) == set(CODES), set(_IDS) ^ set(CODES)
def code_id(col, code): return str(_IDS[col][code])

RV_CSS = 'tr.rv td{background:#fff4d6;font-size:8pt;border-top:1px solid #d9a521;border-bottom:2px solid #d9a521;color:#5a4300} tr.rv td:first-child{border-left:4px solid #d9a521} tr.rv td.p{padding-left:14px;font-weight:700}'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'ord', 'style.css'), encoding='utf-8').read()
CSS += '\ntd.ph{text-align:center;font-size:7pt;color:#777}td.ph.p1{color:#0b5;font-weight:700}td.ph.pq{color:#c60;font-weight:700}\n'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s).replace('\n', '<br>')  # 설명 첫 줄 굵게 (2026-12-02 사용자 지시)
    return re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
def ln1(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p):  # 물리명·코드 값: 보이는 글자는 _ 뒤에서 줄을 바꾸고, 줄바꿈 없는 투명 사본을 겹쳐 PDF 검색이 되게 한다 (2026-12-03, 다른 5개 도메인과 같음)
    e = html.escape(p)
    if '_' not in p: return e
    return f'<span class="pw"><span class="ps">{e}</span>' + e.replace('_', '_<wbr>') + '</span>'
CSS += ('\n.pw { position:relative; } .ps { position:absolute; left:0; top:0; white-space:nowrap; font-size:2px; line-height:1; color:rgba(255,255,255,0.01); }')
def page(title, body): return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS}{RV_CSS}</style></head><body>{body}</body></html>'
BOX = '☐'
ON = '☑'
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 2026-12-13)
import confirm_mark as _CM  # 확인 사항 표: 닫힌 항목은 확정 칸 체크 (2026-12-20)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
# 차수 칸은 1차·2차만 적는다 (2026-12-05 사용자 지시 "차수 표기에 1차, 2차만 표기하고 ()들어간건 삭제해").
# 단일 출처의 자세한 차수(1차 생성 (2차 사용), FK 2차, 코드 값의 "1차 (창고 이동만)" 등)는 그대로 두고 확정·FK 판단에 쓴다. 자리만 남긴 값은 2차로 적는다.
def phshow(p): return p if p == '확인' else '1차' if p.startswith('1차') else p[:2] if p[:2] in _PP.LATER else '2차'  # 2026-12-13 차수-1 B: 1·2·3·4차 (자리만 남긴 값은 2차)
def phcell(p): return f'<td class="ph{" p1" if p.startswith("1차") else " pq" if p == "확인" else ""}">{phshow(p)}</td>'
for _k in PHASE_COL: assert any(t['t'] == _k[0] and any(c[0] == _k[1] for c in t['cols']) for t in T), _k
for _k in PHASE_Q: assert any(a == _k for a, b, c in CONFIRM), _k
def xphase(t, x, c2):
    # 1차-6 A: FK 제약만 뒤 차수. 그 컬럼의 FK 인덱스 행은 '1차 (FK 2차)', CHECK는 1차에 만든다
    if tphase(t) == '1차' and x.startswith('IX') and any(c in x for c in c2): return '1차 (FK 2차)'
    return tphase(t)
def ckcell(on): return f'<td class="ck on">{ON}</td>' if on else f'<td class="ck">{BOX}</td>'
# 1차 확정 (2026-12-05 사용자 지시 "재고 1차 확정 체크해. 2차인데 체크되어 있는건 빈칸으로.."): 1차 테이블에서 차수가 1차인 행(컬럼·공통 컬럼·코드 값·인덱스·제약,
# 1차에 만들고 2차부터 쓰는 컬럼·부모가 2차인 FK·1차에 일부 경우만 쓰는 코드 값, UNCONFIRMED_* 포함)은 체크하고, 차수가 2차인 행(2차 테이블 전체, 2차 값, 자리만 남긴 값)은 확정 테이블·그룹이어도 비운다.
# 테이블 이름 행은 전에 사용자가 확정한 이름(NAME_CONFIRMED) 중 1차 테이블만 체크하고 나머지 이름은 후보라 비운다. 확인 사항 행은 비운다. 끄려면 False
P1_CONFIRMED = True
def cf(on, t, ph): return (tphase(t) == '1차' and ph.startswith('1차')) if P1_CONFIRMED else on
# 1차 판은 2차 테이블을 빼므로 확정 목록 검사는 전체 테이블(_by) 기준 (1차-9 B로 확정한 안전 재고 변경 이력·월 마감이 2차가 됨)
for _t, _g in CONFIRMED_GROUPS: assert _t not in {t['t'] for t in T} or any(t['t'] == _t and _g in t['grp_of'].values() for t in T), (_t, _g)
assert CONFIRMED_TABLES <= set(_by)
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
PII = []  # 재고에는 개인정보 보유 테이블이 없다
def full_cols(t):
    return [(x, 'b') for x in t['cols']] + ([(x, 's') for x in PII] if t['pii'] else []) + [(x, 's') for x in SYS] + ([(x, 's') for x in DEL] if t['ldel'] else [])
CMN = '공통 컬럼 (규칙 1, 8-A: 개인정보 보유 → 시스템 → 논리 삭제)'
# ---------------- 1. 테이블 이름 (후보)
rows = ''
# 2026-12-02 사용자 지시: 앞장은 설명 없이 No, 물리명, 논리명, 업무·공통 컬럼, 컬럼 합계, 확정, 차수, 메모만. 설명·근거는 뒤쪽 상세, 안내 상자·공통 사항은 맨 뒤
NHEAD = ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:24%"><col style="width:33%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:4%"><col style="width:4%"><col style="width:10%"></colgroup>'
         '<tr><th>No</th><th>물리명</th><th>논리명 (제안)</th><th>업무 컬럼</th><th>공통 컬럼</th><th>컬럼 합계</th><th>확정</th><th>차수</th><th>메모</th></tr>')
DHEAD = ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:22%"><col style="width:24%"><col style="width:50%"></colgroup>'
         '<tr><th>No</th><th>물리명</th><th>논리명 (제안)</th><th>설명 (제안)</th></tr>')
drows = ''
for _k, t in enumerate(T, 1):
    i = NUM[t['t']]
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        rows += ('</table>' if _k > 1 else '') + f'<h2 class="g">{GNO[g]}. {g}</h2>' + NHEAD
        drows += ('</table>' if _k > 1 else '') + f'<h3>{GNO[g]}. {g}</h3>' + DHEAD
    rows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{ln1(t["ko"], t["en"])}</td>'
             f'<td class="n">{len(t["cols"])}</td><td class="n">{len(full_cols(t)) - len(t["cols"])}</td><td class="n">{len(full_cols(t))}</td>' + ckcell(t['t'] in NAME_CONFIRMED and (not P1_CONFIRMED or tphase(t['t']) == '1차')) + phcell(tphase(t['t'])) + '<td class="memo"></td></tr>')
    drows += (f'<tr><td class="n">{i}</td><td class="p">{pn(t["t"])}</td><td>{il(t["ko"])}</td>'
              f'<td>{il(t["desc"])}<br><span class="en">근거: 재고 결정 {il(t["basis"])}</span></td></tr>')
_KO = {t['t']: t['ko'].split(' (')[0] for t in T}
PBOX = ('<div class="box"><b>1차 범위 (2026-11-28 사용자 결정)</b><br>'
        '· 코드로 처음 구현할 범위부터 확정한다. 재고 1차 테이블: ' + ', '.join(f'{_KO[x]}' for x in PHASE if PHASE[x] == '1차') + ' (안전 재고 변경 이력과 월 마감은 1차-5 A로 더했다가 2026-11-30 1차-9 B로 2차로 옮김. 1차에는 안전 재고를 새 행 값 그대로 두고 바꾸지 않으며, 업무 일자의 마감 검사도 하지 않는다).<br>'
        '· 1차에 먼저 결정할 순서: 현재고(확정) → ' + ' → '.join(f'{_KO[x]}' + ('(확정)' if x in CONFIRMED_TABLES else '') for x in PHASE_ORDER) + '. 나머지 테이블은 2차(안전 재고 변경 이력, 월 마감, 보류, 스냅샷, 사은품)와 4차(운영자재)다(차수 계획표, 차수-6 A).<br>'
        '· 1차는 창고 2곳(출고 센터, 보관 센터)과 기초 재고로 시작한다. 입고 예정·재고 예외·대사 실행은 창고 이동(이동 입고 예정, 대사 ⑥, 이동 중 분실)을 위해 1차로 옮겼고 생산 입고는 4차다(1차-2 A·1차-9 B를 IC-363 재확인 A로 바꿈, 차수-2 A). 1차에는 WMS가 없어 INV·WMS 대사는 4차다(차수-7 A). 창고·로케이션 마스터(`SCM_WAREHOUSE`, `SCM_WAREHOUSE_LOCATION`)도 1차지만 창고 도메인 테이블이라 창고 정의서(공급·정산 묶음)에서 정의한다(IC-381 A).'
        ' 고객 취소·반품은 2차(1차-1 A, 1차 청약철회 경로는 주문 OC-370·OC-371)다. 차수 칸은 차수만 적고 괄호 설명은 쓰지 않는다(2026-12-05 사용자 지시). ' + _PP.NOTE_HTML + '. 1차 테이블 안에서 부모가 2차 테이블인 FK 컬럼 ' + str(sum(1 for v in PHASE_COL.values() if 'FK ' in v)) + '개와 그 FK 인덱스 행도 "1차"로 적는다: 컬럼·CHECK·인덱스는 1차에 만들고 FK 제약은 부모를 만드는 차수에 건다(1차-6 A, 차수-8 A, 테이블 머리 "FK 제약만 나중 차수" 줄에 컬럼 이름과 차수).'
        ' 나중 차수 사유만 채우는 컬럼 ' + str(sum(1 for v in PHASE_COL.values() if '차 사용' in v)) + '개도 1차에 만들고 그 기능의 차수(2차 또는 4차)부터 쓰므로 "1차"로 적는다(IC-121 A, 차수-8 A, 테이블 머리 "1차 생성 · 나중 차수 사용" 줄에 차수별 개수). 코드 값 가운데 1차에 일부 경우만 쓰는 값 ' + str(sum(1 for v in CODE_PHASE.values() if v.startswith('1차 ('))) + '개(창고 이동 전환만, 이동 중 분실만 등)도 "1차", 자리만 남긴 값(현재고 재배정)은 "2차", 생산 입고·WMS 작업·리오더 값은 "4차", 재입고 수요 값은 "3차"로 적는다. 오픈 뒤 등록한 SKU는 1차 동안 기초 재고를 행마다 1회 받는다(1차-8 A).<br>'
        '· <b>차수</b> 칸은 <b>확정</b> 칸과 따로다. 차수 표시는 확정이 아니다.' + ('<br>· <b>1차 확정</b> (2026-12-05 사용자 지시 "재고 1차 확정 체크해. 2차인데 체크되어 있는건 빈칸으로.."): 1차 테이블에서 차수가 1차인 행(컬럼·공통 컬럼·코드 값·인덱스·제약, 1차에 만들고 2차부터 쓰는 컬럼·부모가 2차인 FK·1차에 일부 경우만 쓰는 코드 값 포함)을 확정으로 체크했다. 차수가 2차인 행(2차 테이블, 2차 값, 자리만 남긴 값)은 전에 확정한 테이블이어도 비웠다. 테이블 이름은 전에 확정한 이름 중 1차 테이블만 체크하고, 확인 사항은 결정이 끝난 항목만 체크했다(2026-12-20 사용자 지시).' if P1_CONFIRMED else '') + '</div>')
total = sum(len(full_cols(t)) for t in T)
totb = sum(len(t["cols"]) for t in T)
longest = sorted(T, key=lambda t: -len(t['t']))[:2]
META = '자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-28 · 재고 도메인 결정(축 8개 결정 %d개, 테이블 T-1~T-%d, 컬럼 IC-1~IC-%d) 기준' % (NAX, NT, NIC)
INTRO = (f'<div class="meta">{META} · 물리명, 논리명, 설명 모두 후보 (확인 칸으로 검토)</div>'
        f'<div class="box">재고 도메인 결정 {len(_DC)}개(축 8개 결정 {NAX}, 테이블 {NT}, 컬럼 {NIC})에서 나온 테이블 {len(T)}개다 (창고·로케이션 마스터 `SCM_WAREHOUSE`·`SCM_WAREHOUSE_LOCATION`은 IC-381 A로 창고 도메인(공급·정산 `SCM`)에서 정의해 여기에 싣지 않는다. 재고 컬럼은 이 둘에 FK를 건다). 물리명 7개(현재고, 수불 원장, 출고용 재고 확보, 입고 예정, 재고 스냅샷, 재고 월 마감, 재고 예외)는 테이블 결정 T-10 A에서 골랐다. 확정한 행은 <b>확정</b> 칸에 표시한다. <b>확정</b> 칸은 컬럼 검토에서 확정할 때 표시한다(지금은 {", ".join(sorted(NAME_CONFIRMED)) or "없음"}). 고칠 논리명이나 설명은 메모 칸에 적는다.</div>' + PBOX)
body = (f'<h1>재고 도메인 테이블 이름 (검토용){SUF}</h1>'
        + rows + f'</table><p><b>합계: 테이블 {len(T)}개, 컬럼 {total}개 (업무 {totb} + 공통 {total - totb})</b></p>'
        + '<h2 class="t">테이블 설명</h2>' + drows + '</table>'
        + '<h2 class="t">문서 안내</h2>' + INTRO)
body += ('<h2>공통 사항</h2><ul>'
         f'<li>모든 이름은 64자 이내 (MY-6 A). 가장 긴 테이블 이름은 ' + ', '.join(f'<code>{t["t"]}</code>({len(t["t"])}자)' for t in longest) + '.</li>'
         '<li>PK는 <code>BIGINT AUTO_INCREMENT</code>다 (MY-1 A, 전에는 테이블별 시퀀스와 CACHE 100/20). 재고 스냅샷만 파티션 키를 넣은 복합 PK (ID, 스냅샷 일자)다 (IC-405 A).</li>'
         '<li>테이블 7개: 현재고·수불 원장(1-1 A), 재고 확보(4-2 A), 입고 예정(6-1 A), 재고 스냅샷(8-1 A), 월 마감(8-2 C), 재고 예외(8-8 B, 대사 차이를 합침 8-8 후속 B).</li>'
         '<li>파티션: 재고 스냅샷만 스냅샷 일자 월 <code>RANGE COLUMNS</code> 파티션이고 현재고 FK를 걸지 않는다 (IC-404 A, IC-405 A). MySQL은 파티션 테이블에 FK를 걸 수도 받을 수도 없고 UK에 파티션 키가 들어가야 해서(MY-7 A), '
         '수불 원장 3개·안전 재고 변경 이력·재고 확보·확보 해제·전환 이력은 파티션 없이 FK와 UK를 지키고 기한이 지난 행을 매일 나눠서 DELETE한다 (IC-400 A~IC-403 A). 입고 예정·재고 예외도 기한이 지난 행을 나눠서 DELETE한다 (T-2 A, T-3 A). 현재고는 지우지 않는다 (T-4 A).</li>'
         '<li>다른 도메인 ID(주문 상품·사은품, 배송 출고·운송장·출고 요청 상품, 클레임, WMS 작업, SCM 발주 라인)는 FK 없이 인덱스만 둔다 (2-4 A). FK는 재고 테이블끼리, 상품 SKU, 창고·로케이션 마스터(창고 도메인 1차 테이블, IC-352 B·IC-381 A), 관리자 `SYS_ADMIN_USER`(IC-513 A)에 건다. 사은품·운영자재 마스터(후보 `SCM_FREEBIE_ITEM`·`SCM_SUPPLY_ITEM`)는 FK 예정이다.</li>'
         '<li>개인정보는 없다. 논리 삭제 테이블도 없다.</li>'
         '<li>표 순서는 지시 규칙 8: 테이블을 관련 그룹으로 모으고, 그룹과 그룹 안 모두 중요도 순 (8-C A, 그룹 구성은 제안). DDL 생성 순서는 FK 순서로 따로 정한다 (8-D).</li></ul>')
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import build_state  # 만든 것 / 설계만 있는 것 (2026-12-25)
page = build_state.wrap(page, T)
open(os.path.join(OUT, 'names.html'), 'w').write(page('재고 도메인 테이블 이름' + SUF, body))

# ---------------- 2. 컬럼 정의서
NOTE = ('<div class="box"><b>검토 방법</b><br>'
        '· 테이블 이름과 모든 컬럼은 <b>제안</b>이다. 확정한 컬럼은 <b>확정</b> 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 코드 값 행의 메모 칸 숫자는 공통코드 <code>CODE_ID</code>다(<code>공통코드_SYS_CODE_재고도메인.pdf</code>).<br>'
        '· 노란 행: 확인이 필요한 컬럼 (설명에 빨간 표시). 결정 단계에서 정할 사항은 아래 "확인이 필요한 사항"에 있고, 지금까지의 결정은 <code>docs/pdf/결정/재고결정/</code>에 결정 하나당 PDF로 있다.<br>'
        '· 회색 행: 공통 컬럼 (개인정보 보유 4개, 시스템 6개, 논리 삭제 3개). 선행 결정으로 정해져 있다. 재고에는 개인정보 보유·논리 삭제 테이블이 없어 시스템 6개만 붙는다.<br>'
        '· NULL 칸: N = NOT NULL, Y = NULL 허용. 파기 대상 개인정보 컬럼은 NULL 허용이고 필수 여부는 애플리케이션이 검증한다 (선행 7).<br>'
        '· 코드 컬럼은 바로 아래 └ 행에 값 목록을 둔다. 같은 이름의 코드 컬럼이 다른 테이블에 다시 나오거나 값 목록을 재사용해도 값 행을 펼치고, 설명에 원래 컬럼을 적는다 (지시 규칙 4).<br>'
        '· MySQL 8.4 표기 (2026-12-03 DB 전환): 한글이 들어가는 문자 컬럼은 글자 수(바이트 ÷ 3, 올림, IC-397 A), 타입 칸의 <code>BIN</code>은 <code>utf8mb4_bin</code> 정렬(MY-5 A), 함수 인덱스는 <code>((식))</code>으로 적는다(MY-8 A).<br>'
        '· 정렬은 지시 규칙 8 (테이블 그룹은 남색 제목, 컬럼 그룹은 초록 줄). PK는 첫 컬럼, 공통 컬럼은 끝. 그룹 구성과 순서도 제안이다.</div>')
toc = '<h2>목차</h2>'
THEAD = '<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:31%"><col style="width:36%"><col style="width:7%"><col style="width:7%"><col style="width:7%"><col style="width:7%"></colgroup><tr><th>No</th><th>테이블</th><th>논리명</th><th>업무 컬럼</th><th>공통 컬럼</th><th>합계</th><th>차수</th></tr>'
secs = ''; tot_b = tot_s = 0; POS = {}; FIRST = {}
for _k, t in enumerate(T, 1):
    i = NUM[t['t']]
    fc = full_cols(t); nb = len(t['cols']); ns = len(fc) - nb; tot_b += nb; tot_s += ns
    if t['t'] in GFIRST:
        g = TGRP[t['t']]
        toc += ('</table>' if _k > 1 else '') + f'<h3>{GNO[g]}. {g}</h3>' + THEAD
        secs += f'<h2 class="g pb">{GNO[g]}. {g}</h2>'
    toc += f'<tr><td class="n">{i}</td><td class="p">{t["t"]}</td><td>{ln1(t["ko"], t["en"])}</td><td class="n">{nb}</td><td class="n">{ns}</td><td class="n">{nb+ns}</td>' + phcell(tphase(t['t'])) + '</tr>'
    secs += f'<h2{"" if t["t"] in GFIRST else " class=t"}>{i}. {t["t"]}</h2>'
    secs += '<table class="info">' + f'<tr><td>논리명</td><td>{ln1(t["ko"], t["en"])}</td></tr>' + ''.join(f'<tr><td>{a}</td><td>{il(b)}</td></tr>' for a, b in [
        ('설명', t['desc']), ('근거 결정', '재고 결정 ' + t['basis']),
        ('차수', tphase(t['t']))] + ([('FK 제약만 나중 차수', ', '.join(f'`{c}` ' + re.search(r'FK (\d차)', PHASE_COL[(tt, c)]).group(1) for (tt, c) in PHASE_COL if tt == t['t'] and 'FK ' in PHASE_COL[(tt, c)]) + ' (컬럼은 1차, 1차-6 A, 차수-8 A)')] if any(tt == t['t'] and 'FK ' in v for (tt, c), v in PHASE_COL.items()) else []) + ([('1차 생성 · 나중 차수 사용', ', '.join(f'{ph} {n}개' for ph in _PP.LATER for n in [sum(1 for (tt, c), v in PHASE_COL.items() if tt == t['t'] and f'{ph} 사용' in v)] if n) + ' (나중 차수 사유만 채우는 컬럼, IC-121 A, 차수-8 A)')] if any(tt == t['t'] and '차 사용' in v for (tt, c), v in PHASE_COL.items()) else []) + [('PK', t['pk']), ('삭제 방식', t['delete']), ('파티션', t['part']), ('보유 기간', t['keep'])]) + '</table>'
    secs += ('<table style="table-layout:fixed"><colgroup><col style="width:4%"><col style="width:15%"><col style="width:15%"><col style="width:8%"><col style="width:3%"><col style="width:4.5%"><col style="width:7.5%"><col style="width:31%"><col style="width:3%"><col style="width:3%"><col style="width:6%"></colgroup>'
             '<tr><th>No</th><th>물리명</th><th>논리명</th><th>타입</th><th>NULL</th><th>기본값</th><th>제약</th><th>설명</th><th>확정</th><th>차수</th><th>메모</th></tr>')
    prev = None
    for k, ((p, ko, en, ty, nl, df, ck, ds), kind) in enumerate(fc, 1):
        g = t['grp_of'][p] if kind == 'b' else CMN
        if g != prev:
            secs += f'<tr class="grp"><td colspan="11">{il(g)}</td></tr>'; prev = g
        vals = CODES.get(p, []) if ('값 목록' in ck) else []
        on_ = (t['t'] in CONFIRMED_TABLES or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS)) and (t['t'], p) not in UNCONFIRMED_COLS
        POS[(t['t'], p)] = f'{i}-{k}'
        reuse_row = ''
        same = None
        if SAME_NAME_FOLD and vals and kind == 'b':
            if p in FIRST and FIRST[p] != t['t']: same = (FIRST[p], p)
            else: FIRST.setdefault(p, t['t'])
        if same:
            nv = len(vals); vlist = ' · '.join(f'<code>{v[0]}</code> {html.escape(v[1])}' for v in vals); vals = []
            ds = (ds + ' ' if ds else '') + '값 목록은 아래 행.'
            reuse_row = (f'<tr class="rv"><td class="n">{i}-{k}-↺</td><td class="p">↺ 같은 컬럼의 값 목록</td>'
                         f'<td colspan="6">같은 이름 컬럼의 값 목록 (값 {nv}개): {vlist}</td>'
                         + ckcell(cf(on_, t['t'], cphase(t['t'], p))) + phcell(cphase(t['t'], p)) + '<td class="memo"></td></tr>')
        if p in REUSE_NO_ROWS:
            nv = len(vals); vlist = ' · '.join(f'<code>{v[0]}</code> {html.escape(v[1])}' for v in vals); vals = []
            ds = (ds + ' ' if ds else '') + '값 목록은 아래 행.'
            reuse_row = (f'<tr class="rv"><td class="n">{i}-{k}-↺</td><td class="p">↺ 값 목록 재사용</td>'
                         f'<td colspan="6">공통코드 그룹 <code>{REUSE[p]}</code> (값 {nv}개): {vlist}</td>' + ckcell(cf(on_, t['t'], cphase(t['t'], p))) + phcell(cphase(t['t'], p)) + '<td class="memo"></td></tr>')
        if vals: ds = (ds + ' ' if ds else '') + ('값 목록은 아래 행 (그룹 `' + REUSE[p] + '` 재사용).' if p in REUSE else 'JSON 안의 코드 값 목록은 아래 행.' if p in JSON_CODES else '값 목록은 아래 행.')
        on = (t['t'] in CONFIRMED_TABLES or (kind == 'b' and (t['t'], g) in CONFIRMED_GROUPS)) and (t['t'], p) not in UNCONFIRMED_COLS
        ph = cphase(t['t'], p) if kind == 'b' else tphase(t['t'])
        cls = ' class="sys"' if kind == 's' else (' class="cf"' if '[확인' in ds + ck + en else '')
        no = f'<b style="font-weight:800;color:#111">{i}-{k}</b>' if kind == 'b' and (t['t'], p) in PG_SOURCED else f'{i}-{k}'
        secs += (f'<tr{cls}><td class="n">{no}</td><td class="p">{pn(p)}</td><td>{ln1(ko, en)}</td><td class="ty">{il(tyb(p, ty, t['t']))}</td>'
                 f'<td class="n">{nl}</td><td class="p">{il(df)}</td><td class="wr">{il(ck)}</td><td>{il(ds)}</td>' + ckcell(cf(on, t['t'], ph) and (t['t'], p) not in P1_UNCONFIRMED_COLS) + phcell(ph) + '<td class="memo"></td></tr>')
        secs += reuse_row
        for vi, v in enumerate(vals, 1):
            _c = 'cv' + (' first' if vi == 1 else '') + (' last' if vi == len(vals) else '')
            secs += (f'<tr class="{_c}"><td class="n">{i}-{k}-{vi}</td><td class="p">└ {pn(v[0])}</td><td>{ln1(v[1], v[2])}</td>'
                     f'<td colspan="5">정렬 {v[4]}' + (f' · {il(v[3])}' if v[3] else '') + '</td>' + ckcell(cf(on and (t['t'], p, v[0]) not in UNCONFIRMED_VALS and CODE_PHASE.get((p, v[0]), ph) == '1차', t['t'], CODE_PHASE.get((p, v[0]), ph))) + phcell(CODE_PHASE.get((p, v[0]), ph))  # IC-280 B: 차수가 1차인 값만 확정 칸 체크
                     + f'<td class="memo"><span class="ty">{code_id(p, v[0])}</span></td></tr>')
    secs += '</table>'
    if t['idx'] or t['check']:
        secs += '<h3>인덱스·제약 (제안)</h3><table><tr><th>No</th><th>내용</th><th>확정</th><th>차수</th><th>메모</th></tr>'
        _c2 = [c for (tt, c), v in PHASE_COL.items() if tt == t['t'] and 'FK ' in v]
        for k, x in enumerate(t['idx'] + [f'CK (테이블 수준): {c}' for c in t['check']], 1):
            secs += f'<tr{" class=cf" if "[확인" in x else ""}><td class="n">{i}-X{k}</td><td>{il(x)}</td>' + ckcell(cf(t['t'] in CONFIRMED_TABLES and not any(tt == t['t'] and m in x for tt, m in UNCONFIRMED_X), t['t'], tphase(t['t']))) + phcell(xphase(t['t'], x, _c2)) + '<td class="memo"></td></tr>'
        secs += '</table>'
toc += f'</table><p><b>합계: 업무 컬럼 {tot_b} + 공통 컬럼 {tot_s} = {tot_b+tot_s}개</b></p>'
conf = '<h2 class="t">확인이 필요한 사항 (결정 필요)</h2><p>차수 칸이 1차인 항목을 1차 컬럼 검토 때 먼저 묻는다.</p><table><tr><th>No</th><th>항목</th><th>내용</th><th>대상</th><th>확정</th><th>차수</th><th>메모</th></tr>'
for k, (a, b, c) in enumerate([q for q in CONFIRM if not P1 or PHASE_Q.get(q[0], '2차').startswith('1차')], 1):
    conf += f'<tr class="cf"><td class="n">Q{k}</td><td>{il(_CM.txt(a))}</td><td>{il(_CM.txt(b))}</td><td>{il(c)}</td>{_CM.cell(a, b)}' + phcell(PHASE_Q.get(a, '2차')) + '<td class="memo"></td></tr>'
conf += '</table>'
conf += '<h2 class="t">공통코드에 둘 정책값</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>근거</th></tr>' + ''.join(f'<tr><td class="n">P{k}</td><td>{il(a)}</td><td>{il(b)}</td><td>{il(c)}</td></tr>' for k, (a, b, c) in enumerate(POLICY, 1)) + '</table>'
body = (f'<h1>재고 도메인 컬럼 정의서{SUF}</h1>'
        f'<div class="meta">{META} · 테이블 {len(T)}개 · 컬럼 {tot_b+tot_s}개 (업무 {tot_b} + 공통 {tot_s}) · 테이블 이름과 컬럼 모두 제안</div>'
        + NOTE + PBOX.replace('<div class="box">', '<div class="box">', 1) + toc + conf + secs)
open(os.path.join(OUT, 'columns.html'), 'w').write(page('재고 도메인 컬럼 정의서' + SUF, '<div class="colspec">' + body + '</div>'))
print(len(T), tot_b, tot_s, tot_b + tot_s)
