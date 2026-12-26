"""프로시저마다 필요한 권한을 V 파일에서 뽑는다 (STB-117 계정 나누기의 틀, 2번). 읽기만 하고 아무 파일도 고치지 않는다.
사용: python3 tools/pdfgen/ddl/priv.py [--grants] [프로시저 이름의 일부], 작업 계정의 권한 파일은 --tsv [--check]
같은 이름은 마지막 V 파일의 정의만 본다. CALL로 부르는 프로시저의 몫까지 더한다. 글자로 만들어 실행하는 문장(PREPARE)은 표 이름을 알 수 없는 곳이 있어 '동적'으로 표시하고 손으로 본다"""
import os, re, sys
MIG = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', 'db', 'migration')


def load():
    files = sorted((f for f in os.listdir(MIG) if re.match(r'V\d+__.*\.sql$', f)), key=lambda f: int(re.match(r'V(\d+)', f)[1]))
    procs, events, tables = {}, {}, set()
    for f in files:
        s = open(os.path.join(MIG, f), encoding='utf-8').read()
        tables |= set(re.findall(r'^CREATE TABLE (\w+)', s, re.M))
        # 파일 안의 순서대로 만들고 지운다. 만든 뒤 지우는 임시 프로시저(V49)와 없앤 작업은 남지 않는다
        for m in re.finditer(r'^CREATE PROCEDURE (\w+)\s*\((?:.*?)^END\s*(?://|\$\$|;)|^CREATE EVENT (\w+).*?CALL (\w+)|^DROP (PROCEDURE|EVENT) (?:IF EXISTS )?(\w+)', s, re.M | re.S):
            if m[1]: procs[m[1]] = (f, m[0])
            elif m[2]: events[m[2]] = m[3]
            else: (procs if m[4] == 'PROCEDURE' else events).pop(m[5], None)
    return procs, events, tables


def strip(b):
    """주석을 지우고 글자는 따로 모은다"""
    texts = []
    def one(m):
        if m[0].startswith(('--', '/*')): return ' '
        texts.append(m[0]); return "''"
    return re.sub(r"--[^\n]*|/\*.*?\*/|'(?:[^'\\]|\\.|'')*'", one, b, flags=re.S), ' '.join(texts)


def needs(body, tables):
    """{표: {권한}}. 임시 테이블은 뺀다"""
    code, texts = strip(body); need = {}
    add = lambda t, p: need.setdefault(t, set()).add(p) if t in tables else None
    for st in re.split(r';|\bTHEN\b|\bELSE\b|\bDO\b|\bBEGIN\b', code):
        names = [w for w in re.findall(r'\b[A-Z][A-Z0-9_]{3,}\b', st) if w in tables]
        if not names: continue
        alias = {a: t for t, a in re.findall(r'\b([A-Z][A-Z0-9_]+)\s+(?:AS\s+)?([a-z]\w*)\b', st) if t in tables or t.startswith('TMP_')}
        for t in re.findall(r'\bINSERT\s+(?:IGNORE\s+)?INTO\s+(\w+)', st): add(t, 'INSERT')
        if re.search(r'\bON\s+DUPLICATE\s+KEY\s+UPDATE\b', st): [add(t, 'UPDATE') for t in re.findall(r'\bINTO\s+(\w+)', st)]
        m = re.search(r'\bDELETE\s+(.*?)\bFROM\b\s*(\w+)?', st, re.S)
        if m:
            who = [x.strip() for x in m[1].split(',') if x.strip()]
            for x in who or [m[2] or '']: add(alias.get(x, x), 'DELETE')
        m = re.match(r'.*?\bUPDATE\b\s+(?!KEY\b|SKIP\b|NOWAIT\b)(.*?)\bSET\b(.*)', st, re.S)
        if m and not re.search(r'\bFOR\s+UPDATE\s*$', st[:m.start(1)]):
            head = m[1]; own = {a: t for t, a in re.findall(r'\b([A-Z][A-Z0-9_]+)\s+(?:AS\s+)?([a-z]\w*)\b', head) if t in tables or t.startswith('TMP_')}
            pre = set(re.findall(r'\b([a-z]\w*)\.\w+\s*=', re.split(r'\bWHERE\b', m[2])[0]))
            hit = [own[a] for a in pre if a in own] or re.findall(r'^\s*(\w+)', head)
            for t in hit: add(t, 'UPDATE')
        for t in re.findall(r'\bALTER\s+TABLE\s+(\w+)', st): add(t, 'ALTER')
        if re.search(r'\bFOR\s+(UPDATE|SHARE)\b', st) and 'FOR UPDATE' in re.sub(r'\s+', ' ', st):
            of = re.search(r'FOR\s+UPDATE\s+OF\s+([\w, ]+)', st)
            for t in ([alias.get(x.strip(), x.strip()) for x in re.split(r'\bSKIP\b|\bNOWAIT\b', of[1])[0].split(',')] if of else names): add(t, 'LOCK')
        for t in names: add(t, 'SELECT')
    dyn = [w for w in re.findall(r'\b[A-Z][A-Z0-9_]{3,}\b', texts) if w in tables]
    return need, sorted(set(dyn)) if re.search(r'\bPREPARE\b', code) else None, set(re.findall(r'\bCALL\s+(\w+)', code)), bool(re.search(r'\bCREATE\s+TEMPORARY\b', code))


def full(name, procs, tables, seen=None):
    seen = seen if seen is not None else set(); seen.add(name)
    need, dyn, calls, temp = needs(procs[name][1], tables); dyn = None if dyn is None else set(dyn)
    for c in calls:
        if c in procs and c not in seen:
            n2, d2, _c, t2 = full(c, procs, tables, seen)
            for t, p in n2.items(): need.setdefault(t, set()).update(p)
            if d2 is not None: dyn = (dyn or set()) | set(d2)
            temp |= t2
    return need, dyn, seen, temp


def grants():
    """작업 계정에 줄 권한: 모든 프로시저가 쓰는 표의 합. 잠그기만 하는 표는 UPDATE가 있어야 잠글 수 있다. 달마다 나눈 표는 구간을 더하고 떼는 권한도"""
    procs, _e, tables = load(); g = {}
    for n in procs:
        for t, p in needs(procs[n][1], tables)[0].items(): g.setdefault(t, set()).update('UPDATE' if x == 'LOCK' else x for x in p)
        for t in (re.findall(r"'([A-Z][A-Z0-9_]+)'", re.search(r"v_table = ELT\(i, (.*?)\)", procs[n][1], re.S)[1]) if 'CALL SYS_PARTITION_MAINTAIN(' in procs[n][1] else []): assert t in tables, t; g.setdefault(t, set()).update(('SELECT', 'INSERT', 'CREATE', 'ALTER', 'DROP'))
    order = ['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'CREATE', 'ALTER', 'DROP']
    return [(t, ', '.join(x for x in order if x in g[t])) for t in sorted(g)]


def main():
    if '--tsv' in sys.argv:
        out = os.path.join(MIG, '..', 'accounts', 'job_grants.tsv'); text = ('# DB 작업 계정(정리·집계 프로시저의 주인)의 표 권한. tools/pdfgen/ddl/priv.py --tsv가 V 파일에서 만든다. 손으로 고치지 않는다\n'
            + ''.join(f'{t}\t{p}\n' for t, p in grants())
            + '# 있어야 하는 프로시저와 이벤트. 하나라도 없으면 마이그레이션이 실패로 끝난다\n'
            + ''.join(f'PROCEDURE {n}\t-\n' for n in sorted(load()[0])) + ''.join(f'EVENT {n}\t-\n' for n in sorted(load()[1])))
        if '--check' in sys.argv: same = os.path.exists(out) and open(out, encoding='utf-8').read() == text; print('job_grants.tsv', '같음' if same else '다름: --tsv로 다시 만든다'); sys.exit(0 if same else 1)
        os.makedirs(os.path.dirname(out), exist_ok=True); open(out, 'w', encoding='utf-8').write(text); print('씀', os.path.normpath(out), text.count('\n') - 2, '줄'); return
    procs, events, tables = load(); want = [a for a in sys.argv[1:] if not a.startswith('--')]
    top = [n for n in procs if n.endswith('_RUN') and (not want or any(w in n for w in want))]
    ev = {}
    for e, p in events.items(): ev.setdefault(p, []).append(e)
    for n in sorted(top):
        need, dyn, seen, temp = full(n, procs, tables)
        writes = {t: sorted(p - {'SELECT', 'LOCK'}) for t, p in need.items() if p - {'SELECT', 'LOCK'}}
        lock = [t for t, p in need.items() if 'LOCK' in p and t not in writes]
        print(f"{n}  [{procs[n][0].split('__')[0]}] 이벤트 {', '.join(ev.get(n, ['없음']))}  바꾸는 표 {len(writes)}, 읽는 표 {len(need) - len(writes)}" + (', 임시 테이블' if temp else '') + (f", 동적 {sorted(dyn)}" if dyn is not None else ''))
        if lock: print('   잠그기만 하는 표(UPDATE나 DELETE 권한이 있어야 함):', ', '.join(sorted(lock)))
        if '--grants' in sys.argv:
            for t in sorted(need): print(f"   {t}: {', '.join(sorted(need[t]))}")
    print(f'프로시저 {len(procs)}개 가운데 작업 {len(top)}개')


if __name__ == '__main__': main()
