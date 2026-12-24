# 코드 값이 그 칸의 길이에 들어가는지 (글 대조, DB 없음). CHECK ... IN (값) 목록의 값이 VARCHAR(n)보다 길면 그 값은 한 번도 저장할 수 없다.
import glob, re, sys, os
bad = n = cols = 0; D = sys.argv[1] if len(sys.argv) > 1 else 'db/migration'
for f in sorted(glob.glob(D + '/V*.sql'), key=lambda x: int(re.search(r'/V(\d+)', x).group(1))):
    s = open(f).read()
    for t, body in re.findall(r'CREATE TABLE (\w+) \((.*?)\n\)', s, re.S):
        L = {c: int(k) for c, k in re.findall(r'^\s+(\w+) (?:VAR)?CHAR\((\d+)\)', body, re.M)}; cols += len(L)
        for c, v in re.findall(r"\b(\w+) (?:NOT )?IN \(('[^)]*')\)", body) + re.findall(r"\b(\w+) = ('\w+')", body):
            for x in re.findall(r"'([^']*)'", v):
                if c in L:
                    n += 1
                    if len(x) > L[c]: bad += 1; print(f'{os.path.basename(f)} {t}.{c} VARCHAR({L[c]}) < {x} ({len(x)}자)')
print(f'글자 칸 {cols}개, 값 {n}개를 봄. 너무 긴 것 {bad}'); sys.exit(bool(bad))
