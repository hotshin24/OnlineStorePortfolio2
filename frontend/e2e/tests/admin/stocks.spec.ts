import { randomUUID } from "node:crypto";
import { type Page } from "@playwright/test";
import { browserNo } from "../../lib/admin";
import { dialog, expect, pickOption, test, choose } from "../../lib/adminFixtures";

// 관리자 05·06·11 재고 (IM-581~IM-592, IM-658~IM-663): 재고 목록·상세·엑셀, 현장 발견 → 실사 조정·조정 없음, 창고 이동, 세트 풀기·되묶기,
// 대사 실행, 기초 재고 입력·정정, 재고 등급 기준. 재고 행은 테스트·브라우저마다 다른 행을 쓴다 (Admin.pickStock).

const kst = (days = 0) => new Date(Date.now() + 9 * 3600_000 + days * 86400_000).toISOString().slice(0, 10);
const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};

test("재고 목록: 조건 검색·엑셀 다운로드·상세 이동", async ({ page }) => {
  await page.goto("/stocks");
  await pickOption(page.getByRole("combobox", { name: "창고" }), /이천/);
  await page.getByRole("checkbox", { name: "일반 주문 품절" }).check();
  await page.getByRole("button", { name: "검색" }).click();
  await expect(page).toHaveURL(/soldOut|orderable|=true/);
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "엑셀 다운로드" }).click();
  expect((await download).suggestedFilename()).toMatch(/\.xlsx$/);
  await page.locator("main table tbody a").first().click();
  await expect(page.getByRole("heading", { level: 2, name: "수불 원장" })).toBeVisible();
});

test("현장 발견 → 실사 조정: 정상 1 줄이고 예외는 조정 완료", async ({ page, admin, browserName }) => {
  const st = await admin.pickStock(0 * 3 + browserNo(browserName));
  await page.goto(`/stocks/${st.STOCK_ID}`);
  await page.getByRole("button", { name: "현장 발견 등록" }).click();
  await dialog(page, "현장 발견 등록").getByRole("textbox", { name: "발견 내용 (필수)" }).fill("선반에서 1장 모자람 (화면 테스트)");
  await ok(page, "현장 발견 등록", "등록");
  await page.goto(`/stock-exceptions?status=CHECKING`);
  await page.locator("main table tbody tr").filter({ hasText: st.SKU_NO }).first().getByRole("link").first().click();
  await page.getByRole("button", { name: "실사 조정" }).click();
  const d = dialog(page, "실사 조정");
  await d.getByLabel(/정상/).first().fill("-1");
  await choose(d.getByRole("combobox", { name: "세부 사유" }), { index: 1 });
  await d.getByRole("textbox", { name: /확인 내용/ }).fill("재고 실사로 1장 부족 확인");
  await ok(page, "실사 조정", "조정");
  await expect(page.getByRole("heading", { level: 1 })).toContainText("조정 완료");
});

// 근거: inv_content.py 7-7 A·8-8 후속 B — 조정 없음 종결은 예외에 확인 내용을 남기고 현재고를 바꾸지 않는다.
test("현장 발견 → 조정 없음으로 종결", async ({ page, admin, browserName }) => {
  const st = await admin.pickStock(1 * 3 + browserNo(browserName));
  const readStock = async () => (await admin.call<{ stock: Record<string, number> }>("GET", `/api/admin/stocks/${st.STOCK_ID}`)).stock;
  const before = await readStock();
  const finding = `종결 시험 ${randomUUID()}`;
  const created = await admin.call<{ stockExceptionId: number }>("POST", "/api/admin/stock-exceptions", { stockId: st.STOCK_ID, warehouseId: before.WAREHOUSE_ID, handlingCn: finding });
  const path = `/api/admin/stock-exceptions/${created.stockExceptionId}`;
  const read = () => admin.call<{ stockExceptionStatusCd: string; handlingCn: string; rowVer: number }>("GET", path);
  try {
    await page.goto(`/stock-exceptions/${created.stockExceptionId}`);
    await page.getByRole("button", { name: "조정 없음", exact: true }).click();
    const d = dialog(page, "조정 없음");
    await expect(d.getByRole("button", { name: "조정 없음", exact: true })).toBeDisabled();
    await d.getByRole("textbox", { name: /확인 내용/ }).fill("다시 세어 보니 맞음");
    await ok(page, "조정 없음", "조정 없음");
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("조정 없음");
    expect(await read()).toMatchObject({ stockExceptionStatusCd: "NO_ADJUSTMENT", handlingCn: expect.stringContaining("다시 세어 보니 맞음") });
    expect((await read()).handlingCn).toContain(finding);
    const after = await readStock();
    for (const key of ["NORMAL_QTY", "DEFECTIVE_QTY", "HOLD_QTY", "INSPECTION_PENDING_QTY"]) expect(after[key], key).toBe(before[key]);
  } finally {
    const current = await read();
    if (current.stockExceptionStatusCd === "CHECKING") await admin.call("POST", `${path}/no-adjustment`, { handlingCn: "시험 정리", rowVer: current.rowVer });
  }
});

// 근거: inv_content.py IC-438 B — 출발·양품 검수는 이동별 수량과 원장에 기록되고 시험 후 양 창고 수량을 복원한다.
test("창고 이동: 재고 상세에서 등록 → 출발 → 도착 검수 → 접수 종료", async ({ page, admin, browserName }) => {
  const st = await admin.pickStock(2 * 3 + browserNo(browserName));
  type Stock = { NORMAL_QTY: number; HOLD_QTY: number; DEFECTIVE_QTY: number; INSPECTION_PENDING_QTY: number };
  type Transfer = { TO_STOCK_ID: number; FROM_WAREHOUSE_ID: number; TO_WAREHOUSE_ID: number; TRANSFER_SHIPPED_QTY: number; RECEIVED_QTY: number; CLOSED_AT: string | null };
  const stock = async (id: number) => (await admin.call<{ stock: Stock }>("GET", `/api/admin/stocks/${id}`)).stock;
  const before = await stock(st.STOCK_ID);
  await page.goto(`/stocks/${st.STOCK_ID}`);
  await page.getByRole("button", { name: "창고 이동 등록" }).click();
  const r = dialog(page, "창고 이동 등록");
  await expect(r.getByRole("combobox", { name: "도착 창고" })).toContainText("BSN01");   // 다른 창고가 하나라 정해져 있음
  await r.getByLabel("예정 수량").fill("1");
  await r.getByLabel("도착 예정일").fill(kst(2));
  const created = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/admin/stock-transfers");
  await ok(page, "창고 이동 등록", "등록");
  const response = await created;
  expect(response.ok()).toBe(true);
  const transferId = String((await response.json()).inboundPlanId);
  expect(transferId).toMatch(/^\d+$/);
  await page.goto(`/stock-transfers/${transferId}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("출발 전");
  const readTransfer = async () => (await admin.call<{ transfer: Transfer }>("GET", `/api/admin/stock-transfers/${transferId}`)).transfer;
  const registered = await readTransfer();
  const destinationBefore = await stock(registered.TO_STOCK_ID);
  try {
    await page.getByRole("button", { name: "출발", exact: true }).click();
    await ok(page, "출발", "출발 확정");
    await page.getByRole("button", { name: "도착 검수" }).click();
    const a = dialog(page, "도착 검수");
    await a.getByLabel("양품").fill("1");
    await ok(page, "도착 검수", "검수 반영");
    await expect(page.getByRole("heading", { level: 1 })).toContainText("일부 입고");
    await page.getByRole("button", { name: "접수 종료" }).click();
    const c = dialog(page, "접수 종료");
    await c.getByRole("textbox").last().fill("예정 수량 모두 받음").catch(() => undefined);
    await ok(page, "접수 종료", "접수 종료");
    await expect(page.getByRole("heading", { level: 1 })).toContainText("완료");
    // 근거: inv_content.py 창고 이동(IC-438 B), C34-003 1항 — 이동 1개 출발·양품 입고는 이동별 수량과 원장에 남는다.
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("완료");
    const read = await admin.call<{ transfer: { TRANSFER_SHIPPED_QTY: number; RECEIVED_QTY: number; INSPECTED_NORMAL_QTY: number }; ledgers: { NORMAL_DELTA_QTY: number }[] }>("GET", `/api/admin/stock-transfers/${transferId}`);
    expect(read.transfer).toMatchObject({ TRANSFER_SHIPPED_QTY: 1, RECEIVED_QTY: 1, INSPECTED_NORMAL_QTY: 1 });
    expect(read.ledgers.some(x => Number(x.NORMAL_DELTA_QTY) === -1)).toBe(true);
    expect(read.ledgers.some(x => Number(x.NORMAL_DELTA_QTY) === 1)).toBe(true);
  } finally {
    const current = await readTransfer();
    if (current.TRANSFER_SHIPPED_QTY > 0) {
      const remaining = current.TRANSFER_SHIPPED_QTY - current.RECEIVED_QTY;
      if (remaining > 0) await admin.call("POST", `/api/admin/stock-transfers/${transferId}/arrivals`, { goodQty: remaining, defectiveQty: 0 }, { "Idempotency-Key": randomUUID() });
      if (!(await readTransfer()).CLOSED_AT) await admin.call("POST", `/api/admin/stock-transfers/${transferId}/close`, {});
      // 근거: inv_content.py IC-438 B·IC-474 A — 원장은 남기고 반대 방향의 정식 이동으로 공용 수량을 복원한다.
      const back = await admin.call<{ inboundPlanId: number }>("POST", "/api/admin/stock-transfers", {
        skuId: st.SKU_ID, fromWarehouseId: current.TO_WAREHOUSE_ID, toWarehouseId: current.FROM_WAREHOUSE_ID,
        plannedQty: current.TRANSFER_SHIPPED_QTY, plannedDt: kst(2),
      });
      await admin.call("POST", `/api/admin/stock-transfers/${back.inboundPlanId}/dispatch`, { shippedQty: current.TRANSFER_SHIPPED_QTY });
      await admin.call("POST", `/api/admin/stock-transfers/${back.inboundPlanId}/arrivals`, { goodQty: current.TRANSFER_SHIPPED_QTY, defectiveQty: 0 }, { "Idempotency-Key": randomUUID() });
      await admin.call("POST", `/api/admin/stock-transfers/${back.inboundPlanId}/close`, {});
    } else if (!current.CLOSED_AT) {
      await admin.call("POST", `/api/admin/stock-transfers/${transferId}/close`, {});
    }
    const origin = await stock(st.STOCK_ID), destination = await stock(registered.TO_STOCK_ID);
    for (const key of ["NORMAL_QTY", "HOLD_QTY", "DEFECTIVE_QTY", "INSPECTION_PENDING_QTY"] as const) {
      expect(origin[key], `출발 ${key}`).toBe(before[key]);
      expect(destination[key], `도착 ${key}`).toBe(destinationBefore[key]);
    }
  }
});

// 근거: inv_content.py IC-373 A·IC-377 B·IC-375 A — 세트 −1, 구성품 +구성수량이며 되묶으면 원래 수량으로 돌아온다.
test("세트 풀기 → 되묶기: 재고 증감과 재조회", async ({ page, admin, browserName }) => {
  type Row = { SKU_ID: number; STOCK_ID: number; NORMAL_QTY: number; COMPONENT_QTY: number; COMPONENT_SKU_ID: number };
  type Info = { set: Row; components: Row[]; maxBreakdownQty: number; maxAssemblyQty: number };
  const sets = await admin.call<{ SKU_ID: number }[]>("GET", "/api/admin/stocks/set-skus");
  const wh = 1;
  let skuId: number | undefined;
  for (let i = browserNo(browserName); i < sets.length; i += 3) {
    const info = await admin.call<Info>("GET", `/api/admin/stocks/set-skus/${sets[i].SKU_ID}?warehouseId=${wh}`);
    if (info.maxBreakdownQty > 0) { skuId = sets[i].SKU_ID; break; }
  }
  expect(skuId, "브라우저별 풀 수 있는 세트 필요").toBeTruthy();
  const read = () => admin.call<Info>("GET", `/api/admin/stocks/set-skus/${skuId}?warehouseId=${wh}`);
  const before = await read();
  const normal = async (id: number) => Number((await admin.call<{ stock: { NORMAL_QTY: number } }>("GET", `/api/admin/stocks/${id}`)).stock.NORMAL_QTY);
  const ids = [before.set.STOCK_ID, ...before.components.map(c => c.STOCK_ID)];
  const originals = await Promise.all(ids.map(normal));
  let broken = false, assembled = false;
  try {
    await page.goto("/set-conversions");
    await choose(page.getByRole("combobox", { name: "세트 SKU", exact: true }), String(skuId));
    await pickOption(page.getByRole("combobox", { name: "창고", exact: true }).first(), /ICH01/);
    await page.getByRole("textbox", { name: /^세트 수량/ }).fill("0");
    await expect(page.getByRole("button", { name: "풀기 실행" })).toBeDisabled();
    await page.getByRole("textbox", { name: /^세트 수량/ }).fill("1");
    const completed = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/admin/stocks/set-breakdowns");
    await page.getByRole("button", { name: "풀기 실행" }).click();
    expect((await completed).ok()).toBe(true); broken = true;
    await expect(page.getByRole("status").filter({ hasText: "1세트 풀기를 반영했습니다." })).toBeVisible();
    const after = await Promise.all(ids.map(normal));
    expect(after[0]).toBe(originals[0] - 1);
    for (let i = 0; i < before.components.length; i++) expect(after[i + 1]).toBe(originals[i + 1] + Number(before.components[i].COMPONENT_QTY));
    await page.reload();
    await choose(page.getByRole("combobox", { name: "세트 SKU", exact: true }), String(skuId));
    await page.getByRole("radio", { name: "되묶기", exact: true }).check();
    await page.getByRole("textbox", { name: /^세트 수량/ }).fill("1");
    const repacked = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/admin/stocks/set-assemblies");
    await page.getByRole("button", { name: "되묶기 실행", exact: true }).click();
    expect((await repacked).ok()).toBe(true); assembled = true;
    await expect(page.getByRole("status").filter({ hasText: "1세트 되묶기를 반영했습니다." })).toBeVisible();
  } finally {
    if (broken && !assembled) await admin.call("POST", "/api/admin/stocks/set-assemblies", { setSkuId: skuId, warehouseId: wh, setQty: 1 }, { "Idempotency-Key": randomUUID() });
    expect(await Promise.all(ids.map(normal))).toEqual(originals);
  }
  await page.reload();
  expect(await Promise.all(ids.map(normal))).toEqual(originals);
});

test("대사 실행·재고 예외 목록: 조건으로 거르기", async ({ page }) => {
  await page.goto("/stock-recon-runs");
  await expect(page.getByText(/목록 \d+건/)).toBeVisible();
  await page.goto("/stock-exceptions");
  await pickOption(page.getByRole("combobox", { name: "상태" }), /조정 완료/);
  await page.getByRole("button", { name: "검색" }).click();
  await expect(page).toHaveURL(/status=/);
});

test("기초 재고 입력 → 목록 → 정정", async ({ page, admin, browserName }) => {
  // 부산 보관 센터의 수량 0 행 중 테스트·브라우저마다 다른 SKU (기초 재고는 원장 없는 수량 0 행에만, IC-547 A)
  const st = await admin.pickStock(browserNo(browserName), { warehouseId: 2, minNormal: 0 }).catch(() => null);
  test.skip(!st, "부산 수량 0 행 없음");
  await page.goto("/opening-stocks/new");
  await pickOption(page.getByRole("combobox", { name: "창고" }), /BSN01/);
  await page.getByLabel("사유 설명").fill("화면 테스트 기초 재고");
  await page.getByLabel(/품번·SKU 번호 앞부분/).fill(st!.SKU_NO);
  await page.getByRole("button", { name: "찾기" }).click();
  const found = page.getByRole("row").filter({ has: page.getByRole("button", { name: "더하기" }) }).first();
  await expect(found).toContainText("입력 가능");
  await found.getByRole("button", { name: "더하기" }).click();
  await page.getByLabel(`${st!.SKU_NO} 정상`).fill("3");
  await page.getByRole("button", { name: "저장" }).click();
  await expect(page).toHaveURL(/opening-stocks(\?|$)/);
  const row = page.getByRole("row", { name: new RegExp(st!.SKU_NO) }).first();
  await row.getByRole("button", { name: "정정" }).click();
  const d = dialog(page, "정정");
  await d.getByLabel("새 정상 수량").fill("2");
  await d.getByRole("textbox", { name: "정정 이유 (필수)" }).fill("다시 세어 보니 2장");
  await ok(page, "정정", "정정");
});

// 근거: inv_content.py IC-315 A·IC-420 A — 미래 버전은 예약으로 저장되며 취소하면 현재 버전이 유지된다.
test("재고 등급 기준: 목록·상세, Chromium에서만 예약 취소 → 새 버전 발행", async ({ page, browserName, admin }) => {
  await page.goto("/stocks/grade-standards");
  await page.locator("main table tbody tr").first().click();
  await expect(page.getByRole("region", { name: "상세" }).or(page.getByLabel("상세"))).toBeVisible();
  test.skip(browserName !== "chromium", "등급 기준은 하나뿐이라 발행·취소는 한 브라우저에서만");
  await choose(page.getByRole("combobox", { name: "등급" }), "NONE");
  // 근거: inv_content.py IC-315 A·IC-420 A — 시작 전 버전은 취소할 수 있다. 갱신 중 DOM 대신 저장된 ID로 연다.
  const versions = await admin.call<{ gradeStandardId: number; versionStatus: string; applyStartDt: string }[]>("GET", "/api/admin/stock-grade-standards?grade=NONE");
  const scheduled = versions.find(v => v.versionStatus === "SCHEDULED");
  if (scheduled) {
    await page.goto(`/stocks/grade-standards?grade=NONE&id=${scheduled.gradeStandardId}`);
    await expect(page.getByRole("region", { name: "상세" })).toContainText("예약");
    await page.getByRole("button", { name: "시작 전 취소" }).click();
    const c = page.getByRole("dialog");
    await c.getByRole("textbox", { name: "취소 사유 (필수, 300자)" }).fill("화면 테스트 취소");
    await c.getByRole("button", { name: "취소하기" }).click();
    await expect(c).toBeHidden();
  }
  // IC-420 A: 취소한 시작일은 재사용하지 않는다. 앞 실행 기록과 겹치지 않는 날짜를 고른다.
  const usedDates = new Set(versions.map(v => v.applyStartDt));
  let dayOffset = 20;
  while (usedDates.has(kst(dayOffset))) dayOffset++;
  const issueDate = kst(dayOffset);
  await page.getByRole("button", { name: "등급 없음 새 버전 발행" }).click();
  const d = dialog(page, "등급 없음 새 버전 발행");
  await d.getByLabel("적용 시작일 (오늘 이후)").fill(issueDate);
  await choose(d.getByRole("combobox", { name: "개정 사유" }), { index: 1 });
  await pickOption(d.getByRole("combobox", { name: /요청 관리자/ }), /wh\./);   // 등급 기준 작성 권한은 물류 역할
  const issued = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/admin/stock-grade-standards");
  await ok(page, "등급 없음 새 버전 발행", "발행");
  // 근거: inv_content.py IC-315 A·IC-420 A — 미래 적용 버전은 예정 상태로 저장되며 입력한 기본값을 보존한다.
  const response = await issued;
  expect(response.ok()).toBe(true);
  const result = await response.json() as { gradeStandardId: number };
  const submitted = response.request().postDataJSON() as Record<string, unknown>;
  const path = `/api/admin/stock-grade-standards/${result.gradeStandardId}`;
  try {
    const saved = await admin.call<Record<string, unknown>>("GET", path);
    expect(saved.versionStatus).toBe("SCHEDULED");
    expect(saved.applyStartDt).toBe(issueDate);
    for (const key of ["safetyQty", "reorderQty", "storageSafetyQty", "storageReorderQty"])
      expect(saved[key], key).toBe(submitted[key]);
    await page.reload();
    await expect(page.getByRole("region", { name: "상세" })).toContainText(issueDate);
  } finally {
    await admin.call("POST", `${path}/cancel`, { reason: "화면 시험 예약 정리" });
    expect((await admin.call<{ versionStatus: string }>("GET", path)).versionStatus).toBe("CANCELED");
    // 근거: inv_content.py IC-420 A — 취소한 예약은 재조회·새로고침에도 취소 상태로 남는다.
    await page.goto(`/stocks/grade-standards?grade=NONE&id=${result.gradeStandardId}`);
    await page.reload();
    await expect(page.getByRole("region", { name: "상세" })).toContainText("취소");
    const after = await admin.call<{ gradeStandardId: number; versionStatus: string }[]>("GET", "/api/admin/stock-grade-standards?grade=NONE");
    expect(after.filter(v => v.versionStatus === "CURRENT").map(v => v.gradeStandardId)).toEqual(versions.filter(v => v.versionStatus === "CURRENT").map(v => v.gradeStandardId));
  }
});

// 근거: inv_content.py IC-89 A·T-6 B — 2→1 정정은 순차이 1장만 되돌리고 해제 뒤 정상·불량 수량은 원래대로다.
test("불량 전환 2장 → 원장 정정 1장 → 불량 해제 1장", async ({ page, admin, browserName }) => {
  const st = await admin.pickStock(8 * 3 + browserNo(browserName));
  await page.goto(`/stocks/${st.STOCK_ID}`);
  const read = async () => (await admin.call<{ stock: { NORMAL_QTY: number; DEFECTIVE_QTY: number } }>("GET", `/api/admin/stocks/${st.STOCK_ID}`)).stock;
  const readQty = async () => { const s = await read(); return { NORMAL_QTY: Number(s.NORMAL_QTY), DEFECTIVE_QTY: Number(s.DEFECTIVE_QTY) }; };
  type Ledger = { STOCK_LEDGER_ID: number; NORMAL_DELTA_QTY: number; DEFECTIVE_DELTA_QTY: number };
  const ledger = async () => (await admin.call<{ items: Ledger[] }>("GET", `/api/admin/stocks/${st.STOCK_ID}/ledger`)).items;
  const oldIds = new Set((await ledger()).map(x => x.STOCK_LEDGER_ID));
  const checkLedger = async (expected: number[][]) => {
    const rows = (await ledger()).filter(x => !oldIds.has(x.STOCK_LEDGER_ID));
    expect(rows.map(x => [Number(x.NORMAL_DELTA_QTY), Number(x.DEFECTIVE_DELTA_QTY)]).sort()).toEqual(expected.sort());
  };
  const before = await readQty();
  const qty = page.getByRole("region", { name: "수량" });
  await qty.getByRole("button", { name: "불량 전환" }).click();
  const t = dialog(page, "불량 전환");
  await t.getByRole("textbox", { name: /^수량/ }).fill("2");
  await choose(t.getByRole("combobox", { name: "불량 사유" }), { index: 1 });
  const note = `검수에서 얼룩 발견 ${randomUUID()}`;
  await t.getByRole("textbox", { name: /^사유 설명/ }).fill(note);
  const transferred = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === `/api/admin/stocks/${st.STOCK_ID}/defect-transfers`);
  await ok(page, "불량 전환", "불량 전환");
  const response = await transferred;
  expect(response.ok()).toBe(true);
  const moved = await response.json() as { stockLedgerId: number };
  let corrected = false, released = false;
  try {
    expect(await readQty()).toMatchObject({ NORMAL_QTY: Number(before.NORMAL_QTY) - 2, DEFECTIVE_QTY: Number(before.DEFECTIVE_QTY) + 2 });
    await expect(page.getByRole("status").filter({ hasText: "불량으로 옮겼습니다 (2장)" })).toBeVisible();
    // 수불 원장의 불량 전환 행을 1장으로 정정
    const row = page.getByRole("region", { name: "수불 원장" }).locator("tbody tr").filter({ hasText: "불량 전환" }).filter({ hasText: note });
    await row.getByRole("button", { name: "정정" }).click();
    const c = dialog(page, `원장 #${moved.stockLedgerId} 정정`);
    await expect(c.getByRole("textbox", { name: /^고칠 수량/ })).toHaveValue("2");
    await c.getByRole("textbox", { name: /^고칠 수량/ }).fill("1");
    await c.getByRole("textbox", { name: /^사유 설명/ }).fill("다시 세어 보니 1장 (화면 테스트)");
    await ok(page, /정정$/, "정정");
    corrected = true;
    await expect(page.getByRole("status").filter({ hasText: "2 → 1로 정정했습니다" })).toBeVisible();
    expect(await readQty()).toMatchObject({ NORMAL_QTY: Number(before.NORMAL_QTY) - 1, DEFECTIVE_QTY: Number(before.DEFECTIVE_QTY) + 1 });
    // 근거: inv_content.py T-6 B·IC-89 A — 원행, 반대행, 재기록을 모두 보존한다.
    await checkLedger([[-2, 2], [2, -2], [-1, 1]]);
    await qty.getByRole("button", { name: "불량 해제" }).click();
    const r = dialog(page, "불량 해제");
    await r.getByRole("textbox", { name: /^수량/ }).fill("1");
    await r.getByRole("textbox", { name: /^사유 설명/ }).fill("재검수 결과 정상 (화면 테스트)");
    await ok(page, "불량 해제", "불량 해제");
    released = true;
    await expect(page.getByRole("status").filter({ hasText: "정상으로 되돌렸습니다 (1장)" })).toBeVisible();
    await checkLedger([[-2, 2], [2, -2], [-1, 1], [1, -1]]);
    await page.reload();
    expect(await readQty()).toMatchObject(before);
  } finally {
    // 근거: IC-89 A — 실패 때도 이 시험이 옮긴 수량만 정식 해제로 복원한다.
    if (!released) await admin.call("POST", `/api/admin/stocks/${st.STOCK_ID}/defect-releases`, { qty: corrected ? 1 : 2, reasonNoteCn: "시험 수량 복원" }, { "Idempotency-Key": randomUUID() });
    expect(await readQty()).toMatchObject(before);
  }
});

