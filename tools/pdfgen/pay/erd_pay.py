# 결제 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, ord/erd_ord.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/pay/data.py (결제 테이블·FK). FK 미정 참조는 REF, 결정으로 FK 없이 둔 값 참조(원장·로그·대사의 주문·결제 ID 등, 11-1 A)는 그리지 않는다.
import os, re, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('pay_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

# 관계: (자식, FK 컬럼, 부모, 필수 여부, 1:1 여부)
RELS = []
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        # 1:1은 PK가 이 FK 하나뿐일 때(공유 PK)만. 복합 PK의 한 컬럼은 1:N이다 (운송장 상품, 차감 기록).
        pks = [x for x in _cols(t) if re.search(r'\bPK\d*\b', x[6])]
        if p: RELS.append((t['t'], c[0], p, c[4] == 'N', len(pks) == 1 and pks[0][0] == c[0]))
# 값 참조 (FK를 두지 않기로 정한 것): (자식, 컬럼, 대상 후보)
REF = []  # 2026-12-06 PYC-200 A: 두 CLAIM_ID는 FK(2차)가 되어 RELS로 그림
for ch, col, p in REF:
    assert any(c[0] == col for c in _cols(BY[ch])), (ch, col)
EXT = sorted({r[2] for r in RELS if r[2] not in BY} | {r[2] for r in REF})
CONFIRMED_EXT = {'MBR_MEMBER'}
DOM = {'MBR': '회원 도메인', 'ORD': '주문 도메인', 'CLM': '고객 지원 묶음', 'SYS': '운영 기반 묶음', 'PRM': '마케팅·전시 묶음'}
import os as _npo, sys as _nps; _nps.path.insert(0, _npo.path.join(_npo.path.dirname(_npo.path.abspath(__file__)), '..', 'util')); from phase_plan import name_note as _nn  # 이름 후보 표시
def ext_note(n): return DOM[n.split('_')[0]] + _nn(n)

def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 결제 도메인 (PAY) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/pay/erd_pay.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보. FK 없이 값만 두는 참조(원장·로그·대사의 주문·결제 ID 등, 11-1 A)는 그리지 않았다',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, ||--o| 1:1(공유 PK), |o..o{ 값 참조(FK를 두지 않기로 정한 것). 선 이름은 컬럼',
         '%% 다른 도메인 상자: 회원, 주문, 클레임, 관리자, 할인 정책',
         'erDiagram']
    for g, ns in GROUPS:
        L.append(f'    %% ---- {g}')
        for n in ns:
            L.append(f'    {n}["{n} {short_ko(n)}"] {{')
            L.append('    }')
    L.append('    %% ---- 다른 도메인')
    for e in EXT:
        L.append(f'    {e}["{e} ({ext_note(e)})"] {{')
        L.append('    }')
    L.append('    %% ---- 관계')
    for ch, col, p, req, one in RELS:
        L.append(f'    {p} {"||" if req else "|o"}--{"o|" if one else "o{"} {ch} : "{col}"')
    L.append('    %% ---- 값 참조 (FK 없음)')
    for ch, col, p in REF:
        L.append(f'    {p} |o..o{{ {ch} : "{col} (값 참조)"')
    return '\n'.join(L) + '\n'

SW, SH = 320, 58
GRP_COLOR = ['#dae8fc|#6c8ebf', '#d5e8d4|#82b366', '#fff2cc|#d6b656', '#f8cecc|#b85450', '#e1d5e7|#9673a6', '#ffe6cc|#d79b00']
POS = {
    # 다른 도메인 (왼쪽·오른쪽)
    'ORD_ORDER': (-260, 420, SW, SH), 'ORD_ORDER_RECORD': (-260, 620, SW, SH), 'CLM_CLAIM': (-260, 820, SW, SH), 'PRM_DISCOUNT_POLICY': (-260, 1000, SW, SH),
    'MBR_MEMBER': (-260, 1180, SW, SH), 'SYS_ADMIN_USER': (2540, 720, SW, SH),
    # 결제·환불, 증빙, 분쟁
    'PAY_TAX_INVOICE': (300, 250, SW, SH), 'PAY_PAYMENT': (300, 420, 360, 90), 'PAY_REFUND_REQUEST': (300, 900, SW, SH),
    # 결제와 1:1 (PYC-87 B): 결제 바로 아래
    'PAY_PAYMENT_METHOD_DETAIL': (300, 570, SW, SH), 'PAY_PAYMENT_SUPPLEMENT': (300, 690, SW, SH),
    'PAY_PAYMENT_PROCESSING': (300, 780, SW, SH),  # 결제와 1:1 (PYC-109 B)
    'PAY_CASH_RECEIPT': (860, 250, SW, SH), 'PAY_PAYMENT_REFUND': (860, 560, 360, 90),
    'PAY_PAYMENT_REFUND_DETAIL': (860, 720, SW, SH),  # 결제 취소와 1:1 (PYC-122 A)
    'PAY_CHARGEBACK': (1420, 420, SW, SH),
    # 적립금·예치금
    'PAY_POINT_LEDGER': (300, 1060, SW, SH),
    'PAY_DEPOSIT_LEDGER': (300, 1260, SW, SH), 'PAY_DEPOSIT_WITHDRAWAL_REQUEST': (300, 1440, SW, SH), 'PAY_DEPOSIT_PAYOUT_REQUEST': (860, 1520, SW, SH),
    # 연동·대사·감시
    'PAY_PG_INCIDENT': (1980, 720, SW, SH), 'PAY_RECONCILIATION_MISMATCH': (1980, 880, SW, SH), 'PAY_RECONCILIATION_RUN': (1980, 1040, SW, SH),
    'PAY_PG_API_LOG': (1420, 880, SW, SH), 'PAY_PG_WEBHOOK_INBOX': (1420, 1040, SW, SH), 'PAY_PG_METRIC_5MIN': (1420, 1200, SW, SH),
    # 설정
    'PAY_PG_SETTING': (1980, 1260, SW, SH),
}
# 꺾는 선: (자식, 부모) → (꺾는 점, 나가고 들어가는 위치). 자기 참조(원장, 현금영수증, 세금계산서)는 오른쪽 고리로 그린다.
ROUTE = {
    ('PAY_DEPOSIT_LEDGER', 'PAY_DEPOSIT_PAYOUT_REQUEST'): ([(1020, 1303)], 'exitX=1;exitY=0.75;entryX=0.5;entryY=0;', (-0.2, -10)),
    ('PAY_DEPOSIT_PAYOUT_REQUEST', 'MBR_MEMBER'): ([(940, 1602), (-200, 1602)], 'exitX=0.25;exitY=1;entryX=0.1875;entryY=1;', (-0.3, -10)),
    ('PAY_DEPOSIT_PAYOUT_REQUEST', 'SYS_ADMIN_USER'): ([(2732, 1549)], 'exitX=1;exitY=0.5;entryX=0.6;entryY=1;', (-0.5, -10)),
    ('PAY_POINT_LEDGER', 'PAY_POINT_LEDGER'): ([(396, 1025), (524, 1025)], 'exitX=0.3;exitY=0;entryX=0.7;entryY=0;'),
    ('PAY_DEPOSIT_LEDGER', 'PAY_DEPOSIT_LEDGER'): ([(396, 1225), (524, 1225)], 'exitX=0.3;exitY=0;entryX=0.7;entryY=0;'),
    ('PAY_PAYMENT_REFUND', 'CLM_CLAIM'): ([(1202, 870)], 'exitX=0.95;exitY=1;entryX=1;entryY=0.85;'),
    ('PAY_PAYMENT_REFUND_DETAIL', 'PAY_PAYMENT_REFUND'): ([], 'exitX=0.5;exitY=0;entryX=0.444;entryY=1;'),
    ('PAY_PAYMENT_REFUND_DETAIL', 'SYS_ADMIN_USER'): ([(1300, 734), (1300, 685), (2600, 685)], 'exitX=1;exitY=0.25;entryX=0.1875;entryY=0;'),
    ('PAY_CASH_RECEIPT', 'PAY_CASH_RECEIPT'): ([(1110, 220), (1220, 220), (1220, 279)], 'exitX=0.78;exitY=0;entryX=1;entryY=0.5;'),
    ('PAY_TAX_INVOICE', 'PAY_TAX_INVOICE'): ([(550, 220), (660, 220), (660, 279)], 'exitX=0.78;exitY=0;entryX=1;entryY=0.5;'),
    ('PAY_CHARGEBACK', 'SYS_ADMIN_USER'): ([(1900, 449), (1900, 700), (2700, 700)], 'exitX=1;exitY=0.5;entryX=0.5;entryY=0;'),
    ('PAY_PAYMENT_METHOD_DETAIL', 'PAY_PAYMENT'): ([], 'exitX=0.5;exitY=0;entryX=0.444;entryY=1;'),
    ('PAY_PAYMENT_SUPPLEMENT', 'PAY_PAYMENT'): ([(624, 719)], 'exitX=1;exitY=0.5;entryX=0.9;entryY=1;'),
    ('PAY_PAYMENT_PROCESSING', 'PAY_PAYMENT'): ([(650, 795)], 'exitX=1;exitY=0.25;entryX=0.972;entryY=1;'),
    ('PAY_PG_WEBHOOK_INBOX', 'SYS_ADMIN_USER'): ([(1860, 1054), (1860, 858), (2636, 858)], 'exitX=1;exitY=0.25;entryX=0.3;entryY=1;'),
    ('PAY_PAYMENT_PROCESSING', 'SYS_ADMIN_USER'): ([(2780, 829)], 'exitX=1;exitY=0.85;entryX=0.75;entryY=1;'),
    ('PAY_DEPOSIT_WITHDRAWAL_REQUEST', 'SYS_ADMIN_USER'): ([(2828, 1469)], 'exitX=1;exitY=0.5;entryX=0.9;entryY=1;', (-0.5, -8)),  # 출금 예외 처리 관리자 (PYC-215 A)
    ('PAY_REFUND_REQUEST', 'PAY_PAYMENT'): ([(272, 930), (272, 498)], 'exitX=0;exitY=0.5;entryX=0;entryY=0.87;', (-0.5, 0)),  # 환불 대상 결제 (PYC-139 A)
    ('PAY_REFUND_REQUEST', 'ORD_ORDER'): ([(240, 944), (240, 470)], 'exitX=0;exitY=0.75;entryX=1;entryY=0.86;', (0.75, -10)),
    ('PAY_REFUND_REQUEST', 'ORD_ORDER_RECORD'): ([(110, 914), (110, 670)], 'exitX=0;exitY=0.25;entryX=1;entryY=0.86;', (-0.6, 0)),
    ('PAY_PAYMENT_SUPPLEMENT', 'ORD_ORDER_RECORD'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.62;', (0.2, -10)),
    ('PAY_PAYMENT_REFUND', 'ORD_ORDER_RECORD'): ([(700, 646), (700, 640)], 'exitX=0;exitY=0.95;entryX=1;entryY=0.35;', (0.6, -8)),
}
def pts(ch, p, col=None):
    """꺾는 점, 나가고 들어가는 위치, 선 이름 위치. ROUTE 값 3번째 항목은 선 이름 거리(px, 위 -, 아래 +) 또는 (선 위 위치, 거리)."""
    r = ROUTE.get((ch, p, col)) or ROUTE.get((ch, p))
    if not r: return '', '', ''
    ps, extra = r[0], r[1]
    lab = ''
    if len(r) > 2:  # 숫자면 선에서 떨어뜨리는 거리, (x, y)면 x는 선 위 위치(-1 시작 ~ 1 끝)
        lx, ly = r[2] if isinstance(r[2], tuple) else (None, r[2])
        lab = (f' x="{lx}"' if lx is not None else '') + f' y="{ly}"'
    return ('<Array as="points">' + ''.join(f'<mxPoint x="{x}" y="{y}"/>' for x, y in ps) + '</Array>' if ps else ''), extra, lab

def summary_cells():
    cells, nid = [], [0]
    def new(prefix):
        nid[0] += 1; return f'p{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    grp = {n: gi for gi, (g, ns) in enumerate(GROUPS) for n in ns}
    cells.append(f'<mxCell id="ptitle" value="{esc("결제 도메인 (PAY) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="-260" y="140" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → pay/erd_pay.py ({TODAY}) · 결제 테이블 {len(BY)}개, 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보 · 컬럼 없이 테이블과 관계만 표시 · FK 없이 값만 두는 참조(원장·로그·대사의 주문·결제 ID, 11-1 A)는 그리지 않음 · 상자 색 = 테이블 그룹 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽 · 회색 점선 상자 = 다른 도메인 · 회색 가는 점선 = 값 참조 (FK를 두지 않기로 정한 것)')
    cells.append(f'<mxCell id="pnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="-260" y="180" width="2760" height="30" as="geometry"/></mxCell>')
    lx = -260
    for gi, (g, ns) in enumerate(GROUPS):
        fill, stroke = GRP_COLOR[gi % len(GRP_COLOR)].split('|')
        cells.append(f'<mxCell id="{new("l")}" value="{esc(g)}" style="rounded=1;html=1;fontSize=11;fillColor={fill};strokeColor={stroke};" vertex="1" parent="1"><mxGeometry x="{lx}" y="1620" width="150" height="28" as="geometry"/></mxCell>')
        lx += 170
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]
        vid[n] = new('t')
        if n in BY:
            fill, stroke = GRP_COLOR[grp[n] % len(GRP_COLOR)].split('|')
            big = n in ('PAY_PAYMENT', 'PAY_PAYMENT_REFUND')
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n))}</span>'
            st = f'rounded=1;whiteSpace=wrap;html=1;fillColor={fill};strokeColor={stroke};fontSize={14 if big else 12};' + ('strokeWidth=2;' if big else '')
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(ext_note(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    merged = {}
    for ch, col, p, req, one in RELS:  # 같은 (자식, 부모) FK는 선 하나로 합친다. ROUTE에 (자식, 부모, 컬럼) 키가 있으면 따로 그린다.
        k = (ch, p, col) if (ch, p, col) in ROUTE else (ch, p, None)
        m = merged.setdefault(k, [[], req, one]); m[0].append(col)
        assert (m[1], m[2]) == (req, one), ('필수·1:1 여부가 다른 FK를 한 선에 합치지 않는다. ROUTE에 (자식, 부모, 컬럼)으로 따로 적는다', k)
    base = 'endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;'
    for (ch, p, kc), (cols, req, one) in merged.items():
        end = 'ERmandOne' if req else 'ERzeroToOne'
        start = 'ERzeroToOne' if one else 'ERmany'
        st = '' if req else 'dashed=1;'
        pt, extra, lab = pts(ch, p, kc)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(" / ".join(cols))}" style="endArrow={end};startArrow={start};{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    for ch, col, p in REF:
        pt, extra, lab = pts(ch, p)
        cells.append(f'<mxCell id="{new("r")}" value="{esc(col + " (값 참조)")}" style="endArrow=ERzeroToOne;startArrow=ERmany;{base}strokeColor=#aaaaaa;dashed=1;dashPattern=2 4;{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
