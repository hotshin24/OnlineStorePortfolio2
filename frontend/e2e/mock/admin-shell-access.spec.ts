import { expect, test } from "@playwright/test";
import { ADMIN, CUSTOMER, adminSession, json, memberSession } from "./lib";

test("관리자 390px 머리줄이 가로로 넘치지 않는다", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await adminSession(page, []);
  await page.goto(ADMIN);
  await expect(page.getByRole("button", { name: "로그아웃" })).toBeVisible();
  const width = await page.locator("header").first().evaluate(e => ({ left: e.getBoundingClientRect().left, right: e.getBoundingClientRect().right, excess: e.scrollWidth-e.clientWidth }));
  expect(width.left).toBeGreaterThanOrEqual(0);
  expect(width.right).toBeLessThanOrEqual(390);
  expect(width.excess).toBeLessThanOrEqual(0);
});

test("재로그인 초점을 첫 칸으로 옮기고 같은 계정이면 작성 칸으로 돌려준다", async ({ page }) => {
  await adminSession(page, []);
  await page.goto(ADMIN);
  await page.getByRole("button", { name: "AI 도우미" }).click();
  const input = page.getByRole("textbox", { name: "질문" });
  await input.fill("보관하지 않은 메모");
  let authenticated = false;
  await page.route("**/api/admin/me", r => json(r, authenticated ? { adminUserId: 1, loginId: "admin.root", adminNm: "시험", stage: "ACTIVE", permissions: [], warehouseScopes: [] } : { code: "UNAUTHORIZED" }, authenticated?200:401));
  await page.route("**/api/admin/auth/login", r => json(r, { passwordChangeRequired: false }));
  await page.route("**/api/admin/auth/mfa", r => { authenticated=true;return json(r, {}); });
  await page.evaluate(() => window.dispatchEvent(new Event("admin-session-expired")));
  const dialog=page.getByRole("dialog", { name: "다시 로그인" });
  await expect(dialog.getByLabel("로그인 ID")).toBeFocused();
  await expect(page.locator("[inert]")).toHaveCount(1);
  await dialog.getByLabel("로그인 ID").fill("admin.root");
  await dialog.getByLabel("비밀번호", { exact:true }).fill("password");
  await dialog.getByRole("button", {name:"로그인",exact:true}).click();
  await dialog.getByLabel("인증번호").fill("123456");
  await dialog.getByRole("button", {name:"확인",exact:true}).click();
  await expect(dialog).toHaveCount(0);
  await expect(input).toBeFocused();
  await expect(input).toHaveValue("보관하지 않은 메모");
});

test("사이즈 AI 설명이 닫혀도 실측 비교는 남는다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", r=>json(r, []));
  await page.goto(`${CUSTOMER}/products/MOCK006`);
  await page.getByRole("button", {name:"Find my size"}).click();
  const dialog=page.getByRole("dialog", {name:"AI Studio"});
  await expect(dialog.getByRole("heading", {name:"Compare measurements"})).toBeVisible();
  await expect(dialog.getByRole("heading", {name:"About this item"})).toHaveCount(0);
  await expect(dialog.getByRole("group", {name:"Ask about this item"})).toHaveCount(0);
});
