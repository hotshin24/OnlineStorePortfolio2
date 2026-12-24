# 상품평을 숨기는 까닭이 겹칠 때 (모형, 23번). PM-427 A의 확정 조건: 다른 신고·삭제·권리침해 사유가 하나라도 남으면 저절로 다시 보이지 않는다.
# 까닭 네 개가 생기고 풀리는 모든 차례를 따라가, 끝과 중간의 모든 순간에 "보임 ⇔ 남은 까닭이 없음"인지 본다.
# 진행 중인 노출 제한은 상품평마다 한 행뿐이라, 뒤에 생긴 까닭을 풀 때 다시 읽지 않으면 잊는다.
from collections import Counter
KO = {'R': '5명 신고', 'r': '신고 기각', 'D': '배송 완료 취소', 'd': '다시 배송 완료', 'A': '관리자 숨김', 'a': '관리자가 다시 보임', 'X': '권리침해로 가림', 'x': '가림을 풂'}
def publish(s, how, e):
    """다시 보이려 할 때. how: 어느 문서의 확인 목록을 쓰나"""
    if how == '18번 목록': s['now'] = 'D' if 'D' in s['live'] else None                                  # 남은 수량, 받은 수량, 열린 임시조치
    elif how == '9번 목록': s['now'] = 'D' if 'D' in s['live'] else (s['old'].pop() if s['old'] else None)   # 거기에 "대체된 제한이 남지 않음"
    elif how.startswith('확정표'):                                                                                   # 상품평_확정표 5장: 다시 배송 완료는 신고 5명까지, 그 밖에는 9번 목록
        s['now'] = 'X' if 'X' in s['live'] else s['old'].pop() if s['old'] else 'D' if 'D' in s['live'] else 'R' if (e == 'd' or how == '확정표(031ad985)') and 'R' in s['live'] else None
    else: s['now'] = next((k for k in 'XARD' if k in s['live']), None)                                    # 남은 까닭을 모두 다시 읽음
def step(s, e, how):
    s = dict(s, live=set(s['live']), old=list(s['old'])); k = e.upper()
    if how in ('확정표(3986e332)', '확정표(031ad985)') and e == 'a' and 'R' in s['live']: return None      # 관리자의 다시 보이기도 처리 전 신고가 5명이면 막는다
    if e == k:
        if e == 'A' and s['now'] == 'X': return None                       # 임시조치 중에는 관리자 숨김으로 바꾸지 않는다고 본다
        s['live'].add(k)
        if s['now'] is None: s['now'] = k
        elif k in 'AX': s['old'].append(s['now']); s['now'] = k             # 관리자와 권리침해는 앞 제한을 대체한다. 신고와 배송은 새 행을 넣지 않는다
    else:
        if e in 'ax' and s['now'] != k: return None                        # 사람이 푸는 것은 지금 걸린 제한만
        s['live'].discard(k); s['old'] = [x for x in s['old'] if x != k] if how != '18번 목록' else s['old']
        if s['now'] == k: publish(s, how, e)
    return s
def walk(how):
    n = 0; leak = Counter(); over = 0; ex = {}; auto = 0
    def go(s, path, left):
        nonlocal n, over, auto
        n += 1; vis = s['now'] is None
        if vis and s['live']: leak[''.join(sorted(s['live']))] += 1; k = ''.join(sorted(s['live'])); ex[k] = min(ex.get(k, path), path, key=len); auto += path[-1] == 'd'
        if not vis and not s['live']: over += 1
        for e in left:
            t = step(s, e, how)
            if t: go(t, path + e, [x for x in left if x != e] + ([e.lower()] if e.isupper() else []))
    go({'now': None, 'live': set(), 'old': []}, '', list('RDAX')); return n, leak, over, ex, auto
if __name__ == '__main__':
    for how in ('18번 목록', '9번 목록', '확정표', '확정표(3986e332)', '확정표(031ad985)', '모두 다시 읽음'):
        n, leak, over, ex, auto = walk(how); print(f'{how}: 상황 {n:,}개 | 까닭이 남았는데 보임 {sum(leak.values()):,} (그 순간이 다시 배송 완료로 저절로 보인 것 {auto:,}) | 까닭이 없는데 숨음 {over:,}')
        for k, p in sorted(ex.items(), key=lambda x: len(x[1]))[:4]: print(f'   남은 까닭 {"·".join(KO[c] for c in k)}: {" → ".join(KO[c] for c in p)}')
