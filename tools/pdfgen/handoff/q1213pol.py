"""2026-12-13 1차 정책값 [미정] 정하기 질문 원문(orig_2026-12-13-policy.md)을 결정 기록 튜플로 만든다 (hotshin24 계정).
공통코드 CM-41~CM-51, 시스템 SY-70~SY-72, 회원 C-291. 경위·질문 목록은 CM-41에 한 번만 붙인다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 hotshin24 계정. 주문 사은품 예약 상태 커밋(`40912b1`) 뒤 사용자 "지금 1차 설계는 얼마나 진행된거야?" → "다음 설계 작업 제안해" → '
       '제안 A(1차 정책값 [미정] 정하기) "a" → 질문 15개 4개 그룹, 답 "a, a, a, a, a" / "a, a, a, a, a" / "a, a, a, a" / "a", 모두 추천안. '
       'reviewelio24 계정의 "1차 빈 곳 메우기"(CM-40 A로 구현 설정값 26개를 [예]로 적음)가 같은 정책값 파일을 고치는 중이라 그 계정 커밋(`1c3c3a3`) 뒤에 반영했다. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-policy.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-policy.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:CM|SY|C)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
GROUP = {**{f'CM-{n}': ('1', '"a, a, a, a, a"') for n in range(41, 46)}, **{f'CM-{n}': ('2', '"a, a, a, a, a"') for n in range(46, 51)},
         **{k: ('3', '"a, a, a, a"') for k in ('SY-70', 'SY-71', 'SY-72', 'C-291')}, 'CM-51': ('4', '"a"')}
assert sorted(SECS) == sorted(GROUP), sorted(SECS)
def entry(no, target, ref):
    """모두 A(추천안). CM-41만 경위와 질문 목록을 붙이고 나머지는 공통코드 CM-41을 가리킨다."""
    g, a = GROUP[no]
    return _entry(SECS, LIST, CTX, no, target, 'A', f'{a} (그룹 {g})', ref, None if no == 'CM-41' else '공통코드 CM-41')
