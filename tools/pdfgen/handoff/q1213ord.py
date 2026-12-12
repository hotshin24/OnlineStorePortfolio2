"""2026-12-13 주문 사은품 예약 상태 질문 원문(orig_2026-12-13-freebie.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정).
주문(OC-362~OC-365, 질문 때 OC-361~OC-364)·재고(IC-537) 결정 기록이 읽는다. q1213stl.py와 같은 모양."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 정산 넘김 정리 커밋(`0e35f2a`)과 섞인 파일 되돌림 커밋(`b0f31df`) 뒤 사용자 "다른 계정 검토하고 다음 설계 진행 제안해" → '
       '설계 원본을 고치는 다른 계정은 없고 nif 계정이 실사 조정 구현(시드·`testdata/rows.py`)을 작업 중이라, 그 파일을 건드리지 않는 제안 A(주문 사은품 예약 상태, 재고 IC-395 A 넘김) "a" → '
       '질문 5개 1개 그룹, 답 "a, a, a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-freebie.md`. '
       '반영 전에 5시간 한도로 멈췄고, hotshin24 계정이 사용자 "bellashoes24에서 작업한 것 검토하고 이어서 작업 진행해"로 이어받았다. '
       '기록 주: 같은 시각 reviewelio24 계정의 "1차 빈 곳 메우기" 질문 목록이 OC-361(보관 센터 재고로 판 주문의 공급 시기 안내)을 먼저 써서, 사용자 답 A로 이 질문 4개를 OC-362~OC-365로 하나씩 밀었다. '
       '아래 질문 원문의 번호(OC-361~OC-364)는 질문 때 번호 그대로다.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-freebie.md'), encoding='utf-8').read()
RENUM = {'OC-361': 'OC-362', 'OC-362': 'OC-363', 'OC-363': 'OC-364', 'OC-364': 'OC-365'}
SECS = {RENUM.get(m.group(1), m.group(1)): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:OC|IC)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답은|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    """OC-362(질문 때 OC-361)는 경위·질문 목록을 붙이고, 나머지는 OC-362 경위를 가리킨다."""
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a, a, a" (그룹 1)', ref, None if no == 'OC-362' else '주문 OC-362')
assert sorted(SECS) == ['IC-537', 'OC-362', 'OC-363', 'OC-364', 'OC-365'], sorted(SECS)
