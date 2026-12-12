"""2026-12-12 창고 본 설계 넘김 받기(배송·클레임 몫) 질문 원문(orig_2026-12-12e.md)을 결정 기록 튜플로 만든다 (choineiu24 계정).
배송(DC-223~DC-228)·고객센터 결정 기록(클레임 내용 CL-99~CL-101)이 읽는다. q1212c.py와 같은 모양.
원문 추천 줄은 "**추천: A.**" 형식이라 파서(q1210._split)가 읽는 "**추천 A.**"로 바꿔 읽는다(글자는 그대로)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry, _RX
CTX = ('경위: 2026-12-12 choineiu24 계정. 창고 본 설계 커밋(`2cc57d4`, WC-129~WC-194) 뒤 사용자 "다른 계정 검토하고 설계 다음 작업 제안해" → '
       '제안 A(창고 본 설계 넘김 받기의 배송·클레임 몫, 나머지 도메인은 진행 중인 생산·소싱 넘김 세션과 겹쳐 뒤로) "a" → 질문 9개 2개 그룹(그룹 1 배송 DC-223~DC-228, 그룹 2 클레임 CL-99~CL-101), '
       '답 "a, a, a, a, a, a/ a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-12e.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-12e.md'), encoding='utf-8').read().replace('**추천: ', '**추천 ')
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(_RX, _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    """DC-223은 경위·질문 목록을 붙이고, 나머지는 DC-223 경위를 가리킨다."""
    ans = '"a, a, a, a, a, a" (그룹 1)' if no.startswith('DC') else '"a, a, a" (그룹 2)'
    return _entry(SECS, LIST, CTX, no, target, 'A', ans, ref, None if no == 'DC-223' else '배송 DC-223')
assert len(SECS) == 9, len(SECS)
