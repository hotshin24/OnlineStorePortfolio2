import type { Locator, Page } from "@playwright/test";
import { test, expect } from "../../lib/fixtures";
import { H } from "../../lib/member";
import { ready, verifyIdentity } from "../../lib/ui";

// 고객 15 소셜 로그인 (회원 C-309, 구현 IM-925 A~IM-931 A): 제공자 동의 화면은 작은 브라우저 창(IM-931 A)이고,
// 데모 제공자 동의 쪽(IM-928 A)을 실제로 지나간다. 그 뒤 단계는 원래 쪽의 로그인·가입 팝업 안에서 이어진다.

/** 소셜 단추를 누르면 열리는 작은 창에서 사람을 고른다. 창은 고른 뒤 스스로 닫힌다 */
async function consent(page: Page, button: Locator, provider: string, who: "new" | "last" | "cancel") {
  const opened = page.waitForEvent("popup");
  await button.click();
  const win = await opened;
  const refreshed: string[] = [];   // 작은 창이 로그인을 연장하다 닫히면 원래 창의 로그인이 풀린다
  win.on("request", (r) => r.url().endsWith("/token/refresh") && refreshed.push(r.url()));
  await expect(win.getByRole("heading", { name: `Continue with ${provider}` })).toBeVisible();
  const name =
    who === "new" ? `Continue as a new ${provider} user` : who === "last" ? `Continue as the ${provider} user you used last time` : "Cancel";
  await win.getByRole("link", { name }).click();
  await win.waitForEvent("close");
  expect(refreshed).toEqual([]);
}

const authPopup = (page: Page) => page.locator("dialog[open]").filter({ has: page.locator("#auth-popup-title") });

/** 헤더 Sign in 팝업 → 소셜 → (보던 쪽 위) 가입 팝업 소셜 갈래 → 본인인증 → 약관 → 로그인 */
async function socialSignup(page: Page, provider: string) {
  await page.goto("/");
  await ready(page);
  await page.getByRole("navigation", { name: "Account and bag" }).getByRole("link", { name: "Sign in" }).click();
  const popup = authPopup(page);
  await consent(page, popup.getByRole("button", { name: `Continue with ${provider}` }), provider, "new");
  await expect(popup.getByText(`Signing up with ${provider}`)).toBeVisible();
  await expect(page).toHaveURL(/127\.0\.0\.1:\d+\/$/); // 쪽은 그대로
  await expect(popup.getByLabel("Password*", { exact: true })).toHaveCount(0); // 비밀번호 없음
  await verifyIdentity(page, "new");
  await popup.getByText("Agree to all").click();
  await popup.getByRole("button", { name: "Create account" }).click();
  await expect(popup).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Sign out" }).first()).toBeAttached();
}

test("소셜 가입: 헤더 팝업 → Kakao 작은 창 → 가입 팝업 → 로그인, 로그인 수단 연결·해제, 마지막 수단은 해제 못 함", async ({ page }) => {
  await socialSignup(page, "Kakao");

  await page.goto("/account");
  const methods = page.getByRole("region", { name: "Sign-in methods" });
  await expect(methods.getByText(/^Connected/)).toHaveCount(1);
  await expect(methods.getByRole("button", { name: "Disconnect" })).toBeDisabled();
  await expect(methods.getByText("Add another sign-in method first.")).toBeVisible();

  // Google 연결: 작은 창, 쪽은 그대로
  await consent(page, methods.getByRole("listitem").filter({ hasText: "Google" }).getByRole("button", { name: "Connect" }), "Google", "new");
  await expect(page.getByText("Google is now connected to your account.")).toBeVisible();

  // Kakao 해제
  await methods.getByRole("listitem").filter({ hasText: "Kakao" }).getByRole("button", { name: "Disconnect" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Disconnect" }).click();
  await expect(page.getByText("Kakao has been disconnected.")).toBeVisible();
  await expect(methods.getByRole("listitem").filter({ hasText: "Kakao" }).getByText("Not connected")).toBeVisible();
});

// 근거: content.py 1-B·3-1 — 동일 소셜 계정 재로그인은 같은 회원 한 명을 가리킨다.
test("소셜만 쓰는 회원: 로그아웃 뒤 같은 계정으로 다시 로그인, 탈퇴는 제공자로 다시 로그인한 뒤에만", async ({ page }) => {
  await socialSignup(page, "Naver");
  const readMember = async () => {
    const refreshed = await page.request.post("/api/members/token/refresh", { headers: H });
    expect(refreshed.ok()).toBe(true);
    const { accessToken } = await refreshed.json();
    const me = await page.request.get("/api/members/me", { headers: { ...H, Authorization: `Bearer ${accessToken}` } });
    expect(me.ok()).toBe(true);
    return (await me.json()).memberNo as string;
  };
  const memberNo = await readMember();
  expect(memberNo).toEqual(expect.any(String));
  await page.getByRole("button", { name: "Sign out" }).first().evaluate((b: HTMLElement) => b.click());
  await expect(page.getByRole("link", { name: "Sign in" }).first()).toBeAttached();

  // /login 쪽에서 다시 로그인 → next로
  await expect(async () => {
    await page.goto("/login?next=%2Faccount");
  }).toPass({ timeout: 15_000 });
  await ready(page);
  await consent(page, page.getByRole("button", { name: "Continue with Naver" }), "Naver", "last");
  await expect(page).toHaveURL(/\/account$/);
  expect(await readMember()).toBe(memberNo);

  await page.goto("/account/delete");
  await expect(page.getByLabel("Password")).toHaveCount(0);
  await consent(page, page.getByRole("button", { name: "Confirm with Naver" }), "Naver", "last");
  await expect(page.getByText("Sign-in confirmed.")).toBeVisible();
  await page.getByText("I understand the above").click();
  await page.getByRole("button", { name: "Delete account" }).click();
  await expect(page.getByText("Account deletion scheduled")).toBeVisible();
});

test("작은 창에서 취소하면 로그인 팝업이 그대로 남고 단추가 다시 눌림", async ({ page }) => {
  await page.goto("/");
  await ready(page);
  await page.getByRole("navigation", { name: "Account and bag" }).getByRole("link", { name: "Sign in" }).click();
  const popup = authPopup(page);
  const apple = popup.getByRole("button", { name: "Continue with Apple" });
  await consent(page, apple, "Apple", "cancel");
  await expect(apple).toBeEnabled();
  await expect(popup.getByLabel("Email address*")).toBeVisible();
});

test("돌아오는 쪽을 바로 열면(창이 막혀 쪽 이동한 경우) 취소 안내", async ({ page }) => {
  await page.goto("/auth/callback?provider=APPLE&error=access_denied");
  await expect(page.getByText("Sign-in was cancelled")).toBeVisible();
  await expect(page.getByRole("link", { name: "Back to sign in" })).toBeVisible();
});
