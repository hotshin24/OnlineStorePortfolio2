import { expect, test } from "../../lib/adminFixtures";
import { outside } from "../../lib/outside";

test("외부 연결: 관리자 화면을 열기만 해서는 다른 회사 서버에 접속하지 않는다 (글꼴을 우리 서버에서, 대기-51 A)", async ({ page, baseURL }) => {
  const seen = outside(page, baseURL!);
  for (const u of ["/", "/orders", "/payments", "/shipments", "/stocks", "/products/styles", "/products/price-changes", "/products/masters/brands", "/members", "/stats/sales", "/batches", "/notifications/templates", "/codes", "/admin-users", "/dashboards/orders"]) {
    await page.goto(u);
    await page.waitForLoadState("networkidle", { timeout: 5_000 }).catch(() => {});
  }
  expect([...seen]).toEqual([]);
  expect(await page.evaluate(() => [...document.fonts].filter((f) => f.status === "loaded").map((f) => f.family.replace(/"/g, "")))).toEqual(expect.arrayContaining(["Roboto", "Noto Sans KR"]));
});
