import { expect, test, type Locator, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";
import { keepReason, saveReturn } from "../lib/returnDialog";

// 저장 전 환불 확인 (STB-42 A)과 못 받은 수량 환불 (대기-28 A, STB-102), 승인 조건 ①~⑧ (12-25). 금액은 서버가 준 값만 보이고, 본 값을 그대로 보낸다

const row = { claimItemId: 1, claimNo: "C1", orderNo: "O1", orderItemId: 7, styleNm: "네이비 니트", colorNm: "Navy", sizeNm: "M", requestedAt: "2026-12-20T10:00:30", closedAt: null, applicantTypeCd: "ORDERER",
  faultPartyCd: "CUSTOMER", reasonCd: "SIMPLE_CHANGE_OF_MIND", requestedQty: 2, receivedQty: 0, statusCd: "WAITING", remainQty: 3, rowVersion: 4, deliveredAt: "2026-12-19T10:00:00", warehouseId: 1 };
type Body = { qty: number; normalQty: number; defectiveQty: number; rowVersion?: number; expectedRefundAmt?: number };
const quote = (b: Body, refundAmt = 109000 * b.qty - 3000) => ({ itemNm: "네이비 니트", colorNm: "Navy", sizeNm: "M", orderQty: 4, canceledQty: 1, previousReturnedQty: 0, qty: b.qty, normalQty: b.normalQty, defectiveQty: b.defectiveQty,
  remainAfterQty: 3 - b.qty, productRefundAmt: 109000 * b.qty, waivedDeliveryFeeDeductedAmt: 3000, deliveryFeeRefundedAmt: 0, refundAmt, paidAmt: 327000, alreadyRefundedAmt: 0, refundableLeftAmt: 327000 - refundAmt, requestKey: "WITHDRAW:7:1" });
const saved = { orderItemStatusCd: "DELIVERED", returnedQty: 1, seq: 1, refundRequestId: 31, refundAmt: 106000, waivedDeliveryFeeDeductedAmt: 3000, deliveryFeeRefundedAmt: 0 };

// 나중에 정한 응답이 앞의 것을 이긴다. "가짜 응답 없음"이 시험마다 정한 응답을 덮지 않게 맨 먼저 부른다
test.beforeEach(({ page }) => adminSession(page, ["DLV_SHIPMENT:READ", "DLV_SHIPMENT:WRITE"], []));

/** 환불 상태를 읽을 때마다 다음 값 (마지막 값은 계속) */
async function status(page: Page, ...cds: string[]) {
  await page.route("**/api/admin/shipments/refund-status/*", (r) => json(r, { refundRequestId: 1, holdReasonCd: null, stateCd: cds.length > 1 ? cds.shift() : cds[0], refundAmt: 1 }));
}
async function openReturn(page: Page, more: object = {}): Promise<Locator> {
  await page.route(/\/api\/admin\/returns(\?|$)/, (r) => json(r, { page: 1, size: 50, totalCnt: 1, baseDt: "2026-12-25", lateDays: 7, summary: { waitingCnt: 1, lateCnt: 0, monthCompletedCnt: 0 }, items: [{ ...row, ...more }] }));
  await page.goto(`${ADMIN}/returns`);
  await page.getByRole("button", { name: /^반품 확인/ }).click();
  return page.getByRole("dialog", { name: "고객 청약철회 반품 확인" });
}
async function count(d: Locator, qty: string, normal = qty) {
  await d.getByLabel(/^반품 수량/).fill(qty);
  await d.getByLabel(/^그중 정상/).fill(normal);
  await keepReason(d);
  await d.getByRole("button", { name: "다음" }).click();
}

test("반품 확인: 돌려줄 금액이 0원인 저장도 답을 놓친 뒤 저장된 것으로 보이고, 금액이 다르다고 하지 않는다 (5번이 찾음)", async ({ page }) => {
  await page.route("**/withdrawal-returns/preview", (r) => json(r, quote(r.request().postDataJSON(), 0)));
  await page.route("**/withdrawal-returns", (r) => r.abort());
  await byKey(page, { saved: true, stateCd: "NO_REFUND", refundRequestId: null, refundAmt: null });
  const d = await openReturn(page);
  await count(d, "1");
  expect(await saveReturn(d)).toBe("0원");
  await d.getByRole("button", { name: "저장됐는지 확인" }).click();
  const done = page.getByRole("dialog", { name: "반품 확인 저장됨" });
  await expect(done).toContainText("환불 요청은 만들지 않았습니다");
  await expect(done.getByRole("alert")).toHaveCount(0);
});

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
  expect(saves).toMatchObject([{ qty: 1, normalQty: 1, defectiveQty: 0, rowVersion: 4, expectedRefundAmt: 106000, confirmedReasonCd: "SIMPLE_CHANGE_OF_MIND", reasonChangeDesc: null }]);
});

const pick = async (page: Page, d: Locator, name: RegExp) => { await d.getByRole("combobox", { name: "확정한 사유" }).click(); await page.getByRole("option", { name }).click(); };

test("검수한 사유: 처음에는 고르지 않은 채이고, 다른 사유로 확정하면 까닭과 증빙이 필요하며 달라지는 금액을 저장 전에 보인다 (IM-1425 A)", async ({ page }) => {
  const saves: Record<string, unknown>[] = [];
  await page.route("**/withdrawal-returns/preview", (r) => json(r, { ...quote(r.request().postDataJSON(), 109000), waivedDeliveryFeeDeductedAmt: 0, refundAmtByRequestedReason: 106000, returnShippingFeeDeductedAmt: 0 }));
  await page.route("**/withdrawal-returns", (r) => (saves.push(r.request().postDataJSON()), json(r, saved)));
  await status(page, "SUCCEEDED");
  const d = await openReturn(page, { pickup: "N", pickupConfirmableQty: 0, pickupOpenQty: 0 });
  const next = d.getByRole("button", { name: "다음" });
  await expect(d.getByRole("group", { name: /^어떻게 왔나요/ })).toHaveCount(0);
  await d.getByLabel(/^반품 수량/).fill("1");
  await d.getByLabel(/^그중 정상/).fill("0");
  await expect(d).toContainText("고객이 신청한 사유: 단순 변심 (고객 부담)");
  for (const r of await d.getByRole("radio").all()) await expect(r).not.toBeChecked();
  await expect(next).toBeDisabled();
  await d.getByRole("radio", { name: "다른 사유로 확정" }).check();
  await pick(page, d, /^오배송 \(판매자 부담\)/);
  await expect(next).toBeDisabled();
  await d.getByRole("textbox", { name: "바꾼 까닭 (필수)" }).fill("M을 주문했는데 S가 옴");
  await expect(next).toBeDisabled();
  await d.getByRole("textbox", { name: /^검수에서 확인한 증빙/ }).fill("라벨 S");
  await next.click();
  await expect(d).toContainText("신청한 사유 그대로면 106,000원, 확정한 사유로는 109,000원입니다.");
  await expect(d.locator("dt", { hasText: "검수해서 확정한 사유" }).locator("xpath=following-sibling::dd[1]")).toHaveText("오배송 (판매자 부담)");
  expect(await saveReturn(d)).toBe("109,000원");
  await expect.poll(() => saves).toMatchObject([{ confirmedReasonCd: "WRONG_DELIVERY", reasonChangeDesc: "M을 주문했는데 S가 옴", inspectionEvidenceDesc: "라벨 S", expectedRefundAmt: 109000 }]);
  expect(saves[0]).not.toHaveProperty("sentByCustomer");
});

test("택배로 회수한 상품: 어떻게 왔는지 골라야 하고, 세지 않은 수량은 확인하지 못하며, 배송비를 뺀 금액을 보인다", async ({ page }) => {
  const saves: Record<string, unknown>[] = [];
  await page.route("**/withdrawal-returns/preview", (r) => json(r, { ...quote(r.request().postDataJSON(), 106000), waivedDeliveryFeeDeductedAmt: 0, returnShippingFeeDeductedAmt: 3000, refundAmtByRequestedReason: 106000, pointRestoreAmt: 500 }));
  await page.route("**/withdrawal-returns", (r) => (saves.push(r.request().postDataJSON()), json(r, saved)));
  await status(page, "SUCCEEDED");
  const d = await openReturn(page, { pickup: "Y", pickupConfirmableQty: 1, pickupOpenQty: 2 });
  const next = d.getByRole("button", { name: "다음" });
  await d.getByLabel(/^반품 수량/).fill("2");
  await d.getByLabel(/^그중 정상/).fill("1");
  await keepReason(d);
  await expect(next).toBeDisabled();
  await d.getByRole("radio", { name: /^택배로 회수/ }).check();
  await expect(d).toContainText("창고에서 센 1개까지만 확인할 수 있습니다.");
  await expect(next).toBeDisabled();
  await d.getByLabel(/^반품 수량/).fill("1");
  await next.click();
  await expect(d.locator("dt", { hasText: /^반품 배송비$/ }).locator("xpath=following-sibling::dd[1]")).toHaveText("−3,000원");
  await expect(d).not.toContainText("신청한 사유 그대로면");
  await expect(d).toContainText("돌려주는 적립금");
  await saveReturn(d);
  await expect.poll(() => saves).toMatchObject([{ sentByCustomer: false, confirmedReasonCd: "SIMPLE_CHANGE_OF_MIND" }]);
});

test("분실로 이미 환불한 수량이 있으면 다른 상품임을 확인해야 저장되고, 그사이 수가 바뀌면 확인이 풀린다 (D23-40)", async ({ page }) => {
  const saves: { lostRefundedQty?: number }[] = [];
  let lost = 1;
  await page.route("**/withdrawal-returns/preview", (r) => json(r, { ...quote(r.request().postDataJSON()), lostRefundedQty: lost }));
  await page.route("**/withdrawal-returns", (r) => {
    const b = r.request().postDataJSON();
    saves.push(b);
    if (b.lostRefundedQty === 1) { lost = 2; return json(r, { code: "RETURN_LOST_REFUNDED", detail: "회수 중 분실로 2개를 이미 환불한 상품입니다.", lostRefundedQty: 2 }, 409); }
    return json(r, saved);
  });
  await status(page, "SUCCEEDED");
  const d = await openReturn(page);
  await count(d, "1");
  const save = d.getByRole("button", { name: /환불하고 저장/ });
  await expect(save).toBeDisabled();
  await d.getByRole("checkbox", { name: /1개와 다른 상품/ }).check();
  await save.click();
  await d.getByRole("button", { name: "다음" }).click();
  await expect(d.getByRole("checkbox", { name: /2개와 다른 상품/ })).not.toBeChecked();
  await expect(save).toBeDisabled();
  await d.getByRole("checkbox").check();
  await save.click();
  await expect.poll(() => saves.map((b) => b.lostRefundedQty)).toEqual([1, 2]);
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

/** 요청 키로 읽는 처리 상태. 받은 키를 돌려줌 */
async function byKey(page: Page, r1: Record<string, unknown>): Promise<string[]> {
  const keys: string[] = [];
  await page.route("**/api/admin/shipments/refund-status?*", (r) => (keys.push(new URL(r.request().url()).searchParams.get("requestKey")!), json(r, { holdReasonCd: null, ...r1 })));
  return keys;
}
/** 답을 놓친 뒤 서버의 처리 상태마다 보일 것 (사용자 지시 12-25 11:26) */
const LOST: [string, Record<string, unknown>, string[]][] = [
  ["저장됨, 처리 중", { saved: true, stateCd: "PROCESSING", refundRequestId: 32, refundAmt: 99000 }, ["이미 저장돼 있습니다", "환불 99,000원 · 처리 중"]],
  ["다른 금액으로 저장됨", { saved: true, stateCd: "REQUESTED", refundRequestId: 33, refundAmt: 50000 }, ["확인한 금액(99,000원)과 다릅니다"]],
  ["저장 안 됨", { saved: false, stateCd: "NONE", refundRequestId: null, refundAmt: 0 }, ["저장되지 않았습니다"]],
];

for (const [name, state, texts] of LOST)
  test(`반품 확인: 답을 놓치면 요청 키로 처리 상태를 읽는다 (${name})`, async ({ page }) => {
    const sent: { requestKey: string }[] = [];
    await page.route("**/withdrawal-returns/preview", (r) => json(r, quote(r.request().postDataJSON(), 99000)));
    await page.route("**/withdrawal-returns", (r) => (sent.push(r.request().postDataJSON()), r.abort()));
    await status(page, "PROCESSING");
    const keys = await byKey(page, state);
    const d = await openReturn(page);
    await count(d, "1");
    await saveReturn(d);
    await expect(d.getByRole("alert")).toContainText("결과를 확인하지 못했습니다");
    await expect(d.getByRole("button", { name: /환불하고 저장/ })).toBeDisabled();
    await d.getByRole("button", { name: "저장됐는지 확인" }).click();
    const after = state.saved ? page.getByRole("dialog", { name: "반품 확인 저장됨" }) : d;
    for (const t of texts) await expect(after).toContainText(t);
    await expect(after).not.toContainText("환불이 끝났습니다");
    expect(keys).toEqual(["WITHDRAW:7:1"]);
    expect(sent.map((b) => b.requestKey)).toEqual(keys);
  });

const line = { SHIPMENT_WAYBILL_ID: 5, SHIPMENT_REQUEST_ITEM_ID: 9, PACKED_QTY: 3, CONFIRMED_SHORTAGE_QTY: 3, SHORTAGE_CAUSE_CD: "WAREHOUSE_OMISSION", SHORTAGE_RESHIPMENT_REQUEST_QTY: 0, NET_DELIVERED_QTY: 0, ROW_VER: 2 };
async function shipment(page: Page, l: Record<string, unknown> = line) {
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
    return json(r, { itemNm: "니트", colorNm: "Navy", sizeNm: "M", qty: q, maxQty: 1, customerMaxQty: 3, reshippableQty: 2, refundAmt: q * 99000, deliveryFeeAmt: 0, rowVer: 8, requestKey: q ? `MISSING_REFUND:5:9:${q}` : null });
  });
}
async function openMissing(page: Page): Promise<Locator> {
  await page.getByRole("button", { name: "못 받은 수량 환불" }).click();
  return page.getByRole("dialog", { name: "못 받은 수량 환불" });
}

test("못 받은 수량 환불: 재고가 있으면 재발송을 권하고, 고객이 요청했을 때만 그 까닭과 근거를 적고 환불한다", async ({ page }) => {
  const sent: unknown[] = [];
  await quotes(page);
  await page.route("**/missing-refunds", (r) => (sent.push(r.request().postDataJSON()), json(r, { refundRequestId: 32, refundAmt: 198000, deliveryFeeAmt: 0 })));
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
  expect(sent).toEqual([{ shipmentRequestItemId: 9, qty: 2, rowVer: 8, expectedRefundAmt: 198000, requestKey: "MISSING_REFUND:5:9:2", evidenceDesc: "문의 1024", customerRequest: { receiptChannelCd: "PHONE", receivedAt: "2026-12-22T09:30:00", reasonDesc: "여행 전에 필요했음" } }]);
});

for (const [name, state, texts] of LOST)
  test(`못 받은 수량 환불: 답을 놓치면 요청 키로 처리 상태를 읽는다 (${name})`, async ({ page }) => {
    const sent: { requestKey: string }[] = [];
    await quotes(page);
    await page.route("**/missing-refunds", (r) => (sent.push(r.request().postDataJSON()), json(r, { detail: "x" }, 502)));
    await status(page, "PROCESSING");
    const keys = await byKey(page, state);
    await shipment(page);
    const d = await openMissing(page);
    await d.getByLabel("환불 수량").fill("1");
    await d.getByLabel(/^근거/).fill("문의 1024");
    await d.getByRole("button", { name: "다음" }).click();
    await d.getByRole("button", { name: "99,000원 환불" }).click();
    await expect(d.getByRole("button", { name: "99,000원 환불" })).toBeDisabled();
    await d.getByRole("button", { name: "저장됐는지 확인" }).click();
    for (const t of texts) await expect(d).toContainText(t);
    await expect(d).not.toContainText("환불이 끝났습니다");
    await expect(d.getByRole("button", { name: "다음" })).toHaveCount(state.saved ? 0 : 1);
    expect(keys).toEqual(["MISSING_REFUND:5:9:1"]);
    expect(sent.map((b) => b.requestKey)).toEqual(keys);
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
