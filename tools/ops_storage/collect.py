#!/usr/bin/env python3
"""맥의 디스크, Docker 크기, 백업 상태를 관제가 읽을 파일 하나로: collect.py <출력.json> <보관 폴더> [<보관 폴더> ...]
읽기만 한다(df, docker system df, 보관 폴더의 파일 크기). 지우거나 정리하는 명령은 없다. 1시간에 한 번 돌리면 된다. 서버는 이 파일만 읽고 Docker 권한이 없다.
이름은 정해진 코드(INTERNAL, IMAGES …)로만 적고 경로, 볼륨 이름, 컨테이너 이름은 적지 않는다. 재지 못한 것은 null이고 0이 아니다"""
import json, os, re, subprocess, sys, time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'db_archive'))
import status as backup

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


def collect(*places):
    b = backup.status(*places)
    return dict(version=1, collectedAt=backup.iso(time.time()), disks=[disk(c, p) for c, p in DISKS.items()], docker=docker(), backup=dict(version=b['version'], places=b['places'], copies=b['copies']))


if __name__ == '__main__':
    out = sys.argv[1]; tmp = out + '.part'
    with open(tmp, 'w', encoding='utf-8') as f: json.dump(collect(*sys.argv[2:]), f, ensure_ascii=False, indent=1)
    os.replace(tmp, out)      # 읽는 쪽이 반만 쓰인 파일을 보지 않게
