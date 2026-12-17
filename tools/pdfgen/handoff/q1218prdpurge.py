"""2026-12-18 상품 보관 정리 구현 질문 원문(orig_2026-12-18-prdpurge.md)을 읽는다 (reviewelio24 계정). 배치 BT-77(= IM-746)·상품 PC-358(= IM-748)은 같은 질문을 튜플로 만든다.
질문 때 번호 IM-739~IM-741은 같은 때 hotshin24 계정의 관리자 17 통계가 먼저 커밋해 +7로 기록한다(구현 결정 IM-746~IM-748)."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-18-prdpurge.md'), encoding='utf-8').read()
ANS = '"a, a, b" (IM-746~IM-748, 질문 때 IM-739~IM-741)'

def questions():
    out = {}
    for m in re.finditer(r'^## (IM-\d+)\. ([^\n]+)\n(.*?)(?=^## IM-|^---|\Z)', T, re.S | re.M):
        no, title, b = m.group(1), m.group(2).strip(), m.group(3)
        what = re.search(r'\*\*무엇을 정하나:\*\* (.*?)\n\n\*\*예시', b, re.S).group(1).strip()
        ex = re.search(r'\*\*예시:\*\* (.*?)\n\n\|', b, re.S).group(1).strip()
        opts = re.findall(r'^\| \*\*([ABC])\*\* \| (.*?) \| (.*?) \| (.*?) \|$', b, re.M)
        r = re.search(r'\*\*추천: ([A-C])\.\*\* (.*)', b)
        assert len(opts) == 3 and r, no
        no = f'IM-{int(no[3:]) + 7}'
        out[no] = dict(title=title, what=what, ex=ex, opts=opts, rec=r.group(1), reason=r.group(2).strip())
    assert list(out) == ['IM-746', 'IM-747', 'IM-748'], list(out)
    return out

def entry(no, im, target, ref):
    q = questions()[im]
    why = (f'경위: 2026-12-18 reviewelio24 계정이 상품 보관 정리를 구현하며 물은 구현 결정 {im}과 같은 질문이다(전체 경위·질문 목록은 구현 결정 IM-746, 원문 `tools/pdfgen/handoff/orig_2026-12-18-prdpurge.md`). '
           f'설계 문서를 바꾸는 부분이라 이 번호로도 남긴다.\n\n무엇을 정하나: {q["what"]}\n\n예시: {q["ex"]}')
    return (no, q['title'], target, why, q['opts'], q['rec'], q['reason'], q['rec'], ANS, ref)
