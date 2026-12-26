import { expect, test } from "../../lib/adminFixtures";
import { ADMIN } from "../../lib/env";

// 근거: C34-012 F045 — 검수 서버 숫자와 API 대조, 기간 변경, 390px 표 끝까지 확인. AI 실행·설정 변경 없음.
test("F045 통합 대시보드: 실제 응답 숫자, 기간 변경과 모바일 표", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 900 });
  const usage = page.waitForResponse(r => {
    const u = new URL(r.url());
    return u.pathname === "/api/admin/ai/usage" && u.searchParams.get("from") !== u.searchParams.get("to") && r.request().method() === "GET";
  });
  await page.goto(`${ADMIN}/ai`);
  const response = await usage;
  expect(response.status()).toBe(200);
  const data = await response.json();
  const fields = [["전체 실행", "totalCnt"], ["성공", "succeededCnt"], ["부분 성공", "partialCnt"], ["실패", "failedCnt"], ["취소", "canceledCnt"], ["진행 중", "activeCnt"]] as const;
  const cards = page.getByRole("list", { name: "최근 7일 실행 현황" });
  for (const [name, key] of fields) {
    const card = cards.getByRole("listitem").filter({ has: page.getByText(name, { exact: true }) });
    await expect(card.locator("b")).toHaveText(`${data.runs[key].toLocaleString("ko-KR")}건`);
  }
  const recent = page.getByRole("region", { name: "최근 실행", exact: true }).last();
  await expect(recent, "실제 최근 실행 자료가 있어야 표 끝을 검증할 수 있다").toBeVisible();
  await expect(recent.locator("tbody tr").first()).toBeVisible();
  await recent.evaluate(el => { el.scrollLeft = el.scrollWidth; });
  const lastCell = recent.locator("tbody tr").last().locator("td").last();
  await lastCell.scrollIntoViewIfNeeded();
  await expect(lastCell).toBeInViewport();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  // 통합 화면은 최근 7일 고정: 연결된 모델·비용에서 사용자가 기간을 바꾸고 응답을 다시 읽는다.
  await page.goto(`${ADMIN}/ai/usage`);
  for (const [from, to] of [["2026-12-01", "2026-12-02"], ["2026-12-03", "2026-12-03"]]) {
    await page.getByLabel("시작일", { exact: true }).fill(from);
    await page.getByLabel("종료일", { exact: true }).fill(to);
    const changed = page.waitForResponse(r => {
      const u = new URL(r.url());
      return u.pathname === "/api/admin/ai/usage" && u.searchParams.get("from") === from && u.searchParams.get("to") === to;
    });
    await page.getByRole("button", { name: "조회", exact: true }).click();
    const result = await changed;
    expect(result.status()).toBe(200);
    const body = await result.json();
    await expect(page.getByRole("heading", { name: `기간 합계 · ${from} ~ ${to}`, exact: true })).toBeVisible();
    await expect(page.getByRole("list", { name: "실행 수", exact: true }).getByRole("listitem").first().locator("b")).toHaveText(body.runs.totalCnt.toLocaleString("ko-KR"));
  }
  const tables = page.locator("main table");
  expect(await tables.count(), "표가 없는 시험 자료는 통과로 세지 않는다").toBeGreaterThan(0);
  for (const table of await tables.all()) {
    const edge = table.locator("thead th").last();
    await edge.evaluate(el => {
      for (let p = el.parentElement; p; p = p.parentElement) {
        if (p.scrollWidth > p.clientWidth && /auto|scroll/.test(getComputedStyle(p).overflowX)) p.scrollLeft = p.scrollWidth;
      }
    });
    await edge.scrollIntoViewIfNeeded();
    await expect(edge).toBeInViewport();
    const row = table.locator("tbody tr").last();
    if (await row.count()) {
      const last = row.locator("td, th").last();
      await last.scrollIntoViewIfNeeded();
      await expect(last).toBeInViewport();
    }
  }
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});
