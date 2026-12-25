import { expect, test, type Browser, type BrowserContext, type Locator, type Page } from "@playwright/test";
import { appendFileSync, mkdirSync } from "node:fs";
import { adminLoginAt, type AdminApi } from "./adminApi";
import { startAgents } from "../lib/l2agents";
import { newMember } from "../lib/member";
import { openStudio, ready, submitLogin } from "../lib/ui";

// 발표 예비 녹화 (docs/발표환경_점검표와_비상대응.md 4장의 흐름 여섯). 흐름 하나 = 영상 하나 + 사진 여러 장.
// 비밀번호 칸은 화면에서 점으로만 보이고, 관리자 로그인은 녹화 밖에서 한다. 준비(배송지, 두 번째 회원, 서면 교부)도 녹화 밖에서.
const CUSTOMER = process.env.PRESENT_CUSTOMER ?? "http://localhost:3001";
const ADMIN = process.env.PRESENT_ADMIN ?? "http://localhost:5173";
const OUT = process.env.PRESENT_OUT ?? "present-out";
const A = { email: "demo@monowave.test", password: "Demo1234!" };
const REASON = () => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "ORDER_DELIVERY", desc: "" }));
const SIZE = { PC: { width: 1280, height: 800 }, 모바일: { width: 390, height: 844 } };
const TODAY = new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Seoul" });   // 2026-12-27
type Size = keyof typeof SIZE;

let orderNo = "";          // 흐름 1(PC)이 만든 주문. 흐름 2와 4가 이어 쓴다
let admin: AdminApi | undefined;

test.describe.configure({ mode: "default" });
test.beforeAll(() => mkdirSync(OUT, { recursive: true }));
test.afterAll(async () => { await admin?.close(); });

const adminApi = async () => (admin ??= await adminLoginAt(ADMIN, "admin.root", "Admin1234!"));
const pause = (page: Page, ms = 1200) => page.waitForTimeout(ms);   // 보는 사람이 읽을 틈

const top = (page: Page) => page.evaluate(() => window.scrollTo({ top: 0 }));

/** 창 하나를 녹화하며 돈다. 끝까지 갔을 때만 "됨"으로 목록에 적는다 */
async function record(browser: Browser, name: string, size: Size, base: string, run: (page: Page, shot: (what: string) => Promise<void>) => Promise<void>, state?: Awaited<ReturnType<BrowserContext["storageState"]>>, before?: (c: BrowserContext) => Promise<unknown>) {
  const context = await browser.newContext({
    baseURL: base, viewport: SIZE[size], recordVideo: { dir: `${OUT}/.pw`, size: SIZE[size] }, storageState: state, deviceScaleFactor: 2,
    ...(size === "모바일" ? { isMobile: true, hasTouch: true } : {}),
  });
  await before?.(context);
  const page = await context.newPage();
  let n = 0, done = false;
  const shot = async (what: string) => { await pause(page, 600); await page.screenshot({ path: `${OUT}/${name}_${size}_${String(++n).padStart(2, "0")}_${what}.png` }); };
  try { await run(page, shot); await pause(page, 1500); done = true; } finally {
    const video = page.video();
    await context.close();
    await video?.saveAs(`${OUT}/${name}_${size}${done ? "" : "_중간에_멈춤"}.webm`);
    appendFileSync(`${OUT}/목록.txt`, `${name} ${size}: ${done ? "됨" : "멈춤, 쓰지 않음"} | 찍은 때 ${new Date().toLocaleString("ko-KR", { timeZone: "Asia/Seoul" })} | 커밋 ${process.env.PRESENT_COMMIT ?? "적지 않음"}${name.includes("AI") ? " | AI는 시험용 답(가짜 모델)" : ""}\n`);
  }
}

async function signInOnScreen(page: Page, m: { email: string; password: string }) {
  await page.goto("/login");
  await ready(page);
  await submitLogin(page, m.email, m.password, page.getByRole("main"));
  await expect(page.getByRole("navigation", { name: "Account and bag" }).getByRole("link", { name: "Account" })).toBeVisible();
}

/** 데모 회원에게 기본 배송지가 없으면 하나 만든다. 우편번호 찾기는 인터넷이 있어야 열리므로 녹화에서는 저장한 배송지를 쓴다 */
async function ensureAddress(browser: Browser) {
  const c = await browser.newContext({ baseURL: CUSTOMER });
  try {
    const l = await c.request.post("/api/members/login", { headers: { "X-Sales-Channel": "PC" }, data: { ...A, deviceIdentifier: `present-${Date.now()}` } });
    expect(l.ok(), `데모 회원 로그인 ${l.status()}`).toBe(true);
    const headers = { "X-Sales-Channel": "PC", Authorization: `Bearer ${(await l.json()).accessToken}` };
    const book = await (await c.request.get("/api/members/me/addresses", { headers })).json();
    if (book.items.length) return;
    const r = await c.request.post("/api/members/me/addresses", { headers, data: {
      aliasNm: "Home", recipientNm: "김지은", recipientPhone: "01012340001", postalCode: "06236", roadAddr: "서울 강남구 테헤란로 152", lotNumberAddr: "서울 강남구 역삼동 737",
      detailAddress: "10층", deliveryPlaceCd: "DOOR", entranceAccessMethodCd: "FREE_ACCESS", legalDongCd: "1168010100", makeDefault: true } });
    expect(r.ok(), `배송지 만들기 ${r.status()} ${await r.text()}`).toBe(true);
  } finally { await c.close(); }
}

const step = (page: Page, name: string): Locator => page.getByRole("region", { name: "출고 작업" }).getByRole("button", { name, exact: true });
const ok = async (page: Page, title: string, text: string) => {
  const d = page.getByRole("dialog", { name: title });
  await pause(page);
  await d.getByRole("button", { name: text, exact: true }).click();
  await expect(d).toBeHidden();
};

for (const size of ["PC", "모바일"] as const)
  test(`흐름 1 고객 주문 ${size}`, async ({ browser }) => {
    await ensureAddress(browser);
    await record(browser, "1_고객주문", size, CUSTOMER, async (page, shot) => {
      await signInOnScreen(page, A);
      await page.goto("/");
      await shot("메인");
      await page.goto("/category/OUTER");
      await shot("목록");
      const card = page.locator("main li a[href^='/products/']").first();
      await card.scrollIntoViewIfNeeded();
      await page.goto((await card.getAttribute("href"))!);
      const buy = page.getByRole("region", { name: "Purchase options" }).filter({ has: page.getByRole("group", { name: "Size" }) });
      await ready(page);
      await shot("상품");
      await buy.getByRole("group", { name: "Size" }).getByRole("button", { disabled: false }).first().click();
      await buy.getByRole("button", { name: "Add to Bag" }).click();
      const drawer = page.locator("dialog[open]").filter({ hasText: "My Bag" });
      await expect(drawer).toBeVisible();
      await shot("장바구니");
      await drawer.getByRole("link", { name: "View Bag" }).click();
      await page.getByRole("link", { name: "Proceed to secure checkout" }).click();
      await expect(page.getByRole("heading", { name: "Checkout" })).toBeVisible();
      await expect(page.getByLabel("Zip code*")).not.toHaveValue("");
      await shot("배송지");
      await page.getByRole("button", { name: "Continue" }).click();
      await page.getByLabel(/I have checked the items/).check();
      await page.getByLabel(/I agree to the Terms of Service/).check();
      await page.getByText("Payment method").first().evaluate((e) => window.scrollTo({ top: e.getBoundingClientRect().top + scrollY - 160 }));
      await shot("결제수단");
      await page.getByRole("button", { name: /Pay now/ }).click();
      const pg = page.locator("dialog[open]").filter({ hasText: "Demo PG" });
      await expect(pg).toBeVisible();
      await shot("데모결제");
      await pg.getByRole("button", { name: /^Pay / }).click();
      await expect(page.getByText("Thank you!")).toBeVisible();
      await top(page);
      await shot("완료");
      const no = (await page.getByText(/\d{8}-[A-Z0-9]{6}/).first().textContent())!.match(/\d{8}-[A-Z0-9]{6}/)![0];
      if (size === "PC") orderNo = no;
      await page.goto(`/account/orders/${no}`);
      await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
      await shot("주문상세");
    });
  });

for (const size of ["PC", "모바일"] as const)
  test(`흐름 3 AI STUDIO ${size}`, async ({ browser }) => {
    if (process.env.PRESENT_SERVE === "1") await startAgents("PRODUCT_FINDER");   // 시연 사이트에서는 1번이 미리 사용을 시작해 둔다
    await record(browser, `3_AI_STUDIO_가짜모델_${TODAY}`, size, CUSTOMER, async (page, shot) => {
      await signInOnScreen(page, A);
      await page.goto("/");
      await page.getByRole("link", { name: "AI STUDIO", exact: true }).click();
      await expect(page.getByRole("main").getByRole("button", { name: "Find products", exact: true })).toBeEnabled();
      await shot("허브");
      await openStudio(page);
      const d = page.getByRole("dialog", { name: "AI Studio" });
      await d.getByRole("textbox", { name: "Your question" }).pressSequentially("Show me women's coats under ₩2,000,000.", { delay: 20 });
      await shot("질문");
      await d.getByRole("button", { name: "Send" }).click();
      const answer = d.getByRole("article", { name: "AI answer" }).first();
      await expect(answer).toBeVisible({ timeout: 120_000 });
      await expect(answer.getByText("Test answer (not a real AI)")).toBeVisible();   // 시험용 답 표지가 사진에 있어야 한다
      await shot("답");
      await answer.locator("ol h3 a").first().evaluate((e) => e.scrollIntoView({ block: "start" }));
      await shot("상품카드");
    });
  });

test("흐름 6 계정 바꾸기 PC", async ({ browser }) => {
  const c = await browser.newContext({ baseURL: CUSTOMER });
  const b = await newMember(c.request);
  await c.close();
  await record(browser, "6_계정바꾸기", "PC", CUSTOMER, async (page, shot) => {
    const bar = page.getByRole("navigation", { name: "Account and bag" });
    const mine = page.getByText(/김지은|지은코디|de\*+@monowave\.test|M4821097365/);   // 이메일은 화면에서 가려 보인다
    await signInOnScreen(page, A);
    await page.goto("/account");
    await expect(mine.first()).toBeVisible();
    await shot("A의_내정보");
    await page.goto("/account/orders");
    await expect(page.getByRole("main").getByRole("link").filter({ hasText: /\d{8}-/ }).first()).toBeVisible();
    await shot("A의_주문");
    const opened = page.waitForEvent("load");
    await bar.getByRole("button", { name: "Sign out" }).click();
    await opened;
    await expect(bar.getByRole("link", { name: "Sign in" })).toBeVisible();
    await shot("로그아웃");
    await page.evaluate(() => history.back());
    await pause(page, 2500);
    await expect(mine).toHaveCount(0);
    await shot("뒤로가기");
    await signInOnScreen(page, b);
    await page.goto("/account");
    await expect(page.getByText(b.memberNo).first()).toBeVisible();
    await expect(mine).toHaveCount(0);
    await shot("B의_내정보");
    await page.goto("/account/orders");
    await pause(page, 2000);
    await expect(page.getByRole("main").getByText(/\d{8}-[A-Z0-9]{6}/)).toHaveCount(0);
    await shot("B의_주문");
  });
});

test("흐름 5 관제센터와 매일 검증 PC", async ({ browser }) => {
  const api = await adminApi();
  await record(browser, "5_관제센터", "PC", ADMIN, async (page, shot) => {
    await page.goto("/");
    await page.getByRole("navigation", { name: "관리자 메뉴" }).getByRole("link", { name: "관제센터", exact: true }).click();
    for (const tab of ["AI", "시스템", "무결성", "저장 공간"]) {
      await page.getByRole("navigation", { name: "관제센터" }).getByRole("link", { name: tab, exact: true }).click();
      await expect(page.getByText(/(답한|잰|읽은) 때 \d{2}:\d{2}:\d{2}/).first()).toBeVisible();
      await shot(tab.replace(" ", ""));
    }
    await page.goto("/batches");
    await expect(page.getByText("ORD_DAILY_CHECK").first()).toBeVisible();
    await page.getByText("ORD_DAILY_CHECK").first().click();
    await shot("매일검증");
  }, await api.state(), (c) => c.addInitScript(REASON));
});

test("흐름 2 관리자가 그 주문을 봄 PC", async ({ browser }) => {
  const api = await adminApi();
  const no = orderNo || (await api.latestOrder());
  await record(browser, "2_관리자주문", "PC", ADMIN, async (page, shot) => {
    await page.goto("/orders");
    await page.getByRole("textbox", { name: "주문번호" }).fill(no);
    await page.getByRole("button", { name: "검색" }).click();
    const row = page.getByRole("row", { name: new RegExp(no) });
    await expect(row).toBeVisible();
    await shot("주문목록");
    await row.getByRole("link", { name: no }).click();
    await expect(page.getByRole("heading", { level: 1 })).toContainText(no);
    await shot("주문상세");
    const pay = page.locator("main a[href^='/payments/']").first();
    await pay.scrollIntoViewIfNeeded();
    await pay.click();
    await expect(page).toHaveURL(/\/payments\//);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await top(page);
    await shot("결제");
    await page.goto("/stocks");
    await expect(page.getByRole("row").nth(1)).toBeVisible();
    await shot("재고");
    await page.goto("/");
    await pause(page, 5000);   // 오늘 숫자는 원천에서 세어 늦게 뜬다
    await shot("홈");
  }, await api.state(), (c) => c.addInitScript(REASON));
});

test("흐름 4 출고 한 건 PC", async ({ browser }) => {
  const api = await adminApi();
  const no = orderNo || (await api.latestOrder());
  await api.issueContract(no);   // 작업 지시는 계약 서면이 고객에게 간 뒤에만 된다. 결과를 묻기까지 몇 분 걸려 녹화 밖에서 기다린다
  const req = await api.requestIdOf(no);
  await record(browser, "4_출고", "PC", ADMIN, async (page, shot) => {
    const waybills = page.getByRole("region", { name: "출고·운송장" });
    await page.goto(`/shipments/${req}`);
    await expect(page.getByRole("heading", { level: 1 })).toContainText("출고 대기");
    await shot("출고대기");
    await step(page, "작업 지시").click();
    await ok(page, "작업 지시", "작업 지시");
    await step(page, "출고 생성·첫 박스").click();
    const box = page.getByRole("dialog", { name: "출고 생성 · 첫 박스 송장 발번" });
    await box.getByRole("combobox", { name: "박스 크기 (실제 쓴 박스)" }).click();
    await page.locator("[role=option][data-value=MEDIUM]").click();
    await shot("첫박스");
    await ok(page, "출고 생성 · 첫 박스 송장 발번", "출고 생성 · 송장 발번");
    await waybills.getByRole("button", { name: "포장 확인" }).click();
    await ok(page, "포장 확인", "포장 확인");
    await step(page, "출발 확정").click();
    await ok(page, "출발 확정", "출발 확정");
    await expect(page.getByRole("heading", { level: 1 })).toContainText("출고 완료");
    await shot("출고완료");
    await waybills.getByRole("button", { name: "배송 완료 입력" }).click();
    await page.getByRole("dialog", { name: "배송 완료 입력" }).getByRole("textbox").last().fill("택배사 조회로 확인");
    await ok(page, "배송 완료 입력", "배송 완료");
    await expect(waybills.getByRole("row").nth(1)).toContainText("배송 완료");
    await shot("배송완료");
  }, await api.state(), (c) => c.addInitScript(REASON));
});
