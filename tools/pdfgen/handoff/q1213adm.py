"""2026-12-13 관리자 1차 화면 ① 전 빈 곳 질문 원문(orig_2026-12-13-adm.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, AD-47~AD-49)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 고객 화면 마무리 커밋(`ff5c842`) 뒤 사용자 "다음 설계 작업 진행 제안해" → 제안 A(관리자 1차 화면, 3번에 나눔) "a" → '
       '① 로그인·계정·역할 화면 전에 설계·구현과 대조해 찾은 빈 곳 3개를 질문 1개 그룹으로 물음, 답 "a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-adm.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-adm.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (AD-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = {'AD-47': 'A', 'AD-48': 'A', 'AD-49': 'A'}
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, ANS[no], '"a, a, a" (그룹 1)', ref, None if no == 'AD-47' else 'AD-47')
assert sorted(SECS) == sorted(ANS), sorted(SECS)
