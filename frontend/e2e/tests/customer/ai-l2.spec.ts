import { expect, request, test } from "@playwright/test";
import { readAnswer } from "../../../admin/src/lib/aiRun";
import { BACKEND, CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { newMember, signedIn } from "../../lib/member";

// 고객 도우미 L2 연결 시험 (실제 백엔드 + 테스트 모델). AI_L2에 PRODUCT_FINDER가 있을 때만 등록 (사이즈 도우미도 함께 켜져 있어야 함). 설명은 tests/admin/ai-l2.spec.ts
if (process.env.AI_L2?.includes("PRODUCT_FINDER")) {
  test.beforeAll(() => startAgents("PRODUCT_FINDER", "SIZE_HELPER"));

  test("L2 고객 도우미: 두 도우미가 끝나고, 비회원·다른 회원은 거절, 몸 치수는 브라우저에 남지 않음", async () => {
    test.setTimeout(300_000);
    const ctx = await request.newContext({ baseURL: CUSTOMER });
    const [a, b] = [await newMember(ctx), await newMember(ctx)];
    const send = (token: string | null, method: string, path: string, data?: unknown) =>
      ctx.fetch(`${BACKEND}/api/members/ai/runs${path}`, { method, data, headers: { "X-Sales-Channel": "PC", "Idempotency-Key": crypto.randomUUID(), ...(token ? { Authorization: `Bearer ${token}` } : {}) } });
    expect((await send(null, "POST", "", { agentCd: "PRODUCT_FINDER", question: "coat" })).status()).toBe(401);
    expect((await send(a.token, "POST", "", { agentCd: "OPERATIONS_ASSISTANT", question: "x" })).status()).toBe(403);   // 관리자 도우미는 회원에게 열리지 않음
    // 몸 치수가 든 글은 접수하지 않는다 (치수-글 A). 사이즈 도우미는 정해진 물음만 본문 없이 받는다 (사이즈-화면 A)
    const refused = await send(a.token, "POST", "", { agentCd: "PRODUCT_FINDER", question: "I am 172 cm and my chest is 96 cm" });
    expect(refused.status()).toBe(400);
    expect((await refused.json()).code).toBe("AI_MEASUREMENT_NOT_SENT");
    const notes = () => ctx.fetch(`${BACKEND}/api/members/ai/products/MW26FWCT101/fit-notes/FIT`, { method: "POST", headers: { "X-Sales-Channel": "PC", "Idempotency-Key": crypto.randomUUID(), Authorization: `Bearer ${a.token}` } });
    for (const start of [() => send(a.token, "POST", "", { agentCd: "PRODUCT_FINDER", question: "A warm coat" }), notes]) {
      const res = await start();
      expect(res.status(), await res.text()).toBe(202);
      const { runNo } = await res.json();
      expect((await send(b.token, "GET", `/${runNo}`)).status()).toBe(404);
      let r: { status: string; answer?: unknown } = { status: "" };
      await expect.poll(async () => ((r = await (await send(a.token, "GET", `/${runNo}`)).json()), r.status), { timeout: 130_000, intervals: [1000, 2000] }).toMatch(/SUCCEEDED|FAILED|CANCELED/);
      expect(r.status).toMatch(/SUCCEEDED/);
      expect(readAnswer(r.answer)?.fake).toBe(true);
      expect(JSON.stringify(r)).not.toMatch(/(input|output|cache\w*)Token|tokenCnt|cost(Usd|Amt)/i);   // 고객 응답에 모델이 쓴 토큰 수와 비용이 없음 (stateToken은 이어 찾기에 쓰는 값)
    }
    await ctx.dispose();
  });

  test("L2 화면 값 = DB 값: Ask 서랍의 상품 카드", async ({ page }) => {
    test.setTimeout(180_000);
    await signedIn(page);
    await page.goto(CUSTOMER);
    await page.getByRole("button", { name: "Ask", exact: true }).click();
    const d = page.getByRole("dialog", { name: "Shopping assistant" });
    await d.getByRole("textbox", { name: "Your question" }).fill("Show me women's coats under ₩2,000,000.");
    await d.getByRole("button", { name: "Send" }).click();
    const art = d.getByRole("article", { name: "AI answer" });
    await expect(art).toBeVisible({ timeout: 130_000 });
    const cards = await art.locator("li article").evaluateAll((as) => as.map((a) => ({ no: a.querySelector("a[href^='/products/']")!.getAttribute("href")!.split(/[/?]/)[2], text: a.textContent ?? "" })));
    expect(cards.length, "상품 카드가 없어 값을 비교하지 못함").toBeGreaterThan(0);
    for (const c of cards) {
      const rows = sql(`SELECT s.STYLE_NM, COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) FROM PRD_STYLE s JOIN PRD_STYLE_COLOR c USING (STYLE_ID) WHERE s.STYLE_NO='${c.no}'`);
      expect(c.text).toContain(rows[0][0]);
      expect(rows.some(([, p]) => c.text.includes(`₩${Number(p).toLocaleString("ko-KR")}`)), `${c.no}: ${c.text}`).toBe(true);
    }
  });
}
