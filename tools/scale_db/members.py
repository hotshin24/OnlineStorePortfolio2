"""회원 대량 복제 (대용량 DB, 2026-12-20). 템플릿 회원 6의 행 묶음을 복제, 가입 시각은 연도별 매출 비율로 나눔.
로그인은 안 됨(이메일·휴대폰 암호문은 템플릿 값 그대로, 해시만 회원마다 다름)."""
import sys
from db import q
import clone

TPL = 6
JOIN_BY_YEAR = {2020: 23000, 2021: 23000, 2022: 49000, 2023: 73000, 2024: 87000, 2025: 109000, 2026: 136000}
SUR = "'김','이','박','최','정','강','조','윤','장','임','한','오','서','신','권','황','안','송','류','홍'"
GIV = "'민준','서연','도윤','지우','하준','서윤','시우','하은','지호','민서','예준','지유','주원','채원','도현','수아','건우','지민','우진','다은','선우','예은','서진','수빈','연우','하린','유준','소율','정우','윤서'"


def numbers():
    q("""CREATE TABLE IF NOT EXISTS scl_num (i INT PRIMARY KEY);
INSERT IGNORE INTO scl_num SELECT a.i + b.i * 10 + c.i * 100 + d.i * 1000 + e.i * 10000 + f.i * 100000 + g.i * 1000000
FROM (SELECT 0 i UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) a,
 (SELECT 0 i UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) b,
 (SELECT 0 i UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) c,
 (SELECT 0 i UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) d,
 (SELECT 0 i UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) e,
 (SELECT 0 i UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) f,
 (SELECT 0 i UNION ALL SELECT 1 UNION ALL SELECT 2) g;""", owner=True)


def plan():
    """scl_mem: 회원 일련번호 gn, 가입 시각, 이름, 생년월일"""
    parts, off = [], 0
    for y, n in JOIN_BY_YEAR.items():
        start = f"'{y}-03-01'" if y == 2020 else f"'{y}-01-01'"
        end = "'2026-12-19 23:00:00'" if y == 2026 else f"'{y + 1}-01-01'"
        parts.append(f"""SELECT i + {off} gn, TIMESTAMP({start}) + INTERVAL FLOOR((i + 0.5) / {n} * TIMESTAMPDIFF(SECOND, {start}, {end})) SECOND
  - INTERVAL (CRC32(CONCAT('t', i, '{y}')) % 3600) SECOND joined_at FROM scl_num WHERE i < {n}""")
        off += n
    q(f"""DROP TABLE IF EXISTS scl_mem;
CREATE TABLE scl_mem (gn INT PRIMARY KEY, joined_at DATETIME(6), nm VARCHAR(20), birth DATE, KEY (joined_at)) ENGINE=InnoDB;
INSERT INTO scl_mem
SELECT gn, GREATEST(joined_at, '2020-03-01 09:00:00'),
  CONCAT(ELT(1 + CRC32(CONCAT('s', gn)) % 20, {SUR}), ELT(1 + CRC32(CONCAT('g', gn)) % 30, {GIV})),
  DATE('1965-01-01') + INTERVAL (CRC32(CONCAT('b', gn)) % 13500) DAY
FROM ({' UNION ALL '.join(parts)}) x;""", owner=True)
    return off


def graph():
    g = {}
    for t in ('MBR_MEMBER', 'MBR_MEMBER_DETAIL', 'MBR_LOGIN_ACCOUNT', 'MBR_CONSENT', 'MBR_JOIN_ATTRIBUTION', 'MBR_MEMBER_GRADE_CHANGE_HIST'):
        pk = clone.pk_of(t)[0]
        r = q(f"SELECT {pk} id FROM {t} WHERE MEMBER_ID={TPL} ORDER BY 1")
        if r: g[t] = [x['id'] for x in r]
    return g


def run(batch=100000):
    numbers()
    total = plan()
    tj = q(f"SELECT JOINED_AT a FROM MBR_MEMBER WHERE MEMBER_ID={TPL}")[0]['a']
    g = graph()
    h = lambda k: f"UNHEX(SHA2(CONCAT('scale-{k}-', p.gn), 256))"
    val = {'MEMBER_NO': "CONCAT('M8', LPAD(p.gn, 9, '0'))", 'ANALYTICS_IDENTIFIER_VAL': "CONCAT('scale-', p.gn)",
           'CI_HASH': h('ci'), 'EXTERNAL_ACCOUNT_IDENTIFIER_VAL': "IF(tpl.EXTERNAL_ACCOUNT_IDENTIFIER_VAL IS NULL, NULL, CONCAT('naver:scale', p.gn))", 'MEMBER_NM': 'p.nm', 'BIRTH_DT': 'p.birth', 'BIRTH_MONTH_DAY_VAL': "DATE_FORMAT(p.birth, '%m%d')",
           'EMAIL_HASH': h('em'), 'MOBILE_PHONE_NUMBER_HASH': h('mp'), 'MEMBER_NAME_BIRTH_DATE_HASH': h('nb'),
           'MEMBER_NAME_MOBILE_PHONE_LAST_FOUR_DIGITS_HASH': h('nf'), 'CREATED_BY': f"IF(tpl.CREATED_BY = '{TPL}', @B_MBR_MEMBER + p.n, tpl.CREATED_BY)",
           'UPDATED_BY': f"IF(tpl.UPDATED_BY = '{TPL}', @B_MBR_MEMBER + p.n, tpl.UPDATED_BY)",
           'LAST_ACTIVITY_AT': "LEAST(TIMESTAMP('2026-12-19 22:00:00'), p.joined_at + INTERVAL (CRC32(CONCAT('a', p.gn)) % 900) DAY)"}
    steps = clone.plan(g, val=val)
    for s in range(0, total, batch):
        q(f"""DROP TABLE IF EXISTS scl_p; CREATE TABLE scl_p (n INT PRIMARY KEY, gn INT, delta BIGINT, nm VARCHAR(20), birth DATE, joined_at DATETIME(6)) ENGINE=InnoDB;
INSERT INTO scl_p SELECT gn - {s}, gn, TIMESTAMPDIFF(SECOND, '{tj}', joined_at), nm, birth, joined_at FROM scl_mem WHERE gn >= {s} AND gn < {s + batch};""", owner=True)
        clone.run(steps, 'scl_p', g)
        print(s + batch, end=' ', flush=True)
    print()


if __name__ == '__main__':
    run()
