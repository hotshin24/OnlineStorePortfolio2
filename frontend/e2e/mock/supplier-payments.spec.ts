import { expect, test, type Page, type Route } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 협력사 대금 (4차, 30번, IM-1591 A·IM-1592 A). 서버 없이 정해 둔 응답으로 화면만 본다. 금액은 태그 트리 1장의 예와 같다.
const M = "SCM_SUPPLIER_PAYMENT", WRITER = [`${M}:READ`, `${M}:WRITE`], APPROVER = [`${M}:READ`, `${M}:APPROVE`];
const ledger = (id: number, over: Record<string, unknown> = {}) => ({
  purchaseLedgerId: id, purchaseLedgerEventCd: "CONFIRM", occurredAt: "2026-12-20T10:00:00", ledgerQty: 100, krwAmt: 3800000, subcontractActAppliedYn: "Y", purchaseOrderNo: "PO2612-0001", skuNo: "SKU-1", sizeCd: "M", colorNm: "네이비",
  styleNo: "MW26FWKN101", styleNm: "울 니트", receiptNo: "RC261220-0001", deliveryKey: "1:1", payableQty: 100, deemedQty: 0, preselect: true, blockedReason: null, legalDueDt: "2027-02-18", ...over,
});
const L = ledger(2, { sizeCd: "L", ledgerQty: 78, krwAmt: 2964000, payableQty: 60, preselect: false, deliveryKey: "1:2", blockedReason: "78장 가운데 60장을 담을 수 있습니다. 나머지는 검수 전이거나 정하지 않은 불량입니다." });
const CUT = ledger(3, { purchaseLedgerEventCd: "DEDUCTION", deductionReasonCd: "DEFECT", ledgerQty: -3, krwAmt: -114000, vendorReturnNo: "VR2612-0001", deliveryKey: null, legalDueDt: null });
const delivery = (over = {}) => ({ receiptNo: "RC261220-0001", received: 100, inspected: 100, defective: 3, undecided: 0, deemed: 0, payable: 100, inPayment: 0, ...over });
const payable = (ledgers: unknown[]) => ({ nearestLegalDueDt: "2027-02-18", legalOverdue: false, payableAmt: 6000000, uninspectedAmt: 684000, deliveries: { "1:1": delivery(), "1:2": delivery({ received: 78, inspected: 60, undecided: 2 }) }, ledgers });
const payment = (status: string, actions: Record<string, string | null> = {}, over: Record<string, unknown> = {}) => ({
  supplierPaymentNo: "SP2612-0001", supplierVendorId: 7, supplierNm: "한빛어패럴", supplierPaymentTypeCd: "MONTHLY", supplierPaymentStatusCd: status, ledgerTotalKrwAmt: 6650000, supplyAmt: 6650000, vatAmt: 665000, paymentKrwAmt: 7315000,
  agreedPaymentDt: "2027-01-31", subcontractActAppliedYn: "Y", dueBaseTypeCd: "RECEIPT_DATE", dueBaseDt: "2026-12-20", legalDueDt: "2027-02-18", legalDueRemainingDays: 55, rowVer: 4, evidenceTypeCd: "TAX_INVOICE", evidenceNo: "202612250000000000000001",
  evidenceIssuedDt: "2026-12-25", transferStartedByMe: false, ledgers: [ledger(1), CUT], deemedQty: 0, correctedLedgerCnt: 0, requestedByAdminNm: "정재무", requestedAt: "2026-12-25T10:00:00",
  statusHistory: [{ changedAt: "2026-12-25T10:00:00", beforeStatusCd: "SUPPLIER_CONFIRMED", afterStatusCd: status, reasonCn: null, adminNm: "정재무" }], actions, ...over,
});

const account = (over: Record<string, unknown> = {}) => ({
  supplierBankAccountId: 11, supplierVendorId: 7, supplierNm: "한빛어패럴", accountSn: 1, accountVer: 1, currencyCd: "KRW", bankCd: "004", accountHolderNm: "한빛어패럴", maskedAccountNo: "**********1234", supplierBankAccountStatusCd: "APPROVED",
  applyStartAt: "2026-12-01T10:00:00", changeRequestedAt: "2026-11-30T10:00:00", changeReasonCn: "첫 등록", registeredByAdminUserId: 91, registeredByAdminNm: "정재무", verifiedByAdminUserId: 92, verifiedByAdminNm: "김생산",
  approvedByAdminNm: "윤승인", createdAt: "2026-11-30T11:00:00", rowVer: 3, sharedYn: "N", ...over,
});
async function base(page: Page, perms: string[], first = [ledger(1), L, CUT], accounts = [account()]) {
  await adminSession(page, perms);
  await page.route("**/api/admin/supplier-bank-accounts?*", (r) => {
    const q = new URL(r.request().url()).searchParams;
    return json(r, accounts.filter((a) => !q.get("statusCd") || a.supplierBankAccountStatusCd === q.get("statusCd")));
  });
  await page.route("**/api/admin/purchase-ledger/payable-suppliers", (r) => json(r, [{ supplierVendorId: 7, supplierNm: "한빛어패럴", ledgerCnt: 3, payableAmt: 6000000, uninspectedAmt: 684000, nearestLegalDueDt: "2026-12-20", legalOverdue: true }]));
  const s = { rows: first as unknown[] };
  await page.route("**/api/admin/purchase-ledger/payable?*", (r) => json(r, payable(s.rows)));
  await page.route("**/api/admin/purchase-ledger/settlement?*", (r) => json(r, [{ purchaseOrderNo: "PO2612-0001", purchaseOrderLineSn: 1, styleNo: "MW26FWKN101", styleNm: "울 니트", colorNm: "네이비", sizeCd: "M", orderedQty: 100, receivedQty: 100, inspectedQty: 100, uninspectedQty: 0, defectiveQty: 3, replacementQty: 0, purchasedAmt: 3800000, deductedAmt: -114000, netAmt: 3686000, paidAmt: 0, inProgressAmt: 0, unpaidAmt: 3686000 }]));
  await page.route("**/api/admin/supplier-payments?*", (r) => json(r, { page: 1, size: 20, totalCnt: 1, alerts: { legalOverdueCnt: 1, resultUnknownCnt: 1 }, items: [payment("REQUESTED")] }));
  return s;
}
const QUOTE = { supplyAmt: 3686000, suggestedVatAmt: 368600, paymentAmt: 4054600, subcontractActApplied: true, dueBaseTypeCd: "RECEIPT_DATE", dueBaseDt: "2026-12-20", legalDueDt: "2027-02-18", purchasedAmt: 3800000, deductedAmt: -114000, deemedQty: 0 };
const box = (page: Page, name: RegExp) => page.getByRole("checkbox", { name });
const pick = async (page: Page, name: string, option: string) => { await page.getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option, exact: true }).click(); };
const dialog = (page: Page, name: string) => page.getByRole("dialog", { name });

test("작성: 검수를 마친 대금과 승인된 차감만 미리 고르고, 서버가 계산한 금액을 본 뒤에만 저장한다", async ({ page }) => {
  await base(page, WRITER);
  const sent: { url: string; body: Record<string, unknown> }[] = [];
  const keep = (r: Route) => sent.push({ url: r.request().url(), body: r.request().postDataJSON() });
  await page.route("**/api/admin/supplier-payments/quote", (r) => { keep(r); return json(r, QUOTE); });
  await page.route("**/api/admin/supplier-payments", (r) => { keep(r); return json(r, payment("DRAFT", { edit: null }), 201); });
  await page.route("**/api/admin/supplier-payments/SP2612-0001", (r) => json(r, payment("DRAFT", { edit: null, confirmBySupplier: null, cancel: null })));
  await page.goto(`${ADMIN}/supplier-payments/new?supplierId=7`);
  await expect(box(page, /M 3,800,000원 담기/)).toBeChecked();
  await expect(box(page, /-114,000원 담기/)).toBeChecked();
  await expect(box(page, /L 2,964,000원 담기/)).not.toBeChecked();
  await expect(box(page, /L 2,964,000원 담기/)).toBeDisabled();
  await expect(page.getByText("불량 2장 처리 전")).toBeVisible();
  const save = page.getByRole("button", { name: "저장", exact: true });
  await pick(page, "종류", "월 정산");
  await page.getByLabel("약정 지급일").fill("2027-01-31");
  await expect(save).toBeDisabled();
  await page.getByRole("button", { name: "금액 확인" }).click();
  await expect(page.getByText("4,054,600원")).toBeVisible();
  await expect(save).toBeEnabled();
  await page.getByLabel("약정 지급일").fill("2027-03-01");   // 법정 기한보다 늦음
  await expect(save).toBeDisabled();
  await page.getByLabel("약정 지급일").fill("2027-01-31");
  await box(page, /-114,000원 담기/).uncheck();   // 고른 것이 바뀌면 다시 계산해야 한다
  await expect(page.getByText("차감을 빼면 협력사에 더 보내게 됩니다.")).toBeVisible();
  await expect(save).toBeDisabled();
  await box(page, /-114,000원 담기/).check();
  await page.getByRole("button", { name: "금액 확인" }).click();
  await save.click();
  await expect(page).toHaveURL(/\/supplier-payments\/SP2612-0001$/);
  await expect(page.getByRole("status").first()).toContainText("지급을 작성했습니다.");
  expect(sent.at(-1)!.body).toMatchObject({ supplierVendorId: 7, supplierPaymentTypeCd: "MONTHLY", agreedPaymentDt: "2027-01-31", seenSupplyAmt: 3686000 });
  expect((sent.at(-1)!.body.purchaseLedgerIds as number[]).sort()).toEqual([1, 3]);
});

test("작성: 검수한 수량만 나누면 돌려받은 세 줄이 함께 골라진다", async ({ page }) => {
  const s = await base(page, WRITER);
  let qty: unknown;
  await page.route("**/api/admin/purchase-ledger/2/split", (r) => {
    qty = r.request().postDataJSON();
    s.rows = [ledger(1), { ...L, correctedByLedgerId: 4, blockedReason: null, payableQty: 78 }, ledger(4, { purchaseLedgerEventCd: "CORRECTION", ledgerQty: -78, krwAmt: -2964000, originalPurchaseLedgerId: 2, sizeCd: "L" }), ledger(5, { sizeCd: "L", ledgerQty: 60, krwAmt: 2280000, payableQty: 60 }), ledger(6, { ...L, purchaseLedgerId: 6, ledgerQty: 18, krwAmt: 684000, payableQty: 0 }), CUT];
    return json(r, { purchaseLedgerIds: [2, 4, 5] }, 201);
  });
  await page.goto(`${ADMIN}/supplier-payments/new?supplierId=7`);
  await page.getByRole("button", { name: "검수한 60장만 담기" }).click();
  await dialog(page, "검수한 수량만 담기").getByRole("button", { name: "나누고 담기" }).click();
  await expect(page.getByRole("status").filter({ hasText: "고른 대금" })).toContainText("60장분과 나머지 18장분으로 나누고");
  for (const n of [/L 2,964,000원 담기/, /L -2,964,000원 담기/, /L 2,280,000원 담기/]) await expect(box(page, n)).toBeChecked();
  await expect(box(page, /L 684,000원 담기/)).toBeDisabled();
  expect(qty).toEqual({ qty: 60 });
  await box(page, /L -2,964,000원 담기/).uncheck();   // 짝은 함께
  await expect(box(page, /L 2,964,000원 담기/)).not.toBeChecked();
});

test("작성: 서버가 빠졌다고 한 줄을 알리고 함께 고르게 한다", async ({ page }) => {
  await base(page, WRITER);
  await page.route("**/api/admin/supplier-payments/quote", (r) => json(r, { code: "PURCHASE_LEDGER_STATE_CONFLICT", detail: "같은 발주 줄에 깎거나 되돌릴 금액이 남아 있습니다. 함께 담아 주세요.", ledgers: [3] }, 409));
  await page.goto(`${ADMIN}/supplier-payments/new?supplierId=7`);
  await box(page, /-114,000원 담기/).uncheck();
  await page.getByRole("button", { name: "금액 확인" }).click();
  await expect(page.getByRole("alert")).toContainText("함께 담아 주세요.");
  await page.getByRole("button", { name: "빠진 1줄 함께 고르기" }).click();
  await expect(box(page, /-114,000원 담기/)).toBeChecked();
});

test("고치기: 이미 담긴 대금이 골라져 있고 지급 번호를 함께 보내 다시 계산한다", async ({ page }) => {
  await base(page, WRITER, [L]);
  const urls: string[] = [];
  await page.route("**/api/admin/supplier-payments/SP2612-0001", (r) => json(r, payment("DRAFT", { edit: null })));
  await page.route("**/api/admin/supplier-payments/quote?*", (r) => { urls.push(r.request().url()); return json(r, QUOTE); });
  await page.goto(`${ADMIN}/supplier-payments/SP2612-0001/edit`);
  await expect(page.getByRole("combobox", { name: "협력사" })).toBeDisabled();
  await expect(box(page, /M 3,800,000원 담기/)).toBeChecked();
  await page.getByRole("button", { name: "금액 확인" }).click();
  await expect(page.getByRole("button", { name: "저장", exact: true })).toBeEnabled();
  expect(urls[0]).toContain("paymentNo=SP2612-0001");
});

test("지급 요청: 그 통화의 사용 중인 계좌를 함께 보내고, 없으면 요청할 수 없다", async ({ page }) => {
  const list = [account()];
  await base(page, WRITER, [ledger(1)], list);
  let sent: unknown;
  await page.route("**/api/admin/supplier-payments/SP2612-0001", (r) => json(r, payment("SUPPLIER_CONFIRMED", { request: null })));
  await page.route("**/api/admin/supplier-payments/SP2612-0001/request", (r) => { sent = r.request().postDataJSON(); return json(r, payment("REQUESTED")); });
  await page.goto(`${ADMIN}/supplier-payments/SP2612-0001`);
  await expect(page.getByText("지급을 요청할 때 정합니다")).toBeVisible();
  list[0] = account({ currencyCd: "USD" });
  await page.getByRole("button", { name: "지급 요청" }).click();
  const d = dialog(page, "지급 요청"), go = d.getByRole("button", { name: "지급 요청" });
  await expect(d).toContainText("사용 중인 KRW 계좌가 없어 요청할 수 없습니다.");
  await expect(go).toBeDisabled();
  list[0] = account();
  await page.reload();
  await page.getByRole("button", { name: "지급 요청" }).click();
  await expect(d.getByRole("combobox", { name: "받을 계좌" })).toContainText("KB국민은행 **********1234");
  await go.click();
  await expect(page.getByRole("status").first()).toContainText("지급을 요청했습니다.");
  expect(sent).toEqual({ rowVer: 4, supplierBankAccountId: 11 });
});

test("외화: 한 지급에 한 통화만 담고, 나간 원화를 적어야 완료된다", async ({ page }) => {
  const usd = { currencyCd: "USD", foreignAmt: 2800, exchangeRateVal: 1381.5, krwAmt: 3868200, subcontractActAppliedYn: "N", legalDueDt: null };
  await base(page, [...WRITER, `${M}:APPROVE`], [ledger(1), ledger(9, usd)]);
  await page.goto(`${ADMIN}/supplier-payments/new?supplierId=7`);
  await expect(box(page, /3,800,000원 담기/)).toBeChecked();
  await expect(box(page, /USD 2,800.00 담기/)).toBeDisabled();
  await box(page, /3,800,000원 담기/).uncheck();
  await box(page, /USD 2,800.00 담기/).check();
  await expect(box(page, /3,800,000원 담기/)).toBeDisabled();
  let body = "";
  await page.route("**/api/admin/supplier-payments/SP2612-0001", (r) => json(r, payment("SENDING", { complete: null }, { currencyCd: "USD", paymentForeignAmt: 2800, paymentKrwAmt: null, vatAmt: null, ledgerTotalKrwAmt: 3868200, accountSn: 2, accountVer: 1, bankIdentifierCd: "DEMOUS33", maskedAccountNo: "***0001", accountHolderNm: "SAIGON", supplierBankAccountStatusCd: "APPROVED" })));
  await page.route("**/api/admin/supplier-payments/SP2612-0001/transfer/paid", (r) => { body = r.request().postDataBuffer()?.toString("latin1") ?? ""; return json(r, payment("PAID")); });
  await page.goto(`${ADMIN}/supplier-payments/SP2612-0001`);
  await expect(page.getByText("DEMOUS33 ***0001, SAIGON, 계좌 2, 버전 1")).toBeVisible();
  await page.getByRole("button", { name: "나갔습니다" }).click();
  const d = dialog(page, "은행에서 나갔음"), go = d.getByRole("button", { name: "지급 완료로 적기" });
  await d.locator("input[type=file]").setInputFiles({ name: "bank.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4") });
  await d.getByRole("checkbox").check();
  await expect(go).toBeDisabled();
  await d.getByLabel("은행에서 실제로 나간 원화 (필수)").fill("3890000");
  await go.click();
  await expect.poll(() => body).toContain("3890000");
});

test("요청자는 승인할 수 없고, 다른 승인자는 최종 금액을 보고 승인한다", async ({ page }) => {
  await base(page, APPROVER);
  let mine = true, sent: unknown;
  await page.route("**/api/admin/supplier-payments/SP2612-0001", (r) => json(r, payment("REQUESTED", mine ? { approve: "내가 요청한 지급입니다.", sendBack: "내가 요청한 지급입니다." } : { approve: null, sendBack: null })));
  await page.goto(`${ADMIN}/supplier-payments/SP2612-0001`);
  await expect(page.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
  await expect(page.getByText("내가 요청한 지급입니다.")).toBeVisible();
  mine = false;
  await page.route("**/api/admin/supplier-payments/SP2612-0001/approve", (r) => { sent = r.request().postDataJSON(); return json(r, payment("APPROVED", { startTransfer: null })); });
  await page.reload();
  await page.getByRole("button", { name: "승인", exact: true }).click();
  const d = dialog(page, "지급 승인");
  for (const t of ["한빛어패럴", "7,315,000원", "수취 계좌", "2건"]) await expect(d).toContainText(t);
  const axe = await new AxeBuilder({ page }).analyze();
  expect(axe.violations.map((v) => v.id)).toEqual([]);
  await d.getByRole("button", { name: "승인", exact: true }).click();
  await expect(page.getByRole("status").first()).toContainText("승인했습니다.");
  expect(sent).toEqual({ rowVer: 4 });
});

test("송금: 번호는 시작한 사람에게만, 완료는 은행 PDF와 확인이 있어야, 두 번 눌러도 한 번", async ({ page }) => {
  await base(page, APPROVER);
  let state = payment("SENDING", { complete: null, markUnknown: null, fail: null }), sent = 0, body = "";
  await page.route("**/api/admin/supplier-payments/SP2612-0001", (r) => json(r, state));
  await page.route("**/api/admin/supplier-payments/SP2612-0001/transfer/paid", async (r) => { sent++; body = r.request().postDataBuffer()?.toString("latin1") ?? ""; await new Promise((x) => setTimeout(x, 300)); return json(r, (state = payment("PAID", { fail: null }))); });
  await page.goto(`${ADMIN}/supplier-payments/SP2612-0001`);
  await expect(page.getByText("송금을 시작한 사람만 볼 수 있습니다.")).toBeVisible();
  await page.getByRole("button", { name: "나갔습니다" }).click();
  const d = dialog(page, "은행에서 나갔음"), go = d.getByRole("button", { name: "지급 완료로 적기" });
  await expect(d).toContainText("정재무님이 2026-12-25 10:00에 송금을 시작했습니다.");
  await d.getByRole("checkbox").check();
  await expect(go).toBeDisabled();
  await d.locator("input[type=file]").setInputFiles({ name: "bank.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4") });
  await go.dblclick();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("지급 완료 (사람이 확인함)");
  expect(sent).toBe(1);
  for (const t of ['name="rowVer"', 'name="checkedAtBank"', 'name="bankProof"']) expect(body).toContain(t);
});

test("결과 불명: 다시 보내기 단추가 없고, 실패는 까닭과 확인이 있어야 한다", async ({ page }) => {
  await base(page, APPROVER);
  const attempt = [{ transferReferenceNo: "SP2612-0001", startedAt: "2026-12-25T10:00:00", startedByAdminUserId: 32, endedAt: "2026-12-25T11:00:00", result: "FAILED", reason: "한도 초과", confirmedByAdminUserId: 33, confirmedByAdminNm: "윤승인" }, { transferReferenceNo: "SP2612-0001-2", startedAt: "2026-12-25T12:00:00", startedByAdminUserId: 33, startedByAdminNm: "윤승인", endedAt: "2026-12-25T12:10:00", result: "PAID", confirmedByAdminUserId: 33, confirmedByAdminNm: "윤승인" }];
  let sent: unknown;
  await page.route("**/api/admin/supplier-payments/SP2612-0001", (r) => json(r, payment("RESULT_UNKNOWN", { complete: null, fail: null }, { transferAttempt: attempt, statusHistory: [{ changedAt: "2026-12-25T10:00:00", beforeStatusCd: "APPROVED", afterStatusCd: "SENDING", adminNm: "윤승인" }] })));
  await page.route("**/api/admin/supplier-payments/SP2612-0001/transfer/failed", (r) => { sent = r.request().postDataJSON(); return json(r, { code: "SUPPLIER_PAYMENT_STATE_CONFLICT", detail: "지금 상태에서는 할 수 없습니다. 다시 열어 확인해 주세요." }, 409); });
  await page.goto(`${ADMIN}/supplier-payments/SP2612-0001`);
  await expect(page.getByRole("alert")).toContainText("다시 보내지 마세요.");
  await expect(page.getByRole("button", { name: /다시 보내/ })).toHaveCount(0);
  await expect(page.getByRole("region", { name: "끝난 송금" })).toContainText("관리자 32");
  await expect(page.getByRole("row", { name: /SP2612-0001-2/ })).toContainText("나감");
  await page.getByRole("button", { name: "은행에서 확인: 나가지 않았음" }).click();
  const d = dialog(page, "은행에서 나가지 않았음"), go = d.getByRole("button", { name: "송금 실패로 적기" });
  await d.getByRole("textbox").fill("은행 내역에 없음");
  await expect(go).toBeDisabled();
  await d.getByRole("checkbox").check();
  await go.click();
  await expect(d.getByRole("alert")).toContainText("지금 상태에서는 할 수 없습니다.");
  await expect(d.getByRole("textbox")).toHaveValue("은행 내역에 없음");
  expect(sent).toEqual({ rowVer: 4, reason: "은행 내역에 없음", checkedAtBank: true });
});

test("목록과 원장: 기한 경고, 협력사별 금액, 발주 줄마다의 수량, 좁은 화면", async ({ page }) => {
  await base(page, APPROVER);
  await page.goto(`${ADMIN}/supplier-payments`);
  await expect(page.getByRole("alert")).toContainText("지난 것 1건");
  await expect(page.getByRole("link", { name: "지급 작성" })).toHaveCount(0);   // 승인자는 작성 권한이 없다
  await expect(page.getByRole("row", { name: /SP2612-0001/ })).toContainText("55일 남음");
  await page.getByRole("link", { name: "대금 원장" }).click();
  await expect(page.getByRole("row", { name: /한빛어패럴/ })).toContainText("지남");
  await page.getByRole("link", { name: "한빛어패럴" }).click();
  await expect(page.getByRole("region", { name: "대금 원장" })).toContainText("78장 가운데 60장");
  await expect(page.getByRole("region", { name: "발주 줄마다의 수량과 금액" })).toContainText("3,686,000원");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  const axe = await new AxeBuilder({ page }).analyze();
  expect(axe.violations.map((v) => v.id)).toEqual([]);
});

test("권한이 없으면 화면도 메뉴도 없다", async ({ page }) => {
  await base(page, ["SCM_WAREHOUSE_WORK:READ"]);
  await page.goto(`${ADMIN}/supplier-payments`);
  await expect(page.getByRole("heading", { name: "권한이 없습니다" })).toBeVisible();
  await expect(page.getByRole("link", { name: "협력사 대금" })).toHaveCount(0);
});
