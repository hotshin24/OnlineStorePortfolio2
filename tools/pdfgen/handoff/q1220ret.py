"""2026-12-20 1차 고객 반품 신청 질문 원문(orig_2026-12-20-return.md)을 결정 기록 튜플로 만든다 (ddh096200 계정, 클레임 CL-107~CL-116, 고객센터 결정 기록에 이어 적음)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-20 ddh096200 계정. 사용자가 대용량 사이트에서 주문 20261220-SKTPJF를 구매 확정까지 해 본 뒤 반품 방법을 물음 → '
       '1차는 고객센터 접수뿐이라고 답함 → 사용자 "고객 반품도 1차에서 하자" → 질문 8개 1개 그룹, 답 "a, a, a, a, a, a, a, a" → '
       '반영 범위와 추가 질문 2개, 답 "a, a 진행해", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-20-return.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-20-return.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (CL-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^답:|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    ans = '"a, a 진행해" (추가 질문)' if no in ('CL-115', 'CL-116') else '"a, a, a, a, a, a, a, a" (그룹 1)'
    return _entry(SECS, LIST, CTX, no, target, 'A', ans, ref, None if no == 'CL-107' else 'CL-107')
assert sorted(SECS) == [f'CL-{i}' for i in range(107, 117)], sorted(SECS)
