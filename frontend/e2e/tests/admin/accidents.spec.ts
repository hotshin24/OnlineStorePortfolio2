import { type Page } from "@playwright/test";
import { choose, dialog, expect, secondAdmin, test } from "../../lib/adminFixtures";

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

  const second = await secondAdmin();   // 다른 최고 관리자가 해야 하는 처리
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

    // 근거: 사고승인-1 B·DC-281 A — 자기 승인 거절은 요청과 사고를 바꾸지 않는다.
    const denied = await read();
    expect(denied.accident.accidentStatusCd).toBe(before.accident.accidentStatusCd);
    expect(denied.accident.rowVer).toBe(before.accident.rowVer);
    expect(denied.approvals.pending?.approvalRequestId).toBe(id);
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
  }
});

test("배송 사고: 청구액 낮추기의 반려·철회·무효·승인, 청구 철회, 배상금 돌려주기, 다시 청구", async ({ page, shop, admin }) => {
  test.setTimeout(300_000);
  const no = await shop.order();
  await admin.ship(no);
  const w = (await admin.waybillsOf(no))[0].SHIPMENT_WAYBILL_ID;
  const base = "/api/admin/accidents/shipment";
  type Full = Acc & { accident: Acc["accident"] & { compensationClaimAmt: number | null }; approvals: { repaidAmt: number } };
  const read = (id: number) => admin.call<Full>("GET", `${base}/${id}`);
  const act = async (id: number, method: "POST" | "PUT", tail: string, body: object) => admin.call(method, `${base}/${id}${tail}`, { ...body, rowVersion: (await read(id)).accident.rowVer });
  const register = async (pastChecked: boolean) => {
    const { accidentId: id } = await admin.call<{ accidentId: number }>("POST", base, { waybillId: w, type: "TOTAL_LOSS", detection: "COURIER_NOTICE", detectedAt: now(), description: "시험 분실", responsibleAdminId: null, nextFollowupAt: null, recoveredDt: null, pastChecked });
    await act(id, "POST", "/notification", { at: now() });
    await act(id, "POST", "/acceptance", { caseNo: "E2E-2", at: now() });
    return id;
  };
  const second = await secondAdmin();
  /** 화면에서 창을 열어 요청하고 요청 번호를 돌려준다 */
  const ask = async (id: number, button: string, title: string, fill: (d: ReturnType<typeof dialog>) => Promise<void>) => {
    await page.goto(`/delivery-accidents/shipment/${id}`);
    await page.getByRole("button", { name: button, exact: true }).click();
    const d = dialog(page, title);
    await fill(d);
    await d.getByRole("textbox", { name: /^요청 사유/ }).fill("시험 요청");
    await d.getByLabel("증빙 파일").setInputFiles(pdf);
    await d.getByRole("button", { name: "승인 요청", exact: true }).click();
    await expect(page.getByText("승인을 요청했습니다.")).toBeVisible();
    return (await read(id)).approvals.pending!.approvalRequestId;
  };
  const decide = async (id: number, step: "approve" | "reject", reason: string | null) => {
    const { request } = await second.call<{ request: { ROW_VER: number } }>("GET", `/api/admin/accident-approvals/${id}`);
    return (await second.call<{ statusCd: string }>("POST", `/api/admin/accident-approvals/${id}/${step}`, { reason, rowVersion: request.ROW_VER })).statusCd;
  };
  const shows = async (id: number, text: string) => {
    await page.goto(`/delivery-accidents/approvals?id=${id}`);
    await expect(box(page)).toContainText(text);
  };
  try {
    const a = await register(false), limit = (await read(a)).remainingLimitAmt, half = Math.floor(limit / 2);
    await act(a, "POST", "/claim", { amount: limit, at: now(), expectedMethodCd: null });
    const lower = () => ask(a, "청구액 고치기", "청구액 고치기", (d) => d.getByRole("textbox", { name: /^새 청구액/ }).fill(String(half)));

    const r1 = await lower();
    expect(await decide(r1, "reject", "시험 반려 까닭")).toBe("REJECTED");
    await shows(r1, "시험 반려 까닭");
    const r2 = await lower();
    await shows(r2, "대기");
    await box(page).getByRole("button", { name: "요청 철회" }).click();
    await dialog(page, "요청 철회").getByRole("button", { name: "철회", exact: true }).click();
    await expect(page.getByText("요청을 거뒀습니다.")).toBeVisible();
    const r3 = await lower();
    await act(a, "PUT", "", { description: "요청 뒤 바뀜", responsibleAdminId: null, nextFollowupAt: null });
    await shows(r3, "승인하면 무효가 되고 다시 요청해야 합니다.");
    expect(await decide(r3, "approve", null), "그사이 바뀐 사고").toBe("INVALIDATED");
    expect((await read(a)).accident.compensationClaimAmt, "반려, 철회, 무효로는 금액이 바뀌지 않는다").toBe(limit);
    expect(await decide(await lower(), "approve", null)).toBe("APPROVED");
    expect((await read(a)).accident.compensationClaimAmt).toBe(half);
    // 승인받아 낮춘 뒤 다시 올리는 것은 승인 없이 화면에서 바로 저장된다 (D23-57). 전에 가장 크게 청구한 금액보다 적어도 마찬가지다
    await page.goto(`/delivery-accidents/shipment/${a}`);
    await page.getByRole("button", { name: "청구액 고치기", exact: true }).click();
    await dialog(page, "청구액 고치기").getByRole("textbox", { name: /^새 청구액/ }).fill(String(half + 1));
    // 근거: D23-57 — 증액 저장이 커밋된 뒤 읽어야 하며 고정 안내 문구는 완료 신호가 아니다.
    const savedClaim = page.waitForResponse(r => r.request().method() === "PUT" && new URL(r.url()).pathname === `${base}/${a}/claim`);
    await dialog(page, "청구액 고치기").getByRole("button", { name: "저장", exact: true }).click();
    expect((await savedClaim).ok()).toBe(true);
    await expect(dialog(page, "청구액 고치기")).toBeHidden();
    expect((await read(a)).accident.compensationClaimAmt).toBe(half + 1);

    const r5 = await ask(a, "끝내기", "끝내기", (d) => choose(d.getByRole("combobox", { name: "끝내는 까닭 (필수)" }), "CLAIM_WITHDRAWN"));
    await shows(r5, "청구 철회");
    expect(await decide(r5, "approve", null)).toBe("APPROVED");
    expect((await read(a)).accident.accidentStatusCd).toBe("CLOSED");

    // 절반을 청구해 모두 받고 끝낸 사고: 승인 없이 끝나고, 상품을 되찾으면 돌려줄 금액을 정한다
    const b = await register(false);
    await act(b, "POST", "/claim", { amount: half, at: now(), expectedMethodCd: null });
    await act(b, "POST", "/decision", { decisionCd: "APPROVED_FULL", approvedAmt: half, rejectionReason: null, at: now() });
    await act(b, "PUT", "/received", { totalAmt: half, at: now() });
    await act(b, "POST", "/close", { reasonCd: "SETTLEMENT_CONFIRMED", reasonDesc: "시험" });
    const r6 = await ask(b, "되찾은 상품: 배상금 돌려주기 요청", "배상금 돌려주기 요청", async (d) => {
      await d.getByLabel(/^상품을 되찾은 날/).fill(now().slice(0, 10));
      await d.getByRole("textbox", { name: /^되찾은 상품의 상태/ }).fill("새것과 같음");
      await d.getByRole("textbox", { name: /^돌려줄 금액/ }).fill("1000");
    });
    expect(await decide(r6, "approve", null)).toBe("APPROVED");
    expect((await read(b)).approvals.repaidAmt).toBe(1000);

    // 이미 배상받은 박스의 다음 사고는 청구에도 승인이 든다
    const c = await register(true), rest = (await read(c)).remainingLimitAmt;
    const r7 = await ask(c, "배상 청구", "배상 청구", (d) => d.getByRole("textbox", { name: /^청구액/ }).fill(String(rest)));
    expect((await read(c)).accident.accidentStatusCd, "승인 전에는 청구가 아니다").toBe("COURIER_ACCEPTED");
    await shows(r7, "앞서 배상받은 사고");
    expect(await decide(r7, "approve", null)).toBe("APPROVED");
    expect((await read(c)).accident.accidentStatusCd).toBe("COMPENSATION_CLAIMED");
  } finally {
    await second.close();
  }
});
