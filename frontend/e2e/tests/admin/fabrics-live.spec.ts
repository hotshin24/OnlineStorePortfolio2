import { test, expect, dialog, choose } from "../../lib/adminFixtures";

// 근거: prd_content.py 24 D·24-1 A·M-1 B 및 C34-014 F088 — 화면 등록한 코드·혼용률을 새로 읽고 중지 상태를 확인한다.
test("원단: 코드 찾기 → 사용 중지 → 서버 값 확인", async ({ page, admin }) => {
  const options = await admin.call<Record<string, { code: string; name: string }[]>>("GET", "/api/admin/fabrics/options");
  expect(options.FIBER.length).toBeGreaterThan(0);
  expect(options.FABRIC_STRUCTURE.length).toBeGreaterThan(0);
  const code = `E${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();
  await page.goto("/products/fabrics");
  await page.getByRole("button", { name: "새 원단", exact: true }).click();
  const create = dialog(page, "새 원단");
  await create.getByLabel("원단 코드", { exact: true }).fill(code);
  await create.getByLabel("원단 이름", { exact: true }).fill(`실제 서버 검수 ${code}`);
  await choose(create.getByRole("combobox", { name: "원단 조직", exact: true }), options.FABRIC_STRUCTURE[0].code);
  await choose(create.getByRole("combobox", { name: "소재 1", exact: true }), options.FIBER[0].code);
  await create.getByLabel("비율 1 (%)", { exact: true }).fill("99");
  await create.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
  await expect(create.getByRole("button", { name: "확인 처리", exact: true })).toBeDisabled();
  await create.getByLabel("비율 1 (%)", { exact: true }).fill("100");
  await create.getByRole("button", { name: "확인 처리", exact: true }).click();
  await expect(create).toBeHidden();
  const fabricId = Number(new URL(page.url()).searchParams.get("id"));
  expect(fabricId).toBeGreaterThan(0);
  await page.reload();
  await expect(page.getByRole("region", { name: "상세", exact: true })).toContainText(code);
  await expect(page.getByRole("region", { name: "상세", exact: true })).toContainText("100%");
  const registered = await admin.call<{ code: string; composition: { fiber: string; rate: number }[] }>("GET", `/api/admin/fabrics/${fabricId}`);
  expect(registered.code).toBe(code);
  expect(registered.composition).toEqual([{ fiber: options.FIBER[0].code, rate: 100 }]);
  await page.getByLabel("코드·이름 찾기").fill(code);
  await page.getByRole("region", { name: "목록" }).getByRole("button", { name: new RegExp(code) }).click();
  await page.getByRole("button", { name: "원단 사용 중지", exact: true }).click();
  const d = dialog(page, "원단 사용 중지");
  // 코드값은 실제 서버의 선택지를 사용한다.
  await choose(d.getByRole("combobox", { name: "중지 사유", exact: true }), options.FABRIC_STOP_REASON[0].code);
  const why = `검수 후 중지 ${code}`;
  await d.getByLabel("상세 사유", { exact: true }).fill(why);
  await d.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
  await d.getByRole("button", { name: "확인 처리" }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("region", { name: "상세" })).toContainText(why);
  const saved = await admin.call<{ used: boolean; stopDetail: string }>("GET", `/api/admin/fabrics/${fabricId}`);
  expect(saved.used).toBe(false);
  expect(saved.stopDetail).toBe(why);
  await page.reload();
  await expect(page.getByRole("region", { name: "상세", exact: true })).toContainText(why);
});
