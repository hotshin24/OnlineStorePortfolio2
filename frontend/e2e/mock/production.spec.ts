import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 생산 계획, 시즌 계획, 목표 원가, 생산 진행, 기준 견본 (4차, 30번, IM-1593 A). 모양은 28번 AdminProductionPlanController·AdminProductionQualityController. 가짜 응답으로 화면만 본다.
// 발주 상세 안의 납기 확인, 공정, 검품은 발주 응답이 커서 실제 서버 시험에서 본다.
const READ = ["SCM_PURCHASE_ORDER:READ", "PRD_STYLE:READ"], WRITE = [...READ, "SCM_PURCHASE_ORDER:WRITE"], APPROVE = [...READ, "SCM_PURCHASE_ORDER:APPROVE"], QUALITY = ["SCM_PRODUCTION_QUALITY:READ", "SCM_PRODUCTION_QUALITY:WRITE", "SCM_IMPORT_COST:READ", "PRD_STYLE:READ"];
const plan = (o = {}) => ({ productionPlanId: 5, styleNo: "MW27SSKN001", styleNm: "울 니트", productionRoundSn: 2, seasonCd: "27SS", productionPlanStatusCd: "DRAFT", plannedQty: 350, targetInboundDt: "2027-02-25", initialPlannedQty: 300, initialTargetInboundDt: "2027-02-20", reorderYn: "Y", reorderDeadlinePassedYn: "N", planReasonCn: "추가 수요", responsibleAdminUserId: 9, responsibleAdminNm: "김생산", approvedByAdminNm: null, approvedAt: null, rowVer: 3, orderedQty: 0, receivedQty: 0,
  orders: [], changes: [{ loggedAt: "2026-12-20T10:00:00", beforeValueJson: "{\"PLANNED_QTY\":300}", afterValueJson: "{\"PLANNED_QTY\":350}", changeReasonCn: "예약이 많음", adminNm: "김생산" }], actions: {}, ...o });
const season = (o = {}) => ({ seasonPlanId: 3, seasonId: 12, seasonCd: "27SS", brandId: 1, brandNm: "MONOWAVE", purchaseBudgetAmt: 500000000, plannedStyleCnt: 40, plannedProductionQty: 12000, designFreezeTargetDt: "2026-12-10", firstInboundTargetDt: "2027-01-20", reorderRequestDeadlineDt: "2027-03-31", responsibleAdminUserId: 9, responsibleAdminNm: "김생산", approvedByAdminNm: "박서준", approvedAt: "2026-12-05T10:00:00", rowVer: 1, orderedKrwAmt: 510000000, overBudget: true, ...o });
const cost = (o = {}) => ({ styleTargetCostId: 8, costVer: 1, productionMethodCd: "FOB", versionReasonCn: "첫 견적", targetSalePriceAmt: 109000, fabricCostAmt: 14000, trimCostAmt: 2000, laborCostAmt: 9000, expectedLandedCostAmt: 4000, otherCostAmt: 0, targetCostAmt: 29000, memoCn: null, requestedByAdminUserId: 9, requestedByAdminNm: "김생산", approvedByAdminNm: "박서준", approvedAt: "2026-12-05T10:00:00", createdAt: "2026-12-04T10:00:00", ...o });
const swatch = (o = {}) => ({ colorSwatchId: 4, swatchNo: "S-BK-01", colorId: 1, colorCd: "BK", colorNm: "블랙", colorStandardVer: 1, currentStandardVer: 2, madeDt: null, lastVerifiedDt: "2026-06-01", nextVerificationDueDt: "2026-12-01", swatchStatusCd: "STORED", storageLocationDesc: "서랍 3", lentVendorId: null, lentVendorNm: null, lentAt: null, returnDueDt: null, disposedAt: null, disposalReasonCn: null, ...o });

async function open(page: Page, perms: string[], o: { plan?: object; season?: object; costs?: object[] } = {}) {
  const s = { sent: [] as { url: string; method: string; body: Record<string, unknown> }[], fail: null as unknown };
  const one = o.plan ?? plan();
  await adminSession(page, perms);
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [{ BRAND_ID: 1, BRAND_NM: "MONOWAVE" }, { BRAND_ID: 2, BRAND_NM: "MONOWAVE Studio", PARENT_BRAND_ID: 1 }], seasons: [{ SEASON_ID: 12, SEASON_CD: "27SS", SEASON_NM: "2027 봄여름" }], categories: [], colors: [{ COLOR_ID: 1, COLOR_CD: "BK", COLOR_NM: "블랙" }], mds: [], columns: {}, codes: {} }));
  await page.route("**/api/admin/cargo-shipments/options", (r) => json(r, { plans: [], vendors: [{ externalVendorId: 71, vendorNm: "하노이 니트", vendorTypeCd: "PRODUCTION_SUPPLIER" }] }));
  await page.route(/\/api\/admin\/(production-plans|season-plans|target-costs|styles\/[^/]+\/target-costs|production-tracking|color-swatches)/, (r) => {
    const q = r.request(), url = new URL(q.url()).pathname.replace("/api/admin", "");
    if (q.method() !== "GET") { s.sent.push({ url, method: q.method(), body: q.postDataJSON() }); return s.fail ? json(r, s.fail, 409) : json(r, url.startsWith("/production-plans") ? one : {}); }
    if (url === "/production-plans") return json(r, { page: 1, size: 50, totalCnt: 1, items: [one] });
    if (url === "/season-plans") return json(r, [o.season ?? season()]);
    if (url.endsWith("/target-costs")) return json(r, o.costs ?? [cost({ costVer: 2, styleTargetCostId: 9, approvedAt: null, approvedByAdminNm: null, laborCostAmt: 10000, targetCostAmt: 30000 }), cost()]);
    if (url === "/production-tracking/overdue") return json(r, [{ purchaseOrderNo: "PO2612-0001", supplierNm: "하노이 니트", styleNm: "울 니트", dueDt: "2027-02-20", lateStepPlannedDt: null, missedCheckDt: "2026-12-20" }]);
    if (url === "/color-swatches") return json(r, [swatch()]);
    return json(r, one);
  });
  return s;
}
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};
const pick = async (page: Page, name: string | RegExp, option: string | RegExp) => { await page.getByRole("dialog").getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option }).click(); };

test("생산 계획: 처음 승인한 값과 바뀐 기록이 보이고, 본인이 고친 계획의 승인은 까닭과 함께 꺼진다", async ({ page }) => {
  await open(page, APPROVE, { plan: plan({ actions: { approve: "마지막으로 고친 사람은 승인할 수 없습니다." } }) });
  await page.goto(`${ADMIN}/production-plans`);
  await expect(page.getByText("처음 300", { exact: true })).toBeVisible();
  await expect(page.getByRole("button", { name: "계획 작성" })).toHaveCount(0);
  await clean(page);
  await page.getByRole("link", { name: "울 니트" }).click();
  await expect(page.getByText("승인한 뒤 바뀌어 다시 승인을 받아야 합니다.")).toBeVisible();
  await expect(page.getByText("계획 수량 300 → 350")).toBeVisible();
  await expect(page.getByRole("button", { name: "승인" })).toBeDisabled();
  await expect(page.getByText("마지막으로 고친 사람은 승인할 수 없습니다.")).toBeVisible();
  await clean(page);
});

test("생산 계획 고치기: 한 번이라도 승인했으면 까닭이 필요하고, 지난 날짜는 막힌다", async ({ page }) => {
  const s = await open(page, WRITE, { plan: plan({ actions: { edit: null, cancel: null } }) });
  await page.goto(`${ADMIN}/production-plans/5`);
  await page.getByRole("button", { name: "고치기" }).click();
  const d = page.getByRole("dialog"), ok = d.getByRole("button", { name: "저장" });
  await expect(ok).toBeDisabled();
  await d.getByLabel("고치는 까닭 (필수)").fill("원단 부족");
  await d.getByLabel("목표 입고일").fill("2026-12-01");
  await expect(d.getByRole("alert")).toContainText("오늘이나 그 뒤");
  await d.getByLabel("목표 입고일").fill("2027-03-01");
  await clean(page);
  s.fail = { code: "ROW_VERSION_CONFLICT", detail: "다른 사람이 먼저 고쳤습니다." };
  await ok.click();
  await expect(d.getByRole("alert")).toContainText("다른 사람이 먼저");
  await expect(d.getByLabel("고치는 까닭 (필수)")).toHaveValue("원단 부족");
  expect(s.sent[0]).toMatchObject({ method: "PUT", url: "/production-plans/5", body: { rowVer: 3, reason: "원단 부족", plan: { plannedQty: 350, targetInboundDt: "2027-03-01", reorder: true } } });
});

test("시즌 계획: 예산 초과가 보이고, 예산을 바꿀 때만 까닭을 묻고, 라인은 고를 수 없다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/season-plans`);
  await expect(page.getByText("예산 초과")).toBeVisible();
  await clean(page);
  await page.getByRole("button", { name: "27SS MONOWAVE 고치기" }).click();
  let d = page.getByRole("dialog");
  await expect(d.getByLabel("예산을 바꾸는 까닭 (필수)")).toHaveCount(0);
  await d.getByLabel("매입 예산 (원)").fill("600000000");
  await expect(d.getByRole("button", { name: "저장" })).toBeDisabled();
  await d.getByLabel("예산을 바꾸는 까닭 (필수)").fill("리오더 추가");
  await clean(page);
  await d.getByRole("button", { name: "저장" }).click();
  await expect(d).toHaveCount(0);
  expect(s.sent[0].body).toMatchObject({ rowVer: 1, reason: "리오더 추가", plan: { purchaseBudgetAmt: 600000000, plannedStyleCnt: 40 } });
  await page.getByRole("button", { name: "시즌 계획 작성" }).click();
  d = page.getByRole("dialog");
  await d.getByRole("combobox", { name: "브랜드" }).click();
  await expect(page.getByRole("option", { name: "MONOWAVE Studio" })).toHaveCount(0);
});

test("목표 원가: 새 판은 앞 판의 값을 채워 시작하고, 가장 새 판만 승인한다", async ({ page }) => {
  const s = await open(page, [...WRITE, "SCM_PURCHASE_ORDER:APPROVE"]);
  await page.goto(`${ADMIN}/target-costs?styleNo=MW27SSKN001`);
  await expect(page.getByRole("columnheader", { name: /1판 쓰는 중/ })).toBeVisible();
  await clean(page);
  await page.getByRole("button", { name: "새 판 만들기" }).click();
  let d = page.getByRole("dialog", { name: "목표 원가 3판 만들기" });
  await expect(d.getByRole("status")).toContainText("합계 30,000원");
  await d.getByLabel(/^원단비/).fill("15000");
  await expect(d.getByRole("status")).toContainText("합계 31,000원");
  await d.getByLabel("만드는 까닭 (필수)").fill("원단값 오름");
  await clean(page);
  await d.getByRole("button", { name: "만들기" }).click();
  await expect(d).toHaveCount(0);
  expect(s.sent[0]).toMatchObject({ url: "/styles/MW27SSKN001/target-costs", body: { fabricCostAmt: 15000, laborCostAmt: 10000, memoCn: null } });
  await page.getByRole("button", { name: "2판 승인" }).click();
  d = page.getByRole("dialog", { name: "목표 원가 승인" });
  await d.getByRole("button", { name: "승인" }).click();
  await expect(d).toHaveCount(0);
  expect(s.sent[1].url).toBe("/target-costs/9/approve");
});

test("생산 진행: 확인하기로 한 날이 지난 발주가 보인다", async ({ page }) => {
  await open(page, QUALITY);
  await page.goto(`${ADMIN}/production-progress`);
  await expect(page.getByText(/일 지남$/)).toBeVisible();
  await clean(page);
});

test("기준 견본: 옛 기준과 지난 확인일이 보이고, 빌려줄 때 화면에서 본 상태를 함께 보낸다", async ({ page }) => {
  const s = await open(page, QUALITY);
  await page.goto(`${ADMIN}/color-swatches`);
  await expect(page.getByText("옛 기준 (지금 2판)")).toBeVisible();
  await clean(page);
  await page.getByRole("button", { name: "S-BK-01 빌려주기" }).click();
  const d = page.getByRole("dialog");
  await pick(page, "빌려가는 협력사", "하노이 니트");
  await d.getByLabel("반납 예정일").fill("2027-01-31");
  await clean(page);
  await d.getByRole("button", { name: "빌려주기" }).click();
  await expect(d).toHaveCount(0);
  expect(s.sent[0]).toMatchObject({ url: "/color-swatches/4/lend", body: { seenStatusCd: "STORED", vendorId: 71, returnDueDt: "2027-01-31" } });
});
