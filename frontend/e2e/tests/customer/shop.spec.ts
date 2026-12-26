import { fakePostcode, jejuPostcode, test, expect } from "../../lib/fixtures";
import { H, buyableSku, newMember, uniqueDetail } from "../../lib/member";
import { seedBag, submitLogin } from "../../lib/ui";
import { Admin } from "../../lib/admin";

// 고객 05 장바구니 · 07 체크아웃·주문 완료 (IM-842 C)

test("장바구니 쪽: 수량 늘리고 줄이기, 지우면 빈 장바구니", async ({ page }) => {
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await page.goto("/bag");
  const qty = page.getByRole("group", { name: `Quantity of ${sku.name}` }).first();
  const subtotal = page.locator("dl").filter({ has: page.getByText("Subtotal", { exact: true }) }).locator("dd").first();
  await expect(subtotal).toHaveText(/₩[1-9]/); // C34-010·12번: 초기 ₩0이 아니라 가격 조회 완료를 기다린다.
  const unit = Number((await subtotal.innerText()).replace(/[^0-9]/g, ""));
  expect(unit).toBeGreaterThan(0);
  await qty.getByRole("button", { name: "Increase quantity" }).click();
  await expect(qty.getByRole("status").or(qty.locator("output"))).toHaveText("2");
  // 근거: ord_content.py 1차 브라우저 장바구니(OC-366 A·OC-369 A), C34-003 1항 — 수량과 판매가 합계는 브라우저에 보존된다.
  await expect(subtotal).toHaveText(`₩${(unit * 2).toLocaleString("en-US")}`);
  await page.reload();
  await expect(qty.getByRole("status").or(qty.locator("output"))).toHaveText("2");
  await expect(subtotal).toHaveText(`₩${(unit * 2).toLocaleString("en-US")}`);
  await qty.getByRole("button", { name: "Decrease quantity" }).click();
  await expect(qty.getByRole("status").or(qty.locator("output"))).toHaveText("1");
  await expect(subtotal).toHaveText(`₩${unit.toLocaleString("en-US")}`);
  await expect(page.getByText("Estimated total")).toBeVisible();
  await page.getByRole("button", { name: `Remove ${sku.name}` }).click();
  await expect(page.getByRole("main").getByText("Your bag is empty.")).toBeVisible();
  await page.reload();
  await expect(page.getByRole("main").getByText("Your bag is empty.")).toBeVisible();
});

test("로그인 전 Proceed to secure checkout → 로그인 팝업 → 로그인하면 체크아웃 쪽", async ({ page, browser }) => {
  const ctx = await browser.newContext({ baseURL: test.info().project.use.baseURL });
  const m = await newMember(ctx.request);
  await ctx.close();
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await page.goto("/bag");
  await page.getByRole("link", { name: "Proceed to secure checkout" }).click();
  const popup = page.locator("dialog[open]");
  await submitLogin(page, m.email, m.password, popup);
  await expect(page).toHaveURL(/\/checkout$/);
  await expect(page.getByRole("heading", { name: "Checkout" })).toBeVisible();
});

async function fillAddress(page: import("@playwright/test").Page) {
  await page.getByLabel("Recipient*").fill("테스트 받는 사람");
  await page.getByLabel("Phone number*").fill("010-1234-5678");
  await page.getByLabel("Street address*").click();
  await page.locator("dialog[open]").getByRole("button", { name: "테스트 주소 고르기" }).click();
  await expect(page.getByLabel("Zip code*")).toHaveValue("06236");
  await page.getByLabel("Apt, suite or floor*").fill(uniqueDetail());
  await page.getByRole("button", { name: "Continue" }).click();
}

async function agreeAndPay(page: import("@playwright/test").Page) {
  await page.getByLabel(/I have checked the items/).check();
  await page.getByLabel(/I agree to the Terms of Service/).check();
  await page.getByRole("button", { name: /Pay now/ }).click();
  const pg = page.locator("dialog[open]").filter({ hasText: "Demo PG" });
  await expect(pg).toBeVisible();
  return pg;
}

test("체크아웃: 배송지(우편번호 찾기) → 결제 수단·동의 → 데모 PG 결제 → 주문 완료 → 주문 상세", async ({ page }) => {
  const member = await newMember(page.request);
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await page.goto("/checkout");
  await fillAddress(page);
  await page.getByLabel("Kakao Pay").check();
  const created = page.waitForResponse(r => r.request().method() === "POST" && r.url().endsWith("/api/members/orders"));
  const paymentStarted = page.waitForResponse(r => r.request().method() === "POST" && /\/api\/members\/orders\/[^/]+\/payments$/.test(r.url()));
  const pg = await agreeAndPay(page);
  const createdResponse = await created;
  expect(createdResponse.ok()).toBe(true);
  const createdOrder = await createdResponse.json() as { orderNo: string };
  const expectedPaymentAmt = createdResponse.request().postDataJSON().expectedPaymentAmt as number;
  const started = await paymentStarted;
  expect(started.ok()).toBe(true);
  expect((await started.json()).requestAmt).toBe(expectedPaymentAmt);
  const a = await Admin.open();
  const stockPage = await a.call<{ items: { STOCK_ID: number; SKU_ID: number }[] }>("GET", `/api/admin/stocks?styleNo=${sku.styleNo}&size=500`);
  const stocks = stockPage.items.filter(x => Number(x.SKU_ID) === sku.skuId);
  expect(stocks.length).toBeGreaterThan(0);
  const commitments = async () => {
    const all = await Promise.all(stocks.map(x => a.call<{ items: { ORDER_NO: string; STOCK_COMMITMENT_STATUS_CD: string; REMAINING_COMMITTED_QTY: number }[] }>("GET", `/api/admin/stocks/${x.STOCK_ID}/commitments`)));
    return all.flatMap(x => x.items).filter(x => x.ORDER_NO === createdOrder.orderNo && Number(x.REMAINING_COMMITTED_QTY) > 0);
  };
  // 근거: inv_content.py 3-2 A·2-3 C — 결제 대기는 예약 1개, 승인 뒤에는 같은 주문의 할당 1개다.
  const reserved = await commitments();
  expect(reserved.map(x => x.STOCK_COMMITMENT_STATUS_CD)).toEqual(["RESERVED"]);
  expect(reserved.reduce((n, x) => n + Number(x.REMAINING_COMMITTED_QTY), 0)).toBe(1);
  await pg.getByRole("button", { name: /^Pay / }).click();
  await expect(page.getByText("Thank you!")).toBeVisible();
  await expect(page.getByRole("main").getByText("Order confirmation").first()).toBeVisible();
  const orderNo = (await page.getByText(/\d{8}-[A-Z0-9]{6}/).first().textContent())!.match(/\d{8}-[A-Z0-9]{6}/)![0];
  expect(orderNo).toBe(createdOrder.orderNo);
  const detail = await page.request.get(`/api/members/orders/${orderNo}`, { headers: { ...H, Authorization: `Bearer ${member.token}` } });
  expect(detail.ok()).toBe(true);
  // 근거: ord_content.py 결제 금액·6-4 A — 저장된 결제액은 주문서 동의 금액과 같다.
  expect((await detail.json()).paymentAmt).toBe(expectedPaymentAmt);
  const allocated = await commitments();
  expect(allocated.map(x => x.STOCK_COMMITMENT_STATUS_CD)).toEqual(["ALLOCATED"]);
  expect(allocated.reduce((n, x) => n + Number(x.REMAINING_COMMITTED_QTY), 0)).toBe(1);
  // 주문한 SKU는 장바구니에서 빠짐 (IM-493 A)
  await expect(page.getByRole("button", { name: /Bag \(0\)/ }).first()).toBeAttached();
  await page.goto(`/account/orders/${orderNo}`);
  await expect(page.getByText(orderNo).first()).toBeVisible();
  // 주문 행에 기기 OS가 남음 (IM-910 A, 브라우저 userAgent로 판단)
  const os = await page.evaluate(() => navigator.userAgent);
  const want = /iPhone|iPad|iPod/.test(os) ? "IOS" : /Android/.test(os) ? "ANDROID" : /Mac OS X|Macintosh/.test(os) ? undefined : /Windows/.test(os) ? "WINDOWS" : "OTHER";
  try {
    const d = await a.call<{ order: { OS_CD: string | null } }>("GET", `/api/admin/orders/${orderNo}`, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });
    if (want) expect(d.order.OS_CD).toBe(want);
    else expect(["MACOS", "IOS"]).toContain(d.order.OS_CD);   // 맥 UA는 터치 지점 수로 iPad와 가림
  } finally {
    await a.close();
  }
});

test("체크아웃: 제주 주소는 Continue에서 서버가 거절하고 주문이 생기지 않으며, 서울 주소로 바꾸면 이어 간다 (IM-993)", async ({ page }) => {
  await jejuPostcode(page);
  const m = await newMember(page.request);
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await page.goto("/checkout");
  await page.getByLabel("Recipient*").fill("테스트 받는 사람");
  await page.getByLabel("Phone number*").fill("010-1234-5678");
  await page.getByLabel("Street address*").click();
  await page.locator("dialog[open]").getByRole("button", { name: "테스트 주소 고르기" }).click();
  await expect(page.getByLabel("Zip code*")).toHaveValue("63122");
  await page.getByLabel("Apt, suite or floor*").fill(uniqueDetail());
  const quoted = page.waitForResponse((r) => r.url().endsWith("/orders/quote") && !!r.request().postDataJSON().postalCode);
  await page.getByRole("button", { name: "Continue" }).click();
  const res = await quoted;
  expect([res.status(), (await res.json()).code]).toEqual([409, "DELIVERY_AREA_NOT_SUPPORTED"]);
  await expect(page.getByRole("alert").filter({ hasText: "We can't deliver to this address yet" })).toBeVisible();
  await expect(page.getByRole("button", { name: /Pay now/ })).toHaveCount(0);
  const orders = await page.request.get("/api/members/orders", { headers: { "X-Sales-Channel": "PC", Authorization: `Bearer ${m.token}` } });
  expect(await orders.json()).toEqual([]);

  // 우편번호 스크립트는 한 번 읽으면 남으므로 쪽을 다시 열어 서울 주소로
  await fakePostcode(page);
  await page.reload();
  await fillAddress(page);
  await expect(page.getByRole("button", { name: /Pay now/ })).toBeVisible();
});

test("체크아웃: 데모 PG에서 Cancel → 결제 취소 안내, 주문 목록의 Pay now로 다시 결제", async ({ page }) => {
  await newMember(page.request);
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await page.goto("/checkout");
  await fillAddress(page);
  const pg = await agreeAndPay(page);
  await pg.getByRole("button", { name: "Cancel" }).click();
  await expect(page.getByText("Payment canceled. You can try again.")).toBeVisible();
  await page.goto("/account/orders");
  await expect(page.getByRole("main").getByText("Awaiting payment").first()).toBeVisible();
  await page.getByRole("main").getByRole("link").filter({ hasText: /\d{8}-/ }).first().click();
  await expect(page).toHaveURL(/\/account\/orders\/\d{8}-/);
  await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
  const choose = page.locator("dialog[open]").filter({ hasText: "Pay for your order" });
  // 쪽이 막 뜬 직후(하이드레이션 전) 누르면 반응이 없어 창이 뜰 때까지 다시 누른다
  await expect(async () => {
    await page.getByRole("button", { name: "Pay now" }).click();
    await expect(choose).toBeVisible({ timeout: 2000 });
  }).toPass();
  await choose.getByLabel("Credit or debit card").check();   // 데모 PG 라우팅은 카드·카카오페이만 (나머지 간편결제는 결제 시작이 실패, 사용자에게 알림)
  await choose.getByRole("button", { name: /Continue to pay/ }).click();
  const pg2 = page.locator("dialog[open]").filter({ hasText: "Demo PG" });
  await pg2.getByRole("button", { name: /^Pay / }).click();
  await expect(page.getByRole("main").getByText("Preparing").first()).toBeVisible();
});

test("체크아웃: 결제 시작 응답이 끊겨도 같은 요청 키로 다시 보내 결제가 하나만 생김 (STB-37)", async ({ page }) => {
  await newMember(page.request);
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  const keys: string[] = [];
  await page.route("**/api/members/orders/*/payments", async (route) => {
    keys.push((await route.request().allHeaders())["idempotency-key"]);
    if (keys.length > 1) return route.continue();
    await route.fetch();   // 서버는 결제를 만들었는데 응답만 못 받은 상황
    await route.abort();
  });
  await page.goto("/checkout");
  await fillAddress(page);
  await page.getByLabel(/I have checked the items/).check();
  await page.getByLabel(/I agree to the Terms of Service/).check();
  const pay = page.getByRole("button", { name: /Pay now/ });
  await pay.click();
  await expect(page.getByRole("main").getByRole("alert")).toBeVisible();
  const started = page.waitForResponse((r) => /\/orders\/[^/]+\/payments$/.test(r.url()));
  await pay.click();
  const r = await started;
  expect(r.status()).toBe(200);   // 새로 만들었으면 201, 같은 키 재요청이면 200
  expect(keys).toHaveLength(2);
  expect(keys[1]).toBe(keys[0]);
  await expect(page.locator("dialog[open]").filter({ hasText: "Demo PG" })).toBeVisible();
});

test("체크아웃: 로그인 토큰이 만료된 채 결제를 눌러도 새로 받아 이어 가고, 두 번 눌러도 주문은 하나 (STB-95·STB-94)", async ({ page }) => {
  await newMember(page.request);
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  const orders: { key: string; status: number }[] = [];
  let refresh = 0;
  page.on("request", (r) => { if (r.url().endsWith("/api/members/token/refresh")) refresh++; });
  // 첫 주문 요청만 쓸 수 없는 토큰으로 바꿔 보낸다: 서버가 실제로 401을 준다
  await page.route("**/api/members/orders", async (route) => {
    const h = await route.request().allHeaders();
    const res = await route.fetch(orders.length === 0 ? { headers: { ...h, authorization: "Bearer expired" } } : undefined);
    orders.push({ key: h["idempotency-key"], status: res.status() });
    await route.fulfill({ response: res });
  });
  await page.goto("/checkout");
  await fillAddress(page);
  await page.getByLabel(/I have checked the items/).check();
  await page.getByLabel(/I agree to the Terms of Service/).check();
  const before = refresh;
  await page.getByRole("button", { name: /Pay now/ }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  await expect(page.locator("dialog[open]").filter({ hasText: "Demo PG" })).toBeVisible();
  expect(orders.map((o) => o.status)).toEqual([401, 201]);
  expect(orders[1].key).toBe(orders[0].key);
  expect(refresh - before).toBe(1);
  await page.unroute("**/api/members/orders");
  await page.goto("/account/orders");
  await expect(page.getByText(/\d{8}-[A-Z0-9]{6}/)).toHaveCount(1);
});
