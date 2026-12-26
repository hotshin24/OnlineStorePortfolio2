import { test, expect, choose } from "../../lib/adminFixtures";

test("재고 월 마감: 실제 연월 찾기 → 가마감 취소 → 서버 상태 확인", async ({ page, admin }) => {
  test.setTimeout(90_000);
  const months = await admin.call<{ closingYm: string; monthlyClosingStatusCd: string }[]>("GET", "/api/admin/stock-closings");
  const selected = months.find(m => m.monthlyClosingStatusCd === "PRE_CLOSED");
  // 이 시험은 별도 검수 DB의 가마감 월 하나를 사용한다. 상태가 없으면 성공으로 넘기지 않는다.
  expect(selected, "가마감 월이 필요합니다. 검수 DB에서 월 마감 준비 배치를 실행하고 지난 월을 가마감하세요.").toBeTruthy();
  const ym = selected!.closingYm;
  await page.goto("/stock-closings");
  await choose(page.getByRole("combobox", { name: "마감 상태" }), "PRE_CLOSED");
  await page.getByRole("region", { name: "목록", exact: true }).getByRole("button", { name: ym, exact: true }).click();
  await expect(page.getByRole("heading", { name: `${ym} · 가마감` })).toBeVisible();
  await page.getByRole("button", { name: "가마감 취소", exact: true }).click();
  const d = page.getByRole("dialog", { name: `${ym} 가마감 취소` });
  await d.getByLabel("대상 월과 처리 내용을 확인했습니다.").check();
  await d.getByRole("button", { name: "확인 처리" }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("heading", { name: `${ym} · 진행 중` })).toBeVisible();
  const saved = await admin.call<{ closingYm: string; monthlyClosingStatusCd: string }[]>("GET", "/api/admin/stock-closings");
  expect(saved.find(m => m.closingYm === ym)?.monthlyClosingStatusCd).toBe("OPEN");
  // 다음 브라우저의 검증을 위해 서버에서 원래 상태로 복구한다.
  await admin.call("POST", `/api/admin/stock-closings/${ym}/pre-close`, {});
});
