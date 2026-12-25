import { type Page } from "@playwright/test";
import { choose, dialog, expect, mdAdmin, test } from "../../lib/adminFixtures";

// 배송 사고의 승인을 실제 서버와 MySQL로 끝까지 (사고승인-1 B, DC-281 A): 덜 받고 끝내기를 화면으로 요청 → 다른 관리자가 승인 → 그때 사고가 끝난다.
type Acc = { accident: { accidentId: number; accidentStatusCd: string; rowVer: number }; remainingLimitAmt: number; approvals: { pending: { approvalRequestId: number } | null } };
const now = () => new Date(Date.now() + 9 * 3600_000 - 2_000).toISOString().slice(0, 19);
const box = (page: Page) => page.getByRole("region", { name: "요청 상세" });
const pdf = { name: "합의서.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n") };

test("배송 사고: 등록 → 청구 → 일부 받음 → 승인 요청 → 내 요청은 승인 못 함 → 다른 관리자의 승인으로 종결", async ({ page, shop, admin, browserName }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.ship(no);
  const w = (await admin.waybillsOf(no))[0].SHIPMENT_WAYBILL_ID;
  const base = "/api/admin/accidents/shipment";
  const { accidentId } = await admin.call<{ accidentId: number }>("POST", base, { waybillId: w, type: "TOTAL_LOSS", detection: "COURIER_NOTICE", detectedAt: now(), description: `시험 분실 ${browserName}`, responsibleAdminId: null, nextFollowupAt: null, recoveredDt: null, pastChecked: false });
  const read = () => admin.call<Acc>("GET", `${base}/${accidentId}`);
  const act = async (method: "POST" | "PUT", tail: string, body: object) => admin.call(method, `${base}/${accidentId}/${tail}`, { ...body, rowVersion: (await read()).accident.rowVer });
  await act("POST", "notification", { at: now() });
  await act("POST", "acceptance", { caseNo: "E2E-1", at: now() });
  const limit = (await read()).remainingLimitAmt, got = Math.floor(limit / 2);
  await act("POST", "claim", { amount: limit, at: now(), expectedMethodCd: null });
  await act("POST", "decision", { decisionCd: "APPROVED_PARTIAL", approvedAmt: got, rejectionReason: null, at: now() });
  await act("PUT", "received", { totalAmt: got, at: now() });

  // 다른 최고 관리자가 승인해야 한다. 시험 DB의 김하늘에게 최고 관리자 역할을 잠시 준다
  const md = (await admin.call<{ adminUserId: number; loginId: string }[]>("GET", "/api/admin/admin-users")).find((a) => a.loginId === "md.kim")!.adminUserId;
  const { roles } = await admin.call<{ roles: { adminRoleId: number; roleCd: string }[] }>("GET", "/api/admin/admin-users/options");
  const role = await admin.call<{ id: number }>("POST", `/api/admin/admin-users/${md}/roles`, { adminRoleId: roles.find((r) => r.roleCd === "SUPER_ADMIN")!.adminRoleId, reasonCd: "TEMPORARY_DUTY", reasonCn: "배송 사고 승인 화면 테스트" });
  const second = await mdAdmin();
  try {
    await page.goto(`/delivery-accidents/shipment/${accidentId}`);
    await page.getByRole("button", { name: "끝내기", exact: true }).click();
    const d = dialog(page, "끝내기");
    await choose(d.getByRole("combobox", { name: "끝내는 까닭 (필수)" }), "SETTLEMENT_CONFIRMED");
    await d.getByRole("textbox", { name: /^요청 사유/ }).fill("시험: 절반만 인정받음");
    await d.getByLabel("증빙 파일").setInputFiles(pdf);
    await d.getByRole("button", { name: "승인 요청", exact: true }).click();
    await expect(page.getByText("승인을 요청했습니다.")).toBeVisible();
    const before = await read();
    expect(before.accident.accidentStatusCd, "요청만으로 끝나지 않는다").toBe("COMPENSATION_DECIDED");
    const id = before.approvals.pending!.approvalRequestId;

    await page.getByRole("link", { name: "사고 승인에서 보기" }).click();
    await expect(box(page)).toContainText("시험: 절반만 인정받음");
    await expect(box(page)).toContainText("승인액을 모두 받음");
    await expect(box(page).getByRole("button", { name: "승인", exact: true }), "내가 요청한 것").toBeDisabled();
    const down = page.waitForEvent("download");
    await box(page).getByRole("button", { name: "증빙 1 받기" }).click();
    expect((await down).suggestedFilename()).toMatch(/\.pdf$/);
    await page.screenshot({ path: `test-results/accident-approval-${browserName}.png`, fullPage: true });
    const { request } = await admin.call<{ request: { ROW_VER: number } }>("GET", `/api/admin/accident-approvals/${id}`);
    await expect(admin.call("POST", `/api/admin/accident-approvals/${id}/approve`, { reason: null, rowVersion: request.ROW_VER }), "단추를 지나 직접 불러도 서버가 막는다").rejects.toThrow();

    const r = await second.call<{ statusCd: string }>("POST", `/api/admin/accident-approvals/${id}/approve`, { reason: "시험 승인", rowVersion: request.ROW_VER });
    expect(r.statusCd).toBe("APPROVED");
    expect((await read()).accident.accidentStatusCd).toBe("CLOSED");
    await page.reload();
    await expect(box(page)).toContainText("시험 승인");
    await expect(box(page).getByRole("button", { name: "승인", exact: true })).toHaveCount(0);
    await page.goto(`/delivery-accidents/shipment/${accidentId}`);
    await expect(page.getByRole("region", { name: "상태 이력 표" })).toContainText("덜 받기로 승인");
    await expect(page.getByRole("region", { name: "상태 이력 표" }).getByRole("link", { name: "요청 보기" })).toHaveAttribute("href", new RegExp(`id=${id}$`));
    await page.screenshot({ path: `test-results/accident-closed-${browserName}.png`, fullPage: true });
  } finally {
    await second.close();
    await admin.call("POST", `/api/admin/admin-users/${md}/roles/${role.id}/revoke`, { revocationReasonCd: "DUTY_CHANGED", reasonCd: "TEMPORARY_DUTY", reasonCn: "배송 사고 승인 화면 테스트 끝" });
  }
});
