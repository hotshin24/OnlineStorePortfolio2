import { expect, test, type Locator, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";
import { saveReturn } from "../lib/returnDialog";

// 저장 전 환불 확인 (STB-42 A)과 못 받은 수량 환불 (대기-28 A, STB-102), 승인 조건 ①~⑧ (12-25). 금액은 서버가 준 값만 보이고, 본 값을 그대로 보낸다

const row = { claimItemId: 1, claimNo: "C1", orderNo: "O1", orderItemId: 7, styleNm: "네이비 니트", colorNm: "Navy", sizeNm: "M", requestedAt: "2026-12-20T10:00:30", closedAt: null, applicantTypeCd: "ORDERER",
  faultPartyCd: "CUSTOMER", reasonCd: "SIMPLE_CHANGE_OF_MIND", requestedQty: 2, receivedQty: 0, statusCd: "WAITING", remainQty: 3, rowVersion: 4, deliveredAt: "2026-12-19T10:00:00", warehouseId: 1 };
type Body = { qty: number; normalQty: number; defectiveQty: number; rowVersion?: number; expectedRefundAmt?: number };
const quote = (b: Body, refundAmt = 109000 * b.qty - 3000) => ({ itemNm: "네이비 니트", colorNm: "Navy", sizeNm: "M", orderQty: 4, canceledQty: 1, previousReturnedQty: 0, qty: b.qty, normalQty: b.normalQty, defectiveQty: b.defectiveQty,
  remainAfterQty: 3 - b.qty, productRefundAmt: 109000 * b.qty, waivedDeliveryFeeDeductedAmt: 3000, deliveryFeeRefundedAmt: 0, refundAmt, paidAmt: 327000, alreadyRefundedAmt: 0, refundableLeftAmt: 327000 - refundAmt });
const saved = { orderItemStatusCd: "DELIVERED", returnedQty: 1, seq: 1, refundRequestId: 31, refundAmt: 106000, waivedDeliveryFeeDeductedAmt: 3000, deliveryFeeRefundedAmt: 0 };
const conflict = { code: "ROW_VERSION_CONFLICT", detail: "다른 처리가 먼저 저장됐습니다." };

/** 환불 상태를 읽을 때마다 다음 값 (마지막 값은 계속) */
async function status(page: Page, ...cds: string[]) {
  await page.route("**/api/admin/shipments/refund-status/*", (r) => json(r, { refundRequestId: 1, holdReasonCd: null, stateCd: cds.length > 1 ? cds.shift() : cds[0], refundAmt: 1 }));
}
async function openReturn(page: Page): Promise<Locator> {
  await adminSession(page, ["DLV_SHIPMENT:READ", "DLV_SHIPMENT:WRITE"], []);
  await page.route(/\/api\/admin\/returns(\?|$)/, (r) => json(r, { page: 1, size: 50, totalCnt: 1, baseDt: "2026-12-25", lateDays: 7, summary: { waitingCnt: 1, lateCnt: 0, monthCompletedCnt: 0 }, items: [row] }));
  await page.goto(`${ADMIN}/returns`);
  await page.getByRole("button", { name: /^반품 확인/ }).click();
  return page.getByRole("dialog", { name: "고객 청약철회 반품 확인" });
}
async function count(d: Locator, qty: string, normal = qty) {
  await d.getByLabel(/^반품 수량/).fill(qty);
  await d.getByLabel(/^그중 정상/).fill(normal);
  await d.getByRole("button", { name: "다음" }).click();
}

test("반품 확인: 수량을 미리 채우지 않고, 넣은 수량과 서버의 금액을 다시 보인 뒤 단추의 금액 그대로 한 번만 저장한다", async ({ page }) => {
  const saves: Body[] = [];
  await page.route("**/withdrawal-returns/preview", (r) => json(r, quote(r.request().postDataJSON())));
  await page.route("**/withdrawal-returns", (r) => (saves.push(r.request().postDataJSON()), json(r, saved)));
  await status(page, "PROCESSING", "UNKNOWN", "SUCCEEDED");
  const d = await openReturn(page);
  await expect(d.getByLabel(/^반품 수량/)).toHaveValue("");
  await expect(d.getByRole("button", { name: "다음" })).toBeDisabled();
  await expect(d).toContainText("고객이 신청한 수량은 2개입니다");
  await count(d, "3");
  for (const [t, v] of [["상품", "네이비 니트"], ["컬러 / 사이즈", "Navy / M"], ["주문 수량", "4개 (취소 1개)"], ["기존 반품", "0개"], ["이번 반품", "3개 (정상 3 · 불량 0)"], ["남은 수량", "0개"]])
    await expect(d.locator("dt", { hasText: new RegExp(`^${t}$`) }).locator("xpath=following-sibling::dd[1]")).toHaveText(v);
  expect(saves, "다음만 눌러서는 저장하지 않음").toHaveLength(0);
  await d.getByRole("button", { name: "고치기" }).click();
  await expect(d.getByLabel(/^반품 수량/)).toBeFocused();
  await count(d, "1");
  await expect(d).not.toContainText("처음 낸 배송비");
  expect(await d.evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0);
  await d.getByRole("button", { name: "106,000원 환불하고 저장" }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  const done = page.getByRole("dialog", { name: "반품 확인 저장됨" });
  await expect(done).toContainText("환불 106,000원 · 처리 중");
  await expect(done, "끝난 것을 확인하기 전에는 끝났다고 하지 않음").not.toContainText("끝났습니다");
  await expect(done.getByRole("alert")).toContainText("결과 미확인");
  await expect(done).toContainText("환불이 끝났습니다", { timeout: 10_000 });
  expect(saves).toMatchObject([{ qty: 1, normalQty: 1, defectiveQty: 0, rowVersion: 4, expectedRefundAmt: 106000 }]);
});

test("반품 확인: 그 사이 금액이 바뀌면 앞의 확인을 버리고 처음부터 다시 확인한다", async ({ page }) => {
  const saves: Body[] = [];
  let now = 324000;
  await page.route("**/withdrawal-returns/preview", (r) => json(r, quote(r.request().postDataJSON(), now)));
  await page.route("**/withdrawal-returns", (r) => {
    const b = r.request().postDataJSON();
    saves.push(b);
    if (b.expectedRefundAmt !== 218000) { now = 218000; return json(r, { code: "REFUND_AMOUNT_CHANGED", refundAmt: 218000 }, 409); }
    return json(r, saved);
  });
  await status(page, "REQUESTED");
  const d = await openReturn(page);
  await count(d, "3");
  expect(await saveReturn(d)).toBe("324,000원");
  await expect(d.getByRole("alert")).toContainText("처음부터 다시 확인하세요");
  await expect(d.getByRole("button", { name: /환불하고 저장/ })).toHaveCount(0);
  expect(saves).toHaveLength(1);
  await d.getByRole("button", { name: "다음" }).click();
  expect(await saveReturn(d)).toBe("218,000원");
  await expect(page.getByRole("dialog", { name: "반품 확인 저장됨" })).toContainText("요청");
  expect(saves.map((b) => b.expectedRefundAmt)).toEqual([324000, 218000]);
});

for (const kept of [true, false])
  test(`반품 확인: 응답을 못 받으면 다시 보내지 않고 저장됐는지부터 확인한다 (${kept ? "저장됨" : "저장 안 됨"})`, async ({ page }) => {
    let sent = 0;
    await page.route("**/withdrawal-returns/preview", (r) => (sent && kept ? json(r, conflict, 409) : json(r, quote(r.request().postDataJSON()))));
    await page.route("**/withdrawal-returns", (r) => (sent++, r.abort()));
    const d = await openReturn(page);
    await count(d, "1");
    await saveReturn(d);
    await expect(d.getByRole("alert")).toContainText("결과를 확인하지 못했습니다");
    await expect(d.getByRole("button", { name: /환불하고 저장/ })).toBeDisabled();
    await d.getByRole("button", { name: "저장됐는지 확인" }).click();
    await expect(d.getByRole("alert")).toContainText(kept ? "저장됐을 수 있습니다" : "저장되지 않았습니다");
    if (kept) await expect(d.getByRole("button", { name: "다음" })).toBeDisabled();
    else await expect(d.getByRole("button", { name: "다음" })).toBeEnabled();
    expect(sent).toBe(1);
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
/** 확정 미수령 3개: 바로 환불할 수 있는 것 1개, 재고가 있는 것 2개 */
async function quotes(page: Page) {
  await page.route("**/missing-refunds/quote?*", (r) => {
    const q = Number(new URL(r.request().url()).searchParams.get("qty") ?? 0);
    return json(r, { itemNm: "니트", colorNm: "Navy", sizeNm: "M", qty: q, maxQty: 1, customerMaxQty: 3, reshippableQty: 2, refundAmt: q * 99000, deliveryFeeAmt: 0, rowVer: 8 });
  });
}
async function openMissing(page: Page): Promise<Locator> {
  await page.getByRole("button", { name: "못 받은 수량 환불" }).click();
  return page.getByRole("dialog", { name: "못 받은 수량 환불" });
}

test("못 받은 수량 환불: 재고가 있으면 재발송을 권하고, 고객이 요청했을 때만 그 까닭과 근거를 적고 환불한다", async ({ page }) => {
  const sent: unknown[] = [];
  await quotes(page);
  await page.route("**/missing-refunds", (r) => (r.request().method() === "GET" ? json(r, []) : sent.push(r.request().postDataJSON()) && json(r, { refundRequestId: 32, refundAmt: 198000, deliveryFeeAmt: 0 })));
  await status(page, "FAILED");
  await shipment(page);
  const d = await openMissing(page);
  await expect(d).toContainText("2개는 출고 센터에 재고가 있습니다. 먼저 재발송을 권합니다.");
  const qty = d.getByLabel("환불 수량");
  const next = d.getByRole("button", { name: "다음" });
  await expect(qty).toHaveValue("");
  await d.getByLabel(/^근거/).fill("문의 1024");
  await expect(next).toBeDisabled();
  await qty.fill("4");
  await expect(d.getByRole("alert")).toContainText("3개까지 환불할 수 있습니다");
  await qty.fill("2");
  await expect(next, "재고가 있는 수량은 고객의 요청 없이 환불하지 않음").toBeDisabled();
  await d.getByLabel("고객이 재발송 대신 환불을 요청했습니다").check();
  await d.getByLabel("요청을 받은 일시").fill("2026-12-22T09:30");
  await expect(next).toBeDisabled();
  await d.getByLabel("고객이 환불을 원하는 까닭").fill("여행 전에 필요했음");
  await next.click();
  await expect(d).toContainText("여행 전에 필요했음");
  expect(await d.evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0);
  expect(sent).toHaveLength(0);
  await d.getByRole("button", { name: "198,000원 환불" }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  await expect(d).toContainText("2개의 환불을 접수했습니다");
  await expect(d.getByRole("alert")).toContainText("실패");
  expect(sent).toEqual([{ shipmentRequestItemId: 9, qty: 2, rowVer: 8, expectedRefundAmt: 198000, evidenceDesc: "문의 1024", customerRequest: { receiptChannelCd: "PHONE", receivedAt: "2026-12-22T09:30:00", reasonDesc: "여행 전에 필요했음" } }]);
});

// 답을 놓친 뒤: 저장됐으면 주문 상품의 상태가 바뀌어 견적은 409로 거절되는 일이 많다 (5번이 찾음)
for (const [name, listed, after, text] of [
  ["환불 목록에 새로 있음", true, 409, "환불은 이미 저장돼 있습니다"],
  ["목록에 없고 견적이 거절됨", false, 409, "저장됐을 수 있습니다"],
  ["목록에 없고 줄이 그대로", false, 200, "저장되지 않았습니다"],
] as const)
  test(`못 받은 수량 환불: 답을 놓치면 다시 보내지 않고 저장됐는지부터 확인한다 (${name})`, async ({ page }) => {
    let sent = 0;
    await quotes(page);
    if (after === 409)
      await page.route("**/missing-refunds/quote?*", (r) => (sent ? json(r, { code: "MISSING_REFUND_NOT_ALLOWED", detail: "환불할 수량이 없습니다." }, 409) : r.fallback()));
    const old = { refundRequestId: 30, refundRequestKeyVal: "MISSING_REFUND:5:9:1", refundAmt: 1, stateCd: "SUCCEEDED", holdReasonCd: null };
    await page.route("**/missing-refunds", (r) => (r.request().method() === "GET"
      ? json(r, sent && listed ? [old, { ...old, refundRequestId: 32, refundRequestKeyVal: "MISSING_REFUND:5:9:2", refundAmt: 99000, stateCd: "REQUESTED" }] : [old])
      : (sent++, json(r, { detail: "x" }, 502))));
    await status(page, "PROCESSING");
    await shipment(page);
    const d = await openMissing(page);
    await d.getByLabel("환불 수량").fill("1");
    await d.getByLabel(/^근거/).fill("문의 1024");
    await d.getByRole("button", { name: "다음" }).click();
    await d.getByRole("button", { name: "99,000원 환불" }).click();
    await expect(d.getByRole("button", { name: "99,000원 환불" })).toBeDisabled();
    await d.getByRole("button", { name: "저장됐는지 확인" }).click();
    await expect(d).toContainText(text);
    if (listed) await expect(d).toContainText("환불 99,000원 · 처리 중");
    else if (after === 409) await expect(d.getByRole("button", { name: "다음" })).toBeDisabled();
    else await expect(d.getByRole("button", { name: "다음" })).toBeEnabled();
    expect(sent).toBe(1);
  });

test("못 받은 수량 환불: 이미 환불한 수량은 표에 보이고, 환불 단추와 재발송 수량에서 빠진다", async ({ page }) => {
  await shipment(page, { ...line, SHORTAGE_RESHIPMENT_REQUEST_QTY: 1, CANCELED_INSTEAD_OF_RESHIPMENT_QTY: 2 });
  await expect(page.getByText("(환불 2)")).toBeVisible();
  await expect(page.getByRole("button", { name: "못 받은 수량 환불" })).toHaveCount(0);
  await page.getByRole("button", { name: "출고 누락 재발송" }).click();
  await expect(page.getByText("재발송할 수 있는 미수령 수량이 없습니다.")).toBeVisible();
});

// 사용자께 보일 화면 사진 (가짜 응답). SHOTS=폴더일 때만
if (process.env.SHOTS)
  test("화면 사진", async ({ page }, info) => {
    const shot = (n: string) => page.screenshot({ path: `${process.env.SHOTS}/${n}_${info.project.name}.png` });
    await page.route("**/withdrawal-returns/preview", (r) => json(r, quote(r.request().postDataJSON())));
    await page.route("**/withdrawal-returns", (r) => json(r, saved));
    await status(page, "REQUESTED");
    const d = await openReturn(page);
    await shot("환불화면_1_반품확인_수량");
    await count(d, "1");
    await expect(d.getByText("환불 예정액")).toBeVisible();
    await shot("환불화면_2_반품확인_다시확인");
    await saveReturn(d);
    await expect(page.getByRole("dialog", { name: "반품 확인 저장됨" })).toBeVisible();
    await shot("환불화면_3_반품확인_저장됨");
    await quotes(page);
    await page.route("**/missing-refunds", (r) => json(r, []));
    await shipment(page);
    const m = await openMissing(page);
    await m.getByLabel("환불 수량").fill("2");
    await m.getByLabel("고객이 재발송 대신 환불을 요청했습니다").check();
    await m.getByLabel("요청을 받은 일시").fill("2026-12-22T09:30");
    await m.getByLabel("고객이 환불을 원하는 까닭").fill("여행 전에 필요했음");
    await m.getByLabel(/^근거/).fill("문의 1024");
    await shot("환불화면_4_못받은수량_입력");
    await m.getByRole("button", { name: "다음" }).click();
    await expect(m.getByText("환불 예정액")).toBeVisible();
    await shot("환불화면_5_못받은수량_다시확인");
  });
