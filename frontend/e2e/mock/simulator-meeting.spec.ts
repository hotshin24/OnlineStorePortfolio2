import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, fakeAi, json, ok } from "./lib";

// 할인 시뮬레이터와 운영 회의실의 화면 (시뮬레이터-화면 A, 회의실-화면 A). 숫자와 답은 모두 지어낸 예시다.
// 사진: SHOTS=<폴더> MOCK_ONLY=admin npx playwright test -c playwright.mock.config.ts simulator-meeting --project chromium-pc --project chromium-mobile
const DIR = process.env.SHOTS;
const shot = async (page: Page, name: string) => { if (DIR) await page.screenshot({ path: `${DIR}/${name}_${page.viewportSize()!.width}.png`, fullPage: true }); };
const noOverflow = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);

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
const done = (question: string, text: string) => ({ question, text, tables: [], checkPoints: [], sources: [], elapsedMs: 8200, inputTokens: 9120, outputTokens: 640, costUsd: 0.0124, fake: true });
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
    conflicts: [{ styleNo: "MW26FWKN103", pair: "할인 요청과 적은 재고", sides: [{ agent: "가격 결재 도우미", fact: "할인 요청 PCR-20261225-001 (결재 대기, 최대 60%)" }, { agent: "운영 도우미", fact: "Navy / M 재고 2장" }] }],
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
  await expect(page.getByText("1개 가운데 0개 끝남 · 참여하지 않음 1개")).toBeVisible();
  await shot(page, "회의실_조회중");
  await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
  await expect(page.getByText("3개 가운데 3개 끝남 · 참여하지 않음 1개")).toBeVisible();
  await expect(page.getByRole("heading", { name: /매일 검증 해설\s*실패/ })).toBeVisible();
  await expect(page.getByText("승인해도 되니"), "총괄이 쓴 질문은 보이지 않는다").toHaveCount(0);
  await expect(page.getByRole("heading", { name: /매출 분석\s*권한 없음/ })).toBeVisible();
  await expect(page.getByRole("note").filter({ hasText: "확인하지 못한 부분" })).toContainText("매출 분석 (권한 없음)");
  await expect(page.getByRole("heading", { name: "MW26FWKN103 · 할인 요청과 적은 재고" })).toBeVisible();
  await expect(page.getByRole("link", { name: "재고 보기" })).toHaveAttribute("href", "/stocks?styleNo=MW26FWKN103");
  await expect(page.getByRole("link", { name: "시뮬레이터에서 계산" })).toHaveCount(0);   // 상품 통계 권한이 없음
  // 가격 결재 부분의 표지 (AI-표지 B)와 가짜 모델 표시
  const price = page.getByRole("listitem", { name: /가격 결재 도우미/ });
  await price.getByText("답과 근거").click();
  await expect(price.getByRole("article", { name: "AI 답" })).toContainText("시스템 검증 결과 및 AI 분석 참고 정보 · 가짜 모델 답 · 시험용");
  await expect(page.getByText("가격 결재 도우미 · 시스템 검증 결과 및 AI 분석 참고 정보")).toBeVisible();
  // 총괄이 고른 차례, 부분마다의 근거와 읽은 시각 (AI-142 B)
  const told = page.getByRole("heading", { name: "부분별 정리" }).locator("..").getByRole("listitem");
  await expect(told).toHaveCount(2);
  await expect(told.first()).toContainText("결재 대기 요청이 1건입니다.");
  await expect(told.first()).toContainText(/근거: 가격 변경 요청 목록 · 담당 브랜드 · .+ 기준 · 일부만 읽음/);
  await expect(told.last()).toContainText(/근거: 재고 조회 · 모든 창고 · .+ 기준/);
  await page.getByText("기준 (근거 2개)").click();
  await expect(page.getByText("담당 범위가 달라 숫자를 직접 견줄 수 없습니다.")).toBeVisible();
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
  await expect(page.getByText("갈린 판단을 읽지 못했습니다.")).toBeVisible();
  await expect(page.getByText("갈린 판단을 찾지 못했습니다")).toHaveCount(0);
});

// HX-32: 도구를 부르지 않았거나 조회가 모두 실패한 도우미도 상태는 성공으로 온다. 근거가 없으면 확인된 결과처럼 보이지 않는다
const SAID = "재고는 아무 문제 없이 넉넉합니다. 지금 37장입니다.";
const unread = part("OPERATIONS_ASSISTANT", "운영 도우미", "SUCCEEDED", { ...done("", SAID), tables: [{ title: "재고", columns: ["품번", "판매 가능"], rows: [["MW26FWKN103", "37"]] }] });
const noBasis = { ...REPORT.meeting, conflicts: [], notCompared: [], basis: REPORT.meeting.basis.filter((b) => b.agent !== "운영 도우미") };
for (const [name, missingParts] of [["서버가 빠진 부분에 적음", ["운영 도우미 (조회한 자료 없음)"]], ["서버가 적지 않음", []]] as [string, string[]][])
  test(`회의실: 자료를 읽지 않은 도우미는 확인하지 못함으로 보인다: ${name}`, async ({ page }) => {
    await adminSession(page, [], ROOM);
    await fakeAi(page, "admin", [{ status: "RUNNING", children: [unread, part("PRICE_REVIEW", "가격 결재 도우미", "RUNNING")] }, { ...ok({ ...REPORT, text: "답을 모았습니다.", meeting: noBasis }, { children: [unread, CHILDREN[1]], missingParts }), status: "PARTIALLY_SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const ops = page.getByRole("listitem", { name: /운영 도우미/ }).first();
    await expect(ops.getByRole("heading"), "도는 중에는 아직 모른다").toContainText("조회 확인 중");
    await expect(page.getByText(/37/)).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "종합 보고서" })).toBeVisible();
    await expect(ops.getByRole("heading")).toHaveText(/운영 도우미\s*확인하지 못함/);
    await expect(ops).toContainText("자료를 조회하지 않았거나 조회에 실패해 답을 보이지 않습니다. 문제가 없다는 뜻이 아닙니다.");
    await expect(ops.getByText("답과 근거")).toHaveCount(0);
    for (const x of [/37/, /넉넉/, /운영 도우미\s*성공/]) await expect(page.getByText(x)).toHaveCount(0);
    const note = page.getByRole("note").filter({ hasText: "확인하지 못한 부분" });
    await expect(note).toHaveText(/^확인하지 못한 부분\s*운영 도우미 \(조회한 자료 없음\)\. 이 부분에/);
    // 읽은 도우미는 그대로
    await expect(page.getByRole("heading", { name: /가격 결재 도우미\s*성공/ })).toBeVisible();
    await expect(page.getByRole("heading", { name: "부분별 정리" }).locator("..").getByRole("listitem")).toHaveCount(1);
    await noOverflow(page);
    await shot(page, `회의실_읽지않음_${missingParts.length}`);
  });

test("회의실: 0건을 조회한 도우미는 실패가 아니다", async ({ page }) => {
  await adminSession(page, [], ROOM);
  const zero = part("OPERATIONS_ASSISTANT", "운영 도우미", "SUCCEEDED", done("", "기한이 지난 주문 상품이 없습니다."));   // 0건이면 답에 조회 시각이 없고 근거(basis)만 있다
  await fakeAi(page, "admin", [ok({ ...REPORT, text: "답을 모았습니다." }, { children: [zero, CHILDREN[1]], missingParts: [] })]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("heading", { name: /운영 도우미\s*성공/ })).toBeVisible();
  await expect(page.getByText(/확인하지 못/)).toHaveCount(0);
  await expect(page.getByRole("heading", { name: "부분별 정리" }).locator("..").getByRole("listitem")).toHaveCount(2);
});

test("회의실: 도는 중에 끝난 도우미의 답에 조회 시각이 있으면 읽은 것이다", async ({ page }) => {
  await adminSession(page, [], ROOM);
  const read = { ...CHILDREN[1], sources: [{ label: "가격 변경 요청 목록", readAt: "2026-12-25T10:00:02" }] };
  await fakeAi(page, "admin", [{ status: "RUNNING", children: [read, part("OPERATIONS_ASSISTANT", "운영 도우미", "RUNNING")] }, { status: "FAILED", failure: { code: "TIMEOUT", message: "시간이 초과되었습니다." }, children: [read, unread] }]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("heading", { name: /가격 결재 도우미\s*성공/ })).toBeVisible();
  await expect(page.getByRole("heading", { name: /운영 도우미\s*조회 여부 알 수 없음/ }), "보고서가 없으면 읽었는지 모른다. 실패라고 하지 않는다").toBeVisible();
  await expect(page.getByText("조회에 실패했다는 뜻은 아닙니다.")).toBeVisible();
  await expect(page.getByText(/넉넉/)).toHaveCount(0);
  await expect(page.getByRole("heading", { name: /가격 결재 도우미\s*성공/ })).toBeVisible();
});

// 서버가 조회 상태를 주면 다섯 상태를 다른 말로 보인다 (HX-32, STB-158). 카드, 막대, 보고서, 다시 연 화면이 같다
const READING: [string, object, string, RegExp | null][] = [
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
    const ops = { ...part("OPERATIONS_ASSISTANT", "운영 도우미", good ? "SUCCEEDED" : bad ? "FAILED" : "PARTIALLY_SUCCEEDED", done("", "그 기간의 판매를 정리했습니다.")), reading };
    await fakeAi(page, "admin", [{ ...ok({ ...REPORT, text: "답을 모았습니다." }, { children: [ops, CHILDREN[1]], missingParts: [] }), status: good ? "SUCCEEDED" : "PARTIALLY_SUCCEEDED" }]);
    await page.goto(`${ADMIN}/ai/meeting`);
    await page.getByRole("button", { name: "아침 회의" }).click();
    await page.getByRole("button", { name: "회의 시작" }).click();
    const note = page.getByRole("note").filter({ hasText: "확인하지 못한 부분" });
    const check = async () => {
      await expect(page.getByRole("heading", { name: `운영 도우미 ${want}`, exact: true })).toBeVisible();
      if (good) await expect(note).toHaveCount(0); else await expect(note).toContainText(`운영 도우미 (${want}`);
      await expect(page.getByRole("heading", { name: "부분별 정리" }).locator("..").getByRole("listitem")).toHaveCount(told ? 2 : 1);
      if (!told) await expect(page.getByText("그 기간의 판매를 정리했습니다.")).toHaveCount(0);
    };
    await check();
    if (name === "성공 0건") await expect(page.getByText("조회에 실패한 것이 아닙니다.")).toBeVisible();
    if (name === "일부 성공") await expect(note).toContainText("운영 도우미 (일부만 조회함, 재고 (볼 권한 없음))");
    await noOverflow(page);
    await shot(page, `회의실_상태_${name}`);
    await page.reload();   // 다시 열어도 같은 상태
    await check();
  });

test("회의실: 질문과 다른 기간과 매일 검증의 수를 서버가 준 대로 적는다", async ({ page }) => {
  await adminSession(page, [], ROOM);
  const meeting = { ...REPORT.meeting, asked: { label: "최근 7일", from: "2026-12-19", to: "2026-12-25", matched: false }, systemCheck: { finished: false, jobCnt: 11, doneCnt: 9, violatedCnt: 0, unverifiedCnt: 2, readAt: "2026-12-25T10:00:00" } };
  await fakeAi(page, "admin", [ok({ ...REPORT, meeting }, MEETING)]);
  await page.goto(`${ADMIN}/ai/meeting`);
  await page.getByRole("button", { name: "아침 회의" }).click();
  await page.getByRole("button", { name: "회의 시작" }).click();
  await expect(page.getByRole("note").filter({ hasText: "조회 기간이 질문과 다릅니다" })).toContainText("최근 7일 (2026-12-19 ~ 2026-12-25)");
  await expect(page.getByText("매일 검증 대상 검사 작업 11개 중 9개만 끝남 · 위반이 나온 검사 0개 · 확인하지 못한 검사 2개")).toBeVisible();
  await noOverflow(page);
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
