"""정책값 목록 PDF (2026-12-16 사용자 지시 "정책값만 따로 모아서 pdf 만들어놔", 공통코드 CM-56 A 허용 범위 확인 때).
도메인 공통코드 생성기를 차례로 돌려 정책 그룹 12개의 모든 값을 읽고(ddl/codes.py policies, AI는 policies_ai), 값·단위·형식·허용 범위·화면 수정·차수·근거를 한 표에 모은다.
사용: python3 tools/pdfgen/common/policy_list.py <출력.html>  → 같은 이름의 .pdf (WebKit 출력, util/wkpdf.swift)"""
import os, sys, html, re, subprocess, tempfile, datetime
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as CD
OUT = sys.argv[1]
G = CD.generators(tempfile.mkdtemp(prefix='policy_list_'))
GROUPS = CD.policies(G) + [CD.policies_ai()]
UNIT = {'MINUTE': '분', 'HOUR': '시간', 'DAY': '일', 'MONTH': '개월', 'YEAR': '년', 'SECOND': '초', 'COUNT': '회', 'PIECE': '개', 'PERCENT': '%', 'KRW': '원',
        'TIME_OF_DAY': '시각', 'MULTIPLE': '배', 'MEGABYTE': 'MB', 'USD': '달러'}
ORDER = ['MEMBER_POLICY', 'PRODUCT_POLICY', 'ORDER_POLICY', 'PAYMENT_POLICY', 'DELIVERY_POLICY', 'STOCK_POLICY', 'ADMIN_POLICY', 'SYSTEM_POLICY', 'BATCH_POLICY', 'NOTIFICATION_POLICY', 'STAT_POLICY', 'AI_POLICY']
GROUPS.sort(key=lambda g: ORDER.index(g['gc']))
def e(s): return html.escape(str(s or ''))
def code(s): return f'<code>{e(s)}</code>' if s else ''
def ph(p): return re.sub(r'\s*\(.*', '', str(p or '1차'))
rows_all = [v for g in GROUPS for v in g['vals']]
n_all = len(rows_all); n_p1 = sum(ph(v['phase']) == '1차' for v in rows_all); n_undec = sum(not v['val'] for v in rows_all)
n_rng = sum(bool(v['min'] or v['max']) for v in rows_all); n_lock = sum(v['edit'] == 'N' for v in rows_all); n_seed = sum(v['seed'] for v in rows_all)
today = datetime.date.today().isoformat()
h = ['<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>정책값 목록</title><style>',
     '@page { size: A4 landscape; margin: 10mm 9mm; } body { font-family: AppleGothic, sans-serif; font-size: 7.6pt; color: #222; margin: 0; }',
     'h1,h2,h3 { font-weight: 400; margin: 0; } h1 { font-size: 15pt; color: #1f4e79; } h2 { font-size: 11pt; color: #1f4e79; margin: 10px 0 4px; break-after: avoid; }',
     'code { font-family: Monaco, monospace; font-size: 6.9pt; overflow-wrap: anywhere; } .meta { color: #555; margin: 3px 0 8px; }',
     'table { border-collapse: collapse; width: 100%; table-layout: fixed; margin-bottom: 6px; } th, td { border: 1px solid #bbb; padding: 2px 3px; vertical-align: top; overflow-wrap: anywhere; }',
     'th { background: #e8eef5; font-weight: 400; } tr { break-inside: avoid; } .n { text-align: right; } .c { text-align: center; } .lock { background: #fbeaea; } .undec { color: #999; }',
     '.box { border: 1px solid #c9d6e4; background: #f5f8fb; padding: 5px 8px; margin: 6px 0; line-height: 1.5; } .p2 { color: #2856a3; } .p3 { color: #8a5a2b; } .p4 { color: #6a3d9a; }',
     '</style></head><body>',
     f'<h1>정책값 목록 (공통코드 정책 그룹 12개)</h1><div class="meta">기준일 {today} · 정책 그룹 {len(GROUPS)}개, 정책값 {n_all}개 (1차 {n_p1}, 값 [미정] {n_undec}) · 허용 범위가 있는 값 {n_rng}개 · 화면 수정 불가 {n_lock}개 · 1차 공통코드 시드에 든 값 {n_seed}개</div>',
     '<div class="box">· 정책값은 공통코드 정책 그룹(<code>{도메인}_POLICY</code>)의 값 행이다: <code>ATTR1_VAL</code> 값, <code>ATTR2_VAL</code> 단위, <code>ATTR3_VAL</code> 형식, <code>ATTR4_VAL</code>·<code>ATTR5_VAL</code> 허용 최소·최대 (공통코드 CM-15 A~CM-17 A).<br>'
     '· 허용 범위는 공통코드 CM-56 A로 정한 표(<code>tools/pdfgen/util/policy_range.py</code>)이고, 앱은 기동할 때와 관리자가 저장할 때 같은 범위로 막는다 (구현 IM-569 A, IM-572 A).<br>'
     '· 화면 수정 N(붉은 행): 삭제에 쓰는 보관 기간, 업무 CHECK에 같은 숫자가 든 값, 웹훅 중복 방지 규칙 버전, 1차에 앱이 읽지 않는 값, 고시 개정 시행일은 Flyway로만 바꾼다 (공통코드 CM-19 A, 구현 IM-571 B, IM-965 A, IM-992 A).<br>'
     '· 앱과 DB 배치는 설정 파일이 아니라 공통코드에서 읽는다 (구현 IM-568 A). 시드 칸의 ●는 1차 공통코드 시드(V18~V25)에 든 값이다. 값 [미정]은 뒤 차수 기능의 값이라 비어 있다.</div>',
     '<h2>요약</h2><table><colgroup><col style="width:22%"><col style="width:22%"><col style="width:8%"><col style="width:8%"><col style="width:8%"><col style="width:8%"><col style="width:8%"><col style="width:8%"><col style="width:8%"></colgroup>',
     '<tr><th>정책 그룹</th><th>이름</th><th>그룹 ID</th><th>값</th><th>1차</th><th>[미정]</th><th>범위 있음</th><th>화면 수정 N</th><th>시드</th></tr>']
for g in GROUPS:
    vs = g['vals']
    h.append(f'<tr><td>{code(g["gc"])}</td><td>{e(g["ko"])}</td><td class="n">{g["gid"]}</td><td class="n">{len(vs)}</td><td class="n">{sum(ph(v["phase"]) == "1차" for v in vs)}</td>'
             f'<td class="n">{sum(not v["val"] for v in vs)}</td><td class="n">{sum(bool(v["min"] or v["max"]) for v in vs)}</td><td class="n">{sum(v["edit"] == "N" for v in vs)}</td><td class="n">{sum(v["seed"] for v in vs)}</td></tr>')
h.append('</table>')
for i, g in enumerate(GROUPS, 1):
    h.append(f'<h2>{i}. {code(g["gc"])} {e(g["ko"])} <span style="font-size:8pt;color:#666">({e(g["en"])}, 그룹 ID {g["gid"]}, 소유 {g["own"]}, 값 {len(g["vals"])}개)</span></h2>')
    h.append('<table><colgroup><col style="width:5%"><col style="width:16%"><col style="width:14%"><col style="width:6%"><col style="width:4%"><col style="width:5%"><col style="width:8%"><col style="width:3.5%"><col style="width:4%"><col style="width:3%"><col style="width:9%"><col style="width:22.5%"></colgroup>'
             '<tr><th>코드 ID</th><th>정책 키</th><th>이름</th><th>값</th><th>단위</th><th>형식</th><th>허용 범위</th><th>화면 수정</th><th>차수</th><th>시드</th><th>근거</th><th>설명</th></tr>')
    for v in g['vals']:
        p = ph(v['phase']); pc = {'2차': 'p2', '3차': 'p3', '4차': 'p4'}.get(p, '')
        rng = f'{e(v["min"])} ~ {e(v["max"])}' if (v['min'] or v['max']) else ''
        val = e(v['val']) if v['val'] else '<span class="undec">[미정]</span>'
        h.append(f'<tr{" class=\"lock\"" if v["edit"] == "N" else ""}><td class="n">{v["id"]}</td><td>{code(v["cd"])}</td><td>{e(v["ko"])}</td><td class="n">{val}</td><td class="c">{e(UNIT.get(v["unit"], v["unit"]))}</td>'
                 f'<td class="c">{e(v["type"])}</td><td class="c">{rng}</td><td class="c">{e(v["edit"])}</td><td class="c {pc}">{e(p)}</td><td class="c">{"●" if v["seed"] else ""}</td><td>{e(v["basis"])}</td><td>{e(v["desc"])}</td></tr>')
    h.append('</table>')
h.append('</body></html>')
open(OUT, 'w', encoding='utf-8').write('\n'.join(h))
pdf = os.path.splitext(OUT)[0] + '.pdf'
subprocess.run(['swift', os.path.join(R, 'util', 'wkpdf.swift'), OUT, pdf, 'landscape', '10', '9'], check=True)
print(pdf, n_all, 'values')
