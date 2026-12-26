import { randomUUID } from "node:crypto";
import type { APIRequestContext, Page } from "@playwright/test";
import { test, expect } from "../../lib/fixtures";
import { ADDRESS, buyableSku, H, login, newMember, uniqueDetail, type Member } from "../../lib/member";
import { ready } from "../../lib/ui";

// 회원 서버 장바구니 (21번, 장바구니-화면 A 12-25 12:46, 서버 26번): 실제 서버와 DB.
// 확인하는 것: 합치기는 한 번만, 기기 여러 대, 동시에 고침, 결제 뒤 산 것만 빠짐, 로그아웃과 회원 바뀜.
const auth = (m: Member) => ({ ...H, Authorization: `Bearer ${m.token}` });
type Item = { cartId: number; skuId: number; qty: number };
const cart = async (rq: APIRequestContext, m: Member): Promise<Item[]> => {
  const r = await rq.get("/api/members/me/cart", { headers: auth(m) });
  expect(r.status()).toBe(200);
  return (await r.json()).items;
};
const add = async (rq: APIRequestContext, m: Member, skuId: number, qty = 1) => expect((await rq.post("/api/members/me/cart/items", { headers: auth(m), data: { skuId, qty } })).status()).toBe(200);
const local = (page: Page) => page.evaluate(() => JSON.parse(localStorage.getItem("monowave.bag") ?? "[]").length);
const bag = (page: Page) => page.getByRole("button", { name: /^Bag \(/ });
/** 로그인하지 않은 채 담아 둔 것 */
const seed = (page: Page, lines: { skuId: number; qty: number }[]) =>
  page.evaluate((l) => localStorage.setItem("monowave.bag", JSON.stringify(l.map((x) => ({ ...x, addedAt: new Date().toISOString() })))), lines);
async function twoSkus(rq: APIRequestContext) {
  const a = await buyableSku(rq);
  let b = a;
  for (let i = 6; b.styleNo === a.styleNo; i += 3) b = await buyableSku(rq, i);
  return [a, b];
}


test.describe("회원 장바구니 꺼짐", () => {
  test.skip(process.env.NEXT_PUBLIC_MEMBER_CART === "on", "회원 장바구니를 켠 실행");
  test("로그인 회원도 서버 장바구니 요청을 보내지 않고 로컬 담기를 유지", async ({ page }) => {
    const calls: string[] = [];
    page.on("request", r => { if (r.url().includes("/api/members/me/cart")) calls.push(r.url()); });
    const { skuId } = await buyableSku(page.request);
    await newMember(page.request);
    await page.goto("/bag");
    await seed(page, [{ skuId, qty: 2 }]);
    await page.reload();
    await expect(bag(page)).toHaveText("Bag (2)");
    expect(await local(page)).toBe(1);
    expect(calls).toEqual([]);
  });
});

test.describe("회원 장바구니 켜짐", () => {
test.skip(process.env.NEXT_PUBLIC_MEMBER_CART !== "on", "회원 장바구니 스위치가 꺼져 있음");
test.describe.configure({ timeout: 180_000 });

test("두 창이 함께 로그인을 알아도 브라우저의 상품은 한 번만 더해진다", async ({ page, context }) => {
  await page.goto("/bag");
  await expect(page.getByText("Your bag is empty.").first()).toBeAttached();
  const { skuId, name } = await buyableSku(page.request);
  await seed(page, [{ skuId, qty: 2 }]);
  const m = await newMember(page.request);
  await add(page.request, m, skuId, 1); // 회원 장바구니에 이미 하나
  const other = await context.newPage();
  await Promise.all([page.goto("/bag"), other.goto("/bag")]);
  await expect(bag(page)).toHaveText("Bag (3)");
  await expect(bag(other)).toHaveText("Bag (3)");
  await expect(page.locator("main").getByRole("link", { name })).toBeVisible();
  expect((await cart(page.request, m)).map((i) => i.qty)).toEqual([3]);
  expect(await local(page)).toBe(0);
});

test("다른 기기에서 바꾼 것이 보이고, 두 기기에서 함께 고쳐도 서버와 화면이 같다", async ({ page, browser }) => {
  const m = await newMember(page.request);
  const [a, b] = await twoSkus(page.request);
  await add(page.request, m, a.skuId);
  await page.goto("/bag");
  await expect(bag(page)).toHaveText("Bag (1)");

  const phone = await browser.newContext({ baseURL: new URL(page.url()).origin, viewport: { width: 390, height: 844 } });
  const p2 = await phone.newPage();
  const m2 = { ...m, token: await login(phone.request, m.email, m.password) };
  await p2.goto("/bag");
  await expect(bag(p2)).toHaveText("Bag (1)");
  await add(phone.request, m2, b.skuId);
  await page.reload();
  await expect(bag(page)).toHaveText("Bag (2)");

  await p2.reload();
  await expect(bag(p2)).toHaveText("Bag (2)");
  const more = (p: Page, name: string) => p.locator("main").getByRole("group", { name: `Quantity of ${name}` }).getByRole("button", { name: "Increase quantity" });
  await Promise.all([more(page, a.name).click(), more(p2, b.name).click()]); // 다른 줄을 같은 순간에
  await expect.poll(async () => (await cart(page.request, m)).map((i) => i.qty).sort()).toEqual([2, 2]);
  await page.reload();
  await expect(bag(page)).toHaveText("Bag (4)");
  await phone.close();
});

test("결제하면 산 상품만 빠지고, 주문한 뒤에 수량을 바꾼 상품은 남는다", async ({ page }) => {
  const m = await newMember(page.request);
  const [a, b] = await twoSkus(page.request);
  await add(page.request, m, a.skuId);
  await add(page.request, m, b.skuId);
  const items = [{ skuId: a.skuId, qty: 1 }, { skuId: b.skuId, qty: 1 }];
  const call = async (path: string, data: object) => {
    const r = await page.request.post(path, { headers: { ...auth(m), "Idempotency-Key": randomUUID() }, data });
    expect(r.ok(), await r.text()).toBe(true);
    return r.json();
  };
  const q = await call("/api/members/orders/quote", { orderEntryPath: "CART", items });
  const o = await call("/api/members/orders", { orderEntryPath: "CART", items, expectedPaymentAmt: q.paymentAmt, address: { ...ADDRESS, detailAddress: uniqueDetail() }, appliedTermsVer: q.appliedTermsVer });
  await add(page.request, m, a.skuId, 2); // 주문한 뒤 더 담음
  const p = await call(`/api/members/orders/${o.orderNo}/payments`, { paymentMethodCd: "CARD", easyPayProviderCd: null });
  await call(`/api/members/payments/${p.paymentNo}/confirm`, { paymentKey: `DEMO-${randomUUID()}`, amount: p.requestAmt });
  await page.goto("/bag");
  await expect(page.locator("main").getByRole("link", { name: a.name })).toBeVisible();
  await expect(page.locator("main").getByRole("link", { name: b.name })).toHaveCount(0);
  await expect(bag(page)).toHaveText("Bag (3)");
});

test("로그아웃하면 서버에는 남고, 다음 회원에게는 보이지 않는다", async ({ page }) => {
  const first = await newMember(page.request);
  const { skuId, name } = await buyableSku(page.request);
  await add(page.request, first, skuId, 2);
  await page.goto("/bag");
  await expect(page.locator("main").getByRole("link", { name })).toBeVisible();
  await page.getByRole("button", { name: "Sign out" }).first().click();
  await page.waitForURL((u) => u.pathname === "/");
  await ready(page);
  await expect(bag(page)).toHaveText("Bag (0)");
  expect(await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))).not.toContain(name);

  await newMember(page.request);
  await page.goto("/bag");
  await expect(page.locator("main").getByText("Your bag is empty.")).toBeVisible();
  await expect(page.getByRole("link", { name })).toHaveCount(0);

  await login(page.request, first.email, first.password);
  await page.goto("/bag");
  await expect(bag(page)).toHaveText("Bag (2)");
});

});
