import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 취향 My Style (29번, IM-1572 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
test.skip(process.env.MOCK_TASTE !== "on", "MOCK_TASTE=on일 때만");

const off = {
  interests: { categories: [] as string[], sizes: { TOP: null, WAIST: null } as Record<string, string | null> }, sizeOptions: { TOP: ["S", "M", "L"], WAIST: ["W28", "W30"] },
  personalized: false, scores: [] as object[], calculatedAt: null as string | null, policyVersion: null as string | null,
};
const scored = { ...off, personalized: true, scores: [{ category: "OUTER", score: 72, orderCount: 4, months: 12 }], calculatedAt: "2026-12-25T03:00:00", policyVersion: "1" };

async function open(page: Page, first: typeof off = off, fail = false) {
  const log: { what: string; body: unknown }[] = [];
  let now = first;
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji", memberStatusCd: "ACTIVE" }));
  await page.route("**/api/members/me/taste**", (r) => json(r, now));
  await page.route("**/api/members/me/taste/*", (r) => {
    const what = r.request().url().split("/").pop()!, body = r.request().postDataJSON();
    log.push({ what, body });
    if (fail) return json(r, {}, 500);
    if (what === "interests") now = { ...now, interests: body };
    if (what === "personalized") now = body.on ? { ...scored, interests: now.interests } : { ...off, interests: now.interests };
    if (what === "reset") now = { ...now, scores: [], calculatedAt: null };
    return r.fulfill({ status: 204 });
  });
  await page.goto(`${CUSTOMER}/account/taste`);
  await expect(page.getByRole("heading", { name: "Your interests" })).toBeVisible();
  return log;
}
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}
const toggle = (page: Page) => page.getByRole("switch", { name: "Personalize with my orders" });

test("[가짜 응답] 처음에는 꺼져 있고, 켜면 근거와 셈한 때가 보이고, 끄면 점수만 지운다", async ({ page }) => {
  const log = await open(page);
  await expect(toggle(page)).not.toBeChecked();
  await expect(page.getByText("This is off.")).toBeVisible();
  await expect(page.getByRole("table")).toHaveCount(0);
  await clean(page);
  await toggle(page).click();
  const line = page.getByRole("row", { name: /Outerwear/ });
  await expect(line).toContainText("72");
  await expect(line).toContainText("4 orders in the last 12 months");
  await expect(page.getByText("Updated on Dec 25, 2026 · Policy version 1")).toBeVisible();
  await clean(page);
  await toggle(page).click();
  const d = page.getByRole("dialog", { name: "Turn off personalization?" });
  await d.getByRole("button", { name: "Cancel" }).click();
  await expect(toggle(page)).toBeChecked();
  await toggle(page).click();
  await d.getByRole("button", { name: "Turn off" }).click();
  await expect(page.getByText("Personalization is off. Your scores were deleted.")).toBeVisible();
  await expect(page.getByRole("table")).toHaveCount(0);
  expect(log.map((l) => [l.what, l.body])).toEqual([["personalized", { on: true }], ["personalized", { on: false }]]);
});

test("[가짜 응답] 처음부터 다시: 확인한 뒤에만 지우고 켜진 채로 남는다", async ({ page }) => {
  const log = await open(page, scored);
  await page.getByRole("button", { name: "Reset my scores" }).click();
  expect(log).toEqual([]);
  await page.getByRole("dialog").getByRole("button", { name: "Reset" }).click();
  await expect(page.getByText("No scores yet.")).toBeVisible();
  await expect(toggle(page)).toBeChecked();
});

test("[가짜 응답] 관심 분류와 사이즈 저장, 저장하지 않고 나가면 묻는다", async ({ page }) => {
  const log = await open(page);
  const save = page.getByRole("button", { name: "Save", exact: true });
  await expect(save).toBeDisabled();
  await page.getByRole("checkbox", { name: "Outerwear" }).check();
  await page.getByRole("combobox", { name: /Tops size/ }).click();
  await page.getByRole("option", { name: "M", exact: true }).click();
  await page.getByRole("main").getByRole("link", { name: "Home" }).click();
  await page.getByRole("dialog", { name: "Leave without saving?" }).getByRole("button", { name: "Stay" }).click();
  await save.click();
  await expect(page.getByText("Saved.", { exact: true })).toBeVisible();
  expect(log).toEqual([{ what: "interests", body: { categories: ["OUTER"], sizes: { TOP: "M", WAIST: null } } }]);
  await expect(save).toBeDisabled();
});

test("[가짜 응답] 실패하면 켜진 것처럼 보이지 않는다", async ({ page }) => {
  await open(page, off, true);
  await toggle(page).click();
  await expect(page.getByRole("alert").filter({ hasText: "Something went wrong" })).toBeVisible();
  await expect(toggle(page)).not.toBeChecked();
});
