"""2026-12-12 배송 사고 넘김 받기 질문 원문(orig_2026-12-12c.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정).
고객센터(CL-96~CL-98, 클레임 내용 포함)·정산(WC-64~WC-66)·시스템(SY-64~SY-65)·공통코드(CM-39)·배치(BT-51)·
알림(NT-49)·결제(PYC-215) 결정 기록이 읽는다. q1212b.py와 같은 모양."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-12 reviewelio24 계정. 배송 사고 보강 커밋(`b357eec`, DC-207~DC-222) 뒤 사용자 "다른 계정 검토하고 설계 다음 작업 제안" → '
       '제안 A(배송 사고 넘김 받기) "a" → 질문 12개 2개 그룹(그룹 1 클레임·고객센터 CL-96~CL-98·정산 WC-64~WC-66, '
       '그룹 2 시스템 SY-64~SY-65·공통코드 CM-39·배치 BT-51·알림 NT-49·결제 PYC-215), '
       '답 "a, a, a, a, a, a" / "a, a, a, a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-12c.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-12c.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:WC|PYC|SY|CM|BT|NT|CL)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('## 전체 질문 목록')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    """CL-96은 경위·질문 목록을 붙이고, 나머지는 CL-96 경위를 가리킨다."""
    g = '그룹 1' if no[:2] in ('CL', 'WC') else '그룹 2'
    return _entry(SECS, LIST, CTX, no, target, 'A', f'"a, a, a, a, a, a" ({g})', ref, None if no == 'CL-96' else '고객센터 CL-96')
assert len(SECS) == 12, len(SECS)
