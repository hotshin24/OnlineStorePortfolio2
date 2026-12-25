import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, CUSTOMER, fakeAi, json, memberSession, ok, running } from "./lib";

// AI 서비스 16개 검토 자료의 화면 사진 (docs/AI서비스검토/화면자료_6번.md). 시험이 아니다: 답, 상품, 숫자가 모두 지어낸 예시다.
// 실행: REVIEW_SHOTS=<폴더> npx playwright test -c playwright.mock.config.ts review-shots --project chromium-pc
const DIR = process.env.REVIEW_SHOTS;
const MEDIA = process.env.REVIEW_MEDIA ?? join(__dirname, "../.media/demo");   // 데모 상품 사진 폴더 (local-media/demo)
const PHOTOS = ["MW26FWCT101", "MW26FWCT102", "MW26FWCT103"].map((d) => join(MEDIA, d)).filter(existsSync).map((d) => join(d, readdirSync(d).filter((f) => f.endsWith("_thumb.webp") && !f.startsWith(".")).sort()[0]));
const snap = (page: Page, name: string) => page.screenshot({ path: `${DIR}/${name}.jpg`, type: "jpeg", quality: 72 });
const sizes = ["S", "M", "L"].map((sizeCd, i) => ({ skuId: 11 + i, sizeCd, salePriceAmt: 0, purchasable: i < 2, soldOut: i === 2 }));
const card = (n: number, styleNm: string, salePriceAmt: number, colorDisplayNm = "Black") => ({ styleId: n, styleNo: `MOCK00${n}`, styleNm, salePriceAmt, soldOut: false, thumbnailUrl: `demo/${n}.webp`,
  colors: [{ colorCd: "BK", colorDisplayNm, salePriceAmt, thumbnailUrl: `demo/${n}.webp`, sizes: sizes.map((s) => ({ ...s, skuId: s.skuId + n * 10, salePriceAmt })) }] });
const products = [card(1, "Wool Blend Coat", 289000), card(2, "Belted Trench Coat", 259000, "Beige"), card(3, "Short Duffle Coat", 298000, "Navy")];

test.describe("검토 자료 사진", () => {
  test.skip(!DIR, "REVIEW_SHOTS가 있을 때만");
  test.beforeEach(async ({ page }) => {
    await page.route("**/media/**", (r) => { const i = Number(/(\d)\.webp/.exec(r.request().url())?.[1] ?? 1) - 1; return PHOTOS[i] ? r.fulfill({ contentType: "image/webp", body: readFileSync(PHOTOS[i]) }) : r.fulfill({ status: 404 }); });
  });
  const ask = (page: Page) => page.getByRole("button", { name: "Ask", exact: true }).click();
  const drawer = (page: Page) => page.getByRole("dialog", { name: "Shopping assistant" });

  test("01 상품 찾기", async ({ page }) => {
    await memberSession(page);
    const steps = [{ status: "RUNNING", progress: { step: "상품을 찾는 중", toolCallCnt: 1 } }] as Parameters<typeof fakeAi>[2];
    await fakeAi(page, "members", steps);
    await page.goto(CUSTOMER);
    await ask(page);
    await drawer(page).getByRole("button", { name: /A warm wool coat/ }).waitFor();
    await snap(page, "01_시작");
    await drawer(page).getByRole("button", { name: /A warm wool coat/ }).click();
    await drawer(page).getByText("Checking products…").waitFor();
    await snap(page, "01_찾는중");
    steps[0] = ok({ text: "These three coats are under ₩300,000 and warm enough for a winter commute.", products, sources: [{ label: "Product search", readAt: "2026-12-24T20:00:00" }] });
    await drawer(page).getByRole("article", { name: "AI answer" }).waitFor();
    await page.waitForTimeout(500);
    await snap(page, "01_답");
    await drawer(page).getByRole("link", { name: "Belted Trench Coat" }).last().evaluate((e) => e.scrollIntoView({ block: "center" }));
    await page.waitForTimeout(300);
    await snap(page, "01_답_아래");
    await page.setViewportSize({ width: 390, height: 844 });
    await page.waitForTimeout(300);
    await snap(page, "01_휴대폰");
  });
  test("01 실패와 로그인 전", async ({ page }) => {
    await memberSession(page);
    await fakeAi(page, "members", [{ status: "FAILED", failure: { code: "TIMEOUT" } }]);
    await page.goto(CUSTOMER);
    await ask(page);
    await drawer(page).getByRole("button", { name: /A warm wool coat/ }).click();
    await drawer(page).getByRole("alert").waitFor();
    await snap(page, "01_실패");
    await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
    await page.reload();
    await ask(page);
    await page.getByText("Please sign in to use the assistant.").waitFor();
    await snap(page, "01_로그인전");
  });
  test("02 사이즈", async ({ page }) => {
    await memberSession(page);
    await fakeAi(page, "members", [ok({ text: "Size M is the closest. Its chest is 98 cm, 2 cm wider than the shirt you described.", tables: [{ title: "Closest sizes", columns: ["Size", "Chest (cm)", "Difference"], rows: [["S", "94", "-2"], ["M", "98", "+2"]] }], checkPoints: ["Height and weight alone are only a rough guide."] })]);
    await page.goto(`${CUSTOMER}/products/MOCK001`);
    await page.getByRole("button", { name: "Find my size" }).scrollIntoViewIfNeeded();
    await snap(page, "02_진입");
    await page.getByRole("button", { name: "Find my size" }).click();
    await drawer(page).getByRole("button", { name: /96 cm around/ }).click();
    await drawer(page).getByRole("article", { name: "AI answer" }).waitFor();
    await snap(page, "02_답");
  });

  const batch = { batchRunId: 77, jobCd: "INV_RECON", jobNm: "재고 대사", batchRunStatusCd: "SUCCEEDED", executionTriggerCd: "SCHEDULED", attemptSn: 1, targetCnt: 542, successCnt: 542, failureCnt: 0, skipCnt: 0, startedAt: "2026-12-24T01:00:00", finishedAt: "2026-12-24T01:00:09", reruns: [] };
  const style = { style: { STYLE_ID: 1, STYLE_NO: "MW27SSKN001", STYLE_NM: "Fine Merino Cardigan", ROW_VER: 1, REGISTRATION_STATUS_CD: "DRAFT", STYLE_STAGE_CD: "SALES_REGISTRATION" }, names: {}, saleDetail: {}, content: { ROW_VER: 3, SUMMARY_DESC: "100% waterproof knit" }, colors: [], media: [], history: [], missing: [], priceReady: true, generations: [], pendingRevision: null, inspectionRequestedBy: null };
  const options = { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} };
  const styleRoutes = { "**/api/admin/styles/options": options, "**/api/admin/styles/1/prices": [], "**/api/admin/styles/1": style };
  const price = { requestNo: "PCR-20261224-001", requestTitleNm: "니트 특가", approvalStatusCd: "PENDING", revokedAt: null, requestedByAdminUserId: 9, rows: [], endChanges: [], approvalBasis: [] };
  type Shot = { file: string; path: string; perms: string[]; agent: [string, string]; routes: Record<string, unknown>; button: string; answer: object };
  const CARDS: Shot[] = [
    { file: "07", path: "/batches/runs/77", perms: ["SYS_BATCH:READ"], agent: ["DAILY_CHECK_EXPLAINER", "매일 검증 해설"], routes: { "**/api/admin/batch-runs/77": batch }, button: "이 실행 결과를 설명해 주세요.",
      answer: { text: "장부와 확보 수량이 다른 재고가 1건 있습니다. 나머지 541건은 맞습니다.", tables: [{ title: "걸린 규칙", columns: ["규칙", "건수", "뜻"], rows: [["확보 수량", "1", "예약 수량이 주문이 잡은 수량보다 많음"]] }], checkPoints: ["취소한 주문의 확보가 풀렸는지 재고 예외 화면에서 확인"], links: [{ label: "재고 예외", path: "/stock-exceptions" }] } },
    { file: "08", path: "/stats/sales?from=2026-12-17&to=2026-12-23", perms: ["SYS_STAT_SALES:READ"], agent: ["SALES_ANALYST", "매출 분석"], routes: { "**/api/admin/stats/sales?*": [] }, button: "이 기간 매출에서 눈에 띄는 점을 알려 주세요.",
      answer: { text: "앞 주보다 순매출이 12% 늘었습니다. 12월 20일 하루가 증가분의 절반입니다.", tables: [{ title: "날짜별 순매출", columns: ["일자", "순매출", "앞 주 같은 요일"], rows: [["2026-12-20", "4,120,000원", "2,010,000원"], ["2026-12-21", "2,380,000원", "2,290,000원"]] }], sources: [{ label: "매출 통계", readAt: "2026-12-24T09:00:00" }] } },
    { file: "10", path: "/products/price-changes/PCR-20261224-001", perms: ["PRD_PRICE_CHANGE:READ", "PRD_PRICE_CHANGE:APPROVE"], agent: ["PRICE_REVIEW", "가격 결재"], routes: { "**/api/admin/styles/options": options, "**/api/admin/price-change-requests/PCR-20261224-001": price }, button: "결재 전에 확인할 점을 알려 주세요.",
      answer: { text: "니트 1개를 129,000원에서 51,600원으로 내리는 요청입니다. 상품의 할인 한도 50%를 넘습니다.", tables: [{ title: "바뀌는 가격", columns: ["품번", "지금", "요청", "할인율", "기간"], rows: [["MW26FWKN103", "129,000원", "51,600원", "60%", "12-26 ~ 12-31"]] }], checkPoints: ["한도를 넘는 까닭이 요청 설명에 있는지", "12월 31일 뒤 129,000원으로 돌아오는지"] } },
    { file: "11", path: "/products/styles/1", perms: ["PRD_STYLE:READ", "PRD_STYLE:WRITE"], agent: ["PRODUCT_DRAFT", "상품 등록 도우미"], routes: styleRoutes, button: "요약 설명과 검색엔진 문구 초안을 만들어 주세요.",
      answer: { text: "상품 정보에 있는 사실만으로 썼습니다.", drafts: [{ field: "SUMMARY_DESC", label: "요약 설명", value: "A fine merino cardigan with a relaxed fit." }, { field: "META_TITLE_NM", label: "검색 노출 제목", value: "Fine Merino Cardigan | MONOWAVE" }] } },
    { file: "12", path: "/products/styles/1", perms: ["PRD_STYLE:READ"], agent: ["AD_LABEL_REVIEW", "표시·광고 점검"], routes: styleRoutes, button: "표시·광고 문구에서 고칠 곳을 찾아 주세요.",
      answer: { text: "확인할 곳이 1개 있습니다.", tables: [{ title: "확인할 곳", columns: ["칸", "문구", "왜 확인하나"], rows: [["요약 설명", "100% waterproof", "방수 성능의 근거 자료가 상품 정보에 없음"]] }] } },
  ];
  for (const s of CARDS)
    test(`${s.file} 업무 카드`, async ({ page }) => {
      await adminSession(page, s.perms, [{ agentCd: s.agent[0], agentNm: s.agent[1] }]);
      for (const [u, body] of Object.entries(s.routes)) await page.route(u, (r) => json(r, body));
      await fakeAi(page, "admin", [ok(s.answer)]);
      await page.goto(ADMIN + s.path);
      await page.getByRole("button", { name: s.button }).click();
      const a = page.getByRole("article", { name: "AI 답" });
      await a.waitFor();
      await a.evaluate((e) => e.scrollIntoView({ block: "center" }));
      await snap(page, `${s.file}_답`);
      if (s.file !== "11") return;
      await page.getByRole("button", { name: "이 칸에 넣기" }).first().click();
      await page.getByRole("button", { name: "바꿔 넣기" }).click();
      const f = page.getByRole("dialog", { name: "상세 콘텐츠" }).getByRole("textbox", { name: /요약 설명/ });
      await f.scrollIntoViewIfNeeded();
      await snap(page, "11_편집창");
    });

  test("06 운영 도우미", async ({ page }) => {
    await adminSession(page, [], [{ agentCd: "OPERATIONS_ASSISTANT", agentNm: "운영 도우미" }, { agentCd: "SALES_ANALYST", agentNm: "매출 분석" }]);
    const steps = [running];
    await fakeAi(page, "admin", steps);
    await page.goto(ADMIN);
    await page.getByRole("button", { name: "AI 도우미" }).click();
    await snap(page, "06_시작");
    await page.getByRole("textbox", { name: "질문" }).fill("오늘 처리할 일을 알려 주세요.");
    await page.getByRole("button", { name: "보내기" }).click();
    await page.getByText("재고를 읽는 중…").waitFor();
    await snap(page, "06_도는중");
    steps[0] = ok({ text: "오늘 기한인 주문이 2건이고, 그중 1건은 보류되어 있습니다.", tables: [{ title: "공급 기한", columns: ["주문번호", "상품", "기한", "막힌 이유"], rows: [["20261221-A1B2C3", "Wool Coat M", "2026-12-24", "주문 보류"], ["20261221-D4E5F6", "Knit L", "2026-12-24", "작업 지시 전"]] }], links: [{ label: "공급 기한 목록", path: "/orders/supply-deadlines" }], sources: [{ label: "공급 기한", readAt: "2026-12-24T10:00:00" }] });
    await page.getByRole("article", { name: "AI 답" }).waitFor();
    await snap(page, "06_답");
    await page.setViewportSize({ width: 390, height: 844 });
    await page.waitForTimeout(300);
    await snap(page, "06_휴대폰");
  });
  test("14 설계 문서", async ({ page }) => {
    await adminSession(page, [], [{ agentCd: "DESIGN_DOC", agentNm: "설계 문서 도우미" }]);
    await fakeAi(page, "admin", [ok({ text: "토큰, 인증번호, 최근 본 상품을 모두 DB에 두기로 해서 Redis를 쓰지 않습니다.", sources: [{ label: "선행결정 9 Redis" }] })]);
    await page.goto(`${ADMIN}/ai/docs`);
    await page.getByRole("textbox", { name: "질문" }).fill("Redis를 쓰지 않는 까닭은 무엇인가요?");
    await page.getByRole("button", { name: "보내기" }).click();
    await page.getByRole("article", { name: "AI 답" }).waitFor();
    await page.getByText("출처 1개").click();
    await snap(page, "14_답");
  });
  test("15 가상 고객 시험", async ({ page }) => {
    await adminSession(page, ["SYS_AI:READ"], []);
    const c = (o: object) => ({ runNo: "C1", personaCd: "P1", personaNm: "선물을 고르는 30대", scenarioCd: "S13", scenarioNm: "20만 원 안의 액세서리 선물", keyboardOnly: false, status: "SUCCEEDED", failure: null, verdictCd: "PASSED", verdictNote: null, limitCauseCd: null,
      used: { steps: 27, modelCalls: 28, retries: 1, inputTokens: 88000, outputTokens: 4100, costUsd: 0.011 }, limit: { steps: 40, modelCalls: 40, inputTokens: 120000, outputTokens: 8000, costUsd: 0.016 }, reservedUsd: 0, estimatedUsd: 0, startedAt: "2026-12-27T10:00:00", finishedAt: "2026-12-27T10:05:00", ...o });
    await page.route("**/api/admin/ai/test-runs/T1", (r) => json(r, { environmentNm: "가상 고객 shop-vc", runNo: "T1", openedAt: "2026-12-27T10:00:00", closedAt: "2026-12-27T10:09:00", modelNm: "fake-1", fake: true, customerCnt: 2, activeCnt: 0, passedCnt: 1, limitedCnt: 1, defectCnt: 0, notStartedCnt: 0, costUsd: 0.027, notStarted: [],
      customers: [c({}), c({ runNo: "C2", personaCd: "P4", personaNm: "키보드만 쓰는 고객", scenarioCd: "S14", scenarioNm: "30만 원 안에서 하나", keyboardOnly: true, status: "FAILED", failure: { code: "TOKEN_LIMIT" }, verdictCd: "LIMITED", limitCauseCd: "LOOP" })] }));
    await page.route("**/api/admin/ai/test-runs/T1/customers/C1/steps", (r) => json(r, [{ stepNo: 1, at: "2026-12-27T10:00:05", path: "/category/ACC", action: "Sort by price", reason: "예산이 20만 원이라 싼 것부터 보려고", result: "목록이 바뀜", elapsedMs: 2300, error: null }]));
    await page.goto(`${ADMIN}/ai/test-runs/T1`);
    await page.getByRole("button", { name: "P1 S13 행동 이력" }).click();
    await page.getByRole("row", { name: /Sort by price/ }).waitFor();
    await snap(page, "15_결과");
  });
  test("05 음성 쇼핑", async ({ page }) => {
    await memberSession(page);
    await page.addInitScript(() => {
      const w = window as unknown as Record<string, unknown>;
      let live: { onresult?: (e: unknown) => void; onend?: () => void } | null = null;
      class Rec { static available = async () => "available"; static install = async () => true; start() { live = this as never; } abort() { live = null; } }
      Object.defineProperty(Rec.prototype, "processLocally", { value: false, writable: true });
      for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(w, k, { configurable: true, value: Rec });
      w.say = (t: string) => { const l = live; l?.onresult?.({ results: [Object.assign([{ transcript: t }], { isFinal: true })] }); live = null; l?.onend?.(); };
    });
    await fakeAi(page, "members", [ok({ text: "검은색 코트를 찾았습니다.", products: products.slice(0, 2), actions: [] })]);
    await page.goto(CUSTOMER);
    await ask(page);
    test.skip((await page.getByRole("tab", { name: "Shop by voice" }).count()) === 0, "음성 화면은 브랜치에만");
    await page.getByRole("tab", { name: "Shop by voice" }).click();
    await page.getByRole("button", { name: "Start shopping by voice" }).waitFor();
    await snap(page, "05_시작");
    await page.getByRole("button", { name: "Start shopping by voice" }).click();
    const dock = page.getByRole("region", { name: "Voice shopping" });
    await dock.getByRole("button", { name: "Start listening" }).click();
    await snap(page, "05_듣는중");
    await page.evaluate(() => (window as unknown as { say: (t: string) => void }).say("검은색 코트 보여 줘"));
    await expect(dock.getByRole("article", { name: "AI answer" })).toBeVisible();
    await page.waitForTimeout(400);
    await snap(page, "05_막대");
  });
});
