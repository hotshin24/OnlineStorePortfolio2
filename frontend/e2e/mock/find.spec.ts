import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

// 상품 찾기 화면 (사용자 승인 2026-12-24 "A, B, B"와 조건 1~4). 응답 모양은 실제 서버(main eef1fb3c)에서 받은 것과 같다.
const card = (n: number, extra = {}) => ({
  styleId: n, styleNo: `MOCKCT00${n}`, styleNm: `Coat ${n}`, salePriceAmt: 100000 * n, soldOut: false, colorCd: "NV", liningOnly: false,
  colors: [["BK", "Black"], ["NV", "Navy"]].map(([colorCd, colorDisplayNm], i) => ({ styleColorId: n * 10 + i, colorCd, colorDisplayNm, salePriceAmt: 100000 * n,
    sizes: [{ skuId: n * 100 + i * 10 + 1, sizeCd: "S", salePriceAmt: 100000 * n, purchasable: false, soldOut: true }, { skuId: n * 100 + i * 10 + 2, sizeCd: "M", salePriceAmt: 100000 * n, purchasable: true, soldOut: false }] })), ...extra,
});
const budget = { kind: "MAX_PRICE", value: "2000000", must: true, label: "Up to ₩2,000,000" }, wool = { kind: "MATERIAL", value: "WOOL", must: false, label: "Wool" }, coat = { kind: "CATEGORY", value: "OUTER/COAT", must: true, label: "Coats" };
const search = (stateToken: string, extra = {}) => ({ conditions: [coat, budget, wool], relaxed: [], shown: [], last: [], excluded: [], sort: "MATCH", totalCount: 6, remainingCount: 2, candidateCount: 6, exact: true, soldOutCount: 0, stateToken, ...extra });
const answer = (extra = {}) => ok({ text: "These coats fit your budget.", fake: true, products: [1, 2, 3, 4].map((n) => card(n, { why: `Reason ${n}` })), search: search("T0"), ...extra });

type Reply = { status?: number; body: unknown };
async function open(page: Page, replies: ((sent: Record<string, unknown>) => Reply)[], runs = [answer()]) {
  await memberSession(page);
  const log = await fakeAi(page, "members", runs);
  const sent: Record<string, unknown>[] = [];
  await page.route("**/api/members/ai/product-search", async (r) => {
    const body = r.request().postDataJSON();
    sent.push(body);
    const reply = replies[Math.min(sent.length, replies.length) - 1](body);
    await json(r, reply.body, reply.status);
  });
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await d.getByRole("button", { name: /A warm wool coat/ }).click();
  const art = d.getByRole("article", { name: "AI answer" });
  await expect(art.getByRole("link", { name: "Coat 1" })).toBeVisible();
  return { d, art, log, sent };
}
const names = (art: ReturnType<Page["locator"]>) => art.locator("h3").allTextContents();
const changed = { status: 409, body: { code: "AI_STATE_CHANGED" } };

test("더 보기: 앞 상품은 그대로 두고 아래에 이어 붙이며, 서버가 같은 상품을 또 줘도 한 번만. 다음 질문은 새 토큰으로", async ({ page }) => {
  const { d, art, log, sent } = await open(page, [() => ({ body: { products: [card(4), card(5), card(6)], search: search("T1", { remainingCount: 0 }), choices: null } })]);
  await expect(art.getByRole("status")).toHaveText("6 matches · showing 4");
  await expect(art.getByText("Reason 1")).toBeVisible();
  await art.getByRole("button", { name: "Show 2 more" }).click();
  await expect(art.getByRole("link", { name: "Coat 5" })).toBeFocused();
  expect(await names(art)).toEqual(["Coat 1", "Coat 2", "Coat 3", "Coat 4", "Coat 5", "Coat 6"]);
  await expect(art.getByRole("status")).toHaveText("6 matches · showing 6");
  await expect(art.getByText("You've seen them all.")).toBeVisible();
  await expect(art.getByRole("button", { name: /^Show/ })).toHaveCount(0);
  expect(sent).toEqual([{ stateToken: "T0", action: "MORE" }]);
  await d.getByLabel("Your question").fill("Not the second one");
  await d.getByRole("button", { name: "Send" }).click();
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toMatchObject({ question: "Not the second one", conversationNo: "C1", stateToken: "T1" });
  expect(await page.evaluate(() => JSON.stringify({ ...sessionStorage, ...localStorage }) + location.href)).not.toContain("T1");
  // 지난 답은 조건과 정렬을 누를 수 없고, 담기는 된다
  await expect(d.getByRole("article", { name: "AI answer" })).toHaveCount(2);
  const old = d.getByRole("article", { name: "AI answer" }).first();
  await expect(old.getByRole("button", { name: "Remove Coats" })).toBeDisabled();
  await expect(old.getByRole("button", { name: "New In" })).toBeDisabled();
  await expect(old.getByRole("button", { name: "Add to Bag" }).first()).toBeEnabled();
});

test("조건: 예산은 숫자로 고치고, 늘 마지막 토큰을 보내며, 바뀐 전체 조건과 건수를 보인다", async ({ page }) => {
  const under = { ...budget, value: "1500000", label: "Up to ₩1,500,000" };
  const { art, sent } = await open(page, [
    () => ({ body: { products: [card(1)], search: search("T1", { conditions: [coat, under, wool], totalCount: 1, remainingCount: 0 }), choices: null } }),
    () => ({ body: { products: [card(1), card(2)], search: search("T2", { conditions: [coat, under], totalCount: 2, remainingCount: 0 }), choices: null } }),
    () => ({ body: { products: [card(2), card(1)], search: search("T3", { conditions: [coat, under], sort: "PRICE_ASC", totalCount: 501, remainingCount: 499, exact: false }), choices: null } }),
  ]);
  const list = art.getByRole("list", { name: "What we looked for" }).getByRole("listitem");
  await expect(list).toHaveCount(3);
  await expect(list.nth(2)).toContainText("Wool (nice to have)");
  await art.getByRole("button", { name: "Edit Up to ₩2,000,000" }).click();
  const box = art.getByLabel("Highest price (₩)");
  await expect(box).toBeFocused();
  await box.fill("cheap");
  await art.getByRole("button", { name: "Update" }).click();
  await expect(art.getByRole("alert")).toContainText("numbers only");
  expect(sent).toEqual([]);
  await box.fill("1,500,000");
  await box.press("Enter");
  await expect(art.getByRole("status")).toHaveText("1 match · showing 1");
  await expect(art.getByRole("status")).toBeFocused();
  await expect(list.nth(1)).toContainText("Up to ₩1,500,000");
  await expect(art.getByText("These coats fit your budget.")).toHaveCount(0);   // 앞 조건으로 한 말은 지운다
  await art.getByRole("button", { name: "Remove Wool" }).click();
  await expect(list).toHaveCount(2);
  await art.getByRole("button", { name: "Price: Low to High" }).click();
  await expect(art.getByRole("status")).toHaveText("501+ matches · showing 2");
  await expect(art.getByRole("button", { name: "Price: Low to High" })).toHaveAttribute("aria-pressed", "true");
  expect(sent).toEqual([
    { stateToken: "T0", action: "SET", kind: "MAX_PRICE", value: "1500000" },
    { stateToken: "T1", action: "REMOVE", kind: "MATERIAL", value: "WOOL" },
    { stateToken: "T2", action: "SORT", sort: "PRICE_ASC" },
  ]);
});

// 서버가 무엇을 적용했고 무엇을 못 했는지 (STB-159, 조건철회-1 A). 화면은 고객의 글을 해석하지 않고 서버가 준 것만 적는다
test("조건의 출처, 뺀 조건, 거르지 못한 것을 보인다. 서버가 주지 않으면 아무것도 덧붙이지 않는다", async ({ page }) => {
  const beige = { kind: "COLOR", value: "BEIGE", must: true, label: "Beige", source: "MESSAGE" }, odd = { ...wool, source: "GUESS" };
  const { art } = await open(page, [() => ({ body: { products: [card(1), card(2)], search: search("T1", { conditions: [coat, budget] }), choices: null } })],
    [answer({ search: search("T0", { conditions: [{ ...coat, source: "PHOTO" }, { ...budget, source: "CHOICE" }, beige, odd], removed: [{ ...wool, source: "CHOICE" }], notApplied: ["Occasion", "Length"] }) })]);
  const list = art.getByRole("list", { name: "What we looked for" }).getByRole("listitem");
  await expect(list.nth(0)).toContainText("Type: Coats (from your photo)");
  await expect(list.nth(1)).toContainText("Price: Up to ₩2,000,000 (your choice)");
  await expect(list.nth(2)).toContainText("Color: Beige (from your message)");
  expect((await list.nth(3).innerText()).replace(/\s+/g, " ")).toMatch(/^Wool \(nice to have\)/);   // 모르는 출처는 짐작하지 않는다
  await expect(art.getByText(/^Removed:/)).toHaveText("Removed: Wool (from your message)");
  await expect(art.getByRole("note")).toHaveText("We couldn't filter by: Occasion, Length. Please check these yourself.");
  await expect(art.getByRole("button", { name: "Remove Beige" })).toBeEnabled();
  expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => x.id)).toEqual([]);
  expect(await page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return b.scrollWidth - b.clientWidth; })).toBeLessThanOrEqual(0);
  await art.getByRole("button", { name: "New In" }).click();
  await expect(list).toHaveCount(2);
  for (const x of [/^Removed:/, /couldn't filter by/, /from your|your choice/]) await expect(art.getByText(x)).toHaveCount(0);
});

test("출처를 적기 전의 답을 다시 열면 조건의 이름만 보인다 (HX-30)", async ({ page }) => {
  const { art } = await open(page, [], [answer({ search: search("T0", { conditions: [{ ...coat, source: null }, { ...budget, source: null }] }) })]);
  const list = art.getByRole("list", { name: "What we looked for" }).getByRole("listitem");
  await expect(list).toHaveCount(2);
  await expect(list.nth(1)).toContainText("Up to ₩2,000,000");
  await expect(art.getByText(/from your|your choice|suggested/)).toHaveCount(0);
});

test("0건: 필수 조건을 스스로 풀지 않고 무엇이 바뀌는지 적은 단추를 보인다. 누를 때만 보낸다", async ({ page }) => {
  const choices = { question: "Nothing matches all of that. What would you like to change?", conditionHash: "h", options: [{ optionNo: 1, op: "SET", kind: "MAX_PRICE", value: "1690000", label: "Up to ₩1,690,000", count: 1 }, { optionNo: 2, op: "REMOVE", kind: "CATEGORY", value: null, label: "Any category", count: 0 }] };
  const { art, sent } = await open(page, [
    () => ({ body: { products: [], search: search("T1", { totalCount: 0, remainingCount: 0 }), choices } }),
    () => ({ body: { products: [card(1)], search: search("T2", { totalCount: 1, remainingCount: 0 }), choices: null } }),
  ]);
  await art.getByRole("button", { name: "New In" }).click();
  await expect(art.getByRole("status")).toHaveText("No matches.");
  await expect(art.getByRole("list", { name: "What we looked for" }).getByRole("listitem")).toHaveCount(3);
  const g = art.getByRole("group", { name: choices.question });
  await expect(g.getByRole("button", { name: /Up to ₩1,690,000/ })).toContainText("instead of Up to ₩2,000,000");
  await expect(g.getByRole("button", { name: /Any category/ })).toContainText("removes Coats");
  await expect(g.getByRole("button", { name: /Any category/ })).toContainText("0 items");
  await page.waitForTimeout(300);
  expect(sent).toHaveLength(1);
  await g.getByRole("button", { name: /Up to ₩1,690,000/ }).click();
  await expect(art.getByRole("status")).toHaveText("1 match · showing 1");
  expect(sent[1]).toEqual({ stateToken: "T1", action: "SET", kind: "MAX_PRICE", value: "1690000" });
});

test("답의 단추: 조건 단추는 실행 번호로 조회하고, 글 단추는 질문으로 보낸다", async ({ page }) => {
  const choices = { question: "Which one?", conditionHash: "h", options: [{ optionNo: 1, op: "SET", kind: "COLOR", value: "NAVY", label: "Navy", count: null }, { optionNo: 2, op: "SET", kind: "TEXT", value: "For work", label: "For work", count: null }] };
  const { d, art, log, sent } = await open(page, [() => ({ body: { products: [card(1)], search: search("T1"), choices } })], [answer({ choices })]);
  await art.getByRole("button", { name: "Navy" }).last().click();
  await expect.poll(() => sent).toEqual([{ stateToken: "T0", choice: { runNo: "R1", optionNo: 1 } }]);
  await expect(art.getByRole("status")).toHaveText("6 matches · showing 1");
  await art.getByRole("button", { name: "For work" }).click();
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toEqual({ agentCd: "PRODUCT_FINDER", conversationNo: "C1", stateToken: "T1", choice: { runNo: "R1", optionNo: 2 } });
  await expect(d.getByText("For work").first()).toBeVisible();
});

test("이어 갈 수 없음(409): 답을 다시 읽어 처음 상태로, 또 409면 단추를 막는다. 자동으로 다시 보내지 않는다", async ({ page }) => {
  const { art, sent } = await open(page, [() => ({ body: { products: [card(5)], search: search("T1"), choices: null } }), () => changed, () => changed]);
  await art.getByRole("button", { name: "Show 2 more" }).click();
  await expect(art.getByRole("link", { name: "Coat 5" })).toBeVisible();
  await art.getByRole("button", { name: "New In" }).click();
  await expect(art.getByRole("alert")).toHaveText("We refreshed this search. Please try again.");
  expect(await names(art)).toEqual(["Coat 1", "Coat 2", "Coat 3", "Coat 4"]);
  await page.waitForTimeout(300);
  expect(sent).toHaveLength(2);
  await art.getByRole("button", { name: "New In" }).click();
  await expect(art.getByRole("alert")).toHaveText("This search has changed or ended. Ask again to continue.");
  expect(sent[2]).toMatchObject({ stateToken: "T0" });
  for (const b of ["New In", "Remove Coats", "Show 2 more"]) await expect(art.getByRole("button", { name: b })).toBeDisabled();
});

test("조회 실패와 많은 요청: 앞 결과를 지우지 않고, 다시 누르면 같은 것을 보낸다", async ({ page }) => {
  const { art, sent } = await open(page, [() => ({ status: 500, body: {} }), () => ({ status: 429, body: { code: "AI_LIMITED" } }), () => ({ body: { products: [card(5)], search: search("T1", { remainingCount: 1 }), choices: null } })]);
  await art.getByRole("button", { name: "Show 2 more" }).click();
  await expect(art.getByRole("alert")).toContainText("Your current results are still here.");
  expect(await names(art)).toHaveLength(4);
  await art.getByRole("button", { name: "Try again" }).click();
  await expect(art.getByRole("alert")).toContainText("Please wait a moment");
  await art.getByRole("button", { name: "Try again" }).click();
  await expect(art.getByRole("link", { name: "Coat 5" })).toBeFocused();
  await expect(art.getByRole("alert")).toHaveCount(0);
  expect(new Set(sent.map((x) => JSON.stringify(x))).size).toBe(1);
});

test("비교: 고객이 고른 상품만, 상품 상세의 값으로. 없는 값은 채우지 않고 AI를 부르지 않는다", async ({ page }) => {
  const detail = (n: number, extra = {}) => ({ styleNo: `MOCKCT00${n}`, styleNm: `Coat ${n}`, itemNotice: JSON.stringify({ 소재: `Shell: wool ${n}0%` }), sizeMeasurementJson: JSON.stringify({ S: { CHEST_WIDTH: 50 }, M: { CHEST_WIDTH: 50 + n, TOTAL_LENGTH: 100 } }),
    colors: [{ colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 1, skus: [] }, { colorCd: "NV", colorDisplayNm: "Navy", salePriceAmt: 777000, skus: [{ skuId: 1, sizeCd: "S", salePriceAmt: 777000, purchasable: false }, { skuId: 2, sizeCd: "M", salePriceAmt: 777000 + n, purchasable: true }] }], ...extra });
  const asked: string[] = [];
  const { art, log, sent } = await open(page, [() => changed]);
  await page.route("**/api/products/MOCKCT00*", (r) => {
    const n = Number(r.request().url().slice(-1));
    asked.push(`${n}`);
    return n === 4 ? json(r, {}, 404) : json(r, detail(n, n === 3 ? { itemNotice: null, itemNoticeJson: null, sizeMeasurementJson: JSON.stringify({ M: { CHEST_WIDTH: 53 } }) } : {}));
  });
  await expect(art.getByRole("checkbox")).toHaveCount(0);
  await art.getByRole("button", { name: "Compare these" }).click();
  await expect(art.getByRole("checkbox")).toHaveCount(4);
  await expect(art.getByRole("button", { name: "Compare", exact: true })).toBeDisabled();
  await art.getByRole("checkbox", { name: "Compare Coat 1" }).check();
  await art.getByRole("checkbox", { name: "Compare Coat 3" }).check();
  await art.getByRole("button", { name: "Compare 2 items" }).click();
  const t = art.getByRole("region", { name: "Comparison" });
  await expect(t).toBeFocused();
  const rows = async () => Object.fromEntries((await t.locator("tbody tr").evaluateAll((l) => l.map((r) => [...r.children].map((c) => c.textContent ?? "")))).map(([k, ...v]) => [k, v]));
  expect(await t.locator("thead th").allTextContents()).toEqual(["Coat 1", "Coat 3"]);
  expect(await rows()).toEqual({ Colour: ["Navy", "Navy"], Price: ["₩777,001", "₩777,003"], "Sizes in stock": ["M", "M"], Material: ["Shell: wool 10%", "Not provided"], "Measurements, size M": [], Chest: ["51 cm", "53 cm"], Length: ["100 cm", "Not provided"] });
  expect(await t.evaluate((e) => e.scrollWidth - e.clientWidth), "두 상품은 밀지 않고 보임").toBeLessThanOrEqual(0);
  expect(asked.sort()).toEqual(["1", "3"]);
  await art.getByRole("checkbox", { name: "Compare Coat 4" }).check();
  await art.getByRole("button", { name: "Compare 3 items" }).click();
  await expect(t.locator("tbody tr").first().locator("td").nth(2)).toHaveText("No longer available");
  expect([log.starts.length, sent.length]).toEqual([1, 0]);
});

test("담기·색: 서버가 고른 색으로 열리고, 품절 사이즈는 막히며, 사이즈를 고르기 전에는 안내한다. 넘침과 접근성", async ({ page }) => {
  const { d, art } = await open(page, [() => changed], [answer({ products: [card(1, { liningOnly: true }), card(2)] })]);
  const first = art.getByRole("listitem").filter({ has: page.getByRole("link", { name: "Coat 1" }) });
  await expect(first.getByRole("button", { name: "Navy" })).toHaveAttribute("aria-pressed", "true");
  await expect(first).toContainText("Wool is in the lining only.");
  await expect(first.getByRole("button", { name: "S sold out" })).toBeDisabled();
  await first.getByRole("button", { name: "Add to Bag" }).click();
  await expect(first.getByText("Please select a size")).toBeVisible();
  await expect(first.getByRole("button", { name: "M", exact: true })).toBeFocused();
  await art.getByRole("button", { name: "Compare these" }).click();
  await art.getByRole("button", { name: /^Edit/ }).click();
  expect(await d.evaluate((e) => Math.max(...[e, ...e.querySelectorAll("*")].filter((x) => getComputedStyle(x).overflowX !== "auto").map((x) => x.scrollWidth - e.clientWidth)))).toBeLessThanOrEqual(0);
  const axe = await new AxeBuilder({ page }).include("dialog[open]").analyze();
  expect(axe.violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
  await first.getByRole("button", { name: "M", exact: true }).click();
  await first.getByRole("button", { name: "Add to Bag" }).click();
  expect(await page.evaluate(() => localStorage.getItem("monowave.bag"))).toContain("112");
});
