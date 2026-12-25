import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";
import { saveReturn } from "../lib/returnDialog";

// 저장 전 환불 확인 (STB-42 A)과 못 받은 수량 환불 (대기-28 A, STB-102). 금액은 서버가 준 값만 보이고, 본 값을 그대로 보낸다

const row = { claimItemId: 1, claimNo: "C1", orderNo: "O1", orderItemId: 7, styleNm: "네이비 니트", colorNm: "Navy", sizeNm: "M", requestedAt: "2026-12-20T10:00:30", closedAt: null, applicantTypeCd: "ORDERER",
  faultPartyCd: "CUSTOMER", reasonCd: "SIMPLE_CHANGE_OF_MIND", requestedQty: 3, receivedQty: 0, statusCd: "WAITING", remainQty: 3, rowVersion: 4, deliveredAt: "2026-12-19T10:00:00", warehouseId: 1 };
const quote = (b: { qty: number; normalQty: number; defectiveQty: number }, refundAmt = 109000 * b.qty - 3000) => ({ ...b, remainAfterQty: 3 - b.qty, productRefundAmt: 109000 * b.qty, waivedDeliveryFeeDeductedAmt: 3000,
  deliveryFeeRefundedAmt: 0, refundAmt, paidAmt: 327000, alreadyRefundedAmt: 0, refundableLeftAmt: 327000 - refundAmt });

async function returns(page: Page) {
  await adminSession(page, ["DLV_SHIPMENT:READ", "DLV_SHIPMENT:WRITE"], []);
  await page.route("**/api/admin/returns?*", (r) => json(r, { page: 1, size: 50, totalCnt: 1, baseDt: "2026-12-25", lateDays: 7, summary: { waitingCnt: 1, lateCnt: 0, monthCompletedCnt: 0 }, items: [row] }));
  await page.route("**/api/admin/returns", (r) => json(r, { page: 1, size: 50, totalCnt: 1, baseDt: "2026-12-25", lateDays: 7, summary: { waitingCnt: 1, lateCnt: 0, monthCompletedCnt: 0 }, items: [row] }));
  const log = { previews: [] as Record<string, unknown>[], saves: [] as Record<string, unknown>[] };
  await page.goto(`${ADMIN}/returns`);
  return log;
}

test("반품 확인: 수량과 서버가 셈한 금액을 다시 보이고, 단추의 금액 그대로 저장한다", async ({ page }) => {
  const log = await returns(page);
  await page.route("**/withdrawal-returns/preview", (r) => { const b = r.request().postDataJSON(); log.previews.push(b); return json(r, quote(b)); });
  await page.route("**/withdrawal-returns", (r) => (log.saves.push(r.request().postDataJSON()), json(r, { orderItemStatusCd: "DELIVERED", returnedQty: 1, seq: 1, refundRequestId: 1, refundAmt: 106000, waivedDeliveryFeeDeductedAmt: 3000, deliveryFeeRefundedAmt: 0 })));
  await page.getByRole("button", { name: /^반품 확인/ }).click();
  const d = page.getByRole("dialog", { name: "고객 청약철회 반품 확인" });
  await d.getByRole("button", { name: "다음" }).click();
  await expect(d.getByText("3개 반품")).toBeVisible();
  expect(log.saves, "다음만 눌러서는 저장하지 않음").toHaveLength(0);
  await d.getByRole("button", { name: "고치기" }).click();
  await expect(d.getByLabel("반품 수량")).toBeFocused();
  await d.getByLabel("반품 수량").fill("1");
  await d.getByLabel("그중 정상 (나머지 불량)").fill("1");
  await d.getByRole("button", { name: "다음" }).click();
  await expect(d.getByText("남은 수량 3개 가운데 1개입니다. 2개는 고객에게 남습니다.")).toBeVisible();
  await expect(d).not.toContainText("처음 낸 배송비");
  expect(await d.evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0);
  expect(await saveReturn(d)).toBe("106,000원");
  await expect(page.getByRole("dialog", { name: "반품 확인 완료" })).toContainText("106,000원");
  expect(log.saves).toMatchObject([{ qty: 1, normalQty: 1, defectiveQty: 0, rowVersion: 4, expectedRefundAmt: 106000 }]);
});

test("반품 확인: 그 사이 금액이 바뀌면 새 금액을 다시 보이고 사람이 다시 눌러야 저장된다", async ({ page }) => {
  const log = await returns(page);
  let now = 324000;
  await page.route("**/withdrawal-returns/preview", (r) => json(r, quote(r.request().postDataJSON(), now)));
  await page.route("**/withdrawal-returns", (r) => {
    const b = r.request().postDataJSON();
    log.saves.push(b);
    if (b.expectedRefundAmt !== 218000) { now = 218000; return json(r, { code: "REFUND_AMOUNT_CHANGED", refundAmt: 218000 }, 409); }
    return json(r, { orderItemStatusCd: "RETURNED", returnedQty: 3, seq: 1, refundRequestId: 1, refundAmt: 218000, waivedDeliveryFeeDeductedAmt: 0, deliveryFeeRefundedAmt: 0 });
  });
  await page.getByRole("button", { name: /^반품 확인/ }).click();
  const d = page.getByRole("dialog", { name: "고객 청약철회 반품 확인" });
  await d.getByRole("button", { name: "다음" }).click();
  expect(await saveReturn(d)).toBe("324,000원");
  await expect(d.getByRole("alert")).toContainText("환불 금액이 바뀌었습니다");
  await expect(d.getByRole("button", { name: "218,000원 환불하고 저장" })).toBeEnabled();
  expect(log.saves).toHaveLength(1);
  await saveReturn(d);
  await expect(page.getByRole("dialog", { name: "반품 확인 완료" })).toBeVisible();
  expect(log.saves.map((b) => b.expectedRefundAmt)).toEqual([324000, 218000]);
});

const line = { SHIPMENT_WAYBILL_ID: 5, SHIPMENT_REQUEST_ITEM_ID: 9, PACKED_QTY: 3, CONFIRMED_SHORTAGE_QTY: 3, SHORTAGE_CAUSE_CD: "WAREHOUSE_OMISSION", SHORTAGE_RESHIPMENT_REQUEST_QTY: 0, NET_DELIVERED_QTY: 0, ROW_VER: 2 };
async function shipment(page: Page, l: Record<string, unknown> = line) {
  await adminSession(page, ["DLV_SHIPMENT:READ", "DLV_SHIPMENT:WRITE"], []);
  await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "ORDER_DELIVERY", desc: "" })));
  await page.route("**/api/admin/shipments/1", (r) => json(r, {
    request: { SHIPMENT_REQUEST_ID: 1, SHIPMENT_REQUEST_STATUS_CD: "SHIPPED", SHIPMENT_REQUEST_REASON_CD: "ORDER", WAREHOUSE_ID: 1, ORDER_ID: 1, ORDER_NO: "O1" },
    items: [{ SHIPMENT_REQUEST_ITEM_ID: 9, STYLE_NM: "니트", COLOR_DISPLAY_NM: "Navy", SIZE_CD: "M", REQUEST_QTY: 3, SHIPPED_QTY: 3 }],
    shipments: [{ SHIPMENT_ID: 3, SHIPMENT_NO: "S1", SHIPMENT_STATUS_CD: "DELIVERED", SHIPPED_AT: "2026-12-20T10:00:00" }],
    waybills: [{ SHIPMENT_WAYBILL_ID: 5, SHIPMENT_ID: 3, SHIPMENT_WAYBILL_STATUS_CD: "DELIVERED", TRACKING_NO: "600012345678", DELIVERED_AT: "2026-12-21T10:00:00" }],
    waybillItems: [l], statusHists: [] }));
  await page.goto(`${ADMIN}/shipments/1`);
}

test("못 받은 수량 환불: 재고가 있는 수량은 빼고, 수량을 바꾸면 서버가 다시 셈한 금액으로 한 번만 보낸다", async ({ page }) => {
  const sent: unknown[] = [];
  await page.route("**/missing-refunds/quote?*", (r) => { const q = Number(new URL(r.request().url()).searchParams.get("qty") ?? 2); return json(r, { qty: q, maxQty: 2, reshippableQty: 1, refundAmt: q * 99000, deliveryFeeAmt: 0, rowVer: 8 }); });
  await page.route("**/missing-refunds", (r) => (sent.push(r.request().postDataJSON()), json(r, { refundRequestId: 1, refundAmt: 99000, deliveryFeeAmt: 0 })));
  await shipment(page);
  await page.getByRole("button", { name: "못 받은 수량 환불" }).click();
  const d = page.getByRole("dialog", { name: "못 받은 수량 환불" });
  await expect(d.getByText("1개는 출고 센터에 재고가 있어 환불하지 않습니다. 재발송하세요.")).toBeVisible();
  await expect(d.getByRole("button", { name: "198,000원 환불" })).toBeEnabled();
  await d.getByLabel(/^환불 수량/).fill("3");
  await expect(d.getByRole("button", { name: /환불$/ })).toBeDisabled();
  await d.getByLabel(/^환불 수량/).fill("1");
  await d.getByRole("button", { name: "99,000원 환불" }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  await expect(d.getByText("1개, 99,000원 환불을 요청했습니다.")).toBeVisible();
  expect(sent).toEqual([{ shipmentRequestItemId: 9, qty: 1, rowVer: 8, expectedRefundAmt: 99000 }]);
});

test("못 받은 수량 환불: 모두 재고가 있으면 환불하지 못하고, 이미 환불한 수량은 단추와 재발송에서 빠진다", async ({ page }) => {
  await page.route("**/missing-refunds/quote?*", (r) => json(r, { qty: 0, maxQty: 0, reshippableQty: 3, refundAmt: 0, deliveryFeeAmt: 0, rowVer: 8 }));
  await shipment(page);
  await page.getByRole("button", { name: "못 받은 수량 환불" }).click();
  const d = page.getByRole("dialog", { name: "못 받은 수량 환불" });
  await expect(d.getByText("모두 출고 센터에 재고가 있습니다. 재발송하세요.")).toBeVisible();
  await expect(d.getByRole("button", { name: "환불", exact: true })).toBeDisabled();
  await shipment(page, { ...line, SHORTAGE_RESHIPMENT_REQUEST_QTY: 1, CANCELED_INSTEAD_OF_RESHIPMENT_QTY: 2 });
  await expect(page.getByText("(환불 2)")).toBeVisible();
  await expect(page.getByRole("button", { name: "못 받은 수량 환불" })).toHaveCount(0);
  await page.getByRole("button", { name: "출고 누락 재발송" }).click();
  await expect(page.getByText("재발송할 수 있는 미수령 수량이 없습니다.")).toBeVisible();
});
