import { expect, test } from "@playwright/test";
import { BACKEND, CUSTOMER } from "../../lib/env";
import { sql } from "../../lib/l2db";
import { signedIn } from "../../lib/member";

// 상품 찾기 화면 L2 (실제 백엔드·DB + 가짜 모델): 조건 빼기, 더 보기, 정렬, 예산, 0건 단추, 비교, 이어 묻기.
// 기대값은 상품 목록 API와 DB에서 따로 읽는다. AI_L2에 PRODUCT_FINDER가 있을 때만 등록. 주요 브라우저 셋 × PC·모바일
type Size = { purchasable: boolean; salePriceAmt: number };
type Card = { styleNo: string; colors: { salePriceAmt: number; sizes: Size[] }[] };
if (process.env.AI_L2?.includes("PRODUCT_FINDER"))
  test("L2 상품 찾기: 누르는 것마다 DB와 같은 결과이고, 같은 상품이 두 번 나오지 않는다", async ({ page, request }) => {
    test.setTimeout(180_000);
    await signedIn(page);
    await page.goto(CUSTOMER);
    await page.getByRole("button", { name: "Ask", exact: true }).click();
    const d = page.getByRole("dialog", { name: "Shopping assistant" });
    const ask = async (q: string) => {
      await d.getByRole("textbox", { name: "Your question" }).fill(q);
      await d.getByRole("button", { name: "Send" }).click();
    };
    await ask("Show me women's coats under ₩2,000,000.");
    const art = d.getByRole("article", { name: "AI answer" }).first();
    await expect(art).toBeVisible({ timeout: 60_000 });

    const all: Card[] = (await (await request.get(`${BACKEND}/api/products?category=${encodeURIComponent("OUTER/COAT")}&size=100`, { headers: { "X-Sales-Channel": "PC" } })).json()).items;
    const price = (c: Card) => Math.min(...c.colors.flatMap((x) => x.sizes.filter((z) => z.purchasable).map((z) => z.salePriceAmt ?? x.salePriceAmt)));
    const coats = new Map(all.map((c) => [c.styleNo, price(c)] as const).filter(([, p]) => Number.isFinite(p)));   // 살 수 있는 사이즈가 하나라도 있는 코트
    const status = art.getByRole("status").first();
    const shown = () => art.locator("ol h3 a").evaluateAll((l) => l.map((a) => a.getAttribute("href")!.split(/[/?]/)[2]));
    const started = await shown();
    expect(started.length).toBeGreaterThan(0);

    // 조건 빼기: 전체 코트 수가 상품 목록 API와 같다
    await art.getByRole("button", { name: "Remove Women" }).click();
    await expect(art.getByRole("button", { name: "Remove Women" })).toHaveCount(0);
    await art.getByRole("button", { name: /^Remove Under/ }).click();
    await expect(status).toContainText(`${coats.size} matches`);
    await expect(art.getByRole("list", { name: "What we looked for" }).getByRole("listitem")).toHaveCount(1);

    // 더 보기: 끝까지 눌러도 중복이 없고, 앞 상품이 남으며, 본 것을 합치면 전부다
    const more = art.getByRole("button", { name: /^Show \d more$/ });
    for (let i = 0; i < 20 && (await more.count()); i++) {
      const before = await shown();
      await more.click();
      await expect.poll(async () => (await shown()).length).toBeGreaterThan(before.length);
      expect((await shown()).slice(0, before.length)).toEqual(before);
    }
    const seen = await shown();
    expect(new Set(seen).size).toBe(seen.length);
    expect([...new Set([...seen, ...started])].sort()).toEqual([...coats.keys()].sort());
    await expect(art.getByText("You've seen them all.")).toBeVisible();

    // 정렬: 싼 것부터
    await art.getByRole("button", { name: "Price: Low to High" }).click();
    await expect(art.getByRole("button", { name: "Price: Low to High" })).toHaveAttribute("aria-pressed", "true");
    expect((await shown()).map((no) => coats.get(no))).toEqual([...coats.values()].sort((a, b) => a - b).slice(0, 4));

    // 0건: 스스로 풀지 않고 단추를 준다. 누르면 적힌 건수대로
    const cheap = Math.min(...coats.values());
    await ask("Show me women's coats under ₩2,000,000, please.");   // 예산 조건을 다시 얻는다. 앞 조회의 상태 토큰이 함께 간다
    const next = d.getByRole("article", { name: "AI answer" }).nth(1);
    await expect(next).toBeVisible({ timeout: 60_000 });
    await expect(art.getByRole("button", { name: "New In" })).toBeDisabled();
    const second = async (won: number) => {
      await next.getByRole("button", { name: /^Change (Up to|Under)/ }).click();
      await next.getByLabel("Highest price (₩)").fill(String(won));
      await next.getByRole("button", { name: "Update" }).click();
    };
    await second(1000);
    await expect(next.getByRole("status").first()).toHaveText("No matches.");
    await expect(next.getByRole("button", { name: "Remove Up to ₩1,000" })).toBeVisible();
    const option = next.getByRole("group", { name: /What would you like to change/ }).getByRole("button", { name: /Up to ₩/ });
    const count = Number(/(\d+) items?/.exec((await option.textContent())!)![1]);
    await option.click();
    await expect(next.getByRole("status").first()).toContainText(`${count} match`);
    await second(cheap + 400_000);
    await expect(next.getByRole("button", { name: `Remove Up to ₩${(cheap + 400_000).toLocaleString("en-US")}` })).toBeVisible();

    // 비교: 고른 두 상품의 값이 DB와 같다
    await next.getByRole("button", { name: /^Remove Up to/ }).click();
    await expect(next.getByRole("button", { name: /^Change/ })).toHaveCount(0);
    await next.getByRole("button", { name: "Compare these" }).click();
    const cards = next.locator("ol > li");
    const picks = await cards.locator("h3 a").evaluateAll((l) => l.slice(0, 2).map((a) => new URL((a as HTMLAnchorElement).href)).map((u) => [u.pathname.split("/")[2], u.searchParams.get("color")!]));
    for (const i of [0, 1]) await cards.nth(i).getByRole("checkbox").check();
    await next.getByRole("button", { name: "Compare 2 items" }).click();
    const table = next.getByRole("region", { name: "Comparison" });
    await expect(table).toBeVisible();
    for (const [i, [no, color]] of picks.entries()) {
      const [[name, won, material]] = sql(`SELECT s.STYLE_NM, COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT), COALESCE(JSON_UNQUOTE(JSON_EXTRACT(t.ITEM_NOTICE_JSON, '$."소재"')), '-') FROM PRD_STYLE s JOIN PRD_STYLE_COLOR c USING (STYLE_ID) JOIN PRD_COLOR k ON k.COLOR_ID = c.COLOR_ID JOIN PRD_STYLE_CONTENT t ON t.STYLE_ID = s.STYLE_ID WHERE s.STYLE_NO = '${no}' AND k.COLOR_CD = '${color}'`);
      await expect(table.locator("thead th").nth(i)).toHaveText(name);
      const cell = (label: RegExp) => table.locator("tbody tr").filter({ has: page.getByRole("rowheader", { name: label }) }).first().locator("td").nth(i);
      await expect(cell(/^Price/)).toContainText(`₩${Number(won).toLocaleString("en-US")}`);
      if (material !== "-") await expect(cell(/^Material/)).toHaveText(material);
      const label = await table.getByRole("rowheader", { name: /\(size/ }).first().textContent();
      const [, part, size] = /^(\w+) \(size (\w+)\)$/.exec(label!)!;
      const code = { Length: "TOTAL_LENGTH", Shoulder: "SHOULDER_WIDTH", Chest: "CHEST_WIDTH", Sleeve: "SLEEVE_LENGTH" }[part];
      expect(code, part).toBeTruthy();
      const [[cm]] = sql(`SELECT JSON_EXTRACT(t.SIZE_MEASUREMENT_JSON, '$."${size}"."${code}"') FROM PRD_STYLE_CONTENT t JOIN PRD_STYLE s USING (STYLE_ID) WHERE s.STYLE_NO = '${no}'`);
      await expect(cell(new RegExp(`^${part} `))).toHaveText(`${Number(cm)} cm`);
    }
    expect(await d.evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0);
  });
