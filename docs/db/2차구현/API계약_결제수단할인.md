# API 계약: 결제 수단 할인 (16번, 2026-12-25, PYC-254 A·PYC-255 A)

스위치 `shop.order.payment-method-discount-enabled`(처음 값 false). PG 계약과 지원 범위 확인, 매출 통계(V227) 반영, 화면과 함께만 켠다. 꺼져 있으면 아래 칸은 0, null, 빈 목록이고 고른 수단은 셈에 쓰지 않는다.

## 주문서
미리 보기 `POST /api/members/orders/quote`와 주문 `POST /api/members/orders` 본문에 선택 칸 `payment`를 더한다.

`payment: { methodCd: "CARD" | "EASY_PAY", easyPayProviderCd, cardCompanyCd }`. 카드사는 고객이 고른 값이고 실제 카드는 PG가 준 값으로 서버가 다시 견준다.

미리 보기 응답에 더한 칸:

| 칸 | 뜻 |
|---|---|
| `paymentMethodDiscountAmt`, `paymentMethodDiscountNm` | 고른 수단으로 받은 할인. `promotionDiscountAmt`에 **이미 들어 있다**. 둘을 더하지 않는다 |
| `lines[].paymentMethodDiscountAmt` | 상품 줄의 결제 수단 할인. 줄에서는 `promotionDiscountAmt`와 **따로**다(합계만 합쳐져 있다). 주문 상세의 `itemPromotionDiscountAmt`와 `itemPaymentMethodDiscountAmt`도 같다 |
| `paymentOffers[]` | 열린 할인을 조건마다 하나: `condition`(payment와 같은 모양), `name`, `benefit {method, value, maxAmt}`, `minPurchaseAmt`, `stateCd`, `shortAmt`(최소 금액까지 모자란 금액), `paymentAmt`(그 수단이면 낼 금액) |
| `stateCd` | `APPLIED` 걸 수 있음(그 수단을 골랐을 때), `MIN_PURCHASE`, `BUDGET_EXHAUSTED`, `LESS_BENEFICIAL` 다른 할인이 더 커서 안 씀 |
| `betterPayment` | 지금보다 덜 내는 다른 수단 하나: `condition`, `name`, `paymentAmt`, `saveAmt`. 없으면 null. 서버는 수단을 바꾸지 않는다 |

기간이 끝난 할인은 목록에 없다. 보는 사이 끝나면 주문이 `ORDER_AMOUNT_CHANGED`(409)와 새 `paymentAmt`로 거절된다. 수단을 바꾸면 같은 요청 키를 쓰지 못한다(새 키).

## 결제
결제 시작 본문에 `expectedPaymentAmt`(화면에 보인 금액)를 꼭 보낸다. 서버는 이 값을 주문 금액과 견주기만 하고 결제 금액으로 쓰지 않는다.

| 때 | 응답 |
|---|---|
| 화면에 보인 금액이 주문 금액과 다름 | 409 `ORDER_AMOUNT_CHANGED`, `paymentAmt`. 결제를 시작하지 않는다 |
| 할인받은 주문을 다른 수단·간편결제사로 시작 | 409 `PAYMENT_METHOD_NOT_ALLOWED`, `paymentCondition` |
| 앞 결제의 취소가 확인되지 않음 | 409 `PAYMENT_CANCEL_UNCONFIRMED`, `paymentNo`(취소하고 있는 결제) |
| 승인 전에 다른 카드로 드러남 | 결제 `FAILED`, `paymentFailureReasonCd = PAYMENT_METHOD_MISMATCH`, `autoCancelStatusCd = null`. 돈이 나가지 않았다 |
| 승인한 뒤 드러남 | 결제 `APPROVED`, 같은 까닭, `autoCancelStatusCd`에 취소 상태. 주문은 결제 대기 그대로이고 출고 요청이 생기지 않는다 |

결제 응답(승인, 실패, 조회)에 더한 칸: `autoCancelStatusCd`(`PROCESSING` 처리 중, `CANCELED` 취소됨, `FAILED` 실패, `UNKNOWN` 결과를 확인하지 못함), `payAgain`(지금 다시 결제할 수 있는가).

고객 주문 상세: `paymentCondition {methodCd, easyPayProviderCd, cardCompanyCd, discountNm, discountAmt}`(받지 않았으면 null), `cancelingPaymentNo`, 상품마다 `itemPaymentMethodDiscountAmt`.
관리자 주문 상세: `PAYMENT_METHOD_DISCOUNT_AMT`(`PROMOTION_DISCOUNT_AMT`에 들어 있음), `CONDITION_PAYMENT_METHOD_CD`, `CONDITION_EASY_PAY_PROVIDER_CD`, `CONDITION_CARD_COMPANY_CD`, 상품마다 `ITEM_PAYMENT_METHOD_DISCOUNT_AMT`.

## 시험이 보는 것
`OrderDiscountFlowTest`의 paymentMethodQuote, paymentMethodOrder, wrongCardBeforeApproval, wrongCardAfterApproval, wrongCardFoundByInquiry. 주문 매일 검증 `PAYMENT_CONDITION`: 할인과 조건이 짝이 맞고, 결제된 주문의 실제 수단과 카드사가 조건에 맞는다.
남은 것: 카드사 정산과의 대사(4차 정산), 결제 기한이 취소를 기다리는 동안 지나면 주문은 만료된다(늘리지 않음, 정하지 않은 것).
