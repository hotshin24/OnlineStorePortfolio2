"""할인 일별 실적을 "주문을 지우기 직전에 마지막으로 다시 계산"하면 값이 바뀌는지 보는 작은 모형 (SQLite, MySQL 아님).
날짜는 해 단위로 줄였다. 확보 기록은 5년 뒤(V26 INV_COMMITMENT_PURGE_RUN), 주문은 10년 뒤(ORD_TEN_YEAR_PURGE_RUN) 지운다.
실행: python3 docs/db/2차구현/check_stat_close.py"""
import sqlite3
KEEP_COMMIT, KEEP_ORDER = 5, 10
def run(close_after):
    """close_after=None: 확정된 방법(주문을 지우기 직전에 다시 계산). 숫자: 그 해가 지나면 마감하고 다시 계산하지 않음."""
    d = sqlite3.connect(':memory:')
    d.executescript('CREATE TABLE o(id INTEGER PRIMARY KEY, member INT, y INT, qty INT, disc INT); CREATE TABLE ev(o INT, y INT, qty INT); CREATE TABLE st(y INT PRIMARY KEY, first INT, disc INT, restored INT, closed INT DEFAULT 0);')
    d.executemany('INSERT INTO o VALUES(?,?,?,?,?)', [(1, 7, 2027, 2, 10000), (2, 7, 2028, 2, 6000)])   # 같은 회원의 첫 주문과 두 번째 주문
    d.executemany('INSERT INTO ev VALUES(?,?,?)', [(1, 2027, 1), (2, 2028, 1)])                          # 두 주문 모두 1개씩 부분 취소
    def calc(y):
        f = d.execute('SELECT COUNT(*) FROM o a WHERE y=? AND NOT EXISTS(SELECT 1 FROM o b WHERE b.member=a.member AND b.y<a.y)', (y,)).fetchone()[0]
        s = d.execute('SELECT COALESCE(SUM(disc),0) FROM o WHERE y=?', (y,)).fetchone()[0]
        r = d.execute('SELECT COALESCE(SUM(o.disc*ev.qty/o.qty),0) FROM ev JOIN o ON o.id=ev.o WHERE ev.y=?', (y,)).fetchone()[0]
        d.execute('INSERT INTO st(y,first,disc,restored) VALUES(?,?,?,?) ON CONFLICT(y) DO UPDATE SET first=excluded.first,disc=excluded.disc,restored=excluded.restored WHERE closed=0', (y, f, s, r))
    for y in (2027, 2028): calc(y)
    right = d.execute('SELECT y,first,disc,restored FROM st ORDER BY y').fetchall()
    for now in range(2029, 2041):
        if close_after is not None:   # 마감하기 직전에 늦은 정정이 와서 한 번 더 계산하는 경우
            for (y,) in d.execute('SELECT y FROM st WHERE closed=0 AND y+?<=?', (close_after, now)).fetchall(): calc(y)
            d.execute('UPDATE st SET closed=1 WHERE y+?<=?', (close_after, now))
        d.execute('DELETE FROM ev WHERE y+?<=?', (KEEP_COMMIT, now))
        for (i, y) in d.execute('SELECT id,y FROM o WHERE y+?<=? ORDER BY id', (KEEP_ORDER, now)).fetchall():
            if close_after is None: calc(y)
            d.execute('UPDATE st SET closed=1 WHERE y=?', (y,)); d.execute('DELETE FROM o WHERE id=?', (i,))
    return right, d.execute('SELECT y,first,disc,restored FROM st ORDER BY y').fetchall()
for name, c in (('확정된 방법: 지우기 직전에 다시 계산', None), ('4년이 지나면 마감', 4), ('6년이 지나면 마감 (확보 기록보다 늦음)', 6)):
    a, b = run(c); print(name); print('  처음 (해, 첫 구매, 할인, 환원):', a); print('  12년 뒤                     :', b, '같음' if a == b else '다름')
