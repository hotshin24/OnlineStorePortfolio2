import { expect, test, type Page } from "@playwright/test";
import { submitLogin } from "../lib/ui";
import { ADMIN, CUSTOMER, adminSession, json } from "./lib";

// 로그인한 뒤 돌아갈 곳: 이 사이트 안의 쪽이면 그 쪽으로, 아니면 첫 화면으로
async function login(page: Page, next: string) {
  await page.route("**/api/members/**", (r) => json(r, { code: "NOT_MOCKED" }, 404));
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.route("**/api/members/login", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.goto(`${CUSTOMER}/login?next=${encodeURIComponent(next)}`);
  await submitLogin(page, "t@monowave.test", "Test1234!");
  await expect(page).not.toHaveURL(/\/login/);
  await page.waitForTimeout(500);
  return page.url().replace(CUSTOMER, "");
}
test("고객: 로그인하면 보던 쪽으로 돌아간다", async ({ page }) => expect(await login(page, "/bag?from=menu")).toBe("/bag?from=menu"));
test("고객: 다른 사이트의 주소는 받지 않고 첫 화면으로", async ({ page }) => expect(await login(page, "https://other.example/")).toBe("/"));

for (const [name, next, to] of [["보던 쪽으로 돌아간다", "/orders?page=2", "/orders?page=2"], ["다른 사이트의 주소는 받지 않고 첫 화면으로", "https://other.example/", "/"]])
  test(`관리자: ${name}`, async ({ page }) => {
    await adminSession(page, ["ORD_ORDER:READ"], []);
    await page.goto(`${ADMIN}/login?next=${encodeURIComponent(next)}`);
    await expect(page).not.toHaveURL(/\/login/);
    expect(page.url().replace(ADMIN, "")).toContain(to);
    expect(new URL(page.url()).origin).toBe(new URL(ADMIN).origin);
  });
