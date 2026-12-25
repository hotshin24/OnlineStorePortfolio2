"""V 파일들이 넣는 고정 번호가 겹치는지 본다: 공통코드 그룹·값, 배치 작업, 알림 템플릿, 권한, 역할 (2번).
가지를 따로 만들면 저마다는 맞아도 합쳤을 때 기본 키가 겹쳐 마이그레이션이 멈춘다. MySQL 없이 몇 초에 찾는다.
사용: python3 tools/pdfgen/ddl/next/dupes.py   (겹치면 종료 코드 1)"""
import collections, glob, os, re, sys
R = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), *['..'] * 4))
KEYS = {'SYS_CODE_GROUP': 1, 'SYS_CODE': 1, 'SYS_BATCH_JOB': 1, 'SYS_NOTIFICATION_TEMPLATE': 1, 'SYS_ADMIN_PERMISSION': 1, 'SYS_ADMIN_ROLE': 1}

def rows(s):
    """VALUES 뒤를 괄호와 따옴표를 세며 행으로 나눈다"""
    out, d, q, cur, i = [], 0, False, '', 0
    while i < len(s):
        c = s[i]
        if q:
            if c == "'" and s[i + 1:i + 2] == "'": cur += "''"; i += 2; continue
            if c == '\\': cur += s[i:i + 2]; i += 2; continue
            q = c != "'"
        elif c == "'": q = True
        elif c == '(':
            d += 1
            if d == 1: cur = ''; i += 1; continue
        elif c == ')':
            d -= 1
            if d == 0: out.append(cur)
        elif c == ';' and d == 0: break
        cur += c; i += 1
    return out

seen = collections.defaultdict(dict); bad = []
files = sorted((f for f in glob.glob(os.path.join(R, 'db/migration/V*__*.sql')) if not os.path.basename(f).startswith('._')), key=lambda f: int(re.search(r'V(\d+)__', f)[1]))
uniq = {'SYS_CODE': ('CODE_GROUP_ID', 'CODE_CD'), 'SYS_CODE_GROUP': ('CODE_GROUP_CD',), 'SYS_BATCH_JOB': ('JOB_CD',)}
for f in files:
    b = os.path.basename(f).split('__')[0]; s = re.sub(r'(?m)^\s*--.*$', '', open(f, encoding='utf-8').read())
    for m in re.finditer(r'INSERT INTO (\w+) \(([^)]*)\)\s*VALUES', s):
        t = m[1]
        if t not in KEYS: continue
        cols = [c.strip() for c in m[2].split(',')]
        for r in rows(s[m.end():]):
            v = re.findall(r"\s*('(?:[^'\\]|''|\\.)*'|[^,]*)(?:,|$)", r)
            for key in ((cols[0],), uniq.get(t, ())):
                if not key or not set(key) <= set(cols): continue
                k = tuple(v[cols.index(c)].strip().strip("'") for c in key)
                if not k[0] or k[0] == 'NULL': continue
                name = v[1].strip() + ' ' + (v[3].strip() if len(v) > 3 else '')
                if (key, k) in seen[t]: bad.append((t, key, k, seen[t][key, k], (b, name)))
                else: seen[t][key, k] = (b, name)
for x in bad: print('겹침', *x)
print('본 행', {t: sum(1 for k in d if len(k[0]) == 1 and k[0][0].endswith('_ID')) for t, d in seen.items()}, '겹침', len(bad))
sys.exit(1 if bad else 0)
