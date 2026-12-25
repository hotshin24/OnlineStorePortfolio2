import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 창고 이동이 모자라게 도착했을 때 (STB-109, 대기-58 B, 이동불량 B). 서버 없이 정해 둔 응답으로 화면만 본다.
// 주문 두 건이 2장씩 기다리는데 4장 가운데 3장 도착: 앞 주문은 채워지고 1장은 검수 대기, 뒤 주문은 그대로 기다린다.
const commitment = (id: number, orderNo: string, remaining: number, status = "WAITING_INBOUND") => ({
  STOCK_COMMITMENT_ID: id, ORDER_NO: orderNo, STOCK_COMMITMENT_STATUS_CD: status, COMMITTED_QTY: 2, SHIPPED_QTY: 0, RELEASED_QTY: 0, REMAINING_COMMITTED_QTY: remaining,
});
const transfer = (over: Record<string, unknown> = {}) => ({
  INBOUND_PLAN_ID: 7, INBOUND_PLAN_STATUS_CD: "PARTIALLY_RECEIVED", STYLE_NM: "울 니트", COLOR_DISPLAY_NM: "네이비", SIZE_CD: "M", SKU_NO: "MW26FWKN101-NV-M",
  FROM_STOCK_ID: 1, TO_STOCK_ID: 2, FROM_WAREHOUSE_ID: 2, TO_WAREHOUSE_ID: 1, FROM_WAREHOUSE_NM: "BSN01 부산", TO_WAREHOUSE_NM: "ICH01 이천",
  PLANNED_QTY: 4, TRANSFER_SHIPPED_QTY: 4, RECEIVED_QTY: 3, IN_TRANSIT_QTY: 1, INSPECTED_NORMAL_QTY: 2, INSPECTED_DEFECTIVE_QTY: 0, INSPECTION_PENDING_QTY: 1, COMMITTED_QTY: 2,
  PLANNED_DT: "2026-12-26", INITIAL_PLANNED_DT: "2026-12-26", OVERDUE_YN: "N", LOSS_PENDING_YN: "N", ROW_VER: 3, ...over,
});
const LEDGER = { STOCK_LEDGER_ID: 51, STOCK_ID: 2, WAREHOUSE_NM: "ICH01 이천", STOCK_LEDGER_REASON_CD: "TRANSFER_IN", NORMAL_DELTA_QTY: 2, INSPECTION_PENDING_DELTA_QTY: 1, DEFECTIVE_DELTA_QTY: 0, CREATED_AT: "2026-12-25T10:00:00", ADMIN_NM: "박서준", CORRECTABLE_YN: "Y" };
const CONVERT = { orderItemId: 92, stockCommitmentId: 12, qty: 1 };

async function open(page: Page, over: Record<string, unknown> = {}, permissions = ["INV_STOCK:READ", "INV_STOCK:WRITE", "ORD_ORDER:READ"]) {
  const log = { closes: [] as unknown[], arrivals: [] as unknown[] };
  const s = { transfer: transfer(over), conflict: 0 };
  await adminSession(page, permissions);
  const base = "**/api/admin/stock-transfers/7";
  await page.route(base, (r) => json(r, { transfer: s.transfer, commitments: [commitment(11, "20261225-AAAAAA", 0, "ALLOCATED"), commitment(12, "20261225-BBBBBB", 2)], ledgers: [LEDGER] }));
  await page.route(`${base}/close`, (r) => {
    log.closes.push(r.request().postDataJSON());
    if (s.conflict-- > 0) return json(r, { code: "TRANSFER_SHORTAGE_UNCONFIRMED", detail: "취소될 주문 2장이 남아 있습니다. 주문 담당자가 먼저 확정해야 닫을 수 있습니다.", cancelQty: 2 }, 409);
    return json(r, { transfer: { inboundPlanId: 7 }, converted: [CONVERT] });
  });
  await page.route(`${base}/arrivals`, (r) => {
    log.arrivals.push(r.request().postDataJSON());
    s.transfer = transfer({ SHORTAGE_QTY: 1 });
    return json(r, { transfer: { inboundPlanId: 7, inspectionPendingQty: 1, shortageQty: 1 }, converted: [{ qty: 2 }] }, 201);
  });
  await page.goto(`${ADMIN}/stock-transfers/7`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("창고 이동 #7");
  return { log, s };
}
const dialog = (page: Page, name: string) => page.getByRole("dialog", { name });

test("모자라게 도착해도 취소하지 않고 확인할 수량을 알린다", async ({ page }) => {
  const { log } = await open(page, { RECEIVED_QTY: 0, IN_TRANSIT_QTY: 4, INSPECTED_NORMAL_QTY: 0, INSPECTION_PENDING_QTY: 0, COMMITTED_QTY: 4, INBOUND_PLAN_STATUS_CD: "PLANNED" });
  await expect(page.getByText(/주문 확인 대기/)).toHaveCount(0);
  await page.getByRole("button", { name: "도착 검수" }).click();
  const d = dialog(page, "도착 검수");
  await d.getByLabel("양품").fill("3");
  await expect(d.getByText("기다리는 주문보다 적게 받아도 주문은 취소되지 않습니다.", { exact: false })).toBeVisible();
  await expect(d.getByRole("alert")).toHaveCount(0);
  await d.getByLabel("불량").fill("1");
  await expect(d.getByRole("alert")).toContainText("1장 모자랍니다");
  await expect(d.getByRole("alert")).toContainText("주문을 취소할지는 주문 담당자가 정합니다.");
  await d.getByRole("button", { name: "검수 반영" }).click();
  await expect(page.getByRole("status")).toContainText("취소는 주문 담당자가 정합니다.");
  await expect(page.getByRole("heading", { level: 1 })).toContainText("주문 확인 대기 2장");
  expect(log.arrivals).toEqual([{ goodQty: 3, defectiveQty: 1 }]);
});

test("물류 화면에는 주문을 취소하는 단추가 없고, 취소될 주문이 남으면 접수를 닫지 못한다", async ({ page }) => {
  const { log, s } = await open(page, { SHORTAGE_QTY: 1 });
  await expect(page.getByRole("heading", { level: 1 })).toContainText("주문 확인 대기 2장");
  await expect(page.getByText("기다릴지 취소할지는 주문 담당자가 정합니다.", { exact: false })).toBeVisible();
  await expect(page.getByRole("button", { name: /취소/ })).toHaveCount(0);
  await page.getByRole("button", { name: "접수 종료" }).click();
  const d = dialog(page, "접수 종료");
  s.conflict = 1;
  await d.getByRole("button", { name: "접수 종료" }).click();
  await expect(d.getByRole("alert").first()).toContainText("주문 담당자가 먼저 확정해야");
  const axe = await new AxeBuilder({ page }).include("[role=dialog], dialog").analyze();
  expect(axe.violations.map((v) => v.id)).toEqual([]);
  await d.getByRole("button", { name: "접수 종료" }).click();   // 확정된 뒤
  await expect(page.getByRole("status")).toContainText("접수를 닫았습니다.");
  expect(log.closes).toEqual([null, null]);
});

test("출발 전 등록 취소", async ({ page }) => {
  await open(page, { INBOUND_PLAN_STATUS_CD: "PLANNED", TRANSFER_SHIPPED_QTY: 0, RECEIVED_QTY: 0, IN_TRANSIT_QTY: 0, INSPECTION_PENDING_QTY: 0, COMMITTED_QTY: 0 });
  await page.getByRole("button", { name: "등록 취소" }).click();
  await dialog(page, "등록 취소").getByRole("button", { name: "등록 취소" }).click();
  await expect(page.getByRole("status")).toContainText("이동 등록을 취소했습니다.");
});

test("정정 창은 검수 대기로 둔 양품까지 도착 수량으로 보이고, 쓰기 권한이 없으면 단추가 없다", async ({ page }) => {
  await open(page);
  await page.getByRole("button", { name: "정정" }).click();
  await expect(page.getByLabel("올바른 양품")).toHaveValue("3");
  await page.unrouteAll({ behavior: "ignoreErrors" });
  await open(page, {}, ["INV_STOCK:READ"]);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("주문 확인 대기 1장");
  await expect(page.getByRole("button", { name: "접수 종료" })).toHaveCount(0);
});

test("목록: 주문 확인을 기다리는 이동만 찾는다", async ({ page }) => {
  await adminSession(page, ["INV_STOCK:READ"]);
  const seen: (string | null)[] = [];
  await page.route("**/api/admin/stock-transfers?**", (r) => (seen.push(new URL(r.request().url()).searchParams.get("decisionPending")), json(r, { page: 1, size: 50, totalCnt: 1, items: [transfer()] })));
  await page.goto(`${ADMIN}/stock-transfers`);
  await page.getByLabel("주문 확인을 기다림").check();
  await page.getByRole("button", { name: "검색", exact: true }).click();
  await expect.poll(() => seen.at(-1)).toBe("true");
  await expect(page.getByRole("table")).toContainText("주문 확인 대기");
});
