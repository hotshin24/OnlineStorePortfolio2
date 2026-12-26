import { request, type APIRequestContext } from "@playwright/test";
import { adminLogin } from "../../lib/admin";
import { ADMIN, ADMIN_PASSWORD, ADMIN_STATE, BACKEND } from "../../lib/env";
import { expect, test } from "../../lib/adminFixtures";
import { startAgents } from "../../lib/l2agents";
import { crossScripts, material, stats } from "../../lib/stageData";
import { restore, scripts } from "../../lib/stage";

// 회의실의 권한 (11번): 실제 서버와 DB, 테스트 모델. 메뉴 권한이 없거나 담당 브랜드·창고가 다른 관리자에게 남의 자료가 나오지 않는다
type Run = { runNo: string; status: string; answer?: { text?: string; meeting?: { ask?: { requests?: unknown[] }; products?: unknown[]; basis?: { agent: string; what: string; scope: string | null }[] } }; children?: { agentCd: string; status: string; reading?: { state: string } }[] };
const NOBODY = { cookies: [], origins: [] }, Q = "현재 결재 대기 중인 할인 요청을 검토해 주세요.";
const post = async (ctx: APIRequestContext, data: object) => {
  const c = (await ctx.storageState()).cookies.find((x) => x.name === "SHOP_ADMIN_CSRF");
  return ctx.post(`${BACKEND}/api/admin/ai/runs`, { data, headers: { "X-CSRF-Token": decodeURIComponent(c?.value ?? ""), "Idempotency-Key": crypto.randomUUID() } });
};
const finish = async (ctx: APIRequestContext, runNo: string) => {
  let r = {} as Run;
  await expect.poll(async () => ((r = (await (await ctx.get(`${BACKEND}/api/admin/ai/runs/${runNo}`)).json()) as Run), !["ACCEPTED", "RUNNING"].includes(r.status)), { timeout: 130_000, intervals: [1000, 2000] }).toBe(true);
  return r;
};

if ((process.env.AI_L2 ?? "").includes("PERM")) {
  test.describe.configure({ mode: "default", timeout: 300_000 });
  test.beforeAll(() => startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING"));
  test.afterEach(restore);

  for (const [who, name] of [["wh.ich", "물류 (이천 창고, 가격 권한 없음)"], ["md.choi", "MD (다른 브랜드 담당)"], ["md.kim", "MD (이 브랜드 담당, 창고 없음)"]])
    test(`권한 회의실: ${name}`, async ({ browser, admin }) => {
      await stats(admin);
      const { styleNo, requestNo } = await material(true);
      scripts(...crossScripts(styleNo).lines);
      const ctx = await request.newContext({ storageState: NOBODY });
      // 같은 관리자가 60초 안에 다시 로그인하면 인증번호를 주지 않는다 (전역 준비가 md.kim으로 먼저 로그인함)
      await adminLogin(ctx, who, ADMIN_PASSWORD).catch(async (e) => { if (!String(e).includes("VERIFICATION_TOO_SOON")) throw e; await new Promise((x) => setTimeout(x, 62_000)); await adminLogin(ctx, who, ADMIN_PASSWORD); });
      const me = (await (await ctx.get(`${BACKEND}/api/admin/me`)).json()) as { permissions: string[] }, can = (m: string) => me.permissions.includes(`${m}:READ`);
      const open = ((await (await ctx.get(`${BACKEND}/api/admin/ai/agents`)).json()) as { agentCd: string }[]).map((a) => a.agentCd);
      const say = (x: string) => console.log(`PERM|${who}|${x}`);
      say(`열린 도우미 ${open.join(", ")} / 가격 ${can("PRD_PRICE_CHANGE")} 재고 ${can("INV_STOCK")} 상품 통계 ${can("SYS_STAT_PRODUCT")} 배치 ${can("SYS_BATCH")}`);
      const cx = await browser.newContext({ viewport: { width: 1440, height: 900 }, storageState: await ctx.storageState() }), page = await cx.newPage(), broken: string[] = [], denied: string[] = [];
      page.on("pageerror", (e) => broken.push(e.message));
      page.on("response", (r) => { if ([403, 500].includes(r.status())) denied.push(`${r.status()} ${new URL(r.url()).pathname}`); });
      await page.goto(`${ADMIN}/ai/meeting`);
      if (!open.includes("OPERATIONS_MEETING")) {
        await expect(page.getByRole("button", { name: "회의 시작" })).toHaveCount(0);
        expect([403, 404], "화면을 거치지 않고 시작해도 거절").toContain((await post(ctx, { agentCd: "OPERATIONS_MEETING", question: Q })).status());
        say("회의실이 열리지 않음, 직접 불러도 거절");
      } else {
        await page.getByRole("main").getByRole("textbox").fill(Q);
        const posted = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith("/api/admin/ai/runs"));
        await page.getByRole("button", { name: "회의 시작" }).click();
        const run = await finish(ctx, ((await (await posted).json()) as Run).runNo), all = JSON.stringify(run);
        say(`${run.status} ${run.children?.map((c) => `${c.agentCd}=${c.status}${c.reading ? "/" + c.reading.state : ""}`).join(" ")}`);
        say(`글: ${run.answer?.text?.replace(/\s+/g, " ")}`);
        say(`근거: ${run.answer?.meeting?.basis?.map((b) => `${b.agent} ${b.what} ${b.scope}`).join(" / ")}`);
        await page.waitForTimeout(2500);
        await page.screenshot({ path: test.info().outputPath(`PERM_${who}.png`), fullPage: true });
        const shown = await page.getByRole("main").innerText();
        if (who !== "md.kim") for (const [where, x] of [["서버의 답", all], ["화면", shown]]) expect(x, `${where}에 볼 수 없는 요청 번호`).not.toContain(requestNo);
        if (!can("PRD_PRICE_CHANGE")) {
          expect(run.children?.find((c) => c.agentCd === "PRICE_REVIEW")?.status ?? "NOT_PERMITTED").toBe("NOT_PERMITTED");
          await expect(page.getByRole("link", { name: /가격 결재에서 결정하기|가격 요청 상세/ })).toHaveCount(0);
        }
        // 볼 수 없는 진짜 번호와 없는 번호의 안내가 같다
        const answers: string[] = [];
        for (const no of [requestNo, "PCR-20200101-001"]) {
          const r = await post(ctx, { agentCd: "OPERATIONS_MEETING", question: Q, context: { screenCd: "PRICE_REQUEST", targetNo: no } });
          const t = r.ok() ? (await finish(ctx, ((await r.json()) as Run).runNo)) : null;
          answers.push(t ? `${t.status} ${t.answer?.text ?? ""}`.replaceAll(no, "(번호)") : `${r.status()} ${(await r.text()).replaceAll(no, "(번호)").replace(/"(instance|traceId|timestamp)":"[^"]*",?/g, "")}`);
        }
        say(`볼 수 없는 번호: ${answers[0].replace(/\s+/g, " ")}`);
        if (who !== "md.kim") expect(answers[0], "없는 번호와 같은 안내").toBe(answers[1]);
      }
      // 남의 실행은 번호를 알아도 읽지 못한다
      const root = await request.newContext({ storageState: ADMIN_STATE }), r = await post(root, { agentCd: "OPERATIONS_MEETING", question: Q });
      const no = ((await r.json()) as Run).runNo;
      expect((await ctx.get(`${BACKEND}/api/admin/ai/runs/${no}`)).status(), "남의 회의").toBe(404);
      await finish(root, no);
      say(`거절된 호출: ${[...new Set(denied)].join(", ") || "없음"}`);
      expect(broken).toEqual([]);
      expect(denied.filter((x) => x.startsWith("500"))).toEqual([]);
      await root.dispose(); await cx.close(); await ctx.dispose();
    });
}
