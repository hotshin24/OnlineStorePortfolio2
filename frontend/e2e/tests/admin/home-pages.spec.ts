import { choose, dialog, expect, assertDisplayActors, test } from "../../lib/adminFixtures";
import { CUSTOMER, SECOND_STATE } from "../../lib/env";
import { H } from "../../lib/member";
import type { Page } from "@playwright/test";

// 메인 화면 편성과 고객 메뉴를 실제 서버에 이은 시험 (22번, 서버 18번 HomePageService·MenuAdminService). 그 서버가 있는 판에서 돈다.
const press = (page: Page, name: string) => page.getByRole("button", { name, exact: true }).click();
const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`shot-${name}.png`), fullPage: true });
const kst = (minutes: number) => new Date(Date.now() + 9 * 3600_000 + minutes * 60_000).toISOString().slice(0, 16);
const tag = () => Math.random().toString(36).slice(2, 8);
async function handle(page: Page, action: string, fill?: (d: ReturnType<typeof dialog>) => Promise<void>) {
  await press(page, action);
  const d = dialog(page, action);
  if (fill) await fill(d);
  await d.getByRole("button", { name: action, exact: true }).click();
  await expect(d).toHaveCount(0);
}

// 근거: dsp_content.py PM-63 A·PM-65 B·PM-68 A — 승인한 편성 순서가 고객 메인에 보이고 숨기면 이전 판으로 돌아간다.
test("메인: 쓴 판은 승인하기 전까지 새지 않고, 승인하면 정한 순서로 보이며, 단종한 상품은 빠지고, 숨기면 앞 판으로 돌아간다", async ({ page, browser, shop, admin, baseURL }) => {
  test.setTimeout(240_000);
  const c = shop.customer, title = `Home ${tag()}`, note = `Note ${tag()}`;
  await assertDisplayActors(admin, ["PRM_DISPLAY_PAGE"]);
  const home = async () => { const r = await c.get("/api/home", { headers: H }); expect(r.ok()).toBe(true); return r.json() as Promise<{ version: number | null; sections: { kind: string; title?: string; text?: string; products?: { styleNo: string }[] }[] }>; };
  const before = (await home()).version;
  const { styleNo } = (await (await c.get("/api/products?size=1", { headers: H })).json()).items[0];
  const other = await browser.newContext({ storageState: SECOND_STATE, baseURL });
  const md = await other.newPage();
  await md.goto("/home-pages");
  await press(md, "새 판 만들기");
  await expect(md).toHaveURL(/\/home-pages\/\d+\/edit$/);
  const id = md.url().split("/").at(-2)!;
  if (before !== null) await expect(md.getByRole("listitem", { name: /^구역 1 \S+( \S+)?$/ })).toBeVisible();   // 보이는 판에서 베껴 온 구역이 그려진 뒤에
  while (await md.getByRole("listitem", { name: /^구역 1 \S+( \S+)?$/ }).count()) await md.getByRole("button", { name: /^구역 1 \S+( \S+)? 빼기$/ }).click();   // 베껴 온 구역을 비운다
  await press(md, "상품 줄 더하기");
  const list = md.getByRole("listitem", { name: "구역 1 상품 줄", exact: true });
  await list.getByRole("textbox", { name: /^구역 제목/ }).fill(title);
  await list.getByRole("textbox", { name: /넣을 상품/ }).fill(styleNo);
  await list.getByRole("button", { name: "상품 찾기" }).click();
  await list.getByRole("button", { name: `${styleNo} 모든 컬러 넣기` }).click();
  await press(md, "글 더하기");
  await md.getByRole("listitem", { name: "구역 2 글", exact: true }).getByRole("textbox", { name: "글 (필수)" }).fill(note);
  await press(md, "구역 2 글 위로");
  await md.getByLabel("시작", { exact: true }).fill(kst(-1));
  await md.getByRole("textbox", { name: /^바꾼 내용과 까닭/ }).fill("화면 시험");
  await shot(md, "메인-쓰기");
  await press(md, "저장하고 닫기");
  await expect(md).toHaveURL(new RegExp(`/home-pages/${id}$`));
  const preview = md.getByRole("region", { name: "미리 보기", exact: true }).last();
  await expect(preview).toContainText(note);
  await expect(preview).toContainText(title);
  await handle(md, "검수 요청");
  expect((await home()).version, "승인 전에는 새지 않음").toBe(before);

  await page.goto(`/home-pages/${id}`);
  await handle(page, "승인");
  await expect.poll(async () => (await home()).sections.map((s) => s.text ?? s.title)).toEqual([note, title]);
  const customer = await browser.newContext({ baseURL: CUSTOMER });
  try {
    const shown = await customer.newPage();
    await shown.goto("/");
    await expect(shown.getByText(note, { exact: true })).toBeVisible();
    await expect(shown.getByText(title, { exact: true })).toBeVisible();
    await shown.reload();
    await expect(shown.getByText(note, { exact: true })).toBeVisible();
  } finally { await customer.close(); }
  const now = await home();
  expect(now.sections[1].products!.map((p) => p.styleNo)).toEqual([styleNo]);
  await page.reload();
  await expect(page.getByText(/^고객에게$/).locator("xpath=following-sibling::*[1]")).toHaveText("보임");
  await shot(page, "메인-상세");

  // 팔지 않게 된 상품이 든 줄은 통째로 빠지고 글만 남는다. 끝나면 되돌린다
  const { items } = await admin.call<{ items: { STYLE_ID: number }[] }>("GET", `/api/admin/styles?keyword=${styleNo}`);
  const sale = (action: string) => admin.call("POST", `/api/admin/styles/${items[0].STYLE_ID}/sale-status`, { action, reasonCd: action === "SUSPEND" ? "OTHER" : null, reasonDesc: action === "SUSPEND" ? "화면 시험" : null });
  await sale("SUSPEND");
  try {
    await expect.poll(async () => (await home()).sections.map((s) => s.kind)).toEqual(["TEXT"]);
    await page.reload();
    await expect(page.getByText("직접 넣은 칸 1개 가운데 0개가 보입니다.")).toBeVisible();
  } finally {
    await sale("RESUME");
  }
  await handle(page, "긴급 숨김", async (d) => d.getByRole("textbox").fill("화면 시험"));
  await expect.poll(async () => (await home()).version).toBe(before);
  const restored = await browser.newContext({ baseURL: CUSTOMER });
  try {
    const shown = await restored.newPage();
    await shown.goto("/");
    await expect(shown.getByText(note, { exact: true })).toHaveCount(0);
    await expect(shown.getByText(title, { exact: true })).toHaveCount(0);
  } finally { await restored.close(); }
  await other.close();
});

test("메인: 자기가 쓴 판은 승인할 수 없고, 예약한 판은 때가 되기 전에 보이지 않으며, 같은 때의 판을 알려 준다", async ({ page, browser, shop, admin, baseURL }) => {
  await assertDisplayActors(admin, ["PRM_DISPLAY_PAGE"]);
  type Saved = { pageId: number; rowVersion: number; name: string; version: number };
  const other = await browser.newContext({ storageState: SECOND_STATE, baseURL });
  const md = await other.newPage();
  const start = kst(24 * 60 * (30 + Math.floor(Math.random() * 300)));   // 앞선 시험과 같은 시각에 시작하지 않게
  await md.goto("/home-pages");
  await press(md, "새 판 만들기");
  await expect(md).toHaveURL(/\/edit$/);
  const id = md.url().split("/").at(-2)!;
  await press(md, "글 더하기");
  await md.getByRole("listitem", { name: /^구역 \d+ 글$/ }).last().getByRole("textbox", { name: "글 (필수)" }).fill("예약");
  await md.getByLabel("시작", { exact: true }).fill(start);
  await md.getByRole("textbox", { name: /^바꾼 내용과 까닭/ }).fill("예약 시험");
  await press(md, "저장하고 닫기");
  await handle(md, "검수 요청");
  await page.goto(`/home-pages/${id}`);
  await handle(page, "승인");
  await expect(page.getByRole("heading", { level: 1 })).toContainText("예약");
  const now = await admin.call<Saved & { visible: boolean }>("GET", `/api/admin/home-pages/${id}`);
  expect(now.visible).toBe(false);
  expect((await (await shop.customer.get("/api/home", { headers: H })).json()).version).not.toBe(now.version);

  // 최고 관리자가 쓴 판: 화면에서 승인이 꺼져 있고 서버도 거절한다
  const mine = await admin.call<Saved>("POST", "/api/admin/home-pages", { copyOf: null });
  const put = await admin.call<Saved>("PUT", `/api/admin/home-pages/${mine.pageId}`, { rowVersion: mine.rowVersion, name: mine.name, changeReason: "시험", startAt: `${start}:30`, endAt: null, sections: [{ type: "TEXT", text: "내가 씀" }] });
  const asked = await admin.call<Saved>("POST", `/api/admin/home-pages/${mine.pageId}/request-review`, { rowVersion: put.rowVersion });
  await page.goto(`/home-pages/${mine.pageId}`);
  await expect(page.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
  await expect(page.getByRole("heading", { name: "같은 때의 다른 판" })).toBeVisible();
  await expect(page.getByRole("link", { name: now.name })).toBeVisible();
  await expect(admin.call("POST", `/api/admin/home-pages/${mine.pageId}/approve`, { rowVersion: asked.rowVersion })).rejects.toThrow(/: 4\d\d/);
  await page.goto(`/home-pages/${id}`);
  await handle(page, "예약 거두기");
  await expect(page.getByRole("heading", { level: 1 })).toContainText("작성");
  await other.close();
});

// 근거: dsp_content.py PM-50 A·PM-61 A — 저장 조건으로 상품을 편입하고 중지 메뉴는 고객 조회에서 제외한다.
test("고객 메뉴: 만들고 조건을 정하면 미리 본 수만큼 바로 보이고, 중지하면 사라지며, 두 사람이 고치면 뒤의 것이 덮지 않는다", async ({ page, shop, admin }) => {
  test.setTimeout(120_000);
  const code = `e2e-${tag()}`, name = `E2E ${code}`;
  const listed = async () => (await (await shop.customer.get("/api/menus", { headers: H })).text()).includes(name);
  await page.goto("/display-menus");
  await press(page, "메뉴 더하기");
  let d = dialog(page, "메뉴 더하기");
  await d.getByRole("textbox", { name: /^주소/ }).fill(code);
  await d.getByRole("textbox", { name: /^이름/ }).fill("시험 메뉴");
  await d.getByRole("textbox", { name: /^영문 이름/ }).fill(name);
  await d.getByRole("button", { name: "만들기" }).click();
  await expect(page).toHaveURL(/id=\d+/);
  const id = new URL(page.url()).searchParams.get("id")!;
  await expect(page.getByRole("row", { name: new RegExp(code) })).toContainText("빈 메뉴");
  await press(page, "조건 고치기");
  d = dialog(page, "시험 메뉴의 조건");
  await d.getByRole("button", { name: "조건 더하기" }).click();
  const one = d.getByRole("listitem", { name: "조건 1" });
  await choose(one.getByRole("combobox", { name: "무엇으로" }), "GENDER");
  await choose(one.getByRole("combobox", { name: "대상 (필수)" }), "FEMALE");
  await d.getByRole("button", { name: "상품 수 미리 보기" }).click();
  // 근거: C34-015 acc7:160537191625 — 미리 보기 응답 전 안내문은 수량이 아니다.
  await expect(d.getByRole("status")).toContainText(/저장하면 [\d,]+개/);
  const seen = Number(/저장하면 ([\d,]+)개/.exec(await d.getByRole("status").innerText())![1].replaceAll(",", ""));
  expect(seen).toBeGreaterThan(0);
  await shot(page, "메뉴-조건");

  // 창을 연 사이 다른 관리자가 고침: 서버가 막고, 확인한 뒤에만 저장된다
  const row = await admin.call<{ rowVersion: number }>("GET", `/api/admin/display-menus/${id}`);
  await admin.call("PUT", `/api/admin/display-menus/${id}`, { rowVersion: row.rowVersion, name: "시험 메뉴", nameEn: name, sort: 7, defaultSort: "NEW", responsibleAdminUserId: null });
  await d.getByRole("button", { name: "저장", exact: true }).click();
  await expect(d.getByText(/다른 관리자가 이 메뉴를 고쳤습니다/)).toBeVisible();
  await d.getByRole("button", { name: "확인했고, 내가 쓴 값으로 저장하겠습니다" }).click();
  await d.getByRole("button", { name: "저장", exact: true }).click();
  await expect(d).toHaveCount(0);
  const saved = await admin.call<{ productCnt: number; sort: number }>("GET", `/api/admin/display-menus/${id}`);
  expect([saved.productCnt, saved.sort]).toEqual([seen, 7]);
  await expect.poll(listed).toBe(true);
  await shot(page, "메뉴");
  await press(page, "중지");
  d = dialog(page, "메뉴 중지");
  await choose(d.getByRole("combobox", { name: "까닭 (필수)" }), "RESTRUCTURED");
  await d.getByRole("button", { name: "중지", exact: true }).click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect.poll(listed).toBe(false);
});
