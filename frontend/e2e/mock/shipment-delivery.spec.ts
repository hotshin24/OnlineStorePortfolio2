import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 출고 상세의 [배송 완료 입력] 단추 (2차: 추적으로 집화된 박스). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것이 아니다. 상태 검사는 백엔드 시험의 몫이다.
const box = (id: number, status: string) => ({ SHIPMENT_WAYBILL_ID: id, SHIPMENT_ID: 31, TRACKING_NO: `6000000000${id}`, SHIPMENT_WAYBILL_STATUS_CD: status, PACK_VERIFIED_AT: "2026-12-23T10:00:00", BOX_SIZE_CD: "SMALL" });
const detail = (shipment: string, boxes: object[]) => ({
  request: { SHIPMENT_REQUEST_ID: 21, SHIPMENT_REQUEST_STATUS_CD: "SHIPPED", SHIPMENT_REQUEST_REASON_CD: "ORDER", ORDER_NO: "20261223-2KHP88", MEMBER_ID: 1, WAREHOUSE_ID: 1, ACTIVE_HOLD_CNT: 0 },
  items: [{ SHIPMENT_REQUEST_ITEM_ID: 41, SHIPMENT_REQUEST_ID: 21, PRODUCT_NM: "울 코트", COLOR_NM: "블랙", SIZE_NM: "M", REQUESTED_QTY: 1, SHIPPED_QTY: 1 }],
  shipments: [{ SHIPMENT_ID: 31, SHIPMENT_NO: "20261223-ABCDEF", SHIPMENT_STATUS_CD: shipment, SHIPPED_AT: "2026-12-23T15:00:00", VALID_WAYBILL_CNT: boxes.length, DELIVERED_WAYBILL_CNT: 0 }],
  waybills: boxes, waybillItems: [], statusHists: [],
});

async function setup(page: Page, shipment: string, boxes: object[], perms = ["DLV_SHIPMENT:READ", "DLV_SHIPMENT:WRITE"], reply: [unknown, number] = [{ done: true, blockedReasonCd: null, shipmentWaybillStatusCd: "DELIVERED", shipmentStatusCd: "DELIVERED" }, 200]) {
  const sent: { path: string; body: Record<string, unknown> }[] = [];
  await adminSession(page, perms);
  await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "ORDER_DELIVERY", desc: "" })));
  await page.route("**/api/admin/shipments/21", (r) => json(r, detail(shipment, boxes)));
  await page.route("**/api/admin/waybills/*/delivery", (r) => {
    sent.push({ path: new URL(r.request().url()).pathname, body: r.request().postDataJSON() });
    return json(r, ...reply);
  });
  await page.goto(`${ADMIN}/shipments/21`);
  await expect(page.getByText("60000000001", { exact: false }).first()).toBeVisible();
  return sent;
}
const row = (page: Page, id: number) => page.getByRole("row").filter({ hasText: `6000000000${id}` });
const deliver = (page: Page, id: number) => row(page, id).getByRole("button", { name: "배송 완료 입력" });

test("배달하러 가는 박스 다섯 상태에는 단추가 있고, 끝났거나 반송 중인 박스에는 없다", async ({ page }) => {
  const on = ["WAYBILL_ISSUED", "PICKED_UP", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERY_FAILED"], off = ["DELIVERED", "COURIER_RETURNING", "COURIER_RETURNED", "LOST", "WAYBILL_CANCELED"];
  await setup(page, "IN_TRANSIT", [...on, ...off].map((s, i) => box(10 + i, s)));
  for (let i = 0; i < 10; i++) {
    await expect(row(page, 10 + i)).toHaveCount(1);
    await expect(deliver(page, 10 + i), [...on, ...off][i]).toHaveCount(i < 5 ? 1 : 0);
  }
});

for (const s of ["SHIPPED", "IN_TRANSIT", "PARTIALLY_DELIVERED"])
  test(`출고가 ${s}이면 집화된 박스에 넣을 수 있다`, async ({ page }) => {
    await setup(page, s, [box(11, "PICKED_UP")]);
    await expect(deliver(page, 11)).toBeVisible();
  });

test("반송 중인 출고와 조회 권한만 있는 관리자에게는 단추가 없다", async ({ page }) => {
  await setup(page, "COURIER_RETURNING", [box(11, "PICKED_UP")]);
  await expect(deliver(page, 11)).toHaveCount(0);
  await page.unrouteAll();
  await setup(page, "IN_TRANSIT", [box(11, "PICKED_UP")], ["DLV_SHIPMENT:READ"]);
  await expect(deliver(page, 11)).toHaveCount(0);
});

test("이동 중인 박스의 배송 완료를 보내고 창이 닫힌다", async ({ page }) => {
  const sent = await setup(page, "IN_TRANSIT", [box(11, "PICKED_UP"), box(12, "IN_TRANSIT")]);
  await deliver(page, 12).click();
  const d = page.getByRole("dialog");
  await expect(d).toContainText("600000000012");
  await d.getByLabel("배송 완료 일시").fill("2026-12-24T14:30:00");
  await d.getByRole("button", { name: "배송 완료", exact: true }).click();
  await expect(d).toHaveCount(0);
  expect(sent).toHaveLength(1);
  expect(sent[0].path).toBe("/api/admin/waybills/12/delivery");
  expect(String(sent[0].body.deliveredAt)).toMatch(/^2026-12-24T14:30/);
});

test("그 사이 택배사 기록으로 끝났으면(409) 창에 서버 문구가 남는다", async ({ page }) => {
  await setup(page, "IN_TRANSIT", [box(11, "PICKED_UP")], undefined, [{ code: "SHIPMENT_STATE_CONFLICT", detail: "배달 중인 운송장만 배송 완료로 넣을 수 있습니다. 지금 DELIVERED" }, 409]);
  await deliver(page, 11).click();
  const d = page.getByRole("dialog");
  await d.getByRole("button", { name: "배송 완료", exact: true }).click();
  await expect(d.getByRole("alert")).toContainText("배달 중인 운송장만");
});

test("박스 하나만 집화된 출고: 남은 박스만 골라 출고 확정 무효로 보낸다 (DC-119 A)", async ({ page }) => {
  await setup(page, "IN_TRANSIT", [box(11, "PICKED_UP"), box(12, "WAYBILL_ISSUED")]);
  const sent: Record<string, unknown>[] = [];
  await page.route("**/api/admin/shipments/31/dispatch-void", (r) => {
    sent.push(r.request().postDataJSON());
    return json(r, { shipmentId: 31, shipmentStatusCd: "IN_TRANSIT", voidedWaybillIds: [12], workCanceledRequestIds: [] });
  });
  await expect(page.getByRole("button", { name: "출고 일시 정정" })).toBeVisible();
  await page.getByRole("button", { name: "출고 확정 무효" }).click();
  const d = page.getByRole("dialog");
  await expect(d.getByRole("checkbox", { name: "송장 600000000011" })).toBeDisabled();
  await expect(d.getByRole("checkbox", { name: "송장 600000000011" })).not.toBeChecked();
  await expect(d.getByRole("checkbox", { name: "송장 600000000012" })).toBeChecked();
  await d.getByRole("combobox").click();
  await page.getByRole("option", { name: "상차 누락" }).click();
  await d.getByRole("checkbox", { name: /집화/ }).check();
  await d.getByRole("textbox").fill("바닥에 남아 있음");
  await d.getByRole("button", { name: "무효로", exact: true }).click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0]).toMatchObject({ waybillIds: [12], reasonCd: "NOT_LOADED", notPickedUpConfirmed: true });
});

test("반송 중인 출고에는 무효와 출고 일시 정정이 없다", async ({ page }) => {
  await setup(page, "COURIER_RETURNING", [box(11, "COURIER_RETURNING")]);
  await expect(page.getByRole("button", { name: "출고 확정 무효" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "출고 일시 정정" })).toHaveCount(0);
});
