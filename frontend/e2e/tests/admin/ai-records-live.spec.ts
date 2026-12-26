import { AI_SERVICES } from "../../../admin/src/config/aiCenter";
import { expect, test } from "../../lib/adminFixtures";

// 읽기 전용 화면은 서버 기록을 읽어 값과 상세 연결을 대조한다. 외부 AI 실행을 만들지 않는다.
test("AI 서비스: 서버 운영 중·중지 수를 재조회한 화면과 대조", async ({ page, admin }) => {
  const d = await admin.call<{ services: { running: boolean }[] }>("GET", "/api/admin/ai/services");
  await page.goto("/ai/services");
  await expect(page.getByRole("status").filter({ hasText: "운영 중" })).toContainText(`운영 중 ${d.services.filter(x => x.running).length}`);
  await expect(page.getByRole("status").filter({ hasText: "운영 중" })).toContainText(`중지 ${d.services.filter(x => !x.running).length}`);
  await page.reload();
  await expect(page.getByRole("heading", { level: 3 })).toHaveCount(15);
});

test("모델·비용: 기간을 바꿔 조회하고 서버의 실행 수와 예산을 대조", async ({ page, admin }) => {
  const to = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 10);
  const d = await admin.call<{ runs: { totalCnt: number }; budgets: { remainingUsd: number }[] }>("GET", `/api/admin/ai/usage?from=${to}&to=${to}`);
  await page.goto(`/ai/usage?from=${to}&to=${to}`);
  await expect(page.getByRole("list", { name: "실행 수", exact: true }).getByRole("listitem").first().locator("b")).toHaveText(d.runs.totalCnt.toLocaleString("ko-KR"));
  await expect(page.getByRole("heading", { name: `기간 합계 · ${to} ~ ${to}` })).toBeVisible();
  expect(d.budgets.every(x => Number.isFinite(x.remainingUsd))).toBe(true);
});

test("AI 품질: 서버의 독립 검증 상태가 서비스 카드에 반영", async ({ page, admin }) => {
  type Verification = { agentCd: string; state: "VERIFIED_REAL" | "VERIFIED_TEST" | "RECHECK" | "UNVERIFIED"; result: string | null };
  const d = await admin.call<{ items: Verification[] }>("GET", "/api/admin/ai/verifications");
  const states = await admin.call<{ services: { agentCd: string; running: boolean }[] }>("GET", "/api/admin/ai/services");
  await page.goto("/ai/services");
  const text = { VERIFIED_REAL: "검증 완료 (실제 AI)", VERIFIED_TEST: "검증 완료 (테스트 모델)", RECHECK: "재검증 대기", UNVERIFIED: "미검증" };
  for (const service of AI_SERVICES.flatMap(g => g.items)) {
    const card = page.getByRole("listitem").filter({ has: page.getByRole("heading", { level: 3, name: service.name, exact: !service.en }) });
    const v = d.items.find(x => x.agentCd === service.agentCd);
    const st = states.services.find(x => x.agentCd === service.agentCd);
    const status = v?.state ?? "UNVERIFIED";
    const paused = !!st && !st.running && status.startsWith("VERIFIED");
    await expect(card.locator("dd").nth(1)).toContainText(paused ? "검증 기록 있음 (중지 상태)" : text[status]);
    if (v?.result) {
      await card.getByText("검증 내역", { exact: true }).click();
      await expect(card).toContainText(v.result);
    }
  }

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

test("AI 품질 검증: 시험 차례·고객 기록을 서버와 대조", async ({ page, admin }) => {
  const list = await admin.call<{ items: { runNo: string }[] }>("GET", "/api/admin/ai/test-runs?page=1&size=50");
  await page.goto("/ai/test-runs");
  if (!list.items.length) {
    await expect(page.getByText("아직 돌린 시험이 없습니다.")).toBeVisible();
    await page.reload(); await expect(page.getByText("아직 돌린 시험이 없습니다.")).toBeVisible();
    return;
  }
  const r = list.items[0];
  const detail = await admin.call<{ customers: { personaNm: string }[] }>("GET", `/api/admin/ai/test-runs/${encodeURIComponent(r.runNo)}`);
  await page.getByRole("link", { name: r.runNo, exact: true }).click();
  for (const customer of detail.customers) await expect(page.locator("main")).toContainText(customer.personaNm);
  await page.reload(); await expect(page.locator("main")).toContainText(r.runNo);
});
