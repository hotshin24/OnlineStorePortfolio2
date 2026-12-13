"""2026-12-13 1차 테스트 데이터 맞추기 질문 원문(orig_2026-12-13-td.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 주문 OC-379~OC-381)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 1차 주문 처리 기록 커밋(`d05f456`) 뒤 사용자 "다른 계정 검토하고 설계 단계 다음 진행 제안해." → '
       '제안 A(1차 테스트 데이터 맞추기: 처리 기록 행이 2차 모양, 고객 취소·청약철회 사례 없음) "a" → 질문 3개 1개 그룹, 답 "a, a, a", 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-td.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-td.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (OC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답:|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a" (그룹 1)', ref, None if no == 'OC-379' else 'OC-379')
assert sorted(SECS) == ['OC-379', 'OC-380', 'OC-381'], sorted(SECS)
