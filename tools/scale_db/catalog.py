"""시즌별 상품 복제 (대용량 DB, 2026-12-20).
시즌마다 약 300 스타일: 26FW 데모 스타일(템플릿 135개)을 복제해 품번·시즌·가격 요청·날짜를 바꾼다. 사진은 2026 시즌만."""
import collections
from db import q
import clone

BASE_PRICE_AT = '2026-10-20 11:00:00'          # 템플릿 가격 적용 시작(요청 801)
SEASONS = [  # 코드, 이름, 연, 구분, 시즌 시작, 끝, 가격 적용 시작(출시), 스타일 수, 사진
    ('24SS', '2024 봄여름', 2024, 'SS', '2024-02-01', '2024-07-31', '2024-01-20 11:00:00', 300, False),
    ('24FW', '2024 가을겨울', 2024, 'FW', '2024-08-01', '2025-01-31', '2024-07-20 11:00:00', 300, False),
    ('25SS', '2025 봄여름', 2025, 'SS', '2025-02-01', '2025-07-31', '2025-01-20 11:00:00', 300, False),
    ('25FW', None, 2025, 'FW', None, None, '2025-07-20 11:00:00', 300, False),
    ('26SS', None, 2026, 'SS', None, None, '2026-01-20 11:00:00', 300, True),
    ('26FW', None, 2026, 'FW', None, None, BASE_PRICE_AT, 152, True),
]


def ensure_seasons():
    """없는 시즌은 25FW 행을 본떠 넣는다(마감 상태), 시즌마다 최초 가격 요청 1건"""
    ids = {}
    for cd, nm, yr, typ, sdt, edt, at, n, photo in SEASONS:
        r = q(f"SELECT SEASON_ID FROM PRD_SEASON WHERE SEASON_CD='{cd}'")
        if not r:
            q(f"""INSERT INTO PRD_SEASON (SEASON_CD, SEASON_NM, SEASON_YEAR_VAL, SEASON_TYPE_CD, USE_YN, STYLE_NO_ISSUE_UNTIL_DT, SEASON_STATUS_CD,
  SEASON_STATUS_CHANGED_AT, SEASON_END_REASON_CD, RESPONSIBLE_ADMIN_USER_ID, SEASON_START_DT, SEASON_END_DT, FIRST_RELEASE_TARGET_DT, LAST_RELEASE_TARGET_DT,
  SEASON_OFF_START_DT, SEASON_OFF_END_DT, POST_SEASON_STOCK_REVIEW_DT, SEASON_PLAN_DUE_DT, SEASON_PLAN_CONFIRMED_AT, SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID,
  TARGET_NET_SALES_AMT, TARGET_SELL_THROUGH_RT, TARGET_GROSS_MARGIN_RT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
SELECT '{cd}', '{nm}', '{yr}', '{typ}', 'N', DATE('{edt}') - INTERVAL 3 MONTH, 'CLOSED', DATE('{edt}') + INTERVAL 40 DAY, 'PLANNED_CLOSE', 7, '{sdt}', '{edt}',
  DATE('{sdt}') + INTERVAL 1 MONTH, DATE('{sdt}') + INTERVAL 3 MONTH + INTERVAL 14 DAY, DATE('{edt}') - INTERVAL 1 MONTH, DATE('{edt}') + INTERVAL 15 DAY,
  DATE('{edt}') + INTERVAL 33 DAY, DATE('{sdt}') - INTERVAL 3 MONTH, TIMESTAMP(DATE('{sdt}') - INTERVAL 95 DAY, '16:00:00'), 3,
  150000000000, 74.00, 57.50, 'ADMIN', '7', TIMESTAMP(DATE('{sdt}') - INTERVAL 95 DAY, '16:00:00')""", owner=True)
            r = q(f"SELECT SEASON_ID FROM PRD_SEASON WHERE SEASON_CD='{cd}'")
        sid = int(r[0]['SEASON_ID'])
        no = f"PCR-{at[:10].replace('-', '')}-{900 + list(s[0] for s in SEASONS).index(cd)}"
        if not q(f"SELECT 1 x FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO='{no}'"):
            q(f"""INSERT INTO PRD_PRICE_CHANGE_REQUEST (PRICE_CHANGE_REQUEST_NO, PRICE_CHANGE_TITLE_NM, PRICE_CHANGE_DESC, TARGET_STYLE_CNT, TARGET_PRICE_ROW_CNT,
  REQUESTED_BY_ADMIN_USER_ID, PRICE_CHANGE_REQUEST_STATUS_CD, REQUESTED_AT, MAX_REQUESTED_DISCOUNT_RT, OVER_LIMIT_STYLE_CNT, REQUEST_DEFAULT_MAX_DISCOUNT_RT,
  APPROVAL_BASIS_JSON, APPROVAL_REQUIRED_YN, PRICE_CHANGE_APPROVAL_STATUS_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
SELECT '{no}', '{cd} 최초 가격', PRICE_CHANGE_DESC, {n}, {n * 2}, REQUESTED_BY_ADMIN_USER_ID, PRICE_CHANGE_REQUEST_STATUS_CD,
  TIMESTAMP('{at}') - INTERVAL 5 DAY, MAX_REQUESTED_DISCOUNT_RT, OVER_LIMIT_STYLE_CNT, REQUEST_DEFAULT_MAX_DISCOUNT_RT, APPROVAL_BASIS_JSON,
  APPROVAL_REQUIRED_YN, PRICE_CHANGE_APPROVAL_STATUS_CD, CREATED_BY_TYPE_CD, CREATED_BY, TIMESTAMP('{at}') - INTERVAL 5 DAY
FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID = 801""", owner=True)
        rid = int(q(f"SELECT PRICE_CHANGE_REQUEST_ID i FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO='{no}'")[0]['i'])
        ids[cd] = (sid, rid)
    return ids


def templates():
    return [r for r in q("""SELECT s.STYLE_ID, s.STYLE_NO FROM PRD_STYLE s WHERE s.SEASON_ID = 1 AND s.STYLE_COMPOSITION_TYPE_CD = 'SINGLE'
  AND s.PENDING_REVISION_JSON IS NULL
  AND NOT EXISTS (SELECT 1 FROM PRD_PRICE_HIST h WHERE h.STYLE_ID = s.STYLE_ID AND h.PRICE_CHANGE_REQUEST_ID <> 801)
  AND NOT EXISTS (SELECT 1 FROM PRD_STYLE_MEDIA m WHERE m.STYLE_ID = s.STYLE_ID AND m.FILE_REVIEW_STATUS_CD <> 'PASSED')
 ORDER BY s.STYLE_ID""")]


def graph(style_id, photo):
    g = {}
    def ids(t, where):
        r = q(f"SELECT {clone.pk_of(t)[0]} id FROM {t} WHERE {where} ORDER BY 1")
        if r: g[t] = [x['id'] for x in r]
        return [x['id'] for x in r]
    s = style_id
    ids('PRD_STYLE', f'STYLE_ID={s}'); ids('PRD_STYLE_SALE_DETAIL', f'STYLE_ID={s}'); ids('PRD_STYLE_CONTENT', f'STYLE_ID={s}')
    sc = ids('PRD_STYLE_COLOR', f'STYLE_ID={s}')
    sk = ids('PRD_SKU', f"STYLE_COLOR_ID IN ({','.join(sc)})")
    ids('PRD_PRICE_HIST', f'STYLE_ID={s}')
    ids('PRD_DISPLAY_CONTENT_HIST', f'STYLE_ID={s}')
    if photo: ids('PRD_STYLE_MEDIA', f'STYLE_ID={s} AND DELETED_AT IS NULL')
    st = ids('INV_STOCK', f"SKU_ID IN ({','.join(sk)})")
    ids('INV_STOCK_LEDGER', f"STOCK_ID IN ({','.join(st)}) AND LEDGER_KEY_VAL LIKE 'OPENING:%'")
    return g


def plan_rows(seasons_ids):
    """스타일 복제 목록: (템플릿 ID, 시즌 코드, 새 품번)"""
    tp = templates()
    used = collections.defaultdict(int)
    for r in q("SELECT STYLE_NO FROM PRD_STYLE"):
        k = (r['STYLE_NO'][2:6], r['STYLE_NO'][6:8])
        used[k] = max(used[k], int(r['STYLE_NO'][8:11]))
    rows, i = [], 0
    for cd, *_rest in SEASONS:
        n = _rest[6]
        for _ in range(n):
            t = tp[i % len(tp)]; i += 1
            ab = t['STYLE_NO'][6:8]
            used[(cd, ab)] = max(used[(cd, ab)], 100) + 1
            rows.append((t['STYLE_ID'], cd, f"MW{cd}{ab}{used[(cd, ab)]:03d}"))
    return rows


def run():
    sids = ensure_seasons()
    at = {s[0]: s[6] for s in SEASONS}
    photo = {s[0]: s[8] for s in SEASONS}
    by = collections.defaultdict(list)
    for tid, cd, no in plan_rows(sids):
        by[(tid, photo[cd])].append((cd, no))
    val = {'STYLE_NO': 'p.style_no', 'SKU_NO': "CONCAT(p.style_no, SUBSTR(tpl.SKU_NO, 12))",
           ('INV_STOCK_LEDGER', 'LEDGER_KEY_VAL'): "CONCAT('OPENING:', {MAP:STOCK_ID:INV_STOCK})"}
    done = 0
    for (tid, ph), lst in by.items():
        g = graph(tid, ph)
        steps = clone.plan(g, ext=('SEASON_ID', 'PRICE_CHANGE_REQUEST_ID'), val=val)
        rows = ',\n'.join(f"({i}, TIMESTAMPDIFF(SECOND, '{BASE_PRICE_AT}', '{at[cd]}'), {sids[cd][0]}, {sids[cd][1]}, '{no}')" for i, (cd, no) in enumerate(lst))
        q(f"""DROP TABLE IF EXISTS scl_p; CREATE TABLE scl_p (n INT PRIMARY KEY, delta BIGINT, SEASON_ID BIGINT, PRICE_CHANGE_REQUEST_ID BIGINT, style_no VARCHAR(20));
INSERT INTO scl_p VALUES {rows};""", owner=True)
        clone.run(steps, 'scl_p', g)
        done += len(lst)
        print(done, end=' ', flush=True)
    print()


if __name__ == '__main__':
    run()
