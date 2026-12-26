import { test, expect, secondAdmin } from "../../lib/adminFixtures";
import { H, newMember, placeOrder } from "../../lib/member";
import { orderSkuCandidates, type Admin } from "../../lib/admin";
import { CUSTOMER } from "../../lib/env";
import type { APIRequestContext } from "@playwright/test";

const reason = { "X-Access-Reason": "ORDER_DELIVERY" };
const at = (seconds = 0) => new Date(Date.now() + 9 * 3600_000 + seconds * 1000).toISOString().slice(0, 19);
const createdPolicies: string[] = [];
// 시험이 만든 행사만 종료한다. 데모의 진행 중 행사는 바꾸지 않는다.
test.afterEach(async ({ admin }) => {
  for (const no of createdPolicies.splice(0)) {
    const d = await admin.call<{ policy: { rowVer: number; useYn: string; approvalStatusCd: string } }>("GET", `/api/admin/discount-policies/${no}`);
    if (d.policy.approvalStatusCd === "PENDING") await admin.call("POST", `/api/admin/discount-policies/${no}/revoke-request`, { rowVer: d.policy.rowVer, comment: "시험 정리" });
    const latest = await admin.call<{ policy: { rowVer: number; useYn: string } }>("GET", `/api/admin/discount-policies/${no}`);
    if (latest.policy.useYn === "Y") await admin.call("POST", `/api/admin/discount-policies/${no}/stop`, { rowVer: latest.policy.rowVer, reasonCd: "OTHER", detail: "C34-038 시험 종료", revokeIssued: false });
  }
});
type Gift = { name: string; qty: number; unitValueAmt: number; statusCd: string };
type Order = { paymentAmt: number; freebie: Gift | null; refunds: { refundAmt: number }[] };
type Claims = { claims: { claimNo: string; freebieReturn: { returnQty: number | null }; claimStatusCd: string }[] };
async function read<T>(c: APIRequestContext, path: string, token: string): Promise<T> {
  const r = await c.get(path, { headers: { ...H, Authorization: `Bearer ${token}` } });
  expect(r.ok(), `${path}: ${r.status()}`).toBe(true);
  return r.json();
}

// 근거: PM-29 A·PM-151 A·IC-45 C — 진행 중 행사로 주문을 만들고, 없으면 API로 품목·현재고·행사를 준비한다.
async function giftOrder(admin: Admin, c: APIRequestContext, token: string, member: Awaited<ReturnType<typeof newMember>>) {
  // 앞 시험이 새로 등록한 상품처럼 아직 주문할 수 없는 SKU는 건너뛴다 (서버의 주문 미리 보기로 확인)
  let sku = 0;
  for (const id of (await orderSkuCandidates(admin)).slice(0, 120)) {
    const q = await c.post("/api/members/orders/quote", { headers: { ...H, Authorization: `Bearer ${token}` }, data: { orderEntryPath: "CART", items: [{ skuId: id, qty: 1 }] } });
    // 15만 원 이상이면 가액이 더 큰 데모 행사(재고 없음)가 먼저 골라져 사은품이 없는 것이 맞다 (PM-22 A)
    if (q.ok() && ((await q.json()) as { paymentAmt: number }).paymentAmt < 150_000) { sku = id; break; }
  }
  expect(sku, "자료의 잘못: 주문할 수 있는 SKU 필요").toBeGreaterThan(0);
  let no = await placeOrder(c, member, sku);
  let order = await read<Order>(c, `/api/members/orders/${no}`, token);
  if (!order.freebie) {
    // 사은품 없는 준비 주문은 취소하고 새 행사가 열린 뒤 다시 주문한다.
    const cancel = await c.post(`/api/members/orders/${no}/cancel`, { headers: { ...H, Authorization: `Bearer ${token}` } });
    expect(cancel.ok(), await cancel.text()).toBe(true);
    const name = `G${Date.now().toString(36)}`;
    let item = await admin.call<{ freebieItemId: number; rowVer: number }>("POST", "/api/admin/freebie-items", {
      freebieItemNm: name, displayNm: name, freebieValueAmt: 1000, kcCertificationTargetCd: "NOT_TARGET",
    });
    item = await admin.call("POST", `/api/admin/freebie-items/${item.freebieItemId}/start`, { rowVer: item.rowVer });
    const warehouses = await admin.call<{ warehouseId: number }[]>("GET", "/api/admin/warehouses");
    expect(warehouses.some(w => w.warehouseId === 1)).toBe(true);
    await admin.call("POST", "/api/admin/freebie-stocks", { warehouseId: 1, freebieItemId: item.freebieItemId, normalQty: 100, defectiveQty: 0, businessDt: at().slice(0, 10) });
    const made = await admin.call<{ policy: { discountPolicyNo: string; rowVer: number; approvalStatusCd: string } }>("POST", "/api/admin/discount-policies", {
      typeCd: "FREEBIE", noticeDesc: "구매 금액 조건을 채우면 드려요. 준비한 수량이 소진 시 종료돼요.", managementNm: name, customerDisplayNm: name, minPurchaseAmt: 0,
      startAt: at(15), endAt: at(3600), freebieItemId: item.freebieItemId, freebieQty: 2,
      gradeStackable: true, employeeStackable: true, firstPurchaseOnly: false, employeeExcluded: false, rejoinRestrictionApplied: false, targets: [], requestReason: "C34-038 사은품 시험",
    });
    createdPolicies.push(made.policy.discountPolicyNo);
    if (made.policy.approvalStatusCd === "PENDING") {
      const other = await secondAdmin();
      try { await other.call("POST", `/api/admin/discount-policies/${made.policy.discountPolicyNo}/approve`, { rowVer: made.policy.rowVer, comment: "시험 자료" }); }
      finally { await other.close(); }
    }
    await expect.poll(async () => (await admin.call<{ policy: { displayStatusCd: string } }>("GET", `/api/admin/discount-policies/${made.policy.discountPolicyNo}`)).policy.displayStatusCd,
      { timeout: 180_000, intervals: [3000] }).toBe("RUNNING");
    no = await placeOrder(c, member, sku);
    order = await read<Order>(c, `/api/members/orders/${no}`, token);
  }
  expect(order.freebie, "자료의 잘못: 진행 중 행사 주문에 사은품이 없음").toBeTruthy();
  expect(order.freebie!.unitValueAmt).toBeGreaterThan(0);
  await admin.ship(no); await admin.deliver(no);
  return { no, gift: order.freebie! };
}

for (const returned of [false, true]) {
  // 근거: clm_content.py CL-20 A·col_review.py CL-20 — 미반환 수량 × 주문 사은품 가액 사본을 차감한다.
  test(`F011 사은품 고객 신청→도착→환불 재조회: ${returned ? "전량 반환" : "0개 반환"}`, async ({ browser, admin }) => {
    test.setTimeout(360_000);
    const ctx = await browser.newContext({ baseURL: CUSTOMER });
    try {
      const page = await ctx.newPage(), m = await newMember(ctx.request);
      const { no, gift } = await giftOrder(admin, ctx.request, m.token, m);
      const qty = returned ? gift.qty : 0;
      const candidates = await read<{ candidates: { orderItemNo: string }[] }>(ctx.request, `/api/members/orders/${no}/returns`, m.token);
      const invalid = { items: [{ orderItemNo: candidates.candidates[0].orderItemNo, qty: 1, reasonCd: "SIMPLE_CHANGE_OF_MIND" }], freebieReturnQty: gift.qty + 1 };
      const denied = await ctx.request.post(`/api/members/orders/${no}/returns`, { headers: H, data: invalid });
      expect(denied.status()).toBe(401);
      const bad = await ctx.request.post(`/api/members/orders/${no}/returns`, { headers: { ...H, Authorization: `Bearer ${m.token}` }, data: invalid });
      expect(bad.status(), await bad.text()).toBe(400);
      expect((await read<Claims>(ctx.request, `/api/members/orders/${no}/returns`, m.token)).claims).toHaveLength(0);
      await page.goto(`/account/orders/${no}/return`);
      await page.getByRole("checkbox").first().check();
      await page.getByRole("combobox", { name: /Reason/ }).click();
      await page.getByRole("option", { name: "Changed my mind", exact: true }).click();
      const submit = page.getByRole("button", { name: "Request return", exact: true });
      await expect(submit).toBeDisabled();
      await page.getByLabel("Gifts you will send with this return").selectOption(String(qty));
      await expect(page.getByText(`Gift value deducted if not returned: KRW ${((gift.qty - qty) * gift.unitValueAmt).toLocaleString()}`, { exact: true })).toBeVisible();
      await submit.click();
      await expect(page).toHaveURL(new RegExp(`/account/orders/${no}$`));
      const claims = await read<Claims>(ctx.request, `/api/members/orders/${no}/returns`, m.token);
      expect(claims.claims).toHaveLength(1);
      expect(claims.claims[0].freebieReturn.returnQty).toBe(qty);
      const shipment = await admin.call<{ items: { ORDER_ITEM_ID: number; ORDER_ITEM_ROW_VERSION_NO: number; RETURN_REQUESTED_AT: string }[] }>("GET", `/api/admin/shipments/${await admin.requestIdOf(no)}`, undefined, reason);
      const i = shipment.items[0], url = `/api/admin/order-items/${i.ORDER_ITEM_ID}/withdrawal-returns`;
      const body = { qty: 1, normalQty: 1, defectiveQty: 0, receiptChannelCd: "EMAIL", receivedAt: i.RETURN_REQUESTED_AT,
        arrivedDt: at().slice(0, 10), memo: "C34-038", rowVersion: i.ORDER_ITEM_ROW_VERSION_NO, freebieNormalQty: qty, freebieDefectiveQty: 0 };
      const preview = await admin.call<{ refundAmt: number; productRefundAmt: number; waivedDeliveryFeeDeductedAmt: number; deliveryFeeRefundedAmt: number; returnShippingFeeDeductedAmt: number; pointShortageDeductedAmt: number; freebieUnreturnedDeductedAmt: number }>("POST", `${url}/preview`, body);
      const deduction = (gift.qty - qty) * gift.unitValueAmt;
      expect(preview.freebieUnreturnedDeductedAmt).toBe(deduction);
      expect(preview.refundAmt).toBe(preview.productRefundAmt + preview.deliveryFeeRefundedAmt - preview.waivedDeliveryFeeDeductedAmt - preview.returnShippingFeeDeductedAmt - preview.pointShortageDeductedAmt - deduction);
      await admin.call("POST", url, { ...body, expectedRefundAmt: preview.refundAmt });
      await page.reload();
      await expect(page.getByRole("region", { name: "Returns", exact: true })).toContainText("Completed");
      const after = await read<Order>(ctx.request, `/api/members/orders/${no}`, m.token);
      expect(after.refunds).toHaveLength(1);
      expect(after.refunds[0].refundAmt).toBe(preview.refundAmt);
      await expect(admin.call("POST", url, { ...body, expectedRefundAmt: preview.refundAmt })).rejects.toThrow(/: 409/);
      expect((await read<Order>(ctx.request, `/api/members/orders/${no}`, m.token)).refunds).toHaveLength(1);
    } finally { await ctx.close(); }
  });
}

type Pickup = {
  request: { PICKUP_REQUEST_STATUS_CD: string };
  items: { PICKUP_REQUEST_ITEM_ID: number; REQUEST_QTY: number; LOST_CLAIM_ITEM_ID: number | null }[];
  boxes: { PICKUP_WAYBILL_ID: number; ROW_VER: number; lines: { PICKUP_REQUEST_ITEM_ID: number; ROW_VER: number }[] }[];
};
type Review = { item: { claimRowVer: number; claimItemKindCd: string }; missingQty: number; steps: { reasonCd: string }[] };
for (const intake of [null, 0]) {
  // 근거: C34-038·HX-75/C33-067(정책 결정 원문 근거 없음, 1번/31번 확인 필요) — null은 심사 보존, 0은 미반환 차감. CL-20 A는 차감 산식만 규정.
  test(`F061 본품 회수 분실: 사은품 ${intake === null ? "미기재" : "명시적 0"}→타인 심사→환불 재조회`, async ({ browser, admin }) => {
    test.setTimeout(360_000);
    const ctx = await browser.newContext({ baseURL: CUSTOMER }), other = await secondAdmin();
    try {
      const m = await newMember(ctx.request), { no, gift } = await giftOrder(admin, ctx.request, m.token, m);
      const paid = (await read<Order>(ctx.request, `/api/members/orders/${no}`, m.token)).paymentAmt;
      const order = await admin.call<{ items: { ORDER_ITEM_SN: number }[] }>("GET", `/api/admin/orders/${no}`, undefined, reason);
      const claims = await admin.call<{ claimNo: string }[]>("POST", `/api/admin/orders/${no}/return-requests`, {
        items: [{ orderItemNo: `${no}-${String(order.items[0].ORDER_ITEM_SN).padStart(2, "0")}`, qty: 1, reasonCd: "DEFECTIVE" }],
        reasonDetail: "C34-038", receivedAt: at(), freebieReturnQty: intake,
      });
      expect((await read<Claims>(ctx.request, `/api/members/orders/${no}/returns`, m.token)).claims[0].freebieReturn.returnQty).toBe(intake);
      const made = await admin.call<{ pickupRequestId: number }>("POST", "/api/admin/pickup-requests", { claimNo: claims[0].claimNo });
      const base = `/api/admin/pickup-requests/${made.pickupRequestId}`;
      const pickup = () => admin.call<Pickup>("GET", base, undefined, reason);
      let p = await pickup();
      await admin.call("POST", "/api/admin/pickups", { pickupRequestIds: [made.pickupRequestId], boxes: [{ boxSizeCd: "SMALL", lines: p.items.map(i => ({ pickupRequestItemId: i.PICKUP_REQUEST_ITEM_ID, qty: i.REQUEST_QTY })) }] });
      p = await pickup();
      const box = `/api/admin/pickup-waybills/${p.boxes[0].PICKUP_WAYBILL_ID}`;
      await admin.call("POST", `${box}/arrival`, { arrivedAt: at(), basis: "시험 인수증", rowVersion: p.boxes[0].ROW_VER });
      p = await pickup();
      await admin.call("POST", `${box}/count`, { methodCd: "MANUAL_COUNT", rowVersion: p.boxes[0].ROW_VER, lines: p.items.map(i => ({ pickupRequestItemId: i.PICKUP_REQUEST_ITEM_ID, countedQty: 0, damagedQty: 0 })) });
      p = await pickup();
      for (const line of p.boxes[0].lines) {
        await admin.call("POST", `${box}/items/${line.PICKUP_REQUEST_ITEM_ID}/difference`, { courierLostQty: 0, notPackedQty: 1, otherBoxQty: 0, reason: "고객 발송 증거 심사 예정", rowVersion: line.ROW_VER });
      }
      p = await pickup();
      expect(p.request.PICKUP_REQUEST_STATUS_CD).toBe("PICKUP_COMPLETED");
      const claimId = p.items[0].LOST_CLAIM_ITEM_ID;
      expect(claimId).toBeTruthy();
      const path = `/api/admin/lost-claims/${claimId}`;
      let r = await admin.call<Review>("GET", path);
      await admin.call("POST", `${path}/review-requests`, { basis: "발송 무게와 일치", evidence: "시험 발송 인수증", opinion: "ACCEPT", rowVersion: r.item.claimRowVer });
      r = await admin.call<Review>("GET", path);
      await expect(admin.call("POST", `${path}/approve`, { reason: "발송 증거 확인", rowVersion: r.item.claimRowVer })).rejects.toThrow(/: 409/);
      await other.call("POST", `${path}/approve`, { reason: "타인 발송 증거 확인", rowVersion: r.item.claimRowVer });
      expect((await admin.call<Review>("GET", path)).steps.at(-1)?.reasonCd).toBe("LOST_CLAIM_APPROVED");
      const after = await read<Order>(ctx.request, `/api/members/orders/${no}`, m.token);
      expect(after.refunds).toHaveLength(1);
      expect(after.refunds[0].refundAmt).toBe(paid - (intake === 0 ? gift.qty * gift.unitValueAmt : 0));
      let candidate: { CLAIM_ITEM_ID: number; ORDER_NO: string; ITEM_NM: string } | undefined;
      for (let page = 1; ; page++) {
        const rows = await admin.call<{ totalCnt: number; items: { CLAIM_ITEM_ID: number; ORDER_NO: string; ITEM_NM: string }[] }>("GET", `/api/admin/lost-claims?size=100&page=${page}`);
        candidate = rows.items.find(i => i.ORDER_NO === no && i.ITEM_NM === gift.name);
        if (candidate || page * 100 >= rows.totalCnt) break;
      }
      expect(candidate, "사은품 분실 심사 행 보존").toBeTruthy();
      const giftPath = `/api/admin/lost-claims/${candidate!.CLAIM_ITEM_ID}`;
      let g = await admin.call<Review>("GET", giftPath);
      expect(g.item.claimItemKindCd).toBe("FREEBIE_RETURN");
      expect(g.missingQty).toBe(gift.qty);
      await admin.call("POST", `${giftPath}/review-requests`, { basis: "뒤늦게 받은 사은품 발송 증거", evidence: "시험 인수증", opinion: "ACCEPT", rowVersion: g.item.claimRowVer });
      g = await admin.call<Review>("GET", giftPath);
      await other.call("POST", `${giftPath}/approve`, { reason: "사은품 발송 자료 확인", rowVersion: g.item.claimRowVer });
      expect((await admin.call<Review>("GET", giftPath)).missingQty).toBe(0);
      const settled = await read<Order>(ctx.request, `/api/members/orders/${no}`, m.token);
      expect(settled.refunds).toHaveLength(intake === 0 ? 2 : 1);
      expect(settled.refunds.reduce((sum, f) => sum + f.refundAmt, 0)).toBe(paid);
      if (intake === 0) expect(settled.refunds.map(f => f.refundAmt)).toContain(gift.qty * gift.unitValueAmt);
      await expect(other.call("POST", `${giftPath}/approve`, { reason: "중복 요청", rowVersion: g.item.claimRowVer })).rejects.toThrow(/: 409/);
      expect((await read<Order>(ctx.request, `/api/members/orders/${no}`, m.token)).refunds).toEqual(settled.refunds);
    } finally { await other.close(); await ctx.close(); }
  });
}
