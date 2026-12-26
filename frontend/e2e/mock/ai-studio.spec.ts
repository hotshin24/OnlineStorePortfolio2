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

// 배포 설정으로 빌드한 판은 as-deployed.spec.ts가 본다
test.beforeEach(() => test.skip(["off", "find=demo"].includes(process.env.MOCK_AI_STUDIO ?? ""), "다섯 서비스를 연 판에서만"));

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

test("허브: 다섯 서비스와 시험용 답 표시를 보이고, 서버가 열지 않은 서비스에는 단추가 없다. 접근성 위반 0, 넘침 0", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }]));
  await page.goto(`${CUSTOMER}/ai-studio`);
  const card = (name: string) => page.getByRole("main").getByRole("listitem").filter({ has: page.getByRole("heading", { name }) });
  await expect(card("AI Product Finder").getByRole("button", { name: "Find products" })).toBeEnabled();
  await expect(page.getByText("Sign in to use AI services.", { exact: false })).toHaveCount(0);
  await expect(card("AI Product Finder")).toContainText("Demo");
  await expect(card("AI Size Advisor").getByRole("link", { name: "Choose a product" })).toHaveAttribute("href", "/category");
  await expect(card("AI Size Advisor")).toContainText("Your numbers aren’t sent to AI.");
  for (const name of ["AI Stylist", "AI Visual Search", "AI Voice Shopping"]) {
    await expect(card(name)).toContainText("Coming soon");
    await expect(card(name)).toContainText("Not available yet");
    await expect(card(name).getByRole("button")).toHaveCount(0);
  }
  await expect(page.getByText("Demo: Test model answers. No external AI is called.")).toBeVisible();
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  expect((await new AxeBuilder({ page }).include("main").include("header").analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
});

test("서버 목록을 읽지 못하면 알리고 AI 단추를 모두 뺀다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/ai/agents", (r) => json(r, {}, 503));
  await page.goto(`${CUSTOMER}/ai-studio`);
  await expect(page.getByRole("main").getByRole("alert")).toContainText("can't load AI services");
  await expect(page.getByRole("main").getByRole("button")).toHaveCount(0);
});

test("카드마다 맞는 화면이 열리고, 닫으면 누른 단추로 초점이 돌아온다", async ({ page }) => {
  // 시험용 Chromium은 음성 언어 묶음을 물으면 스스로 꺼진다. 음성은 voice-ui 시험이 따로 본다
  await page.addInitScript(() => { for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(window, k, { configurable: true, value: undefined }); });
  await memberSession(page);
  await page.goto(`${CUSTOMER}/ai-studio`);
  const d = page.getByRole("dialog", { name: "AI Studio" });
  for (const [action, tab] of [["Find products", "Find products"], ["Style an outfit", "Style me"], ["Search with a photo", "Find products"], ["Start talking", "Shop by voice"]]) {
    const b = page.getByRole("main").getByRole("button", { name: action, exact: true });
    await b.click();
    await expect(d.getByRole("tab", { name: tab })).toHaveAttribute("aria-selected", "true");
    await page.keyboard.press("Escape");
    await expect(d).toBeHidden();
    await expect(b).toBeFocused();
  }
});

test("로그인하지 않고 누르면 로그인한 뒤 고른 서비스가 열리고, 새로고침해도 다시 열리지 않는다", async ({ page }) => {
  await memberSession(page);
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.route("**/api/members/login", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.goto(CUSTOMER);
  await openStudio(page, "Style an outfit");
  await submitLogin(page, "a@example.com", "Test1234!", page.locator("dialog[open]"));
  const d = page.getByRole("dialog", { name: "AI Studio" });
  await expect(d.getByRole("tab", { name: "Style me" })).toHaveAttribute("aria-selected", "true");
  await expect(page).toHaveURL(`${CUSTOMER}/ai-studio`);
  await page.route("**/api/members/token/refresh", (r) => json(r, { accessToken: "t", identityReverificationRequired: false }));
  await page.reload();
  await expect(page.getByRole("main").getByRole("button", { name: "Style an outfit" })).toBeEnabled();
  await expect(d).toBeHidden();
});

// 화면 사진 (검토용)
if (process.env.SHOTS)
  test("화면 사진", async ({ page }, info) => {
    await memberSession(page);
    const shot = (name: string, fullPage = true) => page.screenshot({ path: `${process.env.SHOTS}/${name}_${info.project.name}.png`, fullPage });
    await page.goto(CUSTOMER);
    await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();
    await shot("AI_STUDIO_1_메인", false);
    await page.route("**/api/members/ai/agents", (r) => json(r, [{ agentCd: "PRODUCT_FINDER" }]));
    await page.goto(`${CUSTOMER}/ai-studio`);
    await expect(page.getByRole("button", { name: "Find products" })).toBeEnabled();
    await shot("AI_STUDIO_2_허브");
  });
