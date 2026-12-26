import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

for (const [name, endpoint, path, permission] of [
  ["매출", "sales", "sales", "SYS_STAT_SALES"],
  ["상품", "products", "products", "SYS_STAT_PRODUCT"],
  ["회원", "members", "members", "SYS_STAT_MEMBER"],
]) {
  test(`${name} 통계의 빠진 날과 0건 집계를 구분한다`, async ({ page }) => {
    await adminSession(page, [`${permission}:READ`], []);
    await page.route(`**/api/admin/stats/${endpoint}?*`, r => json(r, {
      rows: [], coverage: { missingDates: ["2026-12-01", "2026-12-02", "2026-12-04", "2026-12-06", "2026-12-08"], liveDate: "2026-12-26" },
    }));
    await page.goto(`${ADMIN}/stats/${path}?from=2026-12-01&to=2026-12-26`);
    await expect(page.getByRole("status").filter({ hasText: "집계가 없어 합계에 빠졌습니다" })).toContainText("5일(12-01~12-02, 12-04, 12-06 외 1일)");
    await expect(page.getByText("12-26은 집계 전 값입니다.")).toBeVisible();
  });
}

test("회원 상태와 등급에만 늦게 채운 날짜를 표시한다", async ({ page }) => {
  await adminSession(page, ["SYS_STAT_MEMBER:READ"], []);
  await page.route("**/api/admin/stats/members?*", r => json(r, {
    rows: [{ statDt: "2026-12-10", joinChannelCd: "PC", joinCnt: 0, activeMemberCnt: 5, gradeMemberCount: { WELCOME: 5 } }],
    coverage: { missingDates: [], liveDate: null }, lateDates: [{ statDt: "2026-12-10", createdDt: "2026-12-26" }],
  }));
  await page.goto(`${ADMIN}/stats/members?from=2026-12-01&to=2026-12-10`);
  await expect(page.getByText("나중에 채운 값(2026-12-26 집계)")).toHaveCount(2);
  await expect(page.getByText("집계가 없어 합계에 빠졌습니다", { exact: false })).toHaveCount(0);
});

test("이전 배열 응답과 0건 집계 행에는 누락 안내를 만들지 않는다", async ({ page }) => {
  await adminSession(page, ["SYS_STAT_SALES:READ"], []);
  await page.route("**/api/admin/stats/sales?*", r => json(r, [{ salesDt: "2026-12-01", paidOrderCnt: 0, netSalesAmt: 0 }]));
  await page.goto(`${ADMIN}/stats/sales?from=2026-12-01&to=2026-12-01`);
  await expect(page.getByRole("table").getByText("2026-12-01", { exact: true })).toBeVisible();
  await expect(page.getByText("집계가 없어 합계에 빠졌습니다", { exact: false })).toHaveCount(0);
});

test("현재 표시한 마지막 날짜와 다른 lateDates는 상태와 등급에 적용하지 않는다", async ({ page }) => {
  await adminSession(page, ["SYS_STAT_MEMBER:READ"], []);
  await page.route("**/api/admin/stats/members?*", r => json(r, {
    rows: [{ statDt: "2026-12-11", joinChannelCd: "PC", activeMemberCnt: 5 }],
    lateDates: [{ statDt: "2026-12-10", createdDt: "2026-12-26" }],
  }));
  await page.goto(`${ADMIN}/stats/members?from=2026-12-01&to=2026-12-11`);
  await expect(page.locator("figcaption").filter({ hasText: /^회원 상태 \(2026-12-11\)$/ })).toBeVisible();
  await expect(page.getByText("나중에 채운 값", { exact: false })).toHaveCount(0);
});
