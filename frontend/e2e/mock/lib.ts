import type { Page, Route } from "@playwright/test";
import { refuse } from "./serverRules";

export const CUSTOMER = `http://127.0.0.1:${process.env.MOCK_CUSTOMER_PORT ?? 3199}`;
export const ADMIN = `http://127.0.0.1:${process.env.MOCK_PORT_ADMIN ?? 5198}`;
/** 가짜 응답. 실제 서버가 요구하는 머리글이나 필수 칸이 빠진 관리자 요청이면 정한 응답 대신 서버처럼 거절한다 (serverRules) */
export const json = (route: Route, body: unknown, status = 200) => {
  const no = refuse(route.request());
  return route.fulfill({ status: no?.status ?? status, contentType: "application/json", body: JSON.stringify(no ?? body) });
};

type Run = Record<string, unknown> & { status: string };
/** 테스트 모델 실행: steps를 조회할 때마다 하나씩 돌려주고 마지막 것을 되풀이한다. starts에 접수 요청(키·본문)이 쌓인다 */
export async function fakeAi(page: Page, base: "admin" | "members", steps: Run[], onStart?: (n: number, route: Route) => Promise<boolean>) {
  const log = { starts: [] as { key: string; body: Record<string, unknown> }[], gets: 0, cancels: 0 };
  let canceled = false;
  await page.route(`**/api/${base}/ai/runs`, async (route) => {
    log.starts.push({ key: route.request().headers()["idempotency-key"], body: route.request().postDataJSON() });
    log.gets = 0;
    canceled = false;
    if (onStart && (await onStart(log.starts.length, route))) return;
    await json(route, { runNo: `R${log.starts.length}`, conversationNo: "C1", status: "ACCEPTED" }, 202);
  });
  await page.route(`**/api/${base}/ai/runs/*`, async (route) => {
    const runNo = route.request().url().split("/").pop();
    const step = canceled ? { status: "CANCELED" } : steps[Math.min(log.gets++, steps.length - 1)];
    await json(route, { runNo, conversationNo: "C1", ...step });
  });
  await page.route(`**/api/${base}/ai/runs/*/cancel`, async (route) => {
    log.cancels++;
    canceled = true;
    await json(route, {}, 202);
  });
  return log;
}

export const ok = (answer: unknown, extra = {}): Run => ({ status: "SUCCEEDED", answer, ...extra });
export const running: Run = { status: "RUNNING", progress: { step: "재고를 읽는 중", toolCallCnt: 2 } };

export async function adminSession(page: Page, permissions: string[], agents: unknown = [{ agentCd: "OPERATIONS_ASSISTANT", agentNm: "운영 도우미" }], agentStatus = 200, superAdmin = false) {
  await page.context().addCookies([{ name: "SHOP_ADMIN_CSRF", value: "mock-csrf", url: ADMIN }]);
  // 시험이 먼저 정한 답을 덮지 않게 브라우저 쪽에 둔다 (쪽에 정한 것이 늘 먼저다)
  await page.context().route("**/api/admin/**", (r) => json(r, { code: "NOT_MOCKED", detail: "가짜 응답 없음" }, 404));
  await page.route("**/api/admin/me", (r) => json(r, { adminUserId: 1, loginId: "admin.root", adminNm: "시험", adminUserStatusCd: "ACTIVE", stage: "ACTIVE", permissions, warehouseScopes: [1, 2], superAdmin }));
  await page.route("**/api/admin/ai/agents", (r) => json(r, agents, agentStatus));
}

export async function memberSession(page: Page) {
  await page.route("**/api/members/**", (r) => json(r, { code: "NOT_MOCKED" }, 404));
  await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.route("**/api/members/ai/agents", (r) => json(r, ["PRODUCT_FINDER", "SIZE_HELPER", "STYLIST", "IMAGE_PRODUCT_FINDER", "VOICE_SHOPPING"].map((agentCd) => ({ agentCd }))));   // AI Studio의 단추를 여는 서버 목록
}
