import subprocess,re,sys,collections
R=sys.argv[1]
g=lambda *a: subprocess.run(['git',*a],capture_output=True,text=True).stdout
fs=[f for f in g('ls-tree','-r','--name-only',R,'db/migration').split() if re.search(r'/V\d+__',f)]
fs.sort(key=lambda f:int(re.search(r'V(\d+)__',f)[1]))
last={}; fk=collections.defaultdict(set); proc={}; dropped=set()
for f in fs:
    s=g('show',f'{R}:{f}'); v=int(re.search(r'V(\d+)__',f)[1])
    for m in re.finditer(r"CONSTRAINT (CK_\w+) CHECK \(((?:[^()']|'[^']*'|\([^()]*(?:\([^()]*\)[^()]*)*\))*)\)",s):
        n,b=m[1],m[2]; k=re.fullmatch(r"\s*(\w+) IN \(([^)]*)\)\s*",b)
        if not k: continue
        vals=set(re.findall(r"'([^']*)'",k[2]))
        if n in last and last[n][1]-vals: print(f'값이 줄어듦 V{last[n][0]} → V{v} {n}: {sorted(last[n][1]-vals)}')
        last[n]=(v,vals)
    for t,b in re.findall(r'(?:CREATE|ALTER) TABLE (\w+)\s*(.*?);\n',s,re.S):
        for c,p in re.findall(r'FOREIGN KEY \(([^)]*)\)\s*REFERENCES (\w+)',b): fk[p].add((t,c.strip(),v))
    for n,b in re.findall(r'CREATE PROCEDURE (\w+)(.*?)END\s*(?://|\$\$)',s,re.S): proc[n]=(v,b)
for name in [p for p in proc if 'PURGE' in p]:
    v,b=proc[name]; d=set(re.findall(r'DELETE\s+(?:\w+\s+)?FROM (\w+)',b))|set(re.findall(r'DELETE \w+ FROM (\w+)',b))
    if not d: continue
    ment=set(re.findall(r'[A-Z]{3}_[A-Z0-9_]+',b))
    miss=sorted({(p,t,c,x) for p in d for t,c,x in fk[p] if t not in ment})
    print(f'\n[{name}] 마지막 V{v}, 지우는 표 {len(d)}');  [print('   안 다룸:',*m) for m in miss]
