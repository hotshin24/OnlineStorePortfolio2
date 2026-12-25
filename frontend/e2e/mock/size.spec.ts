import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

// Find my size (사용자 승인 2026-12-25 13:03, 치수-한계 B). 응답 모양은 7번의 SizeCheckService.Result와 fit-notes. 치수는 모두 지어낸 값이다
const shot = (page: Page, name: string) => (process.env.SHOTS ? page.screenshot({ path: `${process.env.SHOTS}/${name}_${page.viewportSize()!.width}.png` }) : undefined);
const MARK = "57.3";   // 눈에 띄는 치수: 견주는 요청 말고는 어디에도 나오면 안 된다
const MEASURES = JSON.stringify({ S: { CHEST_WIDTH: 53, TOTAL_LENGTH: 68 }, M: { CHEST_WIDTH: 57, TOTAL_LENGTH: 70 } });
const row = (size: string, garmentCm: number, d: number, inStock = true, body = false) => ({ size, piece: null, garmentCm, roomCm: body ? d : null, differenceCm: body ? null : d, compared: d > 0 ? "LARGER" : "SMALLER", inStock });
const result = (o = {}) => ({ styleNo: "MOCK001", part: "CHEST_WIDTH", partNm: "Chest", measuredOn: "GARMENT", ask: null, rows: [row("M", 57, -0.3), row("S", 53, -4.3, false)], ...o });

type Check = { body: Record<string, unknown>; url: string };
async function open(page: Page, opt: { signedIn?: boolean; agents?: string[]; measures?: string | null; reply?: (b: Record<string, unknown>, n: number) => { status?: number; body: unknown } } = {}) {
  const others: string[] = [], checks: Check[] = [];
  page.on("request", (r) => { if (!r.url().includes("/size-check")) others.push(`${r.url()} ${r.postData() ?? ""} ${JSON.stringify(r.headers())}`); });
  await memberSession(page);
  if (opt.signedIn === false) await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.route("**/api/members/ai/agents", (r) => json(r, (opt.agents ?? ["SIZE_HELPER", "PRODUCT_FINDER"]).map((agentCd) => ({ agentCd }))));
  const log = await fakeAi(page, "members", [ok({ text: "It has a relaxed fit.", fake: true })]);
  const notes: { url: string; body: string | null; key: string }[] = [];
  await page.route("**/api/members/ai/products/*/fit-notes/*", (r) => {
    notes.push({ url: r.request().url(), body: r.request().postData(), key: r.request().headers()["idempotency-key"] });
    return json(r, { runNo: `N${notes.length}`, conversationNo: "C1", status: "ACCEPTED" }, 202);
  });
  await page.route("**/api/products/MOCK001", (r) => json(r, { styleNo: "MOCK001", styleNm: "Mock Wool Coat", colors: [], sizeMeasurementJson: opt.measures === undefined ? MEASURES : opt.measures }));
  await page.route("**/api/products/MOCK001/size-check", (r) => {
    checks.push({ body: r.request().postDataJSON(), url: r.request().url() });
    const x = opt.reply?.(checks.at(-1)!.body, checks.length) ?? { body: result() };
    return json(r, x.body, x.status);
  });
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await page.getByRole("button", { name: "Find my size" }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await expect(d.getByRole("heading", { name: "Compare measurements" })).toBeVisible();
  return { d, checks, notes, others, log };
}
type D = Awaited<ReturnType<typeof open>>["d"];
async function part(d: D, name: string) {
  await d.getByRole("combobox", { name: /Part/ }).click();
  await d.getByRole("option", { name, exact: true }).click();
}
async function fill(d: D, value = MARK) {
  await part(d, "Chest");
  await d.getByLabel("Measurement", { exact: true }).fill(value);
}
const left = (page: Page) => page.evaluate(() => JSON.stringify({ ...sessionStorage, ...localStorage }) + location.href + document.title);

test("견준 뒤 단추 넷을 눌러도 치수는 견주는 요청에만 있고, 설명을 부르는 요청에는 본문이 없다", async ({ page }) => {
  const logs: string[] = [];
  page.on("console", (m) => logs.push(m.text()));
  const { d, checks, notes, others } = await open(page);
  await fill(d);
  await d.getByRole("button", { name: "Compare", exact: true }).click();
  const box = d.getByRole("region", { name: "Size comparison" });
  await expect(box).toBeFocused();
  await expect(box.getByRole("row")).toHaveText(["SizeThis itemDifferenceStock", "M57 cm0.3 cm smallerIn stock", "S53 cm4.3 cm smallerSold out"]);
  await expect(box.getByText("not whether it will fit you", { exact: false })).toBeVisible();
  expect(checks.map((c) => c.body)).toEqual([{ measuredOn: "GARMENT", part: "CHEST_WIDTH", value: MARK, unit: "CM" }]);
  expect(checks[0].url).not.toContain("57");
  await shot(page, "size_1_compare");
  for (const q of ["How does it fit?", "What is the fabric like?", "How do I measure?", "What is the model wearing?"]) {
    await d.getByRole("button", { name: q }).click();
    await expect(d.getByText("It has a relaxed fit.")).toBeVisible();
    await expect(d.getByRole("button", { name: q })).toBeEnabled();
  }
  await d.getByRole("button", { name: "How does it fit?" }).scrollIntoViewIfNeeded();
  await shot(page, "size_2_notes");
  expect(notes.map((n) => n.url.split("/").pop())).toEqual(["FIT", "FABRIC", "HOW_TO_MEASURE", "MODEL"]);
  expect(notes.every((n) => !n.body && /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(n.key))).toBe(true);
  expect(others.filter((o) => o.includes(MARK))).toEqual([]);
  expect(await left(page)).not.toContain(MARK);
  expect(logs.join("\n")).not.toContain(MARK);
  await expect(d.getByText(/fits you|recommended|your size is/i)).toHaveCount(0);
});

test("옷과 몸을 바꿔 넣은 것 같으면 표 없이 되묻고, 고른 대로 확인했다고 보낸다", async ({ page }) => {
  const { d, checks } = await open(page, { reply: (b) => ({ body: b.confirmed ? result({ measuredOn: b.measuredOn, rows: b.measuredOn === "BODY" ? [row("S", 53, 6, true, true), row("M", 57, 14, true, true)] : result().rows }) : result({ ask: "LOOKS_LIKE_BODY", rows: [] }) }) });
  await fill(d, "100");
  await d.getByRole("button", { name: "Compare", exact: true }).click();
  await expect(d.getByText("That looks like a body measurement.")).toBeVisible();
  await expect(d.getByRole("table")).toHaveCount(0);
  await d.getByRole("button", { name: "Compare as my body" }).click();
  await expect(d.getByRole("table")).toContainText("6 cm of room");
  await expect(d.getByRole("radio", { name: "My body" })).toBeChecked();
  expect(checks.at(-1)!.body).toEqual({ measuredOn: "BODY", part: "CHEST_WIDTH", value: "100", unit: "CM", confirmed: true });
  // 몸으로는 길이를 견줄 수 없으므로 고를 것에도 없다
  await d.getByRole("combobox", { name: /Part/ }).click();
  await expect(d.getByRole("option")).toHaveText(["Chest"]);
});

test("넣은 것을 바꾸면 앞의 표가 사라지고, 탭을 바꾸거나 닫거나 쪽을 떠나면 치수가 없다", async ({ page }) => {
  const { d } = await open(page);
  const value = d.getByLabel("Measurement", { exact: true });
  await fill(d);
  await d.getByRole("button", { name: "Compare", exact: true }).click();
  await expect(d.getByRole("table")).toBeVisible();
  await d.getByRole("radio", { name: "inch" }).check();
  await expect(d.getByRole("table")).toHaveCount(0);
  await expect(value).toHaveValue(MARK);
  await d.getByRole("tab", { name: "Find products" }).click();
  await d.getByRole("tab", { name: "Find my size" }).click();
  await expect(value).toHaveCount(1);
  await expect(value).toHaveValue("");
  await fill(d);
  await d.getByRole("button", { name: "Close", exact: true }).click();
  await page.getByRole("button", { name: "Find my size" }).click();
  await expect(value).toHaveValue("");
  await fill(d);
  await page.evaluate(() => window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true })));
  await expect(value).toHaveValue("");
});

test("틀린 값은 보내지 않고, 너무 잦거나 끊겨도 오류 글에 치수를 적지 않으며 값은 그대로 둔다", async ({ page }) => {
  const { d, checks } = await open(page, { reply: (_, n) => (n === 1 ? { status: 429, body: {} } : { status: 500, body: { detail: MARK } }) });
  await part(d, "Chest");
  for (const bad of ["abc", "0", "301", "5.55"]) {
    await d.getByLabel("Measurement", { exact: true }).fill(bad);
    await d.getByRole("button", { name: "Compare", exact: true }).click();
    await expect(d.getByText("Enter a number from 1 to 300", { exact: false })).toBeVisible();
  }
  expect(checks).toHaveLength(0);
  await d.getByLabel("Measurement", { exact: true }).fill(MARK);
  await d.getByRole("button", { name: "Compare", exact: true }).click();
  await expect(d.getByRole("alert")).toHaveText("Please wait a moment and try again.");
  await d.getByRole("button", { name: "Compare", exact: true }).click();
  await expect(d.getByRole("alert")).toHaveText("We couldn't compare just now. Please try again.");
  await expect(d.getByLabel("Measurement", { exact: true })).toHaveValue(MARK);
});

test("로그인하지 않아도, AI가 꺼져 있어도 치수는 견준다. 실측이 없으면 칸을 그리지 않는다", async ({ page }) => {
  const { d } = await open(page, { signedIn: false });
  await fill(d);
  await d.getByRole("button", { name: "Compare", exact: true }).click();
  await expect(d.getByRole("table")).toBeVisible();
  await expect(d.getByText("Sign in to read AI notes.")).toBeVisible();
  await page.unrouteAll();
  const off = await open(page, { agents: [] });
  await expect(off.d.getByRole("button", { name: "Compare", exact: true })).toBeVisible();
  await expect(off.d.getByRole("heading", { name: "About this item" })).toHaveCount(0);
  await page.unrouteAll();
  const none = await open(page, { measures: null });
  await expect(none.d.getByText("We don't have measurements for this item.")).toBeVisible();
  await expect(none.d.getByRole("button", { name: "Compare", exact: true })).toHaveCount(0);
});

test("접근성과 가로 넘침", async ({ page }) => {
  const { d } = await open(page);
  await fill(d);
  await d.getByRole("button", { name: "Compare", exact: true }).click();
  await expect(d.getByRole("table")).toBeVisible();
  expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => x.id)).toEqual([]);
  expect(await page.evaluate(() => { const b = document.querySelector("dialog[open]")!; return b.scrollWidth - b.clientWidth; })).toBeLessThanOrEqual(0);
});

test("다른 도우미에서 치수로 보여 보내지 않은 글은 다시 보내기 없이 Find my size로 안내한다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }]));   // 목록이 비면 Ask가 없다
  const log = await fakeAi(page, "members", [], async (_, r) => (await json(r, { code: "AI_MEASUREMENT_NOT_SENT" }, 400), true));
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await d.getByLabel("Your question").fill("A coat for a 101 cm chest");
  await d.getByRole("button", { name: "Send", exact: true }).click();
  await expect(d.getByRole("alert")).toContainText("we didn't send it to AI");
  await expect(d.getByRole("button", { name: /Try again|Ask again/ })).toHaveCount(0);
  expect(log.starts).toHaveLength(1);
  await d.getByRole("button", { name: "Open Find my size" }).click();
  await expect(d.getByText("Open a product and choose Find my size.")).toBeVisible();
});

for (const [code, text, notice] of [["AI_MEASUREMENT_NOT_SENT", "A coat for a 101 cm chest", "body measurement"], ["AI_NAME_NOT_SENT", "I'm Hong Gildong, find me a coat", "leave names out"]])
  test(`보내지 않은 글은 브라우저에 남지 않고, 서랍을 다시 열어도 또 보내지 않는다: ${code}`, async ({ page }) => {
    await memberSession(page);
    await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }]));   // 목록이 비면 Ask가 없다
    const log = await fakeAi(page, "members", [], async (_, r) => (await json(r, { code }, 400), true));
    await page.goto(CUSTOMER);
    const ask = page.getByRole("button", { name: "Ask", exact: true }), d = page.getByRole("dialog", { name: "Shopping assistant" });
    await ask.click();
    await d.getByLabel("Your question").fill(text);
    await d.getByRole("button", { name: "Send", exact: true }).click();
    await expect(d.getByRole("alert")).toContainText(notice);
    expect(await left(page)).not.toContain(text);
    await d.getByRole("button", { name: "Close" }).click();
    await ask.click();
    await expect(d.getByLabel("Your question")).toBeVisible();
    await expect(d.getByText(text)).toHaveCount(0);
    await page.reload();
    await ask.click();
    await expect(d.getByLabel("Your question")).toBeVisible();
    await page.waitForTimeout(500);   // 또 보낸다면 여는 순간 나간다
    expect(log.starts).toHaveLength(1);
    expect(await left(page)).not.toContain(text);
  });
