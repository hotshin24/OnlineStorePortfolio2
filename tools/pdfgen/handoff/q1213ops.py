"""2026-12-13 관리자 1차 화면 ③ 재고·운영 전 빈 곳 질문 원문(orig_2026-12-13-ops.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, 알림 NT-58~NT-59, 배치 BT-57)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 관리자 ② 커밋(`6647892`) 뒤 사용자 "다른 계정도 검토하고 설계 다음 작업 제안해." → 제안 A(관리자 화면 ③ 재고·운영) "a" → '
       '운영 화면 전에 설계·구현과 대조해 찾은 빈 곳 3개를 질문 1개 그룹으로 물음, 답 "a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-ops.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-ops.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:NT|BT)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = {'NT-58': 'A', 'NT-59': 'A', 'BT-57': 'A'}
def entry(no, target, ref):
    first = None if no == 'NT-58' else ('NT-58' if no.startswith('NT') else '알림 NT-58')
    return _entry(SECS, LIST, CTX, no, target, ANS[no], '"a, a, a" (그룹 1)', ref, first)
assert sorted(SECS) == sorted(ANS), sorted(SECS)
