import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";
import { alertCreated, alertKeys, alertPage, errors, noAlerts, noWishes, wishes, wishPage, wishPage2 } from "./wishlist.data";

// 찜과 상품 알림 화면 (29번, IM-1560~1563 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
// 실행: MOCK_WISHLIST=on MOCK_ONLY=customer npx playwright test -c playwright.mock.config.ts wishlist
test.skip(process.env.MOCK_WISHLIST !== "on", "MOCK_WISHLIST=on일 때만 (찜과 알림을 켜서 빌드)");

type Reply = readonly [number, unknown];
type Log = { method: string; path: string; body: Record<string, unknown> | null }[];
/** 로그인한 회원. 찜한 컬러와 신청은 요청대로 바뀐다. fail이 답을 주면 그 답 */
async function member(page: Page, o: { wished?: number[]; fail?: (l: Log[number]) => Reply | "drop" | undefined; list?: (r: Route) => unknown; alerts?: unknown; alertKeys?: unknown; settings?: { restock?: boolean; launch?: boolean } } = {}) {
  const log: Log = [], set = new Set(o.wished ?? []);
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji", memberStatusCd: "ACTIVE" }));
  await page.route("**/api/members/me/wishlist**", (r) => (o.list ? o.list(r) : json(r, r.request().url().includes("cursor") ? wishPage2 : wishPage)) as Promise<void>);
  await page.route("**/api/members/me/wishlist/*", async (r) => {
    const q = r.request(), last = q.url().split("/").pop()!;
    if (last === "keys") return json(r, { styleColorIds: [...set] });
    const l = { method: q.method(), path: last, body: q.postDataJSON() };
    log.push(l);
    const bad = o.fail?.(l);
    if (bad === "drop") return r.abort("connectionreset");
    if (bad) return json(r, bad[1], bad[0]);
    if (l.method === "PUT") set.add(Number(last));
    else set.delete(Number(last));
    return l.method === "PUT" ? json(r, { wishlistItemId: 1 }) : r.fulfill({ status: 204 });
  });
  let settings = { restock: true, launch: true, rowVersion: 3, ...o.settings };
  await page.route("**/api/members/me/notification-settings", (r) => {
    if (r.request().method() === "GET") return json(r, settings);
    const l = { method: "PUT", path: "settings", body: r.request().postDataJSON() };
    log.push(l);
    const bad = o.fail?.(l);
    if (bad && bad !== "drop") return json(r, bad[1], bad[0]);
    settings = { ...l.body, rowVersion: settings.rowVersion + 1 };
    return json(r, settings);
  });
  await page.route("**/api/members/me/product-alerts**", (r) => {
    if (r.request().method() === "GET") return json(r, o.alerts ?? alertPage);
    const l = { method: "POST", path: "alerts", body: r.request().postDataJSON() };
    log.push(l);
    const bad = o.fail?.(l);
    return bad && bad !== "drop" ? json(r, bad[1], bad[0]) : json(r, alertCreated, 201);
  });
  await page.route("**/api/members/me/product-alerts/*", (r) => {
    if (r.request().method() === "GET") return json(r, o.alertKeys ?? { restock: [], launch: [] });
    log.push({ method: "DELETE", path: r.request().url().split("/").pop()!, body: null });
    return r.fulfill({ status: 204 });
  });
  return log;
}
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}
const save = (page: Page, name: string | RegExp) => page.getByRole("main").getByRole("button", { name });
const row = (page: Page, name: string) => page.getByRole("main").getByRole("article").filter({ has: page.getByRole("heading", { name }) });

test("[가짜 응답] 카드에서 찜하면 상세와 다른 탭도 찜한 상태이고, 상세에서 지우면 카드도 지워진다", async ({ page, context }) => {
  const log = await member(page);
  await page.goto(`${CUSTOMER}/category?sort=PRICE_ASC`);
  const card = save(page, "Save Blue Knit, Blue to wishlist");
  await expect(card).toHaveAttribute("aria-pressed", "false");
  const other = await context.newPage();
  await member(other, { wished: [2] }); // 다른 탭은 알림을 받으면 서버에 다시 묻는다
  await other.goto(`${CUSTOMER}/category?sort=PRICE_ASC`);
  await expect(save(other, "Save Blue Knit, Blue to wishlist")).toHaveAttribute("aria-pressed", "true");
  await card.click();
  await expect(card).toHaveAttribute("aria-pressed", "true");
  await expect(page.getByText("Saved to your wishlist.")).toBeVisible();
  expect(log).toEqual([{ method: "PUT", path: "2", body: { source: "PRODUCT_LIST", preferredSkuId: null } }]);
  await clean(page);

  await row(page, "Blue Knit").getByRole("heading").getByRole("link").click();
  await expect(page).toHaveURL(/MOCK002/);
  const detail = page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: /^Saved? to wishlist/ });
  await expect(detail).toHaveAttribute("aria-pressed", "true");
  await detail.click();
  await expect(detail).toHaveAttribute("aria-pressed", "false");
  await page.goBack();
  await expect(card).toHaveAttribute("aria-pressed", "false");
});

test("[가짜 응답] 다른 탭에서 찜하면 이 탭의 카드도 바뀐다", async ({ page, context }) => {
  let saved: number[] = [];
  const open = async (p: Page) => {
    await member(p);
    await p.route("**/api/members/me/wishlist/keys", (r) => json(r, { styleColorIds: saved }));
    await p.goto(`${CUSTOMER}/category?sort=PRICE_ASC`);
    await expect(save(p, /^Save Blue Knit/)).toHaveAttribute("aria-pressed", "false");
  };
  await open(page);
  const other = await context.newPage();
  await open(other);
  await expect.poll(async () => other.evaluate(() => document.readyState)).toBe("complete");
  saved = [2];
  await save(other, /^Save Blue Knit/).click();
  await expect(save(page, /^Save Blue Knit/)).toHaveAttribute("aria-pressed", "true");
});

test("[가짜 응답] 찜 실패: 표시를 되돌리고 알린다. 빠르게 두 번 눌러도 한 번만 보낸다", async ({ page }) => {
  let bad = true;
  const log = await member(page, { fail: () => (bad ? [500, {}] : undefined) });
  await page.goto(`${CUSTOMER}/category?sort=PRICE_ASC`);
  const card = save(page, /^Save Blue Knit/);
  await expect(card).toHaveAttribute("aria-pressed", "false");
  await card.click();
  await expect(page.getByText("Something went wrong. Please try again.")).toBeVisible();
  await expect(card).toHaveAttribute("aria-pressed", "false");
  bad = false;
  await card.evaluate((b: HTMLElement) => (b.click(), b.click()));
  await expect(card).toHaveAttribute("aria-pressed", "true");
  expect(log).toHaveLength(2);
});

test("[가짜 응답] 로그아웃이면 찜 대신 로그인 창 (로그인 여부를 알기 전에 눌러도)", async ({ page }) => {
  await page.route("**/api/members/token/refresh", async (r) => (await new Promise((f) => setTimeout(f, 1500)), json(r, { code: "UNAUTHORIZED" }, 401)));
  await page.goto(`${CUSTOMER}/category?sort=PRICE_ASC`);
  await save(page, /^Save Blue Knit/).click();
  await expect(page.getByRole("dialog")).toContainText(/sign in/i);
});

test("[가짜 응답] 찜 목록: 상태마다 다른 단추, 지우고 되돌리기, 겹치지 않는 더 보기", async ({ page }) => {
  const log = await member(page, { wished: Object.values(wishes).map((w) => w.styleColorId) });
  await page.goto(`${CUSTOMER}/account/wishlist`);
  await expect(page.getByText("9 items")).toBeVisible();
  await expect(row(page, "Lambswool Crewneck").getByRole("button", { name: "Add to Bag" })).toBeEnabled();
  await expect(row(page, "Wool Coat").getByRole("button", { name: /^Notify me when it's back/ })).toBeVisible();
  await expect(row(page, "Pleated Skirt")).toContainText("-18%");
  await expect(row(page, "Linen Shirt").getByRole("button", { name: /^Notify me at launch/ })).toBeVisible();
  await expect(row(page, "Checked Scarf")).toContainText("No longer on sale");
  // 좁은 카드에서 단추의 글이 밖으로 나가지 않는다
  for (const b of await page.getByRole("main").getByRole("article").getByRole("button").all()) expect(await b.evaluate((x) => x.scrollHeight - x.clientHeight)).toBeLessThanOrEqual(1);
  await expect(row(page, "Old Cardigan")).toContainText("No longer available");
  await clean(page);
  await page.getByRole("button", { name: "Load more" }).click();
  await expect(row(page, "Striped Scarf")).toBeVisible();
  await expect(row(page, "Old Cardigan")).toHaveCount(1);

  await save(page, /^Save Wool Coat/).click();
  await expect(row(page, "Wool Coat")).toHaveCount(0);
  await expect(page.getByText("8 items")).toBeVisible();
  await expect(save(page, /^Save Loafer Bag/)).toBeFocused();
  await page.getByRole("button", { name: /^Undo/ }).click();
  await expect(row(page, "Wool Coat")).toBeVisible();
  expect(log.at(-1)).toEqual({ method: "PUT", path: "1205", body: { source: "PRODUCT_DETAIL", preferredSkuId: 5530 } });
  await row(page, "Old Cardigan").getByRole("button", { name: /^Remove/ }).click();
  await expect(row(page, "Old Cardigan")).toHaveCount(0);
  await expect(page.getByRole("button", { name: /^Undo/ })).toHaveCount(0); // 내려간 상품은 다시 찜할 수 없다
});

test("[가짜 응답] 찜 목록: 읽지 못함 → 다시, 빈 목록", async ({ page }) => {
  let down = true;
  await member(page, { list: (r) => (down ? json(r, {}, 500) : json(r, noWishes)) });
  await page.goto(`${CUSTOMER}/account/wishlist`);
  await expect(page.getByRole("alert").filter({ hasText: "couldn't be loaded" })).toBeVisible();
  down = false;
  await page.getByRole("button", { name: "Try again" }).click();
  await expect(page.getByText("You haven't saved anything yet.")).toBeVisible();
  await clean(page);
});

test("[가짜 응답] 재입고 알림: 품절 사이즈마다 따로 신청하고 취소한다", async ({ page }) => {
  const log = await member(page);
  await page.goto(`${CUSTOMER}/products/MOCK002`);
  const buy = page.getByRole("region", { name: "Purchase options" });
  await buy.getByRole("button", { name: "XXL (sold out)" }).click();
  await expect(buy.getByText("This size is sold out")).toBeVisible();
  await expect(buy.getByRole("group", { name: "Quantity" })).toHaveCount(0);
  await buy.getByRole("button", { name: /^Notify me when it's back/ }).click();
  const box = page.getByRole("dialog");
  await expect(box).toContainText("Blue, XXL");
  await expect(box).toContainText("It doesn't reserve the item");
  await box.getByRole("button", { name: "Turn on alert" }).click();
  await expect(buy.getByText("Alert is on until Mar 25, 2027.")).toBeVisible();
  expect(log).toEqual([{ method: "POST", path: "alerts", body: { type: "RESTOCK", skuId: 22, source: "PRODUCT_DETAIL" } }]);
  await clean(page);
  await buy.getByRole("button", { name: "M", exact: true }).click(); // 살 수 있는 사이즈는 그대로 장바구니
  await expect(buy.getByRole("button", { name: "Add to Bag" })).toBeVisible();
  await buy.getByRole("button", { name: "XXL (sold out)" }).click();
  await buy.getByRole("button", { name: /^Alert is on · Cancel/ }).click();
  await expect(buy.getByText("Your alert is canceled.")).toBeVisible();
  expect(log.at(-1)).toEqual({ method: "DELETE", path: "95", body: null });
});

for (const [name, reply, text, buyable] of [
  ["그사이 들어옴", errors.notSoldOut, "Good news, this size is back in stock.", true],
  ["품절이 아니지만 살 수도 없음", errors.notSoldOut, "Alerts aren't available for this size right now.", false],
  ["한도", errors.limit, "You've reached the limit", false],
  ["탈퇴 유예", errors.leaving, "scheduled for deletion", false],
] as const)
  test(`[가짜 응답] 재입고 알림 거절: ${name}`, async ({ page }) => {
    await member(page, { fail: () => reply });
    await page.route("**/api/products/skus?**", (r) => json(r, [{ skuId: 22, purchasable: buyable }]));
    await page.goto(`${CUSTOMER}/products/MOCK002`);
    await page.getByRole("button", { name: "XXL (sold out)" }).click();
    await page.getByRole("button", { name: /^Notify me when it's back/ }).click();
    await page.getByRole("dialog").getByRole("button", { name: "Turn on alert" }).click();
    await expect(page.getByRole("dialog").getByRole("alert")).toContainText(text);
  });

test("[가짜 응답] 발매 알림: 사이즈를 고르지 않고 컬러로 신청한다", async ({ page }) => {
  const log = await member(page);
  await page.goto(`${CUSTOMER}/products/MOCK004`);
  await page.getByRole("button", { name: /^Notify me at launch/ }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Turn on alert" }).click();
  await expect(page.getByRole("button", { name: /^Launch alert is on · Cancel/ })).toBeVisible();
  expect(log[0].body).toEqual({ type: "LAUNCH", styleColorId: 1208, source: "PRODUCT_DETAIL" });
});

test("[가짜 응답] 내 알림: 상태마다 다른 글, 취소는 묻고 나서, 다시 신청", async ({ page }) => {
  const log = await member(page, { alertKeys });
  await page.goto(`${CUSTOMER}/account/alerts`);
  const item = (n: string) => page.getByRole("article").filter({ has: page.getByRole("heading", { name: n }) });
  await expect(item("Lambswool Crewneck")).toContainText("Waiting · Requested on Dec 25, 2026 · Ends on Mar 25, 2027");
  await expect(item("Linen Shirt")).not.toContainText("Ends on");
  await expect(item("Wool Coat")).toContainText("Sending your message");
  await expect(item("Loafer Bag")).toContainText("Sent on Dec 24, 2026");
  await expect(item("Loafer Bag").getByRole("button", { name: /^Ask again/ })).toHaveCount(0);
  await expect(item("Striped Scarf")).toContainText("We couldn't reach you.");
  await expect(item("Old Cardigan").getByRole("heading").getByRole("link")).toHaveCount(0);
  await clean(page);
  await item("Lambswool Crewneck").getByRole("button", { name: /^Cancel/ }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Keep it" }).click();
  expect(log).toHaveLength(0);
  await item("Lambswool Crewneck").getByRole("button", { name: /^Cancel/ }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Cancel alert" }).click();
  await expect(page.getByText("Your alert is canceled.")).toBeVisible();
  await item("Pleated Skirt").getByRole("button", { name: /^Ask again/ }).click();
  await expect(page.getByText("Alert is on again.")).toBeVisible();
  expect(log).toEqual([{ method: "DELETE", path: "88", body: null }, { method: "POST", path: "alerts", body: { type: "RESTOCK", skuId: 5530, source: "PRODUCT_DETAIL" } }]);
});

test("[가짜 응답] 내 알림이 없음", async ({ page }) => {
  await member(page, { alerts: noAlerts });
  await page.goto(`${CUSTOMER}/account/alerts`);
  await expect(page.getByText("You don't have any product alerts.")).toBeVisible();
});

test("[가짜 응답] 장바구니의 품절 줄에서 알림을 신청한다", async ({ page }) => {
  const log = await member(page);
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 22, qty: 1, addedAt: "2026-12-25T00:00:00Z" }])));
  await page.route("**/api/products/skus?**", (r) => json(r, [{ skuId: 22, styleNo: "MOCK002", styleNm: "Blue Knit", colorCd: "BL", colorDisplayNm: "Blue", sizeCd: "XXL", salePriceAmt: 85000, saleState: "ON_SALE", soldOut: true, purchasable: false, sizes: [] }]));
  await page.route("**/api/products/delivery-policy", (r) => json(r, { baseDeliveryFeeAmt: 3000, freeShippingThresholdAmt: 50000, returnDeliveryFeeAmt: 3000, withdrawalDays: 7 }));
  await page.goto(`${CUSTOMER}/bag`);
  await page.getByRole("button", { name: /^Notify me when it's back/ }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Turn on alert" }).click();
  await expect(page.getByRole("status").filter({ hasText: "Alert is on until" })).toBeVisible();
  expect(log[0].body).toEqual({ type: "RESTOCK", skuId: 22, source: "CART" });
  await clean(page);
});

test("[가짜 응답] 찜한 뒤 내린 금액: 할인율과 따로 글로, 내린 것만 보기", async ({ page }) => {
  const asked: string[] = [];
  await member(page, { list: (r) => (asked.push(new URL(r.request().url()).search), json(r, r.request().url().includes("dropped=true") ? { items: [wishes.discounted], nextCursor: null, totalCount: 1 } : wishPage)) });
  await page.goto(`${CUSTOMER}/account/wishlist`);
  const skirt = row(page, "Pleated Skirt");
  await expect(skirt).toContainText("₩40,000 less than when you saved it");
  await expect(skirt).toContainText("Saved at ₩129,000 on Dec 1, 2026");
  await expect(skirt).toContainText("-18%"); // 이전 20일 최저가(109,000원)와 견준 값 그대로
  await expect(row(page, "Lambswool Crewneck")).not.toContainText("when you saved it");
  await clean(page);
  const only = page.getByRole("checkbox", { name: "Price dropped" });
  await only.check();
  await expect(page.getByRole("main").getByRole("article")).toHaveCount(1);
  await expect(only).toBeChecked();
  await expect(only).toBeFocused();
  expect(asked.at(-1)).toBe("?dropped=true");
});

test("[가짜 응답] 찜한 상품의 가격 인하 알림: 처음은 꺼짐, 아직 보내지 않는다고 알리고, 상품마다 켜고 끈다", async ({ page }) => {
  await member(page);
  const sent: string[] = [];
  let bad: Reply | undefined;
  await page.route("**/api/members/me/wishlist/*/price-alert", (r) => (sent.push(`${r.request().method()} ${new URL(r.request().url()).pathname.split("/")[5]}`), bad ? json(r, bad[1], bad[0]) : r.fulfill({ status: 204 })));
  await page.goto(`${CUSTOMER}/account/wishlist`);
  const skirt = row(page, "Pleated Skirt");
  // 서버가 켤 수 있다고 한 줄에만 단추가 있다 (찜할 때의 값을 모르는 줄에는 없다)
  await expect(page.getByRole("button", { name: /^Email me if the price drops/ })).toHaveCount(1);
  const ask = skirt.getByRole("button", { name: /^Email me if the price drops/ });
  const dialog = page.getByRole("dialog", { name: "Email me if the price drops" });
  // 동의가 없으면 켜지지 않고 동의 자리로 안내한다
  bad = [409, { code: "MARKETING_CONSENT_REQUIRED" }];
  await ask.click();
  await expect(dialog).toContainText("We aren't sending these emails yet.");
  await clean(page);
  await dialog.getByRole("button", { name: "Turn on alert" }).click();
  await expect(dialog.getByRole("alert")).toContainText("Turn on marketing by email");
  await expect(dialog.getByRole("button", { name: "Communication Preferences" })).toBeVisible();
  await dialog.getByRole("button", { name: "Close" }).click();
  await expect(ask).toBeVisible();
  // 실패하면 꺼진 그대로
  bad = [500, {}];
  await ask.click();
  await dialog.getByRole("button", { name: "Turn on alert" }).click();
  await expect(dialog.getByRole("alert")).toBeVisible();
  bad = undefined;
  await dialog.getByRole("button", { name: "Turn on alert" }).click();
  const off = skirt.getByRole("button", { name: /^Price drop alert is on · Turn off/ });
  await expect(off).toBeVisible();
  await expect(skirt).toContainText("Your request is saved for when we start.");
  await off.click();
  await expect(ask).toBeVisible();
  await expect(skirt).toContainText("Price drop alert is off.");
  const id = String(wishes.discounted.styleColorId);
  expect(sent).toEqual([`PUT ${id}`, `PUT ${id}`, `PUT ${id}`, `DELETE ${id}`]);
});

test("[가짜 응답] 광고 이메일을 거부하면 켜 둔 가격 알림은 남고, 쉬는 까닭을 알린다", async ({ page }) => {
  await member(page, { list: (r) => json(r, { items: [{ ...wishes.discounted, priceAlert: true }], nextCursor: null, totalCount: 1, priceAlertSending: true, emailMarketingAgreed: false }) });
  await page.goto(`${CUSTOMER}/account/wishlist`);
  const skirt = row(page, "Pleated Skirt");
  await expect(skirt.getByRole("button", { name: /^Price drop alert is on/ })).toBeVisible();
  await expect(skirt).toContainText("Paused, because marketing emails are off.");
  await expect(skirt.getByRole("link", { name: "Communication Preferences" })).toHaveAttribute("href", "/account#preferences");
  await clean(page);
});

test("[가짜 응답] 알림을 종류마다 쉰다: 신청은 남고, 다시 켤 때 지난 알림은 오지 않는다고 알린다", async ({ page }) => {
  let bad: Reply | undefined;
  const log = await member(page, { fail: () => bad });
  await page.goto(`${CUSTOMER}/account/alerts`);
  const restock = page.getByRole("checkbox", { name: "Back in stock" });
  await expect(restock).toBeChecked();
  const rows = await page.getByRole("main").getByRole("article").count();
  await restock.click();
  await expect(restock).not.toBeChecked();
  await expect(page.getByText("Back in stock alerts are paused. Your list stays as it is.")).toBeVisible();
  expect(log).toEqual([{ method: "PUT", path: "settings", body: { restock: false, launch: true, rowVersion: 3 } }]);
  await expect(page.getByRole("main").getByRole("article")).toHaveCount(rows);
  await expect(page.getByText("Paused. Turn on back in stock alerts to get this.").first()).toBeVisible();
  await expect(page.getByText("Paused. Turn on launch alerts")).toHaveCount(0);
  await clean(page);
  await restock.click();
  await expect(page.getByText("We won't send the ones you missed while they were off.")).toBeVisible();
  bad = [409, { code: "ROW_VERSION_CONFLICT" }];
  await page.getByRole("checkbox", { name: "Launch" }).click();
  await expect(page.getByText("This was changed on another device. Please check again.")).toBeVisible();
  await expect(page.getByRole("checkbox", { name: "Launch" })).toBeChecked();
});

test("[가짜 응답] 쉬는 중에 새로 신청하면 알리고 함께 켠다", async ({ page }) => {
  let first = true; // 처음 켤 때는 다른 기기에서 바뀐 것으로: 다시 읽고 한 번 더 켠다
  const log = await member(page, { settings: { restock: false }, fail: (l) => (l.path === "settings" && first ? ((first = false), [409, { code: "ROW_VERSION_CONFLICT" }]) : undefined) });
  await page.goto(`${CUSTOMER}/products/MOCK002`);
  await page.getByRole("button", { name: /XXL/ }).click();
  await page.getByRole("main").getByRole("button", { name: /^Notify me when it's back/ }).click();
  await expect(page.getByText("Turning this on will switch them back on.")).toBeVisible();
  await page.getByRole("button", { name: "Turn on alert" }).click();
  await expect(page.getByText(/Alert is on/).first()).toBeVisible();
  expect(log.map((l) => l.path)).toEqual(["settings", "settings", "alerts"]);
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir || !info.project.name.startsWith("chromium"));
  await member(page, { wished: Object.values(wishes).map((w) => w.styleColorId), alertKeys });
  for (const [name, path, ready] of [["찜목록", "account/wishlist", "9 items"], ["내알림", "account/alerts", "Sending your message"]]) {
    await page.goto(`${CUSTOMER}/${path}`);
    await expect(page.getByText(ready)).toBeVisible();
    await page.screenshot({ path: `${dir}/29_가짜자료_${name}_${info.project.name}.jpg`, type: "jpeg", quality: 75, animations: "disabled", fullPage: true });
  }
  await page.goto(`${CUSTOMER}/products/MOCK002`);
  await page.getByRole("button", { name: "XXL (sold out)" }).click();
  await page.screenshot({ path: `${dir}/29_가짜자료_상세_재입고_${info.project.name}.jpg`, type: "jpeg", quality: 75, animations: "disabled" });
});
