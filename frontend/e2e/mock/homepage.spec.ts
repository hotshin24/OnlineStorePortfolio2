import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER } from "./lib";

// 담당자가 짜는 메인(IM-1576 A)과 전시 메뉴(PM-401 A) (29번). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 서버는 18번.
test.skip(process.env.MOCK_HOME !== "on", "MOCK_HOME=on일 때만");
const phone = (name: string) => name.endsWith("mobile");
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}

test("[가짜 응답] 메인: 서버가 준 차례대로, 모르는 구역과 빈 구역은 건너뛰고, 타일은 맨 아래에 남는다", async ({ page }) => {
  await page.goto(CUSTOMER);
  const main = page.getByRole("main");
  await expect(main.getByRole("heading", { level: 1 })).toHaveText("Winter Sale");
  await expect(main.getByRole("link", { name: "Shop the sale" })).toHaveAttribute("href", "/category/women");
  await expect(main.getByRole("heading", { level: 2, name: "Shop by Category" })).toBeVisible();
  const names = await main.getByRole("heading", { level: 2 }).allTextContents();
  expect(names.slice(0, 6)).toEqual(["Editor's picks", "Outside link", "Shop by mood", "Now on", "Holiday <b>delivery</b>", "Shop by Category"]);
  await expect(main.locator('a[href*="evil"]')).toHaveCount(0);
  await expect(main.getByRole("link", { name: "Office" })).toHaveAttribute("href", "/stories/CNT2612-0001");
  await expect(main.getByRole("link", { name: "A model in knitwear" })).toHaveAttribute("href", "/category/gifts"); // 이름이 없는 타일은 사진의 설명이 이름
  await expect(main.getByRole("link", { name: "View all Editor's picks" })).toHaveAttribute("href", "/category/gifts");
  await expect(page).toHaveTitle("MONOWAVE Winter");
  await expect(main.getByRole("link", { name: "Winter Outerwear" })).toHaveAttribute("href", "/exhibition/EXH2612-0001");
  await clean(page);
  // 첫 구역이 사진이면 헤더가 겹치고, 아니면 겹치지 않는다
  const header = page.getByRole("banner");
  await expect(header).toHaveCSS("position", "fixed");
  await page.evaluate(() => {
    const mark = document.createElement("i");
    mark.setAttribute("data-plain-home", "");
    document.body.append(mark);
  });
  await expect(header).toHaveCSS("position", "sticky");
});

test("[가짜 응답] 메인의 판: 없는 날은 고정된 메인, 하나만 남아도 모양이 깨지지 않고, 바뀌면 새로 고칠 때 새 판", async ({ browser }, info) => {
  test.skip(phone(info.project.name), "폭은 이 안에서 바꾼다");
  test.setTimeout(240_000);
  // 폭만 좁은 창은 PC로 여겨진다. 휴대전화 브라우저의 이름으로 열어야 그 채널의 답이 온다
  const page = await (await browser.newContext({ userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1" })).newPage();
  const put = async (state: string) => (await fetch(`http://127.0.0.1:${process.env.MOCK_PORT_SERVER ?? 8199}/mock/home?by=${info.project.name}&state=${state}`)).status;
  const main = page.getByRole("main"), h2 = main.getByRole("heading", { level: 2 });
  /** 판을 바꾸고 5초가 지난 뒤의 첫 방문이 새 판인지 */
  const change = async (state: string) => {
    expect(await put(state)).toBe(204);
    await page.waitForTimeout(6_000);
    await page.goto(CUSTOMER);
  };
  await expect.poll(() => put("none"), { timeout: 180_000, intervals: [3_000] }).toBe(204); // 다른 브라우저가 쓰는 중이면 기다린다
  try {
    await change("none");
    await expect(main.getByRole("heading", { level: 1 })).toHaveText("The Mono Bag");
    await expect(h2.filter({ hasText: "Shop by Category" })).toBeVisible();
    await change("thin");
    await expect(main.getByRole("heading", { level: 1 })).toHaveText("MONOWAVE");
    await expect(h2.filter({ hasText: "Shop by Category" })).toBeVisible();
    expect((await h2.allTextContents()).slice(0, 4)).toEqual(["Last one", "One tile", "One exhibition", "Shop by Category"]);
    for (const [width, height] of [[390, 844], [768, 1024], [1280, 800]]) {
      await page.setViewportSize({ width, height });
      await expect(main.getByRole("link", { name: "Only tile" })).toBeVisible();
      const tile = (await main.getByRole("link", { name: "Only tile" }).boundingBox())!;
      const card = (await main.getByRole("article").first().boundingBox())!;
      for (const box of [tile, card]) {
        expect(box.width).toBeGreaterThan(100); // 눌려 사라지지 않고
        expect(box.width).toBeLessThan(width * 0.75); // 하나라고 화면을 다 차지하지도 않는다
      }
      await clean(page);
      if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/29_가짜자료_메인_하나씩남음_${info.project.name}_${width}.jpg`, type: "jpeg", quality: 75, fullPage: true, animations: "disabled" });
    }
    await change("one");
    await expect(h2.first()).toHaveText("Just this");
    await clean(page);
    await change("next"); // 예약한 판이 시작됨
    await expect(main.getByRole("heading", { level: 1 })).toHaveText("Spring Preview");
    await expect(h2.first()).toHaveText("Second banner");
    await expect(main.getByText("Just this")).toHaveCount(0);
    await change("none"); // 긴급 숨김으로 보일 판이 없음
    await expect(main.getByRole("heading", { level: 1 })).toHaveText("The Mono Bag");
  } finally {
    await put("free");
  }
});

test("[가짜 응답] 전시 메뉴: 메뉴 줄, 목록 제목, 경로 표시, 성별이 든 메뉴에는 성별 탭이 없다", async ({ page }, info) => {
  await page.goto(`${CUSTOMER}/category/women/home-wear?gender=MALE`); // 조건과 어긋나는 성별은 무시한다
  const main = page.getByRole("main");
  await expect(main.getByRole("heading", { level: 1 })).toHaveText("Homewear");
  await expect(main.getByRole("article")).toHaveCount(1);
  await expect(main.getByRole("navigation", { name: "Gender" })).toHaveCount(0);
  await expect(main.getByRole("navigation", { name: "Breadcrumb" })).toContainText("Women");
  await clean(page);
  await page.goto(`${CUSTOMER}/category/gifts`);
  await expect(main.getByRole("navigation", { name: "Gender" })).toBeVisible();
  await expect(main.getByRole("article")).toContainText("Loafer Bag"); // 담당자가 정한 순서가 먼저
  await main.getByRole("combobox", { name: /Sort by/ }).click();
  await page.getByRole("option", { name: "New In" }).click();
  await expect(page).toHaveURL(/sort=NEW$/);
  await expect(main.getByRole("article")).toContainText("Wool Coat");
  if (phone(info.project.name)) await page.getByRole("button", { name: "Open menu" }).click();
  await expect(page.getByRole("navigation", { name: "Main" }).getByRole("button")).toHaveText(["Women", "Gifts"]);
});

test("[가짜 응답] 옛 메뉴 주소는 새 주소로, 모르는 주소는 없는 쪽", async ({ page }) => {
  await page.goto(`${CUSTOMER}/category/OLD-GIFTS`);
  await expect(page).toHaveURL(/\/category\/gifts$/);
  await expect(page.getByRole("main").getByRole("heading", { level: 1 })).toHaveText("Gifts");
  await page.goto(`${CUSTOMER}/category/NOWHERE`);
  await expect(page.getByRole("main").getByRole("heading", { level: 1 })).not.toHaveText("Gifts");
  await expect(page.getByRole("main")).toContainText("Page not found");
});

test("[가짜 응답] 메뉴를 켜도 상세의 비슷한 상품은 관리 분류로 고른다", async ({ page }) => {
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await expect(page.getByRole("region", { name: "You may also like" })).toContainText("Loafer Bag");
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir || info.project.name !== "chromium-pc");
  await page.goto(CUSTOMER);
  await expect(page.getByRole("heading", { level: 2, name: "Now on" })).toBeVisible();
  await page.screenshot({ path: `${dir}/29_가짜자료_메인편성_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true, animations: "disabled" });
});
