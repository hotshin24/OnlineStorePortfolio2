import { evidencePhoto } from "../evidence";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 관리자 기획전·공지 화면 (22번). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다. 권한, 기간, 할인율, 고객에게 새지 않는지는 실제 서버 시험의 몫이다.
const ALL = ["PRM_EXHIBITION", "PRM_NOTICE"].flatMap((m) => [`${m}:READ`, `${m}:WRITE`, `${m}:APPROVE`]).concat("PRD_STYLE:READ");
const NAMES = ["EDIT", "REQUEST_REVIEW", "REJECT", "APPROVE", "UNSCHEDULE", "EMERGENCY_HIDE", "REVOKE", "DELETE"];
const WHY: Record<string, string> = { STATE: "지금 상태에서는 할 수 없습니다.", NO_PERMISSION: "이 처리를 할 권한이 없습니다.", SAME_ADMIN: "자기가 쓴 내용은 승인할 수 없습니다.", KEEP_30_DAYS: "개인정보 유출 공지는 시작 뒤 30일 동안 내릴 수 없습니다." };
/** 적은 것만 켜고, 나머지는 상태 때문에 꺼짐 */
const acts = (on: string[], over: Record<string, string> = {}) => NAMES.map((action) => { const reason = over[action] ?? (on.includes(action) ? null : "STATE"); return { action, allowed: !reason, reason, message: reason && WHY[reason] }; });
const item = (styleId: number, styleNo: string, o = {}) => ({ styleId, styleColorId: null, pin: null, pinStartAt: null, pinEndAt: null, endAt: null, note: null, styleNo, styleName: `Style ${styleId}`, colorName: null, visible: true, thumbnailUrl: null, salePriceAmt: 199000, discountRt: 20, soldOut: false, ...o });
const head = { rowVersion: 4, status: "DRAFT", visible: false, startAt: "2026-12-26T00:00:30", endAt: "2027-01-05T00:00:00", rejectionReason: null, revocationReason: null, writtenByName: "김하늘", reviewRequestedAt: null, approvedByName: null, approvedAt: null, changedItems: null, actions: acts(["EDIT", "REQUEST_REVIEW", "REVOKE", "DELETE"]), history: [{ beforeStatus: "DRAFT", afterStatus: "IN_REVIEW", at: "2026-12-25T09:00:00", byName: null }] };
const section = { sectionId: 51, name: "니트", description: null, pcImage: null, mobileImage: null, alt: null, defaultSort: "RECOMMEND", startAt: null, endAt: null, channels: null, use: true, items: [item(1, "MW26FWKN101"), item(2, "MW26FWCT101", { styleColorId: 22, colorName: "Navy", pin: 1, soldOut: true })] };
const exhibition = { ...head, exhibitionId: 7, exhibitionNo: "EXH2612-0001", type: "SALE", campaignId: null, name: "연말 세일", displayName: "Year-End Sale", summary: "한 해의 마지막", benefitNotice: null, maxDiscountRt: 20, pcImage: null, mobileImage: null, channels: ["PC"], detailPage: true, detailPriority: 2, sections: [section], discount: { maxRt: 20, minRt: 0, productCount: 2, maxRtProductCount: 1 } };
const notice = { ...head, noticeId: 9, type: "GENERAL", title: "연말 배송 안내", body: "첫 줄\n<b>둘째</b> 줄", topFixed: true, incidentNo: null };
const hit = (styleId: number, styleNo: string) => ({ styleId, styleNo, styleName: `Style ${styleId}`, thumbnailUrl: null, colors: [{ styleColorId: styleId * 10, colorName: "Black" }] });

type Sent = { method: string; path: string; body: Record<string, unknown> };
async function setup(page: Page, now: () => object = () => exhibition, perms = ALL, answer: (s: Sent, n: number) => { status: number; body?: unknown } | undefined = () => undefined) {
  const sent: Sent[] = [], reads: string[] = [];
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/(exhibitions|notices)/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin", ""), kind = path.split("/")[1];
    if (q.method() === "GET") {
      reads.push(path + url.search);
      if (path === "/exhibitions/campaigns") return json(r, [{ campaignId: 3, name: "겨울 캠페인" }]);
      if (path === "/exhibitions/products") return json(r, [hit(3, "MW26FWJK104")]);
      if (path.endsWith("/versions")) return json(r, [{ version: 1, startAt: "2026-12-20T00:00:00", endAt: null, changeReason: "INITIAL", changeDetail: null, changedItems: null, endReason: null, writtenByName: "김하늘", approvedByName: "박서준", retainUntilAt: null }]);
      return json(r, path === `/${kind}` ? { page: 1, size: 50, totalCnt: 1, items: [now()] } : now());
    }
    if (path === "/exhibitions/images") return json(r, { path: `exhibitions/ab/${"a".repeat(32)}.jpg`, url: "" }, 201);
    const s = { method: q.method(), path: path + url.search, body: (q.postDataJSON() ?? {}) as Record<string, unknown> };
    if (path === "/exhibitions/products/lookup") return json(r, { items: [hit(1, "MW26FWKN101"), hit(4, "MW26FWPT110")], missing: ["NOPE"] });
    sent.push(s);
    const a = answer(s, sent.length);
    if (a) return json(r, a.body, a.status);
    return q.method() === "DELETE" ? r.fulfill({ status: 204 }) : json(r, now());
  });
  return { sent, reads };
}
const go = (page: Page, path: string) => page.goto(ADMIN + path);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const dialog = (page: Page) => page.getByRole("dialog");
const box = (page: Page, name: string | RegExp) => page.getByRole("textbox", { name });

test("기획전 목록: 조건이 서버로 가고, 앞에 승인한 내용이 보이는 것을 알린다", async ({ page }) => {
  const { reads } = await setup(page, () => ({ ...exhibition, status: "IN_REVIEW", visible: true, updatedAt: "2026-12-25T09:00:00" }));
  await go(page, "/exhibitions");
  await expect(page.getByRole("row", { name: /EXH2612-0001/ })).toContainText("앞에 승인한 내용");
  await page.getByRole("combobox", { name: "상태", exact: true }).click();
  await page.getByRole("option", { name: "검수 대기" }).click();
  await btn(page, "검색").click();
  await expect.poll(() => reads.at(-1)).toContain("status=IN_REVIEW");
});

test("상세: 볼 권한만 있으면 처리 단추가 없고, 상태 때문에 못 하는 것은 꺼져 있다", async ({ page }) => {
  let d: object = { ...exhibition, actions: acts([], Object.fromEntries(NAMES.map((n) => [n, "NO_PERMISSION"]))) };
  await setup(page, () => d);
  await go(page, "/exhibitions/7");
  await expect(page.getByText("처리할 권한이 없습니다.")).toBeVisible();
  await expect(btn(page, "승인")).toHaveCount(0);
  d = exhibition;
  await page.reload();
  await expect(btn(page, "승인")).toBeDisabled();
  await expect(btn(page, "검수 요청")).toBeEnabled();
  await expect(page.getByRole("region", { name: "탭 1의 상품" })).toContainText("품절");
});

test("승인: 자기가 쓴 것은 까닭과 함께 막히고, 보이는 내용을 바꾸는 승인은 달라진 항목과 까닭을 거친다", async ({ page }) => {
  const review = { ...exhibition, status: "IN_REVIEW", visible: true, changedItems: ["maxDiscountRt", "sections"] };
  let d: object = { ...review, actions: acts(["REJECT"], { APPROVE: "SAME_ADMIN" }) };
  const { sent } = await setup(page, () => d);
  await go(page, "/exhibitions/7");
  await expect(btn(page, "승인")).toBeDisabled();
  await expect(page.getByText("승인: 자기가 쓴 내용은 승인할 수 없습니다.")).toBeVisible();
  await expect(page.getByText(/고객은 앞에 승인한 내용을 보고 있습니다.*최대 할인율 문구, 탭과 상품/)).toBeVisible();
  d = { ...review, actions: acts(["REJECT", "APPROVE"]) };
  await page.reload();
  await btn(page, "승인").click();
  const ok = dialog(page).getByRole("button", { name: "승인", exact: true });
  await expect(dialog(page)).toContainText("최대 할인율 문구, 탭과 상품");
  await expect(ok).toBeDisabled();
  await dialog(page).getByRole("combobox").click();
  await page.getByRole("option", { name: "잘못된 내용 바로잡음" }).click();
  await expect(ok).toBeDisabled();   // 바로잡은 내용이 필수
  await dialog(page).getByRole("textbox").fill("할인율을 고침");
  await ok.click();
  await expect(page.getByText("승인했습니다.")).toBeVisible();
  expect(sent).toEqual([{ method: "POST", path: "/exhibitions/7/approve", body: { publishReason: "ERROR_CORRECTION", publishDetail: "할인율을 고침", rowVersion: 4 } }]);
});

test("실제보다 큰 할인율 문구는 미리 알리고, 서버가 막은 까닭을 보인다", async ({ page }) => {
  await setup(page, () => ({ ...exhibition, status: "IN_REVIEW", maxDiscountRt: 40, actions: acts(["APPROVE", "REJECT"]) }), ALL, () => ({ status: 409, body: { code: "DISPLAY_DISCOUNT_OVERSTATED", detail: "할인율 문구가 실제 최대 할인율 20%보다 큽니다." } }));
  await go(page, "/exhibitions/7");
  await expect(page.getByText(/이대로는 승인되지 않습니다/)).toBeVisible();
  await btn(page, "승인").click();
  await dialog(page).getByRole("button", { name: "승인", exact: true }).click();
  await expect(dialog(page).getByRole("alert")).toBeVisible();
});

test("창을 연 사이 바뀌면 확인하기 전에는 다시 보내지 않는다", async ({ page }) => {
  let ver = 4;
  const { sent } = await setup(page, () => ({ ...exhibition, rowVersion: ver, status: "IN_REVIEW", actions: acts(["REJECT", "APPROVE"]) }), ALL, (_s, n) => (n === 1 ? ((ver = 5), { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } }) : undefined));
  await go(page, "/exhibitions/7");
  await btn(page, "반려").click();
  const ok = dialog(page).getByRole("button", { name: "반려", exact: true });
  await dialog(page).getByRole("textbox").fill("문구를 고쳐 주세요");
  await ok.click();
  await expect(dialog(page).getByText(/창을 연 사이/)).toBeVisible();
  await expect(ok).toBeDisabled();
  await expect(dialog(page).getByRole("textbox")).toHaveValue("문구를 고쳐 주세요");
  await dialog(page).getByRole("button", { name: "확인했습니다" }).click();
  await ok.click();
  await expect(page.getByText("반려했습니다.")).toBeVisible();
  expect(sent.map((s) => s.body.rowVersion)).toEqual([4, 5]);
});

test("철회는 번호를 따라 써야 하고, 빠르게 두 번 눌러도 한 번만 간다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/exhibitions/7");
  await btn(page, "철회").click();
  const ok = dialog(page).getByRole("button", { name: "되돌릴 수 없게 철회" });
  await dialog(page).getByRole("textbox", { name: /까닭/ }).fill("행사 취소");
  await expect(ok).toBeDisabled();
  await dialog(page).getByRole("textbox", { name: /확인을 위해/ }).fill("EXH2612-0001");
  await ok.dblclick();
  await expect(page.getByText("철회했습니다.")).toBeVisible();
  expect(sent).toEqual([{ method: "POST", path: "/exhibitions/7/revoke", body: { reason: "행사 취소", rowVersion: 4 } }]);
});

test("지우면 목록으로 가서 알린다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/exhibitions/7");
  await btn(page, "지우기").click();
  await dialog(page).getByRole("button", { name: "지우기", exact: true }).click();
  await expect(page).toHaveURL(/\/exhibitions$/);
  await expect(page.getByRole("status").filter({ hasText: "지웠습니다" })).toBeVisible();
  expect(sent[0]).toMatchObject({ method: "DELETE", path: "/exhibitions/7?rowVersion=4" });
});

test("고치기: 이름만 바꾸면 초가 있는 시각과 탭·상품은 그대로 간다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/exhibitions/7/edit");
  await box(page, /관리 이름/).fill("연말 세일 2");
  await btn(page, "저장").click();
  await expect(page).toHaveURL(/\/exhibitions\/7$/);
  expect(sent[0]).toMatchObject({ method: "PUT", path: "/exhibitions/7" });
  expect(sent[0].body).toMatchObject({ rowVersion: 4, name: "연말 세일 2", startAt: "2026-12-26T00:00:30", endAt: "2027-01-05T00:00:00", channels: ["PC"], detailPriority: 2, maxDiscountRt: 20 });
  expect((sent[0].body.sections as { sectionId: number; channels: null; items: { styleId: number; styleColorId: number | null; pin: number | null }[] }[]).map((s) => [s.sectionId, s.channels, s.items.map((i) => [i.styleId, i.styleColorId, i.pin])])).toEqual([[51, null, [[1, null, null], [2, 22, 1]]]]);
});

test("만들기: 상품을 찾아 넣고, 품번을 한 번에 넣고, 순서를 바꾼다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/exhibitions/new");
  await expect(btn(page, "저장")).toBeDisabled();
  await box(page, /관리 이름/).fill("새 기획전");
  await box(page, /고객에게 보일 이름/).fill("New");
  await page.getByLabel("시작 (필수)").fill("2027-01-01T00:00");
  await box(page, /^탭 이름/).fill("모두");
  await box(page, /탭 1에 넣을 상품/).fill("MW26FWJK104");
  await btn(page, "상품 찾기").click();
  await btn(page, "MW26FWJK104 Black 넣기").click();
  await expect(btn(page, "MW26FWJK104 Black 넣기")).toBeDisabled();
  await page.getByText("품번 여러 개를 한 번에 넣기").click();
  await box(page, /탭 1에 넣을 품번/).fill("mw26fwkn101\nNOPE\nMW26FWPT110");
  await btn(page, "모두 넣기").click();
  await expect(page.getByText(/2개를 넣었습니다.*찾지 못한 품번: NOPE/)).toBeVisible();
  await expect(box(page, /탭 1에 넣을 품번/)).toHaveValue("NOPE");
  await box(page, "MW26FWPT110 순서").fill("1");
  await box(page, "MW26FWPT110 순서").press("Enter");
  await btn(page, "MW26FWKN101 위로").click();
  await btn(page, "저장").click();
  await expect(page).toHaveURL(/\/exhibitions\/7$/);
  expect((sent[0].body.sections as { items: { styleId: number; styleColorId: number | null }[] }[])[0].items.map((i) => [i.styleId, i.styleColorId])).toEqual([[4, null], [1, null], [3, 30]]);
  expect(sent[0].body).toMatchObject({ rowVersion: null, startAt: "2027-01-01T00:00:00", endAt: null, channels: null, detailPriority: null });
});

test("이미지: 한쪽만 올리면 저장할 수 없다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/exhibitions/7/edit");
  const file = { name: "a.png", mimeType: "image/png", buffer: evidencePhoto() };
  await page.getByLabel("대표 PC", { exact: true }).setInputFiles(file);
  await expect(btn(page, "대표 PC 빼기")).toBeVisible();
  await expect(btn(page, "저장")).toBeDisabled();
  await page.getByLabel("대표 모바일", { exact: true }).setInputFiles(file);
  await btn(page, "저장").click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0].body).toMatchObject({ pcImage: `exhibitions/ab/${"a".repeat(32)}.jpg`, mobileImage: `exhibitions/ab/${"a".repeat(32)}.jpg` });
});

test("고치는 사이 남이 먼저 저장하면 쓴 값은 남고, 확인해야 저장된다", async ({ page }) => {
  let ver = 4;
  const { sent } = await setup(page, () => ({ ...exhibition, rowVersion: ver }), ALL, (_s, n) => (n === 1 ? ((ver = 5), { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } }) : undefined));
  await go(page, "/exhibitions/7/edit");
  await box(page, /관리 이름/).fill("내 이름");
  await btn(page, "저장").click();
  await expect(page.getByText(/다른 관리자가 먼저 고쳤습니다/)).toBeVisible();
  await expect(box(page, /관리 이름/)).toHaveValue("내 이름");
  await expect(btn(page, "저장")).toBeDisabled();
  await page.getByRole("button", { name: /내가 쓴 값으로 저장/ }).click();
  await btn(page, "저장").click();
  await expect(page).toHaveURL(/\/exhibitions\/7$/);
  expect(sent.map((s) => s.body.rowVersion)).toEqual([4, 5]);
});

test("고칠 수 없는 상태면 주소로 열어도 폼이 없다", async ({ page }) => {
  await setup(page, () => ({ ...exhibition, status: "SCHEDULED", actions: acts(["UNSCHEDULE"]) }));
  await go(page, "/exhibitions/7/edit");
  await expect(page.getByText(/지금 상태에서는 고칠 수 없거나/)).toBeVisible();
  await expect(btn(page, "저장")).toHaveCount(0);
});

test("공지: 본문은 글자 그대로이고, 유출 공지는 고정과 사고 번호가 필수다", async ({ page }) => {
  const { sent } = await setup(page, () => notice);
  await go(page, "/notices/9");
  await expect(page.getByText("<b>둘째</b> 줄")).toBeVisible();
  await go(page, "/notices/new");
  await page.getByRole("combobox", { name: "유형", exact: true }).click();
  await page.getByRole("option", { name: "개인정보 유출" }).click();
  await expect(page.getByRole("checkbox", { name: "맨 위에 고정" })).toBeChecked();
  await expect(page.getByRole("checkbox", { name: "맨 위에 고정" })).toBeDisabled();
  await box(page, /제목/).fill("안내");
  await box(page, /본문/).fill("내용");
  await page.getByLabel(/게시 시작/).fill("2027-01-01T00:00");
  await page.getByLabel(/게시 종료/).fill("2027-02-01T00:00");
  await expect(btn(page, "저장")).toBeDisabled();
  await box(page, /사고 번호/).fill("PIB20261225-01");
  await btn(page, "저장").click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0].body).toMatchObject({ type: "PII_BREACH", topFixed: true, incidentNo: "PIB20261225-01", startAt: "2027-01-01T00:00:00", endAt: "2027-02-01T00:00:00" });
});

test("유출 공지는 숨기거나 철회할 수 없는 까닭을 보인다", async ({ page }) => {
  await setup(page, () => ({ ...notice, type: "PII_BREACH", status: "PUBLISHED", visible: true, changedItems: [], actions: acts(["EDIT"], { EMERGENCY_HIDE: "KEEP_30_DAYS", REVOKE: "KEEP_30_DAYS" }) }));
  await go(page, "/notices/9");
  await expect(btn(page, "긴급 숨김")).toBeDisabled();
  await expect(page.getByText(/^철회: 개인정보 유출 공지는/)).toBeVisible();
});

test("메뉴: 권한이 없으면 메뉴도 주소도 열리지 않는다", async ({ page }) => {
  const { reads } = await setup(page, () => notice, ["PRM_NOTICE:READ"]);
  await go(page, "/notices");
  await expect(page.getByRole("region", { name: "공지 목록" })).toBeVisible();
  await expect(page.getByRole("link", { name: "새 공지" })).toHaveCount(0);
  await go(page, "/exhibitions");
  await expect(page.getByRole("region", { name: "기획전 목록" })).toHaveCount(0);
  expect(reads.filter((x) => x.startsWith("/exhibitions"))).toEqual([]);
});

for (const path of ["/exhibitions", "/exhibitions/7", "/exhibitions/7/edit", "/notices", "/notices/9", "/notices/9/edit"]) {
  test(`접근성과 가로 넘침 ${path}`, async ({ page }, info) => {
    await setup(page, () => (path.startsWith("/n") ? { ...notice, updatedAt: "2026-12-25T09:00:00" } : { ...exhibition, updatedAt: "2026-12-25T09:00:00" }));
    await go(page, path);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText("불러오는 중…")).toHaveCount(0);
    await page.evaluate(() => document.fonts.ready);   // 글꼴이 실린 뒤에 잰다. 공용 머리줄이 390px을 꽉 채워 대신 쓰는 글꼴이면 2px 넘친다 (6번에 알림)
    expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
    await page.screenshot({ path: info.outputPath("shot.png"), fullPage: true });
  });
}
