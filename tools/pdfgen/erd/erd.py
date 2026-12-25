# 회원 도메인 ERD와 상품·주문·결제·배송 도메인 관계 요약 생성 (상품은 tools/pdfgen/prd/erd_prd.py, 주문은 tools/pdfgen/ord/erd_ord.py, 결제는 tools/pdfgen/pay/erd_pay.py, 배송은 tools/pdfgen/dlv/erd_dlv.py, 재고는 tools/pdfgen/inv/erd_inv.py): Mermaid(mmd, 전체 컬럼판과 관계 요약판)와 draw.io(전체 ERD 1개 파일, 도메인별 페이지: 관계 요약, 컬럼 포함)
# 사용법 (저장소 루트에서): python3 tools/pdfgen/erd/erd.py
# 단일 출처: tools/pdfgen/cols/data.py (컬럼), cols/order.py (테이블·컬럼 순서, 규칙 8)
import os, re, sys, html
from datetime import date
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, '..', '..', '..'))
sys.path.insert(0, os.path.join(HERE, '..', 'cols'))
from data import T
from order import TABLE_GROUPS, COL_GROUPS
import importlib.util
_spec = importlib.util.spec_from_file_location('erd_prd', os.path.join(HERE, '..', 'prd', 'erd_prd.py'))
PRD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(PRD)
_spec = importlib.util.spec_from_file_location('erd_ord', os.path.join(HERE, '..', 'ord', 'erd_ord.py'))
ORD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(ORD)
_spec = importlib.util.spec_from_file_location('erd_pay', os.path.join(HERE, '..', 'pay', 'erd_pay.py'))
PAY = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(PAY)
_spec = importlib.util.spec_from_file_location('erd_dlv', os.path.join(HERE, '..', 'dlv', 'erd_dlv.py'))
DLV = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(DLV)
_spec = importlib.util.spec_from_file_location('erd_inv', os.path.join(HERE, '..', 'inv', 'erd_inv.py'))
INV = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(INV)
_spec = importlib.util.spec_from_file_location('erd_wms', os.path.join(HERE, '..', 'wms', 'erd_wms.py'))  # WMS (2026-12-05 WC-1~WC-12)
WMS = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(WMS)
_spec = importlib.util.spec_from_file_location('erd_common', os.path.join(HERE, '..', 'common', 'erd_common.py'))  # 공통코드 (2026-12-05 CM-1~CM-25)
CMMD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(CMMD)
_spec = importlib.util.spec_from_file_location('erd_adm', os.path.join(HERE, '..', 'adm', 'erd_adm.py'))  # 관리자 (2026-12-05 AD-1~AD-21)
ADMD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(ADMD)
_spec = importlib.util.spec_from_file_location('erd_sys', os.path.join(HERE, '..', 'sys', 'erd_sys.py'))  # 시스템 (2026-12-05 SY-1~SY-28)
SYSD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(SYSD)
_spec = importlib.util.spec_from_file_location('erd_bat', os.path.join(HERE, '..', 'bat', 'erd_bat.py'))  # 배치 (2026-12-05 BT-1~BT-24)
BATD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(BATD)
_spec = importlib.util.spec_from_file_location('erd_ntf', os.path.join(HERE, '..', 'ntf', 'erd_ntf.py'))  # 알림 (2026-12-05 NT-1~NT-28)
NTFD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(NTFD)
_spec = importlib.util.spec_from_file_location('erd_clm', os.path.join(HERE, '..', 'clm', 'erd_clm.py'))  # 클레임 (2026-12-06 CL-1~CL-42)
CLMD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(CLMD)
_spec = importlib.util.spec_from_file_location('erd_prm', os.path.join(HERE, '..', 'prm', 'erd_prm.py'))  # 프로모션 (2026-12-06 PM-1~PM-41)
PRMD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(PRMD)
_spec = importlib.util.spec_from_file_location('erd_dsp', os.path.join(HERE, '..', 'dsp', 'erd_dsp.py'))  # 전시 (2026-12-07 PM-50~PM-94)
DSPD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(DSPD)
_spec = importlib.util.spec_from_file_location('erd_rvw', os.path.join(HERE, '..', 'rvw', 'erd_rvw.py'))  # 리뷰 (2026-12-08 PM-101~PM-142)
RVWD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(RVWD)
_spec = importlib.util.spec_from_file_location('erd_cs', os.path.join(HERE, '..', 'cs', 'erd_cs.py'))  # 고객센터 (2026-12-08 CL-43~CL-85)
CSD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(CSD)
_spec = importlib.util.spec_from_file_location('erd_stat', os.path.join(HERE, '..', 'stat', 'erd_stat.py'))  # 통계 (2026-12-10 ST-1~ST-38)
STD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(STD)
_spec = importlib.util.spec_from_file_location('erd_stl', os.path.join(HERE, '..', 'stl', 'erd_stl.py'))  # 정산 (2026-12-12 WC-14~WC-58)
STL = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(STL)
_spec = importlib.util.spec_from_file_location('erd_sou', os.path.join(HERE, '..', 'sou', 'erd_sou.py'))  # 생산·소싱 (2026-12-12 WC-201~WC-265)
SOU = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(SOU)
_spec = importlib.util.spec_from_file_location('erd_ai', os.path.join(HERE, '..', 'aidb', 'erd_ai.py'))  # AI (2026-12-24 AI-75~AI-96)
AID = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(AID)

TODAY = date.today().isoformat()
BY = {t['t']: t for t in T}
for t in T:  # 컬럼정의서와 같은 순서 (규칙 8)
    cm = {c[0]: c for c in t['cols']}
    t['cols'] = [cm[n] for g, ns in COL_GROUPS[t['t']] for n in ns]

import os as _npo, sys as _nps; _nps.path.insert(0, _npo.path.join(_npo.path.dirname(_npo.path.abspath(__file__)), '..', 'util')); from phase_plan import name_note as _nn  # 이름 후보 표시
EXT_NOTE = {'SYS_ADMIN_USER': '운영 기반 묶음', 'SYS_EXTERNAL_VENDOR': '운영 기반 묶음 (외부 업체 마스터)',
            'PRD_STYLE_COLOR': '상품 도메인', 'PRD_SKU': '상품 도메인', 'PRD_PRICE_HIST': '상품 도메인', 'PRD_CATEGORY': '상품 도메인', 'PRM_DISCOUNT_POLICY': '프로모션 도메인', 'PRM_COUPON_PACK': '프로모션 도메인', 'PRM_EXHIBITION': '전시 도메인'}

def keys(t, c):
    ck = c[6]
    k = []
    if re.match(r'PK\b', ck): k.append('PK')
    if 'FK →' in ck: k.append('FK')
    if re.search(r'\bUK\d*\b', ck): k.append('UK')
    return k

def fk_target(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6])
    return m.group(1) if m else None

def pk_cols(t):
    return [c[0] for c in t['cols'] if 'PK' in keys(t, c)]

# 관계: (자식 테이블, FK 컬럼, 부모 테이블, 부모 1쪽 필수 여부, 자식 쪽 1:1 여부)
RELS = []
for t in T:
    for c in t['cols']:
        p = fk_target(c)
        if not p: continue
        one2one = pk_cols(t) == [c[0]]  # 공유 PK (MBR_JOIN_ATTRIBUTION)
        RELS.append((t['t'], c[0], p, c[4] == 'N', one2one))
EXT = sorted({r[2] for r in RELS if r[2] not in BY})

ORDERED = [n for g, ns in TABLE_GROUPS for n in ns]
assert sorted(ORDERED) == sorted(BY), set(ORDERED) ^ set(BY)

def common_note(t):
    s = ['시스템 6']
    if t['pii']: s.insert(0, '개인정보 보유 4')
    if t['ldel']: s.append('논리 삭제 3')
    return ' · '.join(s)

# ---------------------------------------------------------------- Mermaid
def mtype(ty):
    if ',' in ty: return ty.split('(')[0]      # 쉼표는 Mermaid 타입에 못 씀. 전체 타입은 설명에 적는다
    return ty

def mmd():
    L = ['---', 'title: 회원 도메인 (MBR) ERD', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py ({TODAY}). 단일 출처는 tools/pdfgen/cols/data.py',
         f'%% 테이블 {len(T)}개. 업무 컬럼만 그렸다. 모든 테이블 끝의 공통 컬럼(개인정보 보유 4, 시스템 6, 논리 삭제 3)은 생략했다 (규칙 1, 8-A).',
         '%% 다른 도메인 테이블(' + ', '.join(EXT) + ')은 FK 대상만 표시했다.',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, ||--o| 1:1 (공유 PK)',
         'erDiagram']
    for g, ns in TABLE_GROUPS:
        L.append(f'    %% ---- {g}')
        for n in ns:
            t = BY[n]
            L.append(f'    {n}["{n} {t["ko"].split(" (")[0]}"] {{')
            for c in t['cols']:
                k = keys(t, c)
                cm = c[1].replace('"', "'")
                if ',' in c[3]: cm += f' · {c[3]}'
                if c[4] == 'Y': cm += ' · NULL 허용'
                L.append(f'        {mtype(c[3])} {c[0]}' + (f' {", ".join(k)}' if k else '') + f' "{cm}"')
            L.append('    }')
    L.append('    %% ---- 다른 도메인 (FK 대상만)')
    for e in EXT:
        L.append(f'    {e}["{e} ({EXT_NOTE.get(e, "다른 도메인")}{_nn(e)})"] {{')
        L.append('    }')
    L.append('    %% ---- 관계')
    for ch, col, p, req, o2o in RELS:
        left = '||' if req else '|o'
        right = 'o|' if o2o else 'o{'
        L.append(f'    {p} {left}--{right} {ch} : "{col}"')
    return '\n'.join(L) + '\n'

# ---------------------------------------------------------------- draw.io
W_KEY, W_NAME, W_TYPE, W_KO = 44, 300, 110, 250
W = W_KEY + W_NAME + W_TYPE + W_KO
RH, HEAD, GAP_Y, GAP_X = 20, 44, 60, 140
GRP_COLOR = ['#dae8fc|#6c8ebf', '#d5e8d4|#82b366', '#fff2cc|#d6b656', '#e1d5e7|#9673a6', '#f8cecc|#b85450', '#ffe6cc|#d79b00']
def esc(s): return html.escape(s, quote=True)

def drawio_page():
    cells, pkrow, rowid = [], {}, {}
    nid = [0]
    def new(prefix):
        nid[0] += 1; return f'{prefix}{nid[0]}'
    x = 40
    cells.append(f'<mxCell id="title" value="{esc("회원 도메인 (MBR) ERD")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;verticalAlign=middle;" vertex="1" parent="1"><mxGeometry x="40" y="0" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py ({TODAY}), 단일 출처 tools/pdfgen/cols/data.py · 테이블 {len(T)}개 · 업무 컬럼만 표시, '
            '공통 컬럼(개인정보 보유 4, 시스템 6, 논리 삭제 3)은 표 맨 아래 줄에 개수만 적음 · 회색 점선은 다른 도메인 테이블 · '
            '선: 실선 끝 = 필수 FK, 0 표시 = NULL 허용 FK, 1:1은 공유 PK')
    cells.append(f'<mxCell id="note" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="40" y="40" width="{6 * (W + GAP_X)}" height="36" as="geometry"/></mxCell>')
    top = 130
    for gi, (g, ns) in enumerate(TABLE_GROUPS):
        fill, stroke = GRP_COLOR[gi % len(GRP_COLOR)].split('|')
        cells.append(f'<mxCell id="{new("g")}" value="{esc(g)}" style="text;html=1;fontSize=16;fontStyle=1;align=left;fontColor={stroke};" vertex="1" parent="1"><mxGeometry x="{x}" y="{top - 40}" width="{W}" height="30" as="geometry"/></mxCell>')
        y = top
        for n in ns:
            t = BY[n]
            rows = t['cols']
            h = HEAD + RH * (len(rows) + 1)
            tid = new('t')
            label = f'<b>{esc(n)}</b><br><span style="font-weight:normal;font-size:11px">{esc(t["ko"])}</span>'
            cells.append(f'<mxCell id="{tid}" value="{esc(label)}" style="shape=table;startSize={HEAD};container=1;collapsible=1;childLayout=tableLayout;fixedRows=1;rowLines=0;fontStyle=0;align=center;resizeLast=1;html=1;whiteSpace=wrap;fillColor={fill};strokeColor={stroke};fontSize=13;" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{W}" height="{h}" as="geometry"/></mxCell>')
            ry = HEAD
            for c in rows + [None]:
                rid = new('r')
                if c is None:
                    vals = ['', f'+ 공통 컬럼 ({common_note(t)})', '', '']
                    styles = 'fontColor=#888888;fontStyle=2;'
                else:
                    k = keys(t, c)
                    vals = [','.join(k), c[0], c[3] + ('' if c[4] == 'N' else ' ?'), c[1]]
                    styles = 'fontStyle=1;' if 'PK' in k else ''
                    rowid[(n, c[0])] = rid
                    if 'PK' in k and n not in pkrow: pkrow[n] = rid
                bottom = '1' if c is not None and 'PK' in keys(t, c) and (rows.index(c) + 1 == len(rows) or 'PK' not in keys(t, rows[rows.index(c) + 1])) else '0'
                cells.append(f'<mxCell id="{rid}" value="" style="shape=tableRow;horizontal=0;startSize=0;swimlaneHead=0;swimlaneBody=0;fillColor=none;collapsible=0;dropTarget=0;points=[[0,0.5],[1,0.5]];portConstraint=eastwest;top=0;left=0;right=0;bottom={bottom};html=1;" vertex="1" parent="{tid}"><mxGeometry y="{ry}" width="{W}" height="{RH}" as="geometry"/></mxCell>')
                cx = 0
                for i, (v, w) in enumerate(zip(vals, [W_KEY, W_NAME, W_TYPE, W_KO])):
                    al = 'center' if i == 0 else 'left'
                    fs = 10 if i < 3 else 10
                    fam = 'fontFamily=Menlo;' if i in (1, 2) else ''
                    if c is None and i == 1:  # 공통 컬럼 안내는 이름 칸에
                        pass
                    cells.append(f'<mxCell id="{new("c")}" value="{esc(v)}" style="shape=partialRectangle;connectable=0;fillColor=none;top=0;left=0;bottom=0;right=0;align={al};spacingLeft=4;overflow=hidden;html=1;whiteSpace=nowrap;fontSize={fs};{fam}{styles}" vertex="1" parent="{rid}"><mxGeometry x="{cx}" width="{w}" height="{RH}" as="geometry"><mxRectangle width="{w}" height="{RH}" as="alternateBounds"/></mxGeometry></mxCell>')
                    cx += w
                ry += RH
            y += h + GAP_Y
        x += W + GAP_X
    # 다른 도메인 후보 테이블
    y = top
    cells.append(f'<mxCell id="{new("g")}" value="{esc("다른 도메인 (FK 대상)")}" style="text;html=1;fontSize=16;fontStyle=1;align=left;fontColor=#666666;" vertex="1" parent="1"><mxGeometry x="{x}" y="{top - 40}" width="360" height="30" as="geometry"/></mxCell>')
    for e in EXT:
        tid = new('t')
        label = f'<b>{esc(e)}</b><br><span style="font-size:11px">{esc(EXT_NOTE.get(e, "다른 도메인"))}{_nn(e)}</span>'
        cells.append(f'<mxCell id="{tid}" value="{esc(label)}" style="rounded=0;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=13;" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="360" height="60" as="geometry"/></mxCell>')
        pkrow[e] = tid
        y += 60 + GAP_Y
    # 관계선: 자식 FK 행 → 부모 PK 행
    for ch, col, p, req, o2o in RELS:
        src, tgt = rowid[(ch, col)], pkrow[p]
        start = 'ERzeroToOne' if o2o else 'ERmany'
        end = 'ERmandOne' if req else 'ERzeroToOne'
        dash = '' if req else 'dashed=1;'
        cells.append(f'<mxCell id="{new("e")}" value="" style="edgeStyle=entityRelationEdgeStyle;fontSize=12;html=1;endArrow={end};startArrow={start};endFill=0;startFill=0;rounded=0;strokeColor=#555555;{dash}" edge="1" parent="1" source="{src}" target="{tgt}"><mxGeometry relative="1" as="geometry"/></mxCell>')
    return cells


# ---------------------------------------------------------------- 관계 요약 (컬럼 없이 테이블과 관계선만)
def short_ko(t): return t['ko'].split(' (')[0]

def mmd_summary():
    L = ['---', 'title: 회원 도메인 (MBR) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 컬럼은 회원_MBR_ERD.mmd',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, ||--o| 1:1 (공유 PK). 선 이름은 FK 컬럼',
         'erDiagram']
    for g, ns in TABLE_GROUPS:
        L.append(f'    %% ---- {g}')
        for n in ns:
            L.append(f'    {n}["{n} {short_ko(BY[n])}"] {{')
            L.append('    }')
    L.append('    %% ---- 다른 도메인')
    for e in EXT:
        L.append(f'    {e}["{e} ({EXT_NOTE.get(e, "다른 도메인")}{_nn(e)})"] {{')
        L.append('    }')
    L.append('    %% ---- 관계')
    for ch, col, p, req, o2o in RELS:
        L.append(f'    {p} {"||" if req else "|o"}--{"o|" if o2o else "o{"} {ch} : "{col}"')
    return '\n'.join(L) + '\n'

SW, SH = 290, 58
# 필수 여부가 다른 FK를 나란히 그릴 위치: (자식, 부모, 필수 여부) → (나가고 들어가는 위치, 선 이름 위치 -1~1)
# 선 이름이 상자에 겹칠 때 선 위 위치(-1 = 자식 쪽 ~ 1 = 부모 쪽)를 옮긴다
LABEL_X = {('MBR_MEMBER_ELIGIBILITY', 'SYS_ADMIN_USER'): -0.3}  # C-249 A로 발매 알림 신청 상자가 생겨 가운데 이름이 그 상자에 겹침 (2026-12-05)
SPLIT = {
    ('MBR_MEMBER_GRADE_CHANGE_HIST', 'MBR_GRADE', True): ('exitX=0.3;exitY=0;entryX=0.3;entryY=1;', 0),
    ('MBR_MEMBER_GRADE_CHANGE_HIST', 'MBR_GRADE', False): ('exitX=0.7;exitY=0;entryX=0.7;entryY=1;', 0),
}

def summary_positions():
    grp = {n: gi for gi, (g, ns) in enumerate(TABLE_GROUPS) for n in ns}
    left = [n for n in TABLE_GROUPS[0][1] if n != 'MBR_MEMBER'] + TABLE_GROUPS[1][1]
    right = TABLE_GROUPS[2][1]  # C-168 C로 테이블이 늘어 등급·혜택은 아래 줄 끝으로 옮김 (2026-11-30)
    bottom = TABLE_GROUPS[4][1] + TABLE_GROUPS[5][1] + TABLE_GROUPS[3][1]
    pos = {'MBR_MEMBER': (1150, 600, 340, 90)}
    for i, n in enumerate(left): pos[n] = (150, 120 + i * 120, SW, SH)
    for i, n in enumerate(right): pos[n] = (2150, 120 + i * 120, SW, SH)
    for i, n in enumerate(bottom): pos[n] = (150 + i * 370, 1360, SW, SH)
    ext = {'SYS_ADMIN_USER': (1175, 120), 'PRD_PRICE_HIST': (2780, 200), 'PRD_STYLE_COLOR': (2780, 340), 'PRD_SKU': (2780, 480), 'PRD_CATEGORY': (2780, 640),
           'PRM_DISCOUNT_POLICY': (2780, 840), 'PRM_COUPON_PACK': (2780, 1000), 'PRM_EXHIBITION': (2780, 1160), 'SYS_EXTERNAL_VENDOR': (-330, 240)}
    for e in EXT:
        x, y = ext.get(e, (2780, 1100 + 120 * EXT.index(e)))
        pos[e] = (x, y, SW, SH)
    return pos, grp

def drawio_summary_page():
    pos, grp = summary_positions()
    cells, nid = [], [0]
    def new(prefix):
        nid[0] += 1; return f's{prefix}{nid[0]}'
    cells.append(f'<mxCell id="stitle" value="{esc("회원 도메인 (MBR) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="150" y="0" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py ({TODAY}) · 컬럼 없이 테이블과 관계만 표시 (컬럼은 "회원 (MBR)" 페이지) · 상자 색 = 테이블 그룹 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽 · 회색 점선 상자 = 다른 도메인')
    cells.append(f'<mxCell id="snote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="150" y="40" width="2900" height="30" as="geometry"/></mxCell>')
    # 범례: 그룹 색
    lx = 150
    for gi, (g, ns) in enumerate(TABLE_GROUPS):
        fill, stroke = GRP_COLOR[gi % len(GRP_COLOR)].split('|')
        cells.append(f'<mxCell id="{new("l")}" value="{esc(g)}" style="rounded=1;html=1;fontSize=11;fillColor={fill};strokeColor={stroke};" vertex="1" parent="1"><mxGeometry x="{lx}" y="1700" width="150" height="28" as="geometry"/></mxCell>')
        lx += 170
    vid = {}
    for n, (x, y, w, h) in pos.items():
        vid[n] = new('t')
        if n in BY:
            fill, stroke = GRP_COLOR[grp[n] % len(GRP_COLOR)].split('|')
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(BY[n]))}</span>'
            st = f'rounded=1;whiteSpace=wrap;html=1;fillColor={fill};strokeColor={stroke};fontSize={14 if n == "MBR_MEMBER" else 12};' + ('strokeWidth=2;' if n == 'MBR_MEMBER' else '')
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(EXT_NOTE.get(n, "다른 도메인"))}{_nn(n)}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    # 같은 (자식, 부모) FK는 선 하나로 합치고, 반대 방향 쌍은 휘어서 겹치지 않게 한다
    # 같은 (자식, 부모) FK는 선 하나로 합친다. 필수 여부가 다르면 합치지 않고 SPLIT 위치로 나란히 그린다 (2026-11-30)
    merged = {}
    for ch, col, p, req, o2o in RELS:
        m = merged.setdefault((ch, p, req), [[], o2o]); m[0].append(col)
    pairs = {}
    for ch, p, req in merged: pairs.setdefault((ch, p), []).append(req)
    for (ch, p, req), (cols, o2o) in merged.items():
        start = 'ERzeroToOne' if o2o else 'ERmany'
        end = 'ERmandOne' if req else 'ERzeroToOne'
        dash = '' if req else 'dashed=1;'
        pts = ''
        if p == 'SYS_EXTERNAL_VENDOR' and pos[ch][1] > 1000:  # 아래 줄에서 오는 선은 상자 밑으로 돌아간다
            x1, y1, w1, h1 = pos[ch]; x2, y2, w2, h2 = pos[p]
            pts = f'<Array as="points"><mxPoint x="{x1 + w1 / 2:.0f}" y="{y1 + h1 + 60:.0f}"/><mxPoint x="{x2 + w2 / 2:.0f}" y="{y1 + h1 + 60:.0f}"/></Array>'
            dash += 'edgeStyle=orthogonalEdgeStyle;'
        elif (ch, p) == ('MBR_MEMBER_DETAIL', 'MBR_DELIVERY_ADDRESS'):  # C-188 B: 왼쪽 위에서 오른쪽 위로 가는 선은 SYS_ADMIN_USER 상자 위로 돌아간다 (2026-12-02)
            x1, y1, w1, h1 = pos[ch]; x2, y2, w2, h2 = pos[p]
            pts = f'<Array as="points"><mxPoint x="{x1 + w1 / 2:.0f}" y="{y1 - 28:.0f}"/><mxPoint x="{x2 + w2 / 2:.0f}" y="{y1 - 28:.0f}"/></Array>'
            dash += 'edgeStyle=orthogonalEdgeStyle;exitX=0.5;exitY=0;entryX=0.5;entryY=0;'
        elif ch == p:  # C-205 A: 자기 참조(토큰 행 → 같은 테이블의 기기 행)는 상자 왼쪽 바깥으로 도는 고리 (2026-12-02)
            x1, y1, w1, h1 = pos[ch]
            pts = f'<Array as="points"><mxPoint x="{x1 - 36:.0f}" y="{y1 + h1 * 0.25:.0f}"/><mxPoint x="{x1 - 36:.0f}" y="{y1 + h1 * 0.75:.0f}"/></Array><mxPoint x="-95" y="0" as="offset"/>'
            dash += 'edgeStyle=orthogonalEdgeStyle;exitX=0;exitY=0.25;entryX=0;entryY=0.75;'
        elif len(pairs[(ch, p)]) > 1:
            assert (ch, p, req) in SPLIT, ('필수 여부가 다른 FK는 SPLIT에 위치를 적는다', ch, p, req)
            extra, lx = SPLIT[(ch, p, req)]
            dash += extra
            pts = ''
        elif any((p, ch, r) in merged for r in (True, False)) and ch == 'MBR_MEMBER':  # 회원이 참조하는 쪽(기본 배송지, 최근 결제수단)을 휘게
            x1, y1, w1, h1 = pos[ch]; x2, y2, w2, h2 = pos[p]
            cx, cy = (x1 + w1 / 2 + x2 + w2 / 2) / 2, (y1 + h1 / 2 + y2 + h2 / 2) / 2
            pts = f'<Array as="points"><mxPoint x="{cx:.0f}" y="{cy - 70:.0f}"/></Array>'
            dash += 'curved=1;'
        lab = f' x="{SPLIT[(ch, p, req)][1]}"' if (ch, p, req) in SPLIT else ''
        if (ch, p) in LABEL_X: lab = f' x="{LABEL_X[(ch, p)]}"'
        cells.append(f'<mxCell id="{new("e")}" value="{esc(" / ".join(cols))}" style="endArrow={end};startArrow={start};endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;strokeColor=#666666;{dash}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pts}</mxGeometry></mxCell>')
    return cells

def drawio():
    def diagram(did, name, cells, w, h):
        body = '\n'.join('        ' + c for c in cells)
        return (f'  <diagram id="{did}" name="{esc(name)}">\n'
                f'    <mxGraphModel dx="1600" dy="900" grid="1" gridSize="10" guides="1" tooltips="1" connect="1" arrows="1" fold="1" page="0" pageScale="1" pageWidth="{w}" pageHeight="{h}" math="0" shadow="0">\n'
                '      <root>\n        <mxCell id="0"/>\n        <mxCell id="1" parent="0"/>\n'
                + body + '\n      </root>\n    </mxGraphModel>\n  </diagram>\n')
    return ('<mxfile host="drawio" agent="tools/pdfgen/erd/erd.py" version="24.0.0">\n'
            + diagram('mbr-summary', '회원 (MBR) 관계 요약', drawio_summary_page(), 3200, 1800)
            + diagram('mbr', '회원 (MBR)', drawio_page(), 4800, 3600)
            + diagram('prd-summary', '상품 (PRD) 관계 요약', PRD.summary_cells(), 3200, 1600)
            + diagram('ord-summary', '주문 (ORD) 관계 요약', ORD.summary_cells(), 3200, 1600)
            + diagram('pay-summary', '결제 (PAY) 관계 요약', PAY.summary_cells(), 3200, 1700)
            + diagram('dlv-summary', '배송 (DLV) 관계 요약', DLV.summary_cells(), 3200, 2100)
            + diagram('inv-summary', '재고 (INV) 관계 요약', INV.summary_cells(), 2400, 1300)
            + diagram('wms-summary', '공급·정산 · 창고 (SCM_) 관계 요약', WMS.summary_cells(), 1600, 1200)
            + diagram('cmm-summary', '운영 기반 · 공통코드 (SYS_) 관계 요약', CMMD.summary_cells(), 1100, 500)
            + diagram('adm-summary', '운영 기반 · 관리자 (SYS_ADMIN_) 관계 요약', ADMD.summary_cells(), 1700, 1000)
            + diagram('sys-summary', '운영 기반 · 시스템 (SYS_) 관계 요약', SYSD.summary_cells(), 1800, 900)
            + diagram('bat-summary', '운영 기반 · 배치 (SYS_BATCH_) 관계 요약', BATD.summary_cells(), 1100, 600)
            + diagram('ntf-summary', '운영 기반 · 알림 (SYS_NOTIFICATION_) 관계 요약', NTFD.summary_cells(), 1100, 650)
            + diagram('clm-summary', '고객 지원 · 클레임 (CLM_) 관계 요약', CLMD.summary_cells(), 1200, 700)
            + diagram('cs-summary', '고객 지원 · 고객센터 (CLM_) 관계 요약', CSD.summary_cells(), 1900, 1100)
            + diagram('prm-summary', '마케팅·전시 · 프로모션 (PRM_) 관계 요약', PRMD.summary_cells(), 2700, 1000)
            + diagram('dsp-summary', '마케팅·전시 · 전시 (PRM_) 관계 요약', DSPD.summary_cells(), 2300, 1400)
            + diagram('rvw-summary', '마케팅·전시 · 리뷰 (PRM_) 관계 요약', RVWD.summary_cells(), 1700, 850)
            + diagram('stat-summary', '운영 기반 · 통계 (SYS_STAT_) 관계 요약', STD.summary_cells(), 1000, 300)  # 기존 쪽 번호를 지키려고 끝에 (2026-12-10)
            + diagram('stl-summary', '공급·정산 · 정산 (SCM_SETTLEMENT_) 관계 요약', STL.summary_cells(), 1700, 1150)  # 끝에 (2026-12-12)
            + diagram('sou-summary', '공급·정산 · 생산·소싱 (SCM_) 관계 요약', SOU.summary_cells(), 2900, 1250)  # 끝에 (2026-12-12)
            + diagram('ai-summary', '운영 기반 · AI (SYS_AI_) 관계 요약', AID.summary_cells(), 1400, 900)  # 끝에 (2026-12-24)
            + '</mxfile>\n')

if __name__ == '__main__':
    os.makedirs(os.path.join(ROOT, 'docs', 'mmd'), exist_ok=True)
    os.makedirs(os.path.join(ROOT, 'docs', 'drawio'), exist_ok=True)
    p1 = os.path.join(ROOT, 'docs', 'mmd', '회원_MBR_ERD.mmd')
    p2 = os.path.join(ROOT, 'docs', 'drawio', '전체_ERD.drawio')
    open(p1, 'w', encoding='utf-8').write(mmd())
    p3 = os.path.join(ROOT, 'docs', 'mmd', '회원_MBR_관계요약.mmd')
    open(p2, 'w', encoding='utf-8').write(drawio())
    open(p3, 'w', encoding='utf-8').write(mmd_summary())
    p4 = os.path.join(ROOT, 'docs', 'mmd', '상품_PRD_관계요약.mmd')
    open(p4, 'w', encoding='utf-8').write(PRD.mmd_summary())
    p5 = os.path.join(ROOT, 'docs', 'mmd', '주문_ORD_관계요약.mmd')
    open(p5, 'w', encoding='utf-8').write(ORD.mmd_summary())
    p6 = os.path.join(ROOT, 'docs', 'mmd', '결제_PAY_관계요약.mmd')
    open(p6, 'w', encoding='utf-8').write(PAY.mmd_summary())
    p7 = os.path.join(ROOT, 'docs', 'mmd', '배송_DLV_관계요약.mmd')
    open(p7, 'w', encoding='utf-8').write(DLV.mmd_summary())
    p8 = os.path.join(ROOT, 'docs', 'mmd', '재고_INV_관계요약.mmd')
    open(p8, 'w', encoding='utf-8').write(INV.mmd_summary())
    p9 = os.path.join(ROOT, 'docs', 'mmd', '공급정산_창고_관계요약.mmd')
    open(p9, 'w', encoding='utf-8').write(WMS.mmd_summary())
    p10 = os.path.join(ROOT, 'docs', 'mmd', '운영기반_공통코드_관계요약.mmd')
    open(p10, 'w', encoding='utf-8').write(CMMD.mmd_summary())
    p11 = os.path.join(ROOT, 'docs', 'mmd', '운영기반_관리자_관계요약.mmd')
    open(p11, 'w', encoding='utf-8').write(ADMD.mmd_summary())
    p11s = os.path.join(ROOT, 'docs', 'mmd', '운영기반_시스템_관계요약.mmd')
    open(p11s, 'w', encoding='utf-8').write(SYSD.mmd_summary())
    p12 = os.path.join(ROOT, 'docs', 'mmd', '운영기반_배치_관계요약.mmd')
    open(p12, 'w', encoding='utf-8').write(BATD.mmd_summary())
    p13 = os.path.join(ROOT, 'docs', 'mmd', '운영기반_알림_관계요약.mmd')
    open(p13, 'w', encoding='utf-8').write(NTFD.mmd_summary())
    p14 = os.path.join(ROOT, 'docs', 'mmd', '고객지원_클레임_관계요약.mmd')
    open(p14, 'w', encoding='utf-8').write(CLMD.mmd_summary())
    p15 = os.path.join(ROOT, 'docs', 'mmd', '마케팅전시_프로모션_관계요약.mmd')
    open(p15, 'w', encoding='utf-8').write(PRMD.mmd_summary())
    p16 = os.path.join(ROOT, 'docs', 'mmd', '마케팅전시_전시_관계요약.mmd')
    open(p16, 'w', encoding='utf-8').write(DSPD.mmd_summary())
    p17 = os.path.join(ROOT, 'docs', 'mmd', '마케팅전시_리뷰_관계요약.mmd')
    open(p17, 'w', encoding='utf-8').write(RVWD.mmd_summary())
    p18 = os.path.join(ROOT, 'docs', 'mmd', '고객지원_고객센터_관계요약.mmd')
    open(p18, 'w', encoding='utf-8').write(CSD.mmd_summary())
    p19 = os.path.join(ROOT, 'docs', 'mmd', '운영기반_통계_관계요약.mmd')
    open(p19, 'w', encoding='utf-8').write(STD.mmd_summary())
    p20 = os.path.join(ROOT, 'docs', 'mmd', '공급정산_정산_관계요약.mmd')
    open(p20, 'w', encoding='utf-8').write(STL.mmd_summary())
    p21 = os.path.join(ROOT, 'docs', 'mmd', '공급정산_생산소싱_관계요약.mmd')
    open(p21, 'w', encoding='utf-8').write(SOU.mmd_summary())
    open(os.path.join(ROOT, 'docs', 'mmd', '운영기반_AI_관계요약.mmd'), 'w', encoding='utf-8').write(AID.mmd_summary())
    print(p1); print(p3); print(p4); print(p5); print(p6); print(p7); print(p8); print(p9); print(p10); print(p11); print(p11s); print(p12); print(p13); print(p14); print(p2)
    print(f'배송: 테이블 {len(DLV.BY)}개, 관계 {len(DLV.RELS)}개, FK 예정 참조 {len(DLV.REF)}개, 다른 도메인 {len(DLV.EXT)}개')
    print(f'재고: 테이블 {len(INV.BY)}개, 관계 {len(INV.RELS)}개, FK 예정 참조 {len(INV.REF)}개, 다른 도메인 {len(INV.EXT)}개')
    print(f'결제: 테이블 {len(PAY.BY)}개, 관계 {len(PAY.RELS)}개, 값 참조 {len(PAY.REF)}개, 다른 도메인 {len(PAY.EXT)}개')
    print(f'주문: 테이블 {len(ORD.BY)}개, 관계 {len(ORD.RELS)}개, 값 참조 {len(ORD.REF)}개, 다른 도메인 {len(ORD.EXT)}개')
    print(f'상품: 테이블 {len(PRD.BY)}개, 관계 {len(PRD.RELS)}개, 다른 도메인 {len(PRD.EXT)}개')
    print(f'테이블 {len(T)}개, 관계 {len(RELS)}개, 다른 도메인 {len(EXT)}개')
