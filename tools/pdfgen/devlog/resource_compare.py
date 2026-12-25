#!/usr/bin/env python3
"""맥북 자원 관리의 전후를 같은 기준으로 셈 (24번 세션, 12-25). 기준은 결과를 보기 전에 정했다.
사용: python3 tools/pdfgen/devlog/resource_compare.py <때1> <때2> [<때3> <때4> ...]   예: 10:42 13:42 14:00 17:00
GitHub의 시험은 만든 때가 구간 안인 것. 끝난 것만 성공, 실패로 센다."""
import json, re, statistics as st, subprocess, sys
from datetime import datetime, timedelta
from pathlib import Path
D = Path('/Volumes/Extreme SSD/fastcampus/stability_session1'); DAY = '2026-12-25 '
T = lambda s: datetime.strptime(DAY + s, '%Y-%m-%d %H:%M')
utc = lambda s: datetime.strptime(s, '%Y-%m-%dT%H:%M:%SZ') + timedelta(hours=9)
mid = lambda v, n=1: round(st.median(v), n) if v else '재지 않음'


def runs():
    o = []
    for w in ('db-test.yml', 'e2e.yml'):
        r = subprocess.run(['gh', 'run', 'list', '--workflow', w, '--limit', '900' if w[0] == 'd' else '300', '--json', 'conclusion,status,createdAt,updatedAt,startedAt,headBranch'], capture_output=True, text=True, check=True)
        o += [dict(x, w=w) for x in json.loads(r.stdout)]
    return o


def pairs(f, word):
    op, out = {}, []
    for l in (D / f).read_text().split('\n'):
        m = re.match(rf'(\S+) {word} (시작|끝) 12-25 (\d\d:\d\d)', l)
        if not m: continue
        if m[2] == '시작': op[m[1]] = T(m[3])
        elif m[1] in op: a = op.pop(m[1]); out.append((a, (T(m[3]) - a).seconds / 60))
    return out


def main():
    R, B, a = runs(), pairs('build_turn.log', '빌드'), sys.argv[1:]
    res = [l.split('\t') for l in (D / 'resource.tsv').read_text().split('\n')[1:] if l]
    for s, e in zip(map(T, a[::2]), map(T, a[1::2])):
        h = (e - s).seconds / 3600; print(f'\n## {s:%H:%M}~{e:%H:%M} ({h:.2f}시간)')
        for w in ('db-test.yml', 'e2e.yml'):
            q = [r for r in R if r['w'] == w and s <= utc(r['createdAt']) < e]; ok = [r for r in q if r['conclusion'] == 'success']
            dur = [(utc(r['updatedAt']) - utc(r['startedAt'])).seconds / 60 for r in ok]
            print(w, '부름', len(q), '성공', len(ok), '실패', sum(r['conclusion'] == 'failure' for r in q), '취소', sum(r['conclusion'] == 'cancelled' for r in q),
                  '도는 중', sum(r['status'] != 'completed' for r in q), '| 시간당 성공', round(len(ok) / h, 1), '| 성공한 것의 가운데 시간(분)', mid(dur), '| 가장 이른 기록', min(utc(r['createdAt']) for r in R if r['w'] == w).strftime('%m-%d %H:%M'))
            f = [r for r in R if r['w'] == w and r['status'] == 'completed' and s <= utc(r['updatedAt']) < e]   # 줄이 길면 만든 때로 센 값이 뒤 구간에 불리하다
            print('   끝난 때로 셈: 시간당 끝난 것', round(sum(r['conclusion'] in ('success', 'failure') for r in f) / h, 1), '성공', round(sum(r['conclusion'] == 'success' for r in f) / h, 1), '| 지금 줄 선 것', sum(r['status'] == 'queued' for r in R if r['w'] == w))
        b = [d for t, d in B if s <= t < e]
        print('맥북 빌드', len(b), '| 시간당', round(len(b) / h, 1), '| 가운데 시간(분)', mid(b), '| 합(분)', round(sum(b)))
        z = [r for r in res if s <= datetime.strptime('2026-' + r[0], '%Y-%m-%d %H:%M') < e]
        print('자원 기록', len(z), '줄 | 부하 가운데', mid([float(r[1]) for r in z]), '최대', max([float(r[1]) for r in z], default='재지 않음'), '| 스왑 가운데(GB)', mid([int(r[2]) / 1024 for r in z]), '| 새로 밀려난 것 합(MB)', sum(int(r[4]) for r in z) if z else '재지 않음')
        n = subprocess.run(['git', 'log', 'origin/main', f'--since={s}', f'--until={e}', '-p', '-U0', '--format=', '--', 'docs/db/stabilization/과제목록_1차안정화.tsv'], capture_output=True, text=True).stdout
        done = lambda k: {m[1] for m in re.finditer(r'^\%s(STB-\d+)\t.*?\t(?:\*\*)?(?:완료|닫음)' % k, n, re.M)}
        print('완료로 바뀐 1차 과제', sorted(done('+') - done('-')))


main()
