import { expect, test } from "../../lib/adminFixtures";

// 읽기 전용 화면은 서버 기록을 읽어 값과 상세 연결을 대조한다. 외부 AI 실행을 만들지 않는다.
test("AI 서비스: 서버 운영 중·중지 수를 재조회한 화면과 대조", async ({ page, admin }) => {
  const d = await admin.call<{ services: { running: boolean }[] }>("GET", "/api/admin/ai/services");
  await page.goto("/ai/services");
  await expect(page.getByRole("status")).toContainText(`운영 중 ${d.services.filter(x => x.running).length}`);
  await expect(page.getByRole("status")).toContainText(`중지 ${d.services.filter(x => !x.running).length}`);
  await page.reload();
  await expect(page.getByRole("heading", { level: 3 })).toHaveCount(15);
});

test("모델·비용: 기간을 바꿔 조회하고 서버의 실행 수와 예산을 대조", async ({ page, admin }) => {
  const to = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 10);
  const d = await admin.call<{ runs: { totalCnt: number }; budgets: { remainingUsd: number }[] }>("GET", `/api/admin/ai/usage?from=${to}&to=${to}`);
  await page.goto(`/ai/usage?from=${to}&to=${to}`);
  await expect(page.getByRole("list", { name: "실행 수", exact: true })).toContainText(d.runs.totalCnt.toLocaleString("ko-KR"));
  await expect(page.getByRole("heading", { name: `기간 합계 · ${to} ~ ${to}` })).toBeVisible();
  expect(d.budgets.every(x => Number.isFinite(x.remainingUsd))).toBe(true);
});

test("AI 품질: 서버의 독립 검증 상태가 서비스 카드에 반영", async ({ page, admin }) => {
  const d = await admin.call<{ items: { state: string }[] }>("GET", "/api/admin/ai/verifications");
  await page.goto("/ai/services");
  await expect(page.getByRole("heading", { level: 3 })).toHaveCount(15);
  const text = { VERIFIED_REAL: "검증 완료 (실제 AI)", VERIFIED_TEST: "검증 완료 (테스트 모델)", RECHECK: "재검증 대기", UNVERIFIED: "미검증" };
  expect(d.items.every(x => x.state in text)).toBe(true);
  // 서버가 빈 기록을 주어도 임의의 검증 완료를 만들지 않는다.
  if (!d.items.length) await expect(page.getByText("미검증", { exact: true })).toHaveCount(15);
  await expect(page.locator("main")).toContainText("테스트 모델은 외부 AI를 호출하지 않는 시험용 응답입니다.");
});

test("쇼핑 대회: 실제 저장 기록의 상세 결과를 다시 읽어 대조", async ({ page, admin }) => {
  const d = await admin.call<{ items: { id: string; contestNo: string | null }[]; unreadableCnt: number }>("GET", "/api/admin/ai/contests");
  await page.goto("/ai/contests");
  if (!d.items.length) {
    await expect(page.getByText("아직 저장된 대회 기록이 없습니다.")).toBeVisible();
    await page.reload();
    await expect(page.getByRole("link", { name: /^CONTEST/ })).toHaveCount(0);
    return;
  }
  const r = d.items[0];
  const detail = await admin.call<{ customers: { personaNm: string }[] }>("GET", `/api/admin/ai/contests/${encodeURIComponent(r.id)}`);
  await page.getByRole("link", { name: r.contestNo ?? r.id, exact: true }).click();
  for (const c of detail.customers) await expect(page.locator("main")).toContainText(c.personaNm);
  await page.reload();
  for (const c of detail.customers) await expect(page.locator("main")).toContainText(c.personaNm);
});
