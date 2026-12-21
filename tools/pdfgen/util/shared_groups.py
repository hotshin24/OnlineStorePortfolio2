# 두 도메인 이상이 쓰는 공통코드 그룹의 소유 도메인은 SYS (공통 CM-3 B). 2026-12-07 회원 C-275·상품 PC-327·주문 OC-350·배송 DC-200 A로 각 도메인 공통코드 문서에 반영.
# 번호(CODE_GROUP_ID, CODE_ID)는 그대로다. 정렬 10 단위·CHECK 적용 칸·차수별 시드는 공통코드 시드 생성기가 일괄 계산한다 (C-275 A 등, 재고 IC-516 A, 창고 WC-13 A).
SHARED_SYS = {'MOBILE_CARRIER': '회원', 'DELIVERY_PLACE': '회원', 'ENTRANCE_ACCESS_METHOD': '회원',
              'TAXATION_TYPE': '상품', 'CONSUMER_WITHDRAWAL_RESTRICTION': '상품', 'BOX_SIZE': '상품', 'STYLE_COMPOSITION_TYPE': '상품', 'PREORDER_SUSPENSION_REASON': '상품',
              'HOLD_RELEASE_REASON': '주문', 'REMOTE_AREA': '주문', 'DELIVERY_SERVICE_TYPE': '배송',
              'SIGNATURE_VERIFICATION_RESULT': '배송',  # 결제도 씀 (공통 명명 정책 2026-12-21 승인 목록: 소유 DLV → SYS)
              'REQUEST_CHANNEL': '주문'}  # 접수 경로: 고객센터 1:1 문의도 씀 (고객센터 CL-47 A, 주문 OC-356 A, 2026-12-10)
SEED_NOTE = ('정렬 10 단위(공통 CM-5 B), 그룹 행의 CHECK 적용 칸(사용 컬럼 단위, CM-14 A), 차수별 시드(CM-24 B)는 이 문서에 칸으로 두지 않고 '
             '공통코드 시드 생성기가 문서 순서 × 10, 정의서 CK 행, 값 차수로 일괄 계산한다 (2026-12-07 회원 C-275 A, 상품 PC-327 A, 주문 OC-350 A, 배송 DC-200 A, 재고 IC-516 A, 창고 WC-13 A).')
def owner(home, gname):
    """재사용 표의 소유 칸: 공유 그룹이면 '(소유 SYS)'를 붙인다"""
    return f'{home} (소유 <code>SYS</code>)' if gname in SHARED_SYS else home
def fmt(fs):
    """ATTR 칸 형식 목록 [(칸 번호, 형식[, 참조 그룹])] → 문장"""
    return 'ATTR 형식: ' + ', '.join(f'`ATTR{n}` `{t}`' + (f'(참조 `{r[0]}`)' if r else '') for n, t, *r in fs) + ' (공통 CM-8 A)'
