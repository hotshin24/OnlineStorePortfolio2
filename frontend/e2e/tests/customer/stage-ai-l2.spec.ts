import { join } from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { signedIn } from "../../lib/member";
import { sql } from "../../lib/l2db";
import { openStudio } from "../../lib/ui";
import { hideNames, restore, scripts, STAGE, Stage } from "../../lib/stage";

// 발표 시연 (11번): 사진 검색과 예비 스타일리스트. 실제 서버와 DB, 테스트 모델. 사진을 알아보는 힘은 보지 않는다
if ((process.env.AI_L2 ?? "").includes("STAGE")) {
  test.use({ viewport: STAGE, deviceScaleFactor: 1, video: { mode: "on", size: STAGE } });
  test.describe.configure({ mode: "default", timeout: 240_000 });
  test.beforeAll(() => startAgents("STYLIST", "IMAGE_PRODUCT_FINDER"));
  test.beforeEach(({ context }) => hideNames(context));
  test.afterEach(restore);
  const open = async (page: Page) => {
    await signedIn(page);
    await page.goto(CUSTOMER);
    await openStudio(page, "Style an outfit");
    return page.getByRole("dialog", { name: "AI Studio" });
  };
  // 정답: 4번의 조회와 같은 것 (tools/ai_vc/cases_new.py PIC)
  const TRUTH = ["SELECT DISTINCT s.STYLE_NO, s.STYLE_NM FROM PRD_STYLE s JOIN PRD_CATEGORY g ON g.CATEGORY_ID = s.CATEGORY_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_ID = s.STYLE_ID JOIN PRD_COLOR b ON b.COLOR_ID = c.COLOR_ID WHERE s.STYLE_STAGE_CD = 'SALES_REGISTRATION' AND s.SALE_STATUS_CD IN ('READY', 'ON_SALE') AND s.FIRST_DISPLAYED_AT IS NOT NULL AND COALESCE(s.DISPLAY_START_AT, s.SALE_START_AT) <= NOW() AND s.PC_EXPOSURE_YN = 'Y' AND c.FIRST_APPROVED_AT IS NOT NULL AND c.DISPLAY_YN = 'Y' AND c.FIRST_DISPLAYED_AT IS NOT NULL AND COALESCE(c.DISPLAY_START_AT, s.DISPLAY_START_AT, s.SALE_START_AT) <= NOW() AND (c.DISPLAY_END_AT IS NULL OR c.DISPLAY_END_AT > NOW()) AND g.CATEGORY_PATH_KEY_VAL LIKE 'OUTER/JACKET%' AND (b.COLOR_FAMILY_CD IN ('BLACK') OR (b.COLOR_FAMILY_CD = 'MULTI' AND b.COLOR_NM REGEXP 'Black' AND b.COLOR_NM NOT LIKE '% and %' AND b.COLOR_NM NOT LIKE '%Multi%')) ORDER BY s.STYLE_NO", "SELECT DISTINCT s.STYLE_NO, s.STYLE_NM FROM PRD_STYLE s JOIN PRD_CATEGORY g ON g.CATEGORY_ID = s.CATEGORY_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_ID = s.STYLE_ID JOIN PRD_COLOR b ON b.COLOR_ID = c.COLOR_ID WHERE s.STYLE_STAGE_CD = 'SALES_REGISTRATION' AND s.SALE_STATUS_CD IN ('READY', 'ON_SALE') AND s.FIRST_DISPLAYED_AT IS NOT NULL AND COALESCE(s.DISPLAY_START_AT, s.SALE_START_AT) <= NOW() AND s.PC_EXPOSURE_YN = 'Y' AND c.FIRST_APPROVED_AT IS NOT NULL AND c.DISPLAY_YN = 'Y' AND c.FIRST_DISPLAYED_AT IS NOT NULL AND COALESCE(c.DISPLAY_START_AT, s.DISPLAY_START_AT, s.SALE_START_AT) <= NOW() AND (c.DISPLAY_END_AT IS NULL OR c.DISPLAY_END_AT > NOW()) AND g.CATEGORY_PATH_KEY_VAL LIKE 'TOP/KNIT%' AND (b.COLOR_FAMILY_CD IN ('BEIGE') OR (b.COLOR_FAMILY_CD = 'MULTI' AND b.COLOR_NM REGEXP 'Beige' AND b.COLOR_NM NOT LIKE '% and %' AND b.COLOR_NM NOT LIKE '%Multi%')) ORDER BY s.STYLE_NO"];
  const SHOULDER = "BAG/SHOULDER";
  TRUTH.push(TRUTH[0].replace("OUTER/JACKET", SHOULDER));
  const flat = (t: string) => t.replace(/\s+/g, " ");

  for (const [i, [what, args, photo]] of ([["재킷", { categories: "OUTER/JACKET", colors: "BLACK" }, "stage-jacket.jpg"], ["니트", { categories: "TOP/KNIT", colors: "BEIGE", priceBelow: 600000 }, "stage-knit.jpg"],
    // 가방 사진은 상표가 있는 그림이라 저장소에 넣지 않는다. 테스트 모델은 사진을 보지 않으므로 자리만 채운다
    ["검은 숄더백", { categories: SHOULDER, colors: "BLACK" }, "stage-placeholder.jpg"], ["검은 숄더백 가격", { categories: SHOULDER, colors: "BLACK", priceBelow: 1400000 }, "stage-placeholder.jpg"]] as const).entries())
    test(`무대 사진 검색 ${i + 1}: ${what}`, async ({ page }) => {
      const more = ["", "But under ₩600,000.", "", "But under ₩1,400,000."][i], bag = i > 1;
      const truth = sql(TRUTH[Math.min(i, 2)]);
      console.log(`FACT|${what} 정답 ${truth.length}개|${truth.map((r) => r.join(" ")).join(" / ")}`);
      const nos = (i === 3 ? truth.filter((r) => ["MW26FWSB103", "MW26FWSB104", "MW26FWSB105"].includes(r[0])) : truth.slice(0, 3)).map((r) => r[0]);
      scripts({ agent: "IMAGE_PRODUCT_FINDER", delayMs: 2500, tools: [{ name: "find_products", args }], reply: { text: "Here are items that look close to your photo.", tables: [], links: [], checkPoints: [], drafts: [], sources: [],
        products: nos.map((styleNo) => ({ styleNo, why: bag ? "A black shoulder bag." : i ? "A soft knit in a close colour." : "A tailored jacket with a similar shape." })), imageFeatures: { type: bag ? "SHOULDER" : i ? "KNIT" : "JACKET", color: i === 1 ? "BEIGE" : "BLACK", fit: null, pattern: null } } });
      const s = new Stage(page, `사진검색${i + 1}`), d = await open(page);
      await d.getByRole("tab", { name: "Find products" }).click();
      await s.shot("0_서랍");
      s.start();
      const chooser = page.waitForEvent("filechooser");
      await d.getByRole("button", { name: "Search with a photo" }).click();
      await (await chooser).setFiles(join(__dirname, "../../mock", photo));
      await expect(d.getByRole("button", { name: "Send and find" })).toBeVisible();
      s.note("사진을 고르고 자르기가 보임");
      await s.shot("1_자르기");
      await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");   // 상자를 한 번 움직여야 동의를 고를 수 있다
      await d.getByRole("checkbox", { name: /I agree to send/ }).check();
      if (more) await d.getByLabel("Add a detail (optional)").fill(more);
      await page.waitForTimeout(500);   // 입력 칸의 안내 글이 위로 올라간 뒤에
      await s.shot("2_동의");
      s.start();
      await d.getByRole("button", { name: "Send and find" }).click();
      const art = d.getByRole("article", { name: "AI answer" }), bad = d.getByRole("alert");
      await s.watch(async () => flat(await d.innerText()).slice(-260), async () => (await art.or(bad).count()) > 0, 60_000);
      s.note(`답 글: ${flat(await art.or(bad).first().innerText())}`);
      await s.shot("9_답");
      await art.evaluate((e) => e.scrollIntoView({ block: "start" }));
      await s.media(`photo${i + 1}`);
      // 내 사진과 상품 셋이 한 줄에, 조건 충족은 DB의 값으로
      const tiles = art.getByRole("list").filter({ has: page.getByRole("img", { name: "Your photo, selected area" }) }).first().locator("> li");
      // 데모의 "Beige Melange"가 MULTI 계열이라 베이지 니트는 둘만 나온다. 자료를 고치면 셋
      const found = Number(/([0-9,]+)\+? match/.exec(await art.innerText())![1]), shown = Math.min(3, found);
      s.note(`서버가 찾은 수 ${found}`);
      if (bag) {
        expect(found, "검은 숄더백 여섯에서 셋").toBe(i === 2 ? 6 : 3);
        if (i === 3) {
          // 줄어든 수와 조건의 출처는 서버가 준 것이다 (STB-159, 13번)
          await expect(art.getByText("with your price filter").locator("..")).toContainText(/^6.*3/);
          const l = art.getByRole("list", { name: "What we looked for" });
          await expect(l).toContainText(/Type: .*\(from your photo\)/);
          await expect(l).toContainText("Color: Black (from your photo)");
          await expect(l).toContainText("Price: Under ₩1,400,000 (from your message)");
          await expect(art.getByText(/We couldn't filter by/)).toHaveCount(0);
        }
        if (i === 3) for (const x of ["₩1,350,000", "₩1,190,000", "₩1,090,000"]) await expect(art).toContainText(x);
      }
      expect(shown).toBeGreaterThanOrEqual(2);
      await expect(tiles).toHaveCount(1 + shown);
      const at = await tiles.evaluateAll((l) => l.map((e) => { const b = e.getBoundingClientRect(); return [Math.round(b.top), Math.round(b.left), Math.round(b.width)]; }));
      s.note(`칸의 자리 ${JSON.stringify(at)}`);
      expect(new Set(at.map((x) => x[0])).size, "네 칸이 한 줄").toBe(1);
      expect((await d.boundingBox())!.width).toBe(1000);
      const checks = await art.getByRole("list", { name: "Checked against our product data" }).allInnerTexts();
      s.note(`조건 충족 ${flat(checks.join(" / "))}`);
      expect(checks).toHaveLength(shown);
      await expect(art.getByText(`You asked: “Find items like this.${more ? ` ${more}` : ""}”`)).toBeVisible();
      await expect(art.getByRole("heading", { name: /^Applied filters/ })).toBeVisible();
      s.note(`적용한 조건 ${flat((await art.getByRole("list", { name: "What we looked for" }).allInnerTexts()).join())}`);
      if (more) {
        for (const c of checks) { expect(c).toContain(bag ? "1,400,000" : "600,000"); expect(c).not.toContain("not matched"); }
        // 올리기부터 결과까지 세 번 이어서
        for (let n = 1; n <= 3; n++) {
          s.start();
          const again = page.waitForEvent("filechooser");
          await d.getByRole("button", { name: "Choose another photo" }).click();
          await (await again).setFiles(join(__dirname, "../../mock", photo));
          await d.getByRole("button", { name: "Resize area" }).press("ArrowUp");
          await d.getByRole("checkbox", { name: /I agree to send/ }).check();
          await d.getByLabel("Add a detail (optional)").fill(more);
          await d.getByRole("button", { name: "Send and find" }).click();
          // 사진을 새로 보내면 새 대화라 앞의 답은 사라진다
          await expect(art).toHaveCount(0);
          await expect(art).toHaveCount(1, { timeout: 30_000 });
          await expect(art.getByRole("list", { name: "Checked against our product data" })).toHaveCount(shown);
          s.note(`이어서 ${n}번째: ${s.sec()}초`);
          expect(Number(s.sec())).toBeLessThan(30);
        }
      }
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
