"""2026-12-13 1차 관리자 메뉴와 역할별 권한 질문 원문(orig_2026-12-13c.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, AD-36~AD-45)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 창고·생산·소싱 화면 커밋(`5bd0edf`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → 제안 A(1차 관리자 메뉴와 역할별 권한 확정) "a," → '
       '질문 10개 3개 그룹, 답 그룹 1 "a, a, a, a", 그룹 2 "b, a, a", 그룹 3 "a, b, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13c.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13c.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (AD-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = dict(zip([f'AD-{n}' for n in range(36, 46)], 'AAAABAAABA'))
def entry(no, target, ref):
    n = int(no[3:]); g, a = (1, '"a, a, a, a"') if n < 40 else (2, '"b, a, a"') if n < 43 else (3, '"a, b, a"')
    return _entry(SECS, LIST, CTX, no, target, ANS[no], f'{a} (그룹 {g})', ref, None if no == 'AD-36' else 'AD-36')
assert sorted(SECS) == sorted(ANS), sorted(SECS)
