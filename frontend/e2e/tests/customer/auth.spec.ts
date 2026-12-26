import { test, expect } from "../../lib/fixtures";
import { H, newMember } from "../../lib/member";
import { accountMenu, ready, submitLogin, verifyIdentity } from "../../lib/ui";

// 고객 06 로그인·가입, 09 계정 찾기 (IM-842 C: 쪽과 처리 모두)

// 근거: 회원 정책 content.py(1-B, 2-A) — 이메일 로그인 수단은 가입한 한 회원을 가리킨다.
test("가입 쪽: 데모 본인인증(새 사람) → 이메일·비밀번호·필수 동의 → 가입되고 로그인 상태", async ({ page }) => {
  await page.goto("/join");
  await ready(page);
  await page.getByRole("button", { name: "Sign up with email" }).click(); // 첫 화면은 소셜·이메일 고르기 (IM-932 C)
  await verifyIdentity(page, "new");
  const email = `e2e-join-${Date.now()}-${Math.random().toString(36).slice(2, 6)}@monowave.test`;
  await page.getByLabel("Email* (your sign-in ID)").fill(email);
  await page.getByLabel("Password*", { exact: true }).fill("Join1234!");
  await page.getByLabel("Confirm password*").fill("Join1234!");
  await expect(page.getByText(/abroad/)).toHaveCount(0); // 쓰지 않는 해외 분석 동의는 묻지도 보내지도 않는다 (대기-48 B)
  await page.getByText("Agree to all").click();
  const sent = page.waitForRequest((r) => r.method() === "POST" && r.url().endsWith("/api/members/signup"));
  const joined = page.waitForResponse(r => r.request().method() === "POST" && r.url().endsWith("/api/members/signup"));
  const automaticLogin = page.waitForResponse(r => r.request().method() === "POST" && r.url().endsWith("/api/members/login"));
  await page.getByRole("button", { name: "Create account" }).click();
  expect((await sent).postData()).not.toContain("ANALYTICS_OVERSEAS_TRANSFER");
  await expect(page.getByRole("link", { name: "Account" }).first()).toBeAttached();
  await expect(page.getByRole("button", { name: "Sign out" }).first()).toBeAttached();
  const signup = await joined;
  expect(signup.ok()).toBe(true);
  const { memberNo } = await signup.json();
  expect(memberNo).toEqual(expect.any(String));
  const readMember = async (token: string) => {
    const r = await page.request.get("/api/members/me", { headers: { ...H, Authorization: `Bearer ${token}` } });
    expect(r.ok()).toBe(true);
    expect((await r.json()).memberNo).toBe(memberNo);
  };
  const firstLogin = await automaticLogin;
  expect(firstLogin.ok()).toBe(true);
  await readMember((await firstLogin.json()).accessToken);
  // 근거: IM-467 A — 가입 쪽은 기본적으로 메인으로 이동하므로 계정 메뉴는 /account에서 연다.
  await page.waitForURL(u => !u.pathname.startsWith("/join"));
  await page.goto("/account");
  await expect(page.getByRole("heading", { name: /My Profile/ })).toBeVisible();
  await (await accountMenu(page)).getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByRole("link", { name: "Sign in" }).first()).toBeAttached();
  await page.goto("/login");
  await ready(page);
  const loggedIn = page.waitForResponse(r => r.request().method() === "POST" && r.url().endsWith("/api/members/login"));
  await submitLogin(page, email, "Join1234!");
  const response = await loggedIn;
  expect(response.ok()).toBe(true);
  await readMember((await response.json()).accessToken);
});

// 근거: content.py 30-3·IM-984 A — 로그아웃은 해당 기기의 리프레시 세션도 폐기한다.
test("로그인 쪽: 틀린 비밀번호는 오류, 맞으면 로그인 → 로그아웃", async ({ page, browser }) => {
  const ctx = await browser.newContext({ baseURL: test.info().project.use.baseURL });
  const m = await newMember(ctx.request);
  await ctx.close();
  await page.goto("/login");
  await ready(page);
  await submitLogin(page, m.email, "Wrong9999!");
  await expect(page.getByText("The email address or password is incorrect.", { exact: false })).toBeVisible();
  const loggedIn = page.waitForResponse(r => r.request().method() === "POST" && r.url().endsWith("/api/members/login"));
  await submitLogin(page, m.email, m.password);
  const signOut = page.getByRole("button", { name: "Sign out" }).first();
  await expect(signOut).toBeAttached();
  // 근거: 회원 정책 content.py(1-B, 2-A) — 이메일 로그인은 준비한 회원을 가리킨다.
  const response = await loggedIn;
  expect(response.ok()).toBe(true);
  const token = (await response.json()).accessToken as string;
  const me = await page.request.get("/api/members/me", { headers: { ...H, Authorization: `Bearer ${token}` } });
  expect(me.ok()).toBe(true);
  expect((await me.json()).memberNo).toBe(m.memberNo);
  await page.waitForURL((u) => !u.pathname.startsWith("/login"));   // 로그인 쪽은 끝나면 돌아갈 주소로 바로 보낸다
  // 돌아가는 이동이 늦게 끝나면 goto가 끊길 수 있어(WebKit) 내 계정 쪽이 보일 때까지 다시
  await expect(async () => {
    await page.goto("/account");
    await expect(page.getByRole("heading", { name: /My Profile/ })).toBeVisible({ timeout: 5000 });
  }).toPass({ timeout: 30_000 });
  await (await accountMenu(page)).getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByRole("link", { name: "Sign in" }).first()).toBeAttached();
  const refresh = await page.request.post("/api/members/token/refresh", { headers: H });
  expect(refresh.status()).toBe(401);
  await page.reload();
  await expect(page.getByRole("link", { name: "Sign in" }).first()).toBeAttached();
});

test("로그인 팝업: 헤더 Sign in으로 열고 닫음", async ({ page }) => {
  await page.goto("/");
  await ready(page);
  await page.getByRole("navigation", { name: "Account and bag" }).getByRole("link", { name: "Sign in" }).click();
  const popup = page.locator("dialog[open]");
  await expect(popup.getByLabel("Email address*")).toBeVisible();
  await popup.getByRole("button", { name: "Close" }).click();
  await expect(popup).toHaveCount(0);
});

test("가입 팝업: 본인인증 뒤 닫았다 다시 열면 1단계부터", async ({ page }) => {
  await page.goto("/");
  await ready(page);
  const signIn = page.getByRole("navigation", { name: "Account and bag" }).getByRole("link", { name: "Sign in" });
  const popup = page.locator("dialog[open]").filter({ has: page.locator("#auth-popup-title") });
  const step = popup.locator('li[aria-current="step"]');
  await signIn.click();
  await popup.getByRole("link", { name: "Create an account" }).click();
  await expect(popup.getByRole("button", { name: "Sign up with Kakao" })).toBeVisible(); // 첫 화면: 소셜 4개 + 이메일
  await expect(step).toHaveCount(0);
  await popup.getByRole("button", { name: "Sign up with email" }).click();
  await expect(step).toContainText("Verify identity");
  await verifyIdentity(page, "new");
  await expect(step).toContainText("Your details");
  await popup.getByRole("button", { name: "Close" }).click();
  await expect(popup).toHaveCount(0);
  await signIn.click();
  await popup.getByRole("link", { name: "Create an account" }).click();
  await expect(popup.getByRole("button", { name: "Sign up with email" })).toBeVisible(); // 다시 열면 첫 화면부터
  await popup.getByRole("button", { name: "Sign up with email" }).click();
  await expect(step).toContainText("Verify identity");
  await expect(popup.getByRole("button", { name: "Mobile phone" })).toBeVisible();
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
