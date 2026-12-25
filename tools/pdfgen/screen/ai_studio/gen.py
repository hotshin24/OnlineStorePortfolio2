#!/usr/bin/env python3
"""AI STUDIO와 관리자 AI 메뉴의 화면명세 PDF. 원본은 docs/AI서비스검토/AI_STUDIO_화면명세.md, 사진은 img/ (가짜 응답으로 찍은 실제 화면).
사용: gen.py <출력.html> → swift tools/pdfgen/util/wkpdf.swift <html> docs/pdf/화면/프론트엔드/AI_STUDIO_관리자AI메뉴_화면명세.pdf landscape 12 12"""
import base64, html, re, sys
from pathlib import Path
H = Path(__file__).resolve().parent
MD = H.parents[3] / 'docs/AI서비스검토/AI_STUDIO_화면명세.md'
def inl(t):
    t = html.escape(t, quote=False)
    t = re.sub(r'`([^`]+)`', r'<code>\1</code>', t)
    return re.sub(r'\*\*([^*]+)\*\*', r'<b>\1</b>', t)
out, L, i = [], MD.read_text().split('\n'), 0
while i < len(L):
    x = L[i]
    if x.startswith('```'):
        j = L.index('```', i + 1); out.append('<pre>' + html.escape('\n'.join(L[i+1:j])) + '</pre>'); i = j + 1
    elif x.startswith('|'):
        r = []
        while i < len(L) and L[i].startswith('|'): r.append([c.strip() for c in L[i].strip('|').split('|')]); i += 1
        out.append('<table><tr>' + ''.join(f'<th>{inl(c)}</th>' for c in r[0]) + '</tr>' + ''.join('<tr>' + ''.join(f'<td>{inl(c)}</td>' for c in q) + '</tr>' for q in r[2:]) + '</table>')
    elif x.startswith('#'):
        n = len(x) - len(x.lstrip('#')); t = x.lstrip('# ')
        out.append(f'<h{n}{" class=pb" if n == 2 and t[0] in "245" else ""}>{inl(t)}</h{n}>'); i += 1
    elif x.startswith('>'):
        q = []
        while i < len(L) and L[i].startswith('>'): q.append(inl(L[i].lstrip('> '))); i += 1
        out.append('<div class="note">' + '<br>'.join(q) + '</div>')
    elif x.startswith('- '):
        q = []
        while i < len(L) and L[i].startswith('- '): q.append(f'<li>{inl(L[i][2:])}</li>'); i += 1
        out.append('<ul>' + ''.join(q) + '</ul>')
    elif x.strip(): out.append(f'<p>{inl(x)}</p>'); i += 1
    else: i += 1
im = lambda n: 'data:image/jpeg;base64,' + base64.b64encode((H / 'img' / n).read_bytes()).decode()
out.append(f'''<h2 class=pb>6. 실제 화면 (가짜 응답으로 찍음, 2026-12-25)</h2>
<p>시험 설정이라 고객 허브는 상품 찾기와 사이즈가 Demo다. 시연 사이트에서는 상품 찾기만 Demo다. 분류가 Outerwear 하나인 것은 시험 자료 때문이다.</p>
<div class="shots"><div><h3>고객, PC (1280px)</h3><div class="crop"><img src="{im('hub_pc.jpg')}"></div></div><div class="m"><h3>고객, 휴대폰 (390px, 위쪽)</h3><div class="crop"><img src="{im('hub_mobile.jpg')}"></div></div></div>
<h3 class=pb>관리자, PC (최고 관리자)</h3><img class="a" src="{im('admin_menu.jpg')}">''')
CSS = '''body{margin:0;font:10.5px/1.5 AppleGothic,sans-serif;color:#222}h1{font-size:18px;font-weight:400;margin:0 0 8px}h2{font-size:14px;font-weight:400;margin:14px 0 6px;border-bottom:1px solid #333;padding-bottom:3px}h3{font-size:11.5px;font-weight:400;margin:8px 0 4px}.pb{break-before:page}
table{border-collapse:collapse;width:100%;margin:6px 0}th,td{border:1px solid #bbb;padding:4px 6px;text-align:left;vertical-align:top;overflow-wrap:anywhere}th{background:#eee6d9}tr{break-inside:avoid}code{font-family:Monaco,monospace;font-size:9px}pre{font:8.6px/1.45 Monaco,AppleGothic,monospace;background:#f7f4ee;padding:8px;white-space:pre-wrap}
.note{background:#f7f4ee;border:1px solid #a64b00;padding:6px 9px}ul{margin:4px 0;padding-left:16px}.shots{display:flex;gap:18px;align-items:flex-start}.shots>div{flex:1}.shots .m{flex:0 0 240px}.crop{border:1px solid #bbb;max-height:560px;overflow:hidden}.shots img{width:100%;display:block}img.a{width:92%;border:1px solid #bbb}'''
Path(sys.argv[1]).write_text(f'<!doctype html><meta charset=utf-8><title>AI STUDIO 화면명세</title><style>{CSS}</style>' + '\n'.join(out))
