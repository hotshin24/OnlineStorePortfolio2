import { expect, test } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// PYC-242·243: PG가 "취소됨, 남은 금액 0원"이라고 답했지만 승인됐던 기록은 확인되지 않은 결제. 결제 실패라고도, 결제하라고도 말하지 않는다.
const order = (o: object) => ({
  orderNo: "20270101-AAAAAA", orderStatusCd: "PAYMENT_PENDING", orderedAt: "2027-01-01T10:00:00", paymentDueAt: "2099-01-01T10:30:00", paymentAmt: 199000, productTotalAmt: 199000,
  baseDeliveryFeeAmt: 3000, deliveryFeeDiscountAmt: 3000, waybills: [], refunds: [], cancelable: false,
  items: [{ orderItemNo: "20270101-AAAAAA-1", orderItemStatusCd: "PAYMENT_PENDING", styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorDisplayNm: "Black", sizeNm: "M", orderQty: 1, itemPaymentAmt: 199000, unitPriceAmt: 199000 }],
  ...o,
});

for (const [name, o, pay] of [
  ["결제 대기 주문은 기한 안내와 결제 단추가 있다", {}, true],
  ["PG가 취소라고 답해 다시 결제할 수 없는 주문은 기한 안내와 결제 단추가 없고 새 주문을 안내한다", { paymentCanceledNoCharge: true, paymentRetryBlocked: true }, false],
] as const)
  test(name, async ({ page }) => {
    await memberSession(page);
    await page.route("**/api/members/me", (r) => json(r, { memberNo: "M1", memberNm: "K*m", email: "a***@monowave.test" }));
    await page.route("**/api/members/orders/20270101-AAAAAA", (r) => json(r, order(o)));
    await page.goto(`${CUSTOMER}/account/orders/20270101-AAAAAA`);
    await expect(page.getByText("Order number : 20270101-AAAAAA")).toBeVisible();
    await expect(page.getByText(/Please complete your payment by/)).toHaveCount(pay ? 1 : 0);
    await expect(page.getByRole("button", { name: "Pay now" })).toHaveCount(pay ? 1 : 0);
    await expect(page.getByText("This payment was canceled. Nothing is left to be charged. To buy these items, please place a new order.")).toHaveCount(pay ? 0 : 1);
    if (process.env.MOCK_SHOT) await page.screenshot({ path: `${process.env.MOCK_SHOT}/canceled-${pay ? "pending" : "blocked"}-${page.viewportSize()!.width}.png`, fullPage: true });
  });
