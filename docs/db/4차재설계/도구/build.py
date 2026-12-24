# 초안 문서와 검사 결과를 만든다. python3 build.py  (저장소 루트의 tools/pdfgen을 읽기만 한다. DB와 네트워크를 쓰지 않는다)
import sys, os, re, collections
sys.dont_write_bytecode = True
H = os.path.dirname(os.path.abspath(__file__)); OUT = os.path.dirname(H); ROOT = os.path.abspath(os.path.join(H, '../../../..'))
P = os.path.join(ROOT, 'tools/pdfgen')
for x in ('ddl', 'util'): sys.path.insert(0, os.path.join(P, x))
sys.path.insert(0, H)
import model, phase_plan as pp
from spec import S, RENAME_TABLE
ALL = {}   # 모든 도메인 테이블: 이름 -> (모듈, dict)
for f in ('wms', 'sou', 'stl', 'inv', 'dlv', 'prd', 'ord', 'pay', 'clm', 'cs', 'sys', 'adm', 'bat', 'cols'):
    m = model._load(f)
    for t in m.T: ALL.setdefault(t['t'], (f, t))
P4 = list(pp.P4); assert set(S) == set(P4), set(S) ^ set(P4)
pkof = {n: (model.biz_cols(t)[0][0] if model.biz_cols(t) else None) for n, (f, t) in ALL.items()}

VERB = {'APPROVED': 'APPROVED_BY', 'REQUESTED': 'REQUESTED_BY', 'CONFIRMED': 'CONFIRMED_BY', 'MOVED': 'MOVED_BY', 'PICKED': 'PICKED_BY', 'SORTED': 'SORTED_BY', 'VERIFIED': 'VERIFIED_BY',
  'DECIDED': 'DECIDED_BY', 'FIRST_COUNTED': 'FIRST_COUNTED_BY', 'SECOND_COUNTED': 'SECOND_COUNTED_BY', 'ISSUED': 'ISSUED_BY', 'MEASURED': 'MEASURED_BY', 'PAID': 'PAID_BY', 'PROCESSED': 'PROCESSED_BY',
  'REQUEST': 'REQUESTED_BY', 'APPROVER': 'APPROVED_BY', 'HANDLER': 'RESPONSIBLE', 'UPLOAD': 'UPLOADED_BY', 'RUN': 'EXECUTED_BY', 'WRITER': 'WRITTEN_BY', 'CLOSE': 'CLOSED_BY', 'PRE_CLOSE': 'PRE_CLOSED_BY',
  'HAND_OVER': 'HANDED_OVER_BY', 'FINALIZE': 'FINALIZED_BY', 'ASSIGNED': 'RESPONSIBLE'}
EX = {'ASSIGNED_AT': 'RESPONSIBLE_ASSIGNED_AT', 'PRODUCTION_ROUND_NO': 'PRODUCTION_ROUND_SN', 'COST_VER_NO': 'COST_VER', 'DOCUMENT_VER_NO': 'DOCUMENT_VER', 'STANDARD_REVISION_NO': 'COLOR_STANDARD_VER',
  'COLOR_STANDARD_REVISION_NO': 'COLOR_STANDARD_VER', 'RESHIP_CAUSE_CD': 'RESHIPMENT_CAUSE_CD', 'RECEIPT_CERT_ISSUED_AT': 'RECEIPT_CERTIFICATE_ISSUED_AT', 'RECEIPT_CERT_FILE_HASH': 'RECEIPT_CERTIFICATE_FILE_HASH',
  'RECEIPT_CERT_FILE_PATH_VAL': 'RECEIPT_CERTIFICATE_FILE_URL', 'ETA_AT': 'EXPECTED_ARRIVAL_AT', 'BL_NO': 'BILL_OF_LADING_NO', 'REJECT_REASON_CN': 'REJECTION_REASON_CN', 'DISPOSE_REASON_DESC': 'DISPOSAL_REASON_CN',
  'LATE_DAY_CNT': 'OVERDUE_DAY_CNT', 'ITEM_STOP_REASON_CD': 'SUPPLY_ITEM_STOP_REASON_CD', 'ITEM_STOP_REASON_CN': 'SUPPLY_ITEM_STOP_REASON_CN'}
def newname(t, c, cons):
    if c[0] in EX: return EX[c[0]]
    n = c[0]
    m = re.match(r'(.+)_ADMIN_USER_ID$', n)
    if m and m.group(1) in VERB: return VERB[m.group(1)] + '_ADMIN_USER_ID'
    if n.endswith('_FILE_PATH_VAL') : return n[:-len('_PATH_VAL')] + '_URL'
    if n == 'FILE_PATH_VAL': return 'FILE_URL'
    if re.search(r'(REASON|METHOD|PLACE|MEMO)_DESC$', n): return n[:-4] + 'CN'
    for col in ('L', 'A', 'B'):
        for pre in ('MEASURED', 'STANDARD'):
            if n == f'{pre}_{col}_VAL': return f'{pre}_CIELAB_{col}_VAL'
    fk = re.search(r'FK → `([A-Z_]+)`', cons)
    if fk:
        tgt = fk.group(1); pk = pkof.get(tgt)
        if n.endswith('LOCATION_ID') and not n.endswith('WAREHOUSE_LOCATION_ID') and tgt == 'SCM_WAREHOUSE_LOCATION': return n[:-len('LOCATION_ID')] + 'WAREHOUSE_LOCATION_ID'
        if tgt == 'DLV_SHIPMENT_WAYBILL' and n.endswith('WAYBILL_ID') and 'SHIPMENT_WAYBILL' not in n: return n[:-len('WAYBILL_ID')] + 'SHIPMENT_WAYBILL_ID'
        if tgt == 'SCM_SHIPMENT' : return n.replace('SHIPMENT_ID', 'CARGO_SHIPMENT_ID') if 'CARGO' not in n else n
        if tgt == 'SCM_SHIPMENT_ITEM': return n if 'CARGO' in n else n.replace('SHIPMENT_ITEM_ID', 'CARGO_SHIPMENT_ITEM_ID')
    if t == 'SCM_SHIPMENT' and n == 'SHIPMENT_ID': return 'CARGO_SHIPMENT_ID'
    if t == 'SCM_SHIPMENT_ITEM' and n == 'SHIPMENT_ITEM_ID': return 'CARGO_SHIPMENT_ITEM_ID'
    if t == 'SCM_SETTLEMENT_SHIPPING_COST_ALLOCATION':
        if n == 'SHIPPING_COST_ALLOCATION_ID': return 'FREIGHT_COST_ALLOCATION_ID'
        if n == 'WAYBILL_ID': return 'SHIPMENT_WAYBILL_ID'
    if t == 'SCM_SETTLEMENT_SKU_MONTHLY_COST' and n == 'SKU_MONTHLY_COST_ID': return 'ITEM_MONTHLY_COST_ID'
    if t == 'SCM_PURCHASE_ORDER_LINE' and n == 'LINE_NO': return 'PURCHASE_ORDER_LINE_SN'
    return n
SYSN = [c[0] for c in model.SYS]
fin = {}
for n in P4:
    f, t = ALL[n]; s = S[n]; biz = model.biz_cols(t); names = [c[0] for c in biz]
    for d in s['drop']: assert d in names, (n, d)
    rows = []
    for c in biz:
        if c[0] in s['drop']: continue
        nn = newname(n, c, c[6]); st = '유지' if nn == c[0] else f'이름 후보 (지금 `{c[0]}`)'
        ty = c[3]
        if c[0] == 'ROW_VER' and ty != 'BIGINT': ty = 'BIGINT'; st = '타입 후보 (지금 INT)'
        if c[0] in s['mod']: st = (st + ', ' if st != '유지' else '') + '바꿈: ' + s['mod'][c[0]]
        rows.append([nn, c[1], ty, 'Y' if c[0] in s['mod'] else c[4], c[5], c[6], st, ''])
    hasrv = rows and rows[-1][0] == 'ROW_VER'
    ins = [[a[0], a[1], a[2], a[3], a[4], a[5], '**추가**', a[6]] for a in s['add']]
    rows = rows[:-1] + ins + rows[-1:] if hasrv else rows + ins
    com = (4 if t.get('pii') else 0) + 6 + (3 if t.get('ldel') else 0)
    fin[n] = dict(rows=rows, com=com, before=len(biz) + com, after=len(rows) + com, t=t, biz=len(biz))
# ── 검사
ph = lambda n: pp.PLAN.get(n, '1차')
ERR = []; WARN = []
SUF = dict(ID='BIGINT', QTY=('INT', 'DECIMAL(12,4)', 'BIGINT'), CNT='INT', YN='CHAR(1)', AT='DATETIME(6)', DT='DATE', JSON='JSON', SN='INT', YM='VARCHAR(6)', HASH=('BINARY(32)',), URL=('VARCHAR(500)',))
OKS = 'ID NO CD NM YN AMT QTY CNT RT AT DT CN DESC URL ENC HASH SN VAL VER YM JSON IP ADDR'.split()
for n, d in fin.items():
    ns = [r[0] for r in d['rows']]
    for x, c in collections.Counter(ns).items():
        if c > 1: ERR.append(f'{n} 같은 칸 이름 {x}')
    if not 20 <= d['after'] <= 40: ERR.append(f"{n} 전체 {d['after']}개")
    for r in d['rows']:
        suf = r[0].rsplit('_', 1)[-1]
        if suf not in OKS: ERR.append(f'{n}.{r[0]} 분류어')
        want = SUF.get(suf)
        if want and r[2] not in (want if isinstance(want, tuple) else (want,)): WARN.append(f'{n}.{r[0]} 타입 {r[2]}')
        for tg in re.findall(r'FK → `([A-Z_]+)`', r[5]):
            if tg not in ALL: ERR.append(f'{n}.{r[0]} FK 대상 없음 {tg}')
            elif not r[0].endswith((RENAME_PK := {'SCM_SHIPMENT': 'CARGO_SHIPMENT_ID', 'SCM_SHIPMENT_ITEM': 'CARGO_SHIPMENT_ITEM_ID'}).get(tg, pkof[tg])) and not (tg == 'SCM_SUPPLIER' and r[0].endswith('VENDOR_ID')) and not (tg=='SYS_EXTERNAL_VENDOR' and r[0].endswith('VENDOR_ID')):
                WARN.append(f'{n}.{r[0]} FK 이름이 {tg}의 PK {pkof[tg]}와 다름')
        nt = RENAME_TABLE.get(n, n)
        if 'FK →' in r[5] and len(f'FK_{nt}_{r[0]}') > 64: WARN.append(f'이름 {len(f"FK_{nt}_{r[0]}")}자: FK_{nt}_{r[0]}')
        if 'ADMIN_USER_ID' in r[0] and not re.search(r'(_BY|RESPONSIBLE|OWNER|INSPECTOR)_ADMIN_USER_ID$', r[0]): WARN.append(f'{n}.{r[0]} 관리자 칸 이름')
# 기본값이 자기 CHECK를 어기는 칸
DEF = []
for n in P4:
    t = ALL[n][1]; chk = ' '.join(t.get('check') or [])
    for c in model.biz_cols(t):
        if c[5] == '0' and (re.search(r'CK \((0 초과|1 이상|0 아님|>= 1|> 0)', c[6]) or re.search(rf'`?{c[0]} > 0`', chk)): DEF.append((n, c[0]))
# 보관 기간: FK로 가리키는 쪽이 더 오래 남으면 가리켜진 행을 지울 수 없다
KEEP = {}
def months(n):
    t = ALL[n][1]; k = str(t.get('keep') or '')
    if n in ('SCM_SHIPMENT', 'SCM_SHIPMENT_ITEM'): return 84, '수입신고 5년·해외 84개월'
    if n in ('SCM_RECEIPT', 'SCM_RECEIPT_LINE', 'SCM_RECEIPT_INSPECTION', 'SCM_RECEIPT_INSPECTION_LINE'): return 60, '거래 종료 + 60개월'
    if 'LEDGER_RETENTION_PERIOD' in k or '결산 확정 일시 + 10년' in k or '결산 확정 + 10년' in k: return 120, '결산 확정 + 120개월'
    if 'TRADE_DOCUMENT' in k: return 60, '거래 종료 + 60(84)개월'
    if 'OPERATION_RECORD' in k or 'WORK_RECORD' in k: return 36, '36개월'
    if '120개월' in k: return 120, '마지막 출고 + 120개월'
    if '신고 기한 + 5년' in k or '신고기한' in k: return 64, '신고 기한 + 5년'
    if n == 'INV_INBOUND_PLAN': return 60, '종료 + 5년'
    if n == 'INV_STOCK_EXCEPTION': return 12, '처리 완료 + 1년'
    return None, k[:30]
CONF = []
for n in P4:
    a, ka = months(n)
    if not a: continue
    for r in fin[n]['rows']:
        for tg in re.findall(r'FK → `([A-Z_]+)`', r[5]):
            b, kb = months(tg)
            if b and b < a and tg != n: CONF.append((n, r[0], ka, tg, kb))
# 앞 차수가 4차를 가리키는 곳
IN = []
for n, (f, t) in ALL.items():
    if n in P4: continue
    for c in model.biz_cols(t):
        for tg in re.findall(r'→ `([A-Z_]+)`', c[6]):
            if tg in P4: IN.append((n, ph(n), c[0], tg, 'FK' if 'FK →' in c[6] else c[6][:20]))
OUTR = collections.defaultdict(list)
for n in P4:
    for r in fin[n]['rows']:
        for tg in re.findall(r'FK → `([A-Z_]+)`', r[5]):
            if tg not in P4: OUTR[tg].append(f'{n}.{r[0]}')
if __name__ == '__main__':
    tot = lambda k: sum(d[k] for d in fin.values())
    print('전', tot('before'), '후', tot('after'), '오류', len(ERR), '경고', len(WARN)); print(*ERR, sep='\n'); print(*WARN, sep='\n')
    print('기본값이 CHECK를 어김', len(DEF), DEF); print('보관 충돌', len(CONF)); [print(' ', *c) for c in CONF]
    print('4차를 가리키는 앞 차수', len(IN)); [print(' ', *c) for c in IN]
    print('4차가 가리키는 앞 차수'); [print(' ', k, ph(k), len(v)) for k, v in sorted(OUTR.items())]
    print('이름 후보', sum(1 for d in fin.values() for r in d['rows'] if '이름 후보' in r[6]))

    # ── 문서
    esc = lambda x: str(x).replace('|', '／').replace('\n', ' ')
    OWN = {}
    def draft(fn, title, doms, head):
        L = [f'# {title}', '', '**모두 초안이다. 사용자가 확정한 것은 없다.** 설계 원본에서 자동으로 만든 문서라, 고칠 때는 `도구/spec.py`를 고치고 `python3 도구/build.py`를 다시 돌린다.', ''] + head + ['']
        L += ['읽는 법: "상태"가 **추가**면 새 칸이다. "이름 후보"는 1차에서 확정한 명명 규칙에 맞춘 제안이고, 이름도 사용자가 정한다. 공통 컬럼(만든 사람·시각 등)은 표에서 빼고 개수에만 넣었다.', '']
        for i, n in enumerate([x for x in P4 if S[x]['dom'] in doms], 1):
            d = fin[n]; s = S[n]; t = d['t']; ko = t.get('ko') or t.get('n') or ''
            L += [f"## {i}. `{n}` {ko}: {d['before']}{' 유지' if d['before'] == d['after'] and not s['add'] else ' → ' + str(d['after'])}", '']
            if n in RENAME_TABLE: L += [f'이름 후보: `{RENAME_TABLE[n]}` (WC-427)', '']
            L += [f"**역할.** {esc(t.get('desc', ''))}", '']
            L += ['**찾은 것.**', ''] + [f'- {x}' for x in s['prob']] + ['']
            if s['drop']: L += ['**빼거나 옮기는 칸.** ' + ', '.join(f'`{x}`' for x in s['drop']), '']
            if s['chk']: L += ['**더하거나 바꾸는 규칙.**', ''] + [f'- {x}' for x in s['chk']] + ['']
            if s['idx']: L += ['**더하거나 바꾸는 키.**', ''] + [f'- {x}' for x in s['idx']] + ['']
            if s['q']: L += ['**답을 기다리는 질문.** ' + ', '.join(s['q']) + ' (`질문모음_답대기.md`)', '']
            L += ['| # | 물리명 | 한글 | 타입 | NULL | 기본값 | 제약 | 상태 | 필요한 이유 |', '|---|---|---|---|---|---|---|---|---|']
            L += ['| ' + ' | '.join([str(k), f'`{r[0]}`'] + [esc(x) for x in r[1:]]) + ' |' for k, r in enumerate(d['rows'], 1)]
            L += ['', f"업무 {len(d['rows'])}개 + 공통 {d['com']}개 = **{d['after']}개**. 지우는 방식: {esc(t.get('delete', ''))} 보관: {esc(t.get('keep', ''))}", '']
        open(os.path.join(OUT, fn), 'w').write('\n'.join(L) + '\n')
    dep2 = '2차 초안 기준: 사은품 품목(`SCM_FREEBIE_ITEM`)과 월 마감(`INV_MONTHLY_CLOSING`)은 8번 세션의 초안이고 아직 확정이 아니다. 두 테이블의 PK 이름만 쓴다.'
    draft('초안_운영자재.md', '운영자재 4개 상세 설계 초안', ['운영자재'], [dep2])
    draft('초안_창고.md', '창고 19개 상세 설계 초안', ['창고'], [dep2])
    draft('초안_생산소싱.md', '생산·소싱 28개 상세 설계 초안', ['생산·소싱'], ['3차 초안 기준: 원단(`PRD_FABRIC`)은 9번 세션의 초안이다. PK만 쓴다.'])
    draft('초안_정산.md', '정산 19개 상세 설계 초안', ['정산'], ['2차 초안 기준: 예치금 출금 요청과 적립금·예치금 원장은 8번 세션의 초안이다. 정산은 FK 없이 값으로만 읽는다.'])
    names = [(o, [n for n in P4 if S[n]['dom'] == o]) for o in ('운영자재', '창고', '생산·소싱', '정산')]
    L = ['# 4차 70개 전수 검토 비교표', '', '**초안이다. 확정한 테이블은 0개다.** `도구/build.py`가 설계 원본과 `도구/spec.py`에서 만든다.', '',
      f"- 전체 컬럼(업무 + 공통) {tot('before'):,}개 → {tot('after'):,}개. 20개 미만 {sum(d['before'] < 20 for d in fin.values())} → 0, 40개 초과 {sum(d['before'] > 40 for d in fin.values())} → 0.",
      f"- 칸을 더하거나 빼는 테이블 {sum(bool(s['add'] or s['drop']) for s in S.values())}개, 칸은 그대로이고 규칙·키만 바꾸는 테이블 {sum((not s['add'] and not s['drop']) and bool(s['chk'] or s['idx']) for s in S.values())}개, 이름 말고는 바꿀 것이 없는 테이블 {sum(not(s['add'] or s['drop'] or s['chk'] or s['idx']) for s in S.values())}개.",
      '- 합칠 테이블은 찾지 못했다. 20개 미만인 테이블은 모두 저장 단위가 달라, 합치면 한 행에 맞지 않는 칸이 생긴다.', '']
    for o, ns in names:
        L += [f'## {o} {len(ns)}개', '', '| 테이블 | 전 | 후 | 뺀 칸 | 더한 칸 | 가장 큰 이유 | 질문 |', '|---|---|---|---|---|---|---|']
        for n in ns:
            s = S[n]; d = fin[n]; pr = [x for x in s['prob'] if not x.startswith('전체 ')] or s['prob']
            L += [f"| `{n}` {d['t'].get('ko') or ''} | {d['before']} | {d['after']} | {len(s['drop']) or ''} | {len(s['add']) or ''} | {esc(pr[0])} | {', '.join(s['q'])} |"]
        L += ['']
    L += ['## 기본값이 자기 규칙을 어기는 칸', '', '값을 빠뜨리면 0이 들어가고 바로 CHECK에 걸린다. 오류가 "값이 없음"이 아니라 "규칙 위반"으로 나와 원인을 찾기 어렵다. 기본값을 없애는 것을 제안한다 (칸 수는 그대로).', '']
    L += [f'- `{a}.{b}`' for a, b in DEF] + ['']
    L += ['## 보관 기간이 서로 막는 FK', '', '가리키는 행이 더 오래 남아, 가리켜지는 행의 삭제가 막힌다. 개월 수는 원본의 보관 문장에서 읽었고 기산일 차이는 셈에 넣지 않았다. 질문 WC-426.', '', '| 오래 남는 행 | 칸 | 보관 | 먼저 지울 행 | 보관 |', '|---|---|---|---|---|']
    L += [f'| `{a}` | `{b}` | {c} | `{d}` | {e} |' for a, b, c, d, e in CONF] + ['']
    L += ['## 차수 사이의 FK', '', '앞 차수 테이블이 4차를 가리키는 곳. FK 제약은 4차를 열 때 건다 (차수-8 A).', '', '| 앞 차수 테이블 | 차수 | 칸 | 4차 테이블 |', '|---|---|---|---|'] + [f'| `{a}` | {b} | `{c}` | `{d}` |' for a, b, c, d, e in IN]
    L += ['', '4차가 가리키는 앞 차수 테이블.', '', '| 테이블 | 차수 | 가리키는 칸 수 |', '|---|---|---|'] + [f'| `{k}` | {ph(k)} | {len(v)} |' for k, v in sorted(OUTR.items())]
    L += ['', '## 64자를 넘는 제약 이름', '', '지금의 약어 규칙(MY-6 A)으로 줄인다. 약어는 원본에 반영할 때 정한다.', ''] + [f'- {x}' for x in WARN if '자:' in x] + ['']
    ren = [(n, r[6].split('`')[1], r[0]) for n in P4 for r in fin[n]['rows'] if '이름 후보' in r[6]]
    L += [f'## 칸 이름 후보 {len(ren)}개', '', '1차에서 확정한 규칙(행위자, 창고 로케이션, 출고 운송장, 파일 경로 등)을 4차에 그대로 적용한 결과다. 질문 WC-427.', '', '| 테이블 | 지금 | 후보 |', '|---|---|---|'] + [f'| `{a}` | `{b}` | `{c}` |' for a, b, c in ren]
    open(os.path.join(OUT, '전수검토_70개.md'), 'w').write('\n'.join(L) + '\n')
