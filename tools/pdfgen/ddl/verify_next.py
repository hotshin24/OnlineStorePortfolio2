# 2~4차 적재 검증. verify.py는 1차 생성기 출력만 넣으므로, next에서는 db/migration의 V 파일을 저장소에 있는 그대로 번호순으로 모두 넣는다.
#   ① V 파일 전부 (손으로 쓴 프로시저·이벤트 포함, 오류 0)  ② 테스트 데이터 (V50 이후 새 테이블의 행 포함)
#   ③ 고아 행: DB에 걸린 FK 전부  ④ 위반 사례: ddl/neg/neg_*.sql과 ddl/next/neg_*.sql (형식은 verify.py 머리 주석)
#   ⑤ 단일 출처와 모양이 같은지 (gen_next.py --check와 같은 검사, DB 전)
# 사용: python3 tools/pdfgen/ddl/verify_next.py [--static] [--keep] [--detail] [--only DLV,P2DLV]    Docker 차례 안에서 돌린다
import glob, os, re, subprocess, sys
import verify as V          # 컨테이너, 고아 행, 위반 사례 (verify.py는 ddl/gen.py를 읽는다)
import gen_next as N
import testdata_sql as TS
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'next'))
import plan as N_PLAN
import codelen as N_LEN
HERE = os.path.dirname(os.path.abspath(__file__)); MIG = os.path.join(V.ROOT, 'db', 'migration')


def vfiles():
    fs = [f for f in glob.glob(os.path.join(MIG, 'V*__*.sql')) if not os.path.basename(f).startswith('._')]
    ns = [N.vno(f) for f in fs]; dup = {n for n in ns if ns.count(n) > 1}
    if dup: sys.exit(f'같은 번호의 V 파일: {sorted(dup)}')
    return sorted(fs, key=N.vno)


def rows_sql(have):
    data, warn = V.TD.build(); skip = TS.seeded(data)
    out, n, match = ['SET NAMES utf8mb4;', 'SET FOREIGN_KEY_CHECKS = 0;'], 0, []
    lost = set()
    for _, t, d in data:
        if t['t'] not in have: continue
        lost |= {f"{t['t']}.{c[0]}" for c in t['cols'] if c[0] not in have[t['t']] and not V.TD._gen(c)}
        t = dict(t, cols=[c for c in t['cols'] if c[0] in have[t['t']]])
        for i, (row, _a) in enumerate(d):
            if (t['t'], i) in skip:
                u = V.SEED.state_updates(t, row)
                if u: out.append(u)
                ch = N_PLAN.CHANGED_SEED.get(t['t'])   # 뒤 V 파일이 고친 칸 (고친 시각은 견주지 않음)
                if ch: t2 = dict(t, cols=[c for c in t['cols'] if c[0] != 'UPDATED_AT']); match.append(V.SEED.match_sql(t2, {**row, **ch}))
                else: match.append(V.SEED.match_sql(t, row))
                continue
            if row.get('VENDOR_TYPE_CD') == 'CARGO_INSURER' and 'SCM_CARGO_LOSS_CLAIM' not in have: continue   # 화물 보험사 유형은 V162부터
            out.append(V.SEED.insert(t, row)); n += 1
    out.append('SET FOREIGN_KEY_CHECKS = 1;')
    return '\n'.join(out) + '\n', n, warn, match, lost


def main():
    arg = lambda k: k in sys.argv
    only = sys.argv[sys.argv.index('--only') + 1].split(',') if arg('--only') else None
    fs = vfiles(); have = TS.migration_columns(MIG); fail = 0
    sql, n, warn, match, lost = rows_sql(have)
    r = subprocess.run([sys.executable, os.path.join(HERE, 'gen_next.py'), '--check'], capture_output=True, text=True)
    print('⑤ 단일 출처와 비교:', (r.stdout.strip().splitlines() or ['출력 없음'])[-1]); fail += r.returncode != 0
    if r.returncode: print(r.stdout[-2000:], r.stderr[-1000:])
    ln, lb = N_LEN.check(MIG); print(f'   코드 값 {ln}개 중 칸보다 긴 것 {len(lb)}개'); fail += bool(lb)
    for x in lb[:10]: print('    ', x)
    print(f'V 파일 {len(fs)}개 (마지막 V{N.vno(fs[-1])}), 테이블 {len(have)}개, 테스트 행 {n}개, 시드와 대조할 행 {len(match)}개, 생성기 경고 {len(warn)}개')
    for w in warn[:10]: print('    [경고]', w)
    for x in sorted(lost): print('    [경고] V 파일에 없어 뺀 칸', x)
    neg = {}
    for d in (V.NEG, os.path.join(HERE, 'next')):
        for p in sorted(glob.glob(os.path.join(d, 'neg_*.sql'))):
            k = re.match(r'neg_(\w+)\.sql', os.path.basename(p)).group(1)
            if k in neg: sys.exit(f'위반 사례 파일 이름이 겹침: {k}')
            V.NEG = d; neg[k] = (d, V.neg_cases(k))
    print('위반 사례', {k: len(c) for k, (_d, c) in neg.items()})
    if arg('--static'): sys.exit(1 if fail else 0)
    m = V.start()
    try:
        m.run('SET GLOBAL event_scheduler = OFF;', db=None)   # 적재하는 동안 정기 작업이 끼어들지 않게
        for f in fs:
            _o, err = m.run(open(f, encoding='utf-8').read())
            if err or N.vno(f) >= 50: print(f'① {os.path.basename(f)}: 오류 {len(err)}')
            for e in err[:5]: print('    ', e)
            fail += bool(err)
        o, _e = m.run(f"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA='{V.DB}'; SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA='{V.DB}';")
        nt, nf = o.split(); print(f'   테이블 {nt}개 (파일에서 센 것 {len(have)}), FK {nf}개'); fail += int(nt) != len(have)
        _o, err = m.run(sql, force=True); print(f'② 테스트 데이터 {n}행: 오류 {len(err)}'); fail += bool(err)
        for e in err[:20]: print('    ', e)
        o, err = m.run('\n'.join(match), force=True); bad = [x for x in o.splitlines() if not x.endswith('\t1')]
        print(f'   시드 행 {len(match)}개 중 테스트 행과 다른 행 {len(bad)}, 오류 {len(err)}'); fail += bool(bad or err)
        for x in (bad + err)[:20]: print('    ', x)
        q, nfk = V.orphan_sql(m); o, err = m.run(q); bad = [x for x in o.splitlines() if not x.endswith('\t0')]
        print(f'③ 고아 행이 있는 FK {len(bad)}개 (본 FK {nfk}개, 조회 오류 {len(err)}): ' + ('실패' if bad or err else '통과')); fail += bool(bad or err)
        for x in bad: print('    ', x)
        tot = ok = 0
        for k, (d, cases) in neg.items():
            if (only and k not in only) or not cases: continue
            V.NEG = d; good = 0
            for no, desc, hit, rc, exp in V.run_neg(m, k, cases):
                got = V.cname(*hit) if hit and hit[0] in V.CONSTRAINT_ERR else None
                if got and got == exp: good += 1
                if arg('--detail') or not (got and got == exp): print(f"    {'○' if got and got == exp else '×'} {k} {no} {desc}: 걸린 것 {got or (hit and hit[1][:120]) or f'없음 ({rc}행)'}, 기대 {exp}")
            tot += len(cases); ok += good; print(f'④ {k} {good}/{len(cases)}')
        fail += ok != tot; print(f'합계: 위반 사례 {ok}/{tot}, ' + ('모두 통과' if not fail else f'실패 항목 {fail}'))
    finally:
        if arg('--keep'): print(f'컨테이너 {V.NAME} 남김')
        else: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
    # GitHub에서는 주문 10년 삭제와 정리 작업을 실제 MySQL에서 이어서 돌린다 (맥북에서는 --purge를 줄 때만, 약 1분)
    if not only and (arg('--purge') or os.environ.get('GITHUB_ACTIONS')):
        print('⑥ 정리 작업 시험 (next/test_purge_db.py)', flush=True); fail += subprocess.run([sys.executable, os.path.join(HERE, 'next', 'test_purge_db.py')]).returncode != 0
        for n, w in (('test_p3_concurrent_db.py', '3차 동시 처리'), ('test_p4_upgrade.py', '4차를 자료가 든 DB에 얹기와 금액 규칙')):
            t = os.path.join(HERE, 'next', n)
            if os.path.exists(t): print(f'⑦ {w} ({n})', flush=True); r = subprocess.run([sys.executable, t]).returncode; print(f'⑦ {w}: ' + ('통과' if r == 0 else '실패'), flush=True); fail += r != 0
    sys.exit(1 if fail else 0)


if __name__ == '__main__':
    import subprocess as _sp; _sp.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'next', 's23_money_cases.py')])   # 23번의 시험용 가지에서만
    import subprocess as _sp; _sp.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'next', 's23_money_cases2.py')])   # 23번의 시험용 가지에서만
    import subprocess as _sp; _sp.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'next', 's23_account_cases.py')])   # 23번의 시험용 가지에서만
    import subprocess as _sp; _sp.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'next', 's23_settle_cases.py')])   # 23번의 시험용 가지에서만
    main()
