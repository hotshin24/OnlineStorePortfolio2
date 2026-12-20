import { test, expect } from "../../lib/fixtures";
import { Admin } from "../../lib/admin";
import { ADDRESS, buyableSku, newMember, placeOrder, H } from "../../lib/member";

// 고객 16 주문 조회 (구현 IM-954 A): 로그인하지 않은 브라우저에서 주문번호·우편번호·이메일로 본다.
// 회원·주문은 request(브라우저와 쿠키가 따로)로 만들어 화면은 로그인 전 상태다.

test("주문 조회: 빈 칸 안내 → 틀린 이메일 → 맞는 정보로 상태, 송장은 출고 뒤", async ({ page, request }) => {
  test.setTimeout(150_000);
  const m = await newMember(request);
  const sku = await buyableSku(request);
  const no = await placeOrder(request, m, sku.skuId);

  await page.goto("/track-order");
  const check = page.getByRole("button", { name: "Check order status" });
  await expect(async () => {
    await check.click();
    await expect(page.getByText("Please enter your order number.")).toBeVisible({ timeout: 1000 });
  }).toPass();
  await expect(page.getByLabel("Order number*")).toBeFocused();

  await page.getByLabel("Order number*").fill(no.toLowerCase());
  await page.getByLabel("Delivery postal code*").fill(ADDRESS.postalCode);
  await page.getByLabel("Email address*").fill("nobody@monowave.test");
  await check.click();
  await expect(page.getByText("We couldn't find an order with these details.")).toBeVisible();

  await page.getByLabel("Email address*").fill(m.email);
  await check.click();
  const result = page.getByRole("region", { name: "Preparing" });
  await expect(result).toContainText(no);
  await expect(result).toContainText(sku.name);
  await expect(result).toContainText("The tracking number appears here once it leaves our warehouse.");
  // 개인정보와 금액은 나오지 않는다
  await expect(result).not.toContainText(ADDRESS.recipientNm);
  await expect(result).not.toContainText("₩");

  const admin = await Admin.open();
  await admin.ship(no);
  await admin.close();
  await check.click();
  await expect(page.getByRole("region", { name: "Shipped" }).getByRole("link")).toBeVisible();

  // 전체 내용은 로그인 창으로
  await page.getByRole("button", { name: "Sign in to see full order details" }).click();
  await expect(page.locator("dialog[open]")).toBeVisible();
});

test("주문 조회: 10번 틀리면 잠시 막음", async ({ page, request }) => {
  const m = await newMember(request);
  const no = await placeOrder(request, m, (await buyableSku(request)).skuId);
  // 같은 주문번호로 세는 제한만 쓰도록 접속 주소를 시험마다 다르게 (내부망 요청의 X-Forwarded-For를 믿음)
  const ip = `203.0.113.${Math.floor(Math.random() * 250) + 1}`;
  for (let i = 0; i < 10; i++) {
    const r = await request.post("/api/orders/lookup", { headers: { ...H, "X-Forwarded-For": ip }, data: { orderNo: no, postalCode: "00000", email: m.email } });
    expect(r.status()).toBe(404);
  }
  await page.goto("/track-order");
  await page.getByLabel("Order number*").fill(no);
  await page.getByLabel("Delivery postal code*").fill(ADDRESS.postalCode);
  await page.getByLabel("Email address*").fill(m.email);
  await page.getByRole("button", { name: "Check order status" }).click();
  await expect(page.getByText("Too many attempts.")).toBeVisible();
});
