import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 취향 My Style (29번, IM-1572 A, 개인화글-1 A). 모양은 26번 가지 s26-taste. 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
test.skip(process.env.MOCK_TASTE !== "on", "MOCK_TASTE=on일 때만");

type Item = { dimension: string; target: object; source: string; score: number; orderCnt: number };
type State = { enabledAt: string | null; resetAt: string | null; ruleVer: string | null; calculatedAt: string | null; consentVersion: string | null; items: Item[] };
const coat: Item = { dimension: "CATEGORY", target: { categoryId: 21, pathKey: "OUTER/COAT", name: "Coats" }, source: "INFERRED", score: 72.4, orderCnt: 4 };
const navy: Item = { dimension: "COLOR_FAMILY", target: { code: "NAVY", name: "Navy" }, source: "INFERRED", score: 41, orderCnt: 1 };
const old: Item = { dimension: "CATEGORY", target: { categoryId: 99, pathKey: "OLD", name: "Old category" }, source: "EXPLICIT", score: 60, orderCnt: 0 };
const off: State = { enabledAt: null, resetAt: null, ruleVer: null, calculatedAt: null, consentVersion: "2026-12-25", items: [] };
const on = (s: State): State => ({ ...s, enabledAt: "2026-12-25T12:00:00", ruleVer: "1", calculatedAt: "2026-12-25T03:00:00", items: [...s.items, coat, navy] });
const mine = (s: State) => s.items.filter((i) => i.source === "EXPLICIT");

async function open(page: Page, first: State = off, fail?: () => readonly [number, object] | undefined) {
  const log: { what: string; body: Record<string, unknown> }[] = [];
  let now = first;
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji", memberStatusCd: "ACTIVE" }));
  await page.route("**/api/members/me/taste**", (r) => json(r, now));
  await page.route("**/api/members/me/taste/*", (r) => {
    const what = r.request().url().split("/").pop()!, body = r.request().postDataJSON();
    log.push({ what, body });
    const bad = fail?.();
    if (bad) return json(r, bad[1], bad[0]);
    if (what === "interests") now = { ...now, items: [...body.categoryIds.map((id: number) => (id === 99 ? old : { ...old, target: { categoryId: id, name: "Outerwear" } })), ...body.colors.map((code: string) => ({ ...navy, target: { code, name: code }, source: "EXPLICIT", orderCnt: 0 })), ...now.items.filter((i) => i.source === "INFERRED")] };
    if (what === "personalized") now = body.on ? on(now) : { ...now, enabledAt: null, items: mine(now) };
    if (what === "reset") now = { ...now, calculatedAt: null, ruleVer: null, items: mine(now) };
    return json(r, now);
  });
  await page.goto(`${CUSTOMER}/account/taste`);
  await expect(page.getByRole("heading", { name: "Your interests" })).toBeVisible();
  return log;
}
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}
const toggle = (page: Page) => page.getByRole("switch", { name: "Personalize my shopping" });

test("[가짜 응답] 처음에는 꺼져 있고, 글을 읽고 창에서 켜야 켜진다. 창을 닫으면 켜지지 않는다", async ({ page }) => {
  const log = await open(page);
  await expect(toggle(page)).not.toBeChecked();
  await expect(page.getByText("This is off.")).toBeVisible();
  await clean(page);
  await toggle(page).click();
  const d = page.getByRole("dialog", { name: "Personalize my shopping" });
  await expect(d.getByRole("listitem")).toHaveCount(5);
  await expect(d).toContainText("This is off until you turn it on.");
  await expect(d).not.toContainText(/anonym/i);
  const [yes, no] = await Promise.all(["Turn on", "Not now"].map((name) => d.getByRole("button", { name }).boundingBox()));
  expect([yes!.width, yes!.height]).toEqual([no!.width, no!.height]); // 두 단추의 크기가 같다
  await clean(page);
  await d.getByRole("button", { name: "Not now" }).click();
  await expect(toggle(page)).not.toBeChecked();
  await toggle(page).click();
  await page.keyboard.press("Escape");
  await expect(d).toBeHidden();
  expect(log).toEqual([]);
  await toggle(page).click();
  await d.getByRole("button", { name: "Turn on" }).click();
  await expect(toggle(page)).toBeChecked();
  await expect(page.getByRole("row", { name: /Coats/ })).toContainText("72");
  await expect(page.getByRole("row", { name: /Coats/ })).toContainText("4 orders in the last 12 months");
  await expect(page.getByRole("row", { name: /Navy/ })).toContainText("1 order in");
  await expect(page.getByText("Updated on Dec 25, 2026 · Policy version 1")).toBeVisible();
  await clean(page);
  expect(log).toEqual([{ what: "personalized", body: { on: true, termsVersion: "2026-12-25" } }]);
});

test("[가짜 응답] 끄면 계산한 것만 지우고, 처음부터 다시는 켜진 채로 남는다", async ({ page }) => {
  const log = await open(page, on({ ...off, items: [old] }));
  await page.getByRole("button", { name: "Start over" }).click();
  const again = page.getByRole("dialog", { name: "Start over?" });
  await expect(again).toContainText("won't count orders placed before now");
  expect(log).toEqual([]);
  await again.getByRole("button", { name: "Start over" }).click();
  await expect(page.getByText("No results yet.")).toBeVisible();
  await expect(toggle(page)).toBeChecked();
  await toggle(page).click();
  const d = page.getByRole("dialog", { name: "Turn off personalization?" });
  await d.getByRole("button", { name: "Cancel" }).click();
  await expect(toggle(page)).toBeChecked();
  await toggle(page).click();
  await d.getByRole("button", { name: "Turn off" }).click();
  await expect(page.getByText("Interests you chose yourself are still saved, but we won't use them.")).toBeVisible();
  await expect(page.getByRole("checkbox", { name: "Old category" })).toBeChecked();
  expect(log.map((l) => l.what)).toEqual(["reset", "personalized"]);
});

test("[가짜 응답] 관심 저장: 분류와 컬러, 메뉴에서 빠진 분류도 지울 수 있고, 저장하지 않고 나가면 묻는다", async ({ page }) => {
  const log = await open(page, { ...off, items: [old] });
  const save = page.getByRole("button", { name: "Save", exact: true });
  await expect(save).toBeDisabled();
  await page.getByRole("checkbox", { name: "Old category" }).uncheck();
  await page.getByRole("checkbox", { name: "Outerwear" }).check();
  await page.getByRole("checkbox", { name: "Navy" }).check();
  await page.getByRole("main").getByRole("link", { name: "Home" }).click();
  await page.getByRole("dialog", { name: "Leave without saving?" }).getByRole("button", { name: "Stay" }).click();
  await save.click();
  await expect(page.getByText("Saved.", { exact: true })).toBeVisible();
  expect(log).toEqual([{ what: "interests", body: { categoryIds: [1], colors: ["NAVY"] } }]);
  await expect(save).toBeDisabled();
});

test("[가짜 응답] 켤 수 없을 때: 실패, 글이 바뀜, 아직 열지 않음", async ({ page }) => {
  let bad: readonly [number, object] = [500, {}];
  await open(page, off, () => bad);
  await toggle(page).click();
  const d = page.getByRole("dialog");
  await d.getByRole("button", { name: "Turn on" }).click();
  await expect(d.getByRole("alert")).toContainText("Something went wrong");
  bad = [409, { code: "TASTE_TERMS_CHANGED" }];
  await d.getByRole("button", { name: "Turn on" }).click();
  await expect(d.getByRole("alert")).toContainText("Please refresh the page and read it again.");
  await d.getByRole("button", { name: "Not now" }).click();
  await expect(toggle(page)).not.toBeChecked();
  await page.unrouteAll();
  await open(page, { ...off, consentVersion: null });
  await expect(toggle(page)).toBeDisabled();
  await expect(page.getByText("This isn't available yet.")).toBeVisible();
});
