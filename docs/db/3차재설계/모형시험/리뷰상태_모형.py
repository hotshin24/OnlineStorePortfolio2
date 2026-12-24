#!/usr/bin/env python3
# 리뷰·노출 제한·문의·파기의 상태 전이를 모든 순서로 돌려 본다 (9번 세션). DB를 쓰지 않는 논리 모형이다.
# 실행: python3 docs/db/3차재설계/모형시험/리뷰상태_모형.py
# 상태: st 리뷰 상태, why 진행 중 제한의 사유, prev 밀려난 사유, lock 복구할 수 없는 사유(반품·제재), rights 열린 권리침해 요청,
#       obj 이의 접수, mem 작성자 연결, inq 문의 행, body 본문, tmp 임시조치 만료
from collections import namedtuple, deque
S = namedtuple('S', 'st why prev lock rights obj mem inq body')
PUB, HID, WDEL, ADEL, PURGE, GONE = '게시', '숨김', '작성자 삭제', '관리자 삭제', '파기 중', '행 없음'
START = S(PUB, None, None, False, False, False, True, False, True)
def steps(s, fixed):
    """(사건, 다음 상태). fixed=False는 처음 초안처럼 따로 확인하지 않는 경우"""
    live, out = s.st in (PUB, HID), []
    def show(x):  # 다시 게시하려 할 때
        if not fixed: return x._replace(st=PUB, why=None, prev=None, obj=False)
        if x.lock: return x._replace(st=HID, why='반품·제재', prev=None, obj=False)
        if x.rights: return x._replace(st=HID, why='권리침해', obj=False)
        if x.prev: return x._replace(st=HID, why=x.prev, prev=None, obj=False)
        return x._replace(st=PUB, why=None, obj=False)
    if s.st == PUB: out.append(('신고 누적·관리자 숨김', s._replace(st=HID, why='위반')))
    if live and not s.lock:
        out.append(('반품 완료·제재', s._replace(st=HID, why=s.why if (s.why == '권리침해' and fixed) else '반품·제재', lock=True)))
    if live and not s.rights and not s.inq:
        n = s._replace(rights=True, inq=True)
        if s.st == PUB: n = n._replace(st=HID, why='권리침해')
        elif fixed: n = n._replace(why='권리침해', prev=s.why if s.why == '위반' else None, obj=False)
        out.append(('권리침해 요청 접수', n))
    if s.st == HID and s.mem and s.why != '반품·제재': out.append(('이의 접수', s._replace(obj=True)))
    if s.st == HID and s.obj:
        out.append(('이의 인정', show(s._replace(rights=False) if s.why == '권리침해' else s)))
        out.append(('이의 기각', s._replace(st=ADEL, why='삭제 확정', rights=False, obj=False)))
    if s.st == HID and s.why == '위반' and not s.obj: out.append(('관리자 복구', show(s)))
    if s.st == HID and s.rights and (s.why == '권리침해' or not fixed):
        out.append(('권리침해 아님으로 판단', show(s._replace(rights=False))))
        if not s.obj: out.append(('30일 만료', s._replace(st=ADEL, why='삭제 확정', rights=False)))
    if live: out.append(('작성자 삭제', s._replace(st=WDEL, why=None, prev=None, rights=False, obj=False)))
    if s.st == HID: out.append(('관리자 삭제', s._replace(st=ADEL, why='삭제 확정', rights=False, obj=False)))
    if s.mem and s.st != GONE: out.append(('회원 탈퇴', s._replace(mem=False)))
    if s.st in (WDEL, ADEL) and s.body: out.append(('본문 비움', s._replace(body=False)))
    if s.inq and not s.rights: out.append(('문의 파기', s._replace(inq=False)))
    if s.st not in (PURGE, GONE) and not s.inq:
        out.append(('주문 10년 파기 시작', s._replace(st=PURGE if fixed else PUB, why=None, prev=None, obj=False, rights=False)))
    if s.st == PURGE: out.append(('행 삭제', s._replace(st=GONE)))
    if not fixed and s.st in (WDEL, ADEL): out.append(('늦게 끝난 이의 인정(이전 상태를 안 봄)', s._replace(st=PUB, why=None)))
    return out
def check(path):
    bad = []
    for i, (e, s) in enumerate(path):
        p = path[i - 1][1] if i else None
        if s.st == PUB and p:
            if p.st in (WDEL, ADEL, PURGE): bad.append('끝난 리뷰가 다시 게시됨')
            elif p.st == HID and (s.lock or p.lock): bad.append('반품·제재 리뷰가 다시 게시됨')
            elif p.st == HID and s.rights: bad.append('권리침해 요청이 열린 채 다시 게시됨')
            elif p.st == HID and p.prev and p.why == '권리침해': bad.append('앞선 위반이 남았는데 다시 게시됨')
            elif p.st == HID and e == '주문 10년 파기 시작': bad.append('파기하면서 숨긴 리뷰가 게시됨')
        if (s.st in (HID, ADEL)) != (s.why is not None): bad.append('상태와 제한이 어긋남')
        if s.st == HID and s.rights and s.why not in ('권리침해',): bad.append('권리침해 요청이 있는데 다른 사유로 숨김')
    return bad
def run(fixed):
    seen, q, found, edges = {START}, deque([START]), {}, 0
    while q:
        s = q.popleft()
        for e, n in steps(s, fixed):
            edges += 1
            for b in check([('', s), (e, n)]): found.setdefault(b, f'{s.st}({s.why}) → [{e}] → {n.st}')
            if n not in seen: seen.add(n); q.append(n)
    return len(seen), edges, found, seen
if __name__ == '__main__':
    n, e, bad, _ = run(False); print(f'처음 초안대로: 상태 {n}개, 전이 {e}개, 문제 {len(bad)}종류')
    for k, v in bad.items(): print('  -', k, '|', v)
    n, e, bad2, seen = run(True); print(f'고친 규칙: 상태 {n}개, 전이 {e}개, 문제 {len(bad2)}종류', bad2 or '')
    assert len(bad) >= 5 and not bad2 and any(s.st == GONE for s in seen)
    # 고친 규칙이 정당한 재게시까지 막지는 않는지
    ok = [(s, e, t) for s in seen for e, t in steps(s, True) if s.st == HID and t.st == PUB]
    assert ok and {e for _, e, _ in ok} == {'이의 인정', '관리자 복구', '권리침해 아님으로 판단'}; print('재게시가 되는 정당한 길:', sorted({e for _, e, _ in ok}))
    print('통과')
