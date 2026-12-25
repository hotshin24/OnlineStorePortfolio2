import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 관리자 매거진·룩북 화면 (22번, IM-1415~1418 A). 서버(18번)와 표(9번)가 아직 없다. 응답의 모양은 화면의 제안(관리자화면/14)이라, 통과해도 연동된 것이 아니다.
const ALL = ["READ", "WRITE", "APPROVE"].map((a) => `PRM_DISPLAY_CONTENT:${a}`);
const NAMES = ["EDIT", "REQUEST_REVIEW", "REJECT", "APPROVE", "UNSCHEDULE", "EMERGENCY_HIDE", "REVOKE", "DELETE"];
const acts = (on: string[]) => NAMES.map((action) => ({ action, allowed: on.includes(action), reason: on.includes(action) ? null : "STATE", message: on.includes(action) ? null : "지금 상태에서는 할 수 없습니다." }));
const tag = (styleId: number, o = {}) => ({ styleId, styleColorId: styleId * 10, wornSkuId: null, x: null, y: null, styleNo: `MW26FWKN10${styleId}`, styleName: `Style ${styleId}`, colorName: "Black", wornSizeName: null, visible: true, soldOut: false, salePriceAmt: 199000, thumbnailUrl: null, ...o });
const IMG = `exhibitions/ab/${"a".repeat(32)}.jpg`;
const content = {
  rowVersion: 4, status: "DRAFT", visible: false, startAt: "2026-12-26T00:00:00", endAt: "2027-01-05T00:00:00", rejectionReason: null, revocationReason: null, writtenByName: "김하늘", reviewRequestedAt: null, approvedByName: null, approvedAt: null, changedItems: null, actions: acts(["EDIT", "REQUEST_REVIEW", "REVOKE", "DELETE"]), history: [],
  contentId: 7, contentNo: "CNT2612-0001", type: "MAGAZINE", campaignId: null, title: "겨울 코트 고르는 법", summary: null, thumbnail: IMG, thumbnailAlt: "코트를 입은 사람", channels: null, usageUntil: "2027-01-02", usageCondition: null, usageState: "ENDS_BEFORE_POST", sponsored: true, sponsorText: "광고", missing: ["덩이 2의 사진 설명"],
  blocks: [{ key: "t1", kind: "TEXT", heading: "소재부터", body: "첫 줄\n<b>둘째</b>" }, { key: "p1", kind: "PHOTO", image: IMG, alt: null, caption: "눈 오는 날", products: [tag(1, { x: 25, y: 40.5, wornSkuId: 101, wornSizeName: "M" }), tag(2, { soldOut: true })] }, { key: "g1", kind: "PRODUCTS", heading: "함께", products: [tag(3)] }],
};
type Sent = { method: string; path: string; body: Record<string, unknown> };
const JPG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");
async function setup(page: Page, now: () => object = () => content, perms = ALL, answer: (s: Sent, n: number) => { status: number; body?: unknown } | undefined = () => undefined) {
  const sent: Sent[] = [];
  await adminSession(page, perms);
  await page.route("**/media/**", (r) => r.fulfill({ status: 200, contentType: "image/png", body: JPG }));
  await page.route(/\/api\/admin\/display-contents/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin/display-contents", "");
    const hit = (styleId: number) => ({ styleId, styleNo: `MW26FWKN10${styleId}`, styleName: `Style ${styleId}`, thumbnailUrl: null, colors: [{ styleColorId: styleId * 10, colorName: "Black", sizes: [{ skuId: styleId * 100 + 1, sizeName: "M" }, { skuId: styleId * 100 + 2, sizeName: "L" }] }] });
    if (path === "/products") return json(r, [hit(5)]);
    if (path === "/products/lookup") return json(r, { items: (q.postDataJSON().styleNos as string[]).map((n) => hit(Number(n.at(-1)))), missing: [] });
    if (path === "/campaigns" || path.endsWith("/versions")) return json(r, []);
    if (path === "/images") return json(r, { path: IMG, url: "" }, 201);
    if (q.method() === "GET") return json(r, path === "" ? { page: 1, size: 50, totalCnt: 1, items: [{ ...now(), productCnt: 3, thumbnailUrl: null, updatedAt: "2026-12-25T09:00:00" }] } : now());
    const s = { method: q.method(), path, body: (q.postDataJSON() ?? {}) as Record<string, unknown> };
    sent.push(s);
    const a = answer(s, sent.length);
    return a ? json(r, a.body, a.status) : json(r, now());
  });
  return { sent };
}
const go = (page: Page, path: string) => page.goto(ADMIN + path);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const box = (page: Page, name: string | RegExp) => page.getByRole("textbox", { name });
const conflict = { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } };

test("새로 쓰기: 제목만으로 임시저장하고, 이어서 고치는 쪽에 머문다", async ({ page }) => {
  const { sent } = await setup(page, () => ({ ...content, title: "제목만", startAt: null, endAt: null, thumbnail: null, thumbnailAlt: null, blocks: [], sponsored: false, sponsorText: null, usageUntil: null }));
  await go(page, "/contents/new");
  await expect(btn(page, "임시저장")).toBeDisabled();
  await box(page, "제목 (필수)").fill("제목만");
  await btn(page, "임시저장").dblclick();
  await expect(page).toHaveURL(/\/contents\/7\/edit$/);
  await expect(page.getByText("임시저장했습니다. 고객에게는 보이지 않습니다.")).toBeVisible();
  expect(sent).toHaveLength(1);
  expect(sent[0]).toMatchObject({ method: "POST", body: { rowVersion: null, type: "MAGAZINE", title: "제목만", startAt: null, thumbnail: null, blocks: [] } });
});

test("덩이: 더하고, 차례를 바꾸고, 빼고, 두 번 저장해도 버전이 이어진다", async ({ page }) => {
  let ver = 4;
  const { sent } = await setup(page, () => ({ ...content, rowVersion: ver }), ALL, () => { ver++; return undefined; });
  await go(page, "/contents/7/edit");
  await btn(page, "글 더하기").click();
  await page.getByRole("listitem", { name: "덩이 4 글" }).getByRole("textbox", { name: "작은 제목" }).fill("끝으로");
  await btn(page, "덩이 4 글 위로").click();
  await btn(page, "덩이 1 글 빼기").click();
  await btn(page, "임시저장").click();
  await expect(page.getByText(/^임시저장했습니다/)).toBeVisible();
  const kinds = () => (sent.at(-1)!.body.blocks as { kind: string; heading?: string }[]).map((b) => b.kind + (b.heading ?? ""));
  expect(kinds()).toEqual(["PHOTO", "TEXT끝으로", "PRODUCTS함께"]);
  await box(page, "제목 (필수)").fill("다시");
  await btn(page, "저장하고 닫기").click();
  await expect(page).toHaveURL(/\/contents\/7$/);
  expect(sent.map((s) => s.body.rowVersion)).toEqual([4, 5]);
});

test("사진 속 상품: 사진을 눌러 자리를 정하고, 숫자로 고치고, 착용 사이즈를 고른다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/contents/7/edit");
  const block = page.getByRole("listitem", { name: "덩이 2 사진" });
  await block.getByRole("textbox", { name: /사진 속 상품/ }).fill("MW26FWKN105");
  await block.getByRole("button", { name: "상품 찾기" }).click();
  await block.getByRole("button", { name: "MW26FWKN105 Black 넣기" }).click();
  const photo = block.getByRole("button", { name: /눌러서 3번 상품의 자리/ });
  await photo.scrollIntoViewIfNeeded();
  const size = (await photo.boundingBox())!;
  await photo.click({ position: { x: size.width / 2, y: size.height / 4 } });
  const x = block.getByRole("textbox", { name: "MW26FWKN105 Black 왼쪽 %" });
  expect(Math.abs(Number(await x.inputValue()) - 50)).toBeLessThan(1.5);
  await x.fill("150");
  await expect(page.getByText(/덩이 2의 상품 자리/)).toBeVisible();
  await expect(btn(page, "임시저장")).toBeDisabled();
  await x.fill("33.5");
  await block.getByRole("combobox", { name: "MW26FWKN105 Black 착용 사이즈" }).click();
  await page.getByRole("option", { name: "L" }).click();
  await btn(page, "임시저장").click();
  await expect.poll(() => sent.length).toBe(1);
  const products = (sent[0].body.blocks as { products: { styleColorId: number; wornSkuId: number | null; x: number | null }[] }[])[1].products;
  expect(products.map((p) => [p.styleColorId, p.wornSkuId, p.x])).toEqual([[10, 101, 25], [20, null, null], [50, 502, 33.5]]);
});

test("점의 자리는 휴대폰과 PC 폭에서 사진의 같은 곳이고, 상품 목록이 언제나 함께 있다", async ({ page }) => {
  await setup(page);
  await go(page, "/contents/7");
  const view = page.getByRole("region", { name: "미리 보기" });
  const at = () => view.locator("article").evaluate((a) => { const i = a.querySelector("img")!.getBoundingClientRect(), d = a.querySelector("img + span")!.getBoundingClientRect(); return [(d.x + d.width / 2 - i.x) / i.width, (d.y + d.height / 2 - i.y) / i.height, i.width]; });
  const phone = await at();
  await btn(page, "PC").click();
  await expect(btn(page, "PC")).toHaveAttribute("aria-pressed", "true");
  const pc = await at();
  expect(pc[2]).toBeGreaterThan(phone[2]);
  for (const v of [phone, pc]) { expect(v[0]).toBeCloseTo(0.25, 2); expect(v[1]).toBeCloseTo(0.405, 1); }
  await expect(view.getByRole("list")).toHaveCount(2);
  await expect(view).toContainText("1. Style 1");
  await expect(view).toContainText("모델 착용 M");
  await expect(view).toContainText("Sold out");
  await expect(view).toContainText("<b>둘째</b>");
  await expect(view).toContainText("광고");
});

test("상세: 모자란 칸과 사진 사용 기한을 서버의 값으로 알린다", async ({ page }) => {
  let d: object = content;
  await setup(page, () => d);
  await go(page, "/contents/7");
  await expect(page.getByText("검수를 요청하기 전에 채울 것: 덩이 2의 사진 설명")).toBeVisible();
  await expect(page.getByText(/게시 종료보다 먼저 끝납니다/)).toBeVisible();
  d = { ...content, usageState: "EXPIRED", missing: [] };
  await page.reload();
  await expect(page.getByText(/이 사진으로는 게시할 수 없습니다/)).toBeVisible();
});

test("코디: 사진 덩이 하나만 보내고, 종류를 되돌리면 다른 덩이가 다시 보인다", async ({ page }) => {
  const { sent } = await setup(page, () => ({ ...content, type: "LOOK", blocks: [] }));
  await go(page, "/contents/new");
  await box(page, "제목 (필수)").fill("코디");
  await btn(page, "글 더하기").click();
  await btn(page, "사진 더하기").click();
  const type = page.getByRole("combobox", { name: "종류", exact: true });
  await type.click();
  await page.getByRole("option", { name: "코디" }).click();
  await expect(page.getByRole("listitem", { name: /^덩이/ })).toHaveCount(1);
  await type.click();
  await page.getByRole("option", { name: "룩북" }).click();
  await expect(page.getByRole("listitem", { name: /^덩이/ })).toHaveCount(2);
  await type.click();
  await page.getByRole("option", { name: "코디" }).click();
  await btn(page, "임시저장").click();
  await expect.poll(() => sent.length).toBe(1);
  expect((sent[0].body.blocks as { kind: string }[]).map((b) => b.kind)).toEqual(["PHOTO"]);
});

test("저장하지 않고 떠나려 하면 묻고, 남이 먼저 저장했으면 확인을 받는다", async ({ page }) => {
  let ver = 4;
  const { sent } = await setup(page, () => ({ ...content, rowVersion: ver }), ALL, (_s, n) => (n === 1 ? ((ver = 5), conflict) : ((ver = 6), undefined)));
  await go(page, "/contents/7/edit");
  await box(page, "제목 (필수)").fill("내 제목");
  await page.getByRole("link", { name: "그만두기" }).click();
  await expect(page.getByRole("dialog")).toContainText("저장하지 않은 내용은 사라집니다");
  await page.getByRole("dialog").getByRole("button", { name: "취소" }).click();
  await expect(box(page, "제목 (필수)")).toHaveValue("내 제목");
  await btn(page, "임시저장").click();
  await expect(page.getByText(/다른 관리자가 먼저 고쳤습니다/)).toBeVisible();
  await page.getByRole("button", { name: /내가 쓴 값으로 저장/ }).click();
  await btn(page, "저장하고 닫기").click();
  await expect(page).toHaveURL(/\/contents\/7$/);
  expect(sent.map((s) => s.body.rowVersion)).toEqual([4, 5]);
});

test("권한이 없으면 메뉴도 주소도 열리지 않는다", async ({ page }) => {
  await setup(page, () => content, ["PRM_NOTICE:READ"]);
  await go(page, "/contents");
  await expect(page.getByRole("region", { name: "매거진·룩북 목록" })).toHaveCount(0);
});

for (const path of ["/contents", "/contents/7", "/contents/7/edit"]) {
  test(`접근성과 가로 넘침 ${path}`, async ({ page }, info) => {
    await setup(page);
    await go(page, path);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText("불러오는 중…")).toHaveCount(0);
    await page.evaluate(() => document.fonts.ready);
    expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
    await page.screenshot({ path: info.outputPath("shot.png"), fullPage: true });
  });
}
