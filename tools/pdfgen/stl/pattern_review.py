# 정산(공급·정산 묶음, 접두어 SCM_) 패턴 검토본. 결정 단계 전이라 원문(stl/orig/0_패턴검토.md)을 그대로 싣는다.
# 결정을 반영하면 다른 묶음처럼 stl_pattern/gen.py(pattern_shell)로 패턴마다 선택지·결정을 싣는 검토본을 따로 만든다.
# 사용: python3 tools/pdfgen/stl/pattern_review.py <출력.html> → swift util/wkpdf.swift <html> <pdf> portrait 14 14
import os, re, sys, html
HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, 'orig', '0_패턴검토.md')


def il(s):
    s = html.escape(s); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    return re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)


def md(text):
    out = []; L = text.split('\n'); i = 0
    while i < len(L):
        l = L[i]
        if l.startswith('|'):
            rows = []
            while i < len(L) and L[i].startswith('|'):
                rows.append([x.strip() for x in L[i].strip().strip('|').split(' | ')]); i += 1
            t = '<table><tr>' + ''.join(f'<th>{il(x)}</th>' for x in rows[0]) + '</tr>'
            t += ''.join('<tr>' + ''.join(f'<td>{il(x)}</td>' for x in r) + '</tr>' for r in rows[2:])
            out.append(t + '</table>'); continue
        if re.match(r'^ *- ', l):
            items = []
            while i < len(L) and re.match(r'^( *)- (.*)$', L[i]):
                m = re.match(r'^( *)- (.*)$', L[i]); items.append((len(m.group(1)) // 2, m.group(2))); i += 1
            s = ''; d = -1
            for lv, x in items:
                while d < lv: s += '<ul>'; d += 1
                while d > lv: s += '</ul>'; d -= 1
                s += f'<li>{il(x)}</li>'
            out.append(s + '</ul>' * (d + 1)); continue
        if re.match(r'^\d+\. ', l):
            items = []
            while i < len(L) and re.match(r'^\d+\. (.*)$', L[i]):
                items.append(re.match(r'^\d+\. (.*)$', L[i]).group(1)); i += 1
            out.append('<ol>' + ''.join(f'<li>{il(x)}</li>' for x in items) + '</ol>'); continue
        m = re.match(r'^(#{1,4}) (.*)$', l)
        if m: out.append(f'<h{len(m.group(1)) + 1}>{il(m.group(2))}</h{len(m.group(1)) + 1}>')
        elif l.strip() == '---': out.append('<hr>')
        elif l.strip() and not l.startswith('<!--'): out.append(f'<p>{il(l)}</p>')
        i += 1
    return ''.join(out)


CSS = '''@page { size: A4; margin: 14mm }
body { font-family: AppleGothic, sans-serif; font-size: 10.5px; line-height: 1.55; color: #111; margin: 0 }
h1, h2, h3, h4 { font-weight: normal; margin: 14px 0 6px } h1 { font-size: 20px } h2 { font-size: 16px; border-bottom: 1px solid #888; padding-bottom: 3px } h3 { font-size: 13px } h4 { font-size: 12px }
code { font-family: Monaco, monospace; font-size: 9.5px; background: #f2f2f2; padding: 0 2px }
table { border-collapse: collapse; width: 100%; margin: 6px 0; table-layout: fixed } th, td { border: 1px solid #aaa; padding: 3px 5px; vertical-align: top; overflow-wrap: anywhere; text-align: left } th { background: #eef2f7 }
tr { break-inside: avoid } ul, ol { margin: 3px 0 3px 18px; padding: 0 } p { margin: 4px 0 } hr { border: 0; border-top: 1px solid #bbb; margin: 14px 0 }
.warn { color: #b00 } .meta { color: #555; font-size: 10px } .box { border: 1px solid #c90; background: #fff8e6; padding: 6px 8px; margin: 8px 0 }'''


def main(out):
    t = open(SRC, encoding='utf-8').read()
    n = len(re.findall(r'^- \d-\d\. ', t, re.M))
    assert n == 39, n  # 원문 제목은 "36개"이나 목록은 39개 (기록 주 4)
    body = ('<h1>정산 설계 패턴 검토 (공급·정산 묶음 SCM)</h1>'
            '<p class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-10 패턴 검토 원문 · 축 8개 · 세부 39개</p>'
            '<div class="box">결정 단계 전 문서입니다. 선택지(A/B/C)와 결정은 아직 없고, 결정 질문은 WC-14~WC-51(38개, 7개 그룹)로 묻습니다. '
            '원문은 대화에서 낸 그대로이고, 저장 때 원본과 대조한 사실은 맨 끝 "기록 주"에 있습니다.</div>' + md(t))
    open(out, 'w', encoding='utf-8').write(f'<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><style>{CSS}</style></head><body>{body}</body></html>')


if __name__ == '__main__':
    main(sys.argv[1])
