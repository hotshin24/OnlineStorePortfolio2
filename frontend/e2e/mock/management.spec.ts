import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 경영 통계 (통계 대시보드, 대시보드-3 A): 기간을 자르는 날, 견주지 않는 때, 오늘을 섞지 않음, 1원까지 맞는 단계, 빈 자료와 실패.
// 정해 둔 응답으로 화면만 본다. 실제 DB의 숫자는 14번의 ManagementNumbersTest가 대조한다
type Row = Record<string, unknown>;
const PERMS = ["SYS_STAT_SALES:READ", "SYS_STAT_PRODUCT:READ", "PRD_MASTER:READ", "ORD_ORDER:READ"];
const add = (d: string, n: number) => new Date(Date.parse(`${d}T00:00:00Z`) + n * 864e5).toISOString().slice(0, 10);
const range = (from: string, to: string) => { const out: string[] = []; for (let d = from; d <= to; d = add(d, 1)) out.push(d); return out; };
const line = (salesDt: string, salesChannelCd: string, product: number, refund = 0, o: Row = {}): Row => {
  const grade = Math.round(product * 0.0123), coupon = Math.round(product * 0.031), promo = Math.round(product * 0.0207), emp = 0, ship = 3000 * (product > 0 ? 7 : 0), paid = product - grade - coupon - promo - emp + ship;
  return { salesDt, salesChannelCd, paidOrderCnt: Math.round(product / 312000), paidItemQty: 1, refundRequestCompletedCnt: refund ? 1 : 0, productSalesAmt: product, gradeDiscountAmt: grade, couponDiscountAmt: coupon, promotionDiscountAmt: promo, employeeDiscountAmt: emp, paymentMethodDiscountAmt: 0, deliveryFeeAmt: ship, paidAmt: paid, refundTotalAmt: refund, netSalesAmt: paid - refund, live: false, ...o };
};
/** 요일마다 다르고 조금씩 느는 매출 (시험 자료) */
const wave = (d: string) => { const n = Math.round(Date.parse(d) / 864e5); return Math.round((900 + 260 * Math.sin((n % 7) * 0.9) + 90 * Math.sin(n * 1.7) + ((n - 20700) % 400) * 2.1) * 1e6 / 3) + (n % 9) * 137; };
const normal = (from: string, to: string) => range(from, to).flatMap((d) => [line(d, "PC", Math.round(wave(d) * 0.6), Math.round(wave(d) * 0.041)), line(d, "MOBILE_WEB", Math.round(wave(d) * 1.4), Math.round(wave(d) * 0.1)), line(d, "APP", wave(d), Math.round(wave(d) * 0.062))]);
const CATS: [string, string, number, number][] = [["OUTER/COAT/WOOL_COAT", "울 코트", 78, 68], ["OUTER/JACKET/BLAZER", "블레이저", 41, 40], ["OUTER/JUMPER/PADDING", "패딩", 31, 22], ["TOP/KNIT/SWEATER", "스웨터", 47, 43], ["TOP/SHIRT/BASIC", "기본 셔츠", 15, 17], ["TOP/TSHIRT/SHORT", "반소매", 5, 6], ["BOTTOM/PANTS/WIDE", "와이드 팬츠", 25, 24], ["BOTTOM/DENIM/SLIM", "슬림 데님", 14, 15], ["BOTTOM/SKIRT/PLEATS", "플리츠 스커트", 7, 8], ["DRESS/ONEPIECE/MIDI", "미디", 11, 0], ["SHOES/SNEAKERS/LOW", "로우 스니커즈", 11, 10], ["SHOES/FORMAL/PUMPS", "펌프스", 8, 9], ["BAG/SHOULDER/MINI", "미니 숄더백", 11, 10], ["BAG/TOTE/BIG", "빅 토트", 6, 5], ["ACC/SCARF/MUFFLER", "머플러", -1, 3]];
const cat = (now: boolean) => CATS.map(([keyCd, keyNm, a, b], i) => ({ rank: i + 1, keyId: i + 1, keyCd, keyNm, orderQty: 10, orderAmt: Math.max(0, now ? a : b) * 1e8, canceledAmt: 0, returnedAmt: (now ? a : b) < 0 ? 1e8 : 0, netAmt: (now ? a : b) * 1e8 }));
const sku = (styleNm: string, i: number) => ({ styleId: i, styleNm, colorNm: "Black", sizeNm: "M", qty: 31 - i * 4, amt: (31 - i * 4) * 289000, orderQty: 12, cancelReturnQty: 6 - i, cancelReturnRt: Math.round(((6 - i) / 12) * 1000) / 10 });
const NAMES = ["Belted Wool Coat", "Cable Knit Sweater", "Quilted Down Jacket", "Wide Leg Trousers", "Mono Shoulder Bag"];
const today = (o: Row = {}) => ({ netSalesAmt: 712480000, yesterdaySameTimeAmt: 684930000, deltaAmt: 27550000, paidAmt: 748120000, refundAmt: 35640000, paidCnt: 1068, cancelReturnQty: 97, shippedCnt: 912, deliveredCnt: 1204, ...o });
const SEASONS = { readAt: "2026-12-26T16:20:01", recordedFromDt: "2026-01-01", recordedToDt: "2026-12-26", actualBasis: "BEFORE_DISCOUNT_LESS_CANCEL_RETURN", targetBasis: "UNDECIDED", targetVisible: true, seasons: [
  { seasonId: 4, seasonCd: "27SS", seasonNm: "2027 봄여름", seasonStatusCd: "PLANNING", targetAmt: null, orderAmt: null, canceledAmt: null, returnedAmt: null, actualAmt: null, returnsMissingToDt: null },
  { seasonId: 3, seasonCd: "26FW", seasonNm: "2026 가을겨울", seasonStatusCd: "OPERATING", targetAmt: 230000000000, orderAmt: 176000000000, canceledAmt: 1800000000, returnedAmt: 0, actualAmt: 174200000000, returnsMissingToDt: "2026-12-01" }] };

type Opt = { methods?: Row[]; baseAt?: string; rows?: (from: string, to: string) => Row[]; today?: Row; perms?: string[]; seasons?: unknown; seasonStatus?: number; catsFail?: boolean; catsOff?: number };
async function open(page: Page, o: Opt = {}, query = "") {
  const asked: string[] = [], baseAt = o.baseAt ?? "2026-12-26T16:20:31", day = baseAt.slice(0, 10), perms = o.perms ?? PERMS;
  await adminSession(page, perms, []);
  await page.route("**/api/admin/dashboards/stats", (r) => json(r, { name: "stats", baseAt, sections: { today: today(o.today),
    trend: { daily: [], weekly: range(add(day, -11), day).map((_, i) => ({ label: add("2026-10-05", i * 7), netSalesAmt: 6.1e9 + i * 1.3e8 })), monthly: Array.from({ length: 12 }, (_, i) => ({ label: `2026-${String(i + 1).padStart(2, "0")}`, netSalesAmt: 2.1e10 + i * 9e8 })), byMethod: o.methods ?? [{ methodCd: "CARD", amt: 9e9, cnt: 31204 }, { methodCd: "EASY_PAY", amt: 7e9, cnt: 26110 }] },
    ...(perms.includes("SYS_STAT_PRODUCT:READ") ? { ranks: { weekFrom: add(day, -7), weekTo: add(day, -1), todayTop: NAMES.map(sku), weekCancelQty: NAMES.map(sku), weekCancelRate: NAMES.map(sku) } } : {}) } }));
  await page.route("**/api/admin/stats/sales?*", (r) => { const q = new URL(r.request().url()).searchParams, f = q.get("from")!, t = q.get("to")!; asked.push(`${f}~${t}`); return json(r, (o.rows ?? normal)(f, t)); });
  await page.route("**/api/admin/stats/products?*", (r) => (o.catsFail ? json(r, { code: "X", detail: "시험" }, 500) : (() => {
    // 두 집계의 상품 금액은 같아야 한다: 첫 분류의 주문 금액으로 맞추고 catsOff만큼 일부러 어긋나게 한다
    const q = new URL(r.request().url()).searchParams, list = cat(q.get("to") === add(day, -1)), all = (o.rows ?? normal)(q.get("from")!, q.get("to")!).reduce((a, x) => a + Number(x.productSalesAmt), 0);
    list[0].orderAmt += all - list.reduce((a, x) => a + x.orderAmt, 0) - (o.catsOff ?? 0);
    return json(r, list);
  })()));
  if (o.seasons !== undefined || o.seasonStatus) await page.route("**/api/admin/stats/seasons?*", (r) => json(r, o.seasons ?? {}, o.seasonStatus ?? 200));
  await page.goto(`${ADMIN}/dashboards/stats${query}`);
  await expect(page.getByRole("list", { name: /주 매출 요약/ })).toBeVisible();
  return asked;
}
const kpi = (page: Page, name: string | RegExp) => page.getByRole("list", { name: /주 매출 요약/ }).getByRole("listitem").filter({ hasText: name });
const region = (page: Page, name: string) => page.getByRole("region", { name });
const shot = (page: Page, name: string, project: string) => page.screenshot({ path: `${process.env.SHOTS ?? "/tmp"}/경영통계_${name}_${project}.png`, fullPage: true });
const won = (s: string | null) => Number((s ?? "").replace("−", "-").replace(/[^\d-]/g, ""));

test("4주가 기본: 어제까지 28일, 쪽 넘침 없음, 글자 대비", async ({ page }, info) => {
  const asked = await open(page, { seasons: SEASONS });
  await expect(kpi(page, "4주 순매출")).toContainText(/\d%/);
  await expect(region(page, "관리 분류별 판매").getByRole("link", { name: /울 코트/ })).toBeVisible();
  expect(asked).toEqual(["2026-10-31~2026-12-25"]);   // 앞 28일의 첫날부터 어제까지 한 번에. 오늘은 묻지 않음
  await expect(region(page, "4주 요약")).toContainText("11월 28일 ~ 12월 25일");
  await expect(region(page, "4주 요약")).toContainText("집계 기준 시각 2026-12-26 16:20의 값. 이후 취소·반품에 따라 바뀔 수 있음");
  await expect(page.getByText("확정 매출")).toHaveCount(0);
  await expect(page.getByText("달성률")).toHaveCount(0);
  await shot(page, "4주", info.project.name);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  const bad = await new AxeBuilder({ page }).include("main").analyze();
  expect(bad.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).slice(0, 3).join(" | ")}`)).toEqual([]);
});

// 14번의 표 (ManagementNumbersTest.PERIODS, 기준 2026-10-28 12:00). 날마다의 금액도 같은 시험의 것
for (const [weeks, from, to, prevFrom, prevTo, now, prev, rt] of [
  [1, "2026-10-21", "2026-10-27", "2026-10-14", "2026-10-20", 3_000, 12_000, "75.0% 줄어듦"],
  [4, "2026-09-30", "2026-10-27", "2026-09-02", "2026-09-29", 31_000, 96_000, "67.7% 줄어듦"],
  [13, "2026-07-29", "2026-10-27", "2026-04-29", "2026-07-28", 511_000, 1_536_000, "66.7% 줄어듦"],
] as const) test(`${weeks}주는 어제까지로 자르고 금액이 14번의 표와 같다`, async ({ page }) => {
  const day = "2026-10-28", ago = [1, 7, 8, 14, 28, 29, 56, 57, 91, 92, 182, 183];
  const rows = (f: string, t: string) => range(f, t).map((d) => { const i = ago.findIndex((n) => add(day, -n) === d), v = i < 0 ? 0 : 1000 << i; return { ...line(d, "PC", 0), productSalesAmt: v, paidAmt: v, netSalesAmt: v, paidOrderCnt: v ? 1 : 0 }; });
  const asked = await open(page, { baseAt: `${day}T12:00:00`, rows }, `?weeks=${weeks}`);
  expect(asked).toEqual([`${prevFrom}~${to}`]);
  expect(add(prevTo, 1)).toBe(from);
  await expect(kpi(page, `${weeks}주 순매출`)).toContainText(rt);
  await expect(region(page, "순매출이 되기까지").getByRole("list").getByRole("listitem").last()).toContainText(`순매출${now.toLocaleString("ko-KR")}원`);
  await region(page, "순매출 추이").getByText("표로 보기").click();
  const cells = await region(page, "순매출 추이").locator("tbody tr").evaluateAll((l) => l.map((r) => [...r.children].map((c) => c.textContent)));
  expect([cells.at(-1)![0], cells[0][0], cells.at(-1)![2], cells[0][2], cells.length]).toEqual([from, to, prevFrom, prevTo, weeks * 7]);
  expect([cells.reduce((a, c) => a + won(c[1]), 0), cells.reduce((a, c) => a + won(c[3]), 0)]).toEqual([now, prev]);
});

test("앞 기간이 0원이거나 음수면 견주지 않는다. 환불도 없으면 없다고 적는다", async ({ page }) => {
  for (const past of [0, -50_000]) {
    await open(page, { rows: (f, t) => range(f, t).map((d) => (d >= "2026-11-28" ? line(d, "PC", 624_000) : { ...line(d, "PC", 0), refundTotalAmt: -past, netSalesAmt: past })) });
    await expect(kpi(page, "4주 순매출")).toContainText("비교할 매출 없음");
    await expect(kpi(page, "4주 순매출")).not.toContainText("%");
    await expect(kpi(page, "결제 완료 주문")).toContainText("비교할 주문 없음");
    await expect(region(page, "판매 채널")).toContainText("비교할 매출 없음");
    if (past === 0) await expect(kpi(page, "취소·환불")).toContainText("앞 4주에는 환불 없음");
  }
});

test("집계가 없는 날은 0원이 아니라 없다고 적고, 앞 기간이 비면 견주지 않는다", async ({ page }, info) => {
  await open(page, { rows: (f, t) => normal(f, t).filter((r) => !["2026-12-10", "2026-12-11", "2026-11-05"].includes(String(r.salesDt))) });
  await expect(region(page, "4주 요약")).toContainText("집계가 없는 날이 2일");
  await expect(kpi(page, "4주 순매출")).toContainText("앞 4주의 집계가 1일 없어 견주지 않음");
  const channels = region(page, "판매 채널");
  await expect(channels.getByRole("listitem").first()).toContainText("앞 4주의 집계가 1일 없어 견주지 않음");
  await expect(channels).not.toContainText(/보다 [▲▼]/);
  await region(page, "순매출 추이").getByText("표로 보기").click();
  await expect(region(page, "순매출 추이").getByRole("row", { name: /2026-12-10/ })).toContainText("집계 없음");
  await shot(page, "빠진날", info.project.name);
});

test("자료가 하나도 없으면 빈 문구만. 만든 숫자가 없다", async ({ page }, info) => {
  await open(page, { rows: () => [], today: Object.fromEntries(Object.keys(today()).map((k) => [k, 0])), seasons: { ...SEASONS, seasons: [] } });
  await expect(region(page, "순매출 추이")).toContainText("두 기간 모두 집계된 매출이 없습니다.");
  await expect(region(page, "순매출이 되기까지")).toContainText("이 기간에 결제와 환불이 없습니다.");
  await expect(region(page, "판매 채널")).toContainText("이 기간의 순매출이 없습니다.");
  await expect(region(page, "시즌 목표와 판매")).toContainText("등록된 시즌이 없습니다.");
  expect((await region(page, "시즌 목표와 판매").boundingBox())!.height).toBeLessThan(120);
  await expect(region(page, "오늘의 순매출 현황")).toContainText("비교할 매출 없음");
  await shot(page, "빈자료", info.project.name);
});

test("순매출이 되기까지: 단계를 더하면 순매출과 1원까지 같고, 어긋나면 그림을 그리지 않는다", async ({ page }) => {
  await open(page);
  const box = region(page, "순매출이 되기까지"), steps = await box.getByRole("list").getByRole("listitem").evaluateAll((l) => l.map((x) => [x.children[0].textContent, x.children[2].textContent]));
  const v = steps.map(([k, s]) => [k, won(s)] as [string, number]), of = (k: string) => v.find((x) => x[0] === k)![1];
  expect(v.slice(0, v.findIndex((x) => x[0] === "결제 금액")).reduce((a, x) => a + x[1], 0)).toBe(of("결제 금액"));
  expect(of("결제 금액") + of("취소·환불")).toBe(of("순매출"));
  await expect(box).toContainText("임직원 할인, 결제 수단 할인: 이 기간 0원");
  await open(page, { rows: (f, t) => normal(f, t).map((r, i) => (i === 100 ? { ...r, deliveryFeeAmt: 1 } : r)) });
  await expect(box.getByRole("note")).toContainText("맞지 않아 그림을 그리지 않았습니다");
  await expect(box.getByRole("list")).toHaveCount(0);
});

test("오늘은 따로: 어제 같은 시각과 견주고, 그래프에서 끝난 날과 잇지 않는다", async ({ page }) => {
  await open(page);
  const box = region(page, "오늘의 순매출 현황");
  await expect(box).toContainText("진행 중 · 16:20까지");
  await expect(box).toContainText("27,550,000원 많음 (4.0%)");
  await expect(box).toContainText("어제 16:20까지 684,930,000원");
  const chart = region(page, "순매출 추이").getByRole("img", { name: /날짜별 순매출/ });
  await chart.focus();
  await page.keyboard.press("End");
  await expect(region(page, "순매출 추이")).toContainText("오늘 712,480,000원 16:20까지, 진행 중. 앞 기간과 견주지 않습니다.");
  await page.keyboard.press("ArrowLeft");
  await expect(region(page, "순매출 추이")).toContainText(/12월 25일 [\d,]+원\s*11월 27일 [\d,]+원/);
});

test("시즌: 금액만 따로, 목표 없음과 반품 미반영을 적는다. 조회가 없는 서버면 한 줄로 적는다", async ({ page }) => {
  await open(page, { seasons: SEASONS });
  const box = region(page, "시즌 목표와 판매");
  await expect(box.getByRole("listitem").filter({ hasText: "2027 봄여름" })).toContainText(/목표 없음\s*판매 금액\s*판매 자료 없음/);
  await expect(box.getByRole("listitem").filter({ hasText: "2026 가을겨울" })).toContainText(/230,000,000,000원\s*판매 금액\s*174,200,000,000원/);
  await expect(box).toContainText("12월 1일까지 반품 미반영");
  await expect(box).toContainText("기준 미확정");
  await expect(box).not.toContainText("%");
  await open(page, { seasons: { ...SEASONS, targetVisible: false, seasons: SEASONS.seasons.map((x) => ({ ...x, targetAmt: null })) } });
  await expect(box.getByRole("listitem").filter({ hasText: "2026 가을겨울" })).toContainText("볼 권한 없음");
  await open(page, { seasonStatus: 404 });
  await expect(box).toContainText("시즌 자료를 불러올 수 없습니다.");
});

test("분류 칸을 누르면 같은 기간의 상품 통계로. 음수인 분류는 표에만", async ({ page }) => {
  await open(page);
  const box = region(page, "관리 분류별 판매");
  await expect(box.getByRole("link", { name: "아우터 울 코트 ▲ 14.7% 78.0억원" })).toHaveAttribute("href", "/stats/products?groupBy=CATEGORY&from=2026-11-28&to=2026-12-25");
  // 모든 칸에 이름과 둘째 줄이 보이고, 옅은 칸은 모두 ▼. 기타로 묶은 것까지 더하면 표의 0보다 큰 분류와 같다
  const map = box.getByRole("group", { name: /칸을 누르면/ });
  const tiles = await map.locator("a").evaluateAll((l) => l.map((a) => {
    const r = a.getBoundingClientRect(), seen = [...a.children].filter((c) => { const b = c.getBoundingClientRect(); return b.width > 2 && b.bottom <= r.bottom + 1; }).map((c) => c.textContent ?? "");
    return { seen, soft: getComputedStyle(a).backgroundColor, title: a.getAttribute("title")! };
  }));
  const [dark] = tiles.map((x) => x.soft);
  for (const x of tiles) { expect(x.seen.length, x.title).toBeGreaterThanOrEqual(2); expect(x.seen.some((v) => v.startsWith("▼")), x.title).toBe(x.soft !== dark); }
  expect(tiles.some((x) => /^기타 \d+개$/.test(x.seen[0]))).toBe(true);
  expect(tiles.reduce((a, x) => a + Number(/([\d.]+)억원/.exec(x.title)![1]) * 10, 0)).toBe(CATS.reduce((a, c) => a + Math.max(0, c[2]) * 10, 0));
  await expect(box.getByRole("link", { name: /머플러/ })).toHaveCount(0);
  await expect(box).toContainText("분류 1개는 표에만 있습니다");
  await expect(box).toContainText(`기타에 묶인 것까지 ${CATS.filter((c) => c[2] > 0 && c[2] < c[3]).length}개`);
  await box.getByText("표로 보기").click();
  await expect(box.getByRole("row", { name: /머플러/ })).toContainText("-100,000,000원");
  await expect(box.getByRole("row", { name: /미디/ })).toContainText("비교 없음");
  await expect(box.getByRole("row")).toHaveCount(CATS.length + 1);
  await expect(box.getByRole("note")).toHaveCount(0);
  await open(page, { catsOff: 12_300 });
  await expect(box.getByRole("note")).toContainText("상품 판매가와 12,300원 다릅니다");
});

test("한 조회가 실패해도 다른 칸은 보이고, 상품 권한이 없으면 그 칸들을 뺀다. 표는 한 번에 펼친다", async ({ page }) => {
  await open(page, { catsFail: true });
  await expect(region(page, "관리 분류별 판매").getByRole("alert")).toContainText("0건을 뜻하지 않습니다", { timeout: 20_000 });
  await expect(kpi(page, "4주 순매출")).toContainText("%");
  await page.getByRole("button", { name: "표 모두 펼치기" }).click();
  await expect(region(page, "순매출 추이").getByRole("table")).toBeVisible();
  await expect(region(page, "순매출이 되기까지").getByRole("table")).toBeVisible();
  await page.getByRole("button", { name: "13주" }).click();
  await expect(page).toHaveURL(/weeks=13/);
  await expect(kpi(page, "13주 순매출")).toBeVisible();
  await open(page, { perms: ["SYS_STAT_SALES:READ"] });
  await expect(region(page, "순매출이 되기까지")).toBeVisible();
  for (const name of ["관리 분류별 판매", "시즌 목표와 판매", "오늘 많이 팔린 상품"]) await expect(region(page, name)).toHaveCount(0);
});

test("더 보기: 이번 주와 이번 달은 진행 중으로 가른다", async ({ page }, info) => {
  await open(page, {}, "?weeks=13");
  await page.getByText(/^더 보기: 최근 12주/).click();
  await expect(region(page, "최근 12주")).toContainText("이번 주 (진행 중)");
  await expect(region(page, "최근 12개월")).toContainText("이번 달 (진행 중)");
  await expect(region(page, "이번 달 결제 수단").getByRole("figure")).toBeVisible();
  await shot(page, "13주", info.project.name);
  // 비율은 화면이 다시 세지 않고 받은 값 그대로
  await expect(region(page, "취소·반품 비율이 높은 상품").getByRole("row", { name: /Belted Wool Coat/ })).toContainText("6 / 1250.0%");
  await open(page, { methods: [{ methodCd: "CARD", amt: 9e9, cnt: 31204 }] });
  await page.getByText(/^더 보기: 최근 12주/).click();
  await expect(region(page, "이번 달 결제 수단")).toContainText("9,000,000,000원카드 31,204건");
  await expect(region(page, "이번 달 결제 수단").getByRole("figure")).toHaveCount(0);
});
