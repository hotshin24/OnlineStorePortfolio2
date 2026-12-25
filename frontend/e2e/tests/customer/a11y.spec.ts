import { AxeBuilder } from "@axe-core/playwright";
import type { Page } from "@playwright/test";
import { test, expect } from "../../lib/fixtures";
import { buyableSku, newMember, placeOrder } from "../../lib/member";
import { openMenuIfMobile, ready, seedBag } from "../../lib/ui";

// 웹접근성 자동 점검: 고객 사이트 모든 쪽과 열리는 창을 axe로 검사해 위반 0건이면 통과.
// 기준: WCAG 2.0·2.1 A·AA + axe 모범 사례(best-practice).
// 뺀 것 하나: 메인 맨 위 헤더가 사진 위에 투명하게 겹친 상태(IM-361 A). axe는 사진 위 글자의 대비를 잴 수 없어
// 바탕을 크림색으로 보고 위반으로 낸다. 흰 글자 + 그림자(--c-text-shadow-on-photo)로 읽히게 했고 눈으로 확인했다.

const TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "best-practice"];

async function expectNoViolations(page: Page, what: string, exclude: string[] = []) {
  let b = new AxeBuilder({ page }).withTags(TAGS);
  for (const s of exclude) b = b.exclude(s);
  const r = await b.analyze();
  const lines = r.violations.flatMap((v) => v.nodes.map((n) => `[${v.id}] ${n.target.join(" ")}: ${v.help}`));
  expect(lines, `${what} 접근성 위반`).toEqual([]);
}

/** 쪽을 열고 화면이 그려질 때까지 기다림 */
async function open(page: Page, path: string) {
  await page.goto(path);
  await ready(page);
  await expect(page.locator("h1").first()).toBeVisible();   // 불러오는 중의 뼈대(제목 없음)를 검사하지 않게
}

const PUBLIC = ["/category", "/category/OUTER", "/bag", "/find-account", "/reset-password", "/shipping-returns", "/track-order",
  "/privacy", "/terms", "/customer-service", "/login", "/join", "/auth/callback?provider=KAKAO&error=access_denied", "/no-such-page"];

test("메인: 사진 겹침 헤더를 뺀 나머지", async ({ page }) => {
  await open(page, "/");
  await expectNoViolations(page, "메인", ["header"]);
});

for (const path of PUBLIC) {
  test(`로그인 전 쪽: ${path}`, async ({ page }) => {
    await open(page, path);
    await expectNoViolations(page, path);
  });
}

test("상품 상세와 장바구니 서랍", async ({ page }) => {
  const sku = await buyableSku(page.request);
  await open(page, `/products/${sku.styleNo}`);
  await expectNoViolations(page, "상품 상세");
  const buy = page.getByRole("region", { name: "Purchase options" });
  await buy.getByRole("group", { name: "Size" }).getByRole("button", { name: sku.sizeCd, exact: true }).click();
  await buy.getByRole("button", { name: "Add to Bag" }).click();
  await expect(page.locator("dialog[open]").first()).toBeVisible();
  await expectNoViolations(page, "장바구니 서랍");
});

test("열리는 창: 메뉴, 로그인 창", async ({ page }, info) => {
  await open(page, "/category");
  if (info.project.use.viewport && info.project.use.viewport.width < 1024) {
    await openMenuIfMobile(page);
  } else {
    await page.getByRole("button", { name: "Outer" }).hover();
  }
  await expectNoViolations(page, "메뉴");
  await open(page, "/category");
  await openMenuIfMobile(page);
  await page.getByRole("link", { name: "Sign in" }).first().click();
  await expect(page.locator("dialog[open]").first()).toBeVisible();
  await expectNoViolations(page, "로그인 창");
});

test("로그인 뒤 쪽: 내 계정, 주문, 주문서", async ({ page }) => {
  const m = await newMember(page.request);
  const sku = await buyableSku(page.request);
  const no = await placeOrder(page.request, m, sku.skuId);
  for (const path of ["/account", "/account/edit", "/account/orders", `/account/orders/${no}`, "/account/delete"]) {
    await open(page, path);
    await expect(page.getByRole("main")).toBeVisible();
    await expectNoViolations(page, path);
  }
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await open(page, "/bag");
  await expectNoViolations(page, "장바구니(상품)");
  await open(page, "/checkout");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expectNoViolations(page, "주문서");
});
