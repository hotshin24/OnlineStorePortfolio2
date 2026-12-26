import { expect, test } from "@playwright/test";
import { ADMIN, CUSTOMER, adminSession, json } from "./lib";

for (const width of [1280, 390]) {
  test(`STB-76 기타 배송 장소는 요청 문구를 먼저 안내한다 (${width})`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await adminSession(page, ["ORD_ORDER:READ", "ORD_ORDER:WRITE"], []);
    await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "CUSTOMER_INQUIRY", desc: "" })));
    let writes = 0;
    await page.route("**/api/admin/orders/TESTORDER*", r => {
      if (r.request().method() !== "GET") { writes++; return json(r, {}); }
      return json(r, { order: { ORDER_ID: 1, ORDER_NO: "TESTORDER", ORDER_STATUS_CD: "PAID", ROW_VER: 1 },
        items: [], payments: [], refunds: [], shipmentRequests: [], shipments: [], waybills: [], itemStatusHists: [], processHists: [] });
    });
    await page.goto(`${ADMIN}/orders/TESTORDER`);
    await page.getByRole("button", { name: "배송지 변경", exact: true }).click();
    const dialog = page.getByRole("dialog", { name: "배송지 변경" });
    await dialog.getByRole("combobox", { name: "배송 장소" }).click();
    await page.getByRole("option", { name: "기타", exact: true }).click();
    await expect(dialog.getByRole("alert")).toContainText("배송 장소가 기타이면 배송 요청을 입력해 주세요.");
    await expect(dialog.getByRole("button", { name: "변경", exact: true })).toBeDisabled();
    await dialog.getByLabel("배송 요청 (기타면 필수)").fill("   ");
    await expect(dialog.getByRole("alert")).toBeVisible();
    await dialog.getByLabel("배송 요청 (기타면 필수)").fill("도착하면 안내 데스크에 맡겨 주세요.");
    await expect(dialog.getByRole("alert")).toHaveCount(0);
    expect(writes).toBe(0);
  });

  test(`STB-106 컬러 실측과 상품 실측 대체 (${width})`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await page.goto(`${CUSTOMER}/products/MOCK006?color=NV`);
    await page.getByRole("link", { name: "Size guide" }).click();
    const table = page.getByRole("table", { name: /Garment measurements/ });
    await expect(table.getByRole("row", { name: /^XL/ })).toContainText("66");
    await expect(table).toContainText("Navy");
    await page.getByRole("button", { name: "Cream", exact: true }).click();
    await expect(table.getByRole("row", { name: /^XL/ })).toContainText("68");
    await expect(table).not.toContainText("Navy");
    await page.getByRole("button", { name: "Navy", exact: true }).click();
    await expect(table.getByRole("row", { name: /^XL/ })).toContainText("66");
  });

  test(`STB-107 제조국 이름과 알 수 없는 코드 유지 (${width})`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await page.goto(`${CUSTOMER}/products/MOCK006`);
    await page.locator("summary").filter({ hasText: /^Details$/ }).click();
    await expect(page.locator("dt", { hasText: /^Made in$/ }).locator("+ dd")).toHaveText("포르투갈");
    await page.goto(`${CUSTOMER}/products/MOCK007`);
    await page.locator("summary").filter({ hasText: /^Details$/ }).click();
    await expect(page.locator("dt", { hasText: /^Made in$/ }).locator("+ dd")).toHaveText("ZZ");
  });
}
