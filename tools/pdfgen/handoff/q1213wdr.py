"""2026-12-13 1차 청약철회 경로 질문 원문(orig_2026-12-13-wdr.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 주문 OC-370~OC-371, 결제 PYC-218, 고객센터 CL-104, 재고 IC-544)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 1차 브라우저 장바구니 커밋(`11b4b96`) 뒤 사용자 "다른 계정 검토하고 다음 설제 진행 제안해" → '
       '제안 A(1차 청약철회 경로: 1차 결제 취소 경로가 결품·이상 승인뿐이라 전자상거래법 17조 청약철회·13조 2항 안내가 1차 설계에 없음) "a" → 질문 4개 1개 그룹, 답 "a, a, a, a", 모두 추천안. '
       '반영 전 OC-371 A의 "반품 입고·검수 사유를 1차로"가 재고 원장 처리 칸 CHECK와 충돌해 IC-544를 따로 물어 답 "a", 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-wdr.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-wdr.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:OC|PYC|CL|IC)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답:|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    ans = '"a" (추가 질문)' if no == 'IC-544' else '"a, a, a, a" (그룹 1)'
    return _entry(SECS, LIST, CTX, no, target, 'A', ans, ref, None if no == 'OC-370' else '주문 OC-370')
assert sorted(SECS) == ['CL-104', 'IC-544', 'OC-370', 'OC-371', 'PYC-218'], sorted(SECS)
