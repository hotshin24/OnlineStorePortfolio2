#!/usr/bin/env python3
# 3차 재설계 초안 생성기 (9번 세션). 설계/*.txt(제안)와 단일 출처(tools/pdfgen, 읽기만)를 견줘 검사하고 초안_*.md, 비교표를 만든다.
# 실행: python3 docs/db/3차재설계/도구/gen.py          (검사 오류가 있으면 문서를 쓰지 않고 종료 코드 1)
# 줄 형식: @테이블 | 한글 | 도메인파일 | 공통옵션(del,pii) | new | 합침=A,B       [묶음 이름]
#   =칸 [:: 비고]   ~새이름<옛이름 | 이유   *칸 | 논리명 | 타입 | NULL | 기본값 | 제약 | 이유(정의 변경)
#   +칸 | 논리명 | 타입 | NULL | 기본값 | 제약 | 이유   -칸 | 이유(삭제·이동)
#   >제목: 문장 (표 아래 설명)     !UK/!IX/!FK/!CK 문장
import os, re, sys
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.abspath(os.path.join(HERE, '../../../..')); OUT = os.path.dirname(HERE)
P = os.path.join(ROOT, 'tools/pdfgen')
sys.path[:0] = [os.path.join(P, 'ddl'), os.path.join(P, 'util')]
import model, phase_plan as pp
ALL = {}; OLD = {}
for f in ['common', 'adm', 'bat', 'sys', 'wms', 'cols', 'prd', 'inv', 'ord', 'pay', 'dlv', 'clm', 'dsp', 'rvw', 'prm', 'cs', 'stl', 'sou', 'ntf', 'stat']:
    m = model._load(f)
    for t in m.T:
        n = t['t']
        if n in ALL: continue
        ALL[n] = [c[0] for c in model.biz_cols(t)]
        if n in pp.P3:
            OLD[n] = dict(ko=t['ko'], biz={c[0]: c for c in model.biz_cols(t)}, sys=6 + (3 if t.get('ldel') else 0) + (4 if t.get('pii') else 0))
T = {'id': 'BIGINT', 'ts': 'DATETIME(6)', 'cd': 'VARCHAR(30)', 'yn': 'CHAR(1)', 'int': 'INT', 'amt': 'DECIMAL(15,0)', 'dt': 'DATE', 'json': 'JSON', 'hash': 'BINARY(32)', 'url': 'VARCHAR(500)', 'cn': 'VARCHAR(334)', 'ym': 'VARCHAR(6)'}
CLS = {'ID': r'BIGINT', 'NO': r'VARCHAR', 'CD': r'VARCHAR', 'NM': r'VARCHAR', 'YN': r'CHAR\(1\)', 'AMT': r'DECIMAL', 'QTY': r'INT|BIGINT|DEC', 'CNT': r'INT', 'RT': r'INT|DEC', 'AT': r'DATETIME', 'DT': r'DATE$',
       'CN': r'VARCHAR|TEXT|MEDIUMTEXT', 'DESC': r'VARCHAR', 'URL': r'VARCHAR', 'ENC': r'VARBINARY', 'HASH': r'BINARY', 'SN': r'INT', 'VAL': r'.', 'VER': r'INT|VARCHAR|BIGINT', 'YM': r'VARCHAR\(6\)', 'JSON': r'JSON', 'IP': r'VARCHAR', 'ADDR': r'VARCHAR'}
BAD = {'PREV', 'EVAL', 'CALC', 'ALLOC', 'AUTH', 'BG', 'CS', 'RESHIP', 'SHIPPING', 'INFO', 'DATA'}
D, ERR = [], []
def ty(s): return T.get(s, re.sub(r'^v\((\d+)\)$', r'VARCHAR(\1)', s))
for fn in sorted(os.listdir(os.path.join(HERE, '설계'))):
    if fn.startswith('._') or not fn.endswith('.txt'): continue
    cur = None
    for i, l in enumerate(open(os.path.join(HERE, '설계', fn), encoding='utf-8'), 1):
        l = l.rstrip('\n').strip()
        if not l or l.startswith('//'): continue
        k, r = l[0], l[1:].strip(); f = [x.strip() for x in r.split('|')]
        w = f'{fn}:{i}'
        if k == '@':
            opt = f[2] if len(f) > 2 else ''; mg = re.search(r'합침=(\S+)', r)
            cur = dict(t=f[0], ko=f[1], file=os.path.splitext(fn)[0], sys=6 + 3 * ('del' in opt.split(',')) + 4 * ('pii' in opt.split(',')), opt=opt, src=mg.group(1).split(',') if mg else ([f[0]] if f[0] in OLD else []), cols=[], gone=[], notes=[], cons=[], new='new' in f)
            D.append(cur); used = set(); cur['used'] = used; g = ''; continue
        if k == '[': g = r.rstrip(']'); continue
        if k == '>': cur['notes'].append(r); continue
        if k == '!': cur['cons'].append(r); continue
        def old(c):
            for s in cur['src']:
                if c in OLD[s]['biz']: return OLD[s]['biz'][c]
            ERR.append(f'{w} 옛 칸 없음 {c}'); return (c, '?', '', 'INT', 'N', '', '', '')
        ck = lambda s: re.sub(r'\s+', ' ', s.replace('(이름 후보)', '').replace(' (후보)', ''))
        if k == '=':
            c, _, note = r.partition('::'); c = c.strip(); o = old(c); used.add(c)
            cur['cols'].append((g, c, o[1], o[3], o[4], o[5], ck(o[6]), '유지', note.strip()))
        elif k == '~':
            nn, _, oo = f[0].partition('<'); o = old(oo.strip()); used.add(oo.strip())
            cur['cols'].append((g, nn.strip(), o[1], o[3], o[4], o[5], ck(o[6]), f'이름 (옛 `{oo.strip()}`)', f[1] if len(f) > 1 else ''))
        elif k in '*+':
            if len(f) != 7: ERR.append(f'{w} 칸 7개 아님 {len(f)}'); f = (f + [''] * 7)[:7]
            c = f[0]; kind = '추가'
            if k == '*':
                c, _, oo = c.partition('<'); c = c.strip(); oo = oo.strip() or c; old(oo); used.add(oo); kind = '변경' + (f' (옛 `{oo}`)' if oo != c else '')
            elif cur['src'] and any(c in OLD[s]['biz'] for s in cur['src']): ERR.append(f'{w} 이미 있는 칸을 추가 {c}')
            if not f[6]: ERR.append(f'{w} 이유 없음 {c}')
            cur['cols'].append((g, c, f[1], ty(f[2]), f[3], f[4], f[5], kind, f[6]))
        elif k == '-':
            old(f[0]); used.add(f[0]); cur['gone'].append((f[0], f[1] if len(f) > 1 else ''))
        else: ERR.append(f'{w} 모르는 줄 {l[:40]}')
NEW = {d['t']: [c[1] for c in d['cols']] for d in D}
for d in D:
    n = d['t']; w = n
    for s in d['src']:
        miss = [c for c in OLD[s]['biz'] if c not in d['used']]
        if miss: ERR.append(f'{w} 언급하지 않은 옛 칸 {miss}')
    d['biz'] = len(d['cols']); d['tot'] = d['biz'] + d['sys']
    if not 20 <= d['tot'] <= 40: ERR.append(f"{w} 전체 {d['tot']}개")
    names = [c[1] for c in d['cols']]; kos = [c[2] for c in d['cols']]
    for x in {x for x in names if names.count(x) > 1}: ERR.append(f'{w} 겹친 칸 {x}')
    for x in {x for x in kos if kos.count(x) > 1}: ERR.append(f'{w} 겹친 논리명 {x}')
    cons = ' '.join(d['cons'])
    for (_, c, ko, typ, nl, df, k, kind, why) in d['cols']:
        cl = c.rsplit('_', 1)[-1]
        if cl not in CLS: ERR.append(f'{w}.{c} 분류어 아님')
        elif not re.match(CLS[cl], typ): ERR.append(f'{w}.{c} 분류어와 타입 {typ}')
        if len(c) > 64: ERR.append(f'{w}.{c} 64자 초과')
        if kind != '유지' and BAD & set(c.split('_')): ERR.append(f'{w}.{c} 쓰지 않는 단어')
        if nl not in ('N', 'Y'): ERR.append(f'{w}.{c} NULL 칸 {nl}')
        for r in re.findall(r'FK → `?([A-Z_0-9]+)`?', k):
            if r not in ALL and r not in NEW: ERR.append(f'{w}.{c} 없는 부모 {r}')
        if 'FK →' in k and 'PK' not in k and f'({c}' not in cons.replace('`', '') : d.setdefault('fkix', []).append(c)
    for x in d['cons']:
        for nm in re.findall(r'\b((?:UK|IX|FK|CK)_[A-Z0-9_]+)', x):
            if len(nm) > 64: ERR.append(f'{w} 이름 64자 초과 {nm}')
        for c in re.findall(r'`([A-Z][A-Z0-9_]+)`', x):
            if c not in names and c not in ALL and c not in NEW and not c.startswith(('UK_', 'IX_', 'FK_', 'CK_')) and '_' in c and c.rsplit('_', 1)[-1] in CLS and c not in ('CREATED_AT', 'DELETED_AT', 'UPDATED_AT', 'CREATED_BY') and not any(c in v for v in list(ALL.values()) + list(NEW.values())): ERR.append(f'{w} 제약에 없는 칸 {c}')
done = {s for d in D for s in d['src']}
rest = [n for n in pp.P3 if n not in done]
if __name__ == '__main__':
    for e in ERR: print('오류', e)
    print(f'테이블 {len(D)}, 3차 44개 중 다룬 것 {len(done)}, 남은 것 {len(rest)}', rest if len(rest) < 12 else '')
    print('전', sum(len(OLD[s]['biz']) + OLD[s]['sys'] for s in done), '후', sum(d['tot'] for d in D))
    if ERR and '--force' not in sys.argv: sys.exit(1)
    files = {}
    for d in D: files.setdefault(d['file'], []).append(d)
    for fn, ds in files.items():
        tt = fn.split('_', 1)[1]
        L = [f'# 3차 {tt} 상세 설계 초안 (9번 세션)', '', '**확정이 아니다.** 답을 기다리는 제안이고 설계 원본(`tools/pdfgen`)과 DDL은 고치지 않았다. 이 파일은 `도구/gen.py`가 `도구/설계/' + fn + '.txt`에서 만든다. 고칠 때는 그 파일을 고친다.', '', '공통 컬럼: 시스템 6(생성·수정 행위자와 시각), 논리 삭제 3, 개인정보 보유 4.', '', '| 테이블 | 한글 이름 | 전 | 후 업무 | 후 공통 | 후 전체 |', '|---|---|--:|--:|--:|--:|']
        for d in ds: L.append(f"| `{d['t']}` | {d['ko']} | {' + '.join(str(len(OLD[s]['biz']) + OLD[s]['sys']) for s in d['src']) or '신설'} | {d['biz']} | {d['sys']} | **{d['tot']}** |")
        for i, d in enumerate(ds, 1):
            L += ['', f"## {i}. `{d['t']}` {d['ko']} — {' + '.join(str(len(OLD[s]['biz']) + OLD[s]['sys']) for s in d['src']) or '신설'} → {d['tot']} (업무 {d['biz']}, 공통 {d['sys']})", '']
            for x in d['notes']:
                a, _, b = x.partition(':'); L.append(f'- **{a}.** {b.strip()}')
            L += ['', '| # | 묶음 | 물리명 | 논리명 | 타입 | NULL | 기본값 | 제약 | 구분 | 이유·비고 |', '|--:|---|---|---|---|---|---|---|---|---|']
            for j, c in enumerate(d['cols'], 1): L.append(f'| {j} | {c[0]} | `{c[1]}` | {c[2]} | {c[3]} | {c[4]} | {c[5]} | {c[6]} | {c[7]} | {c[8]} |'.replace('|  |', '| |'))
            if d['gone']: L += ['', '뺀 칸: ' + '; '.join(f'`{a}` ({b})' for a, b in d['gone']) + '.']
            L += ['', '키·제약·인덱스', ''] + [f'- {x}' for x in d['cons']]
            if d.get('fkix'): L.append('- 위에 적지 않은 FK 칸의 단독 인덱스: ' + ', '.join(f'`{c}`' for c in d['fkix']))
        open(os.path.join(OUT, f'초안_{tt}.md'), 'w', encoding='utf-8').write('\n'.join(L) + '\n')
    b = lambda x: '20 미만' if x < 20 else '20~40' if x <= 40 else '40 초과'
    L = ['# 3차 44개 테이블 변경 전후 비교표 (9번 세션)', '', '`도구/gen.py`가 만든다. "후"는 **제안**이고 확정이 아니다. "전"은 단일 출처(`tools/pdfgen`)에서 센 값이다.', '', '| 도메인 | 테이블 (지금 이름) | 한글 이름 | 전 업무 | 전 공통 | 전 전체 | 전 판정 | 후 업무 | 후 공통 | 후 전체 | 추가 | 이름·정의 변경 | 뺌·이동 |', '|---|---|---|--:|--:|--:|---|--:|--:|--:|--:|--:|--:|']
    for d in D:
        src = d['src'] or [None]
        for q, s in enumerate(src):
            o = OLD.get(s); a = (len(o['biz']), o['sys'], len(o['biz']) + o['sys']) if o else ('-', '-', '신설')
            nm = f"`{s or d['t']}`" + (f" → `{d['t']}`" if s and s != d['t'] else '')
            aft = (d['biz'], d['sys'], f"**{d['tot']}**", sum(c[7] == '추가' for c in d['cols']), sum(c[7] not in ('추가', '유지') for c in d['cols']), len(d['gone'])) if q == 0 else ('↑', '↑', '↑', '↑', '↑', '↑')
            L.append(f"| {d['file'].split('_', 1)[1]} | {nm} | {o['ko'] if o else d['ko']} | {a[0]} | {a[1]} | {a[2]} | {b(a[2]) if o else '-'} | " + ' | '.join(map(str, aft)) + ' |')
    olds = [len(OLD[s]['biz']) + OLD[s]['sys'] for s in pp.P3]
    L += ['', f"- 전: 44개, 전체 {sum(olds)}칸. 20개 미만 {sum(x < 20 for x in olds)}, 20~40개 {sum(20 <= x <= 40 for x in olds)}, 40개 초과 {sum(x > 40 for x in olds)}.", f"- 후(제안): {len(D)}개, 전체 {sum(d['tot'] for d in D)}칸. 가장 적은 것 {min(d['tot'] for d in D)}, 가장 많은 것 {max(d['tot'] for d in D)}.", f'- 신설 {sum(1 for d in D if not d["src"])}개, 합쳐서 줄어드는 것 {sum(max(0, len(d["src"]) - 1) for d in D)}개.']
    open(os.path.join(OUT, '비교표_3차_44개.md'), 'w', encoding='utf-8').write('\n'.join(L) + '\n')
    print('문서 씀')
