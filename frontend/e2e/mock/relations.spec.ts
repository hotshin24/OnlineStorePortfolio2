import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 상품 상세의 어울리는 상품 (22번, PC-406 A). 가짜 응답이라 통과해도 실제 연동이 아니다. 자기 자신, 중복, 돌고 도는 후속을 막는 것과 자동 추천은 서버(18번) 시험의 몫이다.
const rel = (relationId: number, styleName: string, o = {}) => ({
  relationId, rowVersion: relationId * 10, baseColorId: null, baseColorName: null, type: "COORDINATION", styleId: 100 + relationId, styleNo: `MW26FWKN10${relationId}`, styleName, colorId: null, colorName: null, imageUrl: null,
  title: null, sort: relationId, startAt: null, endAt: null, on: true, pickedByName: "김하늘", status: "VISIBLE", fromOther: false, actions: ["EDIT", "HIDE", "DELETE", "MOVE"], ...o,
});
const ROWS = [
  rel(1, "니트"), rel(2, "바지", { baseColorId: 11, baseColorName: "Black", status: "DISCONTINUED" }), rel(3, "모자", { baseColorId: 12, baseColorName: "Camel", on: false, status: "HIDDEN", actions: ["EDIT", "SHOW", "DELETE", "MOVE"] }),
  rel(4, "셋업 바지", { type: "SETUP_PAIR", fromOther: true, actions: [], status: "SUSPENDED" }), rel(5, "가방", { type: "SUBSTITUTE", status: "WAITING" }),
];
const color = (id: number, nm: string) => ({ STYLE_COLOR_ID: id, COLOR_CD: nm.slice(0, 2).toUpperCase(), COLOR_DISPLAY_NM: nm, SKUS: [] });
const style = (id: number, no: string, nm: string) => ({
  style: { STYLE_ID: id, STYLE_NO: no, STYLE_NM: nm, REGISTRATION_STATUS_CD: "APPROVED", STYLE_STAGE_CD: "SALES_REGISTRATION", SALE_STATUS_CD: "ON_SALE", STYLE_COMPOSITION_TYPE_CD: "SINGLE", FIRST_REGISTRATION_APPROVED_AT: "2026-11-01T00:00:00", ROW_VER: 1 },
  content: {}, saleDetail: {}, colors: [color(11, "Black"), color(12, "Camel")], media: [], pendingRevision: null, history: [], names: {}, missing: [], priceReady: true, inspectionRequestedBy: null, generations: [],
});

async function setup(page: Page, o: { perms?: string[]; rows?: () => object[]; fail?: (n: number) => number } = {}) {
  const sent: { method: string; path: string; body: unknown }[] = [];
  await adminSession(page, o.perms ?? ["PRD_STYLE:READ", "PRD_STYLE:WRITE"]);
  await page.route(/\/api\/admin\/styles(\/|\?|$)/, async (r) => {
    const q = r.request(), url = new URL(q.url()), p = url.pathname;
    if (p.endsWith("/options")) return json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], columns: {}, codes: {} });
    if (p.endsWith("/prices")) return json(r, []);
    if (p.includes("/relations")) {
      if (q.method() !== "GET") {
        sent.push({ method: q.method(), path: p.split("/relations")[1] + url.search, body: q.postDataJSON() });
        const st = o.fail?.(sent.length) ?? 200;
        if (st !== 200) return json(r, { code: "STYLE_STATE_CONFLICT", detail: "다른 담당자가 먼저 고쳤습니다." }, st);
      }
      return json(r, { items: o.rows?.() ?? ROWS, colors: [{ colorId: 11, colorName: "Black" }, { colorId: 12, colorName: "Camel" }] });
    }
    if (p.endsWith("/styles")) return json(r, { page: 1, size: 10, totalCnt: 2, items: [{ STYLE_ID: 1, STYLE_NO: "MW26FWCT101", STYLE_NM: "코트" }, { STYLE_ID: 101, STYLE_NO: "MW26FWKN101", STYLE_NM: "니트" }] });
    return json(r, p.endsWith("/101") ? style(101, "MW26FWKN101", "니트") : style(1, "MW26FWCT101", "코트"));
  });
  await page.goto(`${ADMIN}/products/styles/1`);
  await expect(part(page).getByRole("table", { name: "어울리는 상품" })).toBeVisible();
  return sent;
}
const part = (page: Page) => page.getByRole("region", { name: "어울리는 상품", exact: true });
const row = (page: Page, name: RegExp) => part(page).getByRole("row", { name });
const press = (page: Page, name: string) => part(page).getByRole("button", { name, exact: true }).click();
const dialog = (page: Page) => page.getByRole("dialog");

test("목록: 지금 고객에게 보이는지를 서버 값으로 보이고, 상대가 고른 짝에는 처리가 없다", async ({ page }) => {
  await setup(page);
  await expect(row(page, /바지 MW26FWKN102/)).toContainText("단종");
  await expect(row(page, /가방/)).toContainText("기준 상품이 품절되면 보임");
  await expect(row(page, /셋업 바지/)).toContainText("상대 상품에서 고름");
  await expect(row(page, /셋업 바지/)).toContainText("판매 중지");
  await expect(row(page, /셋업 바지/).getByRole("button")).toHaveCount(0);
  await press(page, "Black");
  await expect(row(page, /모자/)).toHaveCount(0);
  await expect(row(page, /니트/)).toBeVisible();
});

test("넣기: 자기 자신과 이미 넣은 상품은 막고, 두 번 눌러도 한 번만 간다", async ({ page }) => {
  const sent = await setup(page);
  await press(page, "어울리는 상품 넣기");
  const d = dialog(page), ok = d.getByRole("button", { name: "넣기", exact: true });
  await d.getByRole("combobox", { name: /관계/ }).click();
  await page.getByRole("option", { name: "함께 입기" }).click();
  await d.getByRole("textbox", { name: /상품 찾기/ }).fill("MW26");
  await d.getByRole("button", { name: "찾기", exact: true }).click();
  await expect(d.getByRole("button", { name: /이 상품/ })).toBeDisabled();
  await d.getByRole("button", { name: "니트 MW26FWKN101" }).click();
  await expect(d.getByText("이미 넣은 상품입니다.")).toBeVisible();
  await expect(ok).toBeDisabled();
  await d.getByRole("combobox", { name: "보일 컬러" }).click();
  await page.getByRole("option", { name: "Camel" }).click();
  await d.getByLabel(/^시작/).fill("2027-01-02T00:00");
  await d.getByLabel(/^종료/).fill("2027-01-01T00:00");
  await expect(ok).toBeDisabled();
  await d.getByLabel(/^종료/).fill("2027-01-31T23:59");
  await ok.dblclick();
  await expect(d).toHaveCount(0);
  expect(sent).toEqual([{ method: "POST", path: "", body: { baseColorId: null, type: "COORDINATION", styleId: 101, colorId: 12, title: null, startAt: "2027-01-02T00:00:00", endAt: "2027-01-31T23:59:00" } }]);
});

test("차례: 컬러로 좁혀 옮겨도 상대가 고른 줄만 빼고 모두 보낸다", async ({ page }) => {
  const sent = await setup(page);
  await press(page, "Black");   // 보이는 줄: 니트, 바지, (셋업), 가방
  await press(page, "가방 모든 컬러 위로");
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0]).toEqual({ method: "PUT", path: "/order", body: { items: [1, 5, 2, 3].map((n) => ({ relationId: n, rowVersion: n * 10 })) } });
  await expect(part(page).getByRole("button", { name: "니트 모든 컬러 위로" })).toBeDisabled();
});

test("숨기기, 다시 보이기, 빼기는 화면에서 본 행 버전으로 보낸다", async ({ page }) => {
  const sent = await setup(page);
  await press(page, "니트 모든 컬러 숨기기");
  await expect(part(page).getByRole("status")).toHaveText("숨겼습니다.");
  await press(page, "모자 모든 컬러 다시 보이기");
  await expect(part(page).getByRole("status")).toHaveText("다시 보이게 했습니다.");
  await press(page, "니트 모든 컬러 빼기");
  await dialog(page).getByRole("button", { name: "빼기", exact: true }).click();
  await expect(dialog(page)).toHaveCount(0);
  expect(sent.map(({ method, path, body }) => [method, path, body])).toEqual([["PUT", "/1/on", { rowVersion: 10, on: false }], ["PUT", "/3/on", { rowVersion: 30, on: true }], ["DELETE", "/1?rowVersion=10", null]]);
});

test("고치는 사이 바뀌면 쓴 글이 남고, 확인한 뒤에만 덮어쓴다", async ({ page }) => {
  let ver = 10;
  const sent = await setup(page, { rows: () => [rel(1, "니트", { rowVersion: ver, title: ver === 10 ? null : "남이 쓴 글" })], fail: (n) => { if (n === 1) { ver = 11; return 409; } return 200; } });
  await press(page, "니트 모든 컬러 고치기");
  const d = dialog(page), title = d.getByRole("textbox", { name: /고객에게 보일 문구/ }), save = d.getByRole("button", { name: "저장", exact: true });
  await title.fill("내가 쓴 글");
  await save.click();
  await expect(d.getByText(/문구 남이 쓴 글/)).toBeVisible();
  await expect(save).toBeDisabled();
  await expect(title).toHaveValue("내가 쓴 글");
  await d.getByRole("button", { name: /확인했고/ }).click();
  await save.click();
  await expect(d).toHaveCount(0);
  expect(sent.map((s) => (s.body as { rowVersion: number }).rowVersion)).toEqual([10, 11]);
});

test("쓰기 권한이 없으면 처리 단추가 없다", async ({ page }) => {
  await setup(page, { perms: ["PRD_STYLE:READ"] });
  await expect(row(page, /니트/)).toBeVisible();
  await expect(part(page).getByRole("button", { name: /숨기기|빼기|고치기|넣기|위로/ })).toHaveCount(0);
});

for (const where of ["구역", "넣기 창"])
  test(`접근성과 폭: ${where}`, async ({ page }) => {
    await setup(page);
    if (where === "넣기 창") { await press(page, "어울리는 상품 넣기"); await expect(dialog(page)).toBeVisible(); }
    const r = await new AxeBuilder({ page }).include(where === "구역" ? 'section[aria-labelledby="sec-relations"]' : "dialog[open]").withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    expect(r.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(" | ")}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    await (where === "구역" ? part(page) : dialog(page)).screenshot({ path: test.info().outputPath("shot.png") });
  });
