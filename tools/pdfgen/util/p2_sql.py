"""phase2.py에 적은 CHECK·인덱스 SQL을 ddl/next/sql_<폴더>.py로 옮긴다 (2차 DB 구현, 8번·15번).
사용: python3 tools/pdfgen/util/p2_sql.py <단일 출처 폴더, 예: dlv>
그 폴더의 data.py가 끝에서 phase2.py를 실행하고 P2_SQL = {(테이블, 'ck'|'ix', 문장): [SQL 항목]}을 남겨야 한다. SQL 항목 형식은 ddl/sql_*.py와 같다.
문장이 바뀌면 키(문장 해시)도 함께 바뀌므로 sql_<폴더>.py를 손으로 고치지 않고 이 도구를 다시 돌린다. 손으로 적은 COL·GEN·TABLE은 지킨다."""
import os, pprint, sys
H = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(os.path.dirname(H), 'ddl')
sys.path.insert(0, D)
import gen as G, model as M
folder = sys.argv[1]; m = M._load(folder); p = os.path.join(D, 'next', f'sql_{folder}.py'); cur = {}
if os.path.exists(p): exec(open(p, encoding='utf-8').read(), cur)
out = [f'# {folder} 2~4차 DDL 대응 파일. ROWS는 util/p2_sql.py {folder}가 {folder}/phase2.py에서 만든다. 손으로 고치지 않는다.', 'ROWS = {']
seen = {}
for (t, kind, s), items in m.P2_SQL.items():
    new = []
    for x in items:
        n = G.nm(x[1], t) if x[0] in ('CK', 'UK', 'IX', 'FK') else None
        if n:
            assert len(n) <= 64, n
            assert (t, n) not in seen, ('제약 이름이 겹침', t, n); seen[t, n] = s; x = (x[0], n) + tuple(x[2:])
        new.append(x)
    txt = G.clean(s); out += ['    # ' + txt[j:j + 120] for j in range(0, len(txt), 120)]
    out.append(f'    {(t, kind, G.H(str(s)))!r}: {pprint.pformat(new, width=200)},')
own = {t for t, _k, _s in m.P2_SQL}
for k, v in cur.get('ROWS', {}).items():   # 다른 차수가 만든 테이블의 줄은 그대로 둔다 (p4_sql.py)
    if k[0] not in own: out.append(f'    {k!r}: {pprint.pformat(v, width=200)},')
out.append('}')
for k in ('COL', 'GEN', 'TABLE'): out.append(f'{k} = {pprint.pformat(cur.get(k, {}), width=200)}')
open(p, 'w', encoding='utf-8').write('\n'.join(out) + '\n')
print('씀', os.path.relpath(p), len(m.P2_SQL), '문장', len(seen), '제약')
if G.LONG: print('해시로 줄인 이름', G.LONG)
