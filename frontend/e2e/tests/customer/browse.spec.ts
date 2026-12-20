import { test, expect } from "../../lib/fixtures";
import { buyableSku } from "../../lib/member";

// 고객 02 메인 · 03 목록 · 04 상세 · 10 정적 쪽 · 12 오류 쪽 (IM-842 C: 쪽과 처리 모두)

test("메인이 뜨고 New In 상품 카드가 보인다", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("link", { name: "MONOWAVE" }).first()).toBeVisible();
  await expect(page.locator("main a[href^='/products/']").first()).toBeVisible();
});

test("목록: 전체 상품 수, 성별 탭, 정렬, Load more", async ({ page }) => {
  await page.goto("/category");
  await expect(page.getByText(/\d+ products/).first()).toBeVisible();
  const cards = page.locator("main li a[href^='/products/']");
  const before = await cards.count();
  const more = page.getByRole("button", { name: "Load more" });
  if (await more.isVisible()) {
    await more.click();
    await expect.poll(() => cards.count()).toBeGreaterThan(before);
  }
  await page.getByRole("navigation", { name: "Gender" }).getByRole("link", { name: "Men", exact: true }).click();
  await expect(page).toHaveURL(/gender=MALE/);
  await page.getByRole("combobox", { name: /Sort by/ }).click();
  await page.getByRole("option", { name: /Price/ }).first().click();
  await expect(page).toHaveURL(/sort=PRICE_ASC/);
  await expect(page).toHaveURL(/gender=MALE/);
});

test("목록: 대분류 경로와 하위 분류 링크, 없는 분류는 404", async ({ page }) => {
  await page.goto("/category/OUTER");
  await expect(page.getByRole("heading", { level: 1 })).toContainText(/Outer/i);
  await expect(page.getByRole("navigation", { name: "Breadcrumb" })).toBeVisible();
  await page.goto("/category/NO_SUCH_PATH");
  await expect(page.getByText("404").first()).toBeVisible();
});

test("상세: 사이즈 고르기 전에는 Select size, 고르면 Add to Bag → 장바구니 서랍", async ({ page }) => {
  const sku = await buyableSku(page.request);
  await page.goto(`/products/${sku.styleNo}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText(sku.name);
  const buy = page.getByRole("region", { name: "Purchase options" }).filter({ has: page.getByRole("group", { name: "Size" }) });
  await buy.getByRole("button", { name: "Select size" }).click();
  await expect(buy.getByText("Please select a size")).toBeVisible();
  await buy.getByRole("group", { name: "Size" }).getByRole("button", { name: sku.sizeCd, exact: true }).click();
  await buy.getByRole("button", { name: "Increase quantity" }).click();
  await expect(buy.getByRole("group", { name: "Quantity" }).getByRole("status")).toHaveText("2");
  await buy.getByRole("button", { name: "Add to Bag" }).click();
  const drawer = page.locator("dialog[open]").filter({ hasText: "My Bag" });
  await expect(drawer).toBeVisible();
  await expect(drawer.getByRole("heading", { name: "My Bag (2)" })).toBeVisible();
  await drawer.getByRole("link", { name: "View Bag" }).click();
  await expect(page).toHaveURL(/\/bag$/);
  await expect(page.getByText("Order summary")).toBeVisible();
});

test("상세: 상세 정보 아코디언과 You may also like", async ({ page }) => {
  const sku = await buyableSku(page.request);
  await page.goto(`/products/${sku.styleNo}`);
  await page.locator("summary", { hasText: "Product Information" }).click();
  await expect(page.locator("details[open]", { hasText: "Product Information" }).getByRole("term").first()).toBeVisible();
  await expect(page.getByRole("list", { name: "You may also like" })).toBeVisible();
});

test("카드에서 바로 담기: 사이즈 고르기 → Add to Bag", async ({ page }) => {
  await page.goto("/category");
  const card = page.getByRole("article").filter({ has: page.getByRole("button", { name: "Add to Bag" }) }).first();
  await card.hover();
  await card.getByRole("combobox", { name: /Size/ }).click();
  await page.getByRole("option").and(page.locator(":not([aria-disabled='true'])")).first().click();
  await card.getByRole("button", { name: "Add to Bag" }).click();
  await expect(page.locator("dialog[open]").filter({ hasText: "My Bag" })).toBeVisible();
});

for (const [path, heading] of [["/shipping-returns", /Shipping/], ["/track-order", /Track Your Order/], ["/terms", /Terms/], ["/privacy", /Privacy/], ["/customer-service", /Contact Us/]] as const) {
  test(`정적 쪽 ${path}`, async ({ page }) => {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 })).toContainText(heading);
  });
}

test("없는 주소는 404 쪽과 홈으로 단추", async ({ page }) => {
  await page.goto("/no-such-page-e2e");
  await expect(page.getByText("404").first()).toBeVisible();
  await page.getByRole("link", { name: "Back to Home" }).click();
  await expect(page).toHaveURL(/\/$/);
});

test("상세: 탭 제목·검색 설명·공유 미리 보기(Open Graph) 메타 정보", async ({ page }) => {
  await page.goto("/category");
  await page.locator("main a[href^='/products/']").first().click();
  await expect(page).toHaveTitle(/ \| MONOWAVE$/);
  await expect(page.locator('meta[name="description"]')).toHaveAttribute("content", /\S/);
  await expect(page.locator('meta[property="og:title"]')).toHaveAttribute("content", /\S/);
  await expect(page.locator('meta[property="og:image"]')).toHaveAttribute("content", /^https?:\/\/.+\/media\//);
});


// 세트·낱개 구매 링크 (PC-109 A·PC-157 A, 데모 세트 MW26FWTS107 IM-906 A)
test("상세: 세트 구성품(Set includes)과 낱개 상품의 Also in a set", async ({ page }) => {
  await page.goto("/products/MW26FWTS107");
  const set = page.getByRole("region", { name: "Set includes" });
  await expect(set.getByRole("listitem")).toHaveCount(2);
  const shop = set.getByRole("link", { name: "Shop this item" }).first();
  await expect(shop).toBeVisible();
  await shop.click();
  await expect(page).toHaveURL(/\/products\/MW26FW[A-Z]{2}\d{3}/);
  await expect(page.getByRole("region", { name: "Also in a set" }).getByRole("link", { name: /Set/ })).toBeVisible();
});
