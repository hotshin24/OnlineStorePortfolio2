import { type Page } from "@playwright/test";
import { browserNo } from "../../lib/admin";
import { dialog, expect, pickOption, test } from "../../lib/adminFixtures";

// 관리자 25 PG 설정 (IM-886~IM-889): 라우팅 등록(예정) → 편집 → 삭제, 코드 대응 등록 → 삭제.
// 세 브라우저가 겹치지 않게 적용 기간·PG 값을 브라우저마다 다르게(우선순위도 실행마다 무작위) 하고, 만든 행은 끝에 지운다.

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
const card = (page: Page, title: string) =>
  page.locator("section").filter({ has: page.getByRole("heading", { level: 2, name: title, exact: true }) }).last();
const kstAt = (days: number) => {
  const d = new Date(Date.now() + 9 * 3600_000 + days * 86400_000);
  return `${d.toISOString().slice(0, 10)}T10:00`;
};

test("라우팅: 예정 행 등록 → 우선순위 편집 → 삭제", async ({ page, browserName }) => {
  const b = browserNo(browserName);
  const mid = `E2E${browserName.slice(0, 2).toUpperCase()}${Date.now() % 100000}`;
  await page.goto("/pg-settings");
  await expect(page.getByRole("navigation", { name: "PG 설정 유형" })).toBeVisible();
  await page.getByRole("button", { name: "새 라우팅" }).click();
  const d = dialog(page, "새 라우팅");
  await pickOption(d.getByRole("combobox", { name: "적용 범위" }), /수단 지정/);
  await pickOption(d.getByRole("combobox", { name: "결제 수단" }), /카드/);
  await d.getByRole("combobox", { name: "PG" }).selectOption({ index: 1 });
  await d.getByRole("textbox", { name: "상점 아이디 (MID, 50자)" }).fill(mid);
  // 겹침(같은 우선순위·기간)을 피하려고 하루짜리 기간을 브라우저·실행마다 다른 날로 (앞선 실행이 남긴 행과도 겹치지 않게)
  const day = 200 + b * 300 + Math.floor(Math.random() * 290);
  const prio = 20 + Math.floor(Math.random() * 60);
  await d.getByRole("textbox", { name: /^우선순위/ }).fill(String(prio));
  await d.getByLabel("적용 시작").fill(kstAt(day));
  await d.getByLabel(/^적용 종료/).fill(kstAt(day + 1));
  await ok(page, "새 라우팅", "등록");
  await expect(page.getByRole("status").filter({ hasText: "등록했습니다" })).toBeVisible();
  const set = card(page, "설정");
  await expect(set).toContainText(mid);
  await set.getByRole("button", { name: "편집" }).click();
  await dialog(page, /편집$/).getByRole("textbox", { name: /^우선순위/ }).fill(String(prio + 1));
  await ok(page, /편집$/, "저장");
  await expect(set).toContainText(String(prio + 1));
  await set.getByRole("button", { name: "삭제" }).click();
  await ok(page, /삭제$/, "삭제");
  await expect(page.getByRole("status").filter({ hasText: "지웠습니다" })).toBeVisible();
});

test("코드 대응: 등록 → 삭제", async ({ page, browserName }) => {
  const val = `E${browserNo(browserName)}${Date.now() % 1000000}`;
  await page.goto("/pg-settings/code-mappings");
  await page.getByRole("button", { name: "새 코드 대응" }).click();
  const d = dialog(page, "새 코드 대응");
  await d.getByRole("combobox", { name: "PG" }).selectOption({ index: 1 });
  await pickOption(d.getByRole("combobox", { name: "대응 코드 그룹" }), /카드/);
  await d.getByRole("textbox", { name: "PG 쪽 값 (20자)" }).fill(val);
  await d.getByRole("combobox", { name: "표준 코드" }).selectOption({ index: 1 });
  await ok(page, "새 코드 대응", "등록");
  const set = card(page, "설정");
  await expect(set).toContainText(val);
  await set.getByRole("button", { name: "삭제" }).click();
  await ok(page, /삭제$/, "삭제");
  await expect(page.getByRole("status").filter({ hasText: "지웠습니다" })).toBeVisible();
});
