import { seedAccessReason } from "../lib/accessReason.mjs";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 오지 않은 반품 확인 (STB-103, 30번). 가짜 응답이라 닫을 수 있는지의 판정은 백엔드 시험이 본다.
const claim = (o: object = {}) => ({
  claimNo: "C20261201-111111", claimStatusCd: "APPROVED", applicantTypeCd: "MEMBER", faultPartyCd: "CUSTOMER", requestedAt: "2026-12-01T10:20:00", completedAt: null, withdrawnAt: null, withdrawable: true, rowVersion: 4,
  closeBlocked: null, closableFrom: "2026-12-15", rejectionReasonCd: null, rejectionDetail: null, checks: [],
  items: [{ orderItemId: 1, orderItemNo: "001", styleNm: "니트", colorNm: "네이비", sizeNm: "M", requestedQty: 1, approvedQty: 0, itemResultCd: "PENDING", reasonCd: "SIMPLE_CHANGE_OF_MIND", reasonDetail: null }], ...o,
});
const NO = "20261130-ABCDEF";
async function open(page: Page, claims: unknown[], perms = ["ORD_ORDER:READ", "ORD_ORDER:WRITE"]) {
  await adminSession(page, perms);
  await seedAccessReason(page, 1, "CUSTOMER_INQUIRY");
  await page.route(`**/api/admin/orders/${NO}`, (r) => json(r, {
    order: { ORDER_NO: NO, ORDER_STATUS_CD: "COMPLETED", ORDERED_AT: "2026-11-30T10:00:00", GUEST_ORDER_YN: "N", HOLD_YN: "N", SALES_CHANNEL_CD: "PC" },
    items: [{ ORDER_ITEM_ID: 1, ORDER_ITEM_NO: "001", ORDER_ITEM_STATUS_CD: "DELIVERED", STYLE_NM: "니트", COLOR_DISPLAY_NM: "네이비", SIZE_NM: "M", ORDER_QTY: 1, ROW_VER: 1 }],
    payments: [], refunds: [], shipmentRequests: [], shipments: [], waybills: [], itemStatusHists: [],
  }));
  await page.route(`**/api/admin/orders/${NO}/return-requests`, (r) => json(r, claims));
  await page.goto(`${ADMIN}/orders/${NO}`);
}
const dialog = async (page: Page) => {
  await page.getByRole("button", { name: /오지 않은 반품 확인/ }).click();
  return page.getByRole("dialog", { name: "오지 않은 반품 확인" });
};
const pick = async (page: Page, option: string) => {
  await page.getByRole("dialog").getByRole("combobox").click();
  await page.getByRole("option", { name: option }).click();
};

test("택배사 귀책: 닫지 않고 기록만 남기며, 근거가 10자 미만이면 보내지 않는다", async ({ page }) => {
  let sent: unknown;
  await open(page, [claim()]);
  await page.route("**/not-arrived", (r) => { sent = r.request().postDataJSON(); return json(r, { closed: false, claims: [] }); });
  const d = await dialog(page);
  await pick(page, "택배사 (분실, 지연)");
  const save = d.getByRole("button", { name: "확인 기록 남기기" });
  await expect(d.getByRole("button", { name: "신청 닫기" })).toHaveCount(0);
  await d.getByRole("textbox").fill("  분실 접수   ");
  await expect(save).toBeDisabled();
  await d.getByRole("textbox").fill("택배사에 분실 접수함, 번호 1234");
  await save.click();
  await expect(d).toBeHidden();
  await expect(page.getByText("확인 기록을 남겼습니다. 반품 신청은 그대로 도착을 기다립니다.")).toBeVisible();
  expect(sent).toEqual({ cause: "CARRIER", evidence: "택배사에 분실 접수함, 번호 1234", rowVersion: 4 });
});

test("기한 전: 고객 귀책은 까닭과 함께 막히고, 다른 확인은 남길 수 있다", async ({ page }) => {
  await open(page, [claim({ closeBlocked: "12월 15일부터 닫을 수 있습니다." })]);
  const d = await dialog(page);
  await d.getByRole("textbox").fill("고객과 통화, 보내지 않기로 했다고 함");
  await pick(page, "고객이 보내지 않음");
  await expect(d.getByRole("status").filter({ hasText: "12월 15일부터 닫을 수 있습니다." })).toBeVisible();
  await expect(d.getByRole("button", { name: "신청 닫기" })).toBeDisabled();
  await pick(page, "아직 모름");
  await expect(d.getByRole("button", { name: "확인 기록 남기기" })).toBeEnabled();
});

test("고객 귀책으로 닫음: 서버가 거절하면 쓴 근거가 남는다", async ({ page }) => {
  await open(page, [claim()]);
  await page.route("**/not-arrived", (r) => json(r, { code: "WITHDRAWAL_RETURN_NOT_ALLOWED", detail: "이미 끝난 신청입니다." }, 409));
  const d = await dialog(page);
  await pick(page, "고객이 보내지 않음");
  await d.getByRole("textbox").fill("고객과 통화, 보내지 않기로 했다고 함");
  await d.getByRole("button", { name: "신청 닫기" }).click();
  await expect(d.getByRole("alert")).toHaveText("이미 끝난 신청입니다.");
  await expect(d.getByRole("textbox")).toHaveValue("고객과 통화, 보내지 않기로 했다고 함");
});

test("닫은 신청: 미도착 거절과 환불 없음을 보이고, 확인 기록과 처음 신청 일시 넣기가 있다", async ({ page }) => {
  await open(page, [claim({ claimStatusCd: "REJECTED", rejectionReasonCd: "NOT_ARRIVED", checks: [
    { loggedAt: "2026-12-16T09:00:00", adminNm: "이응대", causeCd: "UNKNOWN", evidence: "전화 받지 않음", resultCd: "KEPT" }, { loggedAt: "2026-12-20T09:00:00", adminNm: "이응대", causeCd: "CUSTOMER", evidence: "보내지 않기로 함", resultCd: "CLOSED" }] })]);
  const s = page.getByRole("region", { name: "반품 신청" });
  await expect(s).toContainText("미도착 거절 (환불 없음)");
  await expect(s.getByRole("button", { name: /오지 않은 반품 확인/ })).toHaveCount(0);
  await expect(s.getByRole("row", { name: /전화 받지 않음/ })).toContainText("기록만, 계속 기다림");
  await expect(s.getByRole("row", { name: /보내지 않기로 함/ })).toContainText("신청을 닫음");
  await s.getByRole("button", { name: "대리 신청" }).click();
  await page.getByRole("button", { name: "2026-12-01 10:20 넣기" }).click();
  await expect(page.getByLabel("고객센터 접수 일시")).toHaveValue("2026-12-01T10:20");
});

test("권한: 주문 조회만 있으면 확인 단추가 없다", async ({ page }) => {
  await open(page, [claim()], ["ORD_ORDER:READ"]);
  await expect(page.getByText("C20261201-111111")).toBeVisible();
  await expect(page.getByRole("button", { name: /오지 않은 반품 확인/ })).toHaveCount(0);
});


test("일부 받은 뒤 미도착 종료: 완료 대신 일부 접수와 거절 수량을 표시한다", async ({ page }) => {
  const c = claim();
  await open(page, [claim({ claimStatusCd: "COMPLETED", items: [
    { ...c.items[0], requestedQty: 3, approvedQty: 1, itemResultCd: "PARTIALLY_APPROVED" },
  ] })]);
  const s = page.getByRole("region", { name: "반품 신청" });
  await expect(s).toContainText("일부 접수 · 나머지 미도착 거절");
  await expect(s).toContainText("미도착 거절 2개 · 해당 수량 환불 없음");
});
