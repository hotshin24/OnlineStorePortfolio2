"""2026-12-17 1차 배치 작업 8개 구현 질문 원문(orig_2026-12-17-batch.md)을 읽는다 (reviewelio24 계정).
구현 결정 IM-600~IM-610은 impl/decision.txt에 있고, 설계에 반영한 두 개(알림 NT-64 = IM-603, 배치 BT-70 = IM-607)는 entry()가 같은 질문을 결정 기록 튜플로 만든다."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-17-batch.md'), encoding='utf-8').read()
ANS = {1: '"a, a, a, a, a, a, a" (IM-600~IM-606)', 2: '"a, a, a, a" (IM-607~IM-610)'}

def questions():
    out = {}
    for m in re.finditer(r'^### (IM-\d+)\. ([^\n]+)\n(.*?)(?=^### IM-|^---|^\[그룹|\Z)', T, re.S | re.M):
        no, title, b = m.group(1), m.group(2).strip(), m.group(3)
        what = re.search(r'\*\*무엇을 정하나:\*\* (.*?)\n\n\*\*예시', b, re.S).group(1).strip()
        ex = re.search(r'\*\*예시:\*\* (.*?)\n\n\|', b, re.S).group(1).strip()
        opts = [tuple(x.strip() for x in r) for r in re.findall(r'^\| ([A-C]) \| (.*?) \| (.*?) \| (.*?) \|$', b, re.M)]
        r = re.search(r'\*\*추천 ([A-C])\.\*\* (.*)', b)
        assert len(opts) == 3 and r, no
        out[no] = dict(title=title, what=what, ex=ex, opts=opts, rec=r.group(1), reason=r.group(2).strip(), group=1 if int(no[3:]) < 607 else 2)
    assert list(out) == [f'IM-{n}' for n in range(600, 611)], list(out)
    return out

def entry(no, im, target, ref):
    q = questions()[im]
    why = (f'경위: 2026-12-17 reviewelio24 계정이 1차 배치 작업 8개를 구현하며 물은 구현 결정 {im}과 같은 질문이다(전체 경위·질문 목록은 구현 결정 IM-600, 원문 `tools/pdfgen/handoff/orig_2026-12-17-batch.md`). '
           f'설계 문서를 바꾸는 부분이라 이 번호로도 남긴다.\n\n무엇을 정하나: {q["what"]}\n\n예시: {q["ex"]}')
    return (no, q['title'], target, why, q['opts'], q['rec'], q['reason'], q['rec'], ANS[q['group']], ref)
