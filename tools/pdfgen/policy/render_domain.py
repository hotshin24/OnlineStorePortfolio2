# 상품·주문 도메인 정책 명세 렌더러 (회원은 render.py)
# 사용: python3 render_domain.py prd_content <출력.html>  /  python3 render_domain.py ord_content <출력.html>
import sys, os, html, importlib
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
m = importlib.import_module(sys.argv[1])
def il(s):
    s = html.escape(s); p = s.split('`')
    return ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
CSS = """
@page { size: A4; margin: 18mm 16mm; }
h1, h2, h3, h4 { font-weight:400 !important; } /* AppleGothic에 굵은 글꼴이 없어 Chrome 흉내 굵기로 그린 큰 제목은 PDF 검색이 끊김 (2026-12-01) */
body { font-family: 'AppleGothic', 'Apple SD Gothic Neo', sans-serif; font-size: 9.8pt; color:#222; line-height:1.6; }
h1 { font-size: 18pt; margin:0 0 4px; border-bottom: 3px solid #1f4e79; padding-bottom:6px; color:#1f4e79; }
.meta { color:#666; font-size:8.6pt; margin-bottom:12px; }
h2 { font-size: 13pt; margin:22px 0 8px; color:#fff; background:#1f4e79; padding:4px 8px; page-break-after: avoid; }
h3 { font-size: 10.6pt; margin:12px 0 3px; color:#1f4e79; page-break-after: avoid; }
ol.c { margin:2px 0 6px; padding-left:26px; } ol.c li { margin:2px 0; page-break-inside: avoid; }
.b { color:#888; font-size:8pt; white-space:nowrap; }
code { font-family: Monaco, monospace; font-size:8.6pt; background:#f1f1f1; padding:0 2px; }
table { border-collapse: collapse; width:100%; margin:4px 0 8px; } thead { display: table-header-group; }
th, td { border:1px solid #bbb; padding:3px 6px; vertical-align:top; text-align:left; } th { background:#eef2f7; }
.box { border:1px solid #c9d6e6; background:#f6f9fc; padding:6px 10px; margin:6px 0; }
.toc td { border:none; padding:1px 6px; }
.p1 { color:#1a7f37; } .p1 .b { color:#5f9e72; }
.p2 { color:#1f4e9e; } .p2 .b { color:#6b86b8; } .p3 { color:#8a4b08; } .p3 .b { color:#b08154; } .p4 { color:#6f42c1; } .p4 .b { color:#9c85cf; }
"""

CIRC = '①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳'
art = 0; body = ''; toc = ''
def b_(b): return f' <span class="b">[{il(b)}]</span>' if b else ''
for ci, (ch, arts) in enumerate(m.P, 1):
    first = art + 1
    sec = f'<h2>제{ci}장 {il(ch)}</h2>'
    for title, cls in arts:
        art += 1
        sec += f'<h3>제{art}조 ({il(title)})</h3>'
        on = set(getattr(m, 'P1', {}).get((ci, title), []))  # 1차 표시 (inv_content의 P1)
        def cl(k):  # 항 차수 색 (차수-9 B, 2026-12-13): 1차는 P1, 나머지는 PN(항별) → PN_CLAUSE(조별) → PDEFAULT(문서). 셋 다 없는 도메인은 지금처럼 검정
            if k in on: return ' class=p1'
            ph = getattr(m, 'PN', {}).get((ci, title), {}).get(k) or getattr(m, 'PN_CLAUSE', {}).get((ci, title)) or getattr(m, 'PDEFAULT', None)
            return f' class=p{ph[0]}' if ph else ''
        if len(cls) == 1:
            t, b = cls[0]; sec += f'<p{cl(1)}>{il(t)}{b_(b)}</p>'
        else:
            sec += '<ol class="c" style="list-style:none;padding-left:4px">' + ''.join(f'<li{cl(k + 1)}>{CIRC[k]} {il(t)}{b_(b)}</li>' for k, (t, b) in enumerate(cls)) + '</ol>'
    toc += f'<tr><td>제{ci}장</td><td>{il(ch)}</td><td>제{first}조 ~ 제{art}조</td></tr>'
    body += sec
dom = m.TITLE.split()[0]
body += f'<h2>부칙</h2><h3>제1조 (다른 도메인으로 넘기는 사항)</h3><p>아래 사항은 {dom} 도메인에서 정한 기준이며, 상세 구조는 해당 도메인에서 정한다.</p><table><tr><th>도메인</th><th>내용</th></tr>' + ''.join(f'<tr><td>{il(a)}</td><td>{il(b)}</td></tr>' for a, b in m.HANDOFF) + '</table>'
body += '<h3>제2조 (아직 정하지 않은 사항)</h3><p>아래 사항은 이 명세에 포함하지 않았으며, 정해지면 이 명세를 개정한다.</p><ol class="c">' + ''.join(f'<li>{il(x)}</li>' for x in m.OPEN) + '</ol>'
body += f'<h3>제3조 (시행)</h3><p>{il(m.EFFECT)}</p>'
for _ti, _hd, _rows, _note in getattr(m, 'APPENDIX', []):  # 부록 표 (배치 1차 작업 목록 BT-12 A, 2026-12-05). 없는 도메인은 그대로
    body += f'<h2>부록 {il(_ti)}</h2>' + (f'<p>{il(_note)}</p>' if _note else '') + '<style>table.apx{font-size:8pt} table.apx td,table.apx th{padding:2px 4px}</style><table class="apx"><tr>' + ''.join(f'<th>{il(h)}</th>' for h in _hd) + '</tr>' + ''.join('<tr>' + ''.join(f'<td>{il(str(c))}</td>' for c in r) + '</tr>' for r in _rows) + '</table>'
head = (f'<h1>{il(m.TITLE)}</h1><div class="meta">{il(m.META)}</div><div class="box">{il(m.INTRO)}</div>' + (f'<div class="box p1">{il(m.P1_NOTE)}</div>' if hasattr(m, 'P1_NOTE') else '') +
        f'<h3>목차</h3><table class="toc">{toc}<tr><td>부칙</td><td>다른 도메인으로 넘기는 사항, 미정 사항, 시행</td><td></td></tr>' + ''.join(f'<tr><td>부록</td><td>{il(x[0])}</td><td></td></tr>' for x in getattr(m, 'APPENDIX', [])) + '</table>')
open(sys.argv[2], 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{html.escape(m.TITLE)}</title><style>{CSS}</style></head><body>{head}{body}</body></html>')
print('articles', art)
