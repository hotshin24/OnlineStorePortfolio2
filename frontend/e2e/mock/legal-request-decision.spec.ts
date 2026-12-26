import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

test("개인정보 요구 결과 저장 뒤 상세를 다시 읽고 결과와 후속 통지를 유지한다", async ({ page }) => {
  await adminSession(page, ["CLM_INQUIRY:READ", "CLM_INQUIRY:APPROVE"]);
  await page.addInitScript(() => {
    localStorage.setItem("adminAccessReasonOwner", "1");
    sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "DATA_SUBJECT_REQUEST", desc: "", adminUserId: 1 }));
  });
  const errors: string[] = [];
  page.on("pageerror", e => errors.push(e.message));
  let result: string | null = null, notifiedAt: string | null = null, reads = 0, writes = 0;
  const detail = () => ({
    inquiryId: 56, inquiryNo: "I56", rowVersion: writes, kind: "PRIVACY_REQUEST", type: "OTHER",
    title: "개인정보 요구 확인", status: result ? "ANSWERED" : "RECEIVED", requestChannel: "CUSTOMER_SCREEN",
    receivedAt: "2026-12-26T10:00:00", messages: [], history: [], otherInquiries: [],
    // GET도 actions가 빠지면 안전하게 단추를 숨긴다.
    legalRequest: { rowVersion: writes, request: "ACCESS", scope: "전체", identityVerifiedAt: "2026-12-26T10:00:00",
      result, resultReason: result === "REFUSED" ? "법정 제한 사유" : null, resultAt: result ? "2026-12-26T11:00:00" : null,
      notifiedAt, settled: !!result },
  });
  await page.route("**/api/admin/inquiries/counts", r => json(r, { unassigned: 0, mine: 0, overdue: 0, open: 1 }));
  await page.route("**/api/admin/inquiries/56", r => {
    reads++;
    expect(r.request().headers()["x-access-reason"]).toBe("DATA_SUBJECT_REQUEST");
    return json(r, detail());
  });
  await page.route("**/api/admin/inquiries/56/legal-request/decision", r => {
    expect(r.request().method()).toBe("POST");
    expect(r.request().headers()["x-access-reason"]).toBe("DATA_SUBJECT_REQUEST");
    const body = r.request().postDataJSON();
    expect(body.rowVersion).toBe(0);
    result = body.result;
    writes++;
    // 저장 응답은 actions뿐 아니라 상세의 목록들도 없는 축약 응답이다.
    return json(r, { legalRequest: { result }, rowVersion: writes });
  });
  for (const [value, label] of [["ACCEPTED", "수용"], ["REFUSED", "거절"]]) {
    result = null; notifiedAt = null; writes = 0;
    await page.goto(`${ADMIN}/inquiries/56`);
    await page.getByRole("button", { name: "요구 결과 정하기" }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByRole("combobox", { name: "처리 결과" }).click();
    await page.getByRole("option", { name: label, exact: true }).click();
    if (value === "REFUSED") await dialog.getByLabel("결과 사유 (필수)").fill("법정 제한 사유");
    const before = reads;
    await dialog.getByRole("button", { name: "저장", exact: true }).click();
    await expect(dialog).toHaveCount(0);
    expect(reads).toBeGreaterThan(before);
    await expect(page.locator("dt").filter({ hasText: /^결과$/ }).locator("+ dd")).toHaveText(label);
    expect(writes).toBe(1);
    // 서버의 후속 통지 완료 후 재조회해도 결정과 통지 일시가 함께 남는다.
    notifiedAt = "2026-12-26T11:01:00";
    await page.reload();
    await expect(page.locator("dt").filter({ hasText: /^결과$/ }).locator("+ dd")).toHaveText(label);
    await expect(page.locator("dt").filter({ hasText: /^결과 통지 일시$/ }).locator("+ dd")).not.toHaveText("아직 통지되지 않음");
    await expect(page.getByText("화면을 그리지 못했습니다")).toHaveCount(0);
  }
  expect(errors).toEqual([]);
});
