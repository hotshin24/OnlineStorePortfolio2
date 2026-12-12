"""2026-12-13 상태 이력 보관 기간 질문 원문(orig_2026-12-13-sthist.md)을 결정 기록 튜플로 만든다 (hotshin24 계정).
시스템 SY-73~SY-76. 경위·질문 목록은 SY-73에 한 번만 붙인다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 hotshin24 계정. 1차 정책값 커밋(`66d883d`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → '
       '제안 B(상태 이력 보관 기간 정하기) "b" → 질문 4개 1개 그룹, 답 "a, a, a, a", 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-sthist.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-sthist.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (SY-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['SY-73', 'SY-74', 'SY-75', 'SY-76'], sorted(SECS)
def entry(no, target, ref):
    """모두 A(추천안). SY-73만 경위와 질문 목록을 붙이고 나머지는 SY-73을 가리킨다."""
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a, a" (그룹 1)', ref, None if no == 'SY-73' else 'SY-73')
