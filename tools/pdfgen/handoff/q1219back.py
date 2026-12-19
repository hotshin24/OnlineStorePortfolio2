"""2026-12-19 1차 결제 범위를 다시 좁힌 질문(orig_2026-12-19-back.md)을 결정 기록 튜플로 만든다 (choineiu24 계정).
같은 질문을 결제 PYC-228, 회원 C-308, 알림 NT-71, 차수 차수-18이 함께 쓴다. 경위 전체는 PYC-228."""
import os, re
D = os.path.dirname(os.path.abspath(__file__))
T = open(os.path.join(D, 'orig_2026-12-19-back.md'), encoding='utf-8').read()
TURNS = [(a.strip(), b.strip()) for a, b in re.findall(r'^===== ([^\n]+)\n(.*?)(?=^===== |\Z)', T, re.S | re.M)]
_k = next(i for i, (r, t) in enumerate(TURNS) if t.startswith('아니요, 꼭 할 필요는'))
Q = TURNS[_k][1]
OPTS = [(m[0], m[1].replace('**', '').strip(), '-', '-') for m in re.findall(r'^\| \*\*([A-C])\*\* \| (.*?) \|$', Q, re.M)]
assert [o[0] for o in OPTS] == ['A', 'B', 'C'], OPTS
REASON = re.search(r'\*\*추천은 A입니다\.\*\* (.*)', Q).group(1).strip()
def _flat(t): return '\n'.join(re.sub(r'^#+ ', '', l) for l in t.split('\n')).replace('**', '')
CTX = '경위: 2026-12-19 choineiu24 계정. 아래는 대화 원문이다.\n\n' + '\n\n'.join(f'[{r}]\n{_flat(t)}' for r, t in TURNS)
ANS = '"a하는데.. 확실히 1차 백엔드 끝나는거야?" → 빠진 일 1개를 더 찾아 알린 뒤 "시작해", 추천안'
def entry(no, title, target, ref, first=False):
    why = CTX if first else '경위·질문 원문은 결제 PYC-228 경위(같은 질문). 원문 `tools/pdfgen/handoff/orig_2026-12-19-back.md`.'
    return (no, title, target, why, OPTS, 'A', REASON, 'A', ANS, ref)
