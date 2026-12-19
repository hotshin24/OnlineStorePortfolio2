"""2026-12-19 작은 기능 4개 구현 질문 원문(orig_2026-12-19-small.md)을 읽는다 (reviewelio24 계정).
구현 결정 IM-851~IM-858은 impl/decision.txt에 있고, 설계를 바꾸는 세 개(주문 OC-385 = IM-852, 알림 NT-69·배치 BT-79 = IM-853)는 entry()가 같은 질문을 결정 기록 튜플로 만든다."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-19-small.md'), encoding='utf-8').read()
CHOICE = {'IM-851': 'B', 'IM-853': 'C', 'IM-854': 'B'}
ANS = '"a, a, c, a, a, a, a, a" (IM-851~IM-858)'

def questions():
    out = {}
    for m in re.finditer(r'^### (IM-\d+)\. ([^\n]+)\n(.*?)(?=^### IM-|^---|\Z)', T, re.S | re.M):
        no, title, b = m.group(1), m.group(2).strip(), m.group(3)
        what = re.search(r'\*\*무엇을 정하나:\*\* (.*?)\n\*\*예시', b, re.S).group(1).strip()
        ex = re.search(r'\*\*예시:\*\* (.*?)\n\n\|', b, re.S).group(1).strip()
        opts = [tuple(x.strip() for x in r) for r in re.findall(r'^\| ([A-C]) \| (.*?) \| (.*?) \| (.*?) \|$', b, re.M)]
        r = re.search(r'\*\*추천 ([A-C])\.\*\* (.*)', b)
        assert len(opts) >= 2 and r, no
        out[no] = dict(title=title, what=what, ex=ex, opts=opts, rec=r.group(1), reason=r.group(2).strip())
    assert list(out) == [f'IM-{n}' for n in range(851, 859)], list(out)
    return out

def entry(no, im, target, ref):
    q = questions()[im]
    why = (f'경위: 2026-12-19 reviewelio24 계정이 비어 있던 작은 기능 4개를 구현하며 물은 구현 결정 {im}과 같은 질문이다(전체 경위·질문 목록은 구현 결정 IM-851, 원문 `tools/pdfgen/handoff/orig_2026-12-19-small.md`). '
           f'설계 문서를 바꾸는 부분이라 이 번호로도 남긴다.\n\n무엇을 정하나: {q["what"]}\n\n예시: {q["ex"]}')
    return (no, q['title'], target, why, q['opts'], q['rec'], q['reason'], CHOICE.get(im, 'A'), ANS, ref)
