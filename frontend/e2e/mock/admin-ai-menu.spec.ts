import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession } from "./lib";

// 관리자 메뉴의 AI 세 그룹 (AI메뉴-4 A). 권한과 서버의 도우미 목록에 따라 나온다
const nav = (page: Page) => page.getByRole("navigation", { name: "관리자 메뉴" });
const open = async (page: Page, path = "/ai/agents") => {
  await page.goto(ADMIN + path);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  const b = page.getByRole("button", { name: "메뉴", exact: true });
  if (await b.isVisible()) await b.click();
};
const group = (page: Page, name: string) => nav(page).locator("section").filter({ has: page.getByRole("button", { name: new RegExp(`^${name}`) }) }).getByRole("link");
const AGENTS = [["OPERATIONS_ASSISTANT", "운영 도우미"], ["PRICE_REVIEW", "가격 결재 도우미"], ["OPERATIONS_MEETING", "운영 회의실"], ["DESIGN_DOC", "설계 문서 도우미"]].map(([agentCd, agentNm]) => ({ agentCd, agentNm }));

test("최고 관리자: AI Control Center와 운영 메뉴가 나오고, 지금 쪽만 켜진다. 접근성 위반 0, 넘침 0", async ({ page }) => {
  await adminSession(page, ["SYS_AI:READ", "SYS_BATCH:READ", "SYS_STAT_SALES:READ"], AGENTS, 200, true);
  await open(page);
  await expect(group(page, "AI Control Center")).toHaveText(["통합 대시보드", "HACDS 운영 회의실", "AI 실행 관제", "AI 서비스", "모델·비용", "품질 검증", "실행 이력"]);
  await expect(group(page, "운영")).toContainText(["AI 업무 도우미 안내", "설계 문서 도우미", "관제센터"]);
  await expect(group(page, "운영").filter({ hasText: "배치 이력·수동 실행" })).toHaveAttribute("href", "/batches");
  await expect(nav(page).locator('[aria-current="page"]')).toHaveText(["AI 업무 도우미 안내"]);
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/AI_관리자메뉴_${test.info().project.name}.png`, fullPage: true });
  await nav(page).getByRole("button", { name: "AI Control Center" }).click();
  await expect(group(page, "AI Control Center")).toHaveCount(0);
});

test("안내 쪽: 내가 쓸 수 있는 도우미만 있는 곳과 함께 나온다", async ({ page }) => {
  await adminSession(page, ["PRD_PRICE_CHANGE:READ"], AGENTS.slice(0, 2));
  await page.goto(`${ADMIN}/ai/agents`);
  await expect(page.getByRole("row", { name: /가격 결재 도우미/ }).getByRole("link")).toHaveAttribute("href", "/products/price-changes");
  await expect(page.getByRole("row", { name: /운영 도우미/ })).toContainText("모든 화면 위쪽");
  await expect(page.getByRole("row")).toHaveCount(3);
});

test("권한이 없는 그룹은 나오지 않는다. 최고 관리자가 아니면 관제센터가 없다", async ({ page }) => {
  await adminSession(page, ["SYS_BATCH:READ"], []);
  await open(page, "/");
  for (const name of ["AI AGENTS", "AI CONTROL CENTER", "AI LAB", "AI Control Center"]) await expect(nav(page).getByRole("button", { name })).toHaveCount(0);
  await adminSession(page, ["SYS_AI:READ"], []);
  await open(page, "/ai/usage");
  await expect(group(page, "AI Control Center")).toHaveText(["통합 대시보드", "AI 서비스", "모델·비용", "품질 검증", "실행 이력"]);
  await expect(nav(page).getByRole("button", { name: "AI AGENTS" })).toHaveCount(0);
});

test("홈의 메뉴 탭에도 같은 그룹이 나온다", async ({ page }) => {
  await adminSession(page, ["SYS_AI:READ"], [], 200, true);
  await page.goto(`${ADMIN}/?tab=menu`);
  await expect(page.getByRole("main").getByRole("heading", { name: "AI Control Center" })).toBeVisible();
  const links = (scope: ReturnType<Page["getByRole"]>) => scope.locator("section").filter({ has: page.getByRole("heading", { name: "AI Control Center", exact: true }) }).getByRole("link");
  const menu = page.getByRole("button", { name: "메뉴", exact: true });
  if (await menu.isVisible()) await menu.click();
  await expect(links(page.getByRole("main"))).toHaveText(await links(nav(page)).allTextContents());
  expect(await links(page.getByRole("main")).evaluateAll(nodes => nodes.map(node => node.getAttribute("href")))).toEqual(await links(nav(page)).evaluateAll(nodes => nodes.map(node => node.getAttribute("href"))));
  await expect(page.getByRole("main").getByRole("link", { name: "AI 실행 관제" })).toHaveAttribute("href", "/ops-center/ai");
});
