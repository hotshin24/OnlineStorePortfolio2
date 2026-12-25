"""구현위치표.tsv를 만든다 (8번, 2026-12-25). 누가 무엇을 어디에 만들었는지 가지의 파일 이름에서 읽는다. 파일 내용 전체를 찾지 않으므로 가볍다(약 20초).
사용 (저장소 루트에서): git fetch; nice -n 15 python3 docs/db/2-4차구현/구현위치표.py
손으로 적는 것은 아래 F뿐이다: 기능, 승인 번호, 담당, 서버 자리, V 번호, 화면 자리, 기대는 것. 가지와 커밋, API, 상태는 읽어서 채운다.
첫 판이다. 승인 번호는 대표 번호만 적었고 하나씩 대조하지 않았다. 원문은 01_승인묶음.md를 본다.
상태: main / next / 다음 판(s2-next-*: 합쳤지만 next에 올리기 전) / 코드(자기 가지에만) / 설계(서버 파일이 아직 없음). DB 시험을 통과했는지는 이 표가 말하지 않는다. runs.tsv를 본다."""
import collections, os, re, subprocess
J = 'backend/src/main/java/com/shop/'; A = 'frontend/admin/src/pages/'; C = 'frontend/customer/src/'
ROOTS = [J[:-1], 'db/migration', A[:-1], C + 'app', C + 'components']
# (기능, 승인 번호, 담당, 서버 파일 정규식(J 뒤), V 번호, 관리자·고객 화면 정규식, 기대는 것)
F = [
 ('2차 회수 (기사 방문 반품)', 'DC-246, DC-267~272, CL-216~219', '16', r'pickup/|admin/api/AdminPickup', '50~59, 73, 78~81', r'pages/pickups/|components/delivery/', '클레임, 택배사 추적'),
 ('회수 분실의 심사와 먼저 환불', 'CL-219, CL-220, CL-234', '16', r'admin/api/AdminLostClaim', '80, 83, 84, 333, 334', '', '회수, 결제 환불. 무게 조건 CL-235는 답 대기'),
 ('배송 추적과 택배사 연동', 'DC-190대', '13', r'delivery/(tracking/|service/ShipmentTracking)|courier/service/TrackingMonitor|admin/api/FakeTracking', '50~53', r'components/delivery/', ''),
 ('배송 사고와 배상 승인', 'DC-281~283', '16', r'courier/service/(Accident|Compensation)|admin/api/AdminAccident(Approval)?Controller', '54, 57, 223, 224, 228', r'pages/accidents/', '클레임. 화면은 13'),
 ('택배 운임표와 도서산간', 'DC-252, DC-255', '16', r'courier/service/(CourierRate|RemoteArea)|admin/api/AdminCourierBasis', '50', '', ''),
 ('할인 정책과 캠페인', 'PM-1~49, PM-187~207', '20', r'promotion/service/(Campaign|DiscountPolicy|DiscountBudget)|promotion/rule|admin/api/Admin(Campaign|DiscountPolicy)C', '61~66, 85, 200, 212', r'pages/discounts/', '화면은 22'),
 ('쿠폰과 쿠폰팩', 'PM-5~15, PM-197', '20', r'promotion/service/Coupon|promotion/api/MeCoupon|admin/api/Admin(CouponPack|MemberCoupon)', '63, 86', r'pages/discounts/(Coupon|MemberCoupon)|account/coupons|components/coupon', '할인 정책. 고객 화면은 21'),
 ('주문의 할인·쿠폰·적립금 적용', 'OC-392~396, PM-21, PYC-254', '16', r'order/discount/', '221, 225, 227', r'components/checkout/', '할인 정책(20), 적립금(28), 임직원 자격(26). 할인 계산은 여기에만 둔다'),
 ('적립금 원장, 소멸, 회수', 'PYC-245, PYC-247, PYC-250, PYC-256', '28', r'payment/point/', '69, 210, 215, 219, 230, 231', r'account/points|components/points', '상품평(18), 주문(16)이 부른다. 고객 화면은 21'),
 ('예치금 원장과 출금', 'PYC-248, PYC-252, PYC-253', '20', r'payment/deposit/', '69, 234, 235', '', '결제 환불'),
 ('결제 환경과 웹훅 한도', '', '20', r'payment/api/WebhookBody|payment/service', '318, 320', '', ''),
 ('임직원 자격과 인증', 'C-330~336, C-351, C-352', '26', r'member/(eligibility|employeelimit)/|admin/api/AdminEmployee', '225, 226, 238, 330~332', '', '회사 이메일 인증. 할인 계산은 16'),
 ('계정 합치기', 'C-337~343', '26', r'member/merge/|admin/api/AdminAccountMerge', '203, 206, 211, 214, 216, 232, 239', '', '적립금·쿠폰·태그의 옮기는 규칙'),
 ('회원 제재', 'C-327', '26', r'member/sanction/|admin/api/AdminSanction', '64, 66, 68', '', ''),
 ('보호자 동의', 'C-341', '15', r'member/service/Guardian|member/api/MeGuardian', '203', '', ''),
 ('수신거부와 회원 개인 설정', 'C-268, C-326', '26', r'member/(setting/|service/Unsubscribe|api/Unsubscribe)', '270~272', r'app/unsubscribe', '화면은 29'),
 ('취향 설정', '3차', '26', r'member/taste/|member/api/MeTaste', '293~295', r'account/taste', '화면은 29'),
 ('찜과 상품 알림', 'C-402', '26', r'member/(wishlist|productalert)/', '99~101, 307, 308', r'account/(wishlist|alerts)|components/(wishlist|alerts)', '화면은 29'),
 ('회원 태그', '3차', '14', r'member/tag/|admin/api/AdminMemberTag', '303~305', '', '계정 합치기'),
 ('서버 장바구니', 'OC-47~55', '26', r'cart/', '273~275', '', '상품, 쿠폰'),
 ('재고 월 마감과 결산 확정', 'AD-63, NS-131', '26', r'closing/|admin/api/AdminStockClosing', '88, 217, 233, 236, 237', '', '정산 마감(20)'),
 ('사은품', 'PM-207', '15', r'', '87, 89', '', '할인 정책. 서버 담당 미정'),
 ('상품평', 'PM-101~, PM-408, PM-432', '18', r'review/|admin/api/AdminReview', '90~94, 117, 276, 277', r'pages/reviews/|account/reviews|components/review', '적립금(28). 화면은 21, 관리자 화면은 22'),
 ('고객센터 문의와 상품 Q&A', 'CL-43~, CL-201~215', '18', r'inquiry/|admin/api/Admin(Inquiry|Question)', '95~98, 105, 278~280, 309', r'pages/inquiries/|account/inquiries|app/inquiry|app/faq|components/inquiry', '고객 화면은 29, 관리자 화면은 22'),
 ('비회원 문의와 개인정보 요구', 'CL-221, CL-229', '14', r'inquiry/api/(GuestInquiry|PrivacyRequest)|admin/api/AdminInquiryLegal', '300~302', r'app/privacy-request', '문의(18)'),
 ('기획전과 공지', 'PM-50~, PM-204', '18', r'display/service/(Exhibition|Notice)|display/audience|admin/api/Admin(Exhibition|Notice)|display/api', '102~104', r'app/(exhibition|notices)|pages/display/', '고객 화면은 29, 관리자 화면은 22'),
 ('메뉴, 메인 편성, 콘텐츠', '3차', '18', r'admin/api/Admin(DisplayMenu|HomePage|DisplayContent)', '281~283, 290~292', r'app/stories|components/(display|home)', '고객 화면은 29'),
 ('검색 사전과 상품 검색', '3차', '18', r'admin/api/AdminSearchDictionary|product/search/', '281, 306', r'app/search|components/search', '검색 품질은 7·13·11'),
 ('원단과 기능성 표시', '3차', '18', r'product/service/(Fabric|Functional|Material|StyleFabric|Composition)|admin/api/Admin(Fabric|StyleMaterial)', '296~298', '', ''),
 ('외부 게시한 사진 관리', 'PC-177', '18', r'product/service/MediaUsage|admin/api/AdminMediaUsage', '284~286', '', ''),
 ('연관 상품', '3차', '18, 26', r'product/(relation/|service/StyleRelation)|admin/api/AdminStyleRelation', '287, 288', r'components/product/', '두 곳에 있으면 하나로 정할 것'),
 ('발주와 협력사', 'WC-201~, WC-415', '19', r'sourcing/|admin/api/AdminSourcing', '130~132, 142, 161', r'pages/(purchase-orders|suppliers)/', '화면은 30'),
 ('생산 계획과 품질', 'WC-415', '19', r'production/|admin/api/AdminProduction', '136~138', r'pages/production/', '발주. 화면은 30'),
 ('입고와 검수', 'WC-145, WC-409', '19', r'warehouse/|admin/api/AdminReceiptC|inventory/service/ProductionInbound', '130, 310~313', r'pages/receipts/', '발주. 화면은 30'),
 ('해외 조달과 통관', 'WC-265, WC-429', '19', r'importing/|admin/api/AdminImport', '136~138', r'pages/importing/', '발주. 화면은 30'),
 ('입고 원가와 부대비', 'WC-68, WC-407', '28', r'landedcost/|admin/api/Admin(ReceiptCost|FreightEstimate)', '133, 152', r'pages/receipt-costs/', '입고, 해외 조달. 화면은 30'),
 ('매입 원장과 협력사 지급', 'WC-263, WC-268, WC-436', '28', r'payable/|admin/api/Admin(SupplierPayment|SupplierBankAccount|VendorReturn)', '133~135, 150, 151, 153~155', r'pages/(payables|vendor-returns)/', '입고 원가. 화면은 30'),
 ('운송 손실 청구', '4차', '28', r'cargoloss/|admin/api/AdminCargoLoss', '162~164', r'pages/cargo-loss/', '해외 조달. 화면은 30'),
 ('운영자재', 'IC-601, IC-602', '19', r'supply/|admin/api/AdminSupply(Purchase|Transfer)?C', '139~141, 156, 160', r'pages/supplies/', '화면은 30'),
 ('매출 인식과 정산 마감', 'WC-14~63, WC-473, WC-474', '20', r'settlement/|admin/api/AdminSettlement', '157~159, 165~167, 314~317, 319, 323', r'pages/settlement/', '결제, 입고 원가, 재고 월 마감. 화면은 30'),
 ('10년 삭제와 개인정보 파기', 'DB 이벤트', '8, 15, 9', r'', '55, 93, 120, 170, 207~209, 228', '', '모든 도메인의 삭제 차례. V228이 마지막 판'),
 ('자동 구매 확정 예정일', 'OC-396~400, DC-277, STB-126', '8(DB), 19(서버)', r'', '47', '', '1차. 서버와 한 묶음. 서버 가지 s19-stb126-late-notice'),
 ('할인 한도', 'STB-123', '20', r'product/service/DiscountLimit|admin/api/AdminDiscountLimit', '46', '', '1차'),
 ('경영 시뮬레이터', 'AI', '11', r'stat/(api/AdminSimulation|service/Sales)', '', r'pages/ai/simulator', ''),
 ('설계 검토 화면', 'AI', '7', r'designreview/', '', r'pages/design-review/', ''),
 ('스키마 확인', '', '13', r'system/schema/', '', '', ''),
]
HEAD = ['기능', '승인 번호', '담당 세션', '가지와 커밋', '서버 자리', 'API', 'DB V 번호', '화면', '기대는 것', '상태']
g = lambda *a: subprocess.run(['git', '-c', 'core.quotepath=off', *a], capture_output=True, text=True, check=True).stdout
def files(b): return {p.split('\t')[1] for p in g('ls-tree', '-r', b, *ROOTS).splitlines()}
def main():
    refs = [l.split('|') for l in g('for-each-ref', '--sort=-committerdate', '--format=%(refname:short)|%(objectname:short)', 'refs/remotes/origin').splitlines()]
    refs = [(b, h) for b, h in refs if re.match(r'origin/(main|next|s\d+-)', b)][:260]
    T = {b: files(b) for b, _h in refs}; H = dict(refs); base = T['origin/main']; nxt = T.get('origin/next', set())
    board = max((b for b in T if re.match(r'origin/s2-next-[a-z]$', b)), key=lambda b: len(T[b]), default=None)
    def pick(rx, own):
        """그 기능의 파일이 가장 많은 가지. 같으면 담당의 가지, 그래도 같으면 최근 것"""
        n = {b: sum(1 for p in T[b] if rx.search(p)) for b in T}; m = max(n.values(), default=0)
        if not m: return None, 0
        c = [b for b, _h in refs if n[b] == m]
        return next((b for o in own for b in c if b.startswith(f'origin/s{o}-')), c[0]), m
    rows, used = [], set()
    for ko, ap, own, srv, v, scr, dep in F:
        o = re.findall(r'\d+', own); rs = re.compile('^' + J + '(' + srv + ')') if srv else None
        b, n = pick(rs, o) if rs else (None, 0)
        sp = sorted(p for p in T[b] if rs.search(p)) if b else []
        used |= {p for p in sp}
        api = []
        for p in sp:
            if not p.endswith('Controller.java'): continue
            m = re.search(r'@RequestMapping\((?:value\s*=\s*|path\s*=\s*)?\{?"([^"]+)"', g('show', f'{b}:{p}')); api.append(m[1] if m else os.path.basename(p)[:-5])
        place = ', '.join(dict.fromkeys(os.path.dirname(p)[len(J):] + ('/' + os.path.basename(p)[:-5] if '/api' in os.path.dirname(p) or n < 6 else '') for p in sp if '/mapper' not in p and '/domain' not in p))
        sb, sn = pick(re.compile('^(' + '|'.join(map(re.escape, (A[:-6], C))) + ').*(' + scr + ')'), [*re.findall(r'(?:화면은|·|, ?관리자 화면은) ?(\d+)', dep), *o]) if scr else (None, 0)
        fr = f'{sn}개 파일 ({sb[7:]} {H[sb]})' if sb else ''
        chk = set(sp) or ({p for p in T[sb] if re.search(scr, p)} if sb else set())
        st = 'main' if chk and chk <= base else 'next' if chk and chk <= nxt else f'다음 판({board[7:]})' if chk and board and chk <= T[board] else '코드' if sp else '설계'
        if st == '설계' and v and not srv: st = 'DB 파일만'
        rows.append([ko, ap, own, f'{b[7:]} {H[b]}' if b else '', place, ', '.join(dict.fromkeys(api)), v, fr, dep, st])
    allj = {p for t in T.values() for p in t if p.startswith(J)} - base - used
    left = collections.Counter('/'.join(p[len(J):].split('/')[:3 if '/api/' in p else 2]) for p in allj if not re.search(r'^(ai|ops|common|DbMigrate)', p[len(J):]))
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '구현위치표.tsv')
    open(out, 'w', encoding='utf-8').write('\n'.join(['\t'.join(HEAD)] + ['\t'.join(r) for r in rows] + [
        '\t'.join(['1차 전체', '', '', 'main', 'docs/db/DDL_백엔드_구현목록.xlsx, docs/pdf/점검표', 'docs/pdf/API/운영_API_목록.pdf', '1~49', '', '여기에 다시 적지 않는다', 'main']),
        '\t'.join(['AI 16개', '', '7', '', 'docs/AI집중개발_과제표.tsv', '', '', '', '여기에 다시 적지 않는다', ''])]) + '\n')
    print(len(rows), '줄. 합친 판', board, H.get(board), '| 표에 없는 새 서버 파일:', dict(left.most_common(40)))
if __name__ == '__main__': main()
