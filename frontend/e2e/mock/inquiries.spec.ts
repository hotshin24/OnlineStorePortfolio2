import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { errors, inquiries, inquiryPage, myQuestions, noInquiries, options, questions, summary } from "./inquiries.data";
import { CUSTOMER, json, memberSession } from "./lib";

// 고객센터 화면 (29번, IM-1360~1362·1567 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
// 실행: MOCK_INQUIRY=on MOCK_ONLY=customer npx playwright test -c playwright.mock.config.ts inquiries
test.skip(process.env.MOCK_INQUIRY !== "on", "MOCK_INQUIRY=on일 때만 (고객센터를 켜서 빌드)");

const ORDER = "20261220-AB12CD";
const orders = [{ orderNo: ORDER, orderStatusCd: "DELIVERED", orderedAt: "2026-12-20T10:00:00", representativeProductNm: "Lambswool Crewneck 외 1건", orderItemCnt: 2 }, { orderNo: "20261224-UNPAID", orderStatusCd: "PAYMENT_PENDING", orderedAt: "2026-12-24T10:00:00", representativeProductNm: "Wool Coat", orderItemCnt: 1 }];
const order = { orderNo: ORDER, orderStatusCd: "DELIVERED", cancelable: true, items: [{ orderItemNo: `${ORDER}-01`, styleNm: "Lambswool Crewneck", colorDisplayNm: "Navy", sizeNm: "M", orderQty: 3, canceledQty: 1 }, { orderItemNo: `${ORDER}-02`, styleNm: "Wool Coat", colorDisplayNm: "Black", sizeNm: "L", orderQty: 1, canceledQty: 0 }] };
const PNG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");

type Reply = readonly [number, unknown];
const send = (r: Route, [status, body]: Reply) => json(r, body, status);
const drop = (r: Route) => r.abort("connectionreset");

/** 로그인한 회원. on에 적은 주소만 따로 답한다 */
async function member(page: Page, on: Record<string, (r: Route) => unknown> = {}) {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji", memberStatusCd: "ACTIVE" }));
  await page.route("**/api/members/orders?**", (r) => json(r, orders));
  await page.route(`**/api/members/orders/${ORDER}`, (r) => json(r, order));
  await page.route("**/api/members/me/inquiries", (r) => json(r, inquiryPage));
  await page.route("**/api/members/me/inquiries/options", (r) => json(r, options));
  await page.route("**/api/members/me/inquiries/summary", (r) => json(r, summary));
  await page.route("**/api/members/me/questions", (r) => json(r, myQuestions));
  for (const [path, f] of Object.entries(on)) await page.route(`**${path}`, f as (r: Route) => Promise<void>);
}
/** 접수를 받아 보낸 JSON을 모은다. 조회(GET)는 목록 */
async function form(page: Page, answer: (r: Route, n: number) => unknown = (r) => json(r, inquiries.received, 201), query = "") {
  const sent: string[] = [];
  await member(page, { "/api/members/me/inquiries": (r) => (r.request().method() === "POST" ? (sent.push(decodeURIComponent(r.request().headers()["x-test-inquiry"])), answer(r, sent.length)) : json(r, inquiryPage)) });
  await page.route(`**/api/members/me/inquiries/${inquiries.received.inquiryNo}`, (r) => json(r, inquiries.received));
  // Playwright의 WebKit은 파일 조각(Blob)의 내용을 비운 채 보여 준다(실제로는 다 보냄, reviews.spec.ts). 보내기 직전의 내용을 머리글로 받아 본다
  await page.addInitScript(() => {
    const go = window.fetch;
    window.fetch = async (u, o) => {
      const f = o?.body instanceof FormData && (o.body.get("inquiry") as Blob | null);
      if (!f) return go(u, o);
      const headers = new Headers(o!.headers);
      headers.set("x-test-inquiry", encodeURIComponent(await f.text()));
      return go(u, { ...o, headers });
    };
  });
  await page.goto(`${CUSTOMER}/account/inquiries/new${query}`);
  await expect(page.getByRole("combobox", { name: /Topic/ })).toBeVisible();
  return sent;
}
const body = (raw: string) => JSON.parse(raw);
async function pick(page: Page, box: RegExp, option: string | RegExp) {
  await page.getByRole("combobox", { name: box }).click();
  await page.getByRole("option", { name: option }).click();
}
async function write(page: Page, title = "Hello", text = "My question") {
  await page.getByLabel("Title (required)").fill(title);
  await page.getByLabel("Your question (required)").fill(text);
}
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}

test("[가짜 응답] Contact Us: 온라인 문의를 더해도 전화·이메일은 남고, 로그아웃이면 로그인 창", async ({ page }) => {
  await page.goto(`${CUSTOMER}/customer-service`);
  const main = page.getByRole("main");
  await expect(main.getByRole("link", { name: "1588-0000" })).toBeVisible();
  await expect(main.getByRole("link", { name: "help@monowave.test" })).toBeVisible();
  await expect(main.getByRole("heading", { name: "Privacy and rights requests" })).toBeVisible();
  await clean(page);
  await main.getByRole("link", { name: "Ask a question" }).click();
  await expect(page).toHaveURL(/\/account\/inquiries\/new$/);
  await expect(page.getByRole("dialog")).toContainText(/sign in/i);
});

test("[가짜 응답] FAQ: 글이 있는 묶음만, 글자 그대로, 펼칠 때 한 번 세고 도움됨은 한 번", async ({ page }) => {
  const views: string[] = [], votes: unknown[] = [];
  await page.route("**/api/faqs/*/view", (r) => (views.push(r.request().url()), r.fulfill({ status: 204 })));
  await page.route("**/api/faqs/*/feedback", (r) => (votes.push(r.request().postDataJSON()), r.fulfill({ status: 204 })));
  await page.goto(`${CUSTOMER}/faq`);
  const topics = page.getByRole("navigation", { name: "FAQ topics" });
  await expect(topics.getByRole("link")).toHaveText(["All", "Delivery", "Products"]);
  const wool = page.locator("details", { hasText: "How do I wash wool?" });
  await wool.locator("summary").click();
  await expect(wool.getByText("<b>By hand</b> in cold water.")).toBeVisible();
  await wool.locator("summary").click();
  await wool.locator("summary").click();
  await wool.getByRole("button", { name: "Yes" }).click();
  await expect(wool.getByText("Thanks for your feedback.")).toBeVisible();
  await expect(wool.getByRole("button", { name: "No" })).toBeDisabled();
  expect(views).toHaveLength(1);
  expect(votes).toEqual([{ helpful: true }]);
  await clean(page);
  await topics.getByRole("link", { name: "Products" }).click();
  await expect(topics.getByRole("link", { name: "Products" })).toHaveAttribute("aria-current", "page");
  await expect(page.getByText("How long does delivery take?")).toBeHidden();
});

test("[가짜 응답] 내 문의 목록: 여섯 상태와 새 답, 빈 목록, 읽지 못함", async ({ page }) => {
  let mode: "ok" | "fail" | "empty" = "fail";
  await member(page, { "/api/members/me/inquiries": (r) => (mode === "fail" ? json(r, {}, 500) : json(r, mode === "ok" ? inquiryPage : noInquiries)) });
  await page.goto(`${CUSTOMER}/account/inquiries`);
  await expect(page.getByText("Your inquiries couldn't be loaded.")).toBeVisible();
  mode = "ok";
  await page.getByRole("button", { name: "Try again" }).click();
  const rows = page.getByRole("tabpanel", { name: "Inquiries" }).getByRole("listitem");
  await expect(rows).toHaveCount(6);
  for (const [i, text] of ["Answered", "Received", "In progress", "We need your reply", "Closed", "Withdrawn"].entries()) await expect(rows.nth(i)).toContainText(text);
  await expect(page.getByText("New reply")).toHaveCount(2);
  await expect(rows.first()).toContainText("Delivery status or delay · Dec 25, 2026 · Q20261224-000001");
  await clean(page);
  mode = "empty";
  await page.reload();
  await expect(page.getByText("You haven't asked us anything yet.")).toBeVisible();
});

test("[가짜 응답] 문의 쓰기: 빠진 칸을 알리고, 주문과 상품을 붙여 보낸 뒤 그 문의로 간다", async ({ page }) => {
  const sent = await form(page);
  await page.getByRole("button", { name: "Send" }).click();
  for (const t of ["Choose a topic.", "Enter a title.", "Enter your question."]) await expect(page.getByText(t)).toBeVisible();
  await expect(page.getByRole("combobox", { name: /Topic/ })).toBeFocused();
  await page.getByRole("combobox", { name: /Topic/ }).click();
  await expect(page.getByRole("option", { name: "Something New" })).toBeVisible(); // 표에 없는 새 유형은 서버 이름으로
  await page.getByRole("option", { name: "Delivery status or delay" }).click();
  await pick(page, /^Order/, "Dec 20, 2026 · Lambswool Crewneck + 1 more");
  await page.getByRole("radio", { name: "Wool Coat · Black · L" }).check();
  await write(page);
  await clean(page);
  expect(sent).toEqual([]);
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page).toHaveURL(new RegExp(`/account/inquiries/${inquiries.received.inquiryNo}`));
  await expect(page.getByText("We've received your question. You'll find our reply here.")).toBeVisible();
  expect(sent).toHaveLength(1);
  expect(body(sent[0])).toEqual({ type: "DELIVERY_STATUS", title: "Hello", body: "My question", orderNo: ORDER, orderItemNo: `${ORDER}-02` });
});

test("[가짜 응답] 미수령·훼손 신고: 주문 필수, 결제 전 주문은 없고, 취소한 수량을 뺀 만큼만", async ({ page }) => {
  const sent = await form(page);
  await pick(page, /Topic/, "Missing or damaged item");
  await write(page);
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page.getByText("Choose the order.")).toBeVisible();
  await page.getByRole("combobox", { name: /Order/ }).click();
  await expect(page.getByRole("option")).toHaveCount(1);
  await page.getByRole("option").click();
  await expect(page.getByRole("group", { name: "Lambswool Crewneck · Navy · M" })).toBeVisible();
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page.getByText("Choose the item that's missing or damaged.")).toBeVisible();
  await page.getByRole("group", { name: "Lambswool Crewneck · Navy · M" }).getByRole("radio", { name: "Damaged" }).check();
  await page.getByRole("combobox", { name: /Quantity/ }).click();
  await expect(page.getByRole("option")).toHaveText(["1", "2"]);
  await page.getByRole("option", { name: "2" }).click();
  await clean(page);
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page).toHaveURL(/sent=1/);
  expect(body(sent[0]).deliveryReport).toEqual([{ orderItemNo: `${ORDER}-01`, kind: "DAMAGE", qty: 2 }]);
  expect(body(sent[0]).orderItemNo).toBeUndefined();
});

test("[가짜 응답] 직접 할 수 있는 일은 링크로 알리되 문의도 받는다. 수선은 상품이 있어야 한다", async ({ page }) => {
  const sent = await form(page);
  await pick(page, /Topic/, "Returns");
  await expect(page.getByText("You can request a return yourself")).toBeVisible();
  await pick(page, /Topic/, "Change or cancel an order");
  await pick(page, /^Order/, /Lambswool/);
  await expect(page.getByText("You can cancel this order in your order details.")).toBeVisible();
  await expect(page.getByRole("link", { name: "Go to this order" })).toHaveAttribute("href", `/account/orders/${ORDER}`);
  await pick(page, /^Order/, "No particular order");
  await pick(page, /Topic/, "Repair");
  await write(page);
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page.getByText("Choose the order, or enter the product number.")).toBeVisible();
  await page.getByLabel("Product number").fill("mock001");
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page).toHaveURL(/sent=1/);
  expect(body(sent[0])).toEqual({ type: "AFTER_SERVICE", title: "Hello", body: "My question", styleNo: "MOCK001" });
});

test("[가짜 응답] 실패해도 쓴 글이 남는다: 끊김은 확인하라고, 제재는 연락처로, 빠르게 두 번 눌러도 한 번", async ({ page }) => {
  const answers = [(r: Route) => drop(r), (r: Route) => send(r, errors.restricted), (r: Route) => send(r, errors.notOpen), (r: Route) => json(r, inquiries.received, 201)];
  const sent = await form(page, async (r, n) => (await new Promise((ok) => setTimeout(ok, 300)), answers[n - 1](r)));
  await pick(page, /Topic/, "Something else");
  await write(page, "Keep me", "Keep this too");
  const go = page.getByRole("button", { name: "Send" });
  await go.dblclick();
  const alert = page.getByRole("main").getByRole("alert");
  await expect(alert).toContainText("We couldn't confirm that this was sent. You can send it again. If nothing has changed within 10 minutes, we keep only one. You can also check My Inquiries.");
  await expect(alert.getByRole("link")).toHaveAttribute("target", "_blank");
  expect(sent).toHaveLength(1);
  await go.click();
  await expect(alert).toContainText("You can still ask about your orders or your account details. Contact Us");
  await go.click();
  await expect(alert).toContainText("We can't take questions right now.");
  await expect(page.getByLabel("Title (required)")).toHaveValue("Keep me");
  await expect(page.getByLabel("Your question (required)")).toHaveValue("Keep this too");
  await go.click();
  await expect(page).toHaveURL(/sent=1/);
});

test("[가짜 응답] 사진: 형식을 가리고, 서버가 거절한 사진 옆에 까닭, 나가려 하면 묻는다", async ({ page }) => {
  await form(page, (r) => send(r, errors.photo("BROKEN", 0)));
  await expect(page.getByText("Please don't upload your resident registration number")).toBeVisible();
  const input = page.locator('input[type="file"]');
  await input.setInputFiles({ name: "a.gif", mimeType: "image/gif", buffer: PNG });
  await expect(page.getByText("Please choose a JPEG or PNG photo.")).toBeVisible();
  const big = Buffer.from(await page.evaluate(async () => {
    const c = Object.assign(document.createElement("canvas"), { width: 200, height: 200 });
    c.getContext("2d")!.fillRect(0, 0, 200, 200);
    return [...new Uint8Array(await (await new Promise<Blob>((ok) => c.toBlob((b) => ok(b!), "image/png"))).arrayBuffer())];
  }));
  await input.setInputFiles({ name: "b.png", mimeType: "image/png", buffer: big });
  await expect(page.getByRole("img", { name: "Selected photo 1" })).toBeVisible();
  await pick(page, /Topic/, "Something else");
  await write(page);
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page.getByRole("listitem").filter({ has: page.getByRole("img", { name: "Selected photo 1" }) })).toContainText("We couldn't use this photo.");
  await page.getByRole("link", { name: "Back" }).click();
  await expect(page.getByRole("dialog")).toContainText("Leave without sending?");
  await page.getByRole("button", { name: "Stay" }).click();
  await expect(page.getByLabel("Title (required)")).toHaveValue("Hello");
});

async function detail(page: Page, q: object, on: Record<string, (r: Route) => unknown> = {}) {
  await member(page, { [`/api/members/me/inquiries/${inquiries.received.inquiryNo}`]: (r) => json(r, q), "/api/members/me/inquiries/*/attachments/*": (r) => r.fulfill({ contentType: "image/png", body: PNG }), ...on });
  await page.goto(`${CUSTOMER}/account/inquiries/${inquiries.received.inquiryNo}`);
  await expect(page.getByRole("list", { name: "Messages" })).toBeVisible();
}
const thread = (page: Page) => page.getByRole("list", { name: "Messages" }).locator("> li");

test("[가짜 응답] 문의 한 건: 글자 그대로, 정정한 답, 지워진 사진, 사진 크게 보기", async ({ page }) => {
  await detail(page, { ...inquiries.answered, messages: [inquiries.received.messages[0], ...inquiries.answered.messages.slice(1)] });
  await expect(thread(page).nth(1)).toContainText("It arrives <b>tomorrow</b>.");
  await expect(thread(page).nth(2)).toContainText("This corrects our earlier reply.");
  await expect(page.getByText("Photo no longer available")).toBeVisible();
  await expect(page.getByText("You can reply here until Jan 1, 2099.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Withdraw this question" })).toHaveCount(0);
  await clean(page);
  const photo = page.getByRole("button", { name: "Open photo 1" });
  await photo.click();
  await expect(page.getByRole("dialog", { name: "Photo" })).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(photo).toBeFocused();
});

test("[가짜 응답] 시스템 글: 아는 것만 그리고, 지워진 주문을 알린다", async ({ page }) => {
  await detail(page, inquiries.events);
  await expect(thread(page)).toHaveCount(3);
  await expect(page.getByText("This unpaid order has been deleted.")).toBeVisible();
  await expect(page.getByText("NEW_EVENT")).toHaveCount(0);
});

test("[가짜 응답] 이어 묻기: 빈 글은 막고, 보내면 비우고, 그사이 닫혔으면 쓴 글을 남긴다", async ({ page }) => {
  let n = 0;
  await detail(page, inquiries.askedBack, { "/api/members/me/inquiries/*/messages": (r) => (n++ ? send(r, errors.closed) : json(r, { ...inquiries.askedBack, status: "IN_PROGRESS", messages: [...inquiries.askedBack.messages, { ...inquiries.received.messages[0], messageId: 9, body: "The coat", photos: [] }] }, 201)) });
  const box = page.getByRole("textbox", { name: "Your reply" });
  await page.getByRole("button", { name: "Send reply" }).click();
  await expect(page.getByText("Enter your reply.")).toBeVisible();
  await expect(box).toBeFocused();
  await box.fill("The coat");
  await page.getByRole("button", { name: "Send reply" }).click();
  await expect(page.getByText("Your reply was sent.")).toBeVisible();
  await expect(thread(page)).toHaveCount(3);
  await expect(box).toHaveValue("");
  await box.fill("One more thing");
  await page.getByRole("button", { name: "Send reply" }).click();
  await expect(page.getByText("This inquiry was closed. Please ask a new question.")).toBeVisible();
  await expect(box).toHaveValue("One more thing");
});

test("[가짜 응답] 끝난 문의는 새 문의로 잇고, 철회는 답이 먼저 오면 다시 읽는다", async ({ page }) => {
  await detail(page, inquiries.autoClosed);
  await expect(page.getByText("This inquiry was closed automatically.")).toBeVisible();
  await expect(page.getByRole("textbox", { name: "Your reply" })).toHaveCount(0);
  await page.getByRole("link", { name: "Ask a new question about this" }).click();
  await expect(page).toHaveURL(/new\?from=Q20261225-104233&type=DELIVERY_STATUS&orderNo=/);
  await expect(page.getByText("This follows your inquiry Q20261225-104233.")).toBeVisible();
  await expect(page.getByRole("combobox", { name: /Topic/ })).toContainText("Delivery status or delay");
});
test("[가짜 응답] 철회: 성공과, 답이 먼저 온 경우", async ({ page }) => {
  let read = 0, n = 0;
  await detail(page, {}, {
    [`/api/members/me/inquiries/${inquiries.received.inquiryNo}`]: (r) => json(r, read++ ? inquiries.answered : inquiries.received),
    "/api/members/me/inquiries/*/withdraw": (r) => (n++, send(r, errors.conflict)),
  });
  await page.getByRole("button", { name: "Withdraw this question" }).click();
  await page.getByRole("button", { name: "Withdraw", exact: true }).click();
  await expect(page.getByText("We've already replied, so this can't be withdrawn.")).toBeVisible();
  await page.getByRole("button", { name: "Cancel" }).click();
  await expect(page.getByText("You can reply here until")).toBeVisible();
  await expect(page.getByRole("button", { name: "Withdraw this question" })).toHaveCount(0);
  expect(n).toBe(1);
});

test("[가짜 응답] 남의 문의나 없는 번호, 탈퇴 유예 중", async ({ page }) => {
  let r1: Reply = errors.notFound;
  await member(page, { "/api/members/me/inquiries/Q1": (r) => send(r, r1) });
  await page.goto(`${CUSTOMER}/account/inquiries/Q1`);
  await expect(page.getByText("We couldn't find this inquiry.")).toBeVisible();
  r1 = errors.leaving;
  await page.reload();
  await expect(page.getByText("Your account is scheduled for deletion.")).toBeVisible();
});

test("[가짜 응답] 새 답이 오면 새로 고치지 않아도 보이고, 쓰던 글은 남고, 끝나면 그만 묻는다", async ({ page }) => {
  let version = 1, asked = 0, now: unknown = inquiries.askedBack;
  await page.clock.install();
  await detail(page, {}, {
    "/api/members/me/inquiries/*/version": (r) => (asked++, json(r, { version, status: (now as { status: string }).status })),
    [`/api/members/me/inquiries/${inquiries.received.inquiryNo}`]: (r) => json(r, now),
  });
  const box = page.getByRole("textbox", { name: "Your reply" });
  await box.fill("Half written");
  await expect.poll(() => asked).toBe(1);
  const agent = inquiries.askedBack.messages.find((m) => m.writer === "AGENT")!;
  now = { ...inquiries.askedBack, messages: [...inquiries.askedBack.messages, { ...agent, messageId: 77, body: "We found your coat." }] };
  version = 2;
  await page.clock.runFor(5_100);
  await expect(page.getByText("We found your coat.")).toBeVisible();
  await expect(page.getByText("There's a new reply.")).toBeVisible();
  await expect(box).toHaveValue("Half written");
  now = inquiries.autoClosed;
  version = 3;
  await page.clock.runFor(5_100);
  await expect(page.getByText("This inquiry was closed automatically.")).toBeVisible();
  const last = asked;
  await page.clock.runFor(20_000);
  expect(asked).toBe(last);
});

async function product(page: Page, on: Record<string, (r: Route) => unknown> = {}, signedIn = true) {
  if (signedIn) await member(page);
  await page.route("**/api/products/MOCK001/questions**", (r) => json(r, questions));
  for (const [p, f] of Object.entries(on)) await page.route(`**${p}`, f as (r: Route) => Promise<void>);
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  const box = page.getByRole("region", { name: /^Questions/ });
  await expect(box.getByRole("heading", { name: "Questions (3)" })).toBeVisible();
  return box;
}

test("[가짜 응답] 상품 Q&A: 비밀글은 본문이 없고, 별명이 없으면 회원, 로그아웃이면 로그인 창", async ({ page }) => {
  const box = await product(page, {}, false);
  const rows = box.getByRole("article");
  await expect(rows.nth(0)).toContainText("Size · minji · Purchased · Dec 20, 2026");
  await expect(rows.nth(0)).toContainText("Yes, M fits 168 to 175cm.");
  await expect(rows.nth(1)).toContainText("Private question");
  await expect(rows.nth(1)).toContainText("Answered on Dec 21, 2026");
  await expect(rows.nth(2)).toContainText("MONOWAVE member");
  await expect(rows.nth(2)).toContainText("Not answered yet");
  expect((await new AxeBuilder({ page }).include("#questions").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  await box.getByRole("button", { name: "Ask a question" }).click();
  await expect(page.getByRole("dialog")).toContainText(/sign in/i);
});

test("[가짜 응답] 상품 질문 쓰기: 빠진 칸, 하루 한도, 사이즈를 붙여 보냄", async ({ page }) => {
  const sent: unknown[] = [];
  const box = await product(page, { "/api/members/products/MOCK001/questions": (r) => (sent.push(r.request().postDataJSON()), sent.length === 1 ? send(r, errors.daily) : json(r, { questionId: 9 }, 201)) });
  await box.getByRole("button", { name: "Ask a question" }).click();
  const d = page.getByRole("dialog", { name: "Ask about this item" });
  await d.getByRole("button", { name: "Submit" }).click();
  await expect(d.getByRole("alert")).toHaveText("Choose what your question is about.");
  await d.getByRole("group", { name: "About (required)" }).getByRole("radio", { name: "Size" }).check();
  await d.getByRole("combobox", { name: /Size/ }).click();
  await d.getByRole("option", { name: "M", exact: true }).click();
  await d.getByLabel("Your question (required)").fill("Is it warm?");
  await d.getByLabel("Only MONOWAVE and I can see this").check();
  expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  await d.getByRole("button", { name: "Submit" }).click();
  await expect(d.getByRole("alert")).toHaveText("You've reached today's limit. Please try again tomorrow.");
  await d.getByRole("button", { name: "Submit" }).click();
  await expect(d).toBeHidden();
  await expect(box.getByRole("link", { name: "My Inquiries" })).toHaveAttribute("href", "/account/inquiries?tab=products");
  expect(sent[1]).toEqual({ type: "SIZE", body: "Is it warm?", secret: true, skuId: 11 });
});

test("[가짜 응답] 내 상품 질문: 답변 전만 고치고 지운다. 그사이 답이 달리면 알리고 다시 읽는다", async ({ page }) => {
  const puts: unknown[] = [];
  let lists = 0;
  await member(page, {
    "/api/members/me/questions": (r) => json(r, lists++ && puts.length ? { ...myQuestions, items: myQuestions.items.map((q) => ({ ...q, rowVersion: 1 })) } : myQuestions),
    "/api/members/me/questions/1": (r) => (r.request().method() === "PUT" ? (puts.push(r.request().postDataJSON()), puts.length === 1 ? send(r, errors.changed) : r.fulfill({ status: 204 })) : send(r, errors.answered)),
  });
  await page.goto(`${CUSTOMER}/account/inquiries?tab=products`);
  const rows = page.getByRole("tabpanel", { name: "Product questions" }).getByRole("article");
  await expect(rows).toHaveCount(3);
  await expect(rows.nth(1)).toContainText("Only you can see this.");
  await expect(rows.nth(1).getByRole("button")).toHaveCount(0);
  await expect(rows.nth(2)).toContainText("This question isn't visible to other customers.");
  await clean(page);
  await rows.nth(0).getByRole("button", { name: "Edit" }).click();
  const d = page.getByRole("dialog", { name: "Edit your question" });
  await d.getByLabel("Your question (required)").fill("Is L right?");
  const before = lists;
  await d.getByRole("button", { name: "Save" }).click();
  await expect(d.getByRole("alert")).toHaveText("This question was changed in another window.");
  await expect(d.getByLabel("Your question (required)")).toHaveValue("Is L right?");
  await expect.poll(() => lists).toBeGreaterThan(before);
  await d.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Your changes are saved.")).toBeVisible();
  expect(puts[0]).toEqual({ type: "SIZE", body: "Is L right?", secret: false, rowVersion: 0 });
  expect(puts[1]).toMatchObject({ rowVersion: 1 });
  await rows.nth(0).getByRole("button", { name: "Delete" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Delete" }).click();
  await expect(page.getByRole("dialog").getByRole("alert")).toHaveText("This question has already been answered.");
});

test("[가짜 응답] 탈퇴 화면: 답을 기다리는 문의가 있으면 알린다. 못 읽어도 화면은 열린다", async ({ page }) => {
  let ok = true;
  await member(page, { "/api/members/me/login-methods": (r) => json(r, []), "/api/members/me/inquiries/summary": (r) => (ok ? json(r, summary) : json(r, {}, 500)) });
  await page.goto(`${CUSTOMER}/account/delete`);
  await expect(page.getByText("You have 2 questions waiting for a reply.")).toBeVisible();
  ok = false;
  await page.reload();
  await expect(page.getByRole("button", { name: "Delete account" })).toBeVisible();
  await expect(page.getByText("waiting for a reply")).toHaveCount(0);
});
