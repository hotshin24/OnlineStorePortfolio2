"""1차 확정 준비 확인표 (2026-12-19 nif 계정, 사용자 "b,c 먼저 진행해": 설계 점검표 남은 일 라-1 테이블 이름 확정·라-2 확정 칸을 사용자가 보고 지시할 수 있게).

사용: python3 tools/pdfgen/checklist/confirm.py <작업 폴더> [--install]
  → <작업 폴더>/confirm_checklist.html → WebKit 출력 → (--install) docs/pdf/점검표/1차_확정_준비_확인표.pdf
1차 테이블 목록·확정 칸 숫자·이름 확정 표시는 design_facts.json(checklist/design_facts.py가 정의서 엑셀에서 셈),
빈 확정 칸의 행은 정의서 엑셀(docs/pdf/테이블_컬럼/*/…컬럼정의서….xlsx)에서 직접 읽는다. 설계 원본은 고치지 않는다.
확정은 사용자가 한다(CLAUDE.md "확정 칸은 사용자가 컬럼 검토에서 직접 확정한 것만 체크한다").
"""
import html, importlib.util, json, os, re, subprocess, sys
from collections import Counter, OrderedDict

HERE = os.path.dirname(os.path.abspath(__file__)); G = os.path.dirname(HERE); ROOT = os.path.dirname(os.path.dirname(G))
sys.path.insert(0, HERE)
import design_facts as DF

DAY = '2026-12-25'
HEAD = subprocess.run(['git', '-C', ROOT, 'rev-parse', '--short', 'HEAD'], capture_output=True, text=True).stdout.strip()
F = json.load(open(os.path.join(HERE, 'design_facts.json'), encoding='utf-8'))
# 도메인 키 → (이름, 생성기 폴더, 1차 확정 장치가 있는 렌더러인지)
DOM = OrderedDict([('cmm', ('회원', 'cols', True)), ('prd', ('상품', 'prd', True)), ('ord', ('주문', 'ord', True)), ('pay', ('결제', 'pay', True)),
                   ('dlv', ('배송', 'dlv', True)), ('inv', ('재고', 'inv', True)), ('wms', ('창고', 'wms', False)), ('common', ('공통코드', 'common', False)),
                   ('adm', ('관리자', 'adm', False)), ('sys', ('시스템', 'sys', False)), ('bat', ('배치', 'bat', False)), ('ntf', ('알림', 'ntf', False)),
                   ('stat', ('통계', 'stat', False)), ('aidb', ('AI 실행 기록', 'aidb', False)), ('clm', ('클레임', 'clm', False))])
# 1차 테이블 이름은 2026-12-20~21 명명 결정(NS-27~NS-47)에서 사용자가 86개를 확정했고, AI 5개는 AI-94로 승인됐다. 그 뒤 1차가 된 5개는 따로 확정을 받지 않았다
NAME_CAND = {'MBR_DELIVERY_ADDRESS', 'CLM_CLAIM', 'CLM_CLAIM_SETTLEMENT', 'CLM_CLAIM_ITEM', 'CLM_CLAIM_STATUS_HIST'}


def name_ok(f):
    return f['t'] not in NAME_CAND


def p1_late_tables(folder):
    """1차 확정 뒤 1차로 당긴 테이블 (data.py P1_UNCONFIRMED_TABLES)"""
    p = os.path.join(G, folder, 'data.py')
    spec = importlib.util.spec_from_file_location(f'_d_{folder}', p)
    m = importlib.util.module_from_spec(spec)
    sys.path.insert(0, os.path.join(G, folder))
    try:
        spec.loader.exec_module(m)
    finally:
        sys.path.pop(0)
    return set(getattr(m, 'P1_UNCONFIRMED_TABLES', ()) or ())


def kind(no):
    if re.fullmatch(r'\d+-X\d+', no): return '제약·인덱스'
    if re.fullmatch(r'\d+-\d+-\d+', no): return '코드 값'
    if re.fullmatch(r'\d+-\d+', no): return '컬럼'
    return '기타'


def blank_rows(rows):
    """차수가 1차이고 확정 칸이 빈 행: (번호, 이름·내용, 논리명, 종류)"""
    out, hdr = [], None
    for r in rows:
        if not r or not any(r):
            continue
        if r[0] == 'No':
            hdr = r if any(h.startswith('확정') for h in r) else None
            continue
        if hdr is None:
            continue
        r = r + [''] * 12
        ci = next(i for i, h in enumerate(hdr) if h.startswith('확정')); pi = next(i for i, h in enumerate(hdr) if h.startswith('차수'))
        if r[pi].startswith('1차') and not r[ci].strip():
            logical = r[2] if hdr[1] == '물리명' else ''
            out.append((r[0], r[1].replace('└ ', ''), re.sub(r' \(.*', '', logical), kind(r[0])))
    return out


def table(head, rows, widths):
    cols = ''.join(f'<col style="width:{w}%">' for w in widths)
    th = ''.join(f'<th>{h}</th>' for h in head)
    body = ''.join('<tr>' + ''.join(f'<td>{c}</td>' for c in r) + '</tr>' for r in rows)
    return f'<table><colgroup>{cols}</colgroup><thead><tr>{th}</tr></thead><tbody>{body}</tbody></table>'


def render():
    e = html.escape
    sheets = {}
    for wb in DF.workbooks():
        for k, rows in DF.sheets(wb).items():
            sheets.setdefault(k.split(' ', 1)[-1], rows)
    late = {d: p1_late_tables(DOM[d][1]) for d in DOM if DOM[d][2]}
    info = []   # (f, 이유, 빈 행 목록)
    for f in F:
        rows = sheets.get(f['t']) or next((v for k, v in sheets.items() if len(k) >= 25 and f['t'].startswith(k)), None)
        assert rows, f'정의서 엑셀에 없음: {f["t"]}'
        blanks = blank_rows(rows)
        assert len(blanks) == f['off'], (f['t'], len(blanks), f['off'])
        if not f['off']:
            why = '-'
        elif not DOM[f['d']][2]:
            why = '도메인 전체가 1차 확정 지시를 받은 적 없음'
        elif f['t'] in late.get(f['d'], ()):
            why = '1차 확정 뒤 1차로 당긴 테이블'
        else:
            why = '1차 확정 뒤 더하거나 뜻이 바뀐 행'
        info.append((f, why, blanks))
    n = len(F); nn = sum(name_ok(f) for f in F); on = sum(f['on'] for f in F); off = sum(f['off'] for f in F)
    whole = [x for x in info if x[0]['off'] and not x[0]['on']]; part = [x for x in info if x[0]['off'] and x[0]['on']]
    why_c = Counter()
    for f, w, b in info:
        if f['off']:
            why_c[w] += f['off']

    # 1. 테이블 이름
    r1 = [(e(DOM[f['d']][0]), f'<code>{e(f["t"])}</code>', e(f['ko']), '<span class="ok">확정</span>' if name_ok(f) else '<span class="ng">후보</span>',
           f'{f["on"]:,} / {f["on"] + f["off"]:,}', f'{f["off"]:,}' if f['off'] else '-', e(w)) for f, w, b in info]
    # 2. 통째로 빈 테이블
    r2 = []
    for f, w, b in whole:
        c = Counter(k for *_x, k in b)
        r2.append((e(DOM[f['d']][0]), f'<code>{e(f["t"])}</code>', e(f['ko']), c.get('컬럼', 0), c.get('코드 값', 0), c.get('제약·인덱스', 0), f'{f["off"]:,}'))
    # 3. 일부만 빈 테이블: 행마다
    s3 = ''
    for f, w, b in part:
        rows = [(e(no), f'<code>{e(nm)}</code>' if k != '제약·인덱스' else e(nm), e(lg), e(k)) for no, nm, lg, k in b]
        s3 += (f'<div class="sec"><h3>{e(DOM[f["d"]][0])} · <code>{e(f["t"])}</code> {e(f["ko"])} — 빈 칸 {f["off"]}개 ({e(w)})</h3>'
               + table(['번호', '물리명 또는 내용', '논리명', '종류'], rows, [9, 46, 33, 12]) + '</div>')
    # 4. 확정하는 방법
    r4 = []
    for d, (ko, folder, mech) in DOM.items():
        fs = [x for x in info if x[0]['d'] == d]
        o = sum(x[0]['off'] for x in fs); nmn = sum(not name_ok(x[0]) for x in fs)
        if mech:
            how = (f'사용자가 "{ko} 1차 확정 체크해"라고 지시하면 `{folder}/data.py`의 1차 확정 뒤 목록(`P1_UNCONFIRMED_*`, `UNCONFIRMED_*`)에서 그 행을 빼고 정의서를 다시 만든다. '
                   '1차로 당긴 테이블은 `P1_UNCONFIRMED_TABLES`에서 뺀다.')
        else:
            how = f'1차 확정 장치가 아직 없다. 지시를 받으면 `{folder}/render.py`에 다른 6개 도메인과 같은 `P1_CONFIRMED`를 두고 1차 행을 체크한다.'
        r4.append((e(ko), f'{len(fs)}개', f'{nmn}개' if nmn else '-', f'{o:,}' if o else '-', html.escape(how).replace('`', '')))
    css = '''
@page { size: A4 landscape; margin: 10mm 12mm; }
body { font-family: "AppleGothic", sans-serif; font-size: 8.6pt; color: #222; margin: 0; }
h1, h2, h3 { font-weight: 400; color: #1f4e79; }
h1 { font-size: 16pt; margin: 0 0 3px; } h2 { font-size: 11.5pt; margin: 14px 0 5px; } h3 { font-size: 9.6pt; margin: 10px 0 3px; color: #333; }
.meta { color: #666; font-size: 8pt; margin-bottom: 8px; }
.box { border: 1px solid #c9ced6; background: #f7f8fa; padding: 6px 10px; margin: 6px 0; }
table { border-collapse: collapse; width: 99%; table-layout: fixed; margin-bottom: 4px; }
th, td { border: 1px solid #c9ced6; padding: 3px 5px; vertical-align: top; text-align: left; overflow-wrap: anywhere; }
th { background: #edf0f4; }
code { font-family: Monaco, monospace; font-size: 7.2pt; }
.ok { color: #1b7f3a; } .ng { color: #c0392b; }
.sec { break-inside: avoid; }
'''
    whys = ' · '.join(f'{e(k)} {v:,}개' for k, v in why_c.most_common())
    return f'''<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>1차 확정 준비 확인표</title><style>{css}</style></head><body>
<h1>1차 확정 준비 확인표</h1>
<div class="meta">기준일 {DAY} · 저장소 {HEAD} · 대상: 1차 테이블 {n}개의 테이블 이름과 정의서 확정 칸 · 생성기 tools/pdfgen/checklist/confirm.py</div>
<div class="box"><b>요약</b>: 테이블 이름 {nn} / {n}개 확정, 확정 칸 {on:,} / {on + off:,}개 체크(빈 칸 {off:,}개). 빈 칸이 생긴 까닭: {whys}.
통째로 빈 테이블 {len(whole)}개(2절), 일부만 빈 테이블 {len(part)}개(3절). 확정은 사용자가 하고, 이 문서는 무엇이 남았는지와 지시하는 방법(4절)만 보인다.</div>
<div class="box"><b>읽는 법</b>: 확정 칸은 차수가 1차인 컬럼·코드 값·제약·인덱스 행에 있다. 숫자는 정의서 엑셀에서 센다(checklist/design_facts.py). 테이블 이름은 12-20~21 명명 결정(NS-27~NS-47)에서 86개를 확정했고
AI 5개는 AI-94로 승인됐다. 그 뒤 1차가 된 배송지 주소록과 클레임 4개만 후보다. 정의서의 확정 칸은 명명 결정과 따로 센다. 12-19 뒤 이름이 바뀐 1차 컬럼은 확정 칸이 비어 있다.</div>

<div class="sec"><h2>1. 1차 테이블 {n}개의 이름과 확정 칸</h2>
{table(['도메인', '물리명', '한글 논리명', '이름', '확정 칸', '빈 칸', '빈 까닭'], r1, [8, 22, 24, 6, 9, 6, 25])}</div>

<div class="sec"><h2>2. 통째로 빈 테이블 {len(whole)}개 (도메인 단위로 한 번에 확정)</h2>
{table(['도메인', '물리명', '한글 논리명', '컬럼', '코드 값', '제약·인덱스', '합계'], r2, [9, 25, 30, 8, 9, 10, 9])}</div>

<h2>3. 일부만 빈 테이블 {len(part)}개 (빈 행)</h2>
{s3}

<div class="sec"><h2>4. 확정하는 방법 (도메인별)</h2>
{table(['도메인', '1차 테이블', '이름 후보', '빈 칸', '지시와 처리'], r4, [9, 8, 8, 8, 67])}
<div class="box">테이블 이름은 "&lt;도메인&gt; 테이블 이름 확정"처럼 지시하면 그 도메인 정의서·테이블 이름 PDF의 테이블 이름 확정 칸을 체크한다(재고는 inv/data.py NAME_CONFIRMED, 다른 도메인은 렌더러의 이름 확정 표시). 물리명은 DB·코드가 이미 쓰고 있어, 이름을 바꾸려면 확정 전에 바꿀 이름을 알려 주면 된다.</div></div>
</body></html>'''


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    h = os.path.join(out, 'confirm_checklist.html')
    open(h, 'w', encoding='utf-8').write(render())
    pdf = os.path.join(out, '1차_확정_준비_확인표.pdf')
    subprocess.run(['swift', os.path.join(G, 'util/wkpdf.swift'), h, pdf, 'landscape', '10', '12'], check=True, capture_output=True)
    print('ok', pdf)
    if '--install' in sys.argv:
        import shutil
        d = os.path.join(ROOT, 'docs/pdf/점검표')
        shutil.copy(pdf, os.path.join(d, '1차_확정_준비_확인표.pdf'))
        print('installed', d)


if __name__ == '__main__':
    main()
