# 공통코드(CMM) 관계 요약 ERD (컬럼 없이 테이블과 관계만, wms/erd_wms.py와 같은 구조, 2026-12-05 CM-1~CM-30). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/common/data.py. 업무 테이블은 공통코드에 FK를 걸지 않아(코드 저장 방식 A) 다른 도메인 상자는 없다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('common_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

# 관계: (자식, FK 컬럼, 부모, 필수 여부)
RELS = []
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        if p: RELS.append((t['t'], c[0], p, c[4] == 'N'))
# 다른 도메인은 공통코드에 FK를 걸지 않는다 (코드 저장 방식 A, 업무 컬럼은 코드 문자열만 저장)
EXT = sorted({r[2] for r in RELS if r[2] not in BY} | {r[0] for r in RELS if r[0] not in BY})
DOM = {}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 운영 기반 묶음 · 공통코드 (SYS_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/common/erd_common.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 공통코드 1차 테이블 {len(BY)}개(이름 후보, CM-1~CM-25). 업무 테이블은 코드 문자열만 저장하고 FK를 걸지 않는다(코드 저장 방식 A).',
         '%% 표기: ||--o{ 필수 1:N. 값 → 그룹은 복합 FK (CODE_GROUP_ID, CODE_GROUP_CD) (CM-2 B). 선 이름은 컬럼',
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

SW, SH = 340, 70
# 가운데 그룹, 왼쪽 아래 값, 오른쪽 아래 사용 컬럼
POS = {'SYS_CODE_GROUP': (300, 40, SW, SH), 'SYS_CODE': (60, 300, SW, SH), 'SYS_CODE_GROUP_COLUMN': (540, 300, SW, SH)}
ROUTE = {
    ('SYS_CODE', 'SYS_CODE_GROUP'): ([], 'exitX=0.5;exitY=0;entryX=0.25;entryY=1;'),
    ('SYS_CODE_GROUP_COLUMN', 'SYS_CODE_GROUP'): ([], 'exitX=0.5;exitY=0;entryX=0.75;entryY=1;'),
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
        nid[0] += 1; return f'c{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="ctitle" value="{esc("운영 기반 묶음 · 공통코드 (SYS_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-80" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → common/erd_common.py ({TODAY}) · 공통코드 1차 테이블 {len(BY)}개(이름 후보, CM-1~CM-25) · 값 → 그룹은 복합 FK (CODE_GROUP_ID, CODE_GROUP_CD) (CM-2 B) · '
            '업무 테이블의 코드 컬럼은 FK 없이 코드 문자열만 저장(코드 저장 방식 A), 어느 컬럼이 어느 그룹을 쓰는지는 SYS_CODE_GROUP_COLUMN 행 (CM-13 A) · 실선 = 필수 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="cnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-40" width="1100" height="60" as="geometry"/></mxCell>')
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
