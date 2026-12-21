#!/usr/bin/env python3
"""프론트가 비교하는 상태·코드 값이 실제 공통코드에 있는지 대조한다.
기준: db/migration 공통코드 시드(V18~V25: SYS_CODE_GROUP_COLUMN 컬럼→그룹, SYS_CODE 그룹→값)와 DDL 값 목록 CHECK(2차 값 포함).
대상: 관리자·고객 앱 src의 `X_CD === "V"`, `!==`, `[..].includes(.. X_CD)` 비교. 고객 앱의 camelCase 키(waybillStatusCd)는 대문자로 바꿔 본다.
쓰기 (저장소 루트에서): python3 frontend/scripts/check_code_values.py . [--all]
종료 코드 1 = 어디에도 없는 값, 또는 이어지는 컬럼을 모르는 비교(KNOWN에 더할 것)가 있음"""
import re, sys, pathlib, collections
repo = pathlib.Path(sys.argv[1]); show_all = '--all' in sys.argv
mig = repo / 'db/migration'
col_groups = collections.defaultdict(set); group_vals = collections.defaultdict(set); check_vals = collections.defaultdict(set)
for f in sorted(mig.glob('V*.sql')):
    t = f.read_text()
    for m in re.finditer(r"\((\d+), '(\w+)', '(\w+)', '[YN]', 'SYSTEM'", t):
        col_groups[m.group(3)].add(int(m.group(1)))
    for m in re.finditer(r"\(\d+, (\d+), '\w+', '([^']+)', ", t):
        group_vals[int(m.group(1))].add(m.group(2))
    # DDL CHECK: `컬럼` IN ('A','B') 또는 컬럼 IN (...)
    for m in re.finditer(r"`?(\w+_CD)`? IN \(((?:'[^']*'(?:, ?)?)+)\)", t):
        check_vals[m.group(1)].update(re.findall(r"'([^']*)'", m.group(2)))
def snake(k):
    return k if k.isupper() else re.sub(r'(?<!^)(?=[A-Z])', '_', k).upper()
CMP = re.compile(r"""\.?(\w+(?:_CD|Cd))\b\)?\s*(===|!==|==|!=)\s*["']([A-Z0-9_]+)["']|["']([A-Z0-9_]+)["']\s*(===|!==)\s*\w+\.(\w+(?:_CD|Cd))""")
INC = re.compile(r"""\[((?:\s*["'][A-Z0-9_]+["']\s*,?)+)\]\.includes\(\s*(?:String\()?[\w.?\[\]"']*?\.?(\w+(?:_CD|Cd))""")
# API 이름이 DB 컬럼 이름과 다른 비교: (파일, 키) → 실제 컬럼, 또는 서비스가 만드는 값 목록(공통코드 아님). 근거를 같이 적는다.
# 새 비교가 "컬럼 모름"으로 나오면 여기에 더한다 (CI에서 미판정도 실패로 본다).
KNOWN = {
    ("lib/prices.ts", "approvalStatusCd"): "PRICE_CHANGE_APPROVAL_STATUS_CD",          # PriceChangeMapper.xml AS approvalStatusCd
    ("pages/prices/PriceRequestDetailPage.tsx", "approvalStatusCd"): "PRICE_CHANGE_APPROVAL_STATUS_CD",
    ("pages/prices/PriceRequestListPage.tsx", "approvalStatusCd"): "PRICE_CHANGE_APPROVAL_STATUS_CD",
    ("lib/products.ts", "typeCd"): "CREATED_BY_TYPE_CD",                                # StyleAdminService by.put("typeCd", 생성 행위자 유형)
    ("lib/stocks.ts", "typeCd"): "STOCK_EXCEPTION_TYPE_CD",
    ("pages/dashboards/InventoryDashboard.tsx", "outcomeCd"): "RUN_OUTCOME_CD",         # AdminDashboardService m.put("outcomeCd", runOutcomeCd)
    ("pages/orders/OrderDialogs.tsx", "reasonCd"): "HOLD_REASON_CD|HOLD_RELEASE_REASON_CD",   # 보류·해제 창
    ("pages/stocks/GradeStandardPage.tsx", "reasonCd"): "GRADE_STANDARD_CHANGE_REASON_CD",
    ("components/account/OrderDetails.tsx", "cancelReasonCd"): "SUPPLY_DIFFICULTY_REASON_CD",  # OrderMapper.xml AS CANCEL_REASON_CD
    ("components/detail/ProductView.tsx", "withdrawalRestrictionCd"): "CONSUMER_WITHDRAWAL_RESTRICTION_CD",  # 고객 API 기존 키
    ("pages/returns/ReturnListPage.tsx", "statusCd"): {"WAITING", "COMPLETED", "WITHDRAWN"},   # ReturnListService.STATUS (계산 값)
    ("pages/shipments/ShipmentDialogs.tsx", "blockedReasonCd"): {"PURCHASE_CONFIRMED"},          # DeliveryCompletionService 되돌림 결과
    ("pages/masters/ColorPage.tsx", "colorCd"): {"NONE"},                                       # 컬러 마스터 가상 행(PC-263 A), 공통코드 아님
}
rows = []
for app in ['admin', 'customer']:
    for f in sorted((repo / 'frontend' / app / 'src').rglob('*.ts*')):
        if 'schema.ts' in f.name: continue
        for n, line in enumerate(f.read_text().splitlines(), 1):
            hits = []
            for m in CMP.finditer(line):
                key, val = (m.group(1), m.group(3)) if m.group(1) else (m.group(6), m.group(4))
                hits.append((key, val))
            for m in INC.finditer(line):
                for v in re.findall(r"""["']([A-Z0-9_]+)["']""", m.group(1)): hits.append((m.group(2), v))
            rel = str(f.relative_to(repo / 'frontend' / app / 'src'))
            for key, val in hits:
                known = KNOWN.get((rel, key))
                if isinstance(known, set):
                    rows.append(('일치' if val in known else '없는 값', app, f'{f.relative_to(repo)}:{n}', key, val)); continue
                cols = known.split('|') if known else [snake(key)]
                seed = set().union(*(group_vals[g] for c in cols for g in col_groups.get(c, ())))
                ddl = set().union(*(check_vals.get(c, set()) for c in cols))
                if not seed and not ddl: st = '컬럼 모름'
                elif val in seed: st = '일치'
                elif val in ddl: st = 'DDL에만 (1차 시드 없음, 2차 값 등)'
                else: st = '없는 값'
                rows.append((st, app, f'{f.relative_to(repo)}:{n}', key, val))
cnt = collections.Counter(r[0] for r in rows)
print('비교', len(rows), dict(cnt))
for r in sorted(rows):
    if show_all or r[0] != '일치': print(' | '.join(r))
sys.exit(1 if cnt['없는 값'] or cnt['컬럼 모름'] else 0)
