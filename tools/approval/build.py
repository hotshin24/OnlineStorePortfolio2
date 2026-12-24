#!/usr/bin/env python3
"""승인 대기 통합 문서를 만든다 (1번 세션).
원문은 각 세션의 질문 문서에서 그대로 가져오고, 이 파일은 순서·막힌 세션·의존만 가진다.
사용: python3 tools/approval/build.py [--check]
답이 오면 DONE에 (번호: (날짜, 답, 어디서))를 더하고 다시 만든다."""
import re, subprocess, sys, os
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, 'docs/승인대기_통합.md')
D2 = 'docs/db/2차재설계/질문모음_답대기.md'; D3 = 'docs/db/3차재설계/질문모음_답대기.md'; D4 = 'docs/db/4차재설계/질문모음_답대기.md'
RV = 'docs/db/3차재설계/상품평먼저열기_질문.md'; CSQ = 'docs/db/3차재설계/고객센터먼저열기_질문.md'
DL = 'docs/db/2차구현/질문_배송회수_사고.md'; X = 'docs/승인대기_1번원문.md'
A22 = 'origin/s22-admin-expansion:docs/db/2-4차구현/관리자화면/'; A21 = 'origin/s21-customer-expansion:docs/db/2-4차구현/'
ST = 'origin/s13-storage:docs/아키텍처고도화/저장용량_관제_설계.md'; AI = 'docs/AI서비스검토/'
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'plan.py'), encoding='utf-8').read())
_c = {}
def text(src):
    if src not in _c:
        if ':' in src: _c[src] = subprocess.run(['git', 'show', src], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        else: _c[src] = open(os.path.join(ROOT, src), encoding='utf-8').read()
    return _c[src]
def section(src, key):
    lines = text(src).split('\n'); hit = None
    if key == '*': hit = 0
    else:
        for i, l in enumerate(lines):  # 제목이 번호로 시작하는 절이 먼저다
            if re.match(r'#{1,5} (\d+\. )?' + re.escape(key) + r'(?![0-9])', l): hit = i; break
        for i, l in enumerate(lines) if hit is None else ():
            if re.match(r'#{1,5} ', l) and re.search(r'(?<![A-Za-z0-9-])' + re.escape(key) + r'(?![0-9])', l): hit = i; break
    if hit is None: raise SystemExit(f'원문 없음: {src} {key}')
    lv = len(re.match(r'#+', lines[hit]).group()); body = []; fence = False
    for l in lines[hit + 1:]:
        if l.startswith('```'): fence = not fence
        m = re.match(r'(#+) ', l)
        if m and not fence and len(m.group(1)) <= lv and key != '*': break
        body.append(('**' + l.lstrip('# ') + '**') if (m and not fence) else l)
    t = re.sub(r'^#+ ', '', lines[hit])
    t = re.sub(r'^(\d+\. )', '', t); t = re.sub(r'^' + re.escape(key) + r'[.:]? *', '', t); t = re.sub(r'\s*\(' + re.escape(key) + r'[^)]*\)', '', t)
    b = '\n'.join(body); b = re.sub(r'\*\*답:\*\*\s*', '', b); b = re.sub(r'\n---\s*\n', '\n', b)
    t = re.sub(r'^질문 [A-Z]+-\d+: |\s*\(답 대기[^)]*\)', '', t)
    return t.strip(), re.sub(r'\n{3,}', '\n\n', b).strip()
def main():
    o = []; idx = []; n = 0; sess = {}; seen = set(); miss = []
    for g in GROUPS:
        g['items'] = [q for q in g['qs'] if q[0] not in DONE]
        
        if not g['items']: continue
        o.append(f"\n## {g['no']}. {g['title']} ({len(g['items'])}개)\n"); o.append(g['why'] + '\n')
        if g.get('together'): o.append('**함께 볼 것:** ' + g['together'] + '\n')
        if g.get('ans'): o.append('**모두 추천대로면:** ' + g['ans'] + '\n')
        for q in g['items']:
            qid, src, rec, blk = q[:4]; note = q[4] if len(q) > 4 else ''
            assert qid not in seen, qid; seen.add(qid)
            t, b = section(src, KEY.get(qid, qid)); n += 1
            for part, alt in (('무엇을 정하나', ()), ('예시', ('사례', '예:', '**예')), ('추천', ())):
                if part not in b and not any(a in b for a in alt): miss.append((qid, part))
            bs = ', '.join(f'{x}번' for x in blk) if blk else '없음'
            for x in blk: sess.setdefault(x, []).append((g['no'], qid))
            idx.append((g, qid, t, rec, blk))
            o.append(f'\n### {qid}. {t}\n\n**막힌 세션 {len(blk)}개:** {bs} · **추천:** {rec}' + (f' · {note}' if note else '') + f'\n\n{b}\n')
    h = [HEAD.replace('{N}', str(n)).replace('{G}', str(len(GROUPS)))]
    h.append('\n## 우선순위\n\n| 순서 | 묶음 | 질문 | 막힌 세션 | 답하면 바로 시작하는 일 |\n|--:|---|--:|---|---|')
    for g in GROUPS:
        bl = sorted({x for q in g['items'] for x in q[3]}); h.append(f"| {g['no']} | {g['title']} | {len(g['items'])} | {len(bl)}개: {', '.join(map(str, bl)) or '-'} | {g['open']} |")
    h.append(f'| | **합** | **{n}** | | |'); h.append('\n' + AFTER)
    h.append('\n## 세션별로 막힌 일\n\n| 세션 | 답이 없어 만들지 못하는 것 | 막는 묶음 | 답 없이 지금 하는 일 |\n|--:|---|---|---|')
    for s, (w, now) in STATE.items():
        gs = sorted({a for a, _ in sess.get(s, [])}); h.append(f"| {s} | {w} | {', '.join(map(str, gs)) or '-'} | {now} |")
    h.append('\n## 여기서 뺀 것\n\n' + DROP)
    h.append('\n## 이미 답하신 것\n\n| 번호 | 답 | 언제, 어디서 |\n|---|---|---|')
    for k, v in DONE.items(): h.append(f'| {k} | {v[1]} | {v[0]}, {v[2]} |')
    s = '\n'.join(h) + '\n' + '\n'.join(o)
    s = re.sub(r'\n{3,}', '\n\n', s) + '\n'
    if '--check' in sys.argv: print('질문', n, '빠진 부분', miss)
    else: open(OUT, 'w', encoding='utf-8').write(s); print(OUT, '질문', n, '줄', s.count('\n')); print('빠진 부분', miss)
main()
