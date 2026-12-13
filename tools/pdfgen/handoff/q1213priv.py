"""2026-12-13 1차 이용약관·개인정보 처리방침 내용 설계 질문 원문(orig_2026-12-13-priv.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 고객센터 CL-105~CL-106, 회원 C-300)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 상품 상세 화면 커밋(`d497022`) 뒤 사용자 "다른 계정 참고해 다음 설계 작업 제안해" → '
       '제안 A(1차 이용약관·개인정보 처리방침 정적 쪽의 내용 설계) "a" → 질문 3개 1개 그룹, 답 "a, a, a", 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-priv.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-priv.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:CL|C)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^답:|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a" (그룹 1)', ref, None if no == 'CL-105' else '고객센터 CL-105')
assert sorted(SECS) == ['C-300', 'CL-105', 'CL-106'], sorted(SECS)
