# 전시(마케팅·전시 묶음, 접두어 PRM) 관계 요약 ERD (컬럼 없이 테이블과 관계만, prm/erd_prm.py와 같은 구조, 2026-12-07 PM-50~PM-94). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/dsp/data.py. 관리자 FK(6개 테이블 9개)와 후속 카테고리 자기 FK, 스타일 컬러 복합 FK, 프로모션 할인 정책 → 기획전 FK(프로모션 쪽)는 그리지 않고 설명 줄에 적는다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('dsp_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'(?<!예정 )FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

_R = {}
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        if p:
            k = (t['t'], p); cols, req = _R.get(k, ([], False)); _R[k] = (cols + [c[0]], req or c[4] == 'N')
RELS = [(ch, (f'관리자 FK {len(cols)}개' if p == 'SYS_ADMIN_USER' else ', '.join(cols)), p, req) for (ch, p), (cols, req) in _R.items()]
RELS = [r for r in RELS if r[2] != 'SYS_ADMIN_USER' and r[0] != r[2]]
ONE = set()
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'MBR': '회원 도메인', 'PRD': '상품 도메인'}
def ext_note(n): return '프로모션 도메인' if n == 'PRM_CAMPAIGN' else DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 마케팅·전시 묶음 · 전시 (PRM_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/dsp/erd_dsp.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 전시 테이블 {len(BY)}개(모두 2차, 이름 후보, PM-50~PM-94). 다른 도메인 상자는 전시 FK가 가리키는 테이블이다. '
         '관리자 FK 9개, 후속 카테고리·상위 경로 자기 FK, 스타일 컬러 복합 FK, 할인 정책·장바구니·위시리스트가 기획전을 가리키는 FK(그 도메인 쪽)는 그리지 않았다.',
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
    'PRD_CATEGORY': (0, 0, SW, SH), 'PRD_BRAND': (380, 0, SW, SH), 'PRD_SEASON': (760, 0, SW, SH), 'PRD_COLOR': (1140, 0, SW, SH), 'PRD_STYLE': (1520, 0, SW, SH),
    'PRM_DISPLAY_RULE': (380, 220, SW, SH), 'PRM_DISPLAY_EXCEPTION': (1140, 220, SW, SH), 'PRM_DISPLAY_MAPPING': (1520, 220, SW, SH), 'PRM_DISPLAY_MAPPING_OUTBOX': (1960, 220, SW, SH),
    'PRM_DISPLAY_CATEGORY': (0, 440, SW, SH), 'PRM_EXHIBITION_SECTION': (760, 440, SW, SH),
    'PRM_DISPLAY_PAGE': (0, 660, SW, SH), 'PRM_EXHIBITION': (760, 660, SW, SH), 'PRM_CAMPAIGN': (1140, 660, SW, SH),
    'PRM_DISPLAY_SECTION': (0, 880, SW, SH), 'PRM_DISPLAY_CONTENT': (1140, 880, SW, SH), 'PRM_DISPLAY_CONTENT_PRODUCT': (1520, 880, SW, SH),
    'PRM_DISPLAY_SECTION_ITEM': (380, 1100, SW, SH), 'PRM_DISPLAY_TARGET': (760, 1100, SW, SH), 'MBR_GRADE': (1140, 1100, SW, SH),
    'PRM_NOTICE': (0, 1320, SW, SH), 'PRM_SEARCH_DICTIONARY': (380, 1320, SW, SH), 'PRM_DISPLAY_PUBLISH_HIST': (760, 1320, SW, SH),
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('PRM_DISPLAY_SECTION', 'PRM_DISPLAY_CATEGORY'): ([(-50, 909), (-50, 469)], 'exitX=0;exitY=0.5;entryX=0;entryY=0.5;'),
    ('PRM_DISPLAY_PAGE', 'PRD_BRAND'): ([(340, 677), (340, 29)], 'exitX=1;exitY=0.3;entryX=0;entryY=0.5;', (0.2, 0)),
    ('PRM_DISPLAY_EXCEPTION', 'PRM_DISPLAY_CATEGORY'): ([], '', (-0.6, 0)),
    ('PRM_DISPLAY_MAPPING', 'PRM_DISPLAY_CATEGORY'): ([], '', (-0.75, 0)),
    ('PRM_DISPLAY_RULE', 'PRM_DISPLAY_CATEGORY'): ([], '', (0.3, 0)),
    ('PRM_DISPLAY_RULE', 'PRM_EXHIBITION_SECTION'): ([], '', (0.4, 0)),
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
        nid[0] += 1; return f'ds{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="dstitle" value="{esc("마케팅·전시 묶음 · 전시 (PRM_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → dsp/erd_dsp.py ({TODAY}) · 전시 테이블 {len(BY)}개(모두 2차, 이름 후보, PM-50~PM-94) · 회색 점선 상자 = 다른 도메인 · '
            '관리자 FK 9개(카테고리·페이지 담당, 기획전·콘텐츠·공지 작성·승인, 게시 이력 승인), 자기 FK(후속 카테고리, 상위 경로 키), 스타일 컬러 복합 FK 5개, 할인 정책·장바구니·위시리스트 → 기획전 FK(그 도메인 쪽)는 그리지 않음 · '
            '편입 아웃박스와 검색 사전·공지는 FK 없음 · 선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="dsnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1500" height="56" as="geometry"/></mxCell>')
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
