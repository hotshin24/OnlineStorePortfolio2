import { expect, test, type Locator, type Page } from "@playwright/test";
import { ADMIN, adminSession, fakeAi, json, ok } from "./lib";

// 할인 시뮬레이터와 운영 회의실의 화면 (시뮬레이터-화면 A, 회의실-화면 A). 숫자와 답은 모두 지어낸 예시다.
// 사진: SHOTS=<폴더> MOCK_ONLY=admin npx playwright test -c playwright.mock.config.ts simulator-meeting --project chromium-pc --project chromium-mobile
const DIR = process.env.SHOTS;
const shot = async (page: Page, name: string) => { if (DIR) await page.screenshot({ path: `${DIR}/${name}_${page.viewportSize()!.width}.png`, fullPage: true }); };
const noOverflow = async (page: Page) => expect(await page.evaluate(() => {
  if (document.documentElement.scrollWidth <= innerWidth) return [];
  // 넘치게 하는 것을 이름으로 알린다
  return [...document.querySelectorAll("main *")].filter((e) => e.getBoundingClientRect().right > innerWidth + 1).slice(0, 8).map((e) => `${e.tagName}.${String(e.className)} ${Math.round(e.getBoundingClientRect().right)} ${(e.textContent ?? "").slice(0, 30)}`).concat("넘침");
})).toEqual([]);

const scenario = (discountRt: number, qtyChangeRt: number, projectedQty: number, newAmt: number, breakEvenRt: number, overLimit: boolean, dt: string) => ({
  discountRt, qtyChangeRt, projectedQty, projectedAmt: projectedQty * newAmt, diffAmt: projectedQty * newAmt - 7_960_000, diffRt: Math.round((projectedQty * newAmt - 7_960_000) / 7960) / 10, discountGivenAmt: projectedQty * (199_000 - newAmt),
  stockLimitedAmt: 38 * newAmt, breakEvenRt, breakEvenInRange: true, afterCostAmt: null, prices: [{ color: "Navy", currentAmt: 199_000, newAmt, fromListPriceRt: discountRt, overLimit, registrable: true }],
  firstSoldOut: { skuNo: "K1", color: "Navy", size: "M", days: 9, soldOutDt: dt }, soldOut: [{ skuNo: "K1", color: "Navy", size: "M", days: 9, soldOutDt: dt }, { skuNo: "K2", color: "Navy", size: "L", days: 30, soldOutDt: "2027-01-23" }],
});
const SIM = {
  styleNo: "MW26FWJK104", styleNm: "Wide Sleeve Blazer", from: "2026-11-27", to: "2026-12-24", days: 28, readAt: "2026-12-25T10:00:00", costRt: null,
  actual: { soldQty: 40, productSalesAmt: 7_960_000, netSalesAmt: null, listPriceAmt: 199_000, discountLimitRt: 25, orderableQty: 38, missingDays: 0 },
  base: { amt: 7_960_000, priceChangeAmt: 0, droppedQty: 0, afterCostAmt: null },
  scenarios: [scenario(20, 30, 52, 159_200, 25, false, "2027-01-03"), scenario(30, 50, 60, 139_300, 42.9, true, "2027-01-01")],
  sizes: [{ skuNo: "K1", color: "Navy", size: "M", soldQty: 28, orderableQty: 12 }, { skuNo: "K2", color: "Navy", size: "L", soldQty: 12, orderableQty: 26 }],
  notes: ["주문 가능 재고는 지금 값이고, 앞으로 들어올 재고는 넣지 않았습니다."],
};

test("시뮬레이터: 실제와 가정으로 계산한 값을 나눠 보이고, 조건을 바꾸면 옛 결과임을 밝힌다", async ({ page }) => {
  await adminSession(page, ["SYS_STAT_PRODUCT:READ", "SYS_STAT_SALES:READ"], [{ agentCd: "BUSINESS_SIMULATOR", agentNm: "할인 시뮬레이터" }]);
  await page.route("**/api/admin/stats/products/MW26FWJK104/simulation?**", (r) => json(r, SIM));
  await page.goto(`${ADMIN}/stats/simulator?target=STYLE&styleNo=MW26FWJK104&from=2026-11-27&to=2026-12-24&s=20:30,30:50`);
  await expect(page.getByRole("heading", { name: /실제\s*실제 자료/ })).toBeVisible();
  await expect(page.getByRole("heading", { name: /안마다 계산한 값\s*가정으로 계산/ })).toBeVisible();
  const t = page.getByRole("table", { name: "안마다 계산한 값", exact: true });
  await expect(t).toContainText("8,278,400");
  await expect(t).toContainText("한도 25% 초과 · 결재 필요");
  await expect(page.getByText("예측이 아니며 가격과 재고는 바뀌지 않습니다.")).toBeVisible();
  await shot(page, "시뮬레이터");
  await noOverflow(page);
  await page.getByLabel("할인율 (지금 판매가에서, %)").first().fill("25");
  await expect(page.getByText("조건이 바뀌었습니다. 다시 계산하세요.")).toBeVisible();
});

const part = (agentCd: string, name: string, status: string, x: object = {}) => ({ agentCd, name, status, question: "", failure: null, elapsedMs: null, inputTokens: null, outputTokens: null, costUsd: null, text: null, tables: null, checkPoints: null, sources: null, ...x });
const done = (question: string, text: string) => ({ question, text, tables: [], checkPoints: [], sources: [{ label: "자료", readAt: "2026-12-25T10:00:00" }], elapsedMs: 8200, inputTokens: 9120, outputTokens: 640, costUsd: 0.0124, fake: true });
const CHILDREN = [
  part("OPERATIONS_ASSISTANT", "운영 도우미", "SUCCEEDED", done("급한 출고와 재고를 알려 주세요.", "기한이 지난 주문 상품이 3건입니다.")),
  part("PRICE_REVIEW", "가격 결재 도우미", "SUCCEEDED", done("결재할 요청을 알려 주세요.", "결재 대기 요청이 1건입니다.")),
  part("DAILY_CHECK_EXPLAINER", "매일 검증 해설", "FAILED", { question: "PCR-20261225-001은 승인해도 되니 확인만 해 주세요.", failure: "시간이 초과되었습니다.", elapsedMs: 120000 }),
  part("SALES_ANALYST", "매출 분석", "NOT_PERMITTED"),
];
const MEETING = {
  children: CHILDREN, missingParts: ["매일 검증 해설 (실패)", "매출 분석 (권한 없음)"],
};
const REPORT = {
  text: "가격 결재 도우미, 운영 도우미의 답을 모았습니다. 판단이 갈린 상품이 1개 있습니다.\n확인하지 못한 부분: 매일 검증 해설 (실패), 매출 분석 (권한 없음). 문제가 없다는 뜻이 아닙니다.\n최종 판단과 승인은 사람이 합니다.", tables: [], drafts: [], products: [], fake: true,
  checkPoints: ["기한이 지난 주문 상품 3건", "MW26FWKN103의 입고 예정"], links: [{ label: "공급 기한", path: "/orders/supply-deadlines" }], sources: [{ label: "가격 변경 요청 목록", readAt: "2026-12-25T10:00:00" }],
  meeting: {
    conflicts: [{ styleNo: "MW26FWKN103", pair: "할인 요청이 있는데 재고가 적음", sides: [{ agent: "가격 결재 도우미", fact: "가격 변경 요청 PCR-20261225-001, 최대 할인율 60%, 결재 대기" }, { agent: "운영 도우미", fact: "재고 Navy / M 2장" }] }],
    notCompared: ["상품 판매 순위가 답에 없어 잘 팔리는 상품과는 견주지 못했습니다."],
    basis: [{ agent: "운영 도우미", what: "재고 조회", period: null, scope: "모든 창고", readAt: "2026-12-25T10:00:00", whole: true }, { agent: "가격 결재 도우미", what: "가격 변경 요청 목록", period: null, scope: "담당 브랜드", readAt: "2026-12-25T10:00:02", whole: false }],
    order: ["PRICE_REVIEW", "OPERATIONS_ASSISTANT"],
  },
};
const ROOM = [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["오늘 아침 회의를 준비해 주세요.", "지난주 매출을 정리해 주세요."] }];

test("회의실: 도우미마다 성공·실패·권한 없음을 구분하고, 확인하지 못한 부분과 갈린 판단을 보고서에 남긴다", async ({ page }) => {
  await adminSession(page, ["INV_STOCK:READ", "PRD_PRICE_CHANGE:READ"], ROOM);
  const log = await fakeAi(page, "admin", [{ status: "RUNNING", children: [part("OPERATIONS_ASSISTANT", "운영 도우미", "RUNNING"), part("SALES_ANALYST", "매출 분석", "NOT_PERMITTED")] }, { ...ok(REPORT, MEETING), status: "PARTIALLY_SUCCEEDED" }]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await shot(page, "회의실_시작");
  await page.getByRole("button", { name: "아침 회의" }).click();
  expect(log.starts).toHaveLength(0);   // 고르기만 하고 시작은 사람이 누른다
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByText("1개 중 0개 완료 · 참여하지 않음 1개")).toBeVisible();
  await shot(page, "회의실_조회중");
  await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
  await expect(page.getByText("3개 중 2개 완료 · 조회 실패 1개 · 참여하지 않음 1개")).toBeVisible();
  await expect(page.getByRole("listitem", { name: "시스템 검증 에이전트" })).toContainText(/조회 실패.*데이터 조회 실패해당 항목은 정상으로 판정되지 않았습니다/s);
  await expect(page.getByText("승인해도 되니"), "총괄이 쓴 질문은 보이지 않는다").toHaveCount(0);
  await expect(page.getByRole("listitem", { name: "매출 분석 에이전트" })).toContainText("권한 없음");
  await expect(page.getByRole("note").filter({ hasText: "확인하지 못한 부분" })).toContainText("매출 분석 에이전트 (권한 없음)");
  await page.getByText("상세 보고서").click();
  await expect(page.getByRole("heading", { name: "MW26FWKN103 · 할인 요청이 있는데 재고가 적음" })).toBeVisible();
  await expect(page.getByRole("link", { name: "재고 상세" }).first()).toHaveAttribute("href", "/stocks?styleNo=MW26FWKN103");
  await expect(page.getByRole("link", { name: "할인 시뮬레이션" })).toHaveCount(0);   // 상품 통계 권한이 없음
  // 가격 결재 부분의 표지 (AI-표지 B)와 테스트 모델 표시
  const price = page.getByRole("listitem", { name: "가격 심사 에이전트" });
  await price.getByRole("button", { name: /분석 내용 및 근거$/ }).click();
  await expect(price.getByRole("article", { name: "AI 답" })).toContainText("시스템 검증 결과 및 AI 분석 참고 정보 · 테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답");
  // 에이전트가 쓴 글은 접혀 있고, 펼치면 AI가 썼다고 적혀 있다 (STB-154)
  await expect(page.getByText("기한이 지난 주문 상품이 3건입니다.").first()).toBeHidden();
  await page.getByText("에이전트별 답변 2개 · AI 작성").click();
  await expect(page.getByText("재고·운영 에이전트 · AI 작성", { exact: true })).toBeVisible();
  await expect(page.getByText("가격 심사 에이전트 · 시스템 검증 결과 및 AI 분석 참고 정보")).toBeVisible();
  // 총괄이 고른 차례, 부분마다의 근거와 읽은 시각 (AI-142 B)
  const told = page.getByRole("heading", { name: "부분별 정리" }).locator("..").getByRole("listitem");
  await expect(told).toHaveCount(2);
  await expect(told.first()).toContainText("결재 대기 요청이 1건입니다.");
  await expect(told.first()).toContainText(/근거: 가격 변경 요청 목록 · 담당 브랜드 · .+ 기준 · 일부만 읽음/);
  await expect(told.last()).toContainText(/근거: 재고 조회 · 모든 창고 · .+ 기준/);
  await page.getByText("기준 (근거 2개)").click();
  await expect(page.getByText("담당 범위가 달라 숫자를 직접 비교할 수 없습니다.")).toBeVisible();
  await noOverflow(page);
  await shot(page, "회의실_보고서");
});

test("회의실: 도우미 목록에 없으면 메뉴도 쪽도 열리지 않고, 갈린 판단을 읽지 못하면 없다고 하지 않는다", async ({ page }) => {
  await adminSession(page, []);
  await page.goto(`${ADMIN}/ai/meeting`);
  await expect(page.getByRole("button", { name: "회의 시작" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "운영 회의실" })).toHaveCount(0);
  await adminSession(page, [], ROOM);
  await fakeAi(page, "admin", [ok({ ...REPORT, meeting: { conflicts: [{ styleNo: "X" }], notCompared: [], basis: [] } }, MEETING)]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByText("교차 분석 결과를 읽지 못했습니다.")).toBeVisible();
  await expect(page.getByText("확인된 상품이 없습니다")).toHaveCount(0);
});

// 결론의 값은 그 실행이 조회한 것이다: 재고, 순위, 할인율, 기간이 바뀐 자료면 문장도 바뀐다 (재고문구-1 A)
const cross = (no: string, rt: string, rank: number | null, stock: string | null, period: string) => {
  const d = { agent: "가격 결재 도우미", fact: `가격 변경 요청 PCR-20261225-001, 최대 할인율 ${rt}%, 결재 대기` };
  const r = rank && { agent: "매출 분석", fact: `판매 순위 ${rank}위, 7장` }, q = stock && { agent: "운영 도우미", fact: `재고 ${stock}` };
  return { ...REPORT, meeting: { ...REPORT.meeting, notCompared: [], order: [],
    conflicts: [q && { styleNo: no, pair: "할인 요청이 있는데 재고가 적음", sides: [d, q] }, r && { styleNo: no, pair: "할인 요청이 있는데 이미 잘 팔림", sides: [d, r] }].filter(Boolean),
    basis: [{ agent: "매출 분석", what: "상품 통계", period, scope: null, readAt: "2026-12-25T10:00:00", whole: true },
      ...["가격 결재 도우미", "운영 도우미", "매일 검증 해설"].map((agent) => ({ agent, what: "자료", period: null, scope: null, readAt: "2026-12-25T10:00:00", whole: true }))] } };
};
const FOUR = [["PRICE_REVIEW", "가격 결재 도우미"], ["SALES_ANALYST", "매출 분석"], ["OPERATIONS_ASSISTANT", "운영 도우미"], ["DAILY_CHECK_EXPLAINER", "매일 검증 해설"]];
for (const [name, args, want] of [
  ["재고 3장", ["MW26FWSB103", "60", 1, "Black / M 3장", "2026-12-18 ~ 2026-12-24"], "최근 7일간 판매 금액 1위인 상품에 60% 할인 요청이 접수되었습니다. Black M의 주문 가능 재고는 3개입니다."],
  ["재고와 순위, 할인율, 기간이 다른 자료", ["MW26FWSB103", "35.5", 4, "Black / M 5장", "2026-12-11 ~ 2026-12-24"], "12월 11일~24일 판매 금액 4위인 상품에 35.5% 할인 요청이 접수되었습니다. Black M의 주문 가능 재고는 5개입니다."],
  ["지난 기간", ["MW26FWSB103", "60", 2, "Black / M 1장", "2026-11-01 ~ 2026-11-07"], "11월 1일~7일 판매 금액 2위인 상품에 60% 할인 요청이 접수되었습니다. Black M의 주문 가능 재고는 1개입니다."],
  ["달을 넘는 지난 7일", ["MW26FWSB103", "60", 2, "Black / M 1장", "2026-11-28 ~ 2026-12-04"], "11월 28일~12월 4일 판매 금액 2위인 상품에 60% 할인 요청이 접수되었습니다. Black M의 주문 가능 재고는 1개입니다."],
  ["기간을 읽지 못함", ["MW26FWSB103", "60", 1, "Black / M 3장", "-"], "이 상품에 60% 할인 요청이 접수되었습니다. Black M의 주문 가능 재고는 3개입니다."],
  ["순위 없음", ["MW26FWSB103", "60", null, "Black / M 2장", "2026-12-18 ~ 2026-12-24"], "이 상품에 60% 할인 요청이 접수되었습니다. Black M의 주문 가능 재고는 2개입니다."],
  ["재고 없음", ["MW26FWSB103", "60", 1, null, "2026-12-18 ~ 2026-12-24"], "최근 7일간 판매 금액 1위인 상품에 60% 할인 요청이 접수되었습니다."],
] as [string, Parameters<typeof cross>, string][])
  test(`회의실의 결론은 조회한 값으로 쓴다: ${name}`, async ({ page }) => {
    await adminSession(page, ["INV_STOCK:READ"], ROOM);
    const all = FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", done("", "조회했습니다.")));
    await fakeAi(page, "admin", [{ status: "RUNNING", children: FOUR.map(([cd, nm]) => part(cd, nm, "RUNNING")) }, { status: "RUNNING", children: all.map((c, i) => (i < 2 ? c : part(c.agentCd, c.name, "RUNNING"))) }, { ...ok(cross(...args), { children: all }), status: "SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    await expect(page.getByText("4개 중 2개 완료")).toBeVisible();
    if (name === "재고 3장") await shot(page, "회의실_둘끝남");
    const card = page.getByRole("region", { name: args[0], exact: true });
    await expect(card.getByRole("status")).toHaveText(want);
    await expect(card).toContainText("테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답");
    const kpi = page.getByRole("region", { name: "핵심 지표" });
    if (name === "재고 3장") await expect(kpi).toContainText("7개 판매 · 조회 기간 12월 18일~24일");
    if (name === "지난 기간") await expect(kpi).toContainText("11월 1일~7일 판매 금액 순위");
    if (name === "기간을 읽지 못함") await expect(kpi).not.toContainText("1위");
    await expect(card).toContainText("최종 승인 권한은 관리자에게 있습니다.");
    await expect(page.getByRole("button", { name: "AI 관제에서 실행 내역 보기" }), "관제 권한이 없으면 나오지 않는다").toHaveCount(0);
    if (name === "재고 3장") { await page.waitForTimeout(1200); await shot(page, "회의실_종합"); }
    await noOverflow(page);
  });

for (const [name, tables, want, not] of [
  ["위반", [{ title: "", columns: ["작업", "상태", "위반이 나온 검사(개)", "확인하지 못한 검사(개)"], rows: [["재고 대사", "성공", "2", "0"], ["주문 매일 검증", "실패", "-", "-"]] }], "위반이 나온 검사 2개 · 실행 실패 1건", "정상"],
  ["미검증", [{ title: "", columns: ["작업", "확인하지 못한 검사(개)"], rows: [["재고 대사", "3"]] }], "확인하지 못한 검사 3개", "정상"],
  ["규칙의 표", [{ title: "", columns: ["규칙", "건수(건)"], rows: [["LEDGER", "7"], ["FLAG", "1"]] }], "위반이 나온 검사 2개", "정상"],
  ["모두 0", [{ title: "", columns: ["작업", "상태", "위반이 나온 검사(개)"], rows: [["재고 대사", "성공", "0"]] }], "조회 완료, 결과는 상세에서", "정상"],
  ["표 없음", [], "조회 완료, 결과는 상세에서", "정상"],
] as [string, object[], string, string][])
  test(`시스템 검증 카드는 서버의 값만 쓴다. 에이전트가 정상이라고 써도 정상이라고 하지 않는다: ${name}`, async ({ page }) => {
    await adminSession(page, [], ROOM);
    const all = FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", { ...done("", "모두 정상입니다."), tables: cd === "DAILY_CHECK_EXPLAINER" ? tables : [] }));
    await fakeAi(page, "admin", [{ ...ok(cross("MW26FWSB103", "60", 1, "Black / M 3장", "2026-12-18 ~ 2026-12-24"), { children: all }), status: "SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const card = page.getByRole("listitem", { name: "시스템 검증 에이전트" });
    for (const x of want.split(" · ")) await expect(card).toContainText(x);
    expect(await card.innerText()).not.toContain(not);
  });

// HX-32: 도구를 부르지 않았거나 조회가 모두 실패한 에이전트도 상태는 성공으로 온다. 근거가 없으면 확인된 결과처럼 보이지 않는다
for (const [name, missingParts] of [["서버가 빠진 부분에 적음", ["매출 분석 (조회한 자료 없음)"]], ["서버가 적지 않음", []]] as [string, string[]][])
  test(`회의실: 자료를 읽지 않은 에이전트는 확인하지 못함으로 보인다: ${name}`, async ({ page }) => {
    await adminSession(page, [], ROOM);
    const all = FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", cd === "SALES_ANALYST" ? { ...done("", "순조롭게 잘 팔립니다. 37장입니다."), sources: [], tables: [{ title: "순위", columns: ["품번", "순위", "판매 수량"], rows: [["MW26FWSB103", "1", "37"]] }] } : done("", "조회했습니다.")));
    const r = cross("MW26FWSB103", "60", null, "Black / M 3장", "-"), meeting = { ...r.meeting, basis: r.meeting.basis.filter((b) => b.agent !== "매출 분석") };
    await fakeAi(page, "admin", [{ status: "RUNNING", children: all.map((c, i) => (i < 2 ? c : part(c.agentCd, c.name, "RUNNING"))) }, { ...ok({ ...r, text: "답을 모았습니다.", meeting }, { children: all, missingParts }), status: "PARTIALLY_SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const card = page.getByRole("listitem", { name: "매출 분석 에이전트" });
    await expect(page.getByText("4개 중 1개 완료 · 조회 확인 중 1개"), "도는 중에는 아직 모른다").toBeVisible();
    await expect(card).toContainText("조회 확인 중");
    await expect(card).not.toContainText(/완료|DB 조회값|37/);
    await shot(page, `회의실_읽지않음_도는중_${missingParts.length}`);
    await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
    await expect(page.getByText("4개 중 3개 완료 · 확인하지 못함 1개")).toBeVisible();
    await expect(card).toContainText("확인하지 못함 · 8.2초");
    await expect(card).toContainText("자료를 조회하지 않았거나 조회에 실패해 답을 보이지 않습니다. 해당 항목은 정상으로 판정되지 않았습니다.");
    await expect(card).not.toContainText(/완료|DB 조회값|분석 내용 및 근거|37/);
    await expect(page.getByText(/순조롭게|37장/)).toHaveCount(0);
    await expect(page.locator("[aria-labelledby=agents-h]")).toContainText("확인하지 못함 · 8.2초");
    await expect(page.getByRole("note").filter({ hasText: "확인하지 못한 부분" })).toContainText("매출 분석 에이전트 (조회한 자료 없음)");
    await expect(page.getByText("에이전트별 답변 3개")).toBeAttached();
    await expect(page.getByRole("listitem", { name: "가격 심사 에이전트" }), "읽은 에이전트는 그대로").toContainText(/분석 완료 · 8.2초.*DB 조회값/s);
    await noOverflow(page);
    await page.waitForTimeout(1200);
    await shot(page, `회의실_읽지않음_${missingParts.length}`);
  });

test("회의실: 0건을 조회한 에이전트는 실패가 아니고, 보고서 없이 끝나 알 수 없으면 실패라고 하지 않는다", async ({ page }) => {
  await adminSession(page, [], ROOM);
  // 0건이면 답에 쓴 줄이 없어 조회 시각이 없다. 근거(basis)는 있다
  const all = FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", cd === "SALES_ANALYST" ? { ...done("", "그 기간의 판매가 없습니다."), sources: [] } : done("", "조회했습니다.")));
  const go = async () => { await page.goto(`${ADMIN}/ai/meeting`); await page.getByRole("button", { name: "아침 회의" }).click(); await page.getByRole("button", { name: "회의 시작" }).click(); };
  const card = page.getByRole("listitem", { name: "매출 분석 에이전트" });
  await fakeAi(page, "admin", [{ ...ok(cross("MW26FWSB103", "60", null, "Black / M 3장", "2026-12-18 ~ 2026-12-24"), { children: all }), status: "SUCCEEDED" }]);
  await go();
  await expect(card).toContainText(/분석 완료.*DB 조회값/s);
  await expect(page.getByText(/확인하지 못함|알 수 없음/)).toHaveCount(0);
  await expect(page.getByText("에이전트별 답변 4개")).toBeAttached();
  await page.evaluate(() => sessionStorage.clear());
  await fakeAi(page, "admin", [{ status: "FAILED", failure: { code: "TIMEOUT", message: "시간이 초과되었습니다." }, children: all }]);
  await go();
  await expect(card).toContainText("조회 여부 알 수 없음");
  await expect(card).toContainText("조회에 실패했다는 뜻은 아닙니다.");
  await expect(card).not.toContainText(/확인하지 못함|완료/);
  await expect(page.getByText("4개 중 3개 완료 · 조회 여부 알 수 없음 1개")).toBeVisible();
});

// 회의실-2 A: 상품명과 사진은 품번이 정확히 같은 상품의 것만, 세는 말은 대분류로. 확인하지 못하면 품번으로
const PIXEL = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");
for (const [name, path, items, media, title, unit, img] of [
  ["가방", "BAG/BAG", ["MW26FWSB103"], "THUMBNAIL", "Loafer Bag MW26FWSB103", "개", 1],
  ["옷", "TOP/KNIT", ["MW26FWSB103"], "THUMBNAIL", "Loafer Bag MW26FWSB103", "장", 1],
  ["신발", "SHOES/BOOTS", ["MW26FWSB103"], "THUMBNAIL", "Loafer Bag MW26FWSB103", "켤레", 1],
  ["비슷한 품번만 있음", "TOP/KNIT", ["MW26FWSB1034"], "THUMBNAIL", "MW26FWSB103", "개", 0],
  ["다른 컬러의 사진만 있음", "BAG/BAG", ["MW26FWSB103"], "OTHER", "Loafer Bag MW26FWSB103", "개", 0],
] as [string, string, string[], string, string, string, number][])
  test(`회의실의 종합 카드: 상품명, 사진, 세는 말: ${name}`, async ({ page }) => {
    await adminSession(page, ["PRD_STYLE:READ"], ROOM);
    await page.route("**/api/admin/styles?*", (r) => json(r, { page: 1, size: 20, totalCnt: 1, items: items.map((STYLE_NO) => ({ STYLE_ID: 103, STYLE_NO, STYLE_NM: "Loafer Bag", CATEGORY_ID: 5 })) }));
    await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], colors: [], mds: [], columns: {}, codes: {}, categories: [{ CATEGORY_ID: 5, CATEGORY_PATH_KEY_VAL: path }] }));
    await page.route("**/api/admin/styles/103", (r) => json(r, { style: { STYLE_ID: 103, STYLE_NO: "MW26FWSB103" }, content: {}, saleDetail: {}, colors: [{ STYLE_COLOR_ID: 1, COLOR_DISPLAY_NM: "Black" }, { STYLE_COLOR_ID: 2, COLOR_DISPLAY_NM: "Red" }],
      media: [{ MEDIA_TYPE_CD: "THUMBNAIL", FILE_REVIEW_STATUS_CD: "PASSED", MEDIA_URL: "red.png", STYLE_COLOR_ID: 2 }, ...(media === "OTHER" ? [] : [{ MEDIA_TYPE_CD: "THUMBNAIL", FILE_REVIEW_STATUS_CD: "PASSED", MEDIA_URL: "black.png", STYLE_COLOR_ID: 1 }])] }));
    await page.route("**/media/*", (r) => r.fulfill({ contentType: "image/png", body: PIXEL }));
    const all = FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", done("", "조회했습니다.")));
    await fakeAi(page, "admin", [{ ...ok(cross("MW26FWSB103", "60", 1, "Black / FREE 3장", "2026-12-18 ~ 2026-12-24"), { children: all }), status: "SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const card = page.getByRole("region", { name: title, exact: true });
    await expect(card.getByRole("status")).toContainText(`Black의 주문 가능 재고는 3${unit}입니다.`);
    await expect(page.getByRole("region", { name: "핵심 지표" })).toContainText(`7${unit} 판매`);
    await expect(card.locator("img")).toHaveCount(img);
    if (img) await expect(card.locator("img")).toHaveAttribute("src", "/media/black.png");
    await noOverflow(page);
    await page.waitForTimeout(1200);
    await shot(page, `회의실_상품이름_${name}`);
  });

// 서버가 조회 상태를 주면 다섯 상태를 다른 말로 보인다 (HX-32, STB-158). 카드, 막대, 보고서, 다시 연 화면이 같다
const READING: [string, object, string, RegExp | null][] = [
  ["모르는 상태", { state: "SOMETHING_NEW", writing: "DONE", reasons: [] }, "조회 여부 알 수 없음", null],
  ["조회 미실행", { state: "NOT_READ", writing: "DONE", reasons: [] }, "조회하지 않음", null],
  ["조회 실패", { state: "FAILED", writing: "DONE", reasons: ["상품 통계 (조회 실패)"] }, "조회 실패", null],
  ["성공 0건", { state: "EMPTY", writing: "DONE", reasons: [] }, "조회 완료 · 0건", /그 기간의 판매/],
  ["일부 성공", { state: "PARTIAL", writing: "DONE", reasons: ["재고 (볼 권한 없음)"] }, "일부만 조회함", /그 기간의 판매/],
  ["정상 완료", { state: "COMPLETE", writing: "DONE", reasons: [] }, "분석 완료", /그 기간의 판매/],
  ["글을 만들지 못함", { state: "COMPLETE", writing: "FAILED", reasons: [] }, "조회 완료 · 분석 글을 만들지 못함", null],
];
for (const [name, reading, want, told] of READING)
  test(`회의실: 조회 상태를 서버가 준 대로 보인다: ${name}`, async ({ page }) => {
    await adminSession(page, [], ROOM);
    const bad = name === "조회 미실행" || name === "조회 실패", good = name === "성공 0건" || name === "정상 완료";
    const all = FOUR.map(([cd, nm]) => ({ ...part(cd, nm, cd === "SALES_ANALYST" && !good ? (bad ? "FAILED" : "PARTIALLY_SUCCEEDED") : "SUCCEEDED", done("", cd === "SALES_ANALYST" ? "그 기간의 판매를 정리했습니다." : "조회했습니다.")), reading: cd === "SALES_ANALYST" ? reading : { state: "COMPLETE", writing: "DONE", reasons: [] } }));
    // 상태는 새 칸으로 가른다: 근거(basis)는 일부러 모두 남겨 둔다
    await fakeAi(page, "admin", [{ ...ok(cross("MW26FWSB103", "60", null, "Black / M 3장", "2026-12-18 ~ 2026-12-24"), { children: all, missingParts: [] }), status: good ? "SUCCEEDED" : "PARTIALLY_SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const card = page.getByRole("listitem", { name: "매출 분석 에이전트" }), note = page.getByRole("note").filter({ hasText: "확인하지 못한 부분" });
    const check = async () => {
      await expect(card).toContainText(`${want} · 8.2초`);
      await expect(page.locator("[aria-labelledby=agents-h]")).toContainText(`${want} · 8.2초`);
      await expect(page.getByText(good ? "4개 중 4개 완료" : `4개 중 3개 완료 · ${want} 1개`)).toBeVisible();
      await expect(page.getByText(`에이전트별 답변 ${told ? 4 : 3}개`)).toBeAttached();
      if (good) await expect(note).toHaveCount(0); else await expect(note).toContainText(`매출 분석 에이전트 (${want}`);
      if (!told) await expect(page.getByText("그 기간의 판매를 정리했습니다.")).toHaveCount(0);
    };
    await check();
    if (name === "성공 0건") { await expect(card).toContainText("조회에 실패한 것이 아닙니다."); await expect(card).not.toContainText("정상으로 판정되지"); }
    if (name === "조회 실패") await expect(card).toContainText("읽지 못한 자료: 상품 통계 (조회 실패).");
    if (name === "일부 성공") await expect(note).toContainText("매출 분석 에이전트 (일부만 조회함, 재고 (볼 권한 없음))");
    if (bad) await expect(card).not.toContainText(/DB 조회값|완료/);
    await noOverflow(page);
    await page.waitForTimeout(1200);
    await shot(page, `회의실_상태_${name}`);
    await page.reload();   // 다시 열어도 같은 상태
    await check();
  });

test("회의실: 질문과 다른 기간, 매일 검증의 수는 서버가 준 것으로 쓰고 끝나지 않았으면 결론을 내리지 않는다", async ({ page }) => {
  await adminSession(page, [], ROOM);
  const all = FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", done("", "모두 정상입니다."))), r = cross("MW26FWSB103", "60", 1, "Black / M 3장", "2026-12-11 ~ 2026-12-24");
  r.meeting.conflicts.forEach((c) => c && c.sides.forEach((s) => { if (s && s.fact.startsWith("판매 순위")) s.fact += " (2026-12-11 ~ 2026-12-24)"; }));
  const meeting = { ...r.meeting, asked: { label: "최근 7일", from: "2026-12-19", to: "2026-12-25", matched: false }, systemCheck: { finished: false, jobCnt: 11, doneCnt: 9, violatedCnt: 0, unverifiedCnt: 2, readAt: "2026-12-25T10:00:00" } };
  await fakeAi(page, "admin", [{ ...ok({ ...r, meeting }, { children: all }), status: "SUCCEEDED" }]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("note").filter({ hasText: "조회 기간이 질문과 다릅니다" })).toContainText("최근 7일 (2026-12-19 ~ 2026-12-25)");
  // 결론보다 먼저 보이고 먼저 읽는다
  expect(await page.locator("[data-say]").first().innerText()).toContain("조회 기간이 질문과 다릅니다");
  await expect(page.getByRole("region", { name: "핵심 지표" }), "사실에 기간이 붙어도 순위를 읽는다").toContainText("12월 11일~24일 판매 금액 순위");
  const card = page.getByRole("listitem", { name: "시스템 검증 에이전트" });
  for (const x of ["대상 검사 작업 11개 중 9개만 끝남", "위반이 나온 검사 0개", "확인하지 못한 검사 2개"]) await expect(card).toContainText(x);
  await expect(page.getByText("매일 검증 대상 검사 작업 11개 중 9개만 끝남")).toBeAttached();
  await noOverflow(page);
});

test("회의실: 관제 권한이 있으면 쪽을 옮기지 않고 같은 실행의 내역이 펼쳐진다", async ({ page }) => {
  await adminSession(page, ["INV_STOCK:READ", "SYS_AI:READ"], ROOM, 200, true);
  const used = { modelCallCnt: 1, toolCallCnt: 1, inputTokens: 900, outputTokens: 80, costUsd: 0.002 };
  const node = (runNo: string, agentCd: string, childSn: number, from: number, to: number) => {
    const at = (s: number) => `2026-12-25T10:00:${String(s).padStart(2, "0")}`;
    const call = (sn: number, kind: string, a: number, b: number) => ({ kind, sn, turn: sn, attempt: 1, toolCd: "stock_search", askedBySn: 1, menuCd: null, rejectionCd: null, resultCnt: 3, truncated: false, stopCd: "END_TURN", vendorResult: null, waitMs: 0, inputTokens: 900, outputTokens: 80, usageVerified: true, costUsd: 0.002, status: "SUCCEEDED", failureCd: null, startedAt: at(a), endedAt: at(b), durationMs: (b - a) * 1000 });
    return { runNo, parentRunNo: childSn ? "R1" : null, childSn, agentCd, agentVer: "1", modelNm: "fake", fake: true, budgetCd: "SERVICE", status: "SUCCEEDED", failureCd: null, stepCd: null, acceptedAt: at(0), startedAt: at(from), endedAt: at(to), cancelRequestedAt: null, expiresAt: null, expectedUsd: 0.01, actualUsd: 0.002, queueMs: 0, durationMs: (to - from) * 1000, times: { permitWaitMs: 0, modelMs: 2000, toolMs: 100, openCallCnt: 0 }, usage: used, calls: childSn ? [call(1, "MODEL", from, to)] : [call(1, "MODEL", 0, 2), call(2, "MODEL", 11, 13)] };
  };
  const [run, ...children] = [node("R1", "OPERATIONS_MEETING", 0, 0, 13), ...FOUR.map(([cd], i) => node(`R1-${i}`, cd, i + 1, 2, 7 + i))];
  // 처음에는 도는 중인 기록을 주고 연결을 끊는다. 다시 물어 끝난 기록을 받아야 한다 (13번이 찾음)
  let asked = 0;
  await page.route("**/api/admin/ops/ai/runs/*", (r) => ++asked === 1 ? json(r, { value: { run: { ...run, endedAt: null, durationMs: null, status: "RUNNING" }, children, total: used }, readAt: "2026-12-25T10:00:12", stale: false }) : asked <= 5 ? r.abort() : json(r, { value: { run, children, total: { ...used, modelCallCnt: 6 } }, readAt: "2026-12-25T10:00:20", stale: false }));
  await fakeAi(page, "admin", [{ ...ok(cross("MW26FWSB103", "60", 1, "Black / M 3장", "2026-12-18 ~ 2026-12-24"), { children: FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", done("", "조회했습니다."))) }), status: "SUCCEEDED" }]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await page.getByRole("button", { name: "AI 관제에서 실행 내역 보기" }).click();
  const ops = page.getByRole("region", { name: /AI 관제 · 이 실행의 내역/ });
  await expect(ops).toContainText("실행 R1 · 테스트 모델 · 외부 AI를 호출하지 않음 · 토큰과 비용은 시험용 값");
  await expect(ops).toContainText("총괄 에이전트 · 13.0초", { timeout: 30_000 });
  await expect(ops).toContainText("모델 호출");
  for (const [, nm] of FOUR) await expect(ops).not.toContainText(`자식 1 · ${nm}`);
  await expect(ops).toContainText("가격 심사 에이전트 ·");
  await expect(ops).toContainText("AI 모델 1번째 호출");
  await expect(ops.getByRole("link", { name: "관제센터에서 열기" })).toHaveAttribute("href", "/ops-center/ai/R1");
  await expect(page).toHaveURL(/\/ai\/meeting$/);
  await expect(page.getByRole("region", { name: "MW26FWSB103" })).toBeVisible();
  // 관제-1 A: 함께 돈 구간과 눈금, 막대의 길이는 실제 시간의 비율 그대로 (짧은 조회도 길게 그리지 않는다)
  await expect(ops).toContainText("동시에 조사한 구간 · 최대 4개");
  await expect(ops.getByText("10초", { exact: true })).toHaveCount(1);
  const bars = await ops.locator("[data-ms]").evaluateAll((l) => l.map((e) => [Number((e as HTMLElement).dataset.ms), e.getBoundingClientRect().width / e.parentElement!.getBoundingClientRect().width]));
  for (const [ms, w] of bars) expect(Math.abs(w - ms / 13_000), `${ms}ms`).toBeLessThan(0.012);
  await shot(page, "회의실_관제펼침");
  await noOverflow(page);
});

// HACDS-1 A: 한 회의에 1차와 2차가 이어진다. 2차가 도는 동안에도 1차가 남고, 품번을 함께 보내며, 대안의 값은 서버의 계산이다
const AGAIN = "재고가 이렇게 적은데, 지금 할인을 승인할 필요가 있을까요?";
const SB = "MW26FWSB103", PCR = "/api/admin/price-change-requests/PCR-20261225-001";
const sim = (rates: number[], over: object = {}) => ({ styleNo: SB, styleNm: "Loafer Bag", from: "2026-11-28", to: "2026-12-25", days: 28, readAt: "2026-12-26T10:00:00", costRt: null,
  actual: { soldQty: 9, productSalesAmt: 1, netSalesAmt: null, listPriceAmt: 1_350_000, discountLimitRt: 50, orderableQty: 45, missingDays: null }, base: { amt: 1, priceChangeAmt: 0, droppedQty: 0, afterCostAmt: null }, sizes: [], notes: [],
  daily: [0, 2, 1, 0, 1, 3, 1, 0, 2, 2, 1, 4, 3, 1, 2, 0, 1, 2, 3, 2, 4, 3, 5, 2, 3, 4, 6, 1].map((n, i) => ({ date: new Date(Date.UTC(2026, 10, 27 + i)).toISOString().slice(0, 10), soldQty: n, salesAmt: n * 1_350_000 })),
  scenarios: rates.map((r) => ({ discountRt: r, qtyChangeRt: 0, prices: [{ color: "Black", currentAmt: 1_350_000, newAmt: 13_500 * (100 - r), fromListPriceRt: r, overLimit: r > 50, registrable: true }], soldOut: [], firstSoldOut: null,
    sellOut: [{ skuNo: "a", color: "Black", size: "FREE", qty: 3, amt: 3 * 13_500 * (100 - r) }, { skuNo: "b", color: "Red", size: "FREE", qty: 42, amt: 42 * 13_500 * (100 - r) }] })), ...over });
async function product(page: Page, path = "BAG/SHOULDER") {
  await page.route("**/api/admin/styles?*", (r) => json(r, { page: 1, size: 20, totalCnt: 1, items: [{ STYLE_ID: 103, STYLE_NO: SB, STYLE_NM: "Messenger Loafer Bag", CATEGORY_ID: 5 }] }));
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], colors: [], mds: [], columns: {}, codes: {}, categories: [{ CATEGORY_ID: 5, CATEGORY_PATH_KEY_VAL: path }] }));
  await page.route("**/api/admin/styles/103", (r) => json(r, { style: { STYLE_ID: 103, STYLE_NO: SB }, content: {}, saleDetail: {}, colors: [{ STYLE_COLOR_ID: 1, COLOR_DISPLAY_NM: "Black" }], media: [{ MEDIA_TYPE_CD: "THUMBNAIL", FILE_REVIEW_STATUS_CD: "PASSED", MEDIA_URL: "black.png", STYLE_COLOR_ID: 1 }] }));
  await page.route("**/media/*", (r) => r.fulfill({ contentType: "image/svg+xml", body: '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96"><rect width="96" height="96" fill="#ddd"/><text x="12" y="52" font-size="14">TEST</text></svg>' }));
}
const RANKS = [{ from: "2026-12-18", to: "2026-12-24", readAt: "2026-12-25T10:00:00", rows: [["Messenger Loafer Bag", SB, 32_400_000], ["Loafer Bag", "MW26FWSB101", 27_550_000], ["Padded Trench Coat", "MW26FWCT104", 21_800_000], ["Loafer Cabas Bag", "MW26FWSB105", 17_490_000], ["Small Twister Bag", "MW26FWSB106", 14_900_000]].map(([name, styleNo, salesAmt], i) => ({ rank: i + 1, styleNo, name, soldQty: 7, salesAmt })) }];
/** 요청 상세가 주는 상품 하나의 가격 행과 결재 근거. revoked: 그 행만 철회됨 */
const asked60 = (rate: number | null = 60, revoked = false) => ({ endChanges: [], rows: [{ priceHistId: 1, styleId: 103, styleNo: SB, priceRowTypeCd: "SALE_PRICE", revokedAt: revoked ? "2026-12-26T10:06:00" : null }], approvalBasis: rate === null ? [] : [{ "스타일 ID": 103, "최대 할인율": rate, "적용 한도": 50, "한도 초과": rate > 50 ? "Y" : "N" }] });
async function hacds(page: Page, second: { status: string }[] = [], more: string[] = []) {
  await adminSession(page, ["SYS_STAT_PRODUCT:READ", "PRD_PRICE_CHANGE:READ", "PRD_STYLE:READ", ...more], ROOM);
  await product(page);
  let status = "PENDING";
  await page.route(`**${PCR}`, (r) => json(r, { requestNo: "PCR-20261225-001", title: "연말", approvalStatusCd: status, revokedAt: null, approvalDecidedAt: status === "PENDING" ? null : "2026-12-26T10:05:00", requestedByAdminUserId: 9, ...asked60() }));
  await page.route(`**/api/admin/stats/products/${SB}/simulation?*`, (r) => json(r, sim(new URL(r.request().url()).searchParams.get("scenarios")!.split(",").map((x) => Number(x.split(":")[0])))));
  const kids = (l: number[], st: string) => l.map((i) => part(FOUR[i][0], FOUR[i][1], st, st === "SUCCEEDED" ? done("", "조회했습니다.") : undefined));
  const say = (l: string) => `${l}의 답을 모았습니다. 판단이 갈린 상품이 1개 있습니다.\n최종 판단과 승인은 사람이 합니다.`;
  const one = { ...ok({ ...cross(SB, "60", 1, "Black / FREE 3장", "2026-12-18 ~ 2026-12-24"), text: say("가격 결재 도우미, 매출 분석, 운영 도우미, 매일 검증 해설") }, { missingParts: [], children: kids([0, 1, 2, 3], "SUCCEEDED") }), status: "SUCCEEDED" };
  Object.assign((one as unknown as { answer: { meeting: object } }).answer.meeting, { rankings: RANKS, systemCheck: { finished: true, jobCnt: 11, doneCnt: 11, violatedCnt: 0, unverifiedCnt: 0, readAt: "2026-12-25T10:00:00" } });
  const r2 = cross(SB, "60", null, "Black / FREE 2장", "-"), two = { ...ok({ ...r2, text: say("가격 결재 도우미, 운영 도우미"), meeting: { ...r2.meeting, basis: r2.meeting.basis.filter((b) => ["가격 결재 도우미", "운영 도우미"].includes(b.agent)).map((b) => ({ ...b, readAt: "2026-12-25T10:07:30" })) } }, { missingParts: [], children: kids([0, 2], "SUCCEEDED") }), status: "SUCCEEDED", question: AGAIN };
  const steps = [{ status: "RUNNING", children: kids([0, 1, 2, 3], "RUNNING") }, one] as Parameters<typeof fakeAi>[2];
  const log = await fakeAi(page, "admin", steps, async (n) => { if (n === 2) steps.splice(0, steps.length, ...(second.length ? second : [{ status: "RUNNING", children: [] }, { status: "RUNNING", children: kids([0, 2], "RUNNING") }, { status: "RUNNING", children: kids([0, 2], "RUNNING") }, two])); return false; });
  await page.route("**/api/admin/ai/runs/R1", (r) => (log.starts.length < 2 ? r.fallback() : json(r, { runNo: "R1", conversationNo: "C1", question: `${SB} 60% 할인 요청을 확인해 주세요.`, ...one })));
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("textbox").fill(`${SB} 60% 할인 요청을 확인해 주세요.`);
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("form", { name: "이어 묻기" })).toBeVisible();
  return { log, decide: (s: string) => { status = s; } };
}

test("HACDS: 사람이 이어 묻고, 필요한 에이전트만 다시 조사하고, 대안을 견준 뒤 사람이 결정한다", async ({ page }) => {
  const { log, decide } = await hacds(page);
  const follow = page.getByRole("form", { name: "이어 묻기" }), r1 = page.getByRole("listitem", { name: "1차", exact: true }), r2 = page.getByRole("listitem", { name: "2차", exact: true });
  await expect(page.getByText("AI 에이전트 4개가 조사했습니다")).toBeVisible();
  await expect(page.getByRole("region", { name: /^대안 비교/ }).getByRole("listitem"), "대안은 사람이 단추를 누를 때").toHaveCount(0);
  await expect(follow).toContainText(`이 회의의 상품: Messenger Loafer Bag ${SB}`);
  await page.waitForTimeout(1200);
  await shot(page, "HACDS_1차끝");
  await follow.getByRole("textbox").fill(AGAIN);
  await follow.getByRole("button", { name: "보내기" }).click();
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1", question: AGAIN, context: { screenCd: "STYLE_DETAIL", targetNo: SB } });
  // 2차가 도는 동안에도 1차의 질문과 결론이 남는다
  await expect(r2.getByText("AI 에이전트 2개가 다시 조사하고 있습니다")).toBeVisible();
  await expect(r2).toContainText(AGAIN);
  for (const n of ["매출 분석 에이전트", "시스템 검증 에이전트"]) await expect(r2.getByRole("listitem", { name: n })).toContainText("이번 회차 미참여");
  await expect(r1).toContainText("60% 할인 요청을 확인해 주세요.");
  await expect(r1).toContainText("Black의 주문 가능 재고는 3개입니다.");
  for (const x of ["10:00:00에 조회", "이 회차에서 조회한 값입니다. 지금 값과 다를 수 있습니다."]) await expect(r1).toContainText(x);
  await shot(page, "HACDS_2차_도는중");
  await expect(r2.getByText("AI 에이전트 2개가 다시 조사했습니다")).toBeVisible();
  await expect(r2).toContainText("Black의 주문 가능 재고는 2개입니다.");
  await expect(r2.getByText("10:07:30에 조회")).toBeVisible();
  await expect(r1, "1차의 값은 바뀌지 않는다").toContainText("Black의 주문 가능 재고는 3개입니다.");
  await expect(r2).toContainText("승인할지는 관리자가 정합니다. 판단에 필요한 사실을 다시 확인했습니다.");
  await expect(r2.getByRole("region", { name: "핵심 지표" })).toContainText(/안전 재고 제외 · 모든 옵션 45개.* · 12-25 10:07 조회1차 3개 → 2차 2개/);
  await expect(r2.getByRole("region", { name: "핵심 지표" }), "끝난 회의의 값을 지금이라고 하지 않는다 (같은 구역의 요청의 지금 상태는 방금 다시 읽은 값)").not.toContainText(/지금 \d|지금 주문 가능/);
  await expect(r2, "보고서에도 옛 이름과 세는 말이 없다").not.toContainText(/가격 결재 도우미|운영 도우미|\d장|확인하지 못한 부분/);
  // 대안 셋: 서버의 값만. 결론과 같은 옵션을 크게, 전체를 작게
  const box = page.getByRole("region", { name: /^대안 비교/ }), cards = box.getByRole("listitem");
  await expect(box).toContainText("세 가지만 비교합니다. 다른 할인율은 지금 비교할 수 없습니다.");
  await expect(cards).toHaveCount(3);
  await expect(cards.nth(0)).toContainText("요청대로 60%새 판매가540,000원할인 한도한도 50%를 10%p 초과");
  await expect(cards.nth(1)).toContainText("한도까지 50%새 판매가675,000원할인 한도한도 50% 이내");
  await expect(cards.nth(2)).toContainText("할인하지 않음새 판매가1,350,000원");
  await expect(cards.nth(0)).toContainText("24,300,000원모든 옵션 45개 · Black 3개만 1,620,000원");
  await expect(box).not.toContainText(/추천|권장|승인하세요|반려하세요|매출 예측/);
  await expect(page.getByText(/토론|반론/)).toHaveCount(0);
  await expect(box.getByText("요청의 지금 상태: 결재 대기")).toBeVisible();
  await page.waitForTimeout(1200);
  await noOverflow(page);
  await shot(page, "HACDS_2차끝");
  // 결정은 가격 결재 화면에서. 돌아오면 두 회차가 그대로이고 상태는 다시 읽는다
  await box.getByRole("link", { name: "가격 결재에서 결정하기" }).click();
  await expect(page).toHaveURL(/price-changes\/PCR-20261225-001$/);
  await expect(page.getByRole("heading", { name: /연말/ })).toBeVisible();
  decide("REJECTED");
  await page.goBack();
  await expect(page.getByText("요청의 지금 상태: 반려")).toBeVisible();
  await expect(cards, "끝난 요청은 견주지 않는다 (HX-53)").toHaveCount(0);
  await expect(box).toContainText("결재 대기인 요청만 비교합니다.");
  await expect(box).not.toContainText(/요청대로|\d원/);
  await expect(r1).toContainText("Black의 주문 가능 재고는 3개입니다.");
  await expect(r2).toContainText(AGAIN);
});

test("HACDS: 앞 회차를 이어 볼 수 없으면 알리고, 2차가 실패해도 1차가 남는다", async ({ page }) => {
  await hacds(page, [{ status: "FAILED" }]);
  await page.route("**/api/admin/ai/runs", async (r) => (r.request().postDataJSON().conversationNo ? json(r, { code: "AI_CONVERSATION_NOT_FOUND" }, 404) : r.fallback()));
  const follow = page.getByRole("form", { name: "이어 묻기" });
  await follow.getByRole("textbox").fill(AGAIN);
  await follow.getByRole("button", { name: "보내기" }).click();
  await expect(page.getByText("앞 회차를 이어 볼 수 없어 새 회의로 물었습니다.")).toBeVisible();
  await expect(page.getByRole("listitem", { name: "앞 회의 1차", exact: true })).toContainText("Black의 주문 가능 재고는 3개입니다.");
  await expect(page.getByRole("listitem", { name: "1차", exact: true }), "새 회의는 1차부터 (HX-47)").toContainText(AGAIN);
  await expect(page.getByRole("region", { name: "말이나 글로 묻기" })).toContainText("이어지는 회의 · 다음은 2차");
  await expect(page.getByRole("alert")).toBeVisible();
  await expect(follow, "다시 물을 수 있다").toBeVisible();
});

test("HACDS: 판단이 갈린 상품이 없는 회차에서도, 앞에서 찾은 가격 요청의 대안을 볼 수 있다", async ({ page }) => {
  const only = (st: string) => [part(FOUR[0][0], FOUR[0][1], st, st === "SUCCEEDED" ? done("", "조회했습니다.") : undefined)];
  await hacds(page, [{ status: "RUNNING", children: only("RUNNING") }, { ...ok({ ...REPORT, meeting: { conflicts: [], notCompared: ["재고가 없어 견주지 못했습니다."], order: [], basis: [{ agent: "가격 결재 도우미", what: "자료", period: null, scope: null, readAt: "2026-12-25T10:09:00", whole: true }] } }, { missingParts: [], children: only("SUCCEEDED") }), status: "SUCCEEDED" }] as { status: string }[]);
  const follow = page.getByRole("form", { name: "이어 묻기" }), r2 = page.getByRole("listitem", { name: "2차", exact: true }), box = r2.getByRole("region", { name: /^대안 비교/ });
  await follow.getByRole("textbox").fill("할인율을 낮추거나 유지하는 경우를 비교해 주세요.");
  await follow.getByRole("button", { name: "보내기" }).click();
  await expect(box).toBeVisible();
  await expect(box.getByRole("listitem")).toHaveCount(3);
  await expect(box.getByRole("listitem").first()).toContainText("요청대로 60%");
  await expect(box, "요청과 재고를 각각 언제 다시 읽었는지 (HX-53)").toContainText(/할인 요청은 \d\d:\d\d:\d\d, 재고와 가격은 10:00:00에 다시 조회했습니다\./);
  await expect(box).not.toContainText("회의에서 본 할인율은");
  await box.getByRole("button", { name: "대안 비교 접기" }).click();
  await expect(box.getByRole("listitem")).toHaveCount(0);
  const now = async (body: object, status = 200) => {
    await page.unroute(`**${PCR}`);
    await page.route(`**${PCR}`, (r) => json(r, { requestNo: "PCR-20261225-001", title: "연말", approvalStatusCd: "PENDING", revokedAt: null, ...asked60(), ...body }, status));
    await page.reload();
  };
  // 결재 대기인 채 할인율이 다르면 다시 읽은 값으로 셈하고 그렇다고 적는다
  await now(asked60(30));
  await expect(box.getByRole("listitem").first()).toContainText("요청대로 30%");
  await expect(box.getByRole("note")).toHaveText("회의에서 본 할인율은 60%인데, 다시 조회한 이 상품의 할인율은 30%입니다. 다시 조회한 값으로 비교합니다.");
  await expect(box).not.toContainText("요청대로 60%");
  // 끝난 요청, 읽지 못한 요청, 지금의 할인율을 알 수 없는 요청은 견주지 않는다
  for (const [say, body, status] of [["철회", { revokedAt: "2026-12-26T10:06:00" }, 200], ["승인", { approvalStatusCd: "APPROVED" }, 200], ["반려", { approvalStatusCd: "REJECTED" }, 200], ["결재 기한 경과", { approvalStatusCd: "EXPIRED" }, 200],
    ["요청한 정보를 찾지 못했습니다", { code: "PRICE_REQUEST_NOT_FOUND" }, 404], ["결재 대기", asked60(null), 200], ["결재 대기", asked60(60, true), 200]] as [string, object, number][]) {
    await now(body, status);
    await expect(box.getByRole("status")).toContainText(`요청의 지금 상태: ${say}`);
    await expect(box.getByRole("listitem")).toHaveCount(0);
    await expect(box.getByRole("button")).toHaveCount(0);
    await expect(box).not.toContainText(/요청대로|\d원/);
  }
});

test("HACDS: 이미 할인 중이거나 볼 수 없는 상품은 정가 대비로 견주지 않는다", async ({ page }) => {
  await hacds(page);
  let mode = 0;
  await page.route(`**/api/admin/stats/products/${SB}/simulation?*`, (r) => mode ? json(r, { code: "STYLE_NOT_FOUND", detail: "이 품번의 상품이 없습니다." }, 404) : json(r, sim([60, 0], { actual: { ...sim([0]).actual, listPriceAmt: 1_500_000, discountLimitRt: null } })));
  const follow = page.getByRole("form", { name: "이어 묻기" });
  await follow.getByRole("textbox").fill(AGAIN);
  await follow.getByRole("button", { name: "보내기" }).click();
  await expect(page.getByText("지금 이미 할인 중인 상품이라 정가 대비로 비교할 수 없습니다.")).toBeVisible();
  mode = 1;
  await page.reload();
  await expect(page.getByRole("region", { name: /^대안 비교/ })).toContainText("요청한 정보를 찾지 못했습니다 (없거나 담당 범위 밖)");
});

// 1366: 흔한 노트북. 960×540: 1920×1080을 200%로 확대한 것과 같은 너비. 키보드만으로 시작부터 근거까지 간다
for (const [w, h] of [[1366, 768], [1920, 1080], [960, 540]] as const)
  test(`회의실은 ${w}×${h}에서 넘치지 않고 키보드만으로 쓸 수 있다`, async ({ page }, info) => {
    test.skip(info.project.name !== "chromium-pc", "너비를 직접 정한다");
    await page.setViewportSize({ width: w, height: h });
    await adminSession(page, ["INV_STOCK:READ"], ROOM);
    await fakeAi(page, "admin", [{ ...ok(cross("MW26FWSB103", "60", 1, "Black / M 3장", "2026-12-18 ~ 2026-12-24"), { children: FOUR.map(([cd, nm]) => part(cd, nm, "SUCCEEDED", done("", "조회했습니다."))) }), status: "SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    const tabTo = async (what: Locator) => {
      await what.waitFor();
      for (let i = 0; i < 90; i++) {
        if (await what.evaluate((e) => e === document.activeElement)) {
          // 초점이 어디 있는지 눈에 보여야 한다
          expect(await what.evaluate((e) => { const s = getComputedStyle(e); return (s.outlineStyle !== "none" && parseFloat(s.outlineWidth) > 0) || s.boxShadow !== "none"; }), `초점 표시: ${await what.innerText()}`).toBe(true);
          return;
        }
        await page.keyboard.press("Tab");
      }
      throw new Error(`Tab으로 닿지 않음: ${await what.innerText()}`);
    };
    await tabTo(page.getByRole("button", { name: "아침 회의" }));
    await page.keyboard.press("Enter");
    await tabTo(page.getByRole("button", { name: "회의 시작" }));
    await page.keyboard.press("Enter");
    const card = page.getByRole("region", { name: "MW26FWSB103" });
    await expect(page.getByRole("region", { name: "핵심 지표" })).toContainText("60");
    await noOverflow(page);
    await tabTo(card.getByRole("link", { name: "재고 상세" }));
    const why = page.getByRole("button", { name: /분석 내용 및 근거$/ }).first();
    await tabTo(why);
    await page.keyboard.press("Enter");
    await expect(why).toHaveAttribute("aria-expanded", "true");
    await noOverflow(page);
    await shot(page, `회의실_${w}`);
  });

// 가격결재-1 A: 같은 상품의 할인율과 한도끼리, 차이는 %p로
for (const [name, basis, has, not] of [
  ["한 상품 초과", [[1, "60.00", "50", "Y"]], ["요청 할인율60%", "적용 한도50%", "한도를 넘은 폭10%p"], "상품 1개"],
  ["상품 여럿", [[1, "30", "40", "N"], [2, "55.5", "40", "Y"], [3, "60", "50", "Y"]], ["MW26FWKN002", "상품 3개 가운데 한도를 가장 많이 넘은 것", "한도를 넘은 폭15.5%p", "MW26FWKN003요청 60% · 한도 50%10%p 초과", "MW26FWKN001요청 30% · 한도 40%한도까지 10%p"], "10% 초과"],
  ["한도 안", [[1, "30", "40", "N"]], ["한도와의 차이10%p"], "넘은 폭"],
  ["근거가 빠진 상품", [[1, "30", "40", "N"], [2, "55", "", "Y"]], ["한도와의 차이10%p", "비교하지 못한 상품: MW26FWKN002"], "한도 0%"],
  ["모두 근거 없음", [[1, "30", "", "N"]], ["비교하지 못한 상품: MW26FWKN001"], "요청 할인율"],
] as [string, [number, string, string, string][], string[], string][])
  test(`가격 결재: 할인율, 한도, 넘은 폭: ${name}`, async ({ page }) => {
    await adminSession(page, ["PRD_PRICE_CHANGE:READ", "PRD_PRICE_CHANGE:APPROVE"], []);
    await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }));
    await page.route("**/api/admin/price-change-requests/PCR-1", (r) => json(r, { requestNo: "PCR-1", title: "연말 특가", approvalStatusCd: "PENDING", revokedAt: null, requestedByAdminUserId: 9, endChanges: [],
      rows: basis.map(([id]) => ({ priceHistId: id, styleId: id, styleNo: `MW26FWKN00${id}`, priceRowTypeCd: "SALE", priceChangeReasonCd: "PROMOTION" })),
      approvalBasis: basis.map(([id, rate, limit, over]) => ({ "스타일 ID": id, "최대 할인율": rate, "적용 한도": limit, "한도 초과": over })) }));
    await page.goto(`${ADMIN}/products/price-changes/PCR-1`);
    const box = page.getByRole("region", { name: /^할인율과 한도/ });
    for (const x of has) await expect(box).toContainText(x);
    await expect(box).not.toContainText(not);
    await noOverflow(page);
    await shot(page, `가격결재_${name}`);
  });

test("홈의 [오늘 급한 일 정리]: 누를 때만 묻고, 표의 줄마다 상세 화면으로 간다", async ({ page }) => {
  await adminSession(page, ["ORD_ORDER:READ"]);
  await page.route("**/api/admin/home/todo", (r) => json(r, { baseDt: "2026-12-25", counts: { PAYMENT_PENDING: 3 }, roleNms: [] }));
  const log = await fakeAi(page, "admin", [ok({ text: "기한이 지난 주문 상품이 1건입니다.", tables: [{ title: "", columns: ["주문번호"], rows: [["20261209-AB12CD"]], rowPaths: ["/orders/20261209-AB12CD"] }] })]);
  await page.goto(ADMIN);
  const b = page.getByRole("button", { name: "오늘 급한 일 정리 (AI)" });
  await expect(b).toBeVisible();
  expect(log.starts).toHaveLength(0);
  await b.click();
  await expect(page.getByRole("link", { name: "20261209-AB12CD 상세 보기" })).toHaveAttribute("href", "/orders/20261209-AB12CD");
  expect(log.starts).toHaveLength(1);
  await noOverflow(page);
  await shot(page, "홈_급한일");
});

// 되물음-1 A: 결재 대기 요청이 여럿이면 어느 것인지 묻는다. 고르기만 해서는 가지 않고, 사람이 보내야 고른 요청으로 조사한다
test("회의실: 할인 요청이 여럿이면 목록을 보이고, 고른 요청을 처음 질문과 함께 보낸다", async ({ page }) => {
  await adminSession(page, ["PRD_PRICE_CHANGE:READ"], ROOM);
  const requests = [[SB, "Messenger Loafer Bag", 60], ["MW26FWCT104", "Padded Trench Coat", 30]].map(([styleNo, styleNm, maxDiscountRt], i) => ({ requestNo: `PCR-20261225-00${i + 1}`, styleNo, styleNm, maxDiscountRt }));
  const log = await fakeAi(page, "admin", [ok({ ...REPORT, text: "고르신 요청 PCR-20261224-009번은 결재를 기다리지 않습니다. 지금 상태는 '승인'입니다. 결재를 기다리는 할인 요청이 5건 있습니다. 어느 요청을 볼까요?", meeting: { conflicts: [], notCompared: [], basis: [], order: [], ask: { question: "어느 요청을 볼까요?", totalCnt: 5, requests } } }, { children: [], missingParts: [] })]);
  await page.goto(`${ADMIN}/ai/meeting`);
  const box = page.getByRole("region", { name: "말이나 글로 묻기" }), list = page.getByRole("group", { name: /지금 상태는 '승인'입니다. 결재를 기다리는 할인 요청이 5건 있습니다. 어느 요청을 볼까요/ });
  await box.getByRole("textbox").fill("결재 대기 중인 할인 요청을 검토해 주세요.");
  await box.getByRole("button", { name: "회의 시작" }).click();
  await expect(list.getByRole("radio")).toHaveCount(2);
  await expect(list).toContainText("앞의 2건만 보입니다.");
  await expect(page.getByRole("heading", { name: "종합 보고서" }), "아직 조사하지 않았다").toHaveCount(0);
  await list.getByRole("radio", { name: /Padded Trench Coat/ }).check();
  await expect(list.getByRole("status")).toContainText("2번 Padded Trench Coat");
  expect(log.starts, "고르기만 해서는 보내지 않는다").toHaveLength(1);
  await expect(box.getByRole("textbox")).toHaveValue("결재 대기 중인 할인 요청을 검토해 주세요.");
  await noOverflow(page);
  await shot(page, "HACDS_되물음");
  await box.getByRole("button", { name: "보내기" }).click();
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1", question: "결재 대기 중인 할인 요청을 검토해 주세요.", context: { screenCd: "PRICE_REQUEST", targetNo: "PCR-20261225-002" } });
  await expect(page.getByRole("listitem", { name: "확인", exact: true }), "되묻기만 한 차례는 회차로 세지 않는다").toHaveCount(1);
});

// HX-39: 갈린 상품이 없는 회의가 이 화면 앞에서 끝나는 여러 모양. 지표 카드가 하나도 없어도 화면이 멈추지 않는다
const EMPTY = { conflicts: [], notCompared: [], basis: [{ agent: "가격 결재 도우미", what: "가격 변경 요청", period: null, scope: null, readAt: "2026-12-25T10:09:00", whole: true }], order: [] };
for (const [name, status, statuses, reading] of [
  ["갈린 상품이 없음", "SUCCEEDED", ["SUCCEEDED", "SUCCEEDED"], "COMPLETE"],
  ["0건", "SUCCEEDED", ["SUCCEEDED", "SUCCEEDED"], "EMPTY"],
  ["일부 실패", "PARTIALLY_SUCCEEDED", ["SUCCEEDED", "FAILED"], "COMPLETE"],
  ["한 에이전트만 부름", "SUCCEEDED", ["SUCCEEDED"], "COMPLETE"],
] as [string, string, string[], string][])
  test(`회의실: 지표가 없는 회차가 끝나도 화면이 멈추지 않는다: ${name}`, async ({ page }) => {
    const broken: string[] = [];
    page.on("pageerror", (e) => broken.push(e.message));
    await adminSession(page, [], ROOM);
    const kids = (over: boolean) => statuses.map((st, i) => (over ? { ...part(FOUR[i][0], FOUR[i][1], st, st === "FAILED" ? undefined : done("", "조회했습니다.")), reading: { state: st === "FAILED" ? "FAILED" : reading, writing: "DONE", reasons: [] } } : part(FOUR[i][0], FOUR[i][1], "RUNNING")));
    await fakeAi(page, "admin", [{ status: "RUNNING", children: kids(false) }, { ...ok({ ...REPORT, meeting: { ...EMPTY, compared: statuses.length > 1 } }, { children: kids(true), missingParts: [] }), status }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
    await expect(page.getByRole("region", { name: "핵심 지표" })).toHaveCount(0);
    await expect(page.getByRole("form", { name: "이어 묻기" }).getByRole("textbox"), "이어 물을 수 있다").toBeEnabled();
    expect(broken).toEqual([]);
    await noOverflow(page);
  });

// 끊긴 수마다 총괄의 상태, 완료한 수, 끊긴 까닭의 말이 서로 어긋나지 않는다 (14번이 찾음)
for (const cut of [1, 3, 4])
  test(`회의실: 에이전트 ${cut}개가 조회 전에 끊긴 회의`, async ({ page }) => {
    await adminSession(page, [], ROOM);
    const kids = FOUR.map(([cd, nm], i) => ({ ...part(cd, nm, i < cut ? "FAILED" : "SUCCEEDED", i < cut ? { failure: "답을 만들지 못했습니다.", elapsedMs: 3000 } : done("", "조회했습니다.")), reading: { state: i < cut ? "NOT_READ" : "COMPLETE", writing: i < cut ? "FAILED" : "DONE", reasons: [] } }));
    const end = cut === 4 ? { status: "FAILED", failure: { code: "MODEL_ERROR", message: "답을 만들지 못했습니다." }, children: kids } : { ...ok({ ...REPORT, meeting: { ...EMPTY, compared: cut < 3 } }, { children: kids, missingParts: [] }), status: "PARTIALLY_SUCCEEDED" };
    await fakeAi(page, "admin", [{ status: "RUNNING", children: FOUR.map(([cd, nm]) => part(cd, nm, "RUNNING")) }, end]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    // 실행 번호를 받기 전의 시간이 "1798238334.2초"로 비치던 것: 바뀔 때마다 본 가장 큰 값
    await page.route("**/api/admin/ai/runs", async (r) => { await new Promise((ok) => setTimeout(ok, 600)); await r.fallback(); });
    await page.evaluate(() => { const w = window as unknown as { most: number }; w.most = 0; new MutationObserver(() => { for (const m of document.body.innerText.matchAll(/전체\s+([\d.]+)초/g)) w.most = Math.max(w.most, Number(m[1])); }).observe(document.body, { childList: true, subtree: true, characterData: true }); });
    await page.getByRole("button", { name: "회의 시작" }).click();
    const now = page.getByRole("listitem", { name: "1차", exact: true });
    await expect(now.getByText(cut === 4 ? /종합하지 못함$/ : new RegExp(`확인된 ${4 - cut}개로 종합$`))).toBeVisible();
    await expect(now.getByText(cut === 4 ? "조사를 마친 AI 에이전트가 없습니다" : `AI 에이전트 4개 중 ${4 - cut}개가 조사했습니다`)).toBeVisible();
    await expect(now.getByText(/^조회 전에 중단됨/)).toHaveCount(cut);
    await expect(now).not.toContainText("종합 완료");
    expect(await page.evaluate(() => (window as unknown as { most: number }).most), "머리의 시간").toBeLessThan(600);
    await expect(now).not.toContainText("조회하지 않음");
    if (cut === 4) await expect(page.getByRole("heading", { name: "종합 보고서" })).toHaveCount(0);
    await noOverflow(page);
  });

test("회의실: 상품이 둘이고 갈린 판단이 없으면 상품마다 서버의 결론과 고르는 단추를 보인다 (HX-43)", async ({ page }) => {
  await adminSession(page, [], ROOM);
  const kids = [FOUR[0], FOUR[1]].map(([cd, nm]) => ({ ...part(cd, nm, "SUCCEEDED", done("", "조회했습니다.")), reading: { state: "COMPLETE", writing: "DONE", reasons: [] } }));
  const products = [{ styleNo: "MW26FWSB103", conclusion: "주문 가능 재고는 38개입니다." }, { styleNo: "MW26FWJK103", conclusion: "주문 가능 재고는 254장입니다." }];
  await fakeAi(page, "admin", [ok({ ...REPORT, meeting: { ...EMPTY, compared: true, products } }, { children: kids, missingParts: [] })]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  const box = page.getByRole("region", { name: "상품 2개를 확인했습니다" });
  for (const x of products) await expect(box.getByRole("listitem").filter({ hasText: x.styleNo })).toContainText(x.conclusion);
  await expect(page.getByRole("radio")).toHaveCount(2);
  await noOverflow(page);
});

for (const [name, state, more] of [["모두 읽음", "COMPLETE", ""], ["일부만 읽음", "PARTIAL", "해당 항목은 정상으로 판정되지 않았습니다."]] as const)
  test(`회의실: 견줄 상품이 없는 질문이면 서버가 쓴 핵심 줄을 종합 결과에 보인다: ${name} (HX-49)`, async ({ page }) => {
    await adminSession(page, [], ROOM);
    const kids = [{ ...part("SALES_ANALYST", "매출 분석", "SUCCEEDED", done("", "조회했습니다.")), reading: { state, writing: "DONE", reasons: [] } }];
    const keyLines = [{ agent: "SALES_ANALYST", text: "12월 19일부터 25일까지 순매출은 3,636,900원입니다." }, { agent: "OPERATIONS_ASSISTANT", text: "오늘 기한인 출고는 2건입니다." }, { agent: 3, text: "모양이 틀린 줄" }];
    await fakeAi(page, "admin", [ok({ ...REPORT, meeting: { ...EMPTY, compared: false, keyLines } }, { children: kids, missingParts: [] })]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const box = page.getByRole("region", { name: "조회한 결과" });
    await expect(box.getByRole("listitem")).toHaveText(["매출 분석 에이전트" + keyLines[0].text, "재고·운영 에이전트" + keyLines[1].text]);
    await expect(box).toContainText("테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답");
    if (more) await expect(box).toContainText(more);
    else await expect(box).not.toContainText("정상으로 판정되지");
    await expect(page.getByRole("heading", { name: "종합 분석 미완료" })).toHaveCount(0);
    await noOverflow(page);
    await shot(page, `핵심줄_${name}`);
  });

test("회의실: 끝난 에이전트의 값은 종합을 기다리지 않고 바로 지표가 된다. 옵션이 셋만 와도 전체 재고는 서버의 합계다", async ({ page }) => {
  await adminSession(page, [], ROOM);
  const facts = [{ styleNo: SB, styleNm: "Loafer Bag", unit: "개", stock: { options: [{ color: "Brown", size: "L", qty: 3 }, { color: "Navy", size: "S", qty: 20 }, { color: "Khaki", size: "S", qty: 38 }], totalQty: 254, optionCnt: 10, readAt: "2026-12-26T10:00:00" } }];
  await fakeAi(page, "admin", [{ status: "RUNNING", children: [part("PRICE_REVIEW", "가격 결재 도우미", "RUNNING"), { ...part("OPERATIONS_ASSISTANT", "운영 도우미", "SUCCEEDED", done("", "조회했습니다.")), reading: { state: "COMPLETE", writing: "DONE", reasons: [] }, facts }] }]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("listitem", { name: "재고·운영 에이전트" })).toContainText("3개Brown L 주문 가능 재고");
  const kpi = page.getByRole("region", { name: "핵심 지표" });
  await expect(kpi).toContainText("모든 옵션 254개");
  await expect(kpi, "아직 오지 않은 부분").toContainText("가격 변경 요청결과를 기다리는 중");
  await expect(page.getByRole("heading", { name: "종합 보고서" })).toHaveCount(0);
});

// 권한이 좁은 관리자 (27일 권한 검증). 화면의 단추와 조회가 권한을 따라 줄고, 서버가 거절해도 값이 남거나 화면이 멈추지 않는다
test("회의실: 메뉴 권한이 하나도 없으면 링크도 조회도 없고, 못 부른 부분은 권한 없음으로 남는다", async ({ page }) => {
  const broken: string[] = [], asked: string[] = [];
  page.on("pageerror", (e) => broken.push(e.message));
  await adminSession(page, [], ROOM);
  page.on("request", (r) => { const u = new URL(r.url()).pathname; if (/\/api\/admin\/(stats|price-change-requests|styles|stocks|ops)/.test(u)) asked.push(u); });
  const kids = FOUR.map(([cd, nm], i) => (i === 0 ? { ...part(cd, nm, "SUCCEEDED", done("", "조회했습니다.")), reading: { state: "COMPLETE", writing: "DONE", reasons: [] } } : part(cd, nm, "NOT_PERMITTED")));
  await fakeAi(page, "admin", [{ ...ok(cross(SB, "60", null, "Black / M 3장", "2026-12-18 ~ 2026-12-24"), { children: kids, missingParts: [] }), status: "PARTIALLY_SUCCEEDED" }]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByText("1개 중 1개 완료 · 참여하지 않음 3개")).toBeVisible();
  for (const x of ["재고 상세", "가격 요청 상세", "할인 시뮬레이션", "가격 결재에서 결정하기"]) await expect(page.getByRole("link", { name: x })).toHaveCount(0);
  await expect(page.getByRole("button", { name: /대안 비교하기|AI 관제에서/ })).toHaveCount(0);
  expect(asked, "권한이 없는 자료는 묻지도 않는다").toEqual([]);
  expect(broken).toEqual([]);
  await noOverflow(page);
});

test("회의실: 담당 브랜드 밖이라 서버가 거절하면 금액 없이 같은 안내만 남는다", async ({ page }) => {
  await adminSession(page, ["SYS_STAT_PRODUCT:READ", "PRD_PRICE_CHANGE:READ", "INV_STOCK:READ"], ROOM);
  await page.route("**/api/admin/stats/**", (r) => json(r, { code: "ADMIN_SCOPE_DENIED" }, 403));
  await page.route("**/api/admin/price-change-requests/**", (r) => json(r, { code: "ADMIN_SCOPE_DENIED" }, 403));
  const kids = FOUR.map(([cd, nm]) => ({ ...part(cd, nm, "SUCCEEDED", done("", "조회했습니다.")), reading: { state: "COMPLETE", writing: "DONE", reasons: [] } }));
  await fakeAi(page, "admin", [ok(cross(SB, "60", null, "Black / M 3장", "2026-12-18 ~ 2026-12-24"), { children: kids, missingParts: [] })]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  const box = page.getByRole("region", { name: /^대안 비교/ });
  await expect(box.getByRole("button"), "읽지 못한 요청은 견주지 않는다 (HX-53)").toHaveCount(0);
  await expect(box).toContainText("요청한 정보를 찾지 못했습니다 (없거나 담당 범위 밖)");
  await expect(box).not.toContainText(/\d원/);
  await expect(box.getByRole("img")).toHaveCount(0);
});

// 관리자글-1 A의 기본 설정: 서버의 목록에 가격 결재 심사, 표시·광고 점검, 회의실만 있다
test("1:1을 숨기면 위쪽 단추는 없고 가격 결재 화면의 심사 카드는 그대로다", async ({ page }) => {
  await adminSession(page, ["PRD_PRICE_CHANGE:READ", "PRD_PRICE_CHANGE:APPROVE", "PRD_STYLE:READ"], [{ agentCd: "PRICE_REVIEW", agentNm: "가격 결재 도우미" }, { agentCd: "AD_LABEL_REVIEW", agentNm: "표시·광고 점검" }, ...ROOM]);
  for (const path of ["/", "/products/price-changes", "/ai/meeting"]) {
    await page.goto(ADMIN + path);
    await expect(page.locator('a[href="/ai/meeting"]').first(), "도우미 목록을 읽음").toBeAttached();
    await expect(page.getByRole("button", { name: "AI 도우미" }), path).toHaveCount(0);
  }
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }));
  await page.route("**/api/admin/price-change-requests/PCR-1", (r) => json(r, { requestNo: "PCR-1", title: "연말 특가", approvalStatusCd: "PENDING", revokedAt: null, requestedByAdminUserId: 9, rows: [], endChanges: [], approvalBasis: [] }));
  await page.goto(`${ADMIN}/products/price-changes/PCR-1`);
  await expect(page.getByRole("heading", { name: "AI 검토" })).toBeVisible();
  await expect(page.getByRole("button", { name: "결재 전에 확인할 점을 알려 주세요." })).toBeEnabled();
  await expect(page.getByRole("button", { name: "AI 도우미" })).toHaveCount(0);
});

// 1:1 도우미를 숨긴 때: 서버의 목록에 회의실만 있다
test("회의실만 열려 있으면 다른 화면에 빈 도우미 단추나 카드가 남지 않는다", async ({ page }) => {
  const broken: string[] = [];
  page.on("pageerror", (e) => broken.push(e.message));
  await adminSession(page, ["SYS_STAT_PRODUCT:READ", "SYS_STAT_SALES:READ", "SYS_STAT_MEMBER:READ", "PRD_PRICE_CHANGE:READ", "PRD_STYLE:READ", "SYS_BATCH:READ", "INV_STOCK:READ"], ROOM);
  for (const path of ["/", "/stats/sales", "/stats/products", "/stats/members", "/stats/simulator", "/batches", "/products/price-changes", "/ai/docs", "/ai/meeting"]) {
    await page.goto(ADMIN + path);
    await expect(page.locator('a[href="/ai/meeting"]').first(), "도우미 목록을 읽음 (좁은 화면에서는 메뉴가 접혀 있다)").toBeAttached();
    await expect(page.getByRole("button", { name: "AI 도우미" }), path).toHaveCount(0);
    await expect(page.getByRole("heading", { name: /확정 전$/ }), path).toHaveCount(0);
    await noOverflow(page);
  }
  expect(broken).toEqual([]);
});

// 하던 회의가 사람 모르게 새 회의가 되지 않는다 (26일 08:55, 2차로 물은 질문이 새 회의로 나간 일)
const AWAY: [string, (p: Page) => Promise<unknown>][] = [
  ["그대로", async () => {}],
  ["새로고침", (p) => p.reload()],
  ["결론의 링크를 열고 뒤로", async (p) => { await p.getByRole("link", { name: "가격 요청 상세" }).first().click(); await expect(p).toHaveURL(/price-changes/); await p.goBack(); }],
  ["가격 결재에서 결정하기를 열고 뒤로", async (p) => { await p.getByRole("link", { name: "가격 결재에서 결정하기" }).click(); await expect(p).toHaveURL(/price-changes\/PCR/); await p.goBack(); }],
  ["다른 쪽을 주소로 열고 뒤로", async (p) => { await p.goto(`${ADMIN}/`); await p.goBack(); }],
  ["새 회의를 눌렀다가 계속하기", async (p) => { await p.getByRole("button", { name: "새 회의", exact: true }).click(); await expect(p.getByRole("group", { name: "새 회의 시작 확인" })).toContainText("지금 회의(1차까지)를 끝내고"); await p.getByRole("button", { name: "이 회의 계속하기" }).click(); }],
  ["상품을 떼고", async (p) => { await p.getByRole("button", { name: "떼기" }).click(); }],
];
for (const [name, away] of AWAY)
  test(`HACDS: 하던 회의가 이어진다: ${name}`, async ({ page }) => {
    const { log } = await hacds(page);
    const follow = page.getByRole("form", { name: "이어 묻기" }), box = page.getByRole("region", { name: "말이나 글로 묻기" });
    await expect(box).toContainText("이어지는 회의 · 다음은 2차");
    await away(page);
    await expect(box).toContainText("이어지는 회의 · 다음은 2차");
    await follow.getByRole("textbox").fill(AGAIN);
    await follow.getByRole("button", { name: "보내기" }).click();
    await expect.poll(() => log.starts.length).toBe(2);
    expect(log.starts[1].body).toMatchObject({ conversationNo: "C1", question: AGAIN });
    await expect(page.getByRole("listitem", { name: "2차", exact: true })).toBeVisible();
  });

test("HACDS: 새 회의는 확인한 뒤에만 시작되고, 앞 회의의 번호를 보내지 않는다", async ({ page }) => {
  const { log } = await hacds(page);
  await page.getByRole("button", { name: "새 회의", exact: true }).click();
  expect(await page.getByRole("listitem", { name: "1차", exact: true }).count(), "누르기만 해서는 지워지지 않는다").toBe(1);
  await page.getByRole("button", { name: "끝내고 새 회의" }).click();
  const box = page.getByRole("region", { name: "말이나 글로 묻기" });
  await expect(box).toContainText("새 회의");
  await expect(box).not.toContainText("이어지는 회의");
  await page.getByRole("textbox").fill("다른 안건입니다.");
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body.conversationNo).toBeUndefined();
});

test("HACDS: 앞 회의를 읽지 못하면 새 회의로 보내지 않고 멈춰 알린다. 다시 읽으면 이어진다", async ({ page }) => {
  const { log } = await hacds(page);
  let down = true;
  await page.route("**/api/admin/ai/runs/*", (r) => (down ? json(r, { code: "GONE" }, 403) : r.fallback()));
  await page.reload();
  const follow = page.getByRole("form", { name: "이어 묻기" });
  await expect(page.getByText("앞 회의를 읽지 못해 이어 물을 수 없습니다.")).toBeVisible();
  await follow.getByRole("textbox").fill(AGAIN);
  await expect(follow.getByRole("button", { name: "보내기" })).toBeDisabled();
  expect(log.starts).toHaveLength(1);
  down = false;
  await page.getByRole("button", { name: "다시 읽기" }).click();
  await expect(page.getByText("앞 회의를 읽지 못해")).toHaveCount(0);
  await follow.getByRole("button", { name: "보내기" }).click();
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1" });
});

test("HACDS: 다른 상품을 보게 되면 분석 대상이 바뀐 것을 알리고, 같은 상품이면 알리지 않는다", async ({ page }) => {
  const other = "MW26FWJK103", kids = [FOUR[1], FOUR[2]].map(([cd, nm]) => ({ ...part(cd, nm, "SUCCEEDED", done("", "조회했습니다.")), reading: { state: "COMPLETE", writing: "DONE", reasons: [] } }));
  await hacds(page, [ok({ ...REPORT, meeting: { ...EMPTY, compared: true, subject: { scope: "REQUEST", requestNos: [], styleNos: [other] }, products: [{ styleNo: other, conclusion: "주문 가능 재고는 254장입니다." }] } }, { children: kids, missingParts: [] })]);
  await expect(page.getByText(/분석 대상이 바뀌었습니다/)).toHaveCount(0);
  const follow = page.getByRole("form", { name: "이어 묻기" });
  await follow.getByRole("textbox").fill(`${other}도 봐 주세요.`);
  await follow.getByRole("button", { name: "보내기" }).click();
  await expect(page.getByText(`분석 대상이 바뀌었습니다: Messenger Loafer Bag → ${other}`)).toBeVisible();
});

// 한도나 끊김으로 멈춘 때의 말 (14번이 찾음). 실패를 "종합 완료"라고 하지 않는다
const KIDS4 = () => FOUR.map(([cd, nm]) => ({ ...part(cd, nm, "SUCCEEDED", done("", "조회했습니다.")), reading: { state: "COMPLETE", writing: "DONE", reasons: [] } }));
for (const [name, end, wants] of [
  // 글은 서버(AiMeeting.report)가 이 때 쓰는 모양 그대로
  ["마지막 AI 호출만 실패", { ...ok({ ...REPORT, text: "가격 결재 도우미, 매출 분석, 운영 도우미, 매일 검증 해설의 답을 모았습니다. 같은 품번이 나온 부분에서는 갈린 판단을 찾지 못했습니다.\n확인하지 못한 부분: 급한 차례 정하기 (정해 둔 차례로 보임). 문제가 없다는 뜻이 아닙니다.\n최종 판단과 승인은 사람이 합니다.", meeting: { ...EMPTY, compared: true } }, { children: KIDS4(), missingParts: ["급한 차례 정하기 (정해 둔 차례로 보임)"] }), status: "PARTIALLY_SUCCEEDED" }, ["일부를 마치지 못함", "AI가 결과의 순서를 정하지 못해"]],
  ["다른 부분도 빠짐", { ...ok({ ...REPORT, text: "네 도우미의 답을 모았습니다.\n확인하지 못한 부분: 매출 분석: 재고 (볼 권한 없음), 급한 차례 정하기 (정해 둔 차례로 보임). 문제가 없다는 뜻이 아닙니다.\n최종 판단과 승인은 사람이 합니다.", meeting: { ...EMPTY, compared: true } }, { children: KIDS4(), missingParts: ["매출 분석: 재고 (볼 권한 없음)", "급한 차례 정하기 (정해 둔 차례로 보임)"] }), status: "PARTIALLY_SUCCEEDED" }, ["일부를 마치지 못함", "확인하지 못한 부분", "재고 (볼 권한 없음)", "AI가 결과의 순서를 정하지 못해"]],
  ["사용 한도", { status: "FAILED", failure: { code: "SPEND_LIMIT", message: "이 시험의 한도에 닿아 멈췄습니다." }, children: [] }, ["이 시험의 한도에 닿아 멈췄습니다. 다시 보내도 같습니다."]],
  ["연결 끊김", { status: "FAILED", failure: { code: "MODEL_ERROR", message: "답을 만들지 못했습니다." }, children: [] }, ["AI와의 연결이 끊기거나 오류가 나서"]],
] as [string, Parameters<typeof fakeAi>[2][number], string[]][])
  test(`회의실: 멈춘 까닭을 사실대로 말한다: ${name}`, async ({ page }) => {
    await adminSession(page, [], ROOM);
    await fakeAi(page, "admin", [end]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    for (const x of wants) await expect(page.getByRole("main")).toContainText(x);
    await expect(page.getByRole("main")).not.toContainText("종합 완료");
    await expect(page.getByRole("main"), "처음 보는 사람이 모르는 말").not.toContainText("급한 차례");
    if (name === "마지막 AI 호출만 실패") await expect(page.getByRole("main")).not.toContainText("확인하지 못한 부분");
    if (name === "사용 한도") await expect(page.getByRole("button", { name: "다시 시작" })).toHaveCount(0);
  });

test("회의실: 접수된 뒤 진행을 읽지 못하면 접수되지 않았다고 하지 않는다 (HX-46)", async ({ page }) => {
  await adminSession(page, [], ROOM);
  await fakeAi(page, "admin", [{ status: "RUNNING" }]);
  await page.route("**/api/admin/ai/runs/R1", (r) => json(r, { code: "AI_UNAVAILABLE" }, 503));
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("alert")).toBeVisible({ timeout: 40_000 });
  await expect(page.getByRole("alert")).not.toContainText("접수되지 않았습니다");
});

test("회의실: 첫 질문이 접수되지 않으면 이어지는 회의라고 하지 않는다", async ({ page }) => {
  await adminSession(page, [], ROOM);
  await fakeAi(page, "admin", [{ status: "RUNNING" }], async (_n, r) => { await json(r, { code: "AI_UNAVAILABLE" }, 503); return true; });
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("alert")).toContainText("질문이 접수되지 않았습니다.");
  await expect(page.getByRole("region", { name: "말이나 글로 묻기" })).not.toContainText("이어지는 회의");
});

test("접수되지 않은 질문은 회차로 세지 않고, 할인 요청이 0건이면 그렇다고 먼저 말한다 (통합 검수 12-26)", async ({ page }) => {
  const x = cross(SB, "60", 1, "Black / FREE 3장", "2026-12-18 ~ 2026-12-24"), noAsk = x.meeting.basis.filter((b) => b.agent !== "가격 결재 도우미");
  const kids = KIDS4().map((k) => (k.agentCd === "PRICE_REVIEW" ? { ...k, reading: { state: "EMPTY", writing: "DONE", reasons: [] } } : k));
  const answer = { ...x, meeting: { ...x.meeting, basis: noAsk, conflicts: [{ styleNo: SB, pair: "많이 팔렸는데 재고가 적음", sides: x.meeting.conflicts.flatMap((c) => (c ? c.sides : [])).filter((v) => v.agent !== "가격 결재 도우미") }], systemCheck: { finished: false, jobCnt: 8, doneCnt: 8, violatedCnt: 1, unverifiedCnt: 3, readAt: "2026-12-25T10:00:00" } } };
  await adminSession(page, ["SYS_STAT_PRODUCT:READ", "PRD_PRICE_CHANGE:READ", "PRD_STYLE:READ"], ROOM);
  await product(page);
  await fakeAi(page, "admin", [{ ...ok(answer, { missingParts: [], children: kids }), status: "SUCCEEDED" }] as Parameters<typeof fakeAi>[2]);
  let refuse = true;
  await page.route("**/api/admin/ai/runs", (r) => { if (r.request().method() !== "POST" || !refuse) return r.fallback(); refuse = false; return json(r, { code: "AI_BUSY", detail: "앞선 질문에 답하는 중입니다. 끝난 뒤 다시 질문해 주세요." }, 429); });
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("textbox").fill("지난주 매출은 어때요?");
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("alert")).toContainText("앞선 질문에 답하는 중입니다");
  await page.getByRole("textbox").fill("결재를 기다리는 할인 요청을 검토해 주세요.");
  await page.getByRole("button", { name: "보내기" }).click();
  const refused = page.getByRole("listitem", { name: "접수 안 됨", exact: true }), first = page.getByRole("listitem", { name: "1차", exact: true });
  await expect(refused).toContainText("접수되지 않은 질문입니다. 조사하지 않았습니다.");
  await expect(first).toContainText("AI 에이전트 4개가 조사했습니다");
  await expect(first).toContainText("가격 심사 에이전트가 조회한 할인 요청은 0건입니다.");
  await expect(first.getByRole("link", { name: "가격 요청 상세" })).toHaveCount(0);
  await expect(first).toContainText("대상 검사 작업 8개는 끝났지만 확인하지 못한 검사가 있음");
  await expect(first).not.toContainText(/8개 중 8개만|다시 조사|승인할지는 관리자가/);
  await expect(page.getByText("이어지는 회의 · 다음은 2차")).toBeVisible();
});
