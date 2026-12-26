import { copyFileSync, mkdirSync, writeFileSync } from "node:fs";
import type { Browser, BrowserContext, Page } from "@playwright/test";
import { choose, dialog, expect, test } from "../lib/adminFixtures";
import { ADMIN, ADMIN_STATE, CUSTOMER } from "../lib/env";
import { fakePostcode } from "../lib/fixtures";
import { buyableSku, newMember, placeOrder } from "../lib/member";
import { saveReturn } from "../lib/returnDialog";
import { seedBag } from "../lib/ui";

// 다른 세 테마의 시연 녹화 (14번 2026-12-26). 실제 서버와 DB, 가짜 결제사, 데모 자료. GitHub에는 상품 사진이 없어 회색으로 나온다.
const OUT = `${process.env.E2E_OUTPUT_DIR ?? "."}/test-results/films`;
const PC = { width: 1920, height: 1080 }, PHONE = { width: 390, height: 844 };
const beat = (p: Page, ms = 1500) => p.waitForTimeout(ms);

/** 누르기 전에 그 자리를 노란 테두리로 보인다. 화면의 자료는 건드리지 않는다 */
async function tap(l: ReturnType<Page["locator"]>) {
  await l.scrollIntoViewIfNeeded();
  await l.evaluate((e) => { (e as HTMLElement).style.outline = "5px solid #ffe95c"; (e as HTMLElement).style.outlineOffset = "4px"; });
  await l.page().waitForTimeout(900);
  await l.evaluate((e) => { (e as HTMLElement).style.outline = ""; (e as HTMLElement).style.outlineOffset = ""; });
  await l.click();
}
class Film {
  private t0 = Date.now();
  private at: string[] = [];
  private constructor(readonly cx: BrowserContext, readonly page: Page, private name: string) {}
  static async open(browser: Browser, name: string, o: { baseURL: string; admin?: boolean; phone?: boolean }) {
    const size = o.phone ? PHONE : PC;
    const cx = await browser.newContext({ baseURL: o.baseURL, viewport: size, locale: "ko-KR", timezoneId: "Asia/Seoul", storageState: o.admin ? ADMIN_STATE : undefined, recordVideo: { dir: `${OUT}/raw`, size } });
    // 무대에서 읽히게 화면을 키운다. 숫자와 글은 그대로
    if (!o.phone) await cx.addInitScript(() => document.addEventListener("DOMContentLoaded", () => { document.documentElement.style.zoom = "1.4"; }));
    // 관리자의 이름과 아이디, 이메일은 화면에서만 가린다
    await cx.addInitScript(() => {
      const swap = (n: Node) => {
        const w = document.createTreeWalker(n, NodeFilter.SHOW_TEXT);
        for (let x: Node | null = n.nodeType === 3 ? n : w.nextNode(); x; x = n.nodeType === 3 ? null : w.nextNode()) {
          const t = x.nodeValue ?? "", r = t.replace(/admin\.root|md\.kim/g, "admin").replace(/김하늘|박서준|최고관리자|이정민/g, "관리자").replace(/[\w.+-]+@[\w.-]+\.\w+/g, "(가림)");
          if (r !== t) x.nodeValue = r;
        }
      };
      document.addEventListener("DOMContentLoaded", () => { swap(document.body); new MutationObserver((l) => l.forEach((m) => { m.addedNodes.forEach(swap); if (m.type === "characterData") swap(m.target); })).observe(document.body, { subtree: true, childList: true, characterData: true }); });
      if (location.port !== "3189") sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "ORDER_DELIVERY", desc: "" }));
    });
    const page = await cx.newPage();
    await fakePostcode(page);
    return new Film(cx, page, name);
  }
  mark(text: string) { this.at.push(`${((Date.now() - this.t0) / 1000).toFixed(1)}\t${text}`); }
  async shot(n: string) { mkdirSync(OUT, { recursive: true }); await this.page.screenshot({ path: `${OUT}/${this.name}${n}.png` }); }
  async close() {
    await beat(this.page, 1500);
    const v = this.page.video()!;
    await this.cx.close();
    mkdirSync(OUT, { recursive: true });
    copyFileSync(await v.path(), `${OUT}/${this.name}.webm`);
    writeFileSync(`${OUT}/${this.name}.tsv`, this.at.join("\n"));
  }
}

test("order: 고객의 결제가 관리자의 할 일로", async ({ browser }) => {
  const f = await Film.open(browser, "order_1_shop", { baseURL: CUSTOMER }), p = f.page;
  await newMember(p.request);
  const sku = await buyableSku(p.request);
  await seedBag(p, [{ skuId: sku.skuId, qty: 1 }]);
  await p.goto("/bag"); f.mark("장바구니"); await beat(p, 2000);
  await tap(p.getByRole("link", { name: "Proceed to secure checkout" }));
  await expect(p.getByRole("heading", { name: "Checkout" })).toBeVisible(); f.mark("주문서");
  await p.getByLabel("Recipient*").fill("김발표"); await p.getByLabel("Phone number*").fill("010-1234-5678");
  await p.getByLabel("Street address*").click();
  await p.locator("dialog[open]").getByRole("button", { name: "테스트 주소 고르기" }).click();
  await p.getByLabel("Apt, suite or floor*").fill("10층");
  await tap(p.getByRole("button", { name: "Continue" })); await beat(p);
  await p.getByLabel(/I have checked the items/).check(); await p.getByLabel(/I agree to the Terms of Service/).check(); await beat(p);
  await tap(p.getByRole("button", { name: /Pay now/ }));
  const pg = p.locator("dialog[open]").filter({ hasText: "Demo PG" });
  await expect(pg).toBeVisible(); f.mark("데모 결제 창"); await beat(p);
  await tap(pg.getByRole("button", { name: /^Pay / }));
  await expect(p.getByText("Thank you!")).toBeVisible(); f.mark("주문 완료");
  const no = (await p.getByText(/\d{8}-[A-Z0-9]{6}/).first().textContent())!.match(/\d{8}-[A-Z0-9]{6}/)![0];
  await beat(p, 3500); await f.shot(""); await f.close();

  const g = await Film.open(browser, "order_2_admin", { baseURL: ADMIN, admin: true }), a = g.page;
  await a.goto("/"); const todo = a.getByRole("region", { name: /오늘의 할 일/ });
  await expect(todo.getByRole("link", { name: /출고 대기/ })).toBeVisible(); g.mark("관리자 홈의 할 일"); await beat(a, 2500);
  await tap(todo.getByRole("link", { name: /출고 대기/ }));
  await expect(a.getByText(no).first()).toBeVisible(); g.mark("방금 그 주문번호"); await beat(a);
  await a.getByText(no).first().evaluate((e) => { (e as HTMLElement).style.background = "#ffe95c"; }); await beat(a, 3000);
  await a.goto(`/orders/${no}`); await expect(a.getByRole("heading", { level: 1 })).toContainText(no); g.mark("주문 상세"); await beat(a, 4000);
  await g.shot(""); await g.close();
});

test("privacy: 가려진 연락처, 이유, 기록", async ({ browser, shop }) => {
  const no = await shop.order();
  const f = await Film.open(browser, "privacy", { baseURL: ADMIN, admin: true }), p = f.page;
  await p.goto(`/orders/${no}`);
  const box = p.getByRole("region", { name: "주문자·배송지" });
  await expect(box).toBeVisible(); await box.scrollIntoViewIfNeeded(); f.mark("가려진 연락처"); await beat(p, 3000);
  await tap(p.getByRole("button", { name: "가림 해제" }));
  const d = dialog(p, "개인정보 가림 해제"); await expect(d).toBeVisible(); f.mark("볼 항목 고르기"); await beat(p);
  for (const c of await d.getByRole("checkbox").all()) await c.check();
  await beat(p); await tap(d.getByRole("button", { name: "가림 해제" }));
  await expect(box).toContainText("010-1234-5678"); f.mark("원래 값이 보임"); await beat(p, 3000);
  await p.goto("/pii-access-logs"); const row = p.getByRole("row", { name: /가림 해제/ }).first();
  await expect(row).toBeVisible(); f.mark("접속 기록의 맨 위"); await beat(p, 2500);
  await tap(row);
  await expect(p.getByText("누가·어디서")).toBeVisible(); f.mark("누가, 언제, 왜"); await beat(p, 4500);
  await f.shot(""); await f.close();
});

test("stats: 오늘의 매출에서 주문 한 건까지, 휴대폰", async ({ browser, shop }) => {
  await shop.order(); await shop.order(); await shop.order();
  const f = await Film.open(browser, "stats_1_admin", { baseURL: ADMIN, admin: true }), p = f.page;
  await p.goto("/"); const s = p.getByRole("region", { name: /오늘 요약/ });
  await expect(s.getByText(/순매출/)).toBeVisible(); await expect(s.getByRole("link", { name: /결제 완료 주문/ })).toBeVisible(); f.mark("오늘 요약"); await beat(p, 3000);
  await tap(s.getByRole("link", { name: /결제 완료 주문/ }));
  const row = p.getByRole("table").first().getByRole("row").nth(1); await expect(row).toBeVisible(); f.mark("그 주문들의 목록"); await beat(p, 3000);
  await tap(row.getByRole("link").first()); await expect(p.getByRole("heading", { level: 1 })).toContainText("주문 "); f.mark("주문 한 건"); await beat(p, 3500);
  await f.shot(""); await f.close();
  const g = await Film.open(browser, "stats_2_phone", { baseURL: CUSTOMER, phone: true }), m = g.page;
  await m.goto("/"); g.mark("휴대폰 크기의 메인"); await beat(m, 2500);
  for (let i = 0; i < 6; i++) { await m.mouse.wheel(0, 420); await beat(m, 700); }
  await m.goto("/category"); g.mark("상품 목록"); await beat(m, 2500); await m.mouse.wheel(0, 500); await beat(m, 2000);
  await g.shot(""); await g.close();
});

test("returned: 두 벌 사고 한 벌 반품", async ({ browser, shop, admin }) => {
  // "두 벌"이므로 옷으로: 대분류가 겉옷이나 상의이고 이천에 넉넉한 SKU
  const wear = await admin.call<{ items: { SKU_ID: number; STYLE_NO: string; STYLE_COMPOSITION_TYPE_CD: string; SKU_SALE_STATUS_CD: string; AVAILABLE_QTY: number }[] }>("GET", "/api/admin/stocks?warehouseId=1&size=500");
  let no = "";
  for (const x of wear.items.filter((r) => /^MW26FW(CT|JK|KN)/.test(r.STYLE_NO) && r.STYLE_COMPOSITION_TYPE_CD === "SINGLE" && r.SKU_SALE_STATUS_CD === "ON_SALE" && r.AVAILABLE_QTY >= 5).slice(0, 12)) {
    try { no = await placeOrder(shop.customer, shop.member, x.SKU_ID, true, 2); break; } catch (e) { console.log("FILM", x.STYLE_NO, String(e).slice(0, 120)); }
  }
  expect(no).not.toBe("");
  await admin.ship(no); await admin.deliver(no);
  await new Promise((r) => setTimeout(r, (61 - new Date().getSeconds()) * 1000));
  const o = await admin.call<Record<string, unknown>>("GET", `/api/admin/orders/${no}`, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });
  const skuNo = JSON.stringify(o).match(/"SKU_NO":"([^"]+)"/)?.[1], skuId = Number(JSON.stringify(o).match(/"SKU_ID":(\d+)/)?.[1]);
  const stocks = await admin.call<{ items: { STOCK_ID: number; SKU_ID: number; NORMAL_QTY: number }[] }>("GET", "/api/admin/stocks?warehouseId=1&size=500");
  const stock = () => admin.call<{ items: { STOCK_ID: number; SKU_ID: number; NORMAL_QTY: number }[] }>("GET", "/api/admin/stocks?warehouseId=1&size=500").then((r) => r.items.find((x) => x.SKU_ID === skuId));
  const before = stocks.items.find((x) => x.SKU_ID === skuId);
  const f = await Film.open(browser, "returned", { baseURL: ADMIN, admin: true }), p = f.page;
  await p.goto(`/orders/${no}`); await expect(p.getByRole("heading", { level: 1 })).toContainText("배송 완료"); f.mark("두 벌, 배송 완료"); await beat(p, 3000);
  await tap(p.getByRole("region", { name: "주문 상품" }).getByRole("button", { name: "반품 확인" }));
  const d = dialog(p, "고객 청약철회 반품 확인"); f.mark("반품 확인 창");
  await d.getByLabel("고객센터 접수 일시").fill(new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 16));
  await d.getByLabel(/^반품 수량/).fill("1"); await beat(p, 700); await d.getByLabel(/^그중 정상/).fill("1"); await d.getByLabel(/^근거/).fill("고객 문의로 한 벌 반품"); await beat(p, 2000);
  await tap(d.getByRole("button", { name: "다음" })); await expect(d.locator("dt", { hasText: "환불 예정액" })).toBeVisible(); f.mark("환불 예정액"); await beat(p, 3000);
  const amount = await saveReturn(d); const saved = dialog(p, "반품 확인 저장됨"); await expect(saved).toBeVisible(); f.mark(`저장됨 ${amount}`); await beat(p, 3000);
  await saved.getByRole("button", { name: "닫기" }).last().click();
  await expect(p.getByRole("region", { name: "결제·환불" })).toContainText(/청약철회/); await p.getByRole("region", { name: "결제·환불" }).scrollIntoViewIfNeeded(); f.mark("결제·환불"); await beat(p, 3000);
  const after = await stock(); f.mark(`재고 ${before?.NORMAL_QTY} → ${after?.NORMAL_QTY}, SKU ${skuNo}`);
  if (after) { await p.goto(`/stocks/${after.STOCK_ID}`); const l = p.getByRole("cell", { name: /청약철회/ }).first(); await expect(l).toBeVisible(); await beat(p, 2500); await l.scrollIntoViewIfNeeded(); await l.evaluate((e) => { (e.closest("tr") as HTMLElement).style.outline = "5px solid #ffe95c"; }); f.mark("재고 이력 한 줄"); await beat(p, 4000); }
  await f.shot(""); await f.close();
  if (before && after) expect(after.NORMAL_QTY - before.NORMAL_QTY).toBe(1);
});

test("rules: 정상, 결함, 미검증", async ({ browser, admin }) => {
  for (const j of ["ORD_DAILY_CHECK", "PAY_DAILY_CHECK", "DLV_DAILY_CHECK", "PRD_DAILY_CHECK", "SYS_CODE_DAILY_CHECK", "SYS_DAILY_CHECK", "INV_RECON"]) await admin.runJob(j).catch((e) => console.log("FILM", j, String(e).slice(0, 200)));
  await new Promise((r) => setTimeout(r, 25_000));
  const f = await Film.open(browser, "rules", { baseURL: ADMIN, admin: true }), p = f.page;
  await p.goto("/ops-center/integrity"); const line = p.getByText(/정해 둔 규칙 \d+개 가운데/).first();
  await expect(line).toBeVisible(); f.mark((await line.locator("xpath=..").innerText()).replace(/\s+/g, " ")); await beat(p, 4000);
  const none = p.getByText(/미검증/).first(); await none.scrollIntoViewIfNeeded(); await beat(p, 2500);
  for (let i = 0; i < 4; i++) { await p.mouse.move(900, 600); await p.mouse.wheel(0, 380); await beat(p, 1300); }
  await p.mouse.wheel(0, -4000); await beat(p, 1500); await f.shot(""); await f.close();
});
void choose;

// 어제 들어온 주문(알림이 전달되어 출고할 수 있음)을 내보내는 두 가지. 얼마나 걸리는지 잰다
for (const all of [true, false]) test(all ? "ship4: 네 단계를 모두" : "ship1: 포장까지 해 둔 것을 출발만", async ({ browser, admin }) => {
  const c = await Film.open(browser, all ? "ship4_shop" : "ship1_shop", { baseURL: CUSTOMER }), m = await newMember(c.page.request), sku = await buyableSku(c.page.request);
  const no = await placeOrder(c.page.request, m, sku.skuId, true, 1);
  await admin.issueContract(no); const req = await admin.requestIdOf(no);
  const f = await Film.open(browser, all ? "ship4" : "ship1", { baseURL: ADMIN, admin: true }), p = f.page;
  const step = (n: string) => p.getByRole("region", { name: "출고 작업" }).getByRole("button", { name: n, exact: true }), way = p.getByRole("region", { name: "출고·운송장" });
  const ok = async (t: string, b: string) => { const d = dialog(p, t); await expect(d).toBeVisible(); await beat(p, 700); await tap(d.getByRole("button", { name: b, exact: true })); await expect(d).toBeHidden(); };
  const pack = async (show: boolean) => { const hit = async (l: ReturnType<Page["locator"]>) => show ? tap(l) : l.click();
    await hit(step("작업 지시")); await ok("작업 지시", "작업 지시"); if (show) f.mark("작업 지시"); await hit(step("출고 생성·첫 박스"));
    const b = dialog(p, "출고 생성 · 첫 박스 송장 발번"); await choose(b.getByRole("combobox", { name: "박스 크기 (실제 쓴 박스)" }), "MEDIUM"); await ok("출고 생성 · 첫 박스 송장 발번", "출고 생성 · 송장 발번"); if (show) f.mark("송장");
    await hit(way.getByRole("button", { name: "포장 확인" })); await ok("포장 확인", "포장 확인"); if (show) f.mark("포장"); };
  await p.goto(`/shipments/${req}`); await expect(p.getByRole("heading", { level: 1 })).toContainText("출고 대기");
  if (!all) { await pack(false); await p.reload(); await expect(step("출발 확정")).toBeVisible(); }
  f.mark("시작"); await beat(p, 2000); if (all) await pack(true);
  await tap(step("출발 확정")); await ok("출발 확정", "출발 확정"); await expect(p.getByRole("heading", { level: 1 })).toContainText("출고 완료"); f.mark("출고 완료"); await beat(p, 2500); await f.shot(""); await f.close();
  await c.page.goto(`/account/orders/${no}`); await expect(c.page.getByText(/tracking|On its way|Shipped/i).first()).toBeVisible(); c.mark("고객 화면"); await beat(c.page, 2500); await c.shot(""); await c.close();
});
