"""2026-12-13 1차 배치 작업 목록 다시 맞추기 질문 원문(orig_2026-12-13-batjob.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, 배치 BT-58~BT-65)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 reviewelio24 계정. 구현이 앞서 간 주문 해석 커밋(`7115f7b`) 뒤 사용자 "다른 계정 검토하고 설계 다음 작업 제안해." → '
       '1차 작업 목록(BT-56 A, 49개)을 1차 테이블과 대조해 2차 테이블이나 이미 바뀐 흐름에 기대는 작업 7개를 찾아 제안 A "a" → 질문 8개 2개 그룹, 답 "a, a, a, a" / "a, a, a, a", 모두 추천안. '
       '기록 주: 출고 요청을 결제 완료 트랜잭션에서 만든다는 것은 설계(주문 OC-239 A, 주문 정책명세 서면 교부 항)에도 이미 있었고 배치 목록만 남아 있었다. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-batjob.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-batjob.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (BT-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**확인한 것**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    g = '그룹 1' if no in ('BT-58', 'BT-59', 'BT-60', 'BT-61') else '그룹 2'
    return _entry(SECS, LIST, CTX, no, target, 'A', f'"a, a, a, a" ({g})', ref, None if no == 'BT-58' else 'BT-58')
assert sorted(SECS) == [f'BT-{n}' for n in range(58, 66)], sorted(SECS)
