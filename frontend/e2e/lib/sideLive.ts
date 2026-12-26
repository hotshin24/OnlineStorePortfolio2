import type { Page } from "@playwright/test";
import { prepTransport, need, required } from "./identityLive";
export type Role = "admin" | "wh.bsn";
type Reply = { status: number; body: unknown };
type SideTransport = { request(role: Role, method: string, url: string, body?: unknown, headers?: Record<string, string>): Promise<Reply> };
export function sideOrigin(name: string, port: string): string {
  const u = new URL(required(name));
  need(u.origin === `http://127.0.0.1:${port}` && u.href === `${u.origin}/`, "환경: 지정 옆자리 주소 필요");
  return u.origin;
}
export async function sideRequest(role: Role, method: string, path: string, body?: unknown, headers: Record<string, string> = {}): Promise<Reply> {
  need(process.env.BACKEND_URL === "http://127.0.0.1:8402" && process.env.C36_TARGET_DB === "shop_try", "환경: 8402/shop_try 전용");
  need(path.startsWith("/api/admin/") && !path.includes(".."), "환경: 관리자 API 경로만 허용");
  try {
    const t = await prepTransport() as SideTransport;
    return await t.request(role, method, `http://127.0.0.1:8402${path}`, body, headers);
  } catch { throw Error("환경/API: 옆자리 전송 실패 (본문 비기록)"); }
}
export async function sideQuery<T>(role: Role, path: string): Promise<T> {
  const r = await sideRequest(role, "GET", path, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });
  need(r.status === 200, `API: 조회 HTTP ${r.status}`); return r.body as T;
}
/** 응답을 꾸미지 않고 실행 담당의 인증된 전송기로 실제 API를 중계한다. 로그인 파일은 읽지 않는다. */
export async function bindSideAdmin(page: Page, role: Role) {
  const me = await sideQuery<{ loginId: string; superAdmin: boolean; warehouseScopes: number[] }>(role, "/api/admin/me");
  need(role === "admin" ? me.superAdmin && me.warehouseScopes.includes(-1) : me.loginId === "wh.bsn" && !me.superAdmin && me.warehouseScopes.length === 1 && me.warehouseScopes[0] === 2, "자료: 관리자/부산 창고 계정 범위 불일치");
  await page.route("**/api/admin/**", async route => {
    const q = route.request(), u = new URL(q.url());
    const r = await sideRequest(role, q.method(), u.pathname + u.search, q.postData() ? q.postDataJSON() : undefined,
      Object.fromEntries(Object.entries(q.headers()).filter(([k]) => k.startsWith("x-access-reason"))));
    await route.fulfill({ status: r.status, contentType: "application/json", body: r.status === 204 ? undefined : JSON.stringify(r.body) });
  });
}
