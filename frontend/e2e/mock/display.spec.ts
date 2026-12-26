import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json } from "./lib";

// 기획전과 공지 화면 (29번, IM-1564~1566 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 답은 display.mjs.
// 실행: MOCK_DISPLAY=on MOCK_ONLY=customer npx playwright test -c playwright.mock.config.ts display
test.skip(process.env.MOCK_DISPLAY !== "on", "MOCK_DISPLAY=on일 때만 (기획전과 공지를 켜서 빌드)");

const picture = (url: string) => `<svg xmlns="http://www.w3.org/2000/svg" ${url.includes("mobile") ? 'width="780" height="780"' : 'width="1920" height="720"'}><rect width="100%" height="100%" fill="#b9a68c"/></svg>`;
test.beforeEach(({ page }) => page.route("https://img.mock/**", (r) => r.fulfill({ contentType: "image/svg+xml", body: picture(r.request().url()) })));
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}
const main = (page: Page) => page.getByRole("main");
const band = (page: Page) => page.getByRole("region", { name: "Important notice" });
const missing = async (page: Page, path: string) => {
  await page.goto(CUSTOMER + path);
  await expect(main(page).getByText("404")).toBeVisible();
};

// WebKit PC에서 드물게(20번에 1번쯤) 쪽이 "Loading…"에 멈춘다. 그때의 기록에는 옮긴 뒤 8초 동안 그려진 화면이 한 장도 없었다(51735735654).
// React는 도착한 조각을 requestAnimationFrame에 맞춰 끼우므로, 브라우저가 그리지 않으면 멈춘다. 또 나오면 그 신호가 오는지를 남긴다
test.afterEach(async ({ page }, info) => {
  if (info.status === info.expectedStatus || page.isClosed()) return;
  const state = await page.evaluate(async () => ({ visible: document.visibilityState, waiting: document.querySelectorAll('div[hidden][id^="S:"]').length, drawn: await Promise.race([new Promise((f) => requestAnimationFrame(() => f(true))), new Promise((f) => setTimeout(() => f(false), 2000))]) })).catch(String);
  console.log("STALL", info.project.name, page.url(), JSON.stringify(state));
});

test("[가짜 응답] 기획전 목록: 이미지가 없어도 되고, 자정에 끝나면 전날까지로 보이고, 더 읽어도 겹치지 않는다", async ({ page }) => {
  await page.route("**/api/exhibitions?**", (r) => r.fallback());
  await page.goto(`${CUSTOMER}/exhibition`);
  await expect(main(page).getByRole("heading", { level: 2 })).toHaveText(["Winter Outerwear", "겨울 니트 컬렉션"]);
  await expect(main(page).getByText("Dec 26, 2026 – Jan 1, 2027")).toBeVisible();
  await expect(main(page).getByText("From Dec 26, 2026")).toBeVisible();
  await clean(page);
  await page.getByRole("button", { name: "Load more" }).click();
  await expect(main(page).getByRole("heading", { level: 2 })).toHaveText(["Winter Outerwear", "겨울 니트 컬렉션", "Third exhibition"]);
  await expect(main(page).getByRole("link", { name: "Third exhibition" })).toBeFocused();
});

test("[가짜 응답] 기획전: 혜택 문구, 담당자가 정한 컬러, 품절은 맨 뒤, 탭과 정렬은 주소에", async ({ page }) => {
  await page.goto(`${CUSTOMER}/exhibition/EXH2612-0001`);
  await expect(page).toHaveTitle(/Winter Outerwear/);
  await expect(main(page).getByRole("region", { name: "Benefits and conditions" })).toContainText("Urban line not included.");
  const cards = main(page).getByRole("article");
  await expect(cards).toHaveCount(3); // 같은 스타일의 두 컬러가 따로
  await expect(cards.nth(0).getByRole("button", { name: "Camel", exact: true })).toHaveAttribute("aria-pressed", "true");
  await expect(cards.nth(1).getByRole("button", { name: "Black", exact: true })).toHaveAttribute("aria-pressed", "true");
  await expect(cards.nth(2).getByRole("button", { name: "Sold out" })).toBeDisabled();
  await clean(page);
  const tabs = page.getByRole("navigation", { name: "Sections" });
  await tabs.getByRole("link", { name: "Jackets" }).click();
  await expect(page).toHaveURL(/tab=8/);
  await expect(page.getByRole("img", { name: "Three jackets on a rail" })).toBeVisible();
  await expect(main(page).getByText("1 product", { exact: true })).toBeVisible();
  await page.getByRole("combobox", { name: /Sort by/ }).click();
  await page.getByRole("option", { name: "Price: Low to High" }).click();
  await expect(page).toHaveURL(/tab=8&sort=PRICE_ASC/);
  await page.goBack();
  await expect(page).not.toHaveURL(/sort=/);
});

test("[가짜 응답] 기획전: 보는 동안 끝나면 더 읽기에서 알린다", async ({ page }) => {
  await page.route("**/api/exhibitions/EXH2612-0002/sections/7/products?**", (r) => json(r, { code: "EXHIBITION_NOT_FOUND" }, 404));
  await page.goto(`${CUSTOMER}/exhibition/EXH2612-0002`);
  await expect(page.getByRole("navigation", { name: "Sections" })).toHaveCount(0); // 탭이 하나
  await page.getByRole("button", { name: "Load more" }).click();
  await expect(main(page).getByRole("alert")).toHaveText("This exhibition has ended.");
  await expect(page.getByRole("button", { name: "Load more" })).toHaveCount(0);
});

test("[가짜 응답] 기획전: 상품이 모두 내려감, 태그는 글자 그대로, 없는 번호와 틀린 번호는 404", async ({ page }) => {
  await page.goto(`${CUSTOMER}/exhibition/EXH2612-0003`);
  await expect(main(page).getByText("These items are no longer available.")).toBeVisible();
  await page.goto(`${CUSTOMER}/exhibition/EXH2612-0004`);
  await expect(main(page).getByRole("heading", { level: 1 })).toHaveText("<b>not bold</b>");
  await expect(main(page).getByText("<script>alert(1)</script>")).toBeVisible();
  await missing(page, "/exhibition/EXH9999-0001");
  await missing(page, "/exhibition/..%2Fnotices");
});

test("[가짜 응답] 상품 상세와 메뉴에서 기획전으로 간다", async ({ page }) => {
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await page.getByRole("region", { name: "Purchase options" }).getByRole("link", { name: "Winter Outerwear" }).click();
  await expect(page).toHaveURL(/EXH2612-0001/);
  const menu = page.getByRole("button", { name: /menu/i });
  if (await menu.isVisible()) await menu.click();
  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Exhibitions" }).click();
  await expect(page).toHaveURL(/\/exhibition$/);
});

test("[가짜 응답] 공지: 고정이 먼저, 한 건은 글자 그대로이고 긴 주소가 쪽을 밀지 않는다", async ({ page }) => {
  await page.goto(`${CUSTOMER}/notices`);
  await expect(main(page).getByRole("listitem").filter({ has: page.getByRole("heading") }).first()).toContainText("Important · Personal data incident");
  await clean(page);
  await main(page).getByRole("link", { name: "Changes to our terms" }).click();
  await expect(main(page).getByText("Posted on Dec 23, 2026 · Updated on Dec 24, 2026")).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Breadcrumb" }).getByRole("link", { name: "Notices" })).toBeVisible();
  await page.goto(`${CUSTOMER}/notices/6`);
  await expect(main(page).getByText("<img src=x onerror=alert(1)>")).toBeVisible();
  await expect(main(page).locator("img[src=x]")).toHaveCount(0);
  await clean(page);
  await missing(page, "/notices/99");
  await missing(page, "/notices/abc");
});

test("[가짜 응답] 유출 공지 띠: 모든 쪽에 보이고 닫을 수 없으며, 스크립트 없이도 보인다", async ({ page, browser }) => {
  for (const path of ["/", "/category", "/products/MOCK001", "/bag", "/terms"]) {
    await page.goto(CUSTOMER + path);
    await expect(band(page)).toBeVisible();
    await expect(band(page).getByRole("button")).toHaveCount(0);
    // 메인에서는 헤더가 사진 위에 흰 글자로 겹친다. 띠는 그래도 어두운 바탕에 밝은 글자여야 읽힌다
    const [text, back] = await band(page).evaluate((b) => [getComputedStyle(b).color, getComputedStyle(b).backgroundColor].map((v) => v.match(/\d+/g)!.slice(0, 3).reduce((a, x) => a + Number(x), 0)));
    expect(text).toBeGreaterThan(700);
    expect(back).toBeLessThan(200);
  }
  await expect(band(page).getByRole("link", { name: "Notice of a personal data incident" })).toHaveAttribute("href", "/notices/5");
  const plain = await (await browser.newContext({ javaScriptEnabled: false })).newPage();
  await plain.goto(`${CUSTOMER}/terms`);
  await expect(plain.getByText("Notice of a personal data incident")).toHaveCount(1);
});

test("[가짜 응답] 게시 중인 것이 없으면 띠도 메뉴도 없고, 목록은 비었다고 말한다", async ({ browser }) => {
  // 휴대전화 브라우저로 오면 가짜 서버가 빈 답을 준다
  const page = await (await browser.newContext({ userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1" })).newPage();
  await page.goto(`${CUSTOMER}/exhibition`);
  await expect(main(page).getByText("There are no exhibitions right now.")).toBeVisible();
  await expect(band(page)).toHaveCount(0);
  await expect(page.getByRole("navigation", { name: "Main", includeHidden: true }).getByRole("link", { name: "Exhibitions", includeHidden: true })).toHaveCount(0);
  await page.goto(`${CUSTOMER}/notices`);
  await expect(main(page).getByText("There are no notices.")).toBeVisible();
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir || !info.project.name.startsWith("chromium"));
  for (const [name, path] of [["기획전목록", "/exhibition"], ["기획전", "/exhibition/EXH2612-0001"], ["공지목록", "/notices"], ["공지", "/notices/4"], ["메인_유출공지띠", "/"]]) {
    await page.goto(CUSTOMER + path);
    await expect(band(page)).toBeVisible();
    await page.screenshot({ path: `${dir}/29_가짜자료_${name}_${info.project.name}.jpg`, type: "jpeg", quality: 75, animations: "disabled", fullPage: path !== "/" });
  }
});
