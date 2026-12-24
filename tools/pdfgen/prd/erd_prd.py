# 상품 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/prd/data.py (상품 테이블·FK), tools/pdfgen/cols/data.py (상품을 참조하는 회원 테이블의 FK)
import os, re, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

P = _load('prd_data_for_erd', os.path.join(HERE, 'data.py'))
M = _load('mbr_data_for_erd', os.path.join(HERE, '..', 'cols', 'data.py'))

# 상품 테이블 (회원 도메인으로 옮긴 재입고 알림 신청은 회원 쪽 다른 도메인 상자로 그린다)
GROUPS = [(g, ns) for g, ns in P.TABLE_GROUPS if all(n.startswith('PRD_') for n in ns)]
BY = {t['t']: t for t in P.T if t['t'].startswith('PRD_')}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None

def _cols(t):
    cs = t['cols']
    return [c for g, x in cs for c in x] if cs and isinstance(cs[0][1], list) else cs

# 관계: (자식, FK 컬럼, 부모, 필수 여부)
# 1:1은 PK가 그 FK 컬럼 하나뿐일 때만 (공유 PK, 콘텐츠 테이블 PC-93 A). 주문 erd_ord.py와 같은 기준
RELS, ONE = [], set()
for t in P.T:
    if not t['t'].startswith('PRD_'): continue
    pks = [c[0] for c in _cols(t) if re.search(r'(^|, *)PK\b', c[6])]
    for c in _cols(t):
        p = _fk(c)
        if p:
            RELS.append((t['t'], c[0], p, c[4] == 'N'))
            if pks == [c[0]]: ONE.add((t['t'], p))
for t in M.T:  # 상품 테이블을 참조하는 회원 테이블
    for c in _cols(t):
        p = _fk(c)
        if p in BY: RELS.append((t['t'], c[0], p, c[4] == 'N'))
EXT = sorted({x for r in RELS for x in (r[0], r[2]) if x not in BY})
EXT_NOTE = {'SYS_ADMIN_USER': '운영 기반 묶음', 'SYS_STATUS_HIST': '운영 기반 묶음', 'PRM_DISCOUNT_POLICY': '마케팅·전시 묶음, 2차', 'PRM_CAMPAIGN': '마케팅·전시 묶음, 2차'}
def ext_note(n): return EXT_NOTE.get(n, '회원 도메인' if n.startswith('MBR_') else '다른 도메인')
NO_FK = {'PRD_SEARCH_INDEX_OUTBOX': 'STYLE_ID는 FK 없음 (이벤트 로그)'}

def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 상품 도메인 (PRD) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/prd/erd_prd.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, ||--o| 1:1(공유 PK). 선 이름은 FK 컬럼',
         '%% 다른 도메인 상자: 상품을 참조하는 회원 테이블과 운영 기반 묶음(관리자)',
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
    for ch, col, p, req in RELS:
        L.append(f'    {p} {"||" if req else "|o"}--{"o|" if (ch, p) in ONE else "o{"} {ch} : "{col}"')
    for n, why in NO_FK.items():
        L.append(f'    %% {n}: {why}')
    return '\n'.join(L) + '\n'

SW, SH = 300, 58
GRP_COLOR = ['#dae8fc|#6c8ebf', '#d5e8d4|#82b366', '#fff2cc|#d6b656', '#e1d5e7|#9673a6', '#f8cecc|#b85450', '#ffe6cc|#d79b00']
POS = {
    'PRD_STYLE': (1100, 560, 340, 90), 'PRD_STYLE_CONTENT': (1110, 380, 280, SH), 'PRD_STYLE_SALE_DETAIL': (1480, 190, 280, SH), 'PRD_STYLE_COLOR': (1120, 860, SW, SH), 'PRD_SKU': (1120, 1120, SW, SH), 'PRD_SET_COMPONENT': (1120, 1300, SW, SH),
    'PRD_BRAND': (450, 380, SW, SH), 'PRD_SEASON': (450, 520, SW, SH), 'PRD_CATEGORY': (450, 660, SW, SH), 'PRD_COLOR': (450, 860, SW, SH),
    'PRD_STYLE_FABRIC': (1850, 180, SW, SH), 'PRD_STYLE_FUNCTIONAL_CLAIM': (1850, 320, SW, SH), 'PRD_PRICE_HIST': (1850, 460, SW, SH), 'PRD_PRICE_CHANGE_REQUEST': (2550, 460, SW, SH), 'PRD_PRICE_APPLY_END_CHANGE': (2550, 640, SW, SH),
    'PRD_STYLE_RELATION': (1850, 600, SW, SH), 'PRD_STYLE_DISPLAY_CONTENT_HIST': (1850, 740, SW, SH), 'PRD_STYLE_MEDIA': (1850, 900, SW, SH), 'PRD_STYLE_MEDIA_USAGE': (2550, 1000, SW, SH),
    'PRD_FABRIC': (2450, 180, SW, SH), 'PRD_SKU_SALES_DAILY_STAT': (1850, 1120, SW, SH), 'PRD_SEARCH_INDEX_OUTBOX': (1850, 1300, SW, 70),
    'SYS_ADMIN_USER': (2550, 320, SW, SH), 'MBR_PREFERENCE': (-150, 660, SW, SH),
    'MBR_WISHLIST_ITEM': (450, 1010, SW, SH), 'MBR_RECENTLY_VIEWED_ITEM': (450, 1150, SW, SH),
    'MBR_RESTOCK_NOTIFICATION_REQUEST': (450, 1290, SW, SH), 'MBR_LAUNCH_NOTIFICATION_REQUEST': (450, 1430, SW, SH),  # 회원 C-249 A
    'PRM_DISCOUNT_POLICY': (760, 760, 300, SH), 'PRM_CAMPAIGN': (2550, 1160, SW, SH), 'SYS_STATUS_HIST': (2550, 810, SW, SH)  # PC-325 A 승인 상태 이력 FK (2026-12-07), PC-321 A 컬러 즉시 할인 정책, PC-323 A 게시 건 캠페인 (2026-12-06)
}

# 다른 선을 가로지르지 않게 꺾어 그리는 관계: (자식, 부모[, 필수 여부]) → (꺾는 점, 추가 스타일[, 선 이름 위치 (선 위 위치 -1~1, 거리)])
# 필수 여부가 다른 FK는 한 선으로 합치지 않는다 (2026-11-30, 필수 FK와 NULL 허용 FK를 한 선에 그리면 모두 필수로 읽힘). 키에 필수 여부를 넣어 따로 배치한다.
ROUTE = {
    ('PRD_STYLE', 'SYS_ADMIN_USER'): ([(1420, 100), (2920, 100), (2920, 349)], 'exitX=0.94;exitY=0;entryX=1;entryY=0.5;'),
    ('PRD_STYLE_CONTENT', 'PRD_STYLE'): ([], 'exitX=0.5;exitY=1;entryX=0.44;entryY=0;'),
    ('PRD_STYLE_SALE_DETAIL', 'PRD_STYLE'): ([(1370, 219)], 'exitX=0;exitY=0.5;entryX=0.79;entryY=0;', (0.75, 0)),  # PC-294 A: 판매 상세 1:1
    ('PRD_PRICE_HIST', 'PRD_SKU'): ([(2250, 515), (2250, 1060), (1380, 1060)], 'exitX=1;exitY=0.95;entryX=0.867;entryY=0;'),
    ('PRD_PRICE_HIST', 'SYS_ADMIN_USER'): ([(2400, 466), (2400, 349)], 'exitX=1;exitY=0.1;entryX=0;entryY=0.5;', (0.4, 0)),
    ('PRD_PRICE_HIST', 'PRD_PRICE_CHANGE_REQUEST', True): ([], 'exitX=1;exitY=0.45;entryX=0;entryY=0.45;', (-0.45, 0)),
    ('PRD_PRICE_HIST', 'PRD_PRICE_CHANGE_REQUEST', False): ([], 'exitX=1;exitY=0.75;entryX=0;entryY=0.75;', (0.45, 0)),
    ('PRD_PRICE_CHANGE_REQUEST', 'SYS_ADMIN_USER', True): ([], 'exitX=0.3;exitY=0;entryX=0.3;entryY=1;', (-0.5, 0)),
    ('PRD_PRICE_CHANGE_REQUEST', 'SYS_ADMIN_USER', False): ([], 'exitX=0.7;exitY=0;entryX=0.7;entryY=1;', (0.5, 0)),
    ('PRD_PRICE_HIST', 'PRD_STYLE_COLOR'): ([], '', (0.5, 0)),
    ('PRD_SKU_SALES_DAILY_STAT', 'PRD_STYLE_COLOR'): ([], '', (0.72, 0)),  # PC-302 A 복합 FK, 선 이름이 위시리스트 가격 이력 이름과 겹치지 않게
    ('PRD_SET_COMPONENT', 'SYS_ADMIN_USER'): ([(1360, 1420), (2450, 1420), (2450, 369)], 'exitX=0.8;exitY=1;entryX=0;entryY=0.85;', (0.6, 0)),  # PC-154 A: 구성 확인 관리자, 미디어 열과 아웃박스 아래 통로로 (2026-12-04)
    ('PRD_STYLE_MEDIA', 'SYS_ADMIN_USER'): ([(2500, 912), (2500, 337)], 'exitX=1;exitY=0.2;entryX=0;entryY=0.3;', (0.6, 0)),  # PC-172 A: 미디어 검수 관리자 (2026-12-04)
    ('PRD_STYLE_MEDIA_USAGE', 'SYS_ADMIN_USER'): ([(2890, 1029), (2890, 366)], 'exitX=1;exitY=0.5;entryX=1;entryY=0.8;', (0.6, 0)),  # PC-178 A: 게시 건 등록 관리자 (2026-12-04)
    ('PRD_PRICE_APPLY_END_CHANGE', 'PRD_PRICE_CHANGE_REQUEST', True): ([], 'exitX=0.3;exitY=0;entryX=0.3;entryY=1;', (-0.5, 0)),  # PC-184 A: 직전·충돌 때 본 요청은 오른쪽 선 (2026-12-04)
    ('PRD_PRICE_APPLY_END_CHANGE', 'PRD_PRICE_CHANGE_REQUEST', False): ([], 'exitX=0.7;exitY=0;entryX=0.7;entryY=1;', (0.5, 0)),
    ('PRD_PRICE_APPLY_END_CHANGE', 'PRD_PRICE_HIST', True): ([(2195, 660), (2195, 565), (2100, 565)], 'exitX=0;exitY=0.35;entryX=0.833;entryY=1;', (-0.2, 0)),  # PC-189 A: 할인 한도 근거 정가 행은 점선, 스타일 연관 상자를 피해 가격 이력 아래 통로로
    ('PRD_PRICE_APPLY_END_CHANGE', 'PRD_PRICE_HIST', False): ([(2225, 685), (2225, 540), (2135, 540)], 'exitX=0;exitY=0.78;entryX=0.95;entryY=1;', (-0.2, 0)),
    ('PRD_PRICE_APPLY_END_CHANGE', 'SYS_ADMIN_USER'): ([(2905, 657), (2905, 332)], 'exitX=1;exitY=0.3;entryX=1;entryY=0.2;', (0.3, 0)),  # PC-183 A: 철회 관리자, 게시 건 선 바깥 통로
    ('PRD_BRAND', 'SYS_ADMIN_USER'): ([(430, 400), (430, 90), (2700, 90)], 'exitX=0;exitY=0.35;entryX=0.5;entryY=0;', (-0.2, 0)),  # PC-229 A: 브랜드 담당 관리자, 관리 분류 선 안쪽 통로 (2026-12-05)
    ('PRD_SEASON', 'SYS_ADMIN_USER'): ([(405, 540), (405, 80), (2730, 80)], 'exitX=0;exitY=0.35;entryX=0.6;entryY=0;', (-0.2, 0)),  # PC-236·PC-242 A: 시즌 담당·계획 확정 관리자 (2026-12-05). 왼쪽 세 선은 아래 상자일수록 바깥(x 작게, y 위로)·오른쪽 끝도 바깥으로 겹치지 않게
    ('PRD_COLOR', 'SYS_ADMIN_USER'): ([(355, 880), (355, 60), (2790, 60)], 'exitX=0;exitY=0.35;entryX=0.8;entryY=0;', (0.3, 0)),  # PC-250·PC-253 A: 컬러 승인·담당 관리자 (2026-12-05). 왼쪽 네 선은 아래 상자일수록 바깥(x 작게, y 위로)
    ('PRD_CATEGORY', 'SYS_ADMIN_USER'): ([(380, 666), (380, 70), (2760, 70)], 'exitX=0;exitY=0.1;entryX=0.7;entryY=0;', (-0.2, 0)),  # PC-217·PC-218 A: 담당·검토 관리자, 왼쪽 바깥과 맨 위 통로 (2026-12-04)
    ('PRD_STYLE_DISPLAY_CONTENT_HIST', 'SYS_ADMIN_USER'): ([(2490, 755), (2490, 329)], 'exitX=1;exitY=0.26;entryX=0;entryY=0.15;', (-0.62, 0)),  # PC-201 A: 작성·승인 관리자, 미디어 선 왼쪽 통로 (2026-12-04)
    ('MBR_WISHLIST_ITEM', 'PRD_PRICE_HIST'): ([(1650, 1027), (1650, 500)], 'exitX=1;exitY=0.3;entryX=0;entryY=0.69;', (0, 0)),  # 회원 C-214 A: 찜 당시 가격 이력, 가운데 열을 피해 오른쪽 통로로 (2026-12-02)
}
# 자기 참조 고리: 테이블 → (꺾는 점, 나가고 들어가는 위치)
SELF = {
    'PRD_STYLE': ([(1134, 710), (1202, 710)], 'exitX=0.1;exitY=1;entryX=0.3;entryY=1;'),
    'PRD_BRAND': ([(495, 350), (555, 350)], 'exitX=0.15;exitY=0;entryX=0.35;entryY=0;'),  # PC-222 A 상위 브랜드, PC-228 A 후속 브랜드
    'PRD_CATEGORY': ([(495, 760), (555, 760)], 'exitX=0.15;exitY=1;entryX=0.35;entryY=1;'),  # PC-209 A 상위 경로, PC-214 A 후속 분류
    'PRD_COLOR': ([(495, 948), (555, 948)], 'exitX=0.15;exitY=1;entryX=0.35;entryY=1;'),  # PC-252 A 후속 컬러
    'PRD_PRICE_HIST': ([(1940, 425), (2060, 425)], 'exitX=0.3;exitY=0;entryX=0.7;entryY=0;'),
    'PRD_STYLE_MEDIA': ([(1940, 870), (2060, 870)], 'exitX=0.3;exitY=0;entryX=0.7;entryY=0;'),  # PC-170 A 원천·교체 대상
    'PRD_STYLE_DISPLAY_CONTENT_HIST': ([(1940, 715), (2060, 715)], 'exitX=0.3;exitY=0;entryX=0.7;entryY=0;'),  # PC-200 A 교체한 다음 버전
    'PRD_PRICE_APPLY_END_CHANGE': ([(2640, 740), (2760, 740)], 'exitX=0.3;exitY=1;entryX=0.7;entryY=1;'),  # PC-190 A 재요청의 원래 행
}

def summary_cells():
    cells, nid = [], [0]
    def new(prefix):
        nid[0] += 1; return f'p{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    grp = {n: gi for gi, (g, ns) in enumerate(GROUPS) for n in ns}
    cells.append(f'<mxCell id="ptitle" value="{esc("상품 도메인 (PRD) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="-150" y="0" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → prd/erd_prd.py ({TODAY}) · 상품 테이블 {len(BY)}개, 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보 · 컬럼 없이 테이블과 관계만 표시 · 상자 색 = 테이블 그룹 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽, 까마귀발 없는 선 = 1:1(공유 PK) · 회색 점선 상자 = 다른 도메인')
    cells.append(f'<mxCell id="pnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="-150" y="40" width="2900" height="30" as="geometry"/></mxCell>')
    lx = -150
    for gi, (g, ns) in enumerate(GROUPS):
        fill, stroke = GRP_COLOR[gi % len(GRP_COLOR)].split('|')
        cells.append(f'<mxCell id="{new("l")}" value="{esc(g)}" style="rounded=1;html=1;fontSize=11;fillColor={fill};strokeColor={stroke};" vertex="1" parent="1"><mxGeometry x="{lx}" y="1480" width="150" height="28" as="geometry"/></mxCell>')
        lx += 170
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]
        vid[n] = new('t')
        if n in BY:
            fill, stroke = GRP_COLOR[grp[n] % len(GRP_COLOR)].split('|')
            sub = short_ko(n) + (f'<br><i>{esc(NO_FK[n])}</i>' if n in NO_FK else '')
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n)) if n not in NO_FK else sub}</span>'
            st = f'rounded=1;whiteSpace=wrap;html=1;fillColor={fill};strokeColor={stroke};fontSize={14 if n == "PRD_STYLE" else 12};' + ('strokeWidth=2;' if n == 'PRD_STYLE' else '')
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(ext_note(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    merged = {}
    for ch, col, p, req in RELS:  # 같은 (자식, 부모)라도 필수 여부가 다르면 따로 그린다
        merged.setdefault((ch, p, req), []).append(col)
    pairs = {}
    for ch, p, req in merged: pairs.setdefault((ch, p), []).append(req)
    for (ch, p, req), cols in merged.items():
        if len(pairs[(ch, p)]) > 1: assert (ch, p, req) in ROUTE, ('필수 여부가 다른 FK는 ROUTE에 따로 적는다', ch, p, req)
        end = 'ERmandOne' if req else 'ERzeroToOne'
        st = '' if req else 'dashed=1;'
        pts, lab = '', ''
        r = ROUTE.get((ch, p, req)) or ROUTE.get((ch, p))
        if ch == p:  # 자기 참조
            ps, extra = SELF[ch]
            pts = '<Array as="points">' + ''.join(f'<mxPoint x="{x}" y="{y}"/>' for x, y in ps) + '</Array>'
            st += 'edgeStyle=orthogonalEdgeStyle;' + extra
        elif r:
            ps, extra = r[0], r[1]
            if ps: pts = '<Array as="points">' + ''.join(f'<mxPoint x="{x}" y="{y}"/>' for x, y in ps) + '</Array>'
            st += extra
            if len(r) > 2: lab = f' x="{r[2][0]}" y="{r[2][1]}"'
        elif (p, ch, True) in merged or (p, ch, False) in merged and ch in ('PRD_STYLE', 'PRD_STYLE_COLOR'):  # 스타일이 참조하는 쪽(현재 적용 가격 행)은 휘게
            x1, y1, w1, h1 = POS[ch]; x2, y2, w2, h2 = POS[p]
            cx, cy = (x1 + w1 / 2 + x2 + w2 / 2) / 2, (y1 + h1 / 2 + y2 + h2 / 2) / 2
            pts = f'<Array as="points"><mxPoint x="{cx:.0f}" y="{cy - 70:.0f}"/></Array>'
            st += 'curved=1;'
        start = 'ERzeroToOne' if (ch, p) in ONE else 'ERmany'
        cells.append(f'<mxCell id="{new("e")}" value="{esc(" / ".join(cols))}" style="endArrow={end};startArrow={start};endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;strokeColor=#666666;{st}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pts}</mxGeometry></mxCell>')
    return cells
