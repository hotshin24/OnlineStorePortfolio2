# API 계약: 주문의 할인과 쿠폰 (16번, 2026-12-25)

브랜치 `s16-order-discount`. 근거: PM-192 A, PM-195 A, PM-196 A, OC-391 A, 확정설계_마케팅전시 8-4와 8-6. 돈 계산이 바뀌므로 28일 전에는 main에 넣지 않는다.

## 1. 요청에 더한 칸 (모두 선택)

| API | 칸 | 뜻 |
|---|---|---|
| `POST /api/members/orders/quote` (미리 보기), `POST /api/members/orders` (주문) | `items[].memberCouponId` | 그 상품에 쓸 상품 쿠폰. 상품마다 한 장 |
| | `cartMemberCouponId` | 장바구니 쿠폰. 주문에 한 장 |
| | `deliveryFeeMemberCouponId` | 배송비 쿠폰. 주문에 한 장 |

비우면 쿠폰 없이 계산한다. 즉시 할인과 함께 구매는 고르지 않아도 서버가 건다. 요청 키(`Idempotency-Key`)가 같고 쿠폰이 다르면 다른 주문으로 보고 거절한다.

## 2. 응답에 더한 칸

| 어디 | 칸 | 뜻 |
|---|---|---|
| 미리 보기 | `promotionDiscountAmt`, `couponDiscountAmt` | 주문 전체의 즉시 할인·함께 구매 합계, 상품·장바구니 쿠폰 합계 |
| | `lines[].promotionDiscountAmt`, `promotionNm`, `productCouponDiscountAmt`, `cartCouponDiscountAmt` | 상품별 할인 |
| | `unusedCoupons` | 고른 쿠폰 가운데 쓰지 못한 것. `{"쿠폰 번호":"까닭"}`. 비어 있지 않으면 주문이 거절된다 |
| | `availableCoupons` | 이 상품들에 걸 수 있는 쿠폰, 먼저 끝나는 것부터 100장까지. `memberCouponId`, `kind`(`PRODUCT_COUPON`·`CART_COUPON`·`DELIVERY_FEE_COUPON`), `name`, `benefit`(쿠폰함과 같은 `method`·`value`·`maxAmt`), `minPurchaseAmt`, `expiresAt`, `skuIds`(이 쿠폰이 걸리는 상품). 최소 구매 금액과 예산은 거르지 않으므로 고르면 `unusedCoupons`에 까닭이 올 수 있다 |
| 주문 상세 | `promotionDiscountAmt`, `couponDiscountAmt`, `items[].itemPromotionDiscountAmt`, `promotionNm`, `itemProductCouponDiscountAmt`, `itemCartCouponDiscountAmt` | 주문 때 저장한 값 |

`deliveryFeeDiscountReasonCd`에 `COUPON`이 올 수 있다.

## 3. 쓰지 못한 까닭과 오류

| 까닭 | 뜻 |
|---|---|
| `NOT_USABLE` | 내 쿠폰이 아니거나, 예약·사용·만료·회수됐거나, 쿠폰 종류가 자리와 다르거나, 쿠폰 사용이 제한된 회원 |
| `NOT_TARGET` | 대상 상품이나 등급이 아니거나 쿠폰 제외 상품 |
| `MIN_PURCHASE` | 대상 상품의 할인 전 금액이 최소 구매 금액보다 적음 |
| `BETTER_GRADE_DISCOUNT` | 등급 할인과 함께 못 쓰는데 등급 할인이 더 큼 |
| `NO_AMOUNT` | 앞의 할인으로 깎을 금액이 남지 않음 |
| `BUDGET_EXHAUSTED` | 쿠폰 행사의 남은 예산이 모자람 |
| `ALREADY_FREE` | 이미 무료배송인 주문의 배송비 쿠폰 |

| 오류 | 상태 | 언제 |
|---|--:|---|
| `COUPON_NOT_USABLE` | 409 | 주문 때 고른 쿠폰을 하나라도 못 씀. `unusedCoupons`가 함께 온다. 미리 보기를 다시 부른다 |
| `ORDER_AMOUNT_CHANGED` | 409 | 할인이 끝나거나 첫 구매 혜택을 다른 주문이 써서 금액이 달라짐 |
| `INVALID_REQUEST` | 400 | 같은 쿠폰을 두 번 넣음, 주문하지 않는 상품에 쿠폰을 고름 |

## 4. 계산 (한 상품 기준)

1. 등급 할인은 할인 전 금액에 매기고 그 몫을 먼저 비워 둔다.
2. 즉시 할인이나 함께 구매 하나 → 상품 쿠폰 → 장바구니 쿠폰. 앞 할인을 뺀 금액에 매기고 원 미만은 버린다.
3. 장바구니 쿠폰은 할인 전 금액의 비율로 나누고, 남는 원은 비싼 상품이 받는다.
4. 무료배송 기준은 상품 할인을 모두 뺀 금액이다.
5. 함께 구매는 짝을 이룬 수량에만 걸고, 모든 할인을 셈한 마지막 금액이 가장 적은 짝을 고른다. 한 줄은 정책을 하나만 가질 수 있어, 짝이 없는 나머지 수량은 즉시 할인도 받지 않는다.

예: 코트 359,000원 1벌(10% 즉시 할인, 20,000원 상품 쿠폰)과 니트 109,000원 2벌, 5,000원 장바구니 쿠폰, 등급 2%

| | 코트 | 니트 |
|---|--:|--:|
| 할인 전 | 359,000 | 218,000 |
| 등급 | −7,180 | −4,360 |
| 즉시 할인 | −35,900 | 0 |
| 상품 쿠폰 | −20,000 | 0 |
| 장바구니 쿠폰 | −3,111 | −1,889 |
| 낼 금액 | 292,809 | 211,751 |

합계 504,560원.

## 5. 쿠폰이 주문을 따라가는 길

| 일 | 쿠폰 |
|---|---|
| 주문 | 사용 가능 → 예약 |
| 결제 완료 | 예약 → 사용 |
| 결제 기한이 지남, 결제 시도를 다 씀 | 예약 → 사용 가능 |
| 쿠폰이 걸린 상품이 모두 취소·반품·결품 | 사용 → 사용 가능 (만료가 지났으면 그대로) |
| 일부만 취소·반품 | 그대로. 나눠 적은 할인을 뺀 금액만 환불 |
| 배송비 쿠폰 | 모든 상품이 취소됐을 때만 돌려줌. 반품에서는 돌려주지 않음 |

잠금 순서: 회원 → 주문 → 정책 정의(공유, 번호 순) → 쿠폰(배타, 번호 순) → 정책 규칙(예산, 번호 순) → 재고. 매일 검증 `DISCOUNT_SUM`(합계), `COUPON_STATE`(쿠폰 상태).

예산이 있는 정책은 주문하면 예약, 결제하면 사용, 만료·실패면 해제, 취소·반품이면 그 수량의 할인만큼 돌려놓는다. 모자라면 미리 보기에서부터 그 할인만 뺀다. 미리 본 뒤 다른 주문이 먼저 써서 모자라지면 주문은 409 `ORDER_AMOUNT_CHANGED`(쿠폰이면 `COUPON_NOT_USABLE`)다.

## 6. 아직 적용하지 않는 것

임직원 할인과 임직원 제외 정책, 결제 수단 행사(OC-392 B의 표 뒤), 적립금·예치금 사용.
