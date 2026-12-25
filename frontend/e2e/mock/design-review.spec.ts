import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 설계·아키텍처 검토 화면 일곱 (13번, 설계검토-화면 A). 가짜 응답이라 여기서 통과해도 검사 결과가 맞다는 뜻이 아니다. 아래의 표와 값은 모양을 보이려고 지은 것이다.
const C = (MISMATCH: number | null, KNOWN: number | null, NOT_CHECKED: number | null, ERROR: number | null, MATCH: number | null) => ({ MISMATCH, KNOWN, NOT_CHECKED, ERROR, MATCH });
const head = { run: { runId: "r1", commit: "4214a4db5aaaa", endedAt: "2026-12-25T12:01:25", checkVersion: "a1b2c3d4", environment: "시험용 컴퓨터, DB 없이 저장소만", status: "DONE", scope: { tableCnt: 98, phases: [1], areas: ["SCHEMA_MATCH"], notComparedWhy: "2~4차 164개는 견줄 DDL이 없음" } }, serverCommit: "4214a4db5aaaa", rejectedWhy: null };
const ev = [{ side: "FILE", path: "db/migration/V10__pay.sql", line: 42, commit: "4214a4db5", value: "INT" }, { side: "DOC", path: "tools/pdfgen/pay/data.py", line: null, commit: null, value: "BIGINT" }];
const finding = { id: "doc|PAY_PAYMENT|FOO_CD", area: "SCHEMA_MATCH", item: "타입이 다름", domain: "PAY", table: "PAY_PAYMENT", column: "FOO_CD", sides: ["DOC", "FILE"], evidence: ev, designStatus: "CONFIRMED", result: "MISMATCH", foundBy: "RULE", severity: null, impact: null, options: [], note: null, handling: null, firstFoundAt: null, history: [] };
const opinion = { ...finding, id: "ai-1", area: "NORMALIZATION", item: "반복되는 칸이 보임", designStatus: "DRAFT", foundBy: "AI", severity: "MEDIUM", impact: "고칠 때 두 곳을 고쳐야 함", options: [{ title: "표를 나눔", pros: "한 곳만 고침", cons: "조인이 늘어남", recommended: true }], handling: { status: "ASSIGNED", adminNm: "담당" }, history: [{ at: "2026-12-25T12:00:00", what: "처음 찾음", commit: "4214a4db5", result: "MISMATCH" }] };
const summary = { ...head, counts: C(3, 7, 164, 0, 4120), aiOpinionCnt: null, domains: [{ domain: "PAY", tableCnt: 12, counts: C(3, 1, 4, 0, 500), aiOpinionCnt: 2, confirmedCnt: 10, draftCnt: null }, { domain: "ORD", tableCnt: 7, counts: C(null, null, null, null, null), aiOpinionCnt: null, confirmedCnt: null, draftCnt: null }],
  checks: [{ check: "documents", label: "설계 원본·정의서·ERD와 DDL", status: "DONE", examinedCnt: 12682, cannotSay: "설계가 알맞은지는 보지 않는다" }, { check: "locks", label: "잠금 차례", status: "ERROR", examinedCnt: null, cannotSay: "교착은 동시에 돌리는 시험만 안다" }],
  accuracy: [{ area: "SCHEMA_MATCH", foundBy: "RULE", publicCaseCnt: 20, hiddenCaseCnt: 5, recallPct: 100, falsePct: 0, targetRecallPct: 100, targetFalsePct: 0, fakeModel: null, modelNm: null, measuredAt: "2026-12-25T12:00:00" }, { area: "NORMALIZATION", foundBy: "AI", publicCaseCnt: null, hiddenCaseCnt: null, recallPct: null, falsePct: null, targetRecallPct: 70, targetFalsePct: 10, fakeModel: null, modelNm: null, measuredAt: null }] };
const pay = { ...head, domain: "PAY", counts: C(3, 1, 4, 0, 500), aiOpinionCnt: 2, findings: [finding], tables: [{ table: "PAY_PAYMENT", label: "결제", phase: 1, columnCnt: 40, designStatus: "CONFIRMED", counts: C(1, 0, 0, 0, 39) }, { table: "PAY_CLEAN", label: "깨끗한 표", phase: 1, columnCnt: 5, designStatus: "CONFIRMED", counts: C(0, 0, 0, 0, 5) }, { table: "PAY_LATER", label: "아직 없는 표", phase: 2, columnCnt: null, designStatus: "DRAFT", counts: C(null, null, 1, null, null) }] };
const col = (column: string, o: object) => ({ column, doc: "BIGINT", file: "BIGINT", db: "BIGINT", usageCnt: 3, result: "MATCH", evidence: ev, ...o });
const payment = { ...head, table: "PAY_PAYMENT", label: "결제", domain: "PAY", designStatus: "CONFIRMED", columns: [col("PAYMENT_ID", {}), col("FOO_CD", { file: "INT", result: "MISMATCH" }), col("BAR_CD", { db: null, usageCnt: null, result: "NOT_CHECKED" })],
  areas: [{ area: "LOCK_ORDER", result: "NOT_CHECKED", foundBy: "RULE", designStatus: "CONFIRMED", evidence: [], note: "동시에 돌리는 시험만 알 수 있음" }, { area: "NORMALIZATION", result: "MISMATCH", foundBy: "AI", designStatus: "DRAFT", evidence: ev, note: null }], decisions: [{ no: "PYC-1", title: "시험 결정", designStatus: "HISTORY", replacedBy: "PYC-2" }], findings: [finding] };
const compare = { ...head, comparedCnt: 100, counts: C(1, 0, 9, 0, 90), page: 1, size: 50, totalCnt: 1, items: [{ table: "PAY_PAYMENT", column: "FOO_CD", item: "타입", left: "BIGINT", right: null, result: "NOT_CHECKED", evidence: ev }] };
const live = { ...compare, baselineCommit: "954fd10a45", notice: "표와 칸의 구조만 견줍니다.", comparedCnt: 500, counts: C(1, 0, 2, 0, 497), items: [{ table: "ORD_ORDER", column: "FOO", item: "COLUMN · 실제 DB에 없음", left: "INT", right: null, result: "MISMATCH", evidence: [] }] };
const history = { ...head, runs: [{ runId: "r1", endedAt: "2026-12-25T12:01:25", commit: "4214a4db5aaaa", checkVersion: "v2", counts: C(3, 7, 164, 0, 4120), newCnt: 1, goneCnt: null }, { runId: "r0", endedAt: "2026-12-24T12:01:25", commit: "11111111aaaa", checkVersion: "v1", counts: C(5, 7, 164, 1, 4000), newCnt: null, goneCnt: null }],
  rechecks: [{ findingId: "x", item: "고친 결함", table: "PAY_PAYMENT", fixedCommit: "22222222aaaa", recheckedCommit: "4214a4db5aaaa", result: "MATCH", at: "2026-12-25T12:01:25" }, { findingId: "y", item: "돌지 못한 재검증", table: null, fixedCommit: null, recheckedCommit: "4214a4db5aaaa", result: "ERROR", at: "2026-12-25T12:01:25" }] };
const impact = { ...head, table: "PAY_PAYMENT", column: "FOO_CD", columns: ["PAYMENT_ID", "FOO_CD"], usages: [{ kind: "SERVER", path: "backend/src/main/resources/mapper/payment/PaymentMapper.xml", line: 10, how: "WRITE", match: "EXACT" }, { kind: "SCREEN", path: "frontend/admin/src/lib/payments.ts", line: 5, how: "UNKNOWN", match: "SIMILAR" }], limits: ["이름을 글로 이어 붙이는 SQL은 찾지 못함"] };
const ON = { SUMMARY: "ON", DOMAIN: "ON", TABLE: "ON", FINDINGS: "ON", COMPARE: "ON", HISTORY: "ON", IMPACT: "ON" };

async function open(page: Page, path: string, o: { screens?: object; screensStatus?: number; summary?: object; superAdmin?: boolean } = {}) {
  const asked: URL[] = [];
  await adminSession(page, ["SYS_AI:READ"], [], 200, o.superAdmin ?? true);
  await page.route("**/api/admin/design-review/**", (r) => {
    const u = new URL(r.request().url()), at = u.pathname.split("/design-review/")[1];
    asked.push(u);
    if (r.request().method() !== "GET") return json(r, { code: "METHOD" }, 405);
    if (at === "screens") return json(r, { screens: o.screens ?? ON }, o.screensStatus ?? 200);
    if (at === "findings") { const ai = u.searchParams.get("foundBy") === "AI", one = ai ? opinion : finding; return json(r, { ...head, page: 1, size: 50, totalCnt: 1, items: [one], selected: u.searchParams.get("id") === one.id ? one : null }); }
    const body = { summary: o.summary ?? summary, "domains/PAY": pay, "tables/PAY_PAYMENT": payment, compare, history, impact, "schema-check": live }[at];
    return body ? json(r, body) : json(r, { code: "NOT_FOUND", detail: "없음" }, 404);
  });
  await page.goto(`${ADMIN}${path}`);
  return asked;
}
/** 왼쪽 메뉴의 줄. 좁은 화면에서는 접혀 있어 보이는지가 아니라 있는지를 본다 */
const menu = (page: Page) => page.locator("#admin-nav a[href='/design-review']");
const kpi = (page: Page, list: string, name: string) => page.getByRole("list", { name: list }).getByRole("listitem").filter({ hasText: new RegExp(`^${name}`) });

test("전체: 커밋·검증한 때·환경·대상 범위를 보이고, 재지 못한 수와 재지 않은 정확도를 0으로 적지 않는다", async ({ page }) => {
  await open(page, "/design-review");
  const base = page.locator("dl[aria-label='검토의 기준']");
  for (const t of ["4214a4db", "12-25 12:01", "시험용 컴퓨터, DB 없이 저장소만", "테이블 98개 · 1차", "2~4차 164개는 견줄 DDL이 없음"]) await expect(base).toContainText(t);
  await expect(page.getByText("검사하지 않은 것은 문제가 없다는 뜻이 아닙니다.")).toBeVisible();
  await expect(kpi(page, "검토 요약", "다름")).toContainText("3");
  await expect(kpi(page, "검토 요약", "검사하지 않음")).toContainText("164");
  await expect(kpi(page, "검토 요약", "검사가 돌지 못함")).toContainText("0");
  await expect(kpi(page, "검토 요약", "AI의 의견")).toContainText("재지 못함");
  const ord = page.getByRole("row", { name: /^주문/ });
  await expect(ord.getByText("재지 못함")).toHaveCount(7);
  await expect(page.getByRole("row", { name: /^잠금 차례/ })).toContainText("돌지 못함");
  const ai = page.getByRole("group", { name: "정확도" }).getByRole("row", { name: /^정규화/ });
  await expect(ai.getByText("미검증")).toHaveCount(3);
  await expect(ai).not.toContainText(/(^|\D)0%/);
  await expect(menu(page)).toHaveCount(1);
});

test("기준: 옛 커밋, 모르는 커밋, 버린 파일, 일부만 돈 실행, 결과 없음을 각각 알린다", async ({ page }) => {
  await open(page, "/design-review", { summary: { ...summary, serverCommit: "9cb90ff2aaaa", rejectedWhy: "합계가 맞지 않음", run: { ...head.run, status: "PARTIAL", environment: null } } });
  await expect(page.getByText("지금 서버(9cb90ff2)와 다른 커밋의 결과입니다.")).toBeVisible();
  await expect(page.getByRole("alert")).toContainText("합계가 맞지 않음 아래는 그 앞의 결과입니다.");
  await expect(page.locator("dl[aria-label='검토의 기준']")).toContainText("일부 검사가 돌지 못함");
  await expect(page.locator("dl[aria-label='검토의 기준']")).toContainText("적혀 있지 않음");
  await open(page, "/design-review", { summary: { ...summary, serverCommit: null } });
  await expect(page.getByText("지금 서버의 커밋을 알 수 없어")).toBeVisible();
  await open(page, "/design-review", { summary: { ...summary, run: null, serverCommit: null } });
  await expect(page.getByText("검토한 결과가 아직 없습니다. 문제가 없다는 뜻이 아닙니다.")).toBeVisible();
  await expect(page.getByRole("list", { name: "검토 요약" })).toHaveCount(0);
});

test("켜기: 꺼진 서버와 권한 없는 관리자에게는 메뉴가 없고, 시험용 화면은 그렇게 적는다", async ({ page }) => {
  const tabs = page.getByRole("navigation", { name: "설계 검토" });
  await open(page, "/design-review", { screensStatus: 404 });
  await expect(page.getByText("이 서버에서는 이 화면을 켜지 않았습니다.")).toBeVisible();
  await expect(menu(page)).toHaveCount(0);
  await open(page, "/design-review/impact?table=PAY_PAYMENT", { screens: { ...ON, COMPARE: "OFF", IMPACT: "TRIAL" } });
  await expect(tabs.getByRole("link")).toHaveText(["전체", "결함과 권고", "이력", "영향도 (시험용)"]);
  await expect(page.getByText("시험용 화면입니다.")).toBeVisible();
  await open(page, "/design-review/compare", { screens: { ...ON, COMPARE: "OFF" } });
  await expect(page.getByText("이 서버에서는 이 화면을 켜지 않았습니다.")).toBeVisible();
  await expect(page.getByRole("list", { name: "비교한 수" })).toHaveCount(0);
  const asked = await open(page, "/design-review", { superAdmin: false });
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect(tabs).toHaveCount(0);
  await expect(page.getByRole("list", { name: "검토 요약" })).toHaveCount(0);
  expect(asked.filter((u) => u.pathname.endsWith("/screens"))).toHaveLength(0);
});

test("도메인과 표: 초안과 확정을 나누고, 거를 때 재지 못한 표를 숨기지 않는다", async ({ page }) => {
  await open(page, "/design-review/domains/PAY");
  const list = page.getByRole("group", { name: "테이블 목록" });
  await expect(list.getByRole("row", { name: /PAY_PAYMENT/ })).toContainText("확정");
  await expect(list.getByRole("row", { name: /PAY_LATER/ })).toContainText("초안 (승인 전)");
  await page.getByRole("checkbox", { name: /^다름이나 돌지 못함이 있는 것만/ }).check();
  await expect(list.getByRole("row")).toHaveCount(3);
  await expect(list.getByText("PAY_CLEAN")).toHaveCount(0);
  await page.getByRole("searchbox", { name: "찾기" }).fill("결제");
  await expect(list.getByRole("row")).toHaveCount(2);
  await list.getByRole("link", { name: "PAY_PAYMENT" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("PAY_PAYMENT · 결제");
  const cols = page.getByRole("group", { name: "컬럼 비교" });
  await expect(cols.getByRole("row"), "다른 것이 있으면 그것만 먼저").toHaveCount(2);
  await page.getByRole("checkbox", { name: "다른 것만 (1개)" }).uncheck();
  await expect(cols.getByRole("row", { name: /BAR_CD/ })).toContainText(/견줄 것이 없음.*재지 못함.*검사하지 않음/);
  await expect(page.getByRole("group", { name: "검토 항목" }).getByRole("row", { name: /정규화/ })).toContainText("AI의 의견 (확인 전)");
  await expect(page.getByRole("group", { name: "결정 목록" }).getByRole("row", { name: /PYC-1/ })).toContainText(/당시 기록.*PYC-2/);
});

test("결함: 처음에는 기계 검증이 찾은 것만 묻고, AI의 의견은 따로 고르며 그렇게 적는다", async ({ page }) => {
  const asked = await open(page, "/design-review/findings");
  await expect(page.getByRole("link", { name: "타입이 다름" })).toBeVisible();
  const first = asked.find((u) => u.pathname.endsWith("/findings"))!;
  expect(first.searchParams.get("foundBy")).toBe("RULE");
  expect(first.searchParams.get("result")).toBe("PROBLEM");
  await page.getByRole("link", { name: "타입이 다름" }).click();
  const detail = page.getByRole("region", { name: "상세" });
  await expect(detail).toContainText("db/migration/V10__pay.sql:42");
  await expect(detail).toContainText("정하지 않음");
  await expect(detail).not.toContainText("AI의 의견");
  await page.getByRole("combobox", { name: "찾은 쪽" }).click();
  await page.getByRole("option", { name: "AI의 의견 (확인 전)" }).click();
  await page.getByRole("link", { name: "반복되는 칸이 보임" }).click();
  await expect(detail.getByText("AI의 의견입니다. 사람이 확인하지 않았고, 기계 검증의 결과가 아닙니다.")).toBeVisible();
  await expect(detail).toContainText("초안 (승인 전)");
  await expect(detail.getByRole("row", { name: /표를 나눔/ })).toContainText("추천");
  await expect(detail.getByText("정하는 것은 사람입니다.")).toBeVisible();
  await expect(detail.getByRole("button"), "고치거나 적용하는 단추가 없음").toHaveCount(0);
  expect(asked.at(-1)!.searchParams.get("foundBy")).toBe("AI");
});

test("비교·이력·영향도: 견줄 것이 없는 값, 바뀐 검사 규칙, 돌지 못한 재검증, 찾는 방법의 한계를 적는다", async ({ page }) => {
  const asked = await open(page, "/design-review/compare");
  await expect(page.getByRole("group", { name: "비교 결과" }).getByRole("row", { name: /FOO_CD/ })).toContainText(/BIGINT.*견줄 것이 없음.*검사하지 않음/);
  await page.getByRole("combobox", { name: "견줄 두 쪽" }).click();
  await page.getByRole("option", { name: "파일과 실제 DB", exact: true }).click();
  await expect(page.getByRole("columnheader", { name: "실제 DB" })).toBeVisible();
  await expect.poll(() => asked.at(-1)!.searchParams.get("pair")).toBe("FILE,DB");
  expect(asked.some((u) => u.pathname.endsWith("/schema-check")), "단추를 누르기 전에는 실제 DB를 읽지 않음").toBe(false);
  await page.getByRole("button", { name: "실제 DB와 지금 견주기" }).click();
  await expect(page.getByRole("list", { name: "지금 견준 수" }).getByRole("listitem").filter({ hasText: "견줄 것이 없음" })).toContainText("2");
  await expect(page.getByRole("group", { name: "지금 견준 결과" }).getByRole("row", { name: /ORD_ORDER/ })).toContainText(/실제 DB에 없음.*견줄 것이 없음.*다름/);
  await page.getByRole("link", { name: "이력", exact: true }).click();
  await expect(page.getByRole("group", { name: "검토한 기록" }).getByRole("row").nth(1)).toContainText(/검사 규칙이 바뀜.*3.*1.*재지 못함/);
  const re = page.getByRole("group", { name: "재검증 기록" });
  await expect(re.getByRole("row", { name: /^고친 결함/ })).toContainText("고쳐짐");
  await expect(re.getByRole("row", { name: /^돌지 못한 재검증/ })).toContainText("검사가 돌지 못함");
  await page.getByRole("link", { name: "영향도", exact: true }).click();
  await expect(page.getByText("목록에 없다고 안전하다는 뜻이 아닙니다.")).toBeVisible();
  await page.getByRole("textbox", { name: "표 이름" }).fill("pay_payment");
  await page.getByRole("button", { name: "찾기" }).click();
  await expect(page.getByRole("group", { name: "서버 코드" }).getByRole("row", { name: /PaymentMapper/ })).toContainText(/쓰기.*이름이 정확히 같음/);
  await expect(page.getByRole("group", { name: "화면" }).getByRole("row", { name: /payments/ })).toContainText(/모름.*사람이 확인해야 함/);
  await expect(page.getByRole("group", { name: /^DB/ })).toContainText("쓰지 않는다는 뜻이 아닙니다.");
  await expect(page.getByText("이름을 글로 이어 붙이는 SQL은 찾지 못함")).toBeVisible();
  expect(asked.every((u) => u.pathname.includes("/design-review/")), "읽기만").toBe(true);
});

test("접근성과 좁은 화면: 일곱 화면 모두 위반이 없고 쪽이 옆으로 넘치지 않는다", async ({ page }) => {
  for (const path of ["", "/domains/PAY", "/tables/PAY_PAYMENT", `/findings?id=${encodeURIComponent(finding.id)}`, "/compare", "/history", "/impact?table=PAY_PAYMENT"]) {
    await open(page, `/design-review${path}`);
    await expect(page.locator("dl[aria-label='검토의 기준']")).toBeVisible();
    await expect(page.locator("main table").first()).toBeVisible();
    for (const width of [1280, 390]) {
      await page.setViewportSize({ width, height: 900 });
      expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth), `${path} ${width}px`).toBeLessThanOrEqual(0);
    }
    expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((v) => `${path} ${v.id}: ${v.nodes[0].html.slice(0, 120)}`)).toEqual([]);
  }
});
