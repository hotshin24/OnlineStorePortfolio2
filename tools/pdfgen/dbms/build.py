# DB 전환(Oracle 21c XE → MySQL 8.4 LTS) 결정 기록: 결정 하나당 HTML 하나 → Chrome PDF → docs/pdf/결정/DB전환결정/
# 원문은 decision.txt (scope/decision.txt와 같은 형식: @@번호, #title, #target, #what, #ex, #opt X 세 줄(방식, 장점, 단점), #rec, #reason, #choice, #answer, #apply).
# 대화의 선택지 표는 칸 안 줄바꿈을 한 줄로 옮겼다. 화면 모양은 재고 결정 PDF와 같다 (inv/decision.py의 one, CSS).
# 사용: python3 tools/pdfgen/dbms/build.py <출력폴더>
import os, re, sys
H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(H, '..', 'inv'))
from decision import CSS, EXTRA_CSS, il, one

DAY = '2026-12-03'
DAYS = {}
CHANGED = {
 'MY-1': '2026-12-20 명명 결정 NS-94로 반영 글의 한 곳을 바로잡았다. 회원 가입 때 `LAST_INSERT_ID()`로 채우는 칸은 `CREATED_BY`뿐이다. `UPDATED_BY`는 아직 고친 적이 없으므로 비워 둔다.',
}


def load():
    recs = []
    for blk in open(os.path.join(H, 'decision.txt'), encoding='utf-8').read().split('@@')[1:]:
        lines = blk.split('\n'); no = lines[0].strip(); f = {}; opts = []; key = None; buf = []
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
        recs.append((no, f['title'], f['target'], f['what'], f['ex'], opts, f['rec'], f['reason'].replace('\n', ' '),
                     f['choice'], f['answer'], f['apply'].replace('\n', ' ')))
    return recs


def main(out):
    os.makedirs(out, exist_ok=True)
    for c in load():
        no, ti, tg = c[0], c[1], c[2]
        day = DAYS.get(no, DAY)
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · DB 전환 (Oracle 21c XE → MySQL 8.4 LTS) 결정 · {tg.replace("`", "")} · {day} 대화로 결정'
        body = (f'<h1>DB 전환 결정 {no}. {il(ti)}</h1><div class="meta">{meta}</div>'
                '<div class="box">질문, 설명·예시, 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. '
                '굵은 기호가 추천안, 파란 행이 고른 안이다. 2026-12-03 사용자 지시 "반영해"로 대화 원문을 옮겨 적었다(대화 표의 칸 안 줄바꿈은 한 줄로).</div>'
                + (f'<div class="box" style="border:2px solid #c00;color:#900"><b>변경 안내</b><br>{il(CHANGED[no])}</div>' if no in CHANGED else '') + one(c))
        pad = re.sub(r'-(\d)$', r'-0\1', no)
        n = f"DB전환결정_{pad}_{re.sub(r'[^0-9A-Za-z가-힣]', '', ti)}"
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(
            f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>DB 전환 결정 {no}. {il(ti)}</title>'
            f'<style>{CSS}{EXTRA_CSS}</style></head><body>{body}</body></html>')
        print(n)


if __name__ == '__main__':
    main(sys.argv[1])
