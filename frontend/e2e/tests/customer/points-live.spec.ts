import { randomUUID } from "node:crypto";
import { Admin } from "../../lib/admin";
import { expect, test } from "../../lib/fixtures";
import { ADDRESS, buyableSku, cancelOrder, H, newMember, placeOrder, uniqueDetail } from "../../lib/member";

test("적립금: 구매 확정 적립 → 사용 예약 → 주문 취소 복원 또는 사용 꺼짐 확인", async ({ page }) => {
  test.setTimeout(300_000);
  const member = await newMember(page.request), sku = await buyableSku(page.request);
  const headers = { ...H, Authorization: `Bearer ${member.token}` };
  const get = async <T>(path: string): Promise<T> => {
    const r = await page.request.get(path, { headers });
    expect(r.ok(), await r.text()).toBe(true); return r.json();
  };
  const post = async <T>(path: string, data?: unknown): Promise<T> => {
    const r = await page.request.post(path, { headers: { ...headers, "Idempotency-Key": randomUUID() }, data });
    expect(r.ok(), await r.text()).toBe(true); return r.status() === 204 ? undefined as T : r.json();
  };
  const balance = () => get<{ balanceAmt: number; scheduledAmt: number }>("/api/members/me/points");
  const items = [{ skuId: sku.skuId, qty: 1 }];
  const quote = await post<{ expectedPointAmt: number; paymentAmt: number; appliedTermsVer: string }>("/api/members/orders/quote", { orderEntryPath: "CART", items });
  if (quote.expectedPointAmt === 0) {
    const disabled = await page.request.post("/api/members/orders/quote", { headers, data: { orderEntryPath: "CART", items, pointUseAmt: 1 } });
    expect(disabled.status()).toBe(409);
    expect(await disabled.text()).toContain("POINT_USE_DISABLED");
    expect((await balance()).balanceAmt).toBe(0);
    const view = await page.goto("/account/points");
    if ((process.env.NEXT_PUBLIC_POINTS ?? "off") === "off") {
      expect(view?.status()).toBe(404);
      await expect(page.getByRole("heading", { name: "Points & Credit", exact: true })).toHaveCount(0);
    }
    else await expect(page.locator("main")).toContainText("You don't have any points yet.");
    return;
  }
  const orderNo = await placeOrder(page.request, member, sku.skuId);
  const admin = await Admin.open();
  try { await admin.ship(orderNo); await admin.deliver(orderNo); } finally { await admin.close(); }
  const order = await get<{ items: { orderItemNo: string }[] }>(`/api/members/orders/${orderNo}`);
  for (const item of order.items) await post(`/api/members/orders/${orderNo}/items/${item.orderItemNo}/purchase-confirmation`);
  const earned = await balance(); expect(earned.balanceAmt).toBeGreaterThan(0);
  const useAmt = Math.min(earned.balanceAmt, 100);
  const q = await post<{ paymentAmt: number; appliedTermsVer: string; pointUsedAmt: number }>("/api/members/orders/quote", { orderEntryPath: "CART", items, pointUseAmt: useAmt });
  expect(q.pointUsedAmt).toBe(useAmt);
  const o = await post<{ orderNo: string }>("/api/members/orders", { orderEntryPath: "CART", items, pointUseAmt: useAmt, expectedPaymentAmt: q.paymentAmt, appliedTermsVer: q.appliedTermsVer, address: { ...ADDRESS, detailAddress: uniqueDetail() } });
  // 근거: pay_content.py 적립금 원장(12-1 A, 12-5 C), C34-003 3항 — 출고 전 결제 완료 주문 취소로 사용분을 복원한다.
  expect((await balance()).balanceAmt).toBe(earned.balanceAmt - useAmt);
  const payment = await post<{ paymentNo: string; requestAmt: number }>(`/api/members/orders/${o.orderNo}/payments`, { paymentMethodCd: "CARD", easyPayProviderCd: null });
  await post(`/api/members/payments/${payment.paymentNo}/confirm`, { paymentKey: `DEMO-${randomUUID()}`, amount: payment.requestAmt });
  const paid = await get<{ items: { orderItemStatusCd: string }[] }>(`/api/members/orders/${o.orderNo}`);
  expect(paid.items.length).toBeGreaterThan(0);
  expect(paid.items.every(x => x.orderItemStatusCd === "SHIPMENT_REQUESTED")).toBe(true);
  expect((await balance()).balanceAmt).toBe(earned.balanceAmt - useAmt);
  await cancelOrder(page.request, member, o.orderNo);
  expect((await balance()).balanceAmt).toBe(earned.balanceAmt);
  const history = await get<{ items: { transactionTypeCd: string; orderNo: string }[] }>("/api/members/me/points/history?size=50");
  expect(history.items.some(x => x.transactionTypeCd === "USE_CANCEL" && x.orderNo === o.orderNo)).toBe(true);
  await page.goto("/account/points"); await expect(page.locator("main")).toContainText("Returned");
  await page.reload(); await expect(page.locator("main")).toContainText("Returned");
});
