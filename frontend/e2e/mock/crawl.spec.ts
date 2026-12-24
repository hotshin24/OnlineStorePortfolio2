import { expect, test } from "@playwright/test";
import { blocked, crawl, locs } from "../lib/crawl";
import { resolveSiteUrl } from "../../customer/src/config/siteUrl";
import { CUSTOMER } from "./lib";

// 검색 로봇·외부 AI가 보는 것 (AI-93 A). 값의 모양을 정해 둔 상품으로 본다. 실제 DB는 tests/customer/crawl.spec.ts
const SITE = "https://shop.example";   // playwright.mock.config.ts의 SITE_URL (운영 빌드와 같은 검사를 지난 값)

test("구조화 데이터: 특가·사이즈 추가금·품절·예약·이미지가 상세 응답과 같다", async ({ request, page }) => {
  const c = await crawl(request, `${CUSTOMER}/products/MOCK002`);
  expect(c.top).toMatchObject({ "@type": "ProductGroup", productGroupID: "MOCK002", name: "Knit </script><b>Tag</b>", description: 'Soft "wool" knit', brand: { name: "MONOWAVE" }, url: `${SITE}/products/MOCK002`, image: [`${SITE}/media/styles/2/a.webp`] });
  expect(c.products.map((p) => [p.sku, p.offers.price, p.offers.priceCurrency, p.offers.availability.split("/").pop(), p.offers.url, p.offers.priceValidUntil])).toEqual([
    ["MOCK002-BL-M", "80000", "KRW", "InStock", `${SITE}/products/MOCK002?color=BL`, "2026-12-31"],
    ["MOCK002-BL-XXL", "85000", "KRW", "OutOfStock", `${SITE}/products/MOCK002?color=BL`, "2026-12-31"],
    ["MOCK002-RD-M", "100000", "KRW", "OutOfStock", `${SITE}/products/MOCK002?color=RD`, undefined],   // 예약은 아직 주문할 수 없음 (PC-359 A)
  ]);
  expect(c.html).toContain(`<link rel="canonical" href="${SITE}/products/MOCK002"`);
  await page.goto(`${CUSTOMER}/products/MOCK002`);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Knit </script><b>Tag</b>");   // 상품명이 태그로 실행되지 않음
});

test("판매 기간이 끝난 상품은 쪽을 남기고 Discontinued, 숨긴 상품은 구조화 데이터 없이 noindex", async ({ request }) => {
  const one = await crawl(request, `${CUSTOMER}/products/MOCK003`);
  expect(one.top).toMatchObject({ "@type": "Product", name: "Mock Wool Coat", offers: { availability: "https://schema.org/Discontinued" } });
  expect(one.top).not.toHaveProperty("image");
  expect(one.noindex).toBe(false);
  const hidden = await crawl(request, `${CUSTOMER}/products/MOCK404`);
  expect(hidden.top).toBeUndefined();
  expect(hidden.noindex).toBe(true);
});

test("sitemap.xml: 안내 쪽, 상품이 있는 분류, 두 채널에 모두 보이는 상품을 끝까지", async ({ request }) => {
  const res = await request.get(`${CUSTOMER}/sitemap.xml`);
  expect(res.headers()["content-type"]).toContain("xml");
  expect(locs(await res.text())).toEqual(["", "/category", "/shipping-returns", "/customer-service", "/terms", "/privacy", "/category/OUTER", "/category/OUTER/COAT", "/products/MOCK001", "/products/MOCK002"].map((p) => SITE + p));
});

test("robots.txt: 개인 화면과 API는 빼고 상품·사진은 열어 두며, 관리자 주소는 적지 않는다", async ({ request }) => {
  const robots = await (await request.get(`${CUSTOMER}/robots.txt`)).text();
  expect(robots).toContain(`Sitemap: ${SITE}/sitemap.xml`);
  for (const p of ["/account", "/account/orders/1", "/bag", "/checkout", "/checkout/complete", "/login", "/join", "/find-account", "/reset-password", "/auth/callback", "/track-order", "/api/members/me"]) expect(blocked(robots, p), p).toBe(true);
  for (const p of ["/", "/category/OUTER", "/products/MOCK001", "/media/styles/1/a.webp", "/privacy", "/sitemap.xml"]) expect(blocked(robots, p), p).toBe(false);
  expect(robots).not.toMatch(/admin/i);
  for (const p of ["/account", "/checkout/complete", "/login", "/bag"]) expect((await crawl(request, CUSTOMER + p)).headers["x-robots-tag"], p).toBe("noindex");
  expect((await crawl(request, `${CUSTOMER}/products/MOCK001`)).headers["x-robots-tag"]).toBeUndefined();
});

test("분류 쪽: 제목이 있고 정렬만 다른 주소는 같은 canonical", async ({ request }) => {
  const c = await crawl(request, `${CUSTOMER}/category/OUTER?gender=MALE&sort=PRICE_ASC`);
  expect(c.html).toContain(`<link rel="canonical" href="${SITE}/category/OUTER?gender=MALE"`);
  expect(c.html).toContain("<title>Men · Outerwear | MONOWAVE</title>");
});

test("SITE_URL: 운영 빌드는 https 도메인이 아니면 멈추고, localhost는 개발·시험에서만", () => {
  expect(resolveSiteUrl({ SITE_URL: "https://www.shop.example/" }, true)).toBe("https://www.shop.example");
  for (const SITE_URL of [undefined, "", "  ", "http://localhost:3001", "https://localhost", "https://127.0.0.1", "http://www.shop.example", "www.shop.example", "https://shop.example/store", "https://mac.local"])
    expect(() => resolveSiteUrl({ SITE_URL }, true), String(SITE_URL)).toThrow(/운영/);
  expect(() => resolveSiteUrl({ SITE_ENV: "production" }, true)).toThrow(/운영/);
  expect(resolveSiteUrl({}, false)).toBe("http://localhost:3001");
  expect(resolveSiteUrl({ SITE_ENV: "test", SITE_URL: "http://127.0.0.1:3189" }, true)).toBe("http://127.0.0.1:3189");
});
