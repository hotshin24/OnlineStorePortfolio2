import type { Page } from "@playwright/test";
import { test, expect } from "../../lib/fixtures";
import { Admin } from "../../lib/admin";
import { ADDRESS, buyableSku, newMember, placeOrder, H } from "../../lib/member";

// 고객 16 주문 조회 (구현 IM-954 A): 로그인하지 않은 브라우저에서 주문번호·우편번호·이메일로 본다.
// 회원·주문은 request(브라우저와 쿠키가 따로)로 만들어 화면은 로그인 전 상태다.

// 조회 실패 수는 접속 주소마다 백엔드 메모리에 30분 남는다(OrderLookupService). 화면 요청은 고객 앱 서버를 거쳐 모두 127.0.0.1이라
// 프로젝트 6개·반복 실행의 실패가 한 주소에 쌓여 10번을 넘으면 관계없는 시험이 "Too many attempts."가 된다.
// 시험마다 고유 주소를 붙여(내부망 요청의 X-Forwarded-For를 믿음) 주소 제한을 서로 떼어 놓는다. 주문번호 제한은 그대로 시험된다.
const testIp = () => `198.${18 + Math.floor(Math.random() * 2)}.${Math.floor(Math.random() * 256)}.${Math.floor(Math.random() * 254) + 1}`;
async function ownIp(page: Page, ip = testIp()): Promise<string> {
  await page.route("**/api/orders/lookup", (r) => r.continue({ headers: { ...r.request().headers(), "x-forwarded-for": ip } }));
  return ip;
}

test("주문 조회: 빈 칸 안내 → 틀린 이메일 → 맞는 정보로 상태, 송장은 출고 뒤", async ({ page, request }) => {
  test.setTimeout(150_000);
  const m = await newMember(request);
  const sku = await buyableSku(request);
  const no = await placeOrder(request, m, sku.skuId);

  await ownIp(page);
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
  let tracking: string[];
  try {
    await admin.ship(no);
    tracking = (await admin.waybillsOf(no)).filter(w => w.SHIPMENT_WAYBILL_STATUS_CD !== "CANCELED").map(w => w.TRACKING_NO);
    expect(tracking.length).toBeGreaterThan(0);
  } finally { await admin.close(); }
  // 근거: C34-010 F012·ord_content.py OC-188 A — 출고 뒤 실제 송장을 재조회한다. 검수판은 데모 번호를 링크 없이 표시한다.
  const verifyShipped = async () => {
    const loaded = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/orders/lookup");
    await check.click();
    const response = await loaded;
    expect(response.ok()).toBe(true);
    const order = await response.json();
    expect(order.orderNo).toBe(no);
    expect(order.waybills.map((w: { trackingNo: string }) => w.trackingNo).sort()).toEqual([...tracking].sort());
    const shipped = page.getByRole("region", { name: "Shipped" });
    for (const number of tracking) await expect(shipped).toContainText(number);
    await expect(shipped).not.toContainText(ADDRESS.recipientNm);
  };
  await verifyShipped();
  await page.reload();
  await page.getByLabel("Order number*").fill(no);
  await page.getByLabel("Delivery postal code*").fill(ADDRESS.postalCode);
  await page.getByLabel("Email address*").fill(m.email);
  await verifyShipped();

  // 전체 내용은 로그인 창으로
  await page.getByRole("button", { name: "Sign in to see full order details" }).click();
  await expect(page.locator("dialog[open]")).toBeVisible();
});

test("주문 조회: 10번 틀리면 잠시 막음", async ({ page, request }) => {
  const m = await newMember(request);
  const no = await placeOrder(request, m, (await buyableSku(request)).skuId);
  // 같은 주문번호로 세는 제한만 쓰도록 접속 주소를 시험마다 다르게. 후보가 적으면(전에는 250개) 반복 실행에서 겹쳐 준비 단계가 429가 됐다 → 약 13만 개.
  // 화면 요청은 또 다른 주소라, 막히는 것은 주문번호 제한 때문이다.
  const ip = testIp();
  for (let i = 0; i < 10; i++) {
    const r = await request.post("/api/orders/lookup", { headers: { ...H, "X-Forwarded-For": ip }, data: { orderNo: no, postalCode: "00000", email: m.email } });
    expect(r.status()).toBe(404);
  }
  await ownIp(page);
  await page.goto("/track-order");
  await page.getByLabel("Order number*").fill(no);
  await page.getByLabel("Delivery postal code*").fill(ADDRESS.postalCode);
  await page.getByLabel("Email address*").fill(m.email);
  await page.getByRole("button", { name: "Check order status" }).click();
  await expect(page.getByText("Too many attempts.")).toBeVisible();
});

// 하이드레이션 전에 친 값도 보낸다 (공용 Field): React가 칸에 붙기 전에 들어온 글자는 전에는 화면에만 남고 상태에 없어
// "Please enter your order number."가 나오고 칸이 비워졌다(모바일 WebKit 흔들림의 원인). 붙기 전 순간을 확정적으로 만들어 친다.
test("주문 조회: 하이드레이션 전에 친 값도 조회된다", async ({ page, request }) => {
  const m = await newMember(request);
  const sku = await buyableSku(request);
  const no = await placeOrder(request, m, sku.skuId);
  await page.addInitScript((v) => {
    const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!;
    const tick = () => {
      const inputs = (["orderNo", "postalCode", "email"] as const).map((n) => document.querySelector<HTMLInputElement>(`input[name="${n}"]`));
      if (inputs.every(Boolean)) {
        (window as unknown as { __typedBeforeReact: boolean }).__typedBeforeReact = !inputs.some((el) => Object.keys(el!).some((k) => k.startsWith("__reactFiber")));
        inputs.forEach((el, i) => { setter.call(el!, [v.no, v.postal, v.email][i]); el!.dispatchEvent(new Event("input", { bubbles: true })); });
        return;
      }
      const ch = new MessageChannel(); ch.port1.onmessage = tick; ch.port2.postMessage(0);
    };
    tick();
  }, { no, postal: ADDRESS.postalCode, email: m.email });
  await ownIp(page);
  await page.goto("/track-order");
  expect(await page.evaluate(() => (window as unknown as { __typedBeforeReact?: boolean }).__typedBeforeReact), "React가 붙기 전에 쳤다").toBe(true);
  await page.getByRole("button", { name: "Check order status" }).click();
  const result = page.getByRole("region", { name: "Preparing" });
  await expect(result).toContainText(no);
  await expect(page.getByLabel("Order number*")).toHaveValue(no);
});
