import { test, expect } from "../../lib/fixtures";
import { Admin } from "../../lib/admin";
import { H, buyableSku, newMember, placeOrder } from "../../lib/member";
import { accountMenu, ready, submitLogin } from "../../lib/ui";

// 고객 08 내 계정 · 11 수신 동의 (IM-842 C: 쪽과 처리 모두)

// 근거: content.py 30-3·C-296·IM-985 A — 저장한 별명과 변경한 비밀번호는 재조회·다음 로그인에 적용된다.
test("내 정보: 회원 정보 · 닉네임 저장 · 비밀번호 바꾸기", async ({ page }) => {
  const m = await newMember(page.request);
  await page.goto("/account");
  await expect(page.getByRole("heading", { name: /My Profile/ })).toBeVisible();
  await expect(page.getByText(m.memberNo)).toBeVisible();
  await page.getByRole("link", { name: "Edit information" }).click();
  await expect(page).toHaveURL(/\/account\/edit/);
  const nick = `e2e${Math.random().toString(36).slice(2, 8)}`;
  await page.getByRole("textbox", { name: "Nickname" }).fill(nick);
  await page.getByRole("button", { name: "Save nickname" }).click();
  await expect(page.getByText("Your nickname has been saved.")).toBeVisible();
  await page.getByLabel("Current password").fill(m.password);
  await page.getByLabel("New password", { exact: true }).fill("Next5678!");
  await page.getByLabel("Confirm new password").fill("Next5678!");
  await page.getByRole("button", { name: "Change password" }).click();
  await expect(page.getByText(/password has been changed|Your password/i).first()).toBeVisible();
  await page.reload();
  await expect(page.getByRole("textbox", { name: "Nickname" })).toHaveValue(nick);
  await page.goto("/account");
  await (await accountMenu(page)).getByRole("button", { name: "Sign out" }).click();
  await page.goto("/login");
  await ready(page);
  await submitLogin(page, m.email, m.password);
  await expect(page.getByText("The email address or password is incorrect.", { exact: false })).toBeVisible();
  const loggedIn = page.waitForResponse(r => r.request().method() === "POST" && r.url().endsWith("/api/members/login"));
  await submitLogin(page, m.email, "Next5678!");
  const response = await loggedIn;
  expect(response.ok()).toBe(true);
  const me = await page.request.get("/api/members/me", { headers: { ...H, Authorization: `Bearer ${(await response.json()).accessToken}` } });
  expect(me.ok()).toBe(true);
  expect(await me.json()).toMatchObject({ memberNo: m.memberNo, nickname: nick });
});

test("수신 동의: 이메일 광고를 켜고 저장하면 Agreed로 바뀜", async ({ page }) => {
  await newMember(page.request);
  await page.goto("/account#preferences");
  const email = page.getByRole("checkbox", { name: /News, offers and new arrivals by email/ });
  await email.check();
  await expect(page.getByText(/abroad/)).toHaveCount(0); // 해외 분석 동의는 동의한 적 없는 회원에게 보이지 않음 (대기-48 B)
  await page.getByRole("button", { name: "Save preferences" }).click();
  await expect(page.getByText(/Saved\./).first()).toBeVisible();
  await page.reload();
  await expect(page.locator("label", { hasText: "News, offers and new arrivals by email" })).toContainText("Agreed ·");
});

test("주문 목록: 기간 고르기, 주문 상세로", async ({ page }) => {
  const m = await newMember(page.request);
  const sku = await buyableSku(page.request);
  const no = await placeOrder(page.request, m, sku.skuId);
  await page.goto("/account/orders");
  const link = page.getByRole("link", { name: no, exact: true });
  await expect(link).toBeVisible();
  await page.getByRole("group", { name: "Period" }).getByRole("button", { name: "1 month" }).click();
  await expect(page).toHaveURL(/months=1/);
  await expect(link).toBeVisible();
  await link.click();
  await expect(page).toHaveURL(new RegExp(`/account/orders/${no}`));
  await expect(page.getByText("Preparing").first()).toBeVisible();
});

test("주문 상세: 출고 전 주문 취소", async ({ page }) => {
  const m = await newMember(page.request);
  const sku = await buyableSku(page.request);
  const no = await placeOrder(page.request, m, sku.skuId);
  await page.goto(`/account/orders/${no}`);
  const dlg = page.locator("dialog[open]").filter({ hasText: "Cancel this order?" });
  await expect(async () => {
    await page.getByRole("button", { name: "Cancel order" }).click();
    await expect(dlg).toBeVisible({ timeout: 2000 });
  }).toPass();
  await dlg.getByRole("button", { name: "Cancel order" }).click();
  await expect(page.getByText("Cancellation completed")).toBeVisible();
});

test("주문 상세: 배송 완료된 상품 구매 확정과 운송장", async ({ page }) => {
  test.setTimeout(240_000);   // 계약 서면 교부(알림 결과 조회 대기 1분)를 기다림
  const m = await newMember(page.request);
  const sku = await buyableSku(page.request);
  const no = await placeOrder(page.request, m, sku.skuId);
  const admin = await Admin.open();
  await admin.ship(no);
  await admin.deliver(no);
  await admin.close();
  await page.goto(`/account/orders/${no}`);
  await expect(page.getByText("Delivered").first()).toBeVisible();
  const dlg = page.locator("dialog[open]").filter({ hasText: "Confirm purchase?" });
  await expect(async () => {
    await page.getByRole("button", { name: "Confirm purchase" }).click();
    await expect(dlg).toBeVisible({ timeout: 2000 });
  }).toPass();
  await dlg.getByRole("button", { name: "Confirm purchase" }).click();
  await expect(page.getByText("Purchase confirmed").first()).toBeVisible();
  // 근거: ord_content.py 7-5 A — 고객 구매 확정은 다시 읽은 상품 상태와 확정 방식에도 남는다.
  await page.reload();
  await expect(page.getByText("Purchase confirmed").first()).toBeVisible();
  const detail = await page.request.get(`/api/members/orders/${no}`, { headers: { ...H, Authorization: `Bearer ${m.token}` } });
  expect(detail.ok()).toBe(true);
  const order = await detail.json();
  expect(order.items).toHaveLength(1);
  expect(order.items[0].orderItemStatusCd).toBe("PURCHASE_CONFIRMED");
  expect(order.items[0].purchaseConfirmedAt).toEqual(expect.any(String));
  expect(order.items[0].purchaseConfirmationMethodCd).toBe("CUSTOMER");
});

test("탈퇴: 비밀번호를 넣어 탈퇴 신청 → 내 정보에서 탈퇴 취소", async ({ page }) => {
  const m = await newMember(page.request);
  await page.goto("/account/delete");
  await page.getByLabel("Password", { exact: true }).fill(m.password);
  await page.getByLabel(/I understand the above/).check();
  await page.getByRole("button", { name: "Delete account" }).click();
  await expect(page.getByText(/Account deletion scheduled/).first()).toBeVisible();
  await page.goto("/account");
  await page.getByRole("button", { name: "Cancel deletion" }).click();
  await expect(page.getByText(/Account deletion scheduled/)).toHaveCount(0);
  // 근거: content.py 39-3·39-4 — 탈퇴 철회 뒤 정상 회원 상태가 복원된다.
  await page.reload();
  await expect(page.getByText(/Account deletion scheduled/)).toHaveCount(0);
  const me = await page.request.get("/api/members/me", { headers: { ...H, Authorization: `Bearer ${m.token}` } });
  expect(me.ok()).toBe(true);
  expect(await me.json()).toMatchObject({ memberNo: m.memberNo, memberStatusCd: "ACTIVE" });
  await accountMenu(page);
});
