"""2026-12-13 넘김 줄 [반영] 표시 정리 질문 원문(orig_2026-12-13-hoff.md)을 결정 기록 튜플로 만든다 (choineiu24 계정). 배송 DC-230."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 choineiu24 계정. 1차 빈 곳 메우기 커밋(`1c3c3a3`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → '
       '제안 A(정책명세 넘김 줄 [반영] 표시 정리) "a" → 반영 표시가 없는 넘김 줄 63개를 받는 쪽 원본과 대조해 50줄에 [반영]·[일부 반영] 표시(그 뒤 2줄을 더 붙여 52줄), 빈 곳 1개를 질문, 답 "a", 추천안. '
       '기록 주: 처음에는 질문을 영어로 내 사용자 지적 "한국말로해라"로 같은 내용을 한국말로 다시 냄(아래 원문은 다시 낸 것). 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-hoff.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-hoff.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:DC)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('63줄을')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['DC-230'], sorted(SECS)
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a"', ref)
