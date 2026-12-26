import { evidencePdf } from "../evidence";
import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 운영자재 (4차, 30번, IM-1597 A, IC-603 A). 모양은 19번 AdminSupplyController·AdminSupplyPurchaseController·AdminSupplyTransferController. 가짜 응답으로 화면만 본다.
const READ = ["INV_STOCK:READ"], WRITE = [...READ, "INV_STOCK:WRITE"], APPROVE = [...WRITE, "INV_STOCK:APPROVE", "SYS_ADMIN_USER:READ"];
const stock = { supplyStockId: 5, warehouseId: 1, warehouseNm: "이천 출고 센터", supplyItemId: 9, supplyItemCd: "SP0009", supplyItemNm: "택배 박스 중", supplyItemTypeCd: "BOX", stockUnitCd: "PIECE", boxSizeCd: "MEDIUM", useYn: "Y", normalQty: 40, incomingQty: 0, reorderPointQty: 100, orderLotQty: 500, warehouseLocationId: 3, locationCd: "A-01-01", lastUsedAt: "2026-12-24T23:50:00", lastCountedAt: null, rowVer: 2, lowYn: "Y" };
const item = { supplyItemId: 9, supplyItemCd: "SP0009", supplyItemNm: "택배 박스 중", supplyItemTypeCd: "BOX", stockUnitCd: "PIECE", inboundPackQty: 50, boxSizeCd: "MEDIUM", defaultVendorId: null, defaultVendorNm: null, useYn: "Y", useStatusChangedAt: "2026-12-01T09:00:00", itemStopReasonCd: null, itemStopReasonCn: null, totalQty: 40, rowVer: 1 };
const ledger = (o = {}) => ({ supplyLedgerId: 71, supplyLedgerReasonCd: "PACKAGING_USE", businessDt: "2026-12-24", normalDeltaQty: -12, adjustmentDetailReasonCd: null, reasonNoteCn: null, reversedSupplyLedgerId: null, stockTransferNo: null, requestedByAdminUserId: null, approvedByAdminUserId: null, createdByTypeCd: "BATCH", createdBy: "INV_PACKAGING_USE", createdAt: "2026-12-24T23:50:00", correctableYn: "Y", ...o });
const plan = (o = {}) => ({ inboundPlanId: 31, supplyStockId: 5, warehouseId: 1, warehouseNm: "이천 출고 센터", supplyItemId: 9, supplyItemCd: "SP0009", supplyItemNm: "택배 박스 중", stockUnitCd: "PIECE", statusCd: "PARTIALLY_RECEIVED", closeReasonCd: null, plannedDt: "2026-12-20", initialPlannedDt: "2026-12-20", delayReasonCd: null, plannedQty: 500, receivedQty: 200, unreceivedCanceledQty: null, lastReceivedAt: "2026-12-21T10:00:00", closedAt: null, rowVer: 4, plannedBy: "3", plannedAt: "2026-12-10T10:00:00",
  receipts: [{ receiptId: 8, receiptNo: "RC261221-0001", arrivedAt: "2026-12-21T10:00:00", incomingWaybillNo: null, originalReceiptId: null, receivedQty: 200, correctable: 1, receivedBy: "3", recordedAt: "2026-12-21T10:05:00" }], ...o });
const NO = "TF261225-0001";
const move = (o = {}) => ({ stockTransferNo: NO, fromSupplyStockId: 5, toSupplyStockId: 6, fromWarehouseId: 1, fromWarehouseNm: "이천 출고 센터", toWarehouseId: 2, toWarehouseNm: "부산 보관 센터", supplyItemId: 9, supplyItemCd: "SP0009", supplyItemNm: "택배 박스 중", stockUnitCd: "PIECE", sentAt: "2026-12-25T10:00:00", sentBy: "3", reasonNoteCn: null, sentQty: 30, canceledYn: "N", receivedQty: 0, lostQty: 0, inTransitQty: 30, statusCd: "IN_TRANSIT",
  lines: [{ supplyLedgerId: 90, warehouseId: 1, supplyLedgerReasonCd: "TRANSFER_OUT", adjustmentDetailReasonCd: null, businessDt: "2026-12-25", normalDeltaQty: -30, reasonNoteCn: null, reversedSupplyLedgerId: null, requestedByAdminUserId: null, approvedByAdminUserId: null, createdBy: "3", createdAt: "2026-12-25T10:00:00", correctableYn: "N" }], ...o });

type Sent = { url: string; key?: string; body: Record<string, unknown> | null };
async function open(page: Page, perms: string[], o: { plan?: object; move?: object; scopes?: number[] } = {}) {
  const s = { sent: [] as Sent[], fail: null as unknown };
  await adminSession(page, perms);
  if (o.scopes) await page.route("**/api/admin/me", (r) => json(r, { adminUserId: 1, loginId: "admin.root", adminNm: "시험", adminUserStatusCd: "ACTIVE", stage: "ACTIVE", permissions: perms, warehouseScopes: o.scopes, superAdmin: false }));
  await page.route("**/api/admin/stock-exceptions**", (r) => json(r, []));
  await page.route("**/api/admin/stocks/options", (r) => json(r, { brands: [], seasons: [], categories: [], stocktakeApprovalQty: 10 }));
  await page.route("**/api/admin/admin-users**", (r) => json(r, [{ adminUserId: 1, loginId: "admin.root", adminNm: "시험" }, { adminUserId: 3, loginId: "wh.ich", adminNm: "이창고" }]));
  await page.route(/\/api\/admin\/supply-(stocks|items|purchases|transfers)/, (r) => {
    const q = r.request(), url = new URL(q.url()).pathname.replace("/api/admin", "");
    if (q.method() !== "GET") {
      s.sent.push({ url, key: q.headers()["idempotency-key"], body: q.headers()["content-type"]?.includes("json") ? q.postDataJSON() : null });
      if (s.fail) return json(r, s.fail, 409);
      return json(r, url.endsWith("/count") ? { diff: Number(q.postDataJSON().countedQty) - 40, approved: false } : url.endsWith("/disposal") ? { disposalNo: "DP261225-0001", supplyLedgerId: 99, leftQty: 35 } : url.includes("transfers") ? move(o.move) : url.includes("purchases") ? plan(o.plan) : url.includes("items") ? item : {});
    }
    if (url === "/supply-stocks") return json(r, [stock]);
    if (url.endsWith("/ledgers")) return json(r, [ledger(), ledger({ supplyLedgerId: 70, supplyLedgerReasonCd: "OPENING_STOCK", normalDeltaQty: 52, createdByTypeCd: "ADMIN", createdBy: "3" })]);
    if (url === "/supply-items") return json(r, [item]);
    if (url === "/supply-purchases") return json(r, [plan(o.plan)]);
    if (url === "/supply-transfers") return json(r, [move(o.move)]);
    return json(r, url.includes("purchases") ? plan(o.plan) : move(o.move));
  });
  return s;
}
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};
const choose = async (page: Page, name: string | RegExp, option: string | RegExp) => { await page.getByRole("dialog").getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option }).click(); };

test("재고 목록과 상세: 부족 표시, 조회만 되는 사람에게는 단추가 없다", async ({ page }) => {
  await open(page, READ);
  await page.goto(`${ADMIN}/supply-stocks`);
  await expect(page.getByText("부족", { exact: true })).toBeVisible();
  await expect(page.getByRole("button", { name: "창고에 품목 놓기" })).toHaveCount(0);
  await clean(page);
  await page.getByRole("link", { name: "SP0009 택배 박스 중" }).click();
  await expect(page.getByText("100개 이하")).toBeVisible();
  await expect(page.getByText("포장에 씀")).toBeVisible();
  for (const n of ["실사", "구매 예정 적기", "폐기", /정정$/]) await expect(page.getByRole("button", { name: n })).toHaveCount(0);
  await clean(page);
});

test("실사: 기준 안이면 바로, 넘으면 승인 권한이 없는 사람은 막힌다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/supply-stocks/5`);
  await page.getByRole("button", { name: "실사" }).click();
  const d = page.getByRole("dialog", { name: "실사" }), ok = d.getByRole("button", { name: "조정", exact: true });
  await d.getByLabel("센 수량").fill("20");
  await expect(d.getByRole("alert")).toContainText("승인 기준 10개를 넘습니다");
  await d.getByLabel("센 수량").fill("38");
  await choose(page, "까닭", "초과 발견");
  await expect(d.getByRole("alert")).toContainText("늘 때만");
  await choose(page, "까닭", "분실");
  await expect(ok).toBeDisabled();
  await d.getByLabel("설명 (필수)").fill("두 장 모자람");
  await clean(page);
  await ok.click();
  await expect(page.getByText("장부를 -2 고쳤습니다.")).toBeVisible();
  expect(s.sent[0].body).toEqual({ seenQty: 40, countedQty: 38, reasonCd: "LOSS", note: "두 장 모자람", requestedByAdminUserId: null });
});

test("실사와 폐기: 승인하는 사람은 요청한 사람을 골라야 하고 나를 고를 수 없다", async ({ page }) => {
  const s = await open(page, APPROVE);
  await page.goto(`${ADMIN}/supply-stocks/5`);
  await page.getByRole("button", { name: "실사" }).click();
  let d = page.getByRole("dialog", { name: "실사" });
  await d.getByLabel("센 수량").fill("20");
  await choose(page, "까닭", "분실");
  await d.getByLabel("설명 (필수)").fill("물에 젖어 버림");
  await expect(d.getByRole("button", { name: "조정", exact: true })).toBeDisabled();
  await d.getByRole("combobox", { name: /요청 관리자/ }).click();
  await expect(page.getByRole("option", { name: /시험/ })).toHaveCount(0);
  await page.getByRole("option", { name: /이창고/ }).click();
  await d.getByRole("button", { name: "승인하고 조정" }).click();
  await expect(d).toHaveCount(0);
  expect(s.sent[0].body).toMatchObject({ countedQty: 20, requestedByAdminUserId: 3 });
  await page.getByRole("button", { name: "폐기" }).click();
  d = page.getByRole("dialog", { name: "폐기" });
  const ok = d.getByRole("button", { name: "승인하고 폐기" });
  await d.getByLabel("폐기한 수량").fill("5");
  await d.getByLabel("까닭 (필수)").fill("찢어짐");
  await choose(page, /요청 관리자/, /이창고/);
  await expect(ok).toBeDisabled();   // 확인서가 없다
  await d.getByLabel(/폐기 확인서/).setInputFiles({ name: "waste.pdf", mimeType: "application/pdf", buffer: evidencePdf() });
  await clean(page);
  await ok.click();
  await expect(page.getByText("DP261225-0001로 폐기했습니다. 남은 수량 35")).toBeVisible();
});

test("원장 정정: 쓴 수량은 양수로 고치고, 그 사이 바뀌면 창에 까닭이 보인다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/supply-stocks/5`);
  await page.getByRole("button", { name: "원장 71 정정" }).click();
  const d = page.getByRole("dialog", { name: "원장 정정" });
  await d.getByLabel(/바른 수량/).fill("12");
  await expect(d.getByRole("alert")).toContainText("바뀐 수량이 없습니다.");
  await d.getByLabel(/바른 수량/).fill("10");
  await d.getByLabel("고치는 까닭 (필수)").fill("두 번 셈");
  s.fail = { code: "SUPPLY_STATE_CONFLICT", detail: "고칠 수 있는 원장이 아닙니다." };
  await d.getByRole("button", { name: "정정" }).click();
  await expect(d.getByRole("alert")).toContainText("고칠 수 있는 원장이 아닙니다.");
  expect(s.sent[0]).toMatchObject({ url: "/supply-stocks/5/ledgers/71/correction", body: { qty: 10, reason: "두 번 셈" } });
});

test("품목: 박스는 규격이 있어야 등록되고, 사용 중지에는 까닭이 필요하다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/supply-items`);
  await page.getByRole("button", { name: "품목 등록" }).click();
  let d = page.getByRole("dialog", { name: "품목 등록" });
  await d.getByLabel("이름").fill("택배 박스 대");
  await choose(page, "종류", "택배 박스");
  await choose(page, "재고를 세는 단위", "개");
  await expect(d.getByRole("button", { name: "저장" })).toBeDisabled();
  await choose(page, "박스 규격", /^대$/);
  await clean(page);
  await d.getByRole("button", { name: "저장" }).click();
  await expect(d).toHaveCount(0);
  expect(s.sent[0].body).toMatchObject({ supplyItemTypeCd: "BOX", stockUnitCd: "PIECE", boxSizeCd: "LARGE", inboundPackQty: null });
  await page.getByRole("button", { name: "사용 중지" }).click();
  d = page.getByRole("dialog", { name: "사용 중지" });
  await choose(page, "까닭", "기타");
  await expect(d.getByRole("button", { name: "사용 중지" })).toBeDisabled();
  await clean(page);
});

test("구매 입고: 남은 수량보다 많이 받을 수 없고, 화면에서 본 받은 수량을 함께 보낸다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/supply-purchases`);
  await expect(page.getByText("늦음", { exact: true })).toBeVisible();
  await clean(page);
  await page.getByRole("link", { name: /SP0009/ }).click();
  await clean(page);
  await page.getByRole("button", { name: "받은 수량 적기" }).click();
  const d = page.getByRole("dialog", { name: "받은 수량 적기" });
  await d.getByLabel("이번에 받은 수량").fill("301");
  await expect(d.getByRole("alert")).toContainText("남은 수량보다 많습니다.");
  await d.getByLabel("이번에 받은 수량").fill("300");
  await d.getByRole("button", { name: "받기" }).click();
  await expect(page.getByText("300개를 받아 재고에 더했습니다.")).toBeVisible();
  expect(s.sent[0].body).toMatchObject({ seenReceivedQty: 200, qty: 300, incomingWaybillNo: null });
});

test("창고 이동: 받는 창고 담당만 받고, 막혀 다시 눌러도 같은 키로 보낸다", async ({ page }) => {
  const s = await open(page, WRITE, { scopes: [2] });
  await page.goto(`${ADMIN}/supply-transfers`);
  await clean(page);
  await page.getByRole("link", { name: NO }).click();
  await expect(page.getByRole("button", { name: "이동 취소" })).toHaveCount(0);
  await clean(page);
  await page.getByRole("button", { name: "도착 받기" }).click();
  const d = page.getByRole("dialog", { name: "도착 받기" }), ok = d.getByRole("button", { name: "받기" });
  await d.getByLabel("받은 수량").fill("31");
  await expect(ok).toBeDisabled();
  await d.getByLabel("받은 수량").fill("30");
  s.fail = { code: "SUPPLY_STATE_CONFLICT", detail: "잠시 뒤 다시 하세요." };
  await ok.click();
  await expect(d.getByRole("alert")).toContainText("잠시 뒤 다시 하세요.");
  s.fail = null;
  await ok.click();
  await expect(page.getByText("30개를 받았습니다.")).toBeVisible();
  expect(s.sent[0].key).toBeTruthy();
  expect(s.sent[1].key).toBe(s.sent[0].key);
});

test("창고 이동: 보낸 창고 담당은 취소만 하고, 분실은 받은 수량과 따로 보인다", async ({ page }) => {
  await open(page, WRITE, { scopes: [1] });
  await page.goto(`${ADMIN}/supply-transfers/${NO}`);
  await expect(page.getByRole("button", { name: "이동 취소" })).toBeVisible();
  await expect(page.getByRole("button", { name: "도착 받기" })).toHaveCount(0);
  await open(page, WRITE, { move: { receivedQty: 30, lostQty: 4, inTransitQty: 0, statusCd: "DONE" } });
  await page.goto(`${ADMIN}/supply-transfers?all=Y`);
  await expect(page.getByRole("cell", { name: "26 (분실 4)" })).toBeVisible();
});
