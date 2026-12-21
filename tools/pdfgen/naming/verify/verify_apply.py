"""1차 명명 실제 반영 독립 검증 (1번 세션, 통합 관리·검증). 승인 목록 v2 기준 (2026-12-21 최종 통합 검증).

    python3 tools/pdfgen/naming/verify/verify_apply.py [<출력 폴더>]   # 기본 docs/db/naming/verify

입력
- 승인 목록 docs/db/naming/approved_changes.json (SHA-256 고정, 다르면 멈춤)
- 기준: git show 278b6957 의 db/migration (반영 전)
- 대상: 작업 폴더의 db/migration, backend, frontend (반영 뒤)

검증은 읽기만 한다. 다른 세션 파일을 고치지 않는다.
판정
- 행 판정: approved 2,396 + linked 15 행마다 "반영됨 / 미반영 / 다름"
- 승인 밖 변경: 기준 스키마·공통코드와 작업 폴더를 승인 이름 지도로 맞춰 비교해, 승인 목록에 없는 차이를 모두 적는다
- 보류 35행: 바뀌지 않았는지
- 구현: 바뀐 이름(옛 이름)이 backend·frontend 에 남았는지 (같은 문자열을 다른 테이블이 그대로 쓰는 경우는 "문맥 확인"으로 따로 센다)
"""
import collections, hashlib, json, os, re, subprocess, sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..', '..'))
BASE = '278b6957'
SHA = 'b7e14ea7bdf9b76f7dadf49e952f0edec3ba8b57082f96e66fa6661c28a970d7'
JP = os.path.join(ROOT, 'docs', 'db', 'naming', 'approved_changes.json')

sys.argv_keep = list(sys.argv)
import importlib.util
spec = importlib.util.spec_from_file_location('chg', os.path.join(ROOT, 'tools', 'pdfgen', 'naming', 'changes.py'))
chg = importlib.util.module_from_spec(spec); spec.loader.exec_module(chg)  # 기준 커밋을 읽어 assert 로 스스로 확인한다
schema, seed = chg.schema, chg.seed


def vnum(f): return int(re.search(r'V(\d+)__', f).group(1))


def work_vfiles(lo, hi):
    d = os.path.join(ROOT, 'db', 'migration')
    return sorted((os.path.join(d, f) for f in os.listdir(d) if not f.startswith('._') and re.match(r'V\d+__.*\.sql$', f) and lo <= vnum(f) <= hi), key=vnum)


def base_vfiles(lo, hi): return [chg.git(f) for f in chg.vfiles(BASE, lo, hi)]


def main(out):
    raw = open(JP, 'rb').read()
    assert hashlib.sha256(raw).hexdigest() == SHA, '승인 목록 SHA-256 이 다름'
    D = json.loads(raw)
    assert D['기준 커밋'] == BASE
    rows = D['approved'] + D['linked']
    assert (len(D['approved']), len(D['linked']), len(D['pending'])) == (2417, 15, 35)

    TB, CONB, IDXB = schema(base_vfiles(1, 12))
    TW, CONW, IDXW = schema([open(f, encoding='utf-8').read() for f in work_vfiles(1, 12)])
    SB = seed(base_vfiles(18, 99))
    SW = seed([open(f, encoding='utf-8').read() for f in work_vfiles(18, 99)])
    conw = {(x['t'], x['name']): x for x in CONW + IDXW}
    conw_names = collections.Counter(x['name'] for x in CONW + IDXW)
    conb = {(x['t'], x['name']): x for x in CONB + IDXB}
    GB = {int(g['CODE_GROUP_ID']): g for g in SB['SYS_CODE_GROUP']}; GW = {int(g['CODE_GROUP_ID']): g for g in SW['SYS_CODE_GROUP']}
    CB = {int(c['CODE_ID']): c for c in SB['SYS_CODE']}; CW = {int(c['CODE_ID']): c for c in SW['SYS_CODE']}
    MW = {(r['TABLE_NM'], r['COLUMN_NM']): r for r in SW['SYS_CODE_GROUP_COLUMN']}
    MB = {(r['TABLE_NM'], r['COLUMN_NM']): r for r in SB['SYS_CODE_GROUP_COLUMN']}

    # 승인 이름 지도
    tmap = {r['현재 테이블명']: r['확정 테이블명'] for r in rows if r['대상 종류'] == '테이블'}
    cmap = {}  # (기준 테이블, 기준 컬럼) -> 확정 컬럼
    lmap = {}  # (기준 테이블, 기준 컬럼) -> 확정 논리명
    tymap = {}
    for r in rows:
        if r['대상 종류'] in ('컬럼', '공통 컬럼'):
            k = (r['현재 테이블명'], r['현재 컬럼명'])
            cmap[k] = r['확정 컬럼명']
            if '논리명' in r['변경 속성']: lmap[k] = r['확정 논리명']
            if '길이' in r['변경 속성']: tymap[k] = r['확정 타입']
    nmap = {}  # (기준 테이블, 기준 제약명) -> 확정 제약명
    for r in rows:
        if r['대상 종류'] in ('제약', '인덱스'):
            nmap[(r['현재 테이블명'], r['현재 제약 이름'])] = r['확정 제약 이름']
    T = lambda t: tmap.get(t, t)

    res = []  # (키, 종류, 판정, 내용)
    coderen = [(int(r['그룹 ID']), r['현재 코드값'], r['확정 코드값']) for r in rows if r['대상 종류'] in ('공통코드 값',) and '코드값' in r['변경 속성']]
    def put(r, ok, why=''): res.append((r['키'], r['대상 종류'], ok, why))

    # ------------------------------------------------------ 행 판정
    for r in rows:
        k = r['대상 종류']; nt = r['확정 테이블명'] or r['현재 테이블명']
        if k == '테이블':
            bad = []
            if nt not in TW: bad.append(f'{nt} 없음')
            if r['현재 테이블명'] != nt and r['현재 테이블명'] in TW: bad.append(f"옛 이름 {r['현재 테이블명']} 남음")
            if nt in TW and r['확정 논리명'] and TW[nt]['logical'] != r['확정 논리명']: bad.append(f"논리명 {TW[nt]['logical']!r}")
            put(r, not bad, '; '.join(bad))
        elif k in ('컬럼', '공통 컬럼'):
            bad = []; nc = r['확정 컬럼명']
            if nt not in TW: put(r, False, f'테이블 {nt} 없음'); continue
            cols = TW[nt]['cols']
            if nc not in cols: bad.append(f'{nt}.{nc} 없음')
            if r['현재 컬럼명'] != nc and r['현재 컬럼명'] in cols: bad.append(f"옛 컬럼 {r['현재 컬럼명']} 남음")
            if nc in cols:
                if '논리명' in r['변경 속성'] and cols[nc]['logical'] != r['확정 논리명']: bad.append(f"논리명 {cols[nc]['logical']!r}")
                if r['확정 타입'] and cols[nc]['type'] != r['확정 타입']: bad.append(f"타입 {cols[nc]['type']}")
            put(r, not bad, '; '.join(bad))
        elif k in ('제약', '인덱스'):
            bad = []; nn = r['확정 제약 이름']; on = r['현재 제약 이름']
            x = conw.get((nt, nn))
            if not x: bad.append(f'{nt}.{nn} 없음')
            if on != nn and conw_names.get(on): bad.append(f'옛 이름 {on} 남음')
            if x and '제약 식' in r['변경 속성']:
                body = x['body']; bt = r['현재 테이블명']
                own = body.split('REFERENCES')[0]
                for (t0, c0), c1 in cmap.items():
                    if t0 == bt and c0 != c1 and re.search(rf'\b{c0}\b', own): bad.append(f'식에 옛 컬럼 {c0}')
                ref = re.search(r'REFERENCES (\w+) \(([^)]*)\)', body)
                if ref:
                    if ref.group(1) in tmap and tmap[ref.group(1)] != ref.group(1): bad.append(f'참조 옛 테이블 {ref.group(1)}')
                    rb = {v: k_ for k_, v in tmap.items()}.get(ref.group(1), ref.group(1))
                    for c0 in [c.strip() for c in ref.group(2).split(',')]:
                        if cmap.get((rb, c0), c0) != c0: bad.append(f'참조 옛 컬럼 {c0}')
                if '코드값' in r['제약 식 변경']:
                    bt = r['현재 테이블명']; xb = conb.get((bt, on))
                    gids = {int(MB[(bt, c)]['CODE_GROUP_ID']) for c in re.findall(r'\b[A-Z][A-Z0-9_]+\b', xb['body'] if xb else '') if (bt, c) in MB}
                    ren = [(cr.split('.', 1)[1], cn) for g_, cr, cn in coderen if g_ in gids]
                    keep = {CB[i]['CODE_CD'] for i in CB if int(CB[i]['CODE_GROUP_ID']) in gids} - {o for o, _ in ren}
                    for o, n_ in ren:
                        if xb and f"'{o}'" not in xb['body']: continue
                        if f"'{n_}'" not in body: bad.append(f'식에 새 코드값 {n_} 없음')
                        if o not in keep and f"'{o}'" in body: bad.append(f'식에 옛 코드값 {o}')
            put(r, not bad, '; '.join(bad))
        elif k == '공통코드 사용 컬럼':
            bad = []; key = (nt, r['확정 컬럼명'])
            m = MW.get(key)
            if not m: bad.append(f'매핑 {key} 없음')
            else:
                if str(m['CODE_GROUP_ID']) != r['그룹 ID']: bad.append(f"그룹 {m['CODE_GROUP_ID']}")
                if 'CHECK 표시 N→Y' in r['변경 속성'] and m['CHECK_CONSTRAINT_YN'] != 'Y': bad.append('CHECK 표시 N')
            old = (r['현재 테이블명'], r['현재 컬럼명'])
            if old != key and old in MW: bad.append(f'옛 매핑 {old} 남음')
            put(r, not bad, '; '.join(bad))
        elif k == '공통코드 그룹':
            g = GW.get(int(r['그룹 ID'])); bad = []
            if not g: put(r, False, '그룹 없음'); continue
            if g['CODE_GROUP_CD'] != r['확정 코드값']: bad.append(f"코드 {g['CODE_GROUP_CD']}")
            if g['CODE_GROUP_NM'] != r['확정 논리명']: bad.append(f"이름 {g['CODE_GROUP_NM']}")
            if '소유 도메인 DLV→SYS' in r['변경 속성'] and g['OWNER_DOMAIN_CD'] != 'SYS': bad.append(f"소유 {g['OWNER_DOMAIN_CD']}")
            put(r, not bad, '; '.join(bad))
        elif k in ('공통코드 값', '정책 키'):
            c = CW.get(int(r['코드 ID'])); bad = []
            if not c: put(r, False, '값 없음'); continue
            if r['확정 코드값'] and c['CODE_CD'] != r['확정 코드값']: bad.append(f"코드 {c['CODE_CD']}")
            if r['확정 논리명'] and c['CODE_NM'] != r['확정 논리명']: bad.append(f"이름 {c['CODE_NM']}")
            g = GW.get(int(c['CODE_GROUP_ID']))
            if g and c['CODE_GROUP_CD'] != g['CODE_GROUP_CD']: bad.append('값 행의 그룹 코드가 그룹과 다름')
            if '영문명' in r['변경 속성'] and c.get('CODE_ENGLISH_NM') != r['확정 영문명']: bad.append(f"영문명 {c.get('CODE_ENGLISH_NM')}")
            if any(a.startswith('설명 (이름') for a in r['변경 속성']):
                if r['현재 참조 문자열'] and r['현재 참조 문자열'] in (c['CODE_DESC'] or ''): bad.append('설명에 옛 이름 남음')
                if r['확정 참조 문자열'] and r['확정 참조 문자열'] not in (c['CODE_DESC'] or ''): bad.append('설명에 확정 이름 없음')
            if '설명' in r['변경 속성']:
                want = r['비고'].split('확정 설명: ', 1)[1].split('정책값·단위·허용 범위·수정 가능 여부 그대로')[0]
                if c['CODE_DESC'] != want: bad.append('설명 다름')
            if 'ATTR 참조 문자열' in r['변경 속성']:
                av = [c.get(f'ATTR{i}_VAL') for i in range(1, 6)]
                fa=[(av[i] or '')+'.'+(av[i+1] or '') for i in range(4)]+av
                if r['확정 참조 문자열'] not in fa: bad.append('ATTR 확정 참조 문자열 없음')
                if r['현재 참조 문자열'] in fa: bad.append('ATTR 옛 참조 문자열 남음')
            put(r, not bad, '; '.join(bad))
        else:
            put(r, False, f'알 수 없는 종류 {k}')

    # ------------------------------------------------------ 승인 밖 변경 (스키마)
    # 원칙: 각 요소가 "기준 값" 또는 "승인 값" 중 하나면 통과(미반영은 1장 행 판정에서 셈), 둘 다 아니면 승인 밖 변경
    extra = []
    tw_of = {}  # 기준 테이블 -> 작업 폴더 테이블 이름 (옛·새 중 있는 쪽)
    for t in TB:
        tw_of[t] = T(t) if T(t) in TW else (t if t in TW else None)
        if tw_of[t] is None: extra.append(('테이블', t, '옛·새 이름 모두 없음'))
    for t in sorted(set(TW) - set(tw_of.values())): extra.append(('테이블', t, '승인 밖 새 테이블'))
    for t, info in TB.items():
        wt = tw_of[t]
        if not wt: continue
        tw = TW[wt]
        if tw['logical'] != info['logical'] and not any(r['대상 종류'] == '테이블' and r['현재 테이블명'] == t and r['확정 논리명'] == tw['logical'] for r in rows):
            extra.append(('테이블 논리명', wt, f"{info['logical']!r} → {tw['logical']!r}"))
        seen = []
        for c, ci in info['cols'].items():
            nc = cmap.get((t, c), c)
            wc = nc if nc in tw['cols'] else (c if c in tw['cols'] else None)
            if wc is None: extra.append(('컬럼', f'{wt}.{c}', f'옛·새 이름({nc}) 모두 없음')); continue
            seen.append(wc); cw = tw['cols'][wc]
            if cw['logical'] not in (ci['logical'], lmap.get((t, c), ci['logical'])): extra.append(('논리명', f'{wt}.{wc}', f"{cw['logical']!r} (기준 {ci['logical']!r}, 승인 {lmap.get((t, c))!r})"))
            if cw['type'] not in (ci['type'], tymap.get((t, c), ci['type'])): extra.append(('타입', f'{wt}.{wc}', f"{cw['type']} (기준 {ci['type']}, 승인 {tymap.get((t, c))})"))
            if cw['bin'] != ci['bin']: extra.append(('정렬(collation)', f'{wt}.{wc}', f"bin {ci['bin']} → {cw['bin']}"))
        for c in tw['cols']:
            if c not in seen: extra.append(('컬럼', f'{wt}.{c}', '승인 밖 새 컬럼'))
        if [c for c in tw['cols'] if c in seen] != seen: extra.append(('컬럼 순서', wt, '정렬 바뀜'))
    norm = lambda s: re.sub(r'\s+', ' ', s).strip()
    got = dict(conw); matched = set()
    for x in CONB + IDXB:
        wt = tw_of.get(x['t'])
        if not wt: continue
        nn = nmap.get((x['t'], x['name']), x['name'])
        k = (wt, nn) if (wt, nn) in got else ((wt, x['name']) if (wt, x['name']) in got else None)
        if k is None: extra.append(('제약·인덱스', f"{wt}.{x['name']}", f'옛·새 이름({nn}) 모두 없음')); continue
        matched.add(k)
        if (x['t'], x['name']) not in nmap and norm(got[k]['body']) != norm(x['body']):
            extra.append(('제약 식', f"{wt}.{x['name']}", '승인 행 없이 식 바뀜'))
    for k in sorted(set(got) - matched): extra.append(('제약·인덱스', f'{k[0]}.{k[1]}', '승인 밖 새 이름'))

    # ------------------------------------------------------ 승인 밖 변경 (공통코드)
    grows = {int(r['그룹 ID']): r for r in rows if r['대상 종류'] == '공통코드 그룹'}
    old_gcode = {r['현재 코드값']: r['확정 코드값'] for r in rows if r['대상 종류'] == '공통코드 그룹'}
    vrows = {int(r['코드 ID']): r for r in rows if r['대상 종류'] in ('공통코드 값', '정책 키')}
    for gid, g in GB.items():
        w = GW.get(gid)
        if not w: extra.append(('코드 그룹', gid, '없어짐')); continue
        r = grows.get(gid)
        for f in g:
            if f in ('CREATED_BY_TYPE_CD', 'CREATED_BY'): continue
            if r and f in ('CODE_GROUP_CD', 'CODE_GROUP_NM', 'OWNER_DOMAIN_CD') and w.get(f) in (g[f], {'CODE_GROUP_CD': r['확정 코드값'], 'CODE_GROUP_NM': r['확정 논리명'], 'OWNER_DOMAIN_CD': 'SYS'}[f]): continue
            if f.endswith('REF_GROUP_CD') and g[f] in old_gcode and w.get(f) == old_gcode[g[f]]: continue
            if g[f] != w.get(f): extra.append(('코드 그룹', f'{gid}.{f}', f'{g[f]!r} → {w.get(f)!r}'))
    for gid in sorted(set(GW) - set(GB)): extra.append(('코드 그룹', gid, '승인 밖 새 그룹'))
    add_ids = {int(r['코드 ID']) for r in rows if '값 추가 (시드 누락)' in r['변경 속성']}
    for cid, c in CB.items():
        w = CW.get(cid)
        if not w: extra.append(('코드 값', cid, '없어짐')); continue
        r = vrows.get(cid)
        for f in c:
            if f in ('CREATED_BY_TYPE_CD', 'CREATED_BY'): continue
            if f == 'CODE_GROUP_CD':
                if w[f] != GW[int(w['CODE_GROUP_ID'])]['CODE_GROUP_CD']: extra.append(('코드 값', f'{cid}.{f}', '그룹 코드 불일치'))
                continue
            if r and f in ('CODE_CD', 'CODE_NM') and w.get(f) == r.get('확정 ' + ('코드값' if f == 'CODE_CD' else '논리명')): continue
            if r and f == 'CODE_DESC' and any(a.startswith('설명') for a in r['변경 속성']): continue
            if r and f == 'CODE_ENGLISH_NM' and '영문명' in r['변경 속성'] and w.get(f) == r['확정 영문명']: continue
            if r and f.startswith('ATTR') and 'ATTR 참조 문자열' in r['변경 속성'] and c[f] == r['현재 참조 문자열'].split('.')[-1] and w.get(f) == r['확정 참조 문자열'].split('.')[-1]: continue
            if c[f] != w.get(f): extra.append(('코드 값', f'{cid}.{f}', f'{c[f]!r} → {w.get(f)!r}'))
    for cid in sorted(set(CW) - set(CB) - add_ids): extra.append(('코드 값', cid, '승인 밖 새 값'))
    mexp = {}; malt = {}
    for (t, c), m in MB.items():
        mexp[(T(t), cmap.get((t, c), c))] = m; malt[(T(t), cmap.get((t, c), c))] = (t, c)
    for k, m in mexp.items():
        w = MW.get(k) or MW.get(malt[k])
        if not w: extra.append(('코드 사용 컬럼', k, '옛·새 모두 없음')); continue
        if str(w['CODE_GROUP_ID']) != str(m['CODE_GROUP_ID']): extra.append(('코드 사용 컬럼', k, '그룹 바뀜'))
        flip = any(r['대상 종류'] == '공통코드 사용 컬럼' and 'CHECK 표시 N→Y' in r['변경 속성'] and (r['확정 테이블명'], r['확정 컬럼명']) == k for r in rows)
        if not flip and w['CHECK_CONSTRAINT_YN'] != m['CHECK_CONSTRAINT_YN']: extra.append(('코드 사용 컬럼', k, 'CHECK 표시 승인 없이 바뀜'))
    for k in set(MW) - set(mexp) - set(malt.values()): extra.append(('코드 사용 컬럼', k, '승인 밖 새 매핑'))

    # ------------------------------------------------------ 보류 35행: 바뀌지 않음
    pend = []
    for r in D['pending']:
        k = r['대상 종류']
        if k == '신규 테이블 업무 명명':
            t = r['현재 테이블명']
            ok = t in TW and TB.get(t) and [c for c in TB[t]['cols']] == [c for c in TW[t]['cols']]
            pend.append((r['키'], bool(ok), '' if ok else '바뀜'))
        elif k == '신규 정책값':
            c = CW.get(int(r['코드 ID'])); b = CB.get(int(r['코드 ID']))
            pend.append((r['키'], c == b, '' if c == b else '바뀜'))
        elif k == '후속 차수 참조 컬럼':
            hit = subprocess.run(['grep', '-rlw', '--include=*.py', '--exclude-dir=naming', r['현재 컬럼명'], os.path.join(ROOT, 'tools', 'pdfgen')], capture_output=True, text=True).stdout
            newhit = subprocess.run(['grep', '-rlw', '--include=*.py', '--exclude-dir=naming', r['확정 컬럼명'], os.path.join(ROOT, 'tools', 'pdfgen')], capture_output=True, text=True).stdout
            pend.append((r['키'], bool(hit), '' if hit else '설계 원본에서 옛 이름이 사라짐 (확정 이름 ' + ('있음' if newhit else '없음') + ')'))
        else:
            pend.append((r['키'], True, '약어(제약 이름 생성 규칙) - 사용처 없음 확인은 생성기 몫'))

    # ------------------------------------------------------ 구현 사용처: 옛 이름이 남았는지
    old_tables = {o for o in tmap if o != tmap[o]}
    still_cols = {c for t in TW.values() for c in t['cols']}
    old_cols = {r['현재 컬럼명'] for r in rows if r['대상 종류'] in ('컬럼', '공통 컬럼') and r['현재 컬럼명'] != r['확정 컬럼명']}
    old_pk = {r['현재 코드값'].split('.', 1)[1] for r in rows if r['대상 종류'] == '정책 키' and '정책 키' in r['변경 속성']}
    new_pk = {r['확정 코드값'] for r in rows if r['대상 종류'] == '정책 키' and '정책 키' in r['변경 속성']}
    old_gc = {r['현재 코드값'] for r in rows if r['대상 종류'] == '공통코드 그룹' and '그룹 코드' in r['변경 속성']}
    def scan(words, dirs, inc):
        found = collections.defaultdict(list)
        if not words: return found
        pat = '|'.join(sorted(words, key=len, reverse=True))
        for d in dirs:
            p = os.path.join(ROOT, d)
            if not os.path.isdir(p): continue
            o = subprocess.run(['grep', '-rnwE', *[f'--include={i}' for i in inc], '--exclude-dir=node_modules', '--exclude-dir=build', '--exclude-dir=.next', '--exclude-dir=dist', '--exclude-dir=.gradle', '--exclude-dir=.next-e2e', '--exclude-dir=.next-ret', '--exclude-dir=.next-scale', '--exclude-dir=dist-e2e', '--exclude-dir=dist-scale', pat, p], capture_output=True, text=True).stdout
            for line in o.splitlines():
                for w in re.findall(rf'\b(?:{pat})\b', line):
                    if w in words: found[w].append(os.path.relpath(line.split(':', 1)[0], ROOT))
        return found
    impl_dirs = ['backend/src', 'db/migration', 'frontend/admin/src', 'frontend/customer/src', 'frontend/e2e/tests', 'frontend/e2e/lib']
    inc = ['*.java', '*.xml', '*.sql', '*.ts', '*.tsx', '*.yml', '*.yaml', '*.properties']
    imp = {
        '옛 테이블명': scan(old_tables, impl_dirs, inc),
        '옛 컬럼명 (지금 어디에도 없는 이름)': scan(old_cols - still_cols, impl_dirs, inc),
        '옛 컬럼명 (다른 테이블이 같은 이름을 씀, 문맥 확인)': scan(old_cols & still_cols, impl_dirs, inc),
        '옛 정책 키': scan(old_pk - new_pk, impl_dirs, inc),
        '옛 공통코드 그룹 코드': scan(old_gc, impl_dirs, inc),
    }
    newpk_in_backend = scan(new_pk, ['backend/src/main', 'db/migration'], inc)

    # ------------------------------------------------------ 보고
    os.makedirs(out, exist_ok=True)
    cnt = collections.Counter((k, ok) for _, k, ok, _ in res)
    kinds = sorted({k for _, k, _, _ in res})
    tot_ok = sum(1 for x in res if x[2])
    L = ['# 1차 명명 실제 반영 독립 검증 결과', '',
         f'- 승인 목록 SHA-256 `{SHA}` (확인), 기준 커밋 `{BASE}`',
         '- 작업 폴더 HEAD: `' + subprocess.run(['git', '-C', ROOT, 'rev-parse', '--short=8', 'HEAD'], capture_output=True, text=True).stdout.strip() + '`',
         f'- 대상 스키마(작업 폴더 V1~V12): 테이블 {len(TW)}, 컬럼 {sum(len(t["cols"]) for t in TW.values())}, 제약·인덱스 {len(conw)}; 공통코드 그룹 {len(GW)}, 값 {len(CW)}, 사용 컬럼 {len(MW)}',
         '', '## 1. 승인 행 판정 (approved + linked)', '',
         f'반영됨 {tot_ok} / {len(res)}', '', '| 대상 종류 | 반영됨 | 미반영·다름 |', '|---|---:|---:|']
    for k in kinds: L.append(f'| {k} | {cnt[(k, True)]} | {cnt[(k, False)]} |')
    bad = [x for x in res if not x[2]]
    L += ['', f'미반영·다름 {len(bad)}행은 `rows_failed.tsv`.', '',
          '## 2. 승인 밖 변경', '', f'{len(extra)}건' + (' (없음)' if not extra else ' — `extra_changes.tsv`'), '']
    ec = collections.Counter(e[0] for e in extra)
    for k, v in ec.most_common(): L.append(f'- {k}: {v}')
    L += ['', '## 3. 보류 35행 보존', '', f"보존 {sum(1 for p in pend if p[1])} / {len(pend)}"]
    for p in pend:
        if not p[1]: L.append(f'- {p[0]}: {p[2]}')
    L += ['', '## 4. 구현 사용처에 남은 옛 이름', '']
    for k, f in imp.items():
        L.append(f'- {k}: 이름 {len(f)}개, 사용처 {sum(len(v) for v in f.values())}곳')
    L.append(f'- 확정 정책 키 {len(new_pk)}개 중 backend·V 파일에서 찾은 것: {len(newpk_in_backend)}')
    L += ['', '자세한 목록은 `impl_leftovers.json`.', '',
          '## 5. 이 검증이 하지 않은 것', '',
          '- MySQL 적재, 위반 사례(verify.py), 백엔드·프론트 시험은 각 담당 세션 결과를 받은 뒤 격리 환경에서 따로 돌린다.',
          '- API 응답 키 ↔ 관리자 화면 일치, 고객 API 계약 보존은 OpenAPI 타입 diff로 따로 본다.']
    open(os.path.join(out, 'REPORT.md'), 'w', encoding='utf-8').write('\n'.join(L) + '\n')
    with open(os.path.join(out, 'rows_all.tsv'), 'w', encoding='utf-8') as fh:
        fh.write('키\t대상 종류\t판정\t내용\n')
        for k, t, ok, w in res: fh.write(f"{k}\t{t}\t{'반영 완료' if ok else '미반영·불일치'}\t{w}\n")
    with open(os.path.join(out, 'pending_kept.tsv'), 'w', encoding='utf-8') as fh:
        fh.write('키\t판정\t내용\n')
        for k, ok, w in pend: fh.write(f"{k}\t{'보류 유지' if ok else '바뀜'}\t{w}\n")
    with open(os.path.join(out, 'rows_failed.tsv'), 'w', encoding='utf-8') as fh:
        fh.write('키\t대상 종류\t내용\n')
        for k, t, _, w in bad: fh.write(f'{k}\t{t}\t{w}\n')
    with open(os.path.join(out, 'extra_changes.tsv'), 'w', encoding='utf-8') as fh:
        fh.write('구분\t대상\t내용\n')
        for e in extra: fh.write('\t'.join(map(str, e)) + '\n')
    json.dump({k: {w: sorted(set(v)) for w, v in f.items()} for k, f in imp.items()}, open(os.path.join(out, 'impl_leftovers.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    print('\n'.join(L))


if __name__ == '__main__':
    main(sys.argv_keep[1] if len(sys.argv_keep) > 1 else os.path.join(ROOT, 'docs', 'db', 'naming', 'verify_v2'))
