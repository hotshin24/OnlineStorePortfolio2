"""2026-12-13 관리자 1차 화면 ② 상품 전 빈 곳 질문 원문(orig_2026-12-13-mst.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, 상품 PC-353~PC-354)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 관리자 ① 커밋(`40093d7`) 뒤 사용자 "설계 다음 진행 작업 제안해" → 제안 A(관리자 화면 ② 상품) "a" → '
       '상품 마스터 화면 전에 설계·구현과 대조해 찾은 빈 곳 2개를 질문 1개 그룹으로 물음, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-mst.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-mst.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (PC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = {'PC-353': 'A', 'PC-354': 'A'}
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, ANS[no], '"a, a" (그룹 1)', ref, None if no == 'PC-353' else 'PC-353')
assert sorted(SECS) == sorted(ANS), sorted(SECS)
