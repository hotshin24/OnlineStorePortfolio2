import { test, expect } from "../../lib/fixtures";
import { newMember } from "../../lib/member";
import { accountMenu, verifyIdentity } from "../../lib/ui";

// 고객 06 로그인·가입, 09 계정 찾기 (IM-842 C: 쪽과 처리 모두)

test("가입 쪽: 데모 본인인증(새 사람) → 이메일·비밀번호·필수 동의 → 가입되고 로그인 상태", async ({ page }) => {
  await page.goto("/join");
  await verifyIdentity(page, "new");
  const email = `e2e-join-${Date.now()}-${Math.random().toString(36).slice(2, 6)}@monowave.test`;
  await page.getByLabel("Email* (your sign-in ID)").fill(email);
  await page.getByLabel("Password*", { exact: true }).fill("Join1234!");
  await page.getByLabel("Confirm password*").fill("Join1234!");
  await page.getByText("Agree to all").click();
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page.getByRole("link", { name: "Account" }).first()).toBeAttached();
  await expect(page.getByRole("button", { name: "Sign out" }).first()).toBeAttached();
});

test("로그인 쪽: 틀린 비밀번호는 오류, 맞으면 로그인 → 로그아웃", async ({ page, browser }) => {
  const ctx = await browser.newContext({ baseURL: test.info().project.use.baseURL });
  const m = await newMember(ctx.request);
  await ctx.close();
  await page.goto("/login");
  await page.getByLabel("Email address*").fill(m.email);
  await page.getByLabel("Password*").fill("Wrong9999!");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(page.getByText("The email address or password is incorrect.", { exact: false })).toBeVisible();
  await page.getByLabel("Password*").fill(m.password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  const signOut = page.getByRole("button", { name: "Sign out" }).first();
  await expect(signOut).toBeAttached();
  await page.waitForURL((u) => !u.pathname.startsWith("/login"));   // 로그인 쪽은 끝나면 돌아갈 주소로 바로 보낸다
  await page.goto("/account");
  await expect(page.getByRole("heading", { name: /My Profile/ })).toBeVisible();
  await (await accountMenu(page)).getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByRole("link", { name: "Sign in" }).first()).toBeAttached();
});

test("로그인 팝업: 헤더 Sign in으로 열고 닫음", async ({ page }) => {
  await page.goto("/");
  const signIn = page.getByRole("link", { name: "Sign in" }).first();
  if (!(await signIn.isVisible())) await page.getByRole("button", { name: "Open menu" }).click();
  await page.getByRole("link", { name: "Sign in" }).first().click();
  const popup = page.locator("dialog[open]");
  await expect(popup.getByLabel("Email address*")).toBeVisible();
  await popup.getByRole("button", { name: "Close" }).click();
  await expect(popup).toHaveCount(0);
});

test("계정 찾기: 이메일 찾기(데모 회원) · 잠금 풀기 · 본인인증으로 비밀번호 재설정 탭", async ({ page }) => {
  await page.goto("/find-account");
  await verifyIdentity(page, "member");
  await expect(page.getByText("Your sign-in email")).toBeVisible();
  await expect(page.getByText(/de\*+@monowave\.test/)).toBeVisible();

  await page.getByRole("tab", { name: "Unlock account" }).click();
  await verifyIdentity(page, "member");
  await expect(page.getByText("Your account is unlocked.")).toBeVisible();

  await page.getByRole("tab", { name: "Reset password" }).click();
  await page.getByLabel("Email address*").fill("nobody@monowave.test");
  await page.getByRole("button", { name: /Send email/ }).click();
  await expect(page.getByRole("status").or(page.getByText(/sent|check your email/i)).first()).toBeVisible();
});

test("비밀번호 재설정 링크 쪽: 틀린 토큰이면 만료 안내", async ({ page }) => {
  await page.goto("/reset-password#token=invalid-token-e2e");
  await page.getByLabel("Password*", { exact: true }).fill("Reset1234!");
  await page.getByLabel("Confirm password*").fill("Reset1234!");
  await page.getByRole("button", { name: "Confirm new password" }).click();
  await expect(page.getByText(/expired|no longer valid|invalid/i).first()).toBeVisible();
});
