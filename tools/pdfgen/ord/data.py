# 주문 도메인 테이블·컬럼 정의 (제안, 확정 전)
# 근거: 주문 도메인 결정 1-1~10-11 (docs/pdf/결정/주문결정/). 테이블 이름은 모두 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다.
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
AMT = 'DECIMAL(15,0)'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def amt(p, ko, en, desc='', null='N', d='0', ck='CK (>= 0)'):
    return (p, ko, en, AMT, null, d, ck, desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

ITEM_STATUS = '`ORDER_ITEM_STATUS_CD` 값 목록과 같음'

# =========================================================== 장바구니
table(t='ORD_CART', ko='장바구니 상품 (SKU 단위)', en='Shopping Cart Item',
 desc='회원·비회원이 담은 상품. SKU당 1행이고 수량을 가진다. 회원 소유 목록이라 물리 삭제한다.',
 basis='2-1 A, 2-2 A, 2-3 B, 2-4 A, 2-5 A, 2-6 A, 2-7 A, 2-8 A, 선행 9·14, 컬럼 검토 OC-15 B·OC-32 B·OC-34 B·OC-35 A·OC-36 B·OC-37 B·OC-38 B·OC-44·OC-47 B·OC-48 A·OC-49 B·OC-55 B·OC-56 B', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='물리 삭제 (회원 소유 목록, 선행 4). 결제 완료 때 주문한 SKU 행 삭제, 보관 기간(회원 90일, 비회원 30일, 정책값 `ORDER_POLICY.CART_MEMBER_RETENTION`·`ORDER_POLICY.CART_GUEST_RETENTION`, OC-123)이 지나면 배치가 나눠서 삭제',
 part='없음 (10-3 A)', keep='마지막으로 담거나 바꾼 날부터 회원·비회원별 정책값 `ORDER_POLICY.CART_MEMBER_RETENTION`·`ORDER_POLICY.CART_GUEST_RETENTION` 일수 (2-4 A)',
 cols=[
 ('식별·소유자', [
  ('CART_ID','장바구니 상품 고유 식별 번호','Shopping Cart Item Unique Identifier',ID,'N','','PK',''),
  fk('MEMBER_ID','장바구니 소유 회원 식별 번호','Cart Owner Member Identifier','MBR_MEMBER','Y','UK1','회원 장바구니면 채운다. 비회원 키 해시와 둘 중 정확히 하나 (선행 14).'),
  ('GUEST_CART_KEY_HASH','비회원 장바구니 키 해시','Guest Cart Key Hash','BINARY(32)','Y','','UK2','비회원 브라우저·앱에 발급한 무작위 키(UUID)의 SHA-256 해시. 원문은 저장하지 않는다 (선행 5 토큰 규칙, OC-15 B). 키가 충분히 무작위라 HMAC 키는 쓰지 않는다. 로그인하면 회원 행으로 옮기고 지운다 (2-2 A). 비회원 장바구니 주문이면 같은 값을 `ORD_ORDER_SUPPLEMENT.GUEST_CART_KEY_HASH`에 복사한다 (OC-31 B).'),
 ]),
 ('담은 상품', [
  fk('SKU_ID','담은 상품 SKU 식별 번호','Cart SKU Identifier','PRD_SKU','N','UK1','옵션을 바꾸면 UPDATE하고, 바꾼 SKU가 이미 있으면 그 행에 수량을 더한 뒤 원래 행을 지운다 (2-7 A).'),
  ('ITEM_QTY','담은 수량','Cart Item Quantity','INT','N','1','CK (1~99)','같은 SKU를 다시 담으면 더한다 (2-1 A). 1회 주문 한도는 주문 때 다시 검사 (8-1).'),
  amt('ADDED_SALE_PRICE_AMT','담을 때 판매가 (안내용)','Sale Price When Added (For Notice)','컬러 판매가 + SKU 추가 금액. 판매가 인하 안내용이고 주문 가격이 아니다. 옵션을 바꾸면 새 SKU의 현재 가격으로, 같은 SKU를 다시 담으면 그때 가격으로 바꾼다 (2-3 B, 2-7 A, OC-41 B).', ck='CK (>= 0, 10원 단위)'),
  amt('ADDED_DISPLAY_PRICE_AMT','담을 때 표시 가격 (즉시 할인 반영, 안내용)','Display Price When Added (For Notice)','담을 때 판매가에서 모든 고객에게 같은 즉시 할인 프로모션(타임특가 등)을 뺀 가격. 쿠폰·등급·임직원 할인과 적립금은 넣지 않는다. "담았을 때보다 n% 할인" 안내와 가격 인하 알림의 기준이다. 판매가와 바꾸는 시점이 같다 (OC-37 B, OC-41 B).', ck='CK (>= 0, <= `ADDED_SALE_PRICE_AMT`)'),
  ('ADDED_THUMBNAIL_URL','담을 때 썸네일 경로','Thumbnail Path When Added','VARCHAR(500)','Y','','','담는 SKU 컬러의 썸네일(`PRD_STYLE_MEDIA` 유형 `THUMBNAIL`, 컬러 행이 없으면 공통 행) 저장소 상대 경로. 썸네일이 없으면 NULL. 옵션을 바꾸거나 같은 SKU를 다시 담으면 그때 썸네일로 바꾼다. 상품명·옵션명은 저장하지 않고 열 때 읽는다. 상품 쪽 파일 원본 보관(6개월, 상품 결정 44 B)보다 장바구니 보관 기간이 길면 파일이 먼저 지워질 수 있고, 그때는 화면에 "이미지 없음"으로 보인다 (OC-47 B).'),
  ('ADDED_SHIPMENT_EXPECTED_DT','담을 때 출고 예정 시작 일자','Shipment Expected Start Date When Added','DATE','Y','','','예약판매 상품이면 담을 때 상품의 `SHIPMENT_EXPECTED_START_DT`를 복사한다. 예약판매가 아니면 NULL. 옵션을 바꾸거나 같은 SKU를 다시 담으면 그때 값으로 바꾼다. 열 때 현재 예정일이 이 값보다 늦으면 "발송 예정일이 늦어졌어요"라고 화면에 안내한다 (알림 발송 없음). 법정 공급 시기 고지는 주문 때 한다 (3-9 A, 8-4 A, OC-55 B).'),
  ('ADDED_SHIPMENT_EXPECTED_END_DT','담을 때 출고 예정 마지막 일자','Shipment Expected End Date When Added','DATE','Y','','','"12월 2주 차부터 순차 출고" 같은 범위의 마지막 일자. 상품의 `SHIPMENT_EXPECTED_END_DT`를 복사하고, 마지막 일자만 늦어져도 안내한다. NULL이면 하루 (상품 PC-44 A, OC-56 B).'),
 ]),
 ('담은 경로', [
  ('ADDED_SOURCE_TYPE_CD','담은 경로 유형 코드','Added Source Type Code','VARCHAR(20)','N',"'DIRECT'",'CK (값 목록)','어디에서 담았는지. 기획전별 매출과 크리에이터·제휴 수수료 정산처럼 돈이 걸린 계산에 쓴다. 검색·추천 같은 나머지 경로는 `DIRECT`로 두고 외부 분석 도구가 맡는다 (선행 12, OC-34 B, OC-35 A). 같은 SKU를 다른 경로로 다시 담으면 유형과 대상 FK를 마지막 경로로 바꾼다 (OC-44). 주문하면 주문 상품에 복사한다.'),
  ('EXHIBITION_ID','담은 기획전 식별 번호','Added Exhibition Identifier',ID,'Y','','FK → `PRM_EXHIBITION`, CK (테이블 수준)','유형이 `EXHIBITION`일 때만 채운다. 기획전 `PRM_EXHIBITION`을 가리키는 FK다(전시 PM-87 A, OC-352 A). 기획전을 지우는 배치가 먼저 이 칸을 비우고 담은 경로를 `DIRECT`로 바꾼다 (OC-36 B, OC-345 A).'),
  ('DISPLAY_CONTENT_ID','담은 전시 콘텐츠 식별 번호','Added Display Content Identifier',ID,'Y','','FK → `PRM_DISPLAY_CONTENT`, CK (테이블 수준)','유형이 `CONTENT`(스냅·코디 콘텐츠)일 때만 채운다. 전시 콘텐츠 `PRM_DISPLAY_CONTENT`를 가리키는 FK다(전시 PM-87 A, OC-352 A). 콘텐츠를 지우는 배치가 먼저 이 칸을 비우고 담은 경로를 `DIRECT`로 바꾼다 (OC-36 B).'),
  ('AFFILIATE_ID','담은 크리에이터·제휴처 식별 번호','Added Affiliate Identifier',ID,'Y','','FK → `SCM_SETTLEMENT_AFFILIATE`, CK (테이블 수준)','유형이 `AFFILIATE`일 때만 채운다. 정산의 제휴처 마스터 `SCM_SETTLEMENT_AFFILIATE`(4차)를 가리키는 FK다(제약은 4차, 차수-8 A). 제휴처는 계약이 끝나도 논리 삭제로 행이 남고 개인정보만 지우므로 이 칸을 비우지 않는다 (정산 WC-38 A·WC-56 A, OC-360 A, OC-36 B)'),
 ]),
 ('쿠폰 선택', [
  fk('SELECTED_MEMBER_COUPON_ID','장바구니에서 고른 회원 쿠폰 식별 번호','Selected Member Coupon Identifier','PRM_MEMBER_COUPON','Y','UK, CK (테이블 수준)','상품 행에서 "쿠폰 사용"으로 고른 쿠폰. 고른 것을 기억할 뿐 확보가 아니고, 확보는 결제 대기 주문을 만들 때 한다 (1-4 A). 한 쿠폰을 두 행에 쓰지 못하게 단일 컬럼 UK를 건다 (NULL은 비교하지 않음). 비회원 행은 NULL. 쿠폰이 만료되거나 다른 주문에 쓰이거나 옵션을 바꾸면 NULL로 돌리고, 주문서에서 다시 검사한다 (OC-38 B). 장바구니는 열 때 쓸 수 없는 쿠폰을 정리하고(프로모션 PM-15 B), 쿠폰을 지우기 전에 이 칸을 먼저 비운다 (OC-343 A).'),
 ]),
 ('보관 기간', [
  ('LAST_CART_ACTIVITY_AT','마지막으로 담거나 바꾼 일시','Last Cart Activity At',TS,'N','CURRENT_TIMESTAMP(6)','IX','보관 기간 계산 기준. 이 일시부터 회원 90일, 비회원 30일(정책값 `ORDER_POLICY.CART_MEMBER_RETENTION`·`ORDER_POLICY.CART_GUEST_RETENTION`, OC-123)이 지나면 정리 배치가 지운다. 열어 보기만 한 것은 넣지 않는다 (2-4 A).'),
 ]),
 ('가격 인하 알림', [
  ('PRICE_DROP_NOTIFIED_AT','가격 인하 알림 발송 일시','Price Drop Notified At',TS,'Y','','','"담은 상품이 할인 중이에요" 알림을 보낸 시각. 광고성 정보 수신 동의(`MBR_CONSENT`, 정보통신망법 50조)가 있는 회원에게만 보낸다. 비회원 행은 보내지 않는다. 발송 기록 자체는 알림 도메인에 남는다 (OC-32 B).'),
  amt('PRICE_DROP_NOTIFIED_PRICE_AMT','가격 인하 알림 기준 표시 가격','Price Drop Notified Display Price','알림을 보낼 때의 현재 표시 가격(즉시 할인 반영). 다음 알림은 현재 표시 가격이 이 값보다 낮을 때만 보낸다. 처음 알림은 `ADDED_DISPLAY_PRICE_AMT`보다 낮을 때 보낸다. 옵션을 바꾸거나 같은 SKU를 다시 담으면 두 컬럼을 NULL로 돌린다 (OC-32 B, OC-37 B, OC-41 B).', null='Y', d=''),
 ]),
 ('재입고 알림', [
  yn('RESTOCK_REQUESTED_YN','재입고 알림 신청 여부','Restock Notification Requested Flag','N','품절 행의 "재입고 알림 신청" 버튼 표시용. 원본은 회원 도메인 `MBR_PRODUCT_NOTIFICATION_REQUEST`이고 이 값은 사본이다. 장바구니나 상품 상세에서 신청하면 같은 트랜잭션에서 Y, 신청 행이 지워지면(회원 취소, 단종, 휴면 전환, 탈퇴 확정, 발송 30일 뒤, 신청 90일 뒤) 같은 처리에서 그 회원·SKU 행을 N으로 돌린다. 옵션을 바꾸면 새 SKU로 다시 계산한다. 비회원 행은 N (신청은 회원만, 비회원이 누르면 로그인 안내, OC-49 B, OC-50 A).'),
 ]),
 ],
 idx=['UK `UK_ORD_CART_MEMBER_ID_SKU_ID` (`MEMBER_ID`, `SKU_ID`) (회원 행, 회원 FK 인덱스를 겸함, 2-1 A, OC-251 A)',
      'UK `UK_ORD_CART_GUEST_CART_KEY_HASH_SKU_ID` (`GUEST_CART_KEY_HASH`, `SKU_ID`) (비회원 행, 비회원 조회·병합·결제 완료 정리를 겸함, 2-1 A, OC-251 A). '
      '회원 ID와 비회원 키 중 하나만 값이 있어(CHECK), 각 UK는 다른 쪽 행을 NULL로 건너뛰고 자기 쪽 행만 막는다. 세 컬럼 UK 하나로는 MySQL에서 모든 행에 NULL이 있어 아무것도 막지 못한다',
      'UK `UK_ORD_CART_SELECTED_MEMBER_COUPON_ID` (한 쿠폰은 한 행에만, OC-38 B)', 'IX `IX_ORD_CART_LAST_CART_ACTIVITY_AT` (정리 배치, 10-5 A)', 'IX `IX_ORD_CART_SKU_ID` (FK)',
      'IX `IX_ORD_CART_EXHIBITION_ID`, `IX_ORD_CART_DISPLAY_CONTENT_ID` (FK, 기획전·콘텐츠 삭제 배치가 비울 행 찾기, OC-352 A)', 'IX `IX_ORD_CART_AFFILIATE_ID` (FK, OC-360 A)'],
 check=['`MEMBER_ID`와 `GUEST_CART_KEY_HASH` 중 정확히 하나만 NOT NULL (선행 14)',
        '`PRICE_DROP_NOTIFIED_AT`과 `PRICE_DROP_NOTIFIED_PRICE_AMT`는 함께 NULL이거나 함께 NOT NULL (OC-32 B)',
        '`ADDED_SOURCE_TYPE_CD`에 맞는 FK 하나만 NOT NULL: `EXHIBITION` → `EXHIBITION_ID`, `CONTENT` → `DISPLAY_CONTENT_ID`, `AFFILIATE` → `AFFILIATE_ID`, `DIRECT` → 셋 다 NULL (OC-34 B, OC-36 B)',
        '`GUEST_CART_KEY_HASH` NOT NULL이면 `SELECTED_MEMBER_COUPON_ID` IS NULL (비회원은 쿠폰 없음, OC-38 B)',
        '`GUEST_CART_KEY_HASH` NOT NULL이면 `RESTOCK_REQUESTED_YN` = N (재입고 알림은 회원만, OC-50 A)',
        '`ADDED_SHIPMENT_EXPECTED_END_DT` IS NULL 또는 `ADDED_SHIPMENT_EXPECTED_DT` NOT NULL이고 `ADDED_SHIPMENT_EXPECTED_END_DT >= ADDED_SHIPMENT_EXPECTED_DT` (OC-56 B)'])

# =========================================================== 주문
table(t='ORD_ORDER', ko='주문', en='Order',
 desc='주문 1건의 처리 정보(식별, 상태·보류, 주문 구분, 주문 채널, 금액). "결제하기"를 누르면 결제 대기로 만들고 결제 완료·만료로 바꾼다 (3-1 A). 결제 뒤 금액은 바꾸지 않는다 (6-2 A). '
  '배송지·법정 확인·유입은 `ORD_ORDER_DETAIL`(모든 주문), 주문 당시 회원 스냅샷은 `ORD_MEMBER_ORDER_DETAIL`(회원 주문), 주문자 연락처와 비회원 본인인증·조회 비밀번호는 `ORD_GUEST_ORDER_DETAIL`(비회원 주문), 선물·미성년 주문 정보와 사은품은 `ORD_ORDER_SUPPLEMENT`에 둔다 (2026-12-01 OC-129 A, OC-130 B, OC-227 B, OC-228 C, 사용자 지시로 규칙 5 예외, 사은품은 OC-139 A). 회원 주문의 주문자 이름·연락처는 저장하지 않고 `MBR_MEMBER`를 읽는다 (OC-227 B).',
 basis='1-1 A, 3-1~3-9, 4-1 A, 5-4 B, 5-5 A, 5-7 A, 5-8 B, 5-10 A, 6-1 A, 6-6 A, 6-7 A, 7-1 A, 7-6 A, 7-7 A, 8-3 A, 9-1~9-5, 10-1 A, 10-6 A, 10-7 A, 10-11 A, 컬럼 검토 OC-16·OC-18~OC-20·OC-22·OC-23 A, 분리 OC-129 A·OC-130 B·OC-227 B·OC-228 C, 주문 채널 3-6 B·2-9 A·선행 10(OC-136 A)',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=('상태 코드로 처리. 결제 만료 주문은 정책값 `ORDER_POLICY.EXPIRED_ORDER_RETENTION_PERIOD` 일수 뒤 자식 행과 함께 물리 삭제 (3-5 A). 그 밖은 주문 일시 기준 10년이 지나면 매달 배치가 자식 테이블부터 나눠서 DELETE한다 '
        '(OC-254 A, 10-10 C의 파티션 제거를 바꿈). 지우기 전에 주문번호를 `SYS_RETIRED_KEY`로 옮긴다'),
 part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='행: 주문 월 + 10년. 개인정보 컬럼과 보유 컬럼은 `ORD_ORDER_DETAIL`에 있다 (OC-133 B)',
 cols=[
 ('식별', [
  ('ORDER_ID','주문 ID','Order Unique Identifier',ID,'N','','PK',''),
  ('ORDER_NO','주문번호','Order Number (Customer-Facing Business Key)','VARCHAR(15)','N','','UK, CK (형식)','주문 일자 8자리 + 하이픈 + 무작위 6자리 (예: `20261124-K3F8QZ`), 하이픈 포함 15자로 저장. 무작위 부분은 영문 대문자·숫자에서 헷갈리는 글자(0, O, 1, I, L)를 뺀 31개 문자. CK 형식: `^[0-9]{8}-[2-9A-HJKMNP-Z]{6}$`. 앞 8자리는 한국 시간 기준 `ORDERED_AT`의 일자다 (OC-67 A). UK 충돌 때 다시 만든다. 재사용하지 않는다 (3-2 B, 선행 4, OC-59 A).'),
  ('ORDER_REQUEST_KEY_VAL','주문 요청 중복 방지 키','Order Request Idempotency Key Value','VARCHAR(64)','N','','UK','주문서 화면이 발급한 무작위 값. 더블클릭·재시도로 같은 주문이 두 번 생기지 않게 한다 (3-3 A, 선행 9). 같은 키로 다시 오면 내용 해시를 비교해 같으면 기존 주문을 돌려주고 다르면 오류를 낸다 (OC-66 B).'),
  ('ORDER_REQUEST_CONTENT_HASH','주문 요청 내용 해시','Order Request Content Hash','BINARY(32)','N','','','주문 요청 내용(주문 상품 SKU·수량, 선택 쿠폰, 적립금·예치금 사용액, 결제 금액)을 정해진 순서로 이어 SHA-256으로 계산한다. 서버가 다시 계산한 값이 아니라 클라이언트가 보낸 값(화면에 보인 예상 결제 금액 포함)으로 계산한다. 개인정보(배송지·연락처)는 넣지 않으므로 같은 키로 배송지만 바꾼 재시도는 기존 주문을 돌려받는다 (배송지는 결제 뒤에도 바꿀 수 있어 감수, OC-81 A). 같은 요청 키로 내용이 다른 요청을 막는 데만 쓴다 (OC-66 B).'),
  ('ORIGINAL_ORDER_ID','원주문 ID','Original Order Identifier',ID,'Y','','IX (FK 없음)','가격이 다른 옵션으로 바꾸려고 부분 취소한 뒤 새로 만든 주문이면 원래 주문 ID (OC-21 A). 고객센터 연결 조회와 쿠폰·적립금 재적용 추적에 쓴다. 자기 참조 FK 없이 값으로 둔다. 처음에는 10년 파티션 제거를 막아서였고(OC-77 B), 파티션을 없앤 뒤에도(OC-254 A) 10년 삭제 배치가 원주문을 먼저 지울 수 있게 값 참조로 둔다. 원주문이 있는지와 자기 자신을 가리키지 않는지는 매일 검증 배치가 확인하고(OC-253 A, MySQL CHECK는 `AUTO_INCREMENT` 컬럼을 쓸 수 없다), 원주문이 지워지면 링크가 끊긴 것으로 본다 (OC-65 A → OC-77 B).'),
 ]),
 ('상태·보류', [
  ('ORDER_STATUS_CD','주문 상태 코드','Order Status Code (Summary of Item Statuses)','VARCHAR(30)','N',"'PAYMENT_PENDING'",'CK (값 목록)','원천은 주문 상품 상태이고, 같은 트랜잭션에서 다시 계산한다 (7-1 A). 주문 상품 상태를 바꾸는 트랜잭션은 먼저 이 주문 행을 `SELECT … FOR UPDATE`로 잠그고, 재계산 때 `ROW_VER`도 올린다 (OC-71 A). 값은 판정 순서(값 설명의 "판정 n") 1부터 처음 맞는 값을 쓴다. 판정 5의 진행 순서는 결제 완료 < 출고 요청 < 출고 < 배송 완료이고, 화면 정렬 번호를 판정 근거로 쓰지 않는다. 보류 '
    '걸기·풀기(배송 출고 요청 보류·해제와 함께, OC-239 A), 결제 승인 선점(OC-258 A)·승인 응답과 만료 배치도 이 행을 먼저 잠그고 보류 여부·상태를 다시 확인한다 (OC-71 A). 매일 검증 배치도 같은 순서로 다시 계산해 비교한다 (OC-60 C, OC-61 C, OC-62 B).'),
  ('ORDERED_AT','주문 일시','Ordered At',TS,'N','CURRENT_TIMESTAMP(6)','','결제 대기 주문을 만든 시각. 10년 삭제 배치의 기준 (OC-254 A). 임직원 할인 연도와 구매 한도 하루의 기준 (6-9 A, 8-1 A).'),
  ('PAYMENT_DUE_AT','결제 기한 일시','Payment Due At',TS,'N','','CK (테이블 수준)','주문 일시 + 결제 수단별 기한(정책값 `ORDER_POLICY.PAYMENT_DUE_{수단}`). 가상계좌는 PG 입금 기한에 맞춘다 (3-4 A). 수단을 정하지 않고 연 통합 결제창 주문은 공통 기한(정책값 `ORDER_POLICY.PAYMENT_DUE_DEFAULT`)으로 채우고, 창에서 가상계좌가 발급되면 그 트랜잭션에서 PG 입금 기한으로 고친다. 만료 배치는 주문 행을 잠근 뒤 이 값을 다시 읽는다 (OC-241 A).'),
  ('PAYMENT_COMPLETED_AT','결제 완료 일시','Payment Completed At',TS,'Y','','',''),
  ('PAYMENT_EXPIRED_AT','결제 만료 처리 일시','Payment Expired At',TS,'Y','','','결제 만료 처리 일시. 기한 경과(배치), 결제 시도 상한 도달, 같은 회원·장바구니로 새 주문을 만든 경우(이전 결제 대기 주문) 즉시 만료시킨 시각이다. PG 승인 실패·결제창 이탈은 만료하지 않고 결제 대기로 두어 기한 안에서 같은 주문으로 다시 결제한다(예약 유지, OC-240 A, 결제 PYC-33 A). 시도 상한 만료는 마지막 허용 시도가 최종 실패·만료로 끝나는 트랜잭션에서 한다. 승인 요청을 보낸 인증 완료·결과 불명 결제가 있는 '
    '주문은 기한 경과·시도 상한·새 주문 대체 어느 경로로도 만료하지 않고, 주문 행을 잠근 뒤 다시 확인한다 (OC-246 A). 가상계좌는 실패가 확인되지 않아 기한을 기다린다. 가상계좌 주문을 새 주문으로 대체할 때는 PG에 계좌 발급 취소를 먼저 요청해 성공하면 즉시 만료시키고, 실패하면 기한까지 결제 대기로 둔다 (기한 뒤 입금은 3-4 A대로 환불, OC-80 C). 사유는 주문 상품 상태 이력의 사유 코드로 남긴다 (OC-69 B 변경, '
    'OC-240 A, 3-5 A). 결제 만료 주문의 보존 기산일 (10-9 B).'),
  ('HOLD_YN','보류 여부','Order Hold Flag (Current)','CHAR(1)','N','','생성 컬럼 (VIRTUAL)','`GENERATED ALWAYS AS (CASE WHEN HELD_AT IS NOT NULL AND HOLD_RELEASED_AT IS NULL THEN \'Y\' ELSE \'N\' END) VIRTUAL`. 애플리케이션은 값을 쓰지 않는다 (OC-73 B). Y이면 출고하지 않는다. 상태와 따로 둔다 (7-6 A). 보류 컬럼은 마지막 보류를 남기고, 걸고 푼 기록은 모두 `ORD_ORDER_RECORD`에 남는다 (OC-16 A, OC-72 A, OC-144 A).'),
  ('HOLD_REASON_CD','마지막 보류 사유 코드','Order Hold Reason Code (Last Hold)','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','풀어도 지우지 않는다 (OC-72 A).'),
  ('HELD_AT','마지막 보류 일시','Order Hold At (Last Hold)',TS,'Y','','CK (테이블 수준)','풀어도 지우지 않는다. 다시 보류하면 새 일시로 바꾼다 (OC-72 A). 보류는 출고 전 상품이 남은 주문에만 걸 수 있고, 거는 순간 애플리케이션이 검사한다 (OC-74 B).'),
  ('HOLD_RELEASED_AT','마지막 보류 해제 일시','Order Hold Released At (Last Hold)',TS,'Y','','CK (테이블 수준)','풀면 채우고, 다시 보류하면 NULL로 돌린다 (OC-72 A). 보류 중에 주문 상태가 끝 상태(완료, 전체 취소, 전체 반품, 취소·반품 종료)가 되면 같은 트랜잭션에서 자동으로 채우고 해제 사유 `ORDER_CLOSED`를 넣는다(주문 처리 기록에도 같은 사유, OC-79 A, OC-124 C).'),
  ('HOLD_RELEASE_REASON_CD','마지막 보류 해제 사유 코드','Order Hold Release Reason Code (Last Hold)','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','보류를 푼 이유. 해제 일시와 함께 채우고, 다시 보류하면 함께 NULL로 돌린다 (OC-124 C). 1차에도 주문 처리 기록 해제 행에 남긴다(2026-12-13 OC-376 A·OC-377 A로 처리 기록을 1차로 당김, 그전에는 이 컬럼에만 남았다). 값 그룹은 배송도 써서 공통코드 소유 `SYS` (공통 CM-3 B, OC-350 A).'),
  fk('HOLD_RELEASED_BY_ADMIN_USER_ID','마지막 보류 해제 관리자 ID','Order Hold Releasing Administrator Identifier (Last Hold)','SYS_ADMIN_USER','Y','','보류를 푼 관리자 (`SYS_ADMIN_USER.ADMIN_USER_ID`, 관리자 AD-1 A, OC-346 A). 주문 종료로 자동 해제(`ORDER_CLOSED`)되면 NULL. 다시 보류하면 NULL로 돌린다. 관리자가 아닌 주체(고객 등)가 푸는 경로를 둘지는 보류 화면을 정할 때 본다 [확인 필요] (OC-124 C).'),
 ]),
 ('주문자·주문 구분', [  # 구분 여부 3개는 주문에 남긴다 (OC-130 B)
  fk('MEMBER_ID','회원 ID','Ordering Member Identifier','MBR_MEMBER','Y','IX','비회원 주문은 NULL (선행 14). 비회원 주문을 회원에 연결하면 채운다 (9-2 A). 잘못 연결된 주문은 연결 일시·방식과 함께 NULL로 되돌리고 주문 처리 기록에 `MEMBER_UNLINK`로 남긴다. 연결된 주문에는 적립금과 등급 실적을 주지 않는다 (OC-89 A).'),
  yn('GUEST_ORDER_YN','비회원 주문 여부','Guest Order Flag','N','주문할 때 비회원이었으면 Y. 회원에 연결해도 바꾸지 않는다 (9-2 A, OC-230 A). Y이면 `ORD_GUEST_ORDER_DETAIL`, N이면 `ORD_MEMBER_ORDER_DETAIL` 행이 하나 있다 (테이블 간 조건, OC-131 A, OC-229 A).'),
  yn('GIFT_ORDER_YN','선물 주문 여부','Gift Order Flag','N','받는 사람이 배송지를 입력하는 주문 (4-6 B, 회원 34-3). Y이면 `ORD_ORDER_SUPPLEMENT` 행이 있다 (테이블 간 조건, OC-131 A). 구매 수량 한도가 있는 상품(한정판, 8-1 A)은 선물 주문에 담을 수 없다 (OC-5 A, 애플리케이션 검사).'),
  yn('MINOR_ORDER_YN','미성년 회원 주문 여부','Minor Member Order Flag','N','주문 때 생년월일로 계산. 비회원은 본인인증 결과가 만 19세 미만이면 주문할 수 없으므로(정책명세 제52조, 회원 C-85 B) 비회원 주문은 언제나 N (9-3 A). Y이면 `ORD_ORDER_SUPPLEMENT` 행이 있다 (테이블 간 조건, OC-131 A). 1차는 미성년 주문을 주문 생성 전에 막아 언제나 N (1차-7 A).'),
 ]),
 ('주문 채널', [  # 주문 유입 정보에서 옮김 (OC-136 A, OC-138 B)
  ('SALES_CHANNEL_CD','판매 채널 코드','Order Sales Channel Code','VARCHAR(20)','N','','CK (PC/MOBILE_WEB/APP)','선행 10. 주문 유입 정보 테이블을 없애고 주문으로 옮겼다 (OC-136 A).'),
  ('ORDER_ENTRY_PATH_CD','주문 진입 경로 코드','Order Entry Path Code','VARCHAR(20)','N','','CK (값 목록)','장바구니 주문 / 바로 구매 (2-9 A). 1차에는 장바구니 테이블이 없어 `CART`는 고객 앱의 브라우저 장바구니에서 주문한 경우다 (OC-366 A).'),
  ('OS_CD','기기 OS 코드','Order Device Operating System Code','VARCHAR(20)','Y','','','회원 OS 코드 그룹을 함께 쓴다.'),
 ]),
 ('금액·세금계산서', [
  amt('PAYMENT_AMT','최종 결제 금액','Final Payment Amount','PG 결제 금액 합계와 같다. 0원 주문은 받지 않는다 (3-8 C). 최소 결제 금액은 애플리케이션 검사. 결제 뒤에는 바꾸지 않는다 (6-2 A). 환불 합계가 이 금액을 넘지 않는지는 클레임 확정 때 주문 행을 잠그고 검사한다 (OC-95 B).', d='', ck='CK (> 0), CK (테이블 수준)'),
  amt('PRODUCT_TOTAL_AMT','상품 금액 합계','Product Amount Total','주문 상품 `PRODUCT_AMT`(단가 = 판매가 + SKU 추가 금액, × 주문 수량)의 합. 정가 기준이 아니다 (6-1 A, 6-3 A).'),
  amt('COUPON_DISCOUNT_AMT','쿠폰 할인 합계','Coupon Discount Total','주문 상품 상품 쿠폰 할인액 + 장바구니 쿠폰 할인액의 합. 매일 검증한다 (OC-18 A, OC-156 A, 6-10 A).'),
  amt('PROMOTION_DISCOUNT_AMT','프로모션 할인 합계','Promotion Discount Total','주문 상품 프로모션 할인액의 합 (OC-156 A).'),
  amt('GRADE_DISCOUNT_AMT','등급 할인 합계','Grade Discount Total','주문 상품 등급 할인액의 합 (OC-156 A).'),
  amt('EMPLOYEE_DISCOUNT_AMT','임직원 할인 합계','Employee Discount Total','주문 상품 임직원 할인액의 합. 연도 한도 행에 더한다 (6-9 A, OC-156 A).'),
  amt('POINT_USED_AMT','적립금 사용 금액','Point Used Amount','주문 상품 구매 적립·기타 적립 적립금 사용액의 합 (OC-26 A, OC-156 A).'),
  amt('DEPOSIT_USED_AMT','예치금 사용 금액','Deposit Used Amount','주문 상품 예치금 사용액의 합 (OC-156 A).'),
  amt('BASE_DELIVERY_FEE_AMT','기본 배송비','Base Delivery Fee','주문 생성 때 정책값 `ORDER_POLICY.BASE_DELIVERY_FEE`를 복사한 주문 당시 값 (공통 CM-36 A).',),
  amt('REMOTE_AREA_DELIVERY_FEE_AMT','도서산간 추가 배송비','Remote Area Additional Delivery Fee'),
  amt('DELIVERY_FEE_DISCOUNT_AMT','배송비 할인 금액','Delivery Fee Discount','상품에 나누지 않는다 (6-6 A). 무료배송 기준을 넘으면 기본 배송비는 정책 금액 그대로 두고 같은 금액을 여기에 사유 `FREE_THRESHOLD`로 기록한다. 부분 반품으로 기준이 깨지면 청구할 금액이 기본 배송비에 남는다 (OC-96 A).'),
  ('DELIVERY_FEE_DISCOUNT_REASON_CD','배송비 할인 사유 코드','Delivery Fee Discount Reason Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','배송비 할인이 있으면 필수. 주문 하나에 출처는 하나이고, 무료배송 기준을 넘은 주문에는 무료배송 쿠폰을 쓰지 않게 애플리케이션이 막는다. 전체 취소 때 돌려줄 쿠폰, 부분 반품 때 배송비 청구 여부, 정산 부담 주체를 이 값으로 판단한다 (OC-93 A). 등급 무료배송 회원은 기준을 넘어도 `GRADE_BENEFIT`로 기록한다 (OC-267 A).'),
  fk('DELIVERY_FEE_MEMBER_COUPON_ID','배송비 할인 회원 쿠폰 ID','Delivery Fee Discount Member Coupon Identifier','PRM_MEMBER_COUPON','Y','IX, CK (테이블 수준)','사유가 `COUPON`일 때만 (OC-10, OC-93 A). 부모가 2차라 FK 제약은 2차 (1차-6 A). 이 주문이 가리키는 쿠폰은 사용되지 않았어도 주문 10년 삭제 때 함께 지운다 (OC-343 A, OC-344 A, 프로모션 PM-48 A).'),
  amt('FREE_DELIVERY_THRESHOLD_AMT','주문 당시 무료배송 기준 금액','Free Delivery Threshold at Order','주문 당시 무료배송 기준 (6-6 A). NULL이면 주문 당시 기준이 없었다. 비교 금액은 상품 금액 − 상품 할인(쿠폰·프로모션·등급·임직원)이고, 적립금·예치금은 결제 수단이라 빼지 않는다. 부분 반품 때도 남은 상품으로 같은 식을 쓴다 (OC-97 A). 1차 청약철회 반품으로 기준 아래가 되면 면제받은 기본 배송비를 그 반품 환불에서 한 번 뺀다 (OC-373 B).', null='Y', d=''),
  amt('RETURN_DELIVERY_FEE_AMT','주문 당시 반품 배송비 (편도)','Return Delivery Fee at Order (One Way)','주문 전에 표시한 단순 변심 반품 비용 (전자상거래법 13조, 18조 9항). 교환은 편도 × 2. 도서산간이면 `REMOTE_AREA_DELIVERY_FEE_AMT`를 더한다 [가정: 반품도 같은 추가비]. 클레임이 청구 기준으로 쓴다 (OC-94 A). 주문 생성 때 정책값 `ORDER_POLICY.RETURN_DELIVERY_FEE`를 복사한다 (공통 CM-36 A).'),
  amt('PG_TAXABLE_AMT','PG 요청 과세 금액 (부가세 포함)','PG Requested Taxable Amount (VAT Included)','PG 결제 요청에 보낸 과세 금액 (6-7 A). 세금 신고 기준 과세 금액이 아니다. 예치금·적립금 결제분의 과세 처리와 신고 기준 금액은 정산(`STL`)에서 계산한다 (OC-19 A). [확인 필요: 세무]'),
  amt('PG_VAT_AMT','PG 요청 부가세','PG Requested Value Added Tax Amount','PG 요청 과세 금액 × 10/110, 원 미만 버림 (6-7 A).'),
  amt('PG_TAX_EXEMPT_AMT','PG 요청 면세 금액','PG Requested Tax Exempt Amount','OC-19 A.'),
  yn('TAX_INVOICE_REQUESTED_YN','세금계산서 발급 요청 여부','Tax Invoice Requested Flag','N','사업자 고객이 사업자등록증을 제시하고 세금계산서를 요구한 주문 (부가가치세법 36조 3항, 시행령 73조 3항, OC-25 B). 소매라 원칙은 영수증이다. 카드전표·현금영수증을 이미 발급한 결제에는 발급하지 않는다 (33조 2항). 사업자등록번호·상호·대표자명, 원본·수정 발급 내역과 승인번호는 결제 도메인의 세금계산서 발급 테이블에 둔다.'),
  ('TAX_INVOICE_REQUESTED_AT','세금계산서 발급 요청 일시','Tax Invoice Requested At','DATETIME(6)','Y','','CK (테이블 수준)','요청 여부가 Y일 때만 채운다 (OC-25 B). 요청 기한(공급 시기가 속한 달의 다음 달 10일)은 공급 시기 기준을 정한 뒤 결제 도메인에서 정한다 [확인 필요: 세무].'),
 ]),
 ('목록 표시·행 버전', [
  ('REPRESENTATIVE_PRODUCT_NM','대표 상품명','Representative Product Name','VARCHAR(67)','N','','','번호가 가장 빠른 주문 상품의 상품명. 취소돼도 바꾸지 않는다 (10-6 A).'),
  ('ORDER_ITEM_CNT','주문 상품 수','Order Item Count','INT','N','','CK (>= 1)','"외 N건" 표시용.'),
  ('REPRESENTATIVE_IMAGE_URL','대표 상품 이미지 경로','Representative Product Image Path','VARCHAR(500)','Y','','',''),
  ('ROW_VER','행 버전','Row Version Number','BIGINT','N','0','','바꿀 때마다 1 증가, `WHERE ROW_VER = ?` 조건 (10-7 A).'),
 ]),
 ],
 idx=['UK `UK_ORD_ORDER_ORDER_NO`', 'IX `IX_ORD_ORDER_HOLD_RELEASED_BY_ADMIN_USER_ID` (FK, OC-306 A)', 'IX `IX_ORD_ORDER_DELIVERY_FEE_MEMBER_COUPON_ID` (FK, OC-343 A)', '테이블 간 조건 (OC-267 A): 회원 주문 상세 `ORDER_GRADE_FREE_DELIVERY_YN` = Y이고 배송비 할인이 있으면 사유는 `GRADE_BENEFIT`, 사유가 `GRADE_BENEFIT`이면 그 값이 Y (애플리케이션 검사 + 매일 검증 배치)', 'IX `IX_ORD_ORDER_ORDERED_AT` (10년 삭제 배치, OC-254 A, 반영 때 더한 제안)',
      'UK `UK_ORD_ORDER_ORDER_REQUEST_KEY_VAL`',
      'IX `IX_ORD_ORDER_MEMBER_ID_ORDERED_AT` (회원 주문 목록. 고객 주문 목록은 기간 선택 필수: 기본 최근 3개월, 최대 기간은 정책값 `ORDER_POLICY.ORDER_LIST_MAX_PERIOD`, OC-90 A)',
      'IX `IX_ORD_ORDER_PAYMENT_PENDING_DUE_AT` (만료 배치, 함수 인덱스 `((CASE WHEN ORDER_STATUS_CD = \'PAYMENT_PENDING\' THEN PAYMENT_DUE_AT END))`, 결제 대기 행만 값, OC-70 A, OC-78 A)',
      'IX `IX_ORD_ORDER_ORIGINAL_ORDER_ID` (원주문 연결 조회, FK 없음, OC-77 B, OC-78 A)',
      'IX `IX_ORD_ORDER_ORDER_STATUS_CD_ORDERED_AT` (관리자 상태별 목록, 기간 조건 필수, OC-82 A)',
      'IX `IX_ORD_ORDER_PAYMENT_COMPLETED_AT` (관리자 오늘 결제 목록·건수, 홈 결제 흐름, 대시보드 결제 추이. 결제 완료 일시 기간 조건, 결제 대기·만료 주문은 NULL, 구현 IM-990 A)',
      'IX `IX_ORD_ORDER_HOLD_REASON_CD` (보류 목록, 함수 인덱스 `((CASE WHEN HELD_AT IS NOT NULL AND HOLD_RELEASED_AT IS NULL THEN HOLD_REASON_CD END))`, 보류 중인 행만 값, `HOLD_YN`과 같은 식, OC-75 A, OC-78 A)',
      '테이블 간 조건 (OC-131 A): 모든 주문에 `ORD_ORDER_DETAIL` 행이 1개 있다. 주문을 만드는 트랜잭션에서 함께 만든다 (OC-130 B)',
      '테이블 간 조건 (OC-131 A, OC-229 A): `GUEST_ORDER_YN` = N이면 `ORD_MEMBER_ORDER_DETAIL` 행, Y이면 `ORD_GUEST_ORDER_DETAIL` 행이 1개 있고 다른 쪽 행은 없다 (OC-228 C)',
      '테이블 간 조건 (OC-131 A): `GIFT_ORDER_YN`, `MINOR_ORDER_YN` 중 하나라도 Y이면 `ORD_ORDER_SUPPLEMENT` 행이 있다. 부가 정보 행이 있으면 두 여부 중 하나가 Y이거나 사은품(`FREEBIE_ITEM_ID`)이 있다 (OC-129 A, OC-141 A, OC-228 C)'],
 check=['`PAYMENT_AMT = PRODUCT_TOTAL_AMT − COUPON_DISCOUNT_AMT − PROMOTION_DISCOUNT_AMT − GRADE_DISCOUNT_AMT − EMPLOYEE_DISCOUNT_AMT − POINT_USED_AMT − DEPOSIT_USED_AMT + BASE_DELIVERY_FEE_AMT + REMOTE_AREA_DELIVERY_FEE_AMT − DELIVERY_FEE_DISCOUNT_AMT` (6-1 A)',
        '`DELIVERY_FEE_DISCOUNT_AMT <= BASE_DELIVERY_FEE_AMT + REMOTE_AREA_DELIVERY_FEE_AMT` (6-6 A)',
        '`COUPON_DISCOUNT_AMT + PROMOTION_DISCOUNT_AMT + GRADE_DISCOUNT_AMT + EMPLOYEE_DISCOUNT_AMT <= PRODUCT_TOTAL_AMT` (OC-98 A)',
        '`GUEST_ORDER_YN` = Y이면 `GRADE_DISCOUNT_AMT`, `EMPLOYEE_DISCOUNT_AMT`, `POINT_USED_AMT`, `DEPOSIT_USED_AMT` = 0 (주문 당시 기준, 연결과 무관, OC-98 A)',
        '`DELIVERY_FEE_DISCOUNT_AMT` > 0 ⇔ `DELIVERY_FEE_DISCOUNT_REASON_CD` NOT NULL (OC-93 A)',
        ('(`DELIVERY_FEE_DISCOUNT_REASON_CD` IS NOT NULL AND `DELIVERY_FEE_DISCOUNT_REASON_CD` = \'COUPON\') ⇔ `DELIVERY_FEE_MEMBER_COUPON_ID` IS NOT NULL (OC-93 A). '
         '사유가 NULL(할인 없음)이면 왼쪽이 거짓이라 쿠폰 ID도 NULL이어야 한다. IS NOT NULL을 함께 써서 사유 NULL에서 조건이 UNKNOWN으로 통과하지 않게 한다 (OC-304 A, 지시 규칙 4)'),
        '`DELIVERY_FEE_DISCOUNT_REASON_CD` = \'FREE_THRESHOLD\'이면 `FREE_DELIVERY_THRESHOLD_AMT` NOT NULL (OC-98 A)',
        '`PG_TAXABLE_AMT + PG_TAX_EXEMPT_AMT = PAYMENT_AMT` (6-7 A, OC-19 A)',
        '`PG_VAT_AMT = TRUNCATE(PG_TAXABLE_AMT / 11, 0)` (10/110, 원 미만 버림, 6-7 A, OC-98 A)',
        '`HELD_AT` NOT NULL ⇔ `HOLD_REASON_CD` NOT NULL (마지막 보류 기록, 7-6 A, OC-72 A)',
        '`HOLD_RELEASED_AT` NOT NULL ⇔ `HOLD_RELEASE_REASON_CD` NOT NULL (마지막 해제 기록, OC-124 C)',
        '`HOLD_RELEASED_AT`이 NULL이면 `HOLD_RELEASED_BY_ADMIN_USER_ID` NULL. `HOLD_RELEASE_REASON_CD` = ORDER_CLOSED이면 `HOLD_RELEASED_BY_ADMIN_USER_ID` NULL (자동 해제, OC-124 C). 사유가 NULL(해제 전)이면 두 번째 조건은 통과한다',
        '`HOLD_RELEASED_AT` NOT NULL이면 `HELD_AT` NOT NULL이고 `HOLD_RELEASED_AT >= HELD_AT` (OC-72 A). 보류 중(`HOLD_YN` = Y)이면 사유·보류 일시가 있고 해제 일시는 없다는 조건은 생성 컬럼 정의와 이 두 CHECK로 성립한다',
        '`ORDER_STATUS_CD` = \'PAYMENT_EXPIRED\' ⇔ `PAYMENT_EXPIRED_AT` NOT NULL (OC-68 A)',
        '`ORDER_STATUS_CD`가 결제 대기·결제 만료가 아니면 ⇔ `PAYMENT_COMPLETED_AT` NOT NULL (OC-68 A). 두 조건으로 결제 완료·만료 일시가 함께 채워지지 않는다',
        '`PAYMENT_DUE_AT > ORDERED_AT` (OC-68 A)',
        '`TAX_INVOICE_REQUESTED_YN` = Y ⇔ `TAX_INVOICE_REQUESTED_AT` NOT NULL (OC-25 B)',
        '`GUEST_ORDER_YN` = N이면 `MEMBER_ID` NOT NULL (OC-31 B. 비회원 전용 컬럼 조건은 `ORD_GUEST_ORDER_DETAIL`의 테이블 간 조건, OC-131 A, OC-228 C)',
        '`MINOR_ORDER_YN` = Y이면 `GUEST_ORDER_YN` = N (OC-120 A. 성년 도달일 조건은 `ORD_ORDER_SUPPLEMENT`의 테이블 간 조건, OC-131 A)'])

table(t='ORD_ORDER_DETAIL', ko='주문 상세 (주문과 1:1)', en='Order Detail',
 desc='회원·비회원 주문에 공통인 주문서 입력·확인 내용: 배송지, 법정 확인·고지(일반 주문 절차), 주문 요청 IP와 광고 유입 값(UTM, 유입 도메인, OC-136 A). 모든 주문에 1행이고 주문과 같은 트랜잭션에서 만든다 (OC-130 B). '
  '주문자 연락처는 비회원 주문만 `ORD_GUEST_ORDER_DETAIL`에 두고 회원 주문은 `MBR_MEMBER`를 읽는다 (OC-227 B). 주문 당시 회원 스냅샷은 `ORD_MEMBER_ORDER_DETAIL`로 옮겼다 (OC-228 C). '
  '주문 개인정보의 보유 기간과 파기를 이 테이블의 보유 컬럼으로 관리하고, 파기 배치가 같은 트랜잭션에서 `ORD_GUEST_ORDER_DETAIL`·`ORD_ORDER_SUPPLEMENT`의 개인정보도 지운다 (OC-133 B, OC-228 C). '
  '주문·부가 정보와 걸친 조건은 "테이블 간 조건" 행으로 적었다. DB CHECK가 아니고, 애플리케이션이 같은 트랜잭션에서 검사하고 매일 검증 배치가 어긋난 행을 찾는다 (OC-131 A).',
 basis='OC-130 B(주문에서 나눔), OC-136 A(주문 유입 정보에서 옮김), OC-227 B·OC-228 C(주문자 연락처·회원 스냅샷을 뗌). 컬럼 근거는 3-6 B, 3-7 A, 3-9 A, 5-5 A, 5-7 A, 5-8 B, 8-3 A, 10-1 A, 10-11 A와 각 컬럼 설명의 OC', pk='`ORDER_ID` 공유 PK (`AUTO_INCREMENT` 없음)', cache='-',
 delete='주문과 함께 처리 (결제 만료 주문 삭제, 10년 삭제 배치). 개인정보는 파기 때 NULL', part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='개인정보: 거래 종료일 + 5년 (미성년 주문은 10-2 A 계산식), 행: 주문과 같음', pii=True,
 cols=[
 ('식별', [
  fk('ORDER_ID','주문 ID','Order Identifier','ORD_ORDER','N','PK','주문과 1:1 (OC-130 B). 주문과 같은 트랜잭션에서 만든다.'),
 ]),
 ('배송지', [
  ('RECIPIENT_NM','수령인 이름','Recipient Name','VARCHAR(50)','Y','','','평문 + 저장 암호화. 선물 주문은 수락 전 NULL (4-6 B). 회원 배송지를 가리키지 않고 값을 복사한다 (5-5 A). 출고 전에 바꾸면 덮어쓰고 바꾸기 전 값은 `ORD_ORDER_RECORD`에 남긴다 (5-5 A 변경, OC-16 A).'),
  ('RECIPIENT_MOBILE_PHONE_NUMBER_ENC','수령인 휴대폰 번호 암호문','Recipient Mobile Phone Number Ciphertext','VARBINARY(49)','Y','','',''),
  ('RECIPIENT_MOBILE_PHONE_NUMBER_HASH','수령인 휴대폰 번호 검색용 해시','Recipient Mobile Phone Number Search Hash','BINARY(32)','Y','','IX','회원 배송지와 같은 정규화(숫자만)와 HMAC 키. 회원이 아닌 수령인이 열람·정정·삭제·처리정지를 요청할 때(개인정보 보호법 35~37조) 주문을 찾는 용도이고, 업무 화면 검색에는 쓰지 않는다. 선물 받는 사람 휴대폰도 수락 때 수령인으로 복사돼 함께 찾는다. 파기 때 NULL (회원 C-63 A, OC-101 A).'),
  ('POSTAL_CODE_VAL','배송지 우편번호','Delivery Postal Code','VARCHAR(5)','Y','','CK (숫자 5자리)',''),
  ('ROAD_ADDR','배송지 도로명 주소','Delivery Road Name Address','VARCHAR(100)','Y','','','평문 + 저장 암호화 (회원 C-72).'),
  ('LOT_NUMBER_ADDR','배송지 지번 주소','Delivery Lot Number Address','VARCHAR(100)','Y','','',''),
  ('DETAIL_ADDRESS_ENC','배송지 상세 주소 암호문','Delivery Detail Address Ciphertext','VARBINARY(229)','Y','','',''),
  ('DELIVERY_PLACE_CD','수령 장소 코드','Delivery Place Code','VARCHAR(20)','Y','','CK (값 목록)','회원 코드 그룹을 함께 쓴다 (5-6 A).'),
  ('ENTRANCE_ACCESS_METHOD_CD','공동현관 출입 방법 코드','Building Entrance Access Method Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','비밀번호 / 경비실 호출 / 자유 출입 / 기타. 비밀이 아닌 출입 방법은 암호화하지 않는다. 회원 배송지(C-59 C, 암호문 하나)도 같은 구조로 바꾼다 [회원 도메인을 다시 열 때] (OC-100 A).'),
  ('ENTRANCE_ACCESS_ENC','공동현관 출입 정보 암호문','Building Entrance Access Method Ciphertext','VARBINARY(129)','Y','','','공동현관 비밀번호나 기타 출입 방법. 출입 방법 코드가 비밀번호·기타일 때만 채운다 (OC-100 A). 주문 상품이 모두 구매 확정되고 진행 중인 회수가 없을 때 NULL. 출고 없이 끝나면 취소·만료 때 바로 NULL (5-8 B, 회원 C-71).'),
  ('DELIVERY_REQUEST_ENC','배송 요청 사항 암호문','Delivery Request Note Ciphertext','VARBINARY(329)','Y','','','평문 최대 300바이트. 공동현관 출입 방법 암호문과 같은 시점에 NULL로 바꾼다 (5-8 B, OC-105 A). 수령 장소가 기타이면 필수라는 검사(회원 C-60)는 일찍 지우는 값이라 애플리케이션이 한다.'),
  ('REMOTE_AREA_CD','도서산간 구분 코드','Remote Area Type Code (Judged at Order)','VARCHAR(20)','Y','','CK (값 목록)','기준표는 배송 도메인. 주문에는 판단 결과만 남긴다 (5-7 A). 선물 주문은 수락 때 판단하고, 받는 사람 주소가 도서산간이면 수락을 막고 다른 주소를 안내한다 (결제 뒤 추가비를 받을 수 없음, OC-104 B). 주문 때 판단한 값으로 고정하고 출고 전 배송지를 바꿔도 고치지 않는다. 도서산간 여부가 바뀌면 차액은 결제 도메인의 추가 결제(주문 1 : 결제 N)나 부분 환불로 처리하고, 새 판단은 주문 처리 기록과 배송 도메인 출고 기록에 남긴다 (OC-107 A, 6-2 A, OC-98 A 유지). 값 그룹은 배송도 써서 공통코드 소유 `SYS` (공통 CM-3 B, OC-350 A).'),
  ('LEGAL_DONG_CD','배송지 법정동 코드','Delivery Legal Dong Code','VARCHAR(10)','Y','','CK (숫자 10자리)','주소 검색 API가 주는 법정동 코드. 시도·시군구 생성 컬럼의 원천이다 (OC-102 A).'),
  ('SIDO_CD','배송지 시도 코드','Province Code (Generated)','VARCHAR(2)','Y','','생성 컬럼 (VIRTUAL)','`GENERATED ALWAYS AS (SUBSTR(LEGAL_DONG_CD, 1, 2)) VIRTUAL`. 지역별 매출 집계와 배송 권역에 쓴다 (5-7 A, OC-102 A). 회원 배송지는 저장형(22-3 A)이다.'),
  ('SIGUNGU_CD','배송지 시군구 코드','District Code (Generated)','VARCHAR(5)','Y','','생성 컬럼 (VIRTUAL)','`GENERATED ALWAYS AS (SUBSTR(LEGAL_DONG_CD, 1, 5)) VIRTUAL`. 지역별 매출 집계와 배송 권역에 쓴다 (OC-102 A).'),
  ('DELIVERY_ADDRESS_HASH','배송 주소 검색용 해시','Normalized Delivery Address Search Hash','BINARY(32)','Y','','IX','재판매 의심 주문 합산용 HMAC-SHA256 (8-3 A). 입력은 주소 검색 API가 준 표준 도로명 주소(건물번호까지) + 정규화한 상세 주소(공백 제거, 동·호 표기 통일). 건물관리번호는 저장하지 않는다 (회원 C-61 A, OC-99 B). 탈퇴·파기 때 NULL로만 바꾼다. [확인 필요: 처리방침 고지]'),
  ('HASH_KEY_VER','검색용 해시 키 버전','Search Hash HMAC Key Version','VARCHAR(10)','N',"'1'",'','이 테이블의 수령인 휴대폰 해시, 배송 주소 해시의 HMAC 키 버전. 키를 바꾸면 두 해시를 함께 다시 계산한다. 비회원 주문자 휴대폰 해시는 `ORD_GUEST_ORDER_DETAIL`, 선물 받는 사람 휴대폰 해시는 `ORD_ORDER_SUPPLEMENT`의 키 버전이 따로 나타낸다 (OC-135 A, OC-228 C). CI 해시는 교체하지 않는 전용 키라 대상이 아니다 (선행 5, 회원 C-25).'),
 ]),
 ('법정 확인·고지', [  # 시간 순 (OC-125 B, OC-126 A). 미성년 주문 고지는 `ORD_ORDER_SUPPLEMENT`
  ('ORDER_CONTENT_VERIFIED_AT','주문 내용 확인 일시','Order Content Confirmed At',TS,'Y','','CK (테이블 수준)','결제 전 확인 절차 (전자상거래법 7조, 8조 2항). 결제 완료 이후면 NOT NULL (3-7 A). 결제 완료 일시보다 늦을 수 없다 (OC-120 A).'),
  ('APPLIED_TERMS_VER','적용 이용약관 버전','Applied Terms of Service Version','VARCHAR(20)','Y','','CK (테이블 수준)','결제 전 확인 때 보여 준 이용약관 버전. 확인 일시와 함께 채운다 (OC-120 A).'),
  ('ORDER_RECEIPT_NOTIFIED_AT','청약 수신 확인 통지 일시','Order Receipt Confirmation Notified At',TS,'Y','','','청약(주문)을 받았다는 확인과 판매 가능 여부를 통지한 발송 성공 일시 (전자상거래법 14조 1항). 계약 서면과 따로 보낸다 (OC-121 B).'),
  ('CONTRACT_DOCUMENT_ISSUED_AT','계약 서면 교부 일시','Contract Document Issued At',TS,'Y','','CK (테이블 수준)','계약 내용 서면(주문 완료 알림톡·문자·이메일) 발송이 성공한 시각. 청약철회 기간 시작점 (3-9 A, 전자상거래법 13조 2항, 17조 1항). 알림톡이 실패하면 문자·이메일로 바꿔 다시 보내고, 정책값 `ORDER_POLICY.CONTRACT_DOC_RESEND_MAX` 횟수까지 실패하면 관리자에게 알린다. 출고 요청은 결제 완료(선물은 수락) 트랜잭션에서 만들어지고, 이 값이 NULL이면 배송이 창고 작업 지시(`DLV_SHIPMENT_REQUEST.WAREHOUSE_RELEASED_AT`)를 막는다(13조 2항 "공급할 때까지 교부", 애플리케이션 검사, OC-239 A로 OC-118 A의 "출고 요청을 막음"을 바꿈). 미교부 주문은 함수 인덱스로 찾는다 (OC-117 A, OC-118 A, 표기 OC-269 A).'),
  ('CONTRACT_DOCUMENT_CHANNEL_CD','계약 서면 교부 수단 코드','Contract Document Delivery Channel Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','발송에 성공한 수단(알림톡 / 문자 / 이메일). 다른 수단으로 다시 보내면 성공한 수단을 남긴다. 알림 기록의 보관 기간에 기대지 않고 주문과 같이 보관한다 (OC-119 A).'),
  ('CONTRACT_DOCUMENT_TEMPLATE_VER','계약 서면 양식 버전','Contract Document Template Version','VARCHAR(20)','Y','','CK (테이블 수준)','서면 내용은 주문 데이터와 양식 버전으로 다시 만든다 (3-9 A). 값은 교부에 성공한 알림 발송의 계약 서면 템플릿 버전 번호 `SYS_NOTIFICATION_TEMPLATE.TEMPLATE_VER`를 복사한다 (알림 NT-10 A, 2026-12-13).'),
 ]),
 ('주문 요청·유입', [  # 주문 유입 정보에서 옮김 (OC-136 A, OC-138 B)
  ('ORDER_REQUEST_IP','주문 요청 IP 주소','Order Request IP Address','VARCHAR(45)','Y','','','주문을 만든 요청의 IP (IPv6까지 45자). 재판매 의심 합산(8-3 A)과 결제 도용 분쟁 소명에 쓴다. 회원 도메인과 같이 평문 + 저장 암호화 (선행 5). '
   '`ORD_ORDER.ORDERED_AT`으로부터 정책값 `ORDER_POLICY.ORDER_REQUEST_IP_RETENTION_PERIOD` 기간(3개월)이 지나면 매일 배치가 주문과 조인해 NULL로 바꾼다 (별도 일자 컬럼 없음, OC-136 A). [확인 필요: 법무, 보관 기간과 처리방침 고지] (OC-92 C).'),
  ('UTM_SOURCE_VAL','주문 세션 UTM 유입 출처','Order Session UTM Source Value','VARCHAR(200)','Y','','','선행 12. 1차 흐름은 광고 유입 값을 받아 두지 않아 NULL이고 2차부터 채운다 (OC-137 B).'),
  ('UTM_MEDIUM_VAL','주문 세션 UTM 유입 매체','Order Session UTM Medium Value','VARCHAR(200)','Y','','',''),
  ('UTM_CAMPAIGN_VAL','주문 세션 UTM 캠페인','Order Session UTM Campaign Value','VARCHAR(200)','Y','','',''),
  ('REFERRER_DOMAIN_VAL','주문 유입 사이트 도메인','Order Referrer Domain Value','VARCHAR(255)','Y','','','전체 URL은 저장하지 않는다 (회원 20-3 B와 같음).'),
 ]),
 ],
 idx=['IX `IX_ORD_ORDER_DETAIL_DELIVERY_ADDRESS_HASH`',
      'IX `IX_ORD_ORDER_DETAIL_CONTRACT_DOCUMENT_UNISSUED` (서면 미교부 주문, 함수 인덱스 `((CASE WHEN CONTRACT_DOCUMENT_ISSUED_AT IS NULL THEN ORDER_ID END))`. 결제 완료 여부는 `ORD_ORDER`와 조인해 거른다(결제 대기·만료 주문도 담기지만 만료 주문은 정책값 `ORDER_POLICY.EXPIRED_ORDER_RETENTION_PERIOD` 일수 뒤 지워진다), OC-117 A, OC-131 A)',
      'IX `IX_ORD_ORDER_DETAIL_RECIPIENT_MOBILE_PHONE_NUMBER_HASH` (수령인 권리 요청, OC-101 A)',
      'IX `IX_ORD_ORDER_DETAIL_PII_RETENTION_END_DT` (파기 배치, OC-78 A, OC-133 B)',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.ORDER_STATUS_CD`가 결제 대기·결제 만료가 아니면 `ORDER_CONTENT_VERIFIED_AT` NOT NULL (3-7 A)',
      '테이블 간 조건 (OC-131 A): `ORDER_CONTENT_VERIFIED_AT <= ORD_ORDER.PAYMENT_COMPLETED_AT` (둘 다 있을 때, 결제 전 확인, OC-120 A)',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.REMOTE_AREA_DELIVERY_FEE_AMT` > 0 ⇔ `REMOTE_AREA_CD` NOT NULL이고 \'NONE\'이 아님 (OC-98 A)',
      '테이블 간 조건 (OC-131 A): (`ORD_ORDER.GIFT_ORDER_YN` = N 또는 `ORD_ORDER_SUPPLEMENT.GIFT_ACCEPTED_AT` NOT NULL)이고 `PII_PURGED_AT` IS NULL이면 수령인 이름, 수령인 휴대폰 암호문·해시, 우편번호, 도로명 주소, 법정동 코드, 수령 장소, 도서산간 구분 NOT NULL. 상세 주소는 회원 쪽도 선택이라 빼고, 공동현관·배송 요청은 일찍 지우는 값이라 뺀다 (선행 7, OC-84 A와 같은 형식, OC-103 A)'],
 check=['`ORDER_CONTENT_VERIFIED_AT` NOT NULL ⇔ `APPLIED_TERMS_VER` NOT NULL (OC-120 A)',
        '`CONTRACT_DOCUMENT_ISSUED_AT` NOT NULL ⇔ `CONTRACT_DOCUMENT_TEMPLATE_VER`, `CONTRACT_DOCUMENT_CHANNEL_CD` NOT NULL (OC-119 A, OC-120 A)',
        '`ENTRANCE_ACCESS_ENC` NOT NULL이면 `ENTRANCE_ACCESS_METHOD_CD` IN (\'PASSWORD\', \'OTHER\') (파기 뒤에는 암호문만 NULL, OC-100 A)'])

table(t='ORD_MEMBER_ORDER_DETAIL', ko='회원 주문 상세 (주문 당시 회원 스냅샷, 주문과 1:1)', en='Member Order Detail (Member Snapshot at Order)',
 desc='회원 주문(`ORD_ORDER.GUEST_ORDER_YN` = N)에만 1행. 주문 때 회원의 등급 기준 버전·등급 혜택, 회원 구분·자격, 등급·임직원 할인 판정 근거, 체형을 복사해 둔다. 회원 정보 자체(이름·연락처)는 두지 않고 `MBR_MEMBER`를 읽는다 (OC-227 B). 주문과 같은 트랜잭션에서 만든다 (OC-228 C, 사용자 지시로 규칙 5 예외). '
  '주문 생성은 회원 행(`MBR_MEMBER`)을 먼저 `SELECT … FOR UPDATE`로 잠그고 값을 읽어, 같은 회원의 체형 동의 철회·탈퇴와 차례로 처리된다 (OC-268 A). '
  '비회원 주문을 나중에 회원에 연결해도 만들지 않는다 (OC-230 A). 주문과 걸친 조건은 "테이블 간 조건" 행으로 적었다. DB CHECK가 아니고, 애플리케이션이 같은 트랜잭션에서 검사하고 매일 검증 배치가 어긋난 행을 찾는다 (OC-131 A, OC-229 A).',
 basis='OC-228 C(주문 상세에서 나눔). 컬럼 근거는 5-4 B, 5-10 A, OC-9 A, 회원 28-5, OC-261 A~OC-268 A(2026-12-04 사용자 지시 "컬럼이 10개 인게 말이 되냐? … 컬럼 20개 이상 제안해", 업무 10 → 34개)', pk='`ORDER_ID` 공유 PK (`AUTO_INCREMENT` 없음)', cache='-',
 delete='주문과 함께 처리 (결제 만료 주문 삭제, 10년 삭제 배치). 체형과 확인한 동의 행 번호는 체형 동의 철회·탈퇴 때 NULL (OC-268 A)', part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='행: 주문과 같음. 체형은 체형 동의 철회·회원 탈퇴 때 NULL (OC-9 A, 회원 24-7 C, 28-5)', pii=False,
 cols=[
 ('식별', [
  fk('ORDER_ID','주문 ID','Order Identifier','ORD_ORDER','N','PK','주문과 1:1. 회원 주문에만 만든다 (OC-228 C, OC-229 A).'),
 ]),
 ('주문 당시 등급·혜택', [
  fk('ORDER_GRADE_ID','주문 당시 등급 기준 ID','Member Grade Version Identifier at Order','MBR_GRADE','N','IX',
     '주문이 실제로 쓴 등급 기준 버전(적용 기간별 행). 아래 등급 코드·혜택 사본은 이 행에서 한 번에 읽어 채운다. 주문이 남는 동안 이 버전 행은 물리 삭제할 수 없다(마스터 1년 삭제 규칙의 예외, 회원 넘김) (OC-261 A).'),
  ('ORDER_GRADE_CD','주문 당시 등급 코드','Member Grade Code at Order','VARCHAR(30)','N','','',
   '등급 기준 버전 행의 `GRADE_CD` 사본. 회원 주문에만 행이 있어 "회원 ID가 NULL이면 NULL"(5-4 B) 조건은 필요 없어졌고 NOT NULL이다 (OC-228 C, OC-261 A). 비회원 주문을 나중에 회원에 연결해도 이 행을 만들지 않는다 (OC-230 A).'),
  ('ORDER_MEMBER_TYPE_CD','주문 당시 회원 혜택 유형 코드','Member Benefit Type Code at Order','VARCHAR(30)','N','','CK (테이블 수준)','`MBR_MEMBER.MEMBER_TYPE_CD` 사본 (GENERAL, INFLUENCER, VIP_MANUAL) (OC-261 A).'),
  ('ORDER_GRADE_DISCOUNT_RT','주문 당시 등급 할인율','Grade Product Discount Rate at Order','DECIMAL(5,2)','N','','CK (0~100), CK (테이블 수준)','등급 기준 `DISCOUNT_RT` 사본. 주문 상품 등급 할인액의 근거 (OC-262 A).'),
  ('ORDER_GRADE_POINT_EARN_RT','주문 당시 등급 적립률','Grade Base Point Accumulation Rate at Order','DECIMAL(5,2)','N','','CK (0~100), CK (테이블 수준)','등급 기준 `POINT_EARN_RT` 사본 (5-4 B, OC-261 A).'),
  yn('ORDER_GRADE_FREE_DELIVERY_YN','주문 당시 기본 배송비 면제 여부','Grade Free Shipping Benefit Flag at Order','N',
     '등급 기준 `FREE_DELIVERY_YN` 사본. 기본값은 두지 않고 애플리케이션이 복사한다. Y이면 무료배송 기준을 넘어도 주문 배송비 할인 사유를 `GRADE_BENEFIT`로 기록하고 부분 반품 때 배송비를 다시 청구하지 않는다 (OC-262 A, OC-267 A, 재확인 B로 판정 결과 컬럼은 두지 않음).'),
  ('ORDER_MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT','주문 당시 월 무료 교환·반품 허용 횟수','Grade Monthly Free Return and Exchange Count at Order','INT','Y','','CK (>= 0)',
   '등급 기준 `MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT` 사본. 0은 없음, NULL은 무제한(회원 C-161 A와 같은 뜻). 1차부터 등급 행 값을 복사하고, 클레임에서 주문 당시 기준으로 보장할지는 클레임 도메인에서 정한다 (OC-262 A).'),
  yn('ORDER_EARLY_ACCESS_YN','주문 당시 신상품 선구매·응모 우선 여부','New Product Early Access Flag at Order','N','등급 기준 `EARLY_ACCESS_YN` 사본. 기본값은 두지 않고 애플리케이션이 복사한다 (OC-262 A, 회원 C-162 A).'),
 ]),
 ('등급 혜택 판정', [
  ('GRADE_DISCOUNT_RESULT_CD','등급 할인 판정 결과 코드','Grade Discount Decision Result Code','VARCHAR(30)','N','','CK (값 목록), CK (테이블 수준)',
   '주문 단위 판정 결과. 상품 쪽 등급 할인 제외 여부(상품 판매 상세 `PRD_STYLE_SALE_DETAIL.GRADE_DISCOUNT_EXCLUDED_YN`, 상품 PC-294 A, OC-329 A)는 현재 값이라 당시 결과를 여기에 남긴다 (OC-266 A).'),
  amt('GRADE_DISCOUNT_BASE_AMT','등급 할인 대상 금액 합계','Grade Discount Base Amount',
      '등급 할인 제외 상품을 뺀 상품 금액 합계. 주문 등급 할인 합계 = 이 금액 × 할인율인지는 테이블이 달라 애플리케이션 검사와 매일 검증 배치로 본다 (OC-266 A, 6-10 A).', d='', ck='CK (>= 0), CK (테이블 수준)'),
  ('GRADE_POINT_EARN_RESULT_CD','등급 적립 판정 결과 코드','Grade Base Point Decision Result Code','VARCHAR(30)','N','','CK (값 목록), CK (테이블 수준)',
   '주문 단위 판정 결과. 상품별 적용 적립률과 적립 예정액은 주문 상품 상세에 있다 (OC-266 A, 6-8 A). `RESTRICTED`는 제재 사본이 2차라 2차부터 쓴다.'),
  amt('GRADE_POINT_EARN_BASE_AMT','등급 적립 대상 금액 합계','Grade Base Point Base Amount','등급 기본 적립률을 곱한 대상 금액 합계 (OC-266 A).', d='', ck='CK (>= 0), CK (테이블 수준)'),
 ]),
 ('주문 당시 회원 구분·자격', [
  yn('ORDER_TEST_ACCOUNT_YN','주문 당시 테스트·내부 운영 계정 여부','Test or Internal Operation Account Flag at Order','N',
     '`MBR_MEMBER.TEST_ACCOUNT_YN` 사본. 기본값은 두지 않고 애플리케이션이 복사한다. Y인 주문은 매출·등급 실적 집계에서 뺀다. 회원 분류가 나중에 바뀌어도 이 값을 쓴다 (OC-263 A).'),
  yn('ORDER_MANUAL_GRADE_YN','주문 당시 수동 등급 지정 여부','Manually Assigned Grade Flag at Order','N','`MBR_MEMBER.MANUAL_GRADE_YN` 사본. 기본값은 두지 않고 애플리케이션이 복사한다 (OC-264 A).'),
  ('ORDER_MANUAL_GRADE_END_DT','주문 당시 수동 등급 만료일','Manual Grade Expiration Date at Order','DATE','Y','','CK (테이블 수준)',
   '`MBR_MEMBER.MANUAL_GRADE_END_DT` 사본. 등급 변경 이력(3년 보관, 회원 C-167 B)보다 주문(10년)이 오래 남아 주문에 둔다 (OC-264 A).'),
  ('ORDER_MANUAL_VIP_END_DT','주문 당시 수동 VIP 만료일','Manual VIP Expiration Date at Order','DATE','Y','','CK (테이블 수준)','`MBR_MEMBER.MANUAL_VIP_END_DT` 사본 (OC-264 A).'),
  ('ORDER_INFLUENCER_QUALIFICATION_END_DT','주문 당시 인플루언서 자격 만료일','Influencer Qualification Expiration Date at Order','DATE','Y','','CK (테이블 수준)',
   '`MBR_MEMBER_ELIGIBILITY.QUALIFICATION_END_DT` 사본. 원본 테이블이 2차라 2차 전 주문은 NULL (OC-264 A).'),
  ('ORDER_EMPLOYEE_YN','주문 당시 임직원 여부','Employee Flag at Order','CHAR(1)','Y','','CK (Y/N), CK (테이블 수준)',
   '`MBR_MEMBER_ELIGIBILITY.EMPLOYEE_YN` 사본. NULL은 판정 안 함(2차 전 주문), N은 임직원 아님. CHECK 비교는 NULL이면 통과하지 않게 `IS NOT NULL AND`로 쓴다 (OC-264 A, 규칙 4).'),
  ('ORDER_EMPLOYEE_REVERIFICATION_DUE_DT','주문 당시 임직원 재인증 기한','Employee Reverification Due Date at Order','DATE','Y','','CK (테이블 수준)','`MBR_MEMBER_ELIGIBILITY.EMPLOYEE_REVERIFICATION_DUE_DT` 사본 (OC-264 A).'),
  ('ORDER_COUPON_POINT_RESTRICTED_YN','주문 당시 쿠폰·적립금 사용 제한 여부','Coupon and Point Usage Restricted Flag at Order','CHAR(1)','Y','','CK (Y/N), CK (테이블 수준)',
   '`MBR_MEMBER_ELIGIBILITY.COUPON_POINT_RESTRICTED_YN`(제재 캐시) 사본. 2차 전 주문은 NULL (OC-264 A).'),
  amt('ORDER_RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT','주문 당시 최근 12개월 구매 확정 금액','Recent Twelve Month Purchase Confirmed Amount at Order',
      '`MBR_MEMBER_ELIGIBILITY` 실적 캐시 사본. 등급 근거 설명용. 2차 전 주문은 NULL (OC-264 A).', null='Y', d='', ck='CK (>= 0), CK (테이블 수준)'),
 ]),
 ('임직원 할인 한도 판정', [
  fk('EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID','임직원 연간 할인 한도 ID','Employee Annual Discount Limit Identifier Used','MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT','Y','IX, CK (테이블 수준)',
     '한도가 다 차 할인이 0원이어도 남는다(주문 상품 상세의 같은 컬럼은 할인이 있는 상품에만). 부모가 2차 테이블이라 FK 제약은 2차 (1차-6 A, OC-265 A).'),
  amt('ORDER_EMPLOYEE_ANNUAL_LIMIT_AMT','주문 당시 임직원 연간 할인 한도 금액','Annual Employee Discount Limit Amount at Order',
      '한도 행을 잠근 트랜잭션에서 사용액을 더하기 직전에 복사한다 (6-9 A, OC-265 A).', null='Y', d='', ck='CK (>= 0), CK (테이블 수준)'),
  amt('EMPLOYEE_USED_BEFORE_ORDER_AMT','주문 직전 임직원 할인 사용 금액','Employee Discount Used Before This Order',
      '같은 시점에 복사한다. 반품 반환·한도 조정 뒤에도 당시 남은 한도를 설명한다 합친 계정은 한도보다 클 수 있고 그대로 적는다 (OC-394 A). (OC-265 A).', null='Y', d='', ck='CK (>= 0), CK (테이블 수준)'),
  ('EMPLOYEE_DISCOUNT_RESULT_CD','임직원 할인 판정 결과 코드','Employee Discount Decision Result Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','임직원 주문만 (OC-265 A).'),
 ]),
 ('주문 당시 체형', [
  ('HEIGHT_CM_VAL','주문 당시 키 (센티미터)','Height at Order in Centimeters','INT','Y','','CK (100~230), CK (테이블 수준)','회원 체형을 주문 때 복사 (5-10 A). 회원이 체형 동의를 철회하거나 탈퇴하면 그 회원의 모든 주문에서 체형 스냅샷(키, 몸무게, 평소 사이즈 4개)을 NULL로 바꾼다 (OC-9 A, 회원 24-7 C, 28-5).'),
  ('WEIGHT_KG_VAL','주문 당시 몸무게 (킬로그램)','Weight at Order in Kilograms','INT','Y','','CK (25~250), CK (테이블 수준)',''),
  ('USUAL_TOP_SIZE_CD','주문 당시 평소 상의 사이즈 코드','Usual Top Size Code at Order','VARCHAR(20)','Y','','CK (테이블 수준)','공통코드 `TOP_SIZE` (회원·상품 공용).'),
  ('USUAL_BOTTOM_SIZE_CD','주문 당시 평소 하의 사이즈 코드','Usual Bottom Size Code at Order','VARCHAR(20)','Y','','CK (테이블 수준)','공통코드 `BOTTOM_SIZE`.'),
  ('USUAL_WAIST_SIZE_CD','주문 당시 평소 허리 사이즈 코드','Usual Waist Size Code at Order','VARCHAR(20)','Y','','CK (테이블 수준)','공통코드 `WAIST_SIZE`.'),
  ('USUAL_SHOE_SIZE_CD','주문 당시 평소 신발 사이즈 코드','Usual Shoe Size Code at Order','VARCHAR(20)','Y','','CK (테이블 수준)','공통코드 `SHOE_SIZE`.'),
  fk('ORDER_BODY_CONSENT_ID','체형 사본 근거 동의 기록 ID','Body Information Consent Identifier Checked at Copy','MBR_CONSENT','Y','IX, CK (테이블 수준)',
     '항목 `BODY_INFORMATION`의 현재 동의 행. 철회·탈퇴 때 체형과 함께 NULL로 바꾸므로 FK가 동의 행 정리를 막지 않는다 (OC-268 A).'),
  ('BODY_SNAPSHOT_PURGED_AT','체형 사본 파기 일시','Body Snapshot Purged At',TS,'Y','','CK (테이블 수준)',
   '체형 동의 철회·탈퇴로 체형을 비운 시각. 체형이 있던 주문만 채운다. 처음부터 체형이 없던 주문과 구분한다 (OC-268 A).'),
 ]),
 ],
 idx=['IX `IX_ORD_MEMBER_ORDER_DETAIL_ORDER_GRADE_ID` (등급 기준 FK, OC-261 A)',
      'IX `IX_ORD_MEMBER_ORDER_DETAIL_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID` (임직원 한도 FK, OC-265 A)',
      'IX `IX_ORD_MEMBER_ORDER_DETAIL_ORDER_BODY_CONSENT_ID` (동의 FK, 철회 때 대상 주문 찾기, OC-268 A)',
      '테이블 간 조건 (OC-131 A, OC-229 A): `ORD_ORDER.GUEST_ORDER_YN` = N ⇔ 이 행이 있다. 비회원 주문에는 이 행이 없다 (나중에 회원에 연결해도, OC-230 A)',
      '테이블 간 조건 (OC-266 A): 주문 `GRADE_DISCOUNT_AMT` = 주문 상품 등급 할인 합, 등급 할인 대상 금액·할인율과 맞음 (애플리케이션 검사 + 매일 검증 배치)'],
 check=['`ORDER_MANUAL_GRADE_YN` = Y ⇔ `ORDER_MANUAL_GRADE_END_DT` NOT NULL (OC-264 A)',
        '`ORDER_MEMBER_TYPE_CD` = VIP_MANUAL ⇔ `ORDER_MANUAL_VIP_END_DT` NOT NULL (OC-264 A)',
        '`ORDER_INFLUENCER_QUALIFICATION_END_DT` NOT NULL이면 `ORDER_MEMBER_TYPE_CD` = INFLUENCER (OC-264 A)',
        '`ORDER_EMPLOYEE_YN`, `ORDER_COUPON_POINT_RESTRICTED_YN`, `ORDER_RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT`는 모두 NULL이거나 모두 NOT NULL (같은 2차 테이블에서 함께 복사, OC-264 A, 반영 때 더한 제안)',
        '`ORDER_EMPLOYEE_REVERIFICATION_DUE_DT` NOT NULL ⇔ (`ORDER_EMPLOYEE_YN` IS NOT NULL AND `ORDER_EMPLOYEE_YN` = Y). 임직원 여부가 NULL이면 기한도 NULL (OC-264 A)',
        '(`ORDER_EMPLOYEE_YN` IS NOT NULL AND `ORDER_EMPLOYEE_YN` = Y) ⇔ `EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID`, `ORDER_EMPLOYEE_ANNUAL_LIMIT_AMT`, `EMPLOYEE_USED_BEFORE_ORDER_AMT`, `EMPLOYEE_DISCOUNT_RESULT_CD` 모두 NOT NULL. 아니면(N 또는 NULL) 4개 모두 NULL (OC-265 A)',
        # 쓴 금액 ≤ 한도 검사는 뺐다 (OC-394 A, 2026-12-25): 계정을 합치면 한도를 넘은 채로 주문할 수 있다. V225
        '`GRADE_DISCOUNT_RESULT_CD` = ALL_EXCLUDED이면 `GRADE_DISCOUNT_BASE_AMT` = 0, IN (APPLIED, PARTIALLY_EXCLUDED)이면 `GRADE_DISCOUNT_BASE_AMT` > 0 (OC-266 A)',
        '`GRADE_DISCOUNT_RESULT_CD` = NO_GRADE_BENEFIT이면 `ORDER_GRADE_DISCOUNT_RT` = 0 (OC-266 A, 반영 때 더한 제안)',
        '`GRADE_POINT_EARN_RESULT_CD` = NO_BASE_AMOUNT이면 `GRADE_POINT_EARN_BASE_AMT` = 0 (OC-266 A)',
        '`GRADE_POINT_EARN_RESULT_CD` = NO_GRADE_BENEFIT이면 `ORDER_GRADE_POINT_EARN_RT` = 0 (OC-266 A, 반영 때 더한 제안)',
        '`GRADE_POINT_EARN_RESULT_CD` = RESTRICTED이면 `ORDER_COUPON_POINT_RESTRICTED_YN` IS NOT NULL AND `ORDER_COUPON_POINT_RESTRICTED_YN` = Y (OC-266 A, 반영 때 더한 제안)',
        '체형 6개 중 하나라도 NOT NULL이면 `ORDER_BODY_CONSENT_ID` NOT NULL (OC-268 A)',
        '`BODY_SNAPSHOT_PURGED_AT` NOT NULL이면 체형 6개와 `ORDER_BODY_CONSENT_ID` 모두 NULL (OC-268 A)'])

table(t='ORD_GUEST_ORDER_DETAIL', ko='비회원 주문 상세 (주문자 연락처, 본인인증, 조회 비밀번호, 주문과 1:1)', en='Guest Order Detail',
 desc='비회원 주문(`ORD_ORDER.GUEST_ORDER_YN` = Y)에만 1행. 회원 계정이 없어 주문자 연락처를 여기에만 둔다 (OC-227 B). 비회원 본인인증, 조회 비밀번호·실패·잠금, 회원 연결, 처리 고지를 함께 둔다 (OC-228 C, 사용자 지시로 규칙 5 예외). 주문과 같은 트랜잭션에서 만든다. '
  '회원에 연결해도 이 행은 그대로 두고 연결은 `ORD_ORDER.MEMBER_ID`와 연결 일시로만 표시한다 (OC-230 A). 조회 실패 횟수·잠금 컬럼을 갱신할 때는 이 행의 `UPDATED_*`를 바꾸지 않는다 (OC-85 A). 개인정보 보유 기간은 `ORD_ORDER_DETAIL`을 따르고 파기 일시만 둔다 (OC-133 B). '
  '주문과 걸친 조건은 "테이블 간 조건" 행으로 적었다. DB CHECK가 아니고, 애플리케이션이 같은 트랜잭션에서 검사하고 매일 검증 배치가 어긋난 행을 찾는다 (OC-131 A, OC-229 A).',
 basis='OC-227 B(주문자 연락처), OC-228 C(주문 상세·주문 부가 정보에서 나눔). 컬럼 근거는 8-3 A, 9-1 A, 9-2 A, 10-11 A, 선행 14, OC-20 A, OC-23 A, OC-83 A~OC-86 A', pk='`ORDER_ID` 공유 PK (`AUTO_INCREMENT` 없음)', cache='-',
 delete='주문과 함께 처리 (결제 만료 주문 삭제, 10년 삭제 배치). 개인정보는 파기 때 NULL', part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='개인정보: `ORD_ORDER_DETAIL`의 파기 예정 일자 (함께 파기), 행: 주문과 같음', pii=False,
 cols=[
 ('식별', [
  fk('ORDER_ID','주문 식별 번호','Order Identifier','ORD_ORDER','N','PK','주문과 1:1. 비회원 주문에만 만든다 (OC-228 C, OC-229 A).'),
 ]),
 ('주문자 연락처', [
  ('ORDERER_NM','주문자 이름','Orderer Name','VARCHAR(50)','Y','','','비회원이 주문서에 입력한 이름. 회원 주문은 저장하지 않고 `MBR_MEMBER`를 읽는다 (OC-227 B). 평문 + 저장 암호화 (선행 5, 회원 C-72). 파기 때 NULL.'),
  ('ORDERER_MOBILE_PHONE_NUMBER_ENC','주문자 휴대폰 번호 암호문','Orderer Mobile Phone Number Ciphertext','VARBINARY(49)','Y','','',''),
  ('ORDERER_MOBILE_PHONE_NUMBER_HASH','주문자 휴대폰 번호 검색용 해시','Orderer Mobile Phone Number Search Hash','BINARY(32)','Y','','IX','비회원 주문의 재판매 의심 합산(8-3 A). 회원 주문은 주문자 연락처를 저장하지 않고 회원 ID로 합산한다 (OC-227 B). 회원 연결은 번호 재할당 때문에 CI 해시로 바꿨다 (OC-83 A). 파기 때 NULL로만 바꾼다 (10-11 A).'),
  ('ORDERER_EMAIL_ENC','주문자 이메일 주소 암호문','Orderer Email Address Ciphertext','VARBINARY(283)','Y','','',''),
  ('HASH_KEY_VER','주문자 휴대폰 해시 HMAC 키 버전','Orderer Phone Hash HMAC Key Version','VARCHAR(10)','N',"'1'",'','이 행의 주문자 휴대폰 해시의 HMAC 키 버전 (OC-135 A와 같은 방식, OC-228 C). CI 해시는 교체하지 않는 전용 키라 대상이 아니고, 장바구니 키 해시는 HMAC이 아니다 (선행 5, 회원 C-25).'),
 ]),
 ('비회원 주문', [
  ('GUEST_IDENTITY_CI_HASH','비회원 본인인증 연계 정보 해시','Guest Identity Verification CI Hash','BINARY(32)','Y','','IX, CK (테이블 수준)','비회원 본인인증 CI의 HMAC-SHA256. 회원 `MBR_MEMBER.CI_HASH`와 같은 CI 전용 키를 쓰고 교체하지 않는다 (회원 C-25). '
   '회원 연결은 이 값이 회원 CI 해시와 같은 주문만 보여 준다. 번호가 바뀌거나 다른 사람에게 다시 할당돼도 정확하다. 비회원 주문이면 필수. 1회·1일 구매 한도 상품의 비회원 주문은 이 값으로 하루 수량을 합산한다 (OC-13 B). 파기·분리 보관 때 NULL. [확인 필요: 법무, 처리방침에 이용 목적 고지] (OC-83 A).'),
  ('GUEST_IDENTITY_VERIFICATION_PROVIDER_CD','비회원 본인인증 업체 코드','Guest Identity Verification Provider Code','VARCHAR(30)','Y','','CK (테이블 수준)','외부 업체 마스터의 업체 코드 (선행 13). 비회원 주문이면 필수 (9-1 A).'),
  ('GUEST_IDENTITY_VERIFICATION_TRANSACTION_NO','비회원 본인인증 업체 거래번호','Guest Identity Verification Transaction Number','VARCHAR(100)','Y','','','본인인증 로그 FK가 아니다. 로그가 지워져도 업체에 다시 확인할 수 있다 (9-1 A, 회원 C-85).'),
  ('GUEST_IDENTITY_VERIFIED_AT','비회원 본인인증 완료 일시','Guest Identity Verified At',TS,'Y','','',''),
  ('GUEST_ORDER_PASSWORD_HASH','비회원 주문 조회 비밀번호 해시','Guest Order Lookup Password Hash','VARCHAR(255)','Y','','','Argon2id (선행 14, 회원 C-70). 회원에 연결해도 그대로 둔다 (OC-230 A).'),
  ('GUEST_LOOKUP_FAIL_CNT','비회원 주문 조회 연속 실패 횟수','Guest Order Lookup Consecutive Failure Count','INT','N','0','CK (>= 0)','비밀번호를 틀릴 때마다 1 증가, 성공하면 0. 마지막 실패에서 정책값 `ORDER_POLICY.GUEST_LOOKUP_FAIL_RESET` 초기화 시간이 지난 뒤 다시 틀리면 1부터 센다 (OC-86 A). 정책값 `ORDER_POLICY.GUEST_LOOKUP_LOCK_COUNT` 횟수에 이르면 잠근다 (OC-23 A, 선행 9). 이 컬럼과 마지막 실패 일시·잠금 해제 일시를 갱신할 때는 이 행의 `UPDATED_*`를 바꾸지 않고 주문의 `ROW_VER`도 올리지 않는다 (규칙 1 예외, OC-85 A).'),
  ('GUEST_LOOKUP_LAST_FAILED_AT','비회원 주문 조회 마지막 실패 일시','Guest Order Lookup Last Failed At',TS,'Y','','','실패할 때마다 갱신한다. 이 시각에서 정책값 `ORDER_POLICY.GUEST_LOOKUP_FAIL_RESET` 초기화 시간이 지나면 실패 횟수를 1부터 다시 센다. 갱신 때 행 버전·수정자를 바꾸지 않는다 (OC-86 A, OC-85 A).'),
  ('GUEST_LOOKUP_LOCKED_UNTIL_AT','비회원 주문 조회 잠금 해제 일시','Guest Order Lookup Locked Until',TS,'Y','','','이 시각 전에는 비밀번호 조회를 막고, 이 시각이 지나면 저절로 풀린다. 그 전에는 휴대폰 인증(또는 관리자)으로 풀 수 있고, 풀면 실패 횟수 0·이 값 NULL로 바꾸고 주문 처리 기록에 `GUEST_LOOKUP_UNLOCK`을 남긴다 (OC-23 A, OC-175 A, OC-189 B). 갱신 때 행 버전·수정자를 바꾸지 않는다 (OC-85 A).'),
  ('GUEST_PRIVACY_NOTICE_CONFIRMED_AT','비회원 개인정보 처리 고지 확인 일시','Guest Privacy Notice Confirmed At',TS,'Y','','CK (테이블 수준)','계약 이행에 필요한 개인정보라 동의가 아니라 고지다 (개인정보 보호법 15조 1항 4호, OC-20 A). 비회원 주문이면 필수. [확인 필요: 법무]'),
  ('GUEST_PRIVACY_POLICY_VER','비회원에게 고지한 개인정보 처리방침 버전','Guest Notified Privacy Policy Version','VARCHAR(20)','Y','','CK (테이블 수준)','택배사 처리 위탁(3-7)도 이 처리방침에 공개한다.'),
  ('MEMBER_LINKED_AT','비회원 주문 회원 연결 일시','Guest Order Member Linked At',TS,'Y','','','회원 CI 해시와 비회원 CI 해시가 같은 주문만 목록에 보여 주고, 고객이 수락해야 연결한다 (9-2 A, OC-83 A로 휴대폰 해시에서 변경).'),
  ('MEMBER_LINK_METHOD_CD','비회원 주문 회원 연결 방식 코드','Guest Order Member Link Method Code','VARCHAR(30)','Y','','CK (값 목록)','고객 수락 하나만 둔다. 번호를 바꾼 고객도 CI로 연결되므로 관리자 처리 값은 지웠다 (OC-88 B).'),
  ('GUEST_CART_KEY_HASH','비회원 장바구니 키 해시 (주문 당시)','Guest Cart Key Hash at Order','BINARY(32)','Y','','','비회원이 장바구니에서 주문했을 때만 `ORD_CART.GUEST_CART_KEY_HASH`를 복사한다. 결제 완료(PG 웹훅) 때 (이 값 + 주문한 SKU)로 장바구니 행을 지운다. 회원은 `MEMBER_ID` + SKU, 바로 구매(`ORDER_ENTRY_PATH_CD` = `BUY_NOW`)는 채우지 않는다. 진입 경로(`ORD_ORDER.ORDER_ENTRY_PATH_CD`)와 다른 테이블이라 채움 조건은 애플리케이션이 검사한다 (2-8 A, 2-9 A, OC-31 B). 결제 완료 때 장바구니 행을 지운 뒤, 또는 결제 만료 때 NULL로 바꾼다. 같은 브라우저의 여러 주문을 이어 볼 수 있는 값을 남기지 않는다 (OC-91 A).'),
 ]),
 ('개인정보 파기', [
  ('PII_PURGED_AT','개인정보 파기 완료 일시','Personal Information Purged At',TS,'Y','','','`ORD_ORDER_DETAIL`의 파기 예정 일자가 지나 파기 배치가 이 행의 개인정보(주문자 이름·휴대폰·이메일, 비회원 본인인증·CI 해시·비밀번호 해시)를 NULL로 바꾼 시각. 주문 상세와 같은 트랜잭션에서 채운다. 보유 사유·기산일·예정일은 두지 않는다 (규칙 7 예외, OC-133 B, OC-228 C).'),
 ]),
 ],
 idx=['IX `IX_ORD_GUEST_ORDER_DETAIL_GUEST_IDENTITY_CI_HASH` (회원 연결 목록, OC-83 A)',
      'IX `IX_ORD_GUEST_ORDER_DETAIL_ORDERER_MOBILE_PHONE_NUMBER_HASH` (비회원 주문 재판매 합산, 8-3 A, OC-227 B)',
      '테이블 간 조건 (OC-131 A, OC-229 A): `ORD_ORDER.GUEST_ORDER_YN` = Y ⇔ 이 행이 있다. 회원 주문에는 이 행이 없다',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.GUEST_ORDER_YN` = Y이고 `PII_PURGED_AT` IS NULL이면 비회원 본인인증 3개 컬럼, `GUEST_IDENTITY_CI_HASH`, `GUEST_ORDER_PASSWORD_HASH`, 개인정보 처리 고지 2개 컬럼 NOT NULL. 파기 뒤에는 NULL일 수 있다 (선행 7, 9-1 A, OC-20 A, OC-83 A, OC-84 A). [확인 필요: 분리 보관(10-11 A) 때 `PII_PURGED_AT`을 채우는지. 채우지 않으면 분리 보관 여부 조건을 더한다]',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.GUEST_ORDER_YN` = Y이면 `ORD_ORDER.MEMBER_ID` NOT NULL ⇔ `MEMBER_LINKED_AT` NOT NULL (연결 전에는 회원 ID 없음, OC-84 A)'],
 check=['`MEMBER_LINKED_AT`과 `MEMBER_LINK_METHOD_CD`는 함께 NULL이거나 함께 NOT NULL (9-2 A)'])

table(t='ORD_ORDER_SUPPLEMENT', ko='주문 부가 정보 (선물·미성년 주문, 사은품, 주문과 1:1)', en='Order Supplement (Gift and Minor Orders, Free Gift)',
 desc='선물·미성년 주문과 사은품을 받은 주문에만 쓰는 값. 주문의 구분 여부(`GIFT_ORDER_YN`, `MINOR_ORDER_YN`) 중 하나라도 Y이거나 사은품을 받은 주문에만 1행 있다 (OC-129 A, 사은품은 OC-139 A·OC-141 A로 주문 사은품 테이블을 없애고 옮김). 비회원 주문 그룹은 `ORD_GUEST_ORDER_DETAIL`로 옮겼다 (OC-228 C). '
  '개인정보 보유 기간은 `ORD_ORDER_DETAIL`을 따르고 파기 일시만 둔다 (OC-133 B). '
  '주문과 걸친 조건은 "테이블 간 조건" 행으로 적었다. DB CHECK가 아니고, 애플리케이션이 같은 트랜잭션에서 검사하고 매일 검증 배치가 어긋난 행을 찾는다 (OC-131 A).',
 basis='OC-129 A(주문에서 나눔), OC-139 A(주문 사은품을 합침), OC-228 C(비회원 주문 그룹을 뗌). 컬럼 근거는 4-4 A(OC-139 A로 변경), 4-6 B, 9-3~9-5, 상품 M-12 C, OC-110 A~OC-114 A, OC-120 A, OC-143 A', pk='`ORDER_ID` 공유 PK (`AUTO_INCREMENT` 없음)', cache='-',
 delete='주문과 함께 처리 (결제 만료 주문 삭제, 10년 삭제 배치). 개인정보는 파기 때 NULL', part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='개인정보: `ORD_ORDER_DETAIL`의 파기 예정 일자 (함께 파기), 행: 주문과 같음',
 cols=[
 ('식별', [
  fk('ORDER_ID','주문 식별 번호','Order Identifier','ORD_ORDER','N','PK','주문과 1:1 (OC-129 A). 선물·미성년 주문과 사은품을 받은 주문에만 만든다 (OC-141 A, OC-228 C).'),
 ]),
 ('선물하기', [
  ('GIFT_RECIPIENT_NM','선물 받는 사람 이름','Gift Recipient Name','VARCHAR(50)','Y','','CK (테이블 수준)','보낸 사람이 입력한 이름. 평문 + 저장 암호화 (회원 C-72). 선물이면 필수(파기 전). 주문 부가 정보에 두고 보유 기간은 주문 개인정보와 같다(거래 종료일 + 5년, 주문 상세의 파기 예정 일자, OC-133 B). 다만 거절·배송지 입력 기한 만료로 끝난 선물은 그 처리 트랜잭션에서 받는 사람 이름·휴대폰 암호문·해시를 NULL로 바꾸고 `PII_PURGED_AT`을 채운다 (OC-4 B). 수집 근거는 보낸 사람과의 계약 이행(개인정보 보호법 15조 1항 4호)이고 출처를 통지한다 (20조 2항, OC-109 A). [확인 필요: 법무] (4-6 B, OC-4 B)'),
  ('GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_ENC','선물 받는 사람 휴대폰 번호 암호문','Gift Recipient Mobile Phone Number Ciphertext','VARBINARY(49)','Y','','CK (테이블 수준)','선물이면 필수(파기 전, OC-114 A). 수락하면 수령인 휴대폰으로 복사한다. 거절·기한 만료 때 NULL (OC-4 B).'),
  ('GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_HASH','선물 받는 사람 휴대폰 번호 검색용 해시','Gift Recipient Mobile Phone Number Search Hash','BINARY(32)','Y','','IX, CK (테이블 수준)','숫자만 남기는 정규화 뒤 HMAC-SHA256 (키 버전은 `HASH_KEY_VER`). 회원 앱의 받은 선물함과 수락 전 받는 사람의 권리 요청(35~37조)에 쓴다. 파기·거절·기한 만료 때 NULL (OC-110 A, OC-4 B).'),
  ('GIFT_MESSAGE_CN','선물 메시지','Gift Message Content','VARCHAR(200)','Y','','','글자 단위 길이(최대 200자, 화면 안내와 같음, OC-115 A). MySQL `VARCHAR`는 모든 컬럼이 글자 단위다. 이미 글자 수로 정한 값이라 한글 컬럼 ÷ 3에서 뺐다 (OC-249 A)'),
  ('GIFT_ACCEPT_TOKEN_HASH','선물 수락 링크 토큰 해시','Gift Accept Link Token Hash','BINARY(32)','Y','','UK','받는 사람에게 보낸 링크의 무작위 토큰 SHA-256. 원문은 저장하지 않는다 (선행 5). 링크를 다시 보내면 덮어쓴다. 수락 전에는 배송지 입력 기한까지 유효하고, 수락 뒤에는 배송 조회만 허용한다(주소·연락처는 보여 주지 않음). 거절·기한 만료·모든 주문 상품이 끝 상태가 될 때 NULL (OC-22 A → OC-108 A).'),
  ('GIFT_ADDRESS_INPUT_DUE_AT','선물 배송지 입력 기한','Gift Address Input Due At',TS,'Y','','IX, CK (테이블 수준)','결제 완료 일시 + 정책값 `ORDER_POLICY.GIFT_ADDRESS_INPUT_DAYS` 일수. 링크는 결제 완료 뒤에 보낸다. 지나면 자동 취소한다 (4-6 B, OC-113 A).'),
  ('GIFT_SUPPLY_TERMS_CONFIRMED_AT','선물 공급 시기 약정 확인 일시','Gift Supply Terms Confirmed At',TS,'Y','','','선물 주문의 공급 조치 기한을 결제일이 아니라 받는 사람이 수락한 날부터 3영업일로 센다는 약정(전자상거래법 15조 1항 단서)을 주문자가 결제 전에 주문서에서 확인한 일시. 선물 주문이면 필수이고 주문 내용 확인과 같은 시점(결제 요청 전)에 채운다 (OC-238 B, 8-4 A). [확인 필요: 법무, 고지 문구]'),
  ('GIFT_RECIPIENT_VERIFIED_AT','선물 받는 사람 본인 확인 일시','Gift Recipient Verified At',TS,'Y','','CK (테이블 수준)','수락할 때 저장된 받는 사람 휴대폰으로 인증번호를 보내 확인한 일시 (인증 코드는 시스템 도메인 `SYS_VERIFICATION_CODE`). 수락하려면 필수 (OC-111 A).'),
  ('GIFT_ACCEPTED_AT','선물 수락 (배송지 입력) 일시','Gift Accepted At',TS,'Y','','','공급 조치 기한의 시작점 (8-4 A). 수락할 때 같은 가격의 다른 옵션으로 바꿀 수 있다 (OC-21 A 규칙, 행위자 `GUEST`, OC-116 A).'),
  ('GIFT_REJECTED_AT','선물 거절 일시','Gift Rejected At',TS,'Y','','',''),
  ('GIFT_RECIPIENT_SOURCE_NOTIFIED_AT','선물 받는 사람 개인정보 수집 출처 통지 일시','Gift Recipient Collection Source Notified At',TS,'Y','','','선물 알림에 수집 출처, 처리 목적, 처리 정지 요구권을 함께 넣어 발송에 성공한 일시. 통지 사실은 파기할 때까지 보관한다 (개인정보 보호법 20조 2항, 시행령 15조의2). [확인 필요: 법무, 의무 대상 여부와 문구] (OC-109 A)'),
  ('GIFT_LINK_SENT_CNT','선물 링크 발송 횟수','Gift Link Sent Count','INT','N','0','CK (>= 0)','처음 발송 포함. 정책값 `ORDER_POLICY.GIFT_LINK_MAX_SEND` 최대 횟수까지만 다시 보낼 수 있다 (OC-112 A).'),
  ('GIFT_LINK_LAST_SENT_AT','선물 링크 마지막 발송 일시','Gift Link Last Sent At',TS,'Y','','','다시 보내기 최소 간격(정책값 `ORDER_POLICY.GIFT_LINK_MIN_INTERVAL`)과 기한 전 알림 일정의 기준 (OC-112 A).'),
  ('HASH_KEY_VER','선물 받는 사람 휴대폰 해시 HMAC 키 버전','Gift Recipient Phone Hash HMAC Key Version','VARCHAR(10)','N',"'1'",'','이 행의 선물 받는 사람 휴대폰 해시의 HMAC 키 버전. `ORD_ORDER_DETAIL`·`ORD_GUEST_ORDER_DETAIL`의 키 버전과 따로 다시 계산한다. 토큰 해시는 HMAC이 아니다 (선행 5, OC-135 A).'),
 ]),
 ('미성년 주문', [  # 시간 순 (OC-125 B, OC-126 A)
  ('ADULTHOOD_DT','주문 회원 성년 도달 일자','Ordering Member Adulthood Date','DATE','Y','','CK (테이블 수준)','만 19세가 되는 날. 탈퇴 뒤에도 파기 예정일 계산에 쓴다 (9-3 A, 10-2 A). 미성년 주문이면 주문일보다 뒤다 (OC-120 A).'),
  fk('LEGAL_GUARDIAN_CONSENT_ID','근거 법정대리인 동의 식별 번호','Basis Legal Guardian Consent Identifier','MBR_LEGAL_GUARDIAN_CONSENT','Y','CK (테이블 수준)','회원 C-90.'),
  amt('GUARDIAN_MONTHLY_LIMIT_AMT','적용 법정대리인 월 구매 한도','Applied Guardian Monthly Purchase Limit','한도를 정하지 않은 동의면 NULL (9-5 B, 회원 C-95).', null='Y', d=''),
  amt('MONTH_USED_BEFORE_ORDER_AMT','이 주문 전 그 달 결제 금액 합계','Month Payment Total Before This Order','결제 대기 포함, 만료 제외, 환불 차감 (9-4 A, 9-5 B). "그 달"은 한국 시간 기준 주문 일시의 달이다 (OC-122 A). 합계를 조회하기 전에 회원 행을 잠가 같은 회원의 동시 주문을 차례로 처리한다 (9-4 A).', null='Y', d=''),
  ('MINOR_CANCELLATION_RIGHT_NOTIFIED_AT','미성년자 계약 취소권 고지 일시','Minor Cancellation Right Notified At',TS,'Y','','CK (테이블 수준)','회원 C-83. 전자상거래법 13조 3항. 계약 전 고지라 결제 완료 일시보다 늦을 수 없다 (OC-120 A).'),
 ]),
 ('사은품', [  # OC-139 A, OC-143 A (미성년 주문 다음, 개인정보 파기 앞)
  ('FREEBIE_ITEM_ID','사은품 식별 번호','Free Gift Item Identifier',ID,'Y','','FK → `SCM_FREEBIE_ITEM`, CK (테이블 수준)','주문 하나에 사은품 1종 (OC-139 A, 4-4 A의 주문 1 : N을 바꿈). 창고의 사은품 품목 마스터(2차)를 가리킨다 (상품 M-12 C, 재고 IC-38 A, OC-358 A). '
   '사은품 현재고 예약에 성공했을 때만 채우고, 소진되면 비워 두고 주문은 진행한다 (5-6 A, 재고 IC-45 C). 출고 요청에 함께 넘긴다. 주문이 가리키는 품목은 지울 수 없다(창고 WC-124 A).'),
  ('FREEBIE_QTY','사은품 수량','Free Gift Quantity','INT','Y','','CK (테이블 수준)','사은품이 있을 때만 채운다. 1 이상 (NULL이면 통과).'),
  ('FREEBIE_UNIT_VALUE_AMT','사은품 1개 가액','Free Gift Unit Value Amount','DECIMAL(15,0)','Y','','CK (테이블 수준)','주문 생성 때 사은품 마스터의 가액을 복사한 값. 마스터 가액이 뒤에 바뀌어도 그대로 둔다. '
   '클레임의 사은품 미반환 차감액 = 미반환 수량 × 이 값 (클레임 CL-20 A). 사은품이 있으면 NOT NULL, 0 이상. 원천은 창고 `SCM_FREEBIE_ITEM.FREEBIE_VALUE_AMT`(고지 가액, 창고 WC-111 A)이고, 주문 생성 트랜잭션이 품목 행을 `FOR SHARE`로 읽어 사용 여부 Y를 확인한 뒤 그 시점 값을 복사한다 (OC-340 A, OC-359 A).'),
  fk('FREEBIE_STOCK_ID','사은품 현재고 식별 번호','Free Gift Stock Identifier','INV_FREEBIE_STOCK','Y','IX, CK (테이블 수준)','이 주문이 예약을 늘린 사은품 현재고 행. 해제·출고·대사가 이 칸으로 같은 행을 찾는다. 사은품 ID와 함께 NULL / NOT NULL (CHECK), 현재고 행의 사은품 품목이 사은품 ID와 같은지는 앱 검사 + 매일 검증. 두 테이블 모두 2차 (재고 IC-395 A, OC-362 A).'),
  ('FREEBIE_RESERVATION_STATUS_CD','사은품 예약 상태 코드','Free Gift Reservation Status Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','예약 중 → 출고 또는 해제. 사은품이 있으면 NOT NULL (CHECK). 결제 만료·주문 전체 취소·출고 처리는 주문 행 잠금 뒤 `UPDATE … WHERE 상태 = RESERVED`로 바꾸고 1행이 바뀐 경우에만 같은 트랜잭션에서 사은품 현재고(예약 −, 출고면 정상도 −)를 고친다. 0행이면 아무것도 안 한다. 잠금은 판매 상품 현재고 → 사은품 현재고 (재고 IC-501 A, OC-363 A, OC-364 A). 주문 일부 취소·결품으로는 해제하지 않는다 (OC-365 A).'),
  ('FREEBIE_RESERVATION_CHANGED_AT','사은품 예약 상태 변경 일시','Free Gift Reservation Status Changed At',TS,'Y','','CK (테이블 수준)','예약한 시각, 출고·해제로 바꾼 시각. 사은품이 있으면 NOT NULL (CHECK, OC-363 A).'),
  fk('PROMOTION_ID','사은품 근거 프로모션 식별 번호','Free Gift Basis Promotion Identifier','PRM_DISCOUNT_POLICY','Y','IX, CK (테이블 수준)','사은품을 준 사은품 행사 정책(유형 `FREEBIE`). 사은품이 없으면 NULL. 두 테이블 모두 2차 (OC-343 A).'),
 ]),
 ('개인정보 파기', [
  ('PII_PURGED_AT','개인정보 파기 완료 일시','Personal Information Purged At',TS,'Y','','','`ORD_ORDER_DETAIL`의 파기 예정 일자가 지나 파기 배치가 이 행의 개인정보(선물 받는 사람 이름·휴대폰)를 NULL로 바꾼 시각. 주문 상세와 같은 트랜잭션에서 채운다. 선물이 거절·배송지 입력 기한 만료로 끝나면 그 처리 트랜잭션에서 받는 사람 정보를 NULL로 바꾸고 이 값을 채운다 (OC-4 B). 보유 사유·기산일·예정일은 두지 않는다 (규칙 7 예외, OC-133 B).'),
 ]),
 ],
 idx=['UK `UK_ORD_ORDER_SUPPLEMENT_GIFT_ACCEPT_TOKEN_HASH`', 'IX `IX_ORD_ORDER_SUPPLEMENT_PROMOTION_ID` (FK, OC-343 A)', 'IX `IX_ORD_ORDER_SUPPLEMENT_FREEBIE_ITEM_ID` (FK, OC-358 A)', 'IX `IX_ORD_ORDER_SUPPLEMENT_FREEBIE_STOCK_ID` (FK, OC-362 A)',
      'IX `IX_ORD_ORDER_SUPPLEMENT_GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_HASH` (받은 선물함, OC-110 A)',
      'IX `IX_ORD_ORDER_SUPPLEMENT_GIFT_PENDING_INPUT_DUE_AT` (선물 기한 배치, 함수 인덱스 `((CASE WHEN GIFT_ACCEPTED_AT IS NULL AND GIFT_REJECTED_AT IS NULL THEN GIFT_ADDRESS_INPUT_DUE_AT END))`. 선물 수락 대기 상태는 `ORD_ORDER`와 조인해 거른다, OC-70 A, OC-131 A)',
      'IX `IX_ORD_ORDER_SUPPLEMENT_LEGAL_GUARDIAN_CONSENT_ID` (FK, OC-78 A)',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.GIFT_ORDER_YN` = N이면 선물 컬럼(받는 사람 이름·휴대폰 암호문·해시, 메시지, 토큰 해시, 기한, 공급 시기 약정 확인·본인 확인·수락·거절·통지·마지막 발송 일시) 모두 NULL, `GIFT_LINK_SENT_CNT` = 0 (OC-114 A, OC-238 B)',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.GIFT_ORDER_YN` = Y이면 `GIFT_SUPPLY_TERMS_CONFIRMED_AT` NOT NULL이고, 결제 완료 일시가 있으면 `GIFT_SUPPLY_TERMS_CONFIRMED_AT <= ORD_ORDER.PAYMENT_COMPLETED_AT` (결제 전 약정, OC-238 B)',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.GIFT_ORDER_YN` = Y이고 `PII_PURGED_AT` IS NULL이면 받는 사람 이름·휴대폰 암호문·해시 NOT NULL (4-6 B, 파기 조건 추가, OC-114 A)',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.GIFT_ORDER_YN` = Y이고 `ORD_ORDER.PAYMENT_COMPLETED_AT` NOT NULL이면 `GIFT_ADDRESS_INPUT_DUE_AT` NOT NULL, 기한이 있으면 `GIFT_ADDRESS_INPUT_DUE_AT > ORD_ORDER.PAYMENT_COMPLETED_AT` (OC-113 A)',
      '테이블 간 조건 (OC-131 A): `ORD_ORDER.MINOR_ORDER_YN` = Y ⇔ `ADULTHOOD_DT`, `MINOR_CANCELLATION_RIGHT_NOTIFIED_AT`, `LEGAL_GUARDIAN_CONSENT_ID` NOT NULL (9-3 A)',
      '테이블 간 조건 (OC-131 A): `ADULTHOOD_DT > DATE(ORD_ORDER.ORDERED_AT)` (미성년 주문, OC-120 A)',
      '테이블 간 조건 (OC-131 A): `MINOR_CANCELLATION_RIGHT_NOTIFIED_AT <= ORD_ORDER.PAYMENT_COMPLETED_AT` (둘 다 있을 때, 계약 전 고지, OC-120 A)',
      '테이블 간 조건 (OC-131 A): `GUARDIAN_MONTHLY_LIMIT_AMT` NOT NULL이면 `MONTH_USED_BEFORE_ORDER_AMT + ORD_ORDER.PAYMENT_AMT <= GUARDIAN_MONTHLY_LIMIT_AMT` (9-5 B)'],
 check=['`GIFT_ACCEPTED_AT`과 `GIFT_REJECTED_AT`은 함께 NOT NULL일 수 없다 (OC-114 A)',
        '`GIFT_ACCEPTED_AT` NOT NULL이면 `GIFT_RECIPIENT_VERIFIED_AT` NOT NULL (OC-111 A)',
        '`ADULTHOOD_DT`, `MINOR_CANCELLATION_RIGHT_NOTIFIED_AT`, `LEGAL_GUARDIAN_CONSENT_ID`는 함께 NULL이거나 함께 NOT NULL (9-3 A의 테이블 안 부분, OC-131 A)',
        '`ADULTHOOD_DT` IS NULL이면 `GUARDIAN_MONTHLY_LIMIT_AMT`, `MONTH_USED_BEFORE_ORDER_AMT` IS NULL (OC-120 A의 테이블 안 부분, OC-131 A)',
        '`GUARDIAN_MONTHLY_LIMIT_AMT` NOT NULL이면 `MONTH_USED_BEFORE_ORDER_AMT` NOT NULL (9-5 B의 테이블 안 부분, OC-131 A)',
        '`FREEBIE_ITEM_ID`와 `FREEBIE_QTY`는 함께 NULL이거나 함께 NOT NULL (OC-139 A)',
        '`FREEBIE_ITEM_ID`와 `FREEBIE_UNIT_VALUE_AMT`는 함께 NULL이거나 함께 NOT NULL (OC-340 A)',
        '`FREEBIE_UNIT_VALUE_AMT` >= 0 (NULL이면 통과, 사은품이 없는 행, OC-340 A)',
        '`FREEBIE_QTY` >= 1 (NULL이면 통과, 사은품이 없는 행, OC-139 A)',
        '`FREEBIE_ITEM_ID` IS NULL이면 `PROMOTION_ID` IS NULL (OC-139 A)',
        '`FREEBIE_ITEM_ID`, `FREEBIE_STOCK_ID`, `FREEBIE_RESERVATION_STATUS_CD`, `FREEBIE_RESERVATION_CHANGED_AT`는 함께 NULL이거나 함께 NOT NULL (OC-362 A, OC-363 A)'])


# =========================================================== 주문 상품
table(t='ORD_ORDER_ITEM', ko='주문 상품 (SKU 단위)', en='Order Item',
 desc='주문 안의 상품. SKU당 1행과 주문 수량. 무엇을(상품 참조·상품 스냅샷·청약철회 제한 고지), 어디서 담아(담은 경로), 몇 개, 얼마에(가격 스냅샷, 수량·금액, 결제 분담액) 샀는지를 둔다. '
  '할인·사용 출처, 적립 예정, 상태, 클레임 수량, 공급·배송, 구매 확정, 행 버전은 1:1 주문 상품 상세 `ORD_ORDER_ITEM_DETAIL`에 둔다 (2026-12-01 OC-231 A, OC-233 B, 사용자 지시로 규칙 5 예외). 다른 도메인은 이 테이블의 `ORDER_ITEM_ID`를 가리킨다.',
 basis='4-2 A, 4-3 B, 1-5 A, 1-6 A, 1-7 A, 5-1 A, 5-2 C, 5-3 A, 5-9 A, 6-1 A, 6-8 A, 7-7 A, 컬럼 검토 OC-18 A, OC-21 A, OC-28 A, OC-34 B, 분리 OC-231 A·OC-233 B',
 pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='상태 코드로 처리. 주문과 함께 삭제 (결제 만료 주문 삭제, 10년 삭제 배치)', part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='주문과 같음',
 cols=[
 ('식별', [
  ('ORDER_ITEM_ID','주문 상품 ID','Order Item Unique Identifier',ID,'N','','PK, UK3, UK4','UK3은 주문 상품 상세 복합 FK의 대상 (OC-243 A). UK4는 주문 처리 기록 대상 주문 상품 복합 FK의 대상 (OC-305 A).'),
  fk('ORDER_ID','주문 ID','Order Identifier','ORD_ORDER','N','UK1, UK2, UK4',''),
  ('ORDER_ITEM_SN','주문 상품 순번','Order Item Sequence in Order','INT','N','','UK2, CK (>= 1)','만들 때 1부터 매기고 취소돼도 비우지 않는다 (4-3 B).'),
  ('ORDER_ITEM_NO','주문 상품 번호','Order Item Number (Business Key)','VARCHAR(18)','N','','UK','주문번호 + "-" + 순번 2자리 (예: `20261124-K3F8QZ-02`). 고객센터·창고에서 번호 하나로 찾는다 (4-3 B).'),
 ]),
 ('상품 참조', [
  fk('SKU_ID','SKU ID','Ordered SKU Identifier','PRD_SKU','N','UK1','출고 요청 전에 가격이 같은 옵션으로만 바꿀 수 있다. 바꾸면 상품 스냅샷도 함께 바꾸고 바꾸기 전 값은 `ORD_ORDER_RECORD`에 남긴다. 가격이 다르거나 바꿀 SKU가 이미 이 주문에 있으면 부분 취소 뒤 새로 주문한다 (OC-21 A).'),
  fk('STYLE_ID','스타일 ID','Ordered Style Identifier','PRD_STYLE','N','IX','리뷰·판매 집계용. '
     '주문은 스타일 행과 판매 조건이 든 판매 상세 행(`PRD_STYLE_SALE_DETAIL`, 스타일과 1:1)을 같은 트랜잭션에서 PK로 일반 읽기로 함께 읽는다(잠금 없음, 판매 조건 변경과의 경합은 결제 요청 전 재확인이 잡음, 상품 PC-294 A, OC-329 A).'),
 ]),
 ('수량·금액', [
  ('ORDER_QTY','주문 수량','Order Quantity','INT','N','','UK3, CK (1~99)','주문 뒤 바꾸지 않는다. 주문 상품 상세의 사본이 복합 FK로 이 값을 가리킨다 (OC-232 B, OC-243 A).'),
  amt('PRODUCT_AMT','상품 금액 (줄 합계)','Product Amount','단가 × 수량.', d=''),
  amt('ITEM_PAYMENT_AMT','상품 결제 분담액 (줄 합계)','Item Payment Share (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B). 부분 환불 근거. 결제 뒤 바꾸지 않는다 (6-1 A, 6-2 A).', d=''),
  amt('EMPLOYEE_PURCHASE_MARKET_PRICE_AMT','임직원 구매 시가 (줄 합계)','Employee Purchase Market Price Amount','임직원 할인액이 있는 상품만 주문 때 정해 저장한다. 연말 비과세 한도 = max(그해 합계 × 20%, 240만 원)이고, 취소·반품 수량만큼 빼서 계산한다 (소득세법 20조 1항 6호, 12조 3호 처목, 시행령 17조의5·38조 4항, OC-28 A). 시가는 일반 고객과의 거래 가격(법인세법 52조 2항)이다. 일반 고객도 받는 세일·프로모션을 시가에서 뺄지는 [확인 필요: 세무].', null='Y', d=''),
 ]),
 ('가격 스냅샷', [
  amt('LIST_PRICE_AMT','주문 당시 정가 (1개)','List Price at Order (Per Unit)','1개 가격이다. 수량을 곱하지 않는다 (OC-384 B).', ck='CK (>= 0, 10원 단위)', d=''),
  amt('SALE_PRICE_AMT','주문 당시 판매가 (1개)','Sale Price at Order (Per Unit)','1개 가격이다. 수량을 곱하지 않는다 (OC-384 B).', ck='CK (>= 0, 10원 단위)', d=''),
  amt('SKU_EXTRA_PRICE_AMT','주문 당시 SKU 추가 금액 (1개)','SKU Extra Price at Order',
      '적용한 추가 금액 이력 행 ID는 두지 않는다. 가격 이력은 지우지 않고 같은 SKU·같은 시각의 유효 행은 하나라, 주문 일시로 그 SKU의 추가 금액 행을 조회해 대조한다(없으면 0, 상품 PC-144 A 때 외부 지적 검토, OC-334 A).', ck='CK (>= 0, 10원 단위)'),
  fk('PRICE_HIST_ID','적용 판매가 이력 ID','Applied Sale Price History Identifier','PRD_PRICE_HIST','N','','가격 이력은 삭제하지 않는다 (5-2 C, 상품 PC-16 A). 같은 스타일·컬러의 그 시각 유효한 판매가 행인지는 테이블 간 조건으로 검사한다 (OC-303 A).'),
  amt('UNIT_PRICE_AMT','주문 단가 (1개)','Order Unit Price','판매가 + SKU 추가 금액.', d='', ck='CK (테이블 수준)'),
 ]),
 ('세트 묶음', [
  ('SET_GROUP_SN','세트 묶음 순번','Set Group Sequence Number','INT','Y','','CK (>= 1)','함께 구매 할인(상품 결정 15 D)으로 산 셋업 상품끼리 같은 번호를 준다. 같은 셋업을 2벌 사면 1, 2로 나눈다. 한 벌 단위 교환·환급(소비자분쟁해결기준 별표 2 의복류: 상하 일착은 한쪽만 이상이 있어도 일착으로 처리)과 한쪽만 반품할 때 세트 할인 환원 판단에 쓴다. 같은 번호가 2개 행 이상인지는 애플리케이션에서 검사한다 (OC-27 A).'),
 ]),
 ('담은 경로', [
  ('ADDED_SOURCE_TYPE_CD','담은 경로 유형 코드','Added Source Type Code','VARCHAR(20)','N',"'DIRECT'",'CK (값 목록)','상품을 담은 경로. 장바구니 주문이면 장바구니 행에서 복사하고, 바로 구매면 주문 요청에서 받은 경로를 넣는다 (2-9 A). 기획전별 매출과 크리에이터·제휴 수수료 정산의 근거다 (OC-34 B, OC-35 A).'),
  ('EXHIBITION_ID','담은 기획전 ID','Added Exhibition Identifier',ID,'Y','','IX, CK (테이블 수준)','유형이 `EXHIBITION`일 때만 채운다. 기획전 `PRM_EXHIBITION`의 값 참조(FK 없음)다. 주문은 10년, 기획전은 종료 + 6개월 뒤 지울 수 있어 FK를 걸지 않고, 주문 당시 번호는 `EXHIBITION_NO`에 사본으로 남긴다. 매일 검증이 기획전 행이 남아 있는 동안 대조한다 (전시 PM-87 A, OC-351 A, OC-36 B, OC-345 A).'),
  ('DISPLAY_CONTENT_ID','담은 전시 콘텐츠 ID','Added Display Content Identifier',ID,'Y','','IX, CK (테이블 수준)','유형이 `CONTENT`(스냅·코디 콘텐츠)일 때만 채운다. 전시 콘텐츠 `PRM_DISPLAY_CONTENT`의 값 참조(FK 없음), 주문 당시 번호는 `DISPLAY_CONTENT_NO` 사본 (전시 PM-87 A, OC-351 A, OC-36 B).'),
  ('EXHIBITION_NO','주문 당시 기획전 번호','Exhibition Number at Order','VARCHAR(12)','Y','','CK (테이블 수준)','주문 때 기획전 `PRM_EXHIBITION.EXHIBITION_NO`를 복사한다(예: `EXH2611-0004`). 기획전 행이 지워진 뒤에도 경로별 매출을 설명하려고 남긴다. `EXHIBITION_ID`와 함께 NULL / NOT NULL (CHECK). 기획전이 3차라 값은 3차부터 들어간다 (전시 PM-87 A, OC-351 A, 차수-2 A).'),
  ('DISPLAY_CONTENT_NO','주문 당시 전시 콘텐츠 번호','Display Content Number at Order','VARCHAR(12)','Y','','CK (테이블 수준)','주문 때 전시 콘텐츠 `PRM_DISPLAY_CONTENT.CONTENT_NO`를 복사한다(예: `CNT2612-0001`). `DISPLAY_CONTENT_ID`와 함께 NULL / NOT NULL (CHECK). 값은 3차부터 (전시 PM-87 A, OC-351 A, 차수-2 A).'),
  ('AFFILIATE_ID','담은 크리에이터·제휴처 ID','Added Affiliate Identifier',ID,'Y','','FK → `SCM_SETTLEMENT_AFFILIATE`, IX, CK (테이블 수준)','유형이 `AFFILIATE`일 때만 채운다. 정산의 제휴처 마스터 `SCM_SETTLEMENT_AFFILIATE`(4차)를 가리키는 FK다(마스터가 4차라 제약은 4차, 1차-6 A, 차수-8 A). 수수료는 이 번호로 제휴 지급 대장이 계산한다. 주문이 남은 10년 동안 제휴처 행은 지우지 않고 개인정보만 지운다 (정산 WC-38 A·WC-56 A, OC-360 A, OC-36 B).'),
 ]),
 ('상품 스냅샷', [
  ('STYLE_NO','주문 당시 품번','Style Number at Order','VARCHAR(30)','N','','',''),
  ('STYLE_NM','주문 당시 상품명','Product Name at Order','VARCHAR(67)','N','','',''),
  ('BRAND_NM','주문 당시 브랜드명','Brand Name at Order','VARCHAR(34)','N','','','스타일이 가리키는 브랜드 행의 정식 이름 `PRD_BRAND.BRAND_NM`을 복사한다. 라인 스타일이면 라인 이름이고(예: 모노웨이브 스튜디오), 짧은 이름은 쓰지 않는다. 상위 브랜드는 `STYLE_ID`로 찾는다 (상품 PC-222 A·PC-224 A, OC-331 A).'),
  ('COLOR_CD','주문 당시 컬러 코드','Color Code at Order','VARCHAR(10)','N','','CK (테이블 수준)','상품 컬러 마스터 `PRD_COLOR.COLOR_CD`와 같은 형식(대문자·숫자 2~4자, 가상 컬러 `NONE` 포함)이다. `VARCHAR(20)`에서 줄임 (상품 PC-256 A, OC-330 A).'),
  ('COLOR_DISPLAY_NM','주문 당시 컬러 표시명','Color Display Name at Order','VARCHAR(34)','N','','',''),
  ('SIZE_CD','주문 당시 사이즈 코드','Size Code at Order','VARCHAR(20)','N','','',''),
  ('SIZE_NM','주문 당시 사이즈 표시명','Size Display Name at Order','VARCHAR(17)','N','','',''),
  ('SKU_NO','주문 당시 SKU 번호','SKU Code at Order','VARCHAR(40)','N','','',''),
  ('TAXATION_TYPE_CD','주문 당시 과세 구분 코드','Taxation Type Code at Order','VARCHAR(20)','N','','CK (값 목록)','상품 코드 그룹을 함께 쓴다.'),
  ('PRODUCT_IMAGE_URL','주문 당시 컬러 대표 이미지 경로','Color Representative Image Path at Order','VARCHAR(500)','Y','','','5-3 A. [확인 필요: 이미지 파일 보관 (상품 도메인)]'),
  ('STYLE_DISPLAY_CONTENT_HIST_ID','주문 당시 상품정보 고시 버전 ID','Item Notice Display Content History Identifier at Order',ID,'N','','',
   '구매 당시 상품정보제공고시(`ITEM_NOTICE`) 버전 행 `PRD_STYLE_DISPLAY_CONTENT_HIST.STYLE_DISPLAY_CONTENT_HIST_ID`. 상세 문구·이미지 등 나머지 표시 내용은 주문 일시로 표시 내용 이력을 조회한다 (5-1 A, 상품 PC-196 A). '
   '같은 스타일의 고시 버전 중 주문 일시에 유효한(시작 ≤ 주문 일시 < 종료) 행이어야 하고, 주문 생성·옵션 변경·결제 요청 전에 애플리케이션이 검사하고 매일 검증 배치가 찾는다. 진행 중 고시 버전이 없으면 주문을 거부하므로 NOT NULL이다 (상품 PC-274 A·PC-304 A, OC-328 A). '
   'FK 없이 값만 저장한다(OC-7 A). 표시 내용 이력은 최소 보존 일시(`RETAIN_UNTIL_AT`, 상품 PC-204 A)가 지나면 지워져 그 뒤에는 가리키는 행이 없고, 계약 내용은 주문 상품 스냅샷에 남는다.'),
 ]),
 ('청약철회 제한 고지', [
  ('CONSUMER_WITHDRAWAL_RESTRICTION_CD','청약철회 제한 사유 코드','Withdrawal Restriction Reason Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','제한이 있는 상품만 (5-9 A, 상품 33 B). 상품 코드 그룹을 함께 쓴다. 원천은 상품 판매 상세 `PRD_STYLE_SALE_DETAIL`의 청약철회 제한 사유·문구다 (상품 PC-294 A, OC-329 A).'),
  ('CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN','주문 당시 청약철회 제한 고지 문구','Withdrawal Restriction Notice Content at Order','VARCHAR(667)','Y','','CK (테이블 수준)','전자상거래법 17조 6항.'),
 ]),
 ],
 idx=['UK `UK_ORD_ORDER_ITEM_ORDER_ID_SKU_ID` (4-2 A)', 'UK `UK_ORD_ORDER_ITEM_ORDER_ID_ORDER_ITEM_SN`', 'UK `UK_ORD_ORDER_ITEM_ORDER_ITEM_NO`',
      'UK `UK_ORD_ORDER_ITEM_ORDER_ITEM_ID_ORDER_QTY` (주문 상품 상세 복합 FK의 대상, OC-243 A)',
      'UK `UK_ORD_ORDER_ITEM_ORDER_ID_ORDER_ITEM_ID` (`ORDER_ID`, `ORDER_ITEM_ID`) (주문 처리 기록 대상 주문 상품 복합 FK의 대상, 다른 주문의 상품을 막음, OC-305 A)', 'IX `IX_ORD_ORDER_ITEM_SKU_ID` (FK)', 'IX `IX_ORD_ORDER_ITEM_STYLE_ID` (FK)', 'IX `IX_ORD_ORDER_ITEM_PRICE_HIST_ID` (FK)',
      'IX `IX_ORD_ORDER_ITEM_EXHIBITION_ID`, `IX_ORD_ORDER_ITEM_DISPLAY_CONTENT_ID`, `IX_ORD_ORDER_ITEM_AFFILIATE_ID` (경로별 매출·수수료 정산, 제휴처는 FK 인덱스를 겸함, OC-360 A)',
      ('테이블 간 조건 (OC-131 A, OC-231 A): `ITEM_PAYMENT_AMT = PRODUCT_AMT − ORD_ORDER_ITEM_DETAIL의 (ITEM_DISCOUNT_AMT + ITEM_PURCHASE_POINT_USED_AMT + ITEM_OTHER_POINT_USED_AMT + ITEM_DEPOSIT_USED_AMT)`'
       '. 할인 배분과 결제 분담액은 주문을 만드는 트랜잭션에서 함께 쓰고 결제 요청 전에 두 행을 함께 읽어 검사하며, 매일 검증 배치가 어긋난 행을 찾는다 (6-1 A, OC-157 A)'),
      '테이블 간 조건 (OC-131 A, OC-231 A): 모든 주문 상품에 `ORD_ORDER_ITEM_DETAIL` 행이 하나 있다. 주문 상품과 같은 트랜잭션에서 만든다',
      ('테이블 간 조건 (OC-303 A): 상품·가격 소속. 주문 생성·옵션 변경(OC-21 A) 트랜잭션과 결제 요청 전에 애플리케이션이 검사하고 매일 검증 배치가 찾는다. '
       '① `SKU_ID`의 스타일 컬러의 스타일 = `STYLE_ID` ② `PRICE_HIST_ID` 행은 같은 스타일의 판매가 행(`PRICE_ROW_TYPE_CD` = `SALE_PRICE`, SKU 미지정)이고, 주문 일시에 SKU의 스타일 컬러로 지정된 판매가 행이 유효하면 반드시 그 행, 없을 때만 컬러 지정 없는 스타일 판매가 행 '
       '(상품 PC-65 A의 컬러 판매가 우선과 같은 규칙, OC-308 A. 검사와 매일 검증이 이 순서로 행을 직접 골라 ID와 금액을 비교한다) '
       '③ 주문 일시가 그 행의 적용 시작~종료 안 ④ `SALE_PRICE_AMT` = 그 행 판매가, `LIST_PRICE_AMT` = 같은 시각 유효한 정가 행, `SKU_EXTRA_PRICE_AMT` = 같은 시각 그 SKU의 추가 금액 행(없으면 0). '
       '예: 블랙 M SKU에 네이비 컬러 특가 행을 붙이면 ②에서 거절. 블랙 특가 8만 원과 스타일 판매가 10만 원이 함께 유효한데 10만 원 행을 붙여도 거절 (OC-308 A)'),
      ('테이블 간 조건 (OC-327 A, OC-333 A): 상품 판매 조건. 주문 생성·옵션 변경·결제 요청 전에 애플리케이션이 검사한다. '
       '① 스타일 `FIRST_DISPLAYED_AT` NOT NULL(컬러 옵션이면 스타일 컬러 `FIRST_DISPLAYED_AT`도), 판매 상태, 판매·공개 기간 안 (상품 PC-304 A) '
       '② 같은 SKU 수량 합 ≤ 스타일 1회 한도와 SKU 1회 한도 `PRD_SKU.PER_ORDER_LIMIT_QTY` 중 작은 값 (상품 PC-143 A) '
       '③ 예약 판매면 컬러·SKU 신규 예약 접수 중지 `PREORDER_SUSPENDED_AT`가 둘 다 NULL (상품 PC-130 A, PC-141 A). '
       '매일 검증 배치는 주문 일시가 그 스타일·컬러 최초 공개 일시보다 이른 주문 상품을 찾는다. 예: 공개 배치가 10:05에 커밋한 니트를 10:02에 URL로 주문하면 ①에서 거절')],
 check=['`UNIT_PRICE_AMT = SALE_PRICE_AMT + SKU_EXTRA_PRICE_AMT`, `SALE_PRICE_AMT <= LIST_PRICE_AMT` (5-2 C)',
        '`PRODUCT_AMT = UNIT_PRICE_AMT × ORDER_QTY`', '`ITEM_PAYMENT_AMT >= 0` (6-1 A. 결제 분담액 식은 테이블 간 조건, OC-231 A)',
        '`CONSUMER_WITHDRAWAL_RESTRICTION_CD`와 `CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN`은 함께 NULL이거나 함께 NOT NULL (5-9 A)',
        "`COLOR_CD REGEXP '^[A-Z0-9]{2,4}$'` (`utf8mb4_bin`이라 대소문자를 구분, 상품 `PRD_COLOR` CHECK와 같음, OC-330 A)",
        '`EMPLOYEE_PURCHASE_MARKET_PRICE_AMT` NOT NULL이면 `EMPLOYEE_PURCHASE_MARKET_PRICE_AMT >= ITEM_PAYMENT_AMT` (OC-28 A)',
        '`ADDED_SOURCE_TYPE_CD`에 맞는 FK 하나만 NOT NULL: `EXHIBITION` → `EXHIBITION_ID`, `CONTENT` → `DISPLAY_CONTENT_ID`, `AFFILIATE` → `AFFILIATE_ID`, `DIRECT` → 셋 다 NULL (OC-34 B, OC-36 B)',
        '번호 사본 (OC-351 A): `(EXHIBITION_ID IS NULL) = (EXHIBITION_NO IS NULL)` AND `(DISPLAY_CONTENT_ID IS NULL) = (DISPLAY_CONTENT_NO IS NULL)`'])

table(t='ORD_ORDER_ITEM_DETAIL', ko='주문 상품 상세 (할인·적립·상태·클레임 수량·공급·배송·구매 확정, 주문 상품과 1:1)', en='Order Item Detail',
 desc='주문 상품의 할인·사용 출처 배분, 적립 예정, 상태, 주문·클레임 수량, 공급·배송 시각, 구매 확정, 행 버전. 모든 주문 상품에 1행이고 주문 상품과 같은 트랜잭션에서 만든다 (2026-12-01 OC-231 A, OC-235 C, 사용자 지시로 규칙 5 예외). '
  '상품 정보(상품명·옵션)는 주문 상품의 상품 스냅샷에 있다. 상태의 원천이다 (7-1 A). 주문 뒤 바뀌는 값을 고치는 트랜잭션과 옵션 변경은 이 행을 잠그고 행 버전을 올린다 (OC-234 A). '
  '주문 상품과 걸친 조건은 "테이블 간 조건" 행으로 적었다. DB CHECK가 아니고, 애플리케이션이 같은 트랜잭션에서 검사하고 매일 검증 배치가 어긋난 행을 찾는다 (OC-131 A).',
 basis='OC-231 A(주문 상품에서 나눔), OC-232 B, OC-234 A, OC-235 C. 컬럼 근거는 1-5 A, 1-6 A, 1-7 A, 6-4 A, 6-8 A, 6-9 A, 7-1 A, 7-2 C, 7-5 A, 8-4 A, 10-7 A, OC-26 A, OC-152 A~OC-158 A, OC-192 A, OC-195 B',
 pk='`ORDER_ITEM_ID` 공유 PK (`AUTO_INCREMENT` 없음)', cache='-', delete='주문 상품과 함께 처리 (주문과 함께 삭제)', part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='주문과 같음',
 cols=[
 ('식별', [
  fk('ORDER_ITEM_ID','주문 상품 ID','Order Item Identifier','ORD_ORDER_ITEM','N','PK','주문 상품과 1:1. 모든 주문 상품에 만든다 (OC-231 A).'),
 ]),
 ('상태', [
  ('ORDER_ITEM_STATUS_CD','주문 상품 상태 코드','Order Item Status Code','VARCHAR(30)','N',"'PAYMENT_PENDING'",'CK (값 목록)','정상 흐름만 둔다. 수량을 모두 채우면 끝 상태로 바꾼다 (7-2 C). 상태와 취소·반품 수량의 조합은 CHECK로 막는다 (OC-244 A). 값 목록은 아래 값 행이다(OC-244 A로 정함).'),
  ('FINAL_STATUS_REACHED_AT','끝 상태 도달 일시','Final Status Reached At',TS,'Y','','','구매 확정·취소 완료·반품 완료가 된 시각. 거래 종료일 계산 (10-9 B).'),
 ]),
 ('주문·클레임 수량', [
  ('ORDER_QTY','주문 수량 (사본)','Order Quantity (Copy)','INT','N','','CK (1~99), CK (테이블 수준), 복합 FK','`ORD_ORDER_ITEM.ORDER_QTY`를 주문 때 복사하고 바꾸지 않는다. 취소·반품 수량 CHECK를 이 행에서 DB가 막게 하려고 둔다 (OC-232 B). 두 값이 같은지는 원본 UK(`ORDER_ITEM_ID`, `ORDER_QTY`)를 가리키는 복합 FK가 막는다 (OC-243 A).'),
  ('CANCELED_QTY','취소 수량','Canceled Quantity','INT','N','0','CK (>= 0)',('클레임 처리 트랜잭션과, 배송의 결품(피킹, 실사 부족, 입고 무산, 검수 양품 부족)을 받는 트랜잭션(1차부터, 결품 수량만큼)에서 증감 (1-6 A, OC-192 A, OC-322 A). '
   '결품과 고객 취소의 구분은 배송 출고 요청 상품의 결품 수량에서 본다. 피킹 결품은 배송 결품 확정·재고 해제(요청 키 `DLV_PICK:출고 요청 상품 ID:WMS 결품 통지 번호`, 배송 DC-107 재확인 A)와 한 트랜잭션에서 늘려, 같은 통지가 다시 오면 재고 해제·전환 이력 UK 위반으로 함께 롤백된다 (OC-242 A). 창고 이동 검수 양품 부족은 재고 해제 요청 키 `INSPECT_SHORT:{입고 예정 ID}:`(재고 IC-476 A·IC-481 A)로 같은 트랜잭션에서 늘린다 (OC-322 A). '
   '같은 트랜잭션에서 결제 환불 요청 행(사유 결품 환불, (출고 요청 상품, 결품 처리 키)마다 1건, 결제 PYC-157 A)도 저장한다 (OC-248 A, OC-321 A).')),
  ('RETURNED_QTY','반품 수량','Returned Quantity','INT','N','0','CK (>= 0)','청약철회 반품(17조 1항·3항, 구매 확정 뒤 3개월 반품 포함)만 센다. 교환과 품질보증 기간 안 하자 환급(보증 환급)은 바꾸지 않는다 (OC-63 C, OC-64 A).'),
 ]),
 ('할인·사용 출처', [  # OC-152 A, OC-154 B: 출처마다 주문 상품당 최대 1개 (OC-153 A)
  ('ITEM_DISCOUNT_AMT','상품 총할인 금액 (줄 합계)','Item Discount Total (Line Total, Generated)',AMT,'N','','생성 컬럼 (VIRTUAL)',
   '`GENERATED ALWAYS AS (ITEM_PRODUCT_COUPON_DISCOUNT_AMT + ITEM_CART_COUPON_DISCOUNT_AMT + ITEM_PROMOTION_DISCOUNT_AMT'
   ' + ITEM_PAYMENT_METHOD_DISCOUNT_AMT + ITEM_GRADE_DISCOUNT_AMT + ITEM_EMPLOYEE_DISCOUNT_AMT) VIRTUAL`. 애플리케이션은 값을 쓰지 않는다. 적립금·예치금 사용액은 넣지 않는다 (6-4 A, OC-152 A).'),
  fk('PRODUCT_MEMBER_COUPON_ID','상품 할인 회원 쿠폰 ID','Product Coupon Member Coupon Identifier','PRM_MEMBER_COUPON','Y','IX, CK (테이블 수준)','상품 하나에 상품 쿠폰 최대 1장 (OC-153 A). 부모가 2차라 FK 제약은 2차 (1차-6 A). 취소로 복원된 쿠폰도 이 행이 가리키는 동안 남는다 (OC-343 A, 프로모션 PM-48 A).'),
  amt('ITEM_PRODUCT_COUPON_DISCOUNT_AMT','상품 쿠폰 할인액 (줄 합계)','Item Product Coupon Discount Amount (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B). 쿠폰 ID가 있으면 > 0, 없으면 0 (OC-155 A).', ck='CK (>= 0), CK (테이블 수준)'),
  fk('CART_MEMBER_COUPON_ID','장바구니 할인 회원 쿠폰 ID','Cart Coupon Member Coupon Identifier','PRM_MEMBER_COUPON','Y','IX, CK (테이블 수준)','주문 전체에 거는 쿠폰. 주문 하나에 최대 1장이라 한 주문의 행은 모두 같은 값이거나 NULL이다(매일 검증, OC-153 A). 부모가 2차라 FK 제약은 2차 (1차-6 A) (OC-343 A).'),
  amt('ITEM_CART_COUPON_DISCOUNT_AMT','장바구니 쿠폰 할인 배분액 (줄 합계)','Item Cart Coupon Discount Allocation (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B). 적용 대상 상품 금액 비율로 나누고 남는 금액은 금액이 가장 큰 행(같으면 번호가 빠른 행)에 더한다 (6-4 A, 6-5 A).', ck='CK (>= 0), CK (테이블 수준)'),
  fk('PRODUCT_DISCOUNT_POLICY_ID','적용 상품 할인 정책 ID','Applied Promotion Identifier','PRM_DISCOUNT_POLICY','Y','IX, CK (테이블 수준)','상품 하나에 프로모션 최대 1개, 겹치면 혜택이 가장 큰 것 (OC-153 A). 즉시 할인·함께 구매 할인 정책. 부모가 2차라 FK 제약은 2차 (1차-6 A) (OC-343 A).'),
  amt('ITEM_PROMOTION_DISCOUNT_AMT','프로모션 할인액 (줄 합계)','Item Promotion Discount Amount (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B).', ck='CK (>= 0), CK (테이블 수준)'),
  fk('PAYMENT_METHOD_DISCOUNT_POLICY_ID','적용 결제 수단 할인 정책 ID','Applied Payment Method Promotion Identifier','PRM_DISCOUNT_POLICY','Y','IX, CK (테이블 수준)','우리 부담 결제 수단 조건 행사 (결제 10-4 B, 유형 `PAYMENT_METHOD_DISCOUNT`). 상품당 1개이고 상품 프로모션과 함께 적용한다 (OC-158 A). 부모가 2차라 FK 제약은 2차 (1차-6 A) (OC-343 A).'),
  amt('ITEM_PAYMENT_METHOD_DISCOUNT_AMT','결제 수단 행사 할인액 (줄 합계)','Item Payment Method Promotion Discount Amount (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B). 주문의 결제 수단 할인 합계와 조건 결제 수단 컬럼은 결제 넘김 사항(10-4 B)을 반영할 때 정한다. 그때까지 0 (OC-158 A).', ck='CK (>= 0), CK (테이블 수준)'),
  amt('ITEM_GRADE_DISCOUNT_AMT','등급 할인액 (줄 합계)','Item Grade Discount Amount (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B). 출처 ID 없음.'),
  fk('EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID','임직원 연간 할인 한도 ID','Employee Annual Discount Limit Identifier','MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT','Y','IX, CK (테이블 수준)','임직원 할인이 있는 상품만 (6-9 A). 부모가 2차 테이블이라 FK 제약은 2차 (1차-6 A).'),
  amt('ITEM_EMPLOYEE_DISCOUNT_AMT','임직원 할인액 (줄 합계)','Item Employee Discount Amount (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B).', ck='CK (>= 0), CK (테이블 수준)'),
  amt('ITEM_PURCHASE_POINT_USED_AMT','구매 적립금 사용 배분액 (줄 합계)','Item Purchase-Earned Point Used Allocation (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B). 구입 실적으로 적립된 자기적립마일리지 (부가가치세법 시행령 61조 1항·2항 9호, OC-26 A).'),
  amt('ITEM_OTHER_POINT_USED_AMT','기타 적립금 사용 배분액 (줄 합계)','Item Other-Earned Point Used Allocation (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B). 리뷰·이벤트·보상 등 구입 실적이 아닌 적립. 과세 처리는 정산에서 정한다 [확인 필요: 세무] (OC-26 A).'),
  amt('ITEM_DEPOSIT_USED_AMT','예치금 사용 배분액 (줄 합계)','Item Deposit Used Allocation (Line Total)','이 줄 전체(주문 수량분) 금액이다 (OC-384 B).'),
 ]),
 ('적립 예정', [
  ('POINT_EARN_RT','적용 적립률','Applied Point Accumulation Rate','DECIMAL(5,2)','N','0','CK (0~100)','등급 기본 + 상품별 추가 (6-8 A).'),
  amt('EXPECTED_POINT_EARN_AMT','적립 예정 금액','Expected Point Amount','결제 완료 때 원장에 "예정" 행을 만든다 (6-8 A).'),
 ]),
 ('공급·배송', [  # 시간 순 (OC-125 B, OC-127 A)
  ('DELIVERY_SERVICE_TYPE_CD','배송 서비스 유형 코드','Delivery Service Type Code','VARCHAR(30)','N','\'STANDARD\'','CK (값 목록)',
   '주문 때 고객이 고른 배송 서비스(일반 / 도착 보장). 같은 주문 안에서 상품마다 다를 수 있다 (OC-106 A). 배송 출고 요청이 이 값을 복사하고, 유형이 다르면 요청을 나눈다 (배송 DC-4 A, DC-23 A). '
   '값 목록은 배송 그룹 `DELIVERY_SERVICE_TYPE`을 함께 쓰고, 약정 조건(주문 마감 시각, 약정 일수, 보상 방식)은 그 그룹의 `ATTR`에 있다. 1차 판매는 모두 일반이다 (OC-325 A).'),
  ('GUARANTEED_ARRIVAL_DT','도착 보장일','Guaranteed Arrival Date','DATE','Y','','CK (테이블 수준)',
   '도착 보장 주문 상품에 고객에게 약속한 도착 일자. 주문 때 그 당시 약정 조건으로 계산해 고정하고, 지연 보상의 근거다. 배송 출고 요청 `GUARANTEED_ARRIVAL_DT`가 이 값을 복사한다. 도착 보장이면 NOT NULL, 일반이면 NULL (CK, OC-325 A).'),
  ('INITIAL_PROMISED_SUPPLY_DT','최초 약정 공급 예정일','Initial Promised Supply Date','DATE','Y','','','예약 판매 상품만 (상품 PC-42 B). 주문 생성 때 고른 SKU에 출고 예정 일정이 있으면 SKU 값, 없으면 스타일 컬러 값의 범위 마지막 일자 `SHIPMENT_EXPECTED_END_DT`(NULL이면 시작 일자 `SHIPMENT_EXPECTED_START_DT`)를 넣고 바꾸지 않는다. '
   '예: 네이비 "12-08 ~ 12-12 순차 출고"면 12-12, XXL만 SKU 예외 "12-15 ~ 12-19"면 12-19. 고지 범위 시작 일자는 표시 내용 이력 출고 예정 버전으로 본다 (상품 PC-44 A·PC-142 A·PC-194 A, OC-332 A).'),
  ('SUPPLY_ACTION_DUE_DT','공급 조치 기한','Supply Action Due Date','DATE','Y','','IX','결제 완료(선물은 수락) + 3영업일, 약정이 있으면 약정일 (8-4 A, 전자상거래법 15조 1항). 선물의 수락일 기준은 주문자가 결제 전에 확인한 약정이다 (부가 정보 `GIFT_SUPPLY_TERMS_CONFIRMED_AT`, OC-238 B). '
   '기한이 지났는데 다 출고되지 않은(주문 수량 − 취소 수량 − 출고 누계 > 0, 끝 상태 아님) 상품을 매일 찾고, 배송 출고 요청을 조인해 미출고 수량과 차단 사유를 함께 보인다. 출고 누계는 이 주문 상품을 가리키는 주문 원인 출고 요청 상품 `SHIPPED_QTY`의 합계이고 재발송 요청은 뺀다. 일부만 출고되어 `FIRST_SHIPPED_AT`이 채워진 상품도 남은 수량이 있으면 찾는다 (OC-247 A, OC-257 A).'),
  ('CURRENT_PROMISED_SUPPLY_DT','현재 약정 공급 예정일','Current Promised Supply Date','DATE','Y','','','주문 생성 때 최초 약정 공급 예정 일자와 같은 값을 넣고, 상품 출고 예정 일정이 바뀌면 같은 원천·규칙으로 이 값만 고친다(지연 통지는 공급 기한 조, OC-332 A).'),
  ('SUPPLY_DIFFICULTY_NOTIFIED_AT','공급 곤란 통지 일시','Supply Difficulty Notified At',TS,'Y','','','전자상거래법 15조 2항. 통지 발송은 `NTF`, 환급은 클레임. 결품 통지는 `NTF` 발송 결과가 돌아올 때 채운다 (OC-324 A).'),
  ('SUPPLY_DIFFICULTY_REASON_CD','공급 곤란 사유 코드','Supply Difficulty Reason Code','VARCHAR(30)','Y','','CK (값 목록)','배송의 결품을 받는 트랜잭션에서 채운다: 피킹·실사 부족·입고 무산은 `OUT_OF_STOCK`, 창고 이동 검수 양품 부족은 `QUALITY_ISSUE`. 같은 줄에 결품이 다시 오면 마지막 원인으로 덮어쓰고, 경위는 배송 결품 사유·결품 처리 키에서 본다 (OC-324 A).'),
  ('SHIPMENT_REQUESTED_AT','출고 요청 일시','Shipment Requested At',TS,'Y','','','창고에 넘긴 시각. 공급 조치의 기록 (1-5 A).'),
  ('FIRST_SHIPPED_AT','첫 출고 일시','Shipped At (First Shipment)',TS,'Y','','','첫 출고가 창고를 출발한 일시. 나뉘어 출고되면 첫 출고 때만 채우고 바꾸지 않는다. 배송 도메인이 출발 트랜잭션에서 채운다 (1-7 A, OC-257 A). ' 
   '다 출고됐는지는 이 값이 아니라 출고 누계(배송 출고 요청 상품 `SHIPPED_QTY` 합계)로 본다 (공급 기한 감시, OC-257 A).'),
  ('DELIVERED_AT','배송 완료 일시','Delivered At',TS,'Y','','','청약철회 기간·자동 구매 확정 계산 (1-7 A, 7-5 A). 배송 완료 수량(배송 DC-68 A·DC-72 A)이 주문 수량 − 취소 수량에 닿은 운송장의 배송 완료 일시다. ' 
   '운송장이 배송 완료될 때 판정하고, 취소 수량을 늘리는 트랜잭션(1차는 결품)도 같은 트랜잭션에서 다시 판정한다. 이미 배송 완료된 운송장만으로 닿으면 판정에 든 마지막 운송장의 배송 완료 일시를 쓴다 (OC-256 A).'),
 ]),
 ('구매 확정', [
  ('PURCHASE_CONFIRMED_AT','구매 확정 일시','Purchase Confirmed At',TS,'Y','','',''),
  ('PURCHASE_CONFIRMATION_METHOD_CD','구매 확정 방식 코드','Purchase Confirmation Method Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','고객 / 자동(배송 완료 + N일, 7일 이상, 하한은 CHECK, OC-195 B) / 관리자 (7-5 A).'),
 ]),
 ('동시 수정 감지', [
  ('ROW_VER','행 버전','Row Version Number','BIGINT','N','0','','주문 상품 상세에만 둔다. 상태·클레임 수량·공급·배송·구매 확정을 바꿀 때는 물론, 옵션 변경(주문 상품의 SKU·상품 스냅샷 수정)도 이 행을 `SELECT … FOR UPDATE`로 잠그고 버전을 올린다. 상태 이력의 행 버전은 이 값이다 (10-7 A, OC-161 B, OC-234 A).'),
 ]),
 ],
 idx=['IX `IX_ORD_ORDER_ITEM_DETAIL_SUPPLY_ACTION_DUE_DT` (공급 기한 감시, 8-4 A)', 'IX `IX_ORD_ORDER_ITEM_DETAIL_ORDER_ITEM_STATUS_CD_DELIVERED_AT` (자동 구매 확정)',
      ('IX `IX_ORD_ORDER_ITEM_DETAIL_PRODUCT_MEMBER_COUPON_ID`, `IX_ORD_ORDER_ITEM_DETAIL_CART_MEMBER_COUPON_ID`, `IX_ORD_ORDER_ITEM_DETAIL_PRODUCT_DISCOUNT_POLICY_ID`, `IX_ORD_ORDER_ITEM_DETAIL_PAYMENT_METHOD_DISCOUNT_POLICY_ID`,'
       ' `IX_ORD_ORDER_ITEM_DETAIL_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID` (반품 때 쿠폰 복원, 행사별 정산, OC-152 A)'),
      '행 간 조건 (OC-153 A): 한 주문(`ORD_ORDER_ITEM.ORDER_ID`로 묶음)의 `CART_MEMBER_COUPON_ID`는 모두 같은 값이거나 NULL (애플리케이션 검사 + 매일 검증 배치)',
      'FK `FK_ORD_ORDER_ITEM_DETAIL_ORDER_ITEM_ID_ORDER_QTY` (`ORDER_ITEM_ID`, `ORDER_QTY`) → `ORD_ORDER_ITEM` UK3. 단일 FK(`ORDER_ITEM_ID`)와 따로 둔다. OC-232 B의 테이블 간 조건(사본 = 원본)을 DB가 대신 막는다 (OC-243 A)'],
 check=['배송 서비스 유형 (OC-325 A): `DELIVERY_SERVICE_TYPE_CD` = GUARANTEED_ARRIVAL이면 `GUARANTEED_ARRIVAL_DT` NOT NULL, = STANDARD이면 NULL',
        '`CANCELED_QTY + RETURNED_QTY <= ORDER_QTY` (1-6 A. 주문 수량 사본으로 이 행에서 막는다, OC-232 B)',
        '상태와 수량 조합 (7-2 C, OC-244 A): `ORDER_ITEM_STATUS_CD` = CANCELED이면 `CANCELED_QTY = ORDER_QTY`, = RETURNED이면 `RETURNED_QTY > 0 AND CANCELED_QTY + RETURNED_QTY = ORDER_QTY`, 그 밖의 상태면 `CANCELED_QTY + RETURNED_QTY < ORDER_QTY`',
        '결제 전 상태 (OC-244 A): `ORDER_ITEM_STATUS_CD` IN (PAYMENT_PENDING, PAYMENT_EXPIRED, GIFT_ACCEPT_PENDING)이면 `CANCELED_QTY = 0 AND RETURNED_QTY = 0`',
        ('출처 ID와 할인액 짝 (5개: 상품 쿠폰, 장바구니 쿠폰, 프로모션, 결제 수단 행사, 임직원): `(ID IS NULL AND 금액 = 0) OR (ID IS NOT NULL AND 금액 > 0)`.'
         ' 금액은 NOT NULL이라 ID가 NULL이면 금액 0만 통과한다 (OC-155 A)'),
        '`PURCHASE_CONFIRMED_AT`과 `PURCHASE_CONFIRMATION_METHOD_CD`는 함께 NULL이거나 함께 NOT NULL (7-5 A)',
        ('확정 방식이 `AUTO`이면 `DELIVERED_AT IS NOT NULL AND PURCHASE_CONFIRMED_AT >= DATE(DELIVERED_AT) + INTERVAL 8 DAY` (받은 날 다음 날부터 7일이 지난 0시). '
         '배송 완료 일시가 NULL이면 막는다. 정책값 `ORDER_POLICY.AUTO_PURCHASE_CONFIRM_DAYS` N이 7보다 작게 잘못 바뀌어도 자동 확정을 거절한다 (7-5 A, 전자상거래법 17조 1항, OC-195 B) [확인 필요: 법률 검토, 초일 불산입 기산]')])

table(t='ORD_ORDER_ITEM_STATUS_HIST', ko='주문 상품 상태 이력', en='Order Item Status History',
 desc=('주문 상품 상태가 바뀔 때마다 1행. 주문 상태 이력은 따로 두지 않는다 (7-3 C). 고치거나 지우지 않는다 (결제 만료 주문 삭제 때만 함께 삭제). '
  '첫 행은 주문 상품을 만드는 트랜잭션에서 쓰는 "NULL → 결제 대기"다. 상태는 조건부 갱신(`WHERE 현재 상태 = 이전 상태`)으로 바꿔 같은 요청이 두 번 와도 한 번만 반영되고, 0행이 바뀌면 이력도 쓰지 않는다 (OC-162 B). '
  '잘못 바꾼 상태는 사유 `CORRECTION` 행으로 직전 행을 되돌린다 (OC-166 B). 2026-12-01 컬럼 검토로 행 버전, 원인 컬럼 4개를 더했다 (OC-160~OC-173). '
  '같은 날 결품 취소 사유와 원인 출고 요청 상품·배치 실행 컬럼을 더했다 (OC-191 B, OC-194 A). '
  '2026-12-04 컬럼 검토로 배송 완료 판정 근거 4개, 원인 결품 처리 키, 정정 유형을 더했다 (OC-270~OC-281). 같은 날 다시 연 질문으로 이번 취소 수량과 자동 확정 기준 배송 완료 일시를 더하고, 업무 발생 일시의 출처는 사유 코드 값 속성에 두었다 (OC-282 A, OC-283 C, OC-284 C). '
  '상태가 바뀌지 않고 첫 출고 일시·배송 완료 일시만 고치는 정정은 이력이 아니라 주문 처리 기록 변경 유형 `FULFILLMENT_TIME_CORRECTION`에 남긴다 (OC-277 B, 1차부터 OC-383 A). '
  '처리 기록이 2차라 1차에는 관리자 배송 완료 시각 오입력을 정정 행과 다시 배송 완료 행(이력 2행)으로 고치고, 박스 일부 무효의 고치기 전 출고 일시는 배송 출고 기록에서 읽는다 (OC-277 재확인 B). '
  '2026-12-04 외부 검토(`0cd72a9` 기준)로 결제 기한 경과 처리 계기(승인 직전 만료와 배치 실행 ID 필수 조건의 충돌을 풂), 이번 변경 출고·반품 수량, 배송 완료 판정 추가 수량 4개, '
  '자동 확정 기준 행 2개, 근거 고객 문의를 더했다 (OC-285~OC-298). 같은 날 주문 무결성 검토로 배송 완료 뒤 미수령 확정 정정(유형 미수령 확정, 배송 DC-152 A)과 되돌림 근거 2개를 더하고, '
  '자동 확정 기준 행은 자동 확정 행 바로 앞 이력 행으로 고른다 (OC-299~OC-302). 재검토로 미수령 감소로 다시 판정한 계기를 더하고 미수령 재확정 근거를 운송장 상품 줄과 확정 일시까지 4개로 넓혔다 (OC-312~OC-314).'),
 basis='7-3 C, 7-4 B, 선행 6·8, 컬럼 검토 OC-160~OC-173, OC-191~OC-197, OC-270~OC-284, OC-285~OC-298, OC-299~OC-302, OC-312~OC-314', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='삭제하지 않음 (이력). 주문과 함께만 지운다 (결제 만료 주문 삭제, 10년 삭제 배치, OC-254 A)', part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='주문과 같음',
 cols=[
 ('식별', [
  ('ORDER_ITEM_STATUS_HIST_ID','주문 상품 상태 이력 ID','Order Item Status History Unique Identifier',ID,'N','','PK',''),
  fk('ORDER_ITEM_ID','주문 상품 ID','Order Item Identifier','ORD_ORDER_ITEM','N','UK1','주문 단위 조회는 주문 상품과 조인한다 (주문 ID 복사 안 함, OC-160 B).'),
  ('AFTER_ORDER_ITEM_ROW_VER','변경 후 주문 상품 행 버전','Order Item Row Version After Change','BIGINT','N','','UK1',
   '상태를 바꾼 직후의 주문 상품 상세 `ORD_ORDER_ITEM_DETAIL.ROW_VER` (10-7 A, 2026-12-01 OC-234 A로 행 버전은 상세에만 있다). 같은 주문 상품 안의 이력 순서이고, 같은 변경이 두 번 들어가면 UK가 막는다. 상태 외 갱신에도 버전이 올라 번호는 이어지지 않는다 (OC-161 B). ' 
   'MySQL `UPDATE`에는 `RETURNING`이 없어, `SELECT … FOR UPDATE`로 잠그며 읽은 버전을 조건으로 `ROW_VER = ROW_VER + 1` 조건부 UPDATE를 하고 바뀐 행이 1인지 확인한 뒤 애플리케이션이 읽은 버전 + 1을 넣는다. 0행이면 이력을 쓰지 않는다 (OC-259 A).'),
 ]),
 ('상태 변경', [
  ('BEFORE_STATUS_CD','변경 전 상태 코드','Order Item Status Code Before Change','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','첫 행만 NULL (OC-168 A). ' + ITEM_STATUS + '.'),
  ('AFTER_STATUS_CD','변경 후 상태 코드','Order Item Status Code After Change','VARCHAR(30)','N','','CK (값 목록), CK (테이블 수준)','허용되지 않은 전이는 매일 검증 배치가 찾는다 (7-4 B). 검증은 행 버전 순서로 직전 행의 다음 상태 = 이번 행의 이전 상태인지도 본다.'),
  ('STATUS_CHANGED_AT','상태 변경 업무 발생 일시','Status Change Business Occurred At',TS,'N','','',
   '업무가 실제로 일어난 시각. 호출하는 쪽이 원천 시각(결제 승인 일시, 출고 일시, 배송 완료 일시)을 넣고, 원천 시각이 없으면(기한 경과, 자동 구매 확정, 관리자 처리) 처리 시각을 넣는다. 기본값 없음. 기록 시각은 `CREATED_AT`. 늦게 입력한 행은 앞 행보다 이를 수 있고 순서는 행 버전으로 본다 (OC-164 A). '
   '이 값이 원천 시각(`SOURCE_EVENT`)·처리 시각(`PROCESSING_TIME`)·관리자 입력(`ADMIN_ENTERED`) 중 무엇인지는 사유 코드 값의 공통코드 속성(`ATTR`)에 두고, 배송 상태 반영은 판정 계기 `ADMIN_ENTRY`이면 관리자 입력이다. 컬럼은 두지 않는다 (OC-284 C, OC-279 B 변경).'),
 ]),
 ('사유', [
  ('STATUS_CHANGE_REASON_CD','상태 변경 사유 코드','Status Change Reason Code','VARCHAR(30)','N','','CK (값 목록), CK (테이블 수준)',
   '모든 행에 둔다 (OC-167 A). 고객 주문 내역의 안내 문구는 이 값의 공통코드 `ATTR`에 둔다 (OC-170 B).'),
  ('STATUS_CORRECTION_TYPE_CD','상태 정정 유형 코드','Status Correction Type Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)',
   ('사유가 `CORRECTION`이면 필수, 그 밖에는 NULL (OC-275 A). 관리자 입력 오류, 출고 확정 무효(배송 DC-119 A), 미수령 확정(배송 DC-152 A, OC-299 A), 시스템·연동 오반영을 가려 유형별로 센다. 경위는 상세 사유에 쓴다 (OC-166 B). '
    '출고 확정 무효·미수령 확정 정정은 배송 트랜잭션이 쓰므로 등록 행위자가 `SYSTEM`이다. '
    '정정 행의 원인 컬럼은 모두 NULL이고, 되돌린 행의 원인은 행 버전 순서로 바로 앞 행에서 읽는다 (OC-276 C).')),
  ('STATUS_CHANGE_REASON_CN','상태 변경 상세 사유','Status Change Reason Content (Not Shown to Customer)','VARCHAR(334)','Y','','CK (테이블 수준)',('내부 기록이고 고객에게 보이지 않는다 (OC-170 B, 논리명 OC-198 A). 사유가 `OTHER`·`CORRECTION`이면 필수 (OC-166 B, OC-167 A). '
   '관리자가 배송 상태를 반영한 행이면 무엇을 보고 시각을 넣었는지 필수 (예: "CJ 조회 11/4 18:20 배달 완료", OC-196 C).')),
  ('SOURCE_INQUIRY_ID','원인 고객 문의 ID','Basis Customer Inquiry Identifier',ID,'Y','','FK → `CLM_INQUIRY`, CK (테이블 수준)',
   ('관리자가 쓴 행(등록 행위자 유형 `ADMIN`: 관리자 처리, 정정, 1차 관리자 배송 완료 입력, 기타 등)에서 그 처리를 하게 만든 고객 문의 (OC-297 A). '
    '문의 없이 하는 관리자 처리도 있어 필수가 아니고, 등록 행위자가 관리자가 아니면 NULL (CHECK). 1:1 문의 `CLM_INQUIRY`를 가리키는 FK다(문의가 3차라 FK 제약은 3차, 1차-6 A, 차수-8 A). '
    '문의는 종료 + 3년에 파기되고 이력은 10년 남으므로, 문의 파기 배치가 이 칸을 NULL로 바꾼다. 이때 수정 컬럼·행 버전은 바꾸지 않는다(OC-85 A와 같은 예외) (고객센터 CL-53 A, OC-354 A). 예: 고객 문의 CS-3301 "배송 완료로 떴는데 안 받았다"를 확인하고 관리자 입력 오류를 정정한 행이면 그 문의.')),
 ]),
 ('원인', [  # OC-163 A: FK 없는 값 참조 (결제·배송 파티션 제거, 결제 11-1 A, OC-77 B)
  ('SOURCE_PAYMENT_ID','원인 결제 ID','Causing Payment Identifier',ID,'Y','','CK (테이블 수준)','사유가 결제 승인·결제 실패이면 필수, 그 밖에는 NULL. 결제 재시도 중 어느 건인지 가리킨다. FK 없는 값 참조 (OC-163 A).'),
  ('SOURCE_SHIPMENT_REQUEST_ID','원인 출고 요청 ID','Causing Shipment Request Identifier',ID,'Y','','CK (테이블 수준)','사유가 출고 요청 생성·결품 취소이면 필수, 그 밖에는 NULL. FK 없는 값 참조 (OC-163 A, OC-191 B).'),
  ('SOURCE_SHIPMENT_REQUEST_ITEM_ID','원인 출고 요청 상품 ID','Causing Shipment Request Item Identifier',ID,'Y','','CK (테이블 수준)',
   ('사유가 결품 취소이거나, 결품으로 취소 수량이 늘어 배송 완료를 다시 판정한 행(판정 계기 `CANCEL_QTY_INCREASED`)이면 필수, 그 밖에는 NULL (OC-191 B, OC-273 A). 결품을 판정한 배송 출고 요청 상품이다. '
    '실사 부족·입고 무산·검수 양품 부족 결품은 결품 처리 키에 요청 상품 ID가 들어 있지 않아 이 컬럼으로 찾는다. FK 없는 값 참조 (OC-163 A). '
    '이 줄의 대상 주문 상품(배송 출고 요청 상품 `ORDER_ITEM_ID`)이 이 행의 `ORDER_ITEM_ID`와 같은지는 저장 때 애플리케이션이 확인하고 매일 검증이 다시 본다(다르면 오류). '
    '피킹 결품 키(`DLV_PICK:`)이면 키 가운데의 출고 요청 상품 ID도 이 값과 같아야 한다 (OC-319 A).')),
  ('OUT_OF_STOCK_PROCESS_KEY_VAL','원인 결품 처리 키','Causing Out-of-Stock Process Key Value','VARCHAR(100)','Y','','CK (테이블 수준)',
   ('결품이 상태를 바꾼 행(사유 결품 취소, 결품으로 다시 판정한 배송 완료)이면 필수, 그 밖에는 NULL (OC-273 A). 배송이 넘긴 값을 그대로 쓰고, 재고 확보 해제의 요청 키·결제 환불 요청의 결품 처리 키와 같다. '
    '접두어로 원인을 가린다: 피킹 결품 `DLV_PICK:출고 요청 상품 ID:WMS 결품 통지 번호`, 실사 부족 `WMS_COUNT:`, 입고 무산 `PLAN_CANCEL:`, 검수 양품 부족 `INSPECT_SHORT:{입고 예정 ID}:` (배송 DC-107 재확인 A·DC-169 A, 재고 IC-175 A·IC-187 A·IC-481 A, OC-322 A). '
    '이번에 취소된 수량은 `CHANGE_CANCELED_QTY`에 두고, 같은 키의 재고 확보 해제 수량과 같은지 매일 검증한다 (OC-282 A, OC-274 B 변경). 예: 니트 3벌 중 W-501 통지 1벌 결품(상태 그대로, 이력 없음) 뒤 W-502 통지 1벌 결품으로 배송 완료를 다시 판정하면 `DLV_PICK:41:W-502`.')),
  ('CHANGE_CANCELED_QTY','이번 변경 취소 수량','Canceled Quantity in This Change','INT','Y','','CK (테이블 수준)',
   ('사유가 결품 취소이거나 판정 계기가 `CANCEL_QTY_INCREASED`인 행이면 필수(1 이상), 그 밖에는 NULL (OC-282 A, OC-274 B 변경). 이 상태 변경을 일으킨 결품·취소로 이번에 늘어난 주문 상품 취소 수량이고, 누계는 주문 상품 상세에서 본다 (OC-165 B). '
    '같은 트랜잭션에서 쓰는 재고 확보 해제 수량(결품) 또는 클레임 상품 취소 수량(2차)과 같은지는 매일 검증 배치가 본다. 예: 니트 3벌 중 W-501 1벌 결품 뒤 W-502 1벌 결품으로 다시 판정하면 1 (누계 2).')),
  ('SOURCE_SHIPMENT_ID','원인 출고 ID','Causing Shipment Identifier',ID,'Y','','CK (테이블 수준)',('사유가 배송 상태 반영(출고, 배송 완료, 1차 관리자 배송 완료, 결품으로 다시 판정한 배송 완료 포함)이면 필수, 그 밖에는 NULL. 배송 완료 행은 판정 근거 운송장(`DELIVERY_BASIS_SHIPMENT_WAYBILL_ID`)이 속한 출고다 (OC-256 A, OC-271 A). '
    '주문 상품의 배송 완료 일시는 출고의 배송 완료가 아니라 판정에 든 운송장의 배송 완료 일시다 (배송 DC-68 A·DC-72 A). FK 없는 값 참조 (OC-163 A).')),
  ('CHANGE_SHIPPED_QTY','이번 변경 출고 수량','Shipped Quantity in This Change','INT','Y','','CK (테이블 수준)',
   ('사유가 배송 상태 반영이고 다음 상태가 출고인 행이면 필수(1 이상), 그 밖에는 NULL (OC-288 A). 이 출발로 실제 나간 이 주문 상품의 수량이다. '
    '주문 상품은 첫 출고 때 한 번만 출고로 바뀌므로(두 번째 박스는 상태가 그대로라 이력 없음, OC-257 A) 보통 첫 출발 수량이고, 출고 확정 무효 정정 뒤 다시 출고로 바뀐 행도 채운다. '
    '원인 출고의 운송장 상품 중 이 주문 상품 줄의 포장 수량 합계와 같은지는 매일 검증 배치가 본다. 뒤에 출고 되돌림(배송 DC-123 A) 등으로 배송 쪽 수량이 바뀌어도 당시 값이 남는다. '
    '예: 니트 5벌 중 12-02 출고 4001로 2벌이 먼저 나가면 2 (12-04 출고 4002의 3벌은 이력 행 없음).')),
  ('SOURCE_CLAIM_ID','원인 클레임 ID','Causing Claim Identifier',ID,'Y','','CK (테이블 수준)',('사유가 클레임 완료(취소·반품 완료)이거나, 2차 고객 취소로 취소 수량이 늘어 배송 완료를 다시 판정한 행이면 필수, 그 밖에는 NULL (OC-273 A). '
    '클레임 상품 ID는 두지 않는다. 한 클레임 안에 같은 주문 상품 행이 여럿이면 클레임 설계 때 더한다 (OC-281 C). FK 없는 값 참조 (OC-163 A).')),
  ('CHANGE_RETURNED_QTY','이번 변경 반품 수량','Returned Quantity in This Change','INT','Y','','CK (테이블 수준)',
   ('사유가 클레임 완료이고 다음 상태가 반품 완료인 행이면 필수(1 이상), 그 밖에는 NULL (OC-294 A). 이 클레임으로 이번에 늘어난 주문 상품 반품 수량이고, 누계는 주문 상품 상세에서 본다 (OC-165 B). '
    '이번 변경 취소 수량(OC-282 A)과 짝이다. 상태가 그대로인 부분 반품은 이력 행이 없다. 클레임 상품 반품 수량과 같은지는 2차 매일 검증이 본다. '
    '예: 니트 4벌 중 1벌 취소, 앞 클레임 C-10으로 2벌 반품 뒤 이번 클레임 C-11로 1벌을 반품해 반품 완료가 되면 1.')),
  ('REPLACEMENT_ORDER_ID','대체 주문 ID','Replacement Order Identifier',ID,'Y','','CK (테이블 수준)','사유가 새 주문으로 대체이면 그 새 주문, 그 밖에는 NULL. FK 없이 값으로 둔다 (OC-171 A, OC-77 B. 당시 이유인 주문 파티션은 OC-254 A로 없앴고 값 참조는 그대로).'),
  ('SOURCE_BATCH_RUN_ID','원인 배치 실행 ID','Causing Batch Run Identifier',ID,'Y','','CK (테이블 수준)',
   ('사유가 자동 구매 확정·선물 입력 기한 경과이거나, 결제 기한 경과이고 처리 계기가 만료 배치(`EXPIRY_BATCH`)이면 필수, 그 밖에는 NULL. 승인 직전 기한 확인(`APPROVAL_GATE`)으로 만료한 행은 배치가 돌지 않았으므로 NULL이다 (OC-285 A, OC-194 A 변경). '
    '잘못 돈 실행 하나가 만든 행만 골라 정정한다. 재고 결제 만료 해제 키와 같은 실행 ID. 배치 실행 이력 `SYS_BATCH_RUN.BATCH_RUN_ID`(`BIGINT`) 값 참조, FK 없음 (OC-194 A, 배치 BT-20 A·BT-21 A, OC-347 A)')),
  ('PAYMENT_EXPIRY_TRIGGER_CD','결제 기한 경과 처리 계기 코드','Payment Timeout Trigger Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)',
   ('사유가 결제 기한 경과이면 필수, 그 밖에는 NULL (OC-285 A). 만료 배치(`EXPIRY_BATCH`)가 만료했는지, 결제 승인 선점이 주문 행을 잠근 뒤 기한이 지난 것을 보고 그 자리에서 만료했는지(`APPROVAL_GATE`, OC-258 A)를 가린다. '
    '만료 배치면 배치 실행 ID 필수, 승인 직전 기한 확인이면 배치 실행 ID NULL (CHECK). 판정에 쓴 결제 기한은 주문의 결제 만료 일시(만료 뒤 바뀌지 않음)로 보고 이력에 복사하지 않는다 (OC-286 B). '
    '결제 시도 상한 도달 행에 적용 상한도 남기지 않는다 (OC-287 B, OC-195 B와 같은 기준). '
    '예: 결제 기한 14:00인 주문 1001을 고객이 14:01에 결제를 이어 가다 승인 선점에서 만료하면 `APPROVAL_GATE`, 주문 1002를 14:05 만료 배치(실행 7781)가 만료하면 `EXPIRY_BATCH`.')),
 ]),
 ('배송 완료 판정', [  # OC-270 A, OC-271 A, OC-272 A
  ('DELIVERY_JUDGMENT_TRIGGER_CD','배송 완료 판정 계기 코드','Delivery Completion Judgment Trigger Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)',
   ('사유가 배송 상태 반영이고 다음 상태가 배송 완료인 행이면 필수, 그 밖에는 NULL (OC-270 A). 운송장 배송 완료 반영, 1차 관리자 배송 완료 입력, 취소 수량 증가로 다시 판정(OC-256 A), 미수령 감소로 다시 판정(배송 DC-160 A, OC-312 A)을 가린다. '
    '다시 판정한 행은 업무 발생 일시가 판정에 든 운송장의 배송 완료 일시라 기록 일시보다 이르다. 업무 발생 일시의 출처(원천 시각·처리 시각·관리자 입력)는 사유와 이 값으로 정해진다 (OC-279 B, 정책명세 상태 이력 조).')),
  ('DELIVERY_BASIS_SHIPMENT_WAYBILL_ID','배송 완료 판정 근거 출고 운송장 ID','Delivery Completion Basis Waybill Identifier',ID,'Y','','CK (테이블 수준)',
   ('판정 계기와 같은 행에서 필수, 그 밖에는 NULL (OC-271 A). 배송 완료 수량을 주문 수량 − 취소 수량에 닿게 한, 판정에 든 마지막 운송장이고 그 배송 완료 일시가 주문 상품 상세 `DELIVERED_AT`이다 (배송 DC-68 A·DC-72 A). '
    '재발송 출고의 운송장일 수 있다. 원인 출고 `SOURCE_SHIPMENT_ID`에 속하고 이 주문 상품을 담은 운송장인지는 애플리케이션 검사 + 매일 검증 배치. FK 없는 값 참조 (OC-163 A). '
    '예: 출고 4001의 W1(니트 2벌, 12-02 배송 완료), W2(니트 1벌, 12-03 배송 완료)이면 W2.')),
  ('JUDGMENT_DELIVERED_QTY','배송 완료 판정 실제 인도 수량','Delivery Judgment Delivered Quantity','INT','Y','','CK (테이블 수준)',
   ('판정 계기와 같은 행에서 필수, 그 밖에는 NULL (OC-272 A). 판정 때 더한 운송장 상품 실제 인도 수량 합계(담은 수량 − 확정 미수령 수량, 훼손 대체 재발송 줄 제외, 배송 DC-106 A). '
    '나중에 미수령이 확정되어 운송장 상품 수량이 바뀌어도 당시 판정을 다시 볼 수 있다. 모든 행에 취소·반품 누계를 두지 않는 것은 그대로다 (OC-165 B).')),
  ('JUDGMENT_REQUIRED_QTY','배송 완료 판정 필요 수량','Delivery Judgment Required Quantity','INT','Y','','CK (테이블 수준)',
   '판정 계기와 같은 행에서 필수, 그 밖에는 NULL (OC-272 A). 판정 때의 주문 수량 − 취소 수량. 예: 니트 3벌 중 1벌 결품이면 2이고, 실제 인도 2 ≥ 2라 배송 완료다.'),
  ('JUDGMENT_CONTRIBUTING_WAYBILL_CNT','배송 완료 판정 기여 운송장 수','Delivery Judgment Contributing Waybill Count','INT','Y','','CK (테이블 수준)',
   ('판정 계기와 같은 행에서 필수(1 이상), 그 밖에는 NULL (OC-289 A). 판정에서 실제 인도 수량을 1개 이상 더한 운송장 수(중복 없이, 재발송 운송장 포함)이고, 판정 근거 운송장은 그중 마지막 하나다. '
    '어느 운송장들이었는지는 남기지 않는다 (OC-292 B). 예: 한 박스로 3벌을 받았으면 1, W1 2벌(12-02)·W2 1벌(12-03)로 나눠 받았으면 2.')),
  ('JUDGMENT_CONFIRMED_SHORTAGE_QTY','배송 완료 판정 차감 확정 미수령 수량','Delivery Judgment Deducted Confirmed Shortage Quantity','INT','Y','','CK (테이블 수준)',
   ('판정 계기와 같은 행에서 필수(차감이 없으면 0, 0 이상), 그 밖에는 NULL (OC-290 A). 판정에 든 운송장 상품 줄의 확정 미수령 수량 합계다 (배송 DC-73 B). '
    '판정 인도 수량은 포장 수량 − 확정 미수령 수량의 합계라(훼손 대체 줄 제외, 배송 DC-106 A) 두 값을 더하면 보낸 수량이다. 뒤에 미수령 확정이 바뀌어도 당시 차감분이 남는다. '
    '예: 니트 3벌을 보내 1벌 미수령이 확정되고 재발송 1벌을 받은 뒤 판정하면 1 (인도 3, 보낸 수량 4).')),
  ('JUDGMENT_RESHIP_DELIVERED_QTY','배송 완료 판정 재발송 인도 수량','Delivery Judgment Reshipment Delivered Quantity','INT','Y','','CK (테이블 수준)',
   ('판정 계기와 같은 행에서 필수(없으면 0, 0 이상, 판정 인도 수량 이하), 그 밖에는 NULL (OC-291 A). 판정 인도 수량 중 재발송 근거 `SHORTAGE`(미수령 보충)·`WHOLE_BOX`(박스 전체) 줄에서 온 수량이다 (배송 DC-106 A). '
    '원출고분은 판정 인도 수량 − 이 값이다. 예: 원출고 W1로 2벌, 미수령 보충 재발송 W3으로 1벌을 받아 판정하면 1 (인도 3).')),
  ('JUDGMENT_DAMAGE_RESHIP_EXCLUDED_QTY','배송 완료 판정 제외 훼손 대체 인도 수량','Delivery Judgment Excluded Damage Replacement Delivered Quantity','INT','Y','','CK (테이블 수준)',
   ('판정 계기와 같은 행에서 필수(없으면 0, 0 이상), 그 밖에는 NULL (OC-291 A). 판정 시점에 배송 완료된 재발송 근거 `DAMAGE_REPLACEMENT`(훼손 대체) 줄의 인도 수량이다. '
    '이미 받은 수량이라 판정에서 뺀다 (배송 DC-106 A). 예: 원출고 3벌을 다 받았는데 1벌이 훼손되어 대체품 1벌(W4)을 받았으면 고객은 4벌을 받았지만 판정 인도 3, 이 값 1.')),
 ]),
 ('미수령 재확정 근거', [  # OC-300 A, OC-313 A (그룹 이름·컬럼 이름 변경, 2026-12-04)
  ('SHORTAGE_RECONFIRM_SHIPMENT_WAYBILL_ID','미수령 재확정 근거 출고 운송장 ID','Shortage Reconfirmation Basis Waybill Identifier',ID,'Y','','CK (테이블 수준)',
   ('미수령 되돌림 행(정정 유형 `RECEIPT_SHORTAGE`)과 미수령 감소로 다시 판정한 행(판정 계기 `SHORTAGE_QTY_DECREASED`)이면 필수, 그 밖에는 NULL (OC-300 A, OC-313 A). 미수령을 다시 확정한 운송장이고, 판정 근거 운송장(마지막 박스)과 다를 수 있다. '
    '정정 행은 원인 컬럼을 비우는 규칙(OC-276 C)의 예외로 되돌림 행만 근거를 남긴다. FK 없는 값 참조 (OC-163 A). 이름은 OC-313 A로 `DELIVERY_REOPEN_BASIS_WAYBILL_ID`에서 바꿈. 예: 니트 3벌을 W1 2벌, W2 1벌로 받아 판정 근거가 W2인데 W1에서 1벌 미수령이 확정되면 W1.')),
  ('SHORTAGE_RECONFIRM_SHIPMENT_REQUEST_ITEM_ID','미수령 재확정 근거 출고 요청 상품 ID','Shortage Reconfirmation Basis Shipment Request Item Identifier',ID,'Y','','CK (테이블 수준)',
   ('근거 운송장과 함께 필수, 그 밖에는 NULL (OC-313 A). 배송 운송장 상품은 복합 PK (`WAYBILL_ID`, `SHIPMENT_REQUEST_ITEM_ID`)라 운송장만으로는 줄이 정해지지 않는다(재발송 줄이 같은 박스에 들 수 있음). '
    '두 값이 미수령을 다시 확정한 운송장 상품 줄 하나를 가리킨다. 결품 원인의 `SOURCE_SHIPMENT_REQUEST_ITEM_ID`와 다른 컬럼이다. FK 없는 값 참조. 예: W1 줄 (W1, 41). '
    '이 출고 요청 상품의 대상 주문 상품이 이 행의 `ORDER_ITEM_ID`와 같은지는 저장 때 애플리케이션이 확인하고 매일 검증이 다시 본다(다르면 오류). 예: 한 박스의 셔츠 줄 (W1, 42)을 니트 행이 가리키면 시각·증감이 맞아도 오류 (OC-318 A).')),
  ('SHORTAGE_RECONFIRMED_AT','미수령 재확정 일시','Shortage Reconfirmation Basis Confirmed At',TS,'Y','','CK (테이블 수준)',
   ('근거 운송장과 함께 필수, 그 밖에는 NULL (OC-313 A). 그 운송장 상품 줄의 배송 `SHORTAGE_DAMAGE_CONFIRMED_AT`을 같은 트랜잭션에서 복사한 값이다. 업무 발생 일시(`STATUS_CHANGED_AT`)는 되돌림 행은 처리 시각, 복귀 행은 마지막 운송장 배송 완료 일시라 확정 일시와 다르므로 대조 기준으로 쓰지 않는다. '
    '매일 검증은 근거 줄의 대상 주문 상품이 이 행과 같은지 먼저 보고(다르면 오류, OC-318 A), 같으면 그 줄의 `SHORTAGE_DAMAGE_CONFIRMED_AT`이 이 값과 같을 때 확정 미수령 − 직전 확정 미수령(배송 DC-162 A) = 증감 수량을 대조하고, 다르면(그 뒤 다시 확정) 대조 불가로 집계한다. '
    '미수령 확정 트랜잭션은 같은 처리 시각을 이 행의 `CREATED_AT`에도 넣지만(배송 DC-163 A), 이관·재적재로 기록 일시가 바뀔 수 있어 대조에는 이 사본만 쓴다 (OC-320 A). 예: 12-09 14:00.')),
  ('SHORTAGE_DELTA_QTY','미수령 재확정 증감 수량','Shortage Reconfirmation Change Quantity','INT','Y','','CK (테이블 수준)',
   ('근거 운송장과 함께 필수, 그 밖에는 NULL. 되돌림 행은 1 이상(늘어난 확정 미수령), 미수령 감소로 다시 판정한 행은 −1 이하(줄어든 수량, 음수) (OC-300 A, OC-313 A). 이름은 OC-313 A로 `DELIVERY_REOPEN_SHORTAGE_DELTA_QTY`에서 바꿈. '
    '뒤에 미수령 확정이 다시 바뀌어도 당시 값이 남는다. 예: W1에서 1벌 추가 확정이면 1, 그 1벌을 찾아 0으로 다시 확정하면 −1.')),
 ]),
 ('자동 구매 확정 기준', [  # OC-283 C
  ('AUTO_CONFIRM_BASIS_DELIVERED_AT','자동 구매 확정 기준 배송 완료 일시','Auto Purchase Confirmation Basis Delivered At',TS,'Y','','CK (테이블 수준)',
   ('사유가 자동 구매 확정이면 필수, 그 밖에는 NULL (OC-283 C, OC-278 B 변경). 배치가 확정할 때 잠근 주문 상품 상세의 `DELIVERED_AT`을 그대로 넣는다. 뒤에 배송 완료 일시를 정정해도 어느 시각을 기준으로 확정했는지 이 행에 남는다. '
    '확정 가능 일시는 따로 두지 않고 이 값의 날짜 + 8일 0시(받은 날 다음 날부터 7일, OC-195 B의 CHECK 식)로 계산하며, 정책 일수 N은 남기지 않는다(OC-195 B). 예: 11-04 18:20이 기준이면 가능 일시는 11-12 00:00.')),
  ('AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID','자동 구매 확정 기준 배송 완료 이력 ID','Auto Purchase Confirmation Basis Status History Identifier',ID,'Y','',
   '복합 FK (`ORDER_ITEM_ID`, 이 컬럼) → 같은 테이블 UK, CK (테이블 수준)',
   ('사유가 자동 구매 확정이고 기준 배송 완료 일시를 배송 완료 이력 행에서 가져왔으면 그 행, 그 밖에는 NULL (OC-293 A). 1차에는 자동 확정 행마다 이 값이 있다(시각 오입력도 정정 행 + 다시 배송 완료 행으로 고침, OC-277 재확인 B). '
    '같은 주문 상품 안의 행만 가리키도록 복합 FK `FK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ACB_OISH_ID`(원래 이름 `FK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_AUTO_CONFIRM_BASIS_STATUS_HIST_ID`, MY-6 A)가 '
    'UK (`ORDER_ITEM_ID`, `ORDER_ITEM_STATUS_HIST_ID`)를 가리킨다. 기준 일시는 값, 이 컬럼은 그 값을 가져온 행이다. '
    '배치는 잠근 뒤 기준을 직접 고른다: 상태 이력은 사슬(바로 앞 행의 다음 상태 = 이번 행의 이전 상태, OC-245 A)이라 자동 확정 행 바로 앞 이력 행(다음 상태 배송 완료)이 지금 유효한 배송 완료 행이다. '
    '그 행 뒤에 같은 주문 상품의 시각 정정 처리 기록 중 변경 후 값에 배송 완료 일시가 있는 기록이 있으면 처리 기록 쪽을 고른다 (OC-309 A). 매일 검증도 "가리킨 행 = 자동 확정 행 바로 앞 이력 행"과 시각 일치를 본다. 정정으로 효력을 잃은 행(아래 예의 501)은 거절된다 (OC-302 A). '
    '예: 11-04 18:20 배송 완료(이력 501) → 정정(502) → 같은 시각으로 다시 배송 완료(503)이면 503.')),
  fk('AUTO_CONFIRM_BASIS_ORDER_RECORD_ID','자동 구매 확정 기준 처리 기록 ID','Auto Purchase Confirmation Basis Order Record Identifier','ORD_ORDER_RECORD','Y','CK (테이블 수준)',
   ('사유가 자동 구매 확정이고 기준 배송 완료 일시를 주문 처리 기록의 출고·배송 완료 일시 정정 행(변경 유형 `FULFILLMENT_TIME_CORRECTION`, OC-277 B)에서 가져왔으면 그 행, 그 밖에는 NULL (OC-293 A). '
    '처리 기록이 2차라 1차에는 늘 NULL이다. 자동 확정 행은 이 컬럼과 기준 배송 완료 이력 중 정확히 하나를 채운다 (CHECK). '
    '고르는 기록은 자동 확정 행 바로 앞 이력 행(배송 완료)보다 뒤의 같은 주문·같은 주문 상품 출고·배송 완료 일시 정정 기록 중 변경 후 JSON에 `DELIVERED_AT`이 있는 것의 가장 늦은 행(기록 일시, 같으면 ID 순)이고, '
    '변경 후 배송 완료 일시 = 기준 일시여야 한다. 그런 기록이 없으면 이력 행이 기준이다 (애플리케이션 검사 + 매일 검증, OC-302 A, OC-309 A). 첫 출고 일시만 고친 기록은 후보가 아니다. '
    '예: 배송 완료 시각을 11-05 09:00으로 고친 9001 뒤에 첫 출고 일시만 고친 9002가 있으면 기준은 9001.')),
 ]),
 ],
 idx=['UK `UK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ROW_VER` (`ORDER_ITEM_ID`, `AFTER_ORDER_ITEM_ROW_VER`), 주문 상품 FK 인덱스를 겸함 (OC-161 B)',
      ('UK `UK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_OISH_ID` (원래 이름 `UK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ORDER_ITEM_STATUS_HIST_ID`, MY-6 A) '
       '(`ORDER_ITEM_ID`, `ORDER_ITEM_STATUS_HIST_ID`): 자동 구매 확정 기준 이력 복합 FK가 가리키는 대상 (OC-293 A)'),
      ('IX `IX_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ACB_OISH_ID` (원래 이름 `IX_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_AUTO_CONFIRM_BASIS_STATUS_HIST_ID`, MY-6 A) '
       '(`ORDER_ITEM_ID`, `AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID`): 같은 테이블 복합 FK `FK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ACB_OISH_ID`의 인덱스 (OC-293 A)'),
      'IX `IX_ORD_ORDER_ITEM_STATUS_HIST_AUTO_CONFIRM_BASIS_ORDER_RECORD_ID` (FK 2차, OC-293 A)', 'IX `IX_ORD_ORDER_ITEM_STATUS_HIST_SOURCE_INQUIRY_ID` (FK 2차, 문의 파기 배치가 비울 행 찾기, OC-354 A)',
      'IX `IX_ORD_ORDER_ITEM_STATUS_HIST_STATUS_CHANGED_AT` (`STATUS_CHANGED_AT`): 관리자 대시보드가 오늘 고객 취소·철회 반품·취소·반품 수량을 셀 때 오늘 행만 찾기 (OC-388 A)'],
 check=['`BEFORE_STATUS_CD IS NULL` ⇔ `AFTER_STATUS_CD = PAYMENT_PENDING` (첫 행만, 결제 대기로 돌아가는 전이는 없음, OC-168 A)',
        '`BEFORE_STATUS_CD <> AFTER_STATUS_CD`. 이전 상태가 NULL이면 UNKNOWN이라 통과하고, 이는 첫 행에 맞다 (OC-168 A)',
        '사유가 `OTHER`·`CORRECTION`이면 `STATUS_CHANGE_REASON_CN` NOT NULL (OC-166 B, OC-167 A)',
        '사유가 `DELIVERY_UPDATE`이고 `CREATED_BY_TYPE_CD = ADMIN`이면 `STATUS_CHANGE_REASON_CN` NOT NULL (관리자 입력 시각의 근거, OC-196 C)',
        ('사유와 원인 짝 (OC-167 A, OC-171 A, OC-191 B, OC-194 A): `ORDER_CREATED` ⇔ `BEFORE_STATUS_CD IS NULL`, `SOURCE_PAYMENT_ID` NOT NULL ⇔ 사유 `PAYMENT_APPROVED`·`PAYMENT_FAILED`, '
         '`SOURCE_SHIPMENT_REQUEST_ID` NOT NULL ⇔ `SHIPMENT_REQUESTED`·`OUT_OF_STOCK_CANCELED`, `SOURCE_SHIPMENT_REQUEST_ITEM_ID` NOT NULL ⇔ `OUT_OF_STOCK_CANCELED` 또는 결품으로 다시 판정한 배송 완료(OC-273 A), '
         '`SOURCE_SHIPMENT_ID` NOT NULL ⇔ `DELIVERY_UPDATE`, `SOURCE_CLAIM_ID` NOT NULL ⇔ `CLAIM_COMPLETED` 또는 2차 고객 취소로 다시 판정한 배송 완료(OC-273 A), `REPLACEMENT_ORDER_ID` NOT NULL ⇔ `REPLACED_BY_NEW_ORDER`, '
         '`SOURCE_BATCH_RUN_ID` NOT NULL ⇔ `AUTO_CONFIRMATION`·`GIFT_TIMEOUT` 또는 (`PAYMENT_TIMEOUT` AND `PAYMENT_EXPIRY_TRIGGER_CD` IS NOT NULL AND `PAYMENT_EXPIRY_TRIGGER_CD` = `EXPIRY_BATCH`) '
         '(OC-191 B, OC-194 A, OC-285 A로 승인 직전 기한 확인 만료는 NULL. 처리 계기 비교에 IS NOT NULL을 함께 써서 계기가 NULL인 행에서 조건이 UNKNOWN이 되지 않게 한다, 지시 규칙 4). '
         '나머지 사유(`CORRECTION` 포함, OC-276 C)는 원인 7개와 결품 처리 키가 모두 NULL'),
        ('결품 원인 (OC-273 A, 문장은 OC-298 A로 세 갈래로 나눠 씀, 식은 그대로): 공통으로 `OUT_OF_STOCK_PROCESS_KEY_VAL` IS NULL ⇔ `SOURCE_SHIPMENT_REQUEST_ITEM_ID` IS NULL. '
         '① 사유 `OUT_OF_STOCK_CANCELED`(전량 결품 취소) → 키 NOT NULL. '
         '② `DELIVERY_JUDGMENT_TRIGGER_CD` IS NOT NULL AND `DELIVERY_JUDGMENT_TRIGGER_CD` = `CANCEL_QTY_INCREASED`(취소 증가로 배송 완료 다시 판정) → (키 IS NOT NULL AND `SOURCE_CLAIM_ID` IS NULL) OR (키 IS NULL AND `SOURCE_CLAIM_ID` IS NOT NULL). '
         '③ ①·②가 아닌 행 → 키 NULL'),
        '결제 기한 경과 처리 계기 (OC-285 A): (`STATUS_CHANGE_REASON_CD` = `PAYMENT_TIMEOUT`) ⇔ `PAYMENT_EXPIRY_TRIGGER_CD` IS NOT NULL',
        ('이번 변경 출고 수량 (OC-288 A): (`STATUS_CHANGE_REASON_CD` = `DELIVERY_UPDATE` AND `AFTER_STATUS_CD` = `SHIPPED`)이면 `CHANGE_SHIPPED_QTY IS NOT NULL AND CHANGE_SHIPPED_QTY >= 1`, '
         '아니면 `CHANGE_SHIPPED_QTY` IS NULL'),
        ('이번 변경 반품 수량 (OC-294 A): (`STATUS_CHANGE_REASON_CD` = `CLAIM_COMPLETED` AND `AFTER_STATUS_CD` = `RETURNED`)이면 `CHANGE_RETURNED_QTY IS NOT NULL AND CHANGE_RETURNED_QTY >= 1`, '
         '아니면 `CHANGE_RETURNED_QTY` IS NULL'),
        '(`STATUS_CHANGE_REASON_CD` = `CORRECTION`) ⇔ `STATUS_CORRECTION_TYPE_CD` IS NOT NULL (OC-275 A)',
        ('이번 변경 취소 수량 (OC-282 A): (`STATUS_CHANGE_REASON_CD` = `OUT_OF_STOCK_CANCELED` OR (`DELIVERY_JUDGMENT_TRIGGER_CD` IS NOT NULL AND `DELIVERY_JUDGMENT_TRIGGER_CD` = `CANCEL_QTY_INCREASED`))이면 '
         '`CHANGE_CANCELED_QTY IS NOT NULL AND CHANGE_CANCELED_QTY >= 1`, 아니면 `CHANGE_CANCELED_QTY` IS NULL. 판정 계기 비교에 IS NOT NULL을 함께 써서, 판정 계기가 NULL인 행에서 조건이 UNKNOWN이 되어 잘못 채운 수량이 통과하지 않게 한다 (지시 규칙 4)'),
        '(`STATUS_CHANGE_REASON_CD` = `AUTO_CONFIRMATION`) ⇔ `AUTO_CONFIRM_BASIS_DELIVERED_AT` IS NOT NULL (OC-283 C)',
        ('자동 구매 확정 기준 행 (OC-293 A): 사유 `AUTO_CONFIRMATION`이면 (`AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID` IS NULL) <> (`AUTO_CONFIRM_BASIS_ORDER_RECORD_ID` IS NULL) (정확히 하나), '
         '아니면 `AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID` IS NULL AND `AUTO_CONFIRM_BASIS_ORDER_RECORD_ID` IS NULL'),
        '근거 고객 문의 (OC-297 A): `SOURCE_INQUIRY_ID` IS NULL OR `CREATED_BY_TYPE_CD` = `ADMIN`',
        ('미수령 재확정 근거 (OC-299 A, OC-300 A, OC-312 A, OC-313 A): ① (`STATUS_CORRECTION_TYPE_CD` IS NOT NULL AND `STATUS_CORRECTION_TYPE_CD` = `RECEIPT_SHORTAGE`)이면 '
         '`BEFORE_STATUS_CD` = `DELIVERED` AND `AFTER_STATUS_CD` = `SHIPPED` AND 근거 4개(`SHORTAGE_RECONFIRM_SHIPMENT_WAYBILL_ID`, `SHORTAGE_RECONFIRM_SHIPMENT_REQUEST_ITEM_ID`, `SHORTAGE_RECONFIRMED_AT`, `SHORTAGE_DELTA_QTY`) IS NOT NULL AND `SHORTAGE_DELTA_QTY` >= 1 '
         '② (`DELIVERY_JUDGMENT_TRIGGER_CD` IS NOT NULL AND `DELIVERY_JUDGMENT_TRIGGER_CD` = `SHORTAGE_QTY_DECREASED`)이면 `BEFORE_STATUS_CD` = `SHIPPED` AND 근거 4개 IS NOT NULL AND `SHORTAGE_DELTA_QTY` <= −1 '
         '③ 그 밖에는 근거 4개 IS NULL. 유형·계기가 NULL인 행은 ①·② 왼쪽이 거짓이라 ③으로 간다 (지시 규칙 4)'),
        ('배송 완료 판정 짝 (OC-270 A, OC-271 A, OC-272 A, OC-289 A~OC-291 A): (`STATUS_CHANGE_REASON_CD` = `DELIVERY_UPDATE` AND `AFTER_STATUS_CD` = `DELIVERED`)이면 `DELIVERY_JUDGMENT_TRIGGER_CD`, `DELIVERY_BASIS_SHIPMENT_WAYBILL_ID`, '
         '`JUDGMENT_DELIVERED_QTY`, `JUDGMENT_REQUIRED_QTY`, `JUDGMENT_CONTRIBUTING_WAYBILL_CNT`, `JUDGMENT_CONFIRMED_SHORTAGE_QTY`, `JUDGMENT_RESHIP_DELIVERED_QTY`, `JUDGMENT_DAMAGE_RESHIP_EXCLUDED_QTY` '
         '8개 모두 NOT NULL, 아니면 8개 모두 NULL'),
        ('`JUDGMENT_REQUIRED_QTY` IS NULL OR (`JUDGMENT_REQUIRED_QTY` >= 1 AND `JUDGMENT_DELIVERED_QTY` IS NOT NULL AND `JUDGMENT_DELIVERED_QTY` >= `JUDGMENT_REQUIRED_QTY`). '
         '필요 수량이 NULL인 행은 위 짝 CHECK가 인도 수량도 NULL로 막는다 (OC-272 A, 지시 규칙 4)'),
        ('판정 추가 수량 (OC-289 A~OC-291 A): `JUDGMENT_REQUIRED_QTY` IS NULL OR (`JUDGMENT_CONTRIBUTING_WAYBILL_CNT` >= 1 AND `JUDGMENT_CONFIRMED_SHORTAGE_QTY` >= 0 '
         'AND `JUDGMENT_RESHIP_DELIVERED_QTY` >= 0 AND `JUDGMENT_RESHIP_DELIVERED_QTY` <= `JUDGMENT_DELIVERED_QTY` AND `JUDGMENT_DAMAGE_RESHIP_EXCLUDED_QTY` >= 0). '
         '필요 수량이 NOT NULL이면 위 짝 CHECK로 네 값도 NOT NULL이라 비교가 UNKNOWN이 되지 않는다 (지시 규칙 4)'),
        ('여러 행 규칙 (매일 검증, 7-4 B): 직전 행의 다음 상태 = 이번 행의 이전 상태, `CORRECTION` 행은 직전 행을 정확히 되돌린 전이(이전·다음 상태가 직전 행과 반대)만 허용 (OC-166 B). '
         '정정 유형 `DISPATCH_VOIDED`이면 직전 행의 원인 출고에 배송 쪽 출고 확정 무효 기록이 있다 (OC-275 A). 근거 운송장은 원인 출고에 속하고 이 주문 상품을 담았다 (OC-271 A). '
         '결품 원인 출고 요청 상품의 대상 주문 상품 = 이 행의 주문 상품이고, 피킹 결품 키(`DLV_PICK:`)의 가운데 출고 요청 상품 ID = 원인 출고 요청 상품 ID (다르면 오류, OC-319 A). '
         '이번 변경 취소 수량 = 재고 확보 해제 수량(2차 고객 취소는 클레임 상품 취소 수량) (OC-282 A). 확보는 ① 출고 요청 상품 ID가 원인 출고 요청 상품인 확보, 없으면 ② 이 주문 상품 ID로 잡은 확보 순서로 찾고 그 확보의 같은 결품 처리 키 해제 이력을 더한다(검수 결품 키는 같은 입고 예정의 여러 주문 상품이 함께 씀, 재고 IC-483 A, OC-323 A). '
         '이번 변경 출고 수량 = 원인 출고 운송장 상품 중 이 주문 상품 줄의 포장 수량 합계 (OC-288 A). '
         '판정 추가 수량은 판정 행이 생긴 다음 날 검증에서 운송장 상품의 확정 미수령 수량·재발송 근거별 인도 수량과 대조한다 (OC-289 A~OC-291 A). '
         '판정 대상 운송장 상품 줄 중 하나라도 확정 일시(`SHORTAGE_DAMAGE_CONFIRMED_AT`)나 배송 완료 반영이 판정 행의 `CREATED_AT`보다 뒤면 그 판정 행은 대조 불가로 집계한다 (OC-314 A). '
         '자동 확정 기준 이력 행은 자동 확정 행 바로 앞 이력 행(다음 상태 배송 완료)이고 업무 발생 일시 = 기준 배송 완료 일시, 기준 처리 기록 행은 그 뒤 같은 주문·같은 주문 상품의 `FULFILLMENT_TIME_CORRECTION` 행 중 변경 후 JSON에 `DELIVERED_AT`이 있는 가장 늦은 행이고 변경 후 배송 완료 일시 = 기준 일시 (OC-293 A, OC-302 A, OC-309 A). '
         '미수령 재확정 근거가 있는 행: 근거 출고 요청 상품의 대상 주문 상품 = 이 행의 주문 상품(다르면 오류, OC-318 A). 같으면 (근거 운송장, 근거 출고 요청 상품) 줄의 `SHORTAGE_DAMAGE_CONFIRMED_AT` = `SHORTAGE_RECONFIRMED_AT`일 때 확정 미수령 − 직전 확정 미수령 = `SHORTAGE_DELTA_QTY`, 다르면 대조 불가로 집계. '
         '대조 기준은 사본이고 `CREATED_AT`은 쓰지 않는다 (OC-300 A, OC-313 A, OC-320 A, 배송 DC-162 A). '
         '이번 변경 반품 수량 = 클레임 상품 반품 수량 (2차, OC-294 A)'),
        '현재 상태 규칙 (매일 검증, OC-245 A): 모든 주문 상품에 첫 행(`ORDER_CREATED`)이 있고, 주문 상품 상세의 현재 상태 = 행 버전이 가장 큰 이력 행의 다음 상태. 상태 외 갱신에도 행 버전이 오르므로 현재 행 버전과 마지막 이력 버전이 같을 필요는 없다'])

# =========================================================== 주문 기록
table(t='ORD_ORDER_RECORD', ko='주문 처리 기록 (변경 이력·관리자 메모)', en='Order Record (Change History and Admin Memo)',
 desc=('주문에 생긴 일을 시간순으로 쌓는다. 1차에는 관리자 배송지 변경(작업 지시 전, OC-374 A)과 주문 보류·해제 변경 행만 쓰고, 나머지 변경 유형·메모 행·고객 안내 발송 일시는 2차부터 쓴다 (OC-376 A~OC-378 A, 2026-12-13 1차로 당김). 주문이나 주문 상품의 상태가 아닌 값이 바뀔 때(배송지·보류·선물·회원 연결·옵션) 변경 행 1행, 상담원·MD·창고 담당자가 내부 메모를 쓰거나 정정·고정 해제·철회·후속 완료할 때 메모 행 1행. 변경 행은 변경 유형, 메모 행은 메모 처리 코드에 값이 있고 정확히 하나만 채운다 (OC-217 A, OC-225 B). '
  '상태 변경은 주문 상품 상태 이력에 남긴다. 메모는 고객에게 보이지 않는다. 새 행으로 덧붙이고 지우지 않는다 (결제 만료 주문 삭제와 10년 삭제 배치 때만 함께 삭제, OC-254 A). '
  '고치는 예외는 셋: 개인정보 파기, 잘못 쓴 메모 철회 때 원래 메모의 본문 NULL·철회 일시(OC-220 A), 고객 안내 발송 뒤 발송 일시(OC-223 A). '
  '2026-12-01 주문 변경 이력(OC-16 A)과 주문 관리자 메모(OC-17 A)를 합쳤고 (OC-144 A, OC-145 B), 같은 날 요청자·본인 확인·결제 조정·메모 운영 컬럼을 더했다 (OC-199~OC-224). '
  '결제의 추가 결제·환불 요청·결제 취소는 `ADDRESS_CHANGE_ORDER_RECORD_ID`(배송지 변경 행만 값, OC-199 C, OC-252 A로 일반 컬럼)의 UK를 가리킨다.'),
 basis='컬럼 검토 OC-16 A (5-5 A 변경), OC-17 A, OC-21 A, 7-6 A, 통합 OC-144 A~OC-151 B, 보강 OC-199~OC-224', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=('새 행으로 덧붙이고 지우지 않음 (기록). 주문과 함께만 지운다 (결제 만료 주문 삭제, 10년 삭제 배치, OC-254 A). 개인정보(바꾸기 전 배송지 암호문, 메모 내용)는 주문과 같은 기한에 NULL, 요청 IP·기기 식별 값은 기록 일시 3개월 뒤 NULL (OC-92 C와 같은 배치, OC-210 A, OC-211 A)'),
 part='없음 (OC-254 A, 10-3 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 주문 계열 9개 테이블은 파티션 없이 FK를 지킨다 (MY-7 A)', keep='개인정보: 주문과 같음 (요청 IP·기기는 3개월), 행: 주문과 같음', pii=True,
 cols=[
 ('식별', [
  ('ORDER_RECORD_ID','주문 처리 기록 ID','Order Record Unique Identifier',ID,'N','','PK','변경 행과 메모 행이 함께 쓰는 번호 (OC-145 B).'),
  ('ADDRESS_CHANGE_ORDER_RECORD_ID','배송지 변경 기록 ID','Order Change History Identifier (Delivery Address Change Rows Only)',ID,'Y','','UK, UK2, CK (테이블 수준)',
   ('배송지 변경 행을 넣은 같은 트랜잭션에서 애플리케이션이 `LAST_INSERT_ID()`로 자기 행 번호(`ORDER_RECORD_ID`)를 채운다. 다른 행은 NULL. '
    'MySQL 생성 컬럼과 CHECK는 `AUTO_INCREMENT` 컬럼을 쓸 수 없어 생성 컬럼(`CASE WHEN … THEN ORDER_RECORD_ID END`)을 일반 컬럼으로 바꿨다 (OC-252 A). '
    '"값 = 자기 행 번호"와 "배송지 변경 행이면 값이 있음"은 애플리케이션 검사와 매일 검증 배치가 확인한다. 돈이 걸리는 변경은 배송지 변경(도서산간 차액, OC-107 A)뿐이라 그 행만 값이 있다 (OC-199 C). '
    '결제 `PAY_PAYMENT`, `PAY_REFUND_REQUEST`, `PAY_PAYMENT_REFUND`의 `ADDRESS_CHANGE_ORDER_RECORD_ID` FK가 이 UK를 가리켜 보류 해제·메모 등 다른 행 번호를 거절한다 (OC-145 B, OC-149 A). '
    '결제 행과 근거 기록의 주문이 같은지: 환불 요청은 (`ORDER_ID`, `ADDRESS_CHANGE_ORDER_RECORD_ID`) 복합 FK가 UK2를 가리켜 DB가 막고, 결제 취소·결제 부가 정보(추가 결제 원인)는 애플리케이션 검사 + 매일 검증 배치가 본다 (OC-260 A).')),
  fk('ORDER_ID','주문 ID','Order Identifier','ORD_ORDER','N','IX, UK2','UK2는 결제 환불 요청 복합 FK의 대상 (OC-260 A).'),
  ('ORDER_ITEM_ID','대상 주문 상품 ID','Target Order Item Identifier',ID,'Y','','FK → `ORD_ORDER_ITEM` (복합 FK (`ORDER_ID`, 이 컬럼) → UK), IX, CK (테이블 수준)',
   ('옵션 변경·출고·배송 완료 일시 정정이면 필수 (OC-21 A, OC-277 B), 메모 행은 상품을 지정할 때만 (OC-218 A), 그 밖에는 NULL. '
    '복합 FK (`ORDER_ID`, `ORDER_ITEM_ID`) → 주문 상품 UK (`ORDER_ID`, `ORDER_ITEM_ID`)로 같은 주문의 상품만 가리킨다. 이 컬럼이 NULL이면 MySQL은 복합 FK를 검사하지 않아 상품을 지정하지 않는 행은 그대로다 (OC-305 A, OC-203 C 변경). '
    '예: 주문 1001의 시각 정정 기록이 주문 1002의 상품을 가리키면 거절.')),
 ]),
 ('변경 내용', [
  ('ORDER_CHANGE_TYPE_CD','주문 변경 유형 코드','Order Change Type Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','변경 행이면 NOT NULL, 메모 행은 NULL. 메모는 변경이 아니라 유형 값을 두지 않고 메모 처리 코드로 구분한다 (OC-146 A를 OC-225 B로 변경).'),
  ('RECORDED_AT','기록 일시','Recorded At',TS,'N','CURRENT_TIMESTAMP(6)','','변경 행은 변경이 반영된 시각, 메모 행은 작성 시각. 주문 화면의 처리 기록을 이 값 순서로 보여 준다 (OC-151 B). 행 버전은 두지 않는다 (OC-216 C).'),
  ('BEFORE_VALUE_JSON','변경 전 값 (개인정보 제외)','Before Value JSON (Excluding Personal Information)','JSON','Y','','CK (테이블 수준)',
   '보류 사유 코드, 이전 SKU·사이즈·컬러 스냅샷, 연결 방식, 고치기 전 첫 출고 일시·배송 완료 일시(OC-277 B) 등 개인정보가 아닌 값. 잠금 해제 행은 해제 직전의 `GUEST_LOOKUP_LOCKED_UNTIL_AT`이 필수 속성이다 (애플리케이션 검사, OC-209 B). 메모 행은 NULL (OC-150 A).'),
  ('AFTER_VALUE_JSON','변경 후 값 (개인정보 제외)','After Value JSON (Excluding Personal Information)','JSON','Y','','CK (테이블 수준)','메모 행은 NULL (OC-150 A). 잠금 해제 수단과 인증 로그 ID는 컬럼으로 옮겨 넣지 않는다 (OC-207 C, OC-208 C).'),
  ('BEFORE_PERSONAL_VALUE_ENC','변경 전 개인정보 값 암호문','Before Personal Information Value Ciphertext','VARBINARY(1279)','Y','','CK (테이블 수준)',
   ('배송지 변경 때 바꾸기 전 수령인 이름·휴대폰, 우편번호, 도로명·지번·상세 주소, 수령 장소를 JSON으로 묶어 암호화 (평문 최대 1,250바이트 = 값 995 + 키·따옴표). '
    '공동현관 출입 방법과 배송 요청은 주문에서 일찍 지우는 값이라 넣지 않는다 (5-8 B, OC-105 A, OC-202 C). 다음 값은 주문 상세 행에 있다. 파기·분리 보관 때 NULL (10-1 A, 10-11 A). 메모 행은 NULL (OC-150 A).')),
 ]),
 ('배송지 변경 결제 조정', [
  ('SUPERSEDED_ORDER_RECORD_ID','대체된 이전 배송지 변경 기록 ID','Superseded Order Record Identifier',ID,'Y','','CK (테이블 수준)',
   ('이 배송지 변경으로 효력을 잃은 같은 주문의 이전 배송지 변경 행. 그 행을 근거로 한 준비·인증 완료 추가 결제를 원인 철회로 만료한다 (결제 PYC-38 A). '
    '자기 참조 FK 없는 값 참조 (OC-77 B. 당시 이유인 파티션은 OC-254 A로 없앴고 값 참조는 그대로). 배송지 변경 행만, 같은 주문인지는 애플리케이션 검사 + 매일 검증 (OC-200 A).')),
  ('PAYMENT_ADJUSTMENT_AMT','배송지 변경 결제 조정 금액','Payment Adjustment Amount by Address Change','DECIMAL(15,0)','Y','','CK (테이블 수준)',
   '+ 추가 청구, − 환불, 0 조정 없음(아직 받지 않은 추가비 철회 포함). 배송지 변경 행이면 NOT NULL, 그 밖에는 NULL. 결제·환불 금액과 매일 대사한다 (6-10 A, OC-201 B).'),
  ('BEFORE_REMOTE_AREA_CD','변경 전 도서산간 구분 코드','Remote Area Type Code Before Change','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','바꾸기 전 배송지의 판단. 배송지 변경 행이면 NOT NULL (OC-201 B). `REMOTE_AREA_CD`와 같은 값 목록.'),
  ('AFTER_REMOTE_AREA_CD','변경 후 도서산간 구분 코드','Remote Area Type Code After Change','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','새 배송지의 판단 (OC-107 A, OC-201 B). 주문의 `REMOTE_AREA_CD`는 주문 때 값으로 고정한다.'),
 ]),
 ('원인·대상', [
  ('TARGET_ORDER_RECORD_ID','대상 처리 기록 ID','Target Order Record Identifier',ID,'Y','','IX, CK (테이블 수준)',
   ('이 행이 되돌리거나 이어 받는 같은 주문의 원래 행: 보류 해제 → 보류, 회원 연결 취소 → 회원 연결, 메모 정정·고정 해제·철회·후속 완료 → 원래 메모(작성·정정 행). '
    '그 밖에는 NULL (CHECK). FK 없는 값 참조, 대상 유형·같은 주문은 애플리케이션 검사 + 매일 검증 (OC-213 A).')),
  ('SOURCE_PAYMENT_ID','원인 결제 ID','Causing Payment Identifier',ID,'Y','','CK (테이블 수준)','보류 행이고 사유가 결제 확인(`PAYMENT_REVIEW`, FDS 검토 판정, 결제 9-1 A)이면 필수, 그 밖에는 NULL. FK 없는 값 참조 (상태 이력 OC-163 A와 같음, OC-212 A).'),
 ]),
 ('요청자·본인 확인', [
  ('REQUESTER_TYPE_CD','요청자 유형 코드','Requester Type Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','변경을 요청한 사람. 처리한 사람은 시스템 컬럼 `CREATED_BY`. 변경 행이면 NOT NULL, 메모 행은 NULL (OC-204 A).'),
  ('REQUEST_CHANNEL_CD','접수 경로 코드','Request Channel Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','변경 행이면 NOT NULL, 메모 행은 NULL. 값 목록은 공유 그룹 `REQUEST_CHANNEL`(소유 `SYS`, 고객센터 1:1 문의도 씀, CL-47 A, OC-356 A). 상담 문의 연결은 `SOURCE_INQUIRY_ID` (OC-205 A, OC-355 A).'),
  fk('SOURCE_INQUIRY_ID','원인 고객 문의 ID','Basis Consultation Inquiry Identifier','CLM_INQUIRY','Y','IX, CK (테이블 수준)',
     '이 처리를 하게 만든 1:1 문의(전화·채팅·이메일 상담도 문의 행, 고객센터 CL-66 A). 문의 없이 받은 전화도 있어 선택이고, 접수 경로가 고객 화면이면 NULL (CHECK). 문의 파기 배치가 NULL로 바꾼다(수정 컬럼·행 버전 그대로, OC-354 A와 같음) (고객센터 CL-69 A, OC-205 A, OC-355 A).'),
  ('REQUESTER_VERIFICATION_METHOD_CD','요청자 확인 방법 코드','Identity Check Method Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)',
   '배송지 변경·회원 연결·조회 잠금 해제·선물 수락이면 NOT NULL, 그 밖에는 NULL (OC-206 A). 잠금 해제 수단은 이 값으로 본다: 휴대폰 본인인증 = 인증 해제, 없음 + 행위자 `ADMIN` = 관리자 해제 (OC-208 C).'),
  ('EXTERNAL_IDENTITY_LOG_ID','근거 본인인증 로그 ID','Source Identity Verification Log Identifier',ID,'Y','','IX, CK (테이블 수준)',
   '회원 외부 인증 연동 로그 `MBR_EXTERNAL_IDENTITY_LOG`의 본인인증 행 `EXTERNAL_IDENTITY_LOG_ID` (회원 C-193 B로 본인인증 로그·소셜 로그를 합침). 본인 확인 방법이 휴대폰 본인인증이면 NOT NULL, 그 밖에는 NULL. FK 없는 값 참조이고 로그는 기록한 달의 말일부터 1년 보관이다. 1회 사용은 로그의 `VERIFICATION_RESULT_USED_AT`이 막는다 (C-107 A, OC-207 C).'),
  ('VERIFICATION_CODE_ID','근거 인증번호 기록 ID','Source Verification Code Identifier',ID,'Y','','CK (테이블 수준)','`SYS_VERIFICATION_CODE`의 행(선물 수락 본인 확인, OC-111 A). 본인 확인 방법이 인증번호 문자이면 NOT NULL. FK 없는 값 참조 (`SYS` 미설계, OC-207 C).'),
  ('REQUEST_IP','변경 요청 IP 주소','Change Request IP Address','VARCHAR(45)','Y','','CK (테이블 수준)','접수 경로가 고객 화면인 행만 채운다 (배송지 가로채기 조사). 주문 요청 IP와 같은 배치로 기록 일시 3개월 뒤 NULL (OC-92 C, OC-210 A).'),
  ('REQUEST_DEVICE_IDENTIFIER_VAL','변경 요청 기기 식별 값','Change Request Device Identifier Value','VARCHAR(100)','Y','','CK (테이블 수준)',
   '앱 설치 ID 또는 브라우저 쿠키 ID (조회 시도 로그·회원 기기와 같은 방식). 고객 화면 행만, 3개월 뒤 NULL. 주문에는 주문 때 기기 값이 없어 회원 기기 목록·조회 시도 로그와 비교한다 (OC-211 A).'),
 ]),
 ('사유', [
  ('CHANGE_REASON_CD','변경 사유 코드','Change Reason Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','메모 행은 NULL (OC-150 A).'),
  ('CHANGE_REASON_CN','변경 상세 사유','Change Reason Content','VARCHAR(334)','Y','','CK (테이블 수준)','메모 행은 NULL (OC-150 A). 메모 철회 사유는 철회 행의 메모 내용에 쓴다 (OC-220 재확인 A).'),
 ]),
 ('고객 안내', [
  ('CUSTOMER_NOTIFIED_AT','고객 안내 발송 일시','Customer Notified At',TS,'Y','','CK (테이블 수준)','배송지 변경 확인·보류 안내처럼 고객에게 알린 변경 행. 1차에는 안내를 보내지 않아 비워 두고 2차부터 쓴다(OC-378 A). 알림 발송이 성공한 뒤 이 행을 UPDATE한다 (기록을 고치는 예외, OC-223 A). 메모 행은 NULL. 발송 내용은 알림(`NTF`).'),
 ]),
 ('메모', [  # OC-148 A: 맨 끝
  ('MEMO_ACTION_CD','메모 처리 코드','Memo Action Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','값이 있으면 메모 행이고 변경 유형은 NULL (OC-225 B). 작성 / 정정 / 고정 해제 / 철회 / 후속 완료 (OC-217 A, OC-220·OC-222 재확인 A).'),
  ('MEMO_CATEGORY_CD','메모 분류 코드','Memo Category Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','작성·정정 행이면 NOT NULL, 그 밖에는 NULL (OC-219 A).'),
  ('MEMO_AUDIENCE_CD','메모 공개 대상 코드','Memo Audience Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','작성·정정 행이면 NOT NULL. 관리자 역할(RBAC, 선행 16)과의 대응은 관리자 도메인에서 정한다 (OC-221 A).'),
  ('MEMO_CN','메모 내용','Memo Content','VARCHAR(667)','Y','','CK (테이블 수준)',
   ('메모 행에만 쓴다. 철회 행은 철회 사유를 쓴다 (OC-220 재확인 A). 고객 개인정보가 들어갈 수 있어 주문 개인정보와 같은 기한에 NULL (OC-17 A). '
    '철회되면 원래 메모의 이 값을 즉시 NULL로 바꾼다 (OC-220 A). 파기·철회 때 NULL이 되므로 필수 여부는 애플리케이션이 검사한다 (OC-147 A). 작성자는 시스템 컬럼 `CREATED_BY`.')),
  ('MEMO_PINNED_YN','메모 상단 고정 여부','Important Memo Flag','CHAR(1)','N',"'N'",'CK (Y/N), CK (테이블 수준)','Y이면 주문 화면 위에 고정한다. 작성·정정 행에만 Y가 될 수 있고, 고정 해제·철회 행이 그 메모를 가리키면 화면에서 내린다 (OC-147 A, OC-217 A).'),
  ('MEMO_FOLLOW_UP_DUE_AT','메모 후속 조치 예정 일시','Memo Follow-Up Due At',TS,'Y','','IX, CK (테이블 수준)','"11/5 14:00 재연락" 같은 약속. 작성·정정 행만(선택). 완료는 후속 완료 행(대상 기록 ID)으로 남긴다 (OC-222 A).'),
  ('MEMO_REVOKED_AT','메모 철회 일시','Memo Retracted At',TS,'Y','','CK (테이블 수준)','잘못 쓴 메모를 철회할 때 원래 메모(작성·정정 행)에 채우고 같은 트랜잭션에서 메모 내용을 NULL로 바꾼다. 누가·왜는 철회 행 (기록을 고치는 예외, OC-220 A).'),
 ]),
 ],
 idx=['UK `UK_ORD_ORDER_RECORD_ADDRESS_CHANGE_ORDER_RECORD_ID` (결제 FK 3개가 가리킴, OC-145 B, OC-252 A)',
      'IX `IX_ORD_ORDER_RECORD_ORDER_ID_ORDER_ITEM_ID` (`ORDER_ID`, `ORDER_ITEM_ID`) (대상 주문 상품 복합 FK `FK_ORD_ORDER_RECORD_ORDER_ID_ORDER_ITEM_ID`의 인덱스, OC-305 A, OC-306 A)',
      'UK `UK_ORD_ORDER_RECORD_ORDER_ID_ADDRESS_CHANGE_ORDER_RECORD_ID` (`ORDER_ID`, `ADDRESS_CHANGE_ORDER_RECORD_ID`) (결제 환불 요청의 복합 FK가 가리킴. 배송지 변경 행만 두 칸이 다 차서 그 행에만 걸린다, OC-260 A)',
      'IX `IX_ORD_ORDER_RECORD_TARGET_ORDER_RECORD_ID` (OC-213 A), `IX_ORD_ORDER_RECORD_EXTERNAL_IDENTITY_LOG_ID` (인증 결과로 바뀐 기록 찾기, OC-207 C)',
      'IX `IX_ORD_ORDER_RECORD_MEMO_FOLLOW_UP_DUE_AT` (함수 인덱스: 예정 일시가 있는 행만 값, 미처리 후속 목록, OC-222 A)',
      'IX `IX_ORD_ORDER_RECORD_SOURCE_INQUIRY_ID` (FK, 문의 파기 배치가 비울 행 찾기, OC-355 A)'],
 check=['상담 문의 (OC-355 A): `SOURCE_INQUIRY_ID IS NULL OR REQUEST_CHANNEL_CD IS NULL OR REQUEST_CHANNEL_CD <> \'CUSTOMER_SCREEN\'` (고객 화면에서 직접 한 처리는 문의 없음. 메모 행은 접수 경로가 NULL이라 통과)',
        '`ADDRESS_CHANGE_ORDER_RECORD_ID` IS NULL OR (`ORDER_CHANGE_TYPE_CD` IS NOT NULL AND `ORDER_CHANGE_TYPE_CD` = `DELIVERY_ADDRESS`): 값이 있으면 배송지 변경 행이다. '
        '유형이 NULL인 메모 행은 비교가 UNKNOWN이라 통과하므로 IS NOT NULL을 함께 쓴다 (지시 규칙 4, 2026-12-03 외부 검토로 바로잡음). 반대(배송지 변경 행이면 값이 있음)와 값 = 자기 행 번호는 애플리케이션 검사 + 매일 검증 (OC-252 A)',
        '`ORDER_CHANGE_TYPE_CD` IN (`OPTION_CHANGE`, `FULFILLMENT_TIME_CORRECTION`)이면 `ORDER_ITEM_ID` NOT NULL. `ORDER_ITEM_ID` NOT NULL이면 유형이 둘 중 하나이거나 메모 행 (OC-21 A, OC-218 A, OC-277 B)',
        ('`ORDER_CHANGE_TYPE_CD` = `FULFILLMENT_TIME_CORRECTION`이면 `BEFORE_VALUE_JSON`, `AFTER_VALUE_JSON`, `CHANGE_REASON_CN` NOT NULL (OC-277 B). JSON 속성은 `SHIPPED_AT`·`DELIVERED_AT` 중 고친 것만이고, '
         '속성 이름은 애플리케이션이 검사한다'),
        '(`ORDER_CHANGE_TYPE_CD` IS NULL AND `MEMO_ACTION_CD` IS NOT NULL) OR (`ORDER_CHANGE_TYPE_CD` IS NOT NULL AND `MEMO_ACTION_CD` IS NULL): 둘 다 NULL이거나 둘 다 값이면 막는다 (OC-225 B)',
        ('메모 행(`MEMO_ACTION_CD` NOT NULL): 변경 전·후 JSON, 변경 전 개인정보 암호문, 사유 2개, 결제 조정 4개, 원인 결제 ID, 요청자·본인 확인 7개, 고객 안내 발송 일시 IS NULL (OC-150 A 확장)'),
        ('변경 행(`ORDER_CHANGE_TYPE_CD` NOT NULL): 메모 7개(`MEMO_ACTION_CD`~`MEMO_REVOKED_AT`, `MEMO_PINNED_YN` 제외) IS NULL이고 `MEMO_PINNED_YN` = N, `REQUESTER_TYPE_CD`·`REQUEST_CHANNEL_CD` NOT NULL (OC-147 A, OC-204 A, OC-205 A)'),
        ('(`ORDER_CHANGE_TYPE_CD` IS NOT NULL AND `ORDER_CHANGE_TYPE_CD` = `DELIVERY_ADDRESS`) ⇔ `PAYMENT_ADJUSTMENT_AMT`, `BEFORE_REMOTE_AREA_CD`, `AFTER_REMOTE_AREA_CD` NOT NULL. '
         '유형이 NULL인 메모 행은 왼쪽이 거짓이라 결제 조정 3개도 NULL이어야 한다. `SUPERSEDED_ORDER_RECORD_ID` NOT NULL이면 유형 `DELIVERY_ADDRESS` (OC-200 A, OC-201 B, OC-311 A, 지시 규칙 4)'),
        '`REQUESTER_VERIFICATION_METHOD_CD` NOT NULL ⇔ 유형 `DELIVERY_ADDRESS`·`MEMBER_LINK`·`GUEST_LOOKUP_UNLOCK`·`GIFT_ACCEPT` (OC-206 A)',
        ('`EXTERNAL_IDENTITY_LOG_ID` NOT NULL ⇔ 본인 확인 방법 `MOBILE_IDENTITY_VERIFICATION`, `VERIFICATION_CODE_ID` NOT NULL ⇔ `VERIFICATION_CODE` (OC-207 C). '
         '유형 `GUEST_LOOKUP_UNLOCK`이면 방법은 `MOBILE_IDENTITY_VERIFICATION` 또는 `NONE`이고, `NONE`이면 `CREATED_BY_TYPE_CD` = `ADMIN` (OC-208 C)'),
        '`REQUEST_IP`·`REQUEST_DEVICE_IDENTIFIER_VAL` NOT NULL이면 `REQUEST_CHANNEL_CD` = `CUSTOMER_SCREEN` (3개월 뒤 NULL이라 반대 방향은 걸지 않음, OC-210 A, OC-211 A)',
        ('`SOURCE_PAYMENT_ID` NOT NULL ⇔ (`ORDER_CHANGE_TYPE_CD` IS NOT NULL AND `ORDER_CHANGE_TYPE_CD` = `HOLD` AND `CHANGE_REASON_CD` IS NOT NULL AND `CHANGE_REASON_CD` = `PAYMENT_REVIEW`) (OC-212 A). '
         '변경 행의 사유가 NULL일 수 있어 IS NOT NULL을 함께 쓴다 (OC-304 A, 지시 규칙 4)'),
        '`TARGET_ORDER_RECORD_ID` NOT NULL ⇔ (유형 `HOLD_RELEASE`·`MEMBER_UNLINK` 또는 `MEMO_ACTION_CD` IN (`CORRECT`, `UNPIN`, `REVOKE`, `FOLLOW_UP_DONE`)) (OC-213 A)',
        ('`MEMO_ACTION_CD` IN (`CREATE`, `CORRECT`) ⇔ `MEMO_CATEGORY_CD`·`MEMO_AUDIENCE_CD` NOT NULL. `MEMO_PINNED_YN` = Y, `MEMO_FOLLOW_UP_DUE_AT`·`MEMO_REVOKED_AT` NOT NULL이면 처리 코드 `CREATE`·`CORRECT` '
         '(OC-217 A, OC-219 A, OC-220 A, OC-221 A, OC-222 A)'),
        ('여러 행 규칙 (애플리케이션 + 매일 검증, OC-131 A): 대상 기록·대체한 기록은 같은 주문의 앞선 행이고 유형이 맞음(보류 해제 → 보류, 연결 취소 → 연결, 메모 후속 → 작성·정정 메모, 대체 → 배송지 변경). '
         '철회 행이 가리키는 메모는 `MEMO_REVOKED_AT` NOT NULL이고 `MEMO_CN` NULL')])

table(t='ORD_GUEST_LOOKUP_ATTEMPT_LOG', ko='비회원 주문 조회 시도 로그', en='Guest Order Lookup Attempt Log',
 desc=('비회원 주문 비밀번호 조회(주문번호 + 비밀번호)를 시도할 때마다 성공·실패 모두 1행 (OC-174 A, 2026-12-01 실패 로그 `ORD_GUEST_LOOKUP_FAIL_LOG`에서 이름을 바꿈). '
  '휴대폰 인증 조회는 회원 외부 인증 연동 로그(`MBR_EXTERNAL_IDENTITY_LOG`의 본인인증 행, 목적 `GUEST_ORDER`, 회원 C-193 B)에만 남는다 (OC-184 C). '
  '판정 순서: IP·대역 차단 확인 → 자동 입력 방지 확인 → 주문번호 형식 → 주문·비밀번호 확인. IP·대역 차단은 이 로그의 집계로 판정하고 동시 요청 수만큼의 초과는 허용한다 (OC-177 A). '
  '지금 차단 중인지는 마지막 차단 시작 행의 해제 예정 일시로 본다 (OC-187 A). 차단 중 요청은 남기되 집계에서 뺀다 (OC-176 A). '
  '고객 화면은 사유와 상관없이 같은 문구를 보여 주문이 있는지 드러내지 않는다 (OC-183 A). 주문 잠금 해제는 주문 처리 기록에 남긴다 (OC-189 B).'),
 basis='컬럼 검토 OC-87 B, OC-174~OC-190, 선행 9', pk='복합 PK (`GUEST_LOOKUP_ATTEMPT_LOG_ID` `AUTO_INCREMENT`, `ATTEMPTED_AT`): MySQL은 파티션 키가 PK에 들어가야 한다 (OC-255 A, 회원 C-236 A)', cache='-',
 delete='삭제하지 않음 (로그). 파티션 단위로 제거 (선행 4)',
 part=('월 단위 `RANGE COLUMNS` 파티션 (조회 시도 일시 `ATTEMPTED_AT`). 주문을 참조하지 않는다. '
        'Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고 보관 기간이 지난 파티션을 지우며, 끝에 `MAXVALUE` 안전 파티션을 둔다 (OC-255 A, 회원 C-237 A·배송 DC-102 A·상품 PC-116 A와 같음)'),
 keep='시도 일시가 속한 달이 끝나고 3개월이 지나면 파티션째 제거 (행별 3~4개월, 주문 요청 IP의 3개월과 같은 기준, OC-92 C, OC-190 A)',
 cols=[
 ('식별', [
  ('GUEST_LOOKUP_ATTEMPT_LOG_ID','비회원 주문 조회 시도 로그 고유 식별 번호','Guest Order Lookup Attempt Log Unique Identifier',ID,'N','','PK',''),
 ]),
 ('시도·결과', [
  ('ATTEMPTED_AT','조회 시도 일시','Lookup Attempted At',TS,'N','CURRENT_TIMESTAMP(6)','PK2, IX1, IX2, IX3','파티션 키라 PK에 들어간다 (OC-255 A, 이전 이름 `FAILED_AT`, OC-174 A).'),
  ('LOOKUP_RESULT_CD','조회 결과 코드','Lookup Result Code','VARCHAR(20)','N','','CK (값 목록), CK (테이블 수준)','성공도 남겨 실패가 이어지다 성공한 건(대입 성공 의심)을 찾는다 (OC-174 A).'),
  ('LOOKUP_FAIL_REASON_CD','조회 실패 사유 코드','Lookup Failure Reason Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','결과가 실패이면 필수, 성공이면 NULL (OC-174 A). 집계 대상 사유는 공통코드 `ATTR1` = Y (OC-176 A, OC-183 A). `ATTR1` 형식 `YN` (공통 CM-8 A, OC-350 A).'),
  ('ENTERED_ORDER_NO','입력한 주문번호 (형식 통과 값)','Entered Order Number (Format-Valid Only)','VARCHAR(15)','Y','','',
   '앞뒤 공백을 지우고 대문자·하이픈을 맞춘 뒤 주문번호 형식(OC-59 A)을 통과한 값만 저장한다. 통과하지 못하면 NULL이고 사유가 주문번호 미입력·형식 오류다. 잘못 넣은 비밀번호·연락처가 남지 않게 한다 (OC-182 A). 형식은 맞지만 없는 번호는 남긴다.'),
  ('ORDER_ID','찾은 주문 식별 번호','Matched Order Identifier',ID,'Y','','CK (테이블 수준)','결과가 성공이거나 사유가 비밀번호 불일치·조회 잠김이면 필수, 그 밖에는 NULL (OC-183 A). FK를 걸지 않는다: 이 로그는 파티션 테이블이라 FK를 걸 수 없고(MY-7 A), 주문보다 먼저 지워진다.'),
 ]),
 ('요청 환경', [
  ('REQUEST_IP','조회 요청 IP 주소','Lookup Request IP Address','VARCHAR(45)','N','','IX1','서버가 판정한 실제 접속 IP를 정규화한 표기(IPv6 표기 통일). IP별 실패 집계 기준 (OC-87 B, OC-180 A).'),
  ('REQUEST_IP_PREFIX_VAL','조회 요청 IP 대역','Lookup Request IP Prefix Value','VARCHAR(45)','N','','IX2','IPv4는 /24, IPv6는 /64로 정규화한 대역. 주소를 바꿔 가며 시도하는 공격을 대역 기준으로 집계·차단한다 (OC-180 A).'),
  ('DEVICE_IDENTIFIER_VAL','기기 또는 브라우저 고유 식별 값','Device or Browser Identifier Value','VARCHAR(100)','Y','','IX3','앱 설치 ID 또는 브라우저 쿠키 ID (회원 기기·세션 `MBR_DEVICE_SESSION`과 같은 방식, 회원 C-205 A). 쿠키 거부·첫 요청은 NULL. 차단 기준이 아니라 같은 기기의 실패·성공을 잇는 분석용 (OC-178 B).'),
  ('SALES_CHANNEL_CD','조회 판매 채널 코드','Lookup Sales Channel Code','VARCHAR(20)','N','','CK (PC/MOBILE_WEB/APP)','선행 10.'),
  ('OS_CD','조회 기기 운영체제 코드','Lookup Device Operating System Code','VARCHAR(20)','Y','','','회원 OS 코드 그룹을 함께 쓴다 (주문 `OS_CD`와 같음, OC-179 A).'),
  ('APP_VER','조회 앱 버전','Lookup App Version','VARCHAR(30)','Y','','CK (테이블 수준)','판매 채널이 앱일 때만 (OC-179 A).'),
  ('USER_AGENT_VAL','브라우저 정보 (User-Agent)','User-Agent Value','VARCHAR(500)','Y','','','요청 헤더 User-Agent. 넘으면 잘라 저장한다. 봇·자동화 도구 판별 (OC-179 A).'),
  ('REQUEST_TRACE_VAL','요청 추적 값','Request Trace Value','VARCHAR(64)','N','','','앱 서버가 요청마다 만들어 서버 로그에도 같은 값을 남긴다. 상담 때 IP·일시로 행을 찾은 뒤 이 값으로 서버 로그를 찾는다 (인덱스 없음, OC-181 A).'),
 ]),
 ('주문 잠금 판정', [  # OC-186 A
  ('AFTER_ORDER_FAIL_CNT','처리 뒤 주문 연속 실패 횟수','Order Consecutive Failure Count After Processing','INT','Y','','CK (테이블 수준)','주문의 `GUEST_LOOKUP_FAIL_CNT`를 갱신한 뒤 값. 비밀번호를 검사한 행만(불일치이면 갱신 뒤 값, 성공이면 0), 그 밖에는 NULL (OC-186 A).'),
  ('ORDER_LOCK_STARTED_YN','이번 요청의 주문 잠금 시작 여부','Order Lock Started by This Request Flag','CHAR(1)','N',"'N'",'CK (Y/N), CK (테이블 수준)','이번 실패로 잠금을 새로 걸었으면 Y. 이미 잠긴 주문을 다시 조회하면 N (OC-186 A).'),
  ('ORDER_LOCKED_UNTIL_AT','판정 당시 주문 잠금 해제 예정 일시','Order Locked Until At Decision',TS,'Y','','CK (테이블 수준)','잠금을 시작한 행과 사유가 조회 잠김인 행에서 필수, 그 밖에는 NULL. 주문 현재값이 바뀌어도 당시 기준이 남는다 (OC-186 A).'),
 ]),
 ('IP 차단 판정', [  # OC-187 A
  ('IP_WINDOW_FAIL_CNT','IP 집계 구간 실패 횟수','IP Window Failure Count','BIGINT','Y','','CK (테이블 수준)','판정에 쓴 같은 IP의 집계 구간 실패 수. 이 행이 집계 대상이면 넣은 뒤 값. 차단 중 거절 행은 NULL (OC-187 A).'),
  ('IP_PREFIX_WINDOW_FAIL_CNT','IP 대역 집계 구간 실패 횟수','IP Prefix Window Failure Count','BIGINT','Y','','CK (테이블 수준)','같은 대역 기준. 규칙은 IP 집계와 같다 (OC-180 A, OC-187 A).'),
  ('IP_BLOCK_STARTED_YN','이번 요청의 IP 차단 시작 여부','IP Block Started by This Request Flag','CHAR(1)','N',"'N'",'CK (Y/N), CK (테이블 수준)','이번 실패로 IP 차단을 시작했으면 Y (OC-187 A).'),
  ('IP_PREFIX_BLOCK_STARTED_YN','이번 요청의 IP 대역 차단 시작 여부','IP Prefix Block Started by This Request Flag','CHAR(1)','N',"'N'",'CK (Y/N), CK (테이블 수준)','이번 실패로 대역 차단을 시작했으면 Y (OC-187 A).'),
  ('IP_BLOCKED_UNTIL_AT','판정 당시 IP·대역 차단 해제 예정 일시','IP or Prefix Blocked Until At Decision',TS,'Y','','CK (테이블 수준)','차단을 시작한 행과 차단 중 거절 행에서 필수, 그 밖에는 NULL. 둘 다 걸리면 늦은 쪽. 다음 요청은 마지막 시작 행의 이 값으로 차단 여부를 판정한다 (OC-187 A).'),
 ]),
 ('자동 입력 방지', [  # OC-185 A
  ('CHALLENGE_RESULT_CD','자동 입력 방지 확인 결과 코드','Bot Challenge Result Code','VARCHAR(20)','N',"'NOT_REQUIRED'",'CK (값 목록), CK (테이블 수준)','정책값 `ORDER_POLICY.GUEST_LOOKUP_CAPTCHA_COUNT` 실패 횟수에 이른 IP·기기에 확인을 요구한다. 확인 서비스는 외부 업체 (선행 13, OC-185 A).'),
 ]),
 ('적용 정책', [  # OC-188 A
  ('APPLIED_POLICY_JSON','판정에 적용한 정책값','Applied Lookup Policy Values JSON','JSON','N','','',
   '판정에 쓴 정책값 9개: 주문 잠금 실패 횟수·잠금 시간·실패 횟수 초기화 시간, IP 허용 횟수·집계 시간·차단 시간, 대역 허용 횟수·집계 시간, 확인 요구 실패 횟수. 정책값(공통코드)에는 버전 이력이 없어 바뀐 뒤에도 당시 기준을 설명하려고 모든 행에 남긴다 (OC-188 A).'),
 ]),
 ],
 idx=['IX `IX_ORD_GUEST_LOOKUP_ATTEMPT_LOG_REQUEST_IP_ATTEMPTED_AT` (IP별 집계, OC-87 B)',
      'IX `IX_ORD_GUEST_LOOKUP_ATTEMPT_LOG_REQ_IP_PFX_VAL_ATMPT_AT` (원래 이름 `IX_ORD_GUEST_LOOKUP_ATTEMPT_LOG_REQUEST_IP_PREFIX_VAL_ATTEMPTED_AT`, MY-6 A) (대역별 집계, OC-180 A)',
      'IX `IX_ORD_GUEST_LOOKUP_ATTEMPT_LOG_DVC_IDNT_VAL_ATMPT_AT` (원래 이름 `IX_ORD_GUEST_LOOKUP_ATTEMPT_LOG_DEVICE_IDENTIFIER_VAL_ATTEMPTED_AT`, MY-6 A) (기기별 실패·성공 추적, OC-178 B)'],
 check=['`LOOKUP_RESULT_CD = FAIL` ⇔ `LOOKUP_FAIL_REASON_CD` IS NOT NULL (OC-174 A)',
        '`ORDER_ID` IS NOT NULL ⇔ (`LOOKUP_RESULT_CD = SUCCESS` 또는 사유가 `PASSWORD_MISMATCH`·`LOOKUP_LOCKED`) (OC-183 A)',
        '사유 `CHALLENGE_FAILED` ⇔ `CHALLENGE_RESULT_CD = FAILED` (OC-185 A)',
        '`APP_VER` IS NOT NULL이면 `SALES_CHANNEL_CD = APP`. NULL이면 통과 (OC-179 A)',
        '`AFTER_ORDER_FAIL_CNT` IS NOT NULL ⇔ (`LOOKUP_RESULT_CD = SUCCESS` 또는 사유 `PASSWORD_MISMATCH`), 성공이면 `AFTER_ORDER_FAIL_CNT = 0` (OC-186 A)',
        '`ORDER_LOCK_STARTED_YN = Y`이면 사유 `PASSWORD_MISMATCH`. `ORDER_LOCKED_UNTIL_AT` IS NOT NULL ⇔ (`ORDER_LOCK_STARTED_YN = Y` 또는 사유 `LOOKUP_LOCKED`) (OC-186 A)',
        '`IP_WINDOW_FAIL_CNT`·`IP_PREFIX_WINDOW_FAIL_CNT` IS NULL ⇔ 사유가 `IP_RATE_LIMITED`·`IP_PREFIX_RATE_LIMITED` (OC-187 A)',
        '`IP_BLOCK_STARTED_YN = Y` 또는 `IP_PREFIX_BLOCK_STARTED_YN = Y`이면 `LOOKUP_RESULT_CD = FAIL`. `IP_BLOCKED_UNTIL_AT` IS NOT NULL ⇔ (차단 시작 여부 중 하나가 Y 또는 사유가 `IP_RATE_LIMITED`·`IP_PREFIX_RATE_LIMITED`) (OC-187 A)'])

TABLE_GROUPS = [
 ('장바구니', ['ORD_CART']),
 ('주문', ['ORD_ORDER', 'ORD_ORDER_DETAIL', 'ORD_MEMBER_ORDER_DETAIL', 'ORD_GUEST_ORDER_DETAIL', 'ORD_ORDER_SUPPLEMENT']),
 ('주문 상품', ['ORD_ORDER_ITEM', 'ORD_ORDER_ITEM_DETAIL', 'ORD_ORDER_ITEM_STATUS_HIST']),
 ('주문 기록', ['ORD_ORDER_RECORD', 'ORD_GUEST_LOOKUP_ATTEMPT_LOG']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
ITEM_STATUS_VALS = vals(
 ('PAYMENT_PENDING','결제 대기','Payment Pending','재고·쿠폰·적립금 예약 중 (1-3 A, 1-4 A)'),
 ('PAYMENT_EXPIRED','결제 만료','Payment Expired','끝 상태. 예약 해제'),
 ('GIFT_ACCEPT_PENDING','선물 수락 대기','Gift Accept Pending','결제 완료, 받는 사람 배송지 입력 전 (4-6 B)'),
 ('PAID','결제 완료','Paid','출고 요청 전'),
 ('SHIPMENT_REQUESTED','출고 요청','Shipment Requested',''),
 ('SHIPPED','출고','Shipped','배송 도메인이 바꿈 (1-7 A)'),
 ('DELIVERED','배송 완료','Delivered','구매 확정 전에 미수령이 확정되어 인도 수량이 모자라면 정정(유형 미수령 확정)으로 출고로 돌아간다 (배송 DC-152 A, OC-299 A)'),
 ('PURCHASE_CONFIRMED','구매 확정','Purchase Confirmed','끝 상태 (7-5 A). 단, 확정 뒤 표시·광고와 다른 상품의 반품(17조 3항)으로 수량이 모두 소진되면 반품 완료로 바뀐다. 품질보증 하자 환급은 상태를 바꾸지 않는다 (OC-63 C, OC-64 A)'),
 ('CANCELED','취소 완료','Canceled','끝 상태. 취소 수량 = 주문 수량 (7-2 C). 선물 거절·기한 만료, 1차 전량 결품 포함 (OC-191 B, OC-192 A, OC-322 A)'),
 ('RETURNED','반품 완료','Returned','끝 상태. 취소 + 반품 수량 = 주문 수량이고 반품이 있으면 (7-2 C)'))
CODES = {
 'FREEBIE_RESERVATION_STATUS_CD': vals(('RESERVED','예약 중','Reserved','주문 때 사은품 현재고 예약 +. 재고 내부 대사 ⑦이 이 상태의 수량 합계를 맞춘다 (재고 IC-537 A)'), ('SHIPPED','출고','Shipped','출고 확정 때 사은품 현재고 정상·예약 −'), ('RELEASED','해제','Released','결제 만료·주문 전체 취소 때 사은품 현재고 예약 −. 일부 취소·결품으로는 해제하지 않음 (OC-365 A)')),
 'MEMBER_LINK_METHOD_CD': vals(('CUSTOMER_ACCEPTED','고객 수락','Customer Accepted','본인인증 CI 해시가 같은 주문 목록을 보고 수락 (9-2 A, OC-83 A)')),
 'ORDER_STATUS_CD': vals(('PAYMENT_PENDING','결제 대기','Payment Pending','판정 1: 모든 상품이 결제 대기'),
   ('PAYMENT_EXPIRED','결제 만료','Payment Expired','판정 2: 모든 상품이 결제 만료'),
   ('GIFT_ACCEPT_PENDING','선물 수락 대기','Gift Accept Pending','판정 3: 끝 상태가 아닌 상품이 모두 선물 수락 대기. 이 동안은 일부 취소를 받지 않고 전체 취소만 받는다 (OC-60 C)'),
   ('PAID','결제 완료','Paid','판정 5: 끝 상태가 아닌 상품 중 가장 덜 진행된 상품이 결제 완료'),
   ('SHIPMENT_REQUESTED','출고 준비','Shipment Requested','판정 5: 가장 덜 진행된 상품이 출고 요청'),
   ('PARTIALLY_SHIPPED','부분 배송','Partially Shipped','판정 4: 끝 상태가 아닌 상품 중 출고 전(결제 완료·출고 요청)과 출고 후(출고·배송 완료)가 섞임 (OC-61 C)'),
   ('SHIPPED','배송 중','Shipping','판정 5: 가장 덜 진행된 상품이 출고'),
   ('DELIVERED','배송 완료','Delivered','판정 5: 끝 상태가 아닌 상품이 모두 배송 완료 (구매 확정 전)'),
   ('COMPLETED','완료','Completed','판정 6: 모든 상품이 끝 상태이고 구매 확정이 하나라도 있음. 17조 3항 반품(4-41-8)으로 전체 반품·취소·반품 종료로 다시 계산될 수 있다. 거래 종료일은 10-9 B를 따른다'),
   ('ALL_CANCELED','전체 취소','All Canceled','판정 7: 모든 상품이 취소 완료 (OC-62 B)'),
   ('ALL_RETURNED','전체 반품','All Returned','판정 8: 모든 상품이 반품 완료'),
   ('CANCELED_RETURNED','취소·반품 종료','Canceled and Returned','판정 9: 나머지 (취소·반품 섞임, 구매 확정 없음)')),
 'ORDER_ITEM_STATUS_CD': ITEM_STATUS_VALS, 'BEFORE_STATUS_CD': ITEM_STATUS_VALS, 'AFTER_STATUS_CD': ITEM_STATUS_VALS,
 'REMOTE_AREA_CD': vals(('NONE','해당 없음','None',''),('JEJU','제주','Jeju',''),('ISLAND_MOUNTAIN','도서산간 (제주 외)','Island or Mountain Area','')),
 'DELIVERY_PLACE_CD': vals(('DOOR','문 앞','Front Door','회원 코드 그룹'),('SECURITY_OFFICE','경비실','Security Office',''),('PARCEL_LOCKER','택배함','Parcel Locker',''),('IN_PERSON','직접 수령','In Person',''),('OTHER','기타','Other','배송 요청 사항 필수')),
 'HOLD_REASON_CD': vals(('RESALE_SUSPECTED','재판매 의심','Resale Suspected','8-3 A'),('PAYMENT_REVIEW','결제 확인 필요','Payment Review','PG FDS 판정 등'),('ADDRESS_CHECK','배송지 확인 필요','Address Check',''),('CUSTOMER_REQUEST','고객 요청','Customer Request',''),('OTHER','기타','Other',''),('EMPLOYEE_ELIGIBILITY_REVIEW','임직원 자격 확인','Employee Eligibility Review','거짓 인증이나 강제 취소로 자격이 끝나, 임직원 할인을 받은 주문을 사람이 정할 때까지 멈춤 (C-335 조건부 A, NS-132 A)')),
 'HOLD_RELEASE_REASON_CD': vals(('REVIEW_CLEARED','확인 완료','Review Cleared','보류 사유가 해소됨 (재판매 아님, 결제 확인됨, 배송지 확인됨)'),('CUSTOMER_REQUEST_REVOKED','고객 요청 철회','Customer Withdrawn','고객이 요청한 보류를 고객 요청으로 풂'),('ORDER_CLOSED','주문 종료로 자동 해제','Order Closed','주문이 끝 상태가 되어 같은 트랜잭션에서 자동 해제 (OC-79 A)'),('OTHER','기타','Other','')),
 'SALES_CHANNEL_CD': vals(('PC','PC','PC',''),('MOBILE_WEB','모바일 웹','Mobile Web',''),('APP','앱','App','')),
 'ADDED_SOURCE_TYPE_CD': vals(('EXHIBITION','기획전','Exhibition','기획전 페이지에서 담음'),('CONTENT','스냅·코디 콘텐츠','Styling Content','전시 콘텐츠에서 담음'),('AFFILIATE','크리에이터·제휴 링크','Affiliate Link','수수료 정산 대상'),('DIRECT','직접','Direct','상품 목록·상세·검색·추천 등 나머지. 경로 분석은 외부 분석 도구 (선행 12)')),
 'LOOKUP_RESULT_CD': vals(('SUCCESS','성공','Success',''),('FAIL','실패','Fail','')),
 'LOOKUP_FAIL_REASON_CD': vals(('IP_RATE_LIMITED','IP 차단 중','IP Rate Limited','비밀번호 검사 전 거절. 집계 제외 (OC-176 A, OC-183 A)'),('IP_PREFIX_RATE_LIMITED','IP 대역 차단 중','IP Prefix Rate Limited','집계 제외 (OC-180 A, OC-183 A)'),('CHALLENGE_FAILED','자동 입력 방지 확인 실패','Bot Challenge Failed','집계 제외 (OC-185 A)'),
   ('ORDER_NO_MISSING','주문번호 미입력','Order Number Missing','집계 제외 (OC-183 A)'),('ORDER_NO_INVALID_FORMAT','주문번호 형식 오류','Order Number Invalid Format','집계 제외 (OC-182 A, OC-183 A)'),('ORDER_NOT_FOUND','주문 없음','Order Not Found','형식은 맞지만 그 번호의 주문이 없음. 집계 대상 (`ATTR1` = Y)'),
   ('MEMBER_ORDER','회원 주문','Member Order','회원 주문의 번호를 입력. 집계 대상 (`ATTR1` = Y, OC-183 A)'),('LOOKUP_LOCKED','조회 잠김','Lookup Locked','주문별 잠금 중 시도 (OC-23 A). 집계 제외'),('PASSWORD_MISMATCH','비밀번호 불일치','Password Mismatch','집계 대상 (`ATTR1` = Y)')),
 'CHALLENGE_RESULT_CD': vals(('NOT_REQUIRED','요구 안 함','Not Required',''),('PASSED','통과','Passed',''),('FAILED','실패','Failed','비밀번호 검사 없이 거절, 사유 `CHALLENGE_FAILED`')),
 'DELIVERY_FEE_DISCOUNT_REASON_CD': vals(('FREE_THRESHOLD','무료배송 기준 충족','Free Delivery Threshold Met','기본 배송비와 같은 금액 (OC-96 A)'),('COUPON','무료배송 쿠폰','Free Delivery Coupon','쿠폰 ID 필수'),('PROMOTION','프로모션','Promotion','프로모션 할인 (OC-93 A)'),('GRADE_BENEFIT','등급 무료배송','Grade Free Shipping Benefit','등급 무료배송 회원은 기준을 넘어도 이 값. 부분 반품 때 배송비를 다시 청구하지 않는다 (OC-267 A)')),
 'GRADE_DISCOUNT_RESULT_CD': vals(('APPLIED','모든 상품 적용','Applied to All',''),('PARTIALLY_EXCLUDED','일부 상품 제외','Partially Excluded','등급 할인 제외 상품이 있음'),('ALL_EXCLUDED','모든 상품 제외','All Excluded','대상 금액 0'),('NO_GRADE_BENEFIT','등급 할인 없음','No Grade Benefit','등급 할인율 0')),
 'GRADE_POINT_EARN_RESULT_CD': vals(('APPLIED','적립 예정','Applied',''),('NO_GRADE_BENEFIT','등급 적립 없음','No Grade Benefit','적립률 0'),('RESTRICTED','쿠폰·적립금 제재','Restricted','2차'),('NO_BASE_AMOUNT','대상 금액 없음','No Base Amount','대상 금액 0'),('ROUNDED_TO_ZERO','절사로 0','Rounded to Zero','원 미만 절사')),
 'EMPLOYEE_DISCOUNT_RESULT_CD': vals(('APPLIED','전부 적용','Applied',''),('LIMIT_PARTIAL','한도로 일부만','Partially Applied by Limit',''),('LIMIT_EXHAUSTED','남은 한도 없음','Limit Exhausted','할인 0원'),('ITEMS_EXCLUDED','대상 상품 없음','Items Excluded','상품 임직원 할인 제외')),
 'ENTRANCE_ACCESS_METHOD_CD': vals(('PASSWORD','공동현관 비밀번호','Entrance Password','암호문 필수 입력'),('CALL_SECURITY','경비실 호출','Call Security Office',''),('FREE_ACCESS','자유 출입','Free Access',''),('OTHER','기타','Other','암호문에 방법 입력')),
 'CONTRACT_DOCUMENT_CHANNEL_CD': vals(('ALIMTALK','알림톡','KakaoTalk Notification','기본 수단'),('SMS','문자','SMS / LMS','알림톡 실패 때'),('EMAIL','이메일','Email','알림톡 실패 때')),
 'ORDER_ENTRY_PATH_CD': vals(('CART','장바구니 주문','Cart','1차는 브라우저 장바구니, 2차는 `ORD_CART` (OC-366 A)'),('BUY_NOW','바로 구매','Buy Now','장바구니를 거치지 않음 (2-9 A)')),
 'TAXATION_TYPE_CD': vals(('TAXABLE','과세','Taxable','상품 코드 그룹'),('TAX_EXEMPT','면세','Tax Exempt','')),
 'CONSUMER_WITHDRAWAL_RESTRICTION_CD': vals(('VALUE_DECREASE_BY_USE','사용·착용으로 가치 감소','Value Decrease by Use','상품 코드 그룹. 제한 없음(`NONE`)은 NULL로 저장')),
 'DELIVERY_SERVICE_TYPE_CD': vals(('STANDARD','일반 배송','Standard',''),('GUARANTEED_ARRIVAL','도착 보장','Guaranteed Arrival','약정 도착 일자 필수. 조건은 배송 그룹 `ATTR1`~`ATTR3`(주문 마감 시각, 약정 일수, 보상 방식) (배송 DC-4 A, OC-325 A)')),
 'SUPPLY_DIFFICULTY_REASON_CD': vals(('OUT_OF_STOCK','재고 부족','Out of Stock','피킹 결품·실사 부족·입고 무산 (OC-324 A)'),('PRODUCTION_DELAY','생산 지연','Production Delay','예약 상품'),('QUALITY_ISSUE','품질 문제','Quality Issue','창고 이동 도착 검수에서 불량 판정으로 양품이 확보보다 적은 결품(`INSPECT_SHORT:`, 재고 IC-471 A, OC-324 A)'),('OTHER','기타','Other','')),
 'PURCHASE_CONFIRMATION_METHOD_CD': vals(('CUSTOMER','고객 확정','Customer',''),('AUTO','자동 확정','Automatic','배송 완료 + N일 (7-5 A)'),('ADMIN','관리자 확정','Admin','')),
 'STATUS_CHANGE_REASON_CD': vals(('ORDER_CREATED','주문 생성','Order Created','첫 행, NULL → 결제 대기 (OC-167 A, OC-168 A)'),('PAYMENT_APPROVED','결제 승인','Payment Approved','결제 ID 필수 (OC-167 A)'),('PAYMENT_TIMEOUT','결제 기한 경과','Payment Timeout','처리 계기 필수. 만료 배치면 배치 실행 ID 필수, 승인 직전 기한 확인이면 배치 실행 ID NULL (OC-194 A, OC-285 A)'),('PAYMENT_FAILED','결제 시도 상한 도달','Payment Attempt Limit Reached','같은 주문의 마지막 허용 시도(결제 시도 상한)가 최종 실패·만료로 끝나 만료. PG 승인 실패·결제창 이탈만으로는 만료하지 않는다 (OC-240 A, OC-246 A, OC-69 B 변경, 결제 PYC-33 A). 결제 ID(마지막 허용 시도) 필수'),
   ('REPLACED_BY_NEW_ORDER','새 주문으로 대체','Replaced by New Order','같은 회원·장바구니로 새 주문을 만들어 이전 결제 대기 주문 만료 (OC-69 B). 대체 주문 ID 필수 (OC-171 A)'),('GIFT_ACCEPTED','선물 수락','Gift Accepted','선물 수락 대기 → 결제 완료 (4-6 B, OC-167 A)'),('GIFT_TIMEOUT','선물 입력 기한 경과','Gift Input Timeout','배치 실행 ID 필수 (OC-194 A)'),('GIFT_REJECTED','선물 거절','Gift Rejected',''),
   ('SHIPMENT_REQUESTED','출고 요청 생성','Shipment Requested','결제 완료 → 출고 요청. 출고 요청 ID 필수 (OC-167 A)'),
   ('OUT_OF_STOCK_CANCELED','결품 취소','Out-of-Stock Canceled','전량 결품(피킹, 실사 부족, 입고 무산, 검수 양품 부족, 원인은 결품 처리 키 접두어, OC-322 A)으로 출고 요청 → 취소 완료. 출고 요청 ID·출고 요청 상품 ID 필수. 환불 근거는 결제 쪽 (OC-191 B, OC-193 B, 15조 2항)'),('DELIVERY_UPDATE','배송 상태 반영','Delivery Update','출고, 배송 완료 (1차 관리자 배송 완료 포함). 출고 ID 필수. 관리자이면 상세 사유 필수 (OC-196 C)'),('CUSTOMER_ACTION','고객 처리','Customer Action','고객 구매 확정, 1차 출고 전 주문 전체 취소(OC-370 A) 등'),('AUTO_CONFIRMATION','자동 구매 확정','Automatic Confirmation','배치 실행 ID 필수 (OC-194 A)'),
   ('CLAIM_COMPLETED','클레임 완료','Claim Completed','클레임 ID 필수'),('CORRECTION','정정','Correction','직전 행을 정확히 되돌림. 상세 사유·정정 유형 필수 (OC-166 B, OC-275 A)'),('ADMIN_ACTION','관리자 처리','Admin Action','업무 사유가 따로 없을 때만. 1차 고객 철회 반품 확인(OC-371 A)도 이 값이고 상세 사유에 접수 경로·일시. 접수가 기한 안이면 구매 확정 → 반품 완료도 이 값(OC-372 A)'),('OTHER','기타','Other','상세 사유 필수')),
 'DELIVERY_JUDGMENT_TRIGGER_CD': vals(('WAYBILL_DELIVERED','운송장 배송 완료 반영','Waybill Delivered','운송장이 배송 완료가 되어 판정 (2차 택배 사건 포함, 배송 DC-68 A·DC-72 A)'),('ADMIN_ENTRY','관리자 배송 완료 입력','Admin Entry','1차 관리자가 운송장 배송 완료를 직접 입력 (배송 DC-70 A, OC-196 C)'),('CANCEL_QTY_INCREASED','취소 수량 증가로 다시 판정','Cancel Quantity Increased','결품(1차)·고객 취소(2차)로 남은 수량이 취소되어 판정 (OC-256 A). 결품이면 결품 처리 키·출고 요청 상품, 고객 취소면 클레임 ID 필수 (OC-273 A)'),
   ('SHORTAGE_QTY_DECREASED','미수령 감소로 다시 판정','Shortage Quantity Decreased','미수령 되돌림 뒤 미수령을 다시 확정해 수량이 줄어 필요 수량을 채우면 출고 → 배송 완료 (배송 DC-160 A). 미수령 재확정 근거 4개 필수, 증감 수량 −1 이하 (OC-312 A, OC-313 A)')),
 'PAYMENT_EXPIRY_TRIGGER_CD': vals(('EXPIRY_BATCH','만료 배치','Expiry Batch','결제 만료 배치가 기한이 지난 주문을 만료. 배치 실행 ID 필수 (OC-285 A, OC-194 A)'),('APPROVAL_GATE','승인 직전 기한 확인','Approval Gate','결제 승인 선점이 주문 행을 잠근 뒤 기한이 지난 것을 보고 PG를 부르지 않고 그 자리에서 만료. 배치 실행 ID NULL (OC-285 A, OC-258 A)')),
 'STATUS_CORRECTION_TYPE_CD': vals(('ADMIN_ENTRY_ERROR','관리자 입력 오류','Admin Entry Error','예: 배송 완료를 잘못 입력. '
   '배송 완료 되돌림(배송 DC-188 A)이면 구매 확정 전만, 배송 완료 일시를 비우고, 매일 검증이 배송 관리자 정정 이벤트(대상·조치·사유)와 대조 (OC-338 A)'),
   ('DISPATCH_VOIDED','출고 확정 무효','Dispatch Voided','출발 확정한 박스가 떠나지 않아 출고 → 출고 요청 (배송 DC-119 A). 매일 검증이 배송 쪽 무효 기록과 대조'),('RECEIPT_SHORTAGE','미수령 확정','Receipt Shortage Confirmed','배송 완료 뒤 미수령이 확정되어 실제 인도 수량이 필요 수량에 못 미쳐 배송 완료 → 출고 (배송 DC-152 A). 구매 확정 전만, 배송 완료 일시를 비움. 되돌림 근거 운송장·미수령 증가분 필수, 매일 검증이 운송장 상품 확정 미수령과 대조 (OC-299 A, OC-300 A)'),('SYSTEM_ERROR','시스템·연동 오반영','System Error',''),('OTHER','기타','Other','')),
 'ORDER_CHANGE_TYPE_CD': vals(('DELIVERY_ADDRESS','배송지 변경','Delivery Address Change','출고 전. 출고 요청 뒤면 관리자만 (OC-224 C). 바꾸기 전 값은 암호문. 결제 근거가 되는 유일한 유형 (OC-199 C)'),('HOLD','보류','Hold','7-6 A'),('HOLD_RELEASE','보류 해제','Hold Release',''),('GIFT_ACCEPT','선물 수락','Gift Accept','받는 사람 배송지 입력'),('GIFT_REJECT','선물 거절','Gift Reject',''),('MEMBER_LINK','비회원 주문 회원 연결','Member Link','9-2 A'),('MEMBER_UNLINK','비회원 주문 회원 연결 취소','Member Unlink','잘못 연결된 주문을 되돌림 (OC-89 A)'),
   ('GUEST_LOOKUP_UNLOCK','비회원 조회 잠금 해제','Guest Lookup Unlock','잠금 해제 일시 전에 휴대폰 인증이나 관리자가 풂. 해제 수단은 본인 확인 방법, 인증 로그는 근거 본인인증 로그 ID 컬럼 (OC-175 A, OC-189 B, OC-207 C, OC-208 C)'),
   ('FULFILLMENT_TIME_CORRECTION','출고·배송 완료 일시 정정','Fulfillment Time Correction','상태가 바뀌지 않고 주문 상품 상세의 첫 출고 일시·배송 완료 일시만 고칠 때 (예: 박스 일부만 출고 확정 무효, 관리자 배송 완료 시각 오입력). 대상 주문 상품, 변경 전·후 JSON, 상세 사유 필수 (OC-277 B). 1차부터 쓴다 (OC-383 A, 전에는 처리 기록이 2차라 2차부터였음). 1차에는 첫 출고 일시만 고친다'),('OPTION_CHANGE','옵션 변경','Option Change','출고 전, 같은 가격 (OC-21 A)')),
 'REQUESTER_TYPE_CD': vals(('ORDERER','주문자','Orderer',''),('RECIPIENT','수령인','Recipient','주문자와 다른 수령인이 요청'),('GIFT_RECIPIENT','선물 받는 사람','Gift Recipient',''),('ADMIN','관리자 판단','Admin Decision','재판매 의심·결제 확인 보류 등'),('SYSTEM','시스템','System','자동 해제 등')),
 'REQUEST_CHANNEL_CD': vals(('CUSTOMER_SCREEN','고객 화면','Customer Screen','고객이 직접. 요청 IP·기기를 남김'),('PHONE','전화','Phone',''),('INQUIRY','1:1 문의','One-to-One Inquiry',''),('CHAT','채팅','Chat',''),('INTERNAL','내부','Internal','관리자 판단·시스템'),
   ('EMAIL','이메일','Email','고객이 보낸 이메일로 받은 처리. 고객센터가 더한 값이라 번호는 고객센터 블록 (고객센터 CL-47 A, OC-356 A)')),
 'REQUESTER_VERIFICATION_METHOD_CD': vals(('LOGIN_SESSION','로그인 세션','Login Session',''),('MOBILE_IDENTITY_VERIFICATION','휴대폰 본인인증','Mobile Identity Verification','근거 본인인증 로그 ID 필수'),('VERIFICATION_CODE','인증번호 문자','Verification Code','근거 인증번호 ID 필수'),
   ('ORDER_INFO_MATCH','주문 정보 대조','Order Information Match','전화 상담에서 주문번호·이름·휴대폰 뒤 4자리 등 대조'),('NONE','없음','None','관리자 판단·시스템. 잠금 해제면 관리자 해제 (OC-208 C)')),
 'MEMO_ACTION_CD': vals(('CREATE','작성','Create',''),('CORRECT','정정','Correct','대상 메모를 새 본문으로 바꿈'),('UNPIN','고정 해제','Unpin','본문 없이 대상 메모를 화면 위에서 내림'),('REVOKE','철회','Retract','본문에 철회 사유. 원래 메모 본문 NULL (OC-220 A)'),('FOLLOW_UP_DONE','후속 완료','Follow-Up Done','대상 메모의 후속 조치를 마침 (OC-222 A)')),
 'MEMO_CATEGORY_CD': vals(('DELIVERY','배송','Delivery',''),('PAYMENT_REFUND','결제·환불','Payment and Refund',''),('PRODUCT_INQUIRY','상품 문의','Product Inquiry',''),('COMPLAINT','불만','Complaint',''),('SHIPMENT_INSTRUCTION','출고 지시','Shipping Instruction','창고 작업 지시'),('OTHER','기타','Other','')),
 'MEMO_AUDIENCE_CD': vals(('ALL','전체','All',''),('CS','고객센터','Customer Service',''),('WAREHOUSE','창고','Warehouse',''),('MD','MD','Merchandiser','')),
 'CHANGE_REASON_CD': vals(('CUSTOMER_REQUEST','고객 요청','Customer Request',''),('RESALE_SUSPECTED','재판매 의심','Resale Suspected',''),('PAYMENT_REVIEW','결제 확인','Payment Review',''),('ADDRESS_CHECK','배송지 확인','Address Check',''),('ADMIN_ACTION','관리자 처리','Admin Action',''),('OTHER','기타','Other',''),('ORDER_CLOSED','주문 종료로 자동 해제','Released on Order Close','보류 중 주문이 끝 상태가 되어 자동 해제 (OC-79 A)'),
  ('EMPLOYEE_ELIGIBILITY_REVIEW','임직원 자격 확인','Employee Eligibility Review','주문의 보류 사유와 같은 값. 보류할 때 처리 기록에 그대로 옮겨 적는다 (C-335 조건부 A, NS-132 A)')),
 'PII_RETENTION_REASON_CD': vals(('ORDER_TRANSACTION','거래 기록 5년','Order Transaction Record','전자상거래법 시행령 6조 1항 2·3호, 기산일 = 거래 종료일 (10-9 B)'),('MINOR_ORDER','미성년 주문','Minor Order','10-2 A 계산식'),('EXPIRED_ORDER','결제 만료 주문','Expired Order','정책값 `ORDER_POLICY.EXPIRED_ORDER_RETENTION_PERIOD` 일수 (3-5 A)')),
}
CODES['BEFORE_REMOTE_AREA_CD'] = CODES['AFTER_REMOTE_AREA_CD'] = CODES['REMOTE_AREA_CD']  # OC-201 B
REUSE = {'DELIVERY_SERVICE_TYPE_CD': 'DELIVERY_SERVICE_TYPE (배송)', 'BEFORE_REMOTE_AREA_CD': 'REMOTE_AREA (주문 `REMOTE_AREA_CD`)', 'AFTER_REMOTE_AREA_CD': 'REMOTE_AREA (주문 `REMOTE_AREA_CD`)', 'DELIVERY_PLACE_CD': 'DELIVERY_PLACE', 'TAXATION_TYPE_CD': 'TAXATION_TYPE (상품)', 'CONSUMER_WITHDRAWAL_RESTRICTION_CD': 'CONSUMER_WITHDRAWAL_RESTRICTION (상품)'}

# OC-284 C: 업무 발생 일시 출처는 사유 코드 값 속성(ATTR)에 둔다. 정의서 값 설명 끝에 붙여 보인다.
_SRC_EV = {'PAYMENT_APPROVED', 'PAYMENT_FAILED'}
def _src(v):
    if v == 'DELIVERY_UPDATE': return '원천 시각 `SOURCE_EVENT`(배송의 출고·배송 완료 일시), 판정 계기 `ADMIN_ENTRY`이면 관리자 입력 `ADMIN_ENTERED`'
    return '원천 시각 `SOURCE_EVENT`(결제 쪽 시각)' if v in _SRC_EV else '처리 시각 `PROCESSING_TIME`'
CODES['STATUS_CHANGE_REASON_CD'] = [(a, b, c, (d + '. ' if d else '') + '업무 발생 일시 출처(ATTR, 형식 `TEXT`, OC-350 A): ' + _src(a) + ' (OC-284 C)', i) for a, b, c, d, i in CODES['STATUS_CHANGE_REASON_CD']]

CONFIRMED_GROUPS = {('ORD_CART', g) for g in ('식별·소유자', '담은 상품', '담은 경로', '쿠폰 선택', '보관 기간', '가격 인하 알림', '재입고 알림')} | {('ORD_ORDER', '식별'), ('ORD_ORDER', '상태·보류'), ('ORD_ORDER', '주문자·주문 구분'), ('ORD_ORDER', '금액·세금계산서'), ('ORD_ORDER_DETAIL', '배송지'), ('ORD_ORDER_DETAIL', '법정 확인·고지'), ('ORD_GUEST_ORDER_DETAIL', '비회원 주문'), ('ORD_ORDER_SUPPLEMENT', '선물하기'), ('ORD_ORDER_SUPPLEMENT', '미성년 주문')}
# 2026-11-25 사용자 지시: 장바구니 컬럼 확정, 주문 식별·상태·보류·주문자·금액·세금계산서·배송지·선물하기·법정 확인·고지 그룹 확정. 2026-12-01 주문을 셋으로 나눈 뒤 옮긴 컬럼은 확정 유지, 새로 생긴 PK·키 버전·파기 일시는 미확정 (OC-132 C). 비회원 주문 그룹은 비회원 주문 상세로 옮겨도 확정 유지, 주문자 연락처는 비회원 전용으로 바뀌어 확정을 비움 (OC-227 B, OC-228 C)
CONFIRMED_TABLES = set()
# 확정 그룹에 나중에 더한 컬럼: 확정 칸을 비운다 (확정 칸은 사용자가 직접 확정한 것만, 2026-11-28 지시)
UNCONFIRMED_COLS = {('ORD_ORDER', 'HOLD_RELEASE_REASON_CD'), ('ORD_ORDER', 'HOLD_RELEASED_BY_ADMIN_USER_ID'),  # OC-124 C
                    ('ORD_ORDER_DETAIL', 'HASH_KEY_VER'), ('ORD_ORDER_SUPPLEMENT', 'HASH_KEY_VER'),  # OC-132 C: 대상 해시가 바뀐 키 버전(OC-135 A)
                    ('ORD_ORDER_SUPPLEMENT', 'GIFT_SUPPLY_TERMS_CONFIRMED_AT')}  # OC-238 B: 확정한 선물하기 그룹에 나중에 더함
# 확정 그룹 컬럼에 나중에 더한 코드 값: 값 행의 확정 칸만 비운다 (OC-267 A)
UNCONFIRMED_VALS = {('ORD_ORDER', 'DELIVERY_FEE_DISCOUNT_REASON_CD', 'GRADE_BENEFIT')}
# 1차 확정(`ord/render.py`의 `P1_CONFIRMED`) 뒤 뜻이 넓어지거나 바뀐 1차 코드 값: 1차 자동 체크보다 앞서 확정 칸을 비운다 (OC-322 A, OC-324 A)
# 2026-12-05 OC-335 A(주문 상품 4행), OC-336 A(배송 서비스 유형·약정 도착 일자 6행), OC-337 A(결품 값 3개)로 모두 확정해 비움.
# 전에는 컬럼 DELIVERY_SERVICE_TYPE_CD·GUARANTEED_ARRIVAL_DT·DISPLAY_CONTENT_HIST_ID·COLOR_CD, 표시 OC-325 A·OC-327 A·OC-330 A, 값 OUT_OF_STOCK_CANCELED·OUT_OF_STOCK·QUALITY_ISSUE.
P1_UNCONFIRMED_COLS = {('ORD_ORDER_ITEM', 'EXHIBITION_NO'), ('ORD_ORDER_ITEM', 'DISPLAY_CONTENT_NO'),
                       ('ORD_ORDER', 'HOLD_RELEASED_BY_ADMIN_USER_ID'), ('ORD_ORDER_ITEM_STATUS_HIST', 'SOURCE_SHIPMENT_ID'),
                       ('ORD_ORDER_ITEM_STATUS_HIST', 'SOURCE_SHIPMENT_REQUEST_ITEM_ID')}  # 뒤 3개: OC-387 A (2026-12-19) 이름이 바뀐 컬럼  # 1차 확정 뒤 더한 컬럼(값 행 포함)
P1_UNCONFIRMED_X = {'OC-343 A', 'OC-351 A', 'OC-354 A', 'OC-388 A', 'IM-990 A'}  # 1차 확정 뒤 더한 CHECK·인덱스 행 (행 문구에 든 표시). 2026-12-06 OC-343 A: 주문 배송비 쿠폰 FK 인덱스
P1_UNCONFIRMED_VALS = set()
P1_UNCONFIRMED_TABLES = {'ORD_ORDER_RECORD'}  # 2026-12-13 OC-376 A: 1차 확정(2026-12-05) 뒤 1차로 당긴 테이블은 행 전체 확정 칸을 비움 (상품·회원과 같은 장치)
# 값 단위 차수 (OC-376 A, OC-383 A): 1차 처리 기록은 배송지 변경·보류·해제·출고 일시 정정 행만 쓰고, 나머지 변경 유형과 메모 행은 2차
PHASE_VAL = {('ORD_ORDER_RECORD', 'ORDER_CHANGE_TYPE_CD', v): '2차' for v in ('GIFT_ACCEPT', 'GIFT_REJECT', 'MEMBER_LINK', 'MEMBER_UNLINK', 'OPTION_CHANGE', 'GUEST_LOOKUP_UNLOCK')}  # 출고·배송 완료 일시 정정은 2026-12-19 OC-383 A로 1차

CONFIRM = [
 ('테이블 이름', '11개 모두 후보. 상품 도메인처럼 이름 결정 질문을 거쳐 확정한다.', '전체'),
 ('다른 도메인 FK [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 다른 도메인 칸이 모두 정해졌다(OC-343 A, OC-358 A, OC-360 A 등).', 'WMS, STL'),
 ('기획전·제휴처 소속 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 기획전은 마케팅·전시 `PRM_EXHIBITION`(전시 PM-60 A, 주문 OC-352 A), 제휴처는 공급·정산 `SCM_SETTLEMENT_AFFILIATE`(정산 WC-35 A, 주문 OC-360 A).', 'DSP, PRM, SYS, STL'),
 ('회원 배송지 다시 열 때 [닫힘]', '2026-12-20 닫음: 회원 배송지에 공동현관 출입 방법 코드가 있고, 시도·시군구 코드도 주문과 같은 생성 컬럼이다 (회원 C-115 A, C-240 A). 원래 내용: '
  '공동현관 출입 방법 코드 추가(C-59 C 변경, OC-100 A). 시도·시군구 저장형(22-3 A)을 주문처럼 생성 컬럼(VIRTUAL)으로 바꿀지 확인 (OC-102 A).', '회원 `MBR_DELIVERY_ADDRESS`'),
 ('재입고 알림 신청 경로 [닫힘]', '2026-12-20 닫음: 회원 신청 테이블에 `REQUEST_SOURCE_CD`(공통코드 `RESTOCK_REQUEST_SOURCE`)를 넣고, 신청 행을 지울 때 장바구니 표시도 돌리는 것을 회원 정책명세에 적었다. 원래 내용: '
  '회원 도메인 `MBR_PRODUCT_NOTIFICATION_REQUEST`에 신청 경로 코드(`PRODUCT_DETAIL` / `CART` / `WISHLIST`)를 추가하기로 했다 (OC-51 B). 다시 신청하면 마지막 경로로 바꾼다 (OC-53 A). 확정된 회원 문서는 회원 도메인을 다시 열 때 함께 고친다 (OC-52 B). 그때 신청 행 삭제 처리 6곳에 장바구니 `RESTOCK_REQUESTED_YN` 갱신도 적는다 (OC-49 B).', '회원 MBR'),
 ('세트 할인 조건 [닫힘]', '2026-12-20 닫음: 함께 구매 할인은 그룹마다 최소 수량 이상 담으면 짝 1개로 자동 적용한다. 세트로 담았는지 기억할 필요가 없어 OC-33 A 그대로다 (프로모션 PM-24 A). 원래 내용: '
  '장바구니는 세트로 담았는지 기억하지 않는다 (OC-33 A). 함께 구매 할인을 "짝이 맞으면 자동 할인"으로 정한다는 전제다. 프로모션 도메인에서 "세트로 담아야 할인"으로 정하면 OC-33을 다시 연다.', '프로모션 PRM'),
 ('정책값 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 1차 값은 공통코드 CM-41~CM-51로 정했다(결제 기한, 만료 주문 보관, 자동 구매 확정, 최소 결제 금액, 재판매 탐지). 장바구니 보관 일수·행 수 상한은 2차.', '`SYS_CODE` 주문 정책 그룹'),
 ('세금 신고 기준 금액 [닫힘]', '2026-12-20 닫음: 정산 월 부가세 표로 정했다: 예치금 사용분은 넣고 쿠폰·할인·구매 적립금은 뺀다 (정산 WC-41 A, WC-42 A). 세무 확인은 정산 정의서 "세무 확인"에서 본다. 원래 내용: '
  '주문에는 PG 요청 과세 금액만 둔다 (OC-19 A). 예치금·적립금 결제분과 쿠폰의 과세 처리, 신고 기준 금액 계산은 정산 도메인에서 세무 확인 뒤 정한다.', '정산 `STL`'),
 ('금액 일치 검증 [닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 규칙은 OC-152·OC-153·OC-156 A. 1차 할인 출처는 등급뿐이라 구현 매일 검증(IM-248 A)의 등급 할인 합계·주문 상품 결제 금액·장바구니 쿠폰 하나 규칙으로 덮이고, 나머지 출처 합계는 2차. 원래 내용: 주문 상품 할인 합계는 생성 컬럼이라 검증하지 않는다 (OC-152 A). 매일 검증: 주문 출처별 합계 = 주문 상품 출처별 컬럼 합 (OC-156 A), 주문 합계 = 주문 상품 합, 한 주문의 장바구니 쿠폰 ID가 하나뿐인지 (OC-153 A).', '6-10 검증 배치'),
 ('출처별 개수 전제 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 프로모션 설계가 출처마다 주문 상품당 1개 전제로 판정했다 (프로모션 PM-21 A, 주문 OC-343 A).', '프로모션 PRM'),
 ('교환 뒤 받은 사이즈 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 클레임 CL-93 A(마지막으로 끝난 교환 SKU 조회 규칙)와 리뷰 PM-107 A로 정했다.', 'CLM, RVW'),
 ('세금계산서 발급 테이블 [닫힘]', '2026-12-20 닫음: 결제 `PAY_TAX_INVOICE`로 만들었다 (결제 6-5 A, 중복 발급 방지 6-6 A). 원래 내용: '
  '발급 내역(원본·수정 구분, 사업자등록번호, 상호, 대표자명, 받을 이메일, 승인번호, 국세청 전송 일시)은 결제 도메인에 주문 1 : 발급 N으로 둔다. 카드전표·현금영수증과 중복 발급 금지 검사도 결제 도메인에서 한다 (OC-25 B).', '결제 `PAY`'),
 ('현금영수증 의무 발행 [닫힘]', '2026-12-20 닫음: 결제 `PAY_CASH_RECEIPT`와 자진 발급·기한·미발급 감시로 정했다 (결제 6-1 C, 6-3 C, 6-4 A). 예치금 사용분은 대상에서 뺐다 (6-2 A, 세무 확인 결과가 다르면 계산만 바꾼다). 원래 내용: '
  '의복·신발·가방·의복 액세서리를 파는 전자상거래 소매업은 현금영수증 의무 발행 업종이다 (소득세법 시행령 별표 3의3 5호·6호). 건당 10만 원 이상 현금 결제는 요청이 없어도 5일 안에 발급(무기명 가능)하고, 요청하면 1원 이상 발급한다 (법인세법 117조의2, 시행령 159조의2). 미발급 가산세 20% (75조의6). 결제 도메인에 요청 유형, 식별번호 암호문, 발급 기한·일시, 승인번호, 취소 기록과 미발급 감시 배치를 둔다. 예치금 사용분을 현금 대금으로 볼지는 [확인 필요: 세무].', '결제 `PAY`'),
 ('품질보증기간과 감가', '의류 1년(별표 3 6호 기본값), 신발은 가죽 60% 이상 1년·그 외 6개월, 우산류 1개월 (소비자분쟁해결기준 별표 3). 기간 안에는 구입가 환급, 지나면 세탁업 배상비율표 내용연수로 감가한다. 상품 분류의 보증기간·내용연수 구분과 신발 가죽 비율 판단, 기산일(배송 완료 / 주문)을 정해야 한다. 산 지 2년 안의 의류는 판매자가 품질이 정상임을 입증한다 (별표 2 의복류).', '상품 `PRD`, 클레임 `CLM`'),
 ('임원 할인과 연도 기준', '임원은 특수관계인이라 저가 판매가 부당행위계산 부인(법인세법 52조) 대상인지 [확인 필요: 세무]. 회원 임직원 연도별 할인 테이블의 연도가 소득세 과세기간(1~12월)과 같은지 확인한다. 재판매 1년 금지(소득세법 시행령 17조의5 2항 3호)는 임직원 할인 약관과 재판매 탐지(8-3 A)의 근거다.', '회원 `MBR`, 관리자 `ADM`'),
 ('적립금 원장 적립 사유 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 결제 적립금 원장 `POINT_KIND_CD`(구매 적립·기타)로 정했다 (주문 OC-26 A 반영).', '적립금 원장 도메인'),
 ('공급 시기와 임직원 할인 과세 [닫힘]', '2026-12-20 닫음: 정산에서 정했다: 공급 시기(WC-43 A), 임직원 할인 차액은 별도 줄(WC-44 A), 기타 적립금(WC-42 A). 세무 확인은 정산 정의서 "세무 확인"에서 본다. 원래 내용: '
  '공급 시기(부가가치세법 15조: 인도되는 때)로 출고 일시와 배송 완료 일시 중 무엇을 쓸지, 임직원 할인 차액의 과세 여부(10조 4항, 29조 4항)와 기타 적립분 결제의 과세 처리. [확인 필요: 세무]', '정산 `STL`'),
 ('정책값 추가 [닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 목록의 키가 모두 공통코드 `ORDER_POLICY`에 있고(CM-26 A, CM-36 A, CM-37 A), 1차 값은 CM-41~CM-51로 정함. 남은 [미정](비회원 조회, 선물, 장바구니 행 수)은 2차. 원래 내용: 수단을 정하지 않은 통합 결제창 주문의 공통 결제 기한 (OC-241 A). 계약 서면 다시 보내기 최대 횟수 (OC-118 A). 선물 배송지 입력 기한 일수(결제 완료 기준, OC-113 A), 선물 링크 최대 발송 횟수와 최소 간격 (OC-112 A). 비회원 주문 조회 잠금 실패 횟수와 잠금 시간 (OC-23 A), 실패 횟수 초기화 시간 (OC-86 A), IP별 조회 실패 허용 횟수와 집계 시간 (OC-87 B), 주문 요청 IP 보관 기간 3개월 (OC-92 C), 고객 주문 목록 최대 조회 기간 (OC-90 A). 비회원 키당 장바구니 행 수 상한 (회원과 따로, OC-40 A).', '`SYS_CODE` 주문 정책 그룹'),
 ('재판매 탐지 고지', '정규화 주소 해시를 쓰는 목적을 개인정보 처리방침에 적을지.', '`DELIVERY_ADDRESS_HASH`'),
]

# 차수 (1차 범위, 2026-11-28 사용자 결정, 1차-9 B 2026-11-30 반영. 정의서 차수 칸은 확정 칸 옆, 회원·상품·재고와 같은 형식). 차수 표시는 확정이 아니다.
# 1차 테이블 6개(주문 상세는 2026-12-01 OC-130 B로, 회원 주문 상세는 OC-228 C로, 주문 상품 상세는 OC-231 A로 더함, 주문 부가 정보는 OC-134 C로 2차). 장바구니는 1차-9 B로 2차. 주문 유입 정보는 OC-136 A로 없앰. 나머지(주문 처리 기록, 비회원 조회 시도 로그)는 2차. 주문 변경 이력·관리자 메모는 OC-144 A로 주문 처리 기록에 합침. 주문 사은품은 OC-139 A로 주문 부가 정보(2차)에 합침. 할인 배분은 OC-152 A로 주문 상품의 할인·사용 출처 그룹에 합침.
# 1차 테이블 안에서 부모가 2차 이후인 FK는 1차-6 A대로 "1차 (FK 2차)". 법정대리인 동의 FK는 2차 테이블 `ORD_ORDER_SUPPLEMENT`로 옮겨 해당 없음 (OC-134 C).
# 2026-12-01 OC-228 C: 회원 주문 상세는 1차(회원 스냅샷이 1차 주문 상세에 있었음), 비회원 주문 상세는 2차(비회원 그룹이 2차 부가 정보에 있었음).
PHASE = {t: '1차' for t in ('ORD_ORDER', 'ORD_ORDER_DETAIL', 'ORD_MEMBER_ORDER_DETAIL', 'ORD_ORDER_ITEM', 'ORD_ORDER_ITEM_DETAIL', 'ORD_ORDER_ITEM_STATUS_HIST', 'ORD_ORDER_RECORD')}  # 주문 처리 기록은 2026-12-13 OC-376 A로 1차  # 주문 상품 상세 OC-231 A
PHASE_COL = {('ORD_ORDER_DETAIL', c): '1차' for c in ('UTM_SOURCE_VAL', 'UTM_MEDIUM_VAL', 'UTM_CAMPAIGN_VAL', 'REFERRER_DOMAIN_VAL')}  # OC-137 B
# 할인 출처 ID(OC-152 A): 1차에는 쿠폰·프로모션·임직원 할인이 없어 2차에 쓴다. 금액 컬럼은 결제 분담액 CHECK에 들어가 1차 (1차-4 A).
PHASE_COL.update({('ORD_ORDER_ITEM_DETAIL', c): '1차' for c in ('PRODUCT_MEMBER_COUPON_ID', 'CART_MEMBER_COUPON_ID', 'PRODUCT_DISCOUNT_POLICY_ID', 'PAYMENT_METHOD_DISCOUNT_POLICY_ID')})
PHASE_COL[('ORD_ORDER_ITEM_DETAIL', 'EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID')] = '1차'
# 회원 주문 상세 (OC-262 A·OC-264 A·OC-265 A·OC-268 A): 원본이 2차(회원 자격·실적, 개인 설정)이거나 쓰임이 2차(클레임, 선구매)인 컬럼
PHASE_COL.update({('ORD_MEMBER_ORDER_DETAIL', c): '1차' for c in ('ORDER_MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT', 'ORDER_EARLY_ACCESS_YN',
    'ORDER_INFLUENCER_QUALIFICATION_END_DT', 'ORDER_EMPLOYEE_YN', 'ORDER_EMPLOYEE_REVERIFICATION_DUE_DT', 'ORDER_COUPON_POINT_RESTRICTED_YN', 'ORDER_RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT',
    'ORDER_EMPLOYEE_ANNUAL_LIMIT_AMT', 'EMPLOYEE_USED_BEFORE_ORDER_AMT', 'EMPLOYEE_DISCOUNT_RESULT_CD', 'ORDER_BODY_CONSENT_ID', 'BODY_SNAPSHOT_PURGED_AT')})
PHASE_COL[('ORD_MEMBER_ORDER_DETAIL', 'EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID')] = '1차'
# 상태 이력 원인 (OC-163 A, OC-171 A): 클레임·대체 주문은 2차(클레임, 장바구니)에 쓴다.
PHASE_COL.update({('ORD_ORDER_ITEM_STATUS_HIST', c): '1차' for c in ('SOURCE_CLAIM_ID', 'REPLACEMENT_ORDER_ID')})
# 반품(클레임)·고객센터 문의는 2차, 자동 확정 기준 처리 기록은 처리 기록이 2차 (OC-293 A, OC-294 A, OC-297 A)
PHASE_COL.update({('ORD_ORDER_ITEM_STATUS_HIST', c): '1차' for c in ('CHANGE_RETURNED_QTY', 'SOURCE_INQUIRY_ID')})
PHASE_COL[('ORD_ORDER_ITEM_STATUS_HIST', 'AUTO_CONFIRM_BASIS_ORDER_RECORD_ID')] = '1차'
# 1차 테이블 안에서 2차에만 쓰는 컬럼은 1차-4 A 기준으로 확정 검토 때 정한다 (진행메모 1차-9 B 후속).
import os as _os
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'cart_sql.py'), encoding='utf-8').read(), 'cart_sql.py', 'exec'))  # 장바구니 SQL (2차, OC-389 A)

# 2차 2개 (OC-390 A, OC-393 A)는 phase2.py가 위 정의를 고쳐 만든다 (2026-12-25)
import os as _osp2
exec(compile(open(_osp2.path.join(_osp2.path.dirname(_osp2.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'phase2.py', 'exec'))
