import { evidencePhoto } from "../evidence";
import { seedAccessReason } from "../lib/accessReason.mjs";
import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, fakeAi, json, ok, running } from "./lib";

const ask = async (page: import("@playwright/test").Page, q = "막힌 출고가 있나요?") => {
  await page.getByRole("textbox", { name: "질문" }).fill(q);
  await page.getByRole("button", { name: "보내기" }).click();
};
const open = async (page: import("@playwright/test").Page) => {
  await page.goto(ADMIN);
  await page.getByRole("button", { name: "AI 도우미" }).click();
};

test("도우미가 없거나 백엔드가 없으면 단추가 없다", async ({ page }) => {
  await adminSession(page, [], [], 404);
  await page.goto(ADMIN);
  await expect(page.getByRole("button", { name: "로그아웃" })).toBeVisible();
  await expect(page.getByRole("button", { name: "AI 도우미" })).toHaveCount(0);
  await page.goto(`${ADMIN}/ai/docs`);
  await expect(page.getByRole("alert")).toContainText("이 서버에는 AI 도우미 목록이 연결되어 있지 않습니다.");
  await expect(page.getByRole("textbox", { name: "질문" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "다시 읽기" })).toBeVisible();
});

test("진행 단계는 서버 값 그대로, 답은 표·안전한 링크·출처로 보이고 조회를 멈춘다", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [running, running, ok({
    text: "<img src=x onerror=alert(1)> 1건입니다.", tables: [{ columns: ["출고", "상태"], rows: [["S1", "보류"]] }],
    links: [{ label: "출고 목록", path: "/shipments?holdOnly=true" }, { label: "나쁜 링크", path: "https://evil.test" }, { label: "나쁜 링크2", path: "//evil.test" }],
    sources: [{ label: "출고 조회", readAt: "2026-12-24T16:00:00" }, { label: "재고 조회", readAt: "2026-12-24T16:02:10" }, { label: "규칙" }], checkPoints: ["보류 사유"], fake: true })]);
  await open(page);
  await ask(page);
  await expect(page.getByRole("status").filter({ hasText: "재고를 읽는 중… (자료 2번 조회)" })).toBeVisible();
  const answer = page.getByRole("article", { name: "AI 답" });
  await expect(answer).toContainText("테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답");
  await expect(answer.getByText("12-24 16:00부터 12-24 16:02 사이에 조회한 자료로 답했습니다. 그 뒤에 바뀐 내용은 들어 있지 않습니다."), "출처를 펼치지 않아도 보인다 (HX-54)").toBeVisible();
  await expect(answer).toContainText("<img src=x");   // 글자로만
  await expect(answer.locator("img")).toHaveCount(0);
  await expect(answer.getByRole("link", { name: "출고 목록" })).toHaveAttribute("href", "/shipments?holdOnly=true");
  await expect(answer).not.toContainText("나쁜 링크");
  await expect(answer).not.toContainText("깨진 줄");
  const n = log.gets;
  await page.waitForTimeout(2500);
  expect(log.gets).toBe(n);
});

test("답 표의 시각은 분까지 한 모양, 참·거짓은 예·아니오, 제목 없는 표에도 이름이 있다", async ({ page }) => {
  await adminSession(page, []);
  await fakeAi(page, "admin", [ok({ text: "표 둘", tables: [
    { columns: ["읽은 시각", "마감", "지남", "비고"], rows: [["2026-12-24T18:11:23.123456", "2026-12-24T13:05", "true", "-"], ["2026-12-24T18:11:23+09:00", "2026-12-24", false, "true 아님"]] },
    { title: "제목 있음", columns: ["칸"], rows: [["값"]] }] })]);
  await open(page);
  await ask(page);
  await expect(page.getByRole("table", { name: "답의 표 1" })).toBeVisible();
  const cells = await page.getByRole("table", { name: "답의 표 1" }).locator("tbody tr").evaluateAll((rs) => rs.map((r) => [...r.children].map((c) => c.textContent)));
  expect(cells).toEqual([["2026-12-24 18:11", "2026-12-24 13:05", "예", "-"], ["2026-12-24T18:11:23+09:00", "2026-12-24", "아니오", "true 아님"]]);
  await expect(page.getByRole("table", { name: "제목 있음" })).toBeVisible();
});

test("답 표: 금액에만 쉼표를 넣고 번호는 그대로, 날짜와 숫자는 좁은 화면에서도 한 줄이다", async ({ page }) => {
  await adminSession(page, []);
  await fakeAi(page, "admin", [ok({ text: "표", tables: [{ columns: ["일자", "순매출", "취소·환불", "실행 번호", "상품명"], rows: [["2026-12-17", "3003200", "-1568600", "12345", "Curved Hem Cropped Biker Jacket"]] }] })]);
  await open(page);
  await ask(page);
  const cells = page.getByRole("table", { name: "답의 표 1" }).locator("tbody td");
  await expect(cells).toHaveText(["2026-12-17", "3,003,200", "-1,568,600", "12345", "Curved Hem Cropped Biker Jacket"]);
  for (const i of [0, 1, 2, 3]) expect(await cells.nth(i).evaluate((e) => { const r = document.createRange(); r.selectNodeContents(e); return r.getClientRects().length; })).toBe(1);
});

test("서버가 잠시 답하지 않으면 그렇다고 알리고, 돌아오면 저절로 이어진다. 로그인이 풀린 것과 구분한다", async ({ page }) => {
  await adminSession(page, []);
  let down = true;
  await page.route("**/api/admin/me", (r) => (down ? r.fulfill({ status: 502, body: "" }) : r.fallback()));
  await page.goto(ADMIN);
  await expect(page.getByRole("heading", { name: "서버가 답하지 않습니다" })).toBeVisible();
  await page.getByRole("button", { name: "다시 시도" }).click();
  await expect(page.getByRole("heading", { name: "서버가 답하지 않습니다" })).toBeVisible();
  down = false;
  await expect(page.getByRole("heading", { name: /안녕하세요/ })).toBeVisible({ timeout: 12_000 });
  await page.route("**/api/admin/me", (r) => r.fulfill({ status: 401, contentType: "application/json", body: '{"code":"UNAUTHORIZED"}' }));
  await page.goto(ADMIN);
  await expect(page).toHaveURL(/\/login/);
});

test("키보드: Enter로 보내고 두 번 눌러도 한 번만 접수, Esc로 닫으면 단추로 초점", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [running]);
  await open(page);
  const box = page.getByRole("textbox", { name: "질문" });
  await box.fill("재고 알려 주세요");
  await box.press("Shift+Enter");
  expect(log.starts).toHaveLength(0);
  await box.press("Enter");
  await box.press("Enter");
  await expect(page.getByRole("button", { name: "답하는 중…" })).toBeDisabled();
  await box.fill("또 질문");
  await box.press("Enter");
  expect(log.starts).toHaveLength(1);
  await box.press("Escape");
  await expect(page.locator("#ai-panel")).toHaveCount(0);
  await expect(page.getByRole("button", { name: "AI 도우미" })).toBeFocused();
});

test("취소: 서버가 취소로 바꾼 뒤에 취소로 보인다", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [running]);
  await open(page);
  await ask(page);
  await page.getByRole("status").getByRole("button", { name: "취소" }).click();
  await expect(page.getByText("취소했습니다.")).toBeVisible();
  expect(log.cancels).toBe(1);
});

test("접수 응답이 끊기면 같은 요청 키, 409와 실패한 실행은 새 키", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [{ status: "FAILED", failure: { code: "TIMEOUT", message: "x" } }], async (n, route) => {
    if (n === 1) return route.abort().then(() => true);
    if (n === 2) return json(route, { code: "X" }, 409).then(() => true);
    return false;
  });
  await open(page);
  await ask(page);
  await page.getByRole("alert").getByRole("button", { name: "다시 시도" }).click();
  await expect(page.getByText("오래된 요청입니다.")).toBeVisible();
  await page.getByRole("alert").getByRole("button", { name: "다시 시도" }).click();
  await expect(page.getByText("시간이 오래 걸려 멈췄습니다.")).toBeVisible();
  await page.getByRole("button", { name: "다시 묻기" }).click();
  await expect.poll(() => log.starts.length).toBe(4);
  const k = log.starts.map((s) => s.key);
  expect(k[1]).toBe(k[0]);
  expect(new Set(k).size).toBe(3);
});

for (const [status, text, retry] of [[403, "이 도우미를 쓸 권한이 없습니다.", false], [429, "지금 이용이 많습니다.", true], [503, "지금은 AI 도우미를 쓸 수 없습니다.", true]] as const)
  test(`접수 거절 ${status}`, async ({ page }) => {
    await adminSession(page, []);
    await fakeAi(page, "admin", [running], async (_n, route) => json(route, {}, status).then(() => true));
    await open(page);
    await ask(page);
    await expect(page.getByRole("alert")).toContainText(text);
    await expect(page.getByRole("alert").getByRole("button")).toHaveCount(retry ? 1 : 0);
  });

test("잘못된 형식의 답은 성공으로 보이지 않고, 일부 성공은 빠진 부분을 알린다", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [ok({ html: "<b>x</b>" })]);
  await open(page);
  await ask(page);
  await expect(page.getByText("답의 형식이 잘못되어")).toBeVisible();
  await expect(page.getByRole("article", { name: "AI 답" })).toHaveCount(0);
  expect(log.starts).toHaveLength(1);
  // 글이 있어도 표가 깨졌으면 줄을 빼고 보이지 않는다
  for (const t of [{ columns: ["출고"], rows: [["S1"], ["S2", "남는 칸"]] }, { columns: [{ key: "a" }], rows: [] }, { columns: ["출고"], rows: [[{ a: 1 }]] }]) {
    await fakeAi(page, "admin", [ok({ text: "2건입니다.", tables: [t] })]);
    await page.getByRole("button", { name: "다시 묻기" }).last().click();
    await expect(page.getByText("답의 형식이 잘못되어").last()).toBeVisible();
    await expect(page.getByRole("article", { name: "AI 답" })).toHaveCount(0);
  }
  await fakeAi(page, "admin", [{ status: "PARTIALLY_SUCCEEDED", answer: { text: "반만 답함" }, missingParts: ["부산 창고 재고"] }]);
  await page.getByRole("button", { name: "다시 묻기" }).last().click();
  await expect(page.getByRole("article", { name: "AI 답" })).toContainText("부산 창고 재고");
});

test("새로고침하면 같은 실행을 이어 본다", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [running, running, running, running, ok({ text: "끝났습니다." }, { question: "막힌 출고가 있나요?" })]);
  await open(page);
  await ask(page);
  await expect(page.getByRole("status").filter({ hasText: "재고를 읽는 중" })).toBeVisible();
  expect(await page.evaluate(() => JSON.stringify(sessionStorage))).not.toContain("막힌 출고");   // 실행 번호를 받은 뒤에는 질문을 브라우저에 두지 않음
  await page.reload();
  await page.getByRole("button", { name: "AI 도우미" }).click();
  await expect(page.getByText("끝났습니다.")).toBeVisible({ timeout: 15_000 });
  await expect(page.getByText("막힌 출고가 있나요?")).toBeVisible();
  expect(log.starts).toHaveLength(1);
});

test("화면이 가로로 넘치지 않는다", async ({ page }) => {
  await adminSession(page, []);
  await fakeAi(page, "admin", [ok({ text: "긴낱말".repeat(60), tables: [{ columns: Array(12).fill("열 이름"), rows: [Array(12).fill("값값값값")] }] })]);
  await open(page);
  await ask(page);
  await expect(page.getByRole("article", { name: "AI 답" })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  const p = page.locator("#ai-panel");
  expect(await p.evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0);
});

// 당일 출고 마감 (IM-1008 A): 시각·시간은 응답 값 그대로
for (const [name, cutoff, home] of [
  ["마감 전", { time: "15:30", shipmentWorkDay: true, passed: false }, "당일 출고 15:30 마감 전"],
  ["쉬는 날", { time: "15:30", shipmentWorkDay: false, passed: false }, "오늘은 출고 쉬는 날"],
  ["마감 뒤", { time: "15:30", shipmentWorkDay: true, passed: true }, "당일 마감 넘김 7건"],
] as const)
  test(`출고 마감 ${name}`, async ({ page }) => {
    await adminSession(page, ["DLV_SHIPMENT:READ"], []);
    await seedAccessReason(page, 1, "ORDER_DELIVERY");
    await page.route("**/api/admin/shipments/stall-counts", (r) => json(r, { cancelStalledCnt: 0, dispatchStalledCnt: 0, cancelStalledHours: 5, dispatchStalledHours: 30, cutoffMissedCnt: 7, cutoff, dueSoonHours: 36 }));
    await page.goto(ADMIN);
    await expect(page.getByText(home)).toBeVisible();
    await expect(page.getByText("이천 출고 센터, 부산 보관 센터")).toBeVisible();   // 담당 창고 이름 (원래 정상)
    let asked = "";
    await page.route("**/api/admin/shipments?*", (r) => ((asked = r.request().url()), json(r, { page: 1, size: 50, totalCnt: 0, items: [] })));
    await page.goto(`${ADMIN}/shipments`);
    await expect(page.getByText("기한 임박 (36시간 안)")).toBeVisible();
    await expect(page.getByText("취소 확인 지연 (요청 후 5시간)")).toBeVisible();
    await page.getByLabel("당일 마감 넘김 (15:30)").check();
    await page.getByRole("button", { name: "검색", exact: true }).click();
    await expect.poll(() => asked).toContain("cutoffMissed=true");
  });

test("배치 해설 카드: 대상 번호를 함께 보내고 처리 단추는 두지 않는다", async ({ page }) => {
  await adminSession(page, ["SYS_BATCH:READ"], [{ agentCd: "DAILY_CHECK_EXPLAINER", agentNm: "매일 검증 해설" }]);
  await page.route("**/api/admin/batch-runs/77", (r) => json(r, { batchRunId: 77, jobCd: "INV_RECON", batchRunStatusCd: "SUCCEEDED", executionTriggerCd: "SCHEDULED", attemptSn: 1, targetCnt: 1, successCnt: 1, failureCnt: 0, skipCnt: 0, reruns: [] }));
  const log = await fakeAi(page, "admin", [ok({ text: "위반 1건" })]);
  await page.goto(`${ADMIN}/batches/runs/77`);
  await page.getByRole("button", { name: "이 실행 결과를 설명해 주세요." }).click();
  await expect(page.getByRole("article", { name: "AI 답" })).toContainText("AI 제안 · 확정 전");
  expect(log.starts[0].body).toMatchObject({ agentCd: "DAILY_CHECK_EXPLAINER", context: { screenCd: "BATCH_RUN", targetNo: "77" } });
});

test("상품 초안: 칸에 넣어도 저장을 누르기 전에는 아무것도 보내지 않는다", async ({ page }) => {
  await adminSession(page, ["PRD_STYLE:READ", "PRD_STYLE:WRITE"], [{ agentCd: "PRODUCT_DRAFT", agentNm: "상품 등록 도우미" }]);
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }));
  await page.route("**/api/admin/styles/1/prices", (r) => json(r, []));
  await page.route("**/api/admin/styles/1", (r) => json(r, { style: { STYLE_ID: 1, STYLE_NO: "MOCK001", STYLE_NM: "코트", ROW_VER: 1, REGISTRATION_STATUS_CD: "DRAFT", STYLE_STAGE_CD: "SALES_REGISTRATION" }, names: {}, saleDetail: {}, content: { ROW_VER: 3, SUMMARY_DESC: "예전 설명" }, colors: [], media: [], history: [], missing: [], priceReady: true, generations: [], pendingRevision: null, inspectionRequestedBy: null }));
  await fakeAi(page, "admin", [ok({ drafts: [{ field: "summaryDesc", label: "요약 설명", value: "가벼운 울 코트", toCheck: ["cashmere", "waterproof"] }] })]);
  const writes: string[] = [];
  let saved: Record<string, unknown> | undefined;
  await page.route("**/api/admin/styles/1/content", (r) => ((saved = r.request().postDataJSON()), json(r, { id: 1, rowVer: 4 })));
  page.on("request", (r) => { if (r.method() !== "GET" && !r.url().includes("/ai/")) writes.push(r.url()); });
  await page.goto(`${ADMIN}/products/styles/1`);
  await page.getByRole("button", { name: "요약 설명과 검색엔진 문구 초안을 만들어 주세요." }).click();
  await expect(page.getByRole("article", { name: "AI 답" })).toContainText("확인 필요: cashmere, waterproof");
  await page.getByRole("button", { name: "이 칸에 넣기" }).click();
  await expect(page.getByText("이미 적어 둔 글이 있습니다.")).toBeVisible();
  await page.getByRole("button", { name: "바꿔 넣기" }).click();
  const d = page.getByRole("dialog", { name: "상세 콘텐츠" });
  await expect(d.getByRole("textbox", { name: "요약 설명 · AI 제안 (확정 전)" })).toHaveValue("가벼운 울 코트");
  await d.getByRole("button", { name: "취소" }).click();
  await expect(page.getByText("예전 설명")).toBeVisible();
  expect(writes).toEqual([]);
  await page.getByRole("button", { name: "이 칸에 넣기" }).click();
  await page.getByRole("button", { name: "바꿔 넣기" }).click();
  await d.getByRole("button", { name: "저장" }).click();
  await expect.poll(() => saved?.summaryDesc).toBe("가벼운 울 코트");
  expect(writes).toHaveLength(1);
});

test("상세 콘텐츠: 디자이너 노트와 스타일링 팁은 DB 칸 길이(667자)까지만 들어가고, 넘으면 알린다 (STB-46)", async ({ page }) => {
  await adminSession(page, ["PRD_STYLE:READ", "PRD_STYLE:WRITE"], []);
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }));
  await page.route("**/api/admin/styles/1/prices", (r) => json(r, []));
  await page.route("**/api/admin/styles/1", (r) => json(r, { style: { STYLE_ID: 1, STYLE_NO: "MOCK001", STYLE_NM: "코트", ROW_VER: 1, REGISTRATION_STATUS_CD: "DRAFT", STYLE_STAGE_CD: "SALES_REGISTRATION" }, names: {}, saleDetail: {}, content: { ROW_VER: 3 }, colors: [], media: [], history: [], missing: [], priceReady: true, generations: [], pendingRevision: null, inspectionRequestedBy: null }));
  let saved: Record<string, unknown> | undefined;
  await page.route("**/api/admin/styles/1/content", (r) => ((saved = r.request().postDataJSON()), json(r, { id: 1, rowVer: 4 })));
  await page.goto(`${ADMIN}/products/styles/1`);
  await page.getByRole("region", { name: "상세 콘텐츠" }).getByRole("button", { name: "편집" }).click();
  const d = page.getByRole("dialog", { name: "상세 콘텐츠" });
  const limit = d.getByText("최대 667자까지 적을 수 있습니다.");
  for (const [i, name] of ["디자이너 노트", "스타일링 팁"].entries()) {
    const box = d.getByRole("textbox", { name, exact: true });
    await box.fill("가".repeat(666));
    await expect(limit).toHaveCount(i);
    await box.press("End");
    await box.pressSequentially("나다");   // 667번째는 들어가고 668번째는 들어가지 않는다
    await expect(box).toHaveValue("가".repeat(666) + "나");
    await expect(limit).toHaveCount(i + 1);
  }
  await d.getByRole("button", { name: "저장" }).click();
  await expect.poll(() => [String(saved?.designerNoteCn).length, String(saved?.stylingTipCn).length]).toEqual([667, 667]);
});

test("150초가 지나도 끝나지 않으면 자동 조회를 멈추고, 손으로 이어 확인한다", async ({ page }) => {
  await page.clock.install();
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [running]);
  await open(page);
  await ask(page);
  await expect(page.getByRole("status").filter({ hasText: "차례를 기다리는 중" })).toBeVisible();
  for (let i = 0; i < 40 && (await page.getByText("답이 늦어지고 있습니다.").count()) === 0; i++) { await page.clock.runFor(5000); await page.waitForTimeout(50); }
  await expect(page.getByText("답이 늦어지고 있습니다.")).toBeVisible();
  const n = log.gets;
  await page.clock.runFor(20_000);
  expect(log.gets).toBe(n);
  await page.getByRole("button", { name: "계속 확인" }).click();
  await page.clock.runFor(1500);
  await expect.poll(() => log.gets).toBeGreaterThan(n);
  expect(log.starts).toHaveLength(1);
});

for (const [name, path, perms, agent, routes, button, target] of [
  ["매출 분석", "/stats/sales?from=2026-12-01&to=2026-12-02", ["SYS_STAT_SALES:READ"], "SALES_ANALYST", { "**/api/admin/stats/sales?*": [] }, "이 기간 매출에서 눈에 띄는 점을 알려 주세요.", "2026-12-01~2026-12-02"],
  ["가격 검토", "/products/price-changes/PCR-1", ["PRD_PRICE_CHANGE:READ", "PRD_PRICE_CHANGE:APPROVE"], "PRICE_REVIEW",
    { "**/api/admin/styles/options": { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }, "**/api/admin/price-change-requests/PCR-1": { requestNo: "PCR-1", requestTitleNm: "시험", approvalStatusCd: "PENDING", revokedAt: null, requestedByAdminUserId: 9, rows: [], endChanges: [], approvalBasis: [] } }, "결재 전에 확인할 점을 알려 주세요.", "PCR-1"],
] as const)
  test(`업무 카드: ${name}`, async ({ page }) => {
    await adminSession(page, [...perms], [{ agentCd: agent, agentNm: name }]);
    for (const [u, body] of Object.entries(routes)) await page.route(u, (r) => json(r, body));
    const log = await fakeAi(page, "admin", [ok({ text: "답" })]);
    await page.goto(ADMIN + path);
    await page.getByRole("button", { name: button }).click();
    await expect(page.getByRole("article", { name: "AI 답" })).toContainText(agent === "PRICE_REVIEW" ? "시스템 검증 결과 및 AI 분석 참고 정보" : "AI 제안 · 확정 전");
    expect(log.starts[0].body).toMatchObject({ agentCd: agent, context: { targetNo: target } });
  });

test("차례를 오래 기다려도 포기하지 않는다 (시간은 실행이 시작된 뒤부터)", async ({ page }) => {
  await page.clock.install();
  await adminSession(page, []);
  let done = false;
  await fakeAi(page, "admin", []);
  await page.route("**/api/admin/ai/runs/*", (r) => json(r, { runNo: "R1", ...(done ? ok({ text: "늦게 끝남" }) : { status: "ACCEPTED" }) }));
  await open(page);
  await ask(page);
  await expect(page.getByRole("status").filter({ hasText: "차례를 기다리는 중" })).toBeVisible();
  for (let i = 0; i < 40; i++) { await page.clock.runFor(5000); await page.waitForTimeout(20); }
  await expect(page.getByText("답이 늦어지고 있습니다.")).toHaveCount(0);
  done = true;
  await expect(async () => { await page.clock.runFor(5000); await expect(page.getByText("늦게 끝남")).toBeVisible({ timeout: 300 }); }).toPass();
});

test("설계 문서 도우미: 왼쪽 메뉴로 들어가 묻고, 출처와 함께 답을 본다", async ({ page, viewport }) => {
  await adminSession(page, [], [{ agentCd: "DESIGN_DOC", agentNm: "설계 문서 도우미" }]);
  const log = await fakeAi(page, "admin", [running, ok({ text: "Redis는 쓰지 않습니다.", sources: [{ label: "선행결정 9번" }] }, { finishedAt: "2026-12-26T10:05:30" })]);
  await page.goto(ADMIN);
  if (viewport!.width < 1024) await page.getByRole("button", { name: "메뉴" }).first().click();
  const nav = page.getByRole("navigation", { name: "관리자 메뉴" });
  const operations = nav.getByRole("button", { name: "운영", exact: true });
  if (await operations.getAttribute("aria-expanded") === "false") await operations.click();
  await nav.getByRole("link", { name: "설계 문서 도우미", exact: true }).click();
  await expect(page).toHaveURL(/\/ai\/docs$/);
  await page.getByRole("textbox", { name: "질문" }).fill("Redis를 쓰지 않는 까닭은?");
  await page.getByRole("button", { name: "보내기" }).click();
  const a = page.getByRole("article", { name: "AI 답" });
  await expect(a).toContainText("Redis는 쓰지 않습니다.");
  await expect(a).toContainText("선행결정 9번");
  await expect(a, "조회한 때가 없으면 답한 때").toContainText("12-26 10:05에 답했습니다.");
  expect(log.starts).toHaveLength(1);
  expect(log.starts[0].body).toMatchObject({ agentCd: "DESIGN_DOC", question: "Redis를 쓰지 않는 까닭은?" });
});

test("표시·광고 점검: 조회 권한만으로 상품 하나를 점검하고, 찾은 곳을 표로 보일 뿐 고치는 단추는 없다", async ({ page }) => {
  await adminSession(page, ["PRD_STYLE:READ"], [{ agentCd: "AD_LABEL_REVIEW", agentNm: "표시·광고 점검" }]);
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }));
  await page.route("**/api/admin/styles/1/prices", (r) => json(r, []));
  await page.route("**/api/admin/styles/1", (r) => json(r, { style: { STYLE_ID: 1, STYLE_NO: "MOCK001", STYLE_NM: "코트", ROW_VER: 1, REGISTRATION_STATUS_CD: "APPROVED", STYLE_STAGE_CD: "SALES_REGISTRATION" }, names: {}, saleDetail: {}, content: { ROW_VER: 3, SUMMARY_DESC: "100% 방수" }, colors: [], media: [], history: [], missing: [], priceReady: true, generations: [], pendingRevision: null, inspectionRequestedBy: null }));
  const log = await fakeAi(page, "admin", [ok({ text: "확인할 곳 1개", tables: [{ title: "확인할 곳", columns: ["칸", "문구"], rows: [["요약 설명", "100% 방수"]] }] })]);
  const writes: string[] = [];
  page.on("request", (r) => { if (r.method() !== "GET") writes.push(new URL(r.url()).pathname); });
  await page.goto(`${ADMIN}/products/styles/1`);
  await expect(page.getByRole("heading", { name: /AI 상품 설명 초안/ })).toHaveCount(0);   // 쓰기 권한이 없으면 초안 카드는 없음
  const card = page.getByRole("region", { name: "표시·광고 점검 대화" });
  await card.getByRole("button", { name: "표시·광고 문구에서 고칠 곳을 찾아 주세요." }).click();
  const a = card.getByRole("article", { name: "AI 답" });
  await expect(a).toContainText("AI가 선택한 확인 항목");
  await expect(a).not.toContainText("AI 제안");
  await expect(a.getByRole("table")).toContainText("100% 방수");
  await expect(a.getByRole("button")).toHaveCount(0);
  expect(log.starts[0].body).toMatchObject({ agentCd: "AD_LABEL_REVIEW", context: { screenCd: "STYLE_DETAIL", targetNo: "MOCK001" } });
  expect(writes).toEqual(["/api/admin/ai/runs"]);
});

test("30분이 지나 끝난 대화에 이어 물으면 같은 요청 키로 새 대화를 열고 그렇다고 알린다. 차례를 못 받은 질문은 다시 물을 수 있다", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [ok({ text: "첫 답" })], async (n, r) => (n === 2 ? (await json(r, { code: "AI_NOT_FOUND", detail: "이어 물을 수 없는 대화입니다." }, 404), true) : false));
  await open(page);
  await ask(page);
  await expect(page.getByText("첫 답")).toBeVisible();
  await ask(page);
  await expect(page.getByText("앞 대화가 끝나 새 대화로 물었습니다.")).toBeVisible();
  await expect(page.getByRole("article", { name: "AI 답" })).toHaveCount(2);
  expect(log.starts).toHaveLength(3);
  expect(log.starts[1].body.conversationNo).toBe("C1");
  expect(log.starts[2].body.conversationNo).toBeUndefined();
  expect(log.starts[2].key).toBe(log.starts[1].key);
  await fakeAi(page, "admin", [{ status: "FAILED", failure: { code: "QUEUE_TIMEOUT", message: "x" } }]);
  await ask(page);
  await expect(page.getByText("지금은 요청이 많습니다. 잠시 뒤 다시 물어보세요.")).toBeVisible();
  await expect(page.getByRole("button", { name: "다시 묻기" })).toBeVisible();
});

test("로그인이 저절로 풀리면 탭에 남은 질문을 지워, 다음에 로그인한 관리자의 이름으로 다시 나가지 않는다", async ({ page }) => {
  await adminSession(page, []);
  const log = await fakeAi(page, "admin", [ok({ text: "답" })]);
  await page.addInitScript(() => sessionStorage.getItem("seeded") ?? (sessionStorage.setItem("seeded", "1"), sessionStorage.setItem("ai.OPERATIONS_ASSISTANT.", JSON.stringify([{ key: "old-admin-key", question: "앞 사람의 질문" }]))));
  const left = () => page.evaluate(() => sessionStorage.getItem("ai.OPERATIONS_ASSISTANT."));
  let status = 502;
  await page.route("**/api/admin/me", (r) => (status === 200 ? r.fallback() : json(r, {}, status)));
  await page.goto(ADMIN);
  await expect(page.getByRole("heading", { name: "서버가 답하지 않습니다" })).toBeVisible();
  expect(await left(), "서버 오류로는 지우지 않음").toContain("앞 사람");
  status = 401;
  await page.reload();
  await expect(page).toHaveURL(/\/login/);
  await expect.poll(left).toBeNull();
  status = 200;
  await open(page);
  await expect(page.getByRole("textbox", { name: "질문" })).toBeVisible();
  await expect(page.getByText("앞 사람의 질문")).toHaveCount(0);
  expect(log.starts).toEqual([]);
});

test("저장 단추를 빠르게 두 번 눌러도 요청은 한 번만 나가고, 실패한 뒤에는 다시 보낼 수 있다", async ({ page }) => {
  await adminSession(page, ["PRD_STYLE:READ", "PRD_STYLE:WRITE"], []);
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }));
  await page.route("**/api/admin/styles/1/prices", (r) => json(r, []));
  await page.route("**/api/admin/styles/1", (r) => json(r, { style: { STYLE_ID: 1, STYLE_NO: "MOCK001", STYLE_NM: "코트", ROW_VER: 1, REGISTRATION_STATUS_CD: "DRAFT", STYLE_STAGE_CD: "SALES_REGISTRATION" }, names: {}, saleDetail: {}, content: { ROW_VER: 3 }, colors: [], media: [], history: [], missing: [], priceReady: true, generations: [], pendingRevision: null, inspectionRequestedBy: null }));
  let n = 0, fail = true;
  await page.route("**/api/admin/styles/1/content", async (r) => {
    n++;
    await new Promise((x) => setTimeout(x, 300));
    await (fail ? json(r, { code: "X", detail: "저장하지 못했습니다." }, 500) : json(r, { id: 1, rowVer: 4 }));
  });
  await page.goto(`${ADMIN}/products/styles/1`);
  await page.getByRole("region", { name: "상세 콘텐츠" }).getByRole("button", { name: "편집" }).click();
  const d = page.getByRole("dialog", { name: "상세 콘텐츠" });
  await d.getByRole("textbox", { name: "디자이너 노트", exact: true }).fill("노트");
  const twice = () => d.getByRole("button", { name: "저장" }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  await twice();
  await expect(d.getByRole("alert")).toBeVisible();
  expect(n).toBe(1);
  fail = false;
  await twice();
  await expect(d).toBeHidden();
  expect(n).toBe(2);
});

test("사진 올리기를 빠르게 두 번 눌러도 한 장만 올라간다", async ({ page }) => {
  await adminSession(page, ["PRD_STYLE:READ", "PRD_STYLE:WRITE"], []);
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], codes: {}, columns: {} }));
  await page.route("**/api/admin/styles/1/prices", (r) => json(r, []));
  await page.route("**/api/admin/styles/1", (r) => json(r, { style: { STYLE_ID: 1, STYLE_NO: "MOCK001", STYLE_NM: "코트", ROW_VER: 1, REGISTRATION_STATUS_CD: "DRAFT", STYLE_STAGE_CD: "SALES_REGISTRATION" }, names: {}, saleDetail: {}, content: { ROW_VER: 3 }, colors: [], media: [], history: [], missing: [], priceReady: true, generations: [], pendingRevision: null, inspectionRequestedBy: null }));
  let n = 0;
  await page.route("**/api/admin/styles/1/media", async (r) => {
    n++;
    await new Promise((x) => setTimeout(x, 300));
    await json(r, { styleMediaId: 9 }, 201);
  });
  await page.goto(`${ADMIN}/products/styles/1`);
  await page.getByRole("button", { name: "올리기" }).first().click();
  const d = page.getByRole("dialog", { name: "이미지·영상 올리기" });
  await d.locator("input[type=file]").setInputFiles({ name: "a.png", mimeType: "image/png", buffer: evidencePhoto() });
  await d.getByLabel("관리 제목 (필수)").fill("정면");
  await d.getByRole("button", { name: "올리기", exact: true }).evaluate((b: HTMLButtonElement) => (b.click(), b.click()));
  await expect(d).toBeHidden();
  expect(n).toBe(1);
});

// 처리 중에 다음 입력을 하면, 늦게 온 성공이 그 값을 지우고 바꾼 종류의 이름으로 알리던 것 (STB-31)
test("세트 풀기: 처리 중에는 입력을 받지 않고, 끝나면 되묶기를 바로 할 수 있다. 요청이 몰리면 그 안내를 보인다", async ({ page }) => {
  await adminSession(page, ["INV_STOCK:READ", "INV_STOCK:WRITE"], []);
  const part = { STOCK_ID: 5, SKU_ID: 8, STYLE_NM: "니트", COLOR_DISPLAY_NM: "Black", SIZE_CD: "M", AVAILABLE_QTY: 10, COMPONENT_SKU_ID: 8, COMPONENT_QTY: 1, PIECE_SN: 1, SKU_NO: "S8" };
  await page.route("**/api/admin/stocks/set-skus", (r) => json(r, [{ ...part, SKU_ID: 7, STYLE_NM: "세트", READY_YN: "Y" }]));
  await page.route("**/api/admin/stocks/set-skus/7?*", (r) => json(r, { set: { ...part, SKU_ID: 7, STYLE_NM: "세트" }, components: [part], maxBreakdownQty: 5, maxAssemblyQty: 5, problem: null }));
  await page.route("**/api/admin/stocks/set-conversions?*", (r) => json(r, { page: 1, size: 50, totalCnt: 0, items: [] }));
  let free!: () => void, busy = false;
  const wait = new Promise<void>((x) => (free = x));
  await page.route("**/api/admin/stocks/set-breakdowns", async (r) => (await wait, json(r, {}, 201)));
  await page.route("**/api/admin/stocks/set-assemblies", (r) => (busy ? json(r, {}, 201) : ((busy = true), json(r, { code: "LOCK_CONFLICT_RETRY", detail: "요청이 몰려 처리하지 못했습니다. 잠시 후 다시 시도하세요." }, 409))));
  await page.goto(`${ADMIN}/set-conversions`);
  await page.getByRole("combobox", { name: "세트 SKU" }).click();
  await page.getByRole("option", { name: /세트/ }).click();
  const qty = page.getByRole("textbox", { name: "세트 수량" }), back = page.getByRole("radio", { name: "되묶기" });
  await qty.fill("1");
  await page.getByRole("button", { name: "풀기 실행" }).click();
  await expect(page.getByRole("button", { name: "처리 중…" })).toBeDisabled();
  await expect(qty).toBeDisabled();
  await expect(back).toBeDisabled();
  free();
  await expect(page.getByRole("status").filter({ hasText: "1세트 풀기를 반영했습니다." })).toBeVisible();
  await back.check();
  await qty.fill("2");
  await page.getByRole("button", { name: "되묶기 실행" }).click();
  await expect(page.getByRole("alert")).toContainText("요청이 몰려 처리하지 못했습니다");
  await expect(qty).toHaveValue("2");
  await page.getByRole("button", { name: "되묶기 실행" }).click();
  await expect(page.getByRole("status").filter({ hasText: "2세트 되묶기를 반영했습니다." })).toBeVisible();
});

test("로고 주소: 우리 것이 아니면 그리지 않는다 (대기-51 A, 5번이 찾음)", async ({ page }) => {
  await adminSession(page, ["PRD_MASTER:READ"], []);
  const out: string[] = [];
  page.on("request", (r) => new URL(r.url()).hostname !== "127.0.0.1" && r.url().startsWith("http") && out.push(r.url()));
  await page.route("**/api/admin/product-masters/options", (r) => json(r, { codes: {}, columns: {}, admins: [], brandScope: { all: true, brandIds: [] } }));
  const b = { brandId: 1, brandCd: "MW", brandNm: "MONOWAVE", useYn: "Y", brandLogoUrl: "https://outside.example/logo.png", brandDarkBackgroundLogoUrl: "//outside.example/dark.png", brandSquareLogoUrl: "/media/brands/sq.png" };
  await page.route("**/api/admin/product-masters/brands", (r) => json(r, [b]));
  await page.route("**/api/admin/product-masters/brands/1", (r) => json(r, b));
  await page.goto(`${ADMIN}/products/masters/brands?id=1`);
  await expect(page.getByText("https://outside.example/logo.png")).toBeVisible();
  await expect(page.locator('main img[alt="MONOWAVE 로고"]')).toHaveCount(1);
  expect(out).toEqual([]);
});
