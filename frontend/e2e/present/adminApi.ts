import { request, type APIRequestContext } from "@playwright/test";

// 녹화 밖의 준비에 쓰는 관리자 API. 관리자 화면 주소의 /api를 거친다(쿠키가 화면과 같은 주소에 걸리게).
export type AdminApi = Awaited<ReturnType<typeof adminLoginAt>>;

export async function adminLoginAt(base: string, loginId: string, password: string) {
  const ctx: APIRequestContext = await request.newContext({ baseURL: base });
  const csrf = async () => ({ "X-CSRF-Token": decodeURIComponent((await ctx.storageState()).cookies.find((c) => c.name === "SHOP_ADMIN_CSRF")?.value ?? "") });
  const call = async (method: "GET" | "POST", path: string, data?: unknown, tooSoon = false): Promise<Record<string, unknown>> => {
    const r = await ctx.fetch(path, { method, data, headers: { "X-Access-Reason": "ORDER_DELIVERY", ...(method === "GET" ? {} : await csrf()) } });
    if (tooSoon && r.status() === 429) return { wait: true };
    if (!r.ok()) throw new Error(`${method} ${path}: ${r.status()} ${await r.text()}`);
    const t = await r.text();
    return t ? JSON.parse(t) : {};
  };
  // 인증번호는 60초에 한 번. 방금 누가 로그인했으면 한 번만 기다렸다 다시
  if ((await call("POST", "/api/admin/auth/login", { loginId, password }, true)).wait) {
    await new Promise((x) => setTimeout(x, 61_000));
    await call("POST", "/api/admin/auth/login", { loginId, password });
  }
  let code = "";
  for (let i = 0; i < 20 && !code; i++) {
    await new Promise((x) => setTimeout(x, 300));
    const c = await ctx.get("/api/admin/auth/mfa/demo-code");
    if (c.ok()) code = (await c.json()).code ?? "";
  }
  await call("POST", "/api/admin/auth/mfa", { code });

  const job = async (cd: string) => {
    const r = await ctx.fetch(`/api/admin/batch-jobs/${cd}/runs`, { method: "POST", data: {}, headers: await csrf() });
    if (!r.ok() && r.status() !== 409 && r.status() !== 503) throw new Error(`배치 ${cd}: ${r.status()} ${await r.text()}`);   // 이미 도는 중이면 그것을 기다린다
  };
  return {
    state: () => ctx.storageState(),
    close: () => ctx.dispose(),
    async latestOrder(): Promise<string> {
      const p = await call("GET", "/api/admin/orders?size=50") as { items: { ORDER_NO: string; ORDER_STATUS_CD: string }[] };
      const o = p.items.find((x) => x.ORDER_STATUS_CD !== "PAYMENT_PENDING");
      if (!o) throw new Error("최근 주문이 없음. 흐름 1을 먼저");
      return o.ORDER_NO;
    },
    async requestIdOf(no: string): Promise<number> {
      const p = await call("GET", `/api/admin/shipments?orderNo=${no}`) as { items: { SHIPMENT_REQUEST_ID: number }[] };
      if (!p.items.length) throw new Error(`출고 요청 없음 ${no}`);
      return p.items[0].SHIPMENT_REQUEST_ID;
    },
    async issueContract(no: string): Promise<void> {
      for (let i = 0; i < 80; i++) {
        if (JSON.stringify(await call("GET", `/api/admin/orders/${no}`)).includes('"CONTRACT_DOCUMENT_ISSUED_AT":"')) return;
        await job("SYS_NOTIFICATION_SEND");
        await job("SYS_NOTIFICATION_RESULT_INQUIRY");
        await new Promise((x) => setTimeout(x, 6000));
      }
      throw new Error(`계약 서면이 8분 안에 교부되지 않음 ${no}`);
    },
  };
}
