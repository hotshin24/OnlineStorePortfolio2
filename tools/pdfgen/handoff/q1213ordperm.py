"""2026-12-13 관리자 주문 화면 전 빈 곳 질문 원문(orig_2026-12-13-ordperm.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, AD-50~AD-51)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 관리자 화면 옛 기준 대조 커밋(`153e2ee`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해." → 제안 A(관리자 결제·주문 화면 대조) "a" → '
       '결제 화면을 고친 뒤 주문 화면 전에 찾은 빈 곳 2개를 질문 1개 그룹으로 물음, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-ordperm.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-ordperm.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (AD-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = {'AD-50': 'A', 'AD-51': 'A'}
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, ANS[no], '"a, a" (그룹 1)', ref, None if no == 'AD-50' else 'AD-50')
assert sorted(SECS) == sorted(ANS), sorted(SECS)
