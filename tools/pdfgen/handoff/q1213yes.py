"""2026-12-13 남은 [예] 값 확정 질문 원문(orig_2026-12-13-yes.md)을 결정 기록 튜플로 만든다 (hotshin24 계정).
상품 PC-349, 시스템 SY-77, 회원 C-293. 경위·질문 목록은 상품 PC-349에 한 번만 붙인다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 hotshin24 계정. 회원 정의서 빌드 수정 커밋(`e08c378`) 뒤 사용자 "다른 계정 검토하고 다음 설계 제안" → '
       '제안 B(공통코드 밖에 남은 1차 [예] 값 확정) "b" → 상품 2·시스템 2·회원 1개를 찾아 질문 3개 1개 그룹, 답 "a, a, a", 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-yes.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-yes.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:PC|SY|C)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['C-293', 'PC-349', 'SY-77'], sorted(SECS)
def entry(no, target, ref):
    """모두 A(추천안). PC-349만 경위와 질문 목록을 붙이고 나머지는 상품 PC-349를 가리킨다."""
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a" (그룹 1)', ref, None if no == 'PC-349' else '상품 PC-349')
