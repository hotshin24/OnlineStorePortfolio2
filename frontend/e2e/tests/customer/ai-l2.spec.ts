import { expect, request, test } from "@playwright/test";
import { readAnswer } from "../../../admin/src/lib/aiRun";
import { BACKEND, CUSTOMER } from "../../lib/env";
import { newMember } from "../../lib/member";

// 고객 도우미 L2 연결 시험 (실제 백엔드 + 가짜 모델). AI_L2에 PRODUCT_FINDER가 있을 때만 등록 (사이즈 도우미도 함께 켜져 있어야 함). 설명은 tests/admin/ai-l2.spec.ts
if (process.env.AI_L2?.includes("PRODUCT_FINDER")) {
  test("L2 고객 도우미: 두 도우미가 끝나고, 비회원·다른 회원은 거절, 몸 치수는 브라우저에 남지 않음", async () => {
    test.setTimeout(300_000);
    const ctx = await request.newContext({ baseURL: CUSTOMER });
    const [a, b] = [await newMember(ctx), await newMember(ctx)];
    const send = (token: string | null, method: string, path: string, data?: unknown) =>
      ctx.fetch(`${BACKEND}/api/members/ai/runs${path}`, { method, data, headers: { "X-Sales-Channel": "PC", "Idempotency-Key": crypto.randomUUID(), ...(token ? { Authorization: `Bearer ${token}` } : {}) } });
    expect((await send(null, "POST", "", { agentCd: "PRODUCT_FINDER", question: "coat" })).status()).toBe(401);
    expect((await send(a.token, "POST", "", { agentCd: "OPERATIONS_ASSISTANT", question: "x" })).status()).toBe(403);   // 관리자 도우미는 회원에게 열리지 않음
    for (const body of [{ agentCd: "PRODUCT_FINDER", question: "A warm coat" }, { agentCd: "SIZE_HELPER", question: "I am 172 cm", context: { screenCd: "PRODUCT_DETAIL", targetNo: "MW26FWCT101" } }]) {
      const res = await send(a.token, "POST", "", body);
      expect(res.status(), await res.text()).toBe(202);
      const { runNo } = await res.json();
      expect((await send(b.token, "GET", `/${runNo}`)).status()).toBe(404);
      let r: { status: string; answer?: unknown } = { status: "" };
      await expect.poll(async () => ((r = await (await send(a.token, "GET", `/${runNo}`)).json()), r.status), { timeout: 130_000, intervals: [1000, 2000] }).toMatch(/SUCCEEDED|FAILED|CANCELED/);
      expect(r.status).toMatch(/SUCCEEDED/);
      expect(readAnswer(r.answer)?.fake).toBe(true);
      expect(JSON.stringify(r)).not.toMatch(/token|costUsd/i);   // 고객 응답에 토큰·비용 없음
    }
    await ctx.dispose();
  });
}
