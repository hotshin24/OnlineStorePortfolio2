# 백엔드 구현 목록 엑셀 (구현 결정 IM-11 A). DB 제약이 아닌 정의서 행을 도메인별로 모아 4단계(도메인 백엔드)·5단계(배치)의 할 일 목록으로 쓴다.
# 출처: 대응 파일 ddl/sql_<접두어>.py의 APP(앱 검사)·BATCH(매일 검증)·NOTE(설명, 해석) 값, 생성기가 직접 붙인 APP 주석(IM-15 A 조회식),
#       FK 제약을 만들지 않는 참조(부모가 1차 밖 1차-6 A, SYS 설계 뒤 IM-8 A).
# 같은 문장이 APP와 BATCH 둘 다면 한 행에 두 칸을 표시한다. 구현 상태·테스트 칸은 비워 두고 구현 때 채운다.
# 사용: python3 tools/pdfgen/ddl/impl_list.py <출력.xlsx>
import os, sys, tempfile
from collections import Counter, OrderedDict
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.append(os.path.join(os.path.dirname(HERE), 'testdata'))  # 엑셀 작성 함수용, ddl/gen.py와 이름이 겹쳐 뒤에 둔다
from gen import Gen, clean
from model import DOMAINS
DOMAINS = DOMAINS + [('CLM', 'clm')]  # 주문 V9에 이어 붙는 클레임 (차수-20, model.EXTRA)
DOMAINS = DOMAINS + [('AI', 'aidb')]  # V28로 따로 둔 AI 실행 기록 (AI-81 A, model.TAIL)
import importlib.util
_spec = importlib.util.spec_from_file_location('td_gen', os.path.join(os.path.dirname(HERE), 'testdata', 'gen.py'))
TD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(TD)

DOM_KO = {'CMM': '공통코드', 'ADM': '관리자', 'BAT': '배치', 'SYS': '시스템', 'WMS': '창고', 'MBR': '회원', 'PRD': '상품', 'INV': '재고', 'ORD': '주문', 'PAY': '결제', 'DLV': '배송', 'CLM': '클레임', 'AI': 'AI'}
# 표에 보이는 접두어 (도메인 통합 DG-4 A 뒤 테이블 접두어, 대응 파일 키 CMM·ADM·WMS는 그대로)
PFX = {'CMM': 'SYS', 'ADM': 'SYS', 'BAT': 'SYS', 'WMS': 'SCM', 'AI': 'SYS'}
KO = {('ROWS', 'ck'): 'CHECK 행', ('ROWS', 'ix'): '인덱스·제약 행', 'COL': '컬럼 제약 칸', 'GEN': '생성 컬럼 식'}


def where(sect, k):
    return KO[(sect, k[1])] if sect == 'ROWS' else f'{KO[sect]} ({k[1]})'


def main(out):
    g = Gen()
    with tempfile.TemporaryDirectory() as d: g.run(d)
    items = {pre: OrderedDict() for pre, _ in DOMAINS}  # (테이블, 내용) → dict
    for pre, _ in DOMAINS:
        side, need = g.side[pre], g.need[pre]
        tables = [t['t'] for p, _, _, ts in g.doms for t in ts if (t['dom'] if t['dom'] == 'CLM' else p) == pre]
        for tn in tables:
            for sect in ('ROWS', 'COL', 'GEN'):
                for k, text in need[sect].items():
                    if k[0] != tn: continue
                    for x in side[sect].get(k) or []:
                        if x[0] not in ('APP', 'BATCH', 'NOTE'): continue
                        r = items[pre].setdefault((tn, clean(x[1])), dict(tn=tn, txt=clean(x[1]), kinds=set(), src=clean(text), where=where(sect, k),
                                                                         key=k[2] if sect == 'ROWS' else k[1]))
                        r['kinds'].add(x[0])
    # 생성기가 직접 붙인 주석 (대응 파일에 없는 것, IM-15 A)
    for pre, tn, kind, txt in g.nodb:
        k = (tn, clean(txt))
        if k not in items[pre]:
            items[pre][k] = dict(tn=tn, txt=clean(txt), kinds={kind}, src='(생성기가 붙임: 함수 인덱스 시각 컬럼, IM-15 A)', where='인덱스·제약 행', key='')
    # 목차
    lab = lambda s: '앱 검사 + 매일 검증' if s >= {'APP', 'BATCH'} else '앱 검사' if 'APP' in s else '매일 검증' if 'BATCH' in s else '설명 (해석)'
    toc_head = ['도메인', '항목', '앱 검사 + 매일 검증', '앱 검사만', '매일 검증만', '설명 (해석)', 'FK 제약 없는 참조']
    fkless = [(tn, f, why) for lst, why in ((g.p2fk, '부모가 1차 밖 (2차·미설계 도메인), FK 제약은 그 차수에 (1차-6 A)'), (g.later, 'SYS 설계 뒤 별도 Flyway 파일 (IM-8 A)')) for tn, f in lst]
    fk_by = Counter(g.tables[tn]['dom'] for tn, _, _ in fkless)
    toc = [[('백엔드 구현 목록 (구현 결정 IM-11 A)', 9)], [('', 0)],
           [('DB 제약으로 만들지 않은 정의서 규칙을 모은 목록이다. 앱 검사는 저장 트랜잭션에서 애플리케이션이 막는 것(4단계 도메인 백엔드), 매일 검증은 매일 검증 배치가 어긋난 행을 찾는 것(5단계 배치), '
             '둘 다 표시된 행은 두 곳 모두 구현한다. 설명 (해석)은 정의서 문장을 SQL로 옮기며 해석한 내용이라 구현 때 같은 뜻인지 확인한다. '
             'FK 제약 없는 참조는 DB가 부모 존재를 막지 않으므로 저장 때 앱이 확인한다. 구현 상태·테스트 칸은 구현 때 채운다. '
             '생성기 출력이라 다시 만들면 상태 칸이 비워지니, 채운 판은 따로 보관한다: python3 tools/pdfgen/ddl/impl_list.py <출력.xlsx>', 11)],
           [('', 0)], [(h, 1) for h in toc_head]]
    sheets_dom = []
    for pre, _ in DOMAINS:
        rs = list(items[pre].values())
        c = Counter(lab(r['kinds']) for r in rs)
        toc.append([(DOM_KO[pre] + f' ({PFX.get(pre, pre)})', 5), (len(rs), 6), (c.get('앱 검사 + 매일 검증', 0), 6), (c.get('앱 검사', 0), 6), (c.get('매일 검증', 0), 6),
                    (c.get('설명 (해석)', 0), 6), (fk_by.get(pre, 0), 6)])
        if rs: sheets_dom.append((pre, rs))
    toc.append([('합계', 3)] + [(sum(r[i][0] for r in toc[5:]), 6) for i in range(1, len(toc_head))])
    sheets = [('목차', TD.sheet_xml(toc, [16, 8, 16, 10, 12, 12, 16]))]
    cols = ['번호', '테이블', '구현 위치', '앱 검사', '매일 검증', '할 일 (SQL 주석 문장)', '근거 정의서 문장', '정의서 위치', '대응 키', '구현 상태', '테스트']
    for pre, rs in sheets_dom:
        grid = [[(c, 1) for c in cols]]
        for i, r in enumerate(rs, 1):
            k = r['kinds']
            grid.append([(i, 5), (r['tn'], 11), (lab(k), 11), ('Y' if 'APP' in k else '', 5), ('Y' if 'BATCH' in k else '', 5),
                         (r['txt'], 11), (r['src'], 11), (r['where'], 11), (r['key'], 7), ('', 5), ('', 5)])
        sheets.append((f'{DOM_KO[pre]} {PFX.get(pre, pre)}', TD.sheet_xml(grid, [6, 28, 16, 8, 8, 70, 70, 20, 12, 12, 12], freeze=2)))
    grid = [[(c, 1) for c in ('번호', '도메인', '테이블', '컬럼', '가리키는 테이블', 'FK 이름 (만들지 않음)', '이유', '구현 상태')]]
    for i, (tn, f, why) in enumerate(fkless, 1):
        grid.append([(i, 5), (DOM_KO[g.tables[tn]['dom']], 11), (tn, 11), (f[1], 11), (f[2], 11), (f[0], 11), (why, 11), ('', 5)])
    sheets.append(('FK 제약 없는 참조', TD.sheet_xml(grid, [6, 10, 30, 34, 30, 50, 50, 12], freeze=2)))
    TD.write_xlsx(out, sheets)
    print('시트', len(sheets), '항목', sum(len(items[p]) for p, _ in DOMAINS), 'FK 없는 참조', len(fkless), '→', out)
    print(' ', [r[:2] for r in [[x[0] for x in row] for row in toc[5:]]])


if __name__ == '__main__':
    main(sys.argv[1])
