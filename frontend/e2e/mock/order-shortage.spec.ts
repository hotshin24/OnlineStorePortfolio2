import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 부족 도착에서 주문 취소를 정하는 화면 (STB-109, 이동불량 B, IM-1598 A). 서버 없이 정해 둔 응답으로 화면만 본다.
const MOVE = {
  INBOUND_PLAN_ID: 7, STYLE_NM: "울 니트", COLOR_DISPLAY_NM: "네이비", SIZE_CD: "M", SKU_NO: "MW26FWKN101-NV-M", FROM_WAREHOUSE_NM: "부산 보관 센터", TO_WAREHOUSE_NM: "이천 출고 센터",
  TRANSFER_SHIPPED_QTY: 4, RECEIVED_QTY: 3, IN_TRANSIT_QTY: 1, COMMITTED_QTY: 2, SHORTAGE_QTY: 1, INSPECTION_PENDING_QTY: 0, TRANSFER_ARRIVAL_DUE_AT: "2026-12-24T18:00:00", OVERDUE_YN: "Y",
};
const line = (id: number, orderNo: string, qty: number) => ({ orderItemId: id, orderNo, orderItemNo: `${orderNo}-1`, orderedAt: "2026-12-20T10:00:00", qty, shipDueDt: "2026-12-28" });
const W = ["ORD_ORDER:READ", "ORD_ORDER:WRITE"];

async function open(page: Page, perms = W) {
  const s = { items: [MOVE] as unknown[], cancel: 1, blocked: null as string | null, conflict: 0, sent: [] as unknown[], asked: [] as string[] };
  await adminSession(page, perms);
  await page.route("**/api/admin/orders/supply-deadlines?*", (r) => json(r, { baseDt: "2026-12-25", overdueCnt: 0, dueTodayCnt: 0, upcomingCnt: 0, reasonCnts: {}, page: 1, size: 1, totalCnt: 0, items: [] }));
  await page.route("**/api/admin/orders/transfer-shortages?*", (r) => json(r, { page: 1, size: 50, totalCnt: s.items.length, items: s.items }));
  await page.route("**/api/admin/orders/transfer-shortages/7?*", (r) => {
    const closing = new URL(r.request().url()).searchParams.get("closing") === "true", n = closing ? 2 : s.cancel;
    s.asked.push(String(closing));
    return json(r, { inboundPlanId: 7, heldQty: 0, cancelQty: n, cancels: n ? [line(92, "20261225-BBBBBB", n)] : [], converts: [], blockedReason: s.blocked });
  });
  await page.route("**/api/admin/orders/transfer-shortages/7/confirm", async (r) => {
    s.sent.push(r.request().postDataJSON());
    if (s.conflict-- > 0) { s.cancel = 2; return json(r, { code: "TRANSFER_SHORTAGE_UNCONFIRMED", detail: "그 사이 바뀌어 지금 취소될 수량은 2장입니다. 다시 보고 정해 주세요.", cancelQty: 2 }, 409); }
    await new Promise((x) => setTimeout(x, 300));
    s.items = [];
    return json(r, { transfer: { inboundPlanId: 7 }, converted: [], shortages: [{ qty: s.cancel }] });
  });
  await page.goto(`${ADMIN}/orders/transfer-shortages`);
  return s;
}
const dialog = (page: Page) => page.getByRole("dialog", { name: "부족한 주문 정하기" });
const start = async (page: Page, name = "정하기") => { await page.getByRole("button", { name: `울 니트 네이비 / M ${name}` }).click(); return dialog(page); };

test("목록에서 취소될 주문을 보고 까닭을 적어야 확정하고, 두 번 눌러도 한 번만 보낸다", async ({ page }) => {
  const s = await open(page);
  const row = page.getByRole("region", { name: "확정을 기다리는 부족 도착" }).getByRole("row").nth(1);
  await expect(row).toContainText("기한 지남");
  await expect(page.getByRole("link", { name: /이동 #7/ })).toHaveCount(0);   // 재고 조회 권한이 없으면 링크도 없다
  const d = await start(page);
  await expect(d.getByRole("region", { name: "취소될 주문" })).toContainText("20261225-BBBBBB");
  const go = d.getByRole("button", { name: "1장 취소 확정" });
  await expect(go).toBeDisabled();
  const axe = await new AxeBuilder({ page }).analyze();
  expect(axe.violations.map((v) => v.id)).toEqual([]);
  await d.getByLabel("취소하는 까닭 (필수)").fill("고객과 통화함");
  await go.dblclick();
  await expect(page.getByRole("status").first()).toContainText("1건 1장을 취소하고 환불을 시작했습니다.");
  await expect(page.getByText("정할 부족 도착이 없습니다.")).toBeVisible();
  expect(s.sent).toEqual([{ cancelQty: 1, closing: false, reason: "고객과 통화함" }]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
});

test("수량이 그 사이 바뀌면 새 수량을 보이고, 적은 까닭은 남고, 저절로 다시 보내지 않는다", async ({ page }) => {
  const s = await open(page);
  s.conflict = 1;
  const d = await start(page);
  await d.getByLabel("취소하는 까닭 (필수)").fill("재입고 없음");
  await d.getByRole("button", { name: "1장 취소 확정" }).click();
  await expect(d.getByRole("alert")).toContainText("지금 취소될 수량은 2장입니다.");
  await expect(d.getByRole("button", { name: "2장 취소 확정" })).toBeEnabled();
  await expect(d.getByLabel("취소하는 까닭 (필수)")).toHaveValue("재입고 없음");
  expect(s.sent).toHaveLength(1);
});

test("나머지가 더 오지 않는다고 고르면 그 기준으로 다시 세고, 닫으면 아무것도 보내지 않는다", async ({ page }) => {
  const s = await open(page);
  const d = await start(page);
  await d.getByRole("radio", { name: "더 오지 않음" }).check();
  await expect(d.getByRole("button", { name: "2장 취소 확정" })).toBeVisible();
  expect(s.asked).toContain("true");
  await d.getByRole("button", { name: "닫기" }).last().click();
  await expect(dialog(page)).toHaveCount(0);
  expect(s.sent).toHaveLength(0);
});

test("도착을 적은 사람은 확정할 수 없다", async ({ page }) => {
  const s = await open(page);
  s.blocked = "도착을 적은 관리자는 주문 취소를 확정할 수 없습니다. 다른 담당자가 확정해 주세요.";
  const d = await start(page);
  await d.getByLabel("취소하는 까닭 (필수)").fill("x");
  await expect(d.getByRole("button", { name: "1장 취소 확정" })).toBeDisabled();
  await expect(d).toContainText("도착을 적은 관리자는");
});

test("조회 권한만 있으면 취소될 주문은 보이고 확정 단추는 없다", async ({ page }) => {
  await open(page, ["ORD_ORDER:READ"]);
  const e = await start(page, "보기");
  await expect(e.getByRole("region", { name: "취소될 주문" })).toBeVisible();
  await expect(e.getByRole("button", { name: /확정/ })).toHaveCount(0);
});
