"""2026-12-13 구현이 앞서 간 주문 해석 질문 원문(orig_2026-12-13-oc373.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, 주문 OC-373~OC-375)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 1차 청약철회 환불 마무리 커밋(`2b9cb15`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해." → '
       '구현 결정 기록(IM-381~IM-418)의 [확인 필요]와 반영 해석을 설계 원본과 대조해 3곳을 찾아 제안 A "a" → 질문 3개 1개 그룹, 답 "b, a, a", 모두 추천안. '
       '기록 주: 질문의 `FREE_SHIPPING_THRESHOLD_AMT`는 정의서 이름 `FREE_DELIVERY_THRESHOLD_AMT`이고, 부분 반품 때 남은 상품으로 기준을 다시 보는 식은 OC-97 A에 이미 있었다. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-oc373.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-oc373.md'), encoding='utf-8').read())
# OC-373 표는 환불 금액 열 2개가 더 있어(6열) 결정 기록 형식(4열)에 맞게 방식 칸 끝에 붙인다 (원문 파일은 그대로)
def _six(m):
    c = [x.strip() for x in m.group(0).strip().strip('|').split('|')]
    return m.group(0) if len(c) != 6 else ('| 안 | 방식 (예시 ① 환불 · ② 환불) | 장점 | 단점 |' if c[0] == '안' else ('|---|---|---|---|' if set(c[0]) <= set('-') else f'| {c[0]} | {c[1]} (① {c[2]} · ② {c[3]}) | {c[4]} | {c[5]} |'))
_S = re.sub(r'^\|.*\|$', _six, _S, flags=re.M)
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (OC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**찾은 것**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = {'OC-373': 'B', 'OC-374': 'A', 'OC-375': 'A'}
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, ANS[no], '"b, a, a" (그룹 1)', ref, None if no == 'OC-373' else 'OC-373')
assert sorted(SECS) == sorted(ANS), sorted(SECS)
