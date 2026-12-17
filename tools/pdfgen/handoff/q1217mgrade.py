"""2026-12-17 회원 수동 등급 구현 질문 원문(orig_2026-12-17-mgrade.md)을 읽는다 (reviewelio24 계정).
질문 때 번호 IM-658~IM-664는 같은 시각 hotshin24 계정의 관리자 11과 겹쳐 +12로 기록한다(구현 결정 IM-670~IM-676). 회원 C-302(= IM-671), C-303·배치 BT-75(= IM-672)는 entry()가 같은 질문을 튜플로 만든다."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-17-mgrade.md'), encoding='utf-8').read()
ANS = '"a, a, a, a, a, a, a" (IM-670~IM-676, 질문 때 IM-658~IM-664)'

def questions():
    out = {}
    for m in re.finditer(r'^### (IM-\d+)\. ([^\n]+)\n(.*?)(?=^### IM-|^---|\Z)', T, re.S | re.M):
        no, title, b = m.group(1), m.group(2).strip(), m.group(3)
        what = re.search(r'\*\*무엇을 정하나:\*\* (.*?)\n\*\*예:', b, re.S).group(1).strip()
        ex = re.search(r'\*\*예:\*\* (.*?)\n\n\|', b, re.S).group(1).strip()
        opts = [tuple(x.strip().strip('*') for x in r) for r in re.findall(r'^\| (\S+) \| (.*?) \| (.*?) \| (.*?) \|$', b, re.M) if r[0].strip('*') in 'ABC']
        r = re.search(r'\*\*추천 ([A-C]):\*\* (.*)', b)
        assert len(opts) in (2, 3) and r, no
        no = f'IM-{int(no[3:]) + 12}'
        out[no] = dict(title=title, what=what, ex=ex, opts=opts, rec=r.group(1), reason=r.group(2).strip())
    assert list(out) == [f'IM-{n}' for n in range(670, 677)], list(out)
    return out

def entry(no, im, target, ref):
    q = questions()[im]
    why = (f'경위: 2026-12-17 reviewelio24 계정이 회원 수동 등급을 구현하며 물은 구현 결정 {im}과 같은 질문이다(전체 경위·질문 목록은 구현 결정 IM-670, 원문 `tools/pdfgen/handoff/orig_2026-12-17-mgrade.md`). '
           f'설계 문서를 바꾸는 부분이라 이 번호로도 남긴다.\n\n무엇을 정하나: {q["what"]}\n\n예시: {q["ex"]}')
    return (no, q['title'], target, why, q['opts'], q['rec'], q['reason'], q['rec'], ANS, ref)
