#!/usr/bin/env python3
"""1차 프론트엔드 완료 점검표 (2026-12-18, hotshin24 계정, 사용자 "1차 완료 점검표 만들어. 지금 백엔드도 하고 있으니 프론트도 해.").

사용: python3 tools/pdfgen/checklist/frontend.py <작업 폴더> [--install]
  → <작업 폴더>/frontend_checklist.html → WebKit 출력 → (--install) docs/pdf/점검표/프론트엔드_1차_완료_점검표.pdf

생성기가 직접 확인하는 것 (어긋나면 멈춤):
  - 관리자 메뉴 23개(frontend/admin/src/config/menu.ts)가 모두 App.tsx SCREENS에 화면을 가짐 ("준비 중" MenuPage 없음)
  - 고객 쪽 경로가 frontend/customer/src/app 아래에 있음
  - 화면마다 적은 태그 트리 PDF와 구현 결정 PDF가 저장소에 있음
수치(빌드·린트·화면 폭 측정·토큰 규칙)는 점검한 날 손으로 돌린 결과를 MEASURED에 적는다. 다시 점검하면 그 값을 고친다.
"""
import os, re, sys, subprocess, unicodedata
from html import escape

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..'))
DAY = '2026-12-19'
HEAD = subprocess.run(['git', '-C', ROOT, 'rev-parse', '--short', 'HEAD'], capture_output=True, text=True).stdout.strip()


def nfc_list(d):
    return [unicodedata.normalize('NFC', n) for n in os.listdir(os.path.join(ROOT, d)) if not n.startswith('._')]


TREES = nfc_list('docs/pdf/화면/프론트엔드')
DECISIONS = nfc_list('docs/pdf/결정/구현결정')


def ims(spec):
    """'347-352,381-385' → [347..352, 381..385]"""
    out = []
    for part in spec.split(','):
        a, _, b = part.partition('-')
        out += list(range(int(a), int(b or a) + 1))
    return out


def check_decisions(spec):
    miss = [n for n in ims(spec) if not any(f.startswith(f'구현결정_IM-{n}_') for f in DECISIONS)]
    assert not miss, f'구현 결정 PDF 없음: {miss}'
    return 'IM-' + spec.replace('-', '~IM-').replace(',', ', IM-')


def check_tree(prefix):
    hit = [f for f in TREES if f.startswith(prefix)]
    assert hit, f'태그 트리 PDF 없음: {prefix}'
    return hit[0]


def check_route(route):
    app = os.path.join(ROOT, 'frontend/customer/src/app')
    if route in ('(전 쪽)', '(없는 주소)'):
        return
    p = route.strip('/')
    d = os.path.join(app, p) if p else app
    import glob
    if not os.path.isfile(os.path.join(d, 'page.tsx')) and not glob.glob(os.path.join(glob.escape(d), '[[]*', 'page.tsx')):
        raise AssertionError(f'고객 쪽 없음: {route}')


# ---------------------------------------------------------------- 고객 사이트 (화면 순서 IM-346 A)
# 경로 → 한글 논리명 (사용자 지시 "점검표에 한글 논리명도 추가해")
CUSTOMER_KO = {'(전 쪽)': '모든 쪽', '/': '메인', '/category': '상품 목록', '/products/[styleNo]': '상품 상세', '/bag': '장바구니', '/login': '로그인', '/join': '가입', '/checkout': '체크아웃', '/checkout/complete': '주문 완료', '/account': '내 정보', '/account/edit': '정보 수정', '/account/orders': '주문 목록', '/account/orders/[orderNo]': '주문 상세', '/account/delete': '탈퇴', '/find-account': '계정 찾기', '/reset-password': '비밀번호 재설정', '/shipping-returns': '배송·반품 안내', '/customer-service': '고객센터', '/terms': '이용약관', '/privacy': '개인정보 처리방침', '(없는 주소)': '없는 쪽 404'}
CUSTOMER = [
    ('01', '공통 레이아웃 (헤더·메가 메뉴·푸터·장바구니 서랍·로그인 상태)', ['(전 쪽)'], '347-352,381-385', '고객_01_'),
    ('02', '메인 (히어로·New In 줄·배너·카테고리·컬렉션)', ['/'], '353-365', '고객_02_'),
    ('03', '상품 목록 (경로·성별 탭·정렬·더 보기)', ['/category'], '395-399', '고객_03_'),
    ('04', '상품 상세 (사진·컬러·사이즈·담기·상세 정보·이야기 구간)', ['/products/[styleNo]'], '411-418,438-441', '고객_04_'),
    ('05', '장바구니 (줄 사이즈·수량·예상 배송비)', ['/bag'], '450-453', '고객_05_'),
    ('06', '로그인·가입 (팝업 기본, 데모 본인인증)', ['/login', '/join'], '462-467', '고객_06_'),
    ('07', '체크아웃·결제·주문 완료 (우편번호·데모 PG)', ['/checkout', '/checkout/complete'], '490-494', '고객_07_'),
    ('08', '내 계정 (정보·수정·주문 목록·상세·취소·탈퇴)', ['/account', '/account/edit', '/account/orders', '/account/orders/[orderNo]', '/account/delete'], '510-516', '고객_08_'),
    ('09', '계정 찾기·비밀번호 재설정', ['/find-account', '/reset-password'], '517-521', '고객_09_'),
    ('10', '안내 쪽 (배송·반품, 고객센터, 약관, 처리방침)', ['/shipping-returns', '/customer-service', '/terms', '/privacy'], '531-533', '고객_10_'),
    ('11', '수신 동의 구역 (내 계정 안)', ['/account'], '534-537', '고객_11_'),
    ('12', '오류·빈 쪽 (404·오류·로딩 뼈대)', ['(없는 주소)'], '749-752', '고객_12_'),
    ('13', '가입 유입 경로(UTM) 수집', ['(전 쪽)'], '768-770', '고객_13_'),
]

# ---------------------------------------------------------------- 관리자 메뉴 23개 → 화면 번호
MENU_SCREEN = {
    'PRD_STYLE': '07, 08', 'PRD_PRICE_CHANGE': '09, 21', 'PRD_MASTER': '10', 'MBR_MEMBER': '12', 'ORD_ORDER': '02, 22',
    'PAY_PAYMENT': '03', 'PAY_PG_SETTING': '25', 'INV_STOCK': '05, 06, 11', 'INV_GRADE_STANDARD': '11', 'DLV_SHIPMENT': '04', 'SCM_WAREHOUSE_SETUP': '11',
    'SYS_STAT_SALES': '17', 'SYS_STAT_PRODUCT': '17', 'SYS_STAT_MEMBER': '17, 20', 'SYS_NOTIFICATION': '14', 'SYS_BATCH': '14',
    'SYS_CODE': '13', 'SYS_BUSINESS_CALENDAR': '13', 'SYS_EXTERNAL_VENDOR': '13', 'SYS_ADMIN_USER': '15', 'SYS_ADMIN_ROLE': '15',
    'SYS_PII_ACCESS_LOG': '16', 'SYS_ADMIN_ACTION_LOG': '16',
}
ADMIN = [
    ('01', '기반 (라우터·로그인·2차 인증·메뉴 틀·권한)', '538-543', '관리자_01_'),
    ('02', '주문 목록·상세·보류·배송지·반품 확인', '552-557,559', '관리자_02_'),
    ('03', '결제·환불·예외 처리함', '560-565,574-575', '관리자_03_'),
    ('04', '출고·배송 완료·재발송', '576-580', '관리자_04_'),
    ('05', '재고 현황·예외·대사', '581-586', '관리자_05_'),
    ('06', '창고 이동·세트 풀기·되묶기', '587-592', '관리자_06_'),
    ('07', '상품 등록·검수', '593-599', '관리자_07_'),
    ('08', '상품 이미지·수정 검수·판매 상태·세트 구성', '611-618', '관리자_08_'),
    ('09', '가격 변경 요청·결재', '626-631', '관리자_09_'),
    ('10', '상품 마스터 (브랜드·시즌·관리 분류·컬러)', '639-644', '관리자_10_'),
    ('11', '창고·로케이션·기초 재고·재고 등급 기준', '658-663', '관리자_11_'),
    ('12', '회원 관리·수동 등급·개인정보 다운로드', '677-682,705-708', '관리자_12_'),
    ('13', '공통코드·정책값·영업일 달력·외부 업체', '697-704', '관리자_13_'),
    ('14', '배치·알림', '716-721', '관리자_14_'),
    ('15', '관리자 계정·역할', '722-727', '관리자_15_'),
    ('16', '감사 기록 (접속 기록·작업 로그)', '729-734', '관리자_16_'),
    ('17', '통계 (매출·상품·회원, 홈 요약, 엑셀)', '739-745', '관리자_17_'),
    ('18', '오류 쪽 (메뉴 틀 안 오류 경계·404·403·로딩)', '753-756', '관리자_18_'),
    ('19', '넓은 화면 점검 (목록 + 상세 두 칸)', '765-767', '관리자_19_'),
    ('20', '회원 통계 유입 경로', '771-772', '관리자_20_'),
    ('21', '가격 변경 엑셀 업로드', '782-786', '관리자_21_'),
    ('22', '공급 기한 목록·홈 카드', '790-794', '관리자_22_'),
    ('23', '좁은 화면 넘침과 표 칸 꺾임 (공용 .grid·.field·td.nowrap)', '803-806', '관리자_23_'),
    ('24', '출발 전 되돌리기 (창고 작업 취소·출발 전 취소·송장 재발번, 정체 조건·홈 카드)', '807-812', '관리자_24_'),
    ('25', 'PG 설정 (라우팅·카드사 계약·코드 대응)과 주문 재판매 의심·재고 불량·고객 상품 메타', '886-892', '관리자_25_'),
]

# 관리자 화면별 경로 → 한글 논리명 (생성기가 App.tsx 경로와 대조)
ADMIN_ROUTES = {'25': [('/pg-settings', 'PG 설정')], '01': [('/login', '로그인·2차 인증·비밀번호 변경'), ('/', '홈 (메뉴 바로가기)')], '02': [('/orders', '주문 목록'), ('/orders/:orderNo', '주문 상세')], '03': [('/payments', '결제 목록'), ('/payments/:paymentNo', '결제 상세'), ('/refund-requests', '환불 요청 목록'), ('/refund-requests/:id', '환불 요청 상세'), ('/payment-exceptions', '예외 처리함')], '04': [('/shipments', '출고 목록'), ('/shipments/non-order/new', '비주문 출고 만들기'), ('/shipments/:id', '출고 상세')], '05': [('/stocks', '재고 목록'), ('/stocks/:stockId', '재고 상세'), ('/stock-exceptions', '재고 예외 목록'), ('/stock-exceptions/:id', '재고 예외 상세'), ('/stock-recon-runs', '대사 실행')], '06': [('/stock-transfers', '창고 이동 목록'), ('/stock-transfers/:id', '창고 이동 상세'), ('/set-conversions', '세트 풀기·되묶기')], '07': [('/products/styles', '스타일 목록'), ('/products/styles/:styleId', '스타일 상세')], '08': [('/products/styles/:styleId', '스타일 상세의 이미지·수정 검수·판매 상태·세트 구성 구역')], '09': [('/products/price-changes', '가격 변경 요청 목록'), ('/products/price-changes/new', '새 요청'), ('/products/price-changes/:requestNo', '요청 상세')], '10': [('/products/masters/brands', '브랜드'), ('/products/masters/seasons', '시즌'), ('/products/masters/categories', '관리 분류'), ('/products/masters/colors', '컬러')], '11': [('/warehouses', '창고 목록'), ('/warehouses/:id', '창고 상세 (로케이션)'), ('/opening-stocks', '기초 재고 목록'), ('/opening-stocks/new', '기초 재고 입력'), ('/stocks/grade-standards', '재고 등급 기준')], '12': [('/members', '회원 목록'), ('/members/:memberNo', '회원 상세'), ('/members/manual-grades', '수동 등급')], '13': [('/codes', '공통코드·정책값'), ('/business-calendar', '영업일 달력'), ('/vendors', '외부 업체')], '14': [('/batches', '배치 작업'), ('/batches/runs', '실행 이력'), ('/batches/runs/:runId', '실행 상세'), ('/notifications', '발송 조회'), ('/notifications/templates', '알림 템플릿')], '15': [('/admin-users', '관리자 계정 목록'), ('/admin-users/:id', '관리자 계정 상세'), ('/admin-roles', '역할·권한'), ('/admin-roles/review', '권한 정기 점검')], '16': [('/pii-access-logs', '개인정보 접속 기록'), ('/pii-access-logs/review', '접속 기록 점검'), ('/action-logs', '작업 로그'), ('/action-logs/data-changes', '데이터 변경 로그')], '17': [('/stats/sales', '매출 통계'), ('/stats/products', '상품 판매 통계'), ('/stats/members', '회원 통계'), ('/', '홈 오늘 요약 카드')], '18': [('*', '없는 주소 404 (메뉴 틀 안)'), ('(모든 메뉴 화면)', '오류 경계·권한 없음 403·불러오는 중')], '19': [('(목록 + 상세 화면 10개)', '공용 두 칸 배치 Split.module.css')], '23': [('(관리자 쪽 57개)', '공용 상세 카드 묶음·입력 칸 묶음·표 칸 줄바꿈 금지')], '20': [('/stats/members/attribution', '회원 통계 유입 경로')], '21': [('/products/price-changes/upload', '가격 변경 엑셀 업로드')], '22': [('/orders/supply-deadlines', '공급 기한 목록'), ('/', '홈 공급 기한 카드')], '24': [('/shipments/:id', '출고 상세의 되돌리기 줄·송장 재발번'), ('/shipments', '출고 목록 정체 조건'), ('/', '홈 출고 정체 카드')]}

# ---------------------------------------------------------------- 점검한 날 손으로 돌린 결과 (다시 점검하면 고침)
MEASURED = [
    ('타입 검사', '관리자 tsc -b(TypeScript 타입 검사기) 통과 · 고객 tsc --noEmit 통과', True),
    ('린트', '관리자 oxlint(린트 도구) 경고 0 · 고객 eslint(린트 도구) 경고 0', True),
    ('운영 빌드', '관리자 vite build(Vite 운영 빌드) 통과 · 고객 next build(Next.js 운영 빌드) 통과(쪽 21개)', True),
    ('공통 토큰 규칙 (CLAUDE.md 프론트엔드 공통 규칙)', 'CSS Module의 px 글자 크기 0 · #색 코드 0 · 4px 넘는 px 간격 0 (고객 38개, 관리자 26개 파일)', True),
    ('공용 컴포넌트', '고객 components/ui(공용 컴포넌트 폴더) 10개 · 관리자 components/ui 21개 (버튼·입력 칸·드롭다운·표·창·탭·로딩·안내 쪽 등)', True),
    ('API 연결', '백엔드 API 309개를 프론트 코드와 대조: 화면이 없는 API는 PG가 부르는 웹훅(PG 결과 통지 수신) POST /api/pg/webhooks/{pgCd} 하나(화면 불필요)', True),
    ('고객 좁은·넓은 화면', '21개 쪽 × 390·768·1280px, 쪽 가로 넘침 0 (내 계정은 데모 회원으로 로그인해 확인, 체크아웃은 빈 장바구니)', True),
    ('관리자 넓은 화면', '관리자 19: 1100·1280·1440px 넘침 0 (IM-765~IM-767)', True),
    ('관리자 좁은 화면', '관리자 23: 57개 쪽 × 390·768·1280px 넘침 0 (공용 .grid·.field, IM-803 A·IM-804 A) · 표 칸 낱말 꺾임은 짧은 칸 41곳에 td.nowrap(IM-806 B), 긴 문장 칸 2쪽만 남김', True),
    ('태그 트리', '고객 13 · 관리자 25 PDF 모두 있음, 관리자 02·09 수준에 못 미치던 5개(관리자 17·19·20·21, 고객 13)는 2026-12-18 보완', True),
]

# ---------------------------------------------------------------- 남은 일
REMAIN = [
    ('고객 주문에도 OS 보내기', 'IM-770 A에서 "가입에만" 으로 미룸. 주문 행 OS 칸이 비어 있음(통계용)', '작음', '1차 필수 아님 — 사용자 결정'),
    ('회원 대신 처리 화면', '회원 상세의 모든 기기 로그아웃·탈퇴 대리 접수·광고 수신 대리 거부·테스트 계정 지정 (API IM-882 A~IM-885 B)', '중간', '1차 (2026-12-19 사용자 "1차")'),
    ('재출시 상품 연결 칸', '스타일 등록·상세에서 맨 처음 상품 품번을 넣고 끊기 (API IM-837 A)', '작음', '1차'),
    ('개인정보 유출 대응 화면', '새 메뉴 SYS_PII_BREACH: 사고 등록·통지 대상 올리기·발송·단계 기록 (API IM-898 A·IM-899 A)', '중간', '1차 백엔드 11개(차수-19 A)에 딸린 화면'),
    ('운영 처리 단추 5곳', '파기 결과 확인, 운영 검토 웹훅 재처리·종결, 출고·운송장 예외 처리 완료(IM-894 A), 창고 이동 도착 수량 정정(IM-895 A), 창고에서 찾은 상품 되돌리기(IM-896 A)', '중간', '1차 백엔드 11개에 딸린 화면'),
    ('세트·낱개 구매 링크', '고객 상품 상세에서 세트 구성품과 이 상품이 든 세트 보이기 (상세 API setComponents·partOfSets)', '작음', '1차 백엔드 11개에 딸린 화면'),
]


def build_admin_rows():
    menu = open(os.path.join(ROOT, 'frontend/admin/src/config/menu.ts')).read()
    app = open(os.path.join(ROOT, 'frontend/admin/src/App.tsx')).read()
    items = re.findall(r'\{ code: "(\w+)", name: "([^"]+)", path: "([^"]+)"', menu)
    assert len(items) == 23, f'메뉴 수 {len(items)}'
    screens = set(re.findall(r'^\s{2}(\w+): \[', app, re.M))
    rows = []
    for code, name, path in items:
        assert code in screens, f'화면 없음(준비 중): {code}'
        assert code in MENU_SCREEN, code
        rows.append((code, name, path, MENU_SCREEN[code]))
    return rows


def ok(b):
    return '<span class="ok">완료</span>' if b else '<span class="ng">남음</span>'


def table(head, rows, widths):
    cols = ''.join(f'<col style="width:{w}%">' for w in widths)
    th = ''.join(f'<th>{h}</th>' for h in head)
    body = ''.join('<tr>' + ''.join(f'<td>{c}</td>' for c in r) + '</tr>' for r in rows)
    return f'<table><colgroup>{cols}</colgroup><thead><tr>{th}</tr></thead><tbody>{body}</tbody></table>'


def render():
    cust = []
    for no, name, routes, spec, tree in CUSTOMER:
        for r in routes:
            check_route(r)
        cust.append((f'고객 {no}', escape(name), '<br>'.join(f'<code>{escape(r)}</code> {escape(CUSTOMER_KO[r])}' for r in routes),
                     check_decisions(spec), f'<code>{escape(check_tree(tree))}</code>', ok(True)))
    adm_menu = [(f'<code>{c}</code>', escape(n), f'<code>{escape(p)}</code>', f'관리자 {s}', ok(True)) for c, n, p, s in build_admin_rows()]
    paths = set('/' + x for x in re.findall(r'path: "([^"]+)"', open(os.path.join(ROOT, 'frontend/admin/src/App.tsx')).read()))
    def aroutes(no):
        out = []
        for r, ko in ADMIN_ROUTES[no]:
            if r.startswith('/') and r not in ('/', '/login'):
                assert r in paths, f'관리자 경로 없음: {r}'
            out.append(f'<code>{escape(r)}</code> {escape(ko)}')
        return '<br>'.join(out)
    adm = [(f'관리자 {no}', escape(name), aroutes(no), check_decisions(spec), f'<code>{escape(check_tree(tree))}</code>', ok(True)) for no, name, spec, tree in ADMIN]
    meas = [(escape(k), escape(v), ok(b)) for k, v, b in MEASURED]
    rem = [(escape(a), escape(b), escape(c), escape(d), ok(False)) for a, b, c, d in REMAIN]
    # 6. 1차 정책명세 조 → 화면 (2026-12-19 nif 계정, 사용자 "그럼 설계랑 프론트 점검표에도 정책명세 확인표를 넣어야 되는거 아냐?" → "a")
    import articles
    from collections import Counter
    screens = {f'C{no}' for no, *_ in CUSTOMER} | {f'A{no}' for no, *_ in ADMIN}
    frows = articles.front_rows(screens)
    FDONE = {'화면 있음', '해당 없음'}
    def fst(x): return '<span class="ok">완료</span>' if x in FDONE else f'<span class="ng">남음 · {escape(x)}</span>'
    def scr(x): return ', '.join(('고객 ' if c[0] == 'C' else '관리자 ') + c[1:] for c in x.split()) or '-'
    fc = Counter(r[4] for r in frows)
    fsec = ''
    for i, dom in enumerate(articles.DOMS, 1):
        buf = [(f'제{a}조 {escape(t)}', ', '.join(map(str, nos)), escape(scr(sc)), escape(f'{st} · {m}' if m and st in ('화면 있음', '해당 없음') else (m or st)), fst(st))
               for d, a, t, nos, st, sc, m in frows if d == dom]
        fsec += f'<div class="sec"><h2>6-{i}. {escape(dom)}</h2>' + table(['조', '1차 항', '화면', '메모', '상태'], buf, [24, 11, 20, 35, 10]) + '</div>'
    fsum = table(['판정', '뜻', '조'], [(fst(k), escape(v), fc.get(k, 0)) for k, v in [
        ('화면 있음', '그 조를 쓰는 고객·관리자 화면이 있음'), ('해당 없음', '설명·구조 조, 또는 화면 없이 서버가 지키는 규칙(배치, 보관 기간, 검증 등)'),
        ('구현 대기', '12-19 1차 경계 질문(커밋 47d4af72)으로 1차가 됐거나 구현 범위(IM-829~IM-839)에 든 기능. 화면이 아직 없음'),
        ('일부', '조의 일부 기능만 화면이 있음')]], [14, 74, 12])
    fleft = len(frows) - sum(fc.get(k, 0) for k in FDONE)
    done = len(cust) + len(adm) + sum(1 for *_, b in MEASURED if b) + len(frows) - fleft
    total = len(cust) + len(adm) + len(MEASURED) + len(frows)
    css = '''
@page { size: A4 landscape; margin: 10mm 12mm; }
body { font-family: "AppleGothic", sans-serif; font-size: 8.6pt; color: #222; margin: 0; }
h1, h2 { font-weight: 400; color: #1f4e79; }
h1 { font-size: 16pt; margin: 0 0 3px; } h2 { font-size: 11.5pt; margin: 14px 0 5px; }
.meta { color: #666; font-size: 8pt; margin-bottom: 8px; }
.box { border: 1px solid #c9ced6; background: #f7f8fa; padding: 6px 10px; margin: 6px 0; }
table { border-collapse: collapse; width: 99%; table-layout: fixed; margin-bottom: 4px; }
th, td { border: 1px solid #c9ced6; padding: 3px 5px; vertical-align: top; text-align: left; overflow-wrap: anywhere; }
th { background: #edf0f4; }
code { font-family: Monaco, monospace; font-size: 7.2pt; }
.ok { color: #1b7f3a; } .ng { color: #c0392b; }
.sec { break-inside: avoid; }
'''
    html = f'''<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>1차 프론트엔드 완료 점검표</title><style>{css}</style></head><body>
<h1>1차 프론트엔드 완료 점검표</h1>
<div class="meta">점검일 {DAY} · 저장소 {HEAD} · hotshin24 계정 · 대상: 고객 사이트(Next.js, frontend/customer)와 관리자 앱(React + Vite, frontend/admin) · 생성기 tools/pdfgen/checklist/frontend.py</div>
<div class="box"><b>판정</b>: 점검 항목 {total}개 중 {done}개 완료. 1차 필수 화면(고객 13개 화면, 관리자 앱 메뉴 23개 + 추가 화면 5개, 관리자 23은 화면 폭 정리)은 모두 있고 빌드·린트·타입 검사가 통과한다.
1차 정책명세 조 {len(frows)}개를 화면과 대조하면 화면 있음 {fc.get('화면 있음', 0)}, 서버 규칙·설명 {fc.get('해당 없음', 0)}, 남음 {fleft}(구현 대기 {fc.get('구현 대기', 0)}, 일부 {fc.get('일부', 0)})이다. 구현 대기는 백엔드 API만 먼저 생긴 기능의 화면이다(원클릭·가상계좌·계좌이체·휴대폰 결제와 현금영수증·송금 환불은 PYC-228 A로 2차).
그 밖의 남은 일은 아래 남은 일 표의 {len(REMAIN)}건이다. 그중 1차에 넣을지 사용자가 정할 것은 주문 OS 하나다(관리자 좁은 화면 넘침과 관리자 21 기록 정정은 2026-12-19 관리자 23으로 마침).
1차 프론트엔드를 어디서 닫을지는 사용자가 정한다.</div>
<div class="box"><b>판정 기준</b>: ① 화면이 코드에 있고 메뉴·경로로 들어갈 수 있음 ② 화면마다 태그 트리 PDF와 구현 결정 PDF가 있음(생성기가 파일을 확인) ③ 두 앱이 타입 검사·린트·운영 빌드를 통과
④ 프론트엔드 공통 규칙(토큰·공용 컴포넌트)을 지킴 ⑤ 화면 폭 측정에서 쪽 가로 넘침이 없음(표가 칸 안에서 가로 스크롤되는 것은 의도한 배치라 넘침으로 세지 않음)
⑥ 1차 정책명세 조(백엔드·설계 점검표와 같은 조 목록)마다 그 조를 쓰는 화면을 손으로 적어 대조(articles.py FRONT, 없는 화면 번호면 멈춤). 조 단위로 본 것이라 항마다 화면을 열어 보지는 않았다.</div>

<div class="sec"><h2>1. 고객 사이트 (화면 순서 IM-346 A)</h2>
{table(['화면', '내용', '경로 · 한글 논리명', '구현 결정', '태그 트리', '상태'], cust, [7, 24, 24, 14, 26, 5])}</div>

<div class="sec"><h2>2. 관리자 1차 메뉴 23개 (frontend/admin/src/config/menu.ts, 모두 App.tsx SCREENS에 화면 있음)</h2>
{table(['메뉴 코드', '한글 논리명 (메뉴 이름)', '경로', '화면', '상태'], adm_menu, [24, 30, 22, 16, 8])}</div>

<div class="sec"><h2>3. 관리자 화면 (관리자 01~23)</h2>
{table(['화면', '내용', '경로 · 한글 논리명', '구현 결정', '태그 트리', '상태'], adm, [7, 20, 31, 14, 23, 5])}</div>

<div class="sec"><h2>4. 품질 점검 ({DAY}, 손으로 돌린 결과)</h2>
{table(['항목', '결과', '상태'], meas, [20, 72, 8])}</div>

<div class="sec"><h2>5. 남은 일</h2>
{table(['항목', '내용', '크기', '판단', '상태'], rem, [18, 46, 9, 19, 8])}
<div class="box">측정 방법: 관리자·고객 앱 개발 서버에 Chrome headless(CDP)로 폭을 바꿔 열고, 문서 폭이 화면 폭보다 큰지와 가로 스크롤 상자 밖으로 오른쪽에 넘친 요소를 센다(스크립트는 스크래치).
관리자 상세 쪽은 데모 번호로 열었고(로컬 데모 DB), 개인정보 쪽은 열람 사유를 넣어 내용까지 그렸다. 데모 관리자 로그인은 인증번호 다시 보내기 60초 간격(SY-17 A)을 지킨다.</div></div>

<h2>6. 1차 정책명세 조 → 화면 ({len(frows)}개, {DAY})</h2>
<div class="box">조 목록은 백엔드 점검표 4절·설계 점검표 6절과 같다. 화면 번호는 1절(고객)·3절(관리자)의 번호다. 조가 서버에서 구현됐는지는 백엔드 점검표에서 본다.</div>
{fsum}
{fsec}
</body></html>'''
    return html


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    h = os.path.join(out, 'frontend_checklist.html')
    open(h, 'w').write(render())
    pdf = os.path.join(out, '프론트엔드_1차_완료_점검표.pdf')
    subprocess.run(['swift', os.path.join(ROOT, 'tools/pdfgen/util/wkpdf.swift'), h, pdf, 'landscape', '10', '12'], check=True)
    print('ok', pdf)
    if '--install' in sys.argv:
        d = os.path.join(ROOT, 'docs/pdf/점검표')
        os.makedirs(d, exist_ok=True)
        import shutil
        shutil.copy(pdf, os.path.join(d, '프론트엔드_1차_완료_점검표.pdf'))
        print('installed', d)


if __name__ == '__main__':
    main()
