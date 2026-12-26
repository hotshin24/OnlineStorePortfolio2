import { type Page } from "@playwright/test";
import { choose, expect, test } from "../../lib/adminFixtures";

const number = (n: number) => n.toLocaleString("ko-KR");
const dates = () => {
  const to = new Date(Date.now() + 9 * 3_600_000);
  return { from: new Date(to.getTime() - 29 * 86_400_000).toISOString().slice(0, 10), to: to.toISOString().slice(0, 10) };
};
type Product = { keyId: number; keyCd: string; keyNm: string; orderQty: number; orderAmt: number; canceledQty: number; canceledAmt: number; returnedQty: number; returnedAmt: number; netQty: number; netAmt: number };
type Member = { joinCnt: number; withdrawalConfirmedCnt: number; dormantConvertedCnt: number; dormantReleasedCnt: number };
type Attribution = { sourceNm: string; mediumNm: string; joinCnt: number; joinRt: number | string };
const unpack = <T>(raw: T[] | { rows: T[] }) => Array.isArray(raw) ? raw : raw.rows;
const table = (page: Page) => page.locator("main table").filter({ has: page.getByRole("columnheader", { name: "코드", exact: true }) });

// 근거: stat_content.py ST-24 A·ST-10 A, prd_content.py PC-334 A~PC-337 A — 상품 순위는 선택한 현재 묶음의 판매 일 집계를 읽는다.
test("상품 통계: 브랜드·관리 분류로 바꾸면 수량·금액이 재조회와 같고 새로고침에도 남는다", async ({ page, admin }) => {
  const range = dates();
  await page.goto(`/stats/products?${new URLSearchParams({ ...range, groupBy: "STYLE", limit: "500" })}`);
  for (const group of ["BRAND", "CATEGORY"]) {
    await choose(page.getByRole("combobox", { name: "묶음 기준" }), group);
    const response = page.waitForResponse(r => {
      const u = new URL(r.url());
      return u.pathname === "/api/admin/stats/products" && u.searchParams.get("groupBy") === group && r.request().method() === "GET";
    });
    await page.getByRole("button", { name: "조회", exact: true }).click();
    expect((await response).ok()).toBe(true);
    await expect(page).toHaveURL(new RegExp(`groupBy=${group}`));
    const query = new URLSearchParams({ ...range, groupBy: group, limit: "500" });
    const rows = unpack(await admin.call<Product[] | { rows: Product[] }>("GET", `/api/admin/stats/products?${query}`));
    expect(rows.length, `${group}: 양수 판매 자료가 필요함; 빈 표는 업무 수치 검증이 아님`).toBeGreaterThan(0);
    const check = async () => {
      await expect(table(page).locator("tbody tr")).toHaveCount(rows.length);
      for (const [index, r] of rows.entries()) {
        const row = table(page).locator("tbody tr").nth(index);
        await expect(row.locator("td").nth(1)).toHaveText(String(r.keyCd ?? "-"));
        await expect(row.locator("td").nth(2)).toHaveText(String(r.keyNm ?? "-"));
        // PC-337 A: 순판매는 판매에서 취소·반품을 뺀다. 서버 계산도 화면과 별도로 검증한다.
        expect(r.netQty).toBe(r.orderQty - r.canceledQty - r.returnedQty);
        expect(r.netAmt).toBe(r.orderAmt - r.canceledAmt - r.returnedAmt);
        const expected = [r.orderQty, r.orderAmt, r.canceledQty, r.canceledAmt, r.returnedQty, r.returnedAmt, r.netQty, r.netAmt];
        for (const [i, value] of expected.entries()) {
          expect(Number.isSafeInteger(value)).toBe(true);
          await expect(row.locator("td").nth(i + 3)).toHaveText(`${number(value)}${i % 2 ? "원" : ""}`);
        }
      }
    };
    await check();
    await page.reload();
    await check();
  }
});

// 근거: stat_content.py ST-11 A — 기간의 가입·탈퇴 확정·휴면 전환·해제 사건 수는 일자×가입 채널 행의 합이다.
test("회원 통계: 채널을 PC로 바꾸고 네 사건 합계를 재조회·새로고침으로 대조한다", async ({ page, admin }) => {
  const range = dates();
  await page.goto(`/stats/members?${new URLSearchParams(range)}`);
  await choose(page.getByRole("combobox", { name: "가입 채널" }), "PC");
  const response = page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/stats/members" && new URL(r.url()).searchParams.get("channel") === "PC" && r.request().method() === "GET");
  await page.getByRole("button", { name: "조회", exact: true }).click();
  expect((await response).ok()).toBe(true);
  await expect(page).toHaveURL(/channel=PC/);
  const rows = unpack(await admin.call<Member[] | { rows: Member[] }>("GET", `/api/admin/stats/members?${new URLSearchParams({ ...range, channel: "PC" })}`));
  expect(rows.length, "PC 채널 일별 집계 자료 필요").toBeGreaterThan(0);
  const keys = ["joinCnt", "withdrawalConfirmedCnt", "dormantConvertedCnt", "dormantReleasedCnt"] as const;
  const total = keys.map(key => rows.reduce((n, row) => { expect(Number.isSafeInteger(row[key])).toBe(true); return n + row[key]; }, 0));
  const check = async () => {
    // 근거: stat_content.py ST-11 A — 실제 th로 합계 행을 찾아 네 사건 합계를 대조한다.
    const row = page.locator("main table tbody tr").filter({ has: page.locator("th").filter({ hasText: /^기간 합계$/ }) });
    await expect(row).toHaveCount(1);
    for (const [i, value] of total.entries()) await expect(row.locator("td").nth(i + 1)).toHaveText(number(value));
  };
  await check(); await page.reload(); await check();
});

// 근거: stat_content.py ST-23 A·IM-762 A — 유입 경로는 선택한 방문 기준·출처/매체로 가입 행을 묶어 조회한다.
test("유입 경로: 첫 방문·출처와 매체로 조회하면 각 행과 가입 합계가 재조회·새로고침에 보존된다", async ({ page, admin }) => {
  const range = dates();
  await page.goto(`/stats/members/attribution?${new URLSearchParams(range)}`);
  await choose(page.getByRole("combobox", { name: "기준", exact: true }), "FIRST_VISIT");
  await choose(page.getByRole("combobox", { name: "묶음", exact: true }), "SOURCE_MEDIUM");
  const response = page.waitForResponse(r => {
    const u = new URL(r.url());
    return u.pathname === "/api/admin/stats/members/attribution" && u.searchParams.get("basis") === "FIRST_VISIT" && u.searchParams.get("groupBy") === "SOURCE_MEDIUM" && r.request().method() === "GET";
  });
  await page.getByRole("button", { name: "조회", exact: true }).click();
  expect((await response).ok()).toBe(true);
  await expect(page).toHaveURL(/basis=FIRST_VISIT/);
  await expect(page).toHaveURL(/groupBy=SOURCE_MEDIUM/);
  const rows = await admin.call<Attribution[]>("GET", `/api/admin/stats/members/attribution?${new URLSearchParams({ ...range, basis: "FIRST_VISIT", groupBy: "SOURCE_MEDIUM" })}`);
  expect(rows.length, "기간 내 가입 자료가 필요함; 빈 표를 통과시키지 않음").toBeGreaterThan(0);
  const total = rows.reduce((n, r) => { expect(Number.isSafeInteger(r.joinCnt)).toBe(true); return n + r.joinCnt; }, 0);
  const check = async () => {
    const t = page.locator("main table").filter({ has: page.getByRole("columnheader", { name: "매체", exact: true }) });
    await expect(t.locator("tbody tr")).toHaveCount(rows.length);
    for (const [i, r] of rows.entries()) {
      const cells = t.locator("tbody tr").nth(i).locator("td");
      for (const [j, value] of [r.sourceNm ?? "", r.mediumNm ?? "", number(r.joinCnt), String(r.joinRt ?? "")].entries()) await expect(cells.nth(j)).toHaveText(value);
    }
    await expect(t.locator("tfoot tr td").nth(1)).toHaveText(number(total));
  };
  await check(); await page.reload(); await check();
  // ST-23 A·CM-51 A: 최대 3개월(양 끝 포함)이므로 같은 일자의 3개월 전은 하루 초과다.
  const end = new Date(`${range.to}T00:00:00Z`);
  end.setUTCDate(1); // 월말의 짧은 달 보정을 피하고 정확히 하루 초과한 경계를 만든다.
  const excessive = new Date(end);
  excessive.setUTCMonth(excessive.getUTCMonth() - 3);
  await page.getByLabel("시작일", { exact: true }).fill(excessive.toISOString().slice(0, 10));
  await page.getByLabel("종료일", { exact: true }).fill(end.toISOString().slice(0, 10));
  const rejected = page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/stats/members/attribution" && r.request().method() === "GET");
  await page.getByRole("button", { name: "조회", exact: true }).click();
  const failure = await rejected;
  expect(failure.status()).toBe(400);
  expect((await failure.json()).code).toBe("STAT_PERIOD_INVALID");
  await expect(page.getByRole("alert")).toBeVisible();
  await page.getByLabel("시작일", { exact: true }).fill(range.from);
  await page.getByLabel("종료일", { exact: true }).fill(range.to);
  await page.getByRole("button", { name: "조회", exact: true }).click();
  await expect(page.getByRole("alert")).toHaveCount(0);
  await check(); await page.reload(); await check();
});
