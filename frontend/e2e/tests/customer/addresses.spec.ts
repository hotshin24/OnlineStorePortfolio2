import { test, expect } from "../../lib/fixtures";
import { buyableSku, newMember } from "../../lib/member";

import { seedBag } from "../../lib/ui";

// 고객 17 Address Book (회원 배송지 1차 C-311 A, 구현 IM-955 A). 우편번호 찾기는 가짜(lib/fixtures fakePostcode)

async function addAddress(page: import("@playwright/test").Page, alias: string, detail: string) {
  await page.getByRole("button", { name: "Add new address" }).click();
  const d = page.getByRole("dialog", { name: "Add new address" });
  await d.getByLabel("Phone number*").fill("010-1234-5678");
  await d.getByRole("button", { name: "Find address" }).click();
  await page.getByRole("button", { name: "테스트 주소 고르기" }).click();
  await d.getByLabel("Apt, suite or floor*").fill(detail);
  await d.getByLabel("Address nickname (optional)").fill(alias);
  await d.getByRole("button", { name: "Save address" }).click();
  await expect(page.getByText("Address saved.")).toBeVisible();
}

test("주소록: 추가(첫 주소는 기본) → 기본 바꾸기 → 수정 창 원문 → 기본 삭제 뒤 남은 주소가 기본", async ({ page }) => {
  await newMember(page.request);
  await page.goto("/account/addresses");
  await expect(page.getByRole("heading", { name: "Address Book" })).toBeVisible();
  await expect(page.getByText("0 of 20 addresses")).toBeVisible();
  await addAddress(page, "Home", "801호");
  await expect(page.getByRole("radio", { name: "Home" })).toBeChecked();
  await addAddress(page, "Office", "12층");
  await expect(page.getByText("2 of 20 addresses")).toBeVisible();

  await page.getByRole("radio", { name: "Office" }).click();
  await expect(page.getByText("Office is now your default address.")).toBeVisible();
  await expect(page.getByRole("radio", { name: "Office" })).toBeChecked();

  await page.getByRole("button", { name: "Edit Home" }).click();
  const e = page.getByRole("dialog", { name: "Edit address" });
  await expect(e.getByLabel("Apt, suite or floor*")).toHaveValue("801호");
  await expect(e.getByLabel("Phone number*")).toHaveValue("01012345678");
  await e.getByLabel("Close").click();

  await page.getByRole("button", { name: "Delete Office" }).click();
  await page.getByRole("dialog", { name: "Delete address" }).getByRole("button", { name: "Delete" }).click();
  await expect(page.getByText("Address deleted.")).toBeVisible();
  await expect(page.getByRole("radio", { name: "Home" })).toBeChecked();
  await expect(page.getByText("1 of 20 addresses")).toBeVisible();
  // 근거: content.py C-311 A — 기본 배송지 변경·삭제는 다시 읽은 주소록과 주문서 선택에 반영된다.
  await page.reload();
  await expect(page.getByRole("radio", { name: "Home" })).toBeChecked();
  await expect(page.getByRole("radio", { name: "Office" })).toHaveCount(0);
  const sku = await buyableSku(page.request);
  await seedBag(page, [{ skuId: sku.skuId, qty: 1 }]);
  await page.goto("/checkout");
  const saved = page.getByRole("combobox", { name: "Saved addresses" });
  await expect(saved).toContainText("Home (Default)");
  await expect(page.getByLabel("Apt, suite or floor*")).toHaveValue("801호");
  await saved.click();
  await expect(page.getByRole("option", { name: /^Office/ })).toHaveCount(0);
});
