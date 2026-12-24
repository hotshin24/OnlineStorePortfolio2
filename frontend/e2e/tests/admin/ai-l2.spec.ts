import { request, type APIRequestContext } from "@playwright/test";
import { readAnswer } from "../../../admin/src/lib/aiRun";
import { adminLogin } from "../../lib/admin";
import { ADMIN, ADMIN_PASSWORD, ADMIN_STATE, BACKEND, MD_STATE } from "../../lib/env";
import { expect, test } from "../../lib/adminFixtures";

// AI L2 연결 시험: 실제 백엔드 + 가짜 모델 (비용 0). AI_L2에 적은 에이전트만 등록한다: 백엔드 API가 없는 동안 "건너뜀"이 통과처럼 보이지 않게.
//   AI_L2=OPERATIONS_ASSISTANT,DAILY_CHECK_EXPLAINER SHOP_AI_MODEL_MODE=FAKE … npx playwright test ai-l2 --project admin-chromium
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
const uid = () => crypto.randomUUID();
async function finish(ctx: APIRequestContext, runNo: string): Promise<Run> {
  let r = {} as Run;
  await expect.poll(async () => ((r = await (await send(ctx, "GET", `/api/admin/ai/runs/${runNo}`)).json()), DONE.includes(r.status)), { timeout: 130_000, intervals: [1000, 2000, 3000] }).toBe(true);
  return r;
}

const ON = (process.env.AI_L2 ?? "").split(",").filter(Boolean);
if (ON.length) {
  // 설정 버전은 등록만 되어 있고 최고 관리자가 사용을 시작해야 도우미가 열린다. 가짜 모델 버전이 아니면 시작하지 않는다
  test.beforeAll(async () => {
    const root = await request.newContext({ storageState: ADMIN_STATE });
    const all = (await (await send(root, "GET", "/api/admin/ai/agent-versions")).json()) as { aiAgentVersionId: number; agentCd: string; status: string; modelVendorCd: string }[];
    for (const cd of ON.filter((x) => x !== "RECORDS")) {
      const mine = all.filter((v) => v.agentCd === cd).sort((a, b) => b.aiAgentVersionId - a.aiAgentVersionId);
      expect(mine[0]?.modelVendorCd, `${cd}: 가짜 모델 설정이 아님`).toBe("FAKE");
      if (mine[0].status !== "IN_USE") expect((await send(root, "POST", `/api/admin/ai/agent-versions/${mine[0].aiAgentVersionId}/start`)).ok()).toBe(true);
    }
    await root.dispose();
  });

  test.describe.configure({ mode: "serial", timeout: 180_000 });   // 한 사람은 한 번에 한 실행 (AI-83-2 B)

  for (const [agentCd, question, context] of AGENTS.filter(([cd]) => ON.includes(cd)))
    test(`L2 ${agentCd} "${question.slice(0, 12)}…": 가짜 모델로 끝나고 업무 데이터는 그대로`, async () => {
      const ctx = await request.newContext({ storageState: ADMIN_STATE });
      const look = async () => Promise.all(["/api/admin/price-change-requests?approvalStatusCd=PENDING", "/api/admin/styles?keyword=MW26FWCT101", "/api/admin/home/todo"].map(async (p) => (await send(ctx, "GET", p)).text()));
      const before = await look();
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
      expect(await look()).toEqual(before);
      await ctx.dispose();
    });

  test("L2 거절: 로그인 없음, 권한 없는 관리자, 남의 실행", async () => {
    const none = await request.newContext(), root = await request.newContext({ storageState: ADMIN_STATE }), md = await request.newContext({ storageState: MD_STATE }), wh = await request.newContext();
    await adminLogin(wh, "wh.ich", ADMIN_PASSWORD);
    const ask = (agentCd: string) => ({ agentCd, question: "시험" });
    const agents = AGENTS.map(([cd]) => cd).filter((cd, i, l) => ON.includes(cd) && l.indexOf(cd) === i), first = agents[0];
    expect((await send(none, "POST", "/api/admin/ai/runs", ask(first), uid())).status()).toBe(401);
    // 도우미 목록에 없는 사람이 주소로 바로 접수해도 거절
    for (const ctx of [md, wh]) {
      const open = ((await (await send(ctx, "GET", "/api/admin/ai/agents")).json()) as { agentCd: string }[]).map((a) => a.agentCd);
      for (const a of agents.filter((x) => !open.includes(x))) expect((await send(ctx, "POST", "/api/admin/ai/runs", ask(a), uid())).status(), a).toBe(403);
    }
    if (ON.includes("RECORDS")) for (const p of ["/api/admin/ai/usage", "/api/admin/ai/usage/runs", "/api/admin/ai/test-runs"]) {
      expect((await send(none, "GET", p)).status(), p).toBe(401);
      expect((await send(wh, "GET", p)).status(), p).toBe(403);
    }
    const { runNo } = (await (await send(root, "POST", "/api/admin/ai/runs", ask(first), uid())).json()) as Run;
    expect((await send(md, "GET", `/api/admin/ai/runs/${runNo}`)).status()).toBe(404);
    expect((await send(md, "POST", `/api/admin/ai/runs/${runNo}/cancel`)).status()).toBe(404);
    await finish(root, runNo);
    await Promise.all([none, root, md, wh].map((c) => c.dispose()));
  });

  if (ON.includes("OPERATIONS_ASSISTANT")) test("L2 화면: 패널에서 묻고 답을 본다", async ({ page }) => {
    await page.goto(ADMIN);
    await page.getByRole("button", { name: "AI 도우미" }).click();
    await page.getByRole("textbox", { name: "질문" }).fill("오늘 처리할 일을 알려 주세요.");
    await page.getByRole("button", { name: "보내기" }).click();
    await expect(page.getByRole("article", { name: "AI 답" })).toContainText("가짜 모델 답 · 시험용", { timeout: 130_000 });
  });
}
