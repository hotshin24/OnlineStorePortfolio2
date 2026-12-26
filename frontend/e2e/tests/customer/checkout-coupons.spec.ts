import { Admin } from "../../lib/admin";
import { MD_STATE } from "../../lib/env";
import { test, expect } from "../../lib/fixtures";
import { buyableSku, H, newMember, uniqueDetail, placeOrder } from "../../lib/member";
import { seedBag } from "../../lib/ui";

// 쿠폰함과 주문서 쿠폰 (21번, IM-1358 A, IM-1363 A): 실제 서버와 DB. 코드로 받기 → 주문서에서 고르기 → 결제 → 사용한 쿠폰.
test.skip(process.env.NEXT_PUBLIC_COUPONS !== "on", "쿠폰 스위치가 꺼져 있음");
test.describe.configure({ timeout: 300_000 });

const code = () => `E2E${Math.random().toString(36).slice(2, 10).toUpperCase()}`;
/** 한국 시각. 서버는 시작이 지금보다 뒤여야 받는다 */
const at = (ms: number) => new Date(Date.now() + ms + 9 * 3600_000).toISOString().slice(0, 19);

/** MD가 등록하고, 결재가 필요하면 최고 관리자가 승인한 뒤, 시작할 때까지 기다린다 */
async function coupon(root: Admin, md: Admin, typeCd: string, name: string, benefit: object, minPurchaseAmt = 0): Promise<string> {
  const publicCouponCd = code();
  type Detail = { policy: { discountPolicyNo: string; approvalStatusCd: string | null; displayStatusCd: string; rowVer: number } };
  const d = await md.call<Detail>("POST", "/api/admin/discount-policies", {
    typeCd, managementNm: `화면 시험 ${publicCouponCd}`, customerDisplayNm: name, noticeDesc: null, ...benefit, minPurchaseAmt, startAt: at(15_000), endAt: at(3 * 86400_000),
    gradeStackable: true, employeeStackable: true, newMemberJoinDayCnt: null, firstPurchaseOnly: false, employeeExcluded: false, rejoinRestrictionApplied: false,
    usagePeriodMethodCd: "DAYS_AFTER_ISSUE", usageEndAt: null, usageDayCnt: 7, issueMethodCd: "CODE_ENTRY", publicCouponCd, maxIssueQty: 10, perMemberLimitQty: null, perMemberLimitPeriodCd: null,
    budgetAmt: null, targets: [], requestReason: "화면 시험",
  });
  const no = d.policy.discountPolicyNo;
  const read = async () => (await root.call<Detail>("GET", `/api/admin/discount-policies/${no}`)).policy;
  if (d.policy.approvalStatusCd === "PENDING") await root.call("POST", `/api/admin/discount-policies/${no}/approve`, { rowVer: (await read()).rowVer, comment: null });
  await expect.poll(async () => (await read()).displayStatusCd, { timeout: 90_000, intervals: [3_000] }).toBe("RUNNING");
  return publicCouponCd;
}

const won = (t: string | null) => Number((t ?? "").replace(/[^0-9]/g, ""));

// 근거: ord_content.py 1-4 A·3-8 C·OC-96 A·OC-97 A 및 C34-014 F067 — 쿠폰과 적립금을 함께 적용한 결제액과 주문 저장값을 대조한다.
test("쿠폰과 적립금을 함께 쓰면 배송비·결제액과 주문 저장값이 같다", async ({ page }) => {
  test.skip(process.env.NEXT_PUBLIC_POINTS !== "on", "F067 동시 적용은 쿠폰·적립금 스위치가 모두 켜져야 검증 가능");
  const root = await Admin.open(), md = await Admin.open(MD_STATE);
  try {
  const cart = await coupon(root, md, "CART_COUPON", "E2E five thousand", { benefitMethodCd: "FIXED_AMOUNT", discountAmt: 5000, discountRt: null, maxDiscountAmt: null });
  const big = await coupon(root, md, "CART_COUPON", "E2E big order", { benefitMethodCd: "FIXED_AMOUNT", discountAmt: 1000, discountRt: null, maxDiscountAmt: null }, 90_000_000);
  const m = await newMember(page.request);
  const sku = await buyableSku(page.request);
  const headers = { ...H, Authorization: `Bearer ${m.token}` };
  const earnedOrder = await placeOrder(page.request, m, sku.skuId);
  await root.ship(earnedOrder); await root.deliver(earnedOrder);
  const prior = await page.request.get(`/api/members/orders/${earnedOrder}`, { headers });
  expect(prior.ok(), await prior.text()).toBe(true);
  for (const item of (await prior.json()).items) {
    const confirmed = await page.request.post(`/api/members/orders/${earnedOrder}/items/${item.orderItemNo}/purchase-confirmation`, { headers });
    expect(confirmed.ok(), await confirmed.text()).toBe(true);
  }
  const points = await page.request.get("/api/members/me/points", { headers });
  expect(points.ok(), await points.text()).toBe(true);
  const balanceBefore = (await points.json()).balanceAmt;
  expect(balanceBefore, "자료의 잘못: 구매 확정 적립금이 있어야 동시 사용 가능").toBeGreaterThan(0);

  // 쿠폰함에서 코드로 받기
  await page.goto("/account/coupons");
  await page.getByLabel("Coupon code").fill(cart);
  await page.getByRole("button", { name: "Add coupon" }).click();
  const mine = page.getByRole("article", { name: "E2E five thousand", exact: true });
  await expect(mine).toBeVisible();
  const r = await page.request.post("/api/members/me/coupons/code", { headers: { ...H, Authorization: `Bearer ${m.token}` }, data: { code: big } });
  expect(r.status(), await r.text()).toBe(201);

  // 주문서
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await page.goto("/checkout");
  await page.getByLabel("Recipient*").fill("테스트 받는 사람");
  await page.getByLabel("Phone number*").fill("010-1234-5678");
  await page.getByLabel("Street address*").click();
  await page.locator("dialog[open]").getByRole("button", { name: "테스트 주소 고르기" }).click();
  await page.getByLabel("Apt, suite or floor*").fill(uniqueDetail());
  // 근거: ord_content.py OC-96 A·OC-97 A — 배송지 견적이 확정된 금액을 기준으로 쿠폰 뒤 배송비를 다시 계산한다.
  const baselineQuote = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/members/orders/quote" && !!r.request().postDataJSON().postalCode);
  await page.getByRole("button", { name: "Continue" }).click();
  const initial = await baselineQuote;
  expect(initial.ok()).toBe(true);
  const initialQuote = await initial.json();
  const pay = page.getByRole("button", { name: /^Pay now/ });
  await expect(pay).toHaveText(`Pay now · ₩${initialQuote.paymentAmt.toLocaleString("en-US")}`);
  const before = won(await pay.textContent());
  const slot = page.getByRole("group", { name: "Bag coupon", exact: true });
  await slot.getByRole("combobox").click();
  await slot.getByRole("option", { name: /E2E big order/ }).click(); // 최소 금액이 모자라면 까닭을 알리고 깎지 않는다
  await expect(slot.getByRole("alert")).toBeVisible();
  await expect(page.getByRole("button", { name: `Pay now · ₩${before.toLocaleString("en-US")}` })).toBeVisible();
  await slot.getByRole("combobox").click();
  const repriced = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/members/orders/quote" && !!r.request().postDataJSON().cartMemberCouponId);
  await slot.getByRole("option", { name: /E2E five thousand/ }).click();
  const response = await repriced;
  expect(response.ok()).toBe(true);
  const quote = await response.json();
  expect(quote.couponDiscountAmt).toBe(5000);
  const goods = quote.productTotalAmt - (quote.gradeDiscountAmt ?? 0) - (quote.promotionDiscountAmt ?? 0) - 5000;
  const delivery = goods >= quote.freeDeliveryThresholdAmt ? 0 : quote.baseDeliveryFeeAmt;
  expect(quote.deliveryFeeAmt).toBe(delivery);
  const expectedWithoutPoints = goods + delivery;
  expect(quote.paymentAmt).toBe(expectedWithoutPoints);
  await expect(pay).toHaveText(`Pay now · ₩${expectedWithoutPoints.toLocaleString("en-US")}`);
  const pointAmt = Math.min(100, balanceBefore, quote.maxPointUseAmt);
  expect(pointAmt).toBeGreaterThan(0);
  // 근거: IM-1365 A·C34-018 F067 — 실행기와 별개로 배포 앱의 빌드 스위치도 on이어야 사용 칸이 있다.
  const pointInput = page.getByRole("region", { name: "Points", exact: true }).getByLabel("Points to use", { exact: true });
  await expect(pointInput, "F067 배포 확인: Points 입력 없음 — 고객 빌드의 NEXT_PUBLIC_POINTS=on과 PointsPicker 포함 판을 확인").toBeVisible();
  const simultaneous = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/members/orders/quote" && r.request().postDataJSON()?.pointUseAmt === pointAmt && !!r.request().postDataJSON()?.cartMemberCouponId);
  await pointInput.fill(String(pointAmt));
  const combinedResponse = await simultaneous;
  expect(combinedResponse.ok(), await combinedResponse.text()).toBe(true);
  const combined = await combinedResponse.json();
  expect(combined.couponDiscountAmt).toBe(5000);
  expect(combined.pointUsedAmt).toBe(pointAmt);
  expect(combined.deliveryFeeAmt).toBe(delivery);
  const expected = goods + delivery - pointAmt;
  expect(combined.paymentAmt).toBe(expected);
  await expect(pay).toHaveText(`Pay now · ₩${expected.toLocaleString("en-US")}`);
  await page.getByLabel(/I have checked the items/).check();
  await page.getByLabel(/I agree to the Terms of Service/).check();
  await pay.click();
  const pg = page.locator("dialog[open]").filter({ hasText: "Demo PG" });
  await pg.getByRole("button", { name: /^Pay / }).click();
  await expect(page.getByText("Thank you!")).toBeVisible();
  await expect(page.getByRole("main")).toContainText("−₩5,000");

  // 주문 상세와 쿠폰함
  const no = (await page.getByText(/\d{8}-[A-Z0-9]{6}/).first().textContent())!.match(/\d{8}-[A-Z0-9]{6}/)![0];
  const stored = await page.request.get(`/api/members/orders/${no}`, { headers });
  expect(stored.ok(), await stored.text()).toBe(true);
  expect(await stored.json()).toMatchObject({ couponDiscountAmt: 5000, pointUsedAmt: pointAmt, paymentAmt: expected });
  const remaining = await page.request.get("/api/members/me/points", { headers });
  expect(remaining.ok(), await remaining.text()).toBe(true);
  expect((await remaining.json()).balanceAmt).toBe(balanceBefore - pointAmt);
  await page.goto(`/account/orders/${no}`);
  // 근거: ord_content.py 3-8 C — 첫 상세 조회를 마친 뒤 재조회한다. 인증 응답 전에 reload로 요청을 끊지 않는다.
  await expect(page.getByRole("main")).toContainText("Coupons");
  await page.reload();
  await expect(page.getByRole("main")).toContainText("Coupons");
  await expect(page.getByRole("main")).toContainText("−₩5,000");
  await page.goto("/account/coupons");
  await expect(page.getByRole("tab", { name: "Available (1)" })).toBeVisible();
  await page.getByRole("tab", { name: "Used and expired" }).click();
  await expect(mine.getByRole("link", { name: `Order ${no}` })).toBeVisible();
  } finally { await root.close(); await md.close(); }
});
