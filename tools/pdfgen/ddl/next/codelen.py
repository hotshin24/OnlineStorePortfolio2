"""코드 값이 그 칸에 들어가는지 V 파일만 읽어 본다 (DB 없음). V62의 30자 칸에 33자 값이 있던 결함(23번이 찾음)을 다시 막는다.
① CHECK의 값 목록 ② 공통코드 사용 컬럼(SYS_CODE_GROUP_COLUMN)이 가리키는 칸과 그 그룹의 값. 사용: python3 tools/pdfgen/ddl/next/codelen.py [V 파일 폴더]"""
import glob, os, re, sys


def scan(mig):
    fs = sorted((f for f in glob.glob(os.path.join(mig, 'V*__*.sql')) if not os.path.basename(f).startswith('._')), key=lambda f: int(re.search(r'V(\d+)__', f)[1]))
    size, lists, group, use = {}, {}, {}, set()
    for f in fs:
        s = open(f, encoding='utf-8').read()
        for m in re.finditer(r'(?ms)^(?:CREATE TABLE (\w+) \(|ALTER TABLE (\w+)\b)(.*?);\s*$', s):
            t = m[1] or m[2]
            for c, l in re.findall(r'(?m)^\s+(?:(?:ADD|MODIFY) COLUMN )?(\w+) (?:VAR)?CHAR\((\d+)\)', m[3]): size[t, c] = int(l)
            for c, v in re.findall(r"\b(\w+) IN \(('[^)]*)\)", m[3]): lists.setdefault((t, c), set()).update(re.findall(r"'([^']*)'", v))
        for t, body in re.findall(r'^INSERT INTO (SYS_CODE|SYS_CODE_GROUP_COLUMN) \([^;]*?VALUES\s*(.*?);[ \t]*\n', s, re.S | re.M):
            for r in re.findall(r'(?m)^\((.*)$', body):
                # 사용 컬럼 행은 그룹을 번호로 가리킨다: 값 (번호, 그룹 번호, '그룹', '값', …) / 사용 (그룹 번호, '테이블', '컬럼', …)
                num = re.findall(r'^\s*(\d+)(?:,\s*(\d+))?', r)[0]; q = re.findall(r"'((?:[^']|'')*)'", r)
                if t == 'SYS_CODE': group.setdefault(num[1], set()).add(q[1])
                else: use.add((num[0], q[0], q[1]))
    return size, lists, group, use


def check(mig):
    size, lists, group, use = scan(mig); bad = []; n = 0
    for k, vs in lists.items():
        for v in vs:
            n += 1
            if k in size and len(v) > size[k]: bad.append(f'{k[0]}.{k[1]}는 {size[k]}자인데 CHECK의 값 {v}는 {len(v)}자')
    for g, t, c in use:
        for v in group.get(g, ()):
            n += 1
            if (t, c) in size and len(v) > size[t, c]: bad.append(f'{t}.{c}는 {size[t, c]}자인데 공통코드 그룹 {g}의 값 {v}는 {len(v)}자')
    assert len(use) > 700, '공통코드 사용 컬럼을 읽지 못함'
    return n, sorted(set(bad))


if __name__ == '__main__':
    d = sys.argv[1] if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), *['..'] * 4, 'db', 'migration'))
    n, bad = check(d)
    for b in bad: print('✗', b)
    print('본 값', n, '칸보다 긴 것', len(bad)); sys.exit(1 if bad else 0)
