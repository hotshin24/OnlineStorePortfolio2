"""2026-12-13 1차 고객 취소·청약철회 반품 구현 질문 원문(orig_2026-12-13-oc372.md)에서 주문 OC-372를 결정 기록 튜플로 만든다
(choineiu24 계정 질문, wyffashion 계정 반영). 같은 원문의 구현 결정은 impl/decision.txt IM-386~IM-394 (질문 때 번호 IM-381~IM-389)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 choineiu24 계정(구현). 회원 계정 마무리 커밋(`cd4dcf4`) 뒤 사용자 "다른 계정 검토하고 백엔드 구현 다음 작업 제안해" → '
       '제안 A(1차 고객 취소·청약철회와 DB 파일 맞추기) "a" → 구현 질문 사이에 설계 빈 곳 하나를 주문 결정 번호로 물음(질문 11개 4개 그룹, 이 질문은 그룹 3), '
       '그룹 3 답 "a, a, a, a"(OC-372 A, 추천안). 답을 받은 직후 5시간 한도로 멈춘 것을 wyffashion 계정이 사용자 "choineiu24 계정 검토하고 이어서 작업해"로 반영. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-oc372.md`(구현 결정은 IM-386~IM-394, 질문 때 번호 IM-381~IM-389).\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-oc372.md'), encoding='utf-8').read().replace('**추천: ', '**추천 ')  # 원문 추천 줄 형식을 파서 형식으로
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:OC|IM)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('## 전체 질문 목록')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a, a, a" (그룹 3의 첫 답)', ref)
assert 'OC-372' in SECS, sorted(SECS)
