"""주문 대량 생성 (대용량 DB, 2026-12-20). 반달 단위 묶음, 묶음마다 상품 후보·회원·상태별 템플릿 복제."""
import calendar, datetime as D, json, os, sys
from db import q
import clone, orders, mkp

YEAR_REV = {2024: 300_000_000_000, 2025: 375_000_000_000, 2026: 468_800_000_000}
MONTH_W = [0.07, 0.06, 0.08, 0.08, 0.08, 0.07, 0.07, 0.06, 0.08, 0.10, 0.13, 0.12]
END = D.date(2026, 12, 20)          # 이날 전까지 (12-19까지 주문)
MEMBER_BASE = 14                   # 대량 회원 MEMBER_ID = 14 + gn
STATE = os.path.join(os.path.dirname(__file__), 'gen_state.json')


def month_target(y, m):
    w = MONTH_W[m - 1]
    if y == 2026:
        ws = sum(MONTH_W[:11]) + MONTH_W[11] * 19 / 31
        return YEAR_REV[y] * (w * (19 / 31 if m == 12 else 1)) / ws
    return YEAR_REV[y] * w


def batches():
    out = []
    for y in (2024, 2025, 2026):
        for m in range(1, 13):
            dim = calendar.monthrange(y, m)[1]
            cuts = [1, 16, dim + 1]
            if (y, m) == (2026, 12): cuts = [1, 9, 17, 19, 20]
            for a, b in zip(cuts, cuts[1:]):
                s, e = D.date(y, m, a), D.date(y, m, 1) + D.timedelta(days=b - 1)
                if s >= END: continue
                e = min(e, END)
                days_m = 19 if (y, m) == (2026, 12) else dim
                out.append((s, e, month_target(y, m) * (e - s).days / days_m))
    return out


def mix(s):
    """(템플릿 주문 ID, 비율, 매출에 드는가)"""
    if s < D.date(2026, 12, 9): return [(24, 0.88, True), (4, 0.05, False), (14, 0.07, False)]
    if s < D.date(2026, 12, 17): return [(3, 0.95, True), (4, 0.05, False)]
    if s < D.date(2026, 12, 19): return [(40, 0.95, True), (4, 0.05, False)]
    return [(37, 0.95, True), (4, 0.05, False)]


def pool(s, e):
    """그 반달에 팔 수 있는 SKU 후보 (시즌 가중치만큼 줄을 늘림)"""
    q(f"""DROP TABLE IF EXISTS scl_pool;
CREATE TABLE scl_pool ENGINE=InnoDB AS
SELECT k.SKU_ID, s.STYLE_ID, s.STYLE_NO, s.STYLE_NM, sc.COLOR_DISPLAY_NM color_nm, k.SIZE_CD size_nm, h.SALE_PRICE_AMT price, h.PRICE_HIST_ID,
  st.STOCK_ID, dh.DISPLAY_CONTENT_HIST_ID,
  (SELECT m.MEDIA_URL FROM PRD_STYLE_MEDIA m WHERE m.STYLE_COLOR_ID = sc.STYLE_COLOR_ID AND m.MEDIA_TYPE_CD = 'THUMBNAIL' AND m.DELETED_AT IS NULL ORDER BY m.STYLE_MEDIA_ID LIMIT 1) image_url,
  se.SEASON_START_DT launch
FROM PRD_SKU k JOIN PRD_STYLE_COLOR sc ON sc.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = sc.STYLE_ID JOIN PRD_SEASON se ON se.SEASON_ID = s.SEASON_ID
JOIN PRD_PRICE_HIST h ON h.PRICE_HIST_ID = sc.CURRENT_PRICE_HIST_ID
JOIN INV_STOCK st ON st.SKU_ID = k.SKU_ID AND st.WAREHOUSE_ID = 1
JOIN PRD_DISPLAY_CONTENT_HIST dh ON dh.STYLE_ID = s.STYLE_ID AND dh.DISPLAY_CONTENT_TYPE_CD = 'ITEM_NOTICE' AND dh.STYLE_COLOR_ID IS NULL AND dh.SKU_ID IS NULL
  AND dh.DISPLAY_START_AT <= '{s}' AND (dh.DISPLAY_END_AT IS NULL OR dh.DISPLAY_END_AT > '{e}')
WHERE s.STYLE_COMPOSITION_TYPE_CD = 'SINGLE' AND s.SALE_STATUS_CD = 'ON_SALE' AND k.SALE_STATUS_CD = 'ON_SALE' AND COALESCE(k.EXTRA_PRICE_AMT, 0) = 0
  AND s.FIRST_DISPLAYED_AT <= '{s}' AND sc.FIRST_DISPLAYED_AT <= '{s}'
  AND h.APPLY_START_AT <= '{s}' AND (h.APPLY_END_AT IS NULL OR h.APPLY_END_AT > '{e}');""", owner=True)
    seasons = [r['launch'] for r in q("SELECT DISTINCT launch FROM scl_pool ORDER BY launch DESC")]
    w = {d: (3 if i == 0 else 2 if i == 1 else 1) for i, d in enumerate(seasons)}
    case = ' '.join(f"WHEN '{d}' THEN {v}" for d, v in w.items())
    q(f"""DROP TABLE IF EXISTS scl_sku_n;
CREATE TABLE scl_sku_n ENGINE=InnoDB AS SELECT ROW_NUMBER() OVER (ORDER BY x.SKU_ID, r.i) - 1 rn, x.*
FROM scl_pool x JOIN scl_num r ON r.i < CASE x.launch {case} END;
ALTER TABLE scl_sku_n ADD PRIMARY KEY (rn);""", owner=True)
    r = q("SELECT COUNT(*) n, AVG(price) a FROM scl_sku_n")[0]
    return int(r['n']), float(r['a'])


def run(only=None):
    st = json.load(open(STATE)) if os.path.exists(STATE) else {'done': [], 'no': 0}
    for s, e, target in batches():
        key = str(s)
        if key in st['done'] or (only and key not in only): continue
        npool, avg = pool(s, e)
        mx = mix(s)
        rev_share = sum(f for _, f, r in mx if r)
        N = round(target / (avg * rev_share))
        members = int(q(f"SELECT COUNT(*) n FROM scl_mem WHERE joined_at < '{s}'")[0]['n'])
        secs = (e - s).days * 86400
        acc = 0
        for i, (tpl, frac, _r) in enumerate(mx):
            n_t = round(N * frac) if i < len(mx) - 1 else N - acc
            base = st['no'] + acc
            q(f"""DROP TABLE IF EXISTS scl_src;
CREATE TABLE scl_src ENGINE=InnoDB AS
SELECT i n, TIMESTAMP('{s}') + INTERVAL FLOOR((i + (CRC32(CONCAT('f', i + {base})) % 1000) / 1000) * {secs} / {n_t}) SECOND ordered_at,
  {MEMBER_BASE} + CRC32(CONCAT('m', i + {base})) % {members} MEMBER_ID, CRC32(CONCAT('k', i + {base})) % {npool} sku_rn
FROM scl_num WHERE i < {n_t};
ALTER TABLE scl_src ADD PRIMARY KEY (n);""", owner=True)
            mkp.make(tpl, start_no=base)
            g, steps = orders.build(tpl)
            clone.run(steps, 'scl_p', g)
            acc += n_t
        st['no'] += N
        st['done'].append(key)
        json.dump(st, open(STATE, 'w'))
        print(f"{s}~{e} 후보 {npool} 평균 {avg:,.0f} 회원 {members} 주문 {N}", flush=True)


if __name__ == '__main__':
    run(sys.argv[1:] or None)
