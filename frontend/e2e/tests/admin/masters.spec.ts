import { type Page } from "@playwright/test";
import { browserNo } from "../../lib/admin";
import { dialog, expect, mdAdmin, test, choose } from "../../lib/adminFixtures";

// 관리자 10 상품 마스터 (IM-639~IM-644): 브랜드 A/S 안내 편집, 시즌 목표 편집, 관리 분류 찾기·검토 완료,
// 컬러 초안 → 승인·반려(등록자 ≠ 승인자라 초안은 김하늘 MD 세션 API, 결정은 화면의 최고 관리자) · 본인 등록 초안은 승인 단추 없음.
// 세 브라우저가 같은 행을 고치지 않게 브라우저마다 다른 행을 고른다.

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
const card = (page: Page, title: string | RegExp) =>
  page.getByRole("region", { name: "상세" }).locator("section").filter({ has: page.getByRole("heading", { level: 2, name: title }) });
const kst = (days = 0) => new Date(Date.now() + 9 * 3600_000 + days * 86400_000).toISOString().slice(0, 10);
const rand = () => Math.random().toString(36).slice(2, 5).toUpperCase().replace(/[^A-Z0-9]/g, "X");

// 근거: prd_content.py PC-231 A — A/S 안내의 저장값과 시험 전 값 복원을 다시 읽는다.
test("브랜드: 고르기 → A/S·품질보증 안내 편집", async ({ page, browserName }) => {
  await page.goto("/products/masters/brands");
  await page.getByRole("region", { name: "목록" }).locator("tbody tr").nth(browserNo(browserName)).click();
  await expect(page).toHaveURL(/id=\d+/);
  const c = card(page, /^A\/S·품질보증 안내/);
  await c.getByRole("button", { name: "편집" }).click();
  const d = dialog(page, /A\/S·품질보증 안내 편집$/);
  const original = await d.getByLabel(/^운영시간/).inputValue();
  const detailUrl = page.url();
  try {
    const hours = `평일 10:00~17:00 (E2E ${Date.now() % 100000})`;
    await d.getByLabel(/^운영시간/).fill(hours);
    await ok(page, /A\/S·품질보증 안내 편집$/, "저장");
    await expect(c).toContainText(hours);
    // 근거: prd_content.py PC-231 A — 저장한 A/S 안내를 다시 읽는다.
    await page.reload();
    await expect(c).toContainText(hours);
  } finally {
    await page.goto(detailUrl);
    await c.getByRole("button", { name: "편집" }).click();
    if (await d.getByLabel(/^운영시간/).inputValue() !== original) {
      await d.getByLabel(/^운영시간/).fill(original);
      await ok(page, /A\/S·품질보증 안내 편집$/, "저장");
    } else {
      await d.getByRole("button", { name: "취소", exact: true }).click();
    }
    await page.reload();
    await c.getByRole("button", { name: "편집" }).click();
    await expect(d.getByLabel(/^운영시간/)).toHaveValue(original);
    await d.getByRole("button", { name: "취소", exact: true }).click();
  }
});

// 근거: prd_content.py PC-246 A·PC-247 A — 시즌 목표의 저장값과 시험 전 값 복원을 다시 읽는다.
test("시즌: 운영 중·기획 중 시즌 고르기 → 시즌 목표 편집", async ({ page, browserName }) => {
  await page.goto("/products/masters/seasons");
  const rows = page.getByRole("region", { name: "목록" }).locator("tbody tr").filter({ hasNotText: /마감|취소/ });
  await expect(rows.filter({ hasText: /운영 중|기획 중/ }).first()).toBeVisible(); // 상태 이름이 오기 전에는 코드로 보여, 마감한 시즌도 함께 세어진다
  await rows.nth(browserNo(browserName) % (await rows.count())).click();
  const c = card(page, /^시즌 목표/);
  await c.getByRole("button", { name: "편집" }).click();
  const d = dialog(page, /시즌 목표 편집$/);
  const original = await d.getByLabel(/^목표 순매출/).inputValue();
  const detailUrl = page.url();
  try {
    const amt = String(1_000_000_000 + (Date.now() % 1000) * 1000);
    await d.getByLabel(/^목표 순매출/).fill(amt);
    await ok(page, /시즌 목표 편집$/, "저장");
    await expect(c).toContainText(Number(amt).toLocaleString("ko-KR"));
    // 근거: prd_content.py PC-246 A·PC-247 A — 저장한 목표 금액을 다시 읽는다.
    await page.reload();
    await expect(c).toContainText(Number(amt).toLocaleString("ko-KR"));
  } finally {
    await page.goto(detailUrl);
    await c.getByRole("button", { name: "편집" }).click();
    if (await d.getByLabel(/^목표 순매출/).inputValue() !== original) {
      await d.getByLabel(/^목표 순매출/).fill(original);
      await ok(page, /시즌 목표 편집$/, "저장");
    } else {
      await d.getByRole("button", { name: "취소", exact: true }).click();
    }
    await page.reload();
    await c.getByRole("button", { name: "편집" }).click();
    await expect(d.getByLabel(/^목표 순매출/)).toHaveValue(original);
    await d.getByRole("button", { name: "취소", exact: true }).click();
  }
});

// 근거: prd_content.py PC-216 A·PC-217 A·PC-218 A — 분류 기준과 검토 예정일을 저장하고 재조회한다.
test("관리 분류: 이름 찾기 → 고르기 → 검토 완료", async ({ page, browserName }) => {
  const name = ["재킷", "코트", "니트"][browserNo(browserName)];
  await page.goto("/products/masters/categories");
  await page.getByRole("textbox", { name: "이름 찾기" }).fill(name);
  await page.getByRole("tree", { name: "관리 분류" }).getByRole("button", { name, exact: true }).first().click();
  await expect(page).toHaveURL(/id=\d+/);
  const criteria = card(page, /^분류 기준/);
  await criteria.getByRole("button", { name: "편집", exact: true }).click();
  // 근거: C34-015 n4 접근 트리 — 값이 채워진 textarea도 접근 이름은 포함 기준이다.
  const edit = dialog(page, /분류 기준 편집$/);
  const original = await edit.getByRole("textbox", { name: "포함 기준", exact: true }).inputValue();
  const value = `분류 포함 기준 확인 ${Date.now()}`;
  try {
    await edit.getByRole("textbox", { name: "포함 기준", exact: true }).fill(value);
    await edit.getByRole("button", { name: "저장", exact: true }).click();
    await expect(edit).toBeHidden();
    await page.reload();
    await expect(criteria).toContainText(value);
  } finally {
    await criteria.getByRole("button", { name: "편집", exact: true }).click();
    await edit.getByRole("textbox", { name: "포함 기준", exact: true }).fill(original);
    await edit.getByRole("button", { name: "저장", exact: true }).click();
    await expect(edit).toBeHidden();
    await page.reload();
    await criteria.getByRole("button", { name: "편집", exact: true }).click();
    await expect(edit.getByRole("textbox", { name: "포함 기준", exact: true })).toHaveValue(original);
    await edit.getByRole("button", { name: "취소", exact: true }).click();
  }
  await card(page, /^기준 검토/).getByRole("button", { name: "검토 완료" }).click();
  const d = dialog(page, `검토 완료: ${name}`);
  await d.getByLabel("다음 검토 예정일 (오늘 뒤)").fill(kst(180));
  await ok(page, `검토 완료: ${name}`, "검토 완료");
  await expect(page.getByRole("status")).toContainText("검토 완료를 남겼습니다");
  await page.reload();
  await expect(card(page, /^기준 검토/)).toContainText(kst(180));
});

// 근거: prd_content.py PC-250 A·PC-255 A·PC-354 A — 화면 초안의 저장값은 재조회 후 남고 자기 승인은 금지된다.
test("컬러: 내가 만든 초안은 승인 못 함, MD 초안은 승인(firefox는 반려)", async ({ page, browserName }) => {
  // 화면에서 새 컬러 초안 (최고 관리자가 등록)
  const mine = `Q${rand()}`;
  await page.goto("/products/masters/colors");
  await page.getByRole("button", { name: "새 컬러" }).click();
  const n = dialog(page, "새 컬러");
  await n.getByLabel(/^코드/).fill(mine);
  await n.getByLabel(/^표준 이름/).fill(`E2E ${mine}`);
  await n.getByLabel(/^영문 이름/).fill(`E2E ${mine}`);
  await choose(n.getByRole("combobox", { name: /^계열/ }), { index: 1 });
  await ok(page, "새 컬러", "만들기");
  await page.reload();
  await page.getByRole("region", { name: "목록" }).locator("tbody tr").filter({ hasText: mine }).click();
  await expect(card(page, /^승인/)).toContainText("등록한 관리자는 승인·반려할 수 없습니다");
  const naming = card(page, /^이름·분류/);
  await naming.getByRole("button", { name: "편집", exact: true }).click();
  const edit = dialog(page, new RegExp(`^${mine} 이름·분류 편집$`));
  const english = `Saved color ${mine}`;
  await edit.getByLabel("영문 이름", { exact: true }).fill(english);
  await edit.getByRole("button", { name: "저장", exact: true }).click();
  await expect(edit).toBeHidden();
  await page.reload();
  await expect(naming).toContainText(english);

  // MD가 등록한 초안을 최고 관리자가 결정
  const code = `Z${rand()}`;
  const md = await mdAdmin();
  const o = await md.call<{ columns: Record<string, string>; codes: Record<string, [string, string][]> }>("GET", "/api/admin/product-masters/options");
  const family = o.codes[o.columns["PRD_COLOR.COLOR_FAMILY_CD"]][0][0];
  await md.call("POST", "/api/admin/product-masters/colors", { colorCd: code, colorNm: `E2E ${code}`, colorEnglishNm: `E2E ${code}`, colorFamilyCd: family, expectUpdatedAt: null });
  await md.close();
  await page.goto("/products/masters/colors?drafts=true");
  await expect(page.getByRole("checkbox", { name: "승인 대기만" })).toBeChecked();
  await page.getByRole("region", { name: "목록" }).locator("tbody tr").filter({ hasText: code }).click();
  const approve = browserName !== "firefox";
  await card(page, /^승인/).getByRole("button", { name: approve ? "승인" : "반려", exact: true }).click();
  await ok(page, new RegExp(`^${code} .* ${approve ? "승인" : "반려"}$`), approve ? "승인" : "반려");
  await expect(page.getByRole("status")).toContainText(approve ? "승인했습니다" : "반려했습니다");
});
