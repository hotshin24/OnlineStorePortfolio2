import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

for (const other of [false, true]) test(`관리자 재로그인 후 미전송 글 ${other ? "다른 계정이면 폐기" : "같은 계정이면 유지"}`, async ({ page }) => {
  await adminSession(page, []);
  await page.goto(ADMIN);
  await page.getByRole("button", { name: "AI 도우미" }).click();
  const text = "아직 보내지 않은 긴 업무 메모";
  await page.getByRole("textbox", { name: "질문" }).fill(text);
  let authenticated = false;
  await page.route("**/api/admin/me", r => json(r, authenticated ? {
    adminUserId: other ? 2 : 1, loginId: "admin.root", adminNm: "시험", stage: "ACTIVE", permissions: [], warehouseScopes: [],
  } : { code: "UNAUTHORIZED" }, authenticated ? 200 : 401));
  await page.route("**/api/admin/auth/login", r => json(r, { passwordChangeRequired: false }));
  await page.route("**/api/admin/auth/mfa/send", r => json(r, {}));
  await page.route("**/api/admin/auth/mfa", r => { authenticated = true; return json(r, {}); });
  await page.evaluate(() => window.dispatchEvent(new Event("admin-session-expired")));
  const dialog = page.getByRole("dialog", { name: "다시 로그인" });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("로그인 ID").fill("admin.root");
  await dialog.getByLabel("비밀번호", { exact: true }).fill("test-password");
  await dialog.getByRole("button", { name: "로그인", exact: true }).click();
  await dialog.getByLabel("인증번호", { exact: true }).fill("123456");
  await dialog.getByRole("button", { name: "확인", exact: true }).click();
  await expect(dialog).toHaveCount(0);
  if (other) await expect(page.getByRole("textbox", { name: "질문" })).toHaveCount(0);
  else await expect(page.getByRole("textbox", { name: "질문" })).toHaveValue(text);
  const stored = await page.evaluate(() => [...Object.values(localStorage), ...Object.values(sessionStorage)].join("\n"));
  expect(stored).not.toContain(text);
});
