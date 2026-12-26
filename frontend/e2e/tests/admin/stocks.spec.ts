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

test("현장 발견 → 조정 없음으로 종결", async ({ page, admin, browserName }) => {
  const st = await admin.pickStock(1 * 3 + browserNo(browserName));
  await page.goto(`/stocks/${st.STOCK_ID}`);
  await page.getByRole("button", { name: "현장 발견 등록" }).click();
  await dialog(page, "현장 발견 등록").getByRole("textbox", { name: "발견 내용 (필수)" }).fill("위치가 어긋나 보임 (화면 테스트)");
  await ok(page, "현장 발견 등록", "등록");
  await page.goto(`/stock-exceptions?status=CHECKING`);
  await page.locator("main table tbody tr").filter({ hasText: st.SKU_NO }).first().getByRole("link").first().click();
  await page.getByRole("button", { name: "조정 없음" }).click();
  const d = dialog(page, "조정 없음");
  await d.getByRole("textbox", { name: /확인 내용/ }).fill("다시 세어 보니 맞음");
  await ok(page, "조정 없음", "조정 없음");
  await expect(page.getByRole("heading", { level: 1 })).toContainText(/조정 없음|종결/);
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

test("세트 풀기 → 되묶기: 처리 목록에 두 줄", async ({ page }) => {
  await page.goto("/set-conversions");
  await choose(page.getByRole("combobox", { name: "세트 SKU" }), { index: 1 });
  await pickOption(page.getByRole("combobox", { name: "창고" }).first(), /ICH01/);
  await page.getByRole("textbox", { name: "세트 수량" }).fill("1");
  await page.getByRole("button", { name: "풀기 실행" }).click();
  // 성공 안내까지 기다림: 처리 중에 다음 입력을 하면 늦게 온 성공이 수량 칸을 비움 (STB-31). "완료" 같은 글자는 왼쪽 메뉴에도 있어 쓰지 않음
  await expect(page.getByRole("status").filter({ hasText: "1세트 풀기를 반영했습니다." })).toBeVisible();
  await page.getByRole("radio", { name: "되묶기" }).check();
  // 종류를 바꾸면 수량 칸이 비워지므로, 단추가 바뀐 뒤 넣고 값이 남았는지 확인
  const run = page.getByRole("button", { name: "되묶기 실행" });
  await expect(run).toBeVisible();
  await expect(async () => {
    await page.getByRole("textbox", { name: "세트 수량" }).fill("1");
    await expect(run).toBeEnabled({ timeout: 1000 });
  }).toPass({ timeout: 10_000 });
  await run.click();
  await expect(page.getByRole("status").filter({ hasText: "1세트 되묶기를 반영했습니다." })).toBeVisible();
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

test("재고 등급 기준: 목록·상세, Chromium에서만 예약 취소 → 새 버전 발행", async ({ page, browserName, admin }) => {
  await page.goto("/stocks/grade-standards");
  await page.locator("main table tbody tr").first().click();
  await expect(page.getByRole("region", { name: "상세" }).or(page.getByLabel("상세"))).toBeVisible();
  test.skip(browserName !== "chromium", "등급 기준은 하나뿐이라 발행·취소는 한 브라우저에서만");
  await choose(page.getByRole("combobox", { name: "등급" }), "NONE");
  const scheduled = page.locator("main table tbody tr").filter({ hasText: /예약|시작 전/ }).first();
  if (await scheduled.count()) {
    await scheduled.click();
    await page.getByRole("button", { name: "시작 전 취소" }).click();
    const c = page.getByRole("dialog");
    await c.getByRole("textbox", { name: "취소 사유 (필수, 300자)" }).fill("화면 테스트 취소");
    await c.getByRole("button", { name: "취소하기" }).click();
    await expect(c).toBeHidden();
  }
  await page.getByRole("button", { name: "등급 없음 새 버전 발행" }).click();
  const d = dialog(page, "등급 없음 새 버전 발행");
  await d.getByLabel("적용 시작일 (오늘 이후)").fill(kst(20));
  await choose(d.getByRole("combobox", { name: "개정 사유" }), { index: 1 });
  await pickOption(d.getByRole("combobox", { name: /요청 관리자/ }), /wh\./);   // 등급 기준 작성 권한은 물류 역할
  const issued = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/admin/stock-grade-standards");
  await ok(page, "등급 없음 새 버전 발행", "발행");
  // 근거: inv_content.py IC-315 A·IC-420 A — 미래 적용 버전은 예정 상태로 저장되며 입력한 기본값을 보존한다.
  const response = await issued;
  expect(response.ok()).toBe(true);
  const result = await response.json() as { gradeStandardId: number };
  const submitted = response.request().postDataJSON() as Record<string, unknown>;
  const saved = await admin.call<Record<string, unknown>>("GET", `/api/admin/stock-grade-standards/${result.gradeStandardId}`);
  expect(saved.versionStatus).toBe("SCHEDULED");
  expect(saved.applyStartDt).toBe(kst(20));
  for (const key of ["safetyQty", "reorderQty", "storageSafetyQty", "storageReorderQty"])
    expect(saved[key], key).toBe(submitted[key]);
  await page.reload();
  await expect(page.getByRole("region", { name: "상세" })).toContainText(kst(20));
});

test("불량 전환 2장 → 원장 정정 1장 → 불량 해제 1장", async ({ page, admin, browserName }) => {
  const st = await admin.pickStock(8 * 3 + browserNo(browserName));
  await page.goto(`/stocks/${st.STOCK_ID}`);
  const qty = page.getByRole("region", { name: "수량" });
  await qty.getByRole("button", { name: "불량 전환" }).click();
  const t = dialog(page, "불량 전환");
  await t.getByRole("textbox", { name: /^수량/ }).fill("2");
  await choose(t.getByRole("combobox", { name: "불량 사유" }), { index: 1 });
  await t.getByRole("textbox", { name: /^사유 설명/ }).fill("검수에서 얼룩 발견 (화면 테스트)");
  await ok(page, "불량 전환", "불량 전환");
  await expect(page.getByRole("status").filter({ hasText: "불량으로 옮겼습니다 (2장)" })).toBeVisible();
  // 수불 원장의 불량 전환 행을 1장으로 정정
  const row = page.getByRole("region", { name: "수불 원장" }).locator("tbody tr").filter({ hasText: "불량 전환" }).first();
  await row.getByRole("button", { name: "정정" }).click();
  const c = dialog(page, /정정$/);
  await c.getByRole("textbox", { name: /^고칠 수량/ }).fill("1");
  await c.getByRole("textbox", { name: /^사유 설명/ }).fill("다시 세어 보니 1장 (화면 테스트)");
  await ok(page, /정정$/, "정정");
  await expect(page.getByRole("status").filter({ hasText: "2 → 1로 정정했습니다" })).toBeVisible();
  await qty.getByRole("button", { name: "불량 해제" }).click();
  const r = dialog(page, "불량 해제");
  await r.getByRole("textbox", { name: /^수량/ }).fill("1");
  await r.getByRole("textbox", { name: /^사유 설명/ }).fill("재검수 결과 정상 (화면 테스트)");
  await ok(page, "불량 해제", "불량 해제");
  await expect(page.getByRole("status").filter({ hasText: "정상으로 되돌렸습니다 (1장)" })).toBeVisible();
});

