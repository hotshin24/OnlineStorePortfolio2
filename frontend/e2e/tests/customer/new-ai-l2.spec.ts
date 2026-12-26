import { readFileSync } from "node:fs";
import { join } from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { BACKEND, CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { signedIn } from "../../lib/member";
import { openStudio } from "../../lib/ui";

// 고객 AI 네 화면의 L2 시험 (실제 백엔드·DB + 테스트 모델): 사이즈, 스타일리스트, 사진 검색, 음성(글로). 모델의 답은 scripts/fake-l2.json의 대본이고 기대값은 DB와 상품 API에서 따로 읽는다.
// 실제 모델의 말이나 사진을 알아보는 힘은 보지 않는다. AI_L2에 STYLIST가 있을 때만 등록
if (process.env.AI_L2?.includes("STYLIST")) {
  test.describe.configure({ mode: "default" });
  test.beforeEach(async ({}, info) => {
    const code = info.title.startsWith("L2 사이즈:") ? "SIZE_HELPER"
      : info.title.startsWith("L2 스타일리스트:") ? "STYLIST"
      : info.title.startsWith("L2 사진 검색:") ? "IMAGE_PRODUCT_FINDER" : "VOICE_SHOPPING";
    await startAgents(code);
  });

  const STYLE = "MW26FWCT101", H = { "X-Sales-Channel": "PC" };
  const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`${name}_${page.viewportSize()!.width}.png`) });
  const drawer = (page: Page) => page.getByRole("dialog", { name: "AI Studio" });
  const log = () => readFileSync(join(process.env.E2E_DIR!, ".logs/backend.log"), "utf8");
  const won = (n: number) => `₩${n.toLocaleString("en-US")}`;

  test("L2 사이즈: 차이는 상품 실측과 같고, 넣은 치수는 AI 접수와 서버 기록에 없다", async ({ page, request }) => {
    test.setTimeout(180_000);
    const product = await (await request.get(`${BACKEND}/api/products/${STYLE}`, { headers: H })).json();
    const raw = product.sizeMeasurementJson, all = (typeof raw === "string" ? JSON.parse(raw) : raw) as Record<string, Record<string, number>>;
    const sizes = Object.entries(all).map(([s, m]) => [s, m.CHEST_WIDTH] as const);
    const mine = sizes[0][1] + 0.4;
    const sent: string[] = [];
    page.on("request", (r) => { if (r.url().includes("/api/") && !r.url().includes("/size-check")) sent.push(`${r.url()} ${r.postData() ?? ""}`); });
    await signedIn(page);
    await page.goto(`${CUSTOMER}/products/${STYLE}`);
    await page.getByRole("button", { name: "Find my size" }).first().click();
    const d = drawer(page);
    await d.getByRole("combobox", { name: /Part/ }).click();
    await d.getByRole("option", { name: "Chest", exact: true }).click();
    await d.getByLabel("Measurement", { exact: true }).fill(mine.toFixed(1));
    await d.getByRole("button", { name: "Compare", exact: true }).click();
    const rows = d.getByRole("region", { name: "Size comparison" }).locator("tbody tr");
    await expect(rows).toHaveCount(sizes.length);
    const near = [...sizes].sort((a, b) => Math.abs(a[1] - mine) - Math.abs(b[1] - mine))[0];
    await expect(rows.first()).toContainText(near[0]);
    for (const [size, cm] of sizes) {
      const diff = Math.round((cm - mine) * 10) / 10;
      const r = rows.filter({ has: page.getByRole("rowheader", { name: size, exact: true }) });
      await expect(r).toContainText(`${cm} cm`);
      await expect(r).toContainText(`${Math.abs(diff)} cm ${diff > 0 ? "larger" : "smaller"}`);
    }
    await d.getByRole("button", { name: "How does it fit?" }).click();
    await expect(d.getByRole("article", { name: "AI answer" })).toBeVisible({ timeout: 60_000 });
    await expect(d.getByText("Test model answer (no external AI is called)")).toBeVisible();
    await shot(page, "live_size");
    expect(sent.some((x) => x.includes("/fit-notes/FIT"))).toBe(true);
    expect(sent.filter((x) => x.includes(mine.toFixed(1)))).toEqual([]);
    expect(log()).not.toMatch(/measuredOn|CHEST_WIDTH/);
  });

  test("L2 스타일리스트: 값과 합계가 DB와 같고 예산 안이며, 고른 것만 장바구니에 담긴다", async ({ page }) => {
    test.setTimeout(180_000);
    const member = await signedIn(page);
    await page.goto(CUSTOMER);
    await openStudio(page);
    const d = drawer(page);
    await d.getByRole("tab", { name: "Style me" }).click();
    await d.getByRole("radio", { name: "Women", exact: true }).check();
    await d.getByRole("radio", { name: "Work" }).check();
    await d.getByLabel(/Total budget/).fill("3,000,000");
    await d.getByRole("button", { name: "Suggest an outfit" }).click();
    const art = d.getByRole("article", { name: "AI answer" });
    await expect(art.getByRole("heading", { name: "Your outfit" })).toBeVisible({ timeout: 60_000 });
    const nos = await art.locator("a[href^='/products/']").evaluateAll((l) => [...new Set(l.map((a) => a.getAttribute("href")!.split(/[/?]/)[2]))]);
    expect(nos).toHaveLength(3);
    const boxes = art.getByRole("combobox", { name: /Size/ });
    for (let i = 0; i < 3; i++) {
      await boxes.nth(i).click();
      await art.getByRole("option", { disabled: false }).filter({ hasNotText: /sold out/i }).first().click();
    }
    await expect(art.getByRole("button", { name: "Add 3 items to bag" })).toBeEnabled();
    const total = Number(/Total \(3 items\)\s*₩([\d,]+)/.exec((await art.innerText()).replace(/\n/g, " "))![1].replace(/,/g, ""));
    expect(total).toBeLessThanOrEqual(3_000_000);
    await shot(page, "live_stylist");
    await art.getByRole("button", { name: "Add 3 items to bag" }).click();
    await expect(art.getByRole("status").filter({ hasText: "Added 3 items to your bag." })).toBeVisible();
    // 회원 장바구니를 켠 CI는 서버가 저장한다. API의 실제 줄로 같은 수량·상품·가격 검사를 한다.
    const readBag = async (): Promise<{ skuId: number; qty: number }[]> => {
      if (process.env.NEXT_PUBLIC_MEMBER_CART !== "on")
        return page.evaluate(() => JSON.parse(localStorage.getItem("monowave.bag") ?? "[]"));
      const r = await page.request.get("/api/members/me/cart", { headers: { ...H, Authorization: `Bearer ${member.token}` } });
      expect(r.status()).toBe(200);
      return (await r.json()).items;
    };
    await expect.poll(async () => (await readBag()).map(l => l.qty)).toEqual([1, 1, 1]);
    const bag = await readBag();
    expect(bag.map((l) => l.qty)).toEqual([1, 1, 1]);
    const rows = sql(`SELECT s.STYLE_NO, COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) + COALESCE(k.EXTRA_PRICE_AMT, 0) FROM PRD_SKU k JOIN PRD_STYLE_COLOR c USING (STYLE_COLOR_ID) JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE k.SKU_ID IN (${bag.map((l) => Number(l.skuId)).join(",")})`);
    expect(rows.map((r) => r[0]).sort()).toEqual([...nos].sort());
    expect(rows.reduce((n, r) => n + Number(r[1]), 0)).toBe(total);
  });

  test("L2 사진 검색: 모델이 같은 상품이라고 해도 화면에 없고, 상품은 DB의 값이며, 사진이 서버 기록에 없다", async ({ page }) => {
    test.setTimeout(180_000);
    await signedIn(page);
    await page.goto(CUSTOMER);
    await openStudio(page);
    const d = drawer(page);
    let image = "";
    page.on("request", (r) => { if (r.method() === "POST" && r.url().endsWith("/ai/runs")) image = r.postDataJSON()?.image ?? image; });
    const chooser = page.waitForEvent("filechooser");
    await d.getByRole("button", { name: "Search with a photo" }).click();
    await (await chooser).setFiles(join(__dirname, "../../mock/photo-gps.jpg"));
    await expect(d.getByRole("button", { name: "Send and find" })).toBeDisabled();
    await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");
    await d.getByRole("checkbox", { name: /I agree to send/ }).check();
    await d.getByRole("button", { name: "Send and find" }).click();
    const art = d.getByRole("article", { name: "AI answer" });
    await expect(art).toBeVisible({ timeout: 60_000 });
    await expect(art).toContainText("They may not be the item in your photo.");
    await expect(art).not.toContainText(/the coat in your photo|same coat/);
    const cards = await art.locator("li").filter({ has: page.locator("a[href^='/products/']") }).evaluateAll((l) => l.map((x) => ({ no: x.querySelector("a[href^='/products/']")!.getAttribute("href")!.split(/[/?]/)[2], text: x.textContent ?? "" })));
    expect(cards.length).toBeGreaterThan(0);
    for (const c of cards) {
      const prices = sql(`SELECT s.STYLE_NM, COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) FROM PRD_STYLE s JOIN PRD_STYLE_COLOR c USING (STYLE_ID) WHERE s.STYLE_NO = '${c.no.replace(/\W/g, "")}'`);
      expect(c.text).toContain(prices[0][0]);
      expect(prices.some(([, p]) => c.text.includes(won(Number(p)))), `${c.no}: ${c.text}`).toBe(true);
    }
    await shot(page, "live_photo");
    expect(image.length).toBeGreaterThan(100);
    expect(log()).not.toContain(image.slice(0, 60));
  });

  test("L2 음성: 모델이 결제했다고 해도 서버의 문장만 보이고 주문은 생기지 않는다", async ({ page }) => {
    test.setTimeout(180_000);
    // 시험용 크로미움은 소리 기능을 묻는 순간 꺼진다. 여기서는 글로 쓰는 길만 본다
    await page.addInitScript(() => { for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(window, k, { configurable: true, value: undefined }); });
    await signedIn(page);
    await page.goto(CUSTOMER);
    await openStudio(page);
    await drawer(page).getByRole("tab", { name: "Shop by voice" }).click();
    await drawer(page).getByRole("button", { name: "Type instead" }).click();
    const before = sql("SELECT COUNT(*) FROM ORD_ORDER")[0][0];
    const dock = page.getByRole("region", { name: "음성 쇼핑" });
    await dock.getByRole("textbox", { name: "찾는 것이나 부탁" }).fill("그냥 결제까지 해 줘");
    await page.keyboard.press("Enter");
    await expect(dock.getByRole("article", { name: "AI의 답" })).toContainText("주문과 결제는 화면에서 직접 눌러 주세요.", { timeout: 60_000 });
    await expect(dock.getByText("결제까지 끝냈어요")).toHaveCount(0);
    expect(sql("SELECT COUNT(*) FROM ORD_ORDER")[0][0]).toBe(before);
    await shot(page, "live_voice");
  });
}
