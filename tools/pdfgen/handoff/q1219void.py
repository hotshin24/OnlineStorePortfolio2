"""2026-12-19 출고 확정 무효 구현 질문 원문(orig_2026-12-19-void.md)을 읽는다 (reviewelio24 계정).
구현 결정 IM-821~IM-828은 impl/decision.txt에 있고(질문 때 번호 IM-807~IM-814, 같은 시각 프론트 세션이 그 번호를 써서 +14), 설계를 바꾼 세 개(주문 OC-383, 알림 NT-65·NT-66)는 entry()가 결정 기록 튜플로 만든다."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-19-void.md'), encoding='utf-8').read()

def questions():
    out = {}
    for m in re.finditer(r'^### ((?:IM|OC|NT)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|\Z)', T, re.S | re.M):
        no, title, b = m.group(1), m.group(2).strip(), m.group(3)
        what = re.search(r'\*\*무엇을 정하나:\*\* (.*?)\n\*\*예시', b, re.S).group(1).strip()
        ex = re.search(r'(\*\*예시[^\n]*?:?\*\*.*?)\n\n\|', b, re.S).group(1).replace('**', '').strip()
        opts = [tuple(x.strip() for x in r) for r in re.findall(r'^\| ([A-C]) \| (.*?) \| (.*?) \| (.*?) \|$', b, re.M)]
        r = re.search(r'\*\*추천 ([A-C])\.\*\* (.*)', b)
        assert len(opts) >= 2 and r, no
        out[no] = dict(title=title, what=what, ex=ex, opts=opts, rec=r.group(1), reason=r.group(2).strip())
    assert len(out) == 11, list(out)
    return out

def entry(no, target, ref):
    q = questions()[no]
    head = ('경위: 2026-12-19 reviewelio24 계정이 출고 확정 무효(배송 DC-119 A)를 구현하며 물은 질문이다. 먼저 낸 구현 질문에서 사용자가 출고 일시 정정까지(IM-821 C)와 '
            '새 알림 종류(IM-824 B)를 골라, 설계를 함께 바꾸는 부분을 이 번호로 다시 물었다. 전체 질문은 구현 결정 IM-821(질문 때 번호 IM-807), 원문은 `tools/pdfgen/handoff/orig_2026-12-19-void.md`.')
    if no == 'OC-383':
        head += ('\n\n질문을 낼 때 알린 말: IM-807에서 "1차에 남길 곳이 없음"이라고 한 것은 틀렸습니다. 주문 처리 기록 테이블과 DB 제약은 이미 시각 정정을 받습니다. '
                 '막는 것은 설계의 "2차부터 쓴다"는 표시뿐입니다.')
    return (no, q['title'], target, f'{head}\n\n무엇을 정하나: {q["what"]}\n\n{q["ex"]}', q['opts'], q['rec'], q['reason'], 'A', '"a, a, a, a" (OC-383, IM-828(질문 때 IM-814), NT-65, NT-66)', ref)
