#!/usr/bin/env python3
# 질문.txt → 질문모음_답대기.md. 형식이 빠지면 멈춘다. (9번 세션)
import os, re
H = os.path.dirname(os.path.abspath(__file__)); G = []
for l in open(os.path.join(H, '질문.txt')):
    l = l.rstrip('\n')
    if l[0] == '#': G.append((l[1:], []))
    elif l[0] == '@': q = dict(no=l[1:].split(' | ')[0], t=l.split(' | ')[1], o=[]); G[-1][1].append(q)
    elif re.match('[ABC] ', l): p = l[2:].split(' | '); assert len(p) == 3, l; q['o'].append((l[0], *p))
    elif l.startswith('덧붙임: '): q.setdefault('x', []).append(l[5:].split(' | '))
    else: k, v = l.split(': ', 1); q[{'무엇': 'w', '예시': 'e', '추천': 'r'}[k]] = v
Q = [q for _, qs in G for q in qs]
assert len({q['no'] for q in Q}) == len(Q)
for q in Q: assert {'w', 'e', 'r'} <= q.keys() and len(q['o']) >= 2 and len(q['r']) > 9 and q['r'][:2] == 'A.', q['no']
o = [f'# 3차 재설계: 답을 기다리는 질문 {len(Q)}개 (9번 세션, 2026-12-24)\n',
 '추천은 모두 A다. **답을 받기 전에는 어느 것도 확정이 아니다.** 답은 그룹마다 순서대로 적으면 된다. 예: 그룹 1 `a, a, a, a, a`\n',
 '이미 정한 결정을 바꾸는 질문은 3개다: C-402(C-249 A), SY-101(SY-22 B), CL-204(CL-77 A). 공통 규칙 5(1:1 분리)의 예외 승인을 함께 묻는 질문은 2개다: PM-407, CL-201.\n',
 '다른 차수의 질문과 함께 볼 것은 2개다: PC-401(4차 WC-430), PM-408(2차 PYC-229·PYC-230). 연결표는 `docs/db/통합검토_2~4차/04_결정질문_연결표.md`에 있다.\n',
 '20칸 기준을 맞추려면 업무를 넓혀야 해서 B(예외)도 충분히 맞는 답인 질문은 3개다: C-403, SY-101, PM-409.\n',
 '칸 수는 시스템 컬럼을 포함한 전체다. 테이블마다 최종 칸 목록은 `초안_*.md`에 있다.\n']
for g, qs in G: o += [f'## 그룹 {g} ({len(qs)}개)\n', *[f"{i}. {q['no']} {q['t']}" for i, q in enumerate(qs, 1)], '']
o.append('---\n')
for g, qs in G:
    o.append(f'## 그룹 {g}\n')
    for q in qs:
        o += [f"### {q['no']}. {q['t']}\n", f"**무엇을 정하나:** {q['w']}\n", f"**예시:** {q['e']}\n", '| 선택지 | 방식 | 장점 | 단점 |', '|---|---|---|---|']
        o += [f"| {'**A (추천)**' if a == 'A' else a} | {b} | {c} | {d} |" for a, b, c, d in q['o']]
        o += ['', f"**추천 이유:** {q['r'][2:].strip()}\n", *(['**함께 정할 것** (사용자 방향 a, b, a는 2026-12-24에 받은 것이고 최종 승인 전)\n', *[f'{n}. {t} {e}\n   - {a}\n   - {b}' for n, (t, e, a, b) in enumerate(q['x'], 1)], ''] if 'x' in q else []), '**답:** \n']
open(os.path.join(H, '../질문모음_답대기.md'), 'w').write('\n'.join(o)); print(len(Q), [len(q) for _, q in G])
