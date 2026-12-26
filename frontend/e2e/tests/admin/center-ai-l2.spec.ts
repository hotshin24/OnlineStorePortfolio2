import { mkdirSync } from "node:fs";
import type { APIRequestContext, Page } from "@playwright/test";
import { expect, test } from "../../lib/adminFixtures";
import { ADMIN, BACKEND } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { restore, scripts } from "../../lib/stage";
import { answer, day, stats } from "../../lib/stageData";

// 세 대시보드(AI Control Center 29번, 경영 통계 22번, 재고·물류 30번)를 실제 서버와 DB에 이어 본다. 테스트 모델이고 유료 호출이 없다
if ((process.env.AI_L2 ?? "").includes("CENTER")) {
  test.describe.configure({ mode: "default", timeout: 240_000 });
  const DIR = `${process.env.E2E_OUTPUT_DIR ?? "/tmp"}/test-results/live-shots`, bad: string[] = [];
  const call = async (cx: APIRequestContext, path: string) => { const r = await cx.get(`${BACKEND}${path}`); expect(r.status(), path).toBe(200); return r.json(); };
  const shot = async (page: Page, path: string, name: string) => {
    mkdirSync(DIR, { recursive: true });
    for (const width of [1440, 390]) {
      await page.setViewportSize({ width, height: 900 });
      await page.goto(ADMIN + path);
      await expect(page.locator("main").getByRole("heading").first()).toBeVisible();
      await expect(page.getByText("불러오는 중", { exact: false })).toHaveCount(0, { timeout: 60_000 });
      await page.waitForTimeout(800);
      await page.screenshot({ path: `${DIR}/${name}-${width}.png`, fullPage: true });
      const over = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
      if (over > 0) bad.push(`${name} ${width}: 가로 넘침 ${over}px`);
      if (/undefined|NaN/.test(await page.locator("main").innerText())) bad.push(`${name} ${width}: undefined나 NaN이 보임`);
      const failed = await page.locator("main p, main li, main strong").filter({ hasText: /불러오지 못|제공하지 않는 서버|읽을 수 없습니다/ }).allTextContents();
      if (failed.length) bad.push(`${name} ${width}: ${failed.join(" / ").slice(0, 200)}`);
    }
  };
  test.beforeAll(() => startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING", "PRODUCT_FINDER", "AD_LABEL_REVIEW"));
  test.afterAll(restore);

  test("조회 셋이 약속한 모양이고, 날마다의 합이 기간 합계와 같다", async ({ page }) => {
    const cx = page.context().request, from = day(6), to = day(0);
    const s = await call(cx, "/api/admin/ai/services"), v = await call(cx, "/api/admin/ai/verifications");
    expect(s.services).toHaveLength(15);
    expect(v.items).toHaveLength(15);
    const d = await call(cx, `/api/admin/ai/usage/daily?from=${from}&to=${to}`), u = await call(cx, `/api/admin/ai/usage?from=${from}&to=${to}`);
    expect(d.days).toHaveLength(7);
    expect(d.days.filter((x: { counting: boolean }) => x.counting).map((x: { dt: string }) => x.dt)).toEqual([to]);
    expect(d.total.real.runCnt + d.total.fake.runCnt).toBe(u.runs.totalCnt);
    expect(v.items.filter((x: { state: string }) => x.state.startsWith("VERIFIED")).map((x: { agentCd: string }) => x.agentCd), "실제 기록에 검증 완료는 아직 없다").toEqual([]);
  });

  test("회의 전: 기록이 없는 화면", async ({ page }) => { await shot(page, "/ai", "1_AI통합대시보드_회의전"); });

  test("테스트 모델로 회의 두 번, 가격 심사 한 번을 돌린다", async ({ page, admin }) => {
    await stats(admin);
    const cx = page.context().request, from = day(7), to = day(1), all = ["SALES_ANALYST", "OPERATIONS_ASSISTANT", "PRICE_REVIEW", "DAILY_CHECK_EXPLAINER"];
    scripts({ agent: "OPERATIONS_MEETING", contains: "[부분별 답]", delayMs: 2200, tools: [], reply: { order: all, conflicts: [] } }, { agent: "OPERATIONS_MEETING", contains: "", delayMs: 1500, tools: [], reply: { parts: all.map((agent) => ({ agent, question: "맡은 자료를 정리해 주세요." })) } },
      { agent: "SALES_ANALYST", delayMs: 3000, tools: [{ name: "product_stat", args: { from, to, limit: 5 } }], reply: answer("최근 7일 상품별 판매를 조회했습니다.") }, { agent: "DAILY_CHECK_EXPLAINER", delayMs: 1500, tools: [{ name: "batch_runs" }], reply: answer("매일 검증 결과를 조회했습니다.") },
      { agent: "PRICE_REVIEW", contains: "", delayMs: 4200, tools: [{ name: "price_requests", args: { waitingForMe: "Y" } }], reply: { picks: [{ item: "REQUEST_LIST", styleNo: null, ref: "r2" }], tables: [], links: [] } });
    const csrf = decodeURIComponent((await cx.storageState()).cookies.find((c) => c.name === "SHOP_ADMIN_CSRF")?.value ?? "");
    for (const agentCd of ["OPERATIONS_MEETING", "OPERATIONS_MEETING", "PRICE_REVIEW"]) {
      const r = await cx.post(`${BACKEND}/api/admin/ai/runs`, { data: { agentCd, question: "오늘 확인할 점을 정리해 주세요." }, headers: { "X-CSRF-Token": csrf, "Idempotency-Key": crypto.randomUUID() } });
      expect(r.ok(), `${agentCd} ${r.status()} ${await r.text()}`).toBe(true);
      const { runNo } = await r.json();
      let end = "";
      await expect.poll(async () => (end = (await call(cx, `/api/admin/ai/runs/${runNo}`)).status), { timeout: 130_000, intervals: [1000, 2000] }).not.toMatch(/ACCEPTED|RUNNING/);
      console.log(agentCd, end);
    }
  });

  for (const [path, name] of [["/ai", "2_AI통합대시보드"], ["/ai/services", "3_AI서비스"], ["/ops-center/ai", "4_AI실행관제"], ["/dashboards/stats", "6_경영통계"], ["/dashboards/inventory", "7_재고물류"]] as const)
    test(`사진: ${name}`, async ({ page }) => { await shot(page, path, name); });

  test("사진: 실행 상세, 그리고 숨긴 것이 운영 중으로 나오지 않는다", async ({ page }) => {
    const cx = page.context().request, runs = await call(cx, "/api/admin/ops/ai");
    const last = runs.runs.value.ended.find((r: { agentCd: string }) => r.agentCd === "OPERATIONS_MEETING");
    expect(last, "최근 24시간의 회의").toBeTruthy();
    await shot(page, `/ops-center/ai/${last.runNo}`, "5_실행상세");
    const s = await call(cx, "/api/admin/ai/services"), running = s.services.filter((x: { running: boolean }) => x.running).length;
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(`${ADMIN}/ai/services`);
    await expect(page.getByText(/^● 운영 중/)).toHaveCount(running);
  });

  test("모은 문제가 없다: 가로 넘침, 읽지 못한 칸", () => { expect(bad).toEqual([]); });
}
