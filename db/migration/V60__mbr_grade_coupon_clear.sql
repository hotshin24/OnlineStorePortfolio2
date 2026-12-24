-- 회원 등급이 가리키던 없는 쿠폰 번호를 비운다 (사용자 승인 2026-12-25, 승인대기 쿠폰-2 A). 손으로 쓴 파일
-- 까닭: 1차 기본 데이터(V13)의 등급 5행이 아직 만들지 않은 생일 쿠폰 정책과 등급 쿠폰팩의 번호를 갖고 있다. V61~V63에서 쿠폰 테이블과 FK가 생기면 없는 번호는 허용되지 않는다.
-- V13은 고치지 않는다. 1차 서버 코드는 이 두 칸을 읽지 않아 1차 동작은 그대로다. 쿠폰을 만든 뒤 관리자가 등급에 연결한다.
-- 비우기 전 값 (등급 5행 가운데 쿠폰팩 5행, 생일 쿠폰 4행):
--   1 WELCOME  쿠폰팩 21, 생일 쿠폰 없음
--   2 SILVER   쿠폰팩 22, 생일 쿠폰 정책 11
--   3 GOLD     쿠폰팩 23, 생일 쿠폰 정책 11
--   4 PLATINUM 쿠폰팩 24, 생일 쿠폰 정책 11
--   5 BLACK    쿠폰팩 25, 생일 쿠폰 정책 11
-- 위 값인 행만 고친다. 다른 번호를 넣어 둔 등급이 있으면 여기서 지우지 않고, V63의 FK가 오류로 알린다.
UPDATE MBR_GRADE
   SET GRADE_COUPON_PACK_ID = IF(GRADE_COUPON_PACK_ID BETWEEN 21 AND 25, NULL, GRADE_COUPON_PACK_ID),
       BIRTHDAY_COUPON_DISCOUNT_POLICY_ID = IF(BIRTHDAY_COUPON_DISCOUNT_POLICY_ID = 11, NULL, BIRTHDAY_COUPON_DISCOUNT_POLICY_ID),
       UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY', UPDATED_AT = NOW(6)
 WHERE GRADE_COUPON_PACK_ID BETWEEN 21 AND 25 OR BIRTHDAY_COUPON_DISCOUNT_POLICY_ID = 11;
