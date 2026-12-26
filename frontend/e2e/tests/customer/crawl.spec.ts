import { test, expect } from "../../lib/fixtures";
import { blocked, crawl, locs } from "../../lib/crawl";
import { Admin, pickStyle } from "../../lib/admin";
import { BACKEND } from "../../lib/env";

// 검색 로봇·외부 AI가 로그인 없이 읽는 공개 상품 정보 (AI-93 A): 실제 DB의 값, 화면, 구조화 데이터, 사이트맵이 서로 같은지
const H = { "X-Sales-Channel": "PC" };

test("사이트맵의 상품은 목록에 보이는 상품과 같고, 개인 화면은 없다", async ({ page }) => {
  const rq = page.request, all: string[] = [];
  let cursor: string | null = null;
  do {
    const r = await (await rq.get(`${BACKEND}/api/products?size=100&sort=NEW${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`, { headers: H })).json();
    all.push(...r.items.map((p: { styleNo: string }) => p.styleNo));
    cursor = r.nextCursor;
  } while (cursor);
  const [xml, robots] = await Promise.all(["/sitemap.xml", "/robots.txt"].map(async (p) => (await rq.get(p)).text()));
  const paths = locs(xml).map((u) => new URL(u).pathname);
  expect(new Set(paths).size).toBe(paths.length);
  // 관리자 시험이 같은 때 판매 중지·재개를 하므로(아래 정책 시험도) 완전히 같지 않을 수 있다
  const inMap = new Set(paths.filter((p) => p.startsWith("/products/")).map((p) => p.slice(10)));
  expect(all.length).toBeGreaterThan(100);
  expect([...inMap].filter((x) => !all.includes(x)).length + all.filter((x) => !inMap.has(x)).length).toBeLessThanOrEqual(12);
  expect(paths.filter((p) => blocked(robots, p))).toEqual([]);
});

test("구조화 데이터의 가격·품절이 화면의 사이즈 단추와 같다 (특가 상품, 품절 사이즈가 있는 상품)", async ({ page }) => {
  const list = (await (await page.request.get(`${BACKEND}/api/products?size=100&sort=NEW`, { headers: H })).json()).items as { styleNo: string; discountRt: number; colors: { sizes: { soldOut: boolean }[] }[] }[];
  const picks = [list.find((p) => p.discountRt > 0), list.find((p) => p.colors.some((c) => c.sizes.some((z) => z.soldOut) && c.sizes.some((z) => !z.soldOut)))];
  for (const p of picks) {
    expect(p).toBeTruthy();
    const { products, noindex } = await crawl(page.request, `/products/${p!.styleNo}`, "Mozilla/5.0 (compatible; Googlebot/2.1)");
    expect(noindex).toBe(false);
    const code = products[0].sku.split("-")[1];
    const mine = products.filter((v) => v.sku.split("-")[1] === code);
    await page.goto(`/products/${p!.styleNo}?color=${code}`);
    const buy = page.getByRole("region", { name: "Purchase options" }).filter({ has: page.getByRole("group", { name: "Size" }) });
    for (const v of mine) {
      const sizes = buy.getByRole("group", { name: "Size" });
      const b = sizes.getByRole("button", { name: v.size, exact: true })
        .or(sizes.getByRole("button", { name: `${v.size} (sold out)`, exact: true }));
      // 근거: prd_content.py 재입고 알림(42 세부 B), 32번 C32-036 — 품절 선택은 알림용이며 구매 가능과 다르다.
      if (!v.offers.availability.endsWith("/InStock")) {
        await expect(b).toContainText("sold out");
        if (await b.isEnabled()) {
          await b.click();
          await expect(buy.getByRole("button", { name: "Add to Bag", exact: true })).toHaveCount(0);
          // 근거: C34-015·IM-1562 A — 알림 단추의 접근 이름에는 대상 상품·사이즈가 붙는다.
          await expect(buy.getByRole("button", { name: /^Notify me when it's back, / })).toBeVisible();
        }
        continue;
      }
      await expect(b).toBeEnabled();
      await b.click();
      await expect(buy.locator("strong").first()).toHaveText(`₩${Number(v.offers.price).toLocaleString("en-US")}`);
    }
    for (const src of new Set(products.flatMap((v) => v.image?.slice(0, 1) ?? []))) expect((await page.request.get(new URL(src).pathname)).status(), src).toBe(200);
  }
});

test("정책: 판매 중지하면 구조화 데이터·사이트맵에서 빠지고, 재개하면 돌아오고, 판매 기간이 끝나면 쪽은 남고 Discontinued", async ({ page }, info) => {
  test.setTimeout(120_000);
  const admin = await Admin.open();
  // 관리자 시험(slot 0~32)과 겹치지 않는 뒤쪽 스타일을 화면 시험 종류마다 하나씩
  const names = ["chromium", "firefox", "webkit"].flatMap((b) => [`customer-pc-${b}`, `customer-mobile-${b}`]);
  const { STYLE_ID: id, STYLE_NO: no } = await pickStyle(admin, 60 + names.indexOf(info.project.name));
  const see = () => crawl(page.request, `/products/${no}`);
  const inMap = async () => locs(await (await page.request.get("/sitemap.xml")).text()).some((u) => u.endsWith(`/products/${no}`));
  expect((await see()).products.length).toBeGreaterThan(0);
  expect(await inMap()).toBe(true);
  try {
    await admin.call("POST", `/api/admin/styles/${id}/sale-status`, { action: "SUSPEND", reasonCd: "OTHER", reasonDesc: "검색 로봇 시험" });
    await expect.poll(async () => { const c = await see(); return [c.top, c.noindex]; }, { timeout: 20_000 }).toEqual([undefined, true]);
  } finally {
    await admin.call("POST", `/api/admin/styles/${id}/sale-status`, { action: "RESUME" });
  }
  await expect.poll(async () => (await see()).products.length, { timeout: 20_000 }).toBeGreaterThan(0);
  const s = (await admin.call<{ style: Record<string, unknown> }>("GET", `/api/admin/styles/${id}`)).style;
  const basic = (row: Record<string, unknown>, saleEndAt: unknown) => ({ rowVer: row.ROW_VER, styleNm: row.STYLE_NM, categoryId: row.CATEGORY_ID, targetGenderCd: row.TARGET_GENDER_CD, styleOperationTypeCd: row.STYLE_OPERATION_TYPE_CD,
    styleCompositionTypeCd: row.STYLE_COMPOSITION_TYPE_CD, pieceQty: row.PIECE_QTY, taxationTypeCd: row.TAXATION_TYPE_CD, responsibleMdAdminUserId: row.RESPONSIBLE_MD_ADMIN_USER_ID ?? null, saleStartAt: row.SALE_START_AT, saleEndAt,
    displayStartAt: row.DISPLAY_START_AT ?? null, pcExposureYn: row.PC_EXPOSURE_YN, mobileWebExposureYn: row.MOBILE_WEB_EXPOSURE_YN, appExposureYn: row.APP_EXPOSURE_YN });
  const past = new Date(Date.now() - 60_000 + 9 * 3600_000).toISOString().slice(0, 19);   // 1분 전 (한국 시각)
  await admin.call("PUT", `/api/admin/styles/${id}/basic`, basic(s, past));
  try {
    await expect.poll(async () => { const c = await see(); return [c.noindex, ...new Set(c.products.map((v) => v.offers.availability.split("/").pop()))]; }, { timeout: 20_000 }).toEqual([false, "Discontinued"]);
    await page.goto(`/products/${no}`);
    await expect(page.getByRole("group", { name: "Size" }).getByRole("button").first()).toBeDisabled();
  } finally {
    const now = (await admin.call<{ style: Record<string, unknown> }>("GET", `/api/admin/styles/${id}`)).style;
    await admin.call("PUT", `/api/admin/styles/${id}/basic`, basic(now, s.SALE_END_AT ?? null));
    await admin.close();
  }
});

test("없는 상품은 구조화 데이터 없이 noindex", async ({ page }) => {
  const c = await crawl(page.request, "/products/NO-SUCH-STYLE");
  expect([c.top, c.noindex]).toEqual([undefined, true]);
});
