import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";
import { submitLogin } from "../lib/ui";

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
  // 주소와 견적 가운데 어느 것이 먼저 끝날지는 정해져 있지 않다. 두 요청이 모두 옛 토큰으로 나간 뒤에 답한다
  await page.route("**/api/members/me/addresses", async (r) => {
    for (let i = 0; i < 100 && !n.quote.length; i++) await new Promise((ok) => setTimeout(ok, 50));
    return guard(r, { maxCount: 20, items: [] });
  });
  await page.route("**/api/members/orders/quote", (r) => (n.quote.push(r.request().headers().authorization), guard(r, { paymentAmt: 199000, appliedTermsVer: "2026-12-01", items: [] })));
  await page.goto(`${CUSTOMER}/checkout`);
  await expect.poll(() => n.refresh).toBeGreaterThan(1);
  await page.waitForTimeout(700);
  return { n, old };
}

test("토큰이 만료되면 새로 받아 한 번만 다시 보내고, 여러 요청이 함께 만료되어도 한 번만 받는다", async ({ page }) => {
  const { n, old } = await expired(page, (r) => json(r, { accessToken: tok("1", 2), identityReverificationRequired: false }));
  expect(n.refresh).toBe(2);
  // 다른 요청이 먼저 새로 받으면 이 요청은 처음부터 새 토큰으로 나간다. 볼 것은 새 토큰으로 한 번만 가는 것이다
  expect(n.quote.filter((a) => a !== `Bearer ${old}`)).toEqual([`Bearer ${tok("1", 2)}`]);
  expect(n.quote.length).toBeLessThanOrEqual(2);
});

test("다른 탭에서 다른 회원으로 로그인했으면 그 회원의 이름으로 다시 보내지 않는다", async ({ page }) => {
  const { n, old } = await expired(page, (r) => json(r, { accessToken: tok("2", 1), identityReverificationRequired: false }));
  // 뒤의 요청은 다시 보낸 것이 아니라, 새 회원의 체크아웃을 처음부터 그리며 그 회원의 장바구니로 묻는 것이다 (STB-97)
  expect(n.quote.filter((a) => a === `Bearer ${old}`).length).toBeLessThanOrEqual(1);
  expect(n.quote.every((a) => a === `Bearer ${old}` || a === `Bearer ${tok("2", 1)}`)).toBe(true);
});

test("저장하는 순간 다른 탭의 로그인이 다른 회원으로 바뀌어 있으면, 앞 회원의 저장을 새 회원 이름으로 보내지 않는다", async ({ page }) => {
  await memberSession(page);
  let token = tok("1", 1);
  const sent: string[] = [];
  await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: token, identityReverificationRequired: false }));
  const a = (id: number) => ({ deliveryAddressId: id, defaultYn: id === 1, aliasNm: `Place ${id}`, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR" });
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: token === tok("1", 1) ? [a(1), a(2)] : [] }));
  await page.route("**/api/members/me/addresses/2/default", (r) => (sent.push(r.request().headers().authorization), json(r, { code: "UNAUTHORIZED" }, 401)));
  await page.goto(`${CUSTOMER}/account/addresses`);
  await expect(page.getByText("Place 2")).toBeVisible();
  token = tok("2", 1);
  await page.getByRole("radio").nth(1).click();
  await expect(page.getByText("Place 2")).toHaveCount(0);
  expect(sent).toEqual([`Bearer ${tok("1", 1)}`]);
});

test("새로 받지 못하면(로그인이 풀림) 다시 보내지 않고 로그인 창을 연다", async ({ page }) => {
  const { n, old } = await expired(page, (r) => json(r, { code: "REFRESH_TOKEN_INVALID" }, 401));
  // 다른 요청이 먼저 로그인이 풀린 것을 알면 이 요청은 토큰 없이 나갈 수 있다(서버가 401). 볼 것은 다시 보내지 않는 것이다
  expect(n.quote).toHaveLength(1);
  expect([`Bearer ${old}`, undefined]).toContain(n.quote[0]);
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

// 저장하는 자리마다 같은 문구 (STB-37): 409 LOCK_CONFLICT_RETRY는 저장되지 않은 것이라 다시 누르면 된다
const BUSY = "We're handling a lot of orders right now. Please try again in a moment.";
const locked = (r: Route) => json(r, { code: "LOCK_CONFLICT_RETRY" }, 409);
const me = (page: Page, memberNo = "M1") => page.route("**/api/members/me", (r) => json(r, { memberNo, name: memberNo, nickname: memberNo, email: "t@monowave.test", memberStatusCd: "ACTIVE", loginMethods: [] }));

test("요청이 몰려 저장하지 못하면 수신 동의에서도 잠시 뒤 다시 하라고 알린다", async ({ page }) => {
  await memberSession(page);
  await me(page);
  await page.route("**/api/members/me/consents", (r) => (r.request().method() === "PUT" ? locked(r) : json(r, { items: [{ item: "ADVERTISING_EMAIL", agreed: false, changedAt: "2026-12-05T10:00:00" }] })));
  await page.goto(`${CUSTOMER}/account`);
  await page.getByRole("checkbox", { name: /^Email/ }).check();
  await page.getByRole("button", { name: "Save preferences" }).click();
  await expect(page.getByText(BUSY)).toBeVisible();
});

test("요청이 몰려 지우지 못하면 주소록에서도 잠시 뒤 다시 하라고 알린다", async ({ page }) => {
  await memberSession(page);
  await me(page);
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [{ deliveryAddressId: 2, defaultYn: false, aliasNm: "Seoul", recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR" }] }));
  await page.route("**/api/members/me/addresses/2/default", locked);
  await page.goto(`${CUSTOMER}/account/addresses`);
  await page.getByRole("radio").first().click();
  await expect(page.getByText(BUSY)).toBeVisible();
});

// 로그인이 저절로 풀려도 쓰던 반품 신청을 지킨다 (STB-97): 같은 회원에게만, 브라우저 저장소에는 적지 않고
const NOTE = "The left sleeve seam came apart";
async function returnThenExpire(page: Page) {
  await memberSession(page);
  await me(page);
  let token = tok("1", 1), alive = true, sent: unknown = null;
  await page.route("**/api/members/token/refresh", (r) => (alive ? json(r, { accessToken: token, identityReverificationRequired: false }) : json(r, { code: "REFRESH_TOKEN_INVALID" }, 401)));
  await page.route("**/api/members/orders/O1/returns", (r) => {
    if (r.request().method() === "GET") return json(r, { returnBy: "2026-12-30", claims: [], candidates: [{ orderItemNo: "O1-1", styleNm: "Mock Wool Coat", colorNm: "Black", sizeNm: "M", imageUrl: null, returnableQty: 1, restricted: false }] });
    if (!alive) return json(r, { code: "UNAUTHORIZED" }, 401);
    sent = r.request().postDataJSON();
    return json(r, { returnBy: null, claims: [], candidates: [] });
  });
  await page.goto(`${CUSTOMER}/account/orders/O1/return`);
  await page.getByRole("checkbox", { name: /Mock Wool Coat/ }).check();
  await page.getByRole("combobox", { name: "Reason" }).click();
  await page.getByRole("option", { name: "Item is defective or damaged" }).click();
  await page.getByLabel("Tell us more (optional)").fill(NOTE);
  alive = false;
  const submit = page.getByRole("button", { name: "Request return" });
  await submit.click();
  await expect(page.getByRole("dialog", { name: "Sign In" })).toBeVisible();
  await expect(page.getByLabel("Tell us more (optional)")).toBeHidden();
  expect(await page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }))).not.toContain("sleeve");
  return {
    submit, sent: () => sent,
    signIn: async (sub: string) => {
      token = tok(sub, 2); alive = true;
      await me(page, `M${sub}`);
      await page.route("**/api/members/login", (r) => json(r, { accessToken: token, identityReverificationRequired: false }));
      await submitLogin(page, "t@monowave.test", "Test1234!", page.getByRole("dialog", { name: "Sign In" }));
      await expect(page.getByRole("heading", { name: `Welcome M${sub}`, includeHidden: true })).toBeAttached();
    },
  };
}

test("반품을 신청하다 로그인이 풀리면, 다시 로그인한 뒤 쓰던 내용이 그대로 있어 바로 보낼 수 있다", async ({ page }) => {
  const s = await returnThenExpire(page);
  await s.signIn("1");
  await expect(page.getByLabel("Tell us more (optional)")).toHaveValue(NOTE);
  await expect(page.getByRole("checkbox", { name: /Mock Wool Coat/ })).toBeChecked();
  await s.submit.click();
  await expect.poll(() => s.sent()).toMatchObject({ reasonDetail: NOTE, items: [{ orderItemNo: "O1-1", reasonCd: "DEFECTIVE" }] });
});

test("다른 회원이 로그인하면 앞 사람이 쓰던 반품 내용과 이름을 보이지 않는다", async ({ page }) => {
  const s = await returnThenExpire(page);
  await s.signIn("2");
  await expect(page.getByLabel("Tell us more (optional)")).toHaveValue("");
  await expect(page.getByRole("checkbox", { name: /Mock Wool Coat/ })).not.toBeChecked();
  await expect(page.getByText("Welcome M1")).toHaveCount(0);
});

test("체크아웃에서 로그인이 풀린 뒤 다른 회원이 로그인하면 앞 사람이 적던 배송지를 보이지 않는다", async ({ page }) => {
  await memberSession(page);
  await me(page);
  let token = tok("1", 1), alive = true;
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: Date.now() }])));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true }]));
  await page.route("**/api/members/token/refresh", (r) => (alive ? json(r, { accessToken: token, identityReverificationRequired: false }) : json(r, { code: "REFRESH_TOKEN_INVALID" }, 401)));
  const a = { deliveryAddressId: 1, defaultYn: true, aliasNm: "Home", recipientNm: "Test", recipientPhone: "01098765432", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: token === tok("1", 1) ? [a] : [] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, a));
  await page.route("**/api/members/orders/quote", (r) => (alive ? json(r, { paymentAmt: 199000, appliedTermsVer: "2026-12-01", items: [] }) : json(r, { code: "UNAUTHORIZED" }, 401)));
  await page.goto(`${CUSTOMER}/checkout`);
  await expect(page.getByLabel("Phone number*")).toHaveValue(/9876/);
  alive = false;
  // 누르기 전에 다른 요청이 먼저 로그인이 풀린 것을 알아 로그인 창이 뜰 수도 있다. 어느 쪽이든 로그인 창이 떠야 한다
  await page.getByRole("button", { name: "Continue", exact: true }).click({ timeout: 3000 }).catch(() => undefined);
  await expect(page.getByRole("dialog", { name: "Sign In" })).toBeVisible();
  token = tok("2", 1); alive = true;
  await me(page, "M2");
  await page.route("**/api/members/login", (r) => json(r, { accessToken: token, identityReverificationRequired: false }));
  await submitLogin(page, "u@monowave.test", "Test1234!", page.getByRole("dialog", { name: "Sign In" }));
  // 앞 사람의 배송지도, 앞 사람이 담은 장바구니도 이어지지 않는다 (STB-118)
  await expect(page.getByText("There is nothing to check out.")).toBeVisible();
  await expect(page.locator("body")).not.toContainText("01098765432");
});

test("실측표: 고른 컬러에 따로 있으면 그 컬러의 값, 없으면 스타일의 값 (STB-106)", async ({ page }) => {
  await page.goto(`${CUSTOMER}/products/MOCK006?color=NV`);
  await page.getByRole("link", { name: "Size guide" }).click();
  const t = page.getByRole("table", { name: /Garment measurements/ });
  await expect(t.getByRole("row", { name: /^XL/ })).toContainText("66");
  await expect(t).toContainText("Navy");
  await page.getByRole("button", { name: "Cream" }).click();
  await expect(t.getByRole("row", { name: /^XL/ })).toContainText("68");
  await expect(t).not.toContainText("Navy");
});

test("사이즈 안내: 고른 사이즈의 문구만 적힌 그대로 보이고, 한글이면 한국어로 읽게 한다 (사이즈안내-1 A)", async ({ page }) => {
  await page.goto(`${CUSTOMER}/products/MOCK006?color=NV`);
  const s = page.getByRole("region", { name: "Purchase options" });
  await expect(s).not.toContainText("5cm longer");
  await s.getByRole("button", { name: "XL", exact: true }).click();
  await expect(s.getByText("5cm longer than L")).not.toHaveAttribute("lang", /./);
  await s.getByRole("button", { name: "L", exact: true }).click();
  await expect(s).not.toContainText("5cm longer");
  await s.getByRole("button", { name: "Cream" }).click();
  await s.getByRole("button", { name: "XL", exact: true }).click();
  await expect(s.getByText("기본보다 5cm 깁니다")).toHaveAttribute("lang", "ko");
});

test("배송을 확인하고 있는 섬 지역: 결제로 넘어가지 않고 까닭을 알리며, 배송할 수 없다고 단정하지 않는다 (대기-57 A)", async ({ page }) => {
  await memberSession(page);
  await me(page);
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: Date.now() }])));
  await page.route("**/api/products/skus?*", (r) => json(r, [{ skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true }]));
  const a = { deliveryAddressId: 1, defaultYn: true, aliasNm: "Home", recipientNm: "Test", recipientPhone: "01098765432", postalCode: "23100", roadAddr: "Incheon", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [a] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, a));
  await page.route("**/api/members/orders/quote", (r) => (r.request().postData()?.includes("23100") ? json(r, { code: "DELIVERY_AREA_UNVERIFIED" }, 409) : json(r, { paymentAmt: 199000, appliedTermsVer: "2026-12-25", items: [] })));
  await page.goto(`${CUSTOMER}/checkout`);
  await expect(page.getByText("Delivery to some islands may be difficult.")).toBeVisible();
  await expect(page.getByLabel("Phone number*")).toHaveValue("01098765432");
  await page.getByRole("button", { name: "Continue" }).click();
  const alert = page.getByRole("region", { name: "Delivery address" }).getByRole("alert");
  await expect(alert).toContainText("We're still checking whether we can deliver to this area");
  await expect(alert).not.toContainText("can't deliver to");
  await expect(page.getByRole("button", { name: "Continue" })).toBeVisible();
});

test("물건이 오지 않아 닫힌 반품: 코드 대신 까닭과 다시 할 수 있는 길을 보인다 (STB-103)", async ({ page }) => {
  await memberSession(page);
  await me(page);
  await page.route("**/api/members/orders/O1", (r) => json(r, { orderNo: "O1", orderedAt: "2026-11-01T10:00:00", orderStatusCd: "DELIVERED", paymentAmt: 199000, address: {}, items: [], refunds: [], waybills: [], cancelable: false }));
  await page.route("**/api/members/orders/O1/returns", (r) => json(r, { returnBy: null, candidates: [], claims: [{ claimNo: "C1", claimStatusCd: "REJECTED", faultPartyCd: "CUSTOMER", requestedAt: "2026-11-05T10:00:00", withdrawable: false, items: [] }] }));
  await page.goto(`${CUSTOMER}/account/orders/O1`);
  const s = page.getByRole("region", { name: "Returns" });
  await expect(s).toContainText("Closed – item not received");
  await expect(s).toContainText("If you've already sent it, or would like to request a return again, please contact Customer Service.");
  await expect(s).not.toContainText(/reject/i);
});

test("품절 줄이 있는 장바구니도 글자를 읽을 수 있다 (웹접근성, F-185)", async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([11, 12].map((skuId) => ({ skuId, qty: 1, addedAt: "2026-12-24T00:00:00Z" })))));
  await page.route("**/api/products/skus?*", (r) => json(r, [11, 12].map((skuId) => ({ skuId, styleNo: "MOCK001", styleNm: `Mock Wool Coat ${skuId}`, colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, soldOut: skuId === 12, purchasable: skuId === 11 }))));
  await page.goto(`${CUSTOMER}/bag`);
  await expect(page.getByRole("button", { name: "Remove unavailable items" })).toBeVisible();
  // 색으로만 알리지 않는다: 상품명과 옵션은 그대로 읽히고, 값 자리에는 "Unavailable"이 글로 나온다
  const row = (n: number) => page.getByRole("listitem").filter({ has: page.getByRole("button", { name: `Remove Mock Wool Coat ${n}` }) });
  await expect(row(12)).toContainText("Mock Wool Coat 12");
  await expect(row(12)).toContainText("Black");
  await expect(row(12).getByText("Unavailable", { exact: true })).toBeVisible();
  await expect(row(12)).not.toContainText("₩");
  await expect(row(11)).toContainText("₩199,000");
  await expect(row(11)).not.toContainText("Unavailable");
  for (const t of ["Mock Wool Coat 12", "Black", "Unavailable"])
    expect(await row(12).getByText(t, { exact: true }).evaluate((e) => { let o = 1; for (let n: Element | null = e; n; n = n.parentElement) o *= Number(getComputedStyle(n).opacity); return o; }), `${t} 흐림`).toBe(1);
  const axe = await new AxeBuilder({ page }).include("main").withTags(["wcag2a", "wcag2aa", "wcag21aa"]).analyze();
  expect(axe.violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
});

test("소셜 로그인의 작은 창은 로그인을 연장하지 않는다. 원래 창에서 로그인이 바뀌어도 마찬가지다", async ({ page }) => {
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.goto(CUSTOMER);
  await expect(page.getByRole("navigation", { name: "Account and bag" }).getByRole("link", { name: "Sign in" })).toBeAttached();
  const n: string[] = [];
  await page.context().route("**/api/members/token/refresh", (r) => (n.push(r.request().url()), json(r, {}, 401)));
  await page.context().addInitScript(() => { window.close = () => undefined; });   // 창이 바로 닫히지 않게 해 두고 본다
  const opened = page.waitForEvent("popup");
  await page.evaluate(() => void window.open("/auth/callback?provider=NAVER&code=c&state=s", "monowave-social"));
  const win = await opened;
  await expect(win.getByText("Signing you in…").or(win.getByText("You can close this window."))).toBeVisible();
  await page.evaluate(() => localStorage.setItem("monowave.session", "changed"));
  await win.waitForTimeout(800);
  expect(n).toEqual([]);
});
