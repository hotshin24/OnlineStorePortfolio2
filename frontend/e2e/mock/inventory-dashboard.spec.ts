import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 재고·물류 대시보드 (30번). 정해 둔 응답이라 화면만 본다. 숫자는 모두 시험용으로 지어낸 것이고, 실제 DB와의 대조는 13번의 시험이 한다
const DIR = process.env.SHOTS;
const PERMS = ["INV_STOCK:READ", "DLV_SHIPMENT:READ"];
const DAY = (i: number) => new Date(Date.UTC(2026, 11, 26 - i)).toISOString().slice(0, 10);
const trend = (days: number) => Array.from({ length: days }, (_, i) => ({ dt: DAY(days - 1 - i), shippedCnt: 20 + ((i * 7) % 13), deliveredCnt: 15 + ((i * 5) % 11) }));
const wh = (warehouseId: number, warehouseCd: string, warehouseNm: string, v: number[]) => { const [available, reserved, allocated, defective, hold, soldOut, availableZero, low] = v; return { warehouseId, warehouseCd, warehouseNm, normal: available + reserved + allocated, available, reserved, allocated, defective, hold, soldOut, availableZero, low }; };
const OLD = {
  stocks: [wh(1, "ICH01", "이천 출고 센터", [8200, 310, 490, 45, 12, 38, 20, 27]), wh(2, "BSN01", "부산 보관 센터", [2600, 0, 60, 5, 0, 11, 9, 6])],
  todo: { EXCEPTION_CHECKING: 4, TRANSFER_OVERDUE: 1, TRANSFER_PLANNED: 2, TRANSFER_LOSS_PENDING: 0, SHIPMENT_READY: 18, SHIPMENT_WAREHOUSE_WORKING: 31, DISPATCH_STALLED: 3, CANCEL_STALLED: 0, MISSING_OPEN: 1, DUE_SOON: 6, CUTOFF_MISSED: 2 },
  stallHours: { dispatch: 24, cancel: 4 }, dueSoonHours: 24, shipCutoff: { time: "14:00", passed: true, shipmentWorkDay: true }, trend: trend(14),
  recon: [{ reconciliationRunId: 9, typeCd: "INTERNAL_RECONCILIATION_COMMITMENT", reconciliationDt: "2026-12-25", statusCd: "COMPLETED", outcomeCd: "MATCHED", differenceCnt: 0, newExceptionCnt: 0, startedAt: "2026-12-26T01:00:00" }],
};
const share = (l: [string, string, number][]) => l.map(([key, name, available]) => ({ key, name, available, skuCnt: 10 }));
const FULL = { ...OLD, trendDays: 14, todo: { ...OLD.todo, OVERDUE: 5 }, stages: { ready: 18, working: 22, awaitingDispatch: 9 }, shortageCnt: 27,
  stockShare: { byCategory: share([["OUTER", "아우터", 5200], ["TOP", "상의", 3300], ["BOTTOM", "하의", 2300], ["DRESS", "원피스", 0]]), byBrand: share([["1", "MONOWAVE", 7800], ["2", "MONOWAVE STUDIO", 3000]]) },
  shortage: ["Wool Coat", "Cable Knit", "Loafer Bag", "Straight Jeans", "Argyle Jumper", "Puffer Jacket", "Satin Dress", "Leather Boots", "Polo Shirt", "Pleated Skirt"].map((styleNm, i) => ({ stockId: 51 + i, warehouseNm: i % 4 === 3 ? "부산 보관 센터" : "이천 출고 센터", styleNo: `MW26FW${100 + i}`, styleNm, colorNm: "Black", sizeCd: "M", orderable: 1 + Math.floor(i / 2), available: 3 + i, safety: 2 })).sort((a, b) => b.orderable - a.orderable) };

async function open(page: Page, sections: object, perms = PERMS) {
  const asked: string[] = [];
  await adminSession(page, perms, []);
  await page.route("**/api/admin/dashboards/inventory**", (r) => {
    const days = new URL(r.request().url()).searchParams.get("days");
    asked.push(days ?? "-");
    return json(r, { name: "inventory", baseAt: "2026-12-26T14:20:31", sections: days ? { ...sections, trend: trend(Number(days)), trendDays: Number(days) } : sections });
  });
  await page.goto(`${ADMIN}/dashboards/inventory`);
  await expect(page.getByRole("heading", { level: 1, name: "재고·물류 대시보드" })).toBeVisible();
  return asked;
}
const panel = (page: Page, name: string | RegExp) => page.getByRole("region", { name });
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  await expect(page.getByText(/undefined|NaN/)).toHaveCount(0);
};

test("모든 자료가 있을 때: 숫자가 응답과 같고, 누르면 같은 조건의 목록으로 간다", async ({ page }, info) => {
  await open(page, FULL);
  const top = page.getByRole("list", { name: "재고와 출고의 지금" });
  for (const [name, value, to] of [["판매 가능 합계", "10,800개", "/stocks"], ["품절", "49건", "/stocks?soldOut=true"], ["출고 기한 지남", "5건", "/shipments?overdue=true"], ["출고 기한 임박", "6건", "/shipments?dueSoon=true"]]) {
    const link = top.getByRole("listitem").filter({ has: page.getByText(name, { exact: true }) }).getByRole("link");
    await expect(link).toContainText(value);
    await expect(link).toHaveAttribute("href", to);
  }
  await expect(top.getByRole("listitem").filter({ hasText: "품절 임박" })).toContainText("33건");
  const bars = panel(page, "창고별 재고");
  await expect(bars).toContainText("9,045개");   // 이천: 8,200 + 310 + 490 + 45
  await expect(bars.getByRole("link", { name: "이천 출고 센터 불량 45" })).toHaveAttribute("href", "/stocks?warehouseId=1&defective=true");
  const stages = page.getByRole("list", { name: "출고 단계마다 머문 건수" }).getByRole("listitem");
  await expect(stages).toHaveText([/작업 지시 전18건/, /창고 작업 중22건/, /출발 대기9건/]);
  await expect(page.getByRole("main")).not.toContainText(/퍼널|전환율/);
  const todo = page.getByRole("list", { name: "재고·물류 처리할 일" });
  await expect(todo.getByRole("listitem")).toHaveCount(8);
  await expect(todo).not.toContainText(/작업 지시 전|창고 작업 중|출고 기한/);   // 위에 이미 있는 것은 되풀이하지 않는다
  const urgent = page.getByRole("list", { name: "곧 품절될 상품, 남은 수량이 적은 순서" }).getByRole("listitem");
  await expect(urgent).toHaveCount(8);
  await expect(urgent).toContainText([/Wool Coat.*마지막 1개/, /Cable Knit.*마지막 1개/, /Loafer Bag.*2개 남음/, /Straight Jeans.*2개 남음/, /Argyle Jumper.*3개 남음/, /Puffer Jacket.*3개 남음/, /Satin Dress.*4개 남음/, /Leather Boots.*4개 남음/]);
  await expect(panel(page, "최근 14일 출고·배송 완료").getByText("오늘 (진행 중)")).toHaveCount(2);
  const ticks = (name: string) => page.getByRole("img", { name: new RegExp(`최근 14일 ${name}`) }).locator('[class*="yTick"]').allTextContents();
  const out = await ticks("창고 출발");
  expect(out).toEqual(["0", "10", "20", "30", "40"]);      // 창고 출발의 가장 큰 날이 32건
  expect(await ticks("배송 완료")).toEqual(out);            // 가장 큰 날이 25건이어도 같은 눈금
  await expect(panel(page, "최근 대사 실행")).not.toContainText("INTERNAL_");
  await expect(panel(page, "무엇이 재고를 차지하나").getByRole("link", { name: "아우터" })).toHaveAttribute("href", "/stocks?category=OUTER");
  await expect(panel(page, "무엇이 재고를 차지하나")).toContainText("48.1%");
  await expect(page.getByText("팔 수 있는 재고가 없는 1개는 그림에 없습니다.")).toBeVisible();
  await expect(panel(page, "곧 품절될 상품").getByRole("link", { name: "Wool Coat" })).toHaveAttribute("href", "/stocks/51");
  if (DIR) await page.screenshot({ path: `${DIR}/inventory-${info.project.name}.png`, fullPage: true });
  await clean(page);
});

test("키보드: 나누는 기준과 출고 기간을 Tab과 Enter로 바꾸고, 기간은 출고에만 걸린다", async ({ page }) => {
  const asked = await open(page, FULL);
  await page.getByRole("button", { name: "브랜드", exact: true }).focus();
  await page.keyboard.press("Enter");
  await expect(panel(page, "무엇이 재고를 차지하나").getByRole("link", { name: "MONOWAVE STUDIO" })).toHaveAttribute("href", "/stocks?brandId=2");
  await page.getByRole("button", { name: "30일", exact: true }).focus();
  await page.keyboard.press("Enter");
  const chart = panel(page, "최근 30일 출고·배송 완료");
  await expect(chart).toBeVisible();
  expect(asked).toContain("30");
  await chart.getByText("날짜마다 보기").click();
  await expect(chart.getByRole("row")).toHaveCount(31);
  await expect(page.getByRole("button", { name: "30일", exact: true })).toHaveAttribute("aria-pressed", "true");
  await expect(panel(page, "창고별 재고")).toContainText("9,045개");
  await clean(page);
});

test("새 자료가 없는 서버: 0으로 그리지 않고 제공하지 않는다고 적으며, 출발 대기를 따로 지어내지 않는다", async ({ page }) => {
  await open(page, OLD);
  const top = page.getByRole("list", { name: "재고와 출고의 지금" });
  await expect(top.getByRole("listitem").filter({ hasText: "출고 기한 지남" })).toContainText("제공하지 않는 서버");
  await expect(page.getByText("이 서버에서는 제공하지 않는 자료입니다. 0을 뜻하지 않습니다.")).toHaveCount(2);
  await expect(page.getByRole("list", { name: "출고 단계마다 머문 건수" }).getByRole("listitem")).toHaveCount(2);
  await expect(page.getByText("출발을 기다리는 건도 들어 있습니다")).toBeVisible();
  await expect(page.getByText("모든 창고의 수입니다")).toBeVisible();
  await expect(page.getByRole("button", { name: "30일", exact: true })).toHaveCount(0);
  await clean(page);
});

test("빈 자료와 권한: 담당 창고가 없으면 그렇게 적고, 출고만 볼 수 있으면 재고 칸이 없다", async ({ page }) => {
  await open(page, { ...FULL, stocks: [], recon: [], shortage: [], shortageCnt: 0, stockShare: { byCategory: [], byBrand: [] }, stages: { ready: 0, working: 0, awaitingDispatch: 0 }, trend: trend(14).map((r) => ({ ...r, shippedCnt: 0, deliveredCnt: 0 })), todo: Object.fromEntries(Object.keys(FULL.todo).map((k) => [k, 0])) });
  await expect(page.getByText("담당 창고가 없습니다.").first()).toBeVisible();
  await expect(page.getByText("팔 수 있는 재고가 없습니다.")).toBeVisible();
  await clean(page);
  const { stocks: _s, recon: _r, stockShare: _a, shortage: _b, shortageCnt: _c, ...ship } = FULL;
  await open(page, ship, ["DLV_SHIPMENT:READ"]);
  await expect(panel(page, "출고, 지금 머문 곳")).toBeVisible();
  await expect(panel(page, "창고별 재고")).toHaveCount(0);
  await expect(page.getByText("판매 가능 합계")).toHaveCount(0);
  await clean(page);
});
