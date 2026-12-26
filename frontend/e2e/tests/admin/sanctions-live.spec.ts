import { test, expect, dialog, secondAdmin } from "../../lib/adminFixtures";

test("회원 제재: 새 회원 찾기 → 제재 등록 → 반려 → 서버 상태 확인", async ({ page, shop, admin }) => {
  const other = await secondAdmin();
  await other.call("POST", `/api/admin/members/${shop.member.memberNo}/sanctions`, { type: "ORDER", reasonCd: "OTHER", customerNotice: "테스트 계정의 관리자 처리 확인", memo: "독립 테스트 계정", endAt: null });
  await other.close();
  await page.goto("/members/sanctions");
  await page.locator("tbody tr").filter({ hasText: shop.member.memberNo }).getByRole("button").click();
  await page.getByRole("button", { name: "반려", exact: true }).click();
  const reject = dialog(page, /제재 #/);
  await reject.getByLabel("처리 사유", { exact: true }).fill("테스트 확인 완료");
  await reject.getByRole("checkbox").check();
  await reject.getByRole("button", { name: "확인 처리", exact: true }).click();
  await expect(reject).toBeHidden();
  await expect(page.getByRole("region", { name: "제재 상세" })).toContainText("REJECTED");
  const rows = await admin.call<{sanctionStatusCd: string}[]>("GET", `/api/admin/members/${shop.member.memberNo}/sanctions`);
  expect(rows).toHaveLength(1);
  expect(rows[0].sanctionStatusCd).toBe("REJECTED");
});
