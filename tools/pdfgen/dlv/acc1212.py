"""2026-12-12 배송 사고 보강 질문 원문(dlv/orig/accident_2026-12-12.md)을 결정 기록 튜플로 만든다 (DC-207~DC-222, choineiu24 계정).
표 나누기는 handoff/q1210.py의 것을 쓴다. DC-211 재확인은 반영 칸에 적는다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1210 import _entry
_S = open(os.path.join(HERE, 'orig', 'accident_2026-12-12.md'), encoding='utf-8').read()
CTX = ('경위: 2026-12-12 choineiu24 계정. 정산 화면·용어집 커밋(`2055b7f`) 뒤 사용자 "다른 계정 검토하고 설계 다음 진행 제안해" → '
       '제안 A(배송 사고 테이블 보강, 2026-12-04 사용자 지시 "7 배송 사고 테이블 진행은 스킵.. 2차에 진행할꺼니까 메모만 해놔."로 미룬 일) "a 진행해" → '
       '패턴 검토(축 6개, 세부 16개, 12-04 외부 검토 18개 제안과 그 뒤 결정 대조) → "진행해" → 질문 16개 3개 그룹, '
       '답 그룹 1 "a, a, a, a, a, a", 그룹 2 "a, b, a, a, a, a", 그룹 3 "a, b, a, a" (DC-214·DC-220만 B, 모두 추천안), '
       '반영 전 DC-211 재확인 "a". 12-04 메모의 질문 번호 DC-140~DC-147은 그 뒤 다른 결정에 쓰여 새 번호로 다시 냈다. '
       '원문 전체(패턴 검토 포함)는 `tools/pdfgen/dlv/orig/accident_2026-12-12.md`.\n\n')
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (DC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^# |\Z)', _S, re.S | re.M)}
_i = _S.index('# 배송 사고 보강: 질문 목록')
LIST = _S[_i:_S.index('\n---', _i)].strip()
_r = _S.index('### DC-211 재확인')
RECONF = _S[_r:_S.index('### 반영 범위', _r)].strip()
RECONF = '\n'.join(('(표 행) ' + ' · '.join(x.strip() for x in l.strip().strip('|').split('|')))
                   if l.startswith('|') else l for l in RECONF.split('\n') if not re.match(r'^\|[-| ]+\|$', l))
ANS = {**{f'DC-{n}': '"a, a, a, a, a, a" (그룹 1)' for n in range(207, 213)},
       **{f'DC-{n}': '"a, b, a, a, a, a" (그룹 2)' for n in range(213, 219)},
       **{f'DC-{n}': '"a, b, a, a" (그룹 3)' for n in range(219, 223)}}
SEL = {'DC-214': 'B', 'DC-220': 'B'}
def entry(no, target, ref):
    e = _entry(SECS, LIST, CTX, no, target, SEL.get(no, 'A'), ANS[no], ref, None if no == 'DC-207' else 'DC-207')
    return e
assert len(SECS) == 16, sorted(SECS)
