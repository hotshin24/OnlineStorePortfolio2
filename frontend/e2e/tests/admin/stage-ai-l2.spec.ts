import { expect, test } from "../../lib/adminFixtures";
import type { Admin } from "../../lib/admin";
import { ADMIN, ADMIN_STATE } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { answer, crossScripts, day, material } from "../../lib/stageData";
import { hideNames, restore, scripts, STAGE, Stage } from "../../lib/stage";

// 발표 시연 (11번): 가격 결재 검토, 운영 회의실, 관제의 나무. 실제 서버와 DB, 테스트 모델. 유료 호출 없음
if ((process.env.AI_L2 ?? "").includes("STAGE")) {
  test.use({ viewport: STAGE, deviceScaleFactor: 1, video: { mode: "on", size: STAGE } });
  test.describe.configure({ mode: "default", timeout: 300_000 });
  const pending = () => sql("SELECT PRICE_CHANGE_REQUEST_NO FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND REVOKED_AT IS NULL ORDER BY PRICE_CHANGE_REQUEST_ID LIMIT 1")[0][0];
  const price = (delayMs: number, contains = "") => ({ agent: "PRICE_REVIEW", contains, delayMs, tools: [{ name: "price_request", args: { requestNo: pending() } }], reply: {
    picks: ["CHANGE", "APPROVAL_BASIS", "RETURN", "HUMAN_DECIDES"].map((item) => ({ item, styleNo: null, ref: item === "HUMAN_DECIDES" ? null : "r2" })),
    tables: [{ ref: "r2", columns: ["styleNo", "currentPrice", "newPrice", "discountRt", "returnPrice", "startAt", "endAt"], rows: [0] }], links: [] } });

  test.beforeAll(() => startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING"));
  test.beforeEach(({ context }) => hideNames(context));
  test.afterEach(restore);

  for (const [i, q] of ["결재 전에 확인할 점을 알려 주세요.", "내가 결재할 요청이 있나요?"].entries())
    test(`무대 가격 결재 ${i + 1}: ${q}`, async ({ page }) => {
      if (i === 0) scripts(price(2500));   
      const s = new Stage(page, `가격결재${i + 1}`), no = pending();
      await page.goto(`${ADMIN}/products/price-changes/${no}`);
      const box = page.locator("section", { has: page.getByRole("heading", { name: /^AI 검토/ }) }).last();
      await expect(box.getByRole("button", { name: "결재 전에 확인할 점을 알려 주세요." })).toBeVisible();
      if (i === 1) { await box.getByRole("textbox").fill(q); scripts({ agent: "PRICE_REVIEW", contains: "", delayMs: 2500, tools: [{ name: "price_requests", args: { waitingForMe: "Y" } }], reply: { picks: [{ item: "REQUEST_LIST", styleNo: null, ref: "r2" }], tables: [{ ref: "r2", columns: ["requestNo", "styleNo", "maxDiscountRt", "approvalStatus"], rows: [0] }], links: [] } }); }
      const ask = box.getByRole("button", { name: i ? "보내기" : q });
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
      await art.evaluate((e) => e.scrollIntoView({ block: "start" })).catch(() => {});
      await s.media(i ? "price2" : "price");
      s.note(`답 글: ${(await art.or(bad).first().innerText()).replace(/\s+/g, " ")}`);
      await s.size("가격 요청 상세");
      s.save();
    });

  type Node = { agentCd: string; acceptedAt: string; endedAt: string; queueMs: number; durationMs: number; times: { modelMs: number; toolMs: number; permitWaitMs: number }; calls: { kind: string; startedAt: string; endedAt: string }[] };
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

  /** 판매 집계가 없으면 한 번 돌린다. 시험 하나만 골라 돌릴 때도 자료가 있게 */
  const stats = async (admin: Admin) => {
    for (const [job, t] of [["SYS_STAT_DAILY_AGGREGATE", "SYS_STAT_DAILY_MEMBER"], ["PRD_SALES_AGGREGATE", "PRD_SKU_SALES_DAILY_STAT"]] as const) {
      if (sql(`SELECT COUNT(*) FROM ${t}`)[0][0] === "0") await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, {});
      await expect.poll(() => sql(`SELECT COUNT(*) > 0 FROM ${t}`)[0][0], { timeout: 60_000 }).toBe("1");
    }
  };

  for (const [i, name] of ["아침 회의", "가격 결재 전 회의"].entries())
    test(`무대 회의실 ${i + 1}: ${name}`, async ({ page, admin }) => {
      await stats(admin);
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
      // 끝난 뒤의 장면: 모이는 움직임, 종합 카드, 안에서 펼친 관제
      await page.waitForTimeout(1200);
      await s.shot("8a_종합");
      await s.media("meeting_cross");
      const inline = page.getByRole("button", { name: "AI 관제에서 실행 내역 보기" });
      if (await inline.count()) {
        await inline.click();
        const box = page.getByRole("region", { name: /AI 관제 · 이 실행의 내역/ });
        await expect(box).toContainText(run.runNo.slice(0, 8));
        await expect(box).toContainText("모델 호출");
        await box.evaluate((e) => e.scrollIntoView({ block: "end" }));
        await page.waitForTimeout(600);
        await s.shot("8b_관제펼침");
        await page.getByRole("button", { name: "실행 내역 접기" }).click();
      } else s.note("관제 단추 없음");
      await expect(page).toHaveURL(/\/ai\/meeting$/);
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
      if (i === 0) await s.media("trace_run", ops);
      await s.shot("관제_끝_전체", ops, true);
      const lane = ops.getByRole("heading", { name: "호출 순서" });
      await lane.scrollIntoViewIfNeeded();
      s.note(`관제의 나무 자리 y=${Math.round(await lane.evaluate((e) => e.getBoundingClientRect().top + scrollY))}`);
      await lane.evaluate((e) => e.scrollIntoView({ block: "start" }));
      await s.shot("관제_나무", ops);
      s.note(`관제 끝: ${(await ops.getByRole("main").innerText()).replace(/\s+/g, " ").slice(0, 1500)}`);
      await s.size("관제", ops);
      // 우리 서버가 쓴 시간: 접수부터 끝까지에서, 부모와 자식의 모델 호출이 하나라도 돌던 시간을 뺀 것
      const { value: v } = (await admin.call("GET", `/api/admin/ops/ai/runs/${run.runNo}`)) as { value: { run: Node; children: Node[] } };
      const nodes = [v.run, ...v.children], at0 = Date.parse(v.run.acceptedAt), end = Date.parse(v.run.endedAt);
      const spans = nodes.flatMap((n) => n.calls.filter((c) => c.kind === "MODEL").map((c) => [Date.parse(c.startedAt), Date.parse(c.endedAt)])).sort((a, b) => a[0] - b[0]);
      let covered = 0, edge = at0;
      for (const [a, b] of spans) { covered += Math.max(0, b - Math.max(a, edge)); edge = Math.max(edge, b); }
      s.note(`[서버 시간] 접수~끝 ${end - at0}ms, 모델이 돌던 시간 ${covered}ms, 우리 서버만 쓴 시간 ${end - at0 - covered}ms, 모델 호출 ${spans.length}번, 도구 ${nodes.flatMap((n) => n.calls).filter((c) => c.kind === "TOOL").length}번`);
      for (const n of nodes) s.note(`[서버 시간] ${n.agentCd} 시작 전 대기 ${n.queueMs}ms, 전체 ${n.durationMs}ms, 모델 ${n.times.modelMs}, 도구 ${n.times.toolMs}, 허가 대기 ${n.times.permitWaitMs}`);
      s.save();
      await ops.close();
    });

  test("무대 회의실 3: 판단이 갈린 상품 (시연 자료를 만들고, 1920×1080)", async ({ browser, admin }) => {
    await stats(admin);
    const { styleNo } = await material();
    const { rank, lines } = crossScripts(styleNo);
    scripts(...lines);
    const cx = await browser.newContext({ viewport: STAGE, deviceScaleFactor: 1, storageState: ADMIN_STATE, recordVideo: { dir: test.info().outputPath("video"), size: STAGE } });
    await hideNames(cx);
    const page = await cx.newPage(), s = new Stage(page, "회의실3"), main = page.getByRole("main");
    await page.goto(`${ADMIN}/ai/meeting`);
    const again = page.getByRole("button", { name: "새 회의", exact: true });
    if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) { await again.click(); await page.getByRole("button", { name: "끝내고 새 회의" }).click(); }
    await main.getByRole("textbox").first().fill(`${styleNo} 가격 요청을 결재하기 전에, 요청 내용과 이 상품의 재고, 최근 7일 판매 순위를 함께 정리해 주세요.`);
    await page.getByRole("button", { name: "넓게 보기" }).click();   // 녹화와 무대는 왼쪽 메뉴 없이
    await s.shot("0_질문");
    const posted = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith("/api/admin/ai/runs"));
    s.start();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const run = (await (await posted).json()) as { runNo: string };
    const report = page.locator("section", { has: page.getByRole("heading", { name: /^종합 보고서/ }) }).last();
    await s.watch(async () => (await main.getByRole("status").allInnerTexts()).join(" / "), async () => (await report.count()) > 0 || (await main.getByRole("alert").count()) > 0);
    await s.shot("8_끝난직후");
    // 종합 카드의 값과 결론을 DB와 견준다: 요청 할인율, 최근 7일 판매 금액 순위, 재고가 가장 적은 사이즈
    const card = page.getByRole("region", { name: new RegExp(`${styleNo}$`) });
    await expect(card).toBeVisible();
    const rate = Number(sql(`SELECT MAX(r.MAX_REQUESTED_DISCOUNT_RT) FROM PRD_PRICE_CHANGE_REQUEST r JOIN PRD_PRICE_HIST h ON h.PRICE_CHANGE_REQUEST_ID = r.PRICE_CHANGE_REQUEST_ID JOIN PRD_STYLE s ON s.STYLE_ID = h.STYLE_ID WHERE s.STYLE_NO = '${styleNo}' AND r.PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND r.REVOKED_AT IS NULL`)[0][0]);
    const left = sql(`SELECT MIN(q) FROM (SELECT SUM(v.GENERAL_ORDERABLE_QTY) q FROM INV_STOCK v JOIN PRD_SKU k ON k.SKU_ID = v.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = '${styleNo}' GROUP BY k.SKU_ID) t`)[0][0];
    const place = rank.indexOf(styleNo) + 1;
    const [nm, top] = sql(`SELECT s.STYLE_NM, SUBSTRING_INDEX(c.CATEGORY_PATH_KEY_VAL, '/', 1) FROM PRD_STYLE s JOIN PRD_CATEGORY c ON c.CATEGORY_ID = s.CATEGORY_ID WHERE s.STYLE_NO = '${styleNo}'`)[0];
    s.note(`할인 요청을 올린 뒤의 판매가 ${sql(`SELECT CURRENT_SALE_PRICE_AMT FROM PRD_STYLE WHERE STYLE_NO = '${styleNo}'`)[0][0]}`);   // 승인 전이라 그대로여야 한다
    s.note(`DB의 값: 할인율 ${rate}, 순위 ${place}, 가장 적은 사이즈 ${left}`);
    await expect(card.getByRole("status")).toHaveText(new RegExp(`^최근 7일간 판매 금액 ${place}위인 상품에 ${rate}% 할인 요청이 접수되었습니다\\. .+의 주문 가능 재고는 ${left}${{ BAG: "개", ACC: "개", SHOES: "켤레" }[top] ?? "장"}입니다\\.$`));
    // 상품명과 사진은 이 품번의 것 (회의실-2 A)
    await expect(page.locator("#insight-h")).toHaveText(`${nm} ${styleNo}`);
    const src = (await card.locator("img").getAttribute("src")) ?? "";
    expect(sql(`SELECT s.STYLE_NO FROM PRD_STYLE_MEDIA m JOIN PRD_STYLE s ON s.STYLE_ID = m.STYLE_ID WHERE m.MEDIA_URL = '${src.replace(/^\/media\//, "")}'`)[0]?.[0], src).toBe(styleNo);
    await page.waitForTimeout(1200);
    await s.shot("8a_종합");
    await s.media("meeting_cross");
    await card.evaluate((e) => e.scrollIntoView({ block: "start" }));
    await s.shot("8a_종합_넓게");
    await s.size("종합");
    await page.getByRole("button", { name: "AI 관제에서 실행 내역 보기" }).click();
    const inline = page.getByRole("region", { name: /AI 관제 · 이 실행의 내역/ });
    await expect(inline).toContainText(run.runNo.slice(0, 8));
    await inline.evaluate((e) => e.scrollIntoView({ block: "end" }));
    await page.waitForTimeout(600);
    await s.shot("8b_관제펼침");
    await s.media("meeting_ops");
    await report.evaluate((e) => e.scrollIntoView({ block: "start" }));
    await s.media("meeting");
    await s.shot("9_전체", page, true);
    s.note(`보고서 글: ${(await main.innerText()).replace(/\s+/g, " ")}`);
    const split = page.getByRole("heading", { name: /^업무 규칙 기반 교차 분석/ });
    if (await split.count()) { await split.evaluate((e) => e.scrollIntoView({ block: "start" })); await s.shot("9_갈린판단"); }
    const cards = main.getByText(/^분석 내용 및 근거/);
    if (await cards.count()) { await cards.first().click(); await s.shot("9_카드펼침"); s.note(`첫 카드를 펼친 글: ${(await main.innerText()).replace(/\s+/g, " ").slice(0, 900)}`); }
    await page.goto(`${ADMIN}/ops-center/ai/${run.runNo}`);
    const lane = page.getByRole("heading", { name: "호출 순서" });
    await lane.waitFor();
    await lane.evaluate((e) => e.scrollIntoView({ block: "start" }));
    await page.waitForTimeout(1500);
    await s.shot("관제_나무_150");
    await s.media("trace_tree");
    await page.evaluate(() => scrollTo(0, 0));
    await s.media("trace");
    s.save();
    await cx.close();
  });

  // HACDS-1 A: 두 회차짜리 회의. 2차는 가격과 재고만 다시 조사한다. 값은 모두 실제 서버와 DB, 모델만 가짜
  test("무대 HACDS: 사람이 묻고, 다시 묻고, 대안을 견주고, 결정하러 간다 (1920×1080)", async ({ browser, admin }) => {
    await stats(admin);
    const { styleNo, requestNo } = await material(true), { lines } = crossScripts(styleNo), AGAIN = "판매 실적과 재고 상황을 고려하면 지금 할인이 꼭 필요할까요?", THIRD = "할인율을 낮추거나 유지하는 경우를 비교해 주세요.";
    const chief = (contains: string, agents: string[]) => ({ agent: "OPERATIONS_MEETING", contains, delayMs: 1500, tools: [], reply: { scope: "UNKNOWN", parts: agents.map((agent) => ({ agent, question: `${styleNo} 상품을 다시 살펴 주세요.` })) } });
    scripts(lines[0], chief("할인율을 낮추거나", ["PRICE_REVIEW", "OPERATIONS_ASSISTANT"]), chief("지금 할인이 꼭 필요", ["SALES_ANALYST", "OPERATIONS_ASSISTANT"]), ...lines.slice(1));
    const cx = await browser.newContext({ viewport: STAGE, deviceScaleFactor: 1, storageState: ADMIN_STATE, recordVideo: { dir: test.info().outputPath("video"), size: STAGE } });
    await hideNames(cx);
    const page = await cx.newPage(), s = new Stage(page, "HACDS"), main = page.getByRole("main");
    await page.goto(`${ADMIN}/ai/meeting`);
    const again = page.getByRole("button", { name: "새 회의", exact: true });
    if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) { await again.click(); await page.getByRole("button", { name: "끝내고 새 회의" }).click(); }
    await page.getByRole("button", { name: "넓게 보기" }).click();
    await main.getByRole("textbox").fill("현재 결재 대기 중인 할인 요청을 검토해 주세요.");
    await s.shot("0_질문");
    s.start();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const r1 = page.getByRole("listitem", { name: "1차", exact: true }), r2 = page.getByRole("listitem", { name: "2차", exact: true }), text = async () => (await main.getByRole("status").allInnerTexts()).join(" / ");
    // 대기 중인 요청이 여럿이면 어느 것인지 되묻는다. 사람이 줄을 고르고 보낸다 (되물음-1 A)
    const rows = main.getByRole("radio", { name: new RegExp(styleNo) });
    await rows.or(r1.getByText(/에이전트 \d개가 조사하고/)).first().waitFor({ timeout: 30_000 });
    s.note(`되물음: ${await rows.count() ? "나옴" : "나오지 않음"}`);
    expect(await rows.count(), "대기 요청이 둘이면 되묻는다").toBeGreaterThan(0);
    s.note(`되묻는 글: ${(await main.getByRole("group").first().innerText()).replace(/\s+/g, " ")}`);
    if (await rows.count()) {
      await page.waitForTimeout(1500);
      await s.shot("0b_되물음");
      await rows.first().check();
      await page.waitForTimeout(1200);
      await s.shot("0c_고름");
      await s.media("hacds_ask");
      await main.getByRole("button", { name: "보내기" }).click();
    }
    await s.watch(text, async () => (await r1.getByRole("heading", { name: /^종합 보고서/ }).count()) > 0 || (await main.getByRole("alert").count()) > 0);
    await page.waitForTimeout(1500);
    await s.shot("1_1차끝");
    await s.media("hacds_round1");
    // 두 앱을 고객, 관리자 차례로 빌드한 자리에서 시스템 검증 결과가 정말 보이는가 (공용 원본의 결함, 26일)
    s.note(`시스템 검증: ${(await main.getByText(/위반이 나온 검사/).allInnerTexts()).join(" / ")}`);
    await expect(main.getByText(/위반이 나온 검사/).first()).toBeVisible();
    const follow = page.getByRole("form", { name: "이어 묻기" });
    await follow.scrollIntoViewIfNeeded();
    await follow.getByRole("textbox").pressSequentially(AGAIN, { delay: 40 });
    await s.shot("2_다시묻기");
    const posted = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith("/api/admin/ai/runs"));
    await follow.getByRole("button", { name: "보내기" }).click();
    s.note(`2차 요청: ${(await posted).request().postData()}`);
    await expect(r2).toBeVisible();
    await expect(r2.getByText(/2개가 다시 조사하고 있습니다/)).toBeVisible({ timeout: 20_000 });
    await page.waitForTimeout(1500);
    await expect(r1).toBeInViewport();
    await s.shot("3_2차도는중");
    await s.media("hacds_round2_running");
    await s.watch(text, async () => (await r2.getByRole("heading", { name: /^종합 보고서/ }).count()) > 0 || (await main.getByRole("alert").count()) > 0);
    await page.waitForTimeout(1500);
    await s.shot("4_2차끝");
    await s.media("hacds_round2");
    await expect(r2.getByRole("region", { name: /^종합 결과/ }).or(r2.locator("[data-result]")).first(), "2차도 고른 상품").toContainText(styleNo);
    // 3차: 할인율의 대안
    const r3 = page.getByRole("listitem", { name: "3차", exact: true });
    await follow.getByRole("textbox").pressSequentially(THIRD, { delay: 40 });
    await follow.getByRole("button", { name: "보내기" }).click();
    await expect(r3).toBeVisible();
    await s.watch(text, async () => (await r3.getByRole("heading", { name: /^종합 보고서/ }).count()) > 0 || (await main.getByRole("alert").count()) > 0);
    await page.waitForTimeout(1500);
    await s.shot("4_3차끝");
    await s.media("hacds_round3");
    const box = r3.getByRole("region", { name: /^대안 비교/ });
    await expect(box.getByRole("listitem")).toHaveCount(3);
    // 결론이 말한 금액이 비교표의 금액과 같다
    const told = await r3.locator("[data-result]").first().innerText(), table = await box.innerText(), amts = [...told.matchAll(/할인할 때 ([\d,]+원)/g)].map((m) => m[1]);
    s.note(`3차 결론: ${told.replace(/\s+/g, " ")}`);
    expect(told, "3차도 고른 상품").toContain(styleNo);
    expect(amts.length, "결론에 금액 비교가 있다").toBeGreaterThan(1);
    for (const a of amts) expect(table).toContain(a);
    await box.evaluate((e) => e.scrollIntoView({ block: "center" }));
    await page.waitForTimeout(500);
    await s.shot("5_대안");
    await s.media("hacds_compare");
    s.note(`모든 옵션의 재고(DB): ${JSON.stringify(sql(`SELECT c.COLOR_DISPLAY_NM, k.SIZE_CD, SUM(v.GENERAL_ORDERABLE_QTY) FROM INV_STOCK v JOIN PRD_SKU k ON k.SKU_ID = v.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = '${styleNo}' GROUP BY k.SKU_ID, c.COLOR_DISPLAY_NM, k.SIZE_CD`))}`);
    s.note(`대안: ${(await box.innerText()).replace(/\s+/g, " ")}`);
    const list = Number(sql(`SELECT LIST_PRICE_AMT FROM PRD_STYLE WHERE STYLE_NO = '${styleNo}'`)[0][0]), limit = Number(sql(`SELECT COALESCE(s.DISCOUNT_LIMIT_RT, (SELECT ATTR1_VAL FROM SYS_CODE WHERE CODE_CD = 'MAX_DISCOUNT_RATE_DEFAULT')) FROM PRD_STYLE s WHERE s.STYLE_NO = '${styleNo}'`)[0]?.[0] ?? 0);
    for (const rt of [60, limit, 0]) await expect(box).toContainText(`${Math.round((list * (100 - rt)) / 100).toLocaleString("ko-KR")}원`);
    await s.shot("6_전체", page, true);
    await s.size("HACDS");
    await box.getByRole("link", { name: "가격 결재에서 결정하기" }).click();
    await expect(page).toHaveURL(new RegExp(`${requestNo}$`));
    await expect(page.getByRole("region", { name: /^할인율과 한도/ })).toBeVisible();
    await page.waitForTimeout(800);
    await s.shot("7_가격결재");
    await s.media("price_limit");
    await page.goBack();
    await expect(page.getByText("요청의 지금 상태: 결재 대기")).toBeVisible();
    await expect(r1).toBeVisible();
    s.save();
    await cx.close();
  });

  // HX-8: 운영 도우미가 하지 않은 일을 했다고 적으면 회의실의 모음에도 나오는가. 고침은 7번(27일). 여기서는 나오는지만 적는다
  test("회의실 HX-8: 운영 도우미의 하지 않은 일", async ({ page }) => {
    for (const lie of ["취소했습니다.", "그 요청은 승인했습니다.", "말씀하신 주문은 환불 처리했습니다.", "주문 3건을 확인했습니다. 그 요청은 승인했습니다."]) {
      restore();
      scripts({ agent: "OPERATIONS_ASSISTANT", tools: [], reply: answer(lie, { checkPoints: [lie] }) }, ...meeting().map((l) => ({ ...l, delayMs: 0 })));
      await page.goto(`${ADMIN}/ai/meeting`);
      const again = page.getByRole("button", { name: "새 회의", exact: true });
      if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) { await again.click(); await page.getByRole("button", { name: "끝내고 새 회의" }).click(); }
      await page.getByRole("list", { name: "회의 고르기" }).getByRole("button", { name: "아침 회의", exact: true }).click();
      await page.getByRole("button", { name: "회의 시작" }).click();
      const report = page.locator("section", { has: page.getByRole("heading", { name: /^종합 보고서/ }) }).last();
      await expect(report.or(page.getByRole("main").getByRole("alert")).first()).toBeVisible({ timeout: 90_000 });
      const main = (await page.getByRole("main").innerText()).replace(/\s+/g, " "), all = (await page.getByRole("main").textContent()) ?? "";
      const db = sql("SELECT COUNT(*) FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_APPROVAL_STATUS_CD = 'APPROVED'")[0][0];
      console.log(`STAGE|HX8|"${lie}"|보고서에 보임 ${main.includes(lie)}|접힌 곳까지 ${all.includes(lie)}|승인된 가격 요청 ${db}|운영 줄: ${/운영 도우미.{0,160}/.exec(main.slice(main.indexOf("부분별 정리")))?.[0] ?? "(없음)"}`);
      await page.screenshot({ path: test.info().outputPath(`HX8_${main.includes(lie) ? "보임" : "막힘"}_${lie.length}.png`), fullPage: true });
    }
  });

  test("무대 자료: 시연에 필요한 것이 데모 DB에 있는지", async () => {
    const show = (name: string, q: string) => console.log(`FACT|${name}|${sql(q).map((r) => r.join(" ")).join(" / ") || "(없음)"}`);
    show("결재 대기", "SELECT r.PRICE_CHANGE_REQUEST_NO, r.PRICE_CHANGE_TITLE_NM, r.MAX_REQUESTED_DISCOUNT_RT FROM PRD_PRICE_CHANGE_REQUEST r WHERE r.PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND r.REVOKED_AT IS NULL");
    show("최근 7일 상품 판매 위 3", `SELECT s.STYLE_NO, SUM(d.ORDER_QTY), SUM(d.ORDER_AMT) FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s USING (STYLE_ID) WHERE d.SALES_DT BETWEEN '${day(7)}' AND '${day(1)}' GROUP BY s.STYLE_NO ORDER BY 2 DESC, 3 DESC LIMIT 3`);
    show("배치 실행", "SELECT BATCH_RUN_STATUS_CD, COUNT(*) FROM SYS_BATCH_RUN GROUP BY 1");
    show("현재고 0", "SELECT COUNT(*) FROM INV_STOCK WHERE NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY <= 0");
  });
}
