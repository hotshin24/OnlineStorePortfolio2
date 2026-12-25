"""칸을 쓰는 곳과 잠금 차례를 코드에서 뽑는다 (설계·아키텍처 검토 에이전트, 14번 2026-12-25). DB를 쓰지 않는다. run.py가 함께 부른다.

usages-<커밋>.jsonl: 표의 칸마다 이름이 나오는 자리. how
  EXACT 별칭이나 표가 하나뿐이라 그 칸이 맞음 / MAYBE 같은 문장에 같은 이름의 칸을 가진 표가 여럿 / NAME 그 이름의 칸이 DB에 하나뿐이라 이름만 보고 이음(Java·화면·정책 글)
locks-<커밋>.jsonl: 트랜잭션을 여는 메서드마다 처음 손대는 차례의 표. LOCK은 FOR UPDATE, SHARE는 FOR SHARE, WRITE는 UPDATE·DELETE, INSERT는 새 행.
  step이 같으면 한 문장이 함께 잡은 것이라 차례를 모른다. 거꾸로인 짝(pairs)은 후보일 뿐이고, commonFirst는 두 쪽이 모두 먼저 FOR UPDATE로 잡는 표, commonFirstMaybe는 조건에 따라 먼저 잡는 표다(같은 행인지는 모른다)

**둘 다 "여기 없으면 안전하다"는 뜻이 아니다.** 못 찾는 것은 BLIND에 적고 결과에 늘 함께 넣는다. 교착은 동시에 돌리는 시험으로만 확인한다."""
import collections, glob, os, re, sys
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))); MAIN = ROOT + '/backend/src/main/'
BLIND = dict(usages=['SQL의 이름을 ${ }로 끼워 넣거나 Java에서 글로 이어 붙인 곳', 'SELECT * 로 읽는 곳', 'Java와 화면에서 같은 이름의 칸이 여러 표에 있을 때(그 칸의 Java·화면 자리는 적지 않음)', '이름을 바꿔 담는 곳(AS 별칭 뒤의 쓰임)', '저장소 밖의 도구나 사람이 직접 하는 조회'],
             locks=['차례(order)는 갈래를 모두 이어 적음(conditional). 거꾸로인 짝은 if와 else, 일찍 끝나는 return, 삼항, switch의 갈래를 가르지만, 조건의 값이 서로 맞물리는 것은 모름', '잠근 것이 같은 행인지, 상태가 달라 만나지 않는 행인지', '반복문 안의 행 차례(같은 표의 어느 행부터 잠그나)', '외래 키 확인이나 색인 때문에 DB가 스스로 잡는 잠금', '람다가 도는 때', '커밋 뒤로 미룬 일(AfterRelease, afterCommit)은 빼고 적음', 'DB 이벤트와 프로시저 안의 잠금', '표 이름을 ${ }로 받는 잠금(차례에 "(표를 모름)"으로 적음)', '한 메서드가 트랜잭션을 여러 번 열 때 그 사이의 경계(severalTx로 표시만 함)'])
WORD = re.compile(r'\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\b'); camel = lambda c: re.sub(r'_([a-z0-9])', lambda m: m.group(1).upper(), c.lower())
rel = lambda p: os.path.relpath(p, ROOT); read = lambda p: open(p, encoding='utf-8').read()


def blank(m): return re.sub(r'[^\n]', ' ', m.group(0))


class Sql:
    """글자 자리를 지킨 SQL 문장 하나와 그 안의 표·별칭"""
    def __init__(s, text, line, path, known):
        s.text, s.line, s.path = text, line, path; s.alias = {}; s.tables = []
        for m in re.finditer(r'\b(?:FROM|JOIN|UPDATE|INTO|,)\s+([A-Z][A-Z0-9_]+)(?:\s+(?:AS\s+)?([a-z]\w*))?', text):
            if m.group(1) in known: s.tables.append(m.group(1)); s.alias[m.group(2) or m.group(1)] = m.group(1)
        s.tables = list(dict.fromkeys(s.tables))

    def at(s, i): return s.line + s.text.count('\n', 0, i)


def mappers(known):
    """{(네임스페이스, id): Sql}. include를 끼워 넣지 않고 조각도 따로 문장으로 둔다(자리가 맞게). 조각의 표는 그것을 쓰는 문장들에서 가져온다"""
    out, parts = {}, {}
    for f in sorted(glob.glob(MAIN + 'resources/mapper/**/*.xml', recursive=True)):
        x = re.sub(r'<!--.*?-->', blank, read(f), flags=re.S); ns = re.search(r'<mapper namespace="([^"]+)"', x).group(1)
        for m in re.finditer(r'<(select|insert|update|delete|sql)\b[^>]*?\bid="(\w+)"[^>]*>(.*?)</\1>', x, re.S):
            inc = [(i if '.' in i else f'{ns}.{i}') for i in re.findall(r'<include\s+refid="([\w.]+)"', m.group(3))]; body = re.sub(r'<[^>]+>', blank, m.group(3)).replace('&lt;', ' <  ').replace('&gt;', ' >  ')
            q = Sql(body, 1 + x.count('\n', 0, m.start(3)), rel(f), known); q.inc, q.kind = inc, m.group(1); out[ns, m.group(2)] = q
    for (ns, i), q in out.items():
        for r in q.inc:
            k = tuple(r.rsplit('.', 1))
            if k in out: parts.setdefault(k, []).append(q)
    for _ in range(3):      # FROM이 조각 안에만 있는 문장. 조각이 조각을 부르는 깊이는 3이면 넉넉하다
        for k, users in parts.items():
            for u in users:
                for a, t in out[k].alias.items(): u.alias.setdefault(a, t)
                u.tables = list(dict.fromkeys(u.tables + out[k].tables))
    for k, users in parts.items():      # 조각이 표를 스스로 적지 않으면 쓰는 문장의 표와 별칭으로 본다
        for u in users:
            for a, t in u.alias.items(): out[k].alias.setdefault(a, t)
            out[k].tables = list(dict.fromkeys(out[k].tables + u.tables))
    return out


def columns_in(q, cols):
    """문장에 나오는 (표, 칸, 줄, how)"""
    for m in re.finditer(r'(?:\b(\w+)\.)?`?\b([A-Z][A-Z0-9_]*)\b', q.text):
        c = m.group(2)
        if m.group(1) in q.alias:
            if c in cols[q.alias[m.group(1)]]: yield q.alias[m.group(1)], c, q.at(m.start(2)), 'EXACT'
            continue
        ts = [t for t in q.tables if c in cols[t]]
        for t in ts: yield t, c, q.at(m.start(2)), 'EXACT' if len(ts) == 1 else 'MAYBE'


def usages(cols):
    """cols = {표: 칸 이름들('' 포함)}. [{table, column, kind, path, lines, how}]"""
    hit = collections.defaultdict(set); known = set(cols); owner = collections.defaultdict(list)
    for t, cs in cols.items():
        for c in cs: owner[c].append(t)
    for q in mappers(known).values():
        for t in q.tables: hit[t, '', 'MAPPER', q.path, 'EXACT'].add(q.line)
        for t, c, l, how in columns_in(q, cols): hit[t, c, 'MAPPER', q.path, how].add(l)
    for f in sorted(glob.glob(ROOT + '/db/migration/*.sql')):
        x = re.sub(r"--[^\n]*|/\*.*?\*/", blank, read(f), flags=re.S); pos = 0
        if 'CREATE PROCEDURE' not in x: continue
        for part in x.split(';'):
            q = Sql(part, 1 + x.count('\n', 0, pos), rel(f), known); pos += len(part) + 1
            if re.search(r'CREATE TABLE|ALTER TABLE', part): continue
            for t, c, l, how in columns_in(q, cols): hit[t, c, 'PROCEDURE', q.path, how].add(l)
    one = {camel(c): (ts[0], c) for c, ts in owner.items() if c and len(ts) == 1 and '_' in c}; upper = {c: (ts[0], c) for c, ts in owner.items() if c and len(ts) == 1 and '_' in c}
    for kind, pat in (('JAVA', 'backend/src/main/java/**/*.java'), ('ADMIN_SCREEN', 'frontend/admin/src/**/*.ts*'), ('CUSTOMER_SCREEN', 'frontend/customer/src/**/*.ts*'), ('POLICY', 'tools/pdfgen/policy/*.py')):
        for f in sorted(glob.glob(f'{ROOT}/{pat}', recursive=True)):
            if '/api/schema' in f: continue
            for i, l in enumerate(read(f).split('\n'), 1):
                for w in set(re.findall(r'\b[a-z]+(?:[A-Z0-9][a-z0-9]*)+\b|\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\b', l)):
                    if w in known: hit[w, '', kind, rel(f), 'EXACT'].add(i)
                    elif w in one or w in upper: t, c = one.get(w) or upper[w]; hit[t, c, kind, rel(f), 'NAME'].add(i)
    return [dict(table=t, column=c, kind=k, path=p, lines=sorted(ls), how=h) for (t, c, k, p, h), ls in sorted(hit.items())]


def after_commit(x):
    """커밋 뒤에 도는 일은 이 트랜잭션의 잠금이 아니다. 괄호 안을 비운다"""
    for m in reversed(list(re.finditer(r'\b(?:AfterRelease\.run|registerSynchronization)\(', x))):
        i, d = m.end(), 1
        while d and i < len(x): d += {'(': 1, ')': -1}.get(x[i], 0); i += 1
        x = x[:m.end()] + re.sub(r'[^\n]', ' ', x[m.end():i - 1]) + x[i - 1:]
    return x


class Java:
    """클래스 하나의 필드와 메서드. 글자와 주석을 비운 본문에서 읽는다"""
    def __init__(s, f):
        raw = read(f); s.path = rel(f); s.name = os.path.basename(f)[:-5]; s.src = x = re.sub(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\])\'|//[^\n]*|/\*.*?\*/', blank, raw, flags=re.S)
        s.src = x = after_commit(x)
        s.pkg = (re.search(r'^package ([\w.]+);', x, re.M) or [0, ''])[1]; s.impl = re.findall(r'\bimplements ([\w, .<>]+)\{', x); s.impl = re.findall(r'\w+', s.impl[0]) if s.impl else []
        s.fields = {n: t for t, n in re.findall(r'\bprivate final (?:[\w.]+\.)?(\w+)(?:<[^;=]*>)? (\w+)\s*[;=]', x)}; s.fields |= {n: t for t, n in re.findall(r'ObjectProvider<(?:[\w.]+\.)?(\w+)> (\w+)', x)}
        s.classAnn = (re.search(r'((?:@\w+(?:\([^)]*\))?\s+)*)(?:public )?(?:final )?class ' + s.name, x) or ['', ''])[1]; s.classTx = bool(re.search(r'@Transactional[^;{]*?\bclass ' + s.name, x)); s.methods = collections.defaultdict(list)
        for m in re.finditer(r'\n( {4}| {8})((?:@\w+(?:\([^)]*\))?\s+)*)(?:public |protected |private |static |final |default |synchronized )*(?:<[^>]+> )?[\w.<>\[\], ?]+? (\w+)\(([^{};]*)\)\s*(?:throws [\w, .]+)?\{', x):
            if m.group(3) in ('if', 'for', 'while', 'switch', 'catch', 'synchronized', 'return', 'new'): continue
            i, d = m.end(), 1
            while d and i < len(x): d += {'{': 1, '}': -1}.get(x[i], 0); i += 1
            ps = re.sub(r'<[^<>]*(?:<[^<>]*>[^<>]*)*>', '', m.group(4)).strip(); s.methods[m.group(3)].append(dict(n=len(ps.split(',')) if ps else 0, body=x[m.end():i], start=m.end(), line=1 + x.count('\n', 0, m.start(3)), ann=m.group(2), new='REQUIRES_NEW' in m.group(2)))

    def tx(s, m): return '@Transactional' in m['ann'] or s.classTx


def args(x, i):
    """x[i]가 '(' 다음일 때 (인자의 수, 닫는 괄호 자리)"""
    d, n, any_ = 1, 0, False
    while d and i < len(x):
        c = x[i]; d += c in '([{'; d -= c in ')]}'; n += c == ',' and d == 1; any_ |= d > 0 and not c.isspace(); i += 1
    return n + 1 if any_ else 0, i


def to_end(x, i, stops=';'):
    """i부터 괄호를 맞추며 간 문장 하나의 끝. 묶음이면 닫는 괄호 다음"""
    while i < len(x) and x[i].isspace(): i += 1
    block, d = x[i:i + 1] == '{', 0
    while i < len(x):
        c = x[i]
        if c in '([{': d += 1
        elif c in ')]}':
            if d == 0: return i
            d -= 1
            if d == 0 and block and c == '}': return i + 1
        elif d == 0 and c in stops: return i + (c == ';')
        i += 1
    return i


def arms(x):
    """함께 일어나지 않는 갈래 [(번호, 팔, 처음, 끝)]: if와 else, 일찍 끝나는 if와 그 뒤, 삼항, switch의 case. 조건이 변수 하나면 그 이름이 번호라 여러 곳의 갈래가 이어진다"""
    out = []
    def name(c, i): c = re.fullmatch(r'(!?)(\w+)', c.strip()); return (c.group(2), bool(c.group(1))) if c else (i, False)
    for m in re.finditer(r'\bif\s*\(', x):
        a = args(x, m.end())[1]; b = to_end(x, a); n, no = name(x[m.end():a - 1], m.start()); e = re.match(r'\s*else\b', x[b:])
        if e: out += [(n, 0 + no, a, b), (n, 1 - no, b + e.end(), to_end(x, b + e.end()))]
        elif re.search(r'(?:^|[;{}\s])(?:return|throw|continue|break)\b[^;]*;[\s}]*$', x[a:b]): out += [(n, 0 + no, a, b), (n, 1 - no, b, to_end(x, b, ''))]
        elif n != m.start(): out.append((n, 0 + no, a, b))
    for m in re.finditer(r'\s\?\s', x):
        i, d, q = m.end(), 0, 0
        while i < len(x) and not (d == 0 and q == 0 and x[i] == ':'):
            c = x[i]; d += c in '([{'; d -= c in ')]}'; q += c == '?'; q -= c == ':' and d == 0
            if d < 0 or c == ';': break
            i += 1
        v = re.search(r'(?:^|[=(,;{}]|return|&&|\|\|)\s*(!?\w+)$', x[:m.start()]); n, no = name(v.group(1) if v and '&&' not in v.group() and '||' not in v.group() else '', m.start())
        if x[i:i + 1] == ':': out += [(n, 0 + no, m.end(), i), (n, 1 - no, i + 1, to_end(x, i + 1, ';,'))]
    for m in re.finditer(r'\bswitch\s*\(', x):
        a = args(x, m.end())[1]; b = to_end(x, a); d, at = 0, []
        for k in re.finditer(r'[{}]|\b(?:case|default)\b', x[a:b]):
            if k.group() in '{}': d += 1 if k.group() == '{' else -1
            elif d == 1: at.append(a + k.start())
        out += [(m.start(), n, i, j) for n, (i, j) in enumerate(zip(at, at[1:] + [b]))]
    return out


def together(a, b): return not any(a.get(k, v) != v for k, v in b.items())


def orders(touches):
    """[(앞 표, 뒤 표, 그 앞에 FOR UPDATE로 잡은 표들)]. 함께 일어날 수 있는 자리끼리만, 뒤 표를 이미 잡은 뒤면 차례로 치지 않는다"""
    out = {}; ts = [t for t in touches if t['how'] != 'INSERT' and t['table'] != '(표를 모름)']
    for j, b in enumerate(ts):
        for i, a in enumerate(ts[:j]):
            if a['table'] == b['table'] or a['step'] == b['step'] or not together(a['arms'], b['arms']) or any(k['table'] == b['table'] and together(k['arms'], a['arms']) and together(k['arms'], b['arms']) for k in ts[:i]): continue
            lk = [k for k in ts[:i] if k['how'] == 'LOCK' and together(k['arms'], a['arms']) and together(k['arms'], b['arms'])]; g = ({k['table'] for k in lk if all(a['arms'].get(x) == y or b['arms'].get(x) == y for x, y in k['arms'].items())}, {k['table'] for k in lk}); o = out.get((a['table'], b['table'])); out[a['table'], b['table']] = g if o is None else (o[0] & g[0], o[1] & g[1])
    return out


def locks(cols):
    """[{entry, path, line, severalTx, order:[{table, how, path, line, via}]}], 서로 거꾸로인 표 짝"""
    qs = mappers(set(cols)); cs = [Java(f) for f in sorted(glob.glob(MAIN + 'java/**/*.java', recursive=True))]; by = {c.name: c for c in cs}; one = collections.defaultdict(list); lost = collections.Counter()
    for c in cs:
        for i in c.impl: one[i].append(c)
    def touch(ns, i, seen=()):
        q = qs.get((ns, i))
        if not q or (ns, i) in seen: return
        t = q.text; w = re.match(r'\s*(?:INSERT\s+(?:IGNORE\s+)?INTO|UPDATE|DELETE\s+(?:\w+\s+)?FROM)\s+([A-Z][A-Z0-9_]+)', t); shared = 'FOR SHARE' in t
        if 'FOR UPDATE' in t or shared:
            m = re.search(r'FOR (?:UPDATE|SHARE)\s+OF\s+([\w, ]+?)(?:\s+(?:SKIP|NOWAIT|ORDER)|\s*$|\n|\))', t); of = [q.alias[a.strip()] for a in m.group(1).split(',') if a.strip() in q.alias] if m else q.tables
            for x in of or ['(표를 모름)']: yield x, 'SHARE' if shared else 'LOCK', q
        elif w and w.group(1) in cols: yield w.group(1), 'INSERT' if re.match(r'\s*INSERT', t) else 'WRITE', q
    step = [0]
    def walk(c, m, path, out, depth=0, on={}):
        if depth > 14: lost['깊이'] += 1; return
        fork = m.setdefault('arms', arms(m['body']))
        for k in sorted(re.finditer(r'(?:(?<![\w.)])(\w+)\s*\.\s*)?(?<![\w])(\w+)\s*\(|\b(\w+)::(\w+)', m['body']), key=lambda k: args(m['body'], k.end())[1] if k.group(2) else k.end()):      # f(g())는 g가 먼저 돈다
            obj, name = (k.group(1), k.group(2)) if k.group(2) else (k.group(3), k.group(4)); g = 2 if k.group(2) else 4; obj = None if obj == 'this' else obj; t = c.fields.get(obj) if obj else c.name
            if g == 2 and k.start(g) and not obj and m['body'][k.start(g) - 1] in '.:': continue
            if not t: continue
            here = on | {(c.name, m['line'], n): arm for n, arm, i, j in fork if i <= k.start(g) < j}; line = 1 + c.src.count('\n', 0, m['start'] + k.start(g)); d = by.get(t)
            if t.endswith('Mapper') and d: [out.append(dict(table=x, how=h, path=q.path, line=q.line, via=f'{c.path}:{line}', step=step[0], arms=here)) for x, h, q in touch(d.pkg + '.' + t, name)]; step[0] += 1; continue
            for e in ([d] if d and name in d.methods else one.get(t, [])):
                if not e or name not in e.methods: continue
                n = args(m['body'], k.end())[0] if g == 2 else -1; pick = [y for y in e.methods[name] if y['n'] == n] or e.methods[name]
                for y in pick:
                    key = (e.name, name, y['line'])
                    if key in path: continue
                    if y['new']: lost['따로 커밋하는 호출(REQUIRES_NEW)'] += 1; continue
                    walk(e, y, path | {key}, out, depth + 1, here)
    res = []
    for c in cs:
        for name, ms in c.methods.items():
            for m in ms:
                manual = bool(re.search(r'\b(?:tx|\w*[tT]ransaction\w*|\w*Tx)\s*\.\s*execute', m['body']))
                if 'MANDATORY' in m['ann'] or 'MANDATORY' in c.classAnn and '@Transactional' not in m['ann']: continue      # 부르는 쪽의 트랜잭션 안에서만 돈다
                if not (c.tx(m) and not re.search(r'readOnly\s*=\s*true', m['ann']) or manual): continue
                out = []; step[0] = 0; walk(c, m, frozenset({(c.name, name, m['line'])}), out); first = {}
                for o in out:
                    a = first.get(o['table'])
                    if a is None: first[o['table']] = {k: v for k, v in o.items() if k != 'arms'} | (dict(conditional=True) if o['arms'] else {})
                    elif a['how'] != 'LOCK' and o['how'] == 'LOCK': a.setdefault('laterLock', f"{o['path']}:{o['line']}")
                if len(first) > 1: res.append(dict(entry=f'{c.name}.{name}', path=c.path, line=m['line'], severalTx=manual, order=list(first.values()), pairs=orders(out)))
    before = collections.defaultdict(list)
    for r in res:
        if r['severalTx']: continue
        for (a, b), gate in r['pairs'].items(): before[a, b].append((r['entry'], gate))
    for r in res: del r['pairs']
    pairs = []
    for a, b in sorted(before):
        if a < b and (b, a) in before:
            x, y = before[a, b], before[b, a]; pairs.append(dict(tables=[a, b], firstThen=sorted({e for e, _ in x})[:8], opposite=sorted({e for e, _ in y})[:8], counts=[len({e for e, _ in x}), len({e for e, _ in y})], commonFirst=sorted(set.intersection(*(g[0] for _, g in x + y))), commonFirstMaybe=sorted(set.intersection(*(g[1] for _, g in x + y)) - set.intersection(*(g[0] for _, g in x + y)))))
    return res, pairs, dict(lost)


if __name__ == '__main__':
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import run; cols = run.Lines().columns(); us = usages(cols); ls, ps, lost = locks(cols)
    print('쓰는 곳', len(us), collections.Counter((u['kind'], u['how']) for u in us)); used = {(u['table'], u['column']) for u in us}; print('쓰는 곳을 찾지 못한 칸', sum((t, c) not in used for t, cs in cols.items() for c in cs), '/', sum(map(len, cols.values())))
    print('트랜잭션', len(ls), '거꾸로인 짝', len(ps), lost)
    for r in ls:
        if r['entry'] in ('OrderCancelService.cancelByCustomer', 'OrderCreateService.create', 'PaymentService.applyPgResult'): print(r['entry'], r['severalTx'], [(o['table'], o['how']) for o in r['order']])
    for p in sorted(ps, key=lambda p: -min(p['counts']))[:12]: print(p)
