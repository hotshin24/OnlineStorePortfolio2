import { join } from "node:path";
import { expect, test, type Locator, type Page } from "@playwright/test";
import { CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { signedIn } from "../../lib/member";

// HX-27의 실제 서버 화면 시험 (12번): 고객의 글을 서버가 읽어 낸 출처, 뺀 조건, 거르지 못한 것이 화면까지 오는가.
// 가짜 모델의 대본(scripts/fake-l2.json)은 고객이 뺀 가격을 다시 넣고, 사진 검색에서는 색과 가격을 빠뜨린다. 실제 모델은 보지 않는다
if (process.env.AI_L2?.includes("PRODUCT_FINDER") && process.env.AI_L2.includes("IMAGE_PRODUCT_FINDER")) {
  test.beforeAll(() => startAgents("PRODUCT_FINDER", "IMAGE_PRODUCT_FINDER"));
  const drawer = (page: Page) => page.getByRole("dialog", { name: "Shopping assistant" });
  const applied = (art: Locator) => art.getByRole("list", { name: "What we looked for" }).getByRole("listitem");
  const nos = (art: Locator) => art.locator("li a[href^='/products/']").evaluateAll((l) => [...new Set(l.map((a) => a.getAttribute("href")!.split(/[/?]/)[2]))]);
  const price = (no: string) => Math.min(...sql(`SELECT COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) FROM PRD_STYLE s JOIN PRD_STYLE_COLOR c USING (STYLE_ID) WHERE s.STYLE_NO='${no.replace(/\W/g, "")}'`).map(([p]) => Number(p)));

  test("L2 상품 찾기: 적용한 조건의 출처와 거르지 못한 것이 보이고, 빼 달라고 한 가격은 모델이 다시 넣어도 빠진 것으로 보인다", async ({ page }) => {
    test.setTimeout(240_000);
    await signedIn(page);
    await page.goto(CUSTOMER);
    await page.getByRole("button", { name: "Ask", exact: true }).click();
    const d = drawer(page);
    const ask = async (q: string, n: number) => {
      await d.getByRole("textbox", { name: "Your question" }).fill(q);
      await d.getByRole("button", { name: "Send" }).click();
      await expect(d.getByRole("article", { name: "AI answer" })).toHaveCount(n, { timeout: 130_000 });
      return d.getByRole("article", { name: "AI answer" }).nth(n - 1);
    };
    const one = await ask("Show me women's waterproof coats under ₩2,000,000.", 1);
    await expect(applied(one).filter({ hasText: "Coat" })).toContainText("from your message");
    await expect(applied(one).filter({ hasText: "2,000,000" })).toContainText("from your message");
    await expect(one).toContainText(/We couldn.t filter by: Function/);
    await expect(one).not.toContainText("Removed:");
    for (const no of await nos(one)) expect(price(no), no).toBeLessThan(2_000_000);
    await page.screenshot({ path: test.info().outputPath("said_1.png") });

    const two = await ask("Forget the price limit for these coats.", 2);
    await expect(two.getByText(/^Removed:/)).toContainText("2,000,000");
    await expect(applied(two).filter({ hasText: "2,000,000" })).toHaveCount(0);
    await expect(applied(two).filter({ hasText: "Coat" })).toHaveCount(1);   // 빼 달라고 하지 않은 것은 그대로
    await page.screenshot({ path: test.info().outputPath("said_2.png") });
  });

  test("L2 사진 검색: 모델이 빠뜨린 글의 색과 가격이 글의 조건으로, 종류는 사진의 조건으로 보인다", async ({ page }) => {
    test.setTimeout(180_000);
    await signedIn(page);
    await page.goto(CUSTOMER);
    await page.getByRole("button", { name: "Ask", exact: true }).click();
    const d = drawer(page);
    const chooser = page.waitForEvent("filechooser");
    await d.getByRole("button", { name: "Search with a photo" }).click();
    await (await chooser).setFiles(join(__dirname, "../../mock/photo-gps.jpg"));
    await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");
    await d.getByRole("checkbox", { name: /I agree to send/ }).check();
    await d.getByLabel(/Add a detail/).fill("in beige under ₩2,000,000");
    await d.getByRole("button", { name: "Send and find" }).click();
    const art = d.getByRole("article", { name: "AI answer" });
    await expect(art).toBeVisible({ timeout: 130_000 });
    await expect(applied(art).filter({ hasText: "Coat" })).toContainText("from your photo");
    await expect(applied(art).filter({ hasText: "Beige" })).toContainText("from your message");
    await expect(applied(art).filter({ hasText: "2,000,000" })).toContainText("from your message");
    for (const no of await nos(art)) expect(price(no), no).toBeLessThan(2_000_000);
    await page.screenshot({ path: test.info().outputPath("said_photo.png") });
  });
}
