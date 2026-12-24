# 통계(ST) 관계 요약 ERD (컬럼 없이 테이블만, bat/erd_bat.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/stat/data.py. 통계 테이블은 FK를 걸지도 받지도 않는다 (ST-28 A). 원천(주문·결제·회원·배치 실행)은 집계 때 읽기만 하므로 선을 그리지 않고 설명 줄에 적는다.
import os, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('stat_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)
assert not any('FK →' in c[6] for t in O.T for g, cs in t['cols'] for c in cs), '통계 테이블에 FK가 생겼다: 선을 그리게 고친다'
RELS = []
SRC = ('원천(읽기만, FK 없음): 매출 ← `ORD_ORDER`·`ORD_ORDER_ITEM_DETAIL`·`ORD_MEMBER_ORDER_DETAIL`·`PAY_REFUND_REQUEST`, '
       '회원 ← `MBR_MEMBER`·`MBR_JOIN_ATTRIBUTION`·`MBR_GRADE`, 두 테이블 `BATCH_RUN_ID` → `SYS_BATCH_RUN` 값 참조. 상품 판매 통계는 `PRD_SKU_SALES_DAILY_STAT`을 읽는다(새 테이블 없음, ST-10 A)')
def short_ko(n): return BY[n]['ko']
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 운영 기반 묶음 · 통계 (SYS_STAT_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/stat/erd_stat.py ({TODAY}). 통계 1차 테이블 {len(BY)}개(이름 확정, ST-1~ST-38). FK를 걸지도 받지도 않아 관계선이 없다 (ST-28 A).',
         '%% ' + SRC.replace('`', ''),
         'erDiagram']
    for g, ns in GROUPS:
        L.append(f'    %% ---- {g}')
        for n in ns:
            L.append(f'    {n}["{n} {short_ko(n)}"] {{'); L.append('    }')
    return '\n'.join(L) + '\n'

SW, SH = 300, 58
POS = {'SYS_STAT_DAILY_SALES': (0, 0, SW, SH), 'SYS_STAT_DAILY_MEMBER': (380, 0, SW, SH)}

def summary_cells():
    cells = []
    assert set(BY) == set(POS)
    cells.append(f'<mxCell id="sttitle" value="{esc("운영 기반 묶음 · 통계 (SYS_STAT_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → stat/erd_stat.py ({TODAY}) · 통계 1차 테이블 {len(BY)}개(이름 확정, ST-1~ST-38) · FK를 걸지도 받지도 않아 관계선이 없다 (ST-28 A) · ' + SRC.replace('`', ''))
    cells.append(f'<mxCell id="stnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="900" height="70" as="geometry"/></mxCell>')
    for k, n in enumerate(BY, 1):
        x, y, w, h = POS[n]
        label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n))}</span>'
        st = 'rounded=1;whiteSpace=wrap;html=1;fillColor=#dae8fc;strokeColor=#6c8ebf;fontSize=14;strokeWidth=2;'
        cells.append(f'<mxCell id="stt{k}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    return cells
