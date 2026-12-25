import { expect, test } from "../../lib/adminFixtures";
import { ADMIN } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { restore, scripts, STAGE, Stage } from "../../lib/stage";

// 발표 시연 (11번): 가격 결재 검토, 운영 회의실, 관제의 나무. 실제 서버와 DB, 가짜 모델. 유료 호출 없음
if ((process.env.AI_L2 ?? "").includes("STAGE")) {
  test.use({ viewport: STAGE, video: { mode: "on", size: STAGE } });
  test.describe.configure({ mode: "default", timeout: 300_000 });
  const day = (n: number) => new Date(Date.now() + 9 * 3_600_000 - n * 86_400_000).toISOString().slice(0, 10);
  const answer = (text: string, o: object = {}) => ({ text, tables: [], links: [], checkPoints: [], drafts: [], sources: [], products: [], ...o });
  const pending = () => sql("SELECT PRICE_CHANGE_REQUEST_NO FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND REVOKED_AT IS NULL ORDER BY PRICE_CHANGE_REQUEST_ID LIMIT 1")[0][0];
  const price = (delayMs: number, contains = "") => ({ agent: "PRICE_REVIEW", contains, delayMs, tools: [{ name: "price_request", args: { requestNo: pending() } }], reply: {
    picks: ["CHANGE", "APPROVAL_BASIS", "RETURN", "HUMAN_DECIDES"].map((item) => ({ item, styleNo: null, ref: item === "HUMAN_DECIDES" ? null : "r2" })),
    tables: [{ ref: "r2", columns: ["styleNo", "currentPrice", "newPrice", "discountRt", "returnPrice", "startAt", "endAt"], rows: [0] }], links: [] } });

  test.beforeAll(() => startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING"));
  test.afterEach(restore);

  for (const [i, q] of ["이 요청에서 확인할 점", "내가 결재할 요청이 있나요"].entries())
    test(`무대 가격 결재 ${i + 1}: ${q}`, async ({ page }) => {
      if (i === 0) scripts(price(2500));   // 두 번째는 대본 없이: 가짜 모델이 스스로 부르는 도구만으로 무엇이 보이는지
      const s = new Stage(page, `가격결재${i + 1}`), no = pending();
      await page.goto(`${ADMIN}/products/price-changes/${no}`);
      const box = page.locator("section", { has: page.getByRole("heading", { name: /^AI 검토/ }) }).last();
      const ask = box.getByRole("list", { name: "예시 질문" }).getByRole("button", { name: new RegExp(q) });
      await expect(ask).toBeVisible();
      s.start();
      s.note(`AI 칸의 처음 자리 y=${Math.round((await box.boundingBox())!.y)}`);
      await s.shot("0_처음");
      await ask.scrollIntoViewIfNeeded();
      await s.shot("1_질문앞");
      s.start();
      await ask.click();
      const art = box.getByRole("article", { name: "AI 답" }), bad = box.getByRole("alert");
      await s.watch(async () => (await box.innerText()).replace(/\s+/g, " ").slice(0, 260), async () => (await art.or(bad).count()) > 0);
      s.note(`답의 높이 ${Math.round((await art.or(bad).first().boundingBox())?.height ?? 0)}px`);
      await art.or(bad).first().scrollIntoViewIfNeeded();
      await s.shot("9_답");
      s.note(`답 글: ${(await art.or(bad).first().innerText()).replace(/\s+/g, " ")}`);
      await s.size("가격 요청 상세");
      s.save();
    });

  const meeting = () => {
    const from = day(7), to = day(1), chief = (contains: string, delayMs: number, reply: object) => ({ agent: "OPERATIONS_MEETING", contains, delayMs, tools: [], reply });
    const all = ["SALES_ANALYST", "OPERATIONS_ASSISTANT", "PRICE_REVIEW", "DAILY_CHECK_EXPLAINER"];
    // 모으기를 먼저 찾게 앞에 둔다. 도우미마다 답하는 시간을 다르게: 부를 때마다 더해지므로 두 번 부르면 두 배
    return [chief("[부분별 답]", 2500, { order: ["OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "PRICE_REVIEW", "SALES_ANALYST"], conflicts: [] }),
      chief("", 1500, { parts: all.map((agent) => ({ agent, question: "맡은 자료를 정리해 주세요." })) }),
      { agent: "SALES_ANALYST", delayMs: 3000, tools: [{ name: "product_stat", args: { from, to, limit: 5 } }], reply: answer("최근 7일 상품별 판매를 모았습니다. 값은 아래 표에 있습니다.", { tables: [{ ref: "r2", title: "", columns: ["styleNo", "soldQty", "salesAmt"], rows: [0, 1, 2] }] }) },
      { agent: "DAILY_CHECK_EXPLAINER", delayMs: 1500, tools: [{ name: "batch_runs" }], reply: answer("밤사이 돈 매일 검증의 결과를 모았습니다.") },
      price(4500)];
  };

  for (const [i, name] of ["아침 회의", "가격 결재 전 회의"].entries())
    test(`무대 회의실 ${i + 1}: ${name}`, async ({ page, admin }) => {
      for (const [job, t] of [["SYS_STAT_DAILY_AGGREGATE", "SYS_STAT_DAILY_MEMBER"], ["PRD_SALES_AGGREGATE", "PRD_SKU_SALES_DAILY_STAT"]] as const) {
        if (sql(`SELECT COUNT(*) FROM ${t}`)[0][0] === "0") await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, {});
        await expect.poll(() => sql(`SELECT COUNT(*) > 0 FROM ${t}`)[0][0], { timeout: 60_000 }).toBe("1");
      }
      scripts(...meeting());
      const s = new Stage(page, `회의실${i + 1}`), main = page.getByRole("main");
      await page.goto(`${ADMIN}/ai/meeting`);
      await page.getByRole("list", { name: "회의 고르기" }).getByRole("button", { name, exact: true }).click();
      await s.shot("0_질문");
      const posted = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith("/api/admin/ai/runs"));
      s.start();
      await page.getByRole("button", { name: "회의 시작" }).click();
      const run = (await (await posted).json()) as { runNo: string };
      s.note(`접수 ${JSON.stringify(run).slice(0, 160)}`);
      // 관제를 다른 창에 함께 띄운다: 도는 동안의 나무
      const ops = await page.context().newPage();
      await ops.setViewportSize(STAGE);
      void ops.goto(`${ADMIN}/ops-center/ai/${run.runNo}`);
      const report = page.locator("section", { has: page.getByRole("heading", { name: /^종합 보고서/ }) }).last();
      let opsShots = 0;
      await s.watch(async () => {
        if (opsShots < 4 && Number(s.sec()) > 3 + opsShots * 3) { opsShots++; await s.shot(`관제_도는중${opsShots}`, ops); s.note(`관제: ${(await ops.getByRole("main").innerText()).replace(/\s+/g, " ").slice(0, 420)}`); }
        const members = await main.getByRole("listitem").filter({ has: page.getByRole("heading", { level: 3 }) }).getByRole("heading", { level: 3 }).allInnerTexts();
        return `${(await main.getByRole("status").allInnerTexts()).join(" / ")} | ${members.join(", ")}`;
      }, async () => (await report.count()) > 0 || (await main.getByRole("alert").count()) > 0);
      const at = await report.boundingBox();
      s.note(`보고서 자리 y=${Math.round(at?.y ?? -1)} 높이 ${Math.round(at?.height ?? 0)}`);
      await s.shot("8_끝난직후");
      await report.scrollIntoViewIfNeeded().catch(() => {});
      await s.shot("9_보고서");
      await s.shot("9_전체", page, true);
      s.note(`보고서 글: ${(await main.innerText()).replace(/\s+/g, " ")}`);
      await s.size("회의실");
      await ops.waitForTimeout(3000);
      await s.shot("관제_끝", ops);
      await s.shot("관제_끝_전체", ops, true);
      const lane = ops.getByRole("heading", { name: "호출 순서" });
      await lane.scrollIntoViewIfNeeded();
      s.note(`관제의 나무 자리 y=${Math.round(await lane.evaluate((e) => e.getBoundingClientRect().top + scrollY))}`);
      await lane.evaluate((e) => e.scrollIntoView({ block: "start" }));
      await s.shot("관제_나무", ops);
      s.note(`관제 끝: ${(await ops.getByRole("main").innerText()).replace(/\s+/g, " ").slice(0, 1500)}`);
      await s.size("관제", ops);
      s.save();
      await ops.close();
    });

  test("무대 자료: 시연에 필요한 것이 데모 DB에 있는지", async () => {
    const show = (name: string, q: string) => console.log(`FACT|${name}|${sql(q).map((r) => r.join(" ")).join(" / ") || "(없음)"}`);
    show("결재 대기", "SELECT r.PRICE_CHANGE_REQUEST_NO, r.PRICE_CHANGE_TITLE_NM, r.REQUEST_MAX_DISCOUNT_RT FROM PRD_PRICE_CHANGE_REQUEST r WHERE r.PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND r.REVOKED_AT IS NULL");
    show("최근 7일 상품 판매 위 3", `SELECT s.STYLE_NO, SUM(d.ORDER_QTY), SUM(d.ORDER_AMT) FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s USING (STYLE_ID) WHERE d.SALES_DT BETWEEN '${day(7)}' AND '${day(1)}' GROUP BY s.STYLE_NO ORDER BY 2 DESC, 3 DESC LIMIT 3`);
    show("배치 실행", "SELECT BATCH_RUN_STATUS_CD, COUNT(*) FROM SYS_BATCH_RUN GROUP BY 1");
    show("현재고 0", "SELECT COUNT(*) FROM INV_STOCK WHERE NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY <= 0");
  });
}
