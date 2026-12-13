"""2026-12-13 고객 배송 조회 화면 전 빈 곳 질문 원문(orig_2026-12-13-eta.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, 배송 DC-231)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 관리자 결제·주문 화면 커밋(`a465038`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → 제안 C(고객 배송 조회 화면 대조) "c" → '
       '화면을 DC-230과 대조하다 찾은 빈 곳 1개를 질문, 답 "a", 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-eta.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-eta.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (DC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['DC-231'], sorted(SECS)
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a"', ref)
