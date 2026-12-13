"""2026-12-13 1차 청약철회 환불 마무리 질문 원문(orig_2026-12-13-wref.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, 결제 PYC-219, 알림 NT-60~NT-61)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 구현 넘김 2개 커밋(`cdaec75`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → "다시 검토하고 제안해." → '
       '1차 청약철회 경로를 전자상거래법 18조 원문과 구현 흐름에 맞춰 따라가 빈 곳 3개를 찾아 제안 A "a" → 질문 3개 1개 그룹, 답 "b, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-wref.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-wref.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:PYC|NT)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**찾은 빈 곳**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = {'PYC-219': 'B', 'NT-60': 'A', 'NT-61': 'A'}
def entry(no, target, ref):
    first = None if no == 'PYC-219' else '결제 PYC-219'
    return _entry(SECS, LIST, CTX, no, target, ANS[no], '"b, a, a" (그룹 1)', ref, first)
assert sorted(SECS) == sorted(ANS), sorted(SECS)
