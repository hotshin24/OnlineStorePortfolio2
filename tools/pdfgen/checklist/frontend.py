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
DAY = '2026-12-25'
HEAD = os.environ.get('CHECK_HEAD') or subprocess.run(['git', '-C', ROOT, 'rev-parse', '--short', 'HEAD'], capture_output=True, text=True).stdout.strip()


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
    if spec.startswith('CL-'):  # 설계 결정으로 정한 화면 (고객지원결정 폴더)
        a, b = (int(x.split('-')[1]) for x in spec.split('~'))
        have = nfc_list('docs/pdf/결정/고객지원결정')
        miss = [n for n in range(a, b + 1) if not any(f'결정_CL-{n}_' in f for f in have)]
        assert not miss, f'결정 PDF 없음: CL-{miss}'
        return spec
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
CUSTOMER_KO = {'/auth/callback': '소셜 로그인에서 돌아오는 쪽', '/track-order': '주문 조회', '/account/addresses': '주소록', '/account/orders/[orderNo]/return': '반품 신청', '(전 쪽)': '모든 쪽', '/': '메인', '/category': '상품 목록', '/products/[styleNo]': '상품 상세', '/bag': '장바구니', '/login': '로그인', '/join': '가입', '/checkout': '체크아웃', '/checkout/complete': '주문 완료', '/account': '내 정보', '/account/edit': '정보 수정', '/account/orders': '주문 목록', '/account/orders/[orderNo]': '주문 상세', '/account/delete': '탈퇴', '/find-account': '계정 찾기', '/reset-password': '비밀번호 재설정', '/shipping-returns': '배송·반품 안내', '/customer-service': '고객센터', '/terms': '이용약관', '/privacy': '개인정보 처리방침', '(없는 주소)': '없는 쪽 404'}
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
    ('14', '웹접근성 (대체 문구·색 대비·구역·자동 점검)', ['(전 쪽)'], '921-924', '고객_14_'),
    ('15', '소셜 로그인 (카카오·네이버·구글·애플, 데모 제공자)', ['/auth/callback'], '925-932', '고객_15_'),
    ('16', '로그인 없는 주문 조회', ['/track-order'], '954', '고객_16_'),
    ('17', '주소록과 체크아웃의 저장 주소', ['/account/addresses'], '955-957', '고객_17_'),
    ('18', '반품 신청과 철회', ['/account/orders/[orderNo]/return'], 'CL-107~CL-116', '고객_18_'),
]

# ---------------------------------------------------------------- 관리자 메뉴 24개 → 화면 번호
MENU_SCREEN = {
    'PRD_STYLE': '07, 08', 'PRD_PRICE_CHANGE': '09, 21', 'PRD_MASTER': '10', 'MBR_MEMBER': '12', 'ORD_ORDER': '02, 22',
    'PAY_PAYMENT': '03', 'PAY_PG_SETTING': '25', 'INV_STOCK': '05, 06, 11', 'INV_GRADE_STANDARD': '11', 'DLV_SHIPMENT': '04', 'SCM_WAREHOUSE_SETUP': '11',
    'SYS_STAT_SALES': '17', 'SYS_STAT_PRODUCT': '17', 'SYS_STAT_MEMBER': '17, 20', 'SYS_NOTIFICATION': '14', 'SYS_BATCH': '14',
    'SYS_CODE': '13', 'SYS_BUSINESS_CALENDAR': '13', 'SYS_EXTERNAL_VENDOR': '13', 'SYS_ADMIN_USER': '15', 'SYS_ADMIN_ROLE': '15',
    'SYS_PII_ACCESS_LOG': '16, 26', 'SYS_ADMIN_ACTION_LOG': '16', 'SYS_PII_BREACH': '26',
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
    ('26', '1차 마무리 (회원 대신 처리·유출 대응·운영 처리 단추·재출시 연결·고객 세트 링크)', '901-906', '관리자_26_'),
    ('27', '출고 확정 무효·출고 일시 정정 (출고 상세 보강)', '907-909', '관리자_27_'),
    ('28', '오늘 결제 완료 주문 목록·날짜 정렬·표 머리줄 고정', '933-937', '관리자_28_'),
    ('29', '홈 (오늘의 할 일·현황·홈/메뉴 탭)', '938-942', '관리자_29_'),
    ('30', '관리자 화면 색과 그래프 (꺾은선·원·가로 막대·막대)', '943-947', '관리자_30_'),
    ('31', '공용 셀렉트', '948', '관리자_31_'),
    ('33', '메뉴 그룹 대시보드 8개', '951-953', '관리자_33_'),
    ('35', '반품 목록 (34는 고객 18 문서의 주문 상세 반품 신청)', '958', '관리자_35_'),
]

# 관리자 화면별 경로 → 한글 논리명 (생성기가 App.tsx 경로와 대조)
ADMIN_ROUTES = {'28': [('/orders', '주문 목록의 결제 완료일 조건'), ('/stats/sales', '매출 통계의 날짜 정렬')], '29': [('/', '홈')], '30': [('/', '홈의 현황 그래프'), ('/stats/sales', '통계 그래프')], '31': [('/', '모든 화면의 고르는 칸')], '33': [('/dashboards/:name', '메뉴 그룹 대시보드')], '35': [('/returns', '반품 목록')], '27': [('/shipments/:id', '출고 상세의 출고 확정 무효·출고 일시 정정 단추')], '26': [('/members/:memberNo', '회원 상세의 대신 처리 단추'), ('/pii-breaches', '개인정보 유출 대응'), ('/pii-breaches/:incidentNo', '유출 사고 상세'), ('/payment-webhooks', '웹훅 검토'), ('/pii-access-logs/purge-review', '파기 확인')], '25': [('/pg-settings', 'PG 설정')], '01': [('/login', '로그인·2차 인증·비밀번호 변경'), ('/', '홈 (메뉴 바로가기)')], '02': [('/orders', '주문 목록'), ('/orders/:orderNo', '주문 상세')], '03': [('/payments', '결제 목록'), ('/payments/:paymentNo', '결제 상세'), ('/refund-requests', '환불 요청 목록'), ('/refund-requests/:id', '환불 요청 상세'), ('/payment-exceptions', '예외 처리함')], '04': [('/shipments', '출고 목록'), ('/shipments/non-order/new', '비주문 출고 만들기'), ('/shipments/:id', '출고 상세')], '05': [('/stocks', '재고 목록'), ('/stocks/:stockId', '재고 상세'), ('/stock-exceptions', '재고 예외 목록'), ('/stock-exceptions/:id', '재고 예외 상세'), ('/stock-recon-runs', '대사 실행')], '06': [('/stock-transfers', '창고 이동 목록'), ('/stock-transfers/:id', '창고 이동 상세'), ('/set-conversions', '세트 풀기·되묶기')], '07': [('/products/styles', '스타일 목록'), ('/products/styles/:styleId', '스타일 상세')], '08': [('/products/styles/:styleId', '스타일 상세의 이미지·수정 검수·판매 상태·세트 구성 구역')], '09': [('/products/price-changes', '가격 변경 요청 목록'), ('/products/price-changes/new', '새 요청'), ('/products/price-changes/:requestNo', '요청 상세')], '10': [('/products/masters/brands', '브랜드'), ('/products/masters/seasons', '시즌'), ('/products/masters/categories', '관리 분류'), ('/products/masters/colors', '컬러')], '11': [('/warehouses', '창고 목록'), ('/warehouses/:id', '창고 상세 (로케이션)'), ('/opening-stocks', '기초 재고 목록'), ('/opening-stocks/new', '기초 재고 입력'), ('/stocks/grade-standards', '재고 등급 기준')], '12': [('/members', '회원 목록'), ('/members/:memberNo', '회원 상세'), ('/members/manual-grades', '수동 등급')], '13': [('/codes', '공통코드·정책값'), ('/business-calendar', '영업일 달력'), ('/vendors', '외부 업체')], '14': [('/batches', '배치 작업'), ('/batches/runs', '실행 이력'), ('/batches/runs/:runId', '실행 상세'), ('/notifications', '발송 조회'), ('/notifications/templates', '알림 템플릿')], '15': [('/admin-users', '관리자 계정 목록'), ('/admin-users/:id', '관리자 계정 상세'), ('/admin-roles', '역할·권한'), ('/admin-roles/review', '권한 정기 점검')], '16': [('/pii-access-logs', '개인정보 접속 기록'), ('/pii-access-logs/review', '접속 기록 점검'), ('/action-logs', '작업 로그'), ('/action-logs/data-changes', '데이터 변경 로그')], '17': [('/stats/sales', '매출 통계'), ('/stats/products', '상품 판매 통계'), ('/stats/members', '회원 통계'), ('/', '홈 오늘 요약 카드')], '18': [('*', '없는 주소 404 (메뉴 틀 안)'), ('(모든 메뉴 화면)', '오류 경계·권한 없음 403·불러오는 중')], '19': [('(목록 + 상세 화면 10개)', '공용 두 칸 배치 Split.module.css')], '23': [('(관리자 쪽 57개)', '공용 상세 카드 묶음·입력 칸 묶음·표 칸 줄바꿈 금지')], '20': [('/stats/members/attribution', '회원 통계 유입 경로')], '21': [('/products/price-changes/upload', '가격 변경 엑셀 업로드')], '22': [('/orders/supply-deadlines', '공급 기한 목록'), ('/', '홈 공급 기한 카드')], '24': [('/shipments/:id', '출고 상세의 되돌리기 줄·송장 재발번'), ('/shipments', '출고 목록 정체 조건'), ('/', '홈 출고 정체 카드')]}

# ---------------------------------------------------------------- 점검한 날 손으로 돌린 결과 (다시 점검하면 고침)
MEASURED = [
    ('타입 검사', '관리자 tsc -b(TypeScript 타입 검사기) 통과 · 고객 tsc --noEmit 통과 (GitHub 51697105282)', True),
    ('린트', '관리자 oxlint(린트 도구) 오류 0·경고 1(관제센터 OpsFrame.tsx, 개발 때 화면 새로 고침에 관한 것) · 고객 eslint(린트 도구) 오류 0·경고 0', True),
    ('운영 빌드', '관리자 vite build(Vite 운영 빌드) 통과 · 고객 next build(Next.js 운영 빌드) 통과', True),
    ('공통 토큰 규칙 (CLAUDE.md 프론트엔드 공통 규칙)', 'CSS Module의 px 글자 크기 0 · #색 코드 0 · 4px 넘는 px 간격 0 (고객 47개, 관리자 36개 파일)', True),
    ('공용 컴포넌트', '공용 컴포넌트 폴더 components/ui의 화면 부품: 고객 7개 · 관리자 27개 (모양만 있는 CSS 파일은 따로)', True),
    ('API 연결', '백엔드 API 404개를 프론트 코드와 대조. 화면이 부르지 않는 것 9개: PG가 부르는 웹훅, 데모 소셜 동의 쪽(주소로 엶), 사진 한 장 통과(화면은 여러 장 통과 API를 씀), AI 6개(도우미 목록, 가상 고객·검증 단계 기록, 에이전트 판 목록·시작, 시험 결과). 1차 업무 API 가운데 화면이 없는 것은 없음', True),
    ('화면 폭', '고객 24개·관리자 79개 화면을 실제 서버에서 1280·768·390px로 엶: 쪽 가로 넘침 0, 콘솔 오류 0, 실패한 요청 0 (Chromium, GitHub 51697105282). 자료가 없어 못 본 상세 4개: 회원, 창고, 유출 대응, 가상 고객 시험', True),
    ('표 칸 낱말 꺾임', '2026-12-19에 잰 것(관리자 23): 짧은 칸 41곳에 td.nowrap(IM-806 B), 긴 문장 칸 2쪽만 남김. 이번에 다시 재지 않음', True),
    ('외부 연결', '글꼴을 우리 서버에서 줌(대기-51 A). 고객 15쪽·관리자 15쪽을 열어 다른 회사로 간 요청 0, 우편번호 창을 열 때만 카카오 (세 브라우저 9건, GitHub 51699398348)', True),
    ('태그 트리', '고객 18개 · 관리자 33개 PDF 모두 있음', True),
]

# ---------------------------------------------------------------- 남은 일
REMAIN = [
    ('사이즈 안내 문구', '관리자가 SKU에 적은 안내 문구(PC-148 A)가 고객 상품 상세에 나오지 않음. 태그 트리 초안은 docs/화면초안_사이즈안내_6번_2026-12-25.md', '작음', '사용자 답 대기 (사이즈안내-1)'),
    ('컬러마다 다른 실측', '서버는 컬러별 실측표를 주지만 화면은 상품 하나의 표만 보임', '작음', '사용자 답 대기 (대기-44)'),
    ('로그인이 풀릴 때 쓰던 글', '내 계정에서 로그인이 풀리면 안의 화면을 떼어 내, 쓰던 반품 신청·내 정보·주소가 사라짐. 코드로만 본 것', '작음', '여덟 번째 묶음에서 고침, 시험 중 (STB-97)'),
]


def build_admin_rows():
    menu = open(os.path.join(ROOT, 'frontend/admin/src/config/menu.ts')).read()
    app = open(os.path.join(ROOT, 'frontend/admin/src/App.tsx')).read()
    items = re.findall(r'\{ code: "(\w+)", name: "([^"]+)", path: "([^"]+)"', menu)
    assert len(items) == 24, f'메뉴 수 {len(items)}'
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
    menu_ts = open(os.path.join(ROOT, 'frontend/admin/src/config/menu.ts')).read()
    if 'RETURNS_PAGE' in open(os.path.join(ROOT, 'frontend/admin/src/App.tsx')).read():
        paths.add(re.search(r'RETURNS_PAGE = \{[^}]*path: "([^"]+)"', menu_ts)[1])   # 메뉴 상수로 적은 경로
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
    total = len(cust) + len(adm) + len(MEASURED) + len(frows) + len(REMAIN)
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
<div class="box"><b>판정</b>: 점검 항목 {total}개 중 {done}개 완료. 1차 필수 화면(고객 {len(cust)}개 화면, 관리자 앱 메뉴 {len(adm_menu)}개와 관리자 화면 {len(adm)}개)은 모두 있고 빌드·린트·타입 검사가 통과한다.
1차 정책명세 조 {len(frows)}개를 화면과 대조하면 화면 있음 {fc.get('화면 있음', 0)}, 서버 규칙·설명 {fc.get('해당 없음', 0)}, 남음 {fleft}(구현 대기 {fc.get('구현 대기', 0)}, 일부 {fc.get('일부', 0)})이다. (원클릭·가상계좌·계좌이체·휴대폰 결제와 현금영수증·송금 환불은 PYC-228 A로 2차).
{'1차 프론트엔드에 남은 일은 없다.' if not REMAIN else f'그 밖의 남은 일은 아래 남은 일 표의 {len(REMAIN)}건이다.'} 주문 OS 기록은 2026-12-20 IM-910 A로 1차에 넣었다. 2026-12-19 API·화면 대조로 찾은 출고 확정 무효·출고 일시 정정 화면은 2026-12-20 관리자 27(IM-907~IM-909)로 만들었다.
1차 프론트엔드를 어디서 닫을지는 사용자가 정한다.</div>
<div class="box"><b>판정 기준</b>: ① 화면이 코드에 있고 메뉴·경로로 들어갈 수 있음 ② 화면마다 태그 트리 PDF와 구현 결정 PDF가 있음(생성기가 파일을 확인) ③ 두 앱이 타입 검사·린트·운영 빌드를 통과
④ 프론트엔드 공통 규칙(토큰·공용 컴포넌트)을 지킴 ⑤ 화면 폭 측정에서 쪽 가로 넘침이 없음(표가 칸 안에서 가로 스크롤되는 것은 의도한 배치라 넘침으로 세지 않음)
⑥ 1차 정책명세 조(백엔드·설계 점검표와 같은 조 목록)마다 그 조를 쓰는 화면을 손으로 적어 대조(articles.py FRONT, 없는 화면 번호면 멈춤). 조 단위로 본 것이라 항마다 화면을 열어 보지는 않았다.</div>

<div class="sec"><h2>1. 고객 사이트 (화면 순서 IM-346 A)</h2>
{table(['화면', '내용', '경로 · 한글 논리명', '구현 결정', '태그 트리', '상태'], cust, [7, 24, 24, 14, 26, 5])}</div>

<div class="sec"><h2>2. 관리자 1차 메뉴 {len(adm_menu)}개 (frontend/admin/src/config/menu.ts, 모두 App.tsx SCREENS에 화면 있음)</h2>
{table(['메뉴 코드', '한글 논리명 (메뉴 이름)', '경로', '화면', '상태'], adm_menu, [24, 30, 22, 16, 8])}</div>

<div class="sec"><h2>3. 관리자 화면 (관리자 01~35)</h2>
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
<h2>7. 1차 수에 세지 않은 화면</h2>
<div class="box">같은 코드에 있지만 위 개수에 넣지 않았다. AI 도우미 창(고객·관리자), AI 사용량·검증 실행 화면은 상품 찾기만 화면이 승인됐고 나머지는 초안이며, 실제 모델로 돌려 본 적이 없다. 고객 화면의 AI는 꺼져 있다.
관제센터 화면 4개(시스템, AI 실행, 실행 상세, 무결성)는 13번 세션이 만들었고 최고 관리자에게만 보인다. 2~4차 화면은 main에 없다.</div>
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
