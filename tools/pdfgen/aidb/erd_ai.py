# AI 관계 요약 ERD (테이블과 관계만, aidb/erd_ai.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다. 단일 출처: tools/pdfgen/aidb/data.py
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('ai_data_for_erd', os.path.join(HERE, 'data.py'))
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
_R[('SYS_AI_RUN', 'SYS_AI_RUN')] = (['PARENT_AI_RUN_ID'], False)
_R[('SYS_AI_MODEL_CALL', 'SYS_AI_MODEL_CALL')] = (['RETRY_OF_AI_MODEL_CALL_ID'], False)
_R[('SYS_AI_TOOL_CALL', 'SYS_AI_MODEL_CALL')] = (['AI_MODEL_CALL_ID'], False)  # 복합 FK라 제약 칸이 아니라 인덱스 행에 있다
RELS = [(ch, ', '.join(cols), p, req) for (ch, p), (cols, req) in _R.items()]
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'MBR': '회원 도메인'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 운영 기반 묶음 · AI (SYS_AI_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/aidb/erd_ai.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. AI 공통 테이블 {len(BY)}개(2026-12-24 확정, AI-75~AI-94). 자기 자신을 가리키는 선은 자식 실행 → 부모 실행, 재시도 → 원래 호출이다.',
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
    'SYS_AI_AGENT_VERSION': (0, 0, SW, SH), 'SYS_AI_CONVERSATION': (480, 0, SW, SH), 'SYS_AI_RUN': (240, 220, SW, SH),
    'SYS_AI_MODEL_CALL': (0, 460, SW, SH), 'SYS_AI_TOOL_CALL': (480, 460, SW, SH),
    'SYS_ADMIN_USER': (960, 0, SW, SH), 'MBR_MEMBER': (960, 220, SW, SH),
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('SYS_AI_RUN', 'SYS_AI_AGENT_VERSION'): ([(315, 140), (150, 140)], 'exitX=0.25;exitY=0;entryX=0.5;entryY=1;'),
    ('SYS_AI_RUN', 'SYS_AI_CONVERSATION'): ([(465, 140), (630, 140)], 'exitX=0.75;exitY=0;entryX=0.5;entryY=1;'),
    ('SYS_AI_MODEL_CALL', 'SYS_AI_RUN'): ([(150, 370), (315, 370)], 'exitX=0.5;exitY=0;entryX=0.25;entryY=1;'),
    ('SYS_AI_TOOL_CALL', 'SYS_AI_RUN'): ([(630, 370), (465, 370)], 'exitX=0.5;exitY=0;entryX=0.75;entryY=1;'),
    ('SYS_AI_TOOL_CALL', 'SYS_AI_MODEL_CALL'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('SYS_AI_RUN', 'SYS_AI_RUN'): ([(180, 235), (180, 265)], 'exitX=0;exitY=0.25;entryX=0;entryY=0.75;', (0, -14)),
    ('SYS_AI_MODEL_CALL', 'SYS_AI_MODEL_CALL'): ([(60, 570), (240, 570)], 'exitX=0.2;exitY=1;entryX=0.8;entryY=1;', (0, 14)),
    ('SYS_AI_AGENT_VERSION', 'SYS_ADMIN_USER'): ([(150, -30), (1110, -30)], 'exitX=0.5;exitY=0;entryX=0.5;entryY=0;'),
    ('SYS_AI_CONVERSATION', 'SYS_ADMIN_USER'): ([], 'exitX=1;exitY=0.3;entryX=0;entryY=0.3;'),
    ('SYS_AI_CONVERSATION', 'MBR_MEMBER'): ([(860, 52), (860, 234)], 'exitX=1;exitY=0.9;entryX=0;entryY=0.25;'),
    ('SYS_AI_RUN', 'SYS_ADMIN_USER'): ([(820, 249), (820, 35)], 'exitX=1;exitY=0.5;entryX=0;entryY=0.6;', (-0.6, 0)),
    ('SYS_AI_RUN', 'MBR_MEMBER'): ([], 'exitX=1;exitY=0.8;entryX=0;entryY=0.8;', (-0.4, 0)),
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
        nid[0] += 1; return f'ai{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="aititle" value="{esc("운영 기반 묶음 · AI (SYS_AI_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-190" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → aidb/erd_ai.py ({TODAY}) · AI 공통 테이블 {len(BY)}개(2026-12-24 확정, AI-75~AI-94) · 회색 점선 상자 = 회원, 관리자 · 같은 테이블 안의 복합 FK(자식 실행 → 부모 실행, 재시도 → 원래 호출)는 고리 · 도구 호출 → 모델 호출은 복합 FK(같은 실행 안) · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="ainote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-150" width="1000" height="56" as="geometry"/></mxCell>')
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
