import type { Locator, Page } from "@playwright/test";
import { expect } from "@playwright/test";

// 고객 화면 공통 동작

/** 데모 본인인증 창: 방법 단추를 누르고, 누구로 인증할지 고른 뒤 완료 */
export async function verifyIdentity(page: Page, as?: "member" | "new") {
  await page.getByRole("button", { name: "Mobile phone" }).click();
  // 가입 팝업 안에서 열면 바깥 팝업도 같은 글자를 담으므로 가장 안쪽(나중) 창을 고른다
  const dlg = page.locator("dialog[open]").filter({ hasText: "Identity verification" }).last();
  await expect(dlg).toBeVisible();
  if (as === "member") await dlg.getByLabel(/Demo member/).check();
  if (as === "new") await dlg.getByLabel(/New person/).check();
  await dlg.getByRole("button", { name: "Complete verification" }).click();
  await expect(dlg).toBeHidden();
}

/** 브라우저 장바구니에 SKU를 넣어 둔다 (localStorage monowave.bag, 쪽을 열기 전에) */
export async function seedBag(page: Page, lines: { skuId: number; qty: number }[]) {
  await page.addInitScript((l) => {
    if (!sessionStorage.getItem("e2e.bagSeeded")) {
      localStorage.setItem("monowave.bag", JSON.stringify(l.map((x) => ({ ...x, addedAt: Date.now() }))));
      sessionStorage.setItem("e2e.bagSeeded", "1");
    }
  }, lines);
}

/** 화면이 하이드레이션되어 로그인 상태를 알 때까지 기다림 (헤더 Sign in·Account가 자리 표시에서 링크로 바뀜) */
export async function ready(page: Page) {
  await expect(page.getByRole("navigation", { name: "Account and bag" }).getByRole("link").first()).toBeVisible();
}

/** 헤더의 계정 영역 (모바일은 메뉴 안에 있을 수 있음) */
export async function openMenuIfMobile(page: Page) {
  const menu = page.getByRole("button", { name: "Open menu" });
  if (await menu.isVisible()) await menu.click();
}

/** 내 계정 왼쪽 메뉴 (1024px 미만은 "Your Account" 단추 안) */
export async function accountMenu(page: Page) {
  const side = page.getByRole("complementary");
  const toggle = side.getByRole("button", { name: "Your Account" });
  if (await toggle.isVisible()) await toggle.click();
  return side;
}

/**
 * 로그인 폼에 넣고 보내기: 하이드레이션 전에 넣은 값은 React가 지워 빈 값이 가므로(일반 오류 문구),
 * 보내기 단추가 준비 표시(ready 클래스, React 상태에 두 값이 있음)가 될 때까지 다시 넣는다.
 */
export async function submitLogin(page: Page, email: string, password: string, scope: Page | Locator = page) {
  const button = scope.getByRole("button", { name: "Sign in", exact: true });
  await expect(async () => {
    await scope.getByLabel("Email address*").fill(email);
    await scope.getByLabel("Password*").fill(password);
    await expect(button).toHaveClass(/ready/, { timeout: 1000 });
  }).toPass({ timeout: 15_000 });
  await button.click();
}

/** AI STUDIO 메뉴 → 서비스 카드의 단추. 서버 목록을 읽을 때까지 단추가 잠겨 있어 누름이 기다린다 */
export async function openStudio(page: Page, action = "Find products") {
  await page.getByRole("link", { name: "AI STUDIO", exact: true }).click();
  await page.getByRole("main").getByRole("button", { name: action, exact: true }).click();
}
