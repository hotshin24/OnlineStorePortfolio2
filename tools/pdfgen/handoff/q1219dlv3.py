"""2026-12-19 배송 3개 구현 질문 원문(orig_2026-12-19-dlv3.md)을 읽는다 (choineiu24 계정 질문, bellashoes24 계정 기록).
구현 결정 IM-866~IM-872는 impl/decision.txt에 있고, 설계를 바꾸는 세 개(배송 DC-234 = IM-866·DC-235 = IM-868, 알림 NT-70 = IM-870)는 entry()가 같은 질문을 결정 기록 튜플로 만든다."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-19-dlv3.md'), encoding='utf-8').read()
CHOICE = {'IM-868': 'B'}
ANS = '"a, a, b, a, a, a, a" (IM-866~IM-872)'


def questions():
    out = {}
    for m in re.finditer(r'^### (IM-\d+)\. ([^\n]+)\n(.*?)(?=^### IM-|^---|\Z)', T, re.S | re.M):
        no, title, b = m.group(1), m.group(2).strip(), m.group(3)
        what = re.search(r'\*\*무엇을 정하나:\*\* (.*?)\n\n\*\*예시', b, re.S).group(1).strip()
        ex = re.search(r'\*\*예시:\*\* (.*?)\n\n\|', b, re.S).group(1).strip()
        opts = [tuple(x.strip() for x in r) for r in re.findall(r'^\| ([A-C]) \| (.*?) \| (.*?) \| (.*?) \|$', b, re.M)]
        r = re.search(r'\*\*추천: ([A-C])\.\*\* (.*)', b)
        assert len(opts) >= 2 and r, no
        out[no] = dict(title=title, what=what, ex=ex, opts=opts, rec=r.group(1), reason=r.group(2).strip())
    assert list(out) == [f'IM-{n}' for n in range(866, 873)], list(out)
    return out


def entry(no, im, target, ref):
    q = questions()[im]
    why = (f'경위: 2026-12-19 choineiu24 계정이 배송 3개(지연 안내, 비주문 출고, 신고 가액)를 구현하며 물은 구현 결정 {im}과 같은 질문이다(전체 경위·질문 목록은 구현 결정 IM-866, 원문 `tools/pdfgen/handoff/orig_2026-12-19-dlv3.md`). '
           f'설계 문서를 바꾸는 부분이라 이 번호로도 남긴다.\n\n무엇을 정하나: {q["what"]}\n\n예시: {q["ex"]}')
    return (no, q['title'], target, why, q['opts'], q['rec'], q['reason'], CHOICE.get(im, 'A'), ANS, ref)
