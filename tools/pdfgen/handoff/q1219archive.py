"""2026-12-19 탈퇴 회원 주문 정보 분리 보관 질문 원문(orig_2026-12-19-archive.md)을 읽는다 (choineiu24 계정).
구현 결정 IM-859~IM-865는 impl/decision.txt에 있고, 설계를 바꾸는 두 개(배치 BT-80 = IM-859, 주문 OC-386 = IM-863)는 entry()가 같은 질문을 결정 기록 튜플로 만든다."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-19-archive.md'), encoding='utf-8').read()
CHOICE = {'IM-860': 'B', 'IM-864': 'B'}
ANS = '"a, b, a, a, a, b, a" (IM-859~IM-865)'

def questions():
    out = {}
    for m in re.finditer(r'^### 질문 (\d)\. ([^\n]+)\n(.*?)(?=^### 질문|^---|\Z)', T, re.S | re.M):
        no, title, b = f'IM-{858 + int(m.group(1))}', m.group(2).strip(), m.group(3)
        what = re.search(r'\*\*무엇을 정하나:\*\* (.*?)\n\n', b, re.S).group(1).strip()
        e = re.search(r'\*\*예시:\*\* (.*?)\n\n\|', b, re.S)
        opts = [tuple(x.strip() for x in r) for r in re.findall(r'^\| ([A-C]) \| (.*?) \| (.*?) \| (.*?) \|$', b, re.M)]
        r = re.search(r'\*\*추천: ([A-C])\.\*\* ?(.*)', b)
        assert len(opts) >= 2 and r, no
        out[no] = dict(title=title, what=what, ex=e.group(1).strip() if e else '', opts=opts, rec=r.group(1), reason=r.group(2).strip())
    assert list(out) == [f'IM-{n}' for n in range(859, 866)], list(out)
    return out

def entry(no, im, target, ref):
    q = questions()[im]
    why = (f'경위: 2026-12-19 choineiu24 계정이 탈퇴 회원 주문 정보 분리 보관을 구현하며 물은 구현 결정 {im}과 같은 질문이다(전체 경위·질문 목록은 구현 결정 IM-859, 원문 `tools/pdfgen/handoff/orig_2026-12-19-archive.md`). '
           f'설계 문서를 바꾸는 부분이라 이 번호로도 남긴다.\n\n무엇을 정하나: {q["what"]}\n\n예시: {q["ex"]}')
    return (no, q['title'], target, why, q['opts'], q['rec'], q['reason'], CHOICE.get(im, 'A'), ANS, ref)
