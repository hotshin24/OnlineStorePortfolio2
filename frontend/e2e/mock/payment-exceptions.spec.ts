import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 결제 예외 처리함 (STB-105, 30번): 결과를 모르는 결제와 취소는 PG에 물어 확인된 결과로만 끝난다. 가짜 응답이라 실제 서버의 판정은 백엔드 시험이 본다.
const pay = (o: object) => ({ PAYMENT_ID: 1, PAYMENT_NO: "P-1", PAYMENT_STATUS_CD: "UNKNOWN", REQUEST_AMT: 50000, INQUIRY_CNT: 10, MANUAL_CHECK_REASON_CD: "INQUIRY_LIMIT_EXCEEDED", UPDATED_AT: "2026-12-25T09:00:00", ...o });
const cancel = (o: object) => ({ PAYMENT_REFUND_ID: 1, CANCEL_NO: "P-9-C001", PAYMENT_NO: "P-9", PAYMENT_REFUND_PROCESS_STATUS_CD: "UNKNOWN", REFUND_AMT: 30000, REFUNDABLE_AMT: 30000, RETRY_CNT: 0, INQUIRY_CNT: 10, ...o });
const rows = {
  payments: [pay({}), pay({ PAYMENT_ID: 2, PAYMENT_NO: "P-2", PAYMENT_STATUS_CD: "AUTHENTICATED" }), pay({ PAYMENT_ID: 3, PAYMENT_NO: "P-3", PAYMENT_STATUS_CD: "APPROVED", APPROVED_AMT: 50000, MANUAL_CHECK_REASON_CD: "PG_CODE_UNMAPPED" })],
  cancels: [cancel({}), cancel({ PAYMENT_REFUND_ID: 2, CANCEL_NO: "P-8-C001", PAYMENT_NO: "P-8", PAYMENT_REFUND_PROCESS_STATUS_CD: "FAILED" })],
};
async function open(page: Page) {
  await adminSession(page, ["PAY_PAYMENT:READ", "PAY_PAYMENT:WRITE"]);
  await page.route("**/api/admin/payment-exceptions?*", (r) => json(r, rows));
  await page.goto(`${ADMIN}/payment-exceptions`);
}
const row = (page: Page, no: string) => page.getByRole("row", { name: new RegExp(no) });

test("결과를 모르는 결제는 PG 조회만, 이미 정해진 결제는 예외 완료만", async ({ page }) => {
  await open(page);
  for (const no of ["P-1", "P-2"]) {
    await expect(row(page, no).getByRole("button")).toHaveCount(1);
    await expect(row(page, no).getByRole("button", { name: "PG에 다시 조회" })).toBeVisible();
  }
  await expect(row(page, "P-3").getByRole("button")).toHaveCount(1);
  let sent: unknown;
  await page.route("**/api/admin/payments/P-3/manual-confirm", (r) => { sent = r.request().postDataJSON(); return json(r, {}); });
  await row(page, "P-3").getByRole("button", { name: "예외 완료" }).click();
  const d = page.getByRole("dialog", { name: "결제 예외 완료" });
  await expect(d.getByRole("radio")).toHaveCount(0);
  await expect(d.getByRole("textbox")).toHaveCount(1);
  await expect(d.getByRole("button", { name: "예외 완료" })).toBeDisabled();
  await d.getByRole("textbox").fill("카드사 확인");
  await d.getByRole("button", { name: "예외 완료" }).click();
  await expect(d).toBeHidden();
  expect(sent).toEqual({ resultCd: "NONE", memo: "카드사 확인", seenStatusCd: "APPROVED" });
});

test("PG가 답하지 않으면 확정되지 않았다고 알리고 결제는 처리함에 남는다", async ({ page }) => {
  await open(page);
  await page.route("**/api/admin/payments/P-1/inquire", (r) => json(r, { paymentStatusCd: "UNKNOWN", resolved: false, note: "PG 응답 없음" }));
  await row(page, "P-1").getByRole("button").click();
  await page.getByRole("dialog").getByRole("button", { name: "조회", exact: true }).click();
  await expect(page.getByText(/아직 확정되지 않음 \(PG 응답 없음\)/)).toBeVisible();
  await expect(row(page, "P-1")).toBeVisible();
});

test("취소 확정: 거래번호를 손으로 넣지 않고, 확인되지 않으면 까닭과 쓴 메모가 남는다", async ({ page }) => {
  await open(page);
  const sent: unknown[] = [];
  await page.route("**/api/admin/payment-cancels/P-9-C001/*", (r) => {
    sent.push(r.request().postDataJSON());
    return json(r, { code: "PAYMENT_EVIDENCE_REQUIRED", detail: "PG에서 이미 취소된 거래입니다." }, 409);
  });
  await expect(row(page, "P-9-C001").getByRole("button", { name: "재전송" })).toHaveCount(0);
  for (const [button, title, okText] of [["완료 확정", "취소 완료 확정", "완료로 확정"], ["실패 확정", "취소 실패 확정", "실패로 확정"]]) {
    await row(page, "P-9-C001").getByRole("button", { name: button }).click();
    const d = page.getByRole("dialog", { name: title });
    await expect(d.getByRole("textbox")).toHaveCount(1);
    await expect(d.getByText(/PG에 이 취소를 물어/)).toBeVisible();
    await d.getByRole("textbox").fill("확인함");
    await d.getByRole("button", { name: okText }).click();
    await expect(d.getByRole("alert")).toHaveText("PG에서 이미 취소된 거래입니다.");
    await expect(d.getByRole("textbox")).toHaveValue("확인함");
    await d.getByRole("button", { name: "취소", exact: true }).click();
  }
  expect(sent).toEqual([{ memo: "확인함", seenStatusCd: "UNKNOWN" }, { memo: "확인함", seenStatusCd: "UNKNOWN" }]);
  // PG가 이미 거절한 취소의 실패 확정에는 PG에 묻는다는 안내가 없다
  await row(page, "P-8-C001").getByRole("button", { name: "실패 확정" }).click();
  await expect(page.getByRole("dialog").getByText(/PG에 이 취소를 물어/)).toHaveCount(0);
});
