import { expect, test, choose } from "../../lib/adminFixtures";

// 관리자 17·20 통계 (IM-739~IM-745, IM-768~IM-772): 매출·상품·회원·유입 경로 조회와 엑셀 내려받기, 홈 요약 카드.

const download = async (page: import("@playwright/test").Page) => {
  const d = page.waitForEvent("download");
  await page.getByRole("button", { name: "엑셀 내려받기" }).click();
  expect((await d).suggestedFilename()).toMatch(/\.xlsx$/);
};

test("홈 요약 카드: 맨 위, 결제 완료 주문 → 오늘 결제 완료 주문 목록 (IM-933 A, IM-934 A)", async ({ page }) => {
  await page.goto("/");
  const summary = page.getByRole("region", { name: /오늘 요약/ });
  await expect(summary.getByText(/순매출/)).toBeVisible();
  await summary.getByRole("link", { name: /결제 완료 주문/ }).click();
  await expect(page).toHaveURL(/\/orders\?paidFrom=\d{4}-\d{2}-\d{2}&paidTo=\d{4}-\d{2}-\d{2}&excludeTest=true/);
  await expect(page.getByLabel("결제 완료 시작일")).not.toHaveValue("");
});

test("홈 탭: 오늘의 할 일 칸 → 목록, 현황 탭 전환, 메뉴 탭 카드 (관리자 29, IM-938~IM-942)", async ({ page }) => {
  await page.goto("/");
  const todo = page.getByRole("region", { name: /오늘의 할 일/ });
  await expect(todo.getByRole("link", { name: /출고 대기/ })).toBeVisible();
  await expect(page.getByRole("tab", { name: "일별 매출 현황" })).toHaveAttribute("aria-selected", "true");
  await page.getByRole("tab", { name: "주문 처리 현황" }).click();
  await expect(page.getByRole("tabpanel")).toContainText("창고 출발 출고");
  await expect(page.getByRole("tabpanel")).toContainText("최근 30일 합계");
  await expect(page.getByRole("complementary", { name: "보조 정보" })).toContainText("내 정보");
  await page.getByRole("link", { name: "메뉴", exact: true }).click();
  await expect(page).toHaveURL(/\?tab=menu/);
  await expect(page.getByRole("link", { name: /PRD_STYLE/ })).toBeVisible();
  await page.goto("/");
  await todo.getByRole("link", { name: /출고 대기/ }).click();
  await expect(page).toHaveURL(/\/shipments\?status=READY&openOnly=true/);
});

test("매출 통계: 날짜는 최신이 위, 머리칸을 누르면 오래된 순 (IM-935 B)", async ({ page }) => {
  await page.goto("/stats/sales");
  await page.getByRole("button", { name: "조회" }).click();
  const dates = page.locator("main table tbody tr td:first-child").filter({ hasText: /^\d{4}-\d{2}-\d{2}/ });
  await expect(dates.first()).toBeVisible();
  const first = (await dates.allInnerTexts()).map((s) => s.slice(0, 10));
  expect(first).toEqual([...first].sort().reverse());
  await page.getByRole("button", { name: /일자, 최신 순/ }).click();
  const after = (await dates.allInnerTexts()).map((s) => s.slice(0, 10));
  expect(after).toEqual([...after].sort());
});

test("매출 통계: 조회 → 엑셀", async ({ page }) => {
  await page.goto("/stats/sales");
  await page.getByRole("button", { name: "조회" }).click();
  await expect(page.locator("main table").first()).toBeVisible();
  await download(page);
});

test("상품 통계: 묶음 기준 바꿔 조회 → 엑셀", async ({ page }) => {
  await page.goto("/stats/products");
  await choose(page.getByRole("combobox", { name: "묶음 기준" }), { index: 1 });
  await page.getByRole("button", { name: "조회" }).click();
  await expect(page.locator("main table").first()).toBeVisible();
  await download(page);
});

test("회원 통계 → 유입 경로 탭", async ({ page }) => {
  await page.goto("/stats/members");
  await page.getByRole("button", { name: "조회" }).click();
  await expect(page.locator("main table").first()).toBeVisible();
  await download(page);
  await page.getByRole("link", { name: /유입 경로/ }).click();
  await expect(page).toHaveURL(/\/stats\/members\/attribution/);
  await page.getByRole("button", { name: "조회" }).click();
  await expect(page.locator("main table").first()).toBeVisible();
});
