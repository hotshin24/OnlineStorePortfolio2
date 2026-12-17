"""2026-12-18 1차 재고 보관 정리 작업 질문 원문(orig_2026-12-18-invpurge.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 배치 BT-76, 재고 IC-548)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-18 bellashoes24 계정. 사용자 "다른 계정 검토하고 설계 1차 중 마무리 안 된거 작업 정리해줘." → 남은 일 A·B·C 보고 → A·B 반영·커밋(`044c1fd9`) 뒤 "c 진행해" → '
       '재고 정의서의 삭제 칸과 1차 배치 작업 목록(45개)을 대조해 질문 2개 1개 그룹, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-18-invpurge.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-18-invpurge.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:BT|IC)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
_a = _S.index('질문을 낼 때 알린 말(원문)')
CTX += _S[_a:_i].strip() + '\n\n'
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a"', ref, None if no == 'BT-76' else '배치 BT-76')
assert sorted(SECS) == ['BT-76', 'IC-548'], sorted(SECS)
