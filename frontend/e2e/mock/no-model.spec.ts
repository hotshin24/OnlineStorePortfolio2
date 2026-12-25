import { expect, test } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession } from "./lib";

// 모델에 닿을 수 없는 때의 고객 화면 (14번의 독립 확인 2026-12-26). 서버의 응답 모양은 AiNoModelDbTest의 결과와 같다. 화면이 실제로 보이는 글과 길을 적는다.
const cases: [string, { status: string; failure: { code: string } } | number][] = [["서버가 접수를 거절(503)", 503], ["거절·끊김(MODEL_ERROR)", { status: "FAILED", failure: { code: "MODEL_ERROR" } }], ["응답 없음(TIMEOUT)", { status: "FAILED", failure: { code: "TIMEOUT" } }], ["횟수 0(429)", 429]];
for (const [name, how] of cases)
  test(`${name}: 고객이 보는 글과 갈 수 있는 길`, async ({ page }, info) => {
    await memberSession(page);
    await page.route("**/api/members/ai/agents", (r) => json(r, how === 503 ? [] : [{ agentCd: "PRODUCT_FINDER", agentNm: "Product Finder" }]));
    await fakeAi(page, "members", [typeof how === "number" ? { status: "FAILED" } : how], typeof how === "number" ? async (_, r) => (await json(r, { code: how === 503 ? "AI_UNAVAILABLE" : "AI_LIMITED" }, how), true) : undefined);
    await page.goto(CUSTOMER);
    await page.getByRole("button", { name: "Ask", exact: true }).click();
    const d = page.getByRole("dialog", { name: "Shopping assistant" });
    const tabs = await d.getByRole("tab").allTextContents();
    await d.getByRole("button", { name: /A warm wool coat/ }).click();
    const alert = d.getByRole("alert").first();
    await expect(alert).toBeVisible();
    const links = await d.getByRole("link").evaluateAll((l) => l.map((a) => `${a.textContent} → ${a.getAttribute("href")}`));
    console.log(`NOMODEL-UI ${info.project.name} | ${name} | 탭 ${tabs.join("/")} | 글 "${(await alert.innerText()).replace(/\n/g, " ")}" | 서랍 안의 링크 ${JSON.stringify(links)}`);
    if (info.project.name.startsWith("chromium")) await d.screenshot({ path: `${process.env.SHOTS ?? "/tmp"}/${info.project.name}-${cases.findIndex((c) => c[0] === name)}.png` });
    await page.keyboard.press("Escape");
    await expect(d).toBeHidden();
    await expect(page.getByRole("button", { name: /^Bag/ })).toBeEnabled();
  });

test("서버가 도우미를 하나도 열지 않은 때 Ask 단추가 남는가", async ({ page }, info) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, []));
  await page.goto(CUSTOMER);
  await expect(page.getByRole("button", { name: /^Bag/ })).toBeVisible();
  await page.waitForTimeout(1500);
  console.log(`NOMODEL-UI ${info.project.name} | 목록이 빈 때 Ask 단추 ${await page.getByRole("button", { name: "Ask", exact: true }).count()}개`);
});
