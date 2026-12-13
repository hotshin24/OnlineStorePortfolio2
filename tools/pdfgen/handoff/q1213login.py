"""2026-12-13 회원 가입·로그인·계정 찾기 화면 빈 곳 질문 원문(orig_2026-12-13-login.md)을 결정 기록 튜플로 만든다 (choineiu24 계정).
회원 C-294~C-296. 경위·질문 목록은 C-294에 한 번만 붙인다."""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import make
CTX = ('경위: 2026-12-13 choineiu24 계정. 사용자 "bellashoes24 계정 확인하고 프론트엔트 작업 전 마무리 해야할 설계 작업 더 있는지 찾아봐" → '
       '화면 설계 남은 일 제안 A(고객 화면부터) "a" → 가입·로그인·계정 찾기 화면을 그리기 전에 회원 설계에 값이 없는 곳 3개를 질문 3개 1개 그룹, '
       '답 "a, a, b", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-login.md`.\n\n')
_E = make('orig_2026-12-13-login.md', CTX)
SEL = {'C-294': 'A', 'C-295': 'A', 'C-296': 'B'}
def entry(no, target, ref):
    return _E(no, target, SEL[no], '"a, a, b" (그룹 1)', ref, None if no == 'C-294' else 'C-294')
CTX2 = ('경위: 2026-12-13 choineiu24 계정. 회원 C-294~C-296(경위는 회원 C-294) 답을 받아 가입·로그인·계정 찾기 화면을 그리던 중 재설정 링크 메일의 알림 종류가 없는 것을 찾아 '
        '질문 1개, 답 "a", 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-login2.md`.\n\n')
_E2 = make('orig_2026-12-13-login2.md', CTX2)
def entry2(no, target, ref):
    return _E2(no, target, 'A', '"a"', ref)
