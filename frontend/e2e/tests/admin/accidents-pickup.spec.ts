import { type Page } from "@playwright/test";
import { choose, dialog, expect, secondAdmin, test } from "../../lib/adminFixtures";

// 회수 사고의 승인을 실제 서버와 MySQL로: 고객 반품 신청 → 회수 요청 → 택배 접수(가짜 택배사) → 창고 도착과 세기에서 훼손을 찾음 → 배상 청구 → 낮추기 승인 → 덜 받고 끝내기 승인.
// 출고 사고와 같은 화면을 쓰지만 사고 표, 박스, 청구 한도가 다르다.
// 전부 분실이 아니라 훼손인 까닭: 전부 분실은 택배사의 집화 기록이 있어야 등록되고(기한을 셀 날), 그 기록은 화면이나 API로 넣을 수 없다. 서버의 이 규칙은 백엔드 시험이 본다.
type Acc = { accident: { accidentId: number; accidentStatusCd: string; rowVer: number; compensationClaimAmt: number | null }; remainingLimitAmt: number; approvals: { pending: { approvalRequestId: number } | null }; pickupRequestIds: number[] };
const now = () => new Date(Date.now() + 9 * 3600_000 - 2_000).toISOString().slice(0, 19);
const box = (page: Page) => page.getByRole("region", { name: "요청 상세" });
const pdf = { name: "합의서.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n") };

/** 고객 앱의 반품 신청 API */
const returnsOf = (shop: { customer: import("@playwright/test").APIRequestContext; member: { token: string } }, no: string) => async (items?: object[]) => {
  const url = `/api/members/orders/${no}/returns`, headers = { "X-Sales-Channel": "PC", Authorization: `Bearer ${shop.member.token}` };
  const r = items ? await shop.customer.post(url, { headers, data: { items, reasonDetail: null } }) : await shop.customer.get(url, { headers });
  if (!r.ok()) throw new Error(`반품: ${r.status()} ${await r.text()}`);
  return await r.json() as { candidates: { orderItemNo: string }[]; claims: { claimNo: string }[] };
};

test("회수 사고: 반품 상품이 회수 중 훼손 → 청구액 낮추기와 덜 받고 끝내기를 다른 관리자가 승인", async ({ page, shop, admin, browserName }) => {
  test.setTimeout(300_000);
  const no = await shop.order();
  await admin.ship(no);
  await admin.deliver(no);
  const returns = returnsOf(shop, no);
  const { orderItemNo } = (await returns()).candidates[0];
  const claimNo = (await returns([{ orderItemNo, qty: 1, reasonCd: "SIZE_TOO_SMALL" }])).claims[0].claimNo;

  const { pickupRequestId } = await admin.call<{ pickupRequestId: number }>("POST", "/api/admin/pickup-requests", { claimNo, desiredPickupDt: null, requestNote: null });
  type Pickup = { items: { PICKUP_REQUEST_ITEM_ID: number; BOOKABLE_QTY: number }[]; boxes: { PICKUP_WAYBILL_ID: number; ROW_VER: number }[] };
  const pickup = () => admin.call<Pickup>("GET", `/api/admin/pickup-requests/${pickupRequestId}`, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });
  const item = (await pickup()).items[0];
  await admin.call("POST", "/api/admin/pickups", { pickupRequestIds: [pickupRequestId], boxes: [{ boxSizeCd: "SMALL", lines: [{ pickupRequestItemId: item.PICKUP_REQUEST_ITEM_ID, qty: item.BOOKABLE_QTY }] }], overLimitReason: null });
  const waybillId = (await pickup()).boxes[0].PICKUP_WAYBILL_ID;

  // 물류 담당이 하는 일: 박스가 창고에 왔다고 넣고, 세면서 택배 훼손을 적는다
  await page.waitForTimeout(4_000);   // 도착 일시는 송장을 받은 뒤여야 한다 (now()는 2초 앞)
  await admin.call("POST", `/api/admin/pickup-waybills/${waybillId}/arrival`, { arrivedAt: now(), basis: "시험: 창고에 도착한 박스를 직접 확인", rowVersion: (await pickup()).boxes[0].ROW_VER });
  await admin.call("POST", `/api/admin/pickup-waybills/${waybillId}/count`, { methodCd: "BARCODE_SCAN", lines: [{ pickupRequestItemId: item.PICKUP_REQUEST_ITEM_ID, countedQty: item.BOOKABLE_QTY, damagedQty: item.BOOKABLE_QTY }], rowVersion: (await pickup()).boxes[0].ROW_VER });

  const base = "/api/admin/accidents/pickup";
  const { accidentId } = await admin.call<{ accidentId: number }>("POST", base, { waybillId, type: "DAMAGE", detection: "RETURN_INSPECTION", detectedAt: now(), description: `시험 회수 훼손 ${browserName}`, responsibleAdminId: null, nextFollowupAt: null, recoveredDt: null, pastChecked: false });
  const read = () => admin.call<Acc>("GET", `${base}/${accidentId}`);
  const act = async (method: "POST" | "PUT", tail: string, body: object) => admin.call(method, `${base}/${accidentId}/${tail}`, { ...body, rowVersion: (await read()).accident.rowVer });
  expect((await read()).pickupRequestIds).toEqual([pickupRequestId]);
  await act("POST", "items", { requestItemIds: [item.PICKUP_REQUEST_ITEM_ID] });
  await act("POST", "notification", { at: now() });
  await act("POST", "acceptance", { caseNo: "E2E-PICKUP", at: now() });
  const limit = (await read()).remainingLimitAmt, half = Math.floor(limit / 2), got = Math.floor(half / 2);
  await act("POST", "claim", { amount: limit, at: now(), expectedMethodCd: null });

  const second = await secondAdmin();   // 다른 최고 관리자가 해야 하는 처리
  /** 사고 화면에서 요청하고, 승인 화면에 회수로 보이는지 본 뒤, 내 승인은 막히고 다른 관리자가 승인한다 */
  const askAndApprove = async (button: string, reason: string, fill: (d: ReturnType<typeof dialog>) => Promise<void>) => {
    await page.goto(`/delivery-accidents/pickup/${accidentId}`);
    await page.getByRole("button", { name: button, exact: true }).click();
    const d = dialog(page, button);
    await fill(d);
    await d.getByRole("textbox", { name: /^요청 사유/ }).fill(reason);
    await d.getByLabel("증빙 파일").setInputFiles(pdf);
    await d.getByRole("button", { name: "승인 요청", exact: true }).click();
    await expect(page.getByText("승인을 요청했습니다.")).toBeVisible();
    const id = (await read()).approvals.pending!.approvalRequestId;
    await page.goto(`/delivery-accidents/approvals?id=${id}`);
    await expect(box(page)).toContainText(`회수 #${accidentId}`);
    await expect(box(page)).toContainText(reason);
    await expect(box(page).getByRole("button", { name: "승인", exact: true }), "내가 요청한 것").toBeDisabled();
    const { request } = await second.call<{ request: { ROW_VER: number } }>("GET", `/api/admin/accident-approvals/${id}`);
    await expect(admin.call("POST", `/api/admin/accident-approvals/${id}/approve`, { reason: null, rowVersion: request.ROW_VER }), "단추를 지나 직접 불러도 서버가 막는다").rejects.toThrow();
    expect((await second.call<{ statusCd: string }>("POST", `/api/admin/accident-approvals/${id}/approve`, { reason: null, rowVersion: request.ROW_VER })).statusCd).toBe("APPROVED");
  };
  try {
    await askAndApprove("청구액 고치기", "시험: 회수 청구액 낮춤", (d) => d.getByRole("textbox", { name: /^새 청구액/ }).fill(String(half)));
    expect((await read()).accident.compensationClaimAmt).toBe(half);

    await act("POST", "decision", { decisionCd: "APPROVED_PARTIAL", approvedAmt: got, rejectionReason: null, at: now() });
    await act("PUT", "received", { totalAmt: got, at: now() });
    await askAndApprove("끝내기", "시험: 회수 배상 일부만 인정", (d) => choose(d.getByRole("combobox", { name: "끝내는 까닭 (필수)" }), "SETTLEMENT_CONFIRMED"));
    expect((await read()).accident.accidentStatusCd).toBe("CLOSED");
    await page.goto(`/delivery-accidents/pickup/${accidentId}`);
    await expect(page.getByRole("region", { name: "상태 이력 표" })).toContainText("덜 받기로 승인");
    await page.screenshot({ path: `test-results/pickup-accident-closed-${browserName}.png`, fullPage: true });
  } finally {
    await second.close();
  }
});
