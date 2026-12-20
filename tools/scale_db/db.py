import subprocess, os
ENV = {}
for l in open('/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2/.env'):
    l = l.strip()
    if l and not l.startswith('#') and '=' in l:
        k, v = l.split('=', 1); ENV[k] = v.strip('"')
def q(sql, owner=False):
    u = ENV['MYSQL_OWNER_USER'] if owner else ENV['MYSQL_USER']; p = ENV['MYSQL_OWNER_PASSWORD'] if owner else ENV['MYSQL_PASSWORD']
    r = subprocess.run(['docker', 'exec', '-i', 'shop-scale', 'mysql', f'-u{u}', f'-p{p}', 'shop', '-B', '--default-character-set=utf8mb4'], input=sql, capture_output=True, text=True, encoding='utf-8', errors='replace')
    if r.returncode: raise RuntimeError(r.stderr[-2000:])
    lines = r.stdout.splitlines()
    if not lines: return []
    h = lines[0].split('\t')
    return [dict(zip(h, [None if x == 'NULL' else x for x in l.split('\t')])) for l in lines[1:]]
