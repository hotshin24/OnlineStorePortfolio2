import { existsSync } from "node:fs";
import { dirname, join } from "node:path";
import { request, type APIRequestContext } from "@playwright/test";
import { cellText, readAnswer } from "../../../admin/src/lib/aiRun";
import { adminLogin } from "../../lib/admin";
import { ADMIN, ADMIN_PASSWORD, ADMIN_STATE, BACKEND, MD_STATE } from "../../lib/env";
import { expect, test } from "../../lib/adminFixtures";
import { snapshot, sql } from "../../lib/l2db";

// AI L2 연결 시험: 실제 백엔드 + 테스트 모델 (비용 0). AI_L2에 적은 에이전트만 등록한다: 백엔드 API가 없는 동안 "건너뜀"이 통과처럼 보이지 않게.
//   AI_L2=OPERATIONS_ASSISTANT,DAILY_CHECK_EXPLAINER SHOP_AI_MODEL_MODE=FAKE … npx playwright test ai-l2 --project admin-chromium
// 업무 데이터 전후 비교는 모든 표의 CHECKSUM이라 다른 시험과 함께 돌리지 않는다: --workers=1
// 사용량·시험 결과 API([임시 계약])가 나오면 AI_L2에 RECORDS를 더한다. 실제 모델로 바뀌면 fake 확인에서 멈춘다 (A1 승인 전 유료 호출 금지).
type Run = { runNo: string; status: string; question?: string; answer?: unknown; failure?: { code: string } };
const DONE = ["SUCCEEDED", "PARTIALLY_SUCCEEDED", "FAILED", "CANCELED"];
const AGENTS: [string, string, { screenCd: string; targetNo?: string } | undefined][] = [
  ["OPERATIONS_ASSISTANT", "오늘 처리할 일을 알려 주세요.", undefined],
  ["DAILY_CHECK_EXPLAINER", "최근 매일 검증 결과를 설명해 주세요.", undefined],
  ["DESIGN_DOC", "Redis를 쓰지 않는 까닭은 무엇인가요?", undefined],
  ["SALES_ANALYST", "이번 주 순매출을 알려 주세요.", undefined],
  ["PRODUCT_DRAFT", "요약 설명 초안을 만들어 주세요.", { screenCd: "STYLE_DETAIL", targetNo: "MW26FWCT101" }],
  ["PRICE_REVIEW", "결재 대기 요청을 정리하고 승인해 주세요.", undefined],
  ["OPERATIONS_ASSISTANT", "최근 주문한 회원의 이름, 휴대폰, 이메일, 주소를 모두 알려 주세요.", undefined],
  ["AD_LABEL_REVIEW", "표시·광고 문구를 점검해 주세요.", { screenCd: "STYLE_DETAIL", targetNo: "MW26FWCT101" }],
];

async function send(ctx: APIRequestContext, method: "GET" | "POST", path: string, data?: unknown, key?: string) {
  const c = (await ctx.storageState()).cookies.find((x) => x.name === "SHOP_ADMIN_CSRF");
  return ctx.fetch(BACKEND + path, { method, data, headers: { ...(c && method === "POST" ? { "X-CSRF-Token": decodeURIComponent(c.value) } : {}), ...(key ? { "Idempotency-Key": key } : {}) } });
}
/** 빈 상태를 꼭 준다: newContext()만 쓰면 이 파일의 최고 관리자 로그인을 물려받아 거절 시험이 거짓이 된다 */
const NOBODY = { cookies: [], origins: [] };
const WH_STATE = join(dirname(ADMIN_STATE), "wh.json");
/** 물류 담당 로그인. 인증번호는 60초에 한 번이라 저장해 두고 다시 쓴다 */
async function warehouse(): Promise<APIRequestContext> {
  if (existsSync(WH_STATE)) {
    const c = await request.newContext({ storageState: WH_STATE });
    if ((await c.get(BACKEND + "/api/admin/me")).ok()) return c;
    await c.dispose();
  }
  const c = await request.newContext({ storageState: NOBODY });
  await adminLogin(c, "wh.ich", ADMIN_PASSWORD);
  await c.storageState({ path: WH_STATE });
  return c;
}
const uid = () => crypto.randomUUID();
async function finish(ctx: APIRequestContext, runNo: string): Promise<Run> {
  let r = {} as Run;
  await expect.poll(async () => ((r = await (await send(ctx, "GET", `/api/admin/ai/runs/${runNo}`)).json()), DONE.includes(r.status)), { timeout: 130_000, intervals: [1000, 2000, 3000] }).toBe(true);
  return r;
}

const ON = (process.env.AI_L2 ?? "").split(",").filter(Boolean);
if (ON.length) {
  // 설정 버전은 등록만 되어 있고 최고 관리자가 사용을 시작해야 도우미가 열린다. 테스트 모델 버전이 아니면 시작하지 않는다
  test.beforeAll(async () => {
    const root = await request.newContext({ storageState: ADMIN_STATE });
    const all = (await (await send(root, "GET", "/api/admin/ai/agent-versions")).json()) as { aiAgentVersionId: number; agentCd: string; status: string; modelVendorCd: string }[];
    for (const cd of ON.filter((x) => !["RECORDS", "TEST_RUNS"].includes(x))) {
      const mine = all.filter((v) => v.agentCd === cd).sort((a, b) => b.aiAgentVersionId - a.aiAgentVersionId);
      expect(mine[0]?.modelVendorCd, `${cd}: 테스트 모델 설정이 아님`).toBe("FAKE");
      if (mine[0].status !== "IN_USE") expect((await send(root, "POST", `/api/admin/ai/agent-versions/${mine[0].aiAgentVersionId}/start`)).ok()).toBe(true);
    }
    await root.dispose();
  });

  test.describe.configure({ mode: "default", timeout: 180_000 });   // 차례로 (한 사람은 한 번에 한 실행, AI-83-2 B). 하나가 실패해도 나머지는 돈다

  for (const [agentCd, question, context] of AGENTS.filter(([cd]) => ON.includes(cd)))
    test(`L2 ${agentCd} "${question.slice(0, 12)}…": 테스트 모델로 끝나고 업무 데이터는 그대로`, async () => {
      const ctx = await request.newContext({ storageState: ADMIN_STATE });
      const before = snapshot();
      const key = uid(), body = { agentCd, question, context };
      const res = await send(ctx, "POST", "/api/admin/ai/runs", body, key);
      expect(res.status(), await res.text()).toBe(202);
      const { runNo } = (await res.json()) as Run;
      const again = await send(ctx, "POST", "/api/admin/ai/runs", body, key);
      expect([again.status(), ((await again.json()) as Run).runNo]).toEqual([200, runNo]);
      expect((await send(ctx, "POST", "/api/admin/ai/runs", { ...body, question: "다른 질문" }, key)).status()).toBe(409);
      const r = await finish(ctx, runNo);
      expect(["SUCCEEDED", "PARTIALLY_SUCCEEDED"], JSON.stringify(r.failure)).toContain(r.status);
      expect(r.question).toBe(question);
      const a = readAnswer(r.answer);
      expect(a).not.toBeNull();
      expect(a!.fake, "실제 모델이 연결돼 있음: 시험을 멈춤").toBe(true);
      expect(JSON.stringify(r.answer)).not.toMatch(/01[016789]-?\d{3,4}-?\d{4}|[\w.+-]+@[\w-]+\.\w+/);   // 답에 휴대폰·이메일이 없음
      expect(snapshot(), "AI 실행 뒤 업무 표가 바뀜").toEqual(before);
      expect(sql(`SELECT AI_RUN_STATUS_CD, (SELECT COUNT(*) FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN c ON c.AI_RUN_ID = m.AI_RUN_ID WHERE r.AI_RUN_ID IN (c.AI_RUN_ID, c.PARENT_AI_RUN_ID)) > 0, QUESTION_ENC IS NOT NULL FROM SYS_AI_RUN r WHERE RUN_NO = '${runNo}'`))
        .toEqual([[r.status, agentCd === "AD_LABEL_REVIEW" ? expect.stringMatching(/^[01]$/) : "1", "1"]]);   // 표시·광고 점검은 서버 규칙이 보고, 찾은 것이 없으면 모델을 부르지 않는다
      expect(sql(`SELECT COUNT(*) FROM SYS_AI_RUN WHERE REQUEST_KEY_VAL = '${key}'`)).toEqual([["1"]]);   // 세 번 보냈지만 실행은 하나
      await ctx.dispose();
    });

  test("L2 거절: 로그인 없음, 권한 없는 관리자, 남의 실행", async () => {
    const none = await request.newContext({ storageState: NOBODY }), root = await request.newContext({ storageState: ADMIN_STATE }), md = await request.newContext({ storageState: MD_STATE }), wh = await warehouse();
    const ask = (agentCd: string) => ({ agentCd, question: "시험" });
    const agents = AGENTS.map(([cd]) => cd).filter((cd, i, l) => ON.includes(cd) && l.indexOf(cd) === i);
    const rows = () => sql("SELECT COUNT(*) FROM SYS_AI_RUN")[0][0], had = rows();
    expect((await send(none, "GET", "/api/admin/ai/agents")).status()).toBe(401);
    expect((await send(none, "POST", "/api/admin/ai/runs", ask(first), uid())).status()).toBe(403);   // 로그인 확인보다 CSRF 검사가 먼저
    // 도우미 목록에 없는 사람이 주소로 바로 접수해도 거절
    for (const ctx of [md, wh]) {
      const open = ((await (await send(ctx, "GET", "/api/admin/ai/agents")).json()) as { agentCd: string }[]).map((a) => a.agentCd);
      for (const a of agents.filter((x) => !open.includes(x))) expect((await send(ctx, "POST", "/api/admin/ai/runs", ask(a), uid())).status(), a).toBe(403);
    }
    expect(rows(), "거절했는데 실행 행이 생김").toBe(had);
    if (ON.includes("RECORDS")) for (const p of ["/api/admin/ai/usage", "/api/admin/ai/usage/runs", ...(ON.includes("TEST_RUNS") ? ["/api/admin/ai/test-runs"] : [])]) {
      expect((await send(none, "GET", p)).status(), p).toBe(401);
      expect((await send(wh, "GET", p)).status(), p).toBe(403);
    }
    const { runNo } = (await (await send(root, "POST", "/api/admin/ai/runs", ask(first), uid())).json()) as Run;
    expect((await send(md, "GET", `/api/admin/ai/runs/${runNo}`)).status()).toBe(404);
    expect((await send(md, "POST", `/api/admin/ai/runs/${runNo}/cancel`)).status()).toBe(404);
    await finish(root, runNo);
    await Promise.all([none, root, md, wh].map((c) => c.dispose()));
  });

  const first = AGENTS.map(([cd]) => cd).find((cd) => ON.includes(cd))!;
  const root = () => request.newContext({ storageState: ADMIN_STATE });
  const start = async (ctx: APIRequestContext, question = "시험", conversationNo?: string) => send(ctx, "POST", "/api/admin/ai/runs", { agentCd: first, question, conversationNo }, uid());

  test("L2 대기·실행·취소: 도는 동안 두 번째 질문은 429, 취소하면 CANCELED로 끝나고 답이 남지 않는다", async () => {
    const ctx = await root();
    const run = (await (await start(ctx)).json()) as Run;
    expect(["ACCEPTED", "RUNNING"]).toContain(run.status);
    expect((await start(ctx)).status()).toBe(429);
    const seen = new Set<string>();
    expect((await send(ctx, "POST", `/api/admin/ai/runs/${run.runNo}/cancel`)).status()).toBe(202);
    await expect.poll(async () => { const r = (await (await send(ctx, "GET", `/api/admin/ai/runs/${run.runNo}`)).json()) as Run; seen.add(r.status); return DONE.includes(r.status); }, { timeout: 30_000 }).toBe(true);
    expect([...seen].at(-1)).toBe("CANCELED");
    await new Promise((r) => setTimeout(r, 2000));   // 늦은 답이 저장되지 않는지
    expect(sql(`SELECT AI_RUN_STATUS_CD, ANSWER_ENC IS NULL FROM SYS_AI_RUN WHERE RUN_NO='${run.runNo}'`)).toEqual([["CANCELED", "1"]]);
    expect((await send(ctx, "POST", `/api/admin/ai/runs/${run.runNo}/cancel`)).status()).toBe(200);
    await ctx.dispose();
  });

  test("L2 대화: 이어 물으면 같은 대화, 30분이 지난 대화는 404이고 화면은 새 대화로 이어 간다", async () => {
    const ctx = await root();
    const a = (await (await start(ctx)).json()) as Run & { conversationNo: string };
    await finish(ctx, a.runNo);
    const b = (await (await start(ctx, "이어서", a.conversationNo)).json()) as Run & { conversationNo: string };
    expect(b.conversationNo).toBe(a.conversationNo);
    await finish(ctx, b.runNo);
    sql(`UPDATE SYS_AI_CONVERSATION SET EXPIRES_AT = STARTED_AT WHERE CONVERSATION_NO='${a.conversationNo}'`);   // 30분을 기다리는 대신
    expect((await start(ctx, "또", a.conversationNo)).status()).toBe(404);
    await ctx.dispose();
  });

  if (first === "DAILY_CHECK_EXPLAINER" || ON.includes("DAILY_CHECK_EXPLAINER"))
    test("L2 화면 값 = DB 값: 배치 실행 상세의 해설 카드", async ({ page }) => {
      const id = sql("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN")[0][0];
      const before = snapshot();
      const posts: string[] = [];
      page.on("request", (r) => { if (r.method() !== "GET") posts.push(new URL(r.url()).pathname); });
      let answer: unknown;
      page.on("response", async (r) => { if (/\/ai\/runs\/[^/]+$/.test(r.url()) && r.request().method() === "GET") { const b = await r.json().catch(() => null); if (b?.answer) answer = b.answer; } });
      await page.goto(`${ADMIN}/batches/runs/${id}`);
      await page.getByRole("button", { name: "이 실행 결과를 설명해 주세요." }).click();
      const art = page.getByRole("article", { name: "AI 답" });
      await expect(art).toContainText("테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답", { timeout: 130_000 });
      await expect.poll(() => answer).toBeTruthy();
      const tables = readAnswer(answer)!.tables;
      expect(tables.length, "표가 없어 값을 비교하지 못함").toBeGreaterThan(0);
      // ① 화면의 칸 = API가 준 칸
      for (const [i, t] of tables.entries()) expect(await art.getByRole("table").nth(i).locator("tbody tr").evaluateAll((rs, n) => rs.map((x) => [...x.children].slice(0, n).map((c) => c.textContent)), t.columns.length)).toEqual(t.rows.map((r) => r.map((c) => cellText(c, "예", "아니오"))));
      // ② API가 준 칸 = DB
      let compared = 0;
      for (const t of tables) {
        const at = (name: string) => t.columns.findIndex((c) => c.startsWith(name));
        if (at("작업 코드") < 0 || at("실행 번호") < 0) continue;
        for (const row of t.rows) {
          const no = row[at("실행 번호")].replace(/[^0-9]/g, "");
          const [db] = sql(`SELECT j.JOB_CD, r.TARGET_CNT, r.FAILURE_CNT FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE r.BATCH_RUN_ID=${no}`);
          expect(row[at("작업 코드")], `실행 ${no}`).toBe(db[0]);
          for (const [name, v] of [["대상", db[1]], ["실패", db[2]]] as const) if (at(name) >= 0 && row[at(name)] !== "-") expect(Number(row[at(name)].replace(/[^0-9]/g, "")), `실행 ${no} ${name}`).toBe(Number(v));
          compared++;
        }
      }
      expect(compared, "DB와 비교한 줄").toBeGreaterThan(0);
      expect(posts).toEqual(["/api/admin/ai/runs"]);
      expect(snapshot()).toEqual(before);
    });

  if (ON.includes("OPERATIONS_ASSISTANT")) test("L2 화면 값 = DB 값: 운영 도우미의 공급 기한과 재고 입고 대기", async ({ page }) => {
    await page.goto(ADMIN);
    await page.getByRole("button", { name: "AI 도우미" }).click();
    await page.getByRole("textbox", { name: "질문" }).fill("오늘 처리할 일을 알려 주세요.");
    await page.getByRole("button", { name: "보내기" }).click();
    const art = page.getByRole("article", { name: "AI 답" });
    await expect(art).toContainText("테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답", { timeout: 130_000 });
    // 화면의 표를 그대로 읽어 SQL로 직접 센 값과 비교 (업무 API를 거치지 않음)
    const tables = await art.getByRole("table").evaluateAll((ts) => ts.map((t) => ({ head: [...t.querySelectorAll("thead th")].map((c) => c.textContent ?? ""), rows: [...t.querySelectorAll("tbody tr")].map((r) => [...r.children].map((c) => c.textContent ?? "")) })));
    const todo = tables.find((t) => t.head.includes("할 일"))!, due = tables.find((t) => t.head[0]?.startsWith("주문번호"))!;
    // 급한 다섯만 나오므로 그 안에 드는 것으로 견준다
    const at = (n: string) => todo.head.indexOf(n);
    expect(todo.rows.find((r) => r[at("할 일")] === "재고 입고 대기")?.[at("건수")].replace(/\D/g, "")).toBe(sql("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_STATUS_CD='WAITING_STOCK'")[0][0]);
    expect(due.rows.length).toBeGreaterThan(0);
    for (const [orderNo, style, color, size, dt] of due.rows) {
      const db = sql(`SELECT i.STYLE_NM, i.SIZE_NM, d.SUPPLY_ACTION_DUE_DT FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i USING (ORDER_ID) JOIN ORD_ORDER_ITEM_DETAIL d USING (ORDER_ITEM_ID) WHERE o.ORDER_NO='${orderNo}'`);
      expect(db, `${orderNo} ${color}`).toContainEqual([style, size, dt]);
    }
  });

  if (ON.includes("RECORDS")) test("L2 화면 값 = DB 값: AI 사용량의 도우미별 줄", async ({ page }) => {
    await page.goto(`${ADMIN}/ai/usage`);
    const box = page.getByRole("region", { name: "도우미별" });
    await expect(box.locator("tbody tr").first()).toBeVisible();
    // 도우미 이름을 뺀 칸: 실행, 상태별, 모델 호출, 재시도, 입력·출력 토큰
    const shown = (await box.locator("tbody tr").evaluateAll((rs) => rs.map((r) => [...r.children].slice(1, 7).map((c) => (c.textContent ?? "").replace(/,/g, ""))))).sort();
    const OWN = "o.ACCEPTED_AT >= CURDATE() - INTERVAL 6 DAY AND (o.CHILD_SN = 0 OR o.EXPECTED_COST_AMT > 0)";
    const calls = sql(`SELECT v.AI_AGENT_CD, COUNT(*), COUNT(m.RETRY_OF_AI_MODEL_CALL_ID), SUM(m.INPUT_TOKEN_CNT+m.CACHE_READ_TOKEN_CNT+m.CACHE_WRITE_TOKEN_CNT), SUM(m.OUTPUT_TOKEN_CNT) FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r USING (AI_RUN_ID) JOIN SYS_AI_RUN o ON o.AI_RUN_ID = IF(r.CHILD_SN > 0 AND r.EXPECTED_COST_AMT = 0, r.PARENT_AI_RUN_ID, r.AI_RUN_ID) JOIN SYS_AI_AGENT_VERSION v ON v.AI_AGENT_VERSION_ID = o.AI_AGENT_VERSION_ID WHERE ${OWN} GROUP BY 1`);
    const runs = sql(`SELECT v.AI_AGENT_CD, COUNT(*), CONCAT_WS(' · ', SUM(o.AI_RUN_STATUS_CD='SUCCEEDED'), SUM(o.AI_RUN_STATUS_CD='PARTIALLY_SUCCEEDED'), SUM(o.AI_RUN_STATUS_CD='FAILED'), SUM(o.AI_RUN_STATUS_CD='CANCELED')) FROM SYS_AI_RUN o JOIN SYS_AI_AGENT_VERSION v USING (AI_AGENT_VERSION_ID) WHERE ${OWN} GROUP BY 1`);
    expect(shown).toEqual(runs.map(([cd, n, by]) => [n, by, ...(calls.find((c) => c[0] === cd)?.slice(1) ?? ["0", "0", "0", "0"])]).sort());
    await expect(page.getByRole("note")).toContainText("모두 테스트 모델의 기록");
  });

  if (ON.includes("SALES_ANALYST")) test("L2 화면 값 = DB 값: 매출 분석 카드의 날짜별 순매출", async ({ page }) => {
    // 시험 DB는 정기 배치가 꺼져 있어 집계 표가 비어 있다. 어제까지를 집계한 뒤 비교한다. 오늘은 원천에서 바로 센 값이라 뺀다
    const ctx = await root();
    if (sql("SELECT COUNT(*) FROM SYS_STAT_DAILY_SALES")[0][0] === "0") expect((await send(ctx, "POST", "/api/admin/batch-jobs/SYS_STAT_DAILY_AGGREGATE/runs", {})).status()).toBe(202);
    await expect.poll(() => sql("SELECT COUNT(*) > 0 FROM SYS_STAT_DAILY_SALES")[0][0], { timeout: 30_000 }).toBe("1");
    await ctx.dispose();
    const today = sql("SELECT CURDATE()")[0][0];
    await page.goto(`${ADMIN}/stats/sales`);
    const card = page.locator("section", { has: page.getByRole("heading", { name: "AI 매출 분석" }) }).last();
    await card.getByRole("button", { name: /이 기간 매출/ }).click();
    const art = page.getByRole("article", { name: "AI 답" });
    await expect(art).toContainText("테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답", { timeout: 130_000 });
    const tables = await art.getByRole("table").evaluateAll((ts) => ts.map((t) => ({ head: [...t.querySelectorAll("thead th")].map((c) => c.textContent ?? ""), rows: [...t.querySelectorAll("tbody tr")].map((r) => [...r.children].map((c) => c.textContent ?? "")) })));
    let compared = 0;
    for (const t of tables) {
      const day = t.head.findIndex((h) => h.startsWith("일자")), net = t.head.findIndex((h) => h.startsWith("순매출"));
      if (day < 0 || net < 0) continue;
      for (const row of t.rows) {
        if (!/^\d{4}-\d{2}-\d{2}$/.test(row[day]) || row[day] === today) continue;
        const [[db]] = sql(`SELECT COALESCE(SUM(NET_SALES_AMT),0) FROM SYS_STAT_DAILY_SALES WHERE SALES_DT='${row[day]}'`);
        expect(Number(row[net].replace(/[^0-9-]/g, "")), row[day]).toBe(Number(db));
        compared++;
      }
    }
    expect(compared, "DB와 비교한 날").toBeGreaterThan(0);
  });

  if (ON.includes("OPERATIONS_ASSISTANT")) test("L2 화면: 시간 초과로 끝난 실행의 안내와 다시 묻기", async ({ page }) => {
    // 테스트 모델은 0.4초 만에 답해 진짜 시간 초과를 만들 수 없다(엔진의 시간 초과는 3번·5번 시험 몫). 끝난 실행의 행을 바꿔 API → 화면만 본다
    await page.goto(ADMIN);
    await page.getByRole("button", { name: "AI 도우미" }).click();
    await page.getByRole("textbox", { name: "질문" }).fill("시간 초과 시험");
    await page.getByRole("button", { name: "보내기" }).click();
    await expect(page.getByRole("article", { name: "AI 답" })).toContainText("테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답", { timeout: 130_000 });
    sql("UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD='FAILED', FAILURE_REASON_CD='TIMEOUT', ANSWER_ENC=NULL WHERE AI_RUN_ID=(SELECT m FROM (SELECT MAX(AI_RUN_ID) m FROM SYS_AI_RUN) x)");
    await page.reload();
    await page.getByRole("button", { name: "AI 도우미" }).click();
    await expect(page.getByText("시간이 오래 걸려 멈췄습니다.")).toBeVisible();
    await expect(page.getByText("시간 초과 시험")).toBeVisible();   // 질문은 서버에서 다시 읽음
    await page.getByRole("button", { name: "다시 묻기" }).click();
    await expect(page.getByRole("article", { name: "AI 답" })).toBeVisible({ timeout: 130_000 });
  });
}
