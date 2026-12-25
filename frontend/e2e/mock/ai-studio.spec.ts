import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { parseAiStudio } from "../../customer/src/config/aiStudio";
import { submitLogin, openStudio } from "../lib/ui";
import { CUSTOMER, json, memberSession } from "./lib";

test("열림 설정: 적지 않은 서비스와 모르는 이름·값은 닫힌다", () => {
  expect(parseAiStudio(undefined)).toEqual({});
  expect(parseAiStudio("off")).toEqual({});
  expect(parseAiStudio("find=demo, style=open")).toEqual({ find: "demo", style: "open" });
  expect(parseAiStudio("find,size=on,photo=OPEN,robot=open,voice=open=x,toString=open")).toEqual({});
});

test("메뉴는 한 번만 보인다: PC는 분류 줄의 끝, 휴대폰은 메뉴를 열지 않아도 보이는 오른쪽 위", async ({ page }, info) => {
  await memberSession(page);
  await page.goto(CUSTOMER);
  const link = page.getByRole("link", { name: "AI STUDIO", exact: true });
  await expect(link).toHaveCount(1);
  const mobile = info.project.name.endsWith("mobile");
  await expect(page.getByRole("navigation", { name: mobile ? "Account and bag" : "Main" }).getByRole("link", { name: "AI STUDIO" })).toBeVisible();
  if (mobile) {
    await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();
    await page.setViewportSize({ width: 360, height: 740 });
    const row = await page.getByRole("navigation", { name: "Account and bag" }).evaluate((e) => ({ left: e.getBoundingClientRect().left, tall: e.getBoundingClientRect().height, over: document.documentElement.scrollWidth - innerWidth }));
    expect(row.left).toBeGreaterThanOrEqual(0);
    expect(row.tall).toBeLessThan(30);   // 한 줄
    expect(row.over).toBeLessThanOrEqual(0);
  }
  await link.click();
  await expect(page).toHaveURL(`${CUSTOMER}/ai-studio`);
  await expect(link).toHaveAttribute("aria-current", "page");
});

test("시연: 상품 찾기만 Demo로 열리고, 사이즈를 포함한 넷은 단추가 없다. 접근성 위반 0, 넘침 0", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, ["PRODUCT_FINDER", "SIZE_HELPER", "STYLIST", "IMAGE_PRODUCT_FINDER", "VOICE_SHOPPING"].map((agentCd) => ({ agentCd }))));   // 서버가 다 열어도 설정이 닫으면 닫힌다
  await page.goto(`${CUSTOMER}/ai-studio`);
  const card = (name: string) => page.getByRole("main").getByRole("listitem").filter({ has: page.getByRole("heading", { name }) });
  await expect(card("AI Product Finder").getByRole("button", { name: "Find products" })).toBeEnabled();
  await expect(card("AI Product Finder")).toContainText("Demo");
  for (const name of ["AI Size Advisor", "AI Stylist", "AI Visual Search", "AI Voice Shopping"]) {
    await expect(card(name)).toContainText("Coming soon");
    await expect(card(name).getByRole("button")).toHaveCount(0);
    await expect(card(name).getByRole("link")).toHaveCount(0);
  }
  await expect(page.getByText("Demo: Test answer (not a real AI).")).toBeVisible();
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  expect((await new AxeBuilder({ page }).include("main").include("header").analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
  if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/시연_허브_${test.info().project.name}.png`, fullPage: true });
  await page.goto(`${CUSTOMER}/ai-studio?open=size`);   // 주소로도 닫힌 서비스를 열 수 없다
  await expect(page.getByRole("button", { name: "Find products" })).toBeEnabled();
  await expect(page.getByRole("dialog")).toHaveCount(0);
});

test("시연: 서랍에 사이즈 탭이 없고 상품 상세에 Find my size가 없다", async ({ page }) => {
  await memberSession(page);
  await page.goto(CUSTOMER);
  await openStudio(page);
  const d = page.getByRole("dialog", { name: "AI Studio" });
  await expect(d.getByRole("tab")).toHaveText(["Find products"]);
  await expect(d.getByText("Please don't include names, contact details or body measurements.")).toBeVisible();   // 이 판의 서버는 그런 글을 막지 않는다
  await page.goto(`${CUSTOMER}/products/MOCK001`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect(page.getByRole("button", { name: "Find my size" })).toHaveCount(0);
});

test("서버 목록을 읽지 못하면 알리고 AI 단추를 모두 뺀다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, {}, 503));
  await page.goto(`${CUSTOMER}/ai-studio`);
  await expect(page.getByRole("main").getByRole("alert")).toContainText("can't load AI services");
  await expect(page.getByRole("main").getByRole("button")).toHaveCount(0);
});

test("로그인하지 않고 누르면 로그인한 뒤 고른 서비스가 열리고, 새로고침해도 다시 열리지 않는다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.route("**/api/members/login", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.goto(CUSTOMER);
  await openStudio(page);
  await submitLogin(page, "a@example.com", "Test1234!", page.locator("dialog[open]"));
  const d = page.getByRole("dialog", { name: "AI Studio" });
  await expect(d.getByRole("tab", { name: "Find products" })).toHaveAttribute("aria-selected", "true");
  await expect(page).toHaveURL(`${CUSTOMER}/ai-studio`);
  await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.reload();
  await expect(page.getByRole("main").getByRole("button", { name: "Find products" })).toBeEnabled();
  await expect(d).toBeHidden();
});
