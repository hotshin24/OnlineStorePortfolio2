import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

const card = { styleId: 1, styleNo: "MOCK001", styleNm: "Mock Wool Coat", salePriceAmt: 199000, soldOut: false, colors: [{ colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 199000, sizes: [{ skuId: 11, sizeCd: "M", salePriceAmt: 199000, purchasable: true }] }] };

test("쇼핑 도우미: 상품 카드로 답하고, 상품을 누르면 닫히며 그 쪽으로 간다", async ({ page }) => {
  await memberSession(page);
  const log = await fakeAi(page, "members", [{ status: "RUNNING", progress: { step: "상품을 찾는 중", toolCallCnt: 1 } }, ok({ text: "This coat fits your budget.", products: [card, { bad: 1 }] })]);
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await d.getByRole("button", { name: /A warm wool coat/ }).click();
  await expect(d.getByText("Checking products…")).toBeVisible();
  await expect(d.getByRole("article", { name: "AI answer" })).toContainText("₩199,000");
  expect(log.starts[0].body).toMatchObject({ agentCd: "PRODUCT_FINDER" });
  expect(await d.evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0);
  const axe = await new AxeBuilder({ page }).include("dialog[open]").analyze();
  expect(axe.violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
  await d.getByRole("link", { name: "Mock Wool Coat" }).last().click();
  await expect(page).toHaveURL(/MOCK001/);
  await expect(d).toBeHidden();
});

test("사이즈 도우미: 상품 번호를 함께 보내고 Esc로 닫으면 단추로 초점", async ({ page }) => {
  await memberSession(page);
  const log = await fakeAi(page, "members", [ok({ text: "Choose M." })]);
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await page.getByRole("button", { name: "Find my size" }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await d.getByRole("textbox", { name: "Your question" }).fill("I wear a medium.");
  await d.getByRole("textbox", { name: "Your question" }).press("Enter");
  await expect(d.getByText("Choose M.")).toBeVisible();
  expect(log.starts[0].body).toMatchObject({ agentCd: "SIZE_HELPER", context: { screenCd: "PRODUCT_DETAIL", targetNo: "MOCK001" } });
  await page.keyboard.press("Escape");
  await expect(d).toBeHidden();
  await expect(page.getByRole("button", { name: "Find my size" })).toBeFocused();
});

test("로그인하지 않으면 접수하지 않고 로그인을 안내한다", async ({ page }) => {
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  await expect(page.getByText("Please sign in to use the assistant.")).toBeVisible();
  await expect(page.getByLabel("Your question")).toHaveCount(0);
});

test("로그인이 저절로 풀리면 탭에 남은 질문을 지워, 다음에 로그인한 회원의 이름으로 다시 나가지 않는다", async ({ page }) => {
  await memberSession(page);
  const log = await fakeAi(page, "members", [ok({ text: "Hi" })]);
  let status = 503;
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, status));
  await page.addInitScript(() => sessionStorage.getItem("seeded") ?? (sessionStorage.setItem("seeded", "1"), sessionStorage.setItem("ai.PRODUCT_FINDER.", JSON.stringify([{ key: "old-member-key", question: "My size is 88" }]))));
  const left = () => page.evaluate(() => sessionStorage.getItem("ai.PRODUCT_FINDER."));
  await page.goto(CUSTOMER);
  await page.waitForTimeout(500);
  expect(await left(), "서버 오류로는 지우지 않음").toContain("88");
  status = 401;
  await page.reload();
  await expect.poll(left).toBeNull();
  status = 200;
  await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: "t2", identityReverificationRequired: false }));
  await page.reload();
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  await expect(page.getByRole("button", { name: /A warm wool coat/ })).toBeVisible();
  expect(log.starts).toEqual([]);
});

// 결제 결과를 못 받았을 때 (IM-1006 A, IM-1007 A): 승인 API는 한 번만, 그 뒤는 조회만
async function checkout(page: Page, status: () => string, confirm: (n: number, r: Route) => Promise<void>) {
  await memberSession(page);
  const n = { confirm: 0, get: 0, keys: [] as string[] };
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: Date.now() }])));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true }]));
  await page.route("**/api/members/orders/quote", (r) => json(r, { paymentAmt: 199000, appliedTermsVer: "2026-12-01", items: [] }));
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  await page.route("**/api/members/orders", (r) => json(r, { orderNo: "O1" }, 201));
  await page.route("**/api/members/orders/O1", (r) => json(r, { orderNo: "O1", paymentAmt: 199000, items: [{ orderItemNo: "O1-1", orderItemStatusCd: status() === "APPROVED" ? "SHIPMENT_REQUESTED" : "PAYMENT_PENDING" }] }));
  await page.route("**/api/members/orders/O1/payments", (r) => json(r, { paymentNo: "P1", requestAmt: 199000, paymentStatusCd: "READY" }, 201));
  await page.route("**/api/members/payments/P1", (r) => (n.get++, json(r, { paymentNo: "P1", paymentStatusCd: status() })));
  await page.route("**/api/members/payments/P1/confirm", async (r) => {
    n.keys.push(r.request().postDataJSON().paymentKey);
    await confirm(++n.confirm, r);
  });
  await page.goto(`${CUSTOMER}/checkout`);
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByRole("button", { name: /^Pay now/ }).waitFor();
  for (const c of await page.getByRole("checkbox").all()) await c.check();
  await page.getByRole("button", { name: /^(Pay|Place)/ }).click();
  await page.getByRole("dialog", { name: "Payment" }).getByRole("button", { name: /^Pay/ }).click();
  return n;
}

test("승인 응답이 끊기고 결과 불명이면 다시 결제하지 않고 확인 중 쪽으로", async ({ page }) => {
  let st = "UNKNOWN";
  await page.clock.install();
  const n = await checkout(page, () => st, (_n, r) => r.abort());
  const d = page.getByRole("dialog", { name: "Payment" });
  await expect(d.getByRole("status")).toContainText("Checking your payment…");
  await page.keyboard.press("Escape");
  await expect(d).toBeVisible();   // 확인 중에는 닫히지 않음
  for (let i = 0; i < 4; i++) { await page.clock.runFor(2100); await page.waitForTimeout(150); }
  await expect(page.getByRole("heading", { name: "We're confirming your payment" })).toBeVisible();
  await expect(page.getByText("Please don't pay again")).toBeVisible();
  expect(n.confirm).toBe(1);
  // 5분이 지나도 확인 중 그대로, 자동 조회는 멈추고 손으로 확인
  for (let i = 0; i < 21; i++) { await page.clock.runFor(15_100); await page.waitForTimeout(60); }
  await expect(page.getByText("This is taking longer than usual.")).toBeVisible();
  await expect(page.getByRole("heading", { name: "We're confirming your payment" })).toBeVisible();
  st = "APPROVED";
  await page.getByRole("button", { name: "Check again" }).click();
  await expect(page.getByRole("heading", { name: "Thank you!" })).toBeVisible();
  expect(n.confirm).toBe(1);
});

test("승인 응답이 끊겼지만 승인됐으면 바로 완료", async ({ page }) => {
  const n = await checkout(page, () => "APPROVED", (_n, r) => json(r, {}, 500));
  await expect(page.getByRole("heading", { name: "Thank you!" })).toBeVisible();
  expect(n.confirm).toBe(1);
});

test("잠금 충돌로 PG를 부르지 못했으면 같은 결제 키로 다시 누를 수 있다", async ({ page }) => {
  const n = await checkout(page, () => "READY", (i, r) => (i === 1 ? json(r, { code: "LOCK_CONFLICT_RETRY" }, 409) : json(r, { paymentNo: "P1", paymentStatusCd: "FAILED" })));
  await expect(page.getByText("Your payment hasn't gone through yet.")).toBeVisible();
  await page.getByRole("dialog", { name: "Payment" }).getByRole("button", { name: /^Pay/ }).click();
  await expect(page.getByText("Your payment was declined.")).toBeVisible();
  expect(n.confirm).toBe(2);
  expect(n.keys[1]).toBe(n.keys[0]);
});

test("배송할 수 없는 지역: Continue에서 알리고 결제 단계로 가지 않으며, 주소를 바꾸면 이어 간다", async ({ page }) => {
  await memberSession(page);
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: "2026-12-24T00:00:00Z" }])));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true }]));
  const base = { deliveryAddressId: 1, defaultYn: true, aliasNm: "Jeju", recipientNm: "Test", recipientPhone: "01012345678", postalCode: "63122", roadAddr: "Jeju", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  const seoul = { ...base, deliveryAddressId: 2, defaultYn: false, aliasNm: "Seoul", postalCode: "04524", roadAddr: "Seoul" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [base, seoul] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, base));
  await page.route("**/api/members/me/addresses/2", (r) => json(r, seoul));
  let down = false, orders = 0;
  await page.route("**/api/members/orders", (r) => (orders++, json(r, {}, 500)));
  await page.route("**/api/members/orders/quote", (r) => {
    const zip = r.request().postDataJSON().postalCode;
    if (zip && down) return json(r, { code: "DELIVERY_AREA_CHECK_UNAVAILABLE" }, 503);
    return zip === "63122" ? json(r, { code: "DELIVERY_AREA_NOT_SUPPORTED" }, 409) : json(r, { paymentAmt: 199000, productTotalAmt: 199000, deliveryFeeAmt: 0, appliedTermsVer: "2026-12-01", lines: [] });
  });
  await page.goto(`${CUSTOMER}/checkout`);
  await expect(page.getByLabel(/Postal|Postcode|ZIP/i).first()).toHaveValue("63122");
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "We can't deliver to this address yet" })).toBeVisible();
  await expect(page.getByRole("button", { name: /^Pay now/ })).toHaveCount(0);
  await page.getByRole("combobox", { name: "Saved addresses" }).click();
  await page.getByRole("option", { name: /Seoul/ }).click();
  await expect(page.getByText("We can't deliver to this address yet")).toHaveCount(0);
  down = true;   // 목록을 읽지 못하면 통과시키지 않음
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "couldn't check" })).toBeVisible();
  down = false;
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("button", { name: /^Pay now/ })).toBeVisible();
  expect(orders).toBe(0);
});

// 액세스 토큰은 15분이면 만료된다: 새로 받아 한 번만 다시 보낸다 (withToken)
const tok = (sub: string, n: number) => `h.${Buffer.from(JSON.stringify({ sub, n })).toString("base64url")}.s`;
async function expired(page: Page, renewal: (r: Route) => Promise<void>) {
  await memberSession(page);
  const n = { refresh: 0, quote: [] as string[] };
  const old = tok("1", 1);
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: Date.now() }])));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true }]));
  await page.route("**/api/members/token/refresh", (r) => (++n.refresh === 1 ? json(r, { accessToken: old, identityReverificationRequired: false }) : renewal(r)));
  const guard = (r: Route, body: unknown) => (r.request().headers().authorization === `Bearer ${old}` ? json(r, { code: "UNAUTHORIZED" }, 401) : json(r, body));
  await page.route("**/api/members/me/addresses", (r) => guard(r, { maxCount: 20, items: [] }));
  await page.route("**/api/members/orders/quote", (r) => (n.quote.push(r.request().headers().authorization), guard(r, { paymentAmt: 199000, appliedTermsVer: "2026-12-01", items: [] })));
  await page.goto(`${CUSTOMER}/checkout`);
  await expect.poll(() => n.refresh).toBeGreaterThan(1);
  await page.waitForTimeout(700);
  return { n, old };
}

test("토큰이 만료되면 새로 받아 한 번만 다시 보내고, 여러 요청이 함께 만료되어도 한 번만 받는다", async ({ page }) => {
  const { n, old } = await expired(page, (r) => json(r, { accessToken: tok("1", 2), identityReverificationRequired: false }));
  expect(n.refresh).toBe(2);
  expect(n.quote).toEqual([`Bearer ${old}`, `Bearer ${tok("1", 2)}`]);
});

test("다른 탭에서 다른 회원으로 로그인했으면 그 회원의 이름으로 다시 보내지 않는다", async ({ page }) => {
  const { n, old } = await expired(page, (r) => json(r, { accessToken: tok("2", 1), identityReverificationRequired: false }));
  expect(n.quote).toEqual([`Bearer ${old}`]);
});

test("새로 받지 못하면(로그인이 풀림) 다시 보내지 않고 로그인 창을 연다", async ({ page }) => {
  const { n, old } = await expired(page, (r) => json(r, { code: "REFRESH_TOKEN_INVALID" }, 401));
  expect(n.quote).toEqual([`Bearer ${old}`]);
  await expect(page.getByRole("dialog", { name: "Sign In" })).toBeVisible();
});

test("다른 탭과 재발급이 겹치면(409) 잠깐 뒤 다시 받아 한 번만 다시 보낸다", async ({ page }) => {
  let n409 = 0;
  const { n, old } = await expired(page, (r) => (n409++ === 0 ? json(r, { code: "REFRESH_RETRY" }, 409) : json(r, { accessToken: tok("1", 3), identityReverificationRequired: false })));
  await expect.poll(() => n.quote.length, { timeout: 5000 }).toBe(2);
  expect(n.refresh).toBe(3);
  expect(n.quote).toEqual([`Bearer ${old}`, `Bearer ${tok("1", 3)}`]);
});

test("해외 분석 동의: 예전에 동의한 회원에게만 보이고, 거두면 사라진다 (대기-48 B)", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { memberNo: "M1", memberNm: "Test", email: "t@monowave.test", memberStatusCd: "ACTIVE", loginMethods: [] }));
  const old = { item: "ANALYTICS_OVERSEAS_TRANSFER", agreed: true, changedAt: "2026-12-05T10:00:00" };
  const mail = { item: "ADVERTISING_EMAIL", agreed: false, changedAt: "2026-12-05T10:00:00" };
  let sent: unknown;
  await page.route("**/api/members/me/consents", (r) => (r.request().method() === "PUT" ? ((sent = r.request().postDataJSON()), json(r, { items: [mail] })) : json(r, { items: [mail, old] })));
  await page.goto(`${CUSTOMER}/account`);
  const box = page.getByRole("checkbox", { name: /Transfer abroad for analytics/ });
  await expect(box).toBeChecked();
  await box.uncheck();
  await page.getByRole("button", { name: "Save preferences" }).click();
  await expect(box).toHaveCount(0);
  expect(JSON.stringify(sent)).toContain('"item":"ANALYTICS_OVERSEAS_TRANSFER","agreed":false');
});
