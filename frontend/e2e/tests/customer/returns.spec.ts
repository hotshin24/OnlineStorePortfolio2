import { test, expect } from "../../lib/fixtures";
import { Admin, orderSkuCandidates } from "../../lib/admin";
import { newMember, placeOrder } from "../../lib/member";

// 고객 18 반품 신청 (클레임 CL-107~CL-116): 신청 → 취소 → 다시 신청 → 관리자 도착 확인 → 완료

test("반품 신청: 고르지 않으면 안내, 신청 → 취소 → 다시 신청, 도착하면 완료", async ({ page }) => {
  test.setTimeout(300_000);
  const admin = await Admin.open();
  const m = await newMember(page.request);
  let no = "";
  for (const sku of (await orderSkuCandidates(admin)).slice(0, 5)) {
    try {
      no = await placeOrder(page.request, m, sku);
      break;
    } catch { /* 품절이면 다음 SKU */ }
  }
  expect(no).not.toBe("");
  await admin.ship(no);
  await page.goto(`/account/orders/${no}`);
  await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
  await expect(page.getByRole("link", { name: "Request a return" })).toHaveCount(0); // 배송 완료 전
  await expect(page.getByRole("link", { name: "Returns & exchanges" })).toHaveCount(0); // 반품 단추는 하나
  await admin.deliver(no);

  const returns = page.getByRole("region", { name: "Returns" });
  const request = async () => {
    await page.goto(`/account/orders/${no}`);
    await page.getByRole("link", { name: "Request a return" }).click();
    await expect(page).toHaveURL(new RegExp(`/account/orders/${no}/return$`));
    const submit = page.getByRole("button", { name: "Request return" });
    await submit.click();
    await expect(page.getByText("Choose at least one item to return.")).toBeVisible();
    await page.getByRole("checkbox").first().check();
    await submit.click();
    await expect(page.getByText("Choose a reason for each item.")).toBeVisible();
    await page.getByRole("combobox", { name: /Reason/ }).click();
    await page.getByRole("option", { name: "Wrong size ordered - too small" }).click();
    await submit.click();
    await expect(page).toHaveURL(new RegExp(`/account/orders/${no}$`));
  };
  await request();
  await expect(returns).toContainText("In progress");
  await expect(page.getByRole("link", { name: "Request a return" })).toHaveCount(0); // 남은 수량 없음
  await returns.getByRole("button", { name: "Cancel return request" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Cancel request" }).click();
  await expect(returns).toContainText("Cancelled");
  await request();

  // 관리자가 상품을 받음
  const reason = { "X-Access-Reason": "ORDER_DELIVERY" };
  const d = await admin.call<{ items: { ORDER_ITEM_ID: number; ORDER_ITEM_ROW_VERSION_NO: number; RETURN_REQUESTED_AT: string | null }[] }>(
    "GET", `/api/admin/shipments/${await admin.requestIdOf(no)}`, undefined, reason);
  expect(d.items[0].RETURN_REQUESTED_AT).toBeTruthy(); // 출고 상세에도 신청 일시가 보임
  const today = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 10);
  const url = `/api/admin/order-items/${d.items[0].ORDER_ITEM_ID}/withdrawal-returns`;
  const body = {
    qty: 1, normalQty: 1, defectiveQty: 0, receiptChannelCd: "EMAIL", receivedAt: d.items[0].RETURN_REQUESTED_AT, arrivedDt: today,
    memo: "화면 테스트", rowVersion: d.items[0].ORDER_ITEM_ROW_VERSION_NO, confirmedReasonCd: "SIZE_TOO_SMALL",
  };
  const { refundAmt } = await admin.call<{ refundAmt: number }>("POST", `${url}/preview`, body); // 환불 예정액을 확인하고 저장
  await admin.call("POST", url, { ...body, expectedRefundAmt: refundAmt });
  await page.goto(`/account/orders/${no}`);
  await expect(returns).toContainText("Completed");
  await expect(returns).toContainText("Received 1/1");
  await admin.close();
});
