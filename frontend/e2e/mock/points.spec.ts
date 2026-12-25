import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 적립금과 예치금 (21번, IM-1364 A, IM-1365 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 서버는 아직 없다.
// 쓰는 기능을 열기 전의 모습(view)으로 빌드해 본다: 잔액이나 내역이 있는 회원에게만 보인다.
test.skip(process.env.MOCK_POINTS !== "view", "MOCK_POINTS=view일 때만");

type Money = { points: object | null; storeCredit: object | null };
const none = { points: { balanceAmt: 0, scheduledAmt: 0, expiringAmt: 0, firstExpiresDt: null as string | null, hasHistory: false }, storeCredit: { balanceAmt: 0, hasHistory: false } };
const some = { points: { balanceAmt: 12340, scheduledAmt: 1190, expiringAmt: 2000, firstExpiresDt: "2027-01-31", hasHistory: true }, storeCredit: { balanceAmt: 35000, hasHistory: true } };
const e = { pointLedgerId: 1, transactionTypeCd: "ACCRUAL", accrualReasonCd: "PURCHASE" as string | null, amt: 1190, statusCd: "CONFIRMED" as string | null, createdAt: "2026-12-20T10:00:00", expiresDt: "2027-12-31" as string | null, orderNo: "20261220-AB12CD" as string | null, description: "구매 적립" };
const points = [
  { ...e, pointLedgerId: 9, statusCd: "SCHEDULED", expiresDt: null },
  { ...e, pointLedgerId: 8, transactionTypeCd: "USE", accrualReasonCd: null, amt: -5000, expiresDt: null },
  { ...e, pointLedgerId: 7, accrualReasonCd: "CLAIM_COMPENSATION", amt: 3000, orderNo: null },
  { ...e, pointLedgerId: 6, transactionTypeCd: "EXPIRATION", accrualReasonCd: null, amt: -700, orderNo: null, expiresDt: null },
  { ...e, pointLedgerId: 5, statusCd: "CANCELED" },
  { ...e, pointLedgerId: 4, transactionTypeCd: "SOMETHING_NEW", accrualReasonCd: null, orderNo: null },
];
const credit = [
  { depositLedgerId: 3, transactionTypeCd: "PAYOUT", creditReasonCd: null, amt: -10000, description: "계좌로 출금", orderNo: null, createdAt: "2026-12-20T10:00:00" },
  { depositLedgerId: 2, transactionTypeCd: "CREDIT", creditReasonCd: "REFUND_CREDIT", amt: 45000, description: "환불", orderNo: "20261220-AB12CD", createdAt: "2026-12-19T10:00:00" },
];

async function open(page: Page, path: string, o: { balance?: (n: number) => Money | null; history?: (u: URL, r: Route) => unknown } = {}) {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji", memberStatusCd: "ACTIVE" }));
  // 적립금과 예치금은 서버의 주소가 다르다. balance가 null이면 둘 다 실패한 것
  const part = (key: "points" | "storeCredit") => {
    let n = 0;
    return (r: Route) => {
      const b = o.balance ? o.balance(++n) : some;
      return b?.[key] ? json(r, b[key]) : json(r, {}, 500);
    };
  };
  await page.route("**/api/members/me/points", part("points"));
  await page.route("**/api/members/me/deposits", part("storeCredit"));
  await page.route("**/api/members/me/points/history?**", (r) => (o.history?.(new URL(r.request().url()), r) ?? json(r, { items: points, nextCursor: null })) as Promise<void>);
  await page.route("**/api/members/me/deposits/history?**", (r) => json(r, { items: credit, nextCursor: null }));
  await page.goto(CUSTOMER + path);
}
const panel = (page: Page, name: string) => page.getByRole("tabpanel", { name });
const menu = async (page: Page) => {
  await expect(page.getByText("Welcome minji")).toBeAttached();   // 로그인과 내 정보를 읽은 뒤
  await page.waitForLoadState("networkidle");                      // 잔액의 답까지 온 뒤에 메뉴를 본다
  const toggle = page.getByRole("button", { name: "Your Account" });
  if (await toggle.isVisible()) await toggle.click();
  return page.getByRole("navigation", { name: "Account" }).getByRole("link", { name: "Points & Credit" });
};

test("잔액과 내역: 부호, 예정, 취소, 끝나는 날, 모르는 유형", async ({ page }) => {
  await open(page, "/account/points");
  const p = panel(page, "Points");
  await expect(p).toContainText("Available₩12,340");
  await expect(p).toContainText("On the way₩1,190");
  await expect(p).toContainText("₩2,000 within 30 days, from Jan 31, 2027");
  const row = p.getByRole("listitem");
  await expect(row).toHaveCount(6);
  await expect(row.nth(0)).toContainText("Earned from an order+₩1,190");
  await expect(row.nth(0)).toContainText("On the way");
  await expect(row.nth(0).getByRole("link", { name: "Order 20261220-AB12CD" })).toHaveAttribute("href", "/account/orders/20261220-AB12CD");
  await expect(row.nth(1)).toContainText("Used−₩5,000");
  await expect(row.nth(2)).toContainText("From MONOWAVE+₩3,000");
  await expect(row.nth(2)).toContainText("Expires Dec 31, 2027");
  await expect(row.nth(3)).toContainText("Expired−₩700");
  await expect(row.nth(4).locator("s")).toHaveText("+₩1,190");
  await expect(row.nth(4)).not.toContainText("Expires");
  await expect(row.nth(5)).toContainText("Points updated");
  await expect(page.getByText("Points and store credit can't be used at checkout yet.")).toBeVisible();
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);

  await page.getByRole("tab", { name: "Store credit" }).click();
  await expect(page).toHaveURL(/tab=credit/);
  const c = panel(page, "Store credit");
  await expect(c).toContainText("Available₩35,000");
  await expect(c.getByRole("listitem").nth(1)).toContainText("Refund to store credit+₩45,000");
  await expect(c.getByRole("listitem").nth(0)).toContainText("Withdrawn−₩10,000");
});

test("거르기: 늦게 온 앞 조건의 답을 보이지 않는다", async ({ page }) => {
  const asked: string[] = [];
  await open(page, "/account/points", {
    history: async (u, r) => {
      const g = u.searchParams.get("group") ?? "ALL";
      asked.push(g);
      if (g === "USED") await new Promise((ok) => setTimeout(ok, 1500));
      await json(r, { items: g === "ALL" ? points : g === "USED" ? [points[1]] : [], nextCursor: null }).catch(() => {});
    },
  });
  const p = panel(page, "Points");
  await expect(p.getByRole("listitem")).toHaveCount(6);
  for (const g of ["Used", "Expired"]) {
    await p.getByRole("combobox", { name: /Show/ }).click();
    await p.getByRole("option", { name: g, exact: true }).click();
  }
  await expect(p.getByText("Nothing to show here.")).toBeVisible();
  await page.waitForTimeout(1700);
  await expect(p.getByText("Used", { exact: true }).and(p.locator("p"))).toHaveCount(0);
  expect(asked).toEqual(expect.arrayContaining(["ALL", "USED", "EXPIRED"]));
});

test("메뉴: 잔액도 내역도 없으면 없고, 예치금만 있어도 있고, 확인하지 못하면 숨기지 않는다", async ({ page }) => {
  let b: Money | null = none;
  await open(page, "/account", { balance: () => b });
  await expect(await menu(page)).toHaveCount(0);
  b = { ...none, storeCredit: { balanceAmt: 0, hasHistory: true } };
  await page.reload();
  await expect(await menu(page)).toBeVisible();
  b = null;
  await page.reload();
  await expect(await menu(page)).toBeVisible();
});

test("잔액을 읽지 못하면 0원이라고 하지 않고 다시 읽을 수 있다", async ({ page }) => {
  await open(page, "/account/points", { balance: (n) => (n === 1 ? null : some) });
  const p = panel(page, "Points");
  await expect(p.getByRole("alert")).toContainText("Your points couldn't be loaded.");
  await expect(p).not.toContainText("₩0");
  await expect(p.getByRole("listitem")).toHaveCount(6);
  await p.getByRole("button", { name: "Try again" }).click();
  await expect(p).toContainText("Available₩12,340");
});

test("적립금 서버만 실패해도 예치금은 보인다", async ({ page }) => {
  await open(page, "/account/points?tab=credit", { balance: () => ({ points: null, storeCredit: some.storeCredit }) });
  await expect(panel(page, "Store credit")).toContainText("Available₩35,000");
  await expect(await menu(page)).toBeVisible();
  await page.getByRole("tab", { name: "Points" }).click();
  await expect(panel(page, "Points").getByRole("alert")).toContainText("Your points couldn't be loaded.");
});

test("탈퇴 화면은 사라질 적립금과 먼저 찾을 예치금을 알린다", async ({ page }) => {
  await page.route("**/api/members/me/login-methods", (r) => json(r, [{ loginTypeCd: "EMAIL", connected: true }]));
  await open(page, "/account/delete");
  await expect(page.getByText("₩12,340 in points will be removed when your account is deleted.")).toBeVisible();
  await expect(page.getByText(/You have ₩35,000 in store credit/)).toBeVisible();
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir);
  await open(page, "/account/points");
  await expect(panel(page, "Points").getByRole("listitem")).toHaveCount(6);
  await page.evaluate(() => scrollTo(0, 0));
  await page.screenshot({ path: `${dir}/10_points_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true });
});
