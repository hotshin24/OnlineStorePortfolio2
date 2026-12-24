"""1차 통합 시나리오 문서 (2026-12-13, reviewelio24 계정, 사용자 "a" = 제안 A).

1차 흐름을 단계별로 따라가며 단계마다 바뀌는 테이블·값, 진입점(API·작업), 근거 결정, 테스트 데이터 예시를 적는다.
새 결정을 만들지 않고 이미 정한 결정과 구현을 옮긴다. 따라가다 찾은 빈 곳은 배치 BT-66~BT-68로 물어 반영했다.

사용: python3 tools/pdfgen/scenario/gen.py <출력.html>
       swift tools/pdfgen/util/wkpdf.swift <출력.html> docs/pdf/시나리오/1차_통합시나리오.pdf landscape 10 10
글 안 `코드`(대문자 이름)와 API 경로는 check()가 설계 원본·백엔드 코드에 있는지 대조한다(없으면 멈춤).
"""
import html, os, re, sys, glob

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..'))

META = ('자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-24 기준 · 1차 범위(테이블 91개, 배치 작업 50개. AI 테이블 5개와 AI 작업 1개는 빼고 셈) · '
        '테스트 데이터 번호는 `docs/테스트데이터/` 엑셀과 같다 · 진입점은 지금 백엔드 코드(`backend/`)의 API 경로와 작업 코드')

INTRO = [
    '이 문서는 1차 범위의 업무 흐름을 처음부터 끝까지 따라가며, 단계마다 어떤 테이블 행이 어떻게 바뀌는지와 그 근거 결정을 한곳에 모은 것이다. '
    '새로 정한 것은 없고(따라가다 찾은 빈 곳 3개는 배치 BT-66~BT-68로 물어 반영), 정의서·정책명세·결정 기록이 원본이다.',
    '읽는 법: 각 표의 한 행이 한 단계다. "바뀌는 행"은 그 단계의 트랜잭션이 넣거나 고치는 테이블과 주요 값, "진입점"은 고객·관리자 API나 배치 작업 코드, '
    '"근거"는 결정 번호(도메인 접두어: C 회원, PC 상품, OC 주문, PYC 결제, DC 배송, IC 재고, AD 관리자, SY 시스템, BT 배치, NT 알림, CM 공통코드, IM 구현), '
    '"예"는 테스트 데이터의 행이다. 테스트 데이터에는 2차 기능(쿠폰·적립금·교환·비회원 주문)도 섞여 있어, 그 부분은 예에서 "(2차)"로 적었다.',
    '"테스트" 칸: ○는 통합 테스트 `Phase1ScenarioTest`(IM-709~IM-714, IM-827)가 상품 등록부터 실제 HTTP로 이어서 확인하는 단계이고, "기능별"은 그 기능의 테스트로만 확인하는 단계다. '
    '통합 테스트는 울 카디건 20장으로 정상 주문, 결제 만료, 출고 전 취소, 결품, 철회 반품, 출고 확정 무효를 차례로 지나고 매일 검증 위반 0건과 남은 재고 14장을 본다.',
]
# 통합 테스트(backend Phase1ScenarioTest)가 이어서 확인하는 단계 (IM-714 A)
TESTED = {'1-1', '1-2', '1-3', '1-4', '1-5', '2-1', '2-2', '2-3', '2-4', '2-5', '2-6', '2-7', '2-8', '2-9', '2-10', '2-11', '3-1', '3-3', '3-4', '3-5', '3-6', '3-9', '4-1', '4-2'}

S = []   # (절 제목, 절 설명, 행 목록)  행 = (번호, 단계, 무엇이 일어나나, 바뀌는 행, 진입점, 근거, 예)

S.append(('1. 운영 준비 (관리자)', '판매 전에 관리자가 상품·가격·재고를 준비한다. 모든 관리자 API는 세션 쿠키와 CSRF 머리글, 메뉴 × 동작 권한, 담당 범위(브랜드·창고)를 거친다.', [
 ('1-1', '관리자 로그인',
  '로그인 ID·비밀번호 확인 뒤 휴대폰 인증번호로 2차 인증. 첫 로그인이면 비밀번호를 바꿔야 세션이 활성이 된다. 비밀번호·인증번호 실패를 같은 연속 실패 수로 세고 기준(5회)에 닿으면 잠금.',
  '`SYS_ADMIN_SESSION` 새 행(단계 2차 인증 대기 → 활성), `SYS_VERIFICATION_CODE` 1행, `SYS_NOTIFICATION_SEND` 인증번호 문자(대기열 없이 바로 호출), `SYS_PII_ACCESS_LOG` 로그인 업무 행',
  '`POST /api/admin/auth/login`, `POST /api/admin/auth/mfa`, `POST /api/admin/auth/password`',
  'AD-4 A, AD-47 A, SY-47 A, IM-114~IM-125', '관리자 7, 알림 발송 10'),
 ('1-2', '상품 등록·검수·승인',
  'MD가 스타일을 만들면 품번이 발번되고(시즌 행 잠금), 컬러·SKU·상세 콘텐츠·판매 상세를 채워 검수를 요청한다. 등록자가 아닌 관리자가 승인하면 최초 가격 행이 반영되고 공개 조건을 만족하면 같은 트랜잭션에서 첫 공개.',
  '`PRD_STYLE`·`PRD_STYLE_CONTENT`·`PRD_STYLE_SALE_DETAIL`·`PRD_STYLE_COLOR`·`PRD_SKU`·`PRD_STYLE_MEDIA`, `SYS_STATUS_HIST`(검수 상태), `PRD_PRICE_HIST`',
  '`POST /api/admin/styles`, `/api/admin/styles/{styleId}/inspection-request`, `/api/admin/styles/{styleId}/approve`',
  'PC-294 A, PC-304 A, IM-177~IM-189', '스타일 `MW26FWCT001` 울 블렌드 싱글 코트'),
 ('1-3', '공개 시작과 판매 시작',
  '공개 시각이 된 스타일·컬러를 잠그고 게시 시각 하나로 최초 공개 일시, 유형별 첫 표시 내용 이력(고시 `ITEM_NOTICE` 포함), 출고 예정 고지 시작을 쓴다. 이 값이 채워진 뒤에만 고객 화면·주문이 열린다. 판매 시작 시각이 되면 같은 작업이 스타일·컬러·SKU를 판매 준비에서 판매 중으로 바꾸고 출시일을 쓴다.',
  '`PRD_STYLE.FIRST_DISPLAYED_AT`, `PRD_STYLE_COLOR.FIRST_DISPLAYED_AT`, `PRD_STYLE_DISPLAY_CONTENT_HIST` 새 행, `SALE_STATUS_CD` `ON_SALE`·`FIRST_SALE_STARTED_AT`, `SYS_STATUS_HIST`',
  '작업 `PRD_DISPLAY_START`(1분마다)', 'PC-300 A, PC-305 A, PC-45 A, IM-169~IM-176, IM-715 A', '표시 내용 이력 16~19'),
 ('1-4', '가격 변경과 반영',
  'MD가 가격 변경 요청을 만들고 한도를 넘으면 결재자가 승인한다. 반영 배치가 적용 시작 시각에 가격 행을 반영하고 스타일·컬러·SKU 가격 캐시와 컬러 비교 기준가(20일 최저가)를 고친다.',
  '`PRD_PRICE_CHANGE_REQUEST`, `PRD_PRICE_HIST`(반영 일시), `PRD_PRICE_APPLY_END_CHANGE`, `PRD_STYLE_COLOR.COMPARISON_BASE_PRICE_AMT`',
  '`POST /api/admin/price-change-requests`, `/api/admin/price-change-requests/{requestNo}/approve`, 작업 `PRD_PRICE_APPLY`',
  'PC-275~PC-293, PC-320 A, IM-139~IM-165', '가격 변경 요청 1~9'),
 ('1-5', '재고 시작',
  '창고 2곳(이천 출고 센터, 부산 보관 센터)의 SKU마다 현재고 행을 두고(SKU 등록 때 수량 0), 창고 담당이 기초 재고를 한 번 입력하면 원장과 함께 수량이 들어간다. 보관 센터 재고는 창고 이동으로 출고 센터에 옮긴다(1-6).',
  '`INV_STOCK`(정상 수량), `INV_STOCK_LEDGER` 사유 `OPENING_STOCK`, 키 `OPENING:{현재고 ID}`',
  '`POST /api/admin/opening-stocks`, `/api/admin/opening-stocks/excel`', 'IC-351 B, IC-497 A, IM-619~IM-625', '현재고 1~16'),
 ('1-6', '창고 이동',
  '부산에서 이천으로 이동을 등록하고 출발하면 결제가 끝난 할당 확보를 이동 도착 행의 입고 대기 확보로 넘긴다. 이천에서 나가는 이동은 주문에 잡힌 재고를 가져가지 않는다. 이천 도착 검수 때 양품만큼 실물로 전환해 출고 요청을 출고 대기로 바꾸고, 양품이 모자라면 같은 트랜잭션에서 모자란 수량만 결품 처리한다(3-5).',
  '`INV_INBOUND_PLAN`(창고 이동, 출발 수량 캐시), `INV_STOCK_LEDGER` `TRANSFER_OUT`·`TRANSFER_IN`, `INV_STOCK_COMMITMENT`·`INV_STOCK_COMMITMENT_EVENT`(`WAREHOUSE_TRANSFER`, `TO_ON_HAND`)',
  '`POST /api/admin/stock-transfers`, `/api/admin/stock-transfers/{id}/dispatch`, `/api/admin/stock-transfers/{id}/arrivals`',
  'IC-466 B, IC-471 A, IM-283~IM-292', '입고 예정 9, 주문 5'),
]))

S.append(('2. 정상 주문 흐름 (회원)', '회원 1이 코트를 사서 받고 구매를 확정하기까지. 테스트 데이터의 주문 `20261110-K7Q2MA`(주문 1)는 같은 흐름이고 상품 쿠폰·적립금 사용은 2차다.', [
 ('2-1', '본인인증과 가입',
  '휴대폰 본인인증 결과를 가입 진행 쿠키로 받고 이메일·비밀번호(8자·2종류)·필수 동의로 가입한다. 만 14세 미만, 같은 CI, 같은 이메일은 거절. 등급은 사용 중인 가장 낮은 등급, 동의 문서 버전은 백엔드 설정값.',
  '`MBR_EXTERNAL_IDENTITY_LOG`(본인인증 결과 소비), `MBR_MEMBER`(`CREATED_BY` = 본인 ID), `MBR_MEMBER_DETAIL`, `MBR_LOGIN_ACCOUNT`, `MBR_CONSENT`, `MBR_JOIN_ATTRIBUTION`, `MBR_MEMBER_GRADE_CHANGE_HIST`(첫 등급), `SYS_STATUS_HIST`(회원 상태)',
  '`POST /api/members/identity-verifications`, `/api/members/identity-verifications/{transactionNo}/complete`, `POST /api/members/signup`',
  'C-288 A, C-294 A, C-299 A, IM-20~IM-26, IM-238 A', '회원 1 `M4821097365`'),
 ('2-2', '로그인',
  '이메일·비밀번호가 맞으면 기기 행을 찾거나 만들고 액세스 토큰(15분)과 리프레시 토큰(14일, 쓸 때마다 교체)을 준다. 5회 연속 실패면 잠금.',
  '`MBR_DEVICE_SESSION`(기기·토큰 행), `MBR_MEMBER_DETAIL` 최근 로그인',
  '`POST /api/members/login`, `/api/members/token/refresh`', 'C-205 A, C-291 A, C-293 A, IM-25 A', '회원 1'),
 ('2-3', '상품 둘러보기',
  '관리 분류 메뉴와 성별 탭으로 목록을 보고 상세에서 컬러·사이즈를 고른다. 판매가·할인율은 가격 캐시, 품절·남은 수량은 두 창고 현재고 합계에서 계산한다. 1차는 검색어 검색 없이 DB 정렬.',
  '읽기만: `PRD_STYLE`, `PRD_STYLE_SALE_DETAIL`, `PRD_STYLE_COLOR`, `PRD_SKU`, `PRD_STYLE_MEDIA`, `PRD_STYLE_DISPLAY_CONTENT_HIST`, `INV_STOCK`',
  '`GET /api/categories`, `GET /api/products`, `GET /api/products/{styleNo}`', 'PC-351 A, PC-352 A, PC-356 B, IM-32~IM-37, IM-41 A', '코트 블랙 M(SKU 1)'),
 ('2-4', '장바구니',
  '1차 장바구니는 브라우저에만 둔다(SKU·수량·담은 시각, 50줄). 열 때마다 상품 API로 다시 읽어 구매 불가 줄은 체크아웃에서 뺀다. DB 행은 없다.',
  '없음 (`ORD_CART`는 2차)', '`GET /api/products/skus`', 'OC-366~OC-369', ''),
 ('2-5', '주문 생성',
  '제주와 울릉 같은 도서산간은 우편번호와 주소로 가려 받지 않는다. 회원 행을 잠그고 요청 키를 확인한 뒤 판매 조건·구매 한도·금액(등급 할인, 배송비 3,000원·5만 원 이상 무료)을 서버가 다시 계산한다. 화면 금액과 다르면 409. 6개 테이블을 넣고 마지막에 재고를 예약한다. 결제 기한은 30분.',
  '`ORD_ORDER`(결제 대기 `PAYMENT_PENDING`, `PAYMENT_DUE_AT`), `ORD_ORDER_DETAIL`, `ORD_MEMBER_ORDER_DETAIL`(등급 사본), `ORD_ORDER_ITEM`(고시 버전 ID), `ORD_ORDER_ITEM_DETAIL`, `ORD_ORDER_ITEM_STATUS_HIST`(`ORDER_CREATED`), `INV_STOCK` 예약 +1, `INV_STOCK_COMMITMENT`(예약)',
  '`POST /api/members/orders`(머리글 `Idempotency-Key`)', 'OC-326 A, OC-328 A, CM-41 A, IM-44~IM-52, IM-993', '주문 1, 확보 1·2'),
 ('2-6', '결제 시작·승인',
  '결제를 시작하면 결제 행이 준비 상태로 생기고, 결제창 인증 뒤 승인 요청 전에 주문·결제 행을 잠가 선점·커밋한 다음 PG를 부른다. 승인 반영 트랜잭션에서 주문·주문 상품이 결제 완료가 되고 재고 예약이 할당으로, 같은 트랜잭션에서 출고 요청이 생긴다.',
  '`PAY_PAYMENT`(준비 → 승인), `PAY_PAYMENT_METHOD_DETAIL`, `PAY_PAYMENT_PROCESSING`, `ORD_ORDER`·`ORD_ORDER_ITEM` `PAID` → `SHIPMENT_REQUESTED`, `INV_STOCK` 예약 → 할당, `DLV_SHIPMENT_REQUEST`(출고 대기 또는 재고 입고 대기)·`DLV_SHIPMENT_REQUEST_ITEM`·`DLV_SHIPMENT_STATUS_HIST`',
  '`POST /api/members/orders/{orderNo}/payments`, `POST /api/members/payments/{paymentNo}/confirm`', 'OC-239 A, PYC-102 B, IM-53~IM-63', '결제 2(결제 1은 실패), 출고 요청 1'),
 ('2-7', '법정 통지',
  '승인 반영 트랜잭션이 청약 수신 확인과 계약 서면 발송 행을 대기로 넣고, 발송 배치가 알림톡(실패하면 LMS·이메일)으로 보낸다. 교부 결과가 오면 주문 상세의 통지·교부 일시를 채운다. 교부 전에는 창고 작업 지시를 막는다.',
  '`SYS_NOTIFICATION_SEND`(`ORD_ORDER_RECEIPT`, `ORD_CONTRACT_DOCUMENT`), `ORD_ORDER_DETAIL` 교부 일시',
  '작업 `SYS_NOTIFICATION_SEND`(10초마다), `SYS_NOTIFICATION_RESULT_INQUIRY`', 'OC-117 A, OC-118 A, IM-225~IM-236', '알림 발송 1·2'),
 ('2-8', '창고 작업',
  '관리자가 작업 지시를 내리고(보류 중이면 요청을 보류), 출고를 만들어 박스마다 송장을 발번하고 포장을 확인한다. 출고 번호는 생성일 8자리 + 무작위 6자리. 묶음 배송 불가 상품은 운송장에 그 줄 하나만.',
  '`DLV_SHIPMENT_REQUEST`(창고 작업 중), `DLV_SHIPMENT`(출발 대기), `DLV_SHIPMENT_WAYBILL`(송장 발번), `DLV_SHIPMENT_WAYBILL_ITEM`, `DLV_SHIPMENT_STATUS_HIST`',
  '`POST /api/admin/shipment-requests/{id}/release`, `POST /api/admin/shipments`, `/api/admin/shipments/{id}/waybills`, `/api/admin/waybills/{id}/pack-verification`',
  'DC-172 A, DC-175 A, IM-62~IM-70', '출고 1 `20261111-K7M2QD`, 운송장 1'),
 ('2-9', '출발 확정',
  '출발 조건(보류 없음, 포장 확인, 송장 배송지 버전, 재고 일치)을 보고 한 트랜잭션에서 재고 출고, 출고·요청·주문 상품 상태를 바꾸고 출고 안내를 넣는다. 운송장 도착 예정일은 1차에 출발 일자 + 2영업일.',
  '`INV_STOCK` 정상·할당 −1, `INV_STOCK_LEDGER` `SALES_SHIPMENT`, `INV_STOCK_COMMITMENT` 종결, `DLV_SHIPMENT` `SHIPPED`, `DLV_SHIPMENT_WAYBILL.EXPECTED_DELIVERY_DT`, `ORD_ORDER_ITEM` `SHIPPED`, `SYS_NOTIFICATION_SEND` `DLV_SHIPPED`',
  '`POST /api/admin/shipments/{id}/dispatch`', 'DC-50 A, DC-121 A, DC-231 A, IM-259 A', '알림 발송 6'),
 ('2-10', '배송 완료',
  '1차에는 추적 이벤트가 없어 관리자가 운송장별 배송 완료 일시와 확인 근거를 넣는다. 배송 모듈이 주문 상품별 판정 값을 만들어 필요 수량을 채우면 주문 상품을 배송 완료로 바꾸고 배송 완료 안내를 넣는다.',
  '`DLV_SHIPMENT_WAYBILL` `DELIVERED`, `DLV_SHIPMENT`, `ORD_ORDER_ITEM` `DELIVERED`·`ORD_ORDER_ITEM_STATUS_HIST`(판정 근거 8칸), `SYS_NOTIFICATION_SEND` `DLV_DELIVERED`',
  '`POST /api/admin/waybills/{id}/delivery`', 'DC-70 A, OC-270~OC-272, IM-101~IM-113, IM-260 A', '운송장 1, 11-12 13:40'),
 ('2-11', '구매 확정',
  '고객이 직접 확정하거나, 배송 완료 + 7일이 지나면 자동 확정 배치가 주문 1개 = 트랜잭션 1개로 확정한다. 주문 상품이 모두 끝나면 주문이 완료가 되고 보존 기산일(거래 종료일)이 채워진다.',
  '`ORD_ORDER_ITEM` `PURCHASE_CONFIRMED`, `ORD_ORDER_ITEM_STATUS_HIST`(`CUSTOMER_ACTION` 또는 `AUTO_CONFIRMATION`), `ORD_ORDER` `COMPLETED`',
  '`POST /api/members/orders/{orderNo}/items/{orderItemNo}/purchase-confirmation`, 작업 `ORD_AUTO_PURCHASE_CONFIRM`', 'OC-301 A, OC-309 A, IM-110~IM-112', '주문 상품 1, 11-18'),
]))

S.append(('3. 예외 흐름', '1차의 클레임은 고객이 신청하는 반품뿐이고 교환은 2차다. 취소와 결품은 클레임 없이 아래 경로로 처리한다. 환불은 모두 환불 요청 행을 만들고 환불 처리기가 PG 취소를 보낸다.', [
 ('3-1', '결제 만료',
  '결제 기한(30분)이 지나면 만료 배치가 주문 행을 잠가 다시 확인하고 주문·주문 상품을 결제 만료로 바꾸고 재고 예약을 푼다. 승인 직전 기한 경과도 같은 처리. 만료 30일 뒤 삭제한다.',
  '`ORD_ORDER`·`ORD_ORDER_ITEM` `PAYMENT_EXPIRED`, `ORD_ORDER_ITEM_STATUS_HIST`(`PAYMENT_TIMEOUT`, 배치 실행 ID), `INV_STOCK` 예약 −, `INV_STOCK_COMMITMENT_EVENT`(`RELEASE`), 30일 뒤 행 삭제·`SYS_RETIRED_KEY`',
  '작업 `ORD_PAYMENT_EXPIRY`(5분마다), `ORD_EXPIRED_ORDER_PURGE`(매일)', 'OC-70 A, OC-258 A, CM-42 A, IM-71 B, BT-66 A', '주문 4 `20261120-B5N7WE`'),
 ('3-2', '결과 불명 승인',
  'PG 응답이 오지 않으면 결과 불명으로 두고 조회 배치가 PG에 물어 반영한다. 웹훅이 먼저 오면 웹훅 처리가 반영한다. 만료·실패 뒤 승인이 오거나 금액이 다르면 이상 승인으로 자동 취소 환불 요청과 안내를 넣는다.',
  '`PAY_PAYMENT` 결과 불명 → 승인·실패, `PAY_PG_WEBHOOK_INBOX`, `PAY_REFUND_REQUEST`(이상 승인), `SYS_NOTIFICATION_SEND` `PAY_ABNORMAL_APPROVAL_CANCELED`',
  '작업 `PAY_APPROVAL_INQUIRY`·`PAY_WEBHOOK_PROCESS`, `POST /api/pg/webhooks/{pgCd}`', '결제 3-6 A, IM-71~IM-79, IM-92 A, IM-261 A', '웹훅 수신 3·4'),
 ('3-3', '출고 전 취소 (고객)',
  '끝나지 않은 출고 요청이 모두 창고 작업 지시 전(출고 대기·재고 입고 대기, 보류 중이어도)이면 고객이 주문 전체를 취소한다. 재고 확보(창고 이동 입고 대기 포함)를 풀고 환불 요청을 만든다. 환급 기산일은 취소 일자.',
  '`ORD_ORDER` `ALL_CANCELED`, `ORD_ORDER_ITEM` `CANCELED`(`CUSTOMER_ACTION`), `DLV_SHIPMENT_REQUEST` 취소(`ORDER_CANCELED`), `INV_STOCK_COMMITMENT_EVENT` 키 `DLV_REQ:`, `PAY_REFUND_REQUEST`(`CUSTOMER_WITHDRAWAL_REFUND`, 키 `CANCEL:{주문 ID}:{결제 ID}`)',
  '`POST /api/members/orders/{orderNo}/cancel`', 'OC-370 A, OC-375 A, PYC-218 A, PYC-219 B, IC-538 A, IM-386~IM-389', '주문 6, 환불 요청 4'),
 ('3-4', '반품 신청과 확인',
  '배송 완료 7일 안에 고객이 주문 상세에서 상품과 사유를 골라 신청하면 바로 승인되고, 고객이 창고로 직접 보낸다. 도착 확인 전에는 고객이 철회할 수 있고, 관리자가 대신 신청할 수도 있다. 창고에서 받아 수량과 정상·불량을 넣으면 클레임 완료, 주문 상품 반품, 재고 원장, 환불 요청이 한 트랜잭션이다. 처음 배송비는 돌려주지 않고, 무료배송 기준이 깨지면 면제받은 배송비를 한 번 뺀다.',
  '`CLM_CLAIM`(`RETURN`, `APPROVED` → `COMPLETED` 또는 `WITHDRAWN`)·`CLM_CLAIM_ITEM`, `ORD_ORDER_ITEM` `RETURNED`·반품 수량, `INV_STOCK_LEDGER` `CONSUMER_WITHDRAWAL_RETURN`, `PAY_REFUND_REQUEST`(키 `WITHDRAW:{주문 상품 ID}:{순번}`, 기산일 = 창고 도착 일자)',
  '`POST /api/members/orders/{orderNo}/returns`, `/api/members/orders/{orderNo}/returns/{claimNo}/withdraw`, `POST /api/admin/orders/{orderNo}/return-requests`, `GET /api/admin/returns`, `POST /api/admin/order-items/{id}/withdrawal-returns`',
  'CL-107~CL-116, OC-371~OC-373, IC-544 A, PYC-219 B, IM-390~IM-392, IM-958 A', '클레임 1, 주문 7 상품 8, 환불 요청 5'),
 ('3-5', '결품',
  '피킹에서 모자라면 관리자가 결품 통지 번호로 결품을 등록한다. 한 트랜잭션에서 출고 요청 상품 결품 수량, 재고 확보 해제와 실사 조정 원장·현장 발견 예외, 주문 상품 취소 수량·공급 곤란 사유, 공급 곤란 통지, 환불 요청. 창고 이동 검수 양품 부족도 같은 처리(키 `INSPECT_SHORT:`).',
  '`DLV_SHIPMENT_REQUEST_ITEM` 결품 수량, `INV_STOCK_COMMITMENT_EVENT`(`OUT_OF_STOCK`), `INV_STOCK_LEDGER` 실사 조정 `PICK_SHORTAGE`, `INV_STOCK_EXCEPTION`, `ORD_ORDER_ITEM_DETAIL` 취소 수량, `SYS_NOTIFICATION_SEND` `ORD_SUPPLY_DIFFICULTY`, `PAY_REFUND_REQUEST`(`OUT_OF_STOCK_REFUND`)',
  '`POST /api/admin/shipment-request-items/{id}/pick-shortage`, 창고 이동 도착 검수', 'OC-322 A, IC-476 A, IC-518 B, IM-81~IM-97', '주문 5, 환불 요청 3, 알림 발송 3·4'),
 ('3-6', '환불 처리',
  '환불 요청이 커밋되면 처리기가 선점해 취소 행을 요청 상태로 커밋한 뒤 PG 취소를 보낸다. 완료면 취소 누계와 환불 요청 완료, 환불 완료 안내. 결과 불명·실패는 조회·재시도 배치가 같은 취소번호로 다시 본다. PG에 거래가 없다는 답이나 우리 쪽 반영 오류가 되풀이되면 한도에서 예외 처리함으로 올리고, 관리자가 다시 보내거나 확정한다.',
  '`PAY_REFUND_REQUEST` 완료, `PAY_PAYMENT_REFUND`·`PAY_PAYMENT_REFUND_DETAIL`, `PAY_PAYMENT` 취소 누계, `SYS_NOTIFICATION_SEND` `PAY_REFUND_COMPLETED`',
  '작업 `PAY_REFUND_PROCESS`, `PAY_CANCEL_INQUIRY`(1분마다)', 'PYC-123 A, PYC-172 A, NT-60 A, IM-89~IM-93, IM-407 A', '결제 취소 3'),
 ('3-7', '주문 보류·배송지 변경',
  '관리자가 주문 보류를 걸면 출고 전 출고 요청을 모두 주문 보류 사유로 보류해 작업 지시를 막는다. 배송지는 창고 작업 지시 전까지만 관리자가 바꾸고, 바꾸기 전 값과 보류·해제는 1차 주문 처리 기록에 남긴다.',
  '`ORD_ORDER` 보류 칸, `DLV_SHIPMENT_REQUEST` 보류(`ORDER_HOLD`)·`DLV_SHIPMENT_STATUS_HIST`, `ORD_ORDER_DETAIL` 배송지, `ORD_ORDER_RECORD`',
  '`POST /api/admin/orders/{orderNo}/hold`, `/api/admin/orders/{orderNo}/hold/release`, `PUT /api/admin/orders/{orderNo}/delivery-address`', 'AD-50 A, OC-374 A, OC-376~OC-378, IM-400~IM-406', '처리 기록 1~3'),
 ('3-8', '미수령·출고 누락 재발송',
  '배송 완료 뒤 고객이 받지 못한 수량을 관리자가 운송장별로 확정하면 배송 완료를 다시 판정하고, 출고 누락이면 재발송 출고 요청을 만들어 출고 센터에서 바로 할당한다.',
  '`DLV_SHIPMENT_WAYBILL_ITEM` 확정 미수령, `ORD_ORDER_ITEM_STATUS_HIST`(재확정 근거), `DLV_SHIPMENT_REQUEST`(`MISSING_ITEM_RESHIPMENT`), `INV_STOCK_LEDGER` `RESHIP_SHIPMENT`',
  '`POST /api/admin/waybills/{id}/shortage-confirmation`, `/api/admin/waybills/{id}/missing-reshipments`', 'DC-152 A, OC-312~OC-315, IM-126~IM-138', ''),
 ('3-9', '출고 확정 무효·출고 일시 정정',
  '출발로 확정했지만 실제로 떠나지 않은 박스를 되돌린다. 택배사 조회에서 집화 전임을 사람이 확인한 뒤, 송장을 취소하고 재고를 정상으로 되돌려 같은 주문에 다시 할당한다. 박스가 하나도 남지 않으면 출고를 무효로 닫고, 남으면 출고는 그대로다. 출고 안내를 이미 받은 고객에게는 출고 취소 안내를 보낸다. 다음 집화에 그대로 떠났으면 무효가 아니라 출고 일시만 고친다.',
  '`DLV_SHIPMENT` `DISPATCH_VOIDED`, `DLV_SHIPMENT_WAYBILL` `WAYBILL_CANCELED`, `INV_STOCK_LEDGER` 정정 행 `REVERSAL:`, `INV_STOCK_COMMITMENT_EVENT` `SHIPMENT_REVERSAL`, 주문 상품 `SHIPMENT_REQUESTED`, 일시만 바뀌면 `ORD_ORDER_RECORD` `FULFILLMENT_TIME_CORRECTION`',
  '`POST /api/admin/shipments/{id}/dispatch-void`, `/api/admin/shipments/{id}/shipped-at-correction`',
  'DC-119 A, DC-185 A, IC-244 A, IC-286 A, OC-383 A, NT-65 A, IM-821~IM-828', '테스트 데이터에는 없음'),
 ('3-10', '로그인 없이 주문 조회',
  '주문번호, 배송지 우편번호, 이메일이 모두 맞으면 주문 상태와 배송 상황만 보여 준다. 하나라도 틀리면 까닭을 알리지 않고 같은 404로 답한다. 접속 주소와 주문번호마다 30분에 10번까지다.',
  '없음 (조회만, 횟수는 서버 메모리)', '`POST /api/orders/lookup`', 'IM-954', ''),
]))

S.append(('4. 매일 도는 작업', '1차 배치 작업 50개 가운데 흐름 밖에서 데이터를 지키는 작업. 위반이나 실패는 고치지 않고 배치 감시 알림으로 담당 관리자에게 알린다.', [
 ('4-1', '매일 검증',
  '도메인마다 테이블 사이 조건(앱 검사로만 지키는 규칙)을 다시 대조하고, 결제 위반은 예외 수동 처리로 표시한다.',
  '읽기 위주, 결제 `PAY_PAYMENT_PROCESSING` 예외 표시',
  '작업 `PRD_DAILY_CHECK`, `ORD_DAILY_CHECK`, `PAY_DAILY_CHECK`, `DLV_DAILY_CHECK`, `SYS_DAILY_CHECK`, `SYS_CODE_DAILY_CHECK`', 'OC-131 A, PYC-89 A, IM-248~IM-257', '배치 실행 3·6~9'),
 ('4-2', '재고 대사',
  '예약·할당, 입고 예정 확보, 창고 이동을 장부와 확보 행으로 맞추고, 다르면 재고 예외를 남긴다. 관리자가 실사 조정·정정 해제로 닫는다.',
  '`INV_RECONCILIATION_RUN`, `INV_STOCK_EXCEPTION`',
  '작업 `INV_RECON`(01:00)', 'IC-50 A, IC-337 A, BT-59 A, IM-293~IM-312', '대사 실행 1~4'),
 ('4-3', '감시',
  '결과 불명·웹훅 미처리·환불 재시도 밀림과 기타 실패 비율, 배치 연속 실패·빠진 실행·멈춘 실행을 보고 관리자 알림을 넣는다. 공급 기한이 지났거나 다가온 미출고 주문도 매일 알린다.',
  '`SYS_NOTIFICATION_SEND` `PAY_MONITOR_ALERT`·`SYS_BATCH_MONITOR_ALERT`, `SYS_BATCH_JOB` 마지막 알림',
  '작업 `PAY_MONITOR`, `BATCH_MONITOR`(5분마다), `ORD_SUPPLY_DEADLINE_MONITOR`(매일)', 'PYC-217 A, BT-16 A, IM-253~IM-256', '알림 발송 9'),
 ('4-4', '통계 집계',
  '전날과 최근 7일의 일 매출·일 회원 통계와 상품 판매 일 집계를 다시 계산해 넣는다.',
  '`SYS_STAT_DAILY_SALES`, `SYS_STAT_DAILY_MEMBER`, `PRD_SKU_SALES_DAILY_STAT`',
  '작업 `SYS_STAT_DAILY_AGGREGATE`, `PRD_SALES_AGGREGATE`', 'ST-8 A, PC-334~PC-338, IM-212~IM-224', '배치 실행 16'),
 ('4-5', '보존과 파기',
  '회원 탈퇴 확정과 회원 개인정보 파기, 결제 만료 주문 삭제, 주문·결제·출고 개인정보 파기(주문 1건 = 트랜잭션 1개, 같은 날), 주문 10년 삭제, 알림·관리자·시스템·재고 보관 정리, 상품 표시 내용 이력과 삭제한 사진 정리, 월 파티션 관리. 파기 작업은 실패 한 번에 바로 알린다.',
  '`MBR_MEMBER` 비식별화, `ORD_ORDER_DETAIL`·`PAY_PAYMENT`·`DLV_SHIPMENT` 개인정보 NULL·파기 일시, `SYS_PII_ARCHIVE`, `SYS_RETIRED_KEY`',
  '작업 `MBR_WITHDRAWAL_BATCH`, `MBR_PII_PURGE`, `ORD_EXPIRED_ORDER_PURGE`, `ORD_PII_PURGE`, `ORD_TEN_YEAR_PURGE`, `SYS_RETENTION_PURGE`, `INV_RETENTION_PURGE`, `PRD_RETENTION_PURGE`, `PARTITION_MAINTENANCE`', 'BT-25 A, BT-27 A, BT-66 A, BT-67 A, BT-76 A, BT-77 A, C-297 A', '주문 1의 파기 예정일 2031-11-20'),
]))

FOUND = [
 ('배치 BT-66 A', '결제 만료 주문 30일 삭제를 하는 1차 작업이 없었다 → 새 1차 작업 `ORD_EXPIRED_ORDER_PURGE`(매일 03:45).'),
 ('배치 BT-67 A', '주문·결제·출고 개인정보 파기와 탈퇴 회원 주문 분리 보관을 하는 1차 작업이 없었다 → 새 1차 작업 `ORD_PII_PURGE`(매일 03:50, 주문 1건 = 트랜잭션 1개).'),
 ('배치 BT-68 A', '재고 등급 월 산정 `INV_GRADE`는 재고 정책명세에서 2차인데 1차 작업 목록에 남아 있었다 → 2차. 이때 1차 작업은 43개(지금은 재고 등급 기준 적용 BT-71, 수동 등급 만료 BT-75, 재고·상품 보관 정리 BT-76·BT-77, 회원 보관 정리 BT-78, 재판매 보류 알림 BT-79, 소셜 연결 폐기 재시도가 더해져 50개).'),
 ('구현 IM-715 A', '통합 테스트로 이 흐름을 따라가다 찾음: 판매 시작 시각에 판매 중으로 바꾸는 코드가 없어 새로 등록한 상품을 살 수 없었다 → 공개 시작 작업 `PRD_DISPLAY_START`가 이어서 처리.'),
 ('구현 IM-713 A', '통합 테스트의 매일 검증에서 찾음: 공통코드 시드가 로그 테이블 2개의 대상 칸을 상태 이력 대상 목록에 잘못 이어 거짓 위반이 나던 것 → 시드에서 뺌.'),
]

CSS = '''@page { size: A4 landscape; margin: 10mm; }
body { font-family: AppleGothic, sans-serif; font-size: 8.4pt; color: #222; margin: 0; }
h1 { font-size: 15pt; font-weight: normal; margin: 0 0 3px; } h2 { font-size: 11.5pt; font-weight: normal; margin: 12px 0 3px; border-left: 4px solid #2c5d8f; padding-left: 6px; }
.meta { color: #666; font-size: 7.6pt; margin-bottom: 6px; } p { margin: 3px 0; line-height: 1.45; } .sec { color: #444; margin: 0 0 4px; }
table { border-collapse: collapse; width: 100%; table-layout: fixed; } th, td { border: 1px solid #bbb; padding: 3px 4px; vertical-align: top; line-height: 1.4; overflow-wrap: anywhere; }
th { background: #eef2f6; font-weight: normal; text-align: left; } tr { break-inside: avoid; }
code { font-family: Monaco, monospace; font-size: 7.1pt; background: #f4f4f4; padding: 0 1px; }
.box { border: 1px solid #c9d6e3; background: #f7fafc; padding: 5px 7px; margin: 6px 0; }'''


def il(s):
    s = html.escape(s)
    return re.sub(r'`([^`]+)`', r'<code>\1</code>', s)


def build():
    out = [f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>1차 통합 시나리오</title><style>{CSS}</style></head><body>',
           '<h1>1차 통합 시나리오 (업무 흐름 × 테이블 × 결정)</h1>', f'<div class="meta">{il(META)}</div>']
    out += [f'<p>{il(p)}</p>' for p in INTRO]
    col = '<colgroup><col style="width:3.5%"><col style="width:8%"><col style="width:26%"><col style="width:24%"><col style="width:17%"><col style="width:10.5%"><col style="width:7%"><col style="width:4%"></colgroup>'
    for title, desc, rows in S:
        out.append(f'<h2>{il(title)}</h2><p class="sec">{il(desc)}</p><table>{col}'
                   '<tr><th>No</th><th>단계</th><th>무엇이 일어나나</th><th>바뀌는 행</th><th>진입점</th><th>근거</th><th>예 (테스트 데이터)</th><th>테스트</th></tr>')
        for r in rows:
            out.append('<tr>' + ''.join(f'<td>{il(x)}</td>' for x in r) + f'<td>{"○" if r[0] in TESTED else "기능별"}</td></tr>')
        out.append('</table>')
    out.append('<h2>5. 이 문서를 쓰며 정한 것</h2><div class="box">')
    out += [f'<p><b>{il(a)}</b> {il(b)}</p>' for a, b in FOUND]
    out.append('</div></body></html>')
    return '\n'.join(out)


def check(doc):
    """`코드` 안의 대문자 이름과 API 경로가 설계 원본·백엔드에 있는지 대조한다."""
    src = ''
    for pat in ('tools/pdfgen/*/data.py', 'tools/pdfgen/cols/*.py', 'tools/pdfgen/policy/*_content.py', 'tools/pdfgen/policy/content.py',
                'tools/pdfgen/cmm/cmm.py', 'tools/pdfgen/wms/core.py', 'tools/pdfgen/testdata/rows.py'):
        for f in glob.glob(os.path.join(ROOT, pat)):
            src += open(f, encoding='utf-8', errors='ignore').read()
    java = ''
    for f in glob.glob(os.path.join(ROOT, 'backend/src/main/java/**/*.java'), recursive=True):
        java += open(f, encoding='utf-8', errors='ignore').read()
    maps = {}
    for f in glob.glob(os.path.join(ROOT, 'backend/src/main/java/**/*Controller.java'), recursive=True):
        t = open(f, encoding='utf-8').read()
        base = (re.findall(r'@RequestMapping\("([^"]*)"\)', t) or [''])[0]
        for m, p in re.findall(r'@(Get|Post|Put|Patch|Delete)Mapping(?:\((?:value = )?"([^"]*)")?', t):
            maps.setdefault(base + (p or ''), set()).add(m.upper())
    bad = []
    for c in set(re.findall(r'`([^`]+)`', doc)):
        m = re.match(r'(GET|POST|PUT|PATCH|DELETE)?\s*(/api/\S+)$', c)
        if m:
            if m.group(2) not in maps: bad.append(('API', c))
            continue
        for tok in re.findall(r'[A-Z][A-Z0-9_]{2,}', c):
            if tok not in src and tok not in java: bad.append(('이름', tok))
    for c in re.findall(r'`(/api/[^`]+)`|`(?:GET|POST|PUT) (/api/[^`]+)`', doc):
        pass
    assert not bad, sorted(set(bad))


if __name__ == '__main__':
    doc = build()
    assert TESTED <= {r[0] for _, _, rows in S for r in rows}
    raw = ''.join(''.join(map(str, r)) for _, _, rows in S for r in rows) + ''.join(b for _, b in FOUND)
    check(raw)
    open(sys.argv[1], 'w', encoding='utf-8').write(doc)
    print('ok', sum(len(r) for _, _, r in S), 'steps')
