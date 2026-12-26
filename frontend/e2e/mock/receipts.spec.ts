import { evidencePdf } from "../evidence";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 입고·검수 화면 (4차, 30번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것은 아니다. 재고와 수량의 판정은 19번 백엔드 시험이 본다.
const ALL = ["SCM_WAREHOUSE_WORK:READ", "SCM_WAREHOUSE_WORK:WRITE", "SCM_PURCHASE_ORDER:READ", "SCM_PURCHASE_ORDER:WRITE", "INV_STOCK:READ"];
const NO = "RC261225-0001", INS = "IN261225-0001";
const plan = (id: number, o: object = {}) => ({ inboundPlanId: id, plannedDt: "2026-12-24", plannedQty: 100, receivedQty: 0, remainingQty: 100, warehouseId: 1, skuNo: `SKU-${id}`, sizeCd: "M", colorNm: "네이비", styleNo: "MW26FWKN101", styleNm: "울 니트", purchaseOrderNo: "PO2612-0001", supplierVendorId: 7, supplierNm: "한빛봉제", subcontractActAppliedYn: "Y", overdue: true, ...o });
const line = (id: number, o: object = {}) => ({ receiptLineId: id, receiptLineHandlingCd: "RECEIVE", skuId: 100 + id, skuNo: `SKU-${id}`, sizeCd: id === 1 ? "M" : "L", colorNm: "네이비", styleNo: "MW26FWKN101", styleNm: "울 니트", inboundPlanId: id, plannedQty: 100, countedQty: 0, receivedQty: 0, purchaseOrderNo: "PO2612-0001", ...o });
const receipt = (o: object = {}) => ({ receiptNo: NO, warehouseNm: "이천 출고 센터", workStatusCd: "IN_PROGRESS", arrivedAt: "2026-12-25T09:00:00", rowVer: 5, lines: [line(1), line(2)], corrections: [], inspections: [], deliveryReceipts: [], certificateRequired: true, noticeDueAt: "2027-01-04T09:00:00", noticeOverdue: false,
  actions: { count: null, complete: "센 수량이 없습니다.", cancel: null }, ...o });
const inspection = (o: object = {}) => ({ inspectionNo: INS, receiptNo: NO, arrivedAt: "2026-12-25T09:00:00", workStatusCd: "WAITING", rowVer: 2, lines: [], targets: [line(1, { receivedQty: 100, uninspectedQty: 100 })], actions: { save: null, complete: "검수 결과를 먼저 저장해 주세요.", cancel: null }, ...o });
const result = (o: object = {}) => ({ receiptInspectionLineId: 31, inboundPlanId: 1, skuNo: "SKU-1", sizeCd: "M", stockLotNo: "LT261225-0001", manufacturedYm: "202612", inspectedQty: 100, normalQty: 97, defectiveQty: 3, defectReason: { STAIN: 3 }, defectPhotoCnt: 0, ...o });
async function open(page: Page, path: string, o: { r?: unknown; i?: unknown; perms?: string[] } = {}) {
  await adminSession(page, o.perms ?? ALL);
  await page.route("**/api/admin/receipts/expected*", (r) => json(r, [plan(1), plan(2, { warehouseId: 2 }), plan(3, { supplierVendorId: 8, supplierNm: "다른봉제" })]));
  await page.route("**/api/admin/receipts?*", (r) => json(r, { page: 1, size: 50, totalCnt: 1, items: [{ receiptNo: NO, warehouseId: 1, warehouseNm: "이천 출고 센터", workStatusCd: "COMPLETED", arrivedAt: "2026-12-25T09:00:00", uninspectedQty: 100, plannedQty: 100, countedQty: 105, pendingQty: 5, supplierNm: "한빛봉제" }] }));
  await page.route(`**/api/admin/receipts/${NO}`, (r) => json(r, o.r ?? receipt()));
  await page.route(`**/api/admin/receipt-inspections/${INS}`, (r) => json(r, o.i ?? inspection()));
  await page.goto(`${ADMIN}${path}`);
}

test("입고 시작: 다른 창고와 협력사는 함께 고를 수 없고, 이미 열린 입고면 그리로 이어 준다", async ({ page }) => {
  let sent: unknown;
  await open(page, "/receipts/new");
  await page.route("**/api/admin/receipts", (r) => { sent = r.request().postDataJSON(); return json(r, { code: "RECEIPT_ALREADY_OPEN", detail: "이 예정을 받는 끝나지 않은 입고가 있습니다.", receiptNo: NO }, 409); });
  await page.getByRole("checkbox", { name: "PO2612-0001 SKU-1" }).check();
  await expect(page.getByRole("checkbox", { name: "PO2612-0001 SKU-2" })).toBeDisabled();
  await expect(page.getByRole("checkbox", { name: "PO2612-0001 SKU-3" })).toBeDisabled();
  await page.getByRole("button", { name: "1건으로 입고 시작" }).click();
  await page.getByRole("alert").getByRole("link", { name: `${NO} 열기` }).click();
  await expect(page).toHaveURL(new RegExp(`/receipts/${NO}$`));
  expect(sent).toMatchObject({ warehouseId: 1, inboundPlanIds: [1] });
});

test("세기: 바코드의 Enter는 저장하지 않고 줄로 가며, 모든 줄과 예정에 없는 상품을 함께 보낸다", async ({ page }) => {
  const sent: Record<string, unknown>[] = [];
  await open(page, `/receipts/${NO}`);
  await page.route(`**/receipts/${NO}/count`, (r) => { sent.push(r.request().postDataJSON()); return json(r, receipt({ rowVer: 6 })); });
  await page.route("**/api/admin/stocks?*", (r) => {
    const code = new URL(r.request().url()).searchParams.get("barcode");
    const row = code === "8801" ? { SKU_ID: 102, SKU_NO: "SKU-2", STYLE_NM: "울 니트", COLOR_DISPLAY_NM: "네이비", SIZE_CD: "L" } : code === "8809" ? { SKU_ID: 900, SKU_NO: "SKU-9", STYLE_NM: "코트", COLOR_DISPLAY_NM: "블랙", SIZE_CD: "M" } : null;
    return json(r, { page: 1, size: 1, totalCnt: row ? 1 : 0, totals: {}, items: row ? [row] : [] });
  });
  const scan = page.getByLabel("바코드, SKU 코드 또는 품번");
  await scan.fill("8801");
  await scan.press("Enter");
  await expect(page.getByLabel("네이비 L 센 수량")).toBeFocused();
  await page.getByLabel("네이비 L 센 수량").fill("105");
  await page.getByLabel("네이비 L 센 수량").press("Enter");
  expect(sent).toHaveLength(0);
  await scan.fill("0000");
  await scan.press("Enter");
  await expect(page.getByText(/찾은 상품이 없습니다/)).toBeVisible();
  await scan.fill("8809");
  await scan.press("Enter");
  await expect(page.getByRole("button", { name: "센 수량 저장" })).toBeDisabled();
  await page.getByLabel("코트 블랙 / M 센 수량").fill("2");
  await page.getByRole("button", { name: "센 수량 저장" }).click();
  await expect(page.getByText("센 수량을 저장했습니다.")).toBeVisible();
  expect(sent).toEqual([{ rowVer: 5, lines: [{ receiptLineId: 1, countedQty: 0 }, { receiptLineId: 2, countedQty: 105 }], extras: [{ skuId: 900, countedQty: 2 }] }]);
});

test("상품 찾기: 품번으로 찾으면 골라야 하고, 품번은 맞는데 사이즈가 다르면 그렇게 알린다", async ({ page }) => {
  await open(page, `/receipts/${NO}`);
  await page.route("**/api/admin/stocks?*", (r) => {
    const q = new URL(r.request().url()).searchParams;
    const items = q.get("styleNo") ? [102, 102, 950].map((id) => ({ SKU_ID: id, SKU_NO: `SKU-${id}`, STYLE_NO: "MW26FWKN101", STYLE_NM: "울 니트", COLOR_DISPLAY_NM: "네이비", SIZE_CD: id === 102 ? "L" : "XL" })) : [];
    return json(r, { page: 1, size: 100, totalCnt: items.length, totals: {}, items });
  });
  await page.getByLabel("바코드, SKU 코드 또는 품번").fill("MW26FWKN101");
  await page.getByRole("button", { name: "상품 찾기" }).click();
  const pick = page.getByRole("group", { name: "상품 고르기" }).getByRole("button");
  await expect(pick).toHaveCount(2);
  await pick.filter({ hasText: "XL" }).click();
  await expect(page.getByText(/품번은 맞지만 컬러나 사이즈가 예정과 다릅니다/)).toBeVisible();
  await expect(page.getByLabel("울 니트 네이비 / XL 센 수량")).toBeFocused();
});

test("입고 완료: 하도급이면 수령증명서의 일시와 파일이 있어야 한다", async ({ page }) => {
  let url = "", type = "";
  await open(page, `/receipts/${NO}`, { r: receipt({ lines: [line(1, { countedQty: 90, receivedQty: 90 })], actions: { count: null, complete: null } }) });
  await page.route(`**/receipts/${NO}/complete?*`, (r) => { url = r.request().url(); type = r.request().headers()["content-type"] ?? ""; return json(r, { ...receipt({ workStatusCd: "COMPLETED", actions: {} }), applied: false }); });
  await page.getByRole("button", { name: "입고 완료" }).click();
  const d = page.getByRole("dialog");
  await expect(d).toContainText("예정보다 적게 받는 줄이 1개");
  await expect(d.getByRole("button", { name: "입고 완료" })).toBeDisabled();
  await d.getByLabel("수령증명서 발급 일시").fill("2026-12-25T10:00");
  await expect(d.getByRole("button", { name: "입고 완료" })).toBeDisabled();
  await d.getByLabel("수령증명서 PDF").setInputFiles({ name: "c.pdf", mimeType: "application/pdf", buffer: evidencePdf() });
  await d.getByRole("button", { name: "입고 완료" }).click();
  await expect(page.getByText("이미 완료한 입고입니다.")).toBeVisible();
  expect(new URL(url).searchParams.get("rowVer")).toBe("5");
  expect(new URL(url).searchParams.get("certificateIssuedAt")).toBe("2026-12-25T10:00:00");
  expect(type).toContain("multipart/form-data");
});

test("처리 대기: 막힌 받기는 까닭과 발주로 가는 길을 보이고, 받으면 새 입고로 이어 준다", async ({ page }) => {
  const wait = (id: number, o: object) => line(id, { receiptLineHandlingCd: "PENDING", countedQty: 5, plannedQty: null, ...o });
  await open(page, `/receipts/${NO}`, { r: receipt({ workStatusCd: "COMPLETED", actions: {}, lines: [line(1, { receivedQty: 100, currentReceivedQty: 100, normalQty: 0, defectiveQty: 0, uninspectedQty: 100 }), wait(8, { actions: { returnGoods: null, accept: "발주 변경 \"초과분 수락\"을 먼저 결재해야 합니다." } }), wait(9, { actions: { returnGoods: null, accept: null } })] }) });
  await page.route("**/receipt-lines/9/decide", (r) => json(r, { receiptNo: NO, createdReceiptNo: "RC261225-0002" }));
  const blocked = page.getByRole("article", { name: "처리 대기 SKU-8" });
  await expect(blocked.getByRole("button", { name: "받기" })).toBeDisabled();
  await expect(blocked.getByRole("link", { name: "발주에서 변경 요청하기" })).toBeVisible();
  await page.getByRole("article", { name: "처리 대기 SKU-9" }).getByRole("button", { name: "받기" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "받기" }).click();
  await expect(page.getByRole("link", { name: "RC261225-0002 열기" })).toBeVisible();
});

test("검수: 합이 넘치면 저장하지 못하고, 불량은 사유의 합으로 보내며, 빈 줄은 보내지 않는다", async ({ page }) => {
  let sent: unknown;
  await open(page, `/receipt-inspections/${INS}`);
  await page.route(`**/receipt-inspections/${INS}`, (r) => (r.request().method() === "PUT" ? ((sent = r.request().postDataJSON()), json(r, inspection({ rowVer: 3 }))) : json(r, inspection())));
  await page.getByRole("textbox", { name: "제조연월" }).fill("2026-12");
  await page.getByLabel("정상 수량").fill("98");
  await page.getByLabel("오염").fill("3");
  await expect(page.getByRole("alert")).toContainText("1개 많습니다");
  await expect(page.getByRole("button", { name: "결과 저장" })).toBeDisabled();
  await page.getByLabel("정상 수량").fill("97");
  await page.getByRole("button", { name: "다른 제조연월 더하기" }).click();
  await page.getByRole("button", { name: "결과 저장" }).click();
  await expect(page.getByText(/검수 결과를 저장했습니다/)).toBeVisible();
  expect(sent).toEqual({ rowVer: 2, lines: [{ inboundPlanId: 1, manufacturedYm: "202612", normalQty: 97, defectiveQty: 3, defectReasons: { STAIN: 3 } }] });
});

test("검수: 저장하지 않은 글이 있으면 완료할 수 없고, 불량 사진 번호는 1부터다", async ({ page }) => {
  await open(page, `/receipt-inspections/${INS}`, { i: inspection({ workStatusCd: "IN_PROGRESS", lines: [result({ defectPhotoCnt: 1 })], actions: { save: null, complete: null, cancel: null } }) });
  await expect(page.getByRole("link", { name: /불량 사진 1/ })).toHaveAttribute("href", `/api/admin/receipt-inspections/${INS}/lines/31/photos/1`);
  await expect(page.getByRole("button", { name: "검수 완료" })).toBeEnabled();
  await page.getByLabel("정상 수량").fill("90");
  await expect(page.getByRole("button", { name: "검수 완료" })).toBeDisabled();
  await expect(page.getByText("바꾼 내용을 먼저 저장해 주세요.")).toBeVisible();
});

test("검사 결과 통지: 검수를 마친 그 분에도 적을 수 있게 초까지 보낸다", async ({ page }) => {
  let at: string | null = "";
  await open(page, `/receipts/${NO}`, { r: receipt({ workStatusCd: "COMPLETED", lines: [line(1, { receivedQty: 100, currentReceivedQty: 100, normalQty: 100, defectiveQty: 0, uninspectedQty: 0 })], actions: { notifyResult: null } }) });
  await page.route(`**/receipts/${NO}/inspection-notice?*`, (r) => { at = new URL(r.request().url()).searchParams.get("notifiedAt"); return json(r, receipt({ workStatusCd: "COMPLETED", actions: {} })); });
  await page.getByRole("button", { name: "검사 결과 통지 적기" }).click();
  const d = page.getByRole("dialog");
  await d.getByLabel("알린 일시 (필수)").fill("2026-12-25T10:00:07");
  await d.getByLabel("보낸 통지서 PDF (필수)").setInputFiles({ name: "n.pdf", mimeType: "application/pdf", buffer: evidencePdf() });
  await d.getByRole("button", { name: "저장" }).click();
  await expect(page.getByText("검사 결과를 알린 것을 적었습니다.")).toBeVisible();
  expect(at).toBe("2026-12-25T10:00:07");
});

test("권한: 조회만 있으면 바꾸는 단추가 없고 입고 시작 주소도 막힌다", async ({ page }) => {
  await open(page, "/receipts", { perms: ["SCM_WAREHOUSE_WORK:READ"] });
  await expect(page.getByRole("link", { name: NO })).toBeVisible();
  await expect(page.getByRole("link", { name: "입고 시작" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "PO2612-0001" })).toHaveCount(0);
  await page.goto(`${ADMIN}/receipts/new`);
  await expect(page.getByRole("form", { name: "입고 시작" })).toHaveCount(0);
});

for (const [name, path] of [["목록", "/receipts"], ["시작", "/receipts/new"], ["상세", `/receipts/${NO}`], ["검수", `/receipt-inspections/${INS}`]])
  test(`접근성과 좁은 화면: ${name}`, async ({ page }) => {
    await open(page, path, { i: inspection({ lines: [result()] }) });
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText("불러오는 중…")).toHaveCount(0);
    expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
    await expect(page.getByText(/undefined|NaN/)).toHaveCount(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  });
