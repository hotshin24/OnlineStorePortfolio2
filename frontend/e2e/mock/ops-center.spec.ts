import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 관제센터 화면 (13번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것은 아니다. 실제 DB와 HTTP는 백엔드 OpsHttpTest.
const PERMS = ["SYS_AI:READ", "SYS_BATCH:READ"];
const T = (s: string) => `2026-12-24T${s}.000000`;
const run = (o: object) => ({ runNo: "AAAAAAAA-1", parentRunNo: null, childSn: 0, agentCd: "OPERATIONS_ASSISTANT", agentVer: "1", modelNm: "fake-1", fake: true, budgetCd: "ADMIN", status: "RUNNING", failureCd: null, stepCd: null,
  acceptedAt: T("20:00:00"), startedAt: T("20:00:01"), endedAt: null, cancelRequestedAt: null, expiresAt: T("20:05:00"), expectedUsd: 0.02, actualUsd: null, overdue: false, ...o });
const ai = {
  respondedAt: T("20:00:10"), enabled: true, engine: { running: 2, runningMax: 8, modelCalls: 0, modelCallsMax: 8, dbAccesses: 1, dbAccessesMax: 2 },
  runs: { readAt: T("20:00:08"), stale: false, value: { active: [run({}), run({ runNo: "ZZZZZZZZ-9", agentCd: "SALES_ANALYST", status: "ACCEPTED", startedAt: null }), run({ runNo: "BBBBBBBB-2", parentRunNo: "AAAAAAAA-1", childSn: 1, agentCd: "DAILY_CHECK_EXPLAINER", expectedUsd: 0 })],
    ended: [run({ runNo: "CCCCCCCC-3", status: "FAILED", failureCd: "TIMEOUT", endedAt: T("20:00:04"), actualUsd: 0 })] } },
  today: { readAt: T("20:00:03"), stale: false, value: { notJoined: [{ failureCd: "NOT_PERMITTED", cnt: 2 }, { failureCd: "NOT_AVAILABLE", cnt: 1 }], statuses: [{ test: false, status: "SUCCEEDED", failureCd: null, cnt: 3 }, { test: true, status: "SUCCEEDED", failureCd: null, cnt: 4 }, { test: false, status: "FAILED", failureCd: "TIMEOUT", cnt: 1 }, { test: false, status: "PARTIALLY_SUCCEEDED", failureCd: null, cnt: 2 }], calls: { modelCallCnt: 7, retryCnt: 1, failedCallCnt: 1, inputTokens: 900, outputTokens: 0, maxPermitWaitMs: null }, limitUsd: 1, settledUsd: 0.2, reservedUsd: 0.02, remainingUsd: 0.78 } },
};
const model = (o: object) => ({ kind: "MODEL", sn: 1, turn: 1, attempt: 1, status: "SUCCEEDED", stopCd: "TOOL_USE", failureCd: null, vendorResult: null, waitMs: 300, startedAt: T("20:00:01"), endedAt: T("20:00:03"), durationMs: 2000, inputTokens: 100, outputTokens: 20, usageVerified: true, costUsd: 0.001, ...o });
const tool = { kind: "TOOL", sn: 2, askedBySn: 1, toolCd: "orders_count", menuCd: "ORD_ORDER", status: "REJECTED", rejectionCd: "PERMISSION", failureCd: null, resultCnt: null, truncated: false, startedAt: T("20:00:03"), endedAt: "2026-12-24T20:00:03.040000", durationMs: 40 };
const used = { modelCallCnt: 1, toolCallCnt: 1, inputTokens: 100, outputTokens: 20, costUsd: 0.001 };
const node = (o: object) => ({ ...run({ status: "SUCCEEDED", endedAt: T("20:00:06"), actualUsd: 0.003 }), queueMs: 1000, durationMs: 5000, calls: [model({}), tool], times: { permitWaitMs: 300, modelMs: 1700, toolMs: 40, openCallCnt: 0 }, usage: used, ...o });
const tree = { readAt: T("20:00:09"), stale: false, value: { run: node({}), children: [node({ runNo: "BBBBBBBB-2", parentRunNo: "AAAAAAAA-1", childSn: 1, agentCd: "SALES_ANALYST", usage: { ...used, toolCallCnt: 0, costUsd: 0.002 }, calls: [model({ usageVerified: false, costUsd: 0.002 })] }), node({ runNo: "DDDDDDDD-4", parentRunNo: "AAAAAAAA-1", childSn: 2, agentCd: "DAILY_CHECK_EXPLAINER", status: "FAILED", failureCd: "NOT_PERMITTED", startedAt: null, queueMs: null, durationMs: null, calls: [], usage: { modelCallCnt: 0, toolCallCnt: 0, inputTokens: 0, outputTokens: 0, costUsd: 0 } })], total: { modelCallCnt: 2, toolCallCnt: 1, inputTokens: 200, outputTokens: 40, costUsd: 0.003 } } };
const api = (o = {}) => ({ requests: 0, clientErrors: 0, serverErrors: 0, p50: null, p95: null, p99: null, ...o });
const point = (i: number, busy: boolean) => ({ at: T(`20:${String(Math.floor(i / 60)).padStart(2, "0")}:${String(i % 60).padStart(2, "0")}`), seconds: 5, processCpuPct: 3.2, systemCpuPct: null, heapUsedMb: 300, gcCount: 0, gcMs: 0, threads: 50, dbActive: 0, dbIdle: 10, dbWaiting: 0, ai: { dbAccesses: 0 },
  api: { CUSTOMER: busy ? api({ requests: 50, p50: 12, p95: 90, p99: 1200 }) : api(), ADMIN: api(), WEBHOOK: api(), AI: api(), OPS: api() } });
const total = { requests: 10, clientErrors: 1, serverErrors: 0 };
const system = { startedAt: T("19:00:00"), respondedAt: T("20:15:09"), collecting: true, everySeconds: 5, windowSeconds: 60, now: { ...point(895, true) }, points: Array.from({ length: 180 }, (_, i) => point(i * 5, i < 60 || i >= 120)), heapMaxMb: 4096, cpuCount: 10,
  db: { max: 10, timeouts: 0, acquireAvgMs: 0.1, acquireMaxMs: 2, usageAvgMs: 3 }, sinceStart: { CUSTOMER: total, ADMIN: total, WEBHOOK: total, AI: total, OPS: total }, slowest: [{ area: "CUSTOMER", method: "GET", uri: "/api/orders/{orderNo}", requests: 4, serverErrors: 0, avgMs: 45.2, recentMaxMs: 300 }] };
const rule = (o: object) => ({ domain: "ORDER", jobCd: "ORD_DAILY_CHECK", ruleCd: "R1", status: "NORMAL", why: null, violations: 0, meaning: "주문 상세가 있음", screen: "ORDERS", todo: "개발 담당에게 전달", knownReason: null, knownEvidence: null, checkedAt: T("05:00:00"), previous: false, extent: null, ...o });
const dom = (domain: string, o: object) => ({ domain, status: "NORMAL", why: null, defectCnt: 0, unverifiedCnt: 0, notRunCnt: 0, failedCnt: 0, outdatedCnt: 0, notBuiltCnt: 0, knownExceptionCnt: 0, normalCnt: 0, rules: [], ...o });
const integrity = { readAt: T("20:00:00"), stale: false, value: {
  domains: [dom("ORDER", { status: "DEFECT", defectCnt: 1, normalCnt: 1, notBuiltCnt: 1, rules: [rule({}), rule({ ruleCd: "R2", status: "DEFECT", violations: 1000, extent: { baseAt: null, slices: null, failedSlices: null, rowsSeen: null, rowsTotal: null, notCompared: null, violationsAtLeast: true }, meaning: "금액이 맞음" }), rule({ ruleCd: "ORDER_AMT_SUM", jobCd: null, status: "UNVERIFIED", why: "NOT_BUILT", violations: null, screen: null, todo: null, checkedAt: null, meaning: "주문 금액 = 상품 합계" })] }),
    dom("PAYMENT", { status: "UNVERIFIED", unverifiedCnt: 4, notRunCnt: 1, failedCnt: 2, outdatedCnt: 1, rules: [rule({ domain: "PAYMENT", ruleCd: "P4", status: "UNVERIFIED", why: "INCOMPLETE", meaning: "나눠 읽는 규칙", extent: { baseAt: T("04:00:00"), slices: 4, failedSlices: "1~100", rowsSeen: 1900, rowsTotal: 2000, notCompared: 3, violationsAtLeast: false } }), rule({ domain: "PAYMENT", ruleCd: "P3", status: "UNVERIFIED", why: "OUTDATED", checkedAt: "2026-12-22T05:00:00", meaning: "옛 통과" }), rule({ domain: "PAYMENT", ruleCd: "P2", status: "UNVERIFIED", why: "RULE_NOT_RUN", violations: null, checkedAt: null, meaning: "새로 만든 규칙" }), rule({ domain: "PAYMENT", ruleCd: "P1", status: "UNVERIFIED", why: "RUN_FAILED", violations: 0, previous: true, meaning: "취소 합계" })] }), dom("STOCK", { status: "DEFECT", openExceptionCnt: 3, reconUnverifiedCnt: 2 }), dom("AI", { status: "UNVERIFIED", why: "NO_RULE" })],
  jobs: [{ jobCd: "ORD_DAILY_CHECK", jobNm: "주문 매일 검증", schedule: "매일 05:00", stopped: false, running: false, lastRunId: 77, lastStatus: "SUCCEEDED", lastStartedAt: T("05:00:00"), lastEndedAt: T("05:00:10"), lastSuccessAt: T("05:00:10"), outdated: false }, { jobCd: "PAY_DAILY_CHECK", jobNm: "결제 매일 검증", schedule: "매일 05:20", stopped: true, running: false, lastRunId: null, lastStatus: null, lastStartedAt: null, lastEndedAt: null, lastSuccessAt: null, outdated: false }],
  stockExceptions: [{ typeCd: "FIELD_DISCOVERY", statusCd: "CHECKING", cnt: 3 }], recons: [{ typeCd: "INTERNAL_RECONCILIATION_COMMITMENT", why: null, targetCd: "STOCK", baseDt: "2026-12-23", status: "COMPLETED", endedAt: T("01:00:00"), comparedCnt: 10, skippedCnt: 0, differenceCnt: 0, newExceptionCnt: 0 }, { typeCd: "INTERNAL_RECONCILIATION_INBOUND_PLAN", why: "RUN_FAILED", targetCd: "INBOUND_PLAN", baseDt: "2026-12-23", status: "FAILED", endedAt: T("01:00:00"), comparedCnt: null, skippedCnt: null, differenceCnt: null, newExceptionCnt: null }, { typeCd: "INTERNAL_RECONCILIATION_TRANSFER", why: "NEVER_RUN" }], planned: [{ phase: 2, ruleCd: "POINT_BALANCE", meaning: "적립금 잔액 = 원장 합계", designStatus: "답 대기" }] } };

const GB = 1e9;
const sz = (name: string | null, domain: string | null, dataBytes: number, indexBytes: number, estimatedRows: number, tableCnt: number | null = null) => ({ name, domain, tableCnt, dataBytes, indexBytes, totalBytes: dataBytes + indexBytes, freeBytes: 4e6, estimatedRows });
const many = Array.from({ length: 21 }, (_, i) => sz(`MBR_T${i}`, "MEMBER", 1000 + i, 0, 1));
const day = (date: string, order: number, daily = true) => ({ date, daily, totalBytes: order + 5e6, domains: { ORDER: order, AI: 5e6 }, disks: date > "2026-12-22" ? { INTERNAL: 78 * GB + order, HOME_C: 219 * GB } : null });
const copy = (name: string, o: object) => ({ name, db: "shop-mysql", place: "db_archive", kind: "DUMP", copiedAt: "2026-12-20T01:00:00", bytes: 3e6, checksumSaved: true, restoreResult: "PASSED", restoreTestedAt: "2026-12-20T02:00:00", ledgerMismatchRows: 0, ...o });
const storage = {
  respondedAt: T("20:00:10"), enabled: true,
  database: { readAt: T("20:00:00"), failedAt: null, outdated: false, everyMinutes: 60, statsCacheHours: 24, total: sz(null, null, 15e6, 5e6, 900, 23), domains: [sz(null, "ORDER", 14e6, 5e6, 800, 2), sz(null, "MEMBER", 21e3, 0, 21, 21)], tables: [sz("ORD_ORDER", "ORDER", 4e6, 5e6, 700), sz("ORD_ORDER_ITEM", "ORDER", 10e6, 0, 100), ...many] },
  outside: { state: "OK", collectedAt: T("19:30:00"), disks: [{ code: "INTERNAL", available: true, totalBytes: 100 * GB, freeBytes: 19 * GB }, { code: "EXTERNAL", available: true, totalBytes: 1000 * GB, freeBytes: 423 * GB }], docker: [{ type: "VOLUMES", count: 25, bytes: 40.8 * GB, reclaimableBytes: 2.8 * GB }],
    files: [{ db: "shop-mysql", available: true, tables: 55e6, binlog: 14e6, redo: 104e6, undo: 33e6, temp: 13e6, system: 73e6 }, { db: "shop-scale", available: false, tables: null, binlog: null, redo: null, undo: null, temp: null, system: null }],
    places: [{ name: "db_archive", available: true, unfinishedCnt: 0 }, { name: "시연DB", available: false, unfinishedCnt: 0 }], copies: [copy("shop-mysql_1220", {}), copy("shop-mysql_1224", { copiedAt: "2026-12-24T01:00:00", restoreResult: "NOT_VERIFIED", restoreTestedAt: null, ledgerMismatchRows: null })],
    health: [{ kind: "DISK", name: "INTERNAL", lastOkAt: T("19:30:00"), failedSince: null }, { kind: "PLACE", name: "시연DB", lastOkAt: "2026-12-23T08:05:00", failedSince: "2026-12-23T09:05:00" }, { kind: "FILES", name: "shop-scale", lastOkAt: null, failedSince: T("10:05:00") }],
    virtualDisks: [{ code: "DOCKER", disk: "INTERNAL", available: true, fileBytes: null, usedBytes: 60.9 * GB }], connection: null, sessions: { measuredAt: T("16:05:00"), items: [{ session: 3, bytes: 0.4 * GB }, { session: 13, bytes: 2.5 * GB }, { session: 26, bytes: null }] } },
  home: { state: "OK", collectedAt: T("19:40:00"), disks: [{ code: "HOME_C", available: true, totalBytes: 238 * GB, freeBytes: 19 * GB }, { code: "HOME_D", available: true, totalBytes: 1000 * GB, freeBytes: 848 * GB }], docker: [{ type: "BUILD_CACHE", count: 16, bytes: 2.3 * GB, reclaimableBytes: 1.3 * GB }, { type: "IMAGES", count: 5, bytes: 2.1 * GB, reclaimableBytes: 1 * GB }], files: null, places: null, copies: null, health: null,
    virtualDisks: [{ code: "DOCKER", disk: "HOME_C", available: true, fileBytes: 7.4 * GB, usedBytes: null }, { code: "WSL_UBUNTU", disk: "HOME_C", available: false, fileBytes: null, usedBytes: null }], connection: { triedAt: T("19:40:00"), ok: true, failure: null, failedSince: null, lastOkAt: T("19:40:00") }, sessions: null },
  testGates: { INTERNAL: "STOP", EXTERNAL: "NONE", HOME_C: "STOP", HOME_D: "NONE" }, growth: { INTERNAL: { baseDate: "2026-12-24", day: 3 * GB, week: null }, EXTERNAL: { baseDate: "2026-12-24", day: -1 * GB, week: 24.5 * GB } },
  expectedBackupDbs: ["shop-mysql"], limits: { warnFreePct: 20, dangerFreePct: 10, warnDays: 30, dangerDays: 7, backupDays: 7, dangerFreeBytes: { INTERNAL: 20 * 2 ** 30 }, warnFreeBytes: { HOME_C: 25 * 2 ** 30 }, testStopBytes: { INTERNAL: 20 * 2 ** 30, HOME_C: 20 * 2 ** 30 }, goalFreeBytes: { INTERNAL: 100 * GB, HOME_C: 40 * GB, HOME_D: 150 * GB } },
  alarms: [{ kind: "DISK_FREE", level: "WARN", target: "INTERNAL", value: 19 }, { kind: "DISK_FREE_BYTES", level: "DANGER", target: "INTERNAL", value: 19 * GB }, { kind: "DISK_FREE_BYTES", level: "WARN", target: "HOME_C", value: 19 * GB }, { kind: "BACKUP_PLACE_UNREADABLE", level: "UNKNOWN", target: "시연DB", value: null }, { kind: "RESTORE_NOT_VERIFIED", level: "WARN", target: "shop-mysql_1224", value: null }],
  forecasts: { INTERNAL: { guess: "NO_DATA", days: null, bytesPerDay: null, dayCnt: 2 }, EXTERNAL: { guess: "DAYS", days: 120, bytesPerDay: 3.5 * GB, dayCnt: 12 } },
  history: [day("2026-11-30", 1e6, false), day("2026-12-20", 10e6), day("2026-12-21", 12e6), day("2026-12-23", 19e6), day("2026-12-24", 18e6)],
  retention: [{ table: "ORD_ORDER", domain: "ORDER", what: "결제하지 않고 만료된 주문", periodText: "만료일부터", periodValue: "30", periodUnit: "DAY", basis: "CM-42 A", jobCd: "ORD_EXPIRED_ORDER_PURGE", job: { jobNm: "결제 만료 주문 삭제", schedule: "매일 03:45", stopped: 0, lastRunId: 9, lastStatus: "SUCCEEDED", lastEndedAt: T("03:45:10"), targetCnt: 4, successCnt: 4, failureCnt: 0 } },
    { table: "INV_STOCK_LEDGER", domain: "STOCK", what: "재고 수불 원장", periodText: "1차에는 지우지 않음", periodValue: null, periodUnit: null, basis: "IC-548 A", jobCd: null, job: null }, { table: "MBR_CONSENT", domain: "MEMBER", what: "탈퇴한 회원의 동의 기록", periodText: "탈퇴부터 5년", periodValue: null, periodUnit: null, basis: "C-305 C", jobCd: "MBR_PII_PURGE", job: { jobNm: "회원 개인정보 파기", schedule: "매일 03:30", stopped: 1 } }],
};

const res = (block: string, o: object = {}) => ({ block, result: "PASS", passed: true, accelerated: false, commit: "3873aa7b", at: "2026-12-25 08:42", env: "격리 DB, 맥북 한 대", model: "테스트 모델", runs: 3, values: {}, recordedCnt: 1, failedCnt: 0, ...o });
const tests = { enabled: true, unreadableLineCnt: 0, items: [res("DUPLICATE", { values: { together: 20, orders: 1, payments: 1 }, recordedCnt: 3, failedCnt: 1 }), res("MODEL_ERRORS", { result: "FAIL", values: { calls429: 2, calls529: 2, calls500: 1, callsCut: 1 } }), res("RESTART_TOOL", { values: { kills: 1, closedWithinMin: 5.43, modelCalledAgain: 0 } }), res("RESTART", { accelerated: true, values: { kills: 3 } }), res("RACE", { result: "UNDECIDED" }), res("CANCEL_POOL", { result: "FAIL" })] };
const PATHS: [string, string, unknown][] = [["ai", "**/api/admin/ops/ai", ai], ["ai/AAAAAAAA-1", "**/api/admin/ops/ai/runs/*", tree], ["system", "**/api/admin/ops/system?*", system], ["integrity", "**/api/admin/ops/integrity", integrity], ["storage", "**/api/admin/ops/storage", storage], ["tests", "**/api/admin/ops/test-results", tests]];
async function open(page: Page, path: string, over: Record<string, unknown> = {}, expandTables = true) {
  await adminSession(page, PERMS, [], 200, true);
  for (const [k, url, body] of PATHS) await page.route(url, (r) => json(r, over[k] ?? body));
  await page.goto(`${ADMIN}/ops-center/${path}`);
  const selected = (over[path] ?? PATHS.find(([k]) => k === path)?.[2]) as { enabled?: boolean; value?: unknown } | undefined;
  if (expandTables && ["system", "integrity", "storage", "tests"].includes(path) && selected?.enabled !== false) {
    // 세부 값 시험은 사용자가 표를 편 뒤의 상태에서 확인한다.
    const summaries = page.locator("main summary").filter({ hasText: /^표로 보기$/ });
    await expect(summaries.first()).toBeVisible();
    await summaries.evaluateAll(nodes => nodes.forEach(n => n.parentElement?.setAttribute("open", "")));
  }
}

test("AI: 자식은 부모 바로 아래, 물은 때와 읽은 때가 따로, 없는 값은 0이 아니다", async ({ page }) => {
  await open(page, "ai");
  await expect(page.getByText("서버 응답 20:00:10")).toBeVisible();
  await expect(page.getByText("실행 목록 20:00:08 기준 · 오늘 합계 20:00:03 기준")).toBeVisible();
  const rows = page.locator("section", { has: page.getByRole("heading", { name: "현재 진행 중인 실행" }) }).locator("tbody tr");
  await expect(rows.nth(0)).toContainText("AAAAAAAA");
  await expect(rows.nth(1)).toContainText("하위 실행 1 · 상위 AAAAAAAA");
  await expect(rows.nth(1)).toContainText("상위 실행에 포함");
  await expect(rows.nth(2)).toContainText("대기");
  const today = page.getByRole("region", { name: "오늘의 실행 결과" }), used = page.getByRole("region", { name: "오늘의 사용량" });
  await expect(used.locator("dl > div").filter({ hasText: "출력 토큰" })).toContainText("0");
  await expect(used.locator("dl > div").filter({ hasText: "최대 호출 대기 시간" })).toContainText("호출 없음");
  await expect(page.getByRole("row", { name: /CCCCCCCC/ })).toContainText("시간 초과");
  await expect(today.locator("dl > div").filter({ hasText: "부분 성공" })).toContainText("2");
  await expect(today).toContainText(/회의에 참여하지 않은 에이전트 3건.*권한 없음 2, 쓸 수 있는 설정 없음 1/);
  await expect(today.locator("dl > div").first()).toContainText("3");
  await expect(page.getByText("가상 고객 시험 4명은")).toBeVisible();
});

test("AI: 읽지 못하면 0건이 아니라 읽을 수 없다고, 끊기면 옛 값과 함께 알린다", async ({ page }) => {
  let down = false, gets = 0;
  await adminSession(page, PERMS, [], 200, true);
  await page.route("**/api/admin/ops/ai", (r) => (gets++, down ? r.abort() : json(r, { ...ai, runs: { value: null, readAt: null, stale: true } })));
  await page.goto(`${ADMIN}/ops-center/ai`);
  await expect(page.getByText("지금 읽을 수 없습니다. 0건이라는 뜻이 아닙니다.").first()).toBeVisible();
  await expect(page.getByText("현재 진행 중인 실행이 없습니다.")).toHaveCount(0);
  await expect(page.getByRole("list", { name: "현재 처리 현황 (이 서버)" })).toContainText("불러오지 못함");
  down = true;
  await expect(page.getByText("연결이 끊겨 마지막으로 수신한 값을 표시하고 있습니다.")).toBeVisible();
  await expect(page.getByRole("region", { name: "오늘의 비용" })).toContainText("$0.2000");
  await page.getByRole("button", { name: "일시 정지" }).click();
  await page.waitForTimeout(300);
  const n = gets;
  await page.waitForTimeout(2600);
  expect(gets).toBe(n);
});

/** AI 관제의 조회는 DB의 줄을 그대로 보내서 값이 비면 null을 보내지 않고 그 칸을 뺀다 */
const bare = (x: unknown) => JSON.parse(JSON.stringify(x, (_, v) => (v === null ? undefined : v))) as Record<string, unknown>;

test("비어 있는 칸이 답에서 빠져도 undefined나 NaN이 나오지 않는다", async ({ page }) => {
  const v = bare(tree), run = (v.value as { run: { calls: Record<string, unknown>[] } }).run;
  run.calls = run.calls.map((c) => { const { askedBySn: _, durationMs: __, endedAt: ___, ...rest } = c; return rest; });
  for (const [path, , body] of PATHS.filter(([p]) => p.startsWith("ai"))) {
    await open(page, path, { [path]: path.startsWith("ai/") ? v : bare(body) });
    await expect(page.locator("main").getByRole("heading").first()).toBeVisible();
    await page.waitForTimeout(400);
    await expect(page.locator("main"), path).not.toContainText(/undefined|NaN/);
    await page.unrouteAll();
  }
});

test("실행 한 건: 시간 넷이 따로, 합계는 한 번씩, 부모와 자식이 나뉜다", async ({ page }) => {
  let gets = 0;
  page.on("request", (r) => r.url().includes("/ops/ai/runs/") && gets++);
  await open(page, "ai/AAAAAAAA-1");
  const time = page.getByRole("list", { name: "시간", exact: true });
  for (const [k, v] of [["전체 실행 시간", "5.0초"], ["모델 호출 시간", "1.7초"], ["도구 호출 시간", "40ms"], ["호출 대기 시간", "300ms"]]) await expect(time.getByRole("listitem").filter({ hasText: k })).toContainText(v);
  const cost = page.getByRole("list", { name: "사용량" });
  await expect(cost).toContainText("$0.0030");
  await expect(cost).toContainText("추정 금액 포함");
  await expect(page.getByText("상위 실행만: 모델 1번, $0.0010")).toBeVisible();
  await expect(page.locator("summary").filter({ hasText: "하위 실행 2" })).toContainText("참여하지 않음 (권한 없음)");
  await expect(page.locator("main")).not.toContainText("NOT_PERMITTED");
  await expect(page.getByRole("row", { name: /orders_count/ })).toContainText("거절: 권한 없음");
  await expect(page.locator("summary"), "부모, 호출한 자식, 참여하지 못한 자식").toHaveCount(3);
  await page.locator("summary").nth(1).click();
  await expect(page.locator("details").nth(1).getByRole("table")).toContainText("추정");
  await page.waitForTimeout(2600);
  expect(gets, "끝난 실행은 처음 한 번만 물음").toBe(1);
});

test("이어 물은 회차: 차례와 지금 보는 실행이 보이고, 하나뿐이거나 옛 서버면 구역이 없다", async ({ page }) => {
  await open(page, "ai/AAAAAAAA-1");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect(page.getByRole("heading", { name: "후속 질문 회차" })).toHaveCount(0);
  const v = (tree as { value: { run: { runNo: string } } }).value, turn = (runNo: string, childCnt: number, durationMs: number | null) => ({ runNo, status: durationMs === null ? "RUNNING" : "SUCCEEDED", acceptedAt: "2026-12-24T10:00:00", durationMs, childCnt, fake: true });
  await page.route("**/api/admin/ops/ai/runs/*", (r) => json(r, { ...(tree as object), value: { ...v, turns: [turn("FIRST-1", 4, 8200), turn(v.run.runNo, 2, null)] } }));
  await page.reload();
  const l = page.getByRole("region", { name: "후속 질문 회차" });
  await expect(l.getByRole("listitem").nth(0)).toContainText(/1회차.*하위 실행 4개/);
  await expect(l.getByRole("link", { name: "실행 보기" })).toHaveAttribute("href", "/ops-center/ai/FIRST-1");
  await expect(l.getByRole("listitem").nth(1)).toContainText(/2회차.*진행 중.*현재 실행/);
});

test("없는 실행 번호는 404 쪽", async ({ page }) => {
  await adminSession(page, PERMS, [], 200, true);
  await page.route("**/api/admin/ops/ai/runs/*", (r) => json(r, { code: "AI_NOT_FOUND" }, 404));
  await page.goto(`${ADMIN}/ops-center/ai/none`);
  await expect(page.getByRole("heading", { name: "없는 AI 실행입니다" })).toBeVisible();
});

test("시스템: 0, 잴 수 없음, 요청 없음이 모두 다르게 보이고, 빈 때는 선이 끊긴다", async ({ page }) => {
  await open(page, "system");
  const now = page.getByRole("list", { name: "서버 상태" });
  await expect(now.getByRole("listitem").filter({ hasText: "컴퓨터 전체 CPU" })).toContainText("잴 수 없음");
  await expect(now.getByRole("listitem").filter({ hasText: "쓰는 DB 연결" }).locator("b")).toHaveText("0개");
  await expect(page.getByText("서버가 값을 잰 때 20:14:55 (서버는 5초마다 잼)")).toBeVisible();
  await expect(page.getByText("서버 응답 20:15:09")).toBeVisible();
  const area = page.getByRole("group", { name: "업무와 AI" });
  await expect(area.getByRole("row", { name: /^고객 10/ })).toContainText("90ms");
  await expect(area.getByRole("row", { name: /^결제 웹훅 0/ })).toContainText("요청 없음");
  const chart = page.getByRole("img", { name: /응답 시간 p95/ });
  await expect(chart.locator("polyline")).toHaveCount(2);
  await chart.focus();
  await page.keyboard.press("Home");
  await expect(page.locator("figure", { has: chart })).toContainText("90");
  for (let i = 0; i < 12; i++) await page.keyboard.press("ArrowRight");
  await expect(page.locator("figure", { has: chart })).not.toContainText("고객90");
});

test("시스템: 재는 일이 멈추면 옛 값이라고 크게 알린다", async ({ page }) => {
  await open(page, "system", { system: { ...system, collecting: false } });
  await expect(page.getByRole("alert")).toContainText("20:14:55에 잰 옛 값");
});

test("무결성: 통과, 미검증, 미구현, 2~4차를 따로 세고 걸러 본다", async ({ page }) => {
  await open(page, "integrity");
  await expect(page.getByRole("note").first()).toContainText("정해 둔 규칙 6개 가운데 1개 통과");
  await expect(page.getByRole("note").first()).toContainText("위반 1 · 정상 예외 0 · 실패 2 · 오래된 결과 1 · 아직 돌지 않음 1");
  await expect(page.getByRole("note").first()).toContainText("만들지 않은 후보 규칙이 1개");
  await expect(page.getByRole("button", { name: /^재고/ })).toContainText("확인 중인 재고 예외 3건");
  const f = page.getByRole("group", { name: "상태로 거르기" });
  const row = (name: RegExp) => page.getByRole("group", { name: "규칙 목록" }).getByRole("row", { name });
  const only = async (button: string, yes: RegExp, texts: string[], no: RegExp) => {
    await f.getByRole("button", { name: button }).click();
    for (const t of texts) await expect(row(yes)).toContainText(t);
    await expect(row(no)).toHaveCount(0);
  };
  await only("아직 만들지 않음", /ORDER_AMT_SUM/, ["아직 만들지 않음"], /취소 합계/);
  await only("실패", /취소 합계/, ["실패", "마지막 실행이 실패함", "마지막 성공 때", "15시간 지남"], /옛 통과/);
  for (const t of ["일부를 읽지 못함", "본 데까지", "2,000행 가운데 1,900행을 봄", "읽지 못한 구간 1~100", "대조하지 못함 3건"]) await expect(row(/나눠 읽는/)).toContainText(t);
  await only("오래된 결과", /옛 통과/, ["오래된 결과", "기대한 간격을 넘김", "2일 지남"], /주문 상세가/);
  await only("아직 돌지 않음", /새로 만든 규칙/, ["마지막 실행에 이 규칙이 없음"], /취소 합계/);
  await only("통과", /주문 상세가/, ["✓"], /옛 통과/);
  await only("위반", /금액이 맞음/, ["1,000건 이상", "개발 담당에게 전달"], /주문 상세가/);
  await f.getByRole("button", { name: "전부" }).click();
  await page.getByRole("button", { name: /^AI 기록/ }).click();
  await expect(page.getByText("정상이라는 뜻이 아닙니다.")).toBeVisible();
  const recon = page.getByRole("group", { name: "마지막 재고 대사" });
  await expect(recon.getByRole("row", { name: /입고 예정/ })).toContainText("마지막 실행이 실패함");
  await expect(recon.getByRole("row", { name: /창고 이동/ })).toContainText("최근 31일에 돌지 않음");
  await expect(page.getByRole("button", { name: /^재고/ })).toContainText("끝나지 않은 재고 대사 2개");
  await expect(page.getByText("POINT_BALANCE")).toBeHidden();
  await page.getByText("1개 펼치기").click();
  await expect(page.getByText("POINT_BALANCE")).toBeVisible();
  await expect(page.getByRole("link", { name: /실행 상세에서/ })).toHaveAttribute("href", "/batches/runs/77");
});

test("저장 공간: 디스크는 가장 심한 단계와 걸린 기준을 모두, 외장의 절대 기준은 없음, 지우는 단추는 없다", async ({ page }) => {
  await open(page, "storage");
  const alarms = page.getByRole("list", { name: "알릴 것" }).getByRole("listitem");
  await expect(alarms).toHaveCount(4);
  await expect(alarms.first()).toContainText(/위험.*내장 디스크: 남은 비율 19% \(주의 기준 20% 이하\), 남은 양 17\.7GiB\(19\.0GB\) \(절대 기준 20GiB\(21\.5GB\) 이하\)/);
  await expect(alarms.nth(1)).toContainText(/주의.*홈서버 C드라이브: 남은 양 17\.7GiB\(19\.0GB\) \(절대 기준 25GiB/);
  await expect(alarms.nth(2)).toContainText(/주의.*shop-mysql_1224 복사본은 복원해 본 적이 없습니다/);
  await expect(alarms.nth(3)).toContainText("시연DB 폴더를 확인할 수 없습니다. 백업이 없다는 뜻이 아닙니다");
  const disks = page.getByRole("list", { name: "맥북 디스크" }).getByRole("listitem");
  await expect(disks.nth(0)).toContainText("81.0GB 씀 / 100.0GB · 남은 것 19.0GB (19%)");
  await expect(disks.nth(0)).toContainText("자료 부족 (하루 기록 2일치");
  await expect(disks.nth(1)).toContainText("기준 안");
  await expect(disks.nth(1)).toContainText("기준 없음 (비율만 봄)");
  await expect(disks.nth(1)).toContainText("약 120일 (하루 3.5GB씩");
  await expect(page.getByRole("img", { name: /^내장 디스크 사용률 81\.0%/ })).toBeVisible();
  await expect(page.locator("main").getByRole("button", { name: /삭제|지우기|정리|비우기|최적화/ })).toHaveCount(0);
});

test("저장 공간: 표를 도메인과 정렬로 보고, 행 수는 어림이라고 적고, 빠진 날은 0이 아니라 기록 없음", async ({ page }) => {
  await open(page, "storage");
  const rows = page.getByRole("group", { name: "표별 크기" }).locator("tbody tr");
  await expect(rows).toHaveCount(20);
  await page.getByRole("button", { name: "나머지 3개 펼치기" }).click();
  await expect(rows).toHaveCount(23);
  await page.getByRole("group", { name: "도메인별 크기" }).getByRole("button", { name: "주문" }).click();
  await expect(page).toHaveURL(/domain=ORDER/);
  await expect(rows).toHaveCount(2);
  await expect(rows.first()).toContainText("ORD_ORDER_ITEM");
  await page.getByRole("group", { name: "정렬" }).getByRole("button", { name: "예상 행 수" }).click();
  await expect(rows.first()).toContainText("약 700");
  await expect(page.getByText("센 값이 아니고 크게 다를 수 있습니다")).toBeVisible();
  const files = page.getByRole("group", { name: "파일 크기" });
  await expect(files.getByRole("row", { name: /shop-mysql/ })).toContainText("292.0MB");
  await expect(files.getByRole("row", { name: /shop-scale/ })).toContainText("확인할 수 없음");
  const day = page.getByRole("group", { name: "하루마다 크기" });
  await expect(day.getByRole("row", { name: /2026-12-22/ })).toContainText("기록 없음");
  await expect(day.getByRole("row", { name: /2026-12-23/ })).toContainText("전날 기록 없음");
  await expect(day.getByRole("row", { name: /2026-12-24/ })).toContainText("−1.0MB");
  await expect(day.getByRole("row", { name: /2026-12-21/ })).toContainText("주문 +2.0MB");
  await expect(page.getByRole("group", { name: "달마다 크기" }).getByRole("row", { name: /2026-12-24/ })).toContainText("+17.0MB");
  const keep = page.getByRole("group", { name: "보관 기간과 파기" });
  await expect(keep.getByRole("row", { name: /만료된 주문/ })).toContainText("만료일부터 30일");
  await expect(keep.getByRole("row", { name: /재고 수불 원장/ })).toContainText("지우는 작업 없음");
  await expect(keep.getByRole("row", { name: /동의 기록/ })).toContainText(/사용 중지.*한 번도 돌지 않음/);
  await expect(page.getByRole("group", { name: "백업" }).getByRole("row", { name: /shop-mysql_1224/ })).toContainText(/○ 해 보지 않음.*재지 않음/);
});

test("저장 공간: 수집마다 마지막으로 성공한 때와, 재지 못한 것이 무엇이고 언제부터인지", async ({ page }) => {
  await open(page, "storage", { storage: { ...storage, database: { ...storage.database, failedAt: T("20:00:05") } } });
  const t = page.getByRole("group", { name: "수집 상태" });
  await expect(t.getByRole("row", { name: /DB의 표 크기/ })).toContainText(/✕ 실패.*12-24 20:00.*마지막 실패 12-24 20:00/);
  const out = t.getByRole("row", { name: /바깥 수집기/ });
  await expect(out).toContainText(/▲ 일부만.*12-24 19:30/);
  await expect(out).toContainText("백업 폴더 시연DB: 12-23 09:05부터. 마지막으로 잰 때 12-23 08:05");
  await expect(out).toContainText("shop-scale DB 파일: 12-24 10:05부터. 한 번도 재지 못함");
  await expect(out).not.toContainText("내장 디스크");
});

test("저장 공간: 꺼짐, 수집 멈춤, 깨짐을 정상으로 보이지 않는다", async ({ page }) => {
  const off = { ...storage, enabled: false, database: { ...storage.database, readAt: null, total: undefined, domains: undefined, tables: undefined }, outside: { state: "OFF", collectedAt: null, disks: null, docker: null, files: null, places: null, copies: null, health: null, virtualDisks: null, connection: null, sessions: null }, home: { ...storage.home, state: "OFF", collectedAt: null, disks: null, docker: null, virtualDisks: null, connection: null }, testGates: {}, growth: null, alarms: [], forecasts: {}, history: null, expectedBackupDbs: [] };
  await open(page, "storage", { storage: off });
  for (const t of ["저장 용량 읽기가 꺼져 있습니다.", "디스크와 백업을 판정하지 않았습니다. 정상이라는 뜻이 아닙니다.", "맥북의 디스크, Docker, 파일 크기, 백업을 재지 않고 있습니다.", "백업이 없다는 뜻이 아닙니다.", "있어야 할 DB의 목록을 정하지 않았습니다."]) await expect(page.getByText(t)).toBeVisible();
  await expect(page.getByText("지금 알릴 것이 없습니다.")).toHaveCount(0);
  await open(page, "storage", { storage: { ...storage, outside: { ...storage.outside, state: "OUTDATED", collectedAt: T("10:00:00"), disks: null, docker: null, files: null, places: null, copies: null, virtualDisks: null }, alarms: [{ kind: "COLLECT_STOPPED", level: "UNKNOWN", target: null, value: 0 }], forecasts: {} } });
  await expect(page.getByText("맥북의 바깥 수집이 멈췄습니다.")).toContainText("12-24 10:00");
  await expect(page.getByRole("list", { name: "맥북 디스크" })).toHaveCount(0);   // 오래된 값은 그리지 않는다
  await expect(page.getByRole("list", { name: "홈서버 디스크" }).getByRole("listitem")).toHaveCount(2);   // 맥북이 멈춰도 홈서버는 보인다
  await open(page, "storage", { storage: { ...storage, outside: { ...off.outside, state: "BROKEN" }, alarms: [{ kind: "COLLECT_STOPPED", level: "UNKNOWN", target: null, value: null }], forecasts: {} } });
  await expect(page.getByText("맥북에서 잰 값을 읽을 수 없습니다 (파일이 깨졌거나 모르는 모양)")).toBeVisible();
});

test("저장 공간: 홈서버와 맥북을 나눠 보이고, 신규 시험 제한과 증가량, 가상 디스크, 세션 폴더를 보인다", async ({ page }) => {
  await open(page, "storage");
  await expect(page.getByText("신규 시험 제한:")).toContainText("내장 디스크 (남은 양 20GiB(21.5GB) 아래), 홈서버 C드라이브");
  const mac = page.getByRole("list", { name: "맥북 디스크" }).getByRole("listitem"), home = page.getByRole("list", { name: "홈서버 디스크" }).getByRole("listitem");
  await expect(mac.nth(0)).toContainText("목표: 남은 양 100.0GB까지 81.0GB 모자람");
  await expect(mac.nth(0)).toContainText("24시간 +3.0GB · 7일 기록 없음");   // 견줄 날이 없으면 0이 아니다
  await expect(mac.nth(1)).toContainText("24시간 −1.0GB · 7일 +24.5GB");
  await expect(home.nth(0)).toContainText("신규 시험: ⛔ 제한");
  await expect(home.nth(1)).toContainText("목표: 남은 양 150.0GB를 채움");
  await expect(home.nth(1)).toContainText("신규 시험: 기준 없음");
  const docker = page.getByRole("group", { name: "Docker" }).locator("tbody tr");
  await expect(docker).toHaveCount(3);
  await expect(docker.nth(1)).toContainText(/홈서버이미지5약 2\.1GB/);
  const v = page.getByRole("group", { name: "가상 디스크" });
  await expect(v.getByRole("row", { name: /맥북 Docker/ })).toContainText("60.9GB안에서 쓴 양");
  await expect(v.getByRole("row", { name: /홈서버 Docker/ })).toContainText("7.4GB파일의 크기");
  await expect(v.getByRole("row", { name: /WSL Ubuntu/ })).toContainText("모름");
  const s = page.getByRole("group", { name: "세션 작업 폴더" });
  await expect(s.getByRole("row", { name: /13번/ })).toContainText("2.5GB2.0GB▲ 기준을 넘음");
  await expect(s.getByRole("row", { name: /^3번/ })).toContainText("✓ 기준 안");
  await expect(s.getByRole("row", { name: /26번/ })).toContainText("○ 재지 못함");
  await expect(page.getByRole("group", { name: "하루마다 디스크 쓴 양" }).getByRole("row", { name: /2026-12-24/ })).toContainText("219.0GB");
  await expect(page.getByText("홈서버의 중앙 저장소는 아직 재지 않습니다.")).toBeVisible();
});

test("저장 공간: 홈서버가 끊기면 앞의 값을 지금 값처럼 보이지 않고, 맥북은 그대로 보인다", async ({ page }) => {
  const home = { ...storage.home, state: "DISCONNECTED", collectedAt: T("13:07:00"), disks: null, docker: null, virtualDisks: null, connection: { triedAt: T("19:40:00"), ok: false, failure: "UNREACHABLE", failedSince: T("14:07:00"), lastOkAt: T("13:07:00") } };
  await open(page, "storage", { storage: { ...storage, home, testGates: { ...storage.testGates, HOME_C: "UNKNOWN", HOME_D: "UNKNOWN" }, alarms: storage.alarms.filter((a) => a.target !== "HOME_C") } });
  await expect(page.getByText("홈서버 연결 끊김")).toContainText("(12-24 14:07부터): 닿지 않음. 지금 값을 모릅니다. 마지막으로 잰 때 12-24 13:07.");
  await expect(page.getByRole("list", { name: "홈서버 디스크" })).toHaveCount(0);
  await expect(page.getByRole("list", { name: "맥북 디스크" }).getByRole("listitem")).toHaveCount(2);
  await expect(page.getByRole("group", { name: "수집 상태" }).getByRole("row", { name: /홈서버/ })).toContainText(/✕ 연결 끊김.*12-24 13:07.*닿지 않음/);
  await expect(page.getByRole("group", { name: "Docker" }).getByRole("row", { name: /홈서버/ })).toContainText("모름");
});

test("장애 시험: 지금 상태가 아니라고 맨 위에 적고, 두 시험이 다 있어야 통과, 앞당긴 시험은 판정에 쓰지 않고, 앞의 실패를 숨기지 않는다", async ({ page }) => {
  await open(page, "tests");
  await expect(page.getByRole("note").first()).toContainText("지금 서버의 상태가 아닙니다");
  const t = page.getByRole("group", { name: "장애 시험" });
  const line = (n: string) => t.getByRole("row", { name: new RegExp(`^${n}`) });
  await expect(line("F7")).toContainText(/통과.*함께 보낸 요청 20, 주문 1, 결제 1, AI 실행 -.*기록 3번 가운데 1번 실패.*3873aa7b.*격리 DB, 맥북 한 대/);
  await expect(line("F2, F3")).toContainText(/실패.*끊김 1/);
  await expect(line("F6"), "RESTART는 앞당긴 기록뿐").toContainText("미검증");
  await expect(line("F8")).toContainText("판정 불가");
  await expect(line("F1")).toContainText("미검증");
  await expect(page.getByRole("group", { name: "그 밖의 시험" }).getByRole("row", { name: /CANCEL_POOL/ })).toContainText("실패");
  await expect(page.getByRole("list", { name: "장애 시험 판정 구성" })).toContainText(/통과 1.*실패 1.*판정 불가 1.*미검증 5/);
  await expect(page.locator("main").getByRole("button")).toHaveCount(0);
  await open(page, "tests", { tests: { enabled: false, items: [], unreadableLineCnt: 0 } });
  await expect(page.getByText("시험 기록을 읽지 않게 되어 있습니다.")).toBeVisible();
  await expect(page.getByRole("group", { name: "장애 시험" })).toHaveCount(0);
  await open(page, "tests", { tests: { ...tests, unreadableLineCnt: 2 } });
  await expect(page.getByRole("alert")).toContainText("2줄");
});

test("권한: 최고 관리자 역할이 아니면 AI와 배치 조회 권한이 있어도 메뉴도 쪽도 없고, 서버가 거절하면 다시 묻지 않는다", async ({ page }) => {
  await adminSession(page, PERMS, []);
  let asked = 0;
  await page.route("**/api/admin/ops/**", (r) => (asked++, json(r, { code: "ADMIN_PERMISSION_DENIED" }, 403)));
  for (const path of ["ai", "ai/AAAAAAAA-1", "system", "integrity", "storage", "tests"]) {
    await page.goto(`${ADMIN}/ops-center/${path}`);
    await expect(page.getByRole("heading", { level: 1 })).toContainText("권한");
  }
  expect(asked, "묻지도 않음").toBe(0);
  await expect(page.getByRole("link", { name: "관제센터", includeHidden: true })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "배치 이력·수동 실행", includeHidden: true }), "배치 화면은 그대로").toHaveCount(1);
  let gets = 0;
  await adminSession(page, PERMS, [], 200, true);
  await page.route("**/api/admin/ops/integrity", (r) => (gets++, json(r, { code: "ADMIN_PERMISSION_DENIED" }, 403)));
  await page.goto(`${ADMIN}/ops-center/integrity`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("권한");
  expect(gets).toBe(1);
});

for (const [path] of PATHS) test(`접근성과 가로 넘침: ${path}`, async ({ page }) => {
  await open(page, path);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect(page.getByText("불러오는 중…")).toHaveCount(0);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  const axe = await new AxeBuilder({ page }).include("main").analyze();
  expect(axe.violations.map((v) => `${v.id}: ${v.nodes[0].html.slice(0, 200)}`)).toEqual([]);
  if (process.env.SHOT_DIR) await page.screenshot({ path: `${process.env.SHOT_DIR}/${path.replace("/", "_")}-${test.info().project.name}.png`, fullPage: true });
});

for (const path of ["system", "integrity", "storage", "tests"]) test(`관제 상세 표는 처음 접혀 있다: ${path}`, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await open(page, path, {}, false);
  const summary = page.locator("main summary").filter({ hasText: /^표로 보기$/ }).first();
  await expect(summary).toBeVisible();
  const details = summary.locator("..");
  await expect(details).not.toHaveAttribute("open", "");
  await summary.click();
  await expect(details).toHaveAttribute("open", "");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
});
