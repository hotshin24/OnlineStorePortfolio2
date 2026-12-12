"""2026-12-12 사은품·운영자재 넘김 받기 질문 원문(orig_2026-12-12.md)을 결정 기록 튜플로 만든다.
재고(IC-525~IC-527)·배송(DC-204~DC-205)·주문(OC-358~OC-359)·프로모션(PM-151~PM-152, 리뷰 결정 기록 끝, PM-148~PM-150과 같은 자리)·상품(PC-339) 결정 기록이 읽는다."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from q1210 import make
CTX = ('경위: 2026-12-12 bellashoes24 계정. 창고 사은품·운영자재 품목 마스터 커밋(`14c4e0e`, WC-101~WC-128) 뒤 사용자 "다음 설계 작업 제안" → 제안 A(사은품·운영자재 넘김 받기) "a 진행" → '
       '질문 10개 2개 그룹(그룹 1 재고 IC-525~IC-527·배송 DC-204~DC-205, 그룹 2 주문 OC-358~OC-359·프로모션 PM-151~PM-152·상품 PC-339), 답 그룹 1 "a, a, a, a, a", 그룹 2 "a, a, a, a, a" (2026-12-12), 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-12.md`.\n\n')
_h = make('orig_2026-12-12.md', CTX)
G1 = ('IC-525', 'IC-526', 'IC-527', 'DC-204', 'DC-205')
def entry(no, target, ref):
    """IC-525는 경위·질문 목록을 붙이고, 나머지는 IC-525 경위를 가리킨다."""
    ans = '"a, a, a, a, a" (그룹 1)' if no in G1 else '"a, a, a, a, a" (그룹 2)'
    return _h(no, target, 'A', ans, ref, None if no == 'IC-525' else 'IC-525')
