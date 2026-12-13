"""2026-12-13 1차 브라우저 장바구니 질문 원문(orig_2026-12-13-cart.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 주문 OC-366~OC-369)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 구현이 앞서 간 설계 반영 커밋(`8d29e20`) 뒤 사용자 "다른 계정 검토하고 다음 설계 진행 제안해" → '
       '제안 A(1차 브라우저 장바구니: 1차 범위 1차-9 B "1차는 바로 구매만"과 구현 IM-339 A 브라우저 장바구니가 어긋남) "a" → 질문 4개 1개 그룹, 답 "a, a, a, a", 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-cart.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-cart.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (OC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a, a" (그룹 1)', ref, None if no == 'OC-366' else 'OC-366')
assert sorted(SECS) == ['OC-366', 'OC-367', 'OC-368', 'OC-369'], sorted(SECS)
