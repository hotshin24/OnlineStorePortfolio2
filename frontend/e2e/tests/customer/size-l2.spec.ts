import { readFileSync } from "node:fs";
import { join } from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { BACKEND, CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { signedIn } from "../../lib/member";

// Find my size의 L2 시험 (실제 백엔드·DB + 가짜 모델). 네 화면이 함께 든 판은 new-ai-l2.spec.ts가 같은 것을 보므로, 그 파일이 들어오면 이 파일을 지운다.
// AI_L2에 SIZE_HELPER가 있을 때만 등록
if (process.env.AI_L2?.includes("SIZE_HELPER")) {
  test.beforeAll(() => startAgents("SIZE_HELPER"));

  const STYLE = "MW26FWCT101", H = { "X-Sales-Channel": "PC" };
  const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`${name}_${page.viewportSize()!.width}.png`) });
  const drawer = (page: Page) => page.getByRole("dialog", { name: "Shopping assistant" });
  const log = () => readFileSync(join(process.env.E2E_DIR!, ".logs/backend.log"), "utf8");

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
    await expect(d.getByText("Test answer (not a real AI)")).toBeVisible();
    await shot(page, "live_size");
    expect(sent.some((x) => x.includes("/fit-notes/FIT"))).toBe(true);
    expect(sent.filter((x) => x.includes(mine.toFixed(1)))).toEqual([]);
    expect(log()).not.toMatch(/measuredOn|CHEST_WIDTH/);
  });
}
