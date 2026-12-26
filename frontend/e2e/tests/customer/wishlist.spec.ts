import type { APIRequestContext } from "@playwright/test";
import { expect, test } from "../../lib/fixtures";
import { H, newMember } from "../../lib/member";

// 찜과 상품 알림 (29번, IM-1560~1563 A): 실제 서버와 DB. 돌리기: npx playwright test tests/customer/wishlist.spec.ts (이 파일을 고르면 화면이 켜진다)
// 알림 메시지의 발송은 서버에서 꺼져 있어 여기서는 신청과 취소까지만 본다.
test.skip(process.env.NEXT_PUBLIC_WISHLIST !== "on", "찜 스위치가 꺼져 있음");
test.describe.configure({ timeout: 120_000 });

type Sku = { skuId: number; sizeCd: string; soldOut: boolean; saleState: string };
type Found = { styleNo: string; colorCd: string; styleColorId: number; sku: Sku };
/** 데모 상품에서 조건에 맞는 사이즈 하나 */
async function find(rq: APIRequestContext, ok: (k: Sku) => boolean): Promise<Found> {
  let cursor = "";
  for (let i = 0; i < 6; i++) {
    const page = await (await rq.get(`/api/products?size=40${cursor}`, { headers: H })).json();
    for (const c of page.items) for (const color of c.colors ?? []) for (const z of color.sizes ?? []) {
      const sku = { saleState: "ON_SALE", ...z } as Sku;
      if (ok(sku)) return { styleNo: c.styleNo, colorCd: color.colorCd, styleColorId: color.styleColorId, sku };
    }
    if (!page.nextCursor) break;
    cursor = `&cursor=${encodeURIComponent(page.nextCursor)}`;
  }
  throw new Error("조건에 맞는 데모 상품 없음");
}

test("카드에서 찜 → 상세도 찜한 상태 → 찜 목록 → 지우고 되돌리기 → 다시 로그인해도 남는다", async ({ page }) => {
  await newMember(page.request);
  await page.goto("/category");
  const card = page.getByRole("main").getByRole("button", { name: /^Save .+ to wishlist$/ }).first();
  await expect(card).toBeVisible();
  const saved = page.waitForResponse((r) => r.request().method() === "PUT" && r.url().includes("/me/wishlist/"));
  await expect.poll(async () => (await card.getAttribute("aria-pressed")) === "true" || (await card.click(), false), { intervals: [1_500] }).toBe(true); // 로그인 상태를 알기 전의 누름은 아무 일도 하지 않는다
  expect((await saved).ok()).toBe(true);
  const name = (await card.getAttribute("aria-label"))!.replace(/^Save (.+), .+ to wishlist$/, "$1");
  await page.getByRole("article").first().getByRole("heading").getByRole("link").click();
  await expect(page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: /^Saved to wishlist/ })).toHaveAttribute("aria-pressed", "true");
  await page.goto("/account/wishlist");
  await expect(page.getByText("1 item", { exact: true })).toBeVisible();
  const row = page.getByRole("article").filter({ has: page.getByRole("heading", { name, exact: true }) });
  await row.getByRole("button", { name: /^Save / }).click();
  await expect(row).toHaveCount(0);
  await page.getByRole("button", { name: /^Undo/ }).click();
  await expect(row).toBeVisible();
  await page.reload();
  await expect(row).toBeVisible();
});

test("재입고 알림: 품절 사이즈로 신청 → 두 번 눌러도 한 건 → 내 알림에서 취소", async ({ page }) => {
  const m = await newMember(page.request);
  const p = await find(page.request, (k) => k.soldOut && k.saleState === "ON_SALE");
  await page.goto(`/products/${p.styleNo}?color=${encodeURIComponent(p.colorCd)}`);
  await page.getByRole("button", { name: `${p.sku.sizeCd} (sold out)`, exact: true }).click();
  await page.getByRole("button", { name: /^Notify me when it's back/ }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Turn on alert" }).click();
  await expect(page.getByText(/^Alert is on until/)).toBeVisible();
  const again = await page.request.post("/api/members/me/product-alerts", { headers: { ...H, Authorization: `Bearer ${m.token}` }, data: { type: "RESTOCK", skuId: p.sku.skuId, source: "WISHLIST" } });
  expect(again.status()).toBe(200); // 새로 만들지 않고 그 신청을 준다
  await page.goto("/account/alerts");
  await expect(page.getByRole("article")).toHaveCount(1);
  await page.getByRole("button", { name: /^Cancel alert/ }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Cancel alert" }).click();
  await expect(page.getByText("You don't have any product alerts.")).toBeVisible();
  // 근거: prd_content.py 재입고 알림(42 세부 B) — 회원이 취소한 신청은 다시 조회해도 남지 않는다.
  await page.reload();
  await expect(page.getByText("You don't have any product alerts.")).toBeVisible();
  await expect(page.getByRole("article")).toHaveCount(0);
});

test("살 수 있는 사이즈에는 알림을 신청할 수 없고, 남의 신청은 지워지지 않는다", async ({ page, browser }) => {
  const m = await newMember(page.request);
  const auth = { ...H, Authorization: `Bearer ${m.token}` };
  const buy = await find(page.request, (k) => !k.soldOut);
  const no = await page.request.post("/api/members/me/product-alerts", { headers: auth, data: { type: "RESTOCK", skuId: buy.sku.skuId, source: "PRODUCT_DETAIL" } });
  expect([no.status(), (await no.json()).code]).toEqual([409, "PRODUCT_ALERT_NOT_SOLD_OUT"]);
  const out = await find(page.request, (k) => k.soldOut);
  const mine = await (await page.request.post("/api/members/me/product-alerts", { headers: auth, data: { type: "RESTOCK", skuId: out.sku.skuId, source: "PRODUCT_DETAIL" } })).json();
  const ctx = await browser.newContext({ baseURL: test.info().project.use.baseURL });
  const other = await newMember(ctx.request);
  await ctx.request.delete(`/api/members/me/product-alerts/${mine.alertId}`, { headers: { ...H, Authorization: `Bearer ${other.token}` } });
  await ctx.close();
  await page.goto("/account/alerts");
  await expect(page.getByRole("article")).toHaveCount(1);
});

// 근거: content.py 18-2·C-214·NT-19 — 광고 동의와 상품별 허용이 필요하며 취소한 허용은 재조회에도 꺼져야 한다.
// 발송 성공 E2E는 별도: 이 시험은 발송 스위치를 바꾸지 않고 실제 서버의 신청 저장과 화면을 검증한다.
test("가격 인하 알림: 동의 없으면 거절 → 동의 후 신청 → 중복 한 건 → 취소와 새로고침", async ({ page }) => {
  const m = await newMember(page.request);
  const auth = { ...H, Authorization: `Bearer ${m.token}` };
  const p = await find(page.request, k => !k.soldOut && k.saleState === "ON_SALE");
  const path = `/api/members/me/wishlist/${p.styleColorId}`;
  const saved = await page.request.put(path, { headers: auth, data: { source: "PRODUCT_DETAIL" } });
  expect(saved.ok()).toBe(true);
  const read = async () => {
    const r = await page.request.get("/api/members/me/wishlist", { headers: auth });
    expect(r.ok()).toBe(true);
    return await r.json() as { items: { styleColorId: number; priceAlert: boolean }[]; totalCount: number };
  };
  expect((await read()).items).toHaveLength(1);
  expect((await read()).items[0]).toMatchObject({ styleColorId: p.styleColorId, priceAlert: false });
  await page.goto("/account/wishlist");
  const ask = page.getByRole("button", { name: /^Email me if the price drops/ });
  await ask.click();
  const dialog = page.getByRole("dialog", { name: "Email me if the price drops" });
  const failed = page.waitForResponse(r => r.url().includes(`${path}/price-alert`) && r.request().method() === "PUT");
  await dialog.getByRole("button", { name: "Turn on alert" }).click();
  const rejected = await failed;
  expect(rejected.status()).toBe(409);
  expect((await rejected.json()).code).toBe("MARKETING_CONSENT_REQUIRED");
  await expect(dialog.getByRole("alert")).toContainText("Turn on marketing by email");
  expect((await read()).items[0].priceAlert).toBe(false);
  await dialog.getByRole("button", { name: "Close" }).click();
  const consentResponse = await page.request.get("/api/members/me/consents", { headers: auth });
  expect(consentResponse.ok()).toBe(true);
  const consent = (await consentResponse.json()).items.find((i: { item: string }) => i.item === "ADVERTISING_EMAIL");
  expect(consent).toBeDefined();
  const agreed = await page.request.put("/api/members/me/consents", { headers: auth,
    data: { items: [{ item: consent.item, agreed: true, seenChangedAt: consent.changedAt }] } });
  expect(agreed.ok()).toBe(true);
  await page.reload();
  await ask.click();
  await dialog.getByRole("button", { name: "Turn on alert" }).click();
  const off = page.getByRole("button", { name: /^Price drop alert is on · Turn off/ });
  await expect(off).toBeVisible();
  expect((await read()).items[0].priceAlert).toBe(true);
  // 근거: WishlistAndAlertTest.priceAlertSwitch의 C-406 조건부 A — 같은 신청은 한 건으로 유지. 정책 원문 근거 없음: 1번·31번 확인 필요.
  expect((await page.request.put(`${path}/price-alert`, { headers: auth })).status()).toBe(204);
  expect((await read()).items).toHaveLength(1);
  await page.reload();
  await expect(off).toBeVisible();
  await off.click();
  await expect(ask).toBeVisible();
  expect((await read()).items[0].priceAlert).toBe(false);
  await page.reload();
  await expect(ask).toBeVisible();
  expect((await read()).items[0].priceAlert).toBe(false);
});
