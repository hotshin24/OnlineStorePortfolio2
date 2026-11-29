# 도메인 설계 패턴 검토본 6개(회원, 상품, 주문, 결제, 배송, 재고)가 함께 쓰는 틀.
# 2026-11-29 사용자 지시("디자인도 형식도 통일", C안)로 만들었다.
# 공통 형식:
#   h1 "{도메인} 도메인 설계 패턴 ({분야 수}개 {분야|축}, 패턴 {수}개)" → 메타 줄 → "이 문서" 상자 → 목차(번호 제목 — 고른 안)
#   → 검토 경위 → 분야마다 새 쪽(h2) → 패턴마다 h3 "번호. 제목", 설명, 선택지 표(굵은 기호 = 추천안, 파란 행 = 고른 안), 추천 줄, 결정 상자.
import html, os, re

HERE = os.path.dirname(os.path.abspath(__file__))
CSS = open(os.path.join(HERE, 'ord_decision', 'style.css'), encoding='utf-8').read() + '''
.dec { background: #f2f4f7; border-left: 5px solid #1f4e79; padding: 5px 12px; margin: 6px 0 14px; font-size: 9.5pt; }
.dec b.lab { color: #1f4e79; }
.chg { color: #b03a00; }
.settled { border: 1px dashed #9aa5b1; padding: 5px 12px; margin: 6px 0 14px; font-size: 9.5pt; background: #fafbfc; }
.toc div b { color: #1f4e79; }
h2.grp { break-before: page; }
.gi { color: #444; margin-bottom: 10px; }
'''
META0 = '자체 브랜드 패션 온라인몰 DB 설계 · Oracle 21c XE'


def t(s):
    s = html.escape('' if s is None else str(s), quote=False)
    s = re.sub(r'`([^`]+)`', r'<code>\1</code>', s)
    return re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)


def page(title, body):
    return (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{html.escape(title)}</title>'
            f'<style>{CSS}</style></head><body>{body}</body></html>')


def head(dom, ngroup, unit, npat, dates, items):
    """dates: 메타 줄 끝 문구. items: '이 문서' 상자의 글머리표 (HTML 허용)."""
    return (f'<h1>{dom} 도메인 설계 패턴 ({ngroup}개 {unit}, 패턴 {npat}개)</h1>'
            f'<div class="meta">{META0} · {dom} 도메인 · {dates}</div>'
            '<div class="box"><h4>이 문서</h4><ul>' + ''.join(f'<li>{x}</li>' for x in items) + '</ul></div>')


GUIDE = ('읽는 법: 패턴마다 설명 → 선택지 표 → 추천 → 결정 순서다. 표에서 <b>굵은 기호</b>가 추천안, '
         '<span style="background:#e3eefb">파란 행</span>이 사용자가 고른 안이다. 파란 상자의 "결정"이 고른 안과 그 내용이다.')


def toc(groups):
    """groups: [(분야 제목, [(번호, 제목, 고른 안)])]"""
    b = ['<h2>목차</h2><div class="toc">']
    for g, ps in groups:
        b.append(f'<h4>{t(g)} ({len(ps)})</h4>')
        b += [f'<div>{t(no)} {t(ti)}' + (f' — <b>{t(ch)}</b>' if ch else '') + '</div>' for no, ti, ch in ps]
    return ''.join(b) + '</div>'


def review(sections):
    """검토 경위: [(소제목, [항목])]"""
    b = ['<h2 style="break-before:page">검토 경위</h2>']
    for h, xs in sections:
        b.append(f'<h3>{t(h)}</h3><ul>' + ''.join(f'<li>{x if x.startswith("<") else t(x)}</li>' for x in xs) + '</ul>')
    return ''.join(b)


def group(title, intro=''):
    return f'<h2 class="grp">{t(title)}</h2>' + (f'<p class="gi">{t(intro)}</p>' if intro else '')


def pat_head(no, title, intro=''):
    return f'<h3>{t(no)}. {t(title)}</h3>' + (f'<p>{t(intro)}</p>' if intro else '')


def opt_table(opts, rec=None, chosen=None, cols=('방식', '장점', '단점')):
    """opts: [(기호, 칸...)]. chosen은 기호 하나 또는 여러 기호 문자열(예: 'ABD')."""
    ch = set(chosen) if chosen and re.fullmatch(r'[A-F]+', chosen) else set()
    r = ['<table><tr><th>선택지</th>' + ''.join(f'<th>{c}</th>' for c in cols) + '</tr>']
    for o in opts:
        lab = o[0]
        cls = ' class="sel"' if lab in ch else ''
        rc = ' rec' if rec and lab in rec else ''
        r.append(f'<tr{cls}><td class="lab{rc}">{lab}</td>' + ''.join(f'<td>{t(c)}</td>' for c in o[1:]) + '</tr>')
    return ''.join(r) + '</table>'


def rec_line(rec, why):
    if rec:
        return f'<p class="rec"><b>추천: {t(rec)}.</b> {t(why)}</p>'
    return f'<p class="rec"><b>추천:</b> {t(why) if why else "추천 없음"}</p>'


def dec_box(chosen, text, chg='', label='결정'):
    c = f'<div class="dec"><b class="lab">{label}: {t(chosen)}</b> {t(text)}'
    if chg:
        c += f'<br><span class="chg">결정 뒤 변경: {t(chg)}</span>'
    return c + '</div>'


def settled_box(by, text):
    return f'<div class="settled"><b>따로 묻지 않음 — {t(by)}로 정해짐.</b> {t(text)}</div>'
