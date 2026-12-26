import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 시험 응답만 사용. 실제 집계 정확도는 연동 시험에서 확인한다.
async function open(page: Page, name: string, sections: object) {
  await adminSession(page, ["ORD_ORDER:READ", "SYS_NOTIFICATION:READ", "SYS_STAT_SALES:READ"], []);
  await page.route(`**/api/admin/dashboards/${name}**`, r => json(r, { name, baseAt: "2026-12-26T15:00:00", sections }));
  await page.goto(`${ADMIN}/dashboards/${name}`);
}
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).analyze()).violations.map(v => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  await expect(page.getByRole("main")).not.toContainText(/NaN|undefined/);
}
for (const sent of [0, 8]) test(`알림: 분모 ${sent === 0 ? "0이면 게이지 없음" : "있으면 대기 제외 성공률"}`, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await open(page, "notifications", { today: { channels: { SMS: { sent, failed: sent === 0 ? 0 : 2, waiting: 5 } }, fallback: 0, suppressed: 0 }, trend: [], types: [], failures: [] });
  const gauge = page.getByRole("img", { name: /^발송 성공률/ });
  if (sent === 0) await expect(gauge).toHaveCount(0);
  else await expect(gauge).toHaveAccessibleName(/80\.0%.*대기·발송 안 함 제외/);
  await expect(page.getByRole("list", { name: "오늘 채널별 구성" })).toContainText(`접수·도달 ${sent}`);
  await clean(page);
});
test("주문: 응답에 있는 단계만 표시하고 기존 할 일 링크를 유지", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const sales = { orderAmt: 10000, orderCnt: 2, paidAmt: 8000, paidCnt: 1 };
  await open(page, "orders", { sales: { today: sales, month: sales, monthFrom: "2026-12-01" }, listFrom: "2026-09-26", todo: { PAYMENT_PENDING: 1, SHIPMENT_REQUESTED: 2 }, done: {}, trend: [] });
  const stages = page.getByRole("list", { name: "현재 주문 단계" });
  await expect(stages.getByRole("listitem")).toHaveCount(2);
  await expect(stages).not.toContainText("배송 중");
  await expect(page.getByRole("list", { name: "오늘의 할 일" }).getByRole("link", { name: /결제 대기/ })).toHaveAttribute("href", /status=PAYMENT_PENDING/);
  await expect(page.getByRole("list", { name: "오늘 주문 요약" })).toContainText("10,000원");
  await clean(page);
});
