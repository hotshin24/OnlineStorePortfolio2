import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER } from "./lib";

// 룩북·매거진·코디 화면 (29번, IM-1568 A·1569 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 답은 stories.mjs.
test.skip(process.env.MOCK_STORIES !== "on", "MOCK_STORIES=on일 때만");

// 점이 사진 속 같은 곳을 가리키는지 눈으로도 보이게: (25%, 40%)와 (80%, 90%)에 네모
const PHOTO = `<svg xmlns="http://www.w3.org/2000/svg" width="800" height="1000"><rect width="800" height="1000" fill="#b9a68c"/><rect x="150" y="350" width="100" height="100" fill="#c19a6b"/><rect x="590" y="850" width="100" height="100" fill="#5a3a22"/></svg>`;
test.beforeEach(({ page }) => page.route("https://img.mock/**", (r) => r.fulfill({ contentType: "image/svg+xml", body: PHOTO })));
const main = (page: Page) => page.getByRole("main");
const open = async (page: Page, no: string) => {
  await page.goto(`${CUSTOMER}/stories/CNT2612-${no}`);
  await expect(main(page).getByRole("heading", { level: 1 })).toBeVisible();
};
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}

test("[가짜 응답] 이야기 목록: 종류 탭은 주소에, 협찬 문구 그대로, 더 읽어도 겹치지 않는다", async ({ page }) => {
  await page.goto(`${CUSTOMER}/stories`);
  await expect(main(page).getByRole("heading", { level: 2 })).toHaveText(["Winter Coat Lookbook", "출근룩 코디", "<b>Caring</b> for wool"]);
  await expect(main(page).getByText("Look · 광고 · 모델에게 원고료를 지급했습니다")).toBeVisible();
  await clean(page);
  await page.getByRole("button", { name: "Load more" }).click();
  await expect(main(page).getByRole("heading", { level: 2 })).toHaveCount(4);
  await expect(main(page).getByRole("link", { name: "Fourth story" })).toBeFocused();
  const tabs = page.getByRole("navigation", { name: "Story types" });
  await tabs.getByRole("link", { name: "Looks", exact: true }).click();
  await expect(page).toHaveURL(/type=LOOK$/);
  await expect(main(page).getByRole("heading", { level: 2 })).toHaveText(["출근룩 코디"]);
  await tabs.getByRole("link", { name: "Magazine" }).click();
  await expect(main(page).getByText("There are no stories yet.")).toBeVisible();
});

test("[가짜 응답] 메뉴와 상품 상세에서 이야기로 간다", async ({ page }) => {
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  const box = page.getByRole("region", { name: "Styled in" });
  await expect(box.getByRole("link")).toHaveCount(2);
  if ((page.viewportSize()?.width ?? 0) < 1024) await page.getByRole("button", { name: /menu/i }).first().click();
  await page.getByRole("link", { name: "Stories", exact: true }).click();
  await expect(page).toHaveURL(/\/stories$/);
  await page.goBack();
  await box.getByRole("link", { name: "Winter Coat Lookbook" }).click();
  await expect(page).toHaveURL(/CNT2612-0001$/);
});

test("[가짜 응답] 사진 속 점: PC와 모바일에서 같은 비율의 자리, 내려간 상품은 점이 없다", async ({ page }) => {
  await open(page, "0001");
  const photo = page.getByRole("img", { name: "A model in a camel coat" }).first();
  await photo.scrollIntoViewIfNeeded();
  const dots = page.getByRole("list", { name: "Products in this photo" }).first().getByRole("button");
  await expect(dots).toHaveCount(2);
  const at = async (i: number) => {
    const p = (await photo.boundingBox())!, d = (await dots.nth(i).boundingBox())!;
    expect(Math.min(d.width, d.height)).toBeGreaterThanOrEqual(44);
    return [((d.x + d.width / 2 - p.x) / p.width) * 100, ((d.y + d.height / 2 - p.y) / p.height) * 100];
  };
  for (const [i, want] of [[0, [25, 40]], [1, [80, 90]]] as [number, number[]][]) {
    const got = await at(i);
    expect(Math.abs(got[0] - want[0])).toBeLessThan(0.5);
    expect(Math.abs(got[1] - want[1])).toBeLessThan(0.5);
  }
  // 상자를 열어도 점의 자리는 움직이지 않는다 (모바일은 상자가 사진 아래로 들어간다)
  await dots.nth(1).click();
  await expect(page.getByRole("group", { name: "Loafer Bag, Brown" })).toBeVisible();
  expect(Math.abs((await at(1))[1] - 90)).toBeLessThan(0.5);
});

test("[가짜 응답] 점의 상자: 착용 사이즈와 가격, 품절이면 비슷한 상품, 키보드와 바깥 누르기", async ({ page }) => {
  await open(page, "0001");
  const dot = (name: string) => page.getByRole("button", { name, exact: true }).first();
  await dot("Wool Coat, Camel").press("Enter");
  const coat = page.getByRole("group", { name: "Wool Coat, Camel" });
  await expect(coat).toBeFocused();
  await expect(coat).toContainText("Camel · Model wears M");
  await expect(coat).toContainText("₩159,000");
  await expect(coat).toContainText("-20%");
  await expect(coat.getByRole("link", { name: "Wool Coat" })).toHaveAttribute("href", "/products/MOCK001?color=CM");
  await clean(page);
  await page.keyboard.press("Escape");
  await expect(coat).toHaveCount(0);
  await expect(dot("Wool Coat, Camel")).toBeFocused();
  await dot("Loafer Bag, Brown").click();
  const bag = page.getByRole("group", { name: "Loafer Bag, Brown" });
  await expect(bag).toContainText("Sold out");
  await expect(bag).not.toContainText("₩");
  await expect(bag.getByRole("link", { name: "See a similar item" })).toHaveAttribute("href", "/products/MOCK003");
  const b = (await bag.boundingBox())!;
  expect(b.x).toBeGreaterThanOrEqual(0);
  expect(b.x + b.width).toBeLessThanOrEqual(page.viewportSize()!.width);
  await page.getByRole("heading", { level: 1 }).click();
  await expect(bag).toHaveCount(0);
});

test("[가짜 응답] 본문: 글자 그대로, 모르는 블록은 건너뛰고, 사진의 상품이 카드로도 있다", async ({ page }) => {
  await open(page, "0001");
  await expect(main(page).getByText("<script>alert(1)</script>")).toBeVisible();
  await expect(page.getByRole("img", { name: "Black coat" })).toBeVisible();
  const shop = page.getByRole("region", { name: "Shop this story" });
  await expect(shop.getByRole("article")).toHaveCount(2);
  await expect(shop.getByRole("button", { name: "Camel", exact: true })).toHaveAttribute("aria-pressed", "true");
  await expect(shop.getByText("Model wears M")).toHaveCount(2);
  // 글 사이의 상품 묶음: 이름과 가격만. 내려간 99는 없다
  const inline = page.getByRole("list", { name: "Items in this part" }).getByRole("listitem");
  await expect(inline).toHaveText(["Loafer Bag, Brown ₩199,000 · Sold out"]);
  await expect(inline.getByRole("link")).toHaveAttribute("href", "/products/MOCK002?color=BR");
  await clean(page);
  await open(page, "0002");
  await expect(main(page).getByText("광고 · 모델에게 원고료를 지급했습니다")).toBeVisible();
  await clean(page);
  await open(page, "0003"); // 상품이 모두 내려감
  await expect(page.getByRole("region", { name: "Shop this story" })).toHaveCount(0);
  await expect(page.getByRole("list", { name: "Products in this photo" })).toHaveCount(0);
});

test("[가짜 응답] 없는 이야기와 틀린 번호는 404", async ({ page }) => {
  for (const no of ["CNT2612-9999", "abc"]) {
    await page.goto(`${CUSTOMER}/stories/${no}`);
    await expect(main(page).getByText("404")).toBeVisible();
  }
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir || !info.project.name.startsWith("chromium"));
  for (const [name, path] of [["이야기목록", ""], ["룩북", "/CNT2612-0001"], ["코디", "/CNT2612-0002"]]) {
    await page.goto(`${CUSTOMER}/stories${path}`);
    await expect(main(page).getByRole("heading", { level: 1 })).toBeVisible();
    if (path) await page.getByRole("button", { name: "Wool Coat, Camel", exact: true }).first().click();
    await page.screenshot({ path: `${dir}/29_가짜자료_${name}_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true, animations: "disabled" });
  }
});
