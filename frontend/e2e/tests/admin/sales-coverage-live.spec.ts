import { expect, test } from "../../lib/adminFixtures";

// 근거: stat_content.py ST-6 A·ST-12 A·ST-13 A — 오늘 원천과 저장 일 집계의 기간 합계를 재조회한다.
// 누락 안내 문구·일수의 독립 정책 근거는 없음: 기존 C34-005 관측 계약을 유지, 1번/31번 확인 필요.
for (const kind of ["covered", "missing"] as const) test(`실제 매출 통계: ${kind === "covered" ? "집계 기간에는 누락 안내가 없다" : "누락일이 있는 기간에는 API와 같은 안내가 있다"}`, async ({ page, admin }) => {
  // 자료 검색만 하며 집계 배치나 DB 변경을 하지 않는다. 오늘은 KST 기준이다.
  const today = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 10);
  const from = new Date(Date.now() + 9 * 3600_000 - 90 * 86400_000).toISOString().slice(0, 10);
  const probe = await admin.call<{ rows: { salesDt: string }[]; coverage: { missingDates: string[] } }>("GET", `/api/admin/stats/sales?from=${from}&to=${today}`);
  expect(Array.isArray(probe.coverage?.missingDates), "자료 검색 API의 누락일 메타데이터 필요").toBe(true);
  const date = kind === "covered" ? probe.rows.find(r => !probe.coverage.missingDates.includes(r.salesDt))?.salesDt : probe.coverage.missingDates[0];
  expect(date, `자료의 잘못: 최근 90일에 ${kind} 날짜 없음; 1번/36번 집계 자료 준비 필요`).toMatch(/^\d{4}-\d{2}-\d{2}$/);
  const span = kind === "covered" ? { from: date!, to: date! } : { from, to: today };
  const params = new URLSearchParams(span);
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
