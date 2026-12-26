import { type Page } from "@playwright/test";
import { browserNo } from "../../lib/admin";
import { dialog, expect, test, choose } from "../../lib/adminFixtures";

// 관리자 13 운영 설정 (IM-697~IM-704): 정책값 수정 → 되돌림, 화면 수정 불가 값, 영업일 달력 회사 휴무 → 평일로 되돌리기,
// 외부 업체 등록 → 편집 → 사용 중지 → 다시 사용. 세 브라우저가 같은 행을 고치지 않게 브라우저마다 다른 정책 키·날짜·업체.

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
/** 구역 카드 (제목 h2, 상세 칸 안의 가장 안쪽 section) */
const card = (page: Page, title: string | RegExp) =>
  page.locator("section").filter({ has: page.getByRole("heading", { level: 2, name: title, exact: typeof title === "string" }) }).last();

// 근거: 공통코드 정책명세 common_content.py(CM-16 A, CM-20 A) — 정책값 변경은 값 행을 덮어쓰므로 재조회에도 변경·복원 값이 남는다.
test("정책값: 수정 → 되돌림, 까닭 필수, 삭제 기간·승인 기준 값은 화면에서 못 바꿈", async ({ page, browserName, admin }) => {
  // 접속 기록 점검 기준값 (다른 화면 테스트가 쓰지 않는 값)
  const key = ["PII_ACCESS_REVIEW_BULK_DOWNLOAD_SUBJECT_COUNT", "PII_ACCESS_LOG_REVIEW_CYCLE", "PII_ACCESS_REVIEW_AUTHENTICATION_FAILURE_COUNT"][browserNo(browserName)];
  await page.goto("/codes?policy=Y&group=SYSTEM_POLICY");
  const row = (k: string) => page.locator("main tbody tr").filter({ hasText: k });
  await expect(row("PII_ACCESS_LOG_RETENTION_PERIOD")).toContainText("화면에서 바꿀 수 없음");
  const before = (await row(key).locator("b").textContent())!.trim();
  const group = await admin.call<{ values: { codeId: number; codeCd: string }[] }>("GET", "/api/admin/codes/groups/SYSTEM_POLICY");
  const codeId = group.values.find(x => x.codeCd === key)!.codeId;
  const change = async (to: string) => {
    await row(key).getByRole("button", { name: "수정" }).click();
    const d = dialog(page, `정책값 ${key}`);
    await d.getByRole("textbox", { name: /^새 값/ }).fill(to);
    await expect(d.getByRole("button", { name: "저장", exact: true })).toBeDisabled();   // 까닭이 없으면 저장할 수 없음 (CM-61 A)
    await d.getByLabel("바꾸는 까닭 (필수)").fill("화면 시험");
    await ok(page, `정책값 ${key}`, "저장");
    await page.reload();
    await expect(row(key).locator("b")).toHaveText(to);
  };
  try {
    const changed = String(Number(before) + 1);
    await change(changed);
    // 근거: common_content.py CM-20 A·sys_content.py SY-5 A — 정책값의 이전·이후 값이 같은 변경 로그에 기록된다.
    const logs = await admin.call<{ items: { dataChangeLogId: number }[] }>("GET", `/api/admin/data-change-logs?targetTableNm=SYS_CODE&targetId=${codeId}&changedColumn=ATTR1_VAL`);
    expect(logs.items.length).toBeGreaterThan(0);
    const logId = logs.items[0].dataChangeLogId;
    const saved = await admin.call<{ beforeValueJson: string; afterValueJson: string; adminActionLogId: number }>("GET", `/api/admin/data-change-logs/${logId}`);
    expect(JSON.parse(saved.beforeValueJson)).toMatchObject({ ATTR1_VAL: before });
    expect(JSON.parse(saved.afterValueJson)).toMatchObject({ ATTR1_VAL: changed });
    // 근거: sys_content.py SY-5 A·C34-017 F036 — 해당 작업의 변경 목록에서 같은 변경 ID와 전후 값으로 이어져야 한다.
    expect(Number.isSafeInteger(saved.adminActionLogId)).toBe(true);
    const action = await admin.call<{ dataChanges: { dataChangeLogId: number }[] }>("GET", `/api/admin/admin-action-logs/${saved.adminActionLogId}`);
    expect(action.dataChanges.map(c => c.dataChangeLogId)).toContain(logId);
    await page.goto(`/action-logs?id=${saved.adminActionLogId}`);
    const changedValues = card(page, /^이 작업으로 바뀐 값/);
    const changeLink = changedValues.locator(`a[href$="&id=${logId}"]`);
    await expect(changeLink).toHaveCount(1);
    await page.reload();
    await changeLink.click();
    await expect(page).toHaveURL(new RegExp(`adminActionLogId=${saved.adminActionLogId}&id=${logId}$`));
    const values = card(page, "바뀐 값").getByRole("row").filter({ hasText: "ATTR1_VAL" });
    await expect(values.locator("td").nth(1)).toHaveText(before);
    await expect(values.locator("td").nth(2)).toHaveText(changed);
    await page.reload();
    await expect(values.locator("td").nth(2)).toHaveText(changed);
  } finally {
    await page.goto("/codes?policy=Y&group=SYSTEM_POLICY");
    await change(before);
  }
  await page.goto("/codes?policy=Y&group=STOCK_POLICY");
  await expect(row("STOCKTAKE_APPROVAL_QTY")).toContainText("승인 기준이라 화면에서 바꿀 수 없음");
  await expect(row("STOCKTAKE_APPROVAL_QTY").getByRole("button", { name: "수정" })).toHaveCount(0);
});

// 근거: 시스템 정책명세 sys_content.py 영업일 달력(SY-21 A, SY-32 A) — 회사 휴무에도 법정 영업일은 보존하고 평일 복원이 저장된다.
test("영업일 달력: 평일 하루를 회사 휴무로 → 평일로 되돌리기", async ({ page, browserName }) => {
  const d = new Date(Date.now() + 9 * 3600_000);
  const month = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 3, 1)).toISOString().slice(0, 7);
  await page.goto(`/business-calendar?month=${month}`);
  const day = page.locator("button[title*='평일 · 법정 Y']").nth(browserNo(browserName) * 3);
  const originalTitle = (await day.getAttribute("title"))!;
  const date = originalTitle.slice(0, 10);
  try {
    await day.click();
    const w = dialog(page, new RegExp(`^${date}`));
    await w.getByRole("radio", { name: /^회사 휴무/ }).check();
    await w.getByRole("textbox", { name: "휴일 이름 (30자)" }).fill("E2E 휴무");
    await ok(page, new RegExp(`^${date}`), "저장");
    await expect(page.getByRole("status")).toContainText(`${date}을 회사 휴무(으)로 저장했습니다`);
    await page.reload();
    const holiday = page.locator(`button[title^='${date} E2E 휴무']`);
    await expect(holiday).toHaveAttribute("title", /법정 Y/);
  } finally {
    await page.goto(`/business-calendar?month=${month}`);
    if (await page.locator(`button[title^='${date} ']`).getAttribute("title") !== originalTitle) {
      await page.locator(`button[title^='${date} ']`).click();
      const w = dialog(page, new RegExp(`^${date}`));
      await w.getByRole("radio", { name: /^평일로 되돌리기/ }).check();
      await ok(page, new RegExp(`^${date}`), "저장");
      await expect(page.getByRole("status")).toContainText(`${date}을 평일로 되돌렸습니다`);
    }
    await page.reload();
    await expect(page.getByTitle(originalTitle, { exact: true })).toBeVisible();
  }
});

// 근거: 시스템 정책명세 sys_content.py 외부 업체(SY-20 A) — 업체 코드는 보존하고 중지 사유·사용 상태를 저장한다.
test("외부 업체: 등록 → 편집 → 사용 중지 → 다시 사용", async ({ page }) => {
  const code = `E2E_${Date.now().toString(36).toUpperCase()}${Math.floor(Math.random() * 100)}`;
  await page.goto("/vendors");
  await page.getByRole("button", { name: "업체 등록" }).click();
  const c = dialog(page, "외부 업체 등록");
  await choose(c.getByRole("combobox", { name: "유형" }), { index: 1 });
  await c.getByRole("textbox", { name: /^업체 코드/ }).fill(code);
  await c.getByRole("textbox", { name: "이름 (50자)" }).fill(`화면 테스트 업체 ${code}`);
  await ok(page, "외부 업체 등록", "등록");
  await expect(page).toHaveURL(/id=\d+/);
  await card(page, "업체 정보").getByRole("button", { name: "편집" }).click();
  const e = dialog(page, `업체 ${code} 편집`);
  await e.getByRole("textbox", { name: "고객센터 전화 (20자)" }).fill("02-1234-5678");
  await ok(page, `업체 ${code} 편집`, "저장");
  await page.reload();
  await expect(card(page, "업체 정보")).toContainText(code);
  await expect(card(page, "업체 정보")).toContainText("02-1234-5678");
  await card(page, "사용 상태").getByRole("button", { name: "사용 중지" }).click();
  await dialog(page, `${code} 사용 중지`).getByRole("textbox", { name: "중지 사유 (필수)" }).fill("계약 종료 (화면 테스트)");
  await ok(page, `${code} 사용 중지`, "사용 중지");
  await page.reload();
  await expect(card(page, "사용 상태")).toContainText("계약 종료 (화면 테스트)");
  await card(page, "사용 상태").getByRole("button", { name: "다시 사용" }).click();
  await ok(page, `${code} 다시 사용`, "다시 사용");
  await page.reload();
  await expect(card(page, "업체 정보")).toContainText("02-1234-5678");
  await expect(card(page, "사용 상태").getByRole("button", { name: "사용 중지" })).toBeVisible();
});

// 근거: common_content.py CM-19 A·CM-22 A — CHECK 없는 일반 그룹은 값 추가·이름 변경·사용 중지가 가능하고 행은 보존한다.
test("공통코드 값: 새 값 생성 → 이름 변경 → 재조회 → 사용 중지", async ({ page, admin }) => {
  type Value = { codeId: number; codeCd: string; codeNm: string; useYn: string; rowVer: number };
  type Group = { codeGroupCd: string; checkColumnCnt: number; policyGroupYn: string; attrs: unknown[]; values: Value[] };
  const groups = await admin.call<Group[]>("GET", "/api/admin/codes/groups");
  let group: Group | undefined;
  for (const g of groups.filter(g => g.checkColumnCnt === 0 && g.policyGroupYn !== "Y")) {
    const detail = await admin.call<Group>("GET", `/api/admin/codes/groups/${g.codeGroupCd}`);
    if (detail.attrs.length === 0) { group = detail; break; }
  }
  expect(group, "필수 속성이 없는 편집 가능 그룹 필요").toBeTruthy();
  const path = `/api/admin/codes/groups/${group!.codeGroupCd}`;
  const code = `E2E_${Date.now().toString(36).toUpperCase()}_${Math.random().toString(36).slice(2, 8).toUpperCase()}`;
  const read = async () => (await admin.call<Group>("GET", path)).values.find(v => v.codeCd === code);
  const row = () => page.locator("main tbody tr").filter({ hasText: code });
  try {
    await page.goto(`/codes?group=${group!.codeGroupCd}`);
    await page.getByRole("button", { name: "값 추가", exact: true }).click();
    const d = dialog(page, `${group!.codeGroupCd}에 값 추가`);
    await expect(d.getByRole("button", { name: "더하기", exact: true })).toBeDisabled();
    await d.getByLabel(/^코드 /).fill(code);
    await d.getByLabel("이름", { exact: true }).fill(code);
    await d.getByLabel("영문 이름", { exact: true }).fill(code);
    await d.getByRole("button", { name: "더하기", exact: true }).click();
    await expect(d).toBeHidden();
    await page.reload();
    await expect(row()).toContainText(code);
    expect(await read()).toMatchObject({ codeNm: code, useYn: "Y" });
    await row().getByRole("button", { name: "수정", exact: true }).click();
    const edit = dialog(page, `${group!.codeGroupCd}.${code} 수정`);
    await edit.getByLabel("이름", { exact: true }).fill(`${code} 수정`);
    await edit.getByRole("button", { name: "저장", exact: true }).click();
    await expect(edit).toBeHidden();
    await page.reload();
    await expect(row()).toContainText(`${code} 수정`);
    expect((await read())?.codeNm).toBe(`${code} 수정`);
  } finally {
    const value = await read();
    if (value?.useYn === "Y") await admin.call("PUT", `/api/admin/codes/values/${value.codeId}`, { codeNm: value.codeNm, codeEnglishNm: code, useYn: "N", rowVer: value.rowVer });
    if (value) { expect((await read())?.useYn).toBe("N"); await page.reload(); await expect(row()).toContainText("N"); }
  }
});
