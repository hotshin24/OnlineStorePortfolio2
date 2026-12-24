# 확정 14개(마케팅·전시 12, 회원 2)가 1차 스키마에 맞는지 본다. DB·네트워크 필요 없음. 고치지 않고 찍기만 한다.
# 사용(저장소 루트): python3 docs/db/2차구현/check_p1_impact.py
import contextlib, io, os, re, sys
R = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
sys.path[:0] = [os.path.join(R, 'tools/pdfgen/ddl'), os.path.join(R, 'tools/pdfgen/util'), os.path.join(R, 'docs/db/2차재설계/모형시험')]
import gen_next as N
tabs, fks = N.state(os.path.join(R, 'db/migration'))
with contextlib.redirect_stdout(io.StringIO()): import check_confirmed as F
D = {}
for (f, ln), (t, h, rs) in F.OUT.items():
    if '배송' in f: continue
    s = open(os.path.join(R, 'docs/db/2차재설계', f), encoding='utf-8').read().split('\n'); d = {}
    head = [x.strip() for x in s[ln - 1].strip('|').split('|')]
    for l in s[ln + 1:]:
        if not l.startswith('|'): break
        c = dict(zip(head, [x.strip() for x in l.strip('|').split('|')]))
        for n in re.findall(r'`([A-Z][A-Z0-9_]+)`', c['물리명']): d[n] = (c['타입'].replace(' AUTO_INCREMENT', ''), c.get('제약·비고') or c.get('제약') or c.get('기본값') or '')
    D[t] = d
typ = lambda l: re.match(r'\w+ ([A-Z]+(?:\([\d,]+\))?)', l).group(1)
print('1차 테이블', len(tabs), ' 1차 FK', len(fks), ' 확정 14개 가운데 읽은 것', len(D))
print('\n== FK 대상과 타입'); bad = 0
PK = {'PRM_CAMPAIGN': 'CAMPAIGN_ID', 'PRM_DISCOUNT_POLICY': 'DISCOUNT_POLICY_ID'}
for t, d in D.items():
    for c, (ty, ck) in d.items():
        for p in re.findall(r'FK[^`|]*→ `([A-Z_]+)`', ck):
            if p in tabs:
                pk = re.search(r'\((\w+)\)', tabs[p].pk).group(1); pt = typ(tabs[p].cols[pk]); ok = pt == ty; bad += not ok
                print(f'  {t}.{c} {ty} -> {p}.{pk} {pt}', '' if ok else '** 타입 다름')
            else: print(f'  {t}.{c} -> {p}', '(이번 14개 안)' if p in D else '** 부모가 아직 없음: 제약은 부모가 생길 때')
print('타입 다름', bad)
print('\n== 1차 표가 이 14개를 기다리는 칸')
import model as M
dom = [d for d in ('cols', 'prd', 'ord', 'pay', 'inv', 'dlv')]
for f in dom:
    for t in M._load(f).T:
        if t['t'] not in tabs: continue
        for c in M.biz_cols(t):
            for p in re.findall(r'FK → `([A-Z_]+)`', str(c[6])):
                if p in D: print('  %s.%s %s -> %s' % (t['t'], c[0], typ(tabs[t['t']].cols[c[0]]) if c[0] in tabs[t['t']].cols else '** V 파일에 없음', p))
print('\n== 값 목록을 가진 1차 CHECK에 2차 값이 이미 있나')
for v in ('PROMOTION_NO', 'DISCOUNT_POLICY_NO', 'CAMPAIGN_NO', 'COUPON_PACK_NO', 'PRM_CAMPAIGN', 'PRM_COUPON_ISSUED', 'PRM_COUPON_EXPIRING', 'PRM_BUDGET_EXCEEDED', 'PRM_MEMBER_COUPON', 'MBR_SANCTION'):
    print('  %-22s' % v, [f'{t}.{n}' for t, s in tabs.items() for n, l in s.cks.items() if f"'{v}'" in l] or '** 없음')
print('\n== 64자를 넘는 자동 이름')
for t, d in D.items():
    for c in d:
        for x in ('CK', 'FK', 'IX', 'UK'):
            if len(f'{x}_{t}_{c}') > 64: print(' ', len(f'{x}_{t}_{c}'), f'{x}_{t}_{c}'); break
print('\n== 행 버전 타입 (1차)')
import collections
print(' ', dict(collections.Counter(typ(l) for s in tabs.values() for c, l in s.cols.items() if c == 'ROW_VER')), {t: d['ROW_VER'][0] for t, d in D.items() if 'ROW_VER' in d})
