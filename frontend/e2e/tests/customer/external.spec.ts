import { expect, test } from "../../lib/fixtures";
import { buyableSku, newMember } from "../../lib/member";
import { seedBag } from "../../lib/ui";
import { outside } from "../../lib/outside";

// 화면을 여는 것만으로 다른 회사 서버에 접속하지 않는다 (글꼴을 우리 서버에서, 사용자 결정 2026-12-25 대기-51 A)
test("외부 연결: 쪽을 열기만 해서는 없고, 배송지 우편번호 찾기를 누를 때만 카카오에 접속한다", async ({ page, baseURL }) => {
  const seen = outside(page, baseURL!);
  await newMember(page.request);
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  for (const u of ["/", "/category", `/products/${sku.styleNo}`, "/bag", "/find-account", "/track-order", "/customer-service", "/shipping-returns", "/terms", "/privacy",
    "/account", "/account/edit", "/account/orders", "/account/addresses", "/checkout"]) {
    await page.goto(u);
    await page.waitForLoadState("networkidle", { timeout: 5_000 }).catch(() => {});
  }
  expect([...seen]).toEqual([]);
  expect(await page.evaluate(() => [...document.fonts].filter((f) => f.status === "loaded").map((f) => f.family.replace(/"/g, "")))).toEqual(expect.arrayContaining(["Roboto", "Old Standard TT"]));
  await page.getByLabel("Street address*").click();
  await expect(page.locator("dialog[open]").getByRole("button", { name: "테스트 주소 고르기" })).toBeVisible();
  expect([...seen]).toEqual(["t1.kakaocdn.net"]);
});
