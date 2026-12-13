"""2026-12-13 확인 목록 1차 남은 항목 질문 원문(orig_2026-12-13-confirm.md)을 결정 기록 튜플로 만든다 (hotshin24 계정).
회원 C-292, 배치 BT-56, 알림 NT-56. 경위·질문 목록은 회원 C-292에 한 번만 붙인다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 hotshin24 계정. 1차 남은 일 마무리 커밋(`d61e900`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → '
       '제안 B(도메인 확인 목록 `CONFIRM`에 남은 1차 항목 정리) "b" → 1차 도메인 12곳의 열린 항목 74개를 분류(테이블 이름 10, 외부 확인 약 22, 2차 약 17, 이미 끝난 항목 약 22, 1차 결정 3)해 보이고 '
       '질문 3개 1개 그룹, 답 "a, a, a", 모두 추천안. 외부 확인 항목은 사용자 지시("포트폴리오라 5번은 굳이 확인할 필요 없다")로 남은 일에서 뺐다. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-confirm.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-confirm.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:C|BT|NT)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['BT-56', 'C-292', 'NT-56'], sorted(SECS)
def entry(no, target, ref):
    """모두 A(추천안). C-292만 경위와 질문 목록을 붙이고 나머지는 회원 C-292를 가리킨다."""
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a" (그룹 1)', ref, None if no == 'C-292' else '회원 C-292')
