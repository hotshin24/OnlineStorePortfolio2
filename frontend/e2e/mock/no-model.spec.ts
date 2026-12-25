import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, fakeAi, json, memberSession, ok, running } from "./lib";

// 모델에 닿을 수 없는 때의 고객 화면 (14번 2026-12-26). 실패의 코드는 서버 시험 AiNoModelDbTest에서 받은 것과 같다.
const FINDER = [{ agentCd: "PRODUCT_FINDER", agentNm: "Product Finder" }];
const agents = (page: Page, list: unknown, status = 200) => page.route("**/api/members/ai/agents", (r) => json(r, list, status));
const dialog = (page: Page) => page.getByRole("dialog", { name: "Shopping assistant" });
const askButton = (page: Page) => page.getByRole("button", { name: "Ask", exact: true });
async function ask(page: Page) {
  await page.goto(CUSTOMER);
  await askButton(page).click();
  await dialog(page).getByRole("button", { name: /A warm wool coat/ }).click();
  return dialog(page);
}
const a11y = async (page: Page) => expect((await new AxeBuilder({ page }).include("dialog[open]").analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);

const failed = (code: string) => ({ status: "FAILED", failure: { code } });
const cases: [string, ReturnType<typeof failed> | number, string][] = [
  ["접수를 거절(503)", 503, "The assistant isn't available right now. Please try again later."],
  ["거절·서버 오류·끊김(MODEL_ERROR)", failed("MODEL_ERROR"), "The assistant isn't available right now."],
  ["응답 없음(TIMEOUT)", failed("TIMEOUT"), "That took too long. Please try again."],
  ["횟수를 막음(429)", 429, "The assistant is busy, or you've reached today's limit. Please try again later."],
];
for (const [name, how, text] of cases)
  test(`${name}: 사실대로 말하고, 전체 상품으로 가면 서랍이 닫힌다`, async ({ page }, info) => {
    await memberSession(page);
    await agents(page, FINDER);
    await fakeAi(page, "members", [typeof how === "number" ? failed("INTERNAL") : how], typeof how === "number" ? async (_, r) => (await json(r, { code: how === 503 ? "AI_UNAVAILABLE" : "AI_LIMITED" }, how), true) : undefined);
    const d = await ask(page);
    await expect(d.getByRole("alert")).toContainText(text);
    const way = d.getByRole("link", { name: "Browse all products" });
    await expect(way).toBeVisible();
    await a11y(page);
    if (process.env.SHOTS && info.project.name.startsWith("chromium")) await d.screenshot({ path: `${process.env.SHOTS}/after-${info.project.name}-${cases.findIndex((c) => c[0] === name)}.png` });
    await way.focus();
    await page.keyboard.press("Enter");
    await expect(page).toHaveURL(/\/category$/);
    await expect(d).toBeHidden();
  });

test("이미 전체 상품 쪽에 있어도 링크를 누르면 서랍이 닫힌다", async ({ page }) => {
  await memberSession(page);
  await agents(page, FINDER);
  await fakeAi(page, "members", [failed("MODEL_ERROR")]);
  await page.goto(`${CUSTOMER}/category`);
  await expect(page.getByRole("link", { name: "Account", exact: true })).toBeVisible();   // 화면이 누름을 받을 준비가 된 뒤에
  await askButton(page).click();
  await dialog(page).getByRole("button", { name: /A warm wool coat/ }).click();
  await dialog(page).getByRole("link", { name: "Browse all products" }).click();
  await expect(dialog(page)).toBeHidden();
});

test("고객이 고쳐 물을 수 있는 실패에는 상품 링크를 붙이지 않는다", async ({ page }) => {
  await memberSession(page);
  await agents(page, FINDER);
  await fakeAi(page, "members", [failed("MODEL_REFUSED")]);
  const d = await ask(page);
  await expect(d.getByRole("alert")).toContainText("I can't help with that request.");
  await expect(d.getByRole("link", { name: "Browse all products" })).toHaveCount(0);
});

test("기다리는 동안 닫을 수 있다고 알리고, 다시 열면 같은 질문의 답이 있다", async ({ page }) => {
  await memberSession(page);
  await agents(page, FINDER);
  let done = false;
  const log = await fakeAi(page, "members", [running]);
  await page.route("**/api/members/ai/runs/*", (r) => json(r, { runNo: "R1", conversationNo: "C1", ...(done ? ok({ text: "Here is your answer.", products: [] }) : running) }));
  const d = await ask(page);
  const hint = d.getByText("You can close this and keep shopping. Your answer will be here when you come back.");
  await expect(hint).toBeVisible();
  await a11y(page);
  await d.getByRole("button", { name: "Close" }).click();
  await expect(d).toBeHidden();
  await page.goto(`${CUSTOMER}/category`);
  done = true;
  await expect(page.getByRole("link", { name: "Account", exact: true })).toBeVisible();
  await askButton(page).click();
  await expect(dialog(page).getByText("Here is your answer.")).toBeVisible();
  await expect(hint).toHaveCount(0);
  expect(log.starts.length).toBe(1);   // 다시 열어도 새로 묻지 않는다
});

test("서버가 도우미를 하나도 열지 않으면 Ask가 없다", async ({ page }) => {
  await memberSession(page);
  const asked = page.waitForResponse("**/api/members/ai/agents");
  await agents(page, []);
  await page.goto(CUSTOMER);
  await asked;
  await expect(askButton(page)).toHaveCount(0);
  await expect(page.getByRole("button", { name: /^Bag/ })).toBeEnabled();
});

test("목록을 읽지 못했거나 로그인 전이면 Ask는 그대로 있다", async ({ page }) => {
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.goto(CUSTOMER);
  await expect(page.getByRole("link", { name: "Sign in" })).toBeVisible();
  await expect(askButton(page)).toBeVisible();
  await memberSession(page);
  const asked = page.waitForResponse("**/api/members/ai/agents");
  await agents(page, { code: "X" }, 500);
  await page.goto(CUSTOMER);
  await asked;
  await page.waitForTimeout(300);
  await expect(askButton(page)).toBeVisible();
  const odd = page.waitForResponse("**/api/members/ai/agents");
  await agents(page, {});   // 200인데 배열이 아님
  await page.goto(CUSTOMER);
  await odd;
  await page.waitForTimeout(300);
  await expect(askButton(page)).toBeVisible();
});
