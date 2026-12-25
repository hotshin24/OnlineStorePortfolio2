import { randomUUID } from "node:crypto";
import { orderSkuCandidates, type Admin } from "../../lib/admin";
import { dialog, expect, test } from "../../lib/adminFixtures";
import { ADMIN, MD_STATE } from "../../lib/env";
import { placeOrder } from "../../lib/member";

// STB-109 (대기-58 B, 이동불량 B, IM-1598 A)를 실제 서버로: 부산 재고로 잡힌 주문 → 이동 → 한 장이 불량으로 도착(최고 관리자) → 주문은 취소되지 않음 →
// 도착을 적은 사람은 확정하지 못함 → 다른 담당자(김하늘, 시험 DB 안에서 고객 응대 역할)가 확정 → 모자란 한 장만 취소·환불 → 접수 종료.
const MD_ID = 7;
type Stock = { STOCK_ID: number; SKU_ID: number; SKU_NO: string; AVAILABLE_QTY: number; };
const stocks = async (a: Admin, w: number) => (await a.call<{ items: Stock[] }>("GET", `/api/admin/stocks?warehouseId=${w}&size=500`)).items;
const kst = (days: number) => new Date(Date.now() + 9 * 3600_000 + days * 86400_000).toISOString().slice(0, 10);

/** 이동을 등록하고 모두 출발시킨다 */
async function move(a: Admin, skuId: number, from: number, to: number, qty: number): Promise<number> {
  const m = await a.call<{ inboundPlanId: number }>("POST", "/api/admin/stock-transfers", { skuId, fromWarehouseId: from, toWarehouseId: to, plannedQty: qty, plannedDt: kst(1) });
  await a.call("POST", `/api/admin/stock-transfers/${m.inboundPlanId}/dispatch`, { shippedQty: qty });
  return m.inboundPlanId;
}

test("모자라게 도착해도 주문은 남고, 다른 담당자가 확정해야 취소된다", async ({ page, admin, shop, browser }) => {
  test.setTimeout(180_000);
  const role = (await admin.call<Record<string, unknown>[]>("GET", "/api/admin/admin-roles")).find((r) => Object.values(r).includes("CUSTOMER_SERVICE"));
  await admin.call("POST", `/api/admin/admin-users/${MD_ID}/roles`, { adminRoleId: Number(role?.ADMIN_ROLE_ID ?? role?.adminRoleId), validFromAt: null, validToAt: null, reasonCd: "TEMPORARY_DUTY", reasonCn: "화면 시험" })
    .catch((e: Error) => { if (!e.message.includes(": 409 ")) throw e; });

  // 이천의 팔 수 있는 재고를 모두 부산으로 보내면, 그 뒤 주문은 부산에서 잡힌다
  const icheon = new Map((await stocks(admin, 1)).map((s) => [s.SKU_ID, s]));
  const qty = 2;
  let sku: Stock | null = null, orderNo = "";
  for (const id of (await orderSkuCandidates(admin)).slice(0, 6)) {
    const s = icheon.get(id)!, n = Number(s.AVAILABLE_QTY);
    const out = await move(admin, id, 1, 2, n);
    await admin.call("POST", `/api/admin/stock-transfers/${out}/arrivals`, { goodQty: n, defectiveQty: 0 }, { "Idempotency-Key": randomUUID() });
    try { orderNo = await placeOrder(shop.customer, shop.member, id, true, qty); sku = s; break; } catch { /* 고객 화면에 안 보이는 상품이면 다음 */ }
  }
  if (!sku) throw new Error("부산에서 잡히는 주문을 만들지 못함");
  const planId = await move(admin, sku.SKU_ID, 2, 1, qty);

  await page.goto(`/stock-transfers/${planId}`);
  await page.getByRole("button", { name: "도착 검수" }).click();
  const a = dialog(page, "도착 검수");
  await a.getByLabel("양품").fill(String(qty - 1));
  await a.getByLabel("불량").fill("1");
  await expect(a.getByRole("alert")).toContainText("주문을 취소할지는 주문 담당자가 정합니다.");
  await a.getByRole("button", { name: "검수 반영" }).click();
  await expect(a).toBeHidden();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("주문 확인 대기");
  await expect(page.getByRole("button", { name: /취소/ })).toHaveCount(0);

  // 취소될 주문이 남아 있으면 닫히지 않는다
  await page.getByRole("button", { name: "접수 종료" }).click();
  const c = dialog(page, "접수 종료");
  await c.getByRole("button", { name: "접수 종료" }).click();
  await expect(c.getByRole("alert").filter({ hasText: "주문 담당" })).toBeVisible();
  await c.getByRole("button", { name: "닫기" }).first().click();

  // 도착을 적은 사람은 확정하지 못한다
  await page.goto("/");
  await page.getByRole("link", { name: /부족 도착 확정/ }).click();
  await expect(page).toHaveURL(/transfer-shortages/);
  const open = (p: typeof page) => p.getByRole("row", { name: new RegExp(sku!.SKU_NO) }).getByRole("button", { name: /정하기/ }).click();
  await open(page);
  const mine = dialog(page, "부족한 주문 정하기");
  await expect(mine.getByRole("region", { name: "취소될 주문" })).toContainText(orderNo);
  await mine.getByLabel("취소하는 까닭 (필수)").fill("화면 시험");
  await expect(mine.getByRole("button", { name: "1장 취소 확정" })).toBeDisabled();
  await expect(mine).toContainText("다른 담당자가 확정해 주세요.");

  // 다른 담당자
  const ctx = await browser.newContext({ storageState: MD_STATE, baseURL: ADMIN });
  const other = await ctx.newPage();
  await other.goto("/orders/transfer-shortages");
  await open(other);
  const d = dialog(other, "부족한 주문 정하기");
  await d.getByLabel("취소하는 까닭 (필수)").fill("불량 1장, 재입고 없음");
  await d.getByRole("button", { name: "1장 취소 확정" }).click();
  await expect(other.getByRole("status").first()).toContainText("1건 1장을 취소하고 환불을 시작했습니다.");
  await expect(other.getByRole("row", { name: new RegExp(sku.SKU_NO) })).toHaveCount(0);
  await ctx.close();

  // 고객이 보는 주문: 한 장만 취소되고 환불이 하나 생긴다
  const r = await shop.customer.get(`/api/members/orders/${orderNo}`, { headers: { "X-Sales-Channel": "PC", Authorization: `Bearer ${shop.member.token}` } });
  const o = (await r.json()) as { items: { canceledQty: number }[]; refunds: unknown[] };
  expect([o.items[0].canceledQty, o.refunds.length]).toEqual([1, 1]);

  await page.goto(`/stock-transfers/${planId}`);
  const close = page.getByRole("button", { name: "접수 종료" });
  if (await close.isVisible()) {
    await close.click();
    await dialog(page, "접수 종료").getByRole("button", { name: "접수 종료" }).click();
  }
  await expect(page.getByRole("heading", { level: 1 })).toContainText("완료");
});
