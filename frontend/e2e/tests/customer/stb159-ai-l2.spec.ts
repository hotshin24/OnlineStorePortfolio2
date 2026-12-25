import { readFileSync, writeFileSync } from "node:fs";
import { expect, test } from "@playwright/test";
import { CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { signedIn } from "../../lib/member";

// STB-159: 서버가 고객의 글에서 읽은 출처, 뺀 조건, 거르지 못한 것이 실제 화면까지 오는지 (실제 서버와 DB, 가짜 모델)
if (process.env.AI_L2) {
  test.beforeAll(() => startAgents("PRODUCT_FINDER"));
  test("출처, 뺀 조건, 거르지 못한 것이 화면에 나온다", async ({ page }) => {
    test.setTimeout(180_000);
    const f = process.env.SHOP_AI_FAKE_SCRIPT!, line = (contains: string, args: object) => ({ agent: "PRODUCT_FINDER", contains, tools: [{ name: "find_products", args }], reply: { text: "Here are some coats.", tables: [], links: [], checkPoints: [], drafts: [], sources: [], products: [] } });
    writeFileSync(f, JSON.stringify([line("beige filter", {}), line("wedding", { categories: "OUTER/COAT", colors: "BEIGE", priceBelow: 2000000 }), ...JSON.parse(readFileSync(f, "utf8"))]));
    await signedIn(page);
    await page.goto(CUSTOMER);
    await page.getByRole("button", { name: "Ask", exact: true }).click();
    const d = page.getByRole("dialog", { name: "Shopping assistant" }), arts = d.getByRole("article", { name: "AI answer" });
    const ask = async (q: string, n: number) => {
      await d.getByRole("textbox", { name: "Your question" }).fill(q);
      await d.getByRole("button", { name: "Send" }).click();
      await expect(arts).toHaveCount(n, { timeout: 60_000 });
      const t = (await arts.nth(n - 1).innerText()).replace(/\s+/g, " ");
      console.log(`STAGE|159-${n}|${t.slice(0, 700)}`);
      await arts.nth(n - 1).scrollIntoViewIfNeeded();
      await page.screenshot({ path: test.info().outputPath(`159_${n}.png`) });
      return arts.nth(n - 1);
    };
    const a = await ask("Show me a beige coat under ₩2,000,000 for a wedding.", 1), list = a.getByRole("list", { name: "What we looked for" });
    await expect(list).toContainText("Color: Beige (from your message)");
    await expect(list).toContainText("Price: Under ₩2,000,000 (from your message)");
    await expect(a.getByRole("note")).toContainText("Occasion");
    const b = await ask("Drop the beige filter.", 2);
    await expect(b.getByText(/^Removed:/)).toHaveText("Removed: Beige (from your message)");
    await expect(b.getByRole("list", { name: "What we looked for" })).not.toContainText("Beige");
    await expect(b.getByRole("list", { name: "What we looked for" })).toContainText("Price: Under ₩2,000,000 (from your message)");
  });
}
