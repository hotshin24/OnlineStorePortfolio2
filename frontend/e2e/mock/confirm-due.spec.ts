import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 자동 구매 확정 날짜 (OC-396 A): 상품마다 저장된 날짜를 그대로 보인다. 날짜가 없거나 반품이 처리 중이면 적지 않는다
const TEXT = "This purchase will be confirmed automatically on";
const item = (no: string, over: object) => ({ orderItemNo: no, orderItemStatusCd: "DELIVERED", styleNo: "MOCK001", styleNm: `Mock Coat ${no}`, colorDisplayNm: "Black", sizeNm: "M", orderQty: 1, canceledQty: 0, itemPaymentAmt: 1000, deliveredAt: "2098-12-24T10:00:00", autoPurchaseConfirmDueDt: "2099-01-01", ...over });
async function open(page: Page, items: object[], claims: object[] = []) {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { memberNo: "M1", name: "Test", nickname: "Test", email: "u@monowave.test", memberStatusCd: "ACTIVE", loginMethods: [] }));
  await page.route("**/api/members/orders/O1", (r) => json(r, { orderNo: "O1", orderedAt: "2098-12-20T10:00:00", orderStatusCd: "PAID", paymentAmt: 1000, items, refunds: [], waybills: [] }));
  await page.route("**/api/members/orders/O1/returns", (r) => json(r, { returnBy: null, candidates: [], claims }));
  await page.goto(`${CUSTOMER}/account/orders/O1`);
  await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
}
const line = (page: Page, no: string) => page.getByRole("listitem").filter({ hasText: `Mock Coat ${no}` }).first();

test("배송 완료된 상품마다 저장된 날짜를 보이고, 날짜가 없거나 이미 확정된 상품에는 적지 않는다", async ({ page }) => {
  await open(page, [item("A", {}), item("B", { autoPurchaseConfirmDueDt: "2099-01-05" }), item("C", { autoPurchaseConfirmDueDt: null }), item("D", { orderItemStatusCd: "PURCHASE_CONFIRMED", purchaseConfirmedAt: "2098-12-25T10:00:00" }), item("E", { autoPurchaseConfirmDueDt: "2026-01-01" })]);
  await expect(line(page, "A")).toContainText(`${TEXT} 2099/01/01.`);
  await expect(line(page, "B")).toContainText(`${TEXT} 2099/01/05.`);
  for (const no of ["C", "D", "E"]) await expect(line(page, no)).not.toContainText(TEXT);
});

test("반품이 처리 중인 상품에는 날짜를 적지 않고, 취소한 반품은 상관없다", async ({ page }) => {
  const claim = (no: string, over: object) => ({ claimNo: `C${no}`, claimStatusCd: "APPROVED", applicantTypeCd: "ORDERER", faultPartyCd: "CUSTOMER", requestedAt: "2098-12-25T10:00:00", completedAt: null, withdrawnAt: null, withdrawable: true, items: [{ orderItemNo: no, styleNm: "x", colorNm: "x", sizeNm: "M", requestedQty: 1, approvedQty: 1, reasonCd: "DEFECTIVE" }], ...over });
  await open(page, [item("A", {}), item("B", {})], [claim("A", {}), claim("B", { claimStatusCd: "WITHDRAWN", withdrawnAt: "2098-12-26T10:00:00" })]);
  await expect(line(page, "B")).toContainText(TEXT);
  await expect(line(page, "A")).not.toContainText(TEXT);
});

test("보류로 미뤄진 날짜도 서버가 준 그대로 보인다. 화면이 배송 완료 날짜로 다시 셈하지 않는다 (OC-399 A)", async ({ page }) => {
  await open(page, [item("A", { deliveredAt: "2098-12-24T10:00:00", autoPurchaseConfirmDueDt: "2099-01-20" })]);
  await expect(line(page, "A")).toContainText(`${TEXT} 2099/01/20.`);
  await expect(page.getByText(TEXT)).toHaveCount(1);
});
