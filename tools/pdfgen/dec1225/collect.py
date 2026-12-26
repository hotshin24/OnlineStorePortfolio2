#!/usr/bin/env python3
"""12-25에 답한 결정의 질문 원문을 모아 originals.json에 둔다 (24번 세션). 한 번 모으면 다시 돌릴 일은 새 답이 있을 때뿐이다.
원문은 줄이거나 고치지 않는다. 담는 것: shown(1번 창에서 사용자에게 보인 글), design(담당 세션의 자세한 질문 글), 저마다 있던 자리.
대화 원본과 night/는 저장소 밖이라 여기서 그 질문의 토막만 꺼낸다. 질문 밖의 말(서버 상태 등)은 담지 않는다."""
import glob, json, re, subprocess, sys, unicodedata
from pathlib import Path
R = Path(__file__).resolve().parents[3]; sys.path.insert(0, str(R / 'tools/pdfgen/ledger'))
N = Path('/Volumes/Extreme SSD/fastcampus/night'); BR = ('s29-phase3-front', 's22-admin-expansion', 's21-customer-expansion')
KEY = r'[A-Z]{1,3}-\d{1,4}'; nf = lambda s: unicodedata.normalize('NFC', s)
at = lambda k: rf'(?<![A-Za-z\d-]){re.escape(k)}(?!\d)'
TABLE = re.compile(r'^\|.*(방식|장점|단점|안 \||\| 안)', re.M)


def keys():
    rows = [l.split('\t') for l in (R / 'docs/문서관리/승인답_PDF대조표_1225.tsv').read_text().split('\n')[1:] if l]
    return [k for k in dict.fromkeys(r[1] for r in rows) if re.match(rf'^{KEY}$', k) and not k.startswith('STB')]


def heads(t, k):
    """제목(#)이나 굵은 줄로 시작하는 토막. 다음 같은 단계의 제목이나 다음 질문 앞에서 끝난다"""
    L = t.split('\n')
    for i, l in enumerate(L):
        if not re.search(at(k), l): continue
        if re.match(r'^#{1,6} ', l):
            d = len(l) - len(l.lstrip('#')); end = lambda x: re.match(r'^#{1,6} ', x) and len(x) - len(x.lstrip('#')) <= d
        elif re.match(r'^\*\*', l) and re.search(at(k), l.split('**')[1]):
            end = lambda x: re.match(rf'^(#{{1,6}} |---$|\*\*(\d+\. ?|(새 )?질문 ?)?[가-힣A-Z\d-]*\d[^*]*[.:?]|\d+[시분] 종합|위 \d+개|이 \d+개|답은 )', x) and not re.match(r'^\*\*추천', x)
        else: continue
        j = i + 1
        while j < len(L) and not end(L[j]): j += 1
        yield '\n'.join(L[i:j]).strip()


def rows(t, k):
    """표 한 줄로 물은 질문"""
    L = t.split('\n')
    for i, l in enumerate(L):
        if re.match(rf'^\|\s*\**{re.escape(k)}\**\s*\|', l):
            j = i
            while j and L[j - 1].startswith('|'): j -= 1
            if '추천' in L[j]: yield '\n'.join((L[j], L[j + 1], l))


def chats():
    for f in glob.glob(str(Path.home() / '.claude/projects/-Volumes-Extreme-SSD-fastcampus-OnlineStorePortfolio2/*.jsonl')):
        if '886eddf5' in f or Path(f).stat().st_mtime < 1766534400: continue
        for l in open(f, errors='ignore'):
            if '"assistant"' not in l or '2026-12-2' not in l: continue
            try: d = json.loads(l)
            except ValueError: continue
            if d.get('type') != 'assistant' or d.get('timestamp', '') < '2026-12-24T12': continue
            for c in d['message'].get('content', []):
                if isinstance(c, dict) and c.get('type') == 'text' and re.search(KEY, c['text']): yield 'ed6b24d1' in f, d['timestamp'][:16], c['text']


def main():
    T = {}
    for p in list((R / 'docs').rglob('*.md')) + list(N.rglob('*.md')):
        n = nf(str(p))
        if not re.search(r'승인묶음|개발기록|문서관리|질문원문_14개|/\._', n): T[n.replace(nf(str(R)) + '/', '').replace(str(N), '외장 night')] = p.read_text(errors='ignore')
    for b in BR:
        for f in subprocess.run(['git', '-c', 'core.quotepath=off', 'ls-tree', '-r', '--name-only', 'origin/' + b, 'docs/db/2-4차구현', 'docs/승인대기_통합.md'], capture_output=True, text=True, cwd=R).stdout.split('\n'):
            if f.endswith('.md') and '승인묶음' not in nf(f): T[f'{b} 가지의 {nf(f)}'] = subprocess.run(['git', 'show', f'origin/{b}:{f}'], capture_output=True, text=True, cwd=R).stdout
    C, out = list(chats()), {}
    for k in keys():
        shown, design, other = [], [], []
        for one, ts, t in C:
            if k not in t: continue
            for b in list(heads(t, k)) + list(rows(t, k)):
                if TABLE.search(b) or '| 추천 |' in b: (shown if one else other).append((ts, b))
        for f, t in T.items():
            if k in t:
                for b in heads(t, k):
                    if not TABLE.search(b): continue
                    h = b.split('\n')[0]; subs = sum(bool(re.match(r'^#{1,6} ', l) and re.search(KEY, l)) for l in b.split('\n')[1:])
                    design.append(((len(set(re.findall(KEY, h))) == 1, subs == 0, '추천' in b, not f.startswith('외장'), min(len(b), 6000)), f, b))
        o = {}
        if shown: o['shown'] = max(shown, key=lambda x: len(x[1]))   # 뒤의 정리표보다 물은 글이 길다
        if design: m = max(design); o['design'] = (m[1], m[2])
        if not shown and other: o['chat'] = max(other, key=lambda x: len(x[1]))
        out[k] = o
    (R / 'tools/pdfgen/dec1225/originals.json').write_text(json.dumps(out, ensure_ascii=False, indent=0))
    print(len(out), '보인 글', sum('shown' in v for v in out.values()), '자세한 글', sum('design' in v for v in out.values()), '둘 다 없음', [k for k, v in out.items() if not v], '둘째뿐', [k for k, v in out.items() if 'shown' not in v])


if __name__ == '__main__': main()
