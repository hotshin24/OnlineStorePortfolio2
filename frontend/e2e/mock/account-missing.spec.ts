import { expect, test } from "@playwright/test";
import { CUSTOMER, memberSession } from "./lib";

for (const signedIn of [false, true]) test(`없는 계정 주소의 404는 수화 오류 없이 표시된다 (${signedIn ? "회원" : "비회원"})`, async ({ page }) => {
  const errors: string[] = [];
  page.on("pageerror", e => errors.push(e.message));
  page.on("console", m => { if (m.type() === "error") errors.push(m.text()); });
  if (signedIn) await memberSession(page);
  await page.goto(`${CUSTOMER}/account/address-book`);
  await expect(page.getByRole("heading", { name: "Page not found" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Back to Home", exact: true })).toHaveAttribute("href", "/");
  await page.getByRole("link", { name: "Back to Home", exact: true }).click();
  await expect(page).toHaveURL(`${CUSTOMER}/`);
  expect(errors.filter(e => /hydration|hydrating|#418|Minified React/i.test(e))).toEqual([]);
});
