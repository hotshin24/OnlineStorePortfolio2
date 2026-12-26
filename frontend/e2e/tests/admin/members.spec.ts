import { type Page } from "@playwright/test";
import { dialog, expect, test, choose } from "../../lib/adminFixtures";

// 관리자 12 회원 (IM-677~IM-682, IM-705~IM-708): 회원번호로 찾기 → 상세 → 가림 해제, 수동 등급 지정 → 끝내기, 개인정보 다운로드.
// 회원은 테스트마다 API로 새로 만든다 (shop.member, IM-849 A). 열람 사유는 고정 장치가 탭 저장소에 넣어 둔다.

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
const kst = (days = 0) => new Date(Date.now() + 9 * 3600_000 + days * 86400_000).toISOString().slice(0, 10);

async function findMember(page: Page, memberNo: string) {
  await page.goto("/members");
  const f = page.getByRole("form", { name: "회원 검색" });
  await f.getByRole("textbox", { name: "회원번호" }).fill(memberNo);
  await f.getByRole("button", { name: "검색" }).click();
  await expect(page.getByRole("region", { name: "회원 목록 결과" }).getByRole("link", { name: memberNo })).toBeVisible();
}

test("회원 찾기 → 상세 → 연락처 가림 해제", async ({ page, shop }) => {
  const no = shop.member.memberNo;
  await findMember(page, no);
  await page.getByRole("link", { name: no }).click();
  await expect(page).toHaveURL(new RegExp(`/members/${no}$`));
  await expect(page.getByRole("heading", { level: 1 })).toContainText(no);
  await page.getByRole("button", { name: "개인정보 보기" }).click();
  const d = dialog(page, "개인정보 가림 해제");
  await d.getByRole("checkbox").first().check();
  await ok(page, "개인정보 가림 해제", "가림 해제");
  await expect(page.getByText(shop.member.email)).toBeVisible();   // 가린 이메일 대신 원문
});

test("수동 등급 지정 → 끝내기", async ({ page, shop }) => {
  const no = shop.member.memberNo;
  await page.goto("/members/manual-grades");
  await page.getByRole("button", { name: "수동 등급 지정" }).click();
  const d = dialog(page, "수동 등급 지정");
  await d.getByRole("textbox", { name: "회원번호" }).fill(no);
  await d.getByRole("button", { name: "찾기" }).click();
  await choose(d.getByRole("combobox", { name: "등급 (원래 등급보다 높은 것만)" }), { index: 1 });
  await d.getByLabel("만료일 (내일 ~ 1년 뒤)").fill(kst(30));
  await d.getByRole("textbox", { name: "사유 (필수, 140자)" }).fill("VIP 응대 (화면 테스트)");
  await ok(page, "수동 등급 지정", "저장");
  const row = page.locator("main tbody tr").filter({ hasText: no });
  await expect(row).toBeVisible();
  // 근거: content.py C-165·C-166·35-4 — 수동 등급 지정과 종료는 저장 후 재조회에도 반영된다.
  await page.reload();
  await expect(row).toBeVisible();
  await expect(row).toContainText(kst(30));
  await row.getByRole("button", { name: "끝내기" }).click();
  const e = dialog(page, `${no} 수동 등급 끝내기`);
  await e.getByRole("textbox", { name: "사유 (필수, 140자)" }).fill("응대 끝 (화면 테스트)");
  await ok(page, `${no} 수동 등급 끝내기`, "끝내기");
  await expect(row).toHaveCount(0);
  await page.reload();
  await expect(row).toHaveCount(0);
});

test("회원 개인정보 다운로드 (암호 건 엑셀)", async ({ page, shop }) => {
  await findMember(page, shop.member.memberNo);
  await page.getByRole("button", { name: "개인정보 다운로드" }).click();
  const d = dialog(page, "회원 개인정보 다운로드");
  await d.getByRole("checkbox").first().check();
  await d.getByRole("textbox", { name: /^내려받는 이유/ }).fill("고객 요청 확인용 자료 (화면 테스트)");
  await d.getByLabel("파일 암호", { exact: true }).fill("E2eTest!2026");
  await d.getByLabel("파일 암호 확인").fill("E2eTest!2026");
  const download = page.waitForEvent("download");
  await d.getByRole("button", { name: "내려받기", exact: true }).click();
  expect((await download).suggestedFilename()).toMatch(/\.xlsx$/);
  await expect(page.getByText(/1건을 받았습니다/)).toBeVisible();
});
