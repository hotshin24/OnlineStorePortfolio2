# 시스템(SYS) 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, adm/erd_adm.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/sys/data.py. SYS 테이블 대부분은 값 참조(테이블 물리명 + 행 ID, SY-1 B)라 선이 없다. 다른 도메인이 SYS를 가리키는 FK(회원·배송 → 외부 업체, 상품 표시 내용 이력 → 상태 이력)는 설명 줄에 적는다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('sys_data_for_erd', os.path.join(HERE, 'data.py'))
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
DOM = {'MBR': '회원 도메인', 'SYS': '운영 기반 묶음'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 운영 기반 묶음 · 시스템 (SYS_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/sys/erd_sys.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 시스템 테이블 {len(BY)}개(1차 10은 이름 확정, 3차 3은 이름 후보, SY-1~SY-35). 대부분 다른 테이블 행을 값 참조로 가리켜 선이 없다(SY-1 B). 회원·배송이 SYS_EXTERNAL_VENDOR를, 상품 표시 내용 이력이 SYS_STATUS_HIST를 가리키는 FK는 그리지 않았다.',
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
# 줄마다 테이블 그룹 하나 (TABLE_GROUPS 순서). 다른 도메인 상자는 오른쪽 위.
POS = {
    'SYS_STATUS_HIST': (0, 0, SW, SH), 'SYS_DATA_CHANGE_LOG': (350, 0, SW, SH), 'SYS_ADMIN_ACTION_LOG': (700, 0, SW, SH),
    'SYS_PII_ACCESS_LOG': (1050, 0, SW, SH), 'SYS_PII_ACCESS_LOG_SUBJECT': (1400, 0, SW, SH),
    'SYS_PII_ARCHIVE': (0, 200, SW, SH), 'SYS_RETIRED_KEY': (350, 200, SW, SH), 'MBR_MEMBER': (0, 360, SW, SH),
    'SYS_VERIFICATION_CODE': (700, 200, SW, SH), 'SYS_IP_ACCESS_EXCEPTION': (1050, 200, SW, SH),
    'SYS_EXTERNAL_VENDOR': (1050, 520, SW, SH), 'SYS_BUSINESS_CALENDAR': (350, 520, SW, SH), 'SYS_APP_VERSION': (700, 520, SW, SH),
    'SYS_ADMIN_USER': (1400, 360, SW, SH),
    'SYS_SEARCH_KEYWORD_LOG': (0, 680, SW, SH),
}
ROUTE = {
    ('SYS_PII_ARCHIVE', 'MBR_MEMBER'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),
    ('SYS_IP_ACCESS_EXCEPTION', 'SYS_ADMIN_USER'): ([(1500, 229)], 'exitX=1;exitY=0.5;entryX=0.333;entryY=0;'),
    ('SYS_EXTERNAL_VENDOR', 'SYS_ADMIN_USER'): ([(1550, 549)], 'exitX=1;exitY=0.5;entryX=0.5;entryY=1;'),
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
        nid[0] += 1; return f's{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="stitle" value="{esc("운영 기반 묶음 · 시스템 (SYS_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → sys/erd_sys.py ({TODAY}) · 시스템 테이블 {len(BY)}개(1차 10은 이름 확정, 3차 3은 이름 후보, SY-1~SY-35) · 줄마다 테이블 그룹 하나(상태 이력·감사 로그 / 분리 보관·재사용 금지·인증 / 기준 정보 / 검색 로그) · 대부분 값 참조라 선 없음(SY-1 B) · 회색 점선 상자 = 다른 도메인 · 회원·배송 → 외부 업체, 상품 표시 내용 이력 → 상태 이력 FK는 그리지 않음 · '
            '선 이름 = FK 컬럼(같은 두 테이블 사이는 쉼표로 함께) · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="snote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1800" height="40" as="geometry"/></mxCell>')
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
