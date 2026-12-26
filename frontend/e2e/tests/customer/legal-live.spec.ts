import { expect, test } from "../../lib/fixtures";
import { effectiveDates, privacySections, termsSections } from "../../../customer/src/config/legal";
import { outside } from "../../lib/outside";

test("안내에서 약관과 처리방침으로 이동하고 재조회해 시행일·모든 절을 대조", async ({ page, isMobile, baseURL }) => {
  const external = outside(page, baseURL!);
  await page.goto("/shipping-returns");
  for (const [path, title, date, sections] of [
    ["/terms", "Terms & Conditions", effectiveDates.terms, termsSections],
    ["/privacy", "Privacy & Cookies Policy", effectiveDates.privacy, privacySections],
  ] as const) {
    if (isMobile) await page.getByRole("button", { name: "Customer Service", exact: true }).click();
    await page.getByRole("navigation", { name: "Customer Service", exact: true }).getByRole("link", { name: title, exact: true }).click();
    await expect(page).toHaveURL(new RegExp(`${path}$`));
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(title);
    await expect(page.getByText(`Effective date: ${date}`, { exact: true })).toBeVisible();
    for (const section of sections) await expect(page.getByRole("heading", { level: 2, name: section.heading, exact: true })).toBeAttached();
  }
  expect([...external].filter(host => /doubleclick|google-analytics|facebook/.test(host))).toEqual([]);
});
