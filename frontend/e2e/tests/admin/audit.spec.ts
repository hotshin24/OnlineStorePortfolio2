import { type Page } from "@playwright/test";
import { dialog, expect, test } from "../../lib/adminFixtures";

// 관리자 16 감사 기록 (IM-729~IM-734): 접속 기록 목록 → 상세(정보주체 회원 조건이면 유형별 건수), 점검 요약 → 점검 완료,
// 작업 로그 → 상세, 데이터 변경 로그 → 상세(바뀐 값).

/** 구역 카드 (제목 h2, 상세 칸 안의 가장 안쪽 section) */
const card = (page: Page, title: string | RegExp) =>
  page.locator("section").filter({ has: page.getByRole("heading", { level: 2, name: title, exact: typeof title === "string" }) }).last();
const firstRowDetail = async (page: Page) => {
  const rows = page.getByRole("region", { name: "목록" }).locator("tbody tr[aria-selected]");
  await expect(rows.first()).toBeVisible();
  await rows.first().click();
  await expect(page).toHaveURL(/id=\d+/);
};

test("개인정보 접속 기록: 목록 → 상세", async ({ page }) => {
  await page.goto("/pii-access-logs");
  await firstRowDetail(page);
  await expect(card(page, "누가·어디서")).toBeVisible();
  await expect(card(page, "무엇을")).toBeVisible();
});

test("접속 기록 점검: 요약 → 점검 완료", async ({ page }) => {
  await page.goto("/pii-access-logs/review");
  await expect(card(page, /^점검 요약/)).toBeVisible();
  await page.getByRole("button", { name: "점검 완료" }).click();
  const d = dialog(page, "접속 기록 점검 완료");
  await d.getByRole("textbox", { name: "처리·조치 내용 (필수, 500자)" }).fill("이상 없음 확인 (화면 테스트)");
  await d.getByRole("button", { name: "점검 완료", exact: true }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("status").first()).toBeVisible();
});

test("작업 로그 → 상세, 데이터 변경 로그 → 바뀐 값", async ({ page }) => {
  await page.goto("/action-logs");
  await firstRowDetail(page);
  await expect(card(page, "작업")).toBeVisible();
  await page.goto("/action-logs/data-changes");
  await firstRowDetail(page);
  await expect(card(page, "바뀐 값")).toBeVisible();
});
