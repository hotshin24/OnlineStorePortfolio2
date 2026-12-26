import { evidencePdf } from "../evidence";
import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 손실·조정 요청 (4차 정산, 30번, IM-1603 A). 모양은 20번 AdminSettlementAdjustmentController. 서버가 합쳐지기 전이라 가짜 응답으로 화면만 본다.
const M = "SCM_SETTLEMENT_ADJUSTMENT", R = "SCM_SETTLEMENT_RECONCILIATION", FINANCE = [`${M}:READ`, `${M}:WRITE`, `${R}:READ`, `${R}:WRITE`], APPROVER = [`${M}:READ`, `${M}:APPROVE`];
const row = (over = {}) => ({
  adjustmentRequestId: 7, adjustmentRequestNo: "AR2612-0001", adjustmentRequestStatusCd: "REQUESTED", adjustmentTypeCd: "CLOSED_MONTH_ADJUSTMENT", adjustmentAmt: 300000, adjustmentYm: "2026-11", originalYm: "2026-10", accountCd: "FREIGHT", accountNm: "운반비",
  correctionYn: "N", reasonCn: "10월 택배비 누락", requestedByAdminNm: "정재무", requestedAt: "2026-12-02T10:00:00", decidedByAdminNm: null, decidedAt: null, decisionReasonCn: null, originalAdjustmentLedgerId: null, reconciliationDifferenceId: null, adjustmentLedgerId: null,
  occurredAt: "2026-10-31T18:00:00", evidenceCnt: 1, rowVer: 3, actions: {}, ...over,
});
async function open(page: Page, perms: string[], one = row(), openYm: string | null = "2026-11") {
  const s = { one, sent: [] as { step: string; body: Record<string, unknown> }[], uploads: 0, fail: null as unknown };
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/settlement-adjustments(\?.*)?$/, (r) => {
    if (r.request().method() !== "POST") return json(r, { dataSourceCd: "MOCK", page: 1, size: 50, totalCnt: 1, waitingCnt: 1, items: [s.one] });
    s.sent.push({ step: "request", body: r.request().postDataJSON() });
    return s.fail ? json(r, s.fail, 409) : json(r, s.one, 201);
  });
  await page.route("**/api/admin/settlement-adjustments/options", (r) => json(r, { openYm, adjustmentTypeCds: ["REFUND_OVERPAYMENT_LOSS", "INVENTORY_VALUATION", "CLOSED_MONTH_ADJUSTMENT", "OTHER"], accounts: [{ accountCd: "FREIGHT", accountNm: "운반비" }] }));
  await page.route("**/api/admin/settlement-adjustments/evidence-files", (r) => { s.uploads++; return json(r, { fileName: "00000000-0000-0000-0000-000000000001.pdf" }); });
  await page.route("**/api/admin/settlement-adjustments/7", (r) => json(r, s.one));
  await page.route(/settlement-adjustments\/7\/(approve|reject|withdraw|corrections)$/, (r) => { s.sent.push({ step: r.request().url().split("/").pop()!, body: r.request().postDataJSON() }); return s.fail ? json(r, s.fail, 409) : json(r, s.one); });
  await page.route("**/api/admin/settlement-differences/41", (r) => json(r, {
    dataSourceCd: "MOCK", reconciliationDifferenceId: 41, reconciliationKindCd: "COURIER_BILL", differenceTypeCd: "BOX_SIZE_MISMATCH", differenceStatusCd: "IN_PROGRESS", targetText: "운송장 5612-0000-7802", ourAmt: 2500, counterpartAmt: 2800, differenceAmt: 300, firstOurAmt: 2500, firstCounterpartAmt: 2800,
    firstDetectedAt: "2026-12-02T06:00:00", lastDetectedAt: "2026-12-05T06:00:00", detectedCnt: 2, recurrenceSn: 1, rowVer: 1, periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", runSn: 2, resolutionCds: ["OUR_RECORD_FIXED", "ACCEPTED"], actions: { resolve: null },
  }));
  return s;
}
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};
const choose = async (page: Page, name: string, option: string) => { await page.getByRole("dialog").getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option, exact: true }).click(); };
const PDF = { name: "bill.pdf", mimeType: "application/pdf", buffer: evidencePdf() };

test("요청: 증빙이 필수이고, 막혀 다시 눌러도 같은 키로 보내며 파일을 또 올리지 않는다", async ({ page }) => {
  const s = await open(page, FINANCE);
  await page.goto(`${ADMIN}/settlement-adjustments`);
  await expect(page.getByText("시험용 가짜 자료")).toBeVisible();
  await expect(page.getByRole("status").first()).toContainText("승인을 기다리는 요청 모두 1건");
  await clean(page);
  await page.getByRole("button", { name: "조정 요청" }).click();
  const d = page.getByRole("dialog", { name: "조정 요청" }), ok = d.getByRole("button", { name: "요청", exact: true });
  await expect(d).toContainText("승인되면 2026년 11월에 반영됩니다.");
  await choose(page, "유형", "마감 뒤 조정 (지난달 누락)");
  await choose(page, "비용인가 돌려받은 돈인가", "비용 (이익이 줄어듦)");
  await d.getByLabel("금액 (원)").fill("300000");
  await expect(d.getByText("원장에 +300,000원으로 적힙니다.")).toBeVisible();
  await choose(page, "계정", "운반비");
  await d.getByLabel("원래 달 (일이 생긴 달)").fill("2026-11");
  await expect(d.getByRole("alert")).toContainText("보다 앞이어야 합니다.");
  await d.getByLabel("원래 달 (일이 생긴 달)").fill("2026-10");
  await d.getByLabel("일이 생긴 일시").fill("2026-10-31T18:00");
  await d.getByLabel("까닭 (필수)").fill("10월 택배비 누락");
  await expect(ok).toBeDisabled();   // 증빙이 없다
  await d.getByLabel(/^증빙 PDF/).setInputFiles(PDF);
  await clean(page);
  s.fail = { code: "SETTLEMENT_STATE", detail: "같은 일의 요청이 이미 있습니다." };
  await ok.click();
  await expect(d.getByText("같은 일의 요청이 이미 있습니다.")).toBeVisible();
  s.fail = null;
  await ok.click();
  await expect(page.getByText("AR2612-0001를 요청했습니다.")).toBeVisible();
  expect(s.uploads).toBe(1);
  expect(s.sent).toHaveLength(2);
  expect(s.sent[1].body.requestKey).toBe(s.sent[0].body.requestKey);
  expect(s.sent[1].body).toMatchObject({ adjustmentTypeCd: "CLOSED_MONTH_ADJUSTMENT", adjustmentAmt: 300000, originalYm: "2026-10", accountCd: "FREIGHT", reconciliationDifferenceId: null, occurredAt: "2026-10-31T18:00:00", reasonCn: "10월 택배비 누락", evidenceFiles: ["00000000-0000-0000-0000-000000000001.pdf"] });
});

test("내가 올린 요청은 승인할 수 없고 까닭이 보인다. 다른 사람이 승인하면 본 판 번호를 보낸다", async ({ page }) => {
  const why = "내가 올린 요청은 다른 사람이 판단합니다.";
  const s = await open(page, [...FINANCE, `${M}:APPROVE`], row({ actions: { approve: why, reject: why, withdraw: null } }));
  await page.goto(`${ADMIN}/settlement-adjustments`);
  await page.getByRole("button", { name: "AR2612-0001 보기" }).click();
  const d = page.getByRole("dialog");
  await expect(d.getByText(why)).toBeVisible();
  await expect(d.getByRole("button", { name: "승인", exact: true })).toHaveCount(0);
  await expect(d.getByRole("button", { name: "요청 거두기" })).toBeVisible();
  s.one = row({ actions: { approve: null, reject: null } });
  await page.reload();
  await page.getByRole("button", { name: "AR2612-0001 보기" }).click();
  await d.getByRole("button", { name: "승인", exact: true }).click();
  await expect(d).toContainText("고치거나 지울 수 없습니다.");
  await clean(page);
  await d.getByRole("button", { name: "승인", exact: true }).click();
  await expect(page.getByText("승인했습니다. 원장에 적혔습니다.")).toBeVisible();
  expect(s.sent).toEqual([{ step: "approve", body: { rowVer: 3, reasonCn: null } }]);
});

test("반려는 까닭이 필수이고, 승인된 줄은 정정 요청만 할 수 있다", async ({ page }) => {
  const s = await open(page, APPROVER, row({ actions: { approve: null, reject: null } }));
  await page.goto(`${ADMIN}/settlement-adjustments`);
  await page.getByRole("button", { name: "AR2612-0001 보기" }).click();
  const d = page.getByRole("dialog");
  await d.getByRole("button", { name: "반려" }).click();
  await expect(d.getByRole("button", { name: "반려" })).toBeDisabled();
  await d.getByLabel("까닭 (필수)").fill("청구서와 금액이 다름");
  await d.getByRole("button", { name: "반려" }).click();
  await expect(page.getByText("반려했습니다.")).toBeVisible();
  expect(s.sent[0]).toEqual({ step: "reject", body: { rowVer: 3, reasonCn: "청구서와 금액이 다름" } });
  s.one = row({ adjustmentRequestStatusCd: "APPROVED", adjustmentLedgerId: 12, decidedAt: "2026-12-03T09:00:00", decidedByAdminNm: "윤승인", actions: { correct: null } });
  await page.reload();
  await page.getByRole("button", { name: "AR2612-0001 보기" }).click();
  await expect(d).toContainText("#12에 적힘");
  await d.getByRole("button", { name: "정정 요청" }).click();
  await expect(d).toContainText("이것도 다른 사람이 승인해야 합니다.");
});

test("차이 건에서 요청으로 이어지고, 증빙 없이도 요청할 수 있다. 열린 달이 없으면 막는다", async ({ page }) => {
  await open(page, FINANCE);
  await page.goto(`${ADMIN}/settlement-adjustments?differenceId=41`);
  const d = page.getByRole("dialog", { name: "조정 요청" });
  await expect(d).toContainText("운송장 5612-0000-7802");
  await expect(d.getByText(/^증빙 PDF, PNG, JPG \(있으면/)).toBeVisible();
  await d.getByRole("button", { name: "취소" }).click();
  await expect(page).toHaveURL(/settlement-adjustments$/);
  await page.unrouteAll();
  await open(page, FINANCE, row(), null);
  await page.reload();
  await page.getByRole("button", { name: "조정 요청" }).click();
  await expect(d.getByRole("alert")).toContainText("지금 열린 달이 없어 요청할 수 없습니다.");
  await expect(d.getByRole("button", { name: "요청", exact: true })).toBeDisabled();
});

test("원장: 정정한 줄과 정정된 줄이 구분되고, 다른 업무가 넣은 줄에는 요청 단추가 없다", async ({ page }) => {
  await open(page, APPROVER);
  const l = (over = {}) => ({ adjustmentLedgerId: 21, ledgerKeyVal: "ADJ:7", adjustmentTypeCd: "CLOSED_MONTH_ADJUSTMENT", adjustmentTypeNm: null, adjustmentAmt: 300000, bookValueAmt: null, adjustmentYm: "2026-11", originalYm: "2026-10", accountCd: "FREIGHT", accountNm: "운반비", reasonCn: "10월 택배비 누락", correctionYn: "N", correctedYn: "Y", requestedByAdminNm: "정재무", approvedByAdminNm: "윤승인", approvedAt: "2026-12-03T10:00:00", occurredAt: "2026-10-31T18:00:00", originalAdjustmentLedgerId: null, adjustmentRequestId: 7, ...over });
  const asked: string[] = [];
  await page.route("**/api/admin/settlement-adjustments/ledger?*", (r) => { asked.push(new URL(r.request().url()).search); return json(r, { page: 1, size: 50, totalCnt: 3, totalAmt: 12000, items: [l({ adjustmentLedgerId: 23, adjustmentAmt: 12000, bookValueAmt: 12000, correctedYn: "N", adjustmentRequestId: null, requestedByAdminNm: null, approvedByAdminNm: null, approvedAt: null, reasonCn: "재고 폐기" }), l({ adjustmentLedgerId: 22, adjustmentAmt: -300000, correctionYn: "Y", correctedYn: "N", originalAdjustmentLedgerId: 21 }), l()] }); });
  await page.goto(`${ADMIN}/settlement-adjustments`);
  await page.getByRole("link", { name: "원장", exact: true }).click();
  const rows = page.getByRole("region", { name: "손실·조정 원장 목록" }).getByRole("row");
  await expect(page.getByRole("status")).toContainText("모두 더하면 +12,000원");
  await expect(rows.nth(1)).toContainText("다른 업무가 넣음");
  await expect(rows.nth(1).getByRole("button")).toHaveCount(0);
  await expect(rows.nth(2)).toContainText("21번의 정정");
  await expect(rows.nth(3)).toContainText("정정됨");
  await clean(page);
  await page.getByLabel("반영한 달").fill("2026-11");
  await page.getByRole("button", { name: "검색", exact: true }).click();
  await expect.poll(() => asked.at(-1)).toContain("ym=2026-11");
  await page.getByRole("button", { name: "원장 21의 요청 보기" }).click();
  await expect(page.getByRole("dialog", { name: "손실·조정 요청 AR2612-0001" })).toBeVisible();
});
