"""2026-12-13 1차 통합 시나리오에서 찾은 작업 빈 곳 질문 원문(orig_2026-12-13-batjob2.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, 배치 BT-66~BT-68)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 1차 배치 작업 목록 다시 맞추기 커밋(`fb79e93`) 뒤 사용자 "다른 계정 검토하고 설계 단계 다음 진행 제안해." '
       '→ 제안 A(1차 통합 시나리오 문서) "a" → 1차 흐름을 따라가며 보존·파기 단계와 정책명세 차수를 1차 작업 목록과 대조해 빈 곳 3개를 찾아 '
       '질문 3개 1개 그룹, 답 "a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-batjob2.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-batjob2.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (BT-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**찾은 것**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a"', ref, None if no == 'BT-66' else 'BT-66')
assert sorted(SECS) == ['BT-66', 'BT-67', 'BT-68'], sorted(SECS)
