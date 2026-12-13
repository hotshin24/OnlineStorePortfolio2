"""2026-12-13 프론트엔드 구현이 앞서 간 설계 반영 질문 원문(orig_2026-12-13-fe.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정).
전시(리뷰 기록 끝) PM-153, 고객센터 CL-103, 회원 C-299, 상품 PC-355(질문 때 PC-353, reviewelio24 계정 커밋 뒤 반영)가 읽는다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 관리자 ① 커밋(`40093d7`) 뒤 사용자 "다른 계정 검토하고 설계 다음 진행 제안해." → '
       '제안 B(구현이 앞서 간 설계 반영: 고객 앱 공통 레이아웃·메인 구현 결정 IM-347~IM-359, 구현 계정 커밋 전) "b" → 질문 4개 1개 그룹, 답 "a, a, a, a", 모두 추천안. '
       '반영 전 reviewelio24 계정이 같은 시각 상품 PC-353·PC-354를 쓰고 상품 원본을 고치는 중인 것을 찾아 다시 물어 답 "a": '
       '성별 조건은 PC-355로 번호를 바꿔 그 계정 커밋 뒤 반영, 나머지 3개를 먼저 반영(기록 주: 질문 때 상품 번호는 PC-353). '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-fe.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-fe.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:PC|PM|CL|C)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    """PM-153은 경위·질문 목록을 붙이고, 나머지는 전시 PM-153 경위를 가리킨다."""
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a, a" (그룹 1)', ref, None if no == 'PM-153' else '전시 PM-153')
assert sorted(SECS) == ['C-299', 'CL-103', 'PC-355', 'PM-153'], sorted(SECS)
