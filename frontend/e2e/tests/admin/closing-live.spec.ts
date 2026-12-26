import { test, expect, dialog, secondAdmin } from "../../lib/adminFixtures";
import type { ClosingDetail } from "../../../admin/src/lib/settlement";

// C38-028 인계용 미실행 초안: frontend/에 옮겨 공통 fixture와 함께 검증해야 한다.
// 정책: inv_content.py IC-264~266, IC-528; stl_content.py WC-472~473.
// 브라우저/서버 실행은 하지 않음. 회계 전송·정산 결산 확정 요청은 만들지 않는다.
// C38 전용 월과 1번의 마감 허가가 모두 있을 때만 변경 시험을 선택한다.
const stockYm = process.env.C38_STOCK_YM;
const settlementYm = process.env.C38_SETTLEMENT_YM;
const approved = process.env.C38_CLOSING_APPROVED === "C38-028";

test("F080 전용 월 가마감 → 월 마감 → 새로고침·원장 집계 재조회", async ({ page, admin }) => {
  test.skip(!approved || !stockYm, "1번 마감 허가와 새 전용 월 필요; 기존 월 자동 선택 금지");
  expect(stockYm).toMatch(/^\d{6}$/);
  type Row = { closingYm: string; monthlyClosingStatusCd: string; closedAt: string | null; closedLedgerRowCnt: number | null; closedLedgerNetQty: number | null };
  const read = async () => (await admin.call<Row[]>("GET", "/api/admin/stock-closings")).find(x => x.closingYm === stockYm)!;
  expect((await read()).monthlyClosingStatusCd).toBe("OPEN");
  await page.goto("/stock-closings");
  await page.getByRole("button", { name: stockYm!, exact: true }).click();
  for (const [button, status] of [["가마감", "PRE_CLOSED"], ["월 마감", "CLOSED"]]) {
    await page.getByRole("button", { name: button, exact: true }).click();
    const d = dialog(page, `${stockYm} ${button}`);
    if (button === "월 마감") await d.getByLabel("처리 사유", { exact: true }).fill("38-C38-028 전용 월 검증");
    await d.getByLabel("대상 월과 처리 내용을 확인했습니다.").check();
    await d.getByRole("button", { name: "확인 처리", exact: true }).click();
    await expect(d).toBeHidden();
    await expect.poll(async () => (await read()).monthlyClosingStatusCd).toBe(status);
    await page.reload();
    await page.getByRole("button", { name: stockYm!, exact: true }).click();
    await expect(page.getByRole("heading", { name: `${stockYm} · ${button === "가마감" ? "가마감" : "마감"}`, exact: true })).toBeVisible();
  }
  const saved = await read();
  expect(saved.closedAt).toBeTruthy();
  expect(saved.closedLedgerRowCnt).not.toBeNull();
  expect(saved.closedLedgerNetQty).not.toBeNull();
  // 집계의 정확한 수량·원장·상태 이력은 별도 승인 fixture manifest와 대조해야 한다.
  // 재고 FINALIZED 전이는 정산 FINALIZED인 전용 월을 공급받은 뒤 추가한다.
});

test("F099 다른 작성자 가마감 → 화면 마감 → 취소 → 잔액·분개·이력 재조회", async ({ page, admin }) => {
  test.skip(!approved || !settlementYm, "1번 마감 허가와 새 전용 월 필요");
  expect(settlementYm).toMatch(/^\d{4}-\d{2}$/);
  const path = `/api/admin/settlement-closings/${settlementYm}`;
  const read = () => admin.call<ClosingDetail>("GET", path);
  const writer = await secondAdmin();
  try {
    const a = await admin.call<{ adminUserId: number }>("GET", "/api/admin/me");
    const b = await writer.call<typeof a>("GET", "/api/admin/me");
    expect(a.adminUserId).not.toBe(b.adminUserId);
    // 마감된 달이면 화면에서 마감을 취소해 가마감으로 되돌린 뒤 시작한다(취소도 이 시험이 보는 처리).
    if ((await read()).settlementClosingStatusCd === "CLOSED") {
      await page.goto(`/settlement-closings/${settlementYm}`);
      await page.getByRole("button", { name: "마감 취소", exact: true }).click();
      const undo = dialog(page, / 마감 취소$/);
      await undo.getByLabel("취소하는 까닭 (필수)").fill("38-C38-028 다시 마감 준비");
      await undo.getByRole("button", { name: "마감 취소", exact: true }).click();
      await expect.poll(async () => (await read()).settlementClosingStatusCd).toBe("PRE_CLOSED");
    }
    const before = await read();
    // 이미 가마감된 달이면 마감부터 한다. 서버는 PRE_CLOSED를 다시 가마감하지 않는다(409). 작성자와 마감자는 늘 다른 사람이다.
    expect(["OPEN", "PRE_CLOSED"]).toContain(before.settlementClosingStatusCd);
    if (before.settlementClosingStatusCd === "OPEN") await writer.call("POST", `${path}/pre-close`, { rowVer: before.rowVer });
    const prepared = await read();
    expect(prepared.settlementClosingStatusCd).toBe("PRE_CLOSED");
    expect(prepared.debitTotalAmt).toBe(prepared.creditTotalAmt);
    await page.goto(`/settlement-closings/${settlementYm}`);
    await page.getByRole("button", { name: "마감", exact: true }).click();
    const d = dialog(page, / 마감$/);
    if (prepared.checks.some(x => x.levelCd === "MEMO"))
      await d.getByLabel("남은 것이 있는 채 마감하는 까닭 (필수)").fill("38-C38-028 차이 추적");
    await d.getByRole("button", { name: "마감", exact: true }).click();
    await expect(d).toBeHidden();
    await expect.poll(async () => (await read()).settlementClosingStatusCd).toBe("CLOSED");
    const saved = await read();
    expect(saved.balances).toEqual(prepared.balances);
    expect(saved.journals).toEqual(prepared.journals);
    expect(saved.history.filter(x => x.afterStatusCd === "CLOSED")).toHaveLength(prepared.history.filter(x => x.afterStatusCd === "CLOSED").length + 1);
    await page.reload();
    await expect(page.locator("main")).toContainText("마감");
    expect((await read()).rowVer).toBe(saved.rowVer);
    await page.getByRole("button", { name: "마감 취소", exact: true }).click();
    const cancel = dialog(page, / 마감 취소$/);
    await cancel.getByLabel("취소하는 까닭 (필수)").fill("38-C38-028 전용 월 취소 확인");
    await cancel.getByRole("button", { name: "마감 취소", exact: true }).click();
    await expect(cancel).toBeHidden();
    await expect.poll(async () => (await read()).settlementClosingStatusCd).toBe("PRE_CLOSED");
    const cancelled = await read();
    expect(cancelled.closeCancelCnt).toBe(saved.closeCancelCnt + 1);
    expect(cancelled.balances).toEqual(saved.balances);
    expect(cancelled.journals).toEqual(saved.journals);
    expect(cancelled.history).toHaveLength(saved.history.length + 1);
    expect(cancelled.history.filter(x => x.beforeStatusCd === "CLOSED" && x.afterStatusCd === "PRE_CLOSED"))
      .toHaveLength(saved.history.filter(x => x.beforeStatusCd === "CLOSED" && x.afterStatusCd === "PRE_CLOSED").length + 1);
    await page.reload();
    expect(await read()).toEqual(cancelled);
  } finally { await writer.close(); }
});

test("F099 회계 검토 전 전용 월은 확정 단추 잠김·재조회 불변", async ({ page, admin }) => {
  test.skip(!settlementYm, "읽기 전용 검증도 지정 전용 월 필요");
  const path = `/api/admin/settlement-closings/${settlementYm}`;
  const before = await admin.call<ClosingDetail>("GET", path);
  expect(before.accountingReviewedYn).not.toBe("Y");
  await page.goto(`/settlement-closings/${settlementYm}`);
  await expect(page.locator("main")).toContainText("회계 검토 전, 제출 금지");
  await expect(page.getByRole("button", { name: "결산 확정", exact: true })).toBeDisabled();
  await expect(page.getByRole("button", { name: "회계에 넘김", exact: true })).toBeDisabled();
  await page.reload();
  expect(await admin.call<ClosingDetail>("GET", path)).toEqual(before);
});

// 정산 선행 확정을 시험에서 만들지 않는다. 1번이 제공한 별도 CLOSED 전용 월만 쓴다.
test("F080 선행 정산 확정 월의 재고 확정 → 원장 스냅샷 보존·재조회", async ({ page, admin }) => {
  const ym = process.env.C38_FINALIZE_YM;
  test.skip(!approved || !ym, "1번 허가와 별도 CLOSED 전용 월 필요");
  expect(ym).toMatch(/^\d{6}$/);
  type Stock = { closingYm: string; monthlyClosingStatusCd: string; finalizedAt: string | null; finalizedByAdminUserId: number | null; closedLedgerRowCnt: number | null; closedLedgerNetQty: number | null };
  const read = async () => (await admin.call<Stock[]>("GET", "/api/admin/stock-closings")).find(x => x.closingYm === ym)!;
  const settlement = await admin.call<ClosingDetail>("GET", `/api/admin/settlement-closings/${ym!.slice(0, 4)}-${ym!.slice(4)}`);
  expect(settlement.settlementClosingStatusCd).toBe("FINALIZED");
  const before = await read();
  expect(before.monthlyClosingStatusCd).toBe("CLOSED");
  expect(before.closedLedgerRowCnt).not.toBeNull();
  expect(before.closedLedgerNetQty).not.toBeNull();
  await page.goto("/stock-closings");
  await page.getByRole("button", { name: ym!, exact: true }).click();
  await page.getByRole("button", { name: "재고 결산 확정", exact: true }).click();
  const d = dialog(page, `${ym} 재고 결산 확정`);
  await d.getByLabel("대상 월과 처리 내용을 확인했습니다.").check();
  await d.getByRole("button", { name: "확인 처리", exact: true }).click();
  await expect(d).toBeHidden();
  await expect.poll(async () => (await read()).monthlyClosingStatusCd).toBe("FINALIZED");
  const saved = await read();
  expect(saved.finalizedAt).toBeTruthy();
  expect(saved.finalizedByAdminUserId).toBe((await admin.call<{ adminUserId: number }>("GET", "/api/admin/me")).adminUserId);
  expect(saved.closedLedgerRowCnt).toBe(before.closedLedgerRowCnt);
  expect(saved.closedLedgerNetQty).toBe(before.closedLedgerNetQty);
  await page.reload();
  await page.getByRole("button", { name: ym!, exact: true }).click();
  await expect(page.getByRole("heading", { name: `${ym} · 결산 확정`, exact: true })).toBeVisible();
  expect(await read()).toEqual(saved);
});

// 파기를 새로 실행하지 않고 1번이 별도 사본에서 만든 실행 결과만 확인한다.
// SUCCEEDED와 건수는 자료 삭제·개인정보 NULL·관련 자료 보존의 증명이 아니다.
for (const [jobCd, variable] of [["ORD_TEN_YEAR_PURGE", "C38_TEN_YEAR_RUN_ID"], ["ORD_PII_PURGE", "C38_PII_RUN_ID"]]) {
  test(`F100 ${jobCd} 지정 실행 결과 → 화면 새로고침·재조회`, async ({ page, admin }) => {
    const id = process.env[variable];
    test.skip(!id, "1번이 제공한 전용 파기 실행 번호 필요");
    expect(id).toMatch(/^[1-9]\d*$/);
    const path = `/api/admin/batch-runs/${id}`;
    type Run = { batchRunId: number; jobCd: string; batchRunStatusCd: string; targetCnt: number; successCnt: number; failureCnt: number; skipCnt: number; resultSummaryJson: string | null; endedAt: string | null };
    const before = await admin.call<Run>("GET", path);
    expect(before.jobCd).toBe(jobCd);
    expect(before.batchRunStatusCd).toBe("SUCCEEDED");
    expect(before.failureCnt).toBe(0);
    expect(before.targetCnt).toBeGreaterThan(0);
    expect(before.successCnt).toBeGreaterThan(0);
    expect(before.endedAt).toBeTruthy();
    await page.goto(`/batches/runs/${id}`);
    await expect(page.getByRole("heading", { level: 1 })).toContainText(`실행 #${id}`);
    await expect(page.locator("main")).toContainText(jobCd);
    await expect(page.locator("main")).toContainText(`대상 ${before.targetCnt} · 성공 ${before.successCnt} · 실패 ${before.failureCnt} · 건너뜀 ${before.skipCnt}`);
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText(`실행 #${id}`);
    expect(await admin.call<Run>("GET", path)).toEqual(before);
  });
}
