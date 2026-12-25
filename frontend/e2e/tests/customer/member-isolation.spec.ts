import type { BrowserContext, Locator, Page } from "@playwright/test";
import { expect, fakePostcode, test } from "../../lib/fixtures";
import { buyableSku, H, newMember, placeOrder, type Member } from "../../lib/member";
import { ready, seedBag, submitLogin } from "../../lib/ui";

// 화면에는 지금 로그인한 회원의 정보만 보인다 (실제 서버, 시험용으로 만든 회원과 주소)

/** 결제를 마친 주문 하나가 있는 회원으로 로그인한 상태. mark는 그 주문의 상세 주소 */
async function buyer(page: Page): Promise<{ orderNo: string; mark: string; skuId: number }> {
  const m = await newMember(page.request);
  const { skuId } = await buyableSku(page.request);
  const orderNo = await placeOrder(page.request, m, skuId);
  const o = await (await page.request.get(`/api/members/orders/${orderNo}`, { headers: { ...H, Authorization: `Bearer ${m.token}` } })).json();
  return { orderNo, mark: o.detailAddress, skuId };
}
/** 따로 만든 다른 회원 */
async function another(page: Page): Promise<Member> {
  const ctx = await page.context().browser()!.newContext({ baseURL: test.info().project.use.baseURL });
  const m = await newMember(ctx.request);
  await ctx.close();
  return m;
}
const click = (b: Locator) => b.first().evaluate((el: HTMLElement) => el.click());   // 휴대폰 폭에서는 메뉴 안에 있다
async function signOut(page: Page) {
  await expect(page.getByRole("button", { name: "Sign out" }).first()).toBeAttached();
  await click(page.getByRole("button", { name: "Sign out" }));
  await expect(page).toHaveURL(/:\d+\/$/);   // 로그아웃하면 첫 화면으로 간다
  await expect(page.getByRole("link", { name: "Sign in", exact: true }).first()).toBeAttached();
}
async function signIn(page: Page, m: Member) {
  await page.goto("/login");
  await ready(page);
  await submitLogin(page, m.email, m.password, page.getByRole("main"));
  await page.waitForURL((u) => !u.pathname.startsWith("/login"));
}
const none = (page: Page, text: string) => expect.poll(() => page.evaluate((t) => document.body.textContent!.includes(t) || [...document.querySelectorAll("input")].some((i) => i.value.includes(t)), text)).toBe(false);
const complete = (orderNo: string) => `/checkout/complete?order=${encodeURIComponent(orderNo)}`;
async function otherTab(context: BrowserContext): Promise<Page> {
  const p = await context.newPage();
  await fakePostcode(p);
  await p.goto("/customer-service");
  return p;
}

test("로그아웃하면 주문 완료 화면에 주문과 배송지가 없고, 다른 회원으로 로그인해도 보이지 않는다", async ({ page }) => {
  const b = await another(page);
  const a = await buyer(page);
  await page.goto(complete(a.orderNo));
  await expect(page.getByRole("main")).toContainText(a.mark);
  await signOut(page);
  await page.goto(complete(a.orderNo));
  await expect(page.getByRole("main")).toContainText("Please sign in");
  await none(page, a.mark);
  await signIn(page, b);
  await page.goto(complete(a.orderNo));
  await expect(page.getByRole("main")).toContainText("We couldn't find this order.");
  await none(page, a.mark);
});

test("여러 탭: 한 탭에서 로그아웃하고 다른 회원으로 바꾸면 다른 탭도 지금 회원의 화면이 된다", async ({ page, context }) => {
  const b = await another(page);
  const a = await buyer(page);
  await page.goto(complete(a.orderNo));
  await expect(page.getByRole("main")).toContainText(a.mark);
  const other = await otherTab(context);
  await signOut(other);
  await none(page, a.mark);
  await expect(page.getByRole("main")).toContainText("Please sign in");
  await signIn(other, b);
  await expect(page.getByRole("main")).toContainText("We couldn't find this order.");
  await none(page, a.mark);
});

test("체크아웃: 회원이 바뀌면 배송지 입력과 장바구니가 새로 시작한다", async ({ page }) => {
  const b = await another(page);
  await newMember(page.request);
  const { skuId } = await buyableSku(page.request);
  await seedBag(page, [{ skuId, qty: 1 }]);
  await page.goto("/checkout");
  await page.getByLabel("Recipient*").fill("시험 수령인");
  await page.getByLabel("Phone number*").fill("010-1234-5678");
  await signOut(page);
  await signIn(page, b);
  await page.goto("/checkout");
  await expect(page.getByText("There is nothing to check out.")).toBeVisible();
  await none(page, "시험 수령인");
  await none(page, "1234-5678");
});
