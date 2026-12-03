# 한 번 쓰는 변환기 (2026-12-03 DB 전환 결정 MY-1~MY-14): 단일 출처의 Oracle 타입·기본값 문자열과 64자 넘는 이름을 MySQL 규칙으로 바꾼다.
# 바꾸는 것: 따옴표로 둘러싼 타입 문자열 하나('VARCHAR2(30)', 'NUMBER(15)', 'TIMESTAMP', 'SYSTIMESTAMP' 등)와 f'VARCHAR2({n})',
#            `UK_…`·`IX_…` 등 64자 넘는 이름(줄인 이름 뒤에 "(원래 이름 …)"을 붙임, MY-6 A).
# 설명문 안의 Oracle 문장(ORA-02266, NVL, 함수 기반, 파티션 등)은 바꾸지 않는다(도메인별 질문 뒤에 고침).
# 사용: python3 tools/pdfgen/util/to_mysql.py [--dry]
import os, re, sys
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H)
from mysql import to_mysql_type, DEFAULTS, short_name

FILES = ['cmm/cmm.py', 'cols/data.py', 'cols/render.py', 'prd/data.py', 'prd/render.py', 'ord/data.py', 'ord/render.py',
         'pay/data.py', 'pay/render.py', 'dlv/data.py', 'dlv/render.py', 'inv/data.py', 'inv/render.py', 'testdata/load.py']
LIT = re.compile(r"(['\"])(VARCHAR2\(\d+(?: CHAR| BYTE)?\)|NUMBER\(\d+(?:,\s*\d+)?\)|RAW\(\d+\)|TIMESTAMP|BLOB|CLOB|SYSTIMESTAMP|SYSDATE)\1")
NAME = re.compile(r"['\"]([A-Z][A-Z0-9_]{1,})['\"]")
ASSIGN = re.compile(r"^\s*([A-Z][A-Z0-9_]*)\s*=")
LONG = re.compile(r"\b(PK|FK|UK|IX|CK)_([A-Z0-9_]{60,})\b")
TABLES = None

def tables():
    global TABLES
    if TABLES is None:
        root = os.path.join(H, '..'); s = ''
        for f in FILES: s += open(os.path.join(root, f), encoding='utf-8').read()
        TABLES = sorted(set(re.findall(r"\b((?:CMM|MBR|PRD|DSP|PRM|ORD|PAY|CLM|DLV|WMS|INV|SCM|RVW|CS|STL|ADM|SYS|NTF|BAT)_[A-Z0-9_]+)\b", s)), key=len, reverse=True)
    return TABLES

def shorten(m):
    full = m.group(0)
    if len(full) <= 64: return full
    rest = m.group(2)
    t = next(t for t in tables() if rest.startswith(t + '_'))
    return short_name(full, t)

def conv_line(line, stats):
    def rep(m):
        q, lit = m.group(1), m.group(2)
        if lit in DEFAULTS: new = DEFAULTS[lit]
        else:
            a = ASSIGN.match(line)
            if a and a.end() <= m.start(): name = '_' + a.group(1)        # AMT = 'NUMBER(15)' 같은 상수
            else:
                ns = [n for n in NAME.finditer(line[:m.start()])]
                name = ns[0].group(1) if ns else ''
            new = to_mysql_type(name, lit)
        stats[lit + ' → ' + new] = stats.get(lit + ' → ' + new, 0) + 1
        return q + new + q
    line = LIT.sub(rep, line)
    line = line.replace("f'VARCHAR2({n})'", "f'VARCHAR({n})'")
    def lrep(m):
        s = shorten(m)
        if s != m.group(0): stats['이름 줄임'] = stats.get('이름 줄임', 0) + 1
        return s
    if LONG.search(line):
        olds = [x.group(0) for x in LONG.finditer(line) if len(x.group(0)) > 64]
        line = LONG.sub(lrep, line)
        for o in olds:   # 줄인 이름 바로 뒤 백틱 다음에 원래 이름을 남긴다
            s = shorten(re.match(LONG, o))
            line = line.replace(f'`{s}`', f'`{s}` (원래 이름 `{o}`, MY-6 A)', 1)
    return line

def main(dry):
    root = os.path.join(H, '..'); stats = {}
    for f in FILES:
        p = os.path.join(root, f); src = open(p, encoding='utf-8').read()
        out = ''.join(conv_line(l, stats) for l in src.splitlines(keepends=True))
        if not dry and out != src: open(p, 'w', encoding='utf-8').write(out)
        print(f, '바뀜' if out != src else '그대로')
    for k, v in sorted(stats.items()): print(f'{v:5d}  {k}')

if __name__ == '__main__':
    main('--dry' in sys.argv)
