import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 오지 않은 반품 상품의 심사 (22번, CL-220). 가짜 응답이라 통과해도 실제 연동이 아니다. 권한과 잠금은 서버(16번) 시험의 몫이다.
const READ = "DLV_SHIPMENT:READ", ALL = [READ, "DLV_SHIPMENT:WRITE", "DLV_SHIPMENT:APPROVE"];
const step = (reasonCd: string, detail: object | string, adminNm = "이물류", day = "24") => ({ reasonCd, detail: typeof detail === "string" ? detail : JSON.stringify(detail), occurredAt: `2026-12-${day}T10:00:00`, adminUserId: 5, adminNm });
const ASKED = step("LOST_CLAIM_REVIEW_REQUESTED", { qty: 1, opinion: "ACCEPT", why: "상자 무게가 두 벌과 같음", evidence: "저울 사진" });
const REFUSED = step("LOST_CLAIM_REJECTED", { qty: 1, why: "무게 기록이 한 벌뿐임", customerReason: "보내신 상자에서 한 벌만 확인되었습니다." }, "박승인", "25");
const make = (steps: object[], actions: object, rowVer = 4) => ({
  item: { claimItemId: 31, claimNo: "C20261220-111111", claimRowVer: rowVer, orderNo: "20261216-2KHP88", itemNm: "울 코트 블랙 M", requestedQty: 2, arrivedQty: 1, confirmedLostQty: 0, itemResultCd: "PENDING", pickupRequestId: 123 },
  missingQty: 1, steps, actions, review: { targetDt: "2026-12-29", requestedAt: steps.length ? "2026-12-24T10:00:00" : null, decidedAt: null, days: steps.length ? 1 : null },
});
const NO = "결정을 기다리는 심사가 아닙니다.", WAIT = { REQUEST: "이미 심사를 기다리고 있습니다.", DECIDE: null, OBJECT: "거절한 심사에만 이의를 적을 수 있습니다." };
const list = { page: 1, size: 50, totalCnt: 1, items: [{ CLAIM_ITEM_ID: 31, CLAIM_NO: "C20261220-111111", ORDER_NO: "20261216-2KHP88", ITEM_NM: "울 코트 블랙 M", MISSING_QTY: 1, STAGE: "REVIEW", TARGET_DT: "2026-12-20", OVERDUE_YN: "Y", PICKUP_REQUEST_ID: 123 }] };

async function setup(page: Page, now: () => object, perms = ALL, fail?: (n: number) => number) {
  const sent: { path: string; body: unknown }[] = [], reads: string[] = [];
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/lost-claims/, async (r) => {
    const url = new URL(r.request().url());
    if (r.request().method() === "POST") {
      sent.push({ path: url.pathname.split("/").pop()!, body: r.request().postDataJSON() });
      const st = fail?.(sent.length) ?? 200;
      return json(r, st === 200 ? {} : { code: "ROW_VERSION_CONFLICT", detail: "그사이 바뀌었습니다." }, st);
    }
    reads.push(url.search);
    return json(r, url.pathname.endsWith("/lost-claims") ? list : now());
  });
  return { sent, reads };
}
const open = (page: Page) => page.goto(`${ADMIN}/lost-claims/31`);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const send = (page: Page, name: string) => page.getByRole("dialog").getByRole("button", { name, exact: true });
const field = (page: Page, name: string | RegExp) => page.getByRole("dialog").getByRole("textbox", { name });

test("목록: 단계를 고르면 그 조건으로 읽고, 지난 목표일과 회수 화면의 탭이 보인다", async ({ page }) => {
  const { reads } = await setup(page, () => make([], {}));
  await page.goto(`${ADMIN}/lost-claims`);
  await expect(page.getByRole("row", { name: /울 코트/ })).toContainText("지남");
  await expect(page.getByRole("navigation", { name: "배송 화면" }).getByRole("link", { name: "오지 않은 상품 심사" })).toHaveAttribute("aria-current", "page");
  await btn(page, "결정 대기").click();
  await expect(btn(page, "결정 대기")).toHaveAttribute("aria-pressed", "true");
  await expect.poll(() => reads.at(-1)).toContain("stage=REVIEW");
});

test("심사 요청: 근거, 자료, 의견이 모두 있어야 하고 두 번 눌러도 한 번만 간다", async ({ page }) => {
  const { sent } = await setup(page, () => make([], { REQUEST: null, DECIDE: NO, OBJECT: WAIT.OBJECT }));
  await open(page);
  await expect(btn(page, "승인")).toBeDisabled();
  await expect(page.getByText(`승인, 거절: ${NO}`)).toBeVisible();
  await btn(page, "심사 요청").click();
  await field(page, /판단 근거/).fill("상자 무게");
  await field(page, /확인한 자료/).fill("저울 사진");
  await expect(send(page, "심사 요청")).toBeDisabled();
  await page.getByRole("radio", { name: "환불해 주는 것이 맞음" }).check();
  await send(page, "심사 요청").dblclick();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  expect(sent).toEqual([{ path: "review-requests", body: { basis: "상자 무게", evidence: "저울 사진", opinion: "ACCEPT", rowVersion: 4 } }]);
});

test("거절: 내부 의견과 고객에게 보낼 글이 따로 가고, 고객 칸은 빈칸에서 시작하며 둘 다 있어야 한다", async ({ page }) => {
  const { sent } = await setup(page, () => make([ASKED], WAIT));
  await open(page);
  await btn(page, "거절").click();
  await expect(page.getByRole("dialog")).toContainText("상자 무게가 두 벌과 같음");
  await field(page, /내부 심사 의견/).fill("무게 기록이 한 벌뿐임");
  await expect(field(page, "고객에게 보낼 글")).toHaveValue("");
  await expect(send(page, "거절")).toBeDisabled();
  await field(page, "고객에게 보낼 글").fill("한 벌만 확인되었습니다.");
  await send(page, "거절").click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  expect(sent).toEqual([{ path: "reject", body: { internalOpinion: "무게 기록이 한 벌뿐임", customerReason: "한 벌만 확인되었습니다.", rowVersion: 4 } }]);
});

test("승인하는 사이 바뀌면 창과 글이 남고, 확인한 뒤에만 새 행 버전으로 보낸다", async ({ page }) => {
  let ver = 4;
  const { sent } = await setup(page, () => make([ASKED], WAIT, ver), ALL, (n) => { if (n === 1) { ver = 6; return 409; } return 200; });
  await open(page);
  await btn(page, "승인").click();
  await field(page, /승인한 까닭/).fill("무게가 맞음");
  await send(page, "승인").click();
  const go = page.getByRole("button", { name: /확인했고/ });
  await expect(go).toBeVisible();
  await expect(send(page, "승인")).toBeDisabled();
  await expect(field(page, /승인한 까닭/)).toHaveValue("무게가 맞음");
  await go.click();
  await send(page, "승인").click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  expect(sent.map((s) => (s.body as { rowVersion: number }).rowVersion)).toEqual([4, 6]);
});

test("거절한 뒤: 두 글을 나눠 보이고, 고객의 이의를 적는다", async ({ page }) => {
  const { sent } = await setup(page, () => make([ASKED, REFUSED], { REQUEST: "거절로 끝났습니다.", DECIDE: NO, OBJECT: null }));
  await open(page);
  const r = page.getByRole("region", { name: /^거절 / });
  await expect(r).toContainText("내부 심사 의견 (관리자만)무게 기록이 한 벌뿐임");
  await expect(r).toContainText("고객에게 보낸 글보내신 상자에서");
  await btn(page, "고객의 이의 적기").click();
  await field(page, "고객이 말한 내용").fill("두 벌을 넣었어요");
  await send(page, "고객의 이의 적기").click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  expect(sent).toEqual([{ path: "objections", body: { content: "두 벌을 넣었어요", rowVersion: 4 } }]);
});

test("권한: 조회만 있으면 단추가 없고, 쓰기만 있으면 결정 단추가 없다. 깨진 글도 화면을 멈추지 않는다", async ({ page }) => {
  await setup(page, () => make([step("LOST_CLAIM_REVIEW_REQUESTED", "깨진 {글")], WAIT), [READ]);
  await open(page);
  await expect(page.getByText("깨진 {글")).toBeVisible();
  await expect(btn(page, "승인")).toHaveCount(0);
  await expect(btn(page, "심사 요청")).toHaveCount(0);
  await setup(page, () => make([ASKED], WAIT), [READ, "DLV_SHIPMENT:WRITE"]);
  await page.reload();
  await expect(btn(page, "심사 요청")).toBeDisabled();
  await expect(btn(page, "거절")).toHaveCount(0);
});

for (const where of ["목록", "상세", "거절 창"])
  test(`접근성과 폭: ${where}`, async ({ page }) => {
    await setup(page, () => make([ASKED, REFUSED, step("LOST_CLAIM_OBJECTED", { why: "두 벌을 넣었어요" }, "이물류", "26"), ASKED], WAIT));
    if (where === "목록") await page.goto(`${ADMIN}/lost-claims`);
    else await open(page);
    await expect(page.getByText("울 코트 블랙 M").first()).toBeVisible();
    if (where === "거절 창") { await btn(page, "거절").click(); await expect(page.getByRole("dialog")).toBeVisible(); }
    const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    expect(r.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(" | ")}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    await page.screenshot({ path: test.info().outputPath("shot.png"), fullPage: where !== "거절 창" });
  });
