"""2026-12-13 1차 주문 처리 기록 질문 원문(orig_2026-12-13-rec.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 주문 OC-376~OC-378)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 마케팅·전시·고객 지원 축별 커밋(`e656cbf`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해." → '
       '제안 A(1차 주문 처리 기록: 구현 IM-403·IM-405가 바꾸기 전 배송지를 남기지 않아 설계 OC-16 A와 다름) "a" → 질문 3개 1개 그룹, 답 "a, a, a", 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-rec.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-rec.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (OC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답:|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a" (그룹 1)', ref, None if no == 'OC-376' else 'OC-376')
assert sorted(SECS) == ['OC-376', 'OC-377', 'OC-378'], sorted(SECS)
