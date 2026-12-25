import { join } from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { signedIn } from "../../lib/member";
import { hideNames, restore, scripts, STAGE, Stage } from "../../lib/stage";

// 발표 시연 (11번): 사진 검색과 예비 스타일리스트. 실제 서버와 DB, 가짜 모델. 사진을 알아보는 힘은 보지 않는다
if ((process.env.AI_L2 ?? "").includes("STAGE")) {
  test.use({ viewport: STAGE, deviceScaleFactor: 1.5, video: { mode: "on", size: STAGE } });
  test.describe.configure({ mode: "default", timeout: 240_000 });
  test.beforeAll(() => startAgents("STYLIST", "IMAGE_PRODUCT_FINDER"));
  test.beforeEach(({ context }) => hideNames(context));
  test.afterEach(restore);
  const open = async (page: Page) => {
    await signedIn(page);
    await page.goto(CUSTOMER);
    await page.getByRole("button", { name: "Ask", exact: true }).click();
    return page.getByRole("dialog", { name: "Shopping assistant" });
  };
  const flat = (t: string) => t.replace(/\s+/g, " ");

  for (const [i, [what, args, nos]] of ([["코트", { categories: "OUTER/COAT", gender: "FEMALE" }, ["MW26FWCT105", "MW26FWCT101"]], ["니트", { categories: "TOP/KNIT" }, ["MW26FWKN112", "MW26FWKN116", "MW26FWKN117"]]] as const).entries())
    test(`무대 사진 검색 ${i + 1}: ${what}`, async ({ page }) => {
      scripts({ agent: "IMAGE_PRODUCT_FINDER", delayMs: 2500, tools: [{ name: "find_products", args }], reply: { text: "Here are items that look close to your photo.", tables: [], links: [], checkPoints: [], drafts: [], sources: [],
        products: nos.map((styleNo) => ({ styleNo, why: i ? "A soft knit in a close colour." : "A long coat with a similar shape." })), imageFeatures: { type: i ? "KNIT" : "COAT", color: i ? "PINK" : "BLACK", fit: null, pattern: null } } });
      const s = new Stage(page, `사진검색${i + 1}`), d = await open(page);
      await s.shot("0_서랍");
      s.start();
      const chooser = page.waitForEvent("filechooser");
      await d.getByRole("button", { name: "Search with a photo" }).click();
      await (await chooser).setFiles(join(__dirname, "../../mock/photo-gps.jpg"));
      await expect(d.getByRole("button", { name: "Send and find" })).toBeVisible();
      s.note("사진을 고르고 자르기가 보임");
      await s.shot("1_자르기");
      await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");   // 상자를 한 번 움직여야 동의를 고를 수 있다
      await d.getByRole("checkbox", { name: /I agree to send/ }).check();
      await s.shot("2_동의");
      s.start();
      await d.getByRole("button", { name: "Send and find" }).click();
      const art = d.getByRole("article", { name: "AI answer" }), bad = d.getByRole("alert");
      await s.watch(async () => flat(await d.innerText()).slice(-260), async () => (await art.or(bad).count()) > 0, 60_000);
      s.note(`답 글: ${flat(await art.or(bad).first().innerText())}`);
      await s.shot("9_답");
      await art.evaluate((e) => e.scrollIntoView({ block: "start" }));
      await s.media(i ? "photo2" : "photo");
      s.note(`답의 높이 ${Math.round((await art.or(bad).first().boundingBox())!.height)}px, 서랍 너비 ${Math.round((await d.boundingBox())!.width)}px`);
      await s.size("서랍", page, "[role=dialog]");
      s.save();
    });

  for (const [i, [gender, use, budget]] of ([["Men", "Everyday", "3,000,000"], ["Women", "Work", "3,000,000"]] as const).entries())
    test(`무대 스타일리스트 ${i + 1}: ${gender} ${use} ${budget}`, async ({ page }) => {
      scripts({ agent: "STYLIST", contains: "An outfit", delayMs: 2500, tools: [{ name: "outfit_sets", args: { gender: i ? "FEMALE" : "MALE", parts: "TOP,BOTTOM,SHOES", maxTotal: 3000000 } }], reply: { text: "These pieces go well together.", outfitSet: "S1" } });
      const s = new Stage(page, `스타일리스트${i + 1}`), d = await open(page);
      await d.getByRole("tab", { name: "Style me" }).click();
      s.note(`고를 수 있는 것: ${flat(await d.innerText()).slice(0, 700)}`);
      await d.getByRole("radio", { name: gender, exact: true }).check();
      await d.getByRole("radio", { name: use }).check({ timeout: 5000 }).catch(() => s.note(`${use} 단추 없음`));
      await d.getByLabel(/Total budget/).fill(budget);
      await s.shot("1_고름");
      s.start();
      await d.getByRole("button", { name: "Suggest an outfit" }).click();
      const art = d.getByRole("article", { name: "AI answer" }), bad = d.getByRole("alert");
      await s.watch(async () => flat(await d.innerText()).slice(-260), async () => (await art.or(bad).count()) > 0, 60_000);
      s.note(`답 글: ${flat(await art.or(bad).first().innerText())}`);
      await s.shot("9_답");
      await s.size("서랍", page, "[role=dialog]");
      s.save();
    });
}
