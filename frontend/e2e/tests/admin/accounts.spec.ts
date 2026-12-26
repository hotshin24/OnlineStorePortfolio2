import { type Page } from "@playwright/test";
import { dialog, expect, test, choose } from "../../lib/adminFixtures";

// 관리자 15 계정·역할 (IM-722~IM-727): 계정 발급 → 역할 부여 → 회수 → 정지 → 잠금 해제 → 퇴사,
// 역할 만들기 → 권한 표 바꾸기 → 사용 중지 → 다시 사용, 정기 점검 완료. 계정·역할 코드는 실행마다 새로 (재사용 금지 값).

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
/** 구역 카드 (제목 h2, 상세 칸 안의 가장 안쪽 section) */
const card = (page: Page, title: string | RegExp) =>
  page.locator("section").filter({ has: page.getByRole("heading", { level: 2, name: title, exact: typeof title === "string" }) }).last();
const uid = () => `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;
/** 처리 사유: 첫 사유 + 상세 */
async function reason(d: ReturnType<typeof dialog>) {
  await choose(d.getByRole("combobox", { name: "처리 사유" }), { index: 1 });
  await d.getByRole("textbox", { name: /^상세 사유/ }).fill("화면 테스트 처리");
}

// 근거: adm_content.py AD-2 A·AD-25 A — 계정별 역할 부여·회수와 퇴사 결과는 영속된다.
test("관리자 계정: 발급 → 역할 부여 → 회수 → 정지 → 잠금 해제 → 퇴사", async ({ page }) => {
  const id = `e2e${uid()}`;
  const phone = `010-9${String(Math.floor(Math.random() * 1e3)).padStart(3, "0")}-${String(Math.floor(Math.random() * 1e4)).padStart(4, "0")}`;
  await page.goto("/admin-users");
  await page.getByRole("button", { name: "계정 발급" }).click();
  const d = dialog(page, "관리자 계정 발급");
  await d.getByRole("textbox", { name: "로그인 ID (필수)" }).fill(id);
  await d.getByRole("textbox", { name: "사번 (필수)" }).fill(`E${uid()}`.slice(0, 12));
  await d.getByRole("textbox", { name: "이름 (필수)" }).fill("화면테스트");
  await d.getByRole("textbox", { name: /^휴대폰/ }).fill(phone);
  await choose(d.getByRole("combobox", { name: "역할 1" }), { index: 1 });
  await reason(d);
  await ok(page, "관리자 계정 발급", "발급");
  await expect(page).toHaveURL(/\/admin-users\/\d+/);
  await expect(card(page, "계정 상태")).toContainText("대기");

  // 역할 부여 → 회수
  await card(page, "역할").getByRole("button", { name: "역할 부여" }).click();
  const g = dialog(page, "화면테스트 역할 부여");
  await choose(g.getByRole("combobox", { name: "역할 (사용 중인 역할만)" }), { index: 2 });
  await reason(g);
  await ok(page, "화면테스트 역할 부여", "부여");
  const roles = card(page, "역할").locator("tbody tr");
  await page.reload();
  await expect(roles).toHaveCount(2);
  const grantedRole = await roles.last().locator("td").first().innerText();
  await roles.last().getByRole("button", { name: "회수" }).click();
  const r = dialog(page, /회수$/);
  await reason(r);
  await ok(page, /회수$/, "회수");
  await page.reload();
  // 근거: adm_content.py AD-11 A·MY-8 A — 회수는 삭제가 아니며 회수된 행을 보존한다.
  await expect(roles).toHaveCount(2);
  const revoked = roles.filter({ has: page.getByRole("cell", { name: grantedRole, exact: true }) });
  await expect(revoked).toHaveCount(1);
  await expect(revoked.locator("td").nth(2)).toContainText("회수");
  await expect(revoked.getByRole("button", { name: "회수", exact: true })).toHaveCount(0);

  // 정지 → 잠금 해제 → 퇴사
  await card(page, "계정 상태").getByRole("button", { name: "정지" }).click();
  await reason(dialog(page, /정지$/));
  await ok(page, /정지$/, "정지");
  await expect(card(page, "계정 상태")).toContainText("잠금 (관리자 정지)");
  await card(page, "계정 상태").getByRole("button", { name: "잠금 해제" }).click();
  await reason(dialog(page, /잠금 해제$/));
  await ok(page, /잠금 해제$/, "해제");
  await card(page, "계정 상태").getByRole("button", { name: "퇴사" }).click();
  const q = dialog(page, /퇴사 처리$/);
  await q.getByRole("textbox", { name: `확인: 로그인 ID ${id}를 그대로 적으세요` }).fill(id);
  await ok(page, /퇴사 처리$/, "퇴사");
  await expect(card(page, "계정 상태")).toContainText("퇴사");
  // 근거: adm_content.py AD-2 A(퇴사 계정 보존), C34-003 1항 — 퇴사 결과는 재조회에도 남는다.
  await page.reload();
  await expect(card(page, "계정 상태")).toContainText("퇴사");
});

// 근거: adm_content.py AD-25 A·sys_content.py SY-41 A — 지정한 역할의 조회 권한은 재조회한 편집 표에 보존된다.
test("역할: 만들기 → 권한 표 바꾸기 → 사용 중지 → 다시 사용", async ({ page }) => {
  const code = `E2E_${uid().toUpperCase()}`;
  const nm = `화면테스트 ${code.slice(-6)}`;
  await page.goto("/admin-roles");
  await page.getByRole("button", { name: "역할 만들기" }).click();
  const c = dialog(page, "역할 만들기");
  await c.getByRole("textbox", { name: /^역할 코드/ }).fill(code);
  await c.getByRole("textbox", { name: "이름" }).fill(nm);
  await reason(c);
  await ok(page, "역할 만들기", "만들기");
  await page.getByRole("region", { name: "목록" }).locator("tbody tr").filter({ hasText: code }).click();
  await expect(page.getByRole("heading", { level: 2, name: new RegExp(`^${nm}`) })).toBeVisible();

  await card(page, "권한 표").getByRole("button", { name: "권한 바꾸기" }).click();
  await card(page, "권한 표").getByRole("checkbox", { name: /조회$/ }).first().check();
  await card(page, "권한 표").getByRole("button", { name: "저장…" }).click();
  await reason(dialog(page, `${nm} 권한 표 저장`));
  await ok(page, `${nm} 권한 표 저장`, "저장");
  // 근거: adm_content.py 역할·권한, C34-003 1항 — 저장한 역할 권한을 새로 읽는다.
  await page.reload();
  await card(page, "권한 표").getByRole("button", { name: "권한 바꾸기" }).click();
  await expect(card(page, "권한 표").getByRole("checkbox", { name: /조회$/ }).first()).toBeChecked();
  await page.reload();

  await card(page, "역할 정보").getByRole("button", { name: "사용 중지" }).click();
  await reason(dialog(page, `${nm} 사용 중지`));
  await ok(page, `${nm} 사용 중지`, "사용 중지");
  await card(page, "역할 정보").getByRole("button", { name: "다시 사용" }).click();
  await reason(dialog(page, `${nm} 다시 사용`));
  await ok(page, `${nm} 다시 사용`, "다시 사용");
  await page.reload();
  await expect(card(page, "역할 정보").getByRole("button", { name: "사용 중지" })).toBeVisible();
});

test("접근 권한 정기 점검 완료", async ({ page }) => {
  await page.goto("/admin-roles/review");
  await page.getByRole("button", { name: "점검 완료" }).click();
  await dialog(page, "접근 권한 점검 완료").getByRole("textbox", { name: "점검 메모 (500자)" }).fill("분기 점검 (화면 테스트)");
  await ok(page, "접근 권한 점검 완료", "점검 완료");
  await expect(page.getByRole("status").first()).toBeVisible();
});
