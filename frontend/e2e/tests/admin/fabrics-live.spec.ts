import { test, expect, dialog } from "../../lib/adminFixtures";

test("원단: 코드 찾기 → 사용 중지 → 서버 값 확인", async ({ page, admin }) => {
  const options = await admin.call<Record<string, { code: string; name: string }[]>>("GET", "/api/admin/fabrics/options");
  expect(options.FIBER.length).toBeGreaterThan(0);
  expect(options.FABRIC_STRUCTURE.length).toBeGreaterThan(0);
  const code = `E${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();
  const created = await admin.call<{ fabricId: number }>("POST", "/api/admin/fabrics", { code, name: `실제 서버 검수 ${code}`, structure: options.FABRIC_STRUCTURE[0].code, composition: [{ fiber: options.FIBER[0].code, rate: 100 }] });
  await page.goto("/products/fabrics");
  await page.getByLabel("코드·이름 찾기").fill(code);
  await page.getByRole("region", { name: "목록" }).getByRole("button", { name: new RegExp(code) }).click();
  await page.getByRole("button", { name: "원단 사용 중지", exact: true }).click();
  const d = dialog(page, "원단 사용 중지");
  // 코드값은 실제 서버의 선택지를 사용한다.
  const { choose } = await import("../../lib/adminFixtures");
  await choose(d.getByRole("combobox", { name: "중지 사유", exact: true }), options.FABRIC_STOP_REASON[0].code);
  const why = `검수 후 중지 ${code}`;
  await d.getByLabel("상세 사유", { exact: true }).fill(why);
  await d.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
  await d.getByRole("button", { name: "확인 처리" }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("region", { name: "상세" })).toContainText(why);
  const saved = await admin.call<{ used: boolean; stopDetail: string }>("GET", `/api/admin/fabrics/${created.fabricId}`);
  expect(saved.used).toBe(false);
  expect(saved.stopDetail).toBe(why);
});
