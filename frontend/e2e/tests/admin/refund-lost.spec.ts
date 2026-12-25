import { keepReason } from "../../lib/returnDialog";
import { choose, dialog, expect, test } from "../../lib/adminFixtures";
import type { Admin } from "../../lib/admin";
import type { Locator, Page, Route } from "@playwright/test";

// 환불을 저장한 뒤 답이 끊긴 때 (사용자 지시 12-25 11:26, STB-42·STB-102): 화면이 짐작하지 않고 요청 키로 서버의 처리 상태를 읽는다.
// 실제 서버에서 본다. "답만 끊김"은 서버가 저장을 마친 뒤 브라우저로 가는 답을 버린 것이다.

const saveThenLose = async (r: Route) => { await r.fetch(); await r.abort(); };
const neverArrive = (r: Route) => r.abort();
type Item = { ORDER_ITEM_ID: number; ORDER_ITEM_SN: number; RETURNED_QTY: number | null; CANCELED_QTY: number | null };
const detail = (admin: Admin, no: string) => admin.call<{ items: Item[]; refunds: unknown[] }>("GET", `/api/admin/orders/${no}`, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });

/** POST만 가로채고, 몇 번 보냈는지 센다 */
async function onSave(page: Page, url: RegExp, f: (r: Route) => Promise<void>) {
  const n = { sent: 0 };
  await page.route(url, (r) => (r.request().method() === "POST" ? (n.sent++, f(r)) : r.fallback()));
  return n;
}
async function lost(d: Locator) {
  await expect(d.getByRole("alert")).toContainText("결과를 확인하지 못했습니다");
  await d.getByRole("button", { name: "저장됐는지 확인" }).click();
}

async function openReturn(page: Page, no: string): Promise<Locator> {
  await new Promise((r) => setTimeout(r, (61 - new Date().getSeconds()) * 1000));   // 접수 일시는 분 단위라 배송 완료 다음 분까지 (OC-372 A)
  await page.goto(`/orders/${no}`);
  await page.getByRole("region", { name: "주문 상품" }).getByRole("button", { name: "반품 확인" }).click();
  const d = dialog(page, "고객 청약철회 반품 확인");
  await d.getByLabel("고객센터 접수 일시").fill(new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 16));
  return d;
}
async function next(d: Locator) {
  await d.getByLabel(/^반품 수량/).fill("1");
  await d.getByLabel(/^그중 정상/).fill("1");
  await keepReason(d);
  await d.getByLabel(/^근거/).fill("화면 시험 문의 1");
  await d.getByRole("button", { name: "다음" }).click();
}
const SAVE = /\/withdrawal-returns$/;

test("반품 확인: 저장은 됐고 답만 끊기면 저장된 환불을 찾아 보이고, 환불은 하나뿐이다", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.ship(no);
  await admin.deliver(no);
  const n = await onSave(page, SAVE, saveThenLose);
  const d = await openReturn(page, no);
  await next(d);
  await d.getByRole("button", { name: /환불하고 저장$/ }).click();
  await lost(d);
  const done = dialog(page, "반품 확인 저장됨");
  await expect(done).toContainText("이미 저장돼 있습니다");
  await expect(done).toContainText(/환불 [\d,]+원 · (요청|처리 중|완료)/);
  expect(n.sent).toBe(1);
  const o = await detail(admin, no);
  expect(o.items.map((i) => i.RETURNED_QTY ?? 0).reduce((a, b) => a + b, 0)).toBe(1);
  expect(o.refunds).toHaveLength(1);
});

test("반품 확인: 저장도 안 됐으면 저장되지 않았다고 알리고, 다시 확인해 두 번 눌러도 한 번만 저장된다", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.ship(no);
  await admin.deliver(no);
  await onSave(page, SAVE, neverArrive);
  const d = await openReturn(page, no);
  await next(d);
  await d.getByRole("button", { name: /환불하고 저장$/ }).click();
  await lost(d);
  await expect(d.getByRole("alert")).toContainText("저장되지 않았습니다");
  expect((await detail(admin, no)).refunds).toHaveLength(0);
  await page.unrouteAll({ behavior: "wait" });
  const n = await onSave(page, SAVE, (r) => r.continue());
  await d.getByRole("button", { name: "다음" }).click();
  await d.getByRole("button", { name: /환불하고 저장$/ }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  await expect(dialog(page, "반품 확인 저장됨")).toContainText("1회차 반품을 저장했습니다");
  expect(n.sent).toBe(1);
  expect((await detail(admin, no)).refunds).toHaveLength(1);
});

test("못 받은 수량 환불: 저장은 됐고 답만 끊기면 저장된 환불을 찾아 보이고, 환불은 하나뿐이다", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.ship(no);
  await admin.deliver(no);
  await page.goto(`/shipments/${await admin.requestIdOf(no)}`);
  const w = page.getByRole("region", { name: "출고·운송장" });
  await w.getByRole("button", { name: "미수령 확정" }).click();
  const s = dialog(page, "미수령 확정");
  await s.getByRole("spinbutton", { name: "미수령 수량" }).or(s.getByRole("textbox", { name: "미수령 수량" })).first().fill("1");
  await choose(s.getByRole("combobox", { name: "미수령 원인" }), "WAREHOUSE_OMISSION");
  await s.getByLabel(/^확인 근거/).fill("화면 시험");
  await s.getByRole("button", { name: "확정", exact: true }).click();
  await w.getByRole("button", { name: "못 받은 수량 환불" }).click();
  const d = dialog(page, "못 받은 수량 환불");
  await d.getByLabel("환불 수량").fill("1");
  await d.getByLabel("고객이 재발송 대신 환불을 요청했습니다").check();
  await d.getByLabel("요청을 받은 일시").fill(new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 16));
  await d.getByLabel("고객이 환불을 원하는 까닭").fill("더 필요하지 않음");
  await d.getByLabel(/^근거/).fill("화면 시험 문의 2");
  const n = await onSave(page, /\/missing-refunds$/, saveThenLose);
  await d.getByRole("button", { name: "다음" }).click();
  await d.getByRole("button", { name: /원 환불$/ }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  await lost(d);
  await expect(d).toContainText("이미 저장돼 있습니다");
  await expect(d).toContainText(/환불 [\d,]+원 · (요청|처리 중|완료)/);
  expect(n.sent).toBe(1);
  const o = await detail(admin, no);
  expect(o.items.map((i) => i.CANCELED_QTY ?? 0).reduce((a, b) => a + b, 0)).toBe(1);
  expect(o.refunds).toHaveLength(1);
});
