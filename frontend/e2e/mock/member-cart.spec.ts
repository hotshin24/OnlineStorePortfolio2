import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 회원 서버 장바구니 (21번, 장바구니-화면 A 12-25 12:46). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 응답의 모양은 26번 MeCartController(1812685c5).
test.skip(process.env.MOCK_CART !== "on", "MOCK_CART=on일 때만");

const token = (id: number) => `h.${Buffer.from(JSON.stringify({ sub: String(id) })).toString("base64url")}.s`;
const sku = (id: number, name: string) => ({
  skuId: id, styleNo: `MOCK${id}`, styleNm: name, colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", thumbnailUrl: null, perOrderLimitQty: null, salePriceAmt: 100000, saleState: "ON_SALE",
  soldOut: false, remainingQty: null, purchasable: true, sizes: [{ skuId: id, sizeCd: "M", soldOut: false, purchasable: true }, { skuId: id + 1000, sizeCd: "L", soldOut: false, purchasable: true }],
});
const item = (id: number, name: string, qty = 1) => ({ cartId: id * 10, skuId: id, qty, changedAt: "2026-12-25T10:00:00", addedPriceAmt: 110000, priceDropAmt: null as number | null, addedThumbnailUrl: null as string | null, restockRequested: false, sku: sku(id, name) as object | null });
const view = (items: unknown[]) => ({ items, maxRows: 100, maxQty: 99 });

type Cart = ReturnType<typeof item>[];
/** 회원마다 장바구니가 따로인 가짜 서버. 요청 키가 같으면 한 번만 옮긴다 */
async function server(page: Page, who: { id: number | null }, carts: Record<number, Cart>, hook: (r: Route, path: string) => Promise<boolean> | boolean = () => false) {
  await memberSession(page);
  const log: { how: string; body: unknown; key?: string }[] = [];
  const moved = new Map<string, object>();
  await page.route("**/api/members/token/refresh", (r) => (who.id ? json(r, { accessToken: token(who.id), identityReverificationRequired: false }) : json(r, {}, 401)));
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: `member${who.id}` }));
  await page.route("**/api/products/skus?**", (r) => json(r, new URL(r.request().url()).searchParams.get("ids")!.split(",").map((i) => sku(+i, `Guest item ${i}`))));
  await page.route("**/api/members/me/cart**", (r) => json(r, {}, 404));
  await page.route(/\/api\/members\/me\/cart(\/|\?|$)/, async (r) => {
    const u = new URL(r.request().url());
    const path = u.pathname.split("/cart")[1], m = r.request().method();
    const id = +JSON.parse(Buffer.from(r.request().headers().authorization.split(".")[1], "base64url").toString()).sub;
    const cart = (carts[id] ??= []);
    if (m !== "GET") log.push({ how: `${m} ${path}${u.search}`, body: r.request().postDataJSON(), key: r.request().headers()["idempotency-key"] });
    if (await hook(r, `${m} ${path}`)) return;
    if (path === "/import") {
      const key = r.request().headers()["idempotency-key"];
      if (!moved.has(key)) {
        const lines = r.request().postDataJSON().lines as { skuId: number; qty: number }[];
        for (const l of lines.filter((x) => x.skuId !== 404)) {
          const have = cart.find((x) => x.skuId === l.skuId);
          if (have) have.qty += l.qty;
          else cart.push(item(l.skuId, `Item ${l.skuId}`, l.qty));
        }
        moved.set(key, { movedCnt: lines.filter((x) => x.skuId !== 404).length, skippedSkuIds: lines.some((x) => x.skuId === 404) ? [404] : [] });
      }
      return json(r, { ...moved.get(key), cart: view(cart) });
    }
    const [, , cartId, what] = path.split("/");
    const line = cart.find((x) => x.cartId === +cartId);
    if (what === "qty") line!.qty = r.request().postDataJSON().qty;
    if (m === "DELETE") carts[id] = cart.filter((x) => !u.searchParams.get("ids")!.split(",").includes(String(x.cartId)));
    if (m === "POST" && path === "/items") {
      const b = r.request().postDataJSON();
      const have = cart.find((x) => x.skuId === b.skuId);
      if (have) have.qty += b.qty;
      else cart.push(item(b.skuId, "Added item", b.qty));
    }
    return json(r, view(carts[id]));
  });
  return log;
}
/** 로그인 전에 담아 둔 것 */
const guest = (page: Page, lines: [number, number][]) =>
  page.addInitScript((l) => {
    if (sessionStorage.getItem("seeded")) return;
    sessionStorage.setItem("seeded", "1");
    localStorage.setItem("monowave.bag", JSON.stringify(l.map(([skuId, qty]) => ({ skuId, qty, addedAt: "2026-12-25T09:00:00Z" }))));
  }, lines);
const local = (page: Page) => page.evaluate(() => [localStorage.getItem("monowave.bag"), localStorage.getItem("monowave.bag.move")]);
const bag = (page: Page) => page.getByRole("button", { name: /^Bag \(/ });

test("로그인하면 브라우저의 상품을 한 번만 합치고, 옮긴 결과를 알리고, 브라우저에서는 지운다", async ({ page }) => {
  const carts: Record<number, Cart> = { 7: [item(1, "Wool Coat", 1)] };
  await guest(page, [[1, 2], [2, 1], [404, 1]]);
  const log = await server(page, { id: 7 }, carts);
  await page.goto(`${CUSTOMER}/bag`);
  await expect(page.locator("main").getByText("We added 2 items from this device to your bag. 1 item is no longer available and wasn't added.")).toBeVisible();
  await expect(bag(page)).toHaveText("Bag (4)");
  expect(await local(page)).toEqual(["[]", null]);
  expect(log.filter((l) => l.how === "POST /import")).toHaveLength(1);
  await page.reload();
  await expect(bag(page)).toHaveText("Bag (4)");
  expect(log.filter((l) => l.how === "POST /import")).toHaveLength(1);
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
});

test("옮기기의 답을 잃으면 브라우저의 줄을 지우지 않고, 같은 키로 다시 보내 두 번 더하지 않는다", async ({ page }) => {
  const carts: Record<number, Cart> = { 7: [] };
  let lost = true;
  await guest(page, [[1, 2]]);
  const log = await server(page, { id: 7 }, carts, async (r, how) => {
    if (how !== "POST /import") return false;
    if (lost && carts[7].length === 0) carts[7].push(item(1, "Item 1", 2)); // 서버에는 더해졌는데 답이 끊김
    if (lost) await r.abort();
    else await json(r, { movedCnt: 1, skippedSkuIds: [], cart: view(carts[7]) }); // 같은 키라 더하지 않고 처음 결과를 준다 (26번 시험이 확인)
    return true;
  });
  await page.goto(`${CUSTOMER}/bag`);
  await expect(page.locator("main").getByRole("alert")).toHaveText("We couldn't update your bag. Please try again.");
  await expect(bag(page)).toHaveText("Bag (2)");
  expect((await local(page))[0]).toContain('"skuId":1');
  const before = log.length;
  lost = false;
  await page.reload();
  await expect.poll(() => log.filter((l) => l.how === "POST /import").length).toBeGreaterThan(before);
  const keys = log.filter((l) => l.how === "POST /import").map((l) => l.key);
  expect(keys[0]).toBeTruthy();
  expect(new Set(keys).size).toBe(1);
  await expect.poll(async () => (await local(page))[0]).toBe("[]");
});

test("수량과 지우기: 답을 기다리는 줄만 막고, 실패하면 앞의 수량으로 남는다", async ({ page }) => {
  let fail = false;
  let release = () => {};
  const log = await server(page, { id: 7 }, { 7: [item(1, "Wool Coat", 1), item(2, "Knit", 1)] }, async (r, how) => {
    if (how !== "PUT /items/10/qty") return false;
    if (fail) return json(r, { code: "SERVER_ERROR" }, 500).then(() => true);
    await new Promise<void>((ok) => (release = ok));
    return false;
  });
  await page.goto(`${CUSTOMER}/bag`);
  const coat = page.locator("main").getByRole("listitem").filter({ has: page.getByRole("link", { name: "Wool Coat" }) }).first();
  const more = coat.getByRole("button", { name: "Increase quantity" });
  await more.click();
  await expect(more).toBeDisabled();
  await expect(page.locator("main").getByRole("group", { name: "Quantity of Knit" }).getByRole("button", { name: "Increase quantity" })).toBeEnabled();
  await expect.poll(() => log.length).toBe(1);
  release();
  await expect(coat.getByRole("status").or(coat.locator("output"))).toHaveText("2");
  await expect(more).toBeEnabled();
  fail = true;
  await more.click();
  await expect(page.locator("main").getByRole("alert")).toHaveText("We couldn't update your bag. Please try again.");
  await expect(coat.locator("output")).toHaveText("2");
  await page.getByRole("button", { name: "Remove Wool Coat" }).click();
  await expect(bag(page)).toHaveText("Bag (1)");
  expect(log.at(-1)!.how).toBe("DELETE /items?ids=10");
});

test("담기는 서버로 가고, 가득 찼으면 까닭을 알린다. 브라우저에는 남기지 않는다", async ({ page }) => {
  let full = false;
  const log = await server(page, { id: 7 }, { 7: [] }, async (r, how) => (how === "POST /items" && full ? json(r, { code: "CART_FULL", limit: 100 }, 409).then(() => true) : false));
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await expect(bag(page)).toHaveText("Bag (0)");
  await page.getByRole("button", { name: "M", exact: true }).click();
  await page.getByRole("button", { name: "Add to Bag" }).click();
  await expect(page.getByRole("dialog", { name: "My Bag (1)" })).toBeVisible();
  expect(log[0].how).toBe("POST /items");
  expect((await local(page))[0] ?? "[]").toBe("[]");
  await page.keyboard.press("Escape");
  full = true;
  await page.getByRole("button", { name: "Add to Bag" }).click();
  await expect(page.getByText("Your bag is full. Please remove an item to add another.")).toBeVisible();
});

test("내린 값, 지금 볼 수 없는 상품, 읽지 못함: 비었다고 하지 않는다", async ({ page }) => {
  let down = true;
  await server(page, { id: 7 }, { 7: [{ ...item(1, "Wool Coat"), priceDropAmt: 10000 }, { ...item(2, "Gone"), sku: null }] }, async (r, how) => (how.startsWith("GET") && down ? json(r, {}, 500).then(() => true) : false));
  await page.goto(`${CUSTOMER}/bag`);
  const main = page.locator("main");
  await expect(main.getByRole("alert")).toContainText("Your bag couldn't be loaded.");
  await expect(main.getByText("Your bag is empty.")).toHaveCount(0);
  down = false;
  await main.getByRole("button", { name: "Try again" }).click();
  await expect(main.getByText("Price dropped ₩10,000 since you added it")).toBeVisible();
  await expect(main.getByText("This item is no longer available")).toBeVisible();
});

test("회원이 바뀌면 앞 회원의 장바구니가 화면과 브라우저에 남지 않는다", async ({ page }) => {
  const who: { id: number | null } = { id: 7 };
  await server(page, who, { 7: [item(1, "Secret Coat", 3)], 8: [item(2, "Other Knit", 1)] });
  await page.route("**/api/members/token/logout", (r) => ((who.id = null), json(r, {})));
  await page.goto(`${CUSTOMER}/bag`);
  await expect(page.locator("main").getByText("Secret Coat")).toBeVisible();
  const stored = () => page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }));
  expect(await stored()).not.toContain("Secret Coat");
  await page.getByRole("button", { name: "Sign out" }).first().click();
  await expect(bag(page)).toHaveText("Bag (0)");
  await expect(page.getByText("Secret Coat")).toHaveCount(0);
  await page.waitForURL(`${CUSTOMER}/`);
  await page.waitForLoadState("load");
  who.id = 8;
  // 8번의 장바구니를 아직 읽지 못한 동안에도 7번의 것은 보이지 않는다
  await page.goto(`${CUSTOMER}/bag`);
  await expect(page.locator("main").getByText("Other Knit")).toBeVisible();
  await expect(page.getByText("Secret Coat")).toHaveCount(0);
  await page.goBack();
  await expect(page.getByText("Secret Coat")).toHaveCount(0);
});

test("로그인 전에는 지금처럼 브라우저에 담긴다", async ({ page }) => {
  await guest(page, [[1, 2]]);
  const log = await server(page, { id: null }, {});
  await page.goto(`${CUSTOMER}/bag`);
  await expect(page.locator("main").getByText("Guest item 1")).toBeVisible();
  await page.getByRole("button", { name: "Increase quantity" }).click();
  await expect(bag(page)).toHaveText("Bag (3)");
  expect(log).toEqual([]);
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir);
  await guest(page, [[3, 1], [404, 1]]);
  await server(page, { id: 7 }, { 7: [{ ...item(1, "Wool Coat"), priceDropAmt: 10000 }, { ...item(2, "Gone"), sku: null }] });
  await page.goto(`${CUSTOMER}/bag`);
  await expect(page.locator("main").getByText(/We added 1 item/)).toBeVisible();
  await page.evaluate(() => scrollTo(0, 0));
  await page.screenshot({ path: `${dir}/11_cart_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true });
});
