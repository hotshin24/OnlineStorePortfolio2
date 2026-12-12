"""2026-12-13 [일부 반영] 넘김 줄 중 1차에 걸린 남은 일 질문 원문(orig_2026-12-13-p1rest.md)을 결정 기록 튜플로 만든다 (hotshin24 계정).
choineiu24 계정이 같은 넘김 줄을 먼저 반영해(orig_2026-12-13-rest.md) 사용자 답 "a"로 겹치지 않는 세 질문만 번호를 바꿔 쓴다:
질문 때 IC-538 → IC-539(재고), PYC-216 → PYC-217(결제), NT-54 → NT-55(알림). 배치 BT-55는 PYC-217 A를 받는 작업 행이라 질문이 없다.
질문 때 PC-347(같은 결론)과 IC-539(`DLV_REQ:` 키, 그 계정 IC-538 A를 따름)는 쓰지 않는다. 경위·질문 목록은 재고 IC-539에 한 번만 붙인다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 hotshin24 계정. 상태 이력 보관 기간 커밋(`03bac21`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → '
       '제안 B(choineiu24 계정이 `61d1fb1`에서 [일부 반영]으로 남긴 넘김 줄 중 1차에 걸린 남은 일) "b" → 질문 5개 1개 그룹, 답 "b, a, a, a, a", 모두 추천안. '
       '반영 직전 choineiu24 계정이 같은 넘김 줄을 같은 번호(PC-347, IC-538, NT-54, PYC-216)로 먼저 묻고 반영 중인 것을 찾아 사용자에게 알렸고, 답 "a"로 정리했다: '
       '질문 때 PC-347(SKU UK를 2차에, 그 계정과 같은 결론)과 질문 때 IC-539(`DLV_REQ:` 키를 줄 취소 순번으로, 그 계정 IC-538 A의 누적 취소 수량과 충돌)는 쓰지 않고, '
       '겹치지 않는 세 질문은 그 계정 커밋 뒤 번호를 바꿨다(질문 때 IC-538 → IC-539, PYC-216 → PYC-217, NT-54 → NT-55). 질문 없이 반영하려던 세 가지(주문 옛 이름, 계약 서면 문장, 비회원 적립 제외)도 그 계정이 반영했다. '
       '아래 원문의 번호는 질문 때 번호 그대로다. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-p1rest.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13-p1rest.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:PC|IC|PYC|NT)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['IC-538', 'IC-539', 'NT-54', 'PC-347', 'PYC-216'], sorted(SECS)
OLD = {'IC-539': 'IC-538', 'PYC-217': 'PYC-216', 'NT-55': 'NT-54', 'BT-55': 'PYC-216'}  # 기록 번호 → 질문 때 번호 (BT-55는 결제 질문을 받는 작업 행)
def entry(no, target, ref):
    """모두 A(추천안). IC-539만 경위와 질문 목록을 붙이고 나머지는 재고 IC-539를 가리킨다."""
    e = _entry(SECS, LIST, CTX, OLD[no], target, 'A', '"b, a, a, a, a" (그룹 1, 질문 때 번호 ' + OLD[no] + ')', ref, None if no == 'IC-539' else '재고 IC-539')
    return (no,) + e[1:]
