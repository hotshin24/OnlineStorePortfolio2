import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 관리자 메인 화면 편성과 고객 메뉴 (22번, IM-1424 A). 응답의 모양은 18번 서버의 코드(s18-home)와 같게 적었지만, 가짜 응답이라 연동을 확인한 것은 아니다.
const PERMS = [...["READ", "WRITE", "APPROVE"].map((a) => `PRM_DISPLAY_PAGE:${a}`), "PRM_DISPLAY_CATEGORY:READ", "PRM_DISPLAY_CATEGORY:WRITE"];
const NAMES = ["EDIT", "DELETE", "REQUEST_REVIEW", "REJECT", "APPROVE", "UNSCHEDULE", "EMERGENCY_HIDE", "REVOKE", "COPY"];
const acts = (on: string[], why: Record<string, [string, string]> = {}) => NAMES.map((action) => ({ action, allowed: on.includes(action), reason: on.includes(action) ? null : (why[action]?.[0] ?? "STATE"), message: on.includes(action) ? null : (why[action]?.[1] ?? "지금 상태에서는 할 수 없습니다.") }));
const IMG = `contents/ab/${"a".repeat(32)}.jpg`, PIC = `/media/${IMG}`;
const JPG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");
const cell = (o = {}) => ({ styleId: null, styleColorId: null, exhibitionId: null, contentId: null, menuId: null, url: null, targetNo: null, targetName: null, colorName: null, title: null, text: null, button: null, pcImage: null, mobileImage: null, alt: null, startAt: null, endAt: null, ...o });
const part = (type: string, o = {}) => ({ type, layout: null, title: null, text: null, moreUrl: null, menuId: null, gender: null, limit: null, startAt: null, endAt: null, channels: null, items: [], ...o });
const home = {
  pageId: 5, version: 5, name: "메인 5판", previousPageId: 4, changeReason: null, metaTitle: null, metaDescription: null, shareImage: null, rowVersion: 3, status: "DRAFT", visible: false, startAt: "2026-12-26T00:00:00", endAt: "2027-01-05T00:00:00",
  rejectionReason: null, revocationReason: null, writtenByName: "김하늘", reviewRequestedAt: null, approvedByName: null, approvedAt: null, missing: ["changeReason", "sections.1.items"], actions: acts(["EDIT", "DELETE", "REQUEST_REVIEW", "COPY"]), history: [{ beforeStatus: null, afterStatus: "DRAFT", at: "2026-12-25T10:00:00", byName: "김하늘" }],
  sections: [part("BANNER", { layout: "HERO", items: [cell({ url: "/category/outer", title: "Winter", pcImage: IMG, mobileImage: IMG, alt: "코트", button: "Shop now" })] }), part("PRODUCT_LIST", { title: "Coats" }), part("AUTO", { title: "New In", limit: 12, menuId: 1 })],
};
const row = (pageId: number, o = {}) => ({ pageId, version: pageId, name: `메인 ${pageId}판`, changeReason: null, status: "DRAFT", startAt: null, endAt: null, writtenByName: "김하늘", reviewRequestedAt: null, updatedAt: "2026-12-25T10:00:00", visible: false, ...o });
const view = { version: 5, sections: [{ kind: "BANNER", layout: "HERO", banners: [{ title: "Winter", text: null, pcImageUrl: PIC, mobileImageUrl: PIC, alt: "코트", href: "/category/outer", ctaLabel: "Shop now" }] }, { kind: "NEW_IN", title: "New In", products: [{ styleId: 1, styleNo: "MW26FWCT101", styleNm: "Wool Coat", salePriceAmt: 299000, thumbnailUrl: null, soldOut: false, featuredStyleColorId: null, colors: [] }] }] };
const menu = (menuId: number, path: string, o = {}) => ({ menuId, path, parentPath: path.includes("/") ? path.slice(0, path.lastIndexOf("/")) : null, level: path.split("/").length, name: `메뉴 ${menuId}`, nameEn: `Menu ${menuId}`, sort: 0, used: true, rowVersion: 2, productCnt: 128, liveRuleCnt: 1, ...o });
const detail = { ...menu(1, "outer"), defaultSort: "NEW", statusChangedAt: null, stopReason: null, stopDetail: null, successorId: null, successorPath: null, redirectPath: null, responsibleAdminUserId: null, responsibleAdminName: null, rules: [{ type: "CATEGORY", inclusion: "INCLUDE", targetId: 11, gender: null, targetName: "아우터", startAt: null, endAt: null, on: true, live: true, reason: null, registeredByName: "김하늘" }], items: [{ styleId: 7, styleNo: "MW26FWCT107", styleName: "Style 7", inclusion: "INCLUDE", pin: 1, pinStartAt: null, pinEndAt: null, endAt: null, reason: null, visible: false }] };

type Sent = { method: string; path: string; body: Record<string, unknown> };
type Answer = (s: Sent) => { status: number; body?: unknown } | undefined;
async function setup(page: Page, o: { now?: () => object; list?: object[]; menu?: () => object; answer?: Answer; perms?: string[]; count?: () => number } = {}) {
  const sent: Sent[] = [], asked: string[] = [];
  const now = o.now ?? (() => home);
  await adminSession(page, o.perms ?? PERMS);
  await page.route("**/media/**", (r) => r.fulfill({ status: 200, contentType: "image/png", body: JPG }));
  await page.route(/\/api\/admin\/(home-pages|display-menus)/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin", ""), body = (q.headers()["content-type"]?.includes("json") ? q.postDataJSON() : {}) as Record<string, unknown>;
    const hit = (n: number) => ({ styleId: n, styleNo: `MW26FWCT10${n}`, styleName: `Style ${n}`, thumbnailUrl: null, colors: [{ styleColorId: n * 10, colorName: "Black" }] });
    if (q.method() === "GET") asked.push(path + url.search);
    if (path === "/home-pages/targets") return json(r, url.searchParams.get("type") === "PRODUCT" ? [hit(8)] : [{ exhibitionId: 3, exhibitionNo: "EXH2612-0001", displayName: "Holiday", status: "PUBLISHED" }]);
    if (path === "/display-menus/products") return json(r, [hit(9)]);
    if (path === "/home-pages/images") return json(r, { path: IMG, url: PIC }, 201);
    if (path.endsWith("/preview") && q.method() === "GET") return json(r, view);
    if (path.endsWith("/rules/preview")) return json(r, { productCnt: o.count?.() ?? 96, styleNos: ["MW26FWCT101"] });
    if (path === "/display-menus/options") return json(r, { categories: [{ id: 11, path: "OUTER", name: "아우터", level: "L" }, { id: 12, path: "TOP", name: "상의", level: "L" }], brands: [{ id: 1, name: "MONOWAVE" }], seasons: [{ id: 1, name: "26FW" }], admins: [{ id: 3, name: "김하늘" }], defaultSorts: ["NEW", "PRICE_ASC"] });
    const menus = path.startsWith("/display-menus");
    if (q.method() === "GET") return json(r, path === "/display-menus" ? [menu(1, "outer"), menu(2, "outer/coat", { productCnt: 0 }), menu(3, "sale", { used: false })] : menus ? (o.menu?.() ?? detail) : path === "/home-pages" ? { page: 1, size: 50, totalCnt: (o.list ?? []).length, items: (o.list ?? []).filter((x) => !url.searchParams.get("status") || (x as { status: string }).status === url.searchParams.get("status")) } : now());
    const s = { method: q.method(), path, body: body ?? {} };
    sent.push(s);
    const a = o.answer?.(s);
    return a ? json(r, a.body, a.status) : json(r, menus ? (o.menu?.() ?? detail) : now());
  });
  return { sent, asked };
}
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const go = (page: Page, path: string) => page.goto(ADMIN + path);
const option = async (page: Page, box: ReturnType<Page["getByRole"]>, name: string | RegExp) => { await box.click(); await page.getByRole("option", { name }).click(); };
const conflict = { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } };

test("목록: 지금 보이는 판을 알리고, 없으면 기본 화면이라고 적는다. 새 판은 한 번만 만든다", async ({ page }) => {
  const list = [row(6, { status: "SCHEDULED", startAt: "2026-12-28T00:00:00" }), row(5)];
  const { sent } = await setup(page, { list });
  await go(page, "/home-pages");
  await expect(page.getByText("보이는 판이 없어 고객은 앱에 정해 둔 기본 화면을 봅니다.")).toBeVisible();
  list[1] = row(5, { status: "PUBLISHED", visible: true });
  await page.reload();
  await expect(page.getByRole("row", { name: /메인 5판/ })).toContainText("지금 보임");
  await expect(page.getByText(/^보이는 판이 없어/)).toHaveCount(0);
  await btn(page, "예약").click();
  await expect(page.getByRole("row", { name: /메인 5판/ })).toHaveCount(0);
  await btn(page, "새 판 만들기").dblclick();
  await expect(page).toHaveURL(/\/home-pages\/5\/edit$/);
  expect(sent).toEqual([{ method: "POST", path: "/home-pages", body: { copyOf: null } }]);
});

test("상세: 모자란 칸, 미리 보기의 빠진 칸 수, 채널과 시각을 서버에 묻는다", async ({ page }) => {
  const { asked } = await setup(page, { now: () => ({ ...home, sections: [home.sections[0], { ...home.sections[1], items: [cell({ styleId: 1, targetNo: "MW26FWCT101", targetName: "단종된 코트" })] }] }) });
  await go(page, "/home-pages/5");
  await expect(page.getByText("검수를 요청하기 전에 채울 것: 바꾼 내용과 까닭, 구역 2 상품 줄의 칸")).toBeVisible();
  await expect(page.getByText("직접 넣은 칸 2개 가운데 1개가 보입니다.")).toBeVisible();
  const shown = page.getByRole("region", { name: "미리 보기", exact: true }).last();
  await expect(shown).toContainText("Winter");
  await expect(shown).not.toContainText("단종된 코트");
  await btn(page, "모바일 웹").click();
  await page.getByLabel(/^이때의 모양/).fill("2026-12-27T09:00");
  await expect.poll(() => asked.at(-1)).toContain("/home-pages/5/preview?channel=MOBILE_WEB&at=2026-12-27T09");
});

test("겹치는 판: 오류가 아니라 어느 판이 보이는지 알린다", async ({ page }) => {
  await setup(page, { list: [row(6, { status: "SCHEDULED", startAt: "2026-12-28T00:00:00" }), row(4, { status: "PUBLISHED", startAt: "2026-12-01T00:00:00", endAt: "2026-12-20T00:00:00" }), row(3, { status: "ENDED", startAt: "2026-12-27T00:00:00" })] });
  await go(page, "/home-pages/5");
  const over = page.getByRole("region", { name: "같은 때의 다른 판" }).or(page.locator("section", { has: page.getByRole("heading", { name: "같은 때의 다른 판" }) })).first();
  await expect(over).toContainText("시작한 때가 더 늦은 판이 고객에게 보입니다");
  await expect(over.getByRole("link")).toHaveText(["메인 6판"]);
});

test("쓴 사람은 승인하지 못하고 까닭이 보인다. 긴급 숨김은 까닭을 적어야 하고 앞 판이 보인다고 알린다", async ({ page }) => {
  let d: object = { ...home, status: "IN_REVIEW", missing: [], actions: acts(["REJECT", "REVOKE", "COPY"], { APPROVE: ["SAME_ADMIN", "내가 쓴 것은 승인할 수 없습니다."] }) };
  const { sent } = await setup(page, { now: () => d });
  await go(page, "/home-pages/5");
  await expect(btn(page, "승인")).toBeDisabled();
  await expect(page.getByText("승인: 내가 쓴 것은 승인할 수 없습니다.")).toBeVisible();
  d = { ...home, status: "PUBLISHED", visible: true, missing: [], actions: acts(["EMERGENCY_HIDE", "REVOKE", "COPY"]) };
  await page.reload();
  await btn(page, "긴급 숨김").click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toContainText("앞에 승인한 판이 대신 보입니다");
  await expect(dialog.getByRole("button", { name: "긴급 숨김" })).toBeDisabled();
  await dialog.getByRole("textbox", { name: "까닭 (필수)" }).fill("가격 오기");
  await dialog.getByRole("button", { name: "긴급 숨김" }).click();
  await expect.poll(() => sent).toEqual([{ method: "POST", path: "/home-pages/5/emergency-hide", body: { reason: "가격 오기", rowVersion: 3 } }]);
});

test("고치기: 구역의 차례를 바꾸고 상품과 배너를 넣어 저장하면 그 순서로 보낸다", async ({ page }) => {
  let ver = 3;
  const { sent } = await setup(page, { now: () => ({ ...home, rowVersion: ver }), answer: () => { ver++; return undefined; } });
  await go(page, "/home-pages/5/edit");
  const list = page.getByRole("listitem", { name: "구역 2 상품 줄", exact: true });
  await list.getByRole("textbox", { name: /넣을 상품/ }).fill("coat");
  await list.getByRole("button", { name: "상품 찾기" }).click();
  await list.getByRole("button", { name: "MW26FWCT108 Black 넣기" }).click();
  await expect(list.getByRole("button", { name: "MW26FWCT108 Black 넣기" })).toBeDisabled();
  await btn(page, "구역 2 상품 줄 위로").click();
  await btn(page, "글 더하기").click();
  await expect(page.getByText(/구역 4 글의 글/)).toBeVisible();
  await expect(btn(page, "임시저장")).toBeDisabled();
  await page.getByRole("listitem", { name: "구역 4 글", exact: true }).getByRole("textbox", { name: "글 (필수)" }).fill("Free returns");
  await btn(page, "임시저장").dblclick();
  await expect(page.getByText(/^임시저장했습니다/)).toBeVisible();
  expect(sent).toHaveLength(1);
  const body = sent[0].body as { rowVersion: number; sections: { type: string; layout: string | null; limit: number | null; items: object[] }[] };
  expect([body.rowVersion, ...body.sections.map((s) => [s.type, s.layout, s.limit, s.items.length].join())]).toEqual([3, "PRODUCT_LIST,,,1", "BANNER,HERO,,1", "AUTO,,12,0", "TEXT,,,0"]);
  expect(body.sections[0].items[0]).toMatchObject({ styleId: 8, styleColorId: 80, url: null });
  await page.getByRole("textbox", { name: /^판 이름/ }).fill("겨울 세일");
  await btn(page, "저장하고 닫기").click();
  await expect(page).toHaveURL(/\/home-pages\/5$/);
  expect(sent[1].body.rowVersion).toBe(4);
});

test("배너 칸: 여는 곳을 바꾸면 앞의 것이 남지 않고, 사진 두 장과 설명이 있어야 저장된다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/home-pages/5/edit");
  const item = page.getByRole("listitem", { name: "구역 1 배너 칸 1" });
  await option(page, item.getByRole("combobox", { name: "누르면 여는 곳" }), "기획전");
  await expect(page.getByText(/구역 1 배너의 칸 1이 여는 곳/)).toBeVisible();
  await item.getByRole("button", { name: "찾기", exact: true }).click();
  await item.getByRole("button", { name: /^Holiday/ }).click();
  await item.getByRole("button", { name: /모바일 빼기$/ }).click();
  await expect(page.getByText(/PC와 모바일 사진/).last()).toBeVisible();
  await expect(btn(page, "임시저장")).toBeDisabled();
  await item.getByLabel(/사진 모바일$/).setInputFiles({ name: "m.jpg", mimeType: "image/jpeg", buffer: JPG });
  await btn(page, "임시저장").click();
  await expect.poll(() => sent.length).toBe(1);
  expect((sent[0].body.sections as { items: object[] }[])[0].items[0]).toMatchObject({ exhibitionId: 3, url: null, styleId: null, mobileImage: IMG, alt: "코트" });
});

test("남이 먼저 고치면 쓴 값을 지키고, 확인을 받은 뒤에만 다시 보낸다. 저장하지 않고 떠나면 묻는다", async ({ page }) => {
  let ver = 3;
  const { sent } = await setup(page, { now: () => ({ ...home, rowVersion: ver }), answer: (s) => { if (s.body.rowVersion === ver && ver > 3) return undefined; ver = 9; return conflict; } });
  await go(page, "/home-pages/5/edit");
  const name = page.getByRole("textbox", { name: /^판 이름/ });
  await name.fill("내가 쓴 이름");
  await btn(page, "임시저장").click();
  await expect(page.getByText(/다른 관리자가 먼저 고쳤습니다/)).toBeVisible();
  await expect(name).toHaveValue("내가 쓴 이름");
  await expect(btn(page, "임시저장")).toBeDisabled();
  await page.getByRole("link", { name: "그만두기" }).click();
  await expect(page.getByRole("dialog", { name: "저장하지 않고 나갈까요" })).toBeVisible();
  await page.getByRole("dialog").getByRole("button", { name: "취소" }).click();
  await btn(page, "확인했고, 내가 쓴 값으로 저장하겠습니다").click();
  await btn(page, "임시저장").click();
  await expect.poll(() => sent.map((s) => s.body.rowVersion)).toEqual([3, 9]);
});

test("고객 메뉴를 볼 권한이 없으면 메뉴를 고르지 못하고, 이미 고른 것은 지켜서 보낸다", async ({ page }) => {
  const { sent, asked } = await setup(page, { perms: ["PRM_DISPLAY_PAGE:READ", "PRM_DISPLAY_PAGE:WRITE"] });
  await go(page, "/home-pages/5/edit");
  await expect(page.getByRole("combobox", { name: "어느 메뉴에서" })).toBeDisabled();
  await page.getByRole("textbox", { name: /^판 이름/ }).fill("이름만");
  await btn(page, "임시저장").click();
  await expect.poll(() => sent.length).toBe(1);
  expect((sent[0].body.sections as { menuId: number | null }[])[2].menuId).toBe(1);
  expect(asked.some((x) => x.startsWith("/display-menus"))).toBe(false);
});

test("메뉴의 조건: 상품 수를 본 그 조건만 저장되고, 고치면 다시 보아야 한다", async ({ page }) => {
  let count = 96;
  const { sent } = await setup(page, { count: () => count });
  await go(page, "/display-menus?id=1");
  await expect(page.getByRole("row", { name: /메뉴 2/ })).toContainText("빈 메뉴");
  await expect(page.getByRole("row", { name: /메뉴 3/ })).toContainText("중지");
  await btn(page, "조건 고치기").click();
  const dialog = page.getByRole("dialog"), save = dialog.getByRole("button", { name: "저장" });
  await expect(save).toBeDisabled();
  await dialog.getByRole("button", { name: "조건 더하기" }).click();
  const second = dialog.getByRole("listitem", { name: "조건 2" });
  await option(page, second.getByRole("combobox", { name: "대상 (필수)" }), /^아우터/);
  await expect(dialog.getByText(/조건 2이 앞의 조건과 같음/)).toBeVisible();
  await option(page, second.getByRole("combobox", { name: "무엇으로" }), "성별");
  await option(page, second.getByRole("combobox", { name: "대상 (필수)" }), "여성");
  await dialog.getByRole("button", { name: "상품 수 미리 보기" }).click();
  await expect(dialog.getByText(/지금 128개 → 저장하면 96개/)).toBeVisible();
  await expect(save).toBeEnabled();
  await second.getByRole("checkbox", { name: "켜기" }).uncheck();
  await expect(save).toBeDisabled();
  count = 0;
  await dialog.getByRole("button", { name: "상품 수 미리 보기" }).click();
  await expect(dialog.getByText(/저장하면 0개/)).toBeVisible();
  await expect(save).toBeDisabled();
  await dialog.getByRole("checkbox", { name: /빈 메뉴가 보이는 것을 확인/ }).check();
  await save.click();
  await expect(dialog).toHaveCount(0);
  expect(sent).toEqual([{ method: "PUT", path: "/display-menus/1/rules", body: { rowVersion: 2, rules: [{ type: "CATEGORY", inclusion: "INCLUDE", targetId: 11, gender: null, startAt: null, endAt: null, on: true, reason: null }, { type: "GENDER", inclusion: "INCLUDE", targetId: null, gender: "FEMALE", startAt: null, endAt: null, on: false, reason: null }] } }]);
});

test("메뉴: 만들기, 상품 빼기, 중지. 빼는 까닭과 중지하는 까닭이 있어야 한다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/display-menus?id=1");
  const dialog = page.getByRole("dialog");
  await btn(page, "메뉴 더하기").click();
  await dialog.getByRole("textbox", { name: /^주소/ }).fill("Down");
  await dialog.getByRole("textbox", { name: /^이름/ }).fill("다운");
  await dialog.getByRole("textbox", { name: /^영문 이름/ }).fill("Down");
  await expect(dialog.getByRole("button", { name: "만들기" })).toBeDisabled();
  await dialog.getByRole("textbox", { name: /^주소/ }).fill("down");
  await dialog.getByRole("button", { name: "만들기" }).click();
  await expect(dialog).toHaveCount(0);
  await btn(page, "상품 고치기").click();
  await option(page, dialog.getByRole("listitem", { name: "MW26FWCT107" }).getByRole("combobox", { name: "넣기·빼기" }), "빼기");
  await expect(dialog.getByRole("button", { name: "저장" })).toBeDisabled();
  await dialog.getByRole("textbox", { name: "까닭 (필수)" }).fill("시즌이 다름");
  await dialog.getByRole("button", { name: "저장" }).click();
  await expect(dialog).toHaveCount(0);
  await btn(page, "중지").click();
  await option(page, dialog.getByRole("combobox", { name: "까닭 (필수)" }), "기타");
  await expect(dialog.getByRole("button", { name: "중지" })).toBeDisabled();
  await dialog.getByRole("textbox", { name: "자세한 까닭 (필수)" }).fill("정리");
  await dialog.getByRole("button", { name: "중지" }).click();
  await expect(dialog).toHaveCount(0);
  expect(sent.map((s) => s.path)).toEqual(["/display-menus", "/display-menus/1/items", "/display-menus/1/stop"]);
  expect(sent[0].body).toMatchObject({ parentPath: "outer", code: "down", name: "다운" });
  expect(sent[1].body).toMatchObject({ rowVersion: 2, items: [{ styleId: 7, inclusion: "EXCLUDE", pin: null, reason: "시즌이 다름" }] });
});

test("조회만 있으면 바꾸는 단추가 없고, 넘치지 않고, 접근성 위반이 없다", async ({ page }, info) => {
  await setup(page, { list: [row(5)], perms: ["PRM_DISPLAY_PAGE:READ", "PRM_DISPLAY_CATEGORY:READ"], now: () => ({ ...home, actions: NAMES.map((action) => ({ action, allowed: false, reason: "NO_PERMISSION", message: "권한이 없습니다." })) }) });
  const wide = () => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  for (const [path, text] of [["/home-pages", "메인 5판"], ["/home-pages/5", "Wool Coat"], ["/display-menus?id=1", "아우터"]] as const) {
    await go(page, path);
    await expect(page.getByText(text).first()).toBeVisible();
    for (const b of ["새 판 만들기", "베껴서 새 판", "고치기", "검수 요청", "메뉴 더하기", "조건 고치기", "중지"]) await expect(btn(page, b)).toHaveCount(0);
    expect(await wide()).toBeLessThanOrEqual(1);
    expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
    await page.screenshot({ path: info.outputPath(`${path.replace(/\W+/g, "-")}.png`), fullPage: true });
  }
});

test("고치는 화면과 조건 창의 모양", async ({ page }, info) => {
  await setup(page);
  const wide = () => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  await go(page, "/home-pages/5/edit");
  await expect(page.getByRole("listitem", { name: "구역 1 배너 칸 1" })).toBeVisible();
  expect(await wide()).toBeLessThanOrEqual(1);
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  await page.screenshot({ path: info.outputPath("home-edit.png"), fullPage: true });
  await go(page, "/display-menus?id=1");
  await btn(page, "조건 고치기").click();
  await expect(page.getByRole("dialog").getByRole("listitem", { name: "조건 1" })).toBeVisible();
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  await page.screenshot({ path: info.outputPath("menu-rules.png") });
});
