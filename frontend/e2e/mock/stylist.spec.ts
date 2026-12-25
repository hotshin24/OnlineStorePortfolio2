import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

// 스타일리스트 화면 (사용자 승인 2026-12-25 12:13). 응답 모양은 서버의 Outfits.view, OutfitDesk.Response와 같다
const shot = (page: Page, name: string) => (process.env.SHOTS ? page.screenshot({ path: `${process.env.SHOTS}/${name}_${page.viewportSize()!.width}.png` }) : undefined);
const card = (n: number, price: number) => ({
  styleId: n, styleNo: `MOCKST00${n}`, styleNm: `Piece ${n}`, salePriceAmt: price, soldOut: false,
  colors: [{ styleColorId: n, colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: price, sizes: [["S", false], ["M", true], ["L", true]].map(([sizeCd, purchasable], i) => ({ skuId: n * 10 + i, sizeCd, salePriceAmt: price, purchasable, soldOut: !purchasable })) }],
});
const PRICE: Record<number, number> = { 1: 200000, 2: 150000, 3: 100000, 4: 180000 };
const PARTS = ["TOP", "BOTTOM", "SHOES"];
type Sent = { items: { part: string; styleNo: string; colorCd: string; skuId: number | null; include: boolean }[]; swapPart?: string; skip?: string[]; runNo: string; conversationNo: string };
/** 서버처럼 보낸 것으로 다시 셈한다. soldOut: 살 수 없는 품번, raise: 그 순간 오른 값 */
function outfit(items: Sent["items"], { soldOut = [] as string[], raise = 0 } = {}) {
  const list = items.map((i) => {
    const n = Number(i.styleNo.slice(-1)), gone = soldOut.includes(i.styleNo);
    return { part: i.part, styleNo: i.styleNo, colorCd: "BK", skuId: i.skuId, included: i.include, sizeCd: null, perOrderLimitQty: null, priceAmt: gone ? null : PRICE[n] + raise, inStock: !gone, sizes: [], product: card(n, PRICE[n]) };
  });
  const on = list.filter((l) => l.included), total = on.some((l) => l.priceAmt === null) ? null : on.reduce((s, l) => s + l.priceAmt!, 0);
  return { gender: "FEMALE", items: list, totalAmt: total, budgetAmt: 500000, budgetBelow: false, overBudgetAmt: total !== null && total > 500000 ? total - 500000 : null };
}
const FIRST = [1, 2, 3].map((n, i) => ({ part: PARTS[i], styleNo: `MOCKST00${n}`, colorCd: "BK", skuId: null, include: true }));

async function open(page: Page, opt: { extra?: object; reply?: (b: Sent, n: number) => { status?: number; body: unknown } } = {}) {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }, { agentCd: "STYLIST" }]));
  const log = await fakeAi(page, "members", [ok({ text: "A calm outfit for work.", fake: true, outfit: outfit(FIRST), ...opt.extra })]);
  const sent: Sent[] = [];
  await page.route("**/api/members/ai/outfit", async (r) => {
    const b = r.request().postDataJSON() as Sent;
    sent.push(b);
    const x = opt.reply?.(b, sent.length) ?? { body: { outfit: outfit(b.items), swaps: b.swapPart ? { products: [{ product: card(4, 180000), colorCd: "BK", priceAmt: 180000, totalAmt: 480000 }], cheapestTotalAmt: null } : null } };
    await json(r, x.body, x.status);
  });
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await d.getByRole("tab", { name: "Style me" }).click();
  return { d, log, sent };
}
async function ask(page: Page, opt = {}) {
  const o = await open(page, opt);
  await o.d.getByRole("radio", { name: "Women", exact: true }).check();
  await o.d.getByRole("radio", { name: "Work" }).check();
  await o.d.getByLabel(/Total budget/).fill("500,000");
  await shot(page, "stylist_1_form");
  await o.d.getByRole("button", { name: "Suggest an outfit" }).click();
  const art = o.d.getByRole("article", { name: "AI answer" });
  await expect(art.getByRole("heading", { name: "Your outfit" })).toBeVisible();
  return { ...o, art };
}
async function size(art: Awaited<ReturnType<typeof ask>>["art"], at: number, label: string) {
  await art.getByRole("combobox", { name: /Size/ }).nth(at).click();
  await art.getByRole("option", { name: label, exact: true }).click();
}
const bag = (page: Page) => page.evaluate(() => (JSON.parse(localStorage.getItem("monowave.bag") ?? "[]") as { skuId: number; qty: number }[]).map((l) => [l.skuId, l.qty]));

test("코디: 고른 값을 한 문장으로 묻고, 바꾸면 서버가 준 합계를 보이며, 담은 결과를 상품마다 보이고 되돌린다", async ({ page }) => {
  const { art, log, sent } = await ask(page);
  expect(log.starts[0].body).toMatchObject({ agentCd: "STYLIST", question: "An outfit, for women, for a work day, up to ₩500,000 in total." });
  await expect(art.getByText("₩450,000")).toBeVisible();
  await expect(art.getByRole("button", { name: "Select sizes" })).toBeVisible();
  await art.getByRole("button", { name: "Select sizes" }).click();
  await expect(art.getByRole("alert")).toContainText("Top, Bottoms, Shoes");
  await expect(art.getByRole("combobox").first()).toBeFocused();
  expect(sent).toHaveLength(0);
  // 바꾸기: AI를 다시 부르지 않는다
  await art.getByRole("button", { name: "Swap Piece 2" }).click();
  await art.getByRole("button", { name: /Piece 4/ }).click();
  await expect(art.getByRole("link", { name: "Piece 4" })).toBeVisible();
  await expect(art.getByText("₩480,000")).toBeVisible();
  await expect(art.getByRole("combobox").nth(1)).toBeFocused();
  expect(log.starts).toHaveLength(1);
  // 신발을 빼면 합계에서도 빠진다
  await art.getByRole("checkbox", { name: /Shoes/ }).uncheck();
  await expect(art.getByText("₩380,000")).toBeVisible();
  await size(art, 0, "M");
  await size(art, 1, "L");
  await shot(page, "stylist_2_outfit");
  await art.getByRole("button", { name: "Add 2 items to bag" }).click();
  const done = art.getByRole("status").filter({ hasText: "Added 2 items to your bag." });
  await expect(done.getByRole("listitem")).toHaveText(["Piece 1: Added", "Piece 4: Added"]);
  await done.scrollIntoViewIfNeeded();
  await shot(page, "stylist_3_added");
  expect(await bag(page)).toEqual([[11, 1], [42, 1]]);
  expect(sent.at(-1)).toMatchObject({ runNo: "R1", conversationNo: "C1", items: [{ skuId: 11, include: true }, { styleNo: "MOCKST004", skuId: 42 }, { include: false }] });
  await art.getByRole("button", { name: "Undo" }).click();
  expect(await bag(page)).toEqual([]);
});

test("담기 직전에 하나가 품절되면 아무것도 담지 않고, 상품마다 까닭을 보인다", async ({ page }) => {
  let gone = false;
  const { art } = await ask(page, { reply: (b: Sent) => ({ body: { outfit: outfit(b.items, { soldOut: gone ? ["MOCKST003"] : [] }), swaps: null } }) });
  for (const i of [0, 1, 2]) await size(art, i, "M");
  await expect(art.getByRole("button", { name: "Add 3 items to bag" })).toBeEnabled();
  gone = true;
  await art.getByRole("button", { name: "Add 3 items to bag" }).click();
  await expect(art.getByRole("status").getByRole("listitem")).toHaveText(["Piece 1: Available, not added", "Piece 2: Available, not added", "Piece 3: Sold out, not added"]);
  await expect(art.getByText("Choose another shoes to see the total.")).toBeVisible();
  expect(await bag(page)).toEqual([]);
});

test("담기 직전에 값이 바뀌면 담지 않고 새 합계를 알린 뒤, 다시 누르면 담는다", async ({ page }) => {
  let raise = 0;
  const { art } = await ask(page, { reply: (b: Sent) => ({ body: { outfit: outfit(b.items, { raise }), swaps: null } }) });
  for (const i of [0, 1, 2]) await size(art, i, "M");
  await expect(art.getByRole("button", { name: "Add 3 items to bag" })).toBeEnabled();
  raise = 10000;
  await art.getByRole("button", { name: "Add 3 items to bag" }).click();
  await expect(art.getByRole("alert")).toContainText("nothing was added. The new total is ₩480,000");
  expect(await bag(page)).toEqual([]);
  await art.getByRole("button", { name: "Add 3 items to bag" }).click();
  await expect(art.getByText("Added 3 items to your bag.")).toBeVisible();
  expect(await bag(page)).toHaveLength(3);
});

test("다른 탭에서 이어 물어 답이 바뀌었으면 옛 코디를 잠그고, 실패하면 바꾸기 전으로 돌린다", async ({ page }) => {
  const { art } = await ask(page, { reply: (_: Sent, n: number) => (n === 1 ? { status: 500, body: {} } : { status: 409, body: { code: "AI_STATE_CHANGED" } }) });
  await art.getByRole("checkbox", { name: /Shoes/ }).click();
  await expect(art.getByRole("alert")).toContainText("Nothing was changed");
  await expect(art.getByRole("checkbox", { name: /Shoes/ })).toBeChecked();
  await art.getByRole("checkbox", { name: /Shoes/ }).click();
  await expect(art.getByRole("alert")).toContainText("Your outfit has changed");
  await expect(art.getByRole("checkbox", { name: /Shoes/ })).toBeDisabled();
});

test("맞는 코디가 없으면 단추로 묻고, 누른 단추의 번호만 보낸다. 상품에서 오면 그 품번이 함께 간다", async ({ page }) => {
  const { d, art, log } = await ask(page, {}).then((x) => x);
  await art.getByRole("button", { name: "Swap Piece 1" }).scrollIntoViewIfNeeded();
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R2", conversationNo: "C1", ...ok({ text: "Nothing fits.", fake: true, choices: { question: "The lowest total is ₩630,000.", options: [{ optionNo: 1, op: "SET", kind: "MAX_PRICE", value: "630000", label: "Up to ₩630,000", count: null }] } }) }));
  await d.getByRole("button", { name: "Try another outfit" }).click();
  await d.getByRole("button", { name: "Up to ₩630,000" }).click();
  await expect.poll(() => log.starts.length).toBe(3);
  expect(log.starts[1].body).toMatchObject({ question: "Show me a different outfit", conversationNo: "C1" });
  expect(log.starts[2].body).toMatchObject({ choice: { runNo: "R2", optionNo: 1 } });
  expect(log.starts[2].body.question).toBeUndefined();
});

// STB-161. 화면은 고객의 글을 해석하지 않고 서버가 준 이름만 적는다. 상품 찾기와 같은 문장이다
test("적용하지 못한 말을 코디 위에 보인다. 코디가 없는 답에도 보이고, 서버가 주지 않으면 아무것도 덧붙이지 않는다", async ({ page }) => {
  const { d, art } = await ask(page, { extra: { notApplied: ["Price per item", "On sale", 7, ""] } });
  await expect(art.getByRole("note")).toHaveText("We couldn't filter by: Price per item, On sale. Please check these yourself.");
  await shot(page, "stylist_5_not_applied");
  expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => x.id)).toEqual([]);
  expect(await page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return b.scrollWidth - b.clientWidth; })).toBeLessThanOrEqual(0);
  const none = { question: "Is this for men or women?", options: [{ optionNo: 1, op: "SET", kind: "GENDER", value: "MALE", label: "Men", count: null }] };
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R2", conversationNo: "C1", ...ok({ text: "Who is it for?", fake: true, choices: none, notApplied: ["Fit"] }) }));
  await d.getByRole("button", { name: "Try another outfit" }).click();
  await expect(art.last().getByRole("note")).toHaveText("We couldn't filter by: Fit. Please check these yourself.");
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R3", conversationNo: "C1", ...ok({ text: "Here you go.", fake: true, choices: none }) }));
  await art.last().getByRole("button", { name: "Men" }).click();
  await expect(art).toHaveCount(3);
  await expect(art.last().getByText("Here you go.")).toBeVisible();
  await expect(art.last().getByRole("note")).toHaveCount(0);
});

test("서버 목록에 없으면 탭이 없고, 예산이 잘못되면 보내지 않는다. 접근성과 가로 넘침", async ({ page }) => {
  const { d, log } = await open(page);
  await d.getByLabel(/Total budget/).fill("cheap");
  await d.getByRole("button", { name: "Suggest an outfit" }).click();
  await expect(d.getByText("Enter an amount above 0, numbers only.")).toBeVisible();
  expect(log.starts).toHaveLength(0);
  await d.getByLabel(/Total budget/).fill("");
  await d.getByRole("button", { name: "Suggest an outfit" }).click();
  await expect(d.getByRole("heading", { name: "Your outfit" })).toBeVisible();
  await d.getByRole("button", { name: "Swap Piece 1" }).click();
  await expect(d.getByRole("button", { name: /Piece 4/ })).toBeVisible();
  expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => x.id)).toEqual([]);
  expect(await page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return b.scrollWidth - b.clientWidth; })).toBeLessThanOrEqual(0);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }]));
  await page.reload();
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  await expect(page.getByRole("tab", { name: "Find my size" })).toBeVisible();
  await expect(page.getByRole("tab", { name: "Style me" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Search with a photo" })).toHaveCount(0);
});
