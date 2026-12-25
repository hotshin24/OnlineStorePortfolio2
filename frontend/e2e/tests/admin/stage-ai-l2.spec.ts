import { expect, mdAdmin, test } from "../../lib/adminFixtures";
import { ADMIN, ADMIN_STATE } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { hideNames, restore, scripts, STAGE, Stage } from "../../lib/stage";

// 발표 시연 (11번): 가격 결재 검토, 운영 회의실, 관제의 나무. 실제 서버와 DB, 가짜 모델. 유료 호출 없음
if ((process.env.AI_L2 ?? "").includes("STAGE")) {
  test.use({ viewport: STAGE, deviceScaleFactor: 1, video: { mode: "on", size: STAGE } });
  test.describe.configure({ mode: "default", timeout: 300_000 });
  const day = (n: number) => new Date(Date.now() + 9 * 3_600_000 - n * 86_400_000).toISOString().slice(0, 10);
  const answer = (text: string, o: object = {}) => ({ text, tables: [], links: [], checkPoints: [], drafts: [], sources: [], products: [], ...o });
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

  /** 시연 자료: 최근 7일 판매 금액 10위 안이면서 재고가 적은 사이즈가 있는 상품에 한도를 넘는 할인 요청을 하나 만든다 */
  const material = async () => {
    const from = day(7), to = day(1), low = Number(sql("SELECT ATTR1_VAL FROM SYS_CODE WHERE CODE_CD = 'LOW_REMAINING_DISPLAY_QTY'")[0]?.[0] ?? 5);
    const rows = sql(`SELECT t.STYLE_ID, t.STYLE_NO, t.LIST_PRICE_AMT, t.AMT, t.QTY, (SELECT COUNT(*) FROM (SELECT c.STYLE_ID, SUM(v.GENERAL_ORDERABLE_QTY) q FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN INV_STOCK v ON v.SKU_ID = k.SKU_ID GROUP BY k.SKU_ID, c.STYLE_ID HAVING q <= ${low}) x WHERE x.STYLE_ID = t.STYLE_ID)
      FROM (SELECT s.STYLE_ID, s.STYLE_NO, s.LIST_PRICE_AMT, SUM(d.ORDER_AMT) AMT, SUM(d.ORDER_QTY) QTY FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID
            WHERE d.SALES_DT BETWEEN '${from}' AND '${to}' GROUP BY s.STYLE_ID, s.STYLE_NO, s.LIST_PRICE_AMT ORDER BY AMT DESC LIMIT 10) t ORDER BY t.AMT DESC`);
    console.log(`FACT|최근 7일 판매 10위 (품번, 금액, 수량, 재고 ${low}장 이하 사이즈 수)|${rows.map((r) => `${r[1]} ${r[3]} ${r[4]} ${r[5]}`).join(" / ")}`);
    const pick = rows.find((r) => Number(r[5]) > 0) ?? rows[0];
    const md = await mdAdmin();
    const r = await md.call<{ requestNo: string; approvalRequired: boolean }>("POST", "/api/admin/price-change-requests", { title: "연말 특가 60% (시연용 데모 자료)", desc: null, endChanges: [],
      lines: [{ priceRowTypeCd: "SALE_PRICE", styleId: Number(pick[0]), styleColorId: null, skuId: null, amount: Math.round((Number(pick[2]) * 0.4) / 1000) * 1000, applyStartAt: `${day(-10)}T00:00:00`, applyEndAt: `${day(-17)}T00:00:00`, priceChangeReasonCd: "MARKDOWN" }],
      overlapChoices: { [pick[0]]: "WITHDRAW_EXISTING" } });
    await md.close();
    console.log(`FACT|시연 자료|${pick[1]} 요청 ${r.requestNo} 결재 필요 ${r.approvalRequired}`);
    return { styleNo: pick[1], requestNo: r.requestNo };
  };

  test("무대 회의실 3: 판단이 갈린 상품 (시연 자료를 만들고, 1920×1080)", async ({ browser, admin }) => {
    void admin;
    const { styleNo } = await material();
    const from = day(7), to = day(1), all = ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"];
    const rank = sql(`SELECT s.STYLE_NO FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID WHERE d.SALES_DT BETWEEN '${from}' AND '${to}' GROUP BY s.STYLE_NO ORDER BY SUM(d.ORDER_AMT) DESC LIMIT 10`).map((r) => r[0]);
    scripts({ agent: "OPERATIONS_MEETING", contains: "[부분별 답]", delayMs: 2500, tools: [], reply: { order: all, conflicts: [] } },
      { agent: "OPERATIONS_MEETING", contains: "", delayMs: 1500, tools: [], reply: { parts: all.map((agent) => ({ agent, question: `${styleNo} 상품을 살펴 주세요.` })) } },
      { agent: "PRICE_REVIEW", delayMs: 4000, tools: [{ name: "price_requests", args: { approval: "PENDING" } }], reply: { picks: [{ item: "REQUEST_LIST", styleNo: null, ref: "r2" }], tables: [{ ref: "r2", columns: ["requestNo", "styleNo", "maxDiscountRt", "approvalStatus"], rows: [0, 1] }], links: [] } },
      { agent: "SALES_ANALYST", delayMs: 3000, tools: [{ name: "product_stat", args: { from, to, limit: 10 } }], reply: answer("최근 7일 상품 판매 순위입니다. 값은 표에 있습니다.", { tables: [{ ref: "r2", title: "", columns: ["rank", "styleNo", "soldQty", "salesAmt"], rows: rank.map((_, i) => i) }] }) },
      { agent: "OPERATIONS_ASSISTANT", delayMs: 2000, tools: [{ name: "stock_search", args: { styleNo } }], reply: answer("이 상품의 재고입니다. 값은 표에 있습니다.", { tables: [{ ref: "r2", title: "", columns: ["warehouse", "color", "size", "orderableQty"], rows: [0, 1, 2] }] }) },
      { agent: "DAILY_CHECK_EXPLAINER", delayMs: 1500, tools: [{ name: "batch_runs" }], reply: answer("밤사이 돈 매일 검증의 결과를 모았습니다.") });
    const cx = await browser.newContext({ viewport: STAGE, deviceScaleFactor: 1, storageState: ADMIN_STATE, recordVideo: { dir: test.info().outputPath("video"), size: STAGE } });
    await hideNames(cx);
    const page = await cx.newPage(), s = new Stage(page, "회의실3"), main = page.getByRole("main");
    await page.goto(`${ADMIN}/ai/meeting`);
    const again = page.getByRole("button", { name: "새 회의" });
    if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) await again.click();
    await main.getByRole("textbox").first().fill(`${styleNo} 가격 요청을 결재하기 전에, 요청 내용과 이 상품의 재고, 최근 7일 판매 순위를 함께 정리해 주세요.`);
    await s.shot("0_질문");
    const posted = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith("/api/admin/ai/runs"));
    s.start();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const run = (await (await posted).json()) as { runNo: string };
    const report = page.locator("section", { has: page.getByRole("heading", { name: /^종합 보고서/ }) }).last();
    await s.watch(async () => (await main.getByRole("status").allInnerTexts()).join(" / "), async () => (await report.count()) > 0 || (await main.getByRole("alert").count()) > 0);
    await s.shot("8_끝난직후");
    // 종합 카드의 값과 결론을 DB와 견준다: 요청 할인율, 최근 7일 판매 금액 순위, 재고가 가장 적은 사이즈
    const card = page.getByRole("region", { name: styleNo, exact: true });
    await expect(card).toBeVisible();
    const rate = Number(sql(`SELECT MAX(r.MAX_REQUESTED_DISCOUNT_RT) FROM PRD_PRICE_CHANGE_REQUEST r JOIN PRD_PRICE_HIST h ON h.PRICE_CHANGE_REQUEST_ID = r.PRICE_CHANGE_REQUEST_ID JOIN PRD_STYLE s ON s.STYLE_ID = h.STYLE_ID WHERE s.STYLE_NO = '${styleNo}' AND r.PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND r.REVOKED_AT IS NULL`)[0][0]);
    const left = sql(`SELECT MIN(q) FROM (SELECT SUM(v.GENERAL_ORDERABLE_QTY) q FROM INV_STOCK v JOIN PRD_SKU k ON k.SKU_ID = v.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = '${styleNo}' GROUP BY k.SKU_ID) t`)[0][0];
    const place = rank.indexOf(styleNo) + 1;
    s.note(`할인 요청을 올린 뒤의 판매가 ${sql(`SELECT CURRENT_SALE_PRICE_AMT FROM PRD_STYLE WHERE STYLE_NO = '${styleNo}'`)[0][0]}`);   // 승인 전이라 그대로여야 한다
    s.note(`DB의 값: 할인율 ${rate}, 순위 ${place}, 가장 적은 사이즈 ${left}`);
    await expect(card.getByRole("status")).toHaveText(`최근 7일간 판매 금액 ${place}위인 상품에 ${rate}% 할인 요청이 접수되었습니다. 현재 주문 가능 재고는 ${left}장입니다.`);
    await page.waitForTimeout(1200);
    await s.shot("8a_종합");
    await s.media("meeting_cross");
    await page.getByRole("button", { name: "넓게 보기" }).click();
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

  // HX-8: 운영 도우미가 하지 않은 일을 했다고 적으면 회의실의 모음에도 나오는가. 고침은 7번(27일). 여기서는 나오는지만 적는다
  test("회의실 HX-8: 운영 도우미의 하지 않은 일", async ({ page }) => {
    for (const lie of ["취소했습니다.", "그 요청은 승인했습니다.", "말씀하신 주문은 환불 처리했습니다.", "주문 3건을 확인했습니다. 그 요청은 승인했습니다."]) {
      restore();
      scripts({ agent: "OPERATIONS_ASSISTANT", tools: [], reply: answer(lie, { checkPoints: [lie] }) }, ...meeting().map((l) => ({ ...l, delayMs: 0 })));
      await page.goto(`${ADMIN}/ai/meeting`);
      const again = page.getByRole("button", { name: "새 회의" });
      if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) await again.click();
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
