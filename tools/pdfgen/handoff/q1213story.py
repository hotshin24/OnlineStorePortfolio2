"""2026-12-13 상품 상세 이야기 콘텐츠(orig_2026-12-13-story.md)를 상품 결정 기록 튜플로 만든다 (nif 계정, 상품 PC-357, 구현 IM-438 A)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 nif 계정, 구현 단계 상품 상세 쪽 작업 중 사용자가 참고 상세페이지 캡처를 주고 콘텐츠를 더하라고 함. 구현 질문 IM-438~IM-441 중 IM-438 A가 상품 설계 변경이라 PC-357로 기록(답 "a", 추천안). '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-story.md`, 나머지 질문은 구현 결정 기록 IM-438~IM-441.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-story.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (PC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답:|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a"', ref, None)
