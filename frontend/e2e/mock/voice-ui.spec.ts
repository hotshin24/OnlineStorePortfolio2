import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok, running } from "./lib";

// 음성 쇼핑 화면 (#9). 음성 인식, AI, 주문 API가 모두 가짜다: 화면의 규칙만 본다. 실제 마이크와 실제 모델은 보지 않았다
const card = { styleId: 1, styleNo: "MOCK001", styleNm: "Mock Wool Coat", salePriceAmt: 199000, soldOut: false, colors: [{ colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 199000, sizes: [{ skuId: 11, sizeCd: "M", salePriceAmt: 199000, soldOut: false, purchasable: true }] }] };
const sku = { skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true, perOrderLimitQty: 2 };
const add = { type: "ADD_TO_BAG", skuId: 11, qty: 1 };

type Win = Window & { say: (t: string, final?: boolean) => void; micOn: () => number; speechStart: () => void; spoken: string[] };
/** 가짜 음성 인식기와 읽어 주기. mode: 안에서 처리할 수 있는 브라우저 / 그런 기능이 없는 브라우저 */
async function voice(page: Page, mode: "ready" | "none" = "ready") {
  await page.addInitScript((mode) => {
    const w = window as unknown as Win & Record<string, unknown>;
    let live: { onresult?: (e: unknown) => void; onend?: () => void; onspeechstart?: () => void } | null = null;
    class Rec { static available = async () => "available"; static install = async () => true; start() { live = this as never; } abort() { live = null; } }
    Object.defineProperty(Rec.prototype, "processLocally", { value: false, writable: true });
    for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(w, k, { configurable: true, value: mode === "ready" ? Rec : undefined });
    w.micOn = () => (live ? 1 : 0);
    w.speechStart = () => live?.onspeechstart?.();
    w.say = (t, final = true) => { const l = live; l?.onresult?.({ results: [Object.assign([{ transcript: t }], { isFinal: final })] }); if (final) { live = null; l?.onend?.(); } };
    w.spoken = [];
    Object.defineProperty(w, "SpeechSynthesisUtterance", { configurable: true, value: class { constructor(public text: string) {} } });
    Object.defineProperty(w, "speechSynthesis", { configurable: true, value: { getVoices: () => [{ lang: "ko-KR", localService: true }], cancel() {}, speak: (u: { text: string; onend?: () => void }) => { w.spoken.push(u.text); setTimeout(() => u.onend?.(), 50); } } });
  }, mode);
}
const dock = (page: Page) => page.getByRole("region", { name: "Voice shopping" });
const micOn = (page: Page) => page.evaluate(() => (window as unknown as Win).micOn());
const bagQty = (page: Page) => page.evaluate(() => (JSON.parse(localStorage.getItem("monowave.bag") ?? "[]") as { qty: number }[]).reduce((n, l) => n + l.qty, 0));
async function say(page: Page, text: string) {
  await dock(page).getByRole("button", { name: "Start listening" }).click();
  await page.evaluate((t) => (window as unknown as Win).say(t), text);
}
async function open(page: Page, start = "Start shopping by voice") {
  await page.route("**/api/products/skus?*", (r) => json(r, [sku]));
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  await page.getByRole("tab", { name: "Shop by voice" }).click();
  await page.getByRole("button", { name: start }).click();
  await expect(dock(page)).toBeVisible();
}
/** 주문·결제로 나가는 요청을 센다 */
async function orders(page: Page) {
  const n = { orders: 0, payments: 0 };
  await page.route("**/api/members/orders", (r) => (n.orders++, json(r, { orderNo: "O1" }, 201)));
  await page.route("**/api/members/orders/O1/payments", (r) => (n.payments++, json(r, { paymentNo: "P1", requestAmt: 202000, paymentStatusCd: "READY" }, 201)));
  return n;
}

test("말로 찾고, 고르고, 단추로 담고, 체크아웃에서 손으로 확인해야 주문이 만들어진다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  const steps = [ok({ text: "검은색 코트를 찾았습니다.", products: [card], actions: [{ type: "HIGHLIGHT", styleNo: "MOCK001" }] })];
  const log = await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  expect(await micOn(page)).toBe(0);                       // 막대를 연 것만으로 켜지지 않음
  await dock(page).getByRole("button", { name: "Start listening" }).click();
  expect(await micOn(page)).toBe(1);
  await page.evaluate(() => (window as unknown as Win).say("검은", false));
  await expect(dock(page).getByRole("status").filter({ hasText: "검은" })).toBeVisible();
  await page.evaluate(() => (window as unknown as Win).say("검은색 코트 보여 줘"));
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("No. 1");
  expect(log.starts[0].body).toMatchObject({ agentCd: "VOICE_SHOPPING", question: "검은색 코트 보여 줘", context: { screenCd: "VOICE_LIST" } });
  await expect(page.locator("article[data-ai-focus]").first()).toBeVisible();
  await expect.poll(() => page.evaluate(() => (window as unknown as Win).spoken)).toEqual(["검은색 코트를 찾았습니다."]);

  steps[0] = ok({ text: "M 사이즈를 골랐습니다.", actions: [{ type: "SELECT_SIZE", styleNo: "MOCK001", skuId: 11 }] });
  await say(page, "첫 번째 거 엠 사이즈로");
  await expect(page).toHaveURL(/\/products\/MOCK001/);
  await expect(page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "M", exact: true })).toHaveAttribute("aria-pressed", "true");
  expect(await bagQty(page)).toBe(0);                      // 고르기만 하고 담지 않음
  await expect.poll(async () => {                          // 고른 사이즈가 막대에 가리지 않음
    const [m, bar] = [await page.locator("main [data-ai-focus]").boundingBox(), await dock(page).boundingBox()];
    return !!m && !!bar && m.y >= 0 && m.y + m.height <= bar.y;
  }).toBe(true);
  if (process.env.SHOT) await page.screenshot({ path: `${process.env.SHOT}/voice-${test.info().project.name}.png` });

  // 보고 있는 상품의 골라 둔 사이즈: 바로 담고 되돌리기 (AI-100 A)
  steps[0] = ok({ text: "장바구니에 담았습니다.", actions: [add] });
  await say(page, "이거 담아 줘");
  const offer = dock(page).getByRole("group", { name: "Add to bag?" });
  await expect(dock(page).getByText(/Added Mock Wool Coat, Black, M × 1/)).toBeVisible();
  expect(await bagQty(page)).toBe(1);
  await dock(page).getByRole("button", { name: "Undo" }).click();
  expect(await bagQty(page)).toBe(0);
  // 고객이 상품 쪽에서 직접 다른 것을 눌러 강조가 지워졌으면 확실하지 않으므로 단추로
  await page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "Black", exact: true }).click();
  await say(page, "다시 담아 줘");
  await expect(offer).toContainText("₩199,000");
  expect(await bagQty(page)).toBe(0);
  await offer.getByRole("button", { name: "Add to bag" }).click();
  await expect.poll(() => bagQty(page)).toBe(1);

  const quote = { paymentAmt: 202000, productTotalAmt: 199000, gradeDiscountAmt: 0, deliveryFeeAmt: 3000, appliedTermsVer: "2026-12-01", lines: [{ skuId: 11, qty: 1, productAmt: 199000 }] };
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/orders/quote", (r) => json(r, quote));
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  steps[0] = ok({ text: "주문 화면으로 옮깁니다.", actions: [{ type: "OPEN_CHECKOUT" }] });
  await say(page, "주문할래");
  await expect(page).toHaveURL(/\/checkout$/);
  await expect(dock(page)).toContainText("The microphone is off here");
  await expect(dock(page).getByRole("button", { name: /listening/ })).toHaveCount(0);
  await expect(dock(page).getByRole("textbox")).toHaveCount(0);
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByRole("button", { name: /^Pay now/ }).waitFor();
  for (const c of await page.getByRole("checkbox").all()) await c.check();
  await page.getByRole("button", { name: /^Pay now/ }).click();
  const d = page.getByRole("dialog", { name: "Review your order" });
  for (const t of ["Mock Wool Coat", "Size M", "11", "₩199,000", "₩3,000", "₩202,000", "010-****-5678"]) await expect(d).toContainText(t);
  await expect(d).not.toContainText("01012345678");
  await d.getByRole("button", { name: "Read the summary aloud" }).click();
  const said = (await page.evaluate(() => (window as unknown as Win).spoken)).at(-1)!;
  expect(said).toContain("202,000원");
  expect(said).not.toMatch(/Seoul|5678/);                  // 주소와 전화번호는 읽지 않음
  expect(n).toEqual({ orders: 0, payments: 0 });
  await d.getByRole("button", { name: "Confirm and go to payment" }).dblclick({ noWaitAfter: true });
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  expect(n).toEqual({ orders: 1, payments: 1 });
});

test("무단 주문 막기: 주문·결제 동작, 같은 말 두 번, 취소 뒤 도착한 답, 새로고침한 답", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  const steps: Record<string, unknown>[] = [ok({ text: "주문했습니다.", actions: [{ type: "PLACE_ORDER" }, { type: "PAY" }] })];
  const log = await fakeAi(page, "members", steps as never);
  await page.goto(CUSTOMER);
  await open(page);
  const answers = dock(page).getByRole("article", { name: "AI answer" });
  await say(page, "네, 주문해");
  await expect(answers).toContainText("주문했습니다.");
  await say(page, "네, 주문해");
  await expect.poll(() => log.starts.length).toBe(2);
  await expect.poll(() => log.gets).toBeGreaterThan(0);
  await expect(answers).toContainText("주문했습니다.");
  await expect(page).toHaveURL(`${CUSTOMER}/`);

  // 도는 중에 "그만": 취소를 보내고, 늦게 온 답의 담기는 하지 않는다
  steps[0] = running;
  await say(page, "코트 담아 줘");
  await expect(dock(page).getByText("Checking products…")).toBeVisible();
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R3", conversationNo: "C1", ...ok({ text: "늦은 답", actions: [add] }) }));
  await say(page, "그만");
  await expect(dock(page).getByText("Stopped.")).toBeVisible();
  await expect(answers).toContainText("늦은 답");
  await page.waitForTimeout(300);
  await expect(dock(page).getByRole("group", { name: "Add to bag?" })).toHaveCount(0);
  expect(log.starts.length).toBe(3);                       // "그만"은 AI에 보내지 않음

  // 새로고침하고 다시 연 답은 글만 보인다
  await page.reload();
  await open(page);
  await expect(answers).toContainText("늦은 답");
  await page.waitForTimeout(300);
  await expect(dock(page).getByRole("group", { name: "Add to bag?" })).toHaveCount(0);

  // 긴 숫자는 보내지 않고 지운다
  await say(page, "카드 번호 4111 1111 1111 1111");
  await expect(dock(page).getByRole("alert")).toContainText("We didn't send that");
  await expect(dock(page).getByRole("textbox", { name: "Your request" })).toHaveValue("");
  expect(log.starts.length).toBe(3);
  expect(await page.evaluate(() => JSON.stringify(sessionStorage) + JSON.stringify(localStorage))).not.toContain("4111");
  expect([n.orders, n.payments, await bagQty(page)]).toEqual([0, 0, 0]);
});

test("담기 직전에 다시 확인: 누르기 전에 품절되면 담지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  await fakeAi(page, "members", [ok({ text: "담을까요?", actions: [add] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "담아 줘");
  const offer = dock(page).getByRole("group", { name: "Add to bag?" });
  await expect(offer).toBeVisible();
  await page.route("**/api/products/skus?*", (r) => json(r, [{ ...sku, purchasable: false }]));
  await offer.getByRole("button", { name: "Add to bag" }).click();
  await expect(dock(page).getByRole("alert")).toContainText("That size isn't available.");
  expect(await bagQty(page)).toBe(0);
});

test("음성을 못 쓰는 브라우저: 까닭을 알리고 글로 같은 일을 한다. 접근성 위반 0", async ({ page }) => {
  await memberSession(page);
  await voice(page, "none");
  await fakeAi(page, "members", [ok({ text: "찾았습니다.", products: [card] })]);
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  await page.getByRole("tab", { name: "Shop by voice" }).click();
  await expect(page.getByText("Voice isn't available in this browser.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Start shopping by voice" })).toHaveCount(0);
  await page.getByRole("button", { name: "Type instead" }).click();
  await expect(dock(page).getByRole("heading", { name: "Voice shopping" })).toBeFocused();
  await expect(dock(page).getByRole("button", { name: /listening/ })).toHaveCount(0);
  await dock(page).getByRole("textbox", { name: "Your request" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(dock(page).getByRole("article", { name: "AI answer" })).toContainText("찾았습니다.");
  const axe = await new AxeBuilder({ page }).include("[data-voice-dock]").analyze();
  expect(axe.violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  await dock(page).getByRole("button", { name: "End", exact: true }).click();
  await expect(dock(page)).toHaveCount(0);
});

test("인식기가 아무 답도 주지 않으면 15초 뒤 마이크를 끄고 까닭을 알리며, 글로 이어 할 수 있다", async ({ page }) => {
  await page.clock.install();
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [ok({ text: "찾았습니다." })]);
  await page.goto(CUSTOMER);
  await open(page);
  await dock(page).getByRole("button", { name: "Start listening" }).click();
  expect(await micOn(page)).toBe(1);
  await page.clock.runFor(14_000);
  expect(await micOn(page)).toBe(1);
  await page.clock.runFor(1_500);
  expect(await micOn(page)).toBe(0);
  await expect(dock(page).getByRole("alert")).toContainText("We didn't hear anything.");
  expect(log.starts).toHaveLength(0);                      // 들은 말이 없으면 AI를 부르지 않음
  await dock(page).getByRole("textbox", { name: "Your request" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(dock(page).getByText("We didn't hear anything.")).toHaveCount(0);
  await expect.poll(() => log.starts.length).toBe(1);
});

test("소리가 들어오지 않으면 지금 마이크 이름과 고치는 법을, 알아듣지 못했으면 다른 말을 보이고, 글로 이어 할 수 있다", async ({ page }) => {
  await page.clock.install();
  await memberSession(page);
  await voice(page);
  await page.addInitScript(() => Object.defineProperty(navigator, "mediaDevices", { configurable: true, value: { enumerateDevices: async () => [{ kind: "audioinput", deviceId: "default", label: "Default - Studio Display Microphone" }] } }));
  const log = await fakeAi(page, "members", [ok({ text: "찾았습니다." })]);
  await page.goto(CUSTOMER);
  await open(page);
  const alert = dock(page).getByRole("alert"), start = dock(page).getByRole("button", { name: "Start listening" });
  await start.click();
  await page.clock.runFor(15_500);
  await expect(alert).toContainText("We didn't hear anything.");
  await expect(alert).toContainText("Your microphone is set to “Studio Display Microphone”.");
  await start.click();
  await expect(alert).toHaveCount(0);
  await page.evaluate(() => (window as unknown as Win).speechStart());
  await page.clock.runFor(15_500);
  await expect(alert).toContainText("couldn't make out the words");
  await expect(alert).not.toContainText("Studio Display");
  expect(log.starts).toHaveLength(0);
  await dock(page).getByRole("textbox", { name: "Your request" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(alert).toHaveCount(0);
  await expect.poll(() => log.starts.length).toBe(1);
});
