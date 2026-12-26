import { type Page } from "@playwright/test";
import { dialog, expect, test } from "../../lib/adminFixtures";

// 관리자 16 감사 기록 (IM-729~IM-734): 접속 기록 목록 → 상세(정보주체 회원 조건이면 유형별 건수), 점검 요약 → 점검 완료,
// 작업 로그 → 상세, 데이터 변경 로그 → 상세(바뀐 값).

/** 구역 카드 (제목 h2, 상세 칸 안의 가장 안쪽 section) */
const card = (page: Page, title: string | RegExp) =>
  page.locator("section").filter({ has: page.getByRole("heading", { level: 2, name: title, exact: typeof title === "string" }) }).last();
const firstRowDetail = async (page: Page) => {
  const rows = page.getByRole("region", { name: "목록" }).locator("tbody tr[aria-selected]");
  await expect(rows.first()).toBeVisible();
  await rows.first().click();
  await expect(page).toHaveURL(/id=\d+/);
};

// 근거: sys_content.py SY-9 A·SY-33 A — 회원 상세 열람은 그 회원을 정보주체로 한 성공 접속 기록을 남긴다.
test("개인정보 접속 기록: 목록 → 상세", async ({ page, shop, admin }) => {
  await page.goto(`/members/${shop.member.memberNo}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText(shop.member.memberNo);
  const detail = await admin.call<{ member: { MEMBER_ID: number } }>("GET", `/api/admin/members/${shop.member.memberNo}`, undefined, admin.reason);
  const query = new URLSearchParams({ subjectTypeCd: "MEMBER", subjectRefVal: String(detail.member.MEMBER_ID) });
  const records = await admin.call<{ page: { items: { piiAccessLogId: number; screenFunctionCd: string; accessTypeCd: string; resultCd: string }[] } }>("GET", `/api/admin/pii-access-logs?${query}`);
  const record = records.page.items.find(x => x.screenFunctionCd === "MBR_MEMBER" && x.accessTypeCd === "VIEW" && x.resultCd === "SUCCESS");
  expect(record, "이번 전용 회원 상세 열람 기록").toBeTruthy();
  await page.goto(`/pii-access-logs?${query}&id=${record!.piiAccessLogId}`);
  await expect(card(page, "무엇을")).toContainText(String(detail.member.MEMBER_ID));
  await page.reload();
  await expect(card(page, "누가·어디서")).toBeVisible();
  await expect(card(page, "무엇을")).toBeVisible();
});

// 근거: sys_content.py SY-34 A — 점검 완료는 기간·조치 내용이 담긴 PII_ACCESS_REVIEW 작업 로그를 남긴다.
test("접속 기록 점검: 요약 → 점검 완료", async ({ page, admin }) => {
  await page.goto("/pii-access-logs/review");
  await expect(card(page, /^점검 요약/)).toBeVisible();
  await page.getByRole("button", { name: "점검 완료" }).click();
  const d = dialog(page, "접속 기록 점검 완료");
  const action = `이상 없음 확인 ${Date.now()}-${Math.random().toString(36).slice(2)}`;
  await d.getByRole("textbox", { name: "처리·조치 내용 (필수, 500자)" }).fill(action);
  const completed = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/admin/pii-access-review/complete");
  await d.getByRole("button", { name: "점검 완료", exact: true }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("status").first()).toBeVisible();
  const response = await completed;
  expect(response.ok()).toBe(true);
  const { adminActionLogId } = await response.json() as { adminActionLogId: number };
  const saved = await admin.call<{ actionTypeCd: string; referenceJson: string }>("GET", `/api/admin/admin-action-logs/${adminActionLogId}`);
  expect(saved.actionTypeCd).toBe("PII_ACCESS_REVIEW");
  expect(saved.referenceJson).toContain(action);
  await page.goto(`/action-logs?id=${adminActionLogId}`);
  await expect(page.locator("main")).toContainText(action);
  await page.reload();
  await expect(page.locator("main")).toContainText(action);
});

test("작업 로그 → 상세, 데이터 변경 로그 → 바뀐 값", async ({ page }) => {
  await page.goto("/action-logs");
  await firstRowDetail(page);
  await expect(card(page, "작업")).toBeVisible();
  await page.goto("/action-logs/data-changes");
  await firstRowDetail(page);
  await expect(card(page, "바뀐 값")).toBeVisible();
});
