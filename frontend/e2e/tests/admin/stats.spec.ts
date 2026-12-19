import { expect, test } from "../../lib/adminFixtures";

// 관리자 17·20 통계 (IM-739~IM-745, IM-768~IM-772): 매출·상품·회원·유입 경로 조회와 엑셀 내려받기, 홈 요약 카드.

const download = async (page: import("@playwright/test").Page) => {
  const d = page.waitForEvent("download");
  await page.getByRole("button", { name: "엑셀 내려받기" }).click();
  expect((await d).suggestedFilename()).toMatch(/\.xlsx$/);
};

test("홈 요약 카드", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByText(/순매출/).first()).toBeVisible();
});

test("매출 통계: 조회 → 엑셀", async ({ page }) => {
  await page.goto("/stats/sales");
  await page.getByRole("button", { name: "조회" }).click();
  await expect(page.locator("main table").first()).toBeVisible();
  await download(page);
});

test("상품 통계: 묶음 기준 바꿔 조회 → 엑셀", async ({ page }) => {
  await page.goto("/stats/products");
  await page.getByRole("combobox", { name: "묶음 기준" }).selectOption({ index: 1 });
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
