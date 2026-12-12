"""2026-12-12 생산·소싱 넘김 받기 질문 원문(orig_2026-12-12d.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정).
재고(IC-530~IC-532, 질문 때 IC-529~IC-531)·상품(PC-340~PC-341)·정산(WC-67~WC-72)·시스템(SY-66~SY-67)·관리자(AD-34)·배치(BT-52)·
알림(NT-50)·회원(C-290)·통계(ST-39) 결정 기록이 읽는다. q1212c.py와 같은 모양."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-12 bellashoes24 계정. 생산·소싱 설계 커밋(`bf9f402`, WC-201~WC-265) 뒤 사용자 "다른 계정 검토하고 설계 다음 작업 제안해" → '
       '제안 A(생산·소싱 넘김 받기) "a" → 질문 18개 3개 그룹(그룹 1 재고·상품 IC-529~IC-531·PC-340~PC-341, 그룹 2 정산 WC-67~WC-72, '
       '그룹 3 운영 기반·회원·통계 SY-66~SY-67·AD-34·BT-52·NT-50·C-290·ST-39), '
       '답 "a, a, a, a, a" / "a, a, a, a, a, a" / "a, a, a, a, a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-12d.md`. '
       '답을 받은 뒤 반영 전에 5시간 한도로 멈춘 것을 같은 날 hotshin24 계정이 사용자 "bellashoes24 계정에서 진행하던거 검토하고 이어서 진행해"로 이어 반영. '
       '기록 주: 질문 때 재고 번호는 IC-529~IC-531이었으나, 그사이 커밋 전 창고 본 설계(choineiu24 계정)가 IC-529(운영자재 원장 포장재 사용 집계 칸)를 먼저 써서 '
       '사용자 답 "IC-530~IC-532로 (추천)"으로 하나씩 밀었다(IC-529 → IC-530, IC-530 → IC-531, IC-531 → IC-532). 아래 질문 원문은 옛 번호 그대로다.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-12d.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:IC|PC|WC|SY|AD|BT|NT|ST|C)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^그룹 \d 답을|\Z)', _S, re.S | re.M)}
RENUM = {'IC-529': 'IC-530', 'IC-530': 'IC-531', 'IC-531': 'IC-532'}  # 창고 본 설계 IC-529와 겹쳐 밀음 (기록 주)
SECS = {RENUM.get(k, k): v for k, v in SECS.items()}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
_ANS = {1: '"a, a, a, a, a" (그룹 1)', 2: '"a, a, a, a, a, a" (그룹 2)', 3: '"a, a, a, a, a, a, a" (그룹 3)'}
def entry(no, target, ref):
    """IC-530(질문 때 IC-529)은 경위·질문 목록을 붙이고, 나머지는 IC-530 경위를 가리킨다."""
    g = 1 if no[:2] in ('IC', 'PC') else 2 if no[:2] == 'WC' else 3
    return _entry(SECS, LIST, CTX, no, target, 'A', _ANS[g], ref, None if no == 'IC-530' else '재고 IC-530')
assert len(SECS) == 18, sorted(SECS)
