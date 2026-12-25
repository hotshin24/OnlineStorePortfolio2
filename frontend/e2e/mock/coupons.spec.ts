import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 고객 쿠폰함 (21번). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 모양은 20번의 MeCouponController(a1b84f5f).
// 실행: MOCK_COUPONS=on MOCK_ONLY=customer npx playwright test -c playwright.mock.config.ts coupons --workers=1
test.skip(process.env.MOCK_COUPONS !== "on", "MOCK_COUPONS=on일 때만 (쿠폰함을 켜서 빌드)");

const c = { memberCouponId: 1, kind: "PRODUCT_COUPON", name: "Knitwear 10%", benefit: { method: "RATE", value: 10, maxAmt: 20000 as number | null }, minPurchaseAmt: 50000, notice: "Not valid on sale items." as string | null, status: "AVAILABLE",
  usageStartAt: "2026-12-01T00:00:00", expiresAt: "2099-12-31T23:59:59", issueRoute: "DOWNLOAD", orderNo: null as string | null, usedAt: null as string | null, endedAt: null as string | null };
const kst = (plus: number) => `${new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" }).format(new Date(Date.now() + plus * 86_400_000))}T23:59:59`;
const available = [
  { ...c, memberCouponId: 2, name: "Ends today", kind: "DELIVERY_FEE_COUPON", benefit: { method: "FREE_SHIPPING", value: null, maxAmt: null }, minPurchaseAmt: 0, notice: null, expiresAt: kst(0), issueRoute: "GRADE_COUPON_PACK" },
  { ...c, memberCouponId: 3, name: "₩5,000 for you", kind: "CART_COUPON", benefit: { method: "FIXED_AMOUNT", value: 5000, maxAmt: null }, expiresAt: kst(3), issueRoute: "CLAIM_COMPENSATION" },
  { ...c, memberCouponId: 4, name: "Not yet", usageStartAt: kst(5), expiresAt: kst(6) },
  { ...c, memberCouponId: 5, name: "In an order", status: "RESERVED", orderNo: "20261225-AB12CD" },
  c,
];
const ended = [
  { ...c, memberCouponId: 11, name: "Used one", status: "USED", usedAt: "2026-12-03T10:00:00", orderNo: "20261203-EF34GH" },
  { ...c, memberCouponId: 12, name: "Expired one", status: "EXPIRED", expiresAt: "2026-12-01T23:59:59" },
  { ...c, memberCouponId: 13, name: "Batch has not run", status: "AVAILABLE", expiresAt: "2026-12-02T23:59:59" },
  { ...c, memberCouponId: 14, name: "Taken back", status: "REVOKED" },
];
const panel = (page: Page, name: RegExp) => page.getByRole("tabpanel", { name });
const item = (page: Page, name: string) => page.getByRole("article", { name, exact: true });

async function open(page: Page, o: { code?: (r: Route, n: number) => unknown; list?: (u: URL, r: Route) => unknown } = {}) {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji" }));
  await page.route("**/api/members/me/coupons?**", (r) => {
    const u = new URL(r.request().url());
    if (o.list) return o.list(u, r) as Promise<void>;
    const items = u.searchParams.get("group") === "ENDED" ? ended : available;
    return json(r, { items, nextCursor: null, totalCount: items.length });
  });
  const sent: unknown[] = [];
  await page.route("**/api/members/me/coupons/code", (r) => (sent.push(r.request().postDataJSON()), o.code?.(r, sent.length) as Promise<void>));
  await page.goto(`${CUSTOMER}/account/coupons`);
  return sent;
}

test("쓸 수 있는 쿠폰: 혜택, 조건, 남은 날, 주문에 잡힌 쿠폰", async ({ page }) => {
  await open(page);
  await expect(page.getByRole("tab", { name: "Available (5)" })).toBeVisible();
  await expect(item(page, "Ends today")).toContainText("Free shipping");
  await expect(item(page, "Ends today")).toContainText("Ends today");
  await expect(item(page, "₩5,000 for you")).toContainText("₩5,000 off");
  await expect(item(page, "₩5,000 for you")).toContainText("Ends in 3 days");
  await expect(item(page, "₩5,000 for you")).toContainText("From Customer Service");
  await expect(item(page, "Not yet")).toContainText("Can be used from");
  await expect(item(page, "Not yet")).not.toContainText("Ends in");
  await expect(item(page, "In an order").getByRole("link", { name: "Order 20261225-AB12CD" })).toHaveAttribute("href", "/account/orders/20261225-AB12CD");
  const k = item(page, "Knitwear 10%");
  await expect(k).toContainText("10% off, up to ₩20,000");
  await expect(k).toContainText("On orders over ₩50,000");
  await expect(k.getByText("Not valid on sale items.")).toBeHidden();
  await k.getByText("Conditions").click();
  await expect(k.getByText("Not valid on sale items.")).toBeVisible();
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
});

test("지난 쿠폰: 만료 배치가 돌지 않은 것도 끝난 것으로, 회수한 까닭은 보이지 않는다", async ({ page }) => {
  await open(page);
  await page.getByRole("tab", { name: "Used and expired" }).click();
  await expect(item(page, "Used one")).toContainText("Used on Dec 3, 2026");
  await expect(item(page, "Expired one")).toContainText("Expired on Dec 1, 2026");
  await expect(item(page, "Batch has not run")).toContainText("Expired on Dec 2, 2026");
  await expect(item(page, "Taken back")).toContainText("No longer available");
});

test("코드: 모양이 틀리면 보내지 않고, 소문자는 대문자로 보내고, 받으면 목록을 다시 읽는다", async ({ page }) => {
  let lists = 0;
  const sent = await open(page, {
    code: (r) => json(r, { coupon: c, issued: true, ownedCnt: 1, canReceiveMore: false }, 201),
    list: (u, r) => (u.searchParams.get("group") === "AVAILABLE" && lists++, json(r, { items: [], nextCursor: null, totalCount: 0 })),
  });
  await expect(page.getByText("You don't have any coupons right now.")).toBeVisible();
  const f = page.getByLabel("Coupon code");
  await f.fill("a-b");
  await f.press("Enter");
  await expect(page.getByText("Enter a code of 4 to 30 letters and numbers.")).toBeVisible();
  await expect(f).toBeFocused();
  expect(sent).toEqual([]);
  await f.fill(" welcome26 ");
  const before = lists;
  await page.getByRole("button", { name: "Add coupon" }).click();
  await expect(page.getByText("Knitwear 10% was added to your coupons.")).toBeVisible();
  await expect(f).toHaveValue("");
  expect(sent).toEqual([{ code: "WELCOME26", ownedCnt: 0 }]);
  await expect.poll(() => lists).toBeGreaterThan(before);
});

test("이미 받은 쿠폰: 한 장 더는 고객이 고를 때만, 답의 장수를 그대로 보낸다", async ({ page }) => {
  const sent = await open(page, { code: (r, n) => (n < 3 ? json(r, { coupon: c, issued: false, ownedCnt: 1, canReceiveMore: true }) : json(r, { coupon: c, issued: true, ownedCnt: 2, canReceiveMore: false }, 201)) });
  const f = page.getByLabel("Coupon code");
  await f.fill("WELCOME26");
  await f.press("Enter");
  const w = page.getByRole("dialog", { name: "Get another one?" });
  await w.getByRole("button", { name: "Cancel" }).click();
  await expect(w).toBeHidden();
  expect(sent).toHaveLength(1); // 묻기만 하고 보내지 않음
  await f.press("Enter");
  await w.getByRole("button", { name: "Get one more" }).click();
  await expect(page.getByText("Knitwear 10% was added to your coupons.")).toBeVisible();
  expect(sent.at(-1)).toEqual({ code: "WELCOME26", ownedCnt: 1 });
});

test("거절과 끊김: 까닭을 알리고 넣은 코드는 남는다", async ({ page }) => {
  const cases: [number, string, string][] = [
    [400, "COUPON_CODE_INVALID", "This code isn't valid."],
    [409, "COUPON_LIMIT_REACHED", "You can't get any more of this coupon."],
    [409, "COUPON_SOLD_OUT", "All of these coupons have been given out."],
    [409, "COUPON_MEMBER_NOT_ELIGIBLE", "This coupon isn't available for your account."],
    [429, "COUPON_CODE_TOO_MANY_ATTEMPTS", "Too many attempts. Please try again later."],
    [500, "", "We couldn't confirm that your coupon was added. Please try again."],
  ];
  await open(page, { code: (r, n) => (n > cases.length ? r.abort() : json(r, { code: cases[n - 1][1] }, cases[n - 1][0])) });
  const f = page.getByLabel("Coupon code");
  await f.fill("WELCOME26");
  for (const [, , text] of [...cases, [0, "", "We couldn't confirm that your coupon was added. Please try again."] as const]) {
    await page.getByRole("button", { name: "Add coupon" }).click();
    await expect(page.getByText(text)).toBeVisible();
    await expect(f).toHaveValue("WELCOME26");
    await expect(f).toHaveAttribute("aria-invalid", "true");
  }
});

test("더 보기와 목록 오류: 겹친 쿠폰은 한 번만, 목록이 실패해도 코드 칸은 쓸 수 있다", async ({ page }) => {
  let fail = true;
  await open(page, {
    list: (u, r) => {
      if (u.searchParams.get("group") === "ENDED") return json(r, { items: [], nextCursor: null, totalCount: 0 });
      if (fail) return json(r, {}, 500);
      return json(r, u.searchParams.get("cursor") ? { items: [available[1], available[2]], nextCursor: null, totalCount: null } : { items: available.slice(0, 2), nextCursor: "x", totalCount: 3 });
    },
  });
  await expect(page.getByText("Your coupons couldn't be loaded.").first()).toBeVisible();
  await expect(page.getByLabel("Coupon code")).toBeEnabled();
  fail = false;
  await page.getByRole("button", { name: "Try again" }).click();
  await panel(page, /Available/).getByRole("button", { name: "Load more" }).click();
  await expect(panel(page, /Available/).getByRole("article")).toHaveCount(3);
  await expect(page.getByRole("button", { name: "Load more" })).toHaveCount(0);
});

test("다른 회원으로 바뀌면, 그 회원의 쿠폰을 읽지 못해도 앞 사람의 쿠폰은 남지 않는다 (STB-97)", async ({ page }) => {
  const tok = (sub: string) => `h.${Buffer.from(JSON.stringify({ sub })).toString("base64url")}.s`;
  let who = "1";
  await open(page, { list: (_u, r) => (r.request().headers().authorization === `Bearer ${tok("2")}` ? json(r, {}, 500) : json(r, { items: available, nextCursor: null, totalCount: 5 })), code: (r) => json(r, { code: "UNAUTHORIZED" }, 401) });
  await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: tok(who), identityReverificationRequired: false }));
  await page.reload();
  await expect(item(page, "Knitwear 10%")).toBeVisible();
  who = "2"; // 다른 탭에서 다른 회원이 로그인했다
  await page.getByLabel("Coupon code").fill("WELCOME26");
  await page.getByRole("button", { name: "Add coupon" }).click();
  await expect(page.getByRole("button", { name: "Try again" })).toBeVisible();
  await expect(page.getByRole("article")).toHaveCount(0);
  await expect(page.getByLabel("Coupon code")).toHaveValue("");
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir);
  await open(page, { code: (r) => json(r, { coupon: c, issued: false, ownedCnt: 1, canReceiveMore: true }) });
  await expect(item(page, "Ends today")).toBeVisible();
  await page.evaluate(() => scrollTo(0, 0));
  await page.screenshot({ path: `${dir}/5_coupons_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true });
  await page.getByLabel("Coupon code").fill("WELCOME26");
  await page.getByRole("button", { name: "Add coupon" }).click();
  await expect(page.getByRole("dialog", { name: "Get another one?" })).toBeVisible();
  await page.screenshot({ path: `${dir}/6_coupon_more_${info.project.name}.jpg`, type: "jpeg", quality: 75 });
});
