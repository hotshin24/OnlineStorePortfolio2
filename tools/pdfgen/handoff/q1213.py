"""2026-12-13 창고 본 설계 넘김 받기 나머지 몫 질문 원문(orig_2026-12-13.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정).
재고(IC-533~IC-536)·창고(WC-267)·상품(PC-342~PC-343)·시스템(SY-68)·관리자(AD-35)·배치(BT-53)·알림(NT-51)·통계(ST-40)
결정 기록이 읽는다. q1212d.py와 같은 모양. 질문 목록은 처음 낸 15개와 그룹 2 때 바꾼 12개를 함께 옮긴다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 bellashoes24 계정. 생산·소싱 넘김 받기 커밋(`7c450ab`) 확인 뒤 사용자 "다른 계정 검토하고 설계 다음 작업 제안해" → '
       '제안 A(창고 본 설계 넘김 받기, 나머지 몫) "a" → 질문 15개 목록과 그룹 1(재고 IC-533~IC-536)을 묻고, 그룹 2를 준비하다가 생산·소싱 몫 3개(WC-268~WC-270)가 '
       '창고 본 설계 커밋(`2cc57d4`)으로 이미 반영된 것을 찾아 빼고 12개로 줄임(그룹 2 창고·상품 WC-267·PC-342~PC-343, 그룹 3 운영 기반·통계 SY-68·AD-35·BT-53·NT-51·ST-40). '
       '답 "a, a, a, a" / "a, a, a" / "a, a, a, a, a", 모두 추천안. 질문 사이에 choineiu24 계정이 창고 법률 검토를 커밋(`fa08b13`)해 창고 정책명세 [반영] 표시도 함께 함. '
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-13.md'), encoding='utf-8').read()
def _join(s):
    """선택지 표에서 첫 칸이 빈 이어지는 행(AD-35 A안·NT-51 A안의 목록)은 앞 행 방식 칸에 붙인다"""
    out = []
    for ln in s.split('\n'):
        if ln.startswith('| | ') and out and out[-1].startswith('|'):
            c = [x.strip() for x in ln.strip().strip('|').split(' | ')]
            p = [x.strip() for x in out[-1].strip().strip('|').split(' | ')]
            p[1] = p[1] + ' ' + c[1]
            out[-1] = '| ' + ' | '.join(p) + ' |'
        else:
            out.append(ln)
    return '\n'.join(out)
_S = _join(_S)
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:IC|PC|WC|SY|AD|BT|NT|ST)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^그룹 \d 답을|\Z)', _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**'); _j = _S.index('**바뀐 질문 목록**')
LIST = (_S[_i:_S.index('\n---', _i)].strip() + '\n\n[그룹 2 때 바꾼 목록]\n' + _S[_j:_S.index('\n---', _j)].strip())
_ANS = {1: '"a, a, a, a" (그룹 1)', 2: '"a, a, a" (그룹 2)', 3: '"a, a, a, a, a" (그룹 3)'}
def entry(no, target, ref):
    """IC-533은 경위·질문 목록을 붙이고, 나머지는 IC-533 경위를 가리킨다."""
    g = 1 if no[:2] == 'IC' else 2 if no[:2] in ('WC', 'PC') else 3
    return _entry(SECS, LIST, CTX, no, target, 'A', _ANS[g], ref, None if no == 'IC-533' else '재고 IC-533')
assert len(SECS) == 12, sorted(SECS)
