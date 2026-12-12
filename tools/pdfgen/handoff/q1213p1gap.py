"""2026-12-13 1차 설계에 남은 빈 곳 메우기 질문 원문(orig_2026-12-13-p1gap.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정).
시스템 SY-69, 상품 PC-344~PC-346, 배송 DC-229, 주문 OC-361, 공통코드 CM-40. 경위·질문 목록은 SY-69에 한 번만 붙인다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 1차 관리자 메뉴와 역할별 권한 커밋(`e623dd0`) 뒤 사용자 "다음 설계 작업 제안해" → '
       '제안 A(1차 설계에 남은 빈 곳 메우기: 정책명세의 반영 표시 없는 넘김 줄과 구현 결정이 설계로 되넘긴 일) "a," → '
       '질문 7개 2개 그룹, 답 그룹 1 "a, a, a, a", 그룹 2 "a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-p1gap.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-p1gap.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:SY|PC|DC|OC|CM)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
G1 = ('SY-69', 'PC-344', 'PC-345', 'PC-346')
assert sorted(SECS) == sorted(G1 + ('DC-229', 'OC-361', 'CM-40')), sorted(SECS)
# 질문 때 번호 OC-361 그대로. 같은 시각 주문 사은품 예약 상태 질문(bellashoes24 계정)이 OC-361~OC-364를 OC-362~OC-365로 밀었다(커밋 40912b1)
def entry(no, target, ref):
    """모두 A(추천안). SY-69만 경위와 질문 목록을 붙이고 나머지는 시스템 SY-69를 가리킨다."""
    ans = '"a, a, a, a" (그룹 1)' if no in G1 else '"a, a, a" (그룹 2)'
    return _entry(SECS, LIST, CTX, no, target, 'A', ans, ref, None if no == 'SY-69' else '시스템 SY-69')
