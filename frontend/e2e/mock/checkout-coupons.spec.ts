import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 주문서의 쿠폰 고르기 (21번, IM-1363 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 모양은 16번의 API계약_주문할인.md, availableCoupons는 s16-loss-refund ebd957c04.
test.skip(process.env.MOCK_COUPONS !== "on", "MOCK_COUPONS=on일 때만 (쿠폰을 켜서 빌드)");

type Body = { items: { skuId: number; memberCouponId?: number }[]; cartMemberCouponId?: number; deliveryFeeMemberCouponId?: number };
const far = "2099-12-31T23:59:59";
const KNIT = { memberCouponId: 1, kind: "PRODUCT_COUPON", name: "Knitwear 10%", benefit: { method: "RATE", value: 10, maxAmt: 20000 }, minPurchaseAmt: 50000, expiresAt: far, skuIds: [11, 12] };
const BAG = { memberCouponId: 2, kind: "CART_COUPON", name: "₩5,000 for you", benefit: { method: "FIXED_AMOUNT", value: 5000, maxAmt: null }, minPurchaseAmt: 0, expiresAt: far, skuIds: [] };
const SHIP = { memberCouponId: 3, kind: "DELIVERY_FEE_COUPON", name: "Free delivery", benefit: { method: "FREE_SHIPPING", value: null, maxAmt: null }, minPurchaseAmt: 0, expiresAt: far, skuIds: [] };

/** 서버의 셈을 흉내 낸 답: 두 상품 100,000원씩, 배송비 3,000원, 첫 상품에 즉시 할인 10,000원 */
function answer(b: Body, coupons: unknown[], unused: Record<string, string>) {
  const ok = (id?: number) => id != null && !unused[id];
  const coupon = b.items.filter((i) => ok(i.memberCouponId)).length * 10000 + (ok(b.cartMemberCouponId) ? 5000 : 0);
  const free = ok(b.deliveryFeeMemberCouponId);
  return {
    lines: b.items.map((i) => ({ skuId: i.skuId, qty: 1, unitPriceAmt: 100000, productAmt: 100000, promotionDiscountAmt: i.skuId === 11 ? 10000 : 0, promotionNm: i.skuId === 11 ? "Winter Sale" : null })),
    productTotalAmt: 200000, gradeDiscountAmt: 0, promotionDiscountAmt: 10000, couponDiscountAmt: coupon, baseDeliveryFeeAmt: 3000, deliveryFeeDiscountAmt: free ? 3000 : 0,
    deliveryFeeDiscountReasonCd: free ? "COUPON" : null, deliveryFeeAmt: free ? 0 : 3000, paymentAmt: 190000 - coupon + (free ? 0 : 3000), expectedPointAmt: 0, appliedTermsVer: "2026-12-01",
    unusedCoupons: unused, availableCoupons: coupons,
  };
}

async function open(page: Page, o: { coupons?: unknown[]; unused?: (b: Body, n: number) => Record<string, string>; order?: (b: Body, n: number) => [unknown, number]; fail?: (b: Body, n: number) => boolean } = {}) {
  await memberSession(page);
  const quotes: Body[] = [];
  const orders: Body[] = [];
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: 2 }, { skuId: 12, qty: 1, addedAt: 1 }])));
  const sku = { styleNo: "MOCK001", styleNm: "Lambswool Crewneck", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 100000, purchasable: true };
  await page.route("**/api/products/skus?*", (r) => json(r, [{ ...sku, skuId: 11 }, { ...sku, skuId: 12, styleNm: "Cable Cardigan" }]));
  await page.route("**/api/members/orders/quote", (r) => {
    const b = r.request().postDataJSON() as Body;
    quotes.push(b);
    if (o.fail?.(b, quotes.length)) return json(r, {}, 500);
    return json(r, answer(b, o.coupons ?? [KNIT, BAG, SHIP], o.unused?.(b, quotes.length) ?? {}));
  });
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  await page.route("**/api/members/orders", (r) => {
    orders.push(r.request().postDataJSON());
    const [body, status] = o.order?.(orders.at(-1)!, orders.length) ?? [{ orderNo: "O1" }, 201];
    return json(r, body, status);
  });
  await page.route("**/api/members/orders/O1/payments", (r) => json(r, { paymentNo: "P1", requestAmt: 1000, paymentStatusCd: "READY" }, 201));
  await page.route("**/api/members/payments/P1/fail", (r) => json(r, { paymentNo: "P1", paymentStatusCd: "FAILED" }));
  await page.goto(`${CUSTOMER}/checkout`);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("heading", { name: "Discounts" })).toBeVisible();
  return { quotes, orders };
}
const slot = (page: Page, name: string) => page.getByRole("group", { name, exact: true });
async function pick(page: Page, name: string, option: string | RegExp) {
  await slot(page, name).getByRole("combobox").click();
  await slot(page, name).getByRole("option", { name: option }).click();
}
const pay = (page: Page) => page.getByRole("button", { name: /^(Pay now|Updating|Placing)/ });
const bag = (page: Page) => page.getByRole("complementary", { name: "My bag" });
const agree = async (page: Page) => { for (const c of await page.getByRole("checkbox").all()) await c.check(); };

test("처음에는 고르지 않은 채이고, 고를 때마다 서버가 셈한 금액을 보인다", async ({ page }) => {
  const { quotes, orders } = await open(page);
  await expect(page.getByText("You have 3 coupons for this order.")).toBeVisible();
  await expect(pay(page)).toHaveText("Pay now · ₩193,000");
  expect(JSON.stringify(quotes)).not.toContain("emberCouponId");   // 고르기 전의 요청은 1차와 같다
  await expect(bag(page)).toContainText("Winter Sale −₩10,000");
  await expect(bag(page)).toContainText("Sale discount−₩10,000");
  await expect(bag(page)).not.toContainText("Coupons");

  await pick(page, "Lambswool Crewneck", /Knitwear 10%/);
  await expect(pay(page)).toHaveText("Pay now · ₩183,000");
  await expect(slot(page, "Lambswool Crewneck")).toContainText("10% off, up to ₩20,000 · On orders over ₩50,000 · Use by Dec 31, 2099");
  await expect(bag(page)).toContainText("Coupons−₩10,000");
  await pick(page, "Bag coupon", /for you/);
  await pick(page, "Shipping coupon", /Free delivery/);
  await expect(pay(page)).toHaveText("Pay now · ₩175,000");
  await expect(bag(page)).toContainText("ShippingFree (coupon)");
  await expect(page.getByRole("status").filter({ hasText: "Total updated: ₩175,000" })).toHaveCount(1);

  // 쿠폰 한 장은 한 상품에만
  await pick(page, "Cable Cardigan", /Knitwear 10%/);
  await expect(slot(page, "Lambswool Crewneck").getByRole("combobox")).toHaveText("No coupon");
  await expect(pay(page)).toHaveText("Pay now · ₩175,000");
  expect(quotes.at(-1)!.items).toEqual([{ skuId: 11, qty: 1 }, { skuId: 12, qty: 1, memberCouponId: 1 }]);

  await agree(page);
  await pay(page).click();
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  expect(orders[0]).toMatchObject({ cartMemberCouponId: 2, deliveryFeeMemberCouponId: 3, expectedPaymentAmt: 175000, items: [{ skuId: 11 }, { skuId: 12, memberCouponId: 1 }] });
});

test("접근성과 넘침", async ({ page }) => {
  await open(page);
  await pick(page, "Lambswool Crewneck", /Knitwear 10%/);
  await expect(pay(page)).toHaveText("Pay now · ₩183,000");
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
});

test("못 쓰는 쿠폰은 까닭을 보이고, 빼기 전에는 주문하지 않는다", async ({ page }) => {
  const { orders } = await open(page, { unused: (b): Record<string, string> => (b.cartMemberCouponId ? { "2": "MIN_PURCHASE" } : {}) });
  await pick(page, "Bag coupon", /for you/);
  await expect(slot(page, "Bag coupon").getByRole("alert")).toContainText("Your order doesn't reach the minimum for this coupon.");
  await agree(page);
  await pay(page).click();
  await expect(page.getByText("Remove the coupons that can't be used.")).toBeVisible();
  expect(orders).toHaveLength(0);
  await slot(page, "Bag coupon").getByRole("button", { name: /^Remove/ }).click();
  await expect(slot(page, "Bag coupon").getByRole("alert")).toHaveCount(0);
  await pay(page).click();
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  expect(orders).toHaveLength(1);
});

test("주문할 때 거절되면 금액과 까닭을 다시 보인다 (목록에서 빠진 쿠폰의 이름도 남는다)", async ({ page }) => {
  let gone = false;
  const { orders } = await open(page, {
    unused: (b): Record<string, string> => (gone && b.cartMemberCouponId ? { "2": "BUDGET_EXHAUSTED" } : {}),
    order: () => ((gone = true), [{ code: "COUPON_NOT_USABLE", unusedCoupons: { "2": "BUDGET_EXHAUSTED" } }, 409]),
  });
  await pick(page, "Bag coupon", /for you/);
  await expect(pay(page)).toHaveText("Pay now · ₩188,000");
  await agree(page);
  await pay(page).click();
  await expect(page.getByText("One of your coupons can't be used anymore. Please check your discounts.")).toBeVisible();
  await expect(slot(page, "Bag coupon")).toContainText("This coupon has just run out.");
  await expect(slot(page, "Bag coupon").getByRole("combobox")).toContainText("₩5,000 for you");
  await expect(pay(page)).toHaveText("Pay now · ₩193,000");
  expect(orders).toHaveLength(1);
});

test("결제를 끝내지 않은 주문이 잡은 쿠폰: 그 주문으로 가는 길을 알린다", async ({ page }) => {
  let held = false;
  await open(page, { unused: (b): Record<string, string> => (held && b.cartMemberCouponId ? { "2": "NOT_USABLE" } : {}), order: () => ((held = true), [{ orderNo: "O1" }, 201]) });
  await pick(page, "Bag coupon", /for you/);
  await expect(pay(page)).toHaveText("Pay now · ₩188,000");
  await agree(page);
  await pay(page).click();
  await page.getByRole("dialog", { name: "Payment" }).getByRole("button", { name: "Cancel" }).click();
  await pick(page, "Shipping coupon", /Free delivery/);   // 내용을 바꾸면 새 주문이라 앞 주문의 쿠폰을 못 쓴다
  await expect(slot(page, "Bag coupon").getByRole("link", { name: "order O1" })).toHaveAttribute("href", "/account/orders/O1");
});

test("다시 세지 못하면 결제를 막고 다시 시도할 수 있다", async ({ page }) => {
  let down = true;
  await open(page, { fail: (b) => down && !!b.cartMemberCouponId });
  await pick(page, "Bag coupon", /for you/);
  await expect(bag(page).getByRole("alert")).toContainText("Something went wrong");
  await expect(pay(page)).toBeDisabled();
  await expect(slot(page, "Bag coupon")).toBeVisible();   // 고른 것과 목록은 남아 있다
  down = false;
  await bag(page).getByRole("button", { name: "Try again" }).click();
  await expect(pay(page)).toHaveText("Pay now · ₩188,000");
});

test("쿠폰이 없을 때", async ({ page }) => {
  await open(page, { coupons: [] });
  await expect(page.getByText("You don't have any coupons for this order.")).toBeVisible();
  await expect(slot(page, "Bag coupon")).toHaveCount(0);
  await expect(pay(page)).toBeEnabled();
});

test("주문 상세의 할인 줄과 취소 안내", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji" }));
  await page.route("**/api/members/orders/O1", (r) => json(r, { orderNo: "O1", orderStatusCd: "IN_PROGRESS", orderedAt: "2026-12-25T10:00:00", productTotalAmt: 200000, promotionDiscountAmt: 10000, gradeDiscountAmt: 4000, couponDiscountAmt: 15000,
    baseDeliveryFeeAmt: 3000, deliveryFeeDiscountAmt: 3000, deliveryFeeDiscountReasonCd: "COUPON", paymentAmt: 171000, cancelable: true, waybills: [], refunds: [],
    items: [{ orderItemNo: "O1-1", styleNo: "MOCK001", styleNm: "Lambswool Crewneck", colorDisplayNm: "Black", sizeNm: "M", orderQty: 1, canceledQty: 0, orderItemStatusCd: "SHIPMENT_REQUESTED", itemPaymentAmt: 171000, itemPromotionDiscountAmt: 10000, promotionNm: "Winter Sale" }] }));
  await page.goto(`${CUSTOMER}/account/orders/O1`);
  const main = page.getByRole("main");
  await expect(main).toContainText("Winter Sale −₩10,000");
  await expect(main).toContainText("Sale discount−₩10,000Member discount−₩4,000Coupons−₩15,000ShippingFree (coupon)");
  await page.getByRole("button", { name: /cancel order/i }).click();
  await expect(page.getByRole("dialog")).toContainText("Coupons you used are returned unless they have expired.");
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir);
  await open(page, { unused: (b): Record<string, string> => (b.cartMemberCouponId ? { "2": "MIN_PURCHASE" } : {}) });
  await pick(page, "Lambswool Crewneck", /Knitwear 10%/);
  await pick(page, "Shipping coupon", /Free delivery/);
  await expect(pay(page)).toHaveText("Pay now · ₩180,000");
  await page.evaluate(() => scrollTo(0, 0));
  await page.screenshot({ path: `${dir}/7_checkout_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true });
  await pick(page, "Bag coupon", /for you/);
  await expect(slot(page, "Bag coupon").getByRole("alert")).toBeVisible();
  await page.evaluate(() => scrollTo(0, 0));
  await page.screenshot({ path: `${dir}/8_checkout_unused_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true });
});
