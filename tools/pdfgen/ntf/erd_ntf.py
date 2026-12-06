# 알림(NTF) 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, bat/erd_bat.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/ntf/data.py. 업무 참조(유형 + ID 값), 동의·기기 행 값 참조(FK 없음, NT-14 A·NT-16 A·NT-25 A)는 그리지 않고 설명 줄에 적는다.
# 대체 발송 자기 FK(NT-6 A)는 제약 칸 문구로 읽혀 자기 고리(ROUTE)로 그린다. 템플릿 복합 FK(NT-10 A)는 한 선이다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('ntf_data_for_erd', os.path.join(HERE, 'data.py'))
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
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'MBR': '회원 도메인', 'ORD': '주문 도메인'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 운영 기반 묶음 · 알림 (SYS_NOTIFICATION_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/ntf/erd_ntf.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 알림 1차 테이블 {len(BY)}개(이름 후보, NT-1~NT-28). 다른 도메인 상자는 수신 대상(회원·주문·관리자)과 업체(시스템 외부 업체 마스터) FK가 가리키는 테이블이다. 업무 참조·동의·기기 행 값 참조(FK 없음)는 그리지 않았다.',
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
    'SYS_NOTIFICATION_TEMPLATE': (0, 0, SW, SH), 'SYS_NOTIFICATION_SEND': (0, 300, SW, SH),
    'SYS_EXTERNAL_VENDOR': (620, 0, SW, SH), 'SYS_ADMIN_USER': (620, 150, SW, SH),
    'MBR_MEMBER': (620, 300, SW, SH), 'ORD_ORDER': (620, 420, SW, SH),
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('SYS_NOTIFICATION_SEND', 'SYS_NOTIFICATION_TEMPLATE'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('SYS_NOTIFICATION_TEMPLATE', 'SYS_EXTERNAL_VENDOR'): ([], 'exitX=1;exitY=0.3;entryX=0;entryY=0.3;'),
    ('SYS_NOTIFICATION_TEMPLATE', 'SYS_ADMIN_USER'): ([(460, 40), (460, 165)], 'exitX=1;exitY=0.7;entryX=0;entryY=0.25;', (0.5, -10)),
    ('SYS_NOTIFICATION_SEND', 'SYS_EXTERNAL_VENDOR'): ([(380, 310), (380, 45)], 'exitX=1;exitY=0.15;entryX=0;entryY=0.75;', (-0.5, 10)),
    ('SYS_NOTIFICATION_SEND', 'SYS_ADMIN_USER'): ([(540, 322), (540, 194)], 'exitX=1;exitY=0.4;entryX=0;entryY=0.75;', (0, 10)),
    ('SYS_NOTIFICATION_SEND', 'MBR_MEMBER'): ([], 'exitX=1;exitY=0.65;entryX=0;entryY=0.65;'),
    ('SYS_NOTIFICATION_SEND', 'ORD_ORDER'): ([(460, 352), (460, 449)], 'exitX=1;exitY=0.9;entryX=0;entryY=0.5;', (0, 10)),
    ('SYS_NOTIFICATION_SEND', 'SYS_NOTIFICATION_SEND'): ([(60, 410), (240, 410)], 'exitX=0.2;exitY=1;entryX=0.8;entryY=1;', (0, 14)),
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
        nid[0] += 1; return f'n{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="ntitle" value="{esc("운영 기반 묶음 · 알림 (SYS_NOTIFICATION_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → ntf/erd_ntf.py ({TODAY}) · 알림 1차 테이블 {len(BY)}개(이름 후보, NT-1~NT-28) · 회색 점선 상자 = 다른 도메인(회원, 주문, 관리자, 시스템) · 업무 참조·동의·기기 행 값 참조(FK 없음)는 그리지 않음 · 아래 고리 = 대체 발송 자기 FK · 발송 → 템플릿은 복합 FK(같은 종류·채널) · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="nnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1000" height="56" as="geometry"/></mxCell>')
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
