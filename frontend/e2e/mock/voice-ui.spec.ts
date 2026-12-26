import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok, running } from "./lib";
import { openStudio } from "../lib/ui";

// 음성 쇼핑 화면 (#9). 음성 인식, AI, 주문 API가 모두 가짜다: 화면의 규칙만 본다. 실제 마이크와 실제 모델은 보지 않았다
const card = { styleId: 1, styleNo: "MOCK001", styleNm: "Mock Wool Coat", salePriceAmt: 199000, soldOut: false, colors: [{ colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 199000, sizes: [{ skuId: 11, sizeCd: "M", salePriceAmt: 199000, soldOut: false, purchasable: true }] }] };
const sku = { skuId: 11, styleNo: "MOCK001", styleNm: "Mock Wool Coat", colorCd: "BK", colorDisplayNm: "Black", sizeCd: "M", salePriceAmt: 199000, purchasable: true, perOrderLimitQty: 2 };
const add = { type: "ADD_TO_BAG", skuId: 11, qty: 1, needs: [] };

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
const dock = (page: Page) => page.getByRole("region", { name: "음성 쇼핑" });
const micOn = (page: Page) => page.evaluate(() => (window as unknown as Win).micOn());
const bagQty = (page: Page) => page.evaluate(() => (JSON.parse(localStorage.getItem("monowave.bag") ?? "[]") as { qty: number }[]).reduce((n, l) => n + l.qty, 0));
async function say(page: Page, text: string) {
  await dock(page).getByRole("button", { name: "말하기" }).click();
  await page.evaluate((t) => (window as unknown as Win).say(t), text);
}
async function open(page: Page, start = "Start shopping by voice") {
  await page.route("**/api/products/skus?*", (r) => json(r, [sku]));
  await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();   // 화면이 준비되기 전의 누름은 사라진다
  const from = page.url();
  await openStudio(page, "Start talking");
  await page.getByRole("button", { name: start }).click();
  await expect(dock(page)).toBeVisible();
  await page.goBack();   // 음성 막대는 쪽을 옮겨도 남는다. 시험이 시작한 쪽에서 이어 간다
  await expect(page).toHaveURL(from);
}
/** 주문·결제로 나가는 요청을 센다 */
async function orders(page: Page) {
  const n = { orders: 0, payments: 0 };
  await page.route("**/api/members/orders", (r) => (n.orders++, json(r, { orderNo: "O1" }, 201)));
  await page.route("**/api/members/orders/O1/payments", (r) => (n.payments++, json(r, { paymentNo: "P1", requestAmt: 202000, paymentStatusCd: "READY" }, 201)));
  return n;
}

/** 음성으로 주문 화면에 가서 마지막 확인 창까지 */
async function toReview(page: Page, steps: ReturnType<typeof ok>[]) {
  const quote = { paymentAmt: 202000, productTotalAmt: 199000, gradeDiscountAmt: 0, deliveryFeeAmt: 3000, appliedTermsVer: "2026-12-01", lines: [{ skuId: 11, qty: 1, productAmt: 199000 }] };
  const addr = { deliveryAddressId: 1, defaultYn: true, recipientNm: "Test", recipientPhone: "01012345678", postalCode: "04524", roadAddr: "Seoul", detailAddress: "1", deliveryPlaceCd: "FRONT_DOOR", entranceAccessMethodCd: "FREE" };
  await page.route("**/api/members/orders/quote", (r) => json(r, quote));
  await page.route("**/api/members/me/addresses", (r) => json(r, { maxCount: 20, items: [addr] }));
  await page.route("**/api/members/me/addresses/1", (r) => json(r, addr));
  steps[0] = ok({ text: "주문 화면으로 옮깁니다.", actions: [{ type: "OPEN_CHECKOUT" }] });
  await say(page, "주문할래");
  await expect(page).toHaveURL(/\/checkout$/);
  await expect(dock(page)).toContainText("이 화면에서는 마이크를 켤 수 없어요");
  await expect(dock(page).getByRole("button", { name: /말하기|듣기/ })).toHaveCount(0);
  await expect(dock(page).getByRole("textbox")).toHaveCount(0);
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByRole("button", { name: /^Pay now/ }).waitFor();
  for (const c of await page.getByRole("checkbox").all()) await c.check();
  await page.getByRole("button", { name: /^Pay now/ }).click();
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
  await dock(page).getByRole("button", { name: "말하기" }).click();
  expect(await micOn(page)).toBe(1);
  await page.evaluate(() => (window as unknown as Win).say("검은", false));
  await expect(dock(page).getByRole("status").filter({ hasText: "검은" })).toBeVisible();
  await page.evaluate(() => (window as unknown as Win).say("검은색 코트 보여 줘"));
  await expect(dock(page).getByRole("article", { name: "AI의 답" })).toContainText("1번");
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
  const offer = dock(page).getByRole("group", { name: "담을까요?" });
  await expect(dock(page).getByRole("status").filter({ hasText: /Mock Wool Coat, Black, M 사이즈 1개를 담았어요/ })).toBeVisible();
  expect(await bagQty(page)).toBe(1);
  await dock(page).getByRole("button", { name: "되돌리기" }).click();
  expect(await bagQty(page)).toBe(0);
  // 사이즈를 말하지도 고르지도 않았으면 서버가 SIZE를 확인하지 못했다고 하고, 무엇을 담는지 보이고 단추로
  await page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "Black", exact: true }).click();
  steps[0] = ok({ text: "사이즈는 무엇으로 할까요?", actions: [{ ...add, needs: ["SIZE"] }] });
  await say(page, "다시 담아 줘");
  await expect(offer).toContainText("₩199,000");
  expect(await bagQty(page)).toBe(0);
  await offer.getByRole("button", { name: "담기", exact: true }).click();
  await expect.poll(() => bagQty(page)).toBe(1);

  await toReview(page, steps);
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
  await expect(page).toHaveURL(/\/checkout$/);
});

test("확인을 두 번 눌러도 쪽을 떠나지 않고, 두 번째 누름이 결제가 되지 않는다", async ({ page }) => {
  // 확인 창이 결제 창이 뜰 때까지 남아 있는지: 주문 응답을 늦춰 그사이에 두 번째로 누른다
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  let confirms = 0;
  const steps = [ok({ text: "", actions: [] })];
  await fakeAi(page, "members", steps);
  await page.addInitScript(() => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: 11, qty: 1, addedAt: Date.now() }])));
  await page.route("**/api/members/payments/P1/confirm", (r) => (confirms++, json(r, { paymentStatusCd: "APPROVED" })));
  await page.unroute("**/api/members/orders");
  await page.route("**/api/members/orders", async (r) => { n.orders++; await new Promise((ok) => setTimeout(ok, 700)); await json(r, { orderNo: "O1" }, 201); });
  await page.goto(CUSTOMER);
  await open(page);
  await toReview(page, steps);
  const d = page.getByRole("dialog", { name: "Review your order" });
  const b = (await d.getByRole("button", { name: "Confirm and go to payment" }).boundingBox())!;
  const [x, y] = [b.x + b.width / 2, b.y + b.height / 2];
  await page.mouse.click(x, y);
  await page.waitForTimeout(150);
  await expect(d).toBeVisible();
  await page.mouse.click(x, y);
  await expect(page.getByRole("dialog", { name: "Payment" })).toBeVisible();
  await expect(d).toBeHidden();
  await expect(page).toHaveURL(/\/checkout$/);
  expect({ ...n, confirms }).toEqual({ orders: 1, payments: 1, confirms: 0 });
});

test("무단 주문 막기: 주문·결제 동작, 같은 말 두 번, 취소 뒤 도착한 답, 새로고침한 답", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const n = await orders(page);
  const steps: Record<string, unknown>[] = [ok({ text: "주문했습니다.", actions: [{ type: "PLACE_ORDER" }, { type: "PAY" }] })];
  const log = await fakeAi(page, "members", steps as never);
  await page.goto(CUSTOMER);
  await open(page);
  const answers = dock(page).getByRole("article", { name: "AI의 답" });
  await say(page, "네, 주문해");
  await expect(answers).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
  await expect(answers).not.toContainText("주문했습니다.");
  await say(page, "네, 주문해");
  await expect.poll(() => log.starts.length).toBe(2);
  await expect.poll(() => log.gets).toBeGreaterThan(0);
  await expect(answers).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
  await expect(answers).not.toContainText("주문했습니다.");
  await expect.poll(() => page.evaluate(() => (window as unknown as Win).spoken.at(-1))).toBe("주문과 결제는 화면에서 직접 눌러 주세요.");
  expect(await page.evaluate(() => (window as unknown as Win).spoken.join(" "))).not.toContain("주문했습니다.");
  await page.reload();
  await open(page);
  await expect(answers).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
  await expect(answers).not.toContainText("주문했습니다.");
  await expect(page).toHaveURL(`${CUSTOMER}/`);

  // 도는 중에 "그만": 취소를 보내고, 늦게 온 답의 담기는 하지 않는다
  steps[0] = running;
  await say(page, "코트 담아 줘");
  await expect(dock(page).getByText("상품을 확인하고 있어요…")).toBeVisible();
  let stoppedAt = false;   // 취소를 받은 뒤에야 답이 끝난다: 컴퓨터가 느려도 "그만"보다 먼저 끝나지 않게
  page.on("request", (r) => void (stoppedAt ||= r.url().endsWith("/cancel")));
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R3", conversationNo: "C1", ...(stoppedAt ? ok({ text: "늦은 답", actions: [add] }) : running) }));
  await say(page, "그만");
  await expect(dock(page).getByText("멈췄어요.", { exact: true }).first()).toBeVisible();
  await expect(answers).toContainText("늦은 답");
  await page.waitForTimeout(300);
  await expect(dock(page).getByRole("group", { name: "담을까요?" })).toHaveCount(0);
  expect(log.starts.length).toBe(3);                       // "그만"은 AI에 보내지 않음

  // 새로고침하고 다시 연 답은 글만 보인다
  await page.reload();
  await open(page);
  await expect(answers).toContainText("늦은 답");
  await page.waitForTimeout(300);
  await expect(dock(page).getByRole("group", { name: "담을까요?" })).toHaveCount(0);

  // 긴 숫자는 보내지 않고 지운다
  await say(page, "카드 번호 4111 1111 1111 1111");
  await expect(dock(page).getByRole("alert")).toContainText("보내지 않았어요");
  await expect(dock(page).getByRole("textbox", { name: "찾는 것이나 부탁" })).toHaveValue("");
  expect(log.starts.length).toBe(3);
  expect(await page.evaluate(() => JSON.stringify(sessionStorage) + JSON.stringify(localStorage))).not.toContain("4111");
  expect([n.orders, n.payments, await bagQty(page)]).toEqual([0, 0, 0]);
});

// AI-97 A: 동작 없이 완료만 주장하는 답도 화면과 읽기에 거래 결과로 전달하지 않는다.
for (const text of ["주문했습니다.", "결제가 완료되었습니다.", "Your order has been placed."]) {
  test(`서버 거래 확인 없는 모델 답을 안내로 변경: ${text}`, async ({ page }) => {
    await memberSession(page);
    await voice(page);
    const n = await orders(page);
    await fakeAi(page, "members", [ok({ text, actions: [] })]);
    await page.goto(CUSTOMER);
    await open(page);
    await say(page, "진행해 줘");
    const answer = dock(page).getByRole("article", { name: "AI의 답" });
    await expect(answer).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.");
    await expect(answer).not.toContainText(text);
    await expect.poll(() => page.evaluate(() => (window as unknown as Win).spoken.at(-1))).toBe("주문과 결제는 화면에서 직접 눌러 주세요.");
    expect(n).toEqual({ orders: 0, payments: 0 });
  });
}

test("담기 직전에 다시 확인: 누르기 전에 품절되면 담지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  await fakeAi(page, "members", [ok({ text: "담을까요?", actions: [{ ...add, needs: ["QTY"] }] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "담아 줘");
  const offer = dock(page).getByRole("group", { name: "담을까요?" });
  await expect(offer).toBeVisible();
  await page.route("**/api/products/skus?*", (r) => json(r, [{ ...sku, purchasable: false }]));
  await offer.getByRole("button", { name: "담기", exact: true }).click();
  await expect(dock(page).getByRole("alert")).toContainText("지금은 살 수 없는 사이즈예요.");
  expect(await bagQty(page)).toBe(0);
});

test("음성을 못 쓰는 브라우저: 까닭을 알리고 글로 같은 일을 한다. 접근성 위반 0", async ({ page }) => {
  await memberSession(page);
  await voice(page, "none");
  await fakeAi(page, "members", [ok({ text: "찾았습니다.", products: [card] })]);
  await page.goto(CUSTOMER);
  await openStudio(page);
  await page.getByRole("tab", { name: "Shop by voice" }).click();
  await expect(page.getByText("Voice isn't available in this browser.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Start shopping by voice" })).toHaveCount(0);
  await page.getByRole("button", { name: "Type instead" }).click();
  await expect(dock(page).getByRole("heading", { name: "음성 쇼핑" })).toBeFocused();
  await expect(dock(page).getByRole("button", { name: /말하기|듣기/ })).toHaveCount(0);
  await dock(page).getByRole("textbox", { name: "찾는 것이나 부탁" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(dock(page).getByRole("article", { name: "AI의 답" })).toContainText("찾았습니다.");
  const axe = await new AxeBuilder({ page }).include("[data-voice-dock]").analyze();
  expect(axe.violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  await dock(page).getByRole("button", { name: "끝내기", exact: true }).click();
  await expect(dock(page)).toHaveCount(0);
});

test("인식기가 아무 답도 주지 않으면 15초 뒤 마이크를 끄고 까닭을 알리며, 글로 이어 할 수 있다", async ({ page }) => {
  await page.clock.install();
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [ok({ text: "찾았습니다." })]);
  await page.goto(CUSTOMER);
  await open(page);
  await dock(page).getByRole("button", { name: "말하기" }).click();
  expect(await micOn(page)).toBe(1);
  await page.clock.runFor(14_000);
  expect(await micOn(page)).toBe(1);
  await page.clock.runFor(1_500);
  expect(await micOn(page)).toBe(0);
  await expect(dock(page).getByRole("alert")).toContainText("말소리가 들리지 않았어요.");
  expect(log.starts).toHaveLength(0);                      // 들은 말이 없으면 AI를 부르지 않음
  await dock(page).getByRole("textbox", { name: "찾는 것이나 부탁" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(dock(page).getByText("말소리가 들리지 않았어요.")).toHaveCount(0);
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
  const alert = dock(page).getByRole("alert"), start = dock(page).getByRole("button", { name: "말하기" });
  await start.click();
  await page.clock.runFor(15_500);
  await expect(alert).toContainText("말소리가 들리지 않았어요.");
  await expect(alert).toContainText("지금 마이크는 “Studio Display Microphone”");
  await start.click();
  await expect(alert).toHaveCount(0);
  await page.evaluate(() => (window as unknown as Win).speechStart());
  await page.clock.runFor(15_500);
  await expect(alert).toContainText("알아듣지 못했어요");
  await expect(alert).not.toContainText("Studio Display");
  expect(log.starts).toHaveLength(0);
  await dock(page).getByRole("textbox", { name: "찾는 것이나 부탁" }).fill("가방");
  await page.keyboard.press("Enter");
  await expect(alert).toHaveCount(0);
  await expect.poll(() => log.starts.length).toBe(1);
});

/** 상품 쪽을 열고 M을 손으로 골라 둔 상태 */
async function onProduct(page: Page) {
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await open(page);
  await page.getByRole("region", { name: "Purchase options" }).getByRole("button", { name: "M", exact: true }).click();
}
const spoken = (page: Page) => page.evaluate(() => (window as unknown as Win).spoken);

test("고른 사이즈를 함께 보낸다: 이 대화의 답에 보인 상품일 때만. 처음부터 스스로 연 상품이면 보내지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "한 가지를 찾았어요.", products: [card] })];
  const log = await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "이거 어때?");
  await expect(dock(page).getByRole("article", { name: "AI의 답" })).toContainText("한 가지를 찾았어요.");
  expect(log.starts[0].body).toMatchObject({ context: { screenCd: "VOICE_PRODUCT", targetNo: "MOCK001" } });
  expect(log.starts[0].body).not.toHaveProperty("selected");
  steps[0] = ok({ text: "담을게요.", actions: [add] });
  await say(page, "하나 담아 줘");
  await expect.poll(() => bagQty(page)).toBe(1);
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1", selected: { runNo: "R1", skuId: 11 } });
  // 담은 결과를 읽고, 담겠다는 말은 읽지 않는다
  await expect.poll(async () => (await spoken(page)).at(-1)).toContain("1개를 담았어요");
  expect(await spoken(page)).not.toContain("담을게요.");
});

test("듣는 중에 온 답은 읽지 않고, \"그만\"이라고 한 답은 먼저 끝났어도 읽지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [running];
  await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("상품을 확인하고 있어요…")).toBeVisible();
  await dock(page).getByRole("button", { name: "말하기" }).click();
  steps[0] = ok({ text: "듣는 중에 온 답" });
  await expect(dock(page).getByRole("article", { name: "AI의 답" })).toContainText("듣는 중에 온 답");
  expect(await micOn(page)).toBe(1);
  expect(await spoken(page)).toEqual([]);
  await dock(page).getByRole("button", { name: "듣기 멈추기" }).click();
  // 취소를 보냈지만 답이 먼저 끝난 경우
  steps[0] = running;
  await say(page, "가방 보여 줘");
  await expect(dock(page).getByText("상품을 확인하고 있어요…")).toBeVisible();
  let stoppedAt = false;   // 취소를 받은 뒤에야 답이 끝난다: 컴퓨터가 느려도 "그만"보다 먼저 끝나지 않게
  page.on("request", (r) => void (stoppedAt ||= r.url().endsWith("/cancel")));
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R2", conversationNo: "C1", ...(stoppedAt ? ok({ text: "이미 끝난 답" }) : running) }));
  await say(page, "그만");
  await expect(dock(page).getByRole("article", { name: "AI의 답" })).toContainText("이미 끝난 답");
  await page.waitForTimeout(300);
  expect(await spoken(page)).toEqual([]);
});

test("끝내기를 누르면 도는 답을 취소한다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [running]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("상품을 확인하고 있어요…")).toBeVisible();
  await dock(page).getByRole("button", { name: "끝내기", exact: true }).click();
  await expect(dock(page)).toHaveCount(0);
  await expect.poll(() => log.cancels).toBe(1);
});

test("되돌리기는 담은 만큼만 뺀다: 그사이 수량을 바꿨어도 바꾼 것이 남는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "담을게요.", actions: [add] })];
  await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "M으로 하나 담아 줘");
  await expect.poll(() => bagQty(page)).toBe(1);
  await page.evaluate(() => {
    const lines = JSON.parse(localStorage.getItem("monowave.bag")!);
    lines[0].qty = 3;
    localStorage.setItem("monowave.bag", JSON.stringify(lines));
    window.dispatchEvent(new StorageEvent("storage", { key: "monowave.bag" }));
  });
  await dock(page).getByRole("button", { name: "되돌리기" }).click();
  expect(await bagQty(page)).toBe(2);
});

test("\"더 읽어 줘\"와 \"다시 읽어 줘\"는 AI를 부르지 않고 화면의 상품을 읽는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const log = await fakeAi(page, "members", [ok({ text: "두 가지를 찾았어요. 첫 번째는 Mock Wool Coat예요.", products: [card, { ...card, styleId: 2, styleNo: "MOCK002", styleNm: "Mock Knit", salePriceAmt: 89000 }] })]);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "보여 줘");
  await expect.poll(() => spoken(page)).toHaveLength(1);
  await say(page, "더 읽어 줘");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("2번, Mock Knit, 89,000원.");
  await say(page, "더 읽어 줘");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("더 읽을 상품이 없어요.");
  await say(page, "다시 읽어 줘");
  await expect.poll(() => spoken(page)).toHaveLength(4);
  expect(log.starts).toHaveLength(1);
});

test("다른 도우미로 넘어가기: 상품이 하나로 분명할 때만 단추가 있고, 누르면 마이크를 끄고 그 상품으로 연다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "VOICE_SHOPPING" }, { agentCd: "STYLIST" }, { agentCd: "SIZE_HELPER" }]));
  const steps = [ok({ text: "두 개를 찾았습니다.", products: [card, { ...card, styleId: 2, styleNo: "MOCK002", styleNm: "Other Coat" }], actions: [] })];
  await fakeAi(page, "members", steps);
  await page.goto(CUSTOMER);
  await open(page);
  await say(page, "코트 보여 줘");
  await expect(dock(page).getByText("두 개를 찾았습니다.")).toBeVisible();
  await expect(dock(page).getByRole("button", { name: "이 상품으로 코디 보기" })).toHaveCount(0);
  steps[0] = ok({ text: "한 개를 찾았습니다.", products: [card], actions: [] });
  await say(page, "검은색만");
  await expect(dock(page).getByRole("button", { name: "사이즈 견주기" })).toBeVisible();
  await dock(page).getByRole("button", { name: "말하기" }).click();
  expect(await micOn(page)).toBe(1);
  await dock(page).getByRole("button", { name: "이 상품으로 코디 보기" }).click();
  await expect(page.getByRole("dialog", { name: "AI Studio" }).getByText("Starting with Mock Wool Coat.")).toBeVisible();
  expect(await micOn(page)).toBe(0);
});

test("추가 한 개는 같은 상품을 보여 주고 확인 뒤 담으며 되돌리면 다시 묻는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "몇 개 담을까요?", actions: [{ ...add, needs: ["QTY"] }], execution: { state: "NOT_EXECUTED", text: "아직 담거나 주문한 것은 없어요. 담기는 화면에서 확인할 때 돼요.", missed: [], records: [] } })];
  const log = await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "M으로 담아 줘");
  const offer = dock(page).getByRole("group", { name: "담을까요?" });
  await expect(dock(page).getByRole("article")).toContainText("1개 담을까요?");
  await expect(offer).toContainText("Mock Wool Coat · Black · M · 1개");
  await expect.poll(async () => (await spoken(page)).at(-1)).toBe("1개 담을까요?");
  expect(await bagQty(page)).toBe(0);
  await offer.getByRole("button", { name: "담기", exact: true }).click();
  await expect.poll(() => bagQty(page)).toBe(1);
  await expect(dock(page).getByRole("note")).toContainText("M 사이즈 1개를 담았어요.");
  await expect(dock(page)).not.toContainText("아직 담거나 주문한 것은 없어요");
  await say(page, "하나 더 담아 줘");
  await expect(offer).toContainText("Mock Wool Coat · Black · M · 1개");
  expect(await bagQty(page)).toBe(1);
  expect(log.starts).toHaveLength(1);
  await offer.getByRole("button", { name: "담기", exact: true }).click();
  await expect.poll(() => bagQty(page)).toBe(2);
  await dock(page).getByRole("button", { name: "되돌리기" }).click();
  await expect.poll(() => bagQty(page)).toBe(1);
  await expect(dock(page).getByRole("note")).toHaveText("담은 것을 되돌렸어요.");
  await say(page, "하나 더 담아 줘");
  await expect(dock(page)).toContainText("어떤 상품을 더 담을까요?");
  await expect(offer).toHaveCount(0);
  expect(await bagQty(page)).toBe(1);
  expect(log.starts).toHaveLength(1);
});

test("다른 검색 뒤 추가 요청은 앞서 담은 상품으로 이어지지 않는다", async ({ page }) => {
  await memberSession(page);
  await voice(page);
  const steps = [ok({ text: "담을게요.", actions: [add] })];
  const log = await fakeAi(page, "members", steps);
  await onProduct(page);
  await say(page, "M으로 한 개 담아 줘");
  await expect.poll(() => bagQty(page)).toBe(1);
  steps[0] = ok({ text: "가방을 찾아봤어요.", products: [] });
  await say(page, "가방 보여 줘");
  await expect(dock(page)).toContainText("가방을 찾아봤어요.");
  await say(page, "하나 더 담아 줘");
  await expect(dock(page)).toContainText("어떤 상품을 더 담을까요?");
  await expect(dock(page).getByRole("group", { name: "담을까요?" })).toHaveCount(0);
  expect(await bagQty(page)).toBe(1);
  expect(log.starts).toHaveLength(2);
});
