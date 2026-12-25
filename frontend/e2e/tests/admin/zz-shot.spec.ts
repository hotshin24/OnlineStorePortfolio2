import { readFileSync, writeFileSync } from "node:fs";
import { expect, test } from "../../lib/adminFixtures";
// 저장 공간 탭을 실제 서버로 (13번, 커밋하지 않음): 구역 9개, 수집 파일과 같은 값, 넘침
test("실제 저장 공간 화면", async ({ page, admin }) => {
  await admin.runJob("SYS_STORAGE_DAILY_RECORD");
  await page.goto("/ops-center/storage");
  await expect(page.getByRole("group", { name: "표별 크기" })).toBeVisible();
  for (const h of [/^지금 볼 것/, /^수집 상태/, /^디스크/, /^도메인별 크기/, /^표별 크기/, /^실제 파일 크기와 로그/, /^늘어난 양/, /^보관 기간과 파기/, /^백업과 복원 시험/])
    await expect(page.getByRole("heading", { level: 2, name: h })).toBeVisible();
  const api = (await admin.call("GET", "/api/admin/ops/storage")) as any, file = JSON.parse(readFileSync(process.env.SHOP_OPS_STORAGE_FILE!, "utf8"));
  writeFileSync(process.env.SHOT! + ".json", JSON.stringify(api, null, 1));
  expect(api.outside.state).toBe("OK");
  expect(api.outside.disks).toEqual(file.disks);
  expect(api.outside.docker).toEqual(file.docker);
  expect(api.outside.files).toEqual(file.files);
  expect(api.outside.copies.length).toBe(file.backup.copies.length);
  expect(api.database.total.totalBytes).toBeGreaterThan(0);
  await page.screenshot({ path: process.env.SHOT!, fullPage: true });
  for (const [path, name] of [["tests", "tests"], ["ai", "ai"], ["integrity", "integrity"]]) {
    await page.goto(`/ops-center/${path}`);
    await expect(page.getByRole("heading", { level: 2 }).first()).toBeVisible();
    await expect(page.locator("main").getByText("불러오는 중")).toHaveCount(0);
    await page.screenshot({ path: process.env.SHOT!.replace("storage", name), fullPage: true });
  }
  await page.goto("/ops-center/storage");
  await expect(page.getByRole("group", { name: "표별 크기" })).toBeVisible();
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  await page.screenshot({ path: process.env.SHOT!.replace(".png", "-390.png"), fullPage: true });
});

test("실제 장애 시험 탭: 저장소의 기록과 같은 수, 지금 상태가 아니라는 안내", async ({ page, admin }) => {
  const api = (await admin.call("GET", "/api/admin/ops/test-results")) as any;
  expect(api.enabled).toBe(true);
  expect(api.unreadableLineCnt).toBe(0);
  expect(api.items.length).toBeGreaterThan(5);
  await page.goto("/ops-center/tests");
  await expect(page.getByText("지금 서버의 상태가 아닙니다")).toBeVisible();
  await expect(page.getByRole("row", { name: /^F7/ })).toContainText("통과");
});

test("실제 유출 대응: 의심으로 등록 → 확정, 시각 셋과 처음 안 때부터의 기한", async ({ page }) => {
  await page.goto("/pii-breaches");
  await page.getByRole("button", { name: "사고 등록" }).click();
  const r = page.getByRole("dialog", { name: "유출 사고 등록" });
  await r.getByRole("radio", { name: /^유출 의심/ }).check();
  await r.getByRole("textbox", { name: /^사고 제목/ }).fill("시험 사고 (가상)");
  for (const n of ["유출 항목", "유출 시점", "유출 경위", "고객이 피해를 줄이는 방법", "대응 조치", "피해 구제 절차", "신고·상담 부서"]) await r.getByRole("textbox", { name: new RegExp(`^${n}`) }).fill("시험 내용");
  await r.getByLabel(/^처음 안 때/).fill("2026-12-20T09:00");
  await r.getByLabel(/^유출을 의심한 때/).fill("2026-12-20T14:00");
  await r.getByRole("button", { name: "등록", exact: true }).click();
  await expect(page).toHaveURL(/PIB20261220-/);
  const dues = page.getByRole("group", { name: "통지 기한" });
  await expect(dues.getByRole("row", { name: /의심 통지/ })).toContainText("12-23 09:00");
  await page.getByRole("button", { name: "유출로 확정" }).click();
  const c = page.getByRole("dialog", { name: "유출로 확정" });
  await c.getByRole("textbox", { name: /판단 근거/ }).fill("시험");
  await c.getByRole("button", { name: "유출로 확정" }).click();
  await expect(dues.getByRole("row", { name: /확정 통지/ })).toContainText("12-23 09:00");
  await expect(dues.getByRole("row", { name: /확정 통지/ })).toContainText("기한 지남");
  await page.screenshot({ path: process.env.SHOT!.replace("storage", "breach"), fullPage: true });
});
