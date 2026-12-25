import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json } from "./lib";
import { cards } from "./stories.mjs";

// 상품 검색 (29번, IM-1575 조건부 B). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 서버는 7번.
test.skip(process.env.MOCK_SEARCH !== "on", "MOCK_SEARCH=on일 때만");

const both = Object.values(cards);
type Reply = [number, object, number?];
/** path: ""는 결과, "/preview"는 적는 동안의 상품. calls에 부른 말이 쌓인다 */
async function search(page: Page, answer: (path: string, q: URLSearchParams) => Reply | undefined = () => undefined, who: string | null = null) {
  const calls: string[] = [];
  await page.unroute("**/api/members/**");
  await page.route("**/api/members/**", (r) => {
    if (r.request().url().endsWith("/token/refresh")) return who ? json(r, { accessToken: `h.${Buffer.from(JSON.stringify({ sub: who })).toString("base64url")}.s`, identityReverificationRequired: false }) : json(r, { code: "UNAUTHORIZED" }, 401);
    return r.request().url().endsWith("/logout") ? r.fulfill({ status: 204 }) : json(r, { code: "NOT_MOCKED" }, 404);
  });
  const url = (u: URL) => u.pathname === "/api/search" || u.pathname === "/api/search/preview";
  await page.unroute(url);
  await page.route(url, async (r) => {
    const u = new URL(r.request().url()), path = u.pathname.slice("/api/search".length);
    expect(r.request().headers()["x-sales-channel"]).toBeTruthy();
    calls.push(`${path}:${u.searchParams.get("q")}`);
    const [status, body, wait] = answer(path, u.searchParams) ?? [200, path ? { items: both } : { items: both, nextCursor: null, totalCnt: 2 }];
    if (wait) await new Promise((f) => setTimeout(f, wait));
    await json(r, body, status).catch(() => {}); // 끊긴 요청
  });
  return calls;
}
const open = async (page: Page) => {
  await page.getByRole("banner").getByRole("button", { name: "Search", exact: true }).click();
  await expect(box(page)).toBeFocused();
};
const dialog = (page: Page) => page.getByRole("dialog", { name: "Search" });
const box = (page: Page) => dialog(page).getByRole("searchbox", { name: "Search products" });
const main = (page: Page) => page.getByRole("main");
const at = async (page: Page, qs: string) => {
  await page.goto(`${CUSTOMER}/search?${qs}`);
  await expect(main(page).getByRole("heading", { level: 1 })).toBeVisible();
};
async function clean(page: Page, part: string) {
  expect((await new AxeBuilder({ page }).include(part).analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  if (part.startsWith("dialog")) {
    // 창 안쪽도 본다: 닫기 단추가 화면 끝에 붙거나 잘리지 않게
    const close = (await dialog(page).getByRole("button", { name: /^Close/ }).boundingBox())!;
    expect(close.x + close.width).toBeLessThanOrEqual(page.viewportSize()!.width - 10);
  }
}

test("[가짜 응답] 적는 동안: 멈춘 뒤 한 번만 부르고, 최대 5개, 엔터로 결과 쪽", async ({ page }) => {
  const many = Array.from({ length: 7 }, (_, i) => ({ ...cards.coat, styleId: 100 + i, styleNm: `Coat ${i + 1}` }));
  const calls = await search(page, (p) => (p ? [200, { items: many }] : undefined));
  await page.goto(`${CUSTOMER}/faq`); // 서버가 읽을 것이 적은 쪽
  await open(page);
  await box(page).pressSequentially("w");
  await page.waitForTimeout(500);
  expect(calls).toEqual([]); // 영문 한 글자는 부르지 않는다
  await box(page).pressSequentially("ool", { delay: 40 });
  await expect(dialog(page).getByRole("link", { name: /^Coat \d/ })).toHaveCount(5);
  expect(calls).toEqual(["/preview:wool"]);
  await clean(page, "dialog[open]");
  await box(page).press("Enter");
  await expect(page).toHaveURL(/\/search\?q=wool$/);
  await expect(dialog(page)).toHaveCount(0);
  await expect(main(page).getByRole("heading", { level: 1 })).toHaveText("Results for “wool”");
  await expect(main(page).getByRole("article")).toHaveCount(2);
  await clean(page, "main");
});

test("[가짜 응답] 늦게 온 앞 답이 지금 답을 덮지 않고, 한글은 한 글자도 찾는다", async ({ page }) => {
  const calls = await search(page, (p, q) => (p ? (q.get("q") === "울" ? [200, { items: [cards.bag] }, 1500] : [200, { items: [cards.coat] }]) : undefined));
  await page.goto(`${CUSTOMER}/faq`);
  await open(page);
  await box(page).fill("울");
  await expect.poll(() => calls).toEqual(["/preview:울"]);
  await box(page).fill("울 코트");
  await expect(dialog(page).getByRole("link", { name: /Wool Coat/ })).toBeVisible();
  await page.waitForTimeout(1600);
  await expect(dialog(page).getByRole("link", { name: /Loafer Bag/ })).toHaveCount(0);
});

test("[가짜 응답] 서버가 미리 보기를 끄면 더 부르지 않고 엔터로 찾는다", async ({ page }) => {
  const calls = await search(page, (p) => (p ? [404, { code: "SEARCH_PREVIEW_OFF" }] : undefined));
  await page.goto(`${CUSTOMER}/faq`);
  await open(page);
  await box(page).fill("wool");
  await expect.poll(() => calls.length).toBe(1);
  await box(page).fill("wool coat");
  await page.waitForTimeout(600);
  expect(calls).toHaveLength(1);
  await expect(dialog(page).getByRole("alert")).toHaveCount(0); // 고객에게는 알리지 않는다
  await box(page).press("Enter");
  await expect(main(page).getByRole("article")).toHaveCount(2);
});

test("[가짜 응답] 최근 찾은 말: 하나씩, 모두 지우고, 다른 회원에게 보이지 않는다", async ({ page }) => {
  await search(page, undefined, "1");
  await page.goto(`${CUSTOMER}/faq`);
  for (const w of ["wool", "denim"]) {
    await open(page);
    await box(page).fill(w);
    await box(page).press("Enter");
    await expect(page).toHaveURL(new RegExp(`q=${w}$`));
  }
  await open(page);
  const words = dialog(page).getByRole("region", { name: "Recent searches" });
  await expect(words.getByRole("link")).toHaveText(["denim", "wool"]);
  await clean(page, "dialog[open]");
  await words.getByRole("button", { name: "Remove denim" }).click();
  await expect(words.getByRole("link")).toHaveText(["wool"]);
  await search(page, undefined, "2");
  await page.goto(`${CUSTOMER}/faq`);
  await expect.poll(() => page.evaluate(() => localStorage.getItem("monowave.searches"))).toBeNull();
  await open(page);
  await expect(words).toHaveCount(0);
});

test("[가짜 응답] 결과의 성별·정렬, 넓힌 말, 없을 때의 비슷한 말, 글자 그대로", async ({ page }) => {
  const calls = await search(page, (_, q) => (q.get("q") === "트위드 자켓" ? [200, { items: both, nextCursor: null, totalCnt: 2, expandedTo: "트위드 재킷", ignored: ["하객룩", "<i>x</i>"] }] : [200, { items: [], nextCursor: null, totalCnt: 0, suggestion: "wool" }]));
  await at(page, `q=${encodeURIComponent("트위드 자켓")}`);
  await expect(main(page).getByText("Also showing results for “트위드 재킷”.")).toBeVisible();
  await expect(main(page).getByText("Showing results without “하객룩”, “<i>x</i>”.")).toBeVisible();
  await main(page).getByRole("link", { name: "Men", exact: true }).click();
  await expect(page).toHaveURL(/gender=MALE/);
  const n = calls.length;
  await at(page, `q=${encodeURIComponent("<b>wol</b>")}`);
  await expect.poll(() => calls.length).toBeGreaterThan(n);
  await expect(main(page).getByRole("heading", { level: 1 })).toHaveText("Results for “<b>wol</b>”");
  await expect(main(page).getByRole("link", { name: "wool", exact: true })).toHaveAttribute("href", "/search?q=wool");
  await clean(page, "main");
});

test("[가짜 응답] 짧은 말, 너무 잦음, 서버 오류 뒤 다시", async ({ page }) => {
  let status = 429;
  const calls = await search(page, () => (status === 200 ? undefined : [status, { code: "X" }]));
  await at(page, "q=a");
  await expect(main(page).getByText("Enter at least 2 letters.")).toBeVisible();
  expect(calls).toEqual([]);
  await at(page, "q=wool");
  await expect(main(page).getByText("Too many searches. Please try again in a moment.")).toBeVisible();
  status = 500;
  await main(page).getByRole("button", { name: "Try again" }).click();
  await expect(main(page).getByText("We couldn't search right now.")).toBeVisible();
  status = 200;
  await main(page).getByRole("button", { name: "Try again" }).click();
  await expect(main(page).getByRole("article")).toHaveCount(2);
});

test("[가짜 응답] 메인의 사진 위에서 열어도 글자가 읽히고, 닫으면 단추로 돌아온다", async ({ page }) => {
  await search(page);
  await page.goto(CUSTOMER);
  await open(page);
  await clean(page, "dialog[open]");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("banner").getByRole("button", { name: "Search", exact: true })).toBeFocused();
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir || !info.project.name.startsWith("chromium"));
  await search(page);
  await page.goto(`${CUSTOMER}/faq`);
  await open(page);
  await box(page).fill("wool");
  await expect(dialog(page).getByRole("link", { name: /Wool Coat/ })).toBeVisible();
  const shot = (name: string, fullPage: boolean) => page.screenshot({ path: `${dir}/29_가짜자료_${name}_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage, animations: "disabled" });
  await shot("검색창", false);
  await box(page).press("Enter");
  await expect(main(page).getByRole("article")).toHaveCount(2);
  await shot("검색결과", true);
});
