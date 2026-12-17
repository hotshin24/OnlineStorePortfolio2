"""2026-12-17 재고 현재고 행·기초 재고 질문 원문(orig_2026-12-17-invrow.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 재고 IC-545~IC-547)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-17~18 bellashoes24 계정. 사용자 "다른 계정 검토하고 설계 1차 중 마무리 안 된거 작업 정리해줘." → 남은 일 A·B·C 보고 → A(주문 OC-382, 시스템 SY-79) 반영 뒤 "b 이어서 진행해" → '
       '재고 정책명세·정의서를 구현 결정 IM-619~IM-622의 반영 해석과 대조해 질문 3개 1개 그룹, 답 "a, a, a"(2026-12-18 자정 뒤), 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-17-invrow.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-17-invrow.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (IC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
_a = _S.index('질문을 낼 때 알린 말(원문)')
CTX += _S[_a:_i].strip() + '\n\n'
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a"', ref, None if no == 'IC-545' else 'IC-545')
assert sorted(SECS) == ['IC-545', 'IC-546', 'IC-547'], sorted(SECS)
