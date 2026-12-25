import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json } from "./lib";
import { cards } from "./stories.mjs";

// 최근 본 상품과 어울리는 상품 (29번, IM-1577 B·1571 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
test.skip(process.env.MOCK_RECENT !== "on", "MOCK_RECENT=on일 때만");

const KEY = "monowave.recent";
const token = (id: string) => `h.${Buffer.from(JSON.stringify({ sub: id })).toString("base64url")}.s`;
/** who: 로그인한 회원 번호. null이면 로그아웃 */
async function as(page: Page, who: string | null) {
  await page.unroute("**/api/members/**");
  await page.route("**/api/members/**", (r) => {
    if (r.request().url().endsWith("/token/refresh")) return who ? json(r, { accessToken: token(who), identityReverificationRequired: false }) : json(r, { code: "UNAUTHORIZED" }, 401);
    return r.request().url().endsWith("/logout") ? r.fulfill({ status: 204 }) : json(r, { code: "NOT_MOCKED" }, 404);
  });
  await page.unroute("**/api/products/cards?**");
  await page.route("**/api/products/cards?**", (r) => {
    const want = new URL(r.request().url()).searchParams.get("items")!.split(",").map((x) => x.split(":")[0]);
    return json(r, want.flatMap((no) => Object.values(cards).filter((c) => c.styleNo === no)));
  });
}
const see = async (page: Page, no: string) => {
  await page.goto(`${CUSTOMER}/products/${no}`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect.poll(() => stored(page)).toContain(no);
};
const stored = (page: Page) => page.evaluate((k) => localStorage.getItem(k) ?? "", KEY);
const items = (page: Page) => page.getByRole("main").getByRole("article");
const rail = (page: Page) => page.getByRole("region", { name: "Recently viewed" });
const recent = async (page: Page) => {
  await page.goto(`${CUSTOMER}/recent`);
  await expect(page.getByRole("heading", { level: 1, name: "Recently viewed" })).toBeVisible();
};

test("[가짜 응답] 본 상품이 상세 아래에 보이고, 지금 상품은 빠지고, /recent에서 하나씩과 모두 지운다", async ({ page }) => {
  await as(page, null);
  await see(page, "MOCK001");
  await expect(rail(page)).toHaveCount(0); // 지금 보는 것뿐
  await see(page, "MOCK002");
  await expect(rail(page).getByRole("article")).toHaveCount(1);
  await expect(rail(page)).toContainText("Wool Coat");
  await rail(page).getByRole("link", { name: "View all" }).click();
  await expect(items(page)).toHaveCount(2);
  await expect(items(page).nth(0)).toContainText("Loafer Bag"); // 가장 최근 것이 앞
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  await page.getByRole("button", { name: "Remove Loafer Bag" }).click();
  await expect(items(page)).toHaveCount(1);
  await expect(page.getByText("Loafer Bag was removed.")).toBeVisible();
  await page.getByRole("button", { name: "Clear all" }).click();
  await expect(page.getByText("You haven't viewed anything yet.")).toBeVisible();
  expect(await stored(page)).toBe("");
});

test("[가짜 응답] 앞 사람이 본 것은 다음 사람에게 보이지 않는다: 로그아웃, 다른 회원, 저절로 풀린 로그인", async ({ page }) => {
  await as(page, "1");
  await see(page, "MOCK001");
  await as(page, null); // 로그인이 저절로 풀림
  await recent(page);
  await expect(page.getByText("You haven't viewed anything yet.")).toBeVisible();
  await as(page, "1"); // 같은 회원이 돌아옴
  await recent(page);
  await expect(items(page)).toHaveCount(1);
  await as(page, "2"); // 다른 회원
  await recent(page);
  await expect(page.getByText("You haven't viewed anything yet.")).toBeVisible();
  await expect.poll(() => stored(page)).toBe("");
  await see(page, "MOCK002");
  await page.getByRole("navigation", { name: "Account and bag" }).getByRole("button", { name: "Sign out" }).click();
  await expect.poll(() => stored(page)).toBe("");
});

test("[가짜 응답] 로그인하지 않고 본 것은 로그인한 뒤에도 이어진다. 30개까지만 남는다", async ({ page }) => {
  await as(page, null);
  await page.goto(`${CUSTOMER}/recent`);
  await page.evaluate((k) => localStorage.setItem(k, JSON.stringify({ who: null, items: Array.from({ length: 40 }, (_, i) => ({ styleNo: `OLD${i}`, colorCd: null })) })), KEY);
  await as(page, "1");
  await see(page, "MOCK001");
  const v = JSON.parse(await stored(page));
  expect([v.who, v.items.length, v.items[0].styleNo, v.items[1].styleNo]).toEqual(["1", 30, "MOCK001", "OLD0"]);
});

test("[가짜 응답] 읽지 못하면 /recent는 알리고 다시 시도하고, 망가진 저장 값은 빈 목록", async ({ page }) => {
  await as(page, null);
  await see(page, "MOCK001");
  let bad = true;
  await page.unroute("**/api/products/cards?**");
  await page.route("**/api/products/cards?**", (r) => (bad ? json(r, {}, 500) : json(r, [cards.coat])));
  await recent(page);
  await expect(page.getByRole("alert").filter({ hasText: "couldn't be loaded" })).toBeVisible();
  bad = false;
  await page.getByRole("button", { name: "Try again" }).click();
  await expect(items(page)).toHaveCount(1);
  await page.evaluate((k) => localStorage.setItem(k, "{broken"), KEY);
  await recent(page);
  await expect(page.getByText("You haven't viewed anything yet.")).toBeVisible();
});

test("[가짜 응답] 어울리는 상품: 고른 컬러의 것만, 담당자의 순서 그대로", async ({ page }) => {
  await as(page, null);
  await page.goto(`${CUSTOMER}/products/MOCK002`);
  const box = page.getByRole("region", { name: "Wear it with" });
  await expect(box.getByRole("article")).toHaveCount(2);
  await expect(box.getByRole("article").nth(0)).toContainText("Wool Coat");
  await expect(box.getByRole("article").nth(0).getByRole("button", { name: "Camel", exact: true })).toHaveAttribute("aria-pressed", "true");
  const colors = page.getByRole("region", { name: "Purchase options" });
  await colors.getByRole("button", { name: "Red", exact: true }).click();
  await expect(box).toHaveCount(0); // 빨강에는 고른 것이 없다. 다른 상품으로 채우지 않는다
  await colors.getByRole("button", { name: "Blue", exact: true }).click();
  await expect(box.getByRole("article")).toHaveCount(2);
  await expect(page.getByText("Showing items to wear with Blue")).toHaveCount(1);
  // 유형마다 따로, 담당자가 적은 제목이 먼저, 모르는 유형은 건너뛴다. 저절로 고른 줄은 그 아래 따로
  await expect(page.getByRole("region", { name: "The newer version" }).getByRole("article")).toHaveCount(1);
  await expect(page.getByRole("region", { name: "Matching trousers" }).getByRole("article")).toHaveCount(1);
});
