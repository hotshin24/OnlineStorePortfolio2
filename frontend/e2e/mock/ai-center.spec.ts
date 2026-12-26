import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// AI Control Center (29번). 정해 둔 응답이라 통과해도 실제 연동이 된 것이 아니다. 숫자는 모두 시험용으로 지어낸 것이다
const DIR = process.env.SHOTS;
const PERMS = ["SYS_AI:READ", "SYS_BATCH:READ", "ORD_ORDER:READ", "PRD_STYLE:READ", "PRD_PRICE_CHANGE:READ", "SYS_STAT_SALES:READ"];
const AGENTS = [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실" }, { agentCd: "PRICE_REVIEW", agentNm: "가격 심사" }];
const DATES = ["2026-12-20", "2026-12-21", "2026-12-22", "2026-12-23", "2026-12-24", "2026-12-25", "2026-12-26"];
const FAKE = [74, 96, 61, 142, 118, 176, 81], REAL = [0, 0, 0, 0, 0, 17, 24];
const zero = { runCnt: 0, succeededCnt: 0, partialCnt: 0, failedCnt: 0, canceledCnt: 0, activeCnt: 0, modelCallCnt: 0, retryCnt: 0, actualUsd: 0, estimatedUsd: 0, reservedUsd: 0 };
const days = (on: boolean) => ({ readAt: "2026-12-26T14:20:31", days: DATES.map((dt, i) => ({ dt, counting: dt === "2026-12-26", real: { ...zero, modelCallCnt: on ? REAL[i] : 0 }, fake: { ...zero, modelCallCnt: on ? FAKE[i] : 0, activeCnt: on && i === 5 ? 1 : 0, retryCnt: on ? 3 : 0 } })), total: on ? { real: { ...zero, runCnt: 14 }, fake: { ...zero, runCnt: 226 } } : { real: zero, fake: zero }, agents: [] });
const use = { modelCallCnt: 10, retryCnt: 0, inputTokens: 100, outputTokens: 10, actualUsd: 0, estimatedUsd: 0 };
const agent = (agentCd: string, runCnt: number) => ({ ...use, agentCd, runCnt, succeededCnt: runCnt, partialCnt: 0, failedCnt: 0, canceledCnt: 0 });
const usage = (on: boolean) => ({
  environmentNm: "화면 시험", budgetDt: "2026-12-26", budgets: [["TOTAL", 1, 0.0141, 0.009, 0.003], ["CUSTOMER", 0.5, 0.0082, 0.005, 0], ["ADMIN", 0.4, 0.0059, 0.004, 0.003], ["TEST", 0.3, 0, 0, 0]].map(([code, limitUsd, a, e, r]) => ({ code, limitUsd, actualUsd: on ? a : 0, estimatedUsd: on ? e : 0, reservedUsd: on ? r : 0, remainingUsd: on ? Number(limitUsd) - Number(a) - Number(e) - Number(r) : limitUsd })),
  runs: on ? { totalCnt: 240, activeCnt: 2, succeededCnt: 201, partialCnt: 17, failedCnt: 12, canceledCnt: 8 } : { totalCnt: 0, activeCnt: 0, succeededCnt: 0, partialCnt: 0, failedCnt: 0, canceledCnt: 0 },
  tokens: { input: 0, output: 0, cacheRead: 0, cacheWrite: 0 }, cost: { actualUsd: 0, estimatedUsd: 0, reservedUsd: 0 },
  models: on ? [{ ...use, vendorNm: "FAKE", modelNm: "fake-1", fake: true, actualUsd: 0.0061, estimatedUsd: 0.006 }, { ...use, vendorNm: "ANTHROPIC", modelNm: "claude-haiku", fake: false, actualUsd: 0.008, estimatedUsd: 0.003 }] : [],
  agents: on ? [agent("OPERATIONS_MEETING", 62), agent("PRICE_REVIEW", 48), agent("PRODUCT_FINDER", 41), agent("IMAGE_PRODUCT_FINDER", 27), agent("AD_LABEL_REVIEW", 22), agent("SALES_ANALYST", 17), agent("OPERATIONS_ASSISTANT", 15), agent("DAILY_CHECK_EXPLAINER", 8)] : [], failures: [],
});
const row = (runNo: string, agentCd: string, status: string, at: string, end: string, fake: boolean, calls: number, usd: number, failure: object | null = null) => ({ ...use, runNo, agentCd, budgetCd: "ADMIN", status, failure, fake, modelNm: "m", acceptedAt: `2026-12-26T${at}`, finishedAt: `2026-12-26T${end}`, modelCallCnt: calls, toolCallCnt: 1, reservedUsd: 0, actualUsd: usd });
const items = [row("R1", "OPERATIONS_MEETING", "SUCCEEDED", "14:18:00.000", "14:18:13.800", false, 10, 0.0021), row("R2", "PRICE_REVIEW", "SUCCEEDED", "14:11:00.000", "14:11:03.100", true, 2, 0.0004), row("R3", "PRODUCT_FINDER", "PARTIALLY_SUCCEEDED", "14:02:00.000", "14:02:02.600", true, 2, 0.0003),
  row("R4", "IMAGE_PRODUCT_FINDER", "SUCCEEDED", "13:57:00.000", "13:57:05.900", true, 3, 0.0006), { ...row("R5", "SALES_ANALYST", "FAILED", "13:40:00.000", "13:40:30.000", true, 1, 0.0002, { code: "TIMEOUT" }), estimatedUsd: 0.0002 }];
const T = (ms: number) => `2026-12-26T14:18:${(ms / 1000).toFixed(3).padStart(6, "0")}`;
const run = (o: object) => ({ runNo: "R1", parentRunNo: null, childSn: 0, agentCd: "OPERATIONS_MEETING", agentVer: "3", modelNm: "claude-haiku", fake: false, budgetCd: "ADMIN", status: "SUCCEEDED", failureCd: null, stepCd: null, acceptedAt: T(0), startedAt: T(0), endedAt: T(13800), cancelRequestedAt: null, expiresAt: null, expectedUsd: 0.02, actualUsd: 0.0021, ...o });
const call = (kind: string, sn: number, a: number, b: number, waitMs = 0) => ({ kind, sn, turn: sn, attempt: 1, status: "SUCCEEDED", failureCd: null, stopCd: "END", vendorResult: null, waitMs, startedAt: T(a), endedAt: T(b), durationMs: b - a, inputTokens: 10, outputTokens: 5, usageVerified: true, costUsd: 0.0002, askedBySn: 1, toolCd: "stock_search", menuCd: null, rejectionCd: null, resultCnt: 3, truncated: false });
const node = (o: { runNo: string; agentCd: string }, a: number, b: number, calls: object[]) => ({ ...run({ ...o, startedAt: T(a), endedAt: T(b) }), queueMs: 0, durationMs: b - a, calls, times: { permitWaitMs: 0, modelMs: 1, toolMs: 1, openCallCnt: 0 }, usage: { modelCallCnt: calls.filter((c) => (c as { kind: string }).kind === "MODEL").length, toolCallCnt: calls.filter((c) => (c as { kind: string }).kind === "TOOL").length, inputTokens: 1, outputTokens: 1, costUsd: 0.0004 } });
const kid = (i: number, agentCd: string, a: number, mid: number, b: number, wait = 0) => ({ ...node({ runNo: `K${i}`, agentCd }, a, b, [call("MODEL", 1, a, mid, wait), call("TOOL", 2, mid, mid + 60), call("MODEL", 3, mid + 80, b)]), parentRunNo: "R1", childSn: i });
const tree = { readAt: T(14000), stale: false, value: { run: node({ runNo: "R1", agentCd: "OPERATIONS_MEETING" }, 0, 13800, [call("MODEL", 1, 0, 1900), call("MODEL", 2, 10900, 13800)]), total: { modelCallCnt: 10, toolCallCnt: 4, inputTokens: 1, outputTokens: 1, costUsd: 0.002 },
  children: [kid(1, "PRICE_REVIEW", 1950, 6200, 10800), kid(2, "SALES_ANALYST", 1980, 5200, 8700), kid(3, "OPERATIONS_ASSISTANT", 2000, 4100, 6900, 700), kid(4, "DAILY_CHECK_EXPLAINER", 2020, 4000, 6200)] } };
const ops = (on: boolean) => ({ respondedAt: T(14000), enabled: true, engine: { running: on ? 2 : 0, runningMax: 8, modelCalls: 0, modelCallsMax: 8, dbAccesses: 0, dbAccessesMax: 2 },
  runs: { readAt: T(14000), stale: false, value: { active: on ? [run({ runNo: "A1", agentCd: "PRODUCT_FINDER", status: "RUNNING", endedAt: null, fake: true }), run({ runNo: "A2", agentCd: "PRICE_REVIEW", status: "ACCEPTED", startedAt: null, endedAt: null, fake: true })] : [], ended: on ? [run({})] : [] } },
  today: { readAt: T(14000), stale: false, value: { statuses: [], notJoined: [], calls: { modelCallCnt: 0, retryCnt: 0, failedCallCnt: 0, inputTokens: 0, outputTokens: 0, maxPermitWaitMs: null }, limitUsd: 1, settledUsd: 0, reservedUsd: 0, remainingUsd: 1 } } });
const st = (agentCd: string, reasons: string[] = [], worksInMeeting: boolean | null = null) => ({ agentCd, use: "ADMIN", agentVer: 3, useStartedAt: null, running: reasons.length === 0, reasons, worksInMeeting, fake: true });
const services = { readAt: T(14000), modelMode: "FAKE", services: [st("PRODUCT_FINDER"), st("IMAGE_PRODUCT_FINDER"), st("SIZE_HELPER", ["HIDDEN"]), st("STYLIST", ["HIDDEN"]), st("VOICE_SHOPPING", ["HIDDEN"]), st("OPERATIONS_MEETING"), st("PRICE_REVIEW", [], true), st("AD_LABEL_REVIEW"), st("SALES_ANALYST", ["HIDDEN"], true), st("OPERATIONS_ASSISTANT", ["HIDDEN"], true), st("DAILY_CHECK_EXPLAINER", ["HIDDEN"], true), st("BUSINESS_SIMULATOR", ["HIDDEN"]), st("PRODUCT_DRAFT", ["HIDDEN", "VERSION_NOT_STARTED"]), st("DESIGN_DOC", ["NOT_REGISTERED"]), st("VIRTUAL_CUSTOMER", ["NOT_REGISTERED"])] };
const vf = (agentCd: string, state: string, o: object = {}) => ({ agentCd, state, agentVer: 3, commit: "0123456789ab", modelNm: "fake-1", promptVer: 3, fake: true, result: "정상", verifiedDt: "2026-12-26", verifiedBy: "시험 담당", unverifiedItems: ["실제 AI 응답"], limits: [], recheckReason: null, ...o });
const verifications = { readAt: T(14000), items: [vf("PRODUCT_FINDER", "VERIFIED_TEST"), vf("SIZE_HELPER", "VERIFIED_TEST"), vf("PRICE_REVIEW", "VERIFIED_REAL", { fake: false, modelNm: "claude-haiku" }), vf("OPERATIONS_MEETING", "RECHECK", { recheckReason: "검증 이후 설정이 변경됨" }), vf("STYLIST", "UNVERIFIED", { agentVer: null, commit: null, modelNm: null, promptVer: null, fake: null, verifiedDt: null, verifiedBy: null, result: "기준을 통과하지 못함", unverifiedItems: [] })] };
const tests = (on: boolean) => ({ page: 1, size: 1, totalCnt: on ? 1 : 0, items: on ? [{ runNo: "V1", openedAt: "2026-12-24T10:00:00", closedAt: null, modelNm: "fake-1", fake: true, environmentNm: null, customerCnt: 38, activeCnt: 0, passedCnt: 35, limitedCnt: 2, defectCnt: 1, notStartedCnt: 0 }] : [] });

async function open(page: Page, path: string, on = true, over: Record<string, [unknown, number]> = {}) {
  await adminSession(page, PERMS, AGENTS, 200, true);
  const all: [string, string, unknown][] = [["usage", "**/api/admin/ai/usage?*", usage(on)], ["daily", "**/api/admin/ai/usage/daily?*", days(on)], ["runs", "**/api/admin/ai/usage/runs?*", { page: 1, size: 6, totalCnt: on ? 5 : 0, items: on ? items : [] }], ["ops", "**/api/admin/ops/ai", ops(on)], ["tree", "**/api/admin/ops/ai/runs/*", tree],
    ["services", "**/api/admin/ai/services", services], ["verifications", "**/api/admin/ai/verifications", verifications], ["tests", "**/api/admin/ai/test-runs?*", tests(on)]];
  for (const [k, url, body] of all) await page.route(url, (r) => (over[k] ? json(r, ...over[k]) : json(r, body)));
  await page.goto(ADMIN + path);
}
const card = (page: Page, name: string) => page.getByRole("region", { name });
const NONE: [unknown, number] = [{ code: "NOT_FOUND" }, 404];

for (const [w, name] of [[1440, "1440"], [390, "390"]] as const) for (const on of [true, false]) {
  test(`사진 ${name} ${on ? "자료 있음" : "자료 없음"}: 넘침과 접근성`, async ({ page }) => {
    await page.setViewportSize({ width: w, height: 900 });
    await open(page, "/ai", on);
    await expect(card(page, "실행 결과")).toBeVisible();
    await expect(on ? card(page, "멀티에이전트 실행 현황").getByText("동시 실행 구간 · 최대 4개") : page.getByText("최근 24시간 동안 진행된 운영 회의가 없습니다.", { exact: false })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), "가로 넘침").toBeLessThanOrEqual(0);
    if (DIR) await page.screenshot({ path: `${DIR}/center-${name}-${on ? "data" : "empty"}.png`, fullPage: true });
    expect((await new AxeBuilder({ page }).include("main").withTags(["wcag2a", "wcag2aa"]).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
  });
}

test("결과는 다섯으로 나뉘고, 성공과 부분 성공을 더한 수는 어디에도 없다", async ({ page }) => {
  await open(page, "/ai");
  const kpi = page.getByRole("list", { name: "최근 7일 실행 현황" });
  for (const [n, v] of [["전체 실행", "240"], ["성공", "201"], ["부분 성공", "17"], ["실패", "12"], ["취소", "8"], ["진행 중", "2"]]) await expect(kpi.getByRole("listitem").filter({ hasText: new RegExp(`^${n}`) })).toContainText(`${v}건`);
  await expect(page.locator("main")).not.toContainText("218");
  await expect(kpi.getByRole("link", { name: /^실패/ })).toHaveAttribute("href", "/ai/runs?status=FAILED");
});

test("비용은 넷으로 나뉘고 테스트 모델의 금액은 실제 비용에 들지 않는다", async ({ page }) => {
  await open(page, "/ai");
  const c = card(page, "비용 및 예산");
  for (const [n, v] of [["실제 비용", "$0.0080"], ["추정 비용", "$0.0030"], ["예약 비용", "$0.0030"], ["테스트 모델 비용", "$0.0121"]]) await expect(c.locator("dl > div").filter({ hasText: n })).toContainText(v);
  await expect(c).toContainText("청구되지 않습니다");
  await expect(c.getByRole("img", { name: /하루 한도/ })).toHaveAccessibleName(/2\.6% 사용/);
});

test("오늘과, 진행 중인 실행이 남은 지난 날은 끝난 날과 다르게 적는다", async ({ page }) => {
  await open(page, "/ai");
  await card(page, "일별 모델 호출 추이").getByText("표로 보기").click();
  await expect(page.getByRole("row", { name: /2026-12-26/ })).toContainText("집계 중");
  await expect(page.getByRole("row", { name: /2026-12-25/ })).toContainText("진행 중인 실행 포함");
  await expect(page.getByRole("row", { name: /2026-12-24/ })).not.toContainText(/집계 중|진행 중/);
});

test("최근 실행: 추정 비용이 든 줄에만 표시한다", async ({ page }) => {
  await open(page, "/ai");
  const rows = card(page, "최근 실행").getByRole("row");
  await expect(rows.filter({ hasText: "추정 포함" })).toHaveCount(1);
  await expect(rows.filter({ hasText: "추정 포함" })).toContainText("매출 분석");
});

test("자료가 없으면 예시 숫자와 막대를 그리지 않는다", async ({ page }) => {
  await open(page, "/ai", false);
  await expect(card(page, "실행 결과")).toContainText("실행 기록이 없습니다");
  await expect(card(page, "일별 모델 호출 추이")).toContainText("모델 호출이 없습니다");
  await expect(card(page, "실행 결과").getByRole("img")).toHaveCount(0);
  await expect(card(page, "멀티에이전트 실행 현황").getByRole("figure")).toHaveCount(0);
  await expect(card(page, "멀티에이전트 실행 현황").getByRole("link", { name: "운영 회의 시작하기" })).toBeVisible();
});

test("한 조회가 실패하거나 아직 없어도 나머지는 보이고, 실패를 0건으로 적지 않는다", async ({ page }) => {
  await open(page, "/ai", true, { daily: NONE, runs: [{ code: "INTERNAL" }, 500], services: NONE });
  await expect(card(page, "일별 모델 호출 추이")).toContainText("일별 집계를 제공하지 않는 서버");
  await expect(card(page, "실행 결과")).toContainText("201건");
  await expect(card(page, "최근 실행").getByRole("alert")).toContainText("0건을 뜻하지 않습니다", { timeout: 20_000 });
});

test("다시 읽기에 실패하면 앞의 값을 지우지 않고, 언제 것인지 적는다", async ({ page }) => {
  await page.clock.install({ time: new Date("2026-12-26T14:20:31+09:00") });
  await open(page, "/ai");
  await expect(card(page, "실행 결과")).toContainText("201건");
  await expect(page.getByText("새로 읽지 못했습니다", { exact: false })).toHaveCount(0);
  await page.route("**/api/admin/ai/usage?*", (r) => json(r, { code: "INTERNAL" }, 500));
  for (let i = 0; i < 12; i++) await page.clock.runFor(5000);
  await expect(card(page, "실행 결과").getByRole("status")).toContainText(/새로 읽지 못했습니다\. 14:20:\d\d에 조회한 값입니다/);
  await expect(card(page, "실행 결과")).toContainText("201건");
});

test("서비스: 운영, 검증, 현재 실행이 따로이고 HACDS 안에서 쓰는 것을 설명한다", async ({ page }) => {
  await open(page, "/ai/services");
  const of = (n: string) => page.getByRole("listitem").filter({ has: page.getByRole("heading", { name: n, exact: false, level: 3 }) });
  await expect(page.getByRole("heading", { level: 3 })).toHaveCount(15);
  await expect(of("상품 찾기")).toContainText("● 운영 중");
  await expect(of("상품 찾기")).toContainText("검증 완료 (테스트 모델)");
  await expect(of("상품 찾기")).toContainText("1건 처리 중");
  await expect(of("사이즈")).toContainText("검증 기록 있음 (중지 상태)");
  await expect(of("사이즈")).not.toContainText("검증 완료");
  await expect(of("가격 심사")).toContainText("검증 완료 (실제 AI)");
  await expect(of("매출 분석")).toContainText("❚❚ 중지");
  await expect(of("매출 분석")).toContainText("HACDS에서 사용 가능");
  await expect(of("매출 분석"), "조회는 되었는데 기록이 없으면 미검증").toContainText("미검증");
  await expect(page.getByRole("listitem").filter({ hasText: "확인 불가" })).toHaveCount(0);
  await of("HACDS 운영 회의실").getByText("검증 내역").click();
  await expect(of("HACDS 운영 회의실")).toContainText("검증 이후 설정이 변경됨");
  await of("스타일리스트").getByText("검증 내역").click();
  await expect(of("스타일리스트")).toContainText("기준을 통과하지 못함");
  await expect(of("표시·광고 점검").getByRole("link", { name: /실행 이력/ })).toHaveAttribute("href", "/ai/runs?agentCd=AD_LABEL_REVIEW");
  if (DIR) await page.screenshot({ path: `${DIR}/services-${page.viewportSize()!.width}.png`, fullPage: true });
  expect((await new AxeBuilder({ page }).include("main").withTags(["wcag2a", "wcag2aa"]).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
});

test("실제와 테스트의 구분은 실행 전체로 말하고, 집계가 없으면 말하지 않는다", async ({ page }) => {
  await open(page, "/ai");
  await expect(page.getByRole("list", { name: "최근 7일 실행 현황" }).getByRole("listitem").first()).toContainText("실제 14 · 테스트 226");
  await page.unrouteAll();
  const u = usage(true);
  await open(page, "/ai", true, { daily: NONE, usage: [{ ...u, models: u.models.slice(0, 1) }, 200] });
  await expect(card(page, "실행 결과")).toContainText("201건");
  await expect(page.locator("main"), "호출 목록만 보고 모두 테스트 모델이라고 하지 않는다").not.toContainText("모두 테스트 모델");
});

test("한국이 아닌 시간대의 브라우저에서도 오늘은 한국 날짜다", async ({ browser }) => {
  const cx = await browser.newContext({ timezoneId: "America/New_York" }), page = await cx.newPage(), asked: string[] = [];
  await page.clock.install({ time: new Date("2026-12-26T01:00:00+09:00") });
  page.on("request", (r) => { if (r.url().includes("/usage/daily?")) asked.push(r.url()); });
  await open(page, "/ai");
  await expect.poll(() => asked[0]).toContain("from=2026-12-20&to=2026-12-26");
  await cx.close();
});

test("읽은 때를 받지 못하면 진행 중인 막대의 끝을 그리지 않는다", async ({ page }) => {
  const live = structuredClone(tree) as typeof tree, k = live.value.children[0] as unknown as { endedAt: string | null; durationMs: number | null; calls: { endedAt: string | null }[] };
  k.endedAt = null; k.durationMs = null; k.calls[2].endedAt = null;
  await open(page, "/ai", true, { tree: [{ ...live, readAt: null }, 200] });
  await expect(card(page, "멀티에이전트 실행 현황")).toContainText("진행 중인 구간은 시작 지점만 표시");
});

test("막대의 길이는 값에 비례한다", async ({ page }) => {
  await open(page, "/ai");
  await expect(card(page, "서비스별 실행 비중").locator("[data-value]")).toHaveCount(7);
  const bars = await card(page, "서비스별 실행 비중").locator("[data-value]").evaluateAll((xs) => xs.map((x) => [Number((x as HTMLElement).dataset.value), x.getBoundingClientRect().width]));
  expect(bars.length).toBe(7);
  for (const [v, w] of bars) expect(Math.abs(w / bars[0][1] - v / bars[0][0]), `${v}건`).toBeLessThan(0.02);
});

test("서비스 상태 조회가 없는 서버에서는 중지가 아니라 확인 불가다", async ({ page }) => {
  await open(page, "/ai/services", true, { services: NONE, verifications: NONE });
  await expect(page.getByRole("status")).toContainText("확인 불가");
  await expect(page.locator("main")).not.toContainText(/❚❚ 중지|● 운영 중|검증 완료 \(/);
});

test("서버 전체가 요청을 받지 않으면 한 번 크게 알리고, 회의실도 멈췄으면 그렇다고 적는다", async ({ page }) => {
  const all = services.services.map((x) => ({ ...x, running: false, reasons: ["SPEND_LIMIT"], worksInMeeting: x.worksInMeeting === null ? null : false }));
  await open(page, "/ai/services", true, { services: [{ ...services, services: all }, 200] });
  await expect(page.getByText("전체 서비스가 신규 요청을 받지 않습니다: AI 업체 지출 한도 도달")).toBeVisible();
  await expect(page.getByText("HACDS 운영 회의실에서도 현재 사용할 수 없습니다.")).toHaveCount(4);
});

test("고객 예산이 소진되면 운영 중인 고객 서비스에만 따로 표시한다", async ({ page }) => {
  const u = usage(true);
  await open(page, "/ai/services", true, { usage: [{ ...u, budgets: u.budgets.map((b) => (b.code === "CUSTOMER" ? { ...b, remainingUsd: 0 } : b)) }, 200] });
  await expect(page.getByText("● 운영 중 · 오늘 예산 소진")).toHaveCount(2);
  await expect(page.getByRole("region", { name: "관리자 화면 9개" })).not.toContainText("오늘 예산 소진");
});

test("메뉴: 맨 위 한 묶음의 일곱 항목이 열리고, 지금 화면 하나만 켜진다", async ({ page }) => {
  await open(page, "/ai");
  const nav = page.getByRole("navigation", { name: "관리자 메뉴" }), menu = page.getByRole("button", { name: "메뉴", exact: true });
  const show = async () => { if (await menu.isVisible() && !(await nav.isVisible())) await menu.click(); };
  await expect(card(page, "실행 결과")).toBeVisible();
  await show();
  await expect(nav.locator("section").first().getByRole("link")).toHaveText(["통합 대시보드", "HACDS 운영 회의실", "AI 실행 관제", "AI 서비스", "모델·비용", "품질 검증", "실행 이력"]);
  for (const n of ["AI 실행 관제", "AI 서비스", "모델·비용", "품질 검증", "실행 이력", "통합 대시보드"]) {
    await show();
    await nav.getByRole("link", { name: n, exact: true }).click();
    await show();
    await expect(nav.locator("[aria-current=page]")).toHaveText([n]);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  }
});

test("실행 이력: 결과 칸이 넘긴 조건으로 찾고 실행 상세로 간다. 관제와 상세는 회의실과 같은 막대다", async ({ page }) => {
  const asked: string[] = [];
  page.on("request", (r) => { if (r.url().includes("/usage/runs?")) asked.push(r.url()); });
  await open(page, "/ai/runs?status=FAILED");
  await expect.poll(() => asked.at(-1)).toContain("status=FAILED");
  await page.goto(`${ADMIN}/ops-center/ai`);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("AI 실행 관제");
  await expect(page.getByRole("heading", { name: "멀티에이전트 실행 현황" })).toBeVisible();
  if (DIR) await page.screenshot({ path: `${DIR}/ops-${page.viewportSize()!.width}.png`, fullPage: true });
  await page.getByRole("link", { name: "실행 상세 ›" }).click();
  await expect(page.getByText("동시에 조사한 구간 · 최대 4개")).toBeVisible();
  if (DIR) await page.screenshot({ path: `${DIR}/run-${page.viewportSize()!.width}.png`, fullPage: true });
});

test("probe", async ({ page }) => {
  await open(page, "/ai");
  await expect(card(page, "일별 모델 호출 추이").getByText("표로 보기")).toBeVisible();
  const r = await page.evaluate(() => new Promise((ok) => {
    const s = [...document.querySelectorAll("summary")].find((x) => x.textContent === "표로 보기")!, seen: string[] = []; let n = 0; const t0 = performance.now();
    const f = () => { const b = s.getBoundingClientRect(), k = `${b.x.toFixed(2)},${b.y.toFixed(2)},${b.width.toFixed(2)}`; if (seen.at(-1) !== k) seen.push(k); n++; if (performance.now() - t0 > 3000) ok({ frames: n, moves: seen.length, seen: seen.slice(0, 8), last: seen.slice(-3) }); else requestAnimationFrame(f); };
    requestAnimationFrame(f); setTimeout(() => ok({ frames: n, stalled: true, seen }), 6000);
  }));
  console.log("PROBE", JSON.stringify(r));
});
