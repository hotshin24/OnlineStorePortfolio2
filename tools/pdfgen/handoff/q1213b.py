"""2026-12-13 창고 법률 검토 넘김 받기(알림·클레임 몫) 질문 원문(orig_2026-12-13b.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정).
알림(NT-52~NT-53)·배치(BT-54)·고객센터 결정 기록의 클레임 몫(CL-102)이 읽는다. q1213.py와 같은 모양."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 창고 본 설계 넘김 받기 나머지 몫 커밋(`ce15564`) 뒤 사용자 "다른 계정 확인하고 다음 설계 작업 제안해" → '
       '제안 A(창고 법률 검토 넘김 중 알림·클레임 몫, 정산 몫(일괄 매각 계정)은 reviewelio24 계정이 정산 원본을 고치는 중이라 그 커밋 뒤) "a" → '
       '넘김 줄의 알림 2종 말고도 창고 WC-147 A 첫 알림(7일)의 알림 종류와 이 알림들을 보낼 배치 작업이 없는 것을 찾아 질문 4개 1개 그룹으로 물음, 답 "a, a, a, a", 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13b.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13b.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:NT|BT|CL)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답은|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    """NT-52는 경위·질문 목록을 붙이고, 나머지는 NT-52 경위를 가리킨다."""
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a, a" (그룹 1)', ref, None if no == 'NT-52' else '알림 NT-52')
assert sorted(SECS) == ['BT-54', 'CL-102', 'NT-52', 'NT-53'], sorted(SECS)
