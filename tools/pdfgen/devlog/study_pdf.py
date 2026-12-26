#!/usr/bin/env python3
"""학습 글(docs/개발기록/학습/*.md) 하나를 PDF용 HTML로 (24번 세션).
사용: python3 tools/pdfgen/devlog/study_pdf.py <번호> <출력.html>
      swift tools/pdfgen/util/wkpdf.swift <출력.html> <출력.pdf> portrait 14 14
글의 내용은 바꾸지 않는다. <details>는 펼쳐서 보인다."""
import html, re, sys, unicodedata
from pathlib import Path
R = Path(__file__).resolve().parents[3]
CSS = """*{box-sizing:border-box}body{margin:0;font:10.5pt/1.65 AppleGothic,sans-serif;color:#1d2733;word-break:keep-all;overflow-wrap:break-word}
h1,h2,h3{font-weight:400;color:#12355b;line-height:1.35}h1{font-size:19pt;border-bottom:3px solid #12355b;padding-bottom:6px;margin:0 0 12px}
h2{font-size:14.5pt;margin:22px 0 8px;border-left:5px solid #2f6db3;padding-left:9px}h3{font-size:12pt;margin:16px 0 6px}
p{margin:6px 0}ul,ol{margin:6px 0;padding-left:22px}table{border-collapse:collapse;width:100%;margin:8px 0 12px;font-size:9.3pt}
th{background:#12355b;color:#fff;font-weight:400;text-align:left}th,td{border:1px solid #c6d0dc;padding:5px 7px;vertical-align:top}tr{break-inside:avoid}
td.r,th.r{text-align:right}tr:nth-child(even) td{background:#f5f8fb}pre{background:#f3f5f8;border:1px solid #d5dce5;padding:9px 11px;font:8.6pt/1.5 Monaco,AppleGothic,monospace;white-space:pre-wrap;break-inside:avoid;margin:8px 0}
pre i{font-style:normal;display:inline-block;width:1ch;white-space:nowrap}pre i.w{width:2ch}code{overflow-wrap:anywhere;font:9pt Monaco,AppleGothic,monospace;background:#eef2f7;padding:0 3px}pre code{background:none;padding:0;font-size:inherit}blockquote{margin:8px 0;padding:6px 12px;border-left:4px solid #b7c5d6;background:#f7f9fc}
.sec{break-inside:avoid}.ans{border:1px dashed #9db0c6;padding:4px 12px;margin:8px 0}"""


def inline(s):
    out = []
    for i, p in enumerate(re.split(r'(`[^`]+`)', s)):
        if i % 2: out.append('<code>' + html.escape(p[1:-1]) + '</code>'); continue
        p = html.escape(p, quote=False).replace('&lt;br&gt;', '<br>')
        out.append(re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', p))
    # 굵은 글씨가 코드를 감싸는 경우
    return re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', ''.join(out))


def mono(s):
    """그림은 한글을 두 칸으로 보고 맞춰 그렸으므로 글자마다 폭을 정한다."""
    f = lambda c: html.escape(c) if ord(c) < 128 or 0x2500 <= ord(c) < 0x2580 else f'<i class="w">{c}</i>' if unicodedata.east_asian_width(c) in 'WF' or 0x2460 <= ord(c) < 0x2500 or 0x2776 <= ord(c) < 0x2794 else f'<i>{c}</i>'
    return ''.join(map(f, s))


def cells(l): return [c.strip().replace('\\|', '|') for c in re.split(r'(?<!\\)\|', l.strip().strip('|'))]


def convert(md):
    L, o, i = md.split('\n'), [], 0
    while i < len(L):
        l = L[i]
        if l.startswith('```'):
            j = i + 1
            while not L[j].startswith('```'): j += 1
            o.append('<pre>' + mono('\n'.join(L[i + 1:j])) + '</pre>'); i = j + 1; continue
        if m := re.match(r'(#{1,4}) (.*)', l):
            n = min(len(m[1]), 3); o.append(f'<h{n}>{inline(m[2])}</h{n}>'); i += 1; continue
        if l.startswith('|') and i + 1 < len(L) and re.match(r'^\|[\s:|-]+\|$', L[i + 1]):
            al = ['r' if c.endswith(':') else '' for c in cells(L[i + 1])]
            row = lambda c, t: '<tr>' + ''.join(f'<{t} class="{al[k] if k < len(al) else ""}">{inline(x)}</{t}>' for k, x in enumerate(c)) + '</tr>'
            o.append('<table><thead>' + row(cells(l), 'th') + '</thead><tbody>'); i += 2
            while i < len(L) and L[i].startswith('|'): o.append(row(cells(L[i]), 'td')); i += 1
            o.append('</tbody></table>'); continue
        if m := re.match(r'(\s*)([-*]|\d+\.) (.*)', l):
            t = 'ol' if m[2][0].isdigit() else 'ul'; o.append(f'<{t}>')
            while i < len(L) and (m := re.match(r'\s*([-*]|\d+\.) (.*)', L[i])): o.append('<li>' + inline(m[2]) + '</li>'); i += 1
            o.append(f'</{t}>'); continue
        if l.startswith('>'):
            b = []
            while i < len(L) and L[i].startswith('>'): b.append(inline(L[i].lstrip('> '))); i += 1
            o.append('<blockquote>' + '<br>'.join(b) + '</blockquote>'); continue
        if l.startswith('<details>'): o.append('<div class="ans"><p><b>' + html.escape(re.sub('<[^>]+>', '', l)) + '</b></p>'); i += 1; continue
        if l.startswith('</details>'): o.append('</div>'); i += 1; continue
        if l.strip() and l.strip() != '---':
            b = []
            while i < len(L) and L[i].strip() and not re.match(r'(```|#|\||>|\s*[-*] |\s*\d+\. |<)', L[i]): b.append(L[i]); i += 1
            if not b: b.append(L[i]); i += 1
            o.append('<p>' + inline(' '.join(b)) + '</p>'); continue
        i += 1
    s = '\n'.join(o)
    # 제목과 바로 뒤 한 덩이를 붙여 둔다 (WebKit은 break-after를 무시함)
    return re.sub(r'(<h[23]>[^\n]*</h[23]>)\n(<p>[^\n]*</p>|<pre>.*?</pre>)', r'<div class="sec">\1\n\2</div>', s, flags=re.S)


if __name__ == '__main__':
    f = [p for p in (R / 'docs/개발기록/학습').iterdir() if p.name.startswith(sys.argv[1] + '_')]
    assert len(f) == 1, f
    Path(sys.argv[2]).write_text(f'<!doctype html><meta charset="utf-8"><style>{CSS}</style>{convert(f[0].read_text())}')
    print(f[0].name)
