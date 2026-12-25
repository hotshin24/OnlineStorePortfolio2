#!/usr/bin/env python3
"""맥의 디스크, Docker 크기, 백업 상태를 관제가 읽을 파일 하나로: collect.py <출력.json> [--db <DB 컨테이너>]... [--sessions <세션 폴더들이 있는 곳>] <보관 폴더> [<보관 폴더> ...]
읽기만 한다(df, docker system df, DB 폴더와 보관 폴더의 파일 크기). 지우거나 정리하는 명령은 없다. 1시간에 한 번 돌리면 된다. 서버는 이 파일만 읽고 Docker 권한이 없다.
이름은 정해진 코드(INTERNAL, IMAGES …)로만 적고 경로와 볼륨 이름은 적지 않는다. DB는 --db로 준 이름으로 적는다. 재지 못한 것은 null이고 0이 아니다"""
import json, os, re, subprocess, sys, time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'db_archive'))
import status as backup
from sessions import sessions

DISKS = {'INTERNAL': '/', 'EXTERNAL': '/Volumes/Extreme SSD'}
TYPES = {'Images': 'IMAGES', 'Containers': 'CONTAINERS', 'Local Volumes': 'VOLUMES', 'Build Cache': 'BUILD_CACHE'}
UNIT = {'B': 1, 'kB': 10**3, 'MB': 10**6, 'GB': 10**9, 'TB': 10**12}


def disk(code, path):
    """내장은 / 로 잰다(자료 볼륨과 남은 공간을 함께 쓴다). 외장은 꽂혀 있을 때만. 빠지면 같은 이름의 빈 폴더가 남아 내장 디스크의 크기가 나올 수 있어 붙은 자리인지 본다"""
    if not os.path.ismount(path): return dict(code=code, available=False)
    s = os.statvfs(path)
    return dict(code=code, available=True, totalBytes=s.f_blocks * s.f_frsize, freeBytes=s.f_bavail * s.f_frsize)


def size(text):
    m = re.match(r'([\d.]+)\s*([kMGT]?B)', text)
    return round(float(m[1]) * UNIT[m[2]])


def docker():
    """Docker가 알려 주는 크기는 반올림한 값이다(예: 41.74GB). 꺼져 있거나 오래 걸리면 null"""
    try: r = subprocess.run(['docker', 'system', 'df', '--format', '{{json .}}'], capture_output=True, text=True, timeout=60, check=True)
    except (OSError, subprocess.SubprocessError): return None
    rows = [json.loads(l) for l in r.stdout.splitlines() if l.strip()]
    return [dict(type=TYPES[x['Type']], count=int(x['TotalCount']), bytes=size(x['Size']), reclaimableBytes=size(x['Reclaimable'])) for x in rows if x['Type'] in TYPES]


def kind(path):
    """DB 폴더 안의 파일 하나가 어느 갈래인가. 모르는 파일도 버리지 않고 SYSTEM에 넣어 합이 폴더 전체와 같게 한다"""
    head, _, rest = path.partition('/')
    if head == '#innodb_redo' or re.fullmatch(r'ib_logfile\d+', path): return 'redo'
    if head == '#innodb_temp' or path == 'ibtmp1': return 'temp'
    if re.fullmatch(r'(undo_\d+|.*\.ibu)', path): return 'undo'
    if re.fullmatch(r'binlog\.(\d+|index)', path): return 'binlog'
    if rest.endswith('.ibd') and head not in ('mysql', 'sys', 'performance_schema'): return 'tables'
    return 'system'


def files(db):
    """DB 폴더의 파일 크기(파일의 길이). DB 계정과 비밀번호를 쓰지 않고 파일의 이름과 크기만 읽는다. 꺼져 있거나 읽지 못하면 available=False"""
    cmd = 'cd /var/lib/mysql && for f in * */*; do [ -f "$f" ] && stat -c "%s|%n" "$f"; done; true'   # 재는 사이에 지워진 파일(redo, 임시)은 건너뛴다
    try: r = subprocess.run(['docker', 'exec', db, 'sh', '-c', cmd], capture_output=True, text=True, timeout=60, check=True)
    except (OSError, subprocess.SubprocessError): return dict(db=db, available=False)
    out = dict(tables=0, binlog=0, redo=0, undo=0, temp=0, system=0)
    for l in r.stdout.splitlines():
        n, _, path = l.partition('|')
        out[kind(path)] += int(n)
    return dict(db=db, available=out['system'] > 0, **out) if out['system'] else dict(db=db, available=False)


def virtual(db):
    """Docker 가상 디스크 안에서 쓴 양(DB 컨테이너가 보는 디스크). 맥에 있는 가상 디스크 파일의 크기(fileBytes)는 다른 앱의 폴더에 있어 재지 않는다: 권한 창을 띄우지 않으려는 것. null은 모름이다"""
    try: r = subprocess.run(['docker', 'exec', db, 'df', '-B1', '--output=used', '/var/lib/mysql'], capture_output=True, text=True, timeout=30, check=True)
    except (OSError, subprocess.SubprocessError): return dict(code='DOCKER', disk='INTERNAL', available=False, fileBytes=None, usedBytes=None)
    return dict(code='DOCKER', disk='INTERNAL', available=True, fileBytes=None, usedBytes=int(r.stdout.split()[-1]))


def backups(places):
    """폴더마다 따로 읽는다. 폴더가 보여도 맥이 읽기를 막을 수 있다(예약 작업의 외장 디스크). 그때는 그 폴더만 "확인할 수 없음"이고 디스크와 다른 폴더는 그대로 적는다"""
    out = dict(version=backup.status()['version'], places=[], copies=[])
    for d in places:
        try: b = backup.status(d)
        except OSError: b = dict(places=[dict(name=os.path.basename(os.path.normpath(d)), available=False, unfinishedCnt=0)], copies=[])
        out['places'] += b['places']; out['copies'] += b['copies']
    return out


def collect(*places, dbs=()):
    b = backups(places)
    return dict(version=1, collectedAt=backup.iso(time.time()), disks=[disk(c, p) for c, p in DISKS.items()], docker=docker(), files=[files(d) for d in dbs] or None, virtualDisks=[virtual(dbs[0])] if dbs else None, backup=dict(version=b['version'], places=b['places'], copies=b['copies']))


def health(d, before):
    """항목마다 마지막으로 잰 때(lastOkAt)와 언제부터 재지 못했는지(failedSince). 앞의 파일에서 이어받는다. 한 번도 재지 못했으면 lastOkAt이 null"""
    old = {(x['kind'], x['name']): x for x in (before.get('health') or [])}
    now, seen = d['collectedAt'], [('DISK', x['code'], x['available']) for x in d['disks']] + [('DOCKER', 'DOCKER', d['docker'] is not None)]
    seen += [('FILES', x['db'], x['available']) for x in d['files'] or []] + [('PLACE', x['name'], x['available']) for x in d['backup']['places']]
    out = []
    for kind_, name, ok in seen:
        o = old.get((kind_, name), {})
        out.append(dict(kind=kind_, name=name, lastOkAt=now if ok else o.get('lastOkAt'), failedSince=None if ok else o.get('failedSince') or now))
    return out


def last(path):
    """앞서 적은 파일. 없거나 깨졌으면 이어받을 것이 없다"""
    try:
        with open(path, encoding='utf-8') as f: d = json.load(f)
        return d if isinstance(d, dict) else {}
    except (OSError, ValueError): return {}


def save(out, d):
    tmp = out + '.part'
    with open(tmp, 'w', encoding='utf-8') as f: json.dump(d, f, ensure_ascii=False, indent=1)
    os.replace(tmp, out)      # 읽는 쪽이 반만 쓰인 파일을 보지 않게


if __name__ == '__main__':
    out, rest, dbs, root = sys.argv[1], sys.argv[2:], [], None
    if '--sessions' in rest: i = rest.index('--sessions'); root = rest[i + 1]; del rest[i:i + 2]
    while '--db' in rest: i = rest.index('--db'); dbs.append(rest[i + 1]); del rest[i:i + 2]
    d = collect(*rest, dbs=dbs); before = last(out); d['health'] = health(d, before)
    d['sessions'] = before.get('sessions')      # 세션 폴더를 재는 데 몇 분 걸릴 수 있어, 나머지 값을 먼저 놓는다
    save(out, d)
    if root:
        got = sessions(root, d['sessions'], d['collectedAt'])
        if got != d['sessions']: d['sessions'] = got; save(out, d)
