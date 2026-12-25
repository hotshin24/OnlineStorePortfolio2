#!/usr/bin/env python3
"""세션 작업 폴더(s1, s4-p2 …)의 크기를 세션 번호마다: collect.py가 부른다. 읽기만 하고 지우지 않는다.
재는 데 디스크를 많이 읽으므로 8시간에 한 번만 새로 재고, 그 사이에는 앞의 값과 앞의 잰 때를 그대로 쓴다. 폴더 이름과 경로는 내보내지 않고 세션 번호만 적는다.
크기는 du의 차지한 양이다. 맥의 복제(cp -c)는 여러 폴더가 같은 자리를 나눠 써도 폴더마다 세므로, 합계가 실제 쓴 양보다 클 수 있다"""
import os, re, subprocess
from datetime import datetime, timedelta

EVERY, LIMIT = timedelta(hours=8), 240      # 8시간, 폴더 하나에 4분까지


def number(name):
    m = re.fullmatch(r's(\d{1,3})(?!\d).*', name)
    return int(m[1]) if m else None


def du(path):
    """차지한 바이트. 끝까지 읽지 못했으면(시간 초과, 지워지는 중) None이고 0이 아니다"""
    try: r = subprocess.run(['nice', '-n', '19', 'du', '-skx', path], capture_output=True, text=True, timeout=LIMIT)
    except (OSError, subprocess.SubprocessError): return None
    return int(r.stdout.split()[0]) * 1024 if r.returncode == 0 and r.stdout.strip() else None


def measure(root, size=du):
    """폴더를 하나씩 차례로. 한 세션의 폴더가 여럿이면 더하고, 하나라도 재지 못하면 그 세션은 모름"""
    by = {}
    for n in sorted(os.listdir(root)):
        k, p = number(n), os.path.join(root, n)
        if k is not None and os.path.isdir(p) and not os.path.islink(p): by.setdefault(k, []).append(size(p))
    return [dict(session=k, bytes=None if None in v else sum(v)) for k, v in sorted(by.items())]


def sessions(root, before, now, size=du):
    """@param before 앞 파일의 sessions @param now 지금(시간대가 있는 ISO 글). 재지 못했으면 앞의 것을 그대로 두어 잰 때가 새것처럼 보이지 않게 한다"""
    if before and datetime.fromisoformat(now) - datetime.fromisoformat(before['measuredAt']) < EVERY - timedelta(minutes=10): return before
    try: items = measure(root, size)
    except OSError: return before
    return dict(measuredAt=now, items=items) if items else before
