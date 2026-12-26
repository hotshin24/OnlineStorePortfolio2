import { evidencePdf } from "../evidence";
import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 업체 반품·반출·입고 원가 (4차, 30번, IM-1590 A). 서버 없이 정해 둔 응답으로 화면만 본다.
const P = "SCM_PURCHASE_ORDER", MAKER = [`${P}:READ`, `${P}:WRITE`], APPROVER = [`${P}:READ`, `${P}:APPROVE`], STORE = ["SCM_WAREHOUSE_WORK:READ", "SCM_WAREHOUSE_WORK:WRITE"];
const item = { skuNo: "SKU-1", sizeCd: "M", colorNm: "네이비", styleNm: "울 니트" };
const vr = (status: string, actions: Record<string, string | null> = {}, over: Record<string, unknown> = {}) => ({
  ...item, vendorReturnNo: "VR2612-0001", vendorReturnStatusCd: status, vendorReturnTypeCd: "RETURN_DEDUCT", supplierVendorId: 7, supplierNm: "한빛어패럴", purchaseOrderNo: "PO2612-0001", receiptNo: "RC261220-0001", returnQty: 3, supplierReceivedQty: null,
  deductionAmt: 114000, agreedDeductionAmt: null, subcontractActAppliedYn: "Y", processedByAdminNm: "김생산", createdAt: "2026-12-21T10:00:00", rowVer: 2, faultCd: "SUPPLIER", returnReasonCn: "올 풀림", supplierAgreedAt: "2026-12-21T11:00:00",
  disposal: [], ledgers: [], statusHistory: [{ changedAt: "2026-12-21T10:00:00", afterStatusCd: "DRAFT", adminNm: "김생산" }], actions, ...over,
});
const pdf = { name: "a.pdf", mimeType: "application/pdf", buffer: evidencePdf() };
const dialog = (page: Page, name: string) => page.getByRole("dialog", { name });
const pick = async (page: Page, name: string, option: string) => { await page.getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option, exact: true }).click(); };
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};

test("작성: 불합격이 있는 납품을 고르고, 저장한 뒤 합의가 막히면 상세에 까닭을 보인다", async ({ page }) => {
  await adminSession(page, MAKER);
  let made: unknown;
  await page.route("**/api/admin/vendor-returns/returnable?*", (r) => json(r, [{ ...item, deliveryReceiptId: 9, receiptNo: "RC261220-0001", receivedAt: "2026-12-20T10:00:00", receivedQty: 100, failedQty: 3, returnedQty: 0, returnableQty: 3, unitPriceAmt: 38000, deductibleAmt: 3800000, subcontractActAppliedYn: "Y", supplierVendorId: 7 }]));
  await page.route("**/api/admin/vendor-returns", (r) => { made = r.request().postDataJSON(); return json(r, vr("DRAFT"), 201); });
  await page.route("**/api/admin/vendor-returns/VR2612-0001/agreement", (r) => json(r, { code: "VENDOR_RETURN_INPUT_INVALID", detail: "합의한 일시는 지금까지여야 합니다." }, 400));
  await page.route("**/api/admin/vendor-returns/VR2612-0001", (r) => json(r, vr("DRAFT", { agree: null, cancel: null }, { supplierAgreedAt: null })));
  await page.goto(`${ADMIN}/vendor-returns/new?orderNo=PO2612-0001`);
  await page.getByRole("radio", { name: /울 니트 네이비 \/ M/ }).check();
  await expect(page.getByText("돌려보낼 수 있는 수량")).toBeVisible();
  await pick(page, "종류", "반품 후 차감");
  await pick(page, "누구 책임", "회사가 준 원재료 불량");
  await expect(page.getByText("하도급법 10조 2항", { exact: false })).toBeVisible();
  await pick(page, "누구 책임", "협력사");
  const save = page.getByRole("button", { name: "저장", exact: true });
  await page.getByLabel("돌려보낼 수량", { exact: true }).fill("4");
  await expect(page.getByRole("alert")).toContainText("돌려보낼 수 있는 수량은 3장");
  await page.getByLabel("돌려보낼 수량", { exact: true }).fill("3");
  await page.getByLabel(/깎을 금액/).fill("114000");
  await expect(save).toBeDisabled();
  await page.getByLabel("까닭 (필수)").fill("올 풀림");
  await page.getByLabel(/협력사와 합의한 일시/).fill("2026-12-21T11:00");
  await clean(page);
  await save.click();
  await expect(page).toHaveURL(/VR2612-0001$/);
  await expect(page.getByRole("alert").first()).toContainText("반품은 저장했지만 합의 일시를 적지 못했습니다.");
  expect(made).toEqual({ deliveryReceiptId: 9, vendorReturnTypeCd: "RETURN_DEDUCT", faultCd: "SUPPLIER", returnReasonCn: "올 풀림", returnQty: 3, deductionAmt: 114000, replacementDueDt: null });
});

test("승인: 하도급 차감이면 발주서의 감액 조건과 서면이 있어야 하고, 작성자는 막힌다", async ({ page }) => {
  await adminSession(page, APPROVER);
  let self = true, body = "";
  await page.route("**/api/admin/vendor-returns/VR2612-0001", (r) => json(r, vr("DRAFT", { approve: self ? "작성한 사람은 할 수 없습니다." : null })));
  await page.route("**/api/admin/purchase-orders/PO2612-0001", (r) => json(r, { documents: [{ documentVer: 1, deductionCondition: [{ key: "D1", content: "불량은 단가만큼" }] }] }));
  await page.route("**/api/admin/vendor-returns/VR2612-0001/approve", (r) => { body = r.request().postDataBuffer()?.toString("utf8") ?? ""; return json(r, vr("APPROVED")); });
  await page.goto(`${ADMIN}/vendor-returns/VR2612-0001`);
  await expect(page.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
  await expect(page.getByText("작성한 사람은 할 수 없습니다.")).toBeVisible();
  await expect(page.getByRole("region", { name: "재고와 대금의 지금 상태" })).toContainText("아직 줄지 않음");
  self = false;
  await page.reload();
  await page.getByRole("button", { name: "승인", exact: true }).click();
  const d = dialog(page, "업체 반품 승인"), go = d.getByRole("button", { name: "승인", exact: true });
  await expect(d).toContainText("승인해도 재고와 대금은 아직 그대로입니다.");
  await expect(go).toBeDisabled();
  await pick(page, "발주서에 적은 감액 조건", "D1: 불량은 단가만큼");
  await d.getByLabel("협력사에 서면을 준 일시").fill("2026-12-21T12:00");
  await d.locator("input[type=file]").setInputFiles(pdf);
  await go.click();
  await expect(page.getByRole("status").first()).toContainText("물류가 내보내면");
  for (const t of ['name="conditionKey"', "D1", "2026-12-21T12:00:00", 'name="noticeFile"']) expect(body).toContain(t);
});

test("받은 수량이 다르면 까닭을 받고, 세 수량을 나란히 보인다", async ({ page }) => {
  await adminSession(page, MAKER);
  let sent: Record<string, unknown> = {};
  const out = { disposal: [{ disposalNo: "DP261222-0001", disposalStatusCd: "COMPLETED", carriedOutAt: "2026-12-22T10:00:00", stockLotNo: "LOT-1", disposedQty: 3, carriedOutByAdminNm: "이물류" }], ledgers: [{ purchaseLedgerId: 3, purchaseLedgerEventCd: "DEDUCTION", krwAmt: -114000, occurredAt: "2026-12-22T10:00:00", supplierPaymentNo: "SP2612-0001" }] };
  let state = vr("CARRIED_OUT", { received: null }, out);
  await page.route("**/api/admin/vendor-returns/VR2612-0001", (r) => json(r, state));
  await page.route("**/api/admin/vendor-returns/VR2612-0001/supplier-receipt", (r) => { sent = r.request().postDataJSON(); return json(r, (state = vr("CARRIED_OUT", { received: null }, { ...out, supplierReceivedQty: 2, supplierReceivedAt: "2026-12-23T10:00:00", qtyDifferenceResolutionCn: "택배 분실" }))); });
  await page.goto(`${ADMIN}/vendor-returns/VR2612-0001`);
  await page.getByRole("button", { name: "협력사가 받은 수량 적기" }).click();
  const d = dialog(page, "협력사가 받은 수량 적기"), go = d.getByRole("button", { name: "저장" });
  await d.getByLabel("협력사가 받은 수량").fill("2");
  await expect(go).toBeDisabled();
  await d.getByLabel(/수량이 다른 까닭/).fill("택배 분실");
  await go.click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("수량 다름");
  await expect(page.getByText("1장 모자람")).toBeVisible();
  await expect(page.getByRole("region", { name: "재고와 대금의 지금 상태" })).toContainText("-114,000원");
  await expect(page.getByRole("link", { name: "SP2612-0001" })).toHaveCount(0);   // 대금 조회 권한이 없으면 번호만
  expect(sent).toMatchObject({ rowVer: 2, receivedQty: 2, resolution: "택배 분실" });
  expect(String(sent.receivedAt)).toMatch(/T\d\d:\d\d:\d\d$/);
  await clean(page);
});

test("반출: 물류 화면에는 금액이 없고, 승인받은 수량과 같고 인계 PDF가 있어야 한다", async ({ page }) => {
  await adminSession(page, STORE);
  let sent = 0, body = "";
  const row = { ...item, vendorReturnNo: "VR2612-0001", vendorReturnTypeCd: "RETURN_DEDUCT", supplierNm: "한빛어패럴", purchaseOrderNo: "PO2612-0001", receiptNo: "RC261220-0001", warehouseId: 1, returnQty: 3, returnReasonCn: "올 풀림", approvedAt: "2026-12-21T13:00:00", rowVer: 3 };
  await page.route("**/api/admin/vendor-return-carry-outs", (r) => json(r, sent ? [] : [row]));
  await page.route("**/api/admin/vendor-return-carry-outs/VR2612-0001", async (r) => {
    if (r.request().method() === "GET") return json(r, { ...row, vendorReturnStatusCd: "APPROVED", lots: [{ stockLotId: 5, stockLotNo: "LOT-1", manufacturedYm: "202611", defectiveQty: 3 }], defectiveLocations: [{ warehouseLocationId: 8, locationCd: "D-01-01" }, { warehouseLocationId: 9, locationCd: "D-01-02" }] });
    sent++; body = r.request().postDataBuffer()?.toString("utf8") ?? "";
    return json(r, { disposalNo: "DP261222-0001" }, 201);
  });
  await page.goto(`${ADMIN}/vendor-return-carry-outs`);
  await page.getByRole("link", { name: "VR2612-0001" }).click();
  const go = page.getByRole("button", { name: "내보냈습니다" });
  await pick(page, "꺼낸 자리", "D-01-02");
  await page.getByLabel("내보낼 수량").fill("2");
  await page.locator("input[type=file]").setInputFiles(pdf);
  await expect(page.getByText("적은 수량 2 / 승인받은 수량 3")).toBeVisible();
  await expect(go).toBeDisabled();
  await page.getByLabel("내보낼 수량").fill("3");
  await expect(page.locator("main")).not.toContainText("원");   // 금액 없음
  await clean(page);
  await go.click();
  await dialog(page, "내보내기 확인").getByRole("button", { name: "내보냈습니다" }).dblclick();
  await expect(page.getByRole("status").first()).toContainText("처분 번호 DP261222-0001");
  await expect(page.getByText("내보낼 물건이 없습니다.")).toBeVisible();
  expect(sent).toBe(1);
  expect(body).toContain('{"rowVer":3,"lots":[{"stockLotId":5,"fromWarehouseLocationId":9,"qty":3}]}');
});

test("목록과 입고 원가: 메뉴 자리, 조건, 임시와 되돌린 줄", async ({ page }) => {
  await adminSession(page, [...APPROVER, "SCM_IMPORT_COST:READ"]);
  const asked: string[] = [];
  await page.route("**/api/admin/vendor-returns?*", (r) => { asked.push(new URL(r.request().url()).search); return json(r, { page: 1, size: 20, totalCnt: 1, items: [vr("CARRIED_OUT", {}, { supplierReceivedQty: 2 })] }); });
  await page.route("**/api/admin/receipt-costs?*", (r) => json(r, { page: 1, size: 20, totalCnt: 1, items: [{ receiptCostId: 1, receiptNo: "RC261220-0001", arrivedAt: "2026-12-20T10:00:00", purchaseOrderNo: "PO2612-0001", styleNo: "MW26FWKN101", ...item, costStatusCd: "PROVISIONAL", receiptQty: 100, goodsKrwAmt: 3800000, providedMaterialCostAmt: 0, landedCostAmt: 0, totalCostAmt: 3800000, confirmedUnitCostAmt: null, reversedYn: "N" }] }));
  await page.route("**/api/admin/receipt-costs/summary?*", (r) => json(r, [{ ...item, receiptQty: 100, totalCostAmt: 3800000, averageUnitCostAmt: 38000, provisionalQty: 100, targetCostAmt: 39000 }]));
  await page.goto(`${ADMIN}/vendor-returns`);
  await expect(page.getByRole("row", { name: /VR2612-0001/ })).toContainText("수량 다름");
  await page.getByRole("checkbox", { name: "내가 승인할 것만" }).check();
  await page.getByRole("button", { name: "검색", exact: true }).click();
  await expect.poll(() => asked.at(-1)).toContain("waitingForMe=true");
  expect(asked[0]).toContain("status=OPEN");
  await clean(page);
  await page.goto(`${ADMIN}/receipt-costs?purchaseOrderNo=PO2612-0001`);
  await expect(page.getByRole("region", { name: "평균 원가" })).toContainText("39,000원");
  await expect(page.getByRole("region", { name: "입고 원가 목록" })).toContainText("임시");
  await clean(page);
});
