import { test, expect } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 근거: 출금승인-1 A·C33-044 — 화면 계약 시험이며 실제 은행·잔액 검증으로 세지 않는다.
for (const outcome of ["COMPLETED", "FAILED", "TRANSFERRING"] as const) {
  test(`출금 화면: 요청 → 본인 승인 차단 → 다른 관리자 승인 → ${outcome} 재조회`, async ({ page }) => {
    const permissions = ["PAY_DEPOSIT:READ", "PAY_DEPOSIT:WRITE", "PAY_DEPOSIT:APPROVE"];
    await adminSession(page, permissions, []);
    let actor = 1, approvals = 0, reads = 0;
    const row = {
      id: 5, memberId: 7, amount: 100, status: "REQUESTED", requestedAt: "2026-12-26T18:00:00",
      canceledAt: null, completedAt: null as string | null, failedAt: null as string | null,
      transferRequestedByAdminUserId: null as number | null, transferRequestedAt: null as string | null,
      approvedByAdminUserId: null as number | null, approvedAt: null as string | null,
      transferReferenceNo: null as string | null, inquiryCount: 0, retryCount: 0,
      manualCheckRequired: false, failureReason: null, rejectionReason: null,
    };
    await page.route("**/api/admin/me", r => json(r, { adminUserId: actor, loginId: `admin${actor}`, adminNm: "시험", stage: "ACTIVE", permissions, warehouseScopes: [] }));
    await page.route("**/api/admin/deposit-payouts**", async r => {
      const path = new URL(r.request().url()).pathname;
      if (r.request().method() === "GET") { reads++; return json(r, path.endsWith("/5") ? row : [row]); }
      if (path.endsWith("/transfer-request")) {
        row.transferRequestedByAdminUserId = actor; row.transferRequestedAt = row.requestedAt;
      } else if (path.endsWith("/approve")) {
        approvals++; row.approvedByAdminUserId = actor; row.approvedAt = row.requestedAt;
        row.transferReferenceNo = "DW2026-5"; row.status = outcome;
        if (outcome === "COMPLETED") row.completedAt = row.requestedAt;
        if (outcome === "FAILED") row.failedAt = row.requestedAt;
      } else return json(r, { code: "ROW_VERSION_CONFLICT" }, 409);
      return json(r, row);
    });
    const detail = page.getByTestId("deposit-payout-detail");
    const actions = page.getByRole("region", { name: "출금 처리" });
    await page.goto(`${ADMIN}/deposit-payouts?id=5`);
    await actions.getByRole("button", { name: "이체 요청", exact: true }).click();
    await expect(detail).toContainText("승인 대기");
    await expect(actions.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
    await expect(actions).toContainText("본인이 이체 요청한 출금은 승인할 수 없습니다");
    expect(approvals).toBe(0);
    actor = 2;
    await page.reload();
    await actions.getByRole("button", { name: "승인", exact: true }).click();
    const label = { COMPLETED: "완료", FAILED: "실패", TRANSFERRING: "이체 중" }[outcome];
    await expect(detail.locator("dl > div").filter({ has: page.getByText("상태", { exact: true }) })).toContainText(label);
    const before = reads;
    await page.reload();
    await expect(detail).toContainText("DW2026-5");
    expect(reads).toBeGreaterThan(before);
    await expect(actions.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
    expect(approvals).toBe(1);
    if (outcome === "TRANSFERRING") {
      await expect(actions.getByRole("button", { name: "이체 요청", exact: true })).toBeDisabled();
      await expect(actions.getByRole("button", { name: "결과 조회", exact: true })).toBeEnabled();
      await actions.getByRole("button", { name: "결과 조회", exact: true }).click();
      await expect(actions.getByRole("alert")).toContainText("상태가 변경되었거나 결과 조회 시각 전입니다");
    }
  });
}
