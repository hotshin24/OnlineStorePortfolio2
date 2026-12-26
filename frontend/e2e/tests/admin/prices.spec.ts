import { type Page } from "@playwright/test";
import { readFileSync } from "node:fs";
import { browserNo, pickStyle } from "../../lib/admin";
import { dialog, expect, mdAdmin, pickOption, planAdmin, raiseLimit, test } from "../../lib/adminFixtures";

// 관리자 09·21 가격 변경 요청·결재 (IM-626~IM-631, IM-782~IM-786): 목록·조건·상세, 새 요청(겹치면 기존 예약 철회) → 요청 전체 철회,
// 결재(요청은 김하늘 MD 세션 API, 결재는 화면의 최고 관리자), 엑셀 양식 받기·검사. 스타일은 테스트·브라우저마다 다르다 (pickStyle).

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
/** 한국 시각 n일 뒤 (분까지, datetime-local 값) */
const kstAt = (days: number, hour = 10) => {
  const d = new Date(Date.now() + 9 * 3600_000 + days * 86400_000);
  return `${d.toISOString().slice(0, 10)}T${String(hour).padStart(2, "0")}:00`;
};
const round100 = (v: number) => Math.round(v / 100) * 100;

test("가격 변경 요청 목록: 결재 상태 조건 → 상세", async ({ page }) => {
  await page.goto("/products/price-changes");
  const f = page.getByRole("form", { name: "가격 변경 요청 검색" });
  await f.getByRole("textbox", { name: "시작일" }).fill("");
  await pickOption(f.getByRole("combobox", { name: "결재 상태" }), /불필요|승인/);
  await f.getByRole("button", { name: "검색" }).click();
  await expect(page).toHaveURL(/approvalStatusCd=/);
  const rows = page.getByRole("region", { name: "가격 변경 요청 목록 결과" }).locator("tbody a");
  await expect(rows.first()).toBeVisible();
  await rows.first().click();
  await expect(page).toHaveURL(/\/products\/price-changes\/PCR-/);
  await expect(page.getByRole("heading", { level: 2, name: "결재", exact: true })).toBeVisible();
});

test("새 요청: 스타일 전체 특가 저장(겹치면 기존 예약 철회) → 요청 전체 철회", async ({ page, admin, browserName }) => {
  const s = await pickStyle(admin, 3 * 3 + browserNo(browserName));
  await page.goto(`/products/price-changes/new?styleId=${s.STYLE_ID}`);
  await expect(page.getByText(/· 할인 한도 \d+%/)).toBeVisible();   // 스타일의 할인 한도를 서버가 준 값으로 (STB-39)
  await page.getByRole("textbox", { name: "제목 (필수)" }).fill(`E2E 특가 ${browserName}`);
  await page.getByRole("button", { name: "이 스타일에 가격 행 더하기" }).click();
  const line = page.getByRole("region", { name: /^가격 행/ }).locator("tbody tr").first();
  await line.getByRole("textbox", { name: "금액" }).fill(String(round100(s.CURRENT_SALE_PRICE_AMT * 0.95)));
  await line.getByLabel("적용 시작").fill(kstAt(20));
  await line.getByLabel("적용 종료").fill(kstAt(22));
  await page.getByRole("button", { name: "요청 저장" }).click();
  // 앞선 실행이 남긴 예약과 겹치면 기존 예약 철회를 골라 다시 저장
  const overlap = page.getByRole("heading", { name: "기존 가격 예약과 겹칩니다" });
  await expect(page.getByRole("heading", { level: 2, name: "결재", exact: true }).or(overlap)).toBeVisible();
  if (await overlap.isVisible()) {
    await page.getByRole("radio", { name: /철회/ }).first().check();
    await page.getByRole("button", { name: "고른 대로 다시 저장" }).click();
  }
  await expect(page).toHaveURL(/\/products\/price-changes\/PCR-/);
  await expect(page.getByRole("status").first()).toContainText("저장했습니다");
  await page.getByRole("region", { name: "철회" }).getByRole("button", { name: "요청 전체 철회" }).click();
  await ok(page, "요청 전체 철회", "철회");
  await expect(page.getByRole("heading", { level: 1 })).toContainText("철회");
});

// 근거: prd_content.py PC-293 A — 결재 결과는 재조회에 남고 반려 시 가격 예약은 철회된다.
test("결재: 한도를 올린 뒤 MD가 특별 할인 요청 → 최고 관리자가 승인(firefox는 반려)", async ({ page, admin, browserName }) => {
  const s = await pickStyle(admin, 4 * 3 + browserNo(browserName));
  type Limit = { limitRt: number | null; endAt: string | null; effectiveRt: number };
  const path = `/api/admin/styles/${s.STYLE_ID}/discount-limit`;
  const before = await admin.call<Limit>("GET", path);
  const md = await mdAdmin();
  const plan = await planAdmin();
  let requestNo: string | undefined;
  try {
    await raiseLimit(s.STYLE_ID, 75);
    const r = await md.call<{ requestNo: string; approvalRequired: boolean }>("POST", "/api/admin/price-change-requests", {
      title: `E2E 결재 ${browserName}`, desc: null, endChanges: [],
      lines: [{ priceRowTypeCd: "SALE_PRICE", styleId: s.STYLE_ID, styleColorId: null, skuId: null, amount: round100(s.LIST_PRICE_AMT * 0.3),
        applyStartAt: `${kstAt(30)}:00`, applyEndAt: `${kstAt(31)}:00`, priceChangeReasonCd: "MARKDOWN" }],
      overlapChoices: {},
    });
    requestNo = r.requestNo;
    expect(r.approvalRequired).toBe(true);
    await page.goto(`/products/price-changes/${r.requestNo}`);
    const sec = page.getByRole("region", { name: "결재", exact: true });
    await expect(sec).toContainText("필요 (특별 할인)");
    if (browserName === "firefox") {
      await sec.getByRole("button", { name: "반려", exact: true }).click();
      await dialog(page, "가격 변경 반려").getByRole("textbox", { name: "반려 의견 (필수)" }).fill("할인 폭이 너무 큽니다 (화면 테스트)");
      await ok(page, "가격 변경 반려", "반려");
      await expect(page.getByRole("heading", { level: 1 })).toContainText("반려");
      // 근거: prd_content.py 가격 변경 결재, C34-003 1항 — 반려 결재 결과를 재조회한다.
      await page.reload();
      await expect(page.getByRole("heading", { level: 1 })).toContainText("반려");
    } else {
      await sec.getByRole("button", { name: "승인", exact: true }).click();
      await ok(page, "가격 변경 승인", "승인");
      await expect(page.getByRole("heading", { level: 1 })).toContainText("승인");
      // 근거: prd_content.py 가격 변경 결재, C34-003 1항 — 철회하기 전에 저장된 승인 결과를 재조회한다.
      await page.reload();
      await expect(page.getByRole("heading", { level: 1 })).toContainText("승인");
      // 결재 뒤 철회해 다음 실행이 같은 스타일에서 겹치지 않게
      await page.getByRole("region", { name: "철회" }).getByRole("button", { name: "요청 전체 철회" }).click();
      await ok(page, "요청 전체 철회", "철회");
    }
    await expect(sec.getByRole("button", { name: "승인", exact: true })).toHaveCount(0);
  } finally {
    try {
      if (requestNo) {
        const saved = await md.call<{ rows: { revokedAt: string | null; appliedAt: string | null }[] }>("GET", `/api/admin/price-change-requests/${requestNo}`);
        if (saved.rows.some(x => !x.revokedAt && !x.appliedAt)) {
          await md.call("POST", `/api/admin/price-change-requests/${requestNo}/withdraw`, { reasonCd: "INPUT_ERROR", reasonCn: "시험 요청 정리" });
        }
        const closed = await md.call<{ rows: { revokedAt: string | null }[] }>("GET", `/api/admin/price-change-requests/${requestNo}`);
        expect(closed.rows.length).toBeGreaterThan(0);
        for (const row of closed.rows) expect(row.revokedAt).toEqual(expect.any(String));
      }
    } finally {
      try {
        // 근거: prd_content.py PC-293 A·PC-279 A — 시험 가격 예약을 철회하고 공용 할인 한도를 원래 값으로 복원한다.
        const current = await admin.call<Limit>("GET", path);
        if (current.limitRt !== before.limitRt || current.endAt !== before.endAt) {
          await plan.call("POST", path, { limitRt: before.limitRt, endAt: before.endAt, reasonCd: "INPUT_CORRECTION", reasonCn: "시험 전 한도 복원", seenLimitRt: current.limitRt, seenEndAt: current.endAt });
        }
        const restored = await admin.call<Limit>("GET", path);
        expect(restored).toMatchObject({ limitRt: before.limitRt, endAt: before.endAt, effectiveRt: before.effectiveRt });
      } finally { await md.close(); await plan.close(); }
    }
  }
});

test("할인 한도: 늘리면 승인 대기 → 다른 관리자가 승인 → 줄이면 바로 적용, 한도를 넘는 할인은 거절 (STB-123)", async ({ page, admin, browserName }) => {
  const s = await pickStyle(admin, 6 * 3 + browserNo(browserName));
  await page.goto(`/products/styles/${s.STYLE_ID}`);
  const sec = page.getByRole("region", { name: "할인 한도" });
  await expect(sec.getByText("지금 한도")).toBeVisible();
  const before = Number((await sec.locator("dd b").first().innerText()).replace("%", ""));
  const change = async (rt: number, button: string) => {
    await sec.getByRole("button", { name: "한도 바꾸기" }).click();
    const d = dialog(page, "할인 한도 바꾸기");
    await d.getByRole("spinbutton", { name: "한도 (%)" }).fill(String(rt));
    await d.getByRole("textbox", { name: "상세 사유 (필수)" }).fill("화면 시험");
    await ok(page, "할인 한도 바꾸기", button);
  };
  await change(before + 5, "승인 요청");
  await expect(sec).toContainText("승인 대기:");
  await expect(sec.getByRole("button", { name: "한도 변경 승인" })).toHaveCount(0);   // 자기 요청은 승인할 수 없음
  await page.goto("/products/price-changes");
  await expect(page.getByRole("region", { name: "할인 한도 승인 대기" })).toContainText(s.STYLE_NO);
  const plan = await planAdmin();
  const waiting = await plan.call<{ id: number; styleId: number }[]>("GET", "/api/admin/discount-limit-changes/pending");
  await plan.call("POST", `/api/admin/discount-limit-changes/${waiting.find((w) => w.styleId === s.STYLE_ID)!.id}/approve`, { comment: "화면 시험" });
  await plan.close();
  await page.goto(`/products/styles/${s.STYLE_ID}`);
  await expect(sec).toContainText(`${before + 5}%`);
  await expect(sec).toContainText("결재 없이 할 수 있는 할인");
  await change(before, "줄이기");
  await expect(sec.locator("dd b").first()).toHaveText(`${before}%`);
  const refused = await admin.call<{ code?: string }>("POST", "/api/admin/price-change-requests", {
    title: "한도 초과", desc: null, endChanges: [], overlapChoices: { [s.STYLE_ID]: "WITHDRAW_EXISTING" },
    lines: [{ priceRowTypeCd: "SALE_PRICE", styleId: s.STYLE_ID, styleColorId: null, skuId: null, amount: round100(s.LIST_PRICE_AMT * 0.1), applyStartAt: `${kstAt(30)}:00`, applyEndAt: `${kstAt(31)}:00`, priceChangeReasonCd: "MARKDOWN" }],
  }).then(() => "", (e: Error) => e.message);
  expect(refused).toContain("PRICE_DISCOUNT_LIMIT_EXCEEDED");
});

test("엑셀 요청: 양식 받기 → 빈 양식 검사는 거절", async ({ page }) => {
  await page.goto("/products/price-changes/upload");
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "양식 받기" }).click();
  const file = await (await download).path();
  await page.getByRole("textbox", { name: "제목 (필수)" }).fill("E2E 빈 양식");
  await page.getByLabel("엑셀 파일 (.xlsx)").setInputFiles({ name: "template.xlsx", mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buffer: readFileSync(file) });
  await page.getByRole("button", { name: "검사", exact: true }).click();
  await expect(page.getByRole("alert").first()).toBeVisible();
  await expect(page.getByRole("button", { name: /요청 저장/ })).toBeDisabled();   // 틀린 파일은 저장하지 않음
});
