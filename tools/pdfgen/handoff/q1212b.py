"""2026-12-12 정산 넘김 받기 질문 원문(orig_2026-12-12b.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정).
정산(WC-59~WC-63)·결제(PYC-212~PYC-214)·주문(OC-360)·배송(DC-206)·재고(IC-528)·관리자(AD-32~AD-33)·
배치(BT-49~BT-50)·시스템(SY-62~SY-63)·회원(C-289) 결정 기록이 읽는다. 표 나누기는 q1210.py의 것을 쓴다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-12 reviewelio24 계정. 정산 설계 커밋(`ec9e631`, WC-14~WC-58) 뒤 사용자 "다른 계정 검토하고 다음 작업 제안" → '
       '제안 A(정산 넘김 받기) "a" → 질문 18개 3개 그룹(그룹 1 정산 WC-59~WC-63, 그룹 2 결제 PYC-212~PYC-214·주문 OC-360·배송 DC-206·재고 IC-528, '
       '그룹 3 관리자 AD-32~AD-33·배치 BT-49~BT-50·시스템 SY-62~SY-63·회원 C-289), '
       '답 그룹 1 "a, a, a, a, b", 그룹 2 "a, a, b, a, a, a", 그룹 3 "a, a, a, a, a, a, a" (2026-12-12), 모두 추천안. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-12b.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-12b.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:WC|PYC|OC|DC|IC|AD|BT|SY|C)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('## 질문 목록')
LIST = _S[_i:_S.index('\n---', _i)].strip()
ANS = {'WC': '"a, a, a, a, b" (그룹 1)', 'PYC': '"a, a, b, a, a, a" (그룹 2)', 'AD': '"a, a, a, a, a, a, a" (그룹 3)'}
ANS.update({k: ANS['PYC'] for k in ('OC', 'DC', 'IC')}); ANS.update({k: ANS['AD'] for k in ('BT', 'SY', 'C')})
def entry(no, target, ref):
    """WC-59는 경위·질문 목록을 붙이고, 나머지는 WC-59 경위를 가리킨다."""
    sel = 'B' if no in ('WC-63', 'PYC-214') else 'A'
    return _entry(SECS, LIST, CTX, no, target, sel, ANS[no.split('-')[0]], ref, None if no == 'WC-59' else '정산 WC-59')
assert len(SECS) == 18, len(SECS)
