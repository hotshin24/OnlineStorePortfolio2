import { type Page } from "@playwright/test";
import { dialog, expect, pickOther, test, choose } from "../../lib/adminFixtures";

// 관리자 11 창고·로케이션 (IM-658~IM-660): 창고 목록·상세, 로케이션 등록·용도 변경·사용 중지·다시 사용.

const ok = async (page: Page, title: string | RegExp, okText: string | RegExp) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText }).last().click();
  await expect(d).toBeHidden();
};

test("로케이션 등록 → 용도 변경 → 사용 중지 → 다시 사용", async ({ page, browserName }) => {
  await page.goto("/warehouses");
  await page.getByRole("row", { name: /ICH01/ }).first().click();   // 줄 전체가 눌리는 표
  await expect(page.getByRole("heading", { level: 1 })).toContainText("ICH01");
  // 브라우저마다 다른 구역 문자, 열·단은 실행마다 다르게 (로케이션 코드는 다시 쓰지 못함)
  const zone = { chromium: "X", firefox: "Y", webkit: "Z" }[browserName] ?? "X";
  const row = String(Math.floor(Math.random() * 90) + 10), level = String(Math.floor(Math.random() * 9) + 1);
  await page.getByRole("button", { name: "로케이션 등록" }).click();
  const r = dialog(page, "로케이션 등록");
  await r.getByLabel("구역 (필수)").fill(zone);
  await r.getByLabel("열 (필수)").fill(row);
  await r.getByLabel("단 (필수)").fill(level);
  await ok(page, "로케이션 등록", "등록");
  const code = new RegExp(`${zone}-${row}-0?${level}`);
  const loc = page.getByRole("row", { name: code }).first();
  await expect(loc).toBeVisible();
  await loc.getByRole("button", { name: "용도 변경" }).click();
  await pickOther(dialog(page, /용도 변경/).getByRole("combobox", { name: "용도" }));
  await ok(page, /용도 변경/, "용도 변경");
  await loc.getByRole("button", { name: "사용 중지" }).click();
  await choose(dialog(page, /사용 중지/).getByRole("combobox", { name: "중지 사유" }), { index: 1 });
  await ok(page, /사용 중지/, "사용 중지");
  await expect(loc).toContainText(/중지/);
  // 근거: C34-003 1항, 재고 창고·로케이션 정책 — 중지와 재사용은 새 조회에도 반영된다.
  await page.reload();
  await expect(loc).toContainText(/중지/);
  await loc.getByRole("button", { name: "다시 사용" }).click();
  await ok(page, /다시 사용/, "다시 사용");
  await page.reload();
  await expect(loc.getByRole("button", { name: "사용 중지", exact: true })).toBeVisible();
  await expect(loc.getByRole("button", { name: "다시 사용", exact: true })).toHaveCount(0);
});

// 근거: wms_content.py WC-2 A·WC-3 A — 송장 표시 이름 변경은 저장·재조회되며 공용 창고 값은 반드시 복원한다.
test("창고 자체 편집: 송장 이름 변경 → 새로고침 → 원복", async ({ page, admin, browserName }) => {
  test.skip(browserName !== "chromium", "창고 두 곳의 공용 정보 편집·원복은 chromium에서 한 번 실행");
  const warehouses = await admin.call<{ warehouseId: number; warehouseCd: string }[]>("GET", "/api/admin/warehouses");
  const w = warehouses.find(w => w.warehouseCd === "BSN01")!;
  expect(w, "부산 창고가 필요함").toBeTruthy();
  const read = () => admin.call<{ waybillDisplayNm: string | null }>("GET", `/api/admin/warehouses/${w.warehouseId}`);
  const before = (await read()).waybillDisplayNm;
  const name = `화면시험 ${Date.now().toString(36)}`;
  const change = async (value: string) => {
    await page.goto(`/warehouses/${w.warehouseId}`);
    await page.getByRole("button", { name: "편집", exact: true }).click();
    const d = dialog(page, `${w.warehouseCd} 송장·택배·담당 편집`);
    await d.getByLabel("송장 보내는 곳 이름", { exact: true }).fill(value);
    await d.getByRole("button", { name: "저장", exact: true }).click();
    await expect(d).toBeHidden();
    await page.reload();
    expect((await read()).waybillDisplayNm).toBe(value || null);
    if (value) await expect(page.locator("main")).toContainText(value);
  };
  try { await change(name); } finally { await change(before ?? ""); }
});
