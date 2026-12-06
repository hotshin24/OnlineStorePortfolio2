# 배치(BAT) 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, adm/erd_adm.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/bat/data.py. 다른 도메인(주문·배송 상태 이력, 재고 대사 실행, 회원 위시리스트)이 실행 ID를 값으로 가리키는 것(FK 없음, BT-21 A)은 그리지 않고 설명 줄에 적는다.
# 재실행 복합 자기 FK(BT-13 A)는 제약 칸이 "복합 FK"라 아래 SELF로 따로 그린다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('bat_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

# 관계: (자식, FK 컬럼들, 부모, 필수 여부) — 같은 (자식, 부모)는 합침
_R = {}
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        if p:
            k = (t['t'], p); cols, req = _R.get(k, ([], False)); _R[k] = (cols + [c[0]], req or c[4] == 'N')
RELS = [(ch, ', '.join(cols), p, req) for (ch, p), (cols, req) in _R.items()]
SELF = [('SYS_BATCH_RUN', 'RERUN_OF_BATCH_RUN_ID, BATCH_JOB_ID', 'SYS_BATCH_RUN', False)]  # 복합 자기 FK (같은 작업만, BT-13 A)
RELS += SELF
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 운영 기반 묶음 · 배치 (SYS_BATCH_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/bat/erd_bat.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 배치 1차 테이블 {len(BY)}개(이름 후보, BT-1~BT-24). 다른 도메인 상자는 담당·실행 관리자 FK가 가리키는 관리자 계정이다. 다른 도메인이 실행 ID를 값으로 가리키는 것(FK 없음)은 그리지 않았다.',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N. 선 이름은 컬럼(같은 두 테이블 사이 FK는 쉼표로 함께)',
         'erDiagram']
    for g, ns in GROUPS:
        L.append(f'    %% ---- {g}')
        for n in ns:
            L.append(f'    {n}["{n} {short_ko(n)}"] {{'); L.append('    }')
    L.append('    %% ---- 다른 도메인')
    for e in EXT:
        L.append(f'    {e}["{e} ({ext_note(e)})"] {{'); L.append('    }')
    L.append('    %% ---- 관계')
    for ch, col, p, req in RELS:
        L.append(f'    {p} {"||" if req else "|o"}--o{{ {ch} : "{col}"')
    return '\n'.join(L) + '\n'

SW, SH = 300, 58
POS = {
    'SYS_BATCH_JOB': (0, 0, SW, SH), 'SYS_ADMIN_USER': (560, 110, SW, SH),
    'SYS_BATCH_RUN': (0, 230, SW, SH),
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('SYS_BATCH_RUN', 'SYS_BATCH_JOB'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('SYS_BATCH_JOB', 'SYS_ADMIN_USER'): ([(430, 29), (430, 124)], 'exitX=1;exitY=0.5;entryX=0;entryY=0.25;', (0, -10)),
    ('SYS_BATCH_RUN', 'SYS_ADMIN_USER'): ([(430, 259), (430, 153)], 'exitX=1;exitY=0.5;entryX=0;entryY=0.75;', (0, 10)),
    ('SYS_BATCH_RUN', 'SYS_BATCH_RUN'): ([(60, 340), (240, 340)], 'exitX=0.2;exitY=1;entryX=0.8;entryY=1;', (0, 14)),
}
def pts(ch, p):
    r = ROUTE.get((ch, p))
    if not r: return '', '', ''
    ps, extra = r[0], r[1]
    lab = ''
    if len(r) > 2:
        lx, ly = r[2] if isinstance(r[2], tuple) else (None, r[2])
        lab = (f' x="{lx}"' if lx is not None else '') + f' y="{ly}"'
    return ('<Array as="points">' + ''.join(f'<mxPoint x="{x}" y="{y}"/>' for x, y in ps) + '</Array>' if ps else ''), extra, lab

def summary_cells():
    cells, nid = [], [0]
    def new(prefix):
        nid[0] += 1; return f'b{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="btitle" value="{esc("운영 기반 묶음 · 배치 (SYS_BATCH_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → bat/erd_bat.py ({TODAY}) · 배치 1차 테이블 {len(BY)}개(이름 후보, BT-1~BT-24) · 회색 점선 상자 = 다른 도메인(관리자) · 주문·배송 상태 이력, 재고 대사 실행, 회원 위시리스트가 실행 ID를 값으로 가리키는 것(FK 없음)은 그리지 않음 · 아래 고리 = 재실행 복합 자기 FK(같은 작업만) · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="bnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1000" height="56" as="geometry"/></mxCell>')
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]; vid[n] = new('t')
        if n in BY:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;fillColor=#dae8fc;strokeColor=#6c8ebf;fontSize=14;strokeWidth=2;'
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(ext_note(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    base = 'endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;'
    for ch, col, p, req in RELS:
        end = 'ERmandOne' if req else 'ERzeroToOne'
        st = '' if req else 'dashed=1;'
        pt, extra, lab = pts(ch, p)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(col)}" style="endArrow={end};startArrow=ERmany;{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
