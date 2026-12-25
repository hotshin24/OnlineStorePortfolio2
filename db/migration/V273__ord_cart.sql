-- V273__ord_cart.sql: 3차 테이블 1개
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: OC-15 B~OC-56 B, OC-251 A, OC-343 A, OC-352 A, OC-389 A (2026-12-25 11:11 승인)

SET NAMES utf8mb4;

CREATE TABLE ORD_CART (
  CART_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '장바구니 상품 고유 식별 번호 | Shopping Cart Item Unique Identifier',
  MEMBER_ID BIGINT NULL COMMENT '장바구니 소유 회원 식별 번호 | Cart Owner Member Identifier | 회원 장바구니면 채운다. 비회원 키 해시와 둘 중 정확히 하나 (선행 14).',
  GUEST_CART_KEY_HASH BINARY(32) NULL COMMENT '비회원 장바구니 키 해시 | Guest Cart Key Hash | 비회원 브라우저·앱에 발급한 무작위 키(UUID)의 SHA-256 해시. 원문은 저장하지 않는다 (선행 5 토큰 규칙, OC-15 B). 키가 충분히 무작위라 HMAC 키는 쓰지 않는다. 로그인하면 회원 행으로 옮기고 지운다 (2-2 A). 비회원 장바구니 주문이면 같은 값을 ORD_ORDER_SUPPLEMENT.GUEST_CART_KEY_HASH에 복사한다 (OC-31 B).',
  SKU_ID BIGINT NOT NULL COMMENT '담은 상품 SKU 식별 번호 | Cart SKU Identifier | 옵션을 바꾸면 UPDATE하고, 바꾼 SKU가 이미 있으면 그 행에 수량을 더한 뒤 원래 행을 지운다 (2-7 A).',
  ITEM_QTY INT NOT NULL DEFAULT 1 COMMENT '담은 수량 | Cart Item Quantity | 같은 SKU를 다시 담으면 더한다 (2-1 A). 1회 주문 한도는 주문 때 다시 검사 (8-1).',
  ADDED_SALE_PRICE_AMT DECIMAL(15,0) NOT NULL DEFAULT 0 COMMENT '담을 때 판매가 (안내용) | Sale Price When Added (For Notice) | 컬러 판매가 + SKU 추가 금액. 판매가 인하 안내용이고 주문 가격이 아니다. 옵션을 바꾸면 새 SKU의 현재 가격으로, 같은 SKU를 다시 담으면 그때 가격으로 바꾼다 (2-3 B, 2-7 A, OC-41 B).',
  ADDED_DISPLAY_PRICE_AMT DECIMAL(15,0) NOT NULL DEFAULT 0 COMMENT '담을 때 표시 가격 (즉시 할인 반영, 안내용) | Display Price When Added (For Notice) | 담을 때 판매가에서 모든 고객에게 같은 즉시 할인 프로모션(타임특가 등)을 뺀 가격. 쿠폰·등급·임직원 할인과 적립금은 넣지 않는다. "담았을 때보다 n% 할인" 안내와 가격 인하 알림의 기준이다. 판매가와 바꾸는 시점이 같다 (OC-37 B, OC-41 B).',
  ADDED_THUMBNAIL_URL VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '담을 때 썸네일 경로 | Thumbnail Path When Added | 담는 SKU 컬러의 썸네일(PRD_STYLE_MEDIA 유형 THUMBNAIL, 컬러 행이 없으면 공통 행) 저장소 상대 경로. 썸네일이 없으면 NULL. 옵션을 바꾸거나 같은 SKU를 다시 담으면 그때 썸네일로 바꾼다. 상품명·옵션명은 저장하지 않고 열 때 읽는다. 상품 쪽 파일 원본 보관(6개월, 상품 결정 44 B)보다 장바구니 보관 기간이 길면 파일이 먼저 지워질 수 있고, 그때는 화면에 "이미지 없음"으로 보인다 (OC-47 B).',
  ADDED_SHIPMENT_EXPECTED_DT DATE NULL COMMENT '담을 때 출고 예정 시작 일자 | Shipment Expected Start Date When Added | 예약판매 상품이면 담을 때 상품의 SHIPMENT_EXPECTED_START_DT를 복사한다. 예약판매가 아니면 NULL. 옵션을 바꾸거나 같은 SKU를 다시 담으면 그때 값으로 바꾼다. 열 때 현재 예정일이 이 값보다 늦으면 "발송 예정일이 늦어졌어요"라고 화면에 안내한다 (알림 발송 없음). 법정 공급 시기 고지는 주문 때 한다 (3-9 A, 8-4 A, OC-55 B).',
  ADDED_SHIPMENT_EXPECTED_END_DT DATE NULL COMMENT '담을 때 출고 예정 마지막 일자 | Shipment Expected End Date When Added | "12월 2주 차부터 순차 출고" 같은 범위의 마지막 일자. 상품의 SHIPMENT_EXPECTED_END_DT를 복사하고, 마지막 일자만 늦어져도 안내한다. NULL이면 하루 (상품 PC-44 A, OC-56 B).',
  ADDED_SOURCE_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'DIRECT' COMMENT '담은 경로 유형 코드 | Added Source Type Code | 어디에서 담았는지. 기획전별 매출과 크리에이터·제휴 수수료 정산처럼 돈이 걸린 계산에 쓴다. 검색·추천 같은 나머지 경로는 DIRECT로 두고 외부 분석 도구가 맡는다 (선행 12, OC-34 B, OC-35 A). 같은 SKU를 다른 경로로 다시 담으면 유형과 대상 FK를 마지막 경로로 바꾼다 (OC-44). 주문하면 주문 상품에 복사한다.',
  EXHIBITION_ID BIGINT NULL COMMENT '담은 기획전 식별 번호 | Added Exhibition Identifier | 유형이 EXHIBITION일 때만 채운다. 기획전 PRM_EXHIBITION을 가리키는 FK다(전시 PM-87 A, OC-352 A). 기획전을 지우는 배치가 먼저 이 칸을 비우고 담은 경로를 DIRECT로 바꾼다 (OC-36 B, OC-345 A).',
  DISPLAY_CONTENT_ID BIGINT NULL COMMENT '담은 전시 콘텐츠 식별 번호 | Added Display Content Identifier | 유형이 CONTENT(스냅·코디 콘텐츠)일 때만 채운다. 전시 콘텐츠 PRM_DISPLAY_CONTENT를 가리키는 FK다(전시 PM-87 A, OC-352 A). 콘텐츠를 지우는 배치가 먼저 이 칸을 비우고 담은 경로를 DIRECT로 바꾼다 (OC-36 B).',
  AFFILIATE_ID BIGINT NULL COMMENT '담은 크리에이터·제휴처 식별 번호 | Added Affiliate Identifier | 유형이 AFFILIATE일 때만 채운다. 정산의 제휴처 마스터 SCM_SETTLEMENT_AFFILIATE(4차)를 가리키는 FK다(제약은 4차, 차수-8 A). 제휴처는 계약이 끝나도 논리 삭제로 행이 남고 개인정보만 지우므로 이 칸을 비우지 않는다 (정산 WC-38 A·WC-56 A, OC-360 A, OC-36 B)',
  SELECTED_MEMBER_COUPON_ID BIGINT NULL COMMENT '장바구니에서 고른 회원 쿠폰 식별 번호 | Selected Member Coupon Identifier | 상품 행에서 "쿠폰 사용"으로 고른 쿠폰. 고른 것을 기억할 뿐 확보가 아니고, 확보는 결제 대기 주문을 만들 때 한다 (1-4 A). 한 쿠폰을 두 행에 쓰지 못하게 단일 컬럼 UK를 건다 (NULL은 비교하지 않음). 비회원 행은 NULL. 쿠폰이 만료되거나 다른 주문에 쓰이거나 옵션을 바꾸면 NULL로 돌리고, 주문서에서 다시 검사한다 (OC-38 B). 장바구니는 열 때 쓸 수 없는 쿠폰을 정리하고(프로모션 PM-15 B), 쿠폰을 지우기 전에 이 칸을 먼저 비운다 (OC-343 A).',
  LAST_CART_ACTIVITY_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '마지막으로 담거나 바꾼 일시 | Last Cart Activity At | 보관 기간 계산 기준. 이 일시부터 회원 90일, 비회원 30일(정책값 ORDER_POLICY.CART_MEMBER_RETENTION·ORDER_POLICY.CART_GUEST_RETENTION, OC-123)이 지나면 정리 배치가 지운다. 열어 보기만 한 것은 넣지 않는다 (2-4 A).',
  PRICE_DROP_NOTIFIED_AT DATETIME(6) NULL COMMENT '가격 인하 알림 발송 일시 | Price Drop Notified At | "담은 상품이 할인 중이에요" 알림을 보낸 시각. 광고성 정보 수신 동의(MBR_CONSENT, 정보통신망법 50조)가 있는 회원에게만 보낸다. 비회원 행은 보내지 않는다. 발송 기록 자체는 알림 도메인에 남는다 (OC-32 B).',
  PRICE_DROP_NOTIFIED_PRICE_AMT DECIMAL(15,0) NULL COMMENT '가격 인하 알림 기준 표시 가격 | Price Drop Notified Display Price | 알림을 보낼 때의 현재 표시 가격(즉시 할인 반영). 다음 알림은 현재 표시 가격이 이 값보다 낮을 때만 보낸다. 처음 알림은 ADDED_DISPLAY_PRICE_AMT보다 낮을 때 보낸다. 옵션을 바꾸거나 같은 SKU를 다시 담으면 두 컬럼을 NULL로 돌린다 (OC-32 B, OC-37 B, OC-41 B).',
  RESTOCK_REQUESTED_YN CHAR(1) NOT NULL DEFAULT 'N' COMMENT '재입고 알림 신청 여부 | Restock Notification Requested Flag | 품절 행의 "재입고 알림 신청" 버튼 표시용. 원본은 회원 도메인 MBR_PRODUCT_NOTIFICATION_REQUEST이고 이 값은 사본이다. 장바구니나 상품 상세에서 신청하면 같은 트랜잭션에서 Y, 신청 행이 지워지면(회원 취소, 단종, 휴면 전환, 탈퇴 확정, 발송 30일 뒤, 신청 90일 뒤) 같은 처리에서 그 회원·SKU 행을 N으로 돌린다. 옵션을 바꾸면 새 SKU로 다시 계산한다. 비회원 행은 N (신청은 회원만, 비회원이 누르면 로그인 안내, OC-49 B, OC-50 A).',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별 값 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별 값 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_ORD_CART PRIMARY KEY (CART_ID),
  CONSTRAINT CK_ORD_CART_ITEM_QTY CHECK (ITEM_QTY BETWEEN 1 AND 99),
  CONSTRAINT CK_ORD_CART_ADDED_SALE_PRICE_AMT CHECK (ADDED_SALE_PRICE_AMT >= 0 AND MOD(ADDED_SALE_PRICE_AMT, 10) = 0),
  CONSTRAINT CK_ORD_CART_ADDED_DISPLAY_PRICE_AMT CHECK (ADDED_DISPLAY_PRICE_AMT >= 0 AND ADDED_DISPLAY_PRICE_AMT <= ADDED_SALE_PRICE_AMT),
  CONSTRAINT CK_ORD_CART_ADDED_SOURCE_TYPE_CD CHECK (ADDED_SOURCE_TYPE_CD IN ('EXHIBITION', 'CONTENT', 'AFFILIATE', 'DIRECT')),
  CONSTRAINT CK_ORD_CART_PRICE_DROP_NOTIFIED_PRICE_AMT CHECK (PRICE_DROP_NOTIFIED_PRICE_AMT >= 0),
  CONSTRAINT CK_ORD_CART_RESTOCK_REQUESTED_YN CHECK (RESTOCK_REQUESTED_YN IN ('Y', 'N')),
  CONSTRAINT CK_ORD_CART_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_ORD_CART_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_ORD_CART_OWNER CHECK ((MEMBER_ID IS NULL) <> (GUEST_CART_KEY_HASH IS NULL)),
  CONSTRAINT CK_ORD_CART_PRICE_DROP_NOTIFIED CHECK ((PRICE_DROP_NOTIFIED_AT IS NULL) = (PRICE_DROP_NOTIFIED_PRICE_AMT IS NULL)),
  CONSTRAINT CK_ORD_CART_ADDED_SOURCE CHECK ((ADDED_SOURCE_TYPE_CD = 'EXHIBITION') = (EXHIBITION_ID IS NOT NULL) AND (ADDED_SOURCE_TYPE_CD = 'CONTENT') = (DISPLAY_CONTENT_ID IS NOT NULL) AND (ADDED_SOURCE_TYPE_CD = 'AFFILIATE') = (AFFILIATE_ID IS NOT NULL)),
  CONSTRAINT CK_ORD_CART_GUEST_COUPON CHECK (GUEST_CART_KEY_HASH IS NULL OR SELECTED_MEMBER_COUPON_ID IS NULL),
  CONSTRAINT CK_ORD_CART_GUEST_RESTOCK CHECK (GUEST_CART_KEY_HASH IS NULL OR RESTOCK_REQUESTED_YN = 'N'),
  CONSTRAINT CK_ORD_CART_SHIPMENT_EXPECTED CHECK (ADDED_SHIPMENT_EXPECTED_END_DT IS NULL OR (ADDED_SHIPMENT_EXPECTED_DT IS NOT NULL AND ADDED_SHIPMENT_EXPECTED_END_DT >= ADDED_SHIPMENT_EXPECTED_DT)),
  UNIQUE KEY UK_ORD_CART_SELECTED_MEMBER_COUPON_ID (SELECTED_MEMBER_COUPON_ID),
  KEY IX_ORD_CART_LAST_CART_ACTIVITY_AT (LAST_CART_ACTIVITY_AT),
  UNIQUE KEY UK_ORD_CART_MEMBER_ID_SKU_ID (MEMBER_ID, SKU_ID),
  UNIQUE KEY UK_ORD_CART_GUEST_CART_KEY_HASH_SKU_ID (GUEST_CART_KEY_HASH, SKU_ID),
  KEY IX_ORD_CART_SKU_ID (SKU_ID),
  KEY IX_ORD_CART_EXHIBITION_ID (EXHIBITION_ID),
  KEY IX_ORD_CART_DISPLAY_CONTENT_ID (DISPLAY_CONTENT_ID),
  KEY IX_ORD_CART_AFFILIATE_ID (AFFILIATE_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='장바구니 상품 (SKU 단위) | Shopping Cart Item | 회원·비회원이 담은 상품. SKU당 1행이고 수량을 가진다. 회원 소유 목록이라 물리 삭제한다.';

-- FK (자식과 부모가 이 파일에서 모두 갖춰진 것)
ALTER TABLE ORD_CART ADD CONSTRAINT FK_ORD_CART_MEMBER_ID FOREIGN KEY (MEMBER_ID) REFERENCES MBR_MEMBER (MEMBER_ID);
ALTER TABLE ORD_CART ADD CONSTRAINT FK_ORD_CART_SKU_ID FOREIGN KEY (SKU_ID) REFERENCES PRD_SKU (SKU_ID);
ALTER TABLE ORD_CART ADD CONSTRAINT FK_ORD_CART_EXHIBITION_ID FOREIGN KEY (EXHIBITION_ID) REFERENCES PRM_EXHIBITION (EXHIBITION_ID);
ALTER TABLE ORD_CART ADD CONSTRAINT FK_ORD_CART_AFFILIATE_ID FOREIGN KEY (AFFILIATE_ID) REFERENCES SCM_SETTLEMENT_AFFILIATE (AFFILIATE_ID);
ALTER TABLE ORD_CART ADD CONSTRAINT FK_ORD_CART_SELECTED_MEMBER_COUPON_ID FOREIGN KEY (SELECTED_MEMBER_COUPON_ID) REFERENCES PRM_MEMBER_COUPON (MEMBER_COUPON_ID);
