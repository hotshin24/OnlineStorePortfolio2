"""조회문의 표·칸·코드 값을 최신 V 파일과 대조 (DB 접속 없음). fill.py와 vc/verify.py가 쓴다"""
import glob, os, re
REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
T = {}
for f in glob.glob(REPO + '/db/migration/V*.sql'):
    if '/._' in f: continue
    for m in re.finditer(r'^CREATE TABLE (\w+) \((.*?)^\) ENGINE', open(f, encoding='utf-8').read(), re.S | re.M):
        T[m[1]] = set(re.findall(r'^  (?!CONSTRAINT|UNIQUE|KEY|PRIMARY)(\w+) ', m[2], re.M))
ENUM = {}
for f in glob.glob(REPO + '/db/migration/V*.sql'):
    if '/._' in f: continue
    for m in re.finditer(r'^CREATE TABLE (\w+) \((.*?)^\) ENGINE', open(f, encoding='utf-8').read(), re.S | re.M):
        for c, v in re.findall(r'CHECK \((\w+) IN \(([^)]*)\)\)', m[2]): ENUM[m[1], c] = set(re.findall(r"'([^']*)'", v))
def check(items):
    bad = 0
    for k, s in items:
        q = re.sub(r"'[^']*'", "''", s)
        al = {}
        for t, a in re.findall(r'(?:FROM|JOIN) ([A-Z]\w+) ([a-z]\w{0,2})\b', q): al.setdefault(a, set()).add(t)
        derived = set(re.findall(r'\) ([a-z]\w{0,2})\b', q))
        for ts in al.values():
            for t in ts:
                if t not in T: bad += 1; print(k, '없는 표', t)
        for a, col in re.findall(r'\b([a-z]\w{0,2})\.(\w+)', q):
            if a in al:
                if not any(col in T.get(t, ()) for t in al[a]) and a not in derived: bad += 1; print(k, '없는 칸', al[a], col)
            elif a not in derived: bad += 1; print(k, '없는 별칭', a)
        lits = [(a, c, v) for a, c, v in re.findall(r"\b([a-z]\w{0,2})\.(\w+) (?:=|<>) '([^']*)'", s)]
        for a, c, many in re.findall(r"\b([a-z]\w{0,2})\.(\w+) IN \(([^)]*)\)", s): lits += [(a, c, v) for v in re.findall(r"'([^']*)'", many)]
        for a, c, v in lits:
            es = [ENUM[t, c] for t in al.get(a, ()) if (t, c) in ENUM]
            if es and not any(v in e for e in es): bad += 1; print(k, '없는 코드 값', c, v)
    return bad
