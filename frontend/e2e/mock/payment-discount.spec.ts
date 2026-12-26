import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 결제 수단 할인 (21번, 결제수단할인-화면 A, IM-1367 A, PYC-254 A, PYC-255 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
// 모양은 16번의 API계약_결제수단할인.md. 실행: MOCK_PAYMENT_DISCOUNT=on
test.skip(process.env.MOCK_PAYMENT_DISCOUNT !== "on", "MOCK_PAYMENT_DISCOUNT=on일 때만");

type Pay = { methodCd: string; easyPayProviderCd: string | null; cardCompanyCd: string | null };
type Body = { payment?: Pay; expectedPaymentAmt?: number };
const SHINHAN = { methodCd: "CARD", easyPayProviderCd: null, cardCompanyCd: "SHINHAN" };
const KAKAO = { methodCd: "EASY_PAY", easyPayProviderCd: "KAKAO_PAY", cardCompanyCd: null };
const offer = (condition: Pay, name: string, benefit: object, paymentAmt: number) => ({ condition, name, benefit, minPurchaseAmt: 0, stateCd: "APPLIED", shortAmt: null as number | null, paymentAmt });
const OFFERS = [offer(SHINHAN, "Shinhan Card 5% off", { method: "RATE", value: 5, maxAmt: null }, 190000), offer(KAKAO, "Kakao Pay ₩3,000 off", { method: "FIXED_AMOUNT", value: 3000, maxAmt: null }, 197000)];

function answer(b: Body, offers: object[]) {
  const amt = b.payment?.cardCompanyCd === "SHINHAN" ? 10000 : b.payment?.easyPayProviderCd === "KAKAO_PAY" ? 3000 : 0;
  return {
    lines: [{ skuId: 11, qty: 1, productAmt: 200000, promotionDiscountAmt: 0, paymentMethodDiscountAmt: amt, promotionNm: null }],
    productTotalAmt: 200000, gradeDiscountAmt: 0, promotionDiscountAmt: amt, couponDiscountAmt: 0, paymentMethodDiscountAmt: amt, deliveryFeeAmt: 0, paymentAmt: 200000 - amt, expectedPointAmt: 0, appliedTermsVer: "2026-12-01",
    paymentMethodDiscountNm: amt === 10000 ? "Shinhan Card 5% off" : amt ? "Kakao Pay ₩3,000 off" : null, paymentOffers: offers,
    betterPayment: amt === 10000 ? null : { condition: SHINHAN, name: "Shinhan Card 5% off", paymentAmt: 190000, saveAmt: 10000 - amt },
  };
}

async function open(page: Page, o: { offers?: object[]; confirm?: object; view?: () => object; start?: [object, number] } = {}) {
  await memberSession(page);
  const orders: Body[] = [], starts: Record<string, unknown>[] = [];
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: 1 }])));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Wool Coat", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 200000, purchasable: true }]));
  await page.route("**/api/members/orders/quote", (r) => json(r, answer(r.request().postDataJSON(), o.offers ?? OFFERS)));
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  await page.route("**/api/members/orders", (r) => (orders.push(r.request().postDataJSON()), json(r, { orderNo: "O1" }, 201)));
  await page.route("**/api/members/orders/O1/payments", (r) => {
    starts.push(r.request().postDataJSON());
    return o.start ? json(r, ...o.start) : json(r, { paymentNo: `P${starts.length}`, requestAmt: orders.at(-1)!.expectedPaymentAmt, paymentStatusCd: "READY" }, 201);
  });
  await page.route("**/api/members/payments/*/confirm", (r) => json(r, o.confirm ?? { paymentNo: "P1", paymentStatusCd: "APPROVED" }));
  await page.route(/\/api\/members\/payments\/P\d+$/, (r) => json(r, o.view?.() ?? {}));
  await page.goto(`${CUSTOMER}/checkout`);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("radio", { name: /Kakao Pay/ })).toBeVisible();
  return { orders, starts };
}
const pay = (page: Page) => page.getByRole("button", { name: /^(Pay now|Updating|Placing)/ });
const checks = (page: Page) => page.getByLabel(/I have checked the items/);
const agree = async (page: Page) => { await checks(page).check(); await page.getByLabel(/I agree to the Terms/).check(); };
async function card(page: Page, name: RegExp) {
  await page.getByRole("combobox", { name: /Card company/ }).click();
  await page.getByRole("option", { name }).click();
}
const checkPage = async (page: Page) => {
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};

test("금액이 달라지면 동의를 지우고 새 금액에 다시 받으며, 더 유리한 수단은 누를 때만 바꾼다", async ({ page }) => {
  const { orders, starts } = await open(page);
  await expect(pay(page)).toHaveText("Pay now · ₩200,000");
  await expect(page.getByText("5% off with Shinhan Card")).toBeVisible();
  await agree(page);
  await page.getByRole("radio", { name: /Kakao Pay/ }).check();
  await expect(pay(page)).toHaveText("Pay now · ₩197,000");
  await expect(page.getByText("Your total changed from ₩200,000 to ₩197,000.")).toBeVisible();
  await expect(checks(page)).not.toBeChecked();
  await expect(page.getByText("You'd save ₩7,000 more with Shinhan Card.")).toBeVisible();
  await expect(page.getByRole("radio", { name: /Kakao Pay/ })).toBeChecked(); // 저절로 바꾸지 않는다
  await pay(page).click();
  await expect(page.getByRole("alert").filter({ hasText: "Please agree to the required items." })).toBeVisible();
  expect(orders).toHaveLength(0);

  await page.getByRole("button", { name: "Use Shinhan Card" }).click();
  await expect(pay(page)).toHaveText("Pay now · ₩190,000");
  await expect(page.getByText("This discount only works if you pay with a Shinhan Card.")).toBeVisible();
  const bag = page.getByRole("complementary", { name: "My bag" });
  await expect(bag).toContainText("Payment discount−₩10,000");
  await expect(bag).not.toContainText("Sale"); // 같은 할인을 두 번 보이지 않는다
  await checkPage(page);
  await agree(page);
  await pay(page).click();
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  expect(orders[0]).toMatchObject({ payment: SHINHAN, expectedPaymentAmt: 190000 });
  expect(starts[0]).toMatchObject({ paymentMethodCd: "CARD", expectedPaymentAmt: 190000 });
});

test("금액이 그대로면 동의도 그대로이고, 할인이 없는 수단만 바꾸면 주문을 새로 만들지 않는다", async ({ page }) => {
  const { orders, starts } = await open(page);
  await agree(page);
  await card(page, /^Other card$/);
  await page.getByRole("radio", { name: /Naver Pay/ }).check();
  await expect(checks(page)).toBeChecked();
  await expect(page.getByText(/Your total changed/)).toHaveCount(0);
  await pay(page).click();
  await page.getByRole("dialog", { name: "Payment" }).getByRole("button", { name: "Cancel" }).click();
  await page.getByRole("radio", { name: /Toss Pay/ }).check();
  await expect(pay(page)).toHaveText("Pay now · ₩200,000");
  await pay(page).click();
  await expect.poll(() => starts.length).toBe(2);
  expect(orders).toHaveLength(1);
  expect(orders[0].payment).toBeUndefined();
});

test("다른 카드로 승인됐으면 성공으로 보지 않고, 취소가 확인된 뒤에만 다시 결제한다", async ({ page }) => {
  let status = "PROCESSING", payAgain = false;
  const wrong = () => ({ paymentNo: "P1", paymentStatusCd: "APPROVED", paymentFailureReasonCd: "PAYMENT_METHOD_MISMATCH", autoCancelStatusCd: status, payAgain, requestAmt: 190000, orderStatusCd: "PAYMENT_PENDING" });
  const { orders, starts } = await open(page, { confirm: wrong(), view: wrong });
  await card(page, /^Shinhan Card/);
  await expect(pay(page)).toHaveText("Pay now · ₩190,000");
  await agree(page);
  await pay(page).click();
  await page.getByRole("dialog", { name: "Payment" }).getByRole("button", { name: /^Pay / }).click();
  await expect(page.getByText("we're canceling your payment of ₩190,000")).toBeVisible();
  await expect(page).toHaveURL(/\/checkout$/);
  await expect(pay(page)).toBeDisabled();
  await expect(page.getByRole("button", { name: "Pay with Shinhan Card" })).toHaveCount(0);
  await expect(page.getByRole("radio", { name: /Kakao Pay/ })).toBeDisabled();
  await checkPage(page);
  status = "UNKNOWN";
  await page.getByRole("button", { name: "Check again" }).click();
  await expect(page.getByText("Please don't pay again.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Pay with Shinhan Card" })).toHaveCount(0);
  status = "CANCELED"; payAgain = true;
  await page.getByRole("button", { name: "Check again" }).click();
  await expect(page.getByText("Your earlier payment was canceled.")).toBeVisible();
  await page.getByRole("button", { name: "Pay with Shinhan Card" }).click();
  await expect.poll(() => starts.length).toBe(2);
  expect(orders).toHaveLength(1); // 같은 주문을 다시 낸다
});

test("승인 전에 드러났으면 돈이 나가지 않았다고 알리고, 취소를 기다리다 주문이 만료되면 다시 결제하는 단추가 없다", async ({ page }) => {
  await open(page, { confirm: { paymentNo: "P1", paymentStatusCd: "FAILED", paymentFailureReasonCd: "PAYMENT_METHOD_MISMATCH", autoCancelStatusCd: null, payAgain: true, orderStatusCd: "PAYMENT_PENDING" } });
  await card(page, /^Shinhan Card/);
  await expect(pay(page)).toHaveText("Pay now · ₩190,000");
  await agree(page);
  await pay(page).click();
  await page.getByRole("dialog", { name: "Payment" }).getByRole("button", { name: /^Pay / }).click();
  await expect(page.getByText("You haven't been charged.")).toBeVisible();
  await page.route("**/api/members/orders/O1/payments", (r) => json(r, { code: "PAYMENT_CANCEL_UNCONFIRMED", paymentNo: "P9" }, 409));
  await page.route("**/api/members/payments/P9", (r) => json(r, { paymentNo: "P9", paymentStatusCd: "APPROVED", autoCancelStatusCd: "PROCESSING", payAgain: false, orderStatusCd: "PAYMENT_EXPIRED" }));
  await page.getByRole("button", { name: "Pay with Shinhan Card" }).click();
  await expect(page.getByText("This order has expired, so please place a new one.")).toBeVisible();
  await expect(page.getByText("You'll get the full amount back.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Pay with Shinhan Card" })).toHaveCount(0);
});

test("서버가 준 결제 금액이 보인 금액과 다르면 결제창을 열지 않는다", async ({ page }) => {
  await open(page, { start: [{ paymentNo: "P1", requestAmt: 200000, paymentStatusCd: "READY" }, 201] });
  await card(page, /^Shinhan Card/);
  await expect(pay(page)).toHaveText("Pay now · ₩190,000");
  await agree(page);
  await pay(page).click();
  await expect(page.getByRole("alert").filter({ hasText: "The total has changed" })).toBeVisible();
  await expect(page.getByRole("dialog", { name: "Payment" })).toHaveCount(0);
});

test("최소 금액이 모자라거나 다른 할인이 더 크면 까닭을 알린다", async ({ page }) => {
  await open(page, { offers: [{ ...OFFERS[0], stateCd: "MIN_PURCHASE", shortAmt: 20000 }, { ...offer({ methodCd: "EASY_PAY", easyPayProviderCd: "NAVER_PAY", cardCompanyCd: null }, "Naver Pay week", { method: "FIXED_AMOUNT", value: 1000, maxAmt: null }, 200000), stateCd: "LESS_BENEFICIAL" }] });
  await page.getByRole("radio", { name: /Naver Pay/ }).check();
  await expect(page.getByText("Your other discount is better than Naver Pay week, so we kept that.")).toBeVisible();
});

test("결제 대기 주문: 할인에 맞는 수단만 고를 수 있다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "Test", loginMethods: [] }));
  const order = { orderNo: "O1", orderedAt: "2026-12-25T10:00:00", orderStatusCd: "PAYMENT_PENDING", paymentDueAt: new Date(Date.now() + 6 * 3600_000 + 9 * 3600_000).toISOString().slice(0, 19), paymentAmt: 197000, productTotalAmt: 200000, promotionDiscountAmt: 3000, address: {}, refunds: [], waybills: [], items: [], cancelable: false,
    paymentCondition: { ...KAKAO, discountNm: "Kakao Pay ₩3,000 off", discountAmt: 3000 }, cancelingPaymentNo: null };
  await page.route("**/api/members/orders/O1", (r) => json(r, order));
  let sent: unknown;
  await page.route("**/api/members/orders/O1/payments", (r) => ((sent = r.request().postDataJSON()), json(r, { paymentNo: "P1", requestAmt: 197000, paymentStatusCd: "READY" }, 201)));
  await page.goto(`${CUSTOMER}/account/orders/O1`);
  await expect(page.getByRole("main")).toContainText("Payment discount−₩3,000");
  await expect(page.getByRole("main")).not.toContainText("Sale discount");
  await page.getByRole("button", { name: "Pay now" }).click();
  const w = page.getByRole("dialog", { name: "Pay for your order" });
  await expect(w.getByRole("radio", { name: "Kakao Pay" })).toBeChecked();
  await expect(w.getByRole("radio", { name: "Credit or debit card" })).toBeDisabled();
  await expect(w).toContainText("it can only be paid with Kakao Pay");
  await w.getByRole("button", { name: /Continue to pay/ }).click();
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  expect(sent).toMatchObject({ paymentMethodCd: "EASY_PAY", easyPayProviderCd: "KAKAO_PAY", expectedPaymentAmt: 197000 });
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir);
  const wrong = { paymentNo: "P1", paymentStatusCd: "APPROVED", paymentFailureReasonCd: "PAYMENT_METHOD_MISMATCH", autoCancelStatusCd: "PROCESSING", payAgain: false, requestAmt: 190000, orderStatusCd: "PAYMENT_PENDING" };
  await open(page, { confirm: wrong, view: () => wrong });
  await page.getByRole("radio", { name: /Kakao Pay/ }).check();
  await expect(pay(page)).toHaveText("Pay now · ₩197,000");
  const snap = async (n: string) => { await page.evaluate(() => scrollTo(0, 0)); await page.screenshot({ path: `${dir}/${n}_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true }); };
  await snap("12_paymethod");
  await page.getByRole("button", { name: "Use Shinhan Card" }).click();
  await expect(pay(page)).toHaveText("Pay now · ₩190,000");
  await agree(page);
  await pay(page).click();
  await page.getByRole("dialog", { name: "Payment" }).getByRole("button", { name: /^Pay / }).click();
  await expect(page.getByText("we're canceling your payment")).toBeVisible();
  await snap("13_wrongcard");
});
