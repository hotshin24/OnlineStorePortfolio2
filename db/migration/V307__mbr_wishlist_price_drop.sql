-- V307__mbr_wishlist_price_drop.sql: 3차 테이블 0개, 앞 테이블 1개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 회원 C-406 조건부 A (사용자 승인 2026-12-25 11:57)

SET NAMES utf8mb4;

ALTER TABLE MBR_WISHLIST_ITEM
  ADD COLUMN PRICE_DROP_NOTIFICATION_YN CHAR(1) NOT NULL DEFAULT 'N' COMMENT '이 상품 가격 인하 알림 수신 여부 | Price Drop Notification Flag for This Item | 이 상품의 값이 내리면 받겠다고 회원이 켠 것만 Y. 회원 설정의 찜 가격 인하 알림과 광고 수신 동의가 함께 있어야 보낸다. 철회하면 N이고 아직 보내지 않은 알림을 함께 거둔다 (C-406 조건부 A).' AFTER WISHLISTED_PRICE_HIST_ID,
  ADD COLUMN PRICE_DROP_NOTIFIED_AT DATETIME(6) NULL COMMENT '가격 인하 알림 최근 발송 일시 | Price Drop Last Notified At | 알림 결과를 반영할 때 적는다. 도달 결과가 없으면 업체가 접수한 때다 (C-265 A, 알림 NT-19 A). 보내기 전의 중복은 알림의 키(찜 번호와 판매가)가 막는다.' AFTER PRICE_DROP_NOTIFICATION_YN,
  ADD COLUMN PRICE_DROP_NOTIFIED_PRICE_AMT DECIMAL(15,0) NULL COMMENT '가격 인하 알림에 보여 준 판매가 (원화) | Sale Price Shown in Last Price Drop Notification (KRW) | 마지막으로 보낸 알림에 적은 판매가. 위의 때와 함께 적는다. 다음 알림은 이 값보다 더 내렸을 때만 만든다. 그래서 값이 올랐다가 같은 값으로 돌아와도 다시 보내지 않는다 (C-214 A). 끄고 다시 켜도 지우지 않는다.' AFTER PRICE_DROP_NOTIFIED_AT,
  ADD CONSTRAINT CK_MBR_WISHLIST_ITEM_PRICE_DROP_NOTIFICATION_YN CHECK (PRICE_DROP_NOTIFICATION_YN IN ('Y', 'N')),
  ADD CONSTRAINT CK_MBR_WISHLIST_ITEM_PRICE_DROP_NOTIFIED CHECK ((PRICE_DROP_NOTIFIED_AT IS NULL) = (PRICE_DROP_NOTIFIED_PRICE_AMT IS NULL)),
  COMMENT='회원 위시리스트 상품 (스타일 × 컬러) | Member Wishlist Item (Style by Color) | 회원이 찜한 상품. 단위는 스타일 × 컬러이고 회원당 한 번 (23-2 B, C-212 A). 관심 사이즈와 찜할 때 가격을 함께 둔다. 예: 회원 1이 코트 크림을 찜하고 관심 사이즈 M을 고름. 희망가, 알림 누름, 찜 이후 행동, 구매 예측 칸 18개는 만들지 않았다. 분석 도구를 열 때 더한다 (C-210 A, C-214 A).';
