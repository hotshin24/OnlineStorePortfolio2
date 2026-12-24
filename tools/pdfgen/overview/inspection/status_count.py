"""종합점검 현황 PDF 3개(대용량 DB, 시즌별 SKU, 쇼핑몰 전시)와 로그인 회원 목록의 숫자를 한 번에 센다. 읽기만 한다 (4번 세션, 2026-12-25)
python3 status_count.py <컨테이너> <결과.md>   비밀번호는 환경 변수 STATUS_DB_USER, STATUS_DB_PASSWORD
python3 status_count.py --test                            DB 없이 테이블·칸 이름을 지금 DDL과 대조
조회의 뜻은 status_queries.txt(12-21 원문)와 같고 이름만 지금 것이다. 재고는 perf5-work의 부하 시험용 재고를 뺀 값도 함께 적는다.
전시(카드·가격·품절)는 고객 상품 API로 모으는 것이 원문이라 여기서는 노출되는 스타일의 수만 센다. 화면의 수와 다르면 화면 쪽을 쓴다"""
import glob, os, re, subprocess, sys, time
H = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(H, '../../../..')
CAT = 'JOIN PRD_CATEGORY c ON c.CATEGORY_ID = st.CATEGORY_ID JOIN PRD_CATEGORY c1 ON c1.CATEGORY_LEVEL_VAL = 1 AND c1.LARGE_CATEGORY_CD = c.LARGE_CATEGORY_CD'
SKU = f"FROM PRD_SEASON se JOIN PRD_STYLE st ON st.SEASON_ID = se.SEASON_ID {CAT} LEFT JOIN PRD_STYLE_COLOR sc ON sc.STYLE_ID = st.STYLE_ID LEFT JOIN PRD_SKU k ON k.STYLE_COLOR_ID = sc.STYLE_COLOR_ID WHERE se.SEASON_CD IN ('26SS', '26FW', '27SS')"
N = "COUNT(DISTINCT st.STYLE_ID) AS 스타일, COUNT(DISTINCT sc.STYLE_COLOR_ID) AS 컬러, COUNT(k.SKU_ID) AS SKU, SUM(st.SALE_STATUS_CD = 'ON_SALE' AND k.SKU_ID IS NOT NULL) AS 판매중SKU"
ADDED = 'IF(i.NORMAL_QTY >= 1000000, 1000000, 0)'   # 부하 시험이 200줄에 더한 재고 (로컬DB_사용법 9장)
Q = [
 ('DB: 시즌별 스타일', "SELECT se.SEASON_CD, se.SEASON_NM, se.SEASON_STATUS_CD, COUNT(st.STYLE_ID) AS 스타일, SUM(st.SALE_STATUS_CD = 'ON_SALE') AS 판매중, SUM(st.SALE_STATUS_CD = 'DISCONTINUED') AS 단종, SUM(st.SALE_STATUS_CD = 'SUSPENDED') AS 판매중지 FROM PRD_SEASON se LEFT JOIN PRD_STYLE st ON st.SEASON_ID = se.SEASON_ID GROUP BY se.SEASON_ID, se.SEASON_CD, se.SEASON_NM, se.SEASON_STATUS_CD ORDER BY se.SEASON_ID"),
 ('DB: 상품 개수', 'SELECT (SELECT COUNT(*) FROM PRD_STYLE) AS 스타일, (SELECT COUNT(*) FROM PRD_STYLE_COLOR) AS 컬러, (SELECT COUNT(*) FROM PRD_SKU) AS SKU, (SELECT COUNT(*) FROM PRD_STYLE_MEDIA) AS 사진, (SELECT COUNT(*) FROM PRD_BRAND) AS 브랜드, (SELECT COUNT(*) FROM PRD_CATEGORY) AS 관리분류'),
 ('DB: 회원 상태', 'SELECT MEMBER_STATUS_CD, COUNT(*) AS n FROM MBR_MEMBER GROUP BY 1'), ('DB: 가입 연도', 'SELECT YEAR(JOINED_AT) AS y, COUNT(*) AS n FROM MBR_MEMBER GROUP BY 1 ORDER BY 1'),
 ('DB: 주문 연도', "SELECT YEAR(ORDERED_AT) AS y, COUNT(*) AS 주문, SUM(PAYMENT_AMT) AS 결제액, ROUND(AVG(PAYMENT_AMT)) AS 평균, SUM(GUEST_ORDER_YN = 'Y') AS 비회원 FROM ORD_ORDER GROUP BY 1 ORDER BY 1"),
 ('DB: 주문 상태', 'SELECT ORDER_STATUS_CD, COUNT(*) AS n FROM ORD_ORDER GROUP BY 1 ORDER BY 2 DESC'), ('DB: 주문 기간', 'SELECT MIN(ORDERED_AT) AS 처음, MAX(ORDERED_AT) AS 끝 FROM ORD_ORDER'),
 ('DB: 순매출 (억)', 'SELECT YEAR(SALES_DT) AS y, ROUND(SUM(NET_SALES_AMT) / 1e8) AS 억 FROM SYS_STAT_DAILY_SALES GROUP BY 1 ORDER BY 1'),
 *((f'DB: {n} 행', f'SELECT COUNT(*) AS n FROM {t}') for n, t in (('주문 상품', 'ORD_ORDER_ITEM'), ('결제', 'PAY_PAYMENT'), ('환불 요청', 'PAY_REFUND_REQUEST'), ('출고', 'DLV_SHIPMENT'), ('운송장', 'DLV_SHIPMENT_WAYBILL'), ('현재고', 'INV_STOCK'), ('재고 원장', 'INV_STOCK_LEDGER'))),
 ('DB: 크기 (행은 통계 추정)', "SELECT ROUND(SUM(data_length + index_length) / 1024 / 1024 / 1024, 1) AS GB, SUM(table_rows) AS 행, COUNT(*) AS 테이블 FROM information_schema.tables WHERE table_schema = DATABASE()"),
 ('SKU: 시즌', f'SELECT se.SEASON_CD, se.SEASON_STATUS_CD, {N} {SKU} GROUP BY 1, 2'), ('SKU: 대분류', f'SELECT se.SEASON_CD, c1.CATEGORY_NM, {N} {SKU} GROUP BY 1, 2 ORDER BY 1, SKU DESC'),
 ('SKU: 성별', f'SELECT se.SEASON_CD, st.TARGET_GENDER_CD, {N} {SKU} GROUP BY 1, 2'), ('SKU: 사이즈', f'SELECT se.SEASON_CD, k.SIZE_CD, COUNT(*) AS n {SKU} AND k.SKU_ID IS NOT NULL GROUP BY 1, 2 ORDER BY 1, 3 DESC'),
 ('SKU: 재고 (부하 시험이 더한 재고를 뺌)', f"WITH s AS (SELECT se.SEASON_CD AS season, st.SALE_STATUS_CD AS state, k.SKU_ID, SUM(i.NORMAL_QTY - {ADDED}) AS normal, SUM(i.NORMAL_QTY - {ADDED} - i.RESERVED_QTY - i.ALLOCATED_QTY) AS sellable, SUM({ADDED} > 0) AS added FROM PRD_SEASON se JOIN PRD_STYLE st ON st.SEASON_ID = se.SEASON_ID JOIN PRD_STYLE_COLOR sc ON sc.STYLE_ID = st.STYLE_ID JOIN PRD_SKU k ON k.STYLE_COLOR_ID = sc.STYLE_COLOR_ID LEFT JOIN INV_STOCK i ON i.SKU_ID = k.SKU_ID WHERE se.SEASON_CD IN ('26SS', '26FW', '27SS') GROUP BY 1, 2, 3) SELECT season, state, COUNT(*) AS SKU, SUM(normal) AS 정상, SUM(sellable) AS 판매가능, SUM(sellable <= 0) AS 품절, SUM(sellable BETWEEN 1 AND 5) AS 남은1_5, SUM(added) AS 뺀줄 FROM s GROUP BY 1, 2"),
 ('SHOP: 판매 중 스타일 (화면이 아니라 DB의 수)', f"SELECT se.SEASON_CD, st.TARGET_GENDER_CD, COUNT(*) AS n FROM PRD_STYLE st JOIN PRD_SEASON se ON se.SEASON_ID = st.SEASON_ID WHERE st.SALE_STATUS_CD = 'ON_SALE' AND st.FIRST_DISPLAYED_AT IS NOT NULL GROUP BY 1, 2"),
 ('SHOP: 대분류', f"SELECT c1.CATEGORY_NM, COUNT(*) AS n FROM PRD_STYLE st {CAT} WHERE st.SALE_STATUS_CD = 'ON_SALE' AND st.FIRST_DISPLAYED_AT IS NOT NULL GROUP BY 1 ORDER BY 2 DESC"),
 ('회원: 이메일로 로그인할 수 있는 회원', "SELECT COUNT(*) AS n, SUM(m.MEMBER_STATUS_CD = 'NORMAL') AS 정상, SUM(a.LOGIN_LOCKED_AT IS NOT NULL) AS 잠김 FROM MBR_LOGIN_ACCOUNT a JOIN MBR_MEMBER m ON m.MEMBER_ID = a.MEMBER_ID WHERE a.PASSWORD_HASH IS NOT NULL"),
]
def run(box, q):
    env = dict(os.environ, MYSQL_PWD=os.environ['STATUS_DB_PASSWORD'])   # 비밀번호가 명령줄에 남지 않게
    r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD', box, 'mysql', '-u' + os.environ['STATUS_DB_USER'], '-B', '--default-character-set=utf8mb4', '--init-command=SET SESSION transaction_read_only=1', 'shop'], input=q + ';', capture_output=True, text=True, env=env)
    return ([l.split('\t') for l in r.stdout.splitlines()], None) if r.returncode == 0 else ([], r.stderr.strip()[-200:])
def test():
    ddl = ''.join(open(f, encoding='utf-8').read() for f in sorted(glob.glob(ROOT + '/db/migration/V*.sql'))); T = {m[1]: set(re.findall(r'^  ([A-Z][A-Z0-9_]+) ', m[2], re.M)) for m in re.finditer(r'CREATE TABLE ([A-Z0-9_]+) \((.*?)^\) ', ddl, re.M | re.S)}; bad = []
    for n, q in Q:
        body = re.sub(r"'[^']*'", "''", q); al = {a: t for t, a in re.findall(r'(?:FROM|JOIN) ([A-Z]+_[A-Z_]+) (\w+)', body)}; used = set(re.findall(r'(?:FROM|JOIN) ([A-Z]+_[A-Z_]+)', body))
        bad += [f'{n}: 테이블 {t}' for t in used if t not in T] + [f'{n}: {a}.{c}' for a, c in re.findall(r'\b([a-z]\w*)\.([A-Z][A-Z0-9_]+)', body) if a in al and c not in T.get(al[a], ())]
        bad += [f'{n}: 칸 {c}' for c in re.findall(r'(?<![.\w])([A-Z]+_[A-Z_]+)\b', body) if c not in used and not any(c in T.get(t, ()) for t in used) and c not in ('DATABASE',)]
    print('이름 문제', bad or '없음', '조회', len(Q)); return 1 if bad else 0
if __name__ == '__main__':
    if sys.argv[1] == '--test': sys.exit(test())
    box, out = sys.argv[1:3]; o = [f'# 현황 문서의 수: {box}, {time.strftime("%Y-%m-%d %H:%M")}', '']; bad = 0
    for n, q in Q:
        t = time.time(); L, e = run(box, q); bad += e is not None; o += [f'## {n} ({time.time() - t:.1f}초)', '', *(['실패 ' + e] if e else ['| ' + ' | '.join(x) + ' |' for x in ([L[0], ['---'] * len(L[0]), *L[1:]] if L else [])]), '']
        print('실패' if e else '됨', n, e or '')
    open(out, 'w', encoding='utf-8').write('\n'.join(o)); sys.exit(1 if bad else 0)
