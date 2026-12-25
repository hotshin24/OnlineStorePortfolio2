import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json } from "./lib";

// 광고 이메일 수신거부 (29번, IM-1579 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 찜(wishlist)과 같은 스위치로 켠다.
test.skip(process.env.MOCK_WISHLIST !== "on", "MOCK_WISHLIST=on일 때만");
const main = (page: Page) => page.getByRole("main");
const button = (page: Page) => main(page).getByRole("button", { name: "Unsubscribe" });

async function open(page: Page, hash: string, answer: () => readonly [number, object] | "drop" = () => [204, {}]) {
  const sent: { body: unknown; auth: string | undefined }[] = [];
  await page.route("**/api/members/token/refresh", (r) => json(r, { code: "REFRESH_TOKEN_INVALID" }, 401));
  await page.route("**/api/members/unsubscribe", async (r) => {
    sent.push({ body: r.request().postDataJSON(), auth: r.request().headers().authorization });
    const a = answer();
    if (a === "drop") return r.abort("connectionreset");
    await new Promise((f) => setTimeout(f, 300));
    return a[0] === 204 ? r.fulfill({ status: 204 }) : json(r, a[1], a[0]);
  });
  await page.goto(`${CUSTOMER}/unsubscribe${hash}`);
  await expect(main(page).getByRole("heading", { level: 1 })).toHaveText("Unsubscribe from marketing emails");
  return sent;
}

test("[가짜 응답] 여는 것만으로는 거부되지 않고, 눌러야 한 번 보낸다. 토큰은 주소에 남지 않는다", async ({ page }) => {
  const sent = await open(page, "#token=abc.DEF-1_2");
  await expect(button(page)).toBeVisible();
  await expect(page).toHaveURL(`${CUSTOMER}/unsubscribe`);
  await expect(main(page)).toContainText("We'll still email you about your orders, deliveries, refunds and account security.");
  await expect(main(page)).toContainText("Your other alerts and personalization settings won't change.");
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => x.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  await page.waitForTimeout(500);
  expect(sent).toEqual([]);
  await button(page).dblclick();
  await expect(main(page).getByRole("status")).toHaveText("You've been unsubscribed from marketing emails.");
  await expect(main(page).getByRole("status")).toBeFocused();
  await expect(main(page).getByRole("link", { name: "Communication Preferences" })).toHaveAttribute("href", "/account#preferences");
  expect(sent).toEqual([{ body: { token: "abc.DEF-1_2" }, auth: undefined }]); // 로그인 없이
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toContain("abc.DEF");
});

test("[가짜 응답] 끝났거나 위조된 링크, 토큰이 없는 주소", async ({ page }) => {
  await open(page, "#token=forged", () => [400, { code: "UNSUBSCRIBE_LINK_INVALID" }]);
  await button(page).click();
  await expect(main(page).getByRole("alert")).toContainText("This link has expired or isn't valid.");
  await expect(button(page)).toHaveCount(0);
  await page.unrouteAll();
  const sent = await open(page, "?again=1");
  await expect(main(page).getByRole("alert")).toContainText("This link has expired or isn't valid.");
  expect(sent).toEqual([]);
});

test("[가짜 응답] 연결이 끊기면 거부된 것처럼 말하지 않고 다시 누를 수 있다", async ({ page }) => {
  let bad = true;
  const sent = await open(page, "#token=t", () => (bad ? "drop" : [204, {}]));
  await button(page).click();
  await expect(main(page).getByRole("alert")).toContainText("Something went wrong. Please try again.");
  bad = false;
  await button(page).click();
  await expect(main(page).getByRole("status")).toBeVisible();
  expect(sent).toHaveLength(2);
});
