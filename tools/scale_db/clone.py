"""본뜬 행 묶음(템플릿 그래프)을 MySQL 안에서 INSERT … SELECT로 여러 벌 복제한다 (대용량 DB, 2026-12-20).
- 템플릿: {테이블: [PK 값, …]} (한 묶음 = 주문 1건이나 스타일 1개처럼 연결된 행)
- 매개 테이블: 복제 1벌마다 한 행 (n, delta = 옮길 초, 그 밖 바꿀 값)
- 규칙: 그래프 안 PK·FK는 새 번호, 시각 칸은 delta만큼, EXT 칸은 매개 값, VAL 칸은 지정 식, 나머지는 템플릿 값"""
import json, os
from db import q

FK = json.load(open(os.path.join(os.path.dirname(__file__), 'fk.json')))


def table_cols(t):
    return q(f"SELECT COLUMN_NAME c, DATA_TYPE d, EXTRA e FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='shop' AND TABLE_NAME='{t}' ORDER BY ORDINAL_POSITION")


def pk_of(t):
    return [r['c'] for r in q(f"SELECT COLUMN_NAME c FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA='shop' AND TABLE_NAME='{t}' AND CONSTRAINT_NAME='PRIMARY' ORDER BY ORDINAL_POSITION")]


def plan(graph, ext=(), val=None, skip=(), amt=''):
    """graph: {테이블: [PK id, …]} (PK는 단일 BIGINT), ext: 매개 테이블 칸으로 바꿀 칸 이름, val: {(테이블, 칸) 또는 칸: SQL 식}.
    돌려줌: [(테이블, INSERT SQL 앞부분, SELECT 식 목록, WHERE)], 번호 기준(base)과 묶음 크기(k)는 실행 때 넣는다"""
    val = val or {}
    pk = {t: pk_of(t)[0] for t in graph}
    fkmap = {}
    for r in FK:
        if r['t'] in graph and r['rt'] in graph and r['rc'] == pk[r['rt']] and r['t'] != r['rt']:
            fkmap[(r['t'], r['c'])] = r['rt']
        elif r['t'] in graph and r['rt'] == r['t'] and r['rc'] == pk[r['t']] and r['c'] != pk[r['t']]:
            fkmap[(r['t'], r['c'])] = r['t']
    pkname_to_t = {}
    for t, c in pk.items():
        if (t, c) not in fkmap: pkname_to_t.setdefault(c, t)   # 공유 PK(1:1) 테이블은 부모 번호를 따른다
    out = []
    for t, ids in graph.items():
        cols = [c for c in table_cols(t) if not any(x in (c['e'] or '').upper() for x in ('VIRTUAL GENERATED', 'STORED GENERATED')) and c['c'] not in skip]
        sel = []
        for c in cols:
            n, d = c['c'], c['d']
            ref = None
            if (t, n) in fkmap: ref = fkmap[(t, n)]
            elif n == pk[t]: ref = t
            elif n in pkname_to_t and n not in ext: ref = pkname_to_t[n]
            if (t, n) in val: e = val[(t, n)]
            elif n in val: e = val[n]
            elif ref:
                rid = graph[ref]
                case = ' '.join(f'WHEN {x} THEN {i}' for i, x in enumerate(rid))
                e = f"IF(tpl.`{n}` IS NULL, NULL, @B_{ref} + p.n * {len(rid)} + CASE tpl.`{n}` {case} END)"
            elif n in ext: e = f"IF(tpl.`{n}` IS NULL, NULL, p.`{n}`)"
            elif n.endswith('_AMT') and amt: e = f"CASE tpl.`{n}` {amt} ELSE tpl.`{n}` END"
            elif d in ('datetime', 'timestamp'): e = f"tpl.`{n}` + INTERVAL p.delta SECOND"
            elif d == 'date': e = f"DATE(TIMESTAMP(tpl.`{n}`) + INTERVAL p.delta SECOND)"
            else: e = f"tpl.`{n}`"
            sel.append((n, e))
        sel = [(n, _maps(e, graph)) for n, e in sel]
        out.append((t, pk[t], ids, sel))
    return out


def run(steps, ptable, graph, dry=False):
    """번호 기준 @B_테이블 = 지금 최댓값 + 1, 테이블마다 INSERT … SELECT"""
    sql = ['SET FOREIGN_KEY_CHECKS = 0;', 'SET UNIQUE_CHECKS = 1;']
    for t, pkc, ids, sel in steps:
        sql.append(f"SELECT COALESCE(MAX(`{pkc}`), 0) + 1 INTO @B_{t} FROM {t};")
    for t, pkc, ids, sel in steps:
        cols = ', '.join(f'`{n}`' for n, _ in sel)
        exprs = ',\n  '.join(e for _, e in sel)
        sql.append(f"INSERT INTO {t} ({cols})\nSELECT {exprs}\nFROM {t} tpl JOIN {ptable} p WHERE tpl.`{pkc}` IN ({','.join(ids)});")
    sql.append('SET FOREIGN_KEY_CHECKS = 1;')
    s = '\n'.join(sql)
    if dry: return s
    q(s, owner=True)
    return s


import re as _re
def _maps(e, graph):
    """식 안의 {MAP:칸:테이블}을 그 칸 값의 새 번호 식으로 바꾼다"""
    def f(m):
        col, ref = m.group(1), m.group(2)
        rid = graph[ref]
        case = ' '.join(f'WHEN {x} THEN {i}' for i, x in enumerate(rid))
        return f"(@B_{ref} + p.n * {len(rid)} + CASE tpl.`{col}` {case} END)"
    return _re.sub(r'\{MAP:(\w+):(\w+)\}', f, e)
