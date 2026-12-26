import { expect, test, type Page, type TestInfo } from "@playwright/test";
import { adminLogin } from "../../lib/admin";
import { choose } from "../../lib/adminFixtures";
import { BACKEND } from "../../lib/env";
import { seedAccessReason } from "../../lib/accessReason.mjs";

type Account = { loginId: string; password: string };
type Span = { from: string; to: string };
type Demo = { first: Account; second: Account; orderNo: string; covered: Span; missing: Span };
// E2E_SESSION_COVERAGE_DEMOS: 프로젝트명별 {first, second, orderNo, covered, missing}.
// 공용 인증 상태는 읽지 않으며, 전용 계정은 실행 전 61초 이상 인증 요청이 없어야 한다.
const lastLogin = new Map<string, number>();
// 근거: C34-005 2항 — 첫 준비 실패로 뒤 세 시험이 함께 미실행되지 않게 한다.
test.describe.configure({ retries: 0 });
test.use({ storageState: { cookies: [], origins: [] } });
test.setTimeout(180_000);

function demo(info: TestInfo): Demo {
  const raw = process.env.E2E_SESSION_COVERAGE_DEMOS;
  if (!raw) throw new Error("E2E_SESSION_COVERAGE_DEMOS에 브라우저별 전용 관리자·주문·통계 기간을 지정하세요");
  const all = JSON.parse(raw) as Record<string, Demo>;
  const names = new Set<string>();
  const orders = Object.values(all).map(entry => entry.orderNo);
  if (new Set(orders).size !== orders.length) throw new Error("브라우저마다 서로 다른 전용 주문이 필요합니다");
  for (const entry of Object.values(all)) for (const a of [entry.first, entry.second]) {
    if (!a?.loginId || !a.password || ["admin.root", "md.kim", "plan.lee"].includes(a.loginId) || names.has(a.loginId))
      throw new Error("공용 관리자와 중복 계정은 이 시험에 사용할 수 없습니다");
    names.add(a.loginId);
  }
  const d = all[info.project.name];
  if (!d?.orderNo || !/^[A-Za-z0-9-]+$/.test(d.orderNo)) throw new Error("프로젝트 전용 주문번호가 필요합니다");
  for (const span of [d.covered, d.missing]) {
    if (!span || ![span.from, span.to].every(x => /^\d{4}-\d{2}-\d{2}$/.test(x)) || span.from > span.to)
      throw new Error("집계가 있는 기간과 누락일을 포함한 기간을 각각 지정하세요");
  }
  return d;
}
async function cooldown(page: Page, a: Account) {
  const remaining = (lastLogin.get(a.loginId) ?? 0) + 61_000 - Date.now();
  if (remaining > 0) await page.waitForTimeout(remaining);
}
async function login(page: Page, a: Account) {
  await cooldown(page, a);
  lastLogin.set(a.loginId, Date.now());
  await adminLogin(page.request, a.loginId, a.password);
  const r = await page.request.get(`${BACKEND}/api/admin/me`);
  expect(r.ok()).toBe(true);
  const me = await r.json();
  expect(me.loginId).toBe(a.loginId);
  expect(Number.isSafeInteger(me.adminUserId) && me.adminUserId > 0).toBe(true);
  lastLogin.set(a.loginId, Date.now());
  return me.adminUserId as number;
}
async function expire(page: Page) {
  const csrf = (await page.context().cookies(BACKEND)).find(c => c.name === "SHOP_ADMIN_CSRF");
  expect(csrf).toBeDefined();
  const out = await page.request.post(`${BACKEND}/api/admin/auth/logout`, { headers: { "X-CSRF-Token": decodeURIComponent(csrf!.value) } });
  expect(out.ok()).toBe(true);
  expect((await page.request.get(`${BACKEND}/api/admin/me`)).status()).toBe(401);
  // 실제 /me 재확인을 일으킨다. 인증 만료 응답은 바꾸지 않는다.
  await page.evaluate(() => window.dispatchEvent(new Event("focus")));
  await expect(page.getByRole("dialog", { name: "다시 로그인" })).toBeVisible();
}
async function relogin(page: Page, a: Account) {
  await cooldown(page, a);
  const d = page.getByRole("dialog", { name: "다시 로그인" });
  await d.getByLabel("로그인 ID").fill(a.loginId);
  await d.getByLabel("비밀번호", { exact: true }).fill(a.password);
  lastLogin.set(a.loginId, Date.now());
  await d.getByRole("button", { name: "로그인", exact: true }).click();
  const input = d.getByLabel("인증번호", { exact: true });
  await expect(input).toBeVisible();
  let code = "";
  await expect.poll(async () => {
    const r = await page.request.get(`${BACKEND}/api/admin/auth/mfa/demo-code`);
    if (!r.ok()) return false;
    code = (await r.json()).code ?? "";
    return /^\d{6}$/.test(code);
  }).toBe(true);
  await input.fill(code);
  await d.getByRole("button", { name: "확인", exact: true }).click();
  await expect(d).toHaveCount(0);
  await expect.poll(async () => {
    const me = await page.request.get(`${BACKEND}/api/admin/me`);
    return me.ok() ? (await me.json()).loginId : null;
  }).toBe(a.loginId);
  lastLogin.set(a.loginId, Date.now());
}
async function order(page: Page, no: string) {
  const r = await page.request.get(`${BACKEND}/api/admin/orders/${no}`, { headers: { "X-Access-Reason": "ORDER_DELIVERY" } });
  expect(r.ok()).toBe(true);
  return (await r.json()).order;
}

test("전용 세션: 같은 관리자로 다시 로그인하면 처리 메모가 남고 수동 저장만 실행된다", async ({ page }, info) => {
  const d = demo(info), owner = await login(page, d.first);
  const before = await order(page, d.orderNo);
  expect(before.HOLD_YN).toBe("N");
  await seedAccessReason(page, owner, "ORDER_DELIVERY");
  const holdPath = `/api/admin/orders/${d.orderNo}/hold`;
  let writes = 0;
  const sentMemos: unknown[] = [];
  page.on("request", r => { if (r.method() === "POST" && new URL(r.url()).pathname === holdPath) { writes++; sentMemos.push(r.postDataJSON()?.memo); } });
  await page.goto(`/orders/${d.orderNo}`);
  await page.getByRole("button", { name: "보류 걸기", exact: true }).click();
  const work = page.getByRole("dialog", { name: "주문 보류 걸기" });
  await choose(work.getByRole("combobox", { name: "보류 사유" }), "OTHER");
  const memo = `전용 세션 재로그인 확인 ${info.project.name}`;
  await work.getByRole("textbox").last().fill(memo);
  await expire(page);
  await relogin(page, d.first);
  await expect(work.getByRole("textbox").last()).toHaveValue(memo);
  expect((await order(page, d.orderNo)).HOLD_YN).toBe("N");
  expect(writes).toBe(0);
  await work.getByRole("button", { name: "보류 걸기", exact: true }).click();
  await expect(work).toBeHidden();
  await expect(page.getByRole("button", { name: "보류 해제", exact: true })).toBeVisible();
  expect(writes).toBe(1);
  expect(sentMemos).toEqual([memo]);
  expect((await order(page, d.orderNo)).HOLD_YN).toBe("Y");
  // 성공한 시험의 보류는 같은 전용 관리자가 화면에서 해제한다.
  await page.getByRole("button", { name: "보류 해제", exact: true }).click();
  const release = page.getByRole("dialog", { name: "주문 보류 해제" });
  await choose(release.getByRole("combobox", { name: "해제 사유" }), { index: 1 });
  await release.getByRole("textbox").last().fill("전용 시험 보류 해제");
  await release.getByRole("button", { name: "보류 해제", exact: true }).click();
  await expect(release).toBeHidden();
  expect((await order(page, d.orderNo)).HOLD_YN).toBe("N");
});

test("전용 세션: 다른 관리자로 다시 로그인하면 이전 관리자의 열람 사유가 비어 있다", async ({ page }, info) => {
  const d = demo(info), owner = await login(page, d.first);
  await seedAccessReason(page, owner, "OTHER", "이전 전용 관리자 사유");
  await page.goto(`/orders/${d.orderNo}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText(d.orderNo);
  await expire(page);
  await relogin(page, d.second);
  await expect(page.getByRole("combobox", { name: "열람 사유 (개인정보 접속 기록용)" })).toContainText("고르세요");
  await expect.poll(() => page.evaluate(() => sessionStorage.getItem("adminAccessReason"))).toBeNull();
  const r = await page.request.get(`${BACKEND}/api/admin/me`), me = await r.json();
  expect(me.adminUserId).not.toBe(owner);
  await expect.poll(() => page.evaluate(() => localStorage.getItem("adminAccessReasonOwner"))).toBe(String(me.adminUserId));
});

for (const kind of ["covered", "missing"] as const) test(`실제 매출 통계: ${kind === "covered" ? "집계 기간에는 누락 안내가 없다" : "누락일이 있는 기간에는 API와 같은 안내가 있다"}`, async ({ page }, info) => {
  const d = demo(info);
  await login(page, d.first);
  const span = d[kind], params = new URLSearchParams(span);
  const response = page.waitForResponse(r => {
    const u = new URL(r.url());
    return u.pathname === "/api/admin/stats/sales" && u.searchParams.get("from") === span.from && u.searchParams.get("to") === span.to;
  });
  await page.goto(`/stats/sales?${params}`);
  const r = await response;
  expect(r.ok()).toBe(true);
  const data = await r.json();
  expect(Array.isArray(data.rows)).toBe(true);
  expect(Array.isArray(data.coverage?.missingDates)).toBe(true);
  const dates = [...new Set<string>(data.coverage.missingDates)];
  if (kind === "covered") { expect(dates).toHaveLength(0); expect(data.rows.length).toBeGreaterThan(0); }
  else expect(dates.length).toBeGreaterThan(0);
  await expect(page.locator("main table").getByRole("row").filter({ hasText: "기간 합계" })).toBeVisible();
  const notice = page.getByRole("status").filter({ hasText: "집계가 없어 합계에 빠졌습니다" });
  if (kind === "covered") await expect(notice).toHaveCount(0);
  else { await expect(notice).toBeVisible(); await expect(notice).toContainText(`${dates.length}일(`); await expect(notice).toContainText([...dates].sort()[0].slice(5)); }
  const sum = data.rows.reduce((total: number, row: { netSalesAmt: number }) => {
    expect(Number.isSafeInteger(row.netSalesAmt)).toBe(true);
    expect(Number.isSafeInteger(total + row.netSalesAmt)).toBe(true);
    return total + row.netSalesAmt;
  }, 0);
  await expect(page.locator("main table").getByRole("row").filter({ hasText: "기간 합계" }).locator("td b")).toHaveText(`${sum.toLocaleString("ko-KR")}원`);
});
