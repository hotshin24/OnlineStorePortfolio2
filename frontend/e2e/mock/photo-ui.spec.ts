import { join } from "node:path";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

// 사진 검색 화면 (사용자 승인 2026-12-25 12:13). 사진은 그려 만든 그림이고, 실제 업체로는 아무것도 보내지 않는다
const PHOTO = join(__dirname, "photo-gps.jpg");   // 바로 세우면 200×400, 위치 정보가 든 그림
const shot = (page: Page, name: string) => (process.env.SHOTS ? page.screenshot({ path: `${process.env.SHOTS}/${name}_${page.viewportSize()!.width}.png` }) : undefined);
const card = { styleId: 1, styleNo: "MOCKKN001", styleNm: "Navy Knit", salePriceAmt: 200000, soldOut: false, colorCd: "NV", why: "A navy knit.",
  colors: [{ styleColorId: 1, colorCd: "NV", colorDisplayNm: "Navy", salePriceAmt: 200000, sizes: [{ skuId: 11, sizeCd: "M", salePriceAmt: 200000, purchasable: true, soldOut: false }] }] };
const search = { conditions: [{ kind: "COLOR", value: "NAVY", must: true, label: "Navy" }], relaxed: [], sort: "MATCH", totalCount: 5, remainingCount: 4, exact: true, stateToken: "T0" };
// 출처는 서버가 줄 때만 보인다 (사진조건-1 A). 모르는 값은 적지 않는다
const from = (source: string | undefined) => [{ kind: "CATEGORY", value: "TOP/KNIT", must: true, label: "Knit", source: "PHOTO" }, { kind: "COLOR", value: "BEIGE", must: true, label: "Beige", source: "MESSAGE" }, { kind: "PRICE_BELOW", value: "600000", must: true, label: "Under ₩600,000", source }];
const found = ok({ text: "Here are similar items.", fake: true, products: [card], search, imageFeatures: { type: "KNIT", color: "NAVY", fit: "REGULAR", pattern: "SOLID" } });

async function open(page: Page, steps = [found], onStart?: Parameters<typeof fakeAi>[3]) {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }, { agentCd: "IMAGE_PRODUCT_FINDER" }, { agentCd: "STYLIST" }]));
  const log = await fakeAi(page, "members", steps, onStart);
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await expect(d.getByRole("button", { name: "Search with a photo" })).toBeVisible();
  return { d, log };
}
async function pick(page: Page, name = "Search with a photo", file: string | { name: string; mimeType: string; buffer: Buffer } = PHOTO) {
  const chooser = page.waitForEvent("filechooser");
  await page.getByRole("button", { name }).click();
  await (await chooser).setFiles(file);
}
/** 고객이 직접 고르기: 상자를 조금 줄인다 */
const crop = (page: Page) => page.getByRole("button", { name: "Resize area" }).press("ArrowUp");
const stored = (page: Page) => page.evaluate(() => JSON.stringify({ ...sessionStorage, ...localStorage }) + location.href);

test("고른 부분만, 이번에 동의했을 때만 보낸다. 고른 부분을 바꾸면 동의를 다시 받는다", async ({ page }) => {
  const { d, log } = await open(page);
  await pick(page);
  await expect(d.getByRole("heading", { name: "Choose one item to search" })).toBeFocused();
  // 고객이 고르기 전에는 보낼 그림이 없고 보낼 수도 없다 (AI-253 A)
  await expect(d.getByText("Move or resize the box to cover just one item.")).toBeVisible();
  await d.getByRole("button", { name: "Move area" }).click();   // 누르기만 한 것은 고른 것이 아니다
  await page.waitForTimeout(500);
  await expect(d.getByRole("img", { name: "This is what will be sent" })).toHaveCount(0);
  await expect(d.getByRole("button", { name: "Send and find" })).toBeDisabled();
  await expect(d.getByText("Selected area: 160 by 320")).toBeVisible();
  await crop(page);
  await expect(d.getByRole("img", { name: "This is what will be sent" })).toBeVisible();
  await expect(d.getByText("MONOWAVE doesn't store your photo.", { exact: false })).toContainText("not our AI provider");
  const agree = d.getByRole("checkbox", { name: /I agree to send/ });
  await expect(agree).not.toBeChecked();
  await d.getByRole("button", { name: "Send and find" }).click();
  await expect(d.getByRole("alert")).toContainText("Please check the box");
  await expect(agree).toBeFocused();
  expect(log.starts).toHaveLength(0);
  await agree.check();
  await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");
  await expect(agree).not.toBeChecked();
  await expect(d.getByText("Selected area: 160 by 320")).toHaveCount(0);
  await expect(d.getByRole("img", { name: "This is what will be sent" })).toBeVisible();
  await shot(page, "photo_1_crop");
  expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => x.id)).toEqual([]);
  await agree.check();
  await d.getByLabel(/Add a detail/).fill("under ₩1,000,000");
  await d.getByRole("button", { name: "Send and find" }).click();
  const art = d.getByRole("article", { name: "AI answer" });
  await expect(art.getByRole("link", { name: "Navy Knit" })).toBeVisible();
  const body = log.starts[0].body as { image: string };
  expect(body).toMatchObject({ agentCd: "IMAGE_PRODUCT_FINDER", imageSendConfirmed: true, question: "Find items like this. under ₩1,000,000" });
  const raw = Buffer.from(body.image, "base64");
  expect(raw.subarray(0, 2).toString("hex")).toBe("ffd8");
  expect(raw.toString("latin1")).not.toContain("GPS-37.5665");
  await expect(art.getByRole("img", { name: "Your photo, selected area" })).toBeVisible();
  await expect(art.getByText("They may not be the item in your photo.")).toBeVisible();
  await expect(art.locator("dl").first()).toContainText("Knit");
  await expect(art.locator("dl").first()).toContainText("Regular (not used to search)");
  // 고객의 글, 사진에서 읽은 것, 찾은 조건을 함께 보이고 다르면 알린다 (STB-159)
  await expect(art.getByText("You asked: “Find items like this. under ₩1,000,000”")).toBeVisible();
  await expect(art.getByText("Seen in your photo: Knit · Navy")).toBeVisible();
  await expect(art.getByRole("note").filter({ hasText: "not in the filters" })).toContainText("Knit");
  await shot(page, "photo_2_answer");
  expect(await stored(page)).not.toContain(body.image.slice(0, 40));
  expect(await page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return b.scrollWidth - b.clientWidth; })).toBeLessThanOrEqual(0);
});

// 960×540은 1920×1080을 200%로 확대한 것과 같은 너비다
for (const [w, h] of [[1366, 768], [1920, 1080], [960, 540]] as const)
  test(`사진 검색은 ${w}×${h}에서 넘치지 않고, 상자와 동의와 보내기를 키보드로 한다`, async ({ page }, info) => {
    test.skip(info.project.name !== "chromium-pc", "너비를 직접 정한다");
    await page.setViewportSize({ width: w, height: h });
    const { d } = await open(page);
    const wide = () => page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return Math.max(b.scrollWidth - b.clientWidth, document.documentElement.scrollWidth - innerWidth); });
    await pick(page);
    await d.getByRole("button", { name: "Resize area" }).focus();
    await page.keyboard.press("ArrowUp");
    await expect(d.getByRole("img", { name: "This is what will be sent" })).toBeVisible();
    const tabTo = async (name: string) => {
      for (let i = 0; i < 40; i++) {
        if (await page.evaluate((n) => { const e = document.activeElement as HTMLInputElement | null; return `${e?.textContent ?? ""}${[...(e?.labels ?? [])].map((x) => x.textContent).join("")}`.includes(n); }, name)) return;
        await page.keyboard.press("Tab");
      }
      throw new Error(`Tab으로 닿지 않음: ${name}`);
    };
    await tabTo("Add a detail");
    await page.keyboard.type("under ₩1,000,000");
    await tabTo("I agree to send");
    await page.keyboard.press("Space");
    expect(await wide()).toBeLessThanOrEqual(0);
    await shot(page, `photo_size_${w}_before`);
    await tabTo("Send and find");
    await page.keyboard.press("Enter");
    await expect(d.getByRole("article", { name: "AI answer" }).getByRole("link", { name: "Navy Knit" })).toBeVisible();
    expect(await wide()).toBeLessThanOrEqual(0);
    await shot(page, `photo_size_${w}_answer`);
  });

test("더 보기는 사진 도우미의 것으로 부르고, 이어 묻는 말에는 사진을 다시 보내지 않는다. 새로고침하면 사진이 없다", async ({ page }) => {
  const { d, log } = await open(page);
  const sent: unknown[] = [];
  await page.route("**/api/members/ai/product-search", (r) => (sent.push(r.request().postDataJSON()), json(r, { products: [], search: { ...search, remainingCount: 0 }, choices: null })));
  await pick(page);
  await crop(page);
  await d.getByRole("checkbox", { name: /I agree/ }).check();
  await d.getByRole("button", { name: "Send and find" }).click();
  await d.getByRole("button", { name: "Show 4 more" }).click();
  await expect.poll(() => sent).toEqual([{ stateToken: "T0", action: "MORE", agentCd: "IMAGE_PRODUCT_FINDER" }]);
  await d.getByLabel("Your question").fill("Cheaper?");
  await d.getByRole("button", { name: "Send", exact: true }).click();
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toMatchObject({ question: "Cheaper?", conversationNo: "C1" });
  expect(log.starts[1].body).not.toHaveProperty("image");
  expect(log.starts[1].body).not.toHaveProperty("photo");
  await page.reload();
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  await d.getByRole("button", { name: "See your last photo search" }).click();
  await expect(d.getByText("Photo not kept.")).toBeVisible();
  await d.getByRole("button", { name: "Style this item with Navy Knit" }).first().click();
  await expect(d.getByText("Starting with Navy Knit.")).toBeVisible();
});

test("실패한 사진 질문은 저절로 다시 보내지 않는다. 연결이 끊긴 접수는 같은 키로 이어 간다", async ({ page }) => {
  const { d, log } = await open(page, [{ status: "FAILED", failure: { code: "TIMEOUT" } }], async (n, r) => n === 1 && (await r.abort(), true));
  await pick(page);
  await crop(page);
  await d.getByRole("checkbox", { name: /I agree/ }).check();
  await d.getByRole("button", { name: "Send and find" }).click();
  await d.getByRole("button", { name: "Try again" }).click();
  await expect(d.getByText("That took too long.", { exact: false })).toBeVisible();
  expect(log.starts).toHaveLength(2);
  expect(log.starts[1]).toEqual(log.starts[0]);
  await expect(d.getByRole("button", { name: /Try again|Ask again/ })).toHaveCount(0);
  await pick(page, "Choose another photo");
  await expect(d.getByRole("checkbox", { name: /I agree/ })).not.toBeChecked();
  await d.getByRole("button", { name: "Cancel" }).click();
  expect(log.starts).toHaveLength(2);
});

test("읽을 수 없는 파일은 보내지 않는다", async ({ page }) => {
  const { d, log } = await open(page);
  await pick(page, "Search with a photo", { name: "a.gif", mimeType: "image/gif", buffer: Buffer.from("GIF89a") });
  await expect(d.getByRole("alert")).toContainText("JPEG, PNG or WebP");
  await pick(page, "Search with a photo", { name: "x.png", mimeType: "image/png", buffer: Buffer.from("<script>") });
  await expect(d.getByRole("alert")).toContainText("We couldn't read that photo");
  await expect(d.getByRole("button", { name: "Send and find" })).toBeDisabled();
  await d.getByRole("button", { name: "Cancel" }).click();
  await expect(d.getByRole("button", { name: "Search with a photo" })).toBeFocused();
  expect(log.starts).toHaveLength(0);
});

test("사진 전체를 고르면 보낼 수 없고, 다시 줄이면 보낼 수 있다", async ({ page }) => {
  const { d, log } = await open(page);
  await pick(page);
  for (const [name, keys] of [["Move area", ["ArrowLeft", "ArrowUp"]], ["Resize area", ["ArrowRight", "ArrowDown"]]] as const)
    for (const k of keys) for (let i = 0; i < 12; i++) await d.getByRole("button", { name }).press(k);
  await expect(d.getByText("Selected area: 200 by 400")).toBeVisible();
  await expect(d.getByText("Please select just the item, not the whole photo.")).toBeVisible();
  await expect(d.getByRole("button", { name: "Send and find" })).toBeDisabled();
  await expect(d.getByRole("img", { name: "This is what will be sent" })).toHaveCount(0);
  for (let i = 0; i < 12; i++) await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");
  await d.getByRole("checkbox", { name: /I agree/ }).check();
  await d.getByRole("button", { name: "Send and find" }).click();
  await expect.poll(() => log.starts.length).toBe(1);
});

for (const [source, price] of [["MESSAGE", "Price: Under ₩600,000 (from your message)"], ["CHOICE", "Price: Under ₩600,000 (your choice)"], ["SUGGESTED", "Price: Under ₩600,000 (suggested)"], [undefined, "Price: Under ₩600,000"], ["MODEL", "Price: Under ₩600,000"]] as const)
  test(`적용한 조건마다 값과 서버가 준 출처를 보인다: ${source ?? "없음"}`, async ({ page }) => {
    const { d } = await open(page, [ok({ ...(found.answer as object), search: { ...search, conditions: from(source), removed: source === "MESSAGE" ? [{ kind: "MAX_PRICE", value: "900000", must: true, label: "Up to ₩900,000", source: "CHOICE" }] : [], totalCount: 3, withoutPriceCount: source === "MESSAGE" ? 6 : undefined, notApplied: source === "MESSAGE" ? ["Fit", "Not Black"] : [] } })]);
    await pick(page);
    await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");
    await d.getByRole("checkbox").check();
    await d.getByRole("button", { name: "Send and find" }).click();
    const l = d.getByRole("list", { name: "What we looked for" }).getByRole("listitem");
    await expect(l.nth(0)).toContainText("Type: Knit (from your photo)");
    await expect(l.nth(1)).toContainText("Color: Beige (from your message)");
    await expect(l.nth(2).locator("span").first()).toHaveText(price);
    const narrowed = d.getByText("with your price filter");
    if (source === "MESSAGE") await expect(narrowed.locator("..")).toContainText(/6.*3/);
    else await expect(narrowed, "서버가 주지 않으면 줄어든 수를 보이지 않는다").toHaveCount(0);
    const removed = d.getByText(/^Removed:/);
    if (source === "MESSAGE") await expect(removed).toHaveText("Removed: Up to ₩900,000 (from your message)");
    else await expect(removed).toHaveCount(0);
    const missed = d.getByText(/We couldn't filter by/);
    if (source === "MESSAGE") await expect(missed).toContainText("We couldn't filter by: Fit, Not Black.");
    else await expect(missed).toHaveCount(0);
    await expect(d.getByRole("note").filter({ hasText: "not in the filters" }), "글로 말한 색이 사진과 다른 것은 알리지 않는다").toHaveCount(0);
  });
