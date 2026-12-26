import { evidencePdf } from "../evidence";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 발주 화면 (4차, 30번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것은 아니다. 서버의 판정은 19번 백엔드 시험이 본다.
const ALL = ["SCM_PURCHASE_ORDER:READ", "SCM_PURCHASE_ORDER:WRITE", "SCM_PURCHASE_ORDER:APPROVE", "SCM_SUPPLIER:READ"];
const line = (sn: number, o: object = {}) => ({ purchaseOrderLineSn: sn, skuId: 100 + sn, skuNo: `SKU-${sn}`, sizeCd: sn === 1 ? "M" : "L", colorNm: "아이보리", orderQty: 100, canceledQty: 0, receivedQty: 0, remainingQty: 100, normalQty: 0, defectiveQty: 0, unitPriceAmt: 35000, lineAmt: 3500000, ...o });
const doc = (o: object = {}) => ({ documentVer: 1, documentKindCd: "INITIAL", documentStatusCd: "DRAFT", hasFile: 1, subcontractActAppliedYn: "Y", missing: [], ...o });
const order = (o: object = {}) => ({
  purchaseOrderNo: "PO2612-0001", purchaseOrderStatusCd: "DRAFT", supplierVendorId: 7, supplierNm: "한빛봉제", styleId: 5, styleNo: "MW26FWKN101", styleNm: "울 니트", productionMethodCd: "FOB", manufacturingCountryCd: "KR",
  paymentTermCd: "NET_DAYS", paymentDayCnt: 30, dueDt: "2027-01-20", deliveryWarehouseId: 1, deliveryWarehouseNm: "이천 출고 센터", subcontractActAppliedYn: "Y", plannedTotalAmt: 7000000, writtenByAdminNm: "김생산", rowVer: 3, createdAt: "2026-12-25T09:00:00",
  lines: [line(1), line(2)], documents: [doc()], changes: [], receipts: [], statusHistory: [{ afterStatusCd: "DRAFT", changedAt: "2026-12-25T09:00:00" }], overdue: false, actions: { edit: null, submit: null, cancel: null }, ...o,
});
const change = (o: object = {}) => ({
  purchaseOrderChangeId: 11, purchaseOrderNo: "PO2612-0001", supplierNm: "한빛봉제", changeSn: 1, changeStatusCd: "AGREED", purchaseOrderChangeReasonCd: "QTY_CHANGE", changeReasonCn: "추가 판매", requestedBySideCd: "COMPANY", requestedByAdminNm: "김생산",
  requestReceivedAt: "2026-12-25T10:00:00", supplierAgreedAt: "2026-12-25T11:00:00", before: { lines: [{ lineSn: 1, orderQty: 100 }] }, after: { lines: [{ lineSn: 1, orderQty: 120 }] }, amountChangeAmt: 700000, actions: { approve: null, reject: null }, ...o,
});
async function open(page: Page, path: string, detail: unknown = order(), perms = ALL) {
  await adminSession(page, perms);
  await page.route("**/api/admin/purchase-orders/PO2612-0001", (r) => json(r, detail));
  await page.route("**/api/admin/purchase-order-changes?*", (r) => json(r, [change()]));
  await page.route("**/api/admin/suppliers?*", (r) => json(r, { page: 1, size: 100, totalCnt: 1, items: [{ externalVendorId: 7, vendorNm: "한빛봉제" }] }));
  await page.route("**/api/admin/suppliers/7", (r) => json(r, { externalVendorId: 7, vendorNm: "한빛봉제", paymentTermCd: "NET_DAYS", paymentDayCnt: 45, defaultProductionMethodCd: "FOB" }));
  await page.route("**/api/admin/production-plans?*", (r) => json(r, { page: 1, size: 100, totalCnt: 2, items: [{ productionPlanId: 5, productionRoundSn: 2, plannedQty: 350, targetInboundDt: "2027-02-25", productionPlanStatusCd: "APPROVED" }, { productionPlanId: 6, productionRoundSn: 3, plannedQty: 100, targetInboundDt: "2027-04-25", productionPlanStatusCd: "DRAFT" }] }));
  await page.route("**/api/admin/purchase-orders/styles/*", (r) => json(r, { styleNo: "MW26FWKN101", styleNm: "울 니트", manufacturingCountry: ["KR"], skus: [1, 2].map((n) => ({ skuId: 100 + n, skuNo: `SKU-${n}`, sizeCd: n === 1 ? "M" : "L", colorCd: "IV", colorNm: "아이보리" })) }));
  await page.route("**/api/admin/purchase-orders?*", (r) => json(r, { page: 1, size: 20, totalCnt: 1, items: [{ purchaseOrderNo: "PO2612-0001", supplierVendorId: 7, supplierNm: "한빛봉제", styleNm: "울 니트", styleNo: "MW26FWKN101", dueDt: "2026-12-20", purchaseOrderStatusCd: "CONFIRMED", plannedTotalAmt: 7000000, writtenByAdminNm: "김생산", overdue: 1, orderQty: 200, receivedQty: 30, canceledQty: 0 }] }));
  await page.goto(`${ADMIN}${path}`);
}
const pick = async (page: Page, scope: ReturnType<Page["locator"]> | Page, name: string, option: string) => {
  await scope.getByRole("combobox", { name }).click();
  await page.getByRole("option", { name: option, exact: true }).click();
};

test("목록: 처음에는 끝나지 않은 발주만 묻고, 발주서가 없으면 발급 전으로 보인다", async ({ page }) => {
  const asked: string[] = [];
  page.on("request", (r) => r.url().includes("/purchase-orders?") && asked.push(new URL(r.url()).search));
  await open(page, "/purchase-orders");
  const row = page.getByRole("row", { name: /PO2612-0001/ });
  await expect(row).toContainText("200 / 30 / 0");
  await expect(row).toContainText("발급 전");
  await expect(row).toContainText("납기 지남");
  expect(asked[0]).toContain("status=OPEN");
  await page.getByRole("checkbox", { name: "납기 지난 것만" }).check();
  await page.getByRole("button", { name: "검색", exact: true }).click();
  await expect(page).toHaveURL(/overdue=true/);
});

test("작성: 상품이 고시한 제조국은 화면 목록에 없는 나라여도 고를 수 있다", async ({ page }) => {
  await open(page, "/purchase-orders/new");
  await page.route("**/api/admin/purchase-orders/styles/*", (r) => json(r, { styleNo: "MW26FWKN101", styleNm: "울 니트", manufacturingCountry: ["GB", "MX"], skus: [] }));
  const f = page.getByRole("form", { name: "발주" });
  await f.getByLabel("품번", { exact: true }).fill("MW26FWKN101");
  await f.getByRole("button", { name: "상품 찾기" }).click();
  await expect(f.getByText("고시한 제조국: 영국, MX")).toBeVisible();
  await pick(page, f, "제조국", "MX");
  await pick(page, f, "제조국", "영국");
  await expect(f.getByRole("combobox", { name: "제조국" })).toContainText("영국");
});

test("작성: 적은 사이즈만 보내고, 꺼 둔 값은 보내지 않으며, 저장 뒤에 막히면 발주를 두 번 만들지 않는다", async ({ page }) => {
  let made = 0, body: Record<string, unknown> = {};
  await open(page, "/purchase-orders/new");
  await page.route("**/api/admin/purchase-orders", (r) => { made++; body = r.request().postDataJSON(); return json(r, order(), 201); });
  await page.route("**/api/admin/purchase-orders/PO2612-0001/document", (r) => json(r, { code: "FILE", detail: "PDF 파일만 올릴 수 있습니다." }, 400));
  const f = page.getByRole("form", { name: "발주" });
  await pick(page, f, "협력사 (거래 중인 곳만)", "한빛봉제");
  await expect(f.getByLabel("지급 일수")).toHaveValue("45");
  await f.getByLabel("품번", { exact: true }).fill("MW26FWKN101");
  await f.getByRole("button", { name: "상품 찾기" }).click();
  await f.getByLabel("납기").fill("2027-01-20");
  await expect(f.getByRole("button", { name: "저장", exact: true })).toBeDisabled();
  await f.getByLabel("아이보리 M 수량").fill("100");
  await expect(f.getByRole("button", { name: "저장", exact: true })).toBeDisabled();
  await f.getByLabel("아이보리 M 단가").fill("35000");
  await expect(f.getByRole("button", { name: "저장", exact: true })).toBeEnabled();
  await expect(f.getByRole("button", { name: "저장하고 결재 올리기" })).toBeDisabled();
  await pick(page, f, "하도급 대금 연동", "미연동 합의");
  await expect(f.getByRole("button", { name: "저장", exact: true })).toBeDisabled();
  await f.getByLabel("미연동 사유 (필수)").fill("원재료 비중이 낮음");
  await f.locator("input[type=file]").setInputFiles({ name: "po.pdf", mimeType: "application/pdf", buffer: evidencePdf() });
  await f.getByRole("button", { name: "저장하고 결재 올리기" }).click();
  await expect(page).toHaveURL(/\/purchase-orders\/PO2612-0001$/);
  await expect(page.getByRole("alert")).toContainText("발주는 저장했지만 다음 일이 되지 않았습니다. PDF 파일만 올릴 수 있습니다.");
  expect(made).toBe(1);
  expect(body.lines).toEqual([{ skuId: 101, supplierItemNo: null, orderQty: 100, unitPriceAmt: 35000 }]);
  expect(body.terms).toMatchObject({ priceLinkageCd: "NOT_LINKED_AGREED", priceLinkageReasonCn: "원재료 비중이 낮음", priceLinkage: null });
  for (const k of ["currencyCd", "incotermsCd", "prepaymentRt", "productionPlanId", "purchaseOrderTypeCd"]) expect(body).not.toHaveProperty(k);
});

test("외화 발주: 협력사의 통화를 따르고, 승인된 생산 계획이 있어야 저장하며, 단가는 소수 4자리까지다", async ({ page }) => {
  let body: Record<string, unknown> = {};
  await open(page, "/purchase-orders/new");
  await page.route("**/api/admin/suppliers/7", (r) => json(r, { externalVendorId: 7, vendorNm: "한빛봉제", paymentTermCd: "NET_DAYS", paymentDayCnt: 45, defaultProductionMethodCd: "FOB", tradeCurrencyCd: "USD", incotermsCd: "FOB" }));
  await page.route("**/api/admin/purchase-orders", (r) => { body = r.request().postDataJSON(); return json(r, order(), 201); });
  const f = page.getByRole("form", { name: "발주" }), save = f.getByRole("button", { name: "저장", exact: true }), price = f.getByLabel("아이보리 M 단가");
  await pick(page, f, "협력사 (거래 중인 곳만)", "한빛봉제");
  await expect(f.getByRole("combobox", { name: "인도 조건" })).toContainText("FOB");
  await f.getByLabel("품번", { exact: true }).fill("MW26FWKN101");
  await f.getByRole("button", { name: "상품 찾기" }).click();
  await f.getByLabel("납기").fill("2027-01-20");
  await f.getByLabel("아이보리 M 수량").fill("100");
  await price.fill("8.2525");
  await expect(save).toBeDisabled();
  await f.getByRole("combobox", { name: "생산 계획 (외화 발주는 필수)" }).click();
  await expect(page.getByRole("option", { name: /3차/ })).toHaveCount(0);
  await page.getByRole("option", { name: /2차 350장/ }).click();
  await expect(save).toBeEnabled();
  await price.fill("8.25255");
  await expect(save).toBeDisabled();
  await price.fill("8.2525");
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  await save.click();
  await expect(page).toHaveURL(/PO2612-0001$/);
  expect(body).toMatchObject({ currencyCd: "USD", incotermsCd: "FOB", productionPlanId: 5, lines: [{ skuId: 101, orderQty: 100, unitPriceAmt: 8.2525 }] });
});

test("외화 발주 상세: 금액은 발주 통화로, 원화는 환율과 고시일을 함께 보인다", async ({ page }) => {
  await open(page, "/purchase-orders/PO2612-0001", order({ currencyCd: "USD", incotermsCd: "FOB", productionPlanId: 5, planExchangeRateVal: 1385.5, planRateBaseDt: "2026-12-24", plannedTotalKrwAmt: 1143385, plannedTotalAmt: 825.25, lines: [line(1, { unitPriceAmt: 8.2525, lineAmt: 825.25 })] }));
  await expect(page.getByRole("cell", { name: "USD 8.2525", exact: true })).toBeVisible();
  await expect(page.getByText(/1,143,385원 \(1 USD = 1,385\.5원, .*확정 전 어림값\)/)).toBeVisible();
  await expect(page.getByRole("link", { name: "계획 보기" })).toHaveAttribute("href", "/production-plans/5");
  await expect(page.getByRole("alert")).toHaveCount(0);
});

test("상세: 막힌 일은 끈 단추와 까닭으로, 서버가 주지 않은 일은 단추가 없다", async ({ page }) => {
  await open(page, "/purchase-orders/PO2612-0001", order({ purchaseOrderStatusCd: "APPROVAL_PENDING", actions: { confirm: "내가 작성한 발주입니다.", sendBack: "내가 작성한 발주입니다.", withdraw: null } }));
  await expect(page.getByRole("button", { name: "발주 확정" })).toBeDisabled();
  await expect(page.getByText("내가 작성한 발주입니다.")).toHaveCount(1);
  await expect(page.getByRole("button", { name: "결재 거두기" })).toBeEnabled();
  await expect(page.getByRole("button", { name: "결재 올리기" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "발주 고치기" })).toHaveCount(0);
  await expect(page.getByRole("row", { name: /합계/ })).toContainText("7,000,000원");
  await expect(page.getByText(/undefined|NaN|null/)).toHaveCount(0);
});

test("확정: 빠진 발주서 조건을 한글로 알리고 화면에서 본 버전을 보낸다", async ({ page }) => {
  let sent: unknown;
  await open(page, "/purchase-orders/PO2612-0001", order({ purchaseOrderStatusCd: "APPROVAL_PENDING", actions: { confirm: null } }));
  await page.route("**/PO2612-0001/confirm", (r) => { sent = r.request().postDataJSON(); return json(r, { code: "PURCHASE_ORDER_TERMS_MISSING", detail: "발주서에 빠진 조건이 있습니다.", missing: ["signMethodCd", "paymentMethodCn"] }, 409); });
  await page.getByRole("button", { name: "발주 확정" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "발주 확정" }).click();
  await expect(page.getByRole("dialog")).toContainText("빠진 것: 서명 방법, 대금 지급 방법과 기일");
  expect(sent).toEqual({ rowVer: 3 });
});

test("변경 요청: 까닭에 맞는 칸만 나오고, 납기를 늦추면 늦어지는 까닭이 필요하다", async ({ page }) => {
  let sent: Record<string, unknown> = {};
  await open(page, "/purchase-orders/PO2612-0001", order({ purchaseOrderStatusCd: "CONFIRMED", documents: [doc({ documentStatusCd: "ISSUED", issuedAt: "2026-12-25T12:00:00", issueMethodCd: "EMAIL" })], actions: { requestChange: null, requestCancel: null, sign: null } }));
  await page.route("**/PO2612-0001/changes", (r) => { sent = r.request().postDataJSON(); return json(r, order(), 201); });
  await page.getByRole("button", { name: "변경 요청", exact: true }).click();
  const d = page.getByRole("dialog");
  await pick(page, d, "까닭 (필수)", "잔량 취소");
  await expect(d.getByLabel(/이번에 취소할 수량/).first()).toBeVisible();
  await expect(d.getByLabel(/새 단가/)).toHaveCount(0);
  await pick(page, d, "까닭 (필수)", "납기 변경");
  await expect(d.getByLabel(/이번에 취소할 수량/)).toHaveCount(0);
  await d.getByLabel("상세 까닭 (필수)").fill("원단이 늦음");
  await d.getByLabel(/새 납기/).fill("2027-02-10");
  await expect(d.getByRole("button", { name: "요청 올리기" })).toBeDisabled();
  await pick(page, d, "늦어지는 까닭 (필수)", "생산 지연");
  await d.getByRole("button", { name: "요청 올리기" }).click();
  await expect(d).toBeHidden();
  expect(sent).toMatchObject({ reasonCd: "DUE_CHANGE", dueDt: "2027-02-10", delayReasonCd: "PRODUCTION_DELAY", lines: [] });
});

test("변경 결재: 내 요청이면 끈 단추와 까닭, 앞뒤 값과 증감이 보인다", async ({ page }) => {
  await open(page, "/purchase-order-changes");
  await page.route("**/api/admin/purchase-order-changes?*", (r) => json(r, [change(), change({ purchaseOrderChangeId: 12, purchaseOrderNo: "PO2612-0002", actions: { approve: "내가 올린 변경입니다.", reject: "내가 올린 변경입니다." } })]));
  await page.reload();
  const mine = page.getByRole("region", { name: "PO2612-0002 변경 1 요청" });
  await expect(mine.getByRole("button", { name: "결재하고 반영" })).toBeDisabled();
  await expect(mine).toContainText("내가 올린 변경입니다.");
  const other = page.getByRole("region", { name: "PO2612-0001 변경 1 요청" });
  await expect(other).toContainText("+700,000원");
  await expect(other.getByRole("row", { name: /1번 줄/ })).toContainText("120");
  await other.getByRole("button", { name: "반려" }).click();
  await expect(page.getByRole("dialog").getByRole("button", { name: "반려" })).toBeDisabled();
});

test("권한: 조회만 있으면 작성 단추와 결재 조건이 없고 작성 주소도 막힌다", async ({ page }) => {
  await open(page, "/purchase-orders", order(), ["SCM_PURCHASE_ORDER:READ"]);
  await expect(page.getByRole("row", { name: /PO2612-0001/ })).toBeVisible();
  await expect(page.getByRole("link", { name: "발주 작성" })).toHaveCount(0);
  await expect(page.getByRole("checkbox", { name: "내가 결재할 것만" })).toHaveCount(0);
  await page.goto(`${ADMIN}/purchase-orders/new`);
  await expect(page.getByRole("form", { name: "발주" })).toHaveCount(0);
});

const full = order({ purchaseOrderStatusCd: "CONFIRMED", changes: [change()], documents: [doc({ documentVer: 1, documentStatusCd: "ISSUED", issuedAt: "2026-12-25T12:00:00" })], actions: { requestChange: null, sign: null } });
for (const [name, path] of [["목록", "/purchase-orders"], ["작성", "/purchase-orders/new"], ["상세", "/purchase-orders/PO2612-0001"], ["변경 요청", "/purchase-order-changes"]])
  test(`접근성과 좁은 화면: ${name}`, async ({ page }) => {
    await open(page, path, full);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText("불러오는 중…")).toHaveCount(0);
    expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  });
