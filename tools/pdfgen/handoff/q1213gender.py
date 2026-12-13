"""2026-12-13 성별 조건 공용 상품 재확인(orig_2026-12-13-gender.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 상품 PC-356, 대화 때 "PC-355 재확인")."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 1차 청약철회 경로 반영 뒤 확인 중, 구현 IM-363 B(답 "b", 성별 조건에서 공용은 All에서만)가 PC-355 A(공용은 두 성별 모두)와 어긋나 다시 물음, 답 "b", 추천안. '
       '대화에서는 "PC-355 재확인"으로 물었고 기록 번호는 PC-356(기록 주). 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-gender.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-gender.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (PC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답:|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'B', '"b"', ref, None)
