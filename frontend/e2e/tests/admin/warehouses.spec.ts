import { type Page } from "@playwright/test";
import { dialog, expect, pickOther, test, choose } from "../../lib/adminFixtures";

// 관리자 11 창고·로케이션 (IM-658~IM-660): 창고 목록·상세, 로케이션 등록·용도 변경·사용 중지·다시 사용.

const ok = async (page: Page, title: string | RegExp, okText: string | RegExp) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText }).last().click();
  await expect(d).toBeHidden();
};

test("로케이션 등록 → 용도 변경 → 사용 중지 → 다시 사용", async ({ page, browserName }) => {
  await page.goto("/warehouses");
  await page.getByRole("row", { name: /ICH01/ }).first().click();   // 줄 전체가 눌리는 표
  await expect(page.getByRole("heading", { level: 1 })).toContainText("ICH01");
  // 브라우저마다 다른 구역 문자, 열·단은 실행마다 다르게 (로케이션 코드는 다시 쓰지 못함)
  const zone = { chromium: "X", firefox: "Y", webkit: "Z" }[browserName] ?? "X";
  const row = String(Math.floor(Math.random() * 90) + 10), level = String(Math.floor(Math.random() * 9) + 1);
  await page.getByRole("button", { name: "로케이션 등록" }).click();
  const r = dialog(page, "로케이션 등록");
  await r.getByLabel("구역 (필수)").fill(zone);
  await r.getByLabel("열 (필수)").fill(row);
  await r.getByLabel("단 (필수)").fill(level);
  await ok(page, "로케이션 등록", "등록");
  const code = new RegExp(`${zone}-${row}-0?${level}`);
  const loc = page.getByRole("row", { name: code }).first();
  await expect(loc).toBeVisible();
  await loc.getByRole("button", { name: "용도 변경" }).click();
  await pickOther(dialog(page, /용도 변경/).getByRole("combobox", { name: "용도" }));
  await ok(page, /용도 변경/, "용도 변경");
  await loc.getByRole("button", { name: "사용 중지" }).click();
  await choose(dialog(page, /사용 중지/).getByRole("combobox", { name: "중지 사유" }), { index: 1 });
  await ok(page, /사용 중지/, "사용 중지");
  await expect(loc).toContainText(/중지/);
  // 근거: C34-003 1항, 재고 창고·로케이션 정책 — 중지와 재사용은 새 조회에도 반영된다.
  await page.reload();
  await expect(loc).toContainText(/중지/);
  await loc.getByRole("button", { name: "다시 사용" }).click();
  await ok(page, /다시 사용/, "다시 사용");
  await page.reload();
  await expect(loc.getByRole("button", { name: "사용 중지", exact: true })).toBeVisible();
  await expect(loc.getByRole("button", { name: "다시 사용", exact: true })).toHaveCount(0);
});
