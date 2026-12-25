import AxeBuilder from "@axe-core/playwright";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";
import * as d from "./reviews.data";

// 상품평 화면 (21번). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
// 실행: MOCK_REVIEWS=on MOCK_ONLY=customer npx playwright test -c playwright.mock.config.ts reviews --workers=1
test.skip(process.env.MOCK_REVIEWS !== "on", "MOCK_REVIEWS=on일 때만 (상품평 화면을 켜서 빌드)");

const PHOTO = join(__dirname, "photo-gps.jpg");
const PIXEL = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");
// 실제 크기의 사진(1200×1600). 1픽셀이면 사진이 칸 밖으로 넘쳐도 드러나지 않는다 (실제 서버 시험에서 찾음)
const BIG = readFileSync(join(__dirname, "photo-big.jpg"));
const img = (r: Route) => r.fulfill({ contentType: "image/jpeg", body: BIG });
const err = (r: Route, [status, body]: readonly [number, unknown]) => json(r, body, status);
const axe = async (page: Page, where: string) => {
  const v = (await new AxeBuilder({ page }).include(where).analyze()).violations;
  expect(v.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
};
const noOverflow = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);

/** 공개 응답: 요약, 목록 두 쪽, 사진 */
async function open(page: Page, o: { summary?: unknown; list?: (url: URL, r: Route) => Promise<void> | void } = {}) {
  await page.route("**/api/products/*/reviews/summary", (r) => json(r, o.summary ?? d.summary));
  await page.route("**/api/products/*/reviews?**", (r) => {
    const u = new URL(r.request().url());
    return o.list ? o.list(u, r) : json(r, u.searchParams.get("cursor") ? d.page2 : d.page1);
  });
  await page.route("**/api/reviews/*/media/*", img);
}
const signedOut = (page: Page) => page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
const section = (page: Page) => page.getByRole("region", { name: "Reviews" });

test.describe("상품 상세", () => {
  test("별점 줄, 요약, 목록: 임시조치 자리, 탈퇴한 회원, 별명 없는 회원, 글자 그대로", async ({ page }) => {
    await signedOut(page);
    await open(page);
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    const s = section(page);
    await expect(page.getByRole("link", { name: "Rated 4.6 out of 5 (13 reviews)" })).toHaveAttribute("href", "#reviews");
    await expect(s.getByText("Showing 10 of 12")).toBeVisible();
    await expect(s.getByText("75%")).toBeVisible();
    expect((await s.getByRole("button", { name: /^Helpful/ }).first().boundingBox())!.height).toBe(44);
    await expect(s.getByText("This review is temporarily hidden following a rights infringement request.")).toBeVisible();
    await expect(s.getByRole("heading", { name: "Former member" })).toBeVisible();
    await expect(s.getByRole("heading", { name: "MONOWAVE member" })).toHaveCount(1);
    await expect(s.getByText("<b>not bold</b> <script>alert(1)</script>")).toBeVisible();
    await expect(s.getByText("임직원 구매 후기")).toBeVisible();
    // 확정되지 않은 것은 자리도 없다
    await expect(s.getByText(/best|points|reply|height|weight:|video/i)).toHaveCount(0);
    await axe(page, "#reviews");
    await noOverflow(page);
  });

  test("Load more: 겹쳐 온 글은 한 번만, 새 첫 글로 초점, 끝나면 단추가 없다", async ({ page }) => {
    await signedOut(page);
    await open(page, { list: (u, r) => json(r, u.searchParams.get("cursor") ? { ...d.page2, items: [d.page1.items[9], ...d.page2.items] } : d.page1) });
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    await section(page).getByRole("button", { name: "Load more" }).click();
    await expect(section(page).getByText("Showing 12 of 12")).toBeVisible();
    await expect(section(page).getByRole("article")).toHaveCount(12);
    await expect(page.locator("#rv-9011")).toBeFocused();
    await expect(section(page).getByRole("button", { name: "Load more" })).toHaveCount(0);
  });

  test("정렬과 거르기: 늦게 온 앞 조건의 답은 버리고, 맞는 것이 없으면 조건을 지울 수 있다", async ({ page }) => {
    await signedOut(page);
    const asked: string[] = [];
    await open(page, {
      list: async (u, r) => {
        asked.push(u.search);
        if (u.searchParams.get("sort") === "HELPFUL") {
          await new Promise((f) => setTimeout(f, 1200));
          return json(r, { ...d.page2, totalCount: 2 }).catch(() => {});
        }
        return json(r, u.searchParams.get("photoOnly") ? d.noMatch : d.page1);
      },
    });
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    const s = section(page);
    await s.getByRole("combobox", { name: /Sort by/ }).click();
    await s.getByRole("option", { name: "Most helpful" }).click();
    await s.getByRole("combobox", { name: /Sort by/ }).click();
    await s.getByRole("option", { name: "Lowest rated" }).click();
    await expect(s.getByText("Showing 10 of 12")).toBeVisible();
    await page.waitForTimeout(1500);
    await expect(s.getByText("Showing 10 of 12")).toBeVisible();
    await s.getByLabel("With photos").check();
    await expect(s.getByText("No reviews match your filters.")).toBeVisible();
    await s.getByRole("button", { name: "Clear filters" }).click();
    await expect(s.getByText("Showing 10 of 12")).toBeVisible();
    expect(asked.at(-1)).toContain("sort=RATING_LOW");
  });

  test("없음, 오류, 구매: 목록이 실패해도 장바구니에 담긴다", async ({ page }) => {
    await signedOut(page);
    let fail = true;
    await open(page, { summary: d.emptySummary, list: (_u, r) => (fail ? json(r, {}, 500) : json(r, d.noMatch)) });
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    const s = section(page);
    await expect(s.getByRole("alert")).toContainText("Reviews couldn't be loaded.");
    await expect(page.getByRole("link", { name: /Rated/ })).toHaveCount(0);
    await page.route("**/api/products/skus?**", (r) => json(r, []));
    await page.getByRole("button", { name: "M", exact: true }).click();
    await page.getByRole("button", { name: "Add to Bag" }).click();
    expect(await page.evaluate(() => JSON.parse(localStorage.getItem("monowave.bag") ?? "[]").length)).toBe(1);
    await page.keyboard.press("Escape");
    fail = false;
    await s.getByRole("button", { name: "Try again" }).click();
    await expect(s.getByText("No reviews yet.")).toBeVisible();
    await expect(s.getByRole("combobox")).toHaveCount(0);
  });

  test("도움돼요와 신고: 로그인 전에는 로그인 창, 내 글에는 단추가 없고, 두 번 신고는 Reported", async ({ page }) => {
    await memberSession(page);
    await open(page);
    await page.route("**/api/members/me/review-reactions?**", (r) => json(r, d.reactions));
    const sent: string[] = [];
    await page.route("**/api/members/reviews/*/helpful", (r) => (sent.push(`${r.request().method()} ${r.request().url().split("/").at(-2)}`), r.fulfill({ status: 204 })));
    let body: unknown;
    await page.route("**/api/members/reviews/*/reports", (r) => ((body = r.request().postDataJSON()), r.request().url().includes("9004") ? err(r, d.errors.alreadyReported) : json(r, {}, 201)));
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    const one = page.locator("#rv-9001");
    await expect(one.getByRole("button", { name: "Helpful (12)" })).toHaveAttribute("aria-pressed", "true");
    await one.getByRole("button", { name: "Helpful (12)" }).click();
    await expect(one.getByRole("button", { name: "Helpful (11)" })).toHaveAttribute("aria-pressed", "false");
    expect(sent).toEqual(["DELETE 9001"]);
    await expect(page.locator("#rv-9009").getByRole("link", { name: /Manage/ })).toBeVisible();
    await expect(page.locator("#rv-9009").getByRole("button", { name: /Helpful|Report/ })).toHaveCount(0);
    await expect(page.locator("#rv-9002").getByText("Reported")).toBeVisible();

    await one.getByRole("button", { name: /Report/ }).click();
    const w = page.getByRole("dialog", { name: "Report this review" });
    await w.getByRole("button", { name: "Send report" }).click();
    await expect(w.getByRole("alert")).toHaveText("Choose a reason.");
    await w.getByRole("radio", { name: "Photo", exact: true }).check();
    await w.getByLabel("Other").check();
    await w.getByRole("button", { name: "Send report" }).click();
    await expect(w.getByRole("alert")).toHaveText("Choose the photo you are reporting.");
    await w.getByRole("radio", { name: "Photo 2" }).check();
    await w.getByLabel(/Details/).fill("This is my photo.");
    await axe(page, "dialog[open]");
    await w.getByRole("button", { name: "Send report" }).click();
    await expect(w).toBeHidden();
    expect(body).toEqual({ reason: "OTHER", target: "MEDIA", mediaId: 502, detail: "This is my photo." });
    await expect(page.getByText("Thanks. We'll look into it.")).toBeVisible();
    await expect(one.getByRole("button", { name: "Report minji's review" })).toBeVisible(); // 사진을 신고해도 글은 따로 신고할 수 있다
    await expect(one.getByRole("button", { name: /Cancel report/ })).toBeVisible();

    await page.locator("#rv-9004").getByRole("button", { name: /Report/ }).click();
    await w.getByLabel("Advertising").check();
    await w.getByRole("button", { name: "Send report" }).click();
    await expect(page.locator("#rv-9004").getByText("Reported")).toBeVisible();
  });

  test("로그인 전 도움돼요는 로그인 창을 연다", async ({ page }) => {
    await signedOut(page);
    await open(page);
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    await page.locator("#rv-9001").getByRole("button", { name: /Helpful/ }).click();
    await expect(page.getByRole("dialog").getByLabel(/Email/i).first()).toBeVisible();
  });

  test("긴 글과 사진: Read more, 화살표로 넘기고 Esc로 닫으면 누른 사진으로 초점", async ({ page }) => {
    await signedOut(page);
    await open(page);
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    const long = page.locator("#rv-9004");
    await long.getByRole("button", { name: "Read more" }).click();
    await expect(long.getByRole("button", { name: "Show less" })).toHaveAttribute("aria-expanded", "true");
    await expect(page.locator("#rv-9001").getByRole("button", { name: "Read more" })).toHaveCount(0);
    const first = page.getByRole("button", { name: "Open photo 1 of 2" });
    await first.focus();
    await page.keyboard.press("Enter");
    const v = page.getByRole("dialog", { name: "Review photos" });
    await expect(v.getByText("Photo 1 of 2")).toBeVisible();
    await page.keyboard.press("ArrowRight");
    await expect(v.getByRole("img", { name: "Photo 2 of 2 from minji's review" })).toBeVisible();
    await axe(page, "dialog[open]");
    await page.keyboard.press("Escape");
    await expect(v).toBeHidden();
    await expect(first).toBeFocused();
  });
});

const NEW = `${CUSTOMER}/account/reviews/new?order=20261201-AB12CD&item=20261201-AB12CD-01`;
/** 내 계정: 쓸 수 있는 상품과 내 상품평 */
async function mine(page: Page, items: unknown[] = [d.myReviews.published], nickname: string | null = "minji") {
  await keepForm(page);
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname }));
  await page.route(/\/api\/members\/me\/reviews\/writable/, (r) => json(r, d.writable));
  await page.route(/\/api\/members\/me\/reviews(\?|$)/, (r) => json(r, { items, nextCursor: null, totalCount: items.length }));
  await page.route("**/api/members/me/reviews/*/media/*", img);
}
/**
 * multipart의 review JSON과 사진 수. Playwright의 WebKit은 파일 조각(Blob)의 내용을 비운 채 보여 준다(실제로는 다 보냄: 작은 서버로 받아 확인).
 * 그래서 화면이 보내기 직전의 내용을 머리글로 받아 본다(keepForm).
 */
function sentForm(r: Route): { review: Record<string, unknown>; photos: number; raw: string } {
  return JSON.parse(decodeURIComponent(r.request().headers()["x-test-form"]));
}
/** Exif에 위치 묶음(0x8825)이나 위치 칸이 있는가 */
const hasGps = (raw: string) => {
  const i = raw.indexOf("Exif\0\0");
  return i >= 0 && /\x88\x25|\x25\x88/.test(raw.slice(i, i + 4096).split("\xff\xdb")[0]);
};
const keepForm = (page: Page) =>
  page.addInitScript(() => {
    const go = window.fetch;
    window.fetch = async (u, o) => {
      if (!(o?.body instanceof FormData)) return go(u, o);
      const photos = o.body.getAll("photos") as File[];
      const raw = (await Promise.all(photos.map(async (p) => String.fromCharCode(...new Uint8Array(await p.slice(0, 4096).arrayBuffer()))))).join("");
      const sent = { review: JSON.parse(await (o.body.get("review") as File).text()), photos: photos.length, raw };
      const headers = new Headers(o.headers);
      headers.set("x-test-form", encodeURIComponent(JSON.stringify(sent)));
      return go(u, { ...o, headers });
    };
  });

test.describe("쓰기와 고치기", () => {
  test("비운 채 보내면 별로 초점, 채우면 사진과 함께 올라간다", async ({ page }) => {
    await mine(page, [d.myReviews.published], null);
    let sent: ReturnType<typeof sentForm> | null = null;
    await page.route("**/api/members/orders/*/items/*/review", (r) => ((sent = sentForm(r)), json(r, d.myReviews.published, 201)));
    await page.goto(NEW);
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page.getByText("Choose a rating.")).toBeVisible();
    await expect(page.getByRole("radio", { name: "1 star" })).toBeFocused();
    await page.keyboard.press("ArrowRight");
    await expect(page.getByRole("radio", { name: "2 stars" })).toBeChecked();
    await page.getByRole("radio", { name: "4 stars" }).check();
    await page.getByRole("radio", { name: "True to size" }).check();
    await page.getByRole("radio", { name: "Thin", exact: true }).check();
    await page.getByRole("button", { name: "Clear Thickness" }).click();
    await expect(page.getByRole("radio", { name: "Thin", exact: true })).toBeFocused();
    await expect(page.getByRole("radio", { name: "Thin", exact: true })).not.toBeChecked();
    await page.getByRole("radio", { name: "Thick", exact: true }).check();
    await page.getByLabel("Your review (required)").fill("Warm and light. 따뜻해요.");
    await expect(page.getByText(/shown as .MONOWAVE member/)).toBeVisible();
    await page.getByLabel("Add photos").setInputFiles([{ name: "a.jpg", mimeType: "image/jpeg", buffer: readFileSync(PHOTO) }, { name: "a.webp", mimeType: "image/webp", buffer: PIXEL }]);
    await expect(page.getByText("Please choose a JPEG or PNG photo.")).toBeVisible();
    await expect(page.getByRole("img", { name: "Selected photo 1" })).toBeVisible();
    await page.getByLabel(/MONOWAVE may use this photo/).check();
    await axe(page, "form");
    await noOverflow(page);
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page).toHaveURL(/account\/reviews\?tab=reviewed&saved=posted/);
    await expect(page.getByText("Your review is posted.")).toBeVisible();
    expect(sent!.review).toEqual({ rating: 4, sizeFeedback: "TRUE_TO_SIZE", body: "Warm and light. 따뜻해요.", detailRatings: { THICKNESS: "THICK" }, newPhotos: [{ marketingUse: true }] });
    expect(sent!.photos).toBe(1);
    // 새로 그린 JPEG라 위치 정보가 없다 (서버도 다시 없앤다). 사파리는 크기와 색만 적은 Exif를 새로 붙이므로 위치 칸 자체를 본다
    expect(hasGps(readFileSync(PHOTO).toString("latin1"))).toBe(true);
    expect(hasGps(sent!.raw)).toBe(false);
  });

  test("실패해도 글과 사진이 남고, 연결이 끊긴 뒤 다시 보내 '이미 썼음'이면 내용을 견줘 성공으로 본다", async ({ page }) => {
    await mine(page);
    let n = 0;
    await page.route("**/api/members/orders/*/items/*/review", (r) => (++n === 1 ? r.abort() : err(r, d.errors.alreadyWritten)));
    await page.route("**/api/members/me/reviews/9009", (r) => json(r, { ...d.myReviews.published, rating: 5, body: "Exactly the same text.", photos: [], detailRatings: {} }));
    await page.goto(NEW);
    await page.getByRole("radio", { name: "5 stars" }).check();
    await page.getByRole("radio", { name: "True to size" }).check();
    await page.getByLabel("Your review (required)").fill("Exactly the same text.");
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page.getByRole("alert").filter({ hasText: "We couldn't confirm that this was saved." })).toBeVisible();
    await expect(page.getByLabel("Your review (required)")).toHaveValue("Exactly the same text.");
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page).toHaveURL(/saved=posted/);
  });

  test("다른 내용으로 이미 썼으면 성공이라고 하지 않는다", async ({ page }) => {
    await mine(page);
    await page.route("**/api/members/orders/*/items/*/review", (r) => err(r, d.errors.alreadyWritten));
    await page.route("**/api/members/me/reviews/9009", (r) => json(r, d.myReviews.published));
    await page.goto(NEW);
    await page.getByRole("radio", { name: "1 star" }).check();
    await page.getByRole("radio", { name: "Runs small" }).check();
    await page.getByLabel("Your review (required)").fill("A different review text.");
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page.getByText("You've already reviewed this item.")).toBeVisible();
  });

  test("사진 오류는 그 사진 옆에, 토큰이 끝나면 새로 받아 한 번 더 보낸다", async ({ page }) => {
    await mine(page);
    // 공용 withToken(STB-95): 같은 회원의 새 토큰일 때만 한 번 다시 보낸다
    const tok = (n: number) => `h.${Buffer.from(JSON.stringify({ sub: "1", n })).toString("base64url")}.s`;
    let got = 0, n = 0;
    const used: (string | undefined)[] = [];
    await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: tok(++got), identityReverificationRequired: false }));
    await page.route("**/api/members/orders/*/items/*/review", (r) => (used.push(r.request().headers().authorization), ++n === 1 ? json(r, { code: "UNAUTHORIZED" }, 401) : err(r, d.errors.photoTooLarge)));
    await page.goto(NEW);
    await page.getByRole("radio", { name: "5 stars" }).check();
    await page.getByRole("radio", { name: "True to size" }).check();
    await page.getByLabel("Your review (required)").fill("A review with one photo.");
    await page.getByLabel("Add photos").setInputFiles(PHOTO);
    await expect(page.getByRole("img", { name: "Selected photo 1" })).toBeVisible();
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page.getByRole("listitem").filter({ has: page.getByRole("img", { name: "Selected photo 1" }) })).toContainText("This photo is too large.");
    expect(used).toEqual([`Bearer ${tok(1)}`, `Bearer ${tok(2)}`]);
    await expect(page.getByLabel("Your review (required)")).toHaveValue("A review with one photo.");
  });

  test("쓰던 글이 있으면 떠나기 전에 묻는다", async ({ page }) => {
    await mine(page);
    await page.goto(NEW);
    await page.getByLabel("Your review (required)").fill("Something I wrote");
    await page.getByRole("link", { name: "Back" }).click();
    const w = page.getByRole("dialog", { name: "Leave without posting?" });
    await w.getByRole("button", { name: "Stay" }).click();
    await expect(page.getByLabel("Your review (required)")).toHaveValue("Something I wrote");
    await page.getByRole("link", { name: "Back" }).click();
    await w.getByRole("button", { name: "Leave" }).click();
    await expect(page).toHaveURL(/account\/reviews$/);
  });

  test("고치기: 뺀 사진은 저장 전에 되돌릴 수 있고, 개인정보로 숨겨지면 까닭을 알린다", async ({ page }) => {
    await mine(page, [d.myReviews.savedButHidden]);
    await page.route("**/api/members/me/reviews/9009", (r) => {
      if (r.request().method() === "GET") return json(r, d.myReviews.published);
      const s = sentForm(r);
      expect(s.review).toMatchObject({ rowVersion: 3, keepMediaIds: [602], body: "Call me at 010-1234-5678" });
      return json(r, d.myReviews.savedButHidden);
    });
    await page.goto(`${CUSTOMER}/account/reviews/9009/edit`);
    await page.getByRole("button", { name: "Remove photo 1" }).click();
    await expect(page.getByRole("button", { name: /Undo/ })).toBeFocused(); // 누른 단추가 사라져도 초점이 그 줄에 남는다
    await page.getByLabel("Add photos").setInputFiles([PHOTO, PHOTO, PHOTO, PHOTO]); // 다섯 장이 차면 되돌릴 수 없고 까닭이 나온다
    await expect(page.getByRole("button", { name: /Undo/ })).toBeDisabled();
    await expect(page.getByText("Remove another photo first to undo.")).toBeVisible();
    for (const n of [6, 5, 4, 3]) await page.getByRole("button", { name: `Remove photo ${n}` }).click();
    await expect(page.getByLabel("Add photos")).toBeFocused();
    await page.getByRole("button", { name: /Undo/ }).click();
    await page.getByRole("button", { name: "Remove photo 1" }).click();
    await expect(page.getByText("Photos you remove disappear from your review when you save.")).toBeVisible();
    await page.getByLabel("Your review (required)").fill("Call me at 010-1234-5678");
    await page.getByRole("button", { name: "Save changes" }).click();
    await expect(page.getByText(/saved, but it isn't visible/)).toBeVisible();
    await expect(page.getByText("Hidden: it shows personal information")).toBeVisible();
    await expect(page.getByRole("button", { name: "Ask for a review of this decision" })).toBeVisible();
  });

  test("기간이 지난 상품평은 고칠 수 없다고 알린다", async ({ page }) => {
    await mine(page);
    await page.route("**/api/members/me/reviews/9009", (r) => json(r, d.myReviews.periodEnded));
    await page.goto(`${CUSTOMER}/account/reviews/9009/edit`);
    await expect(page.getByText("This review can't be edited")).toBeVisible();
  });
});

test.describe("내 상품평", () => {
  const list = Object.values(d.myReviews).map((r, i) => ({ ...r, reviewId: 100 + i }));
  const names = Object.keys(d.myReviews);
  const at = (page: Page, k: string) => page.getByRole("tabpanel", { name: /Reviewed/ }).getByRole("article").nth(names.indexOf(k));

  test("상태마다 문구와 할 수 있는 일", async ({ page }) => {
    await mine(page, list);
    await page.goto(`${CUSTOMER}/account/reviews?tab=reviewed`);
    const photo = page.getByRole("img", { name: "Your photo 1" }).first();
    await expect(photo).toBeVisible();
    expect(await photo.boundingBox()).toMatchObject({ width: 80, height: 80 });
    const want: [string, string, boolean, boolean][] = [ // 상태, 문구, 고치기, 이의
      ["published", "Posted", true, false],
      ["periodEnded", "Posted", false, false],
      ["photoNotReady", "Not visible", true, false],
      ["photoBlocked", "We couldn't use this photo.", true, false],
      ["photoHidden", "This photo is hidden: copyright or portrait rights", true, true],
      ["hiddenByReports", "Hidden: it was reported and is waiting for our review", false, true],
      ["savedButHidden", "Hidden: it shows personal information", false, true],
      ["objectionPending", "Under review since Dec 22, 2026", false, false],
      ["objectionAccepted", "Restored", true, false],
      ["objectionRejected", "Not restored: It contains abusive language.", false, false],
      ["returned", "Hidden: you returned this item", false, false],
      ["deliveryReverted", "Hidden: the delivery hasn't been completed yet", false, false],
      ["unknownReason", "Hidden: our review policy", false, false],
      ["deletedByAdmin", "Removed: advertising", false, false],
    ];
    expect(want.map((w) => w[0]).sort()).toEqual([...names].sort());
    for (const [k, text, edit, ask] of want) {
      const a = at(page, k);
      await expect(a, k).toContainText(text);
      await expect(a.getByRole("link", { name: /^Edit/ }), `${k} 고치기`).toHaveCount(edit ? 1 : 0);
      await expect(a.getByRole("button", { name: /^Ask for a review/ }), `${k} 이의`).toHaveCount(ask ? 1 : 0);
      await expect(a.getByRole("button", { name: /^Delete/ }), `${k} 지우기`).toHaveCount(k === "deletedByAdmin" ? 0 : 1); // 기간이 지나도, 숨겨져도 지울 수 있다
    }
    await axe(page, "main");
    await noOverflow(page);
  });

  test("이의는 사진에도 한 번, 지우면 목록에서 빠지고, 활용 동의는 끌 수 있다", async ({ page }) => {
    await mine(page, list);
    const sent: string[] = [];
    await page.route("**/api/members/me/reviews/*/objection", (r) => {
      sent.push(`${r.request().url().split("/me/reviews/")[1]} ${JSON.stringify(r.request().postDataJSON())}`);
      return json(r, { ...list[names.indexOf("photoHidden")], photos: [{ ...d.myReviews.photoHidden.photos[0], objection: { allowed: false, at: "2026-12-25T08:00:00", result: null, resultReason: null } }] });
    });
    await page.route("**/api/members/me/reviews/*/media/*/marketing-consent", (r) => (sent.push(`consent ${r.request().postDataJSON().consent}`), json(r, { ...list[0], photos: list[0].photos.map((p) => ({ ...p, marketingUse: false })) })));
    await page.route(/\/api\/members\/me\/reviews\/100$/, (r) => (sent.push(r.request().method()), r.fulfill({ status: 204 })));
    await page.goto(`${CUSTOMER}/account/reviews?tab=reviewed`);
    await at(page, "photoHidden").getByRole("button", { name: "Ask for a review of this photo" }).click();
    const w = page.getByRole("dialog", { name: "Ask for a review of this photo" });
    await w.getByRole("button", { name: "Send" }).click();
    await expect(w.getByRole("alert")).toBeVisible();
    await w.getByLabel("Why should this photo be shown?").fill("I took it myself.");
    await w.getByRole("button", { name: "Send" }).click();
    await expect(at(page, "photoHidden")).toContainText("Under review since Dec 25, 2026");
    await expect(at(page, "photoHidden").getByRole("button", { name: /^Ask/ })).toHaveCount(0);
    const c = at(page, "published").getByLabel(/Allow MONOWAVE to use this photo 2/);
    await c.click();
    await expect(c).not.toBeChecked();
    await at(page, "published").getByRole("button", { name: /^Delete/ }).click();
    await page.getByRole("dialog", { name: "Delete this review?" }).getByRole("button", { name: "Delete" }).click();
    await expect(page.getByText("Your review is deleted.")).toBeVisible();
    await expect(page.getByRole("tab", { name: `Reviewed (${list.length - 1})` })).toBeVisible();
    expect(sent).toEqual(['104/objection {"mediaId":601,"content":"I took it myself."}', "consent false", "DELETE"]);
  });

  test("쓸 것 탭과 운영 정책 쪽", async ({ page }) => {
    await mine(page);
    await page.goto(`${CUSTOMER}/account/reviews`);
    await expect(page.getByRole("link", { name: "Write a review for Wool Coat" })).toHaveAttribute("href", /order=20261201-AB12CD&item=20261201-AB12CD-01/);
    await expect(page.getByText("Delivered Dec 1, 2026 · Review by Mar 1, 2027")).toBeVisible();
    await page.goto(`${CUSTOMER}/review-policy`);
    await expect(page.getByRole("heading", { name: "Review Policy" })).toBeVisible();
    await expect(page.getByText(/points/i)).toHaveCount(0);
    await axe(page, "main");
  });
});

// 태그 트리 문서에 넣을 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
// 상품평-바뀐화면 A, IM-1366 A (12-25 12:41). 키와 평소 사이즈는 서버가 bodyInfoOptions를 줄 때만 보인다
const REPLY = { text: "Thank you. We'll check the buttons.", repliedAt: "2026-12-21T10:00:00", editedAt: "2026-12-22T10:00:00" };

test.describe("판매자 답글과 키·평소 사이즈", () => {
  test("상세: 답글은 따로 신고하고, 상품평의 Report는 그대로다", async ({ page }) => {
    await memberSession(page);
    const items = [
      { ...d.page1.items[0], sellerReply: REPLY, bodyInfo: { heightCm: 168, usualSize: "M" } },
      { ...d.page1.items[8], sellerReply: REPLY }, // 내 상품평: 답글만 신고할 수 있다
      d.page1.items[9],
    ];
    await open(page, { list: (_u, r) => json(r, { items, nextCursor: null, totalCount: 3 }) });
    await page.route("**/api/members/me/review-reactions?**", (r) => json(r, d.reactions));
    const sent: unknown[] = [];
    await page.route("**/api/members/reviews/*/reports", (r) => (sent.push(r.request().postDataJSON()), json(r, {}, 201)));
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    const one = page.locator("#rv-9001");
    await expect(one.getByText("168 cm · Usually wears M · Bought M")).toBeVisible();
    const reply = one.getByRole("group", { name: "Reply from MONOWAVE" });
    await expect(reply).toContainText("(edited)");
    await expect(page.locator("#rv-9010").getByRole("group")).toHaveCount(0);
    await axe(page, "#reviews");
    await noOverflow(page);

    await reply.getByRole("button", { name: "Report this reply" }).click();
    const w = page.getByRole("dialog");
    await expect(w.getByRole("radio", { name: "MONOWAVE's reply" })).toBeChecked();
    await w.getByLabel("Abusive language").check();
    await w.getByRole("button", { name: "Send report" }).click();
    await expect(reply.getByText("Reported")).toBeVisible();
    await expect(one.getByRole("button", { name: "Report minji's review" })).toBeVisible();

    const own = page.locator("#rv-9009");
    await own.getByRole("button", { name: "Report this reply" }).click();
    await expect(page.getByRole("dialog", { name: "Report this reply" }).getByText("What are you reporting?")).toHaveCount(0);
    await w.getByLabel("Advertising").check();
    await w.getByRole("button", { name: "Send report" }).click();
    await expect(own.getByText("Reported")).toBeVisible();
    expect(sent).toEqual([{ reason: "ABUSIVE", target: "SELLER_REPLY" }, { reason: "ADVERTISEMENT", target: "SELLER_REPLY" }]);
  });

  test("쓰기: 비워도 되고, 처음 값은 비공개이고, 쓸 수 없는 말은 글 칸 아래에 알린다", async ({ page }) => {
    await mine(page);
    await page.route(/\/api\/members\/me\/reviews\/writable/, (r) => json(r, { ...d.writable, items: d.writable.items.map((i) => ({ ...i, bodyInfoOptions: { usualSizes: i.sizeName === "FREE" ? [] : ["S", "M", "L"] } })) }));
    const sent: Record<string, unknown>[] = [];
    await page.route("**/api/members/orders/*/items/*/review", (r) => (sent.push(sentForm(r).review), sent.length === 1 ? err(r, d.errors.blockedWord) : json(r, d.myReviews.published, 201)));
    await page.goto(NEW);
    const text = page.getByLabel("Your review (required)");
    await page.getByRole("radio", { name: "5 stars" }).check();
    await page.getByRole("radio", { name: "True to size" }).check();
    await text.fill("The fabric is thin and the seams are badly made.");
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page.getByRole("alert").filter({ hasText: "badword" })).toContainText("Critical reviews are welcome");
    await expect(text).toBeFocused();
    await expect(text).toHaveValue("The fabric is thin and the seams are badly made.");
    expect(sent[0].bodyInfo).toBeNull();

    await page.getByText("Add your height and usual size (optional)").click();
    await page.getByLabel(/Height in cm/).fill("20");
    await expect(page.getByLabel("Only MONOWAVE")).toBeChecked();
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page.getByLabel(/Height in cm/)).toBeFocused();
    await page.getByLabel(/Height in cm/).fill("168");
    await page.getByRole("combobox", { name: /Usual size/ }).click();
    await page.getByRole("option", { name: "M", exact: true }).click();
    await axe(page, "form");
    await noOverflow(page);
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page).toHaveURL(/saved=posted/);
    expect(sent[1].bodyInfo).toEqual({ heightCm: 168, usualSize: "M", public: false });
  });

  test("동의가 먼저 필요한 회원: 적었을 때만 묻고, 동의 없이는 보내지 않는다", async ({ page }) => {
    await mine(page);
    await page.route(/\/api\/members\/me\/reviews\/writable/, (r) => json(r, { ...d.writable, items: d.writable.items.map((i) => ({ ...i, bodyInfoOptions: { usualSizes: ["S", "M"], consentNeeded: true } })) }));
    const sent: Record<string, unknown>[] = [];
    await page.route("**/api/members/orders/*/items/*/review", (r) => (sent.push(sentForm(r).review), json(r, d.myReviews.published, 201)));
    await page.goto(NEW);
    await page.getByRole("radio", { name: "5 stars" }).check();
    await page.getByRole("radio", { name: "True to size" }).check();
    await page.getByLabel("Your review (required)").fill("Warm and light. I wear it every day.");
    await page.getByText("Add your height and usual size (optional)").click();
    const agree = page.getByRole("checkbox", { name: /I agree to MONOWAVE collecting my body information/ });
    await expect(agree).toHaveCount(0);
    await page.getByLabel(/Height in cm/).fill("168");
    await expect(agree).not.toBeChecked();
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page.getByRole("alert").filter({ hasText: "Check this to save your height and size" })).toBeVisible();
    await expect(agree).toBeFocused();
    expect(sent).toHaveLength(0);
    await axe(page, "form");
    await noOverflow(page);
    await agree.check();
    await page.getByRole("button", { name: "Post review" }).click();
    await expect(page).toHaveURL(/saved=posted/);
    expect(sent[0].bodyInfo).toEqual({ heightCm: 168, usualSize: null, public: false, consent: true });
  });

  test("신고 취소: 처리 전의 내 신고만 거두고, 그사이 처리됐으면 알린다", async ({ page }) => {
    await memberSession(page);
    const items = [{ ...d.page1.items[0], sellerReply: REPLY }, d.page1.items[1]];
    await open(page, { list: (_u, r) => json(r, { items, nextCursor: null, totalCount: 2 }) });
    const [a, b] = items.map((i) => i.reviewId);
    await page.route("**/api/members/me/review-reactions?**", (r) =>
      json(r, [
        { reviewId: a, mine: false, helpfulByMe: false, reportedByMe: true, reportCancelable: true, replyReportedByMe: true, replyReportCancelable: true, cancelablePhotoIds: [77] },
        { reviewId: b, mine: false, helpfulByMe: false, reportedByMe: true, reportCancelable: false },
      ]));
    const sent: string[] = [];
    await page.route("**/api/members/reviews/*/reports?**", (r) => {
      const q = new URL(r.request().url()).search;
      sent.push(`${r.request().method()} ${q}`);
      return q.includes("SELLER_REPLY") ? json(r, { code: "REVIEW_STATE_CONFLICT" }, 409) : r.fulfill({ status: 204 });
    });
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    const one = page.locator(`#rv-${a}`), two = page.locator(`#rv-${b}`);
    await expect(two.getByText("Reported")).toBeVisible();
    await expect(two.getByRole("button", { name: /Cancel report/ })).toHaveCount(0);
    await axe(page, "#reviews");
    await noOverflow(page);
    const w = page.getByRole("dialog", { name: "Cancel your report?" });
    await one.getByRole("button", { name: /Cancel report of .* review/ }).click();
    await expect(w).toContainText("it stays hidden until we check it");
    await w.getByRole("button", { name: "Keep report" }).click();
    expect(sent).toHaveLength(0);
    await one.getByRole("button", { name: /Cancel report of .* review/ }).click();
    await w.getByRole("button", { name: "Cancel report" }).click();
    await expect(page.getByText("Your report was canceled.")).toBeVisible();
    await expect(one.getByRole("button", { name: /Cancel report of .* review/ })).toHaveCount(0);
    await one.getByRole("button", { name: "Cancel report of this reply" }).click();
    await w.getByRole("button", { name: "Cancel report" }).click();
    await expect(page.getByText("We've already checked this report.")).toBeVisible();
    expect(sent).toEqual(["DELETE ?target=BODY", "DELETE ?target=MEDIA&mediaId=77", "DELETE ?target=SELLER_REPLY"]);
  });

  test("회원이 바뀌면 앞 사람이 신고하고 누른 표시가 남지 않는다 (STB-97)", async ({ page }) => {
    await memberSession(page);
    const tok = (sub: string) => `h.${Buffer.from(JSON.stringify({ sub })).toString("base64url")}.s`;
    let who = "1";
    await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: tok(who), identityReverificationRequired: false }));
    await open(page);
    await page.route("**/api/members/me/review-reactions?**", (r) => (r.request().headers().authorization === `Bearer ${tok("1")}` ? json(r, d.reactions) : json(r, {}, 500)));
    await page.route("**/api/members/reviews/*/helpful", (r) => json(r, { code: "UNAUTHORIZED" }, 401));
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    await expect(page.locator("#rv-9002").getByText("Reported")).toBeVisible();
    who = "2";
    await page.locator("#rv-9001").getByRole("button", { name: /Helpful/ }).click();
    await expect(page.locator("#rv-9002").getByText("Reported")).toHaveCount(0);
    await expect(page.locator("#rv-9009").getByText("Your review")).toHaveCount(0);
  });

  test("서버가 받지 않으면 칸이 없고 보내지도 않는다", async ({ page }) => {
    await mine(page);
    await page.goto(NEW);
    await expect(page.getByLabel("Your review (required)")).toBeVisible();
    await expect(page.getByText(/usual size/i)).toHaveCount(0);
  });

  test("내 상품평: 기간이 지나도 키와 사이즈를 지울 수 있고, 확인 중인 답글은 그렇게 알린다", async ({ page }) => {
    const r1 = { ...d.myReviews.periodEnded, bodyInfo: { heightCm: 168, usualSize: "M", public: false }, replyUnderReview: true };
    await mine(page, [r1]);
    let how = "";
    await page.route("**/api/members/me/reviews/*/body-info", (r) => ((how = r.request().method()), r.fulfill({ status: 204 })));
    await page.goto(`${CUSTOMER}/account/reviews?tab=reviewed`);
    await expect(page.getByText("The reply to your review is being checked.")).toBeVisible();
    await expect(page.getByText("Not shown to others")).toBeVisible();
    await page.getByRole("button", { name: /Remove my height and size/ }).click();
    await expect(page.getByText("Your height and size were removed from this review.")).toBeVisible();
    await expect(page.getByText("168 cm")).toHaveCount(0);
    expect(how).toBe("DELETE");
  });
});

test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir);
  const snap = async (n: string) => {
    await page.evaluate(() => scrollTo(0, 0));
    await page.screenshot({ path: `${dir}/${n}_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true });
  };
  await mine(page, Object.values(d.myReviews).map((r, i) => ({ ...r, reviewId: 100 + i })), null);
  await open(page);
  await page.route("**/api/members/me/review-reactions?**", (r) => json(r, d.reactions));
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await expect(section(page).getByText("Showing 10 of 12")).toBeVisible();
  await snap("1_detail");
  await page.locator("#rv-9001").getByRole("button", { name: /Report/ }).click();
  await page.screenshot({ path: `${dir}/2_report_${info.project.name}.jpg`, type: "jpeg", quality: 75 });
  await page.goto(NEW);
  await page.getByRole("radio", { name: "4 stars" }).check();
  await page.getByLabel("Your review (required)").fill("Warm and light. 따뜻해요.");
  await page.getByLabel("Add photos").setInputFiles(PHOTO);
  await expect(page.getByRole("img", { name: "Selected photo 1" })).toBeVisible();
  await page.getByRole("button", { name: "Post review" }).click();
  await snap("3_write");
  await page.goto(`${CUSTOMER}/account/reviews?tab=reviewed&saved=posted`);
  await expect(page.getByText("Your review is posted.")).toBeVisible();
  await snap("4_mine");

  // 판매자 답글, 키·사이즈, 신고 취소, 동의 체크 (상품평-바뀐화면 A, 상품평-화면-2 A)
  const one = d.page1.items[0];
  await page.route("**/api/products/MOCK001/reviews?**", (r) => json(r, { items: [{ ...one, sellerReply: REPLY, bodyInfo: { heightCm: 168, usualSize: "M" } }], nextCursor: null, totalCount: 1 }));
  await page.route("**/api/members/me/review-reactions?**", (r) => json(r, [{ reviewId: one.reviewId, mine: false, helpfulByMe: false, reportedByMe: true, reportCancelable: true }]));
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await expect(page.getByRole("group", { name: "Reply from MONOWAVE" })).toBeVisible();
  await page.locator("#reviews").screenshot({ path: `${dir}/5_reply_${info.project.name}.jpg`, type: "jpeg", quality: 75 });
  await page.getByRole("button", { name: /Cancel report/ }).click();
  await page.screenshot({ path: `${dir}/6_cancel_${info.project.name}.jpg`, type: "jpeg", quality: 75 });
  await page.route(/\/api\/members\/me\/reviews\/writable/, (r) => json(r, { ...d.writable, items: d.writable.items.map((i) => ({ ...i, bodyInfoOptions: { usualSizes: ["S", "M", "L"], consentNeeded: true } })) }));
  await page.goto(NEW);
  await page.getByText("Add your height and usual size (optional)").click();
  await page.getByLabel(/Height in cm/).fill("168");
  await snap("7_body");
});
