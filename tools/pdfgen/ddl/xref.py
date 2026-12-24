# 정의서 ↔ SQL 대조표 엑셀 (구현 결정 IM-10 A). ddl/gen.py를 그대로 돌려 정의서 문장마다 대응 파일의 분류와 실제 생성된 SQL을 나란히 둔다.
# 시트: 목차(도메인별 분류 수) → 도메인별 시트(정의서 CHECK·인덱스 행, 정형이 아닌 컬럼 제약 칸, 생성 컬럼 식) → 컬럼 칸 자동 생성(대응 파일 없이 만든 제약).
# 생성 SQL 칸은 대응 파일 값이 아니라 V 파일에 실제로 나온 문장이다(IM-15 A의 + INTERVAL 0 SECOND 감싸기도 그대로 보인다).
# 사용: python3 tools/pdfgen/ddl/xref.py <출력.xlsx>
import os, re, sys, tempfile
from collections import Counter, defaultdict
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.append(os.path.join(os.path.dirname(HERE), 'testdata'))  # 엑셀 작성 함수용, ddl/gen.py와 이름이 겹쳐 뒤에 둔다
import gen as G
from gen import Gen, clean
from model import DOMAINS
DOMAINS = DOMAINS + [('CLM', 'clm')]  # 주문 V9에 이어 붙는 클레임 (차수-20, model.EXTRA)
DOMAINS = DOMAINS + [('AI', 'aidb')]  # V28로 따로 둔 AI 실행 기록 (AI-81 A, model.TAIL)
import importlib.util
_spec = importlib.util.spec_from_file_location('td_gen', os.path.join(os.path.dirname(HERE), 'testdata', 'gen.py'))
TD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(TD)  # 엑셀 작성 함수(write_xlsx, sheet_xml)만 쓴다

DOM_KO = {'CMM': '공통코드', 'ADM': '관리자', 'BAT': '배치', 'SYS': '시스템', 'WMS': '창고', 'MBR': '회원', 'PRD': '상품', 'INV': '재고', 'ORD': '주문', 'PAY': '결제', 'DLV': '배송', 'CLM': '클레임', 'AI': 'AI'}
# 표에 보이는 접두어 (도메인 통합 DG-4 A 뒤 테이블 접두어, 대응 파일 키 CMM·ADM·WMS는 그대로)
PFX = {'CMM': 'SYS', 'ADM': 'SYS', 'BAT': 'SYS', 'WMS': 'SCM', 'AI': 'SYS'}
SECT_KO = {('ROWS', 'ck'): 'CHECK 행', ('ROWS', 'ix'): '인덱스·제약 행', ('COL', None): '컬럼 제약 칸', ('GEN', None): '생성 컬럼 식'}
KIND_KO = {'CK': 'DB CHECK', 'UK': 'DB UK', 'IX': 'DB 인덱스', 'FK': 'DB FK', 'APP': '앱 검사', 'BATCH': '매일 검증',
           'NOTE': '설명 (해석)', 'AUTO': '다른 칸에서 생성', None: '미대응', 'GEN': 'DB 생성 컬럼'}
ORDER = ['DB CHECK', 'DB UK', 'DB 인덱스', 'DB FK', 'DB 생성 컬럼', '앱 검사', '매일 검증', '설명 (해석)', '다른 칸에서 생성', '미대응']


def parse_sql(files):
    """이름 → (테이블, 종류, SQL 한 줄). CREATE TABLE 안의 CONSTRAINT·KEY 줄, 생성 컬럼 줄, ALTER TABLE FK 줄."""
    defs, gens = {}, {}
    for _, s in files:
        tn = None
        for ln in s.split('\n'):
            m = re.match(r'CREATE TABLE (\w+) \(', ln)
            if m: tn = m.group(1); continue
            m = re.match(r'\s+CONSTRAINT (\w+) CHECK (.*?),?$', ln)
            if m: defs[m.group(1)] = (tn, 'CK', f'CHECK {m.group(2)}'); continue
            m = re.match(r'\s+(UNIQUE KEY|KEY) (\w+) (.*?),?$', ln)
            if m: defs[m.group(2)] = (tn, 'UK' if m.group(1) == 'UNIQUE KEY' else 'IX', f'{m.group(1)} {m.group(3)}'); continue
            m = re.match(r'\s+(\w+) .*?(GENERATED ALWAYS AS \(.*\) (?:STORED|VIRTUAL))', ln)
            if m and tn: gens[(tn, m.group(1))] = m.group(2); continue
            m = re.match(r'(?:-- )?ALTER TABLE (\w+) ADD CONSTRAINT (\w+) (FOREIGN KEY .*);', ln)
            if m: defs[m.group(2)] = (m.group(1), 'FK', m.group(3))
    return defs, gens


def main(out):
    g = Gen()
    with tempfile.TemporaryDirectory() as d:
        files, counts = g.run(d)
    defs, gens = parse_sql(files)
    later = {f[0] for _, f in g.later}; p2fk = {f[0] for _, f in g.p2fk}  # 만들지 않은 FK 이름
    used = set()
    sheets, summary = [], []
    rows_by_dom = {}
    for pre, _ in DOMAINS:
        side, need = g.side[pre], g.need[pre]
        grid, cnt = [], Counter()
        no = 0
        tables = [t['t'] for p, _, _, ts in g.doms for t in ts if (t['dom'] if t['dom'] == 'CLM' else p) == pre]
        for tn in tables:
            items = []
            for sect in ('ROWS', 'COL', 'GEN'):
                for k, text in need[sect].items():
                    if k[0] != tn: continue
                    if sect == 'ROWS': where = SECT_KO[('ROWS', k[1])]; key = k[2]
                    elif sect == 'COL': where = f'{SECT_KO[("COL", None)]} ({k[1]}: {k[2]})'; key = k[1]
                    else: where = f'{SECT_KO[("GEN", None)]} ({k[1]})'; key = k[1]
                    items.append((where, clean(text), side[sect].get(k), sect, k, key))
            for where, text, v, sect, k, key in items:
                no += 1
                if sect == 'GEN':
                    sql = gens.get((tn, k[1]), '')
                    vals = [('GEN', k[1], sql)] if v is not None else [(None, '', '')]
                elif v is None: vals = [(None, '', '')]
                else:
                    vals = []
                    for x in v:
                        if x[0] in ('CK', 'UK', 'IX', 'FK'):
                            dd = defs.get(x[1]); used.add(x[1])
                            if dd: sq = dd[2]
                            elif x[1] in later: sq = f'(FK 제약은 SYS 설계 뒤 별도 파일, IM-8 A) → {x[3]}'
                            elif x[1] in p2fk: sq = f'(FK 제약 없음: 부모 {x[3]}이 1차 밖, 1차-6 A, V10 주석 목록)'
                            else: sq = '(생성 SQL에 없음: 같은 이름·같은 컬럼이 이미 있음)'
                            vals.append((x[0], x[1], sq))
                        else: vals.append((x[0], '', clean(x[1])))
                for j, (kind, name, sql) in enumerate(vals):
                    lab = KIND_KO[kind]; cnt[lab] += 1
                    grid.append([(no if j == 0 else '', 5), (tn if j == 0 else '', 11), (where if j == 0 else '', 11),
                                 (text if j == 0 else '', 11), (lab, 10 if kind is None else (5 if kind in ('CK', 'UK', 'IX', 'FK', 'GEN') else 11)),
                                 (name, 11), (sql, 11), (key if j == 0 else '', 7)])
        rows_by_dom[pre] = (grid, cnt, len(tables))
    # 컬럼 칸 자동 생성: 대응 파일 값에 없는 이름
    auto, acnt = [], Counter()
    for name, (tn, kind, sql) in sorted(defs.items(), key=lambda x: (g.order.get(x[1][0], 0), x[0])):
        if name in used: continue
        pre = g.tables[tn]['dom']
        acnt[(pre, kind)] += 1
        auto.append([(DOM_KO[pre], 11), (tn, 11), ({'CK': 'CHECK', 'UK': 'UK', 'IX': '인덱스', 'FK': 'FK'}[kind], 11), (name, 11), (sql, 11)])
    # 목차
    head = ['도메인', '1차 테이블', '정의서 문장'] + ORDER + ['컬럼 칸 자동 CHECK', '자동 UK·인덱스', '자동 FK']
    toc = [[('정의서 ↔ SQL 대조표 (구현 결정 IM-10 A)', 9)], [('', 0)],
           [('정의서 CHECK·인덱스 행과 정형이 아닌 컬럼 제약 칸·생성 컬럼 식마다 대응 파일 tools/pdfgen/ddl/sql_<접두어>.py의 분류와 V 파일에 실제로 나온 SQL을 나란히 둔다. '
             '한 문장이 여러 SQL로 나뉘면 행이 여러 개다. 앱 검사·매일 검증은 SQL 주석 -- [APP]·-- [BATCH]이고 백엔드 구현 목록으로 옮긴다(IM-11 A). '
             '"설명 (해석)"은 정의서 문장을 SQL로 옮기며 해석한 내용이다. 값 목록·Y/N·범위 CHECK, 단순 FK, 단일 컬럼 UK·IX처럼 컬럼 칸에서 바로 만든 제약은 마지막 시트에 있다. '
             '생성기 출력이라 손으로 고치지 않는다: python3 tools/pdfgen/ddl/xref.py <출력.xlsx>', 11)], [('', 0)],
           [(h, 1) for h in head]]
    for pre, _ in DOMAINS:
        grid, cnt, nt = rows_by_dom[pre]
        nsent = sum(1 for r in grid if r[0][0] != '')
        toc.append([(DOM_KO[pre] + f' ({PFX.get(pre, pre)})', 5), (nt, 6), (nsent, 6)] + [(cnt.get(o, 0), 6) for o in ORDER]
                   + [(acnt.get((pre, 'CK'), 0), 6), (acnt.get((pre, 'UK'), 0) + acnt.get((pre, 'IX'), 0), 6), (acnt.get((pre, 'FK'), 0), 6)])
    toc.append([('합계', 3)] + [(sum(r[i][0] for r in toc[5:] if isinstance(r[i][0], int)), 6) for i in range(1, len(head))])
    sheets.append(('목차', TD.sheet_xml(toc, [16, 10, 10] + [10] * (len(head) - 3))))
    cols = ['번호', '테이블', '정의서 위치', '정의서 문장', '분류', '생성 이름', '생성 SQL (V 파일) · 주석 문장', '대응 키']
    for pre, _ in DOMAINS:
        grid, _, _ = rows_by_dom[pre]
        sheets.append((f'{DOM_KO[pre]} {PFX.get(pre, pre)}', TD.sheet_xml([[(c, 1) for c in cols]] + grid, [6, 26, 22, 70, 13, 40, 80, 12], freeze=2)))
    sheets.append(('컬럼 칸 자동 생성', TD.sheet_xml([[(c, 1) for c in ('도메인', '테이블', '종류', '생성 이름', '생성 SQL (V 파일)')]] + auto, [10, 30, 8, 50, 100], freeze=2)))
    TD.write_xlsx(out, sheets)
    print('시트', len(sheets), '대조 행', sum(len(rows_by_dom[p][0]) for p, _ in DOMAINS), '자동', len(auto), '→', out)
    for pre, _ in DOMAINS: print(' ', pre, dict(rows_by_dom[pre][1]))


if __name__ == '__main__':
    main(sys.argv[1])
