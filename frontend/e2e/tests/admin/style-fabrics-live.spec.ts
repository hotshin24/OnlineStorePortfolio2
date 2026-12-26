import { test, expect, dialog, choose, pickOption } from "../../lib/adminFixtures";

type Row = { styleFabricId: number; rowVersion: number; fabricId: number; state: string; composition: { fiber: string; rate: number }[] };
type Fabrics = { rows: Row[] };

test("상품 원단: 실제 서버 연결·행 충돌·대기 빼기", async ({ page, admin }) => {
  const code = `L${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase();
  const options = await admin.call<Record<string, { code: string; name: string }[]>>("GET", "/api/admin/fabrics/options");
  const composition = [{ fiber: options.FIBER[0].code, rate: 100 }];
  const fabric = await admin.call<{ fabricId: number }>("POST", "/api/admin/fabrics", { code, name: `상품 연결 시험 ${code}`, structure: options.FABRIC_STRUCTURE[0].code, composition });
  // 다른 시험이나 실사용 상품의 원단을 바꾸지 않도록 새 상품을 만든다.
  await page.goto("/products/styles");
  await page.getByRole("button", { name: "스타일 등록", exact: true }).click();
  const create = dialog(page, "스타일 등록 (품번 발급)");
  await pickOption(create.getByRole("combobox", { name: "브랜드", exact: true }), /MONOWAVE/);
  await pickOption(create.getByRole("combobox", { name: "시즌", exact: true }), /27SS/);
  await create.getByRole("textbox", { name: "상품명", exact: true }).fill(`원단 연결 ${code}`);
  await pickOption(create.getByRole("combobox", { name: "대분류", exact: true }), /상의/);
  await pickOption(create.getByRole("combobox", { name: "중분류", exact: true }), /니트/);
  await pickOption(create.getByRole("combobox", { name: /^소분류/ }), /카디건/);
  await choose(create.getByRole("combobox", { name: "대상 성별", exact: true }), { index: 1 });
  await create.getByRole("button", { name: "품번 발급·등록", exact: true }).click();
  await expect(page).toHaveURL(/\/products\/styles\/\d+$/);
  const styleId = Number(page.url().split("/").pop());
  const base = `/api/admin/styles/${styleId}/fabrics`;
  const section = page.getByRole("region", { name: "상품 원단", exact: true });
  const slot = { colorId: null, piece: 1, part: "LINING" };
  // 근거: C34-026 — 중첩 label 안의 선택지 글자가 접근 이름에 포함되어도 용도 선택기를 찾는다. 저장 기대값은 유지한다.
  await section.getByRole("combobox", { name: /^원단 용도/ }).selectOption("LINING");
  await section.getByRole("button", { name: "원단 연결", exact: true }).click();
  const connect = dialog(page, "원단 연결");
  await connect.getByLabel("연결할 원단 찾기", { exact: true }).fill(code);
  await connect.getByRole("button", { name: `${code} · 상품 연결 시험 ${code} 연결 선택`, exact: true }).click();
  await connect.getByRole("checkbox", { name: "대상과 내용을 확인했습니다.", exact: true }).check();
  await connect.getByRole("button", { name: "확인 처리", exact: true }).click();
  await expect(connect).toBeHidden();
  await expect(section).toContainText(code);
  const saved = await admin.call<Fabrics>("GET", base);
  const pending = saved.rows.filter(r => r.state === "PENDING");
  expect(pending).toHaveLength(1);
  expect(pending[0].fabricId).toBe(fabric.fabricId);
  expect(pending[0].composition).toEqual(composition);
  await expect(section.getByRole("button", { name: "원단 연결 확인", exact: true })).toBeDisabled();
  await section.getByRole("button", { name: "대기 원단 빼기", exact: true }).click();
  const remove = dialog(page, "대기 원단 빼기");
  // 실제 서버에서 대기 줄을 교체해 열린 화면의 행 버전을 오래된 값으로 만든다.
  await admin.call("PUT", base, { slot, seen: pending.map(r => ({ id: r.styleFabricId, rowVersion: r.rowVersion })), rows: [{ fabricId: fabric.fabricId }] });
  await remove.getByRole("checkbox", { name: "대상과 내용을 확인했습니다.", exact: true }).check();
  const conflict = page.waitForResponse(r => r.url().endsWith(base) && r.request().method() === "PUT" && r.status() === 409);
  await remove.getByRole("button", { name: "확인 처리", exact: true }).click();
  await conflict;
  await expect(remove).toContainText("창을 닫고 새 내용을 확인한 뒤 다시 처리하세요.");
  await expect(remove.getByRole("button", { name: "확인 처리", exact: true })).toBeDisabled();
  await remove.getByRole("button", { name: "취소", exact: true }).click();
  await section.getByRole("button", { name: "대기 원단 빼기", exact: true }).click();
  await remove.getByRole("checkbox", { name: "대상과 내용을 확인했습니다.", exact: true }).check();
  await remove.getByRole("button", { name: "확인 처리", exact: true }).click();
  await expect(remove).toBeHidden();
  await expect(section).toContainText("연결된 원단이 없습니다.");
  expect((await admin.call<Fabrics>("GET", base)).rows).toHaveLength(0);
});
