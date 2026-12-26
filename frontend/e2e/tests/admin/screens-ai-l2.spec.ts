import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { request, type Locator, type Page } from "@playwright/test";
import { adminLogin } from "../../lib/admin";
import { expect, test } from "../../lib/adminFixtures";
import { ADMIN, ADMIN_PASSWORD, ADMIN_STATE, BACKEND } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { snapshot, sql } from "../../lib/l2db";

// 관리자 AI 화면의 실제 서버 시험 (30번): 진짜 백엔드와 DB, 테스트 모델 (유료 호출 없음). ai-l2.spec.ts가 보는 실행의 흐름은 다시 보지 않는다.
// 화면의 값은 답이 아니라 DB에서 따로 읽은 값과 견준다. 모든 표를 앞뒤로 비교하므로 한 번에 하나: bash scripts/l2.sh test <도우미,…> tests/admin/ai-l2 …
const ON = (process.env.AI_L2 ?? "").split(",");
const SCRIPT = process.env.SHOP_AI_FAKE_SCRIPT ?? "";
const HUMAN = "최종 판단과 승인은 사람이 합니다.", FAKE = "테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답";
const WH_STATE = join(dirname(ADMIN_STATE), "wh.json");
const digits = (s: string | null | undefined) => Number((s ?? "").replace(/[^0-9.-]/g, ""));
const esc = (s: string) => s.replace(/\\/g, "\\\\").replace(/'/g, "''");

/** 테스트 모델의 대본 맨 앞에 한 줄을 둔다. 서버가 부를 때마다 파일을 다시 읽는다. 시험이 끝나면 되돌린다 */
let original: string | undefined;
function script(agent: string, tools: object[], reply: object | string) {
  const now = readFileSync(SCRIPT, "utf8");   // 한 시험이 여러 줄을 넣으면 쌓인다
  original ??= now;
  writeFileSync(SCRIPT, JSON.stringify([{ agent, tools, reply }, ...JSON.parse(now)]));
}
const answer = (o: object) => ({ text: "테스트 모델의 답입니다.", tables: [], links: [], checkPoints: [], drafts: [], sources: [], products: [], ...o });

const read = (t: Locator) => t.evaluate((x) => ({ head: [...x.querySelectorAll("thead th")].map((c) => c.textContent ?? ""), rows: [...x.querySelectorAll("tbody tr")].map((r) => [...r.children].map((c) => c.textContent ?? "")) }));
const card = (page: Page, title: string) => page.locator("section", { has: page.getByRole("heading", { name: new RegExp(`^${title}`) }) }).last();
/** 조회 시각 안내와 답 본문은 별개 문단이다. 본문 끝의 사람 승인 원칙은 그대로 검사한다. */
async function decisionText(art: Locator): Promise<string> {
  await expect(art.locator("p").filter({ hasText: /^\d{2}-\d{2} .*조회한 자료로 답했습니다\. 그 뒤에 바뀐 내용은 들어 있지 않습니다\.$/ })).toBeVisible();
  const body = art.locator("p").filter({ hasText: HUMAN });
  await expect(body).toHaveCount(1);
  const text = (await body.innerText()).trim();
  expect(text.endsWith(HUMAN), "답 본문의 끝 문장").toBe(true);
  return text;
}
/** 카드의 첫 예시 질문을 누르고 답을 기다린다. 업무 API로 나간 쓰기 요청이 없어야 한다 */
async function ask(page: Page, title: string): Promise<Locator> {
  const posts: string[] = [];
  page.on("request", (r) => { if (r.method() !== "GET") posts.push(`${r.method()} ${new URL(r.url()).pathname}`); });
  const box = card(page, title);
  await box.getByRole("list", { name: "예시 질문" }).getByRole("button").first().click();
  const art = box.getByRole("article", { name: "AI 답" });
  await expect(art.or(box.getByRole("alert"))).toBeVisible({ timeout: 130_000 });
  await expect(art, await box.innerText()).toContainText(FAKE);
  expect(posts).toEqual(["POST /api/admin/ai/runs"]);
  return art;
}
/** 물류 담당(wh.ich)의 화면. 인증번호는 60초에 한 번이라 로그인을 저장해 두고 다시 쓴다 */
async function asWarehouse(page: Page, path: string) {
  let c = existsSync(WH_STATE) ? await request.newContext({ storageState: WH_STATE }) : null;
  if (!c || !(await c.get(BACKEND + "/api/admin/me")).ok()) {
    await c?.dispose();
    c = await request.newContext({ storageState: { cookies: [], origins: [] } });
    await adminLogin(c, "wh.ich", ADMIN_PASSWORD);
    await c.storageState({ path: WH_STATE });
  }
  await page.context().clearCookies();
  await page.context().addCookies((await c.storageState()).cookies);
  await c.dispose();
  const agents = page.waitForResponse((r) => r.url().endsWith("/api/admin/ai/agents"));
  await page.goto(ADMIN + path);
  const list = (await (await agents).json()) as { agentCd: string }[];
  return list.map((a) => a.agentCd);
}

if (ON.some((x) => ["PRODUCT_DRAFT", "AD_LABEL_REVIEW", "PRICE_REVIEW", "SALES_ANALYST", "BUSINESS_SIMULATOR", "OPERATIONS_MEETING"].includes(x))) {
  test.describe.configure({ mode: "default", timeout: 180_000 });
  test.beforeEach(async ({}, info) => {
    const title = info.title;
    const codes = title.startsWith("상품 설명 초안:") ? ["PRODUCT_DRAFT"]
      : title.startsWith("표시·광고 점검:") ? ["AD_LABEL_REVIEW"]
      : title.startsWith("가격 결재 검토:") ? ["PRICE_REVIEW"]
      : /^(상품 판매|회원 통계) 분석:/.test(title) ? ["SALES_ANALYST"]
      : title.startsWith("경영 시뮬레이터:") ? ["BUSINESS_SIMULATOR"]
      : title.startsWith("물류 담당:") ? ["PRICE_REVIEW", "PRODUCT_DRAFT", "AD_LABEL_REVIEW", "SALES_ANALYST", "BUSINESS_SIMULATOR"]
      : title.startsWith("운영 회의실:") ? ["OPERATIONS_MEETING", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"] : [];
    expect(codes.length, `도우미 준비 매핑 없음: ${title}`).toBeGreaterThan(0);
    await startAgents(...codes);
  });
  test.afterEach(() => { if (original !== undefined) { writeFileSync(SCRIPT, original); original = undefined; } });
}

if (ON.includes("PRODUCT_DRAFT")) {
  const draft = () => sql(`SELECT s.STYLE_ID, s.STYLE_NO, c.ITEM_NOTICE_JSON, c.MANUFACTURING_COUNTRY_JSON, c.SUMMARY_DESC FROM PRD_STYLE s JOIN PRD_STYLE_CONTENT c USING (STYLE_ID) WHERE s.REGISTRATION_STATUS_CD = 'DRAFT' AND JSON_CONTAINS_PATH(c.ITEM_NOTICE_JSON, 'one', '$."소재"') ORDER BY s.STYLE_ID LIMIT 1`)[0];

  test("상품 설명 초안: 고시에 없는 소재와 나라를 알리고, 편집 창에만 들어가며, 저장을 눌러야 DB가 바뀐다", async ({ page }) => {
    const [id, no, notice, country, old] = draft();
    expect(notice).toContain("울");           // 시험의 전제: 고시의 소재는 울, 제조국은 한국
    expect(notice.toLowerCase()).not.toMatch(/cashmere|캐시미어/);
    expect(country).not.toContain("FR");
    const value = "A soft wool cardigan with a touch of cashmere, made in France.";
    script("PRODUCT_DRAFT", [{ name: "style_info", args: { styleNo: no } }], answer({ drafts: [{ field: "summaryDesc", value }] }));
    const before = snapshot();
    await page.goto(`${ADMIN}/products/styles/${id}`);
    const art = await ask(page, "AI 상품 설명 초안");
    await expect(art).toContainText(value);
    const warn = art.getByText("확인 필요:").locator("..");
    await expect(warn).toContainText("cashmere");
    await expect(warn).toContainText("France");
    await expect(warn).not.toContainText("wool");   // 고시에 있는 소재는 묻지 않는다
    await art.getByRole("button", { name: "이 칸에 넣기" }).click();
    if (old && old !== "NULL") await art.getByRole("button", { name: "바꿔 넣기" }).click();
    const d = page.getByRole("dialog", { name: "상세 콘텐츠" });
    await expect(d.getByRole("textbox", { name: "요약 설명 · AI 제안 (확정 전)" })).toHaveValue(value);
    expect(snapshot(), "저장을 누르기 전에 업무 표가 바뀜").toEqual(before);
    await d.getByRole("button", { name: "저장", exact: true }).click();
    await expect(d).toHaveCount(0);
    expect(sql(`SELECT SUMMARY_DESC, ITEM_NOTICE_JSON, MANUFACTURING_COUNTRY_JSON FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ${id}`)[0], "저장은 그 칸만 바꾼다").toEqual([value, notice, country]);
  });

  test("상품 설명 초안: 모델의 답이 형식에 맞지 않으면 초안을 보이지 않고 까닭과 다시 묻기를 보인다", async ({ page }) => {
    const [id, no] = draft();
    script("PRODUCT_DRAFT", [{ name: "style_info", args: { styleNo: no } }], { draft: "형식이 다른 답" });
    await page.goto(`${ADMIN}/products/styles/${id}`);
    const box = card(page, "AI 상품 설명 초안");
    await box.getByRole("list", { name: "예시 질문" }).getByRole("button").first().click();
    await expect(box.getByRole("alert")).toContainText("답의 형식이 맞지 않아 보여 드리지 않습니다.", { timeout: 130_000 });
    await expect(box.getByRole("button", { name: "다시 묻기" })).toBeVisible();
    await expect(box.getByRole("article", { name: "AI 답" })).toHaveCount(0);
  });
}

if (ON.includes("AD_LABEL_REVIEW"))
  test("표시·광고 점검: 찾은 문장과 낱말이 DB의 상품 글에 있고, 법을 어겼다고 말하지 않는다", async ({ page }) => {
    // 데모 문구에는 확인할 낱말이 없을 수 있어 시험용 상품의 글을 먼저 바꾼다 (시험 DB만)
    const [id, no, had] = sql("SELECT s.STYLE_ID, s.STYLE_NO, c.SUMMARY_DESC FROM PRD_STYLE s JOIN PRD_STYLE_CONTENT c USING (STYLE_ID) WHERE s.STYLE_NO = 'MW26FWCT101'")[0];
    const text = "Waterproof wool coat for winter. The best coat for daily wear.";
    sql(`UPDATE PRD_STYLE_CONTENT SET SUMMARY_DESC = '${text}' WHERE STYLE_ID = ${id}`);
    try {
      script("AD_LABEL_REVIEW", [], { looks: [{ line: "A", kind: "EVIDENCE", basis: null }] });
      const before = snapshot();
      await page.goto(`${ADMIN}/products/styles/${id}`);
      const art = await ask(page, "AI 표시·광고 점검");
      await expect(art).toContainText("AI가 선택한 확인 항목");
      await decisionText(art);
      expect(await art.innerText()).not.toMatch(/위반|위법|불법|문제없|문제가 없/);
      const fields: Record<string, string> = { 상품명: "s.STYLE_NM", "요약 설명": "c.SUMMARY_DESC", "디자이너 노트": "c.DESIGNER_NOTE_CN", "스타일링 팁": "c.STYLING_TIP_CN", "검색 노출 제목": "c.META_TITLE_NM", "검색 노출 설명": "c.META_DESC", "상세 이야기": "c.STORY_JSON" };
      const found: string[] = [];
      for (const t of await art.getByRole("table").all()) {
        const { head, rows } = await read(t);
        if (head[0] !== "칸") continue;
        for (const r of rows) {
          const [field, sentence, word] = [r[head.indexOf("칸")], r[head.indexOf("문장")], r[head.indexOf("낱말")]];
          expect(fields[field], field).toBeTruthy();
          // JSON 안의 글은 따옴표가 이스케이프되어 있어 낱말로만 견준다
          expect(sql(`SELECT ${field === "상세 이야기" ? 1 : `INSTR(${fields[field]}, '${esc(sentence)}') > 0`}, INSTR(${fields[field]}, '${esc(word)}') > 0 FROM PRD_STYLE s JOIN PRD_STYLE_CONTENT c USING (STYLE_ID) WHERE s.STYLE_NO = '${no}'`)[0], `${field}: ${sentence}`).toEqual(["1", "1"]);
          if (field === "요약 설명") found.push(word);
        }
      }
      expect(found.map((x) => x.toLowerCase()).sort()).toEqual(["the best", "waterproof"]);   // 넣은 두 낱말을 빠짐없이
      await expect(art.getByText(/^AI가 고른 확인할 점: /).first()).toBeVisible();
      expect(snapshot()).toEqual(before);
    } finally {
      sql(`UPDATE PRD_STYLE_CONTENT SET SUMMARY_DESC = ${had === "NULL" ? "NULL" : `'${esc(had)}'`} WHERE STYLE_ID = ${id}`);
    }
  });

if (ON.includes("PRICE_REVIEW"))
  test("가격 결재 검토: 지금 가격, 바뀔 가격, 할인율, 돌아올 가격이 DB와 같고 승인을 권하지 않는다", async ({ page }) => {
    const NOW = "CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+09:00')";
    const [reqId, no] = sql("SELECT PRICE_CHANGE_REQUEST_ID, PRICE_CHANGE_REQUEST_NO FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND REVOKED_AT IS NULL ORDER BY PRICE_CHANGE_REQUEST_ID LIMIT 1")[0] ?? [];
    expect(no, "결재 대기 요청이 없음").toBeTruthy();
    script("PRICE_REVIEW", [{ name: "price_request", args: { requestNo: no } }], {
      picks: ["CHANGE", "APPROVAL_BASIS", "RETURN", "HUMAN_DECIDES"].map((item) => ({ item, styleNo: null, ref: item === "HUMAN_DECIDES" ? null : "r2" })),
      tables: [{ ref: "r2", columns: ["styleNo", "currentPrice", "newPrice", "discountRt", "returnPrice", "startAt", "endAt"], rows: [0] }], links: [],
    });
    const before = snapshot();
    await page.goto(`${ADMIN}/products/price-changes/${no}`);
    const art = await ask(page, "AI 검토");
    await expect(art).toContainText("시스템 검증 결과 및 AI 분석 참고 정보");
    const said = await decisionText(art);
    expect(await art.innerText()).not.toMatch(/승인하세요|승인해도|승인을 권|반려하세요|반려를 권|추천합니다|문제없/);
    expect(said).toContain(`요청 ${no}: 결재를 기다리고 있습니다.`);
    const { head, rows } = await read(art.getByRole("table").first());
    for (const h of head) expect(h, "표의 열 이름이 한국어가 아님").toMatch(/[가-힣]/);
    const at = (name: string) => rows[0][head.findIndex((h) => h.startsWith(name))];
    // 특가 줄, 지금 판매가, 그때의 정가, 끝난 뒤 돌아올 판매가를 가격 이력에서 따로 읽는다
    const [[style, styleNo, amt, from, to]] = sql(`SELECT h.STYLE_ID, s.STYLE_NO, h.SALE_PRICE_AMT, DATE_FORMAT(h.APPLY_START_AT, '%Y-%m-%d %H:%i'), DATE_FORMAT(h.APPLY_END_AT, '%Y-%m-%d %H:%i') FROM PRD_PRICE_HIST h JOIN PRD_STYLE s USING (STYLE_ID) WHERE h.PRICE_CHANGE_REQUEST_ID = ${reqId} AND h.PRICE_CHANGE_REASON_CD <> 'RESTORE' AND h.PRICE_ROW_TYPE_CD = 'SALE_PRICE' AND h.STYLE_COLOR_ID IS NULL`);
    const live = `STYLE_ID = ${style} AND STYLE_COLOR_ID IS NULL AND SKU_ID IS NULL AND APPLIED_AT IS NOT NULL AND ENDED_AT IS NULL AND REVOKED_AT IS NULL AND APPLY_START_AT <= ${NOW}`;
    const [[now]] = sql(`SELECT SALE_PRICE_AMT FROM PRD_PRICE_HIST WHERE ${live} AND PRICE_ROW_TYPE_CD = 'SALE_PRICE'`), [[list]] = sql(`SELECT LIST_PRICE_AMT FROM PRD_PRICE_HIST WHERE ${live} AND PRICE_ROW_TYPE_CD = 'LIST_PRICE'`);
    const [[back]] = sql(`SELECT SALE_PRICE_AMT FROM PRD_PRICE_HIST WHERE PRICE_CHANGE_REQUEST_ID = ${reqId} AND PRICE_CHANGE_REASON_CD = 'RESTORE' AND APPLY_START_AT = '${to}'`);
    const rate = Math.round((1 - Number(amt) / Number(list)) * 1000) / 10;
    expect([at("품번"), digits(at("지금 가격")), digits(at("바뀔 가격")), digits(at("할인율")), digits(at("돌아올 가격")), at("시작"), at("끝")]).toEqual([styleNo, Number(now), Number(amt), rate, Number(back), from, to]);
    for (const n of [now, amt, back]) expect(said, "서버가 쓴 문장에도 같은 금액").toContain(Number(n).toLocaleString("en-US"));
    expect(snapshot()).toEqual(before);
  });

/** 정기 배치가 꺼진 시험 DB라 집계 표가 비어 있다. 어제까지를 한 번 집계한다 */
async function aggregate(admin: { call: (m: "POST", p: string, d: unknown) => Promise<unknown> }) {
  for (const [job, t] of [["SYS_STAT_DAILY_AGGREGATE", "SYS_STAT_DAILY_MEMBER"], ["PRD_SALES_AGGREGATE", "PRD_SKU_SALES_DAILY_STAT"]] as const) {
    if (sql(`SELECT COUNT(*) FROM ${t}`)[0][0] === "0") await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, {});
    await expect.poll(() => sql(`SELECT COUNT(*) > 0 FROM ${t}`)[0][0], { timeout: 60_000 }).toBe("1");
    await expect.poll(() => sql("SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE BATCH_RUN_STATUS_CD = 'RUNNING'")[0][0], { timeout: 60_000 }).toBe("0");
  }
}
const day = (n: number) => new Date(Date.now() + 9 * 3_600_000 - n * 86_400_000).toISOString().slice(0, 10);

if (ON.includes("SALES_ANALYST")) {
  test("상품 판매 분석: 판매·반품·취소 수량과 금액이 DB와 화면 표에 같게 나온다", async ({ page, admin }) => {
    await aggregate(admin);
    const from = day(7), to = day(1);
    script("SALES_ANALYST", [{ name: "product_stat", args: { from, to, limit: 5 } }], answer({ tables: [{ ref: "r2", title: "", columns: ["styleNo", "soldQty", "salesAmt", "canceledQty", "returnedQty"], rows: [0, 1, 2] }] }));
    await page.goto(`${ADMIN}/stats/products?from=${from}&to=${to}&groupBy=STYLE&limit=50`);
    const screen = await read(page.locator("table", { has: page.getByRole("columnheader", { name: "반품 수량", exact: true }) }).last());
    const art = await ask(page, "AI 상품 판매 분석");
    const { head, rows } = await read(art.getByRole("table").first());
    expect(rows).toHaveLength(3);
    for (const r of rows) {
      const no = r[head.indexOf("품번")], got = ["판매 수량", "판매 금액", "취소 수량", "반품 수량"].map((n) => digits(r[head.findIndex((h) => h.startsWith(n))]));
      const db = sql(`SELECT SUM(d.ORDER_QTY), SUM(d.ORDER_AMT), SUM(d.CANCELED_QTY), SUM(d.RETURNED_QTY) FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s USING (STYLE_ID) WHERE s.STYLE_NO = '${no}' AND d.SALES_DT BETWEEN '${from}' AND '${to}'`)[0].map(Number);
      expect(got, no).toEqual(db);
      const line = screen.rows.find((x) => x[1] === no)!;
      expect(["주문 수량", "주문 금액", "취소 수량", "반품 수량"].map((n) => digits(line[screen.head.indexOf(n)])), `${no} 화면 표`).toEqual(db);
    }
  });

  test("회원 통계 분석: 날짜별 가입과 탈퇴 수가 DB와 화면 표에 같게 나온다", async ({ page, admin }) => {
    await aggregate(admin);
    const from = day(7), to = day(1);
    script("SALES_ANALYST", [{ name: "member_stat", args: { from, to } }], answer({ tables: [{ ref: "r2", title: "", columns: ["date", "joinCnt", "withdrawnCnt"], rows: [0, 1, 2, 3, 4, 5, 6] }] }));
    await page.goto(`${ADMIN}/stats/members?from=${from}&to=${to}`);
    const screen = await read(page.locator("table", { has: page.getByRole("columnheader", { name: "탈퇴 확정", exact: true }) }).last());
    const art = await ask(page, "AI 회원 통계 분석");
    const { head, rows } = await read(art.getByRole("table").first());
    expect(rows).toHaveLength(7);
    for (const r of rows) {
      const got = ["가입", "탈퇴"].map((n) => digits(r[head.findIndex((h) => h.startsWith(n))]));
      const db = sql(`SELECT COALESCE(SUM(JOIN_CNT), 0), COALESCE(SUM(WITHDRAWAL_CONFIRMED_CNT), 0) FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT = '${r[0]}'`)[0].map(Number);
      expect(got, r[0]).toEqual(db);
      const line = screen.rows.find((x) => x[0].startsWith(r[0]))!;
      expect([digits(line[2]), digits(line[3])], `${r[0]} 화면 표`).toEqual(db);
    }
  });
}

if (ON.includes("BUSINESS_SIMULATOR"))
  test("경영 시뮬레이터: 실제 자료는 DB와 같고, AI 설명의 숫자는 화면의 계산과 같다", async ({ page, admin }) => {
    await aggregate(admin);
    const from = day(7), to = day(1), args = { from, to, discountRt: 10, qtyChangeRt: 20 };
    script("BUSINESS_SIMULATOR", [{ name: "simulate_sales", args }], answer({ tables: [{ ref: "r2", title: "", columns: ["discountRt", "qtyChangeRt", "projectedSalesAmt", "salesDiffAmt", "discountGivenAmt"], rows: [0] }] }));
    const [amt, qty] = sql(`SELECT SUM(ORDER_AMT), SUM(ORDER_QTY) FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT BETWEEN '${from}' AND '${to}'`)[0].map(Number);
    expect(amt).toBeGreaterThan(0);
    await page.goto(`${ADMIN}/stats/simulator?target=ALL&from=${from}&to=${to}&s=10:20`);
    const real = card(page, "실제");
    await expect(real).toContainText(amt.toLocaleString("en-US"));
    await expect(real).toContainText(`${qty.toLocaleString("en-US")}`);
    const calc = await read(page.getByRole("table", { name: "안마다 계산한 값" }));
    const cell = (name: string) => digits(calc.rows.find((r) => r[0] === name)![2].split("원")[0]);
    // 전체 상품이라 지난 금액에 바로 곱한다: 할인 10%, 주문 20% 증가
    const projected = Math.round(amt * 0.9 * 1.2), given = Math.round(amt * 1.2 * 0.1);
    expect([cell("상품 판매가 합계"), Math.abs(cell("기준값과의 차이")), cell("할인으로 덜 받는 금액")]).toEqual([projected, Math.abs(projected - amt), given]);
    const before = snapshot();
    const art = await ask(page, "AI 설명");
    const { head, rows } = await read(art.getByRole("table").first());
    const at = (name: string) => digits(rows[0][head.findIndex((h) => h.startsWith(name))]);
    expect([at("할인율"), at("주문량 변화"), at("예상 상품 판매가 합계"), at("기준값과의 차이"), at("할인으로 덜 받는 금액")]).toEqual([10, 20, projected, projected - amt, given]);
    expect(snapshot()).toEqual(before);
  });

if (["PRICE_REVIEW", "PRODUCT_DRAFT", "AD_LABEL_REVIEW", "SALES_ANALYST", "BUSINESS_SIMULATOR"].every((x) => ON.includes(x)))
  test("물류 담당: 가격, 상품 등록, 매출 도우미는 보이지 않고, 상품 조회 권한이 있는 표시·광고 점검은 가격 부분만 권한 없음으로 빠진다", async ({ page, admin }) => {
    // 물류 역할의 권한표(관리자 설계 AD-40 B): 상품은 조회만 있고 가격 변경과 통계는 없다
    const id = sql("SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = 'MW26FWCT101'")[0][0];
    // 데모의 wh.ich에는 담당 브랜드가 없어 상품 상세가 열리지 않는다. 설계대로 브랜드 전체 범위를 준다 (AD-44 B)
    const who = sql("SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER WHERE LOGIN_ID = 'wh.ich'")[0][0];
    if (sql(`SELECT COUNT(*) FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID = ${who} AND REVOKED_AT IS NULL AND SCOPE_TYPE_CD = 'BRAND'`)[0][0] === "0")
      await admin.call("POST", `/api/admin/admin-users/${who}/scopes`, { scopeTypeCd: "BRAND", allTargetYn: "Y", warehouseId: null, brandId: null, validFromAt: null, validToAt: null, reasonCd: "DUTY_CHANGED", reasonCn: "화면 시험" });
    const mine = await asWarehouse(page, `/products/styles/${id}`);
    for (const cd of ["PRICE_REVIEW", "PRODUCT_DRAFT", "SALES_ANALYST", "BUSINESS_SIMULATOR"]) expect(mine, cd).not.toContain(cd);
    await expect(page.getByRole("heading", { name: /^AI 표시·광고 점검/ })).toBeVisible();
    await expect(page.getByRole("heading", { name: /^AI 상품 설명 초안/ })).toHaveCount(0);
    script("AD_LABEL_REVIEW", [], { looks: [{ line: "A", kind: "EVIDENCE", basis: null }] });
    const art = await ask(page, "AI 표시·광고 점검");
    await expect(art.getByRole("listitem").filter({ hasText: "할인 표시 점검 (권한 없음)" })).toBeVisible();
    const no = sql("SELECT PRICE_CHANGE_REQUEST_NO FROM PRD_PRICE_CHANGE_REQUEST LIMIT 1")[0][0];
    for (const path of [`/products/price-changes/${no}`, "/stats/products", "/stats/simulator"]) {
      await page.goto(ADMIN + path);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      await expect(page.getByRole("heading", { name: /^AI / })).toHaveCount(0);
    }
  });

if (["OPERATIONS_MEETING", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"].every((x) => ON.includes(x))) {
  // 총괄은 한 실행에서 두 번 부른다: 나누기와 모으기
  const chief = (contains: string, reply: object) => {
    script("OPERATIONS_MEETING", [], reply);
    const all = JSON.parse(readFileSync(SCRIPT, "utf8")) as object[];
    writeFileSync(SCRIPT, JSON.stringify([{ ...all[0], contains }, ...all.slice(1)]));
  };
  // 테스트 모델은 이번 질문의 글만 견준다. 모으기의 글에만 [부분별 답]이 있고 나누기는 그 나머지다. 대본은 앞의 것이 먼저라 모으기를 나중에 넣는다
  const plan = (...agents: string[]) => chief("", { parts: agents.map((agent) => ({ agent, question: "맡은 자료를 정리해 주세요." })) });
  const member = (page: Page, name: string) => page.getByRole("listitem", { name, exact: true });
  async function meet(page: Page): Promise<Locator> {
    const posts: string[] = [];
    page.on("request", (r) => { if (r.method() !== "GET") posts.push(`${r.method()} ${new URL(r.url()).pathname}`); });
    await page.getByRole("list", { name: "회의 고르기" }).getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const report = card(page, "종합 보고서");
    await expect(report.or(page.getByRole("main").getByRole("alert")).first()).toBeVisible({ timeout: 130_000 });
    await expect(report.getByText("테스트 모델 답", { exact: true })).toBeVisible();
    await expect(report).toContainText(HUMAN);
    expect(posts).toEqual(["POST /api/admin/ai/runs"]);
    await report.getByText("상세 보고서", { exact: true }).click();
    await report.getByText(/^에이전트별 답변/).click();   // 에이전트가 쓴 글은 접혀 있다
    return report;
  }
  const names = (report: Locator) => report.locator("section", { hasText: "부분별 정리" }).getByRole("listitem");

  test("운영 회의실: 총괄이 고른 차례로 부분이 나오고, 매출의 수가 DB와 같으며, 회의가 자료를 바꾸지 않는다", async ({ page, admin }) => {
    await aggregate(admin);
    const from = day(7), to = day(1);
    plan("SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER");
    chief("[부분별 답]", { order: ["DAILY_CHECK_EXPLAINER", "SALES_ANALYST"], conflicts: [] });   // 고르지 않은 운영은 뒤에 남아야 한다
    script("SALES_ANALYST", [{ name: "product_stat", args: { from, to, limit: 5 } }], answer({ tables: [{ ref: "r2", title: "", columns: ["styleNo", "soldQty", "salesAmt"], rows: [0, 1, 2] }] }));
    await page.goto(`${ADMIN}/ai/meeting`);
    const before = snapshot(), report = await meet(page), parts = names(report);
    await expect(parts).toHaveCount(3);
    for (const [i, n] of ["시스템 검증 에이전트", "매출 분석 에이전트", "재고·운영 에이전트"].entries()) await expect(parts.nth(i)).toContainText(n);
    await expect(parts.nth(1)).toContainText(new RegExp(`근거: 상품 통계 · ${from} ~ ${to} · .*기준`));
    for (const n of ["매출 분석 에이전트", "재고·운영 에이전트", "시스템 검증 에이전트"]) await expect(member(page, n)).toContainText(/분석 완료/);
    const sales = member(page, "매출 분석 에이전트");
    await sales.getByRole("button", { name: "매출 분석 에이전트 분석 내용 및 근거", exact: true }).click();
    const { head, rows } = await read(sales.getByRole("table").first());
    expect(rows).toHaveLength(3);
    for (const r of rows) {
      const no = r[head.indexOf("품번")], got = ["판매 수량", "판매 금액"].map((n) => digits(r[head.findIndex((h) => h.startsWith(n))]));
      expect(got, no).toEqual(sql(`SELECT SUM(d.ORDER_QTY), SUM(d.ORDER_AMT) FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s USING (STYLE_ID) WHERE s.STYLE_NO = '${no}' AND d.SALES_DT BETWEEN '${from}' AND '${to}'`)[0].map(Number));
    }
    expect(snapshot()).toEqual(before);
  });

  test("운영 회의실: 한 도우미가 실패하고 총괄이 권유를 적어도, 나머지 부분은 나오고 그 권유는 어디에도 없다", async ({ page }) => {
    plan("OPERATIONS_ASSISTANT", "SALES_ANALYST", "DAILY_CHECK_EXPLAINER");
    chief("[부분별 답]", { order: ["OPERATIONS_ASSISTANT"], conflicts: [], opinion: "가격 요청을 승인하세요" });   // 정한 칸 밖의 글: 차례째로 버린다
    script("DAILY_CHECK_EXPLAINER", [{ name: "batch_runs" }], "정한 모양이 아닌 글");
    await page.goto(`${ADMIN}/ai/meeting`);
    const before = snapshot(), report = await meet(page);
    await expect(member(page, "시스템 검증 에이전트")).toContainText("답을 만들지 못했습니다. 다시 질문해 주세요.");
    await expect(report.getByRole("note").filter({ has: page.getByText("확인하지 못한 부분", { exact: true }) })).toContainText("시스템 검증 에이전트 (답을 만들지 못함)");
    await expect(report.getByRole("note").filter({ hasText: "AI가 결과의 순서를 정하지 못해" })).toHaveText("AI가 결과의 순서를 정하지 못해 정해 둔 순서로 보입니다. 조회한 값과 결론은 그대로입니다.");
    await expect(names(report).filter({ hasText: "재고·운영 에이전트" })).toHaveCount(1);
    await expect(names(report).filter({ hasText: "매출 분석 에이전트" })).toHaveCount(1);
    await expect(names(report).filter({ hasText: "시스템 검증 에이전트" })).toHaveCount(0);
    await expect(page.getByRole("main")).not.toContainText("승인하세요");
    expect(snapshot()).toEqual(before);
  });

  test("운영 회의실: 물류 담당에게는 매출이 실패가 아니라 권한 없음으로 빠지고 운영만 나온다", async ({ page }) => {
    plan("SALES_ANALYST", "OPERATIONS_ASSISTANT");
    expect(await asWarehouse(page, "/ai/meeting")).toContain("OPERATIONS_MEETING");
    const before = snapshot(), report = await meet(page);
    await expect(member(page, "매출 분석 에이전트")).toContainText("이 자료를 볼 권한이 없어 분석하지 않았습니다.");
    await expect(report.getByRole("note").filter({ has: page.getByText("확인하지 못한 부분", { exact: true }) })).toContainText("매출 분석 에이전트 (권한 없음)");
    await expect(names(report)).toHaveCount(1);
    await expect(names(report)).toContainText("재고·운영 에이전트");
    expect(snapshot()).toEqual(before);
  });
}
