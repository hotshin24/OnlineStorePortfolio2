# AI DB 설계 결정 기록: 결정 하나당 HTML 하나 → PDF → docs/pdf/결정/AI결정/
# 원문은 decision.txt (dbms/decision.txt와 같은 형식: @@번호, #title, #target, #what, #ex, #opt X 세 줄(방식, 장점, 단점), #rec, #reason, #choice, #answer, #apply).
# 머리가 "@@번호 재확인"인 블록은 그 결정의 재확인 질문(#title #what #ex #opt #rec #reason #choice #answer)이고 결정 PDF 아래에 붙는다.
# 대화 원문은 orig/ (질문·답 메시지를 그대로 옮긴 md). 화면 모양은 재고 결정 PDF와 같다 (inv/decision.py의 one, CSS).
# 사용: python3 tools/pdfgen/ai/build.py <출력폴더>  → 각 HTML을 swift tools/pdfgen/util/wkpdf.swift <html> <pdf> portrait 14 14
import os, re, sys
H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(H, '..', 'inv'))
import decision as D
from decision import CSS, EXTRA_CSS, il, md

DAY = '2026-12-21'
DAYS = {f'AI-{n}': '2026-12-22' for n in range(20, 75)}  # AI-19는 12-21 질문·12-22 답이라 질문 날짜
DAYS.update({f'AI-{n}': '2026-12-24' for n in [*range(75, 200), '83-1', '83-2', '83-3', '83-4']})  # 집중 개발 결정
DAYS.update({f'AI-{n}': '2026-12-25' for n in [114, *range(127, 141), 206, 226, *range(241, 280)]})  # 고객용 AI 셋 (12번 창), 나머지 서비스 (1번 창)
CHANGED = {
    'AI-5': '시험용 예외가 하나 있다: 가상 고객은 격리 시험 DB, 시험 회원, 가짜 외부 업체에서만 기존 화면으로 주문·취소·반품까지 한다(AI-89 A). 다른 에이전트는 그대로다. 아래 본문은 당시 기록이다.',
    'AI-24': '12월 27일까지는 상품 구조화 데이터, `sitemap.xml`, `robots.txt`만 만든다. 외부 AI용 상품 검색 API와 MCP 서버는 후속 과제다(AI-93 A). 아래 본문은 당시 기록이다.',
    'AI-83-4': '가상 고객만 다르다: 누적 입력 12만·출력 8천 토큰을 부모와 합치지 않고 고객 한 명마다 따로 센다(AI-91 B). 나머지는 그대로다. 아래 본문은 당시 기록이다.',
    'AI-85': '전체 120초에는 예외가 있다: 가상 고객은 한 명이 최대 10분이고(AI-90 B), 실시간 실행이 접수된 뒤 기다리는 시간은 120초에 넣지 않고 30초까지 따로 센다(AI-95 B). 아래 본문은 당시 기록이다.',
    'AI-78': '2026-12-24 사용자 지시로 운영 회의실(`OPERATIONS_MEETING`)도 자식 실행을 쓴다. 자식은 한 단계, 최대 4개라는 조건은 그대로다. 아래 본문은 당시 기록이다.',
    'AI-83-2': '실행 1건의 모델 호출 8번은 두 곳에서 다르다: 가상 고객은 단계 수를 따로 정했고(AI-90), 운영 회의실은 재시도를 포함해 12번까지다(AI-102 A). 나머지는 그대로다. 아래 본문은 당시 기록이다.',
}


def letters(s):
    """'A+B+C', 'C 또는 B' 같은 고른 안·추천 칸에서 안 글자들을 뽑는다(여러 안을 함께 고른 축)."""
    return set(re.findall(r'(?<![A-Za-z])[A-H](?![A-Za-z])', s or ''))


def one(c):
    """inv/decision.py의 one과 같은 모양, 여러 안을 함께 고른 결정(A+B+C)도 칠한다."""
    no, ti, tg, why, ex, opts, rec, rs, sel, ans, ref = c
    sl, rl = letters(sel), letters(rec)
    rows = f'<tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>무엇을 정하나</td><td>{md(why)}</td></tr>'
    if ex: rows += f'<tr><td>설명·예시</td><td>{md(ex)}</td></tr>'
    b = [f'<h2 class="t">{no}. {il(ti)}</h2><table class="info">{rows}</table>',
         '<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>']
    for (l, m, p, n) in opts:
        st = ' style="background:#e3eefb"' if l in sl else ''
        b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l in rl else ""}>{l}</td><td>{md(m)}</td><td>{md(p)}</td><td>{md(n)}</td></tr>')
    b.append(f'</table><div><b>추천: {rec}.</b></div>{md(rs)}' if rec else f'</table><div><b>추천 없음.</b></div>{md(rs)}')
    if rec and not (sl <= rl): b.append('<p><b>추천과 다른 선택이다.</b></p>')
    b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{il(ans)}</td></tr><tr><td>반영</td><td>{il(ref)}</td></tr></table>')
    for (rt, rw, rx, ro, rr, rrs, rsel, rans) in D.RECONFIRM.get(no, []):
        rows = f'<tr><td>무엇을 정하나</td><td>{md(rw)}</td></tr>' + (f'<tr><td>설명·예시</td><td>{md(rx)}</td></tr>' if rx else '')
        b.append(f'<h3 style="margin-top:18px">재확인 질문: {il(rt)}</h3><table class="info">{rows}</table>'
                 '<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
        for (l, m, p, n) in ro:
            st = ' style="background:#e3eefb"' if l == rsel else ''
            b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rr else ""}>{l}</td><td>{md(m)}</td><td>{md(p)}</td><td>{md(n)}</td></tr>')
        b.append(f'</table><div><b>추천: {rr}.</b></div>{md(rrs)}<table class="info"><tr><td>선택</td><td>{rsel}</td></tr><tr><td>사용자 답변</td><td>{il(rans)}</td></tr></table>')
    return ''.join(b)


def parse(blk):
    lines = blk.split('\n'); head = lines[0].strip(); f = {}; opts = []; key = None; buf = []
    def flush():
        if key is None: return
        txt = '\n'.join(buf).strip('\n')
        if key.startswith('opt'):
            m, p, c = txt.split('\n'); opts.append((key[4:], m, p, c))
        else: f[key] = txt
    for ln in lines[1:]:
        if ln.startswith('#'):
            flush(); k, _, v = ln[1:].partition(' ')
            if k == 'opt': key = 'opt ' + v; buf = []
            else: key = k; buf = [v] if v else []
        else: buf.append(ln)
    flush()
    return head, f, opts


def load():
    recs = []; recon = {}
    for blk in open(os.path.join(H, 'decision.txt'), encoding='utf-8').read().split('@@')[1:]:
        head, f, opts = parse(blk)
        if head.endswith(' 재확인'):
            no = head[:-len(' 재확인')]
            recon.setdefault(no, []).append((f['title'], f['what'], f.get('ex', ''), opts, f['rec'],
                                             f['reason'].replace('\n', ' '), f['choice'], f['answer']))
            continue
        recs.append((head, f['title'], f['target'], f['what'], f.get('ex', ''), opts, f['rec'], f['reason'].replace('\n', ' '),
                     f['choice'], f['answer'], f['apply'].replace('\n', ' ')))
    return recs, recon


def main(out):
    os.makedirs(out, exist_ok=True)
    recs, recon = load()
    for no in recon: assert no not in D.RECONFIRM, no
    D.RECONFIRM.update(recon)
    for c in recs:
        no, ti, tg = c[0], c[1], c[2]
        day = DAYS.get(no, DAY)
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · AI 에이전트 DB 설계 결정 · {tg.replace("`", "")} · {day} 대화로 결정'
        body = (f'<h1>AI 결정 {no}. {il(ti)}</h1><div class="meta">{meta}</div>'
                '<div class="box">질문, 설명·예시, 선택지, 추천 이유는 당시 대화 원문 그대로이고(원문 tools/pdfgen/ai/orig/), 반영은 답을 받은 뒤 정리한 내용이다. '
                '굵은 기호가 추천안, 파란 행이 고른 안이다. 표의 칸 안 줄바꿈은 한 줄로 옮겼다. '
                '테이블·컬럼은 따로 승인받는다.</div>'
                + (f'<div class="box" style="border:2px solid #c00;color:#900"><b>변경 안내</b><br>{il(CHANGED[no])}</div>' if no in CHANGED else '') + one(c))
        pad = re.sub(r'-(\d)$', r'-0\1', no)
        n = f"AI결정_{pad}_{re.sub(r'[^0-9A-Za-z가-힣]', '', ti)}"
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(
            f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>AI 결정 {no}. {il(ti)}</title>'
            f'<style>{CSS}{EXTRA_CSS}</style></head><body>{body}</body></html>')
        print(n)


if __name__ == '__main__':
    main(sys.argv[1])
