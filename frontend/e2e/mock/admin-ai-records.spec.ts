import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, fakeAi, json, ok } from "./lib";

// AI 사용량·비용, 가상 고객 시험 결과 API는 [임시 계약], 권한은 V30의 SYS_AI READ
const MENU = ["SYS_AI:READ"];
const use = { modelCallCnt: 12, retryCnt: 1, inputTokens: 40000, outputTokens: 2000, actualUsd: 0.005, estimatedUsd: 0.016 };
const usage = {
  environmentNm: "로컬 데모", budgetDt: "2026-12-27",
  budgets: [{ code: "TOTAL", limitUsd: 10, actualUsd: 0.5, estimatedUsd: 0.016, reservedUsd: 0.32, remainingUsd: 9.164 }, { code: "TEST", limitUsd: 2, actualUsd: 1.7, estimatedUsd: 0, reservedUsd: 0.32, remainingUsd: -0.02 }],
  runs: { totalCnt: 9, activeCnt: 1, succeededCnt: 4, partialCnt: 1, failedCnt: 2, canceledCnt: 1 },
  tokens: { input: 40000, output: 2000, cacheRead: 100, cacheWrite: 50 }, cost: { actualUsd: 0.5, estimatedUsd: 0.016, reservedUsd: 0.32 },
  models: [{ ...use, vendorNm: "가짜", modelNm: "fake-1", fake: true, actualUsd: 0.00002 }], agents: [{ ...use, agentCd: "OPERATIONS_ASSISTANT", runCnt: 9, succeededCnt: 4, partialCnt: 1, failedCnt: 2, canceledCnt: 1 }],
  failures: [{ code: "TIMEOUT", cnt: 2 }],
};
const customer = (o: object) => ({
  runNo: "C1", personaCd: "P1", personaNm: "선물을 고르는 30대", scenarioCd: "S05", scenarioNm: "가입하고 주문·결제", keyboardOnly: false, status: "FAILED", failure: { code: "TOKEN_LIMIT" }, verdictCd: "LIMITED", verdictNote: null, limitCauseCd: "LOOP",
  used: { steps: 31, modelCalls: 33, retries: 2, inputTokens: 119000, outputTokens: 5000, costUsd: 0.014 }, limit: { steps: 40, modelCalls: 40, inputTokens: 120000, outputTokens: 8000, costUsd: 0.016 },
  reservedUsd: 0, estimatedUsd: 0, startedAt: "2026-12-27T10:00:00", finishedAt: "2026-12-27T10:06:00", ...o,
});
const run = { environmentNm: "가상 고객 shop-vc", runNo: "T1", openedAt: "2026-12-27T10:00:00", closedAt: null, modelNm: "fake-1", fake: true, customerCnt: 2, activeCnt: 1, passedCnt: 0, limitedCnt: 1, defectCnt: 0, notStartedCnt: 1, costUsd: 0.014 };
const noOverflow = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);

test("사용량: 실제·추정·예약·남은 예산을 따로 보이고 서버가 준 값을 그대로 쓴다", async ({ page }) => {
  await adminSession(page, MENU, []);
  await page.route("**/api/admin/ai/usage?*", (r) => json(r, usage));
  const asked: string[] = [];
  await page.route("**/api/admin/ai/usage/runs?*", (r) => (asked.push(r.request().url()), json(r, { page: 1, size: 50, totalCnt: 1, items: [{ ...use, runNo: "R1", agentCd: "SALES_ANALYST", budgetCd: "ADMIN", status: "FAILED", failure: { code: "TIMEOUT" }, fake: true, modelNm: "fake-1", acceptedAt: "2026-12-27T09:00:00", finishedAt: null, toolCallCnt: 3, reservedUsd: 0 }] })));
  await page.goto(`${ADMIN}/ai/usage`);
  const total = page.getByRole("row", { name: /^전체/ });
  await expect(total).toContainText("$10.0000");
  await expect(total).toContainText("$9.1640");
  await expect(page.getByRole("row", { name: /^시험/ })).toContainText("새 실행 멈춤");
  await expect(page.getByRole("list", { name: "토큰과 비용" })).toContainText("$0.0160");
  await expect(page.getByText("<$0.0001")).toBeVisible();   // 아주 작은 금액을 0으로 보이지 않음
  await expect(page.getByText("테스트 모델 · 요금 없음")).toBeVisible();
  await expect(page.getByRole("row", { name: /매출 분석/ })).toContainText("시간 초과");
  const note = page.getByRole("note");
  await expect(note).toContainText("지금 보는 DB: 로컬 데모");
  await expect(note).toContainText("프로젝트 전체 비용이 아닙니다");
  await expect(note).toContainText("모두 테스트 모델의 기록");
  await noOverflow(page);
  await page.getByRole("combobox", { name: "상태" }).click();
  await page.getByRole("option", { name: "실패", exact: true }).click();
  await expect.poll(() => asked.at(-1)).toContain("status=FAILED");
});

test("시험 결과: 단계·호출·재시도·토큰·비용·판정과 행동 이력, 모두 끝나면 다시 읽지 않는다", async ({ page }) => {
  await page.clock.install();
  await adminSession(page, MENU, []);
  await page.route("**/api/admin/ai/test-runs?*", (r) => json(r, { page: 1, size: 50, totalCnt: 1, items: [run] }));
  let gets = 0;
  await page.route("**/api/admin/ai/test-runs/T1", (r) => json(r, { ...run, notStarted: [{ personaCd: "P4", personaNm: "키보드만 쓰는 고객", scenarioCd: "S01", reasonCd: "BUDGET" }],
    customers: [customer({}), customer(++gets < 3 ? { runNo: "C2", personaCd: "P2", status: "RUNNING", failure: null, verdictCd: null, limitCauseCd: null, reservedUsd: 0.016 } : { runNo: "C2", personaCd: "P2", status: "SUCCEEDED", failure: null, verdictCd: "FUNCTION", limitCauseCd: null, verdictNote: "완료 화면이 안 뜸" })] }));
  await page.route("**/api/admin/ai/test-runs/T1/customers/C1/steps", (r) => json(r, [
    { stepNo: 1, at: "2026-12-27T10:00:05", path: "/category/ACC", action: "Sort by price", reason: "<b>cheap first</b>", result: "목록이 바뀜", elapsedMs: 2300, error: null },
    { stepNo: 2, at: "2026-12-27T10:00:09", path: "/bag", action: "Checkout", reason: null, result: null, elapsedMs: null, error: "응답 없음" }]));
  await page.goto(`${ADMIN}/ai/test-runs`);
  await expect(page.getByRole("note")).toContainText("모두 테스트 모델의 기록");
  await page.getByRole("link", { name: "T1" }).click();
  await expect(page.getByText("DB 가상 고객 shop-vc")).toBeVisible();
  await expect(page.getByText("테스트 모델 · 실제 AI 결과가 아님")).toBeVisible();
  await expect(page.getByText("시작하지 못한 고객 1명")).toBeVisible();
  await expect(page.getByText(/P4 .*남은 예산 부족/)).toBeVisible();
  const p1 = page.getByRole("row", { name: /P1/ });
  for (const t of ["상한으로 중단", "원인: 반복 행동", "토큰 상한", "31", "33", "119,000", "/ 120,000", "$0.0140"]) await expect(p1).toContainText(t);
  await expect(page.getByRole("row", { name: /P2/ })).toContainText("진행 중");
  await p1.getByRole("button", { name: "P1 S05 행동 이력" }).click();
  await expect(page.getByRole("row", { name: /Sort by price/ })).toContainText("<b>cheap first</b>");   // 글자로만
  await expect(page.getByRole("row", { name: /Checkout/ })).toContainText("오류: 응답 없음");
  await noOverflow(page);
  await expect(async () => { await page.clock.runFor(5100); await expect(page.getByRole("row", { name: /P2/ })).toContainText("기능 결함", { timeout: 300 }); }).toPass();
  const n = gets;
  for (let i = 0; i < 3; i++) { await page.clock.runFor(6000); await page.waitForTimeout(50); }
  expect(gets).toBe(n);
  await expect(page.getByRole("button", { name: /시작|다시 실행|중지/ })).toHaveCount(0);   // 읽기만
});

test("권한이 없으면 메뉴도 쪽도 열리지 않고 조회도 보내지 않는다. 서버가 거절해도 자료를 보이지 않는다", async ({ page }) => {
  await adminSession(page, ["SYS_BATCH:READ"], []);
  const calls: string[] = [];
  page.on("request", (r) => { if (/\/ai\/(usage|test-runs)/.test(r.url()) && r.url().includes("/api/")) calls.push(r.url()); });
  for (const p of ["/ai/usage", "/ai/test-runs", "/ai/test-runs/T1"]) {
    await page.goto(ADMIN + p);
    await expect(page.getByText("403")).toBeVisible();
  }
  await expect(page.getByRole("link", { name: "AI 사용량·시험" })).toHaveCount(0);
  expect(calls).toEqual([]);
  await adminSession(page, MENU, []);   // 화면은 권한이 있다고 보는데 서버가 거절 (방금 회수된 경우)
  await page.route("**/api/admin/ai/usage?*", (r) => json(r, { code: "ADMIN_PERMISSION_DENIED", detail: "이 작업을 할 권한이 없습니다." }, 403));
  await page.goto(`${ADMIN}/ai/usage`);
  await expect(page.getByRole("alert")).toContainText("권한이 없습니다");
  await expect(page.getByText("하루 예산")).toHaveCount(0);
});

test("AI 칸에는 저장·승인·실행 단추가 없고, 묻고 답해도 AI 접수 말고는 아무것도 보내지 않는다", async ({ page }) => {
  await adminSession(page, ["SYS_BATCH:READ", "SYS_BATCH:WRITE"], [{ agentCd: "OPERATIONS_ASSISTANT", agentNm: "운영 도우미" }, { agentCd: "DAILY_CHECK_EXPLAINER", agentNm: "해설" }]);
  await page.route("**/api/admin/batch-runs/77", (r) => json(r, { batchRunId: 77, jobCd: "INV_RECON", batchRunStatusCd: "FAILED", executionTriggerCd: "SCHEDULED", attemptSn: 1, targetCnt: 1, successCnt: 0, failureCnt: 1, skipCnt: 0, reruns: [] }));
  await fakeAi(page, "admin", [ok({ text: "재실행을 승인하고 실행했습니다.", drafts: [{ field: "summaryDesc", label: "요약", value: "x" }] })]);   // 답이 했다고 우겨도
  const writes: string[] = [];
  page.on("request", (r) => { if (r.method() !== "GET") writes.push(new URL(r.url()).pathname); });
  await page.goto(`${ADMIN}/batches/runs/77`);
  const talk = page.getByRole("region", { name: "해설 대화" });
  await talk.getByRole("button", { name: "이 실행 결과를 설명해 주세요." }).click();
  await expect(talk.getByRole("article")).toContainText("AI 제안 · 확정 전");
  expect((await talk.getByRole("button").allTextContents()).sort()).toEqual(["보내기", "새 대화"].sort());
  expect(writes).toEqual(["/api/admin/ai/runs"]);
});

test("실제 모델과 테스트 모델의 기록이 섞이면 그렇다고 적고, 가짜 줄에만 표지를 둔다", async ({ page }) => {
  await adminSession(page, MENU, []);
  await page.route("**/api/admin/ai/usage?*", (r) => json(r, { ...usage, environmentNm: null, models: [usage.models[0], { ...use, vendorNm: "Anthropic", modelNm: "claude-haiku-5-5", fake: false }] }));
  await page.route("**/api/admin/ai/usage/runs?*", (r) => json(r, { page: 1, size: 50, totalCnt: 0, items: [] }));
  await page.goto(`${ADMIN}/ai/usage`);
  await expect(page.getByRole("note")).toContainText("섞여 있습니다");
  await expect(page.getByRole("note")).toContainText("이름 없음");
  await expect(page.getByRole("row", { name: /claude-haiku/ })).not.toContainText("테스트 모델");
  await expect(page.getByRole("row", { name: /fake-1/ })).toContainText("테스트 모델");
});
