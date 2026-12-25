#!/usr/bin/env python3
"""세션들이 얼마나 일했는지를 대화 기록의 때와 도구 이름으로만 셈 (24번 세션, 12-25). 글의 내용은 읽어 내지 않는다.
사용: python3 tools/pdfgen/devlog/session_activity.py <때1> <때2> ...   예: 11:42 13:42 14:00 18:00
세는 것: 그 구간의 셸 명령 수, 하나라도 명령을 낸 세션 수, 10분 칸마다 일한 세션 수의 가운데 값, 맥북에서 무거운 명령(빌드, 타입 검사, 화면 시험, Docker)의 수"""
import json, re, statistics as st, sys
from collections import defaultdict
from datetime import datetime, timedelta
from pathlib import Path
DAY = '2026-12-25 '; T = lambda s: datetime.strptime(DAY + s, '%Y-%m-%d %H:%M')
HEAVY = re.compile(r'gradlew|\btsc\b|next build|vite build|eslint|oxlint|playwright|\bdocker\b|build_turn|wkpdf|npm (run|ci|install)')
ASK = re.compile(r'\bgh (run|api|pr)\b')


def rows():
    seen = set()
    for f in (Path.home() / '.claude/projects/-Volumes-Extreme-SSD-fastcampus-OnlineStorePortfolio2').glob('*.jsonl'):
        if datetime.fromtimestamp(f.stat().st_mtime) < T('08:00'): continue
        for l in open(f, errors='ignore'):
            if '"tool_use"' not in l or '2026-12-2' not in l: continue
            try: d = json.loads(l)
            except ValueError: continue
            t = d.get('timestamp', '')
            if not t: continue
            w = datetime.strptime(t[:19], '%Y-%m-%dT%H:%M:%S') + timedelta(hours=9)
            for c in (d.get('message') or {}).get('content') or []:
                if isinstance(c, dict) and c.get('type') == 'tool_use' and c['id'] not in seen:
                    seen.add(c['id']); cmd = str((c.get('input') or {}).get('command', '')) if c['name'] == 'Bash' else ''
                    yield w, d.get('sessionId') or f.stem, c['name'], bool(HEAVY.search(cmd)), bool(ASK.search(cmd))


def main():
    R = list(rows()); a = sys.argv[1:]
    for s, e in zip(map(T, a[::2]), map(T, a[1::2])):
        q = [r for r in R if s <= r[0] < e]; h = (e - s).seconds / 3600; box = defaultdict(set)
        for r in q: box[int((r[0] - s).seconds // 600)].add(r[1])
        b = [r for r in q if r[2] == 'Bash']; n = max(1, int((e - s).seconds // 600))
        print(f'{s:%H:%M}~{e:%H:%M} 일한 세션 {len({r[1] for r in q})} | 10분마다 일한 세션의 가운데 {st.median([len(box[i]) for i in range(n)])} | 시간당: 도구 {len(q)/h:.0f}, 셸 명령 {len(b)/h:.0f}, 무거운 명령 {sum(r[3] for r in b)/h:.0f}, GitHub 조회 {sum(r[4] for r in b)/h:.0f}')


main()
