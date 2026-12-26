import { expect, test } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok } from "./lib";

// 배포 판의 고객 화면: 상품 찾기만 열려 있고, 치수 비교(Find my size), 코디, 음성, 사진 검색으로 들어가는 길이 없다.
// 빌드 설정이 다르므로 MOCK_SIZE=off MOCK_VOICE=off로 따로 빌드했을 때만 돈다
test.skip(process.env.MOCK_SIZE !== "off" || process.env.MOCK_VOICE !== "off", "배포 판 설정으로 빌드했을 때만");
const GONE = /Find my size|Style me|Style this item|Shop by voice|Search with a photo|About this item/;
const card = { styleId: 1, styleNo: "MOCKCT001", styleNm: "Coat 1", salePriceAmt: 100000, soldOut: false, colorCd: "BK", liningOnly: false, colors: [{ styleColorId: 10, colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 100000, sizes: [{ skuId: 100, sizeCd: "M", salePriceAmt: 100000, purchasable: true, soldOut: false }] }] };

for (const who of ["로그인 전", "로그인한 뒤"])
  test(`배포 판: 닫은 AI로 들어가는 단추와 탭이 없다: ${who}`, async ({ page }) => {
    if (who === "로그인한 뒤") await memberSession(page);
    else await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
    await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER", agentNm: "Product Finder" }]));
    await fakeAi(page, "members", [ok({ text: "These coats fit your budget.", fake: true, products: [{ ...card, why: "Warm" }] })]);
    for (const path of ["/", "/products/MOCK001"]) {
      await page.goto(CUSTOMER + path);
      const ask = page.getByRole("button", { name: "Ask", exact: true });
      await expect(ask).toBeVisible();
      await expect(page.getByRole("button", { name: GONE })).toHaveCount(0);
      await ask.click();
      const d = page.getByRole("dialog", { name: "Shopping assistant" });
      if (who === "로그인 전") await expect(d.getByText("Please sign in to use the assistant.")).toBeVisible();
      else {
        await expect(d.getByRole("tab")).toHaveText(["Find products"]);
        await d.getByRole("button", { name: /A warm wool coat/ }).click();
        await expect(d.getByRole("article", { name: "AI answer" }).last()).toContainText("Coat 1");
      }
      await expect(d).not.toContainText(GONE);
      await page.evaluate(() => sessionStorage.clear());
    }
  });

test("배포 판: 치수로 보여 보내지 않은 글도 닫은 화면으로 안내하지 않는다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER", agentNm: "Product Finder" }]));
  await fakeAi(page, "members", [], async (_, r) => (await json(r, { code: "AI_MEASUREMENT_NOT_SENT" }, 400), true));
  await page.goto(CUSTOMER);
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  const d = page.getByRole("dialog", { name: "Shopping assistant" });
  await d.getByLabel("Your question").fill("A coat for a 101 cm chest");
  await d.getByRole("button", { name: "Send", exact: true }).click();
  await expect(d.getByRole("alert")).toContainText("we didn't send it to AI");
  await expect(d).not.toContainText(GONE);
});
