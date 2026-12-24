# 통계(ST) 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_stat.json을 만든다 (2026-12-10 통계 결정 ST-1~ST-38, bat/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <prd> <dlv> <ord> <pay> <inv> <wms> <cmm> <adm> <sys> <bat> <ntf> <clm> <프로모션 prm> <전시 dsp> <리뷰 rvw> <고객센터 cs>
# <정의서 출력 폴더>에 cmm.html과 code_ids_stat.json을 쓴다. stat/render.py가 같은 폴더의 code_ids_stat.json을 읽는다.
# 번호는 고객센터 블록·시스템 늦은 블록 5·알림 늦은 값 3(103720까지) 다음 블록에서 받고 시작 번호를 고정한다(그룹 1761~1780, 값 103721~103760).
# 새 코드 그룹은 없다: 판매 채널 두 컬럼은 회원 그룹 SALES_CHANNEL(1001)을 원래 번호로 쓴다. 정책 그룹 STAT_POLICY만 이 블록에서 받는다.
# 통계 결정이 다른 부에 더한 값(시스템 작업 유형 STAT_DOWNLOAD, 관리자 권한 동작 EXPORT)은 그 부의 늦은 블록 번호다(sys/data.py LATE_VALS5, adm/cmm.py ADM_LATE_VALS).
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, POLICY, REUSE
OUT = sys.argv[1]
J = [json.load(open(p, encoding='utf-8')) for p in sys.argv[2:19]]
assert len(J) == 17, '코드 번호 파일 17개(회원 ~ 고객센터)를 준다'
MBR = J[0]
OTHERS = [J[0]] + [j['groups'] for j in J[1:]]
EXTRA = [{'gid': 0, 'codes': j[k]} for j in J[1:] for k in ('added_values',) if isinstance(j.get(k), dict)]
EXTRA += [{'gid': 0, 'codes': J[3]['pii_values']['codes']}]

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
        for c in cs:
            if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
assert set(CODES) == set(USES) == set(REUSE), set(CODES) ^ set(USES)
for c, g in REUSE.items():
    assert [v[0] for v in CODES[c]] == list(MBR[g]['codes']), (c, g)

ALL = [v for o in OTHERS for v in o.values()] + EXTRA
STAT_FIRST_G, STAT_FIRST_C, STAT_LAST_G, STAT_LAST_C = 1761, 103721, 1780, 103760
_og = sorted(v['gid'] for v in ALL if STAT_FIRST_G <= v['gid'] <= STAT_LAST_G)
_oc = sorted(x for v in ALL for x in v['codes'].values() if STAT_FIRST_C <= x <= STAT_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 통계 블록(그룹 {STAT_FIRST_G}~{STAT_LAST_G}, 값 {STAT_FIRST_C}~{STAT_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'
assert 'STAT_POLICY' not in set().union(*[set(o) for o in OTHERS]), '그룹 이름 STAT_POLICY가 다른 도메인과 겹침'
MG = max(v['gid'] for v in ALL if v['gid'] < STAT_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < STAT_FIRST_C)
PGID = STAT_FIRST_G
CODEID = {}
c = STAT_FIRST_C
for r in POLICY:
    CODEID[r[0]] = c; c += 1
LC = c - 1
assert LC <= STAT_LAST_C

COLMAP = {col: {v[0]: MBR[g]['codes'][v[0]] for v in CODES[col]} for col, g in REUSE.items()}

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정|가정|예)\]', r'<span class="warn">[\1]</span>', s)
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p): return html.escape(p).replace('_', '_<wbr>')
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
CKS = '<td class="ck">☐</td><td class="memo"></td>'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'prd', 'style.css'), encoding='utf-8').read()
NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('재사용 그룹', '판매 채널 `SALES_CHANNEL_CD`·가입 판매 채널 `JOIN_CHANNEL_CD`는 회원 그룹 `SALES_CHANNEL`(1001)을 원래 번호로 쓴다. 새 코드 그룹은 없다.'),
 ('다른 부에 더한 값', '통계 결정이 더한 시스템 관리자 작업 유형 `STAT_DOWNLOAD`(ST-33 C)와 관리자 권한 동작 `EXPORT`(ST-38 B)는 그 부의 공통코드 문서에 있고 번호도 그 부의 늦은 블록이다(시스템 늦은 블록 5, 관리자 늦은 블록).'),
 ('정책값', f'통계 정책 그룹 `STAT_POLICY` 값 {NPV}개는 질문의 제안값이었고 공통코드 CM-51 A로 확정했다 (ST-8 A, ST-23 A).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 통계 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-10 · 통계 결정 ST-1~ST-41 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>, CM-1~CM-38)를 따른다</div>'
        f'<div class="box">새 코드 그룹 0개 + 통계 정책 그룹 1개 · 정책값 {NPV}개 · 회원 그룹 재사용 1개(<code>SALES_CHANNEL</code> 1001, 원래 번호)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 두 테이블 모두 1차라 그룹·값 차수는 모두 1차다. 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 통계 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원부터 고객센터까지 번호(마지막 그룹 {MG}, 마지막 값 {MC})를 넣은 뒤, 통계가 다음 20 단위 블록에서 번호를 받는다 (시작 번호 고정, 재고 IC-489 A와 같은 방식).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {PGID}(그룹 자리 {STAT_LAST_G}까지), <code>CODE_ID</code> {STAT_FIRST_C}~{LC}(값 자리 {STAT_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("STAT_POLICY")}</td><td>{ln("통계 정책 기준값", "Statistics Policy Threshold")}</td><td class="ty">SYS</td><td class="n">N</td><td class="n">1차</td>'
         f'<td>{il("컬럼 없음 (집계 배치·통계 화면 판단 로직, CM-15 A). 2장")}</td><td class="n">Y</td>{CKS}</tr>')
gid = MBR['SALES_CHANNEL']['gid']
body += (f'<tr><td class="n">{gid}</td><td class="p">{pn("SALES_CHANNEL")}</td><td>{il("회원 그룹 재사용")}</td><td class="ty">MBR</td><td class="n">Y</td><td class="n">1차</td>'
         f'<td>{il(", ".join(f"`{t}.{c[0]}`" for col in REUSE for t, c in USES[col]) + " (원래 번호, 값은 회원 공통코드 PDF)")}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += '<h2 class="g t">2. 통계 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 추가 속성은 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A).<br>'
         '· 값은 모두 확정이다 (공통코드 CM-51 A). 허용 범위가 있으면 설명 끝에 적었고(CM-56 A) 시드의 <code>ATTR4_VAL</code>·<code>ATTR5_VAL</code>이 된다. 삭제에 쓰는 보관 기간은 관리자 화면 값 수정 허용 여부가 N이다 (구현 IM-571 B).</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · STAT_POLICY — 통계 정책 기준값 <span style="font-weight:400;color:#666">· 소유 SYS · 값 {NPV}개</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[k]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il(v)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">INTEGER</td><td>{il(desc.replace(" [예]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 통계 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
json.dump({'groups': {'STAT_POLICY': {'gid': PGID, 'codes': dict(CODEID)}}, 'col_codes': COLMAP, 'added_values': {}},
          open(os.path.join(OUT, 'code_ids_stat.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', 1, 'policy', NPV, 'gid', PGID, 'cid', STAT_FIRST_C, LC, 'prev', MG, MC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
