"""2026-12-13 정산 넘김 정리 질문 원문(orig_2026-12-13-stl.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정).
정산 결정 기록(WC-269~WC-272)이 읽는다. q1213b.py와 같은 모양. 같은 날 reviewelio24 계정의 q1213c.py와 이름을 나눴다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 창고 법률 검토 넘김 받기 알림·클레임 몫 커밋(`2b9cf17`) 뒤 사용자 "다른 계정 검토 후 다음 설계 진행 제안해" → '
       '다른 계정은 설계 원본을 고치지 않고(reviewelio24 계정 WC-268은 `5bd0edf`로 커밋), 정책명세에 남은 설계 넘김이 정산 몫 두 줄(창고 일괄 매각 WC-200 A, 프로모션 외부 적립 행사 코드 PM-28 A)뿐이라 제안 A(정산 넘김 정리) "a" → '
       '질문 4개 1개 그룹, 답 "a, a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-stl.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-stl.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:WC)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답은|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    """WC-269는 경위·질문 목록을 붙이고, 나머지는 WC-269 경위를 가리킨다."""
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a, a" (그룹 1)', ref, None if no == 'WC-269' else '정산 WC-269')
assert sorted(SECS) == ['WC-269', 'WC-270', 'WC-271', 'WC-272'], sorted(SECS)
