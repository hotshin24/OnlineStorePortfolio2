"""2026-12-25에 사용자가 승인한 2차 규칙을 정책명세 끝에 한 장으로 더한다 (8번). 글은 p2_answers.txt.
앞 조항과 다르면 이 장이 새 규칙이다. 서버가 만들어져 확인되면 그 항을 원래 조로 옮기고 여기서 뺀다. 새 장이 맨 끝이라 앞 조항의 P1·PN 번호는 바뀌지 않는다."""
import os
TITLE = '2차에서 달라지는 규칙'
def load():
    out, cur = {}, None
    for n, line in enumerate(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'p2_answers.txt'), encoding='utf-8'), 1):
        line = line.strip()
        if not line or line.startswith('//'): continue
        if line.startswith('## '): cur = out.setdefault(line[3:], [])
        elif line.startswith('# '): cur.append((line[2:], []))
        else:
            t, sep, b = line.rpartition(' || '); assert sep, (n, line[:60]); cur[-1][1].append((t, b))
    return out
_A = load()
def add(P, module):
    """문서 끝에 장 하나를 더한다. 이미 있으면 그대로"""
    if module in _A and not any(c[0] == TITLE for c in P):
        head = ('읽는 법', [('이 장은 2026-12-25에 사용자가 승인한 2차 규칙이다. 앞 조항과 다르면 이 장이 맞다. 서버와 화면은 만들고 시험하는 중이며, 지금 사이트에는 아직 없다. 숫자는 관리자 화면에서 바꿀 수 있는 정책값의 처음 값이고, "화면에서 바꾸지 못한다"고 적은 것만 예외다.', 'CM-59 A')])
        P.append((TITLE, [head] + _A[module]))
    return P
