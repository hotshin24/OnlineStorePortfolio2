import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 4차 정산: 월 마감과 대사 차이 (30번, IM-1602~1606 A). 서버가 아직 없어 가짜 응답으로 화면만 본다.
const C = "SCM_SETTLEMENT_CLOSING", R = "SCM_SETTLEMENT_RECONCILIATION";
const FINANCE = [`${C}:READ`, `${C}:WRITE`, `${R}:READ`, `${R}:WRITE`], APPROVER = [`${C}:READ`, `${C}:APPROVE`, `${R}:READ`];
const row = (over = {}) => ({ closingYm: "2026-11", settlementClosingStatusCd: "PRE_CLOSED", preClosedAt: "2026-12-01T05:40:00", preClosedByAdminNm: "정재무", openDifferenceCnt: 1, blockCnt: 2, closeCancelCnt: 0, ...over });
const detail = (over = {}) => ({
  dataSourceCd: "MOCK", ...row(), rowVer: 3, calculatedAt: "2026-12-01T05:40:00", openDifferenceAmt: 70000, unknownCostItemCnt: 2, provisionalReceiptCnt: 3, estimatedCostItemCnt: 1, pendingAdjustmentCnt: 1, pendingOpeningBalanceCnt: 0,
  checks: [
    { checkCd: "STOCK_CLOSED", levelCd: "OK", messageCn: "11월 재고 월 마감이 끝났습니다." },
    { checkCd: "DIFFERENCE", levelCd: "MEMO", messageCn: "풀리지 않은 차이 1건이 있어 마감하려면 까닭을 적어야 합니다." },
    { checkCd: "PROVISIONAL", levelCd: "FINALIZE", messageCn: "임시 원가로 들어온 입고가 3건입니다." },
    { checkCd: "UNKNOWN_COST", levelCd: "CLOSE", messageCn: "원가를 모르는 품목이 2개입니다." },
  ],
  revenues: [{ salesChannelCd: "APP", brandNm: "모노웨이브", taxationTypeCd: "TAXABLE", salesAmt: 1100000, discountAmt: 100000, pointAmt: 0, netSalesAmt: 909091, vatAmt: 90909, returnAmt: 0, costOfGoodsSoldAmt: null, unknownCostItemCnt: 2, freightAmt: 25000 }],
  balances: [{ balanceTypeCd: "DEPOSIT", openingBalanceAmt: 50000, earnedAmt: 30000, restoredAmt: 0, usedAmt: 10000, withdrawnAmt: 0, revokedAmt: 0, expiredAmt: 0, adjustedAmt: 0, closingBalanceAmt: 70000, ledgerVerifiedAt: "2026-12-01T05:41:00" }],
  vats: [{ vatEvidenceTypeCd: "NONE", vatLineKindCd: "FREE_SUPPLY", taxationTypeCd: "TAXABLE", supplyAmt: 40000, vatAmt: 4000, transactionCnt: 2, includedInTotalYn: "N" }],
  journals: [{ journalSummaryId: 1, accountCd: "A", accountNm: "외상매출금", debitCreditCd: "DEBIT", journalAmt: 1000000 }, { journalSummaryId: 2, accountCd: "B", accountNm: "상품 매출", debitCreditCd: "CREDIT", journalAmt: 1000000 }],
  debitTotalAmt: 1000000, creditTotalAmt: 1000000, history: [{ changedAt: "2026-12-01T05:40:00", beforeStatusCd: "OPEN", afterStatusCd: "PRE_CLOSED", adminNm: "정재무" }], actions: {}, ...over,
});
const ITEM = { itemMonthlyCostId: 1, itemKindCd: "SKU", itemNo: "SKU-1", itemNm: "울 코트 블랙 M", costBasisStatusCd: "UNKNOWN", openingQty: 10, openingAmt: null, inboundQty: 0, inboundAmt: 0, averageUnitCostAmt: null, soldQty: 2, costOfGoodsSoldAmt: null, closingQty: 8, closingAmt: null };
const diff = (over = {}) => ({
  reconciliationDifferenceId: 41, reconciliationKindCd: "COURIER_BILL", counterpartNm: "시연 택배", differenceTypeCd: "BOX_SIZE_MISMATCH", differenceStatusCd: "OPEN", targetText: "운송장 5612-0000-7802", ourAmt: 2500, counterpartAmt: 2800, ourVal: "소형", counterpartVal: "중형", differenceAmt: 300,
  firstOurAmt: 2500, firstCounterpartAmt: 2800, firstDetectedAt: "2026-12-02T06:00:00", lastDetectedAt: "2026-12-05T06:00:00", detectedCnt: 2, recurrenceSn: 2, previousReconciliationDifferenceId: 31, responsibleAdminNm: null, rowVer: 1, ...over,
});
const one = (over = {}) => ({ dataSourceCd: "MOCK", ...diff(), periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", runSn: 2, resolutionCds: ["OUR_RECORD_FIXED", "COUNTERPART_CORRECTED", "ACCEPTED", "NEXT_PERIOD_MATCHED"], actions: { assign: null, resolve: null }, ...over });
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};

async function closing(page: Page, perms: string[], d: Record<string, unknown>) {
  const s = { d, sent: [] as { step: string; body: unknown }[], fail: null as unknown };
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/settlement-closings(\?.*)?$/, (r) => json(r, { dataSourceCd: "MOCK", years: ["2026"], items: [row()] }));
  await page.route("**/api/admin/settlement-closings/2026-11", (r) => json(r, s.d));
  await page.route("**/api/admin/settlement-closings/2026-11/item-costs?*", (r) => json(r, { dataSourceCd: "MOCK", page: 1, size: 50, totalCnt: 1, items: [ITEM] }));
  await page.route(/settlement-closings\/2026-11\/(pre-close|close|hand-over|cancel-close|finalize)$/, (r) => {
    s.sent.push({ step: r.request().url().split("/").pop()!, body: r.request().postDataJSON() });
    return s.fail ? json(r, s.fail, 409) : json(r, {});
  });
  return s;
}
const goClosing = async (page: Page) => { await page.goto(`${ADMIN}/settlement-closings/2026-11`); await expect(page.getByRole("heading", { level: 1 })).toContainText("2026년 11월"); };

test("월 마감: 막는 것이 맨 위에 보이고, 모르는 원가는 0원이 아니며, 가짜 자료라고 밝힌다", async ({ page }) => {
  await closing(page, APPROVER, detail({ actions: { close: "원가를 모르는 품목이 2개라 마감할 수 없습니다." } }));
  await page.goto(`${ADMIN}/settlement-closings`);
  await expect(page.getByText("시험용 가짜 자료")).toBeVisible();
  await expect(page.getByRole("region", { name: "월 마감 목록" })).toContainText("2개");
  await clean(page);
  await page.getByRole("link", { name: "2026년 11월" }).click();
  await expect(page.getByText("회계 검토 전, 제출 금지")).toBeVisible();
  await expect(page.getByText("1건, 70,000원")).toBeVisible();
  await expect(page.getByText("모르는 품목 2개, 임시 원가로 들어온 입고 3건, 추정한 품목 1개")).toBeVisible();
  await expect(page.getByText("손실·조정 요청 1건, 처음 값 0건")).toBeVisible();
  const rows = page.getByRole("region", { name: "마감 확인" }).getByRole("row");
  await expect(rows.nth(1)).toContainText("마감 막음");   // 서버가 준 차례와 달리 막는 것이 먼저
  await expect(rows.nth(2)).toContainText("결산 확정 막음");
  await expect(page.getByRole("region", { name: "매출과 원가" })).toContainText("미확인");
  await expect(page.getByRole("region", { name: "품목 월 원가" }).getByText("미확인")).toHaveCount(5);
  await expect(page.getByRole("region", { name: "부가세" })).toContainText("넣지 않음");
  await expect(page.getByRole("button", { name: "마감", exact: true })).toBeDisabled();
  await expect(page.getByText("원가를 모르는 품목이 2개라 마감할 수 없습니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: "가마감 계산" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "1건, 70,000원" })).toHaveAttribute("href", "/settlement-differences?from=2026-11-01&to=2026-11-30");
  await clean(page);
});

test("장부의 숫자라도 가짜 업체의 줄이 있으면 실제로 오간 돈이 아니라고 알린다", async ({ page }) => {
  const s = await closing(page, FINANCE, detail({ dataSourceCd: "DB" }));   // 서버가 밝히지 않아도 알린다
  await goClosing(page);
  await expect(page.getByText("실제로 오간 돈이 아닙니다.")).toBeVisible();
  await expect(page.getByText("시험용 가짜 자료")).toHaveCount(0);
  s.d = detail({ dataSourceCd: "DB", fakeVendorYn: "N" });
  await page.reload();
  await expect(page.getByText("장부에서 읽은 숫자입니다.")).toBeVisible();
  await expect(page.getByText("실제로 오간 돈이 아닙니다.")).toHaveCount(0);
});

test("마감: 차이가 남으면 까닭을 적어야 하고, 두 번 눌러도 한 번이며, 서버가 막으면 글이 남는다", async ({ page }) => {
  const s = await closing(page, APPROVER, detail({ unknownCostItemCnt: 0, checks: [], actions: { close: null } }));
  await goClosing(page);
  await page.getByRole("button", { name: "마감", exact: true }).click();
  const d = page.getByRole("dialog", { name: "2026년 11월 마감" }), go = d.getByRole("button", { name: "마감", exact: true });
  await expect(go).toBeDisabled();
  await d.getByLabel("남은 것이 있는 채 마감하는 까닭 (필수)").fill("택배사가 12월에 고침");
  await clean(page);
  s.fail = { code: "SETTLEMENT_SAME_ADMIN", detail: "가마감한 사람은 마감할 수 없습니다." };
  await go.click();
  await expect(d.getByRole("alert")).toContainText("가마감한 사람은 마감할 수 없습니다.");
  await expect(d.getByLabel("남은 것이 있는 채 마감하는 까닭 (필수)")).toHaveValue("택배사가 12월에 고침");
  s.fail = null;
  s.d = detail({ settlementClosingStatusCd: "CLOSED", closedAt: "2026-12-05T10:00:00", closedByAdminNm: "윤승인" });
  await go.evaluate((b: HTMLButtonElement) => { b.click(); b.click(); });
  await expect(page.getByRole("status").filter({ hasText: "마감했습니다." })).toBeVisible();
  expect(s.sent).toHaveLength(2);
  expect(s.sent[1]).toEqual({ step: "close", body: { rowVer: 3, noteCn: "택배사가 12월에 고침" } });
});

test("결산 확정: 달을 적어야 하고, 마감 취소는 까닭을 적어야 한다", async ({ page }) => {
  const s = await closing(page, APPROVER, detail({ settlementClosingStatusCd: "CLOSED", closedAt: "2026-12-05T10:00:00", openDifferenceCnt: 0, openDifferenceAmt: 0, actions: { cancelClose: null, finalize: null } }));
  await goClosing(page);
  await page.getByRole("button", { name: "마감 취소" }).click();
  const x = page.getByRole("dialog", { name: "2026년 11월 마감 취소" });
  await expect(x.getByRole("button", { name: "마감 취소" })).toBeDisabled();
  await x.getByRole("button", { name: "취소", exact: true }).click();
  await page.getByRole("button", { name: "결산 확정" }).click();
  const d = page.getByRole("dialog", { name: "2026년 11월 결산 확정" }), go = d.getByRole("button", { name: "결산 확정" });
  await d.getByLabel("확인을 위해 2026-11을 적으세요").fill("2026-10");
  await expect(go).toBeDisabled();
  await d.getByLabel("확인을 위해 2026-11을 적으세요").fill("2026-11");
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "결산을 확정했습니다." })).toBeVisible();
  expect(s.sent).toEqual([{ step: "finalize", body: { rowVer: 3 } }]);
});

async function differences(page: Page, perms: string[], d: Record<string, unknown>) {
  const s = { d, sent: [] as unknown[], fail: false };
  await adminSession(page, perms);
  await page.route("**/api/admin/settlement-differences?*", (r) => json(r, { dataSourceCd: "MOCK", page: 1, size: 50, totalCnt: 1, openCnt: 1, items: [diff()] }));
  await page.route("**/api/admin/settlement-differences/41", (r) => json(r, s.d));
  await page.route("**/api/admin/settlement-differences/41/*", (r) => {
    s.sent.push(r.request().postDataJSON());
    if (!s.fail) return json(r, {});
    s.fail = false;
    s.d = one({ counterpartAmt: 3000, differenceAmt: 500, rowVer: 2 });
    return json(r, { code: "ROW_VERSION_CONFLICT", detail: "행 버전" }, 409);
  });
  await page.goto(`${ADMIN}/settlement-differences`);
  await page.getByRole("button", { name: /차이 보기$/ }).click();
  return s;
}

test("차이 처리: 그사이 금액이 바뀌면 새 금액을 확인해야 다시 보내고, 쓴 글은 남는다", async ({ page }) => {
  const s = await differences(page, FINANCE, one());
  const d = page.getByRole("dialog", { name: "차이 건" }), go = d.getByRole("button", { name: "처리", exact: true });
  await expect(d).toContainText("해결 뒤 다시 나옴, 2번째");
  await expect(d).toContainText("우리 소형, 2,500원 / 상대 중형, 2,800원 / 차이 +300원");
  await expect(go).toBeDisabled();
  await d.getByRole("combobox", { name: "어떻게 처리했나" }).click();
  await expect(page.getByRole("option", { name: "손실로 처리" })).toHaveCount(0);   // 서버가 열지 않은 방법은 보이지 않는다
  await page.getByRole("option", { name: "차이를 인정" }).click();
  await d.getByLabel("처리 내용 (필수)").fill("규격을 다시 재니 중형이 맞음");
  await clean(page);
  s.fail = true;
  await go.click();
  await expect(d).toContainText("그사이 금액이 바뀌었습니다. +300원 → +500원");
  await expect(go).toBeDisabled();
  await expect(d.getByLabel("처리 내용 (필수)")).toHaveValue("규격을 다시 재니 중형이 맞음");
  await d.getByRole("button", { name: "새 금액을 확인했습니다" }).click();
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "차이를 처리했습니다." })).toBeVisible();
  expect(s.sent).toEqual([1, 2].map((rowVer) => ({ differenceResolutionCd: "ACCEPTED", handlingMemoCn: "규격을 다시 재니 중형이 맞음", rowVer })));
});

test("끝난 차이는 까닭을 적어 다시 올리고, 응답으로 온 새 건이 열린다", async ({ page }) => {
  const sent: unknown[] = [];
  await differences(page, FINANCE, one({ differenceStatusCd: "RESOLVED", differenceResolutionCd: "ACCEPTED", resolvedAt: "2026-12-06T10:00:00", handlingMemoCn: "인정함", actions: { assign: "이미 끝난 차이입니다.", resolve: "이미 끝난 차이입니다.", reraise: null } }));
  const next = one({ reconciliationDifferenceId: 42, recurrenceSn: 3, previousReconciliationDifferenceId: 41, handlingMemoCn: null });
  await page.route("**/api/admin/settlement-differences/41/reraise", (r) => { sent.push(r.request().postDataJSON()); return json(r, next); });
  await page.route("**/api/admin/settlement-differences/42", (r) => json(r, next));
  const d = page.getByRole("dialog", { name: "차이 건" });
  await expect(d.getByRole("button", { name: "내가 맡기" })).toHaveCount(0);
  await expect(d.getByRole("button", { name: "다시 올리기" })).toBeDisabled();
  await d.getByLabel("다시 올리는 까닭").fill("택배사가 다시 청구함");
  await clean(page);
  await d.getByRole("button", { name: "다시 올리기" }).click();
  await expect(d).toContainText("해결 뒤 다시 나옴, 3번째");
  await expect(d.getByRole("button", { name: "앞서 해결한 건 보기" })).toBeVisible();
  expect(sent).toEqual([{ reasonCn: "택배사가 다시 청구함", rowVer: 1 }]);
});

test("조회 권한만 있으면 처리 칸이 없고, 월 마감 권한이 없으면 메뉴도 없다", async ({ page }) => {
  await differences(page, [`${R}:READ`], one({ actions: {} }));
  const d = page.getByRole("dialog", { name: "차이 건" });
  await expect(d).toContainText("처음 찾은 금액");
  await expect(d.getByRole("button", { name: /처리|맡기/ })).toHaveCount(0);
  await d.getByRole("button", { name: "닫기" }).last().click();
  await expect(page.getByRole("link", { name: "월 마감" })).toHaveCount(0);
  await clean(page);
});

const page1 = (items: unknown[]) => ({ dataSourceCd: "MOCK", page: 1, size: 50, totalCnt: items.length, items });
const bank = (over = {}) => ({ bankTransactionId: 7, transactedAt: "2026-12-03T14:20:00", companyAccountCd: "MAIN", companyAccountNm: "주거래 계좌", bankDirectionCd: "WITHDRAWAL", transactionAmt: 1000000, bankSummaryCn: "SP2611-0001", counterpartAccountMaskedVal: "****1234", transferReferenceNo: "SP2611-0001", matchStatusCd: "UNMATCHED", bankMatchTargetCd: null, matchedText: null, unidentified: true, actions: { match: null }, ...over });
async function recon(page: Page, perms: string[]) {
  const s = { sent: [] as { path: string; body: unknown }[], fail: null as unknown, bank: [bank()] };
  await adminSession(page, perms);
  await page.route("**/api/admin/settlement-differences?*", (r) => json(r, { ...page1([]), openCnt: 3 }));
  await page.route(/\/api\/admin\/settlement-files(\?.*)?$/, (r) => {
    if (r.request().method() === "GET") return json(r, page1([{ externalFileId: 1, externalFileTypeCd: "COURIER_BILL", vendorNm: "시연 택배", periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", fileSn: 2, externalFileStatusCd: "FAILED", fileNm: "nov.csv", receivedAt: "2026-12-02T09:00:00", uploadedByAdminNm: "정재무", loadErrorCn: "합계가 줄의 합과 다릅니다." }]));
    s.sent.push({ path: "files", body: r.request().postData() });
    return s.fail ? json(r, s.fail, 400) : json(r, { lineCnt: 120 }, 201);
  });
  await page.route("**/api/admin/settlement-files/options", (r) => json(r, { vendors: [{ externalVendorId: 41, vendorNm: "시연 택배", fileTypeCds: ["COURIER_BILL"] }, { externalVendorId: 71, vendorNm: "시연 PG", fileTypeCds: ["PG_SETTLEMENT"] }] }));
  await page.route(/\/api\/admin\/settlement-runs(\?.*)?$/, (r) => {
    if (r.request().method() === "POST") { s.sent.push({ path: "runs", body: r.request().postDataJSON() }); return json(r, {}, 202); }
    return json(r, page1([{ settlementRunId: 3, reconciliationKindCd: "COURIER_BILL", vendorNm: "시연 택배", periodStartDt: "2026-11-01", periodEndDt: "2026-11-30", runSn: 1, settlementRunStatusCd: "COMPLETED", ourCnt: 100, ourAmt: 250000, counterpartCnt: 100, counterpartAmt: 250300, differenceCnt: 1, differenceAmt: 300, startedAt: "2026-12-02T09:10:00", superseded: true }]));
  });
  await page.route(/\/api\/admin\/bank-transactions(\?.*)?$/, (r) => json(r, page1(s.bank)));
  await page.route("**/api/admin/bank-transactions/7/match-candidates", (r) => json(r, [
    { candidateKey: "SP:1", targetNm: "생산 협력사 대금", targetText: "SP2611-0001 한빛어패럴", amt: 1000000 },
    { candidateKey: "SP:2", targetNm: "생산 협력사 대금", targetText: "SP2611-0002 한빛어패럴", amt: 990000 },
    { candidateKey: "SP:3", targetNm: "생산 협력사 대금", targetText: "SP2611-0003 한빛어패럴", amt: 1000000, blockedReason: "이미 12-02 출금과 맞춰진 지급입니다." },
  ]));
  await page.route(/bank-transactions\/7\/(match|unmatch)$/, (r) => { s.sent.push({ path: r.request().url().split("/").pop()!, body: r.request().postDataJSON() }); return s.fail ? json(r, s.fail, 409) : json(r, {}); });
  return s;
}

test("파일 올리기: 틀린 줄이 있으면 그 줄을 보이고 받지 않으며, 세금계산서 칸은 짝을 맞춰야 한다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  await page.goto(`${ADMIN}/settlement-files`);
  await expect(page.getByRole("region", { name: "받은 파일 목록" })).toContainText("합계가 줄의 합과 다릅니다.");
  await clean(page);
  await page.getByRole("button", { name: "파일 올리기" }).click();
  const d = page.getByRole("dialog", { name: "파일 올리기" }), go = d.getByRole("button", { name: "올리기", exact: true });
  const pick = async (name: string, option: string) => { await d.getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option }).click(); };
  await pick("종류", "은행 거래 내역");
  await expect(d.getByRole("combobox", { name: "보낸 곳" })).toHaveCount(0);
  await expect(d).toContainText("상대 계좌번호는 가린 값만 저장합니다.");
  await pick("종류", "택배 청구서");
  await d.getByRole("combobox", { name: "보낸 곳" }).click();
  await expect(page.getByRole("option", { name: "시연 PG" })).toHaveCount(0);
  await page.getByRole("option", { name: "시연 택배" }).click();
  await d.getByLabel("기간 시작").fill("2026-11-01");
  await d.getByLabel("기간 끝").fill("2026-11-30");
  await d.getByLabel("파일 (.xlsx 또는 .csv)").setInputFiles({ name: "nov.csv", mimeType: "text/csv", buffer: Buffer.from("a,b") });
  await d.getByLabel("세금계산서 승인번호 (선택)").fill("DEMO-1");
  await expect(go).toBeDisabled();
  await d.getByLabel("세금계산서 작성 일자 (선택)").fill("2026-11-30");
  await d.getByLabel("청구 공급가액 (선택)").fill("250000");
  await d.getByLabel("청구 부가세 (선택)").fill("25000");
  await clean(page);
  s.fail = { code: "EXCEL_ROWS_INVALID", detail: "틀린 줄이 1개 있어 받지 않았습니다.", errors: [{ rowNo: 14, message: "송장번호가 비었습니다." }] };
  await go.click();
  await expect(d.getByRole("region", { name: "틀린 줄" })).toContainText("송장번호가 비었습니다.");
  s.fail = null;
  await go.click();
  await expect(page.getByRole("status").filter({ hasText: "120줄입니다." })).toBeVisible();
  expect(s.sent[1].body).toContain('"externalVendorId":41');
});

test("은행 거래: 이미 맞춰진 지급은 고를 수 없고, 금액이 다르면 끝난 것으로 바뀌지 않는다고 알린다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  await page.goto(`${ADMIN}/bank-transactions`);
  await expect(page.getByRole("region", { name: "은행 거래 목록" })).toContainText("우리 기록 없음");
  await expect(page.getByRole("navigation", { name: "대사" })).toContainText("차이 건3");
  await clean(page);
  await page.getByRole("button", { name: "맞추기" }).click();
  const d = page.getByRole("dialog", { name: "거래 맞추기" }), go = d.getByRole("button", { name: "맞추기" });
  await expect(d.getByRole("radio", { name: /SP2611-0003/ })).toBeDisabled();
  await expect(d).toContainText("이미 12-02 출금과 맞춰진 지급입니다.");
  await d.getByRole("radio", { name: /SP2611-0002/ }).check();
  await expect(d).toContainText("지급이나 환불은 끝난 것으로 바뀌지 않습니다.");
  await d.getByRole("radio", { name: /SP2611-0001/ }).check();
  await expect(d.getByText("지급이나 환불은 끝난 것으로 바뀌지 않습니다.")).toHaveCount(0);
  await expect(go).toBeDisabled();
  await d.getByLabel("맞춘 근거 (필수)").fill("적요의 번호와 금액이 같음");
  await clean(page);
  await go.evaluate((b: HTMLButtonElement) => { b.click(); b.click(); });
  await expect(page.getByRole("status").filter({ hasText: "거래를 맞췄습니다." })).toBeVisible();
  expect(s.sent).toEqual([{ path: "match", body: { candidateKey: "SP:1", seenMatchStatusCd: "UNMATCHED", memoCn: "적요의 번호와 금액이 같음" } }]);
});

test("대사 실행: 앞 실행은 남고, 조회 권한만 있으면 실행과 올리기 단추가 없다", async ({ page }) => {
  const s = await recon(page, FINANCE);
  await page.goto(`${ADMIN}/settlement-runs`);
  await expect(page.getByRole("region", { name: "대사 실행 목록" })).toContainText("다시 돌림");
  await page.getByRole("button", { name: "대사 실행" }).click();
  const d = page.getByRole("dialog", { name: "대사 실행" });
  await d.getByRole("combobox", { name: "대사 종류" }).click();
  await page.getByRole("option", { name: "택배 청구" }).click();
  await d.getByLabel("기간 시작").fill("2026-11-30");
  await d.getByLabel("기간 끝").fill("2026-11-01");
  await expect(d.getByRole("button", { name: "실행", exact: true })).toBeDisabled();
  await d.getByLabel("기간 시작").fill("2026-11-01");
  await d.getByLabel("기간 끝").fill("2026-11-30");
  await d.getByRole("button", { name: "실행", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "대사를 시작했습니다." })).toBeVisible();
  expect(s.sent[0].body).toEqual({ reconciliationKindCd: "COURIER_BILL", periodStartDt: "2026-11-01", periodEndDt: "2026-11-30" });
  await recon(page, APPROVER);
  await page.reload();
  await expect(page.getByRole("region", { name: "대사 실행 목록" })).toBeVisible();
  await expect(page.getByRole("button", { name: "대사 실행" })).toHaveCount(0);
  await clean(page);
});
