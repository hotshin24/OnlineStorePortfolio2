import { existsSync, mkdirSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { request, type APIRequestContext, type Page } from "@playwright/test";
import { adminLogin } from "../../lib/admin";
import { expect, test } from "../../lib/adminFixtures";
import { ADMIN, ADMIN_PASSWORD, ADMIN_STATE, BACKEND } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { snapshot, sql } from "../../lib/l2db";

// 가상 고객 시험단(15)과 AI 쇼핑 대회(16)의 실제 서버 시험 (12번): 진짜 백엔드와 DB, 가짜 모델 (유료 호출 없음).
// 고객이 쇼핑몰을 누비는 것은 tools/ai_vc의 몫이고, 여기서는 서버가 고객을 받고 세고 닫는 것과 두 화면의 값이 DB·기록 파일과 같은지를 본다. AI_L2에 TEST_RUNS가 있을 때만 등록 (서버는 l2.sh up vc)
const ON = (process.env.AI_L2 ?? "").split(",");
const RECORDS = process.env.SHOP_AI_TEST_RECORDS_DIR ?? "";
const WH_STATE = join(dirname(ADMIN_STATE), "wh.json");
const calls = () => sql("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL")[0][0];

async function send(c: APIRequestContext, method: "GET" | "POST", path: string, data?: unknown) {
  const csrf = (await c.storageState()).cookies.find((x) => x.name === "SHOP_ADMIN_CSRF");
  const r = await c.fetch(BACKEND + path, { method, data, headers: { ...(csrf && method === "POST" ? { "X-CSRF-Token": decodeURIComponent(csrf.value) } : {}), "Idempotency-Key": crypto.randomUUID() } });
  return { status: r.status(), body: await r.json().catch(() => null) };
}
/** AI 기록을 볼 권한이 없는 관리자. 인증번호는 60초에 한 번이라 다른 시험이 저장한 로그인을 다시 쓴다 */
async function warehouse() {
  let c = existsSync(WH_STATE) ? await request.newContext({ storageState: WH_STATE }) : null;
  if (!c || !(await c.get(BACKEND + "/api/admin/me")).ok()) {
    await c?.dispose();
    c = await request.newContext({ storageState: { cookies: [], origins: [] } });
    await adminLogin(c, "wh.ich", ADMIN_PASSWORD);
    await c.storageState({ path: WH_STATE });
  }
  return c;
}
/** 화면을 여는 동안 읽기 말고 다른 요청이 없는지 */
function writes(page: Page) {
  const out: string[] = [];
  page.on("request", (r) => { if (r.url().includes("/api/") && r.method() !== "GET") out.push(`${r.method()} ${new URL(r.url()).pathname}`); });
  return out;
}

if (ON.includes("TEST_RUNS")) {
  test.describe.configure({ mode: "default", timeout: 240_000 });
  test.beforeAll(() => startAgents("VIRTUAL_CUSTOMER"));

  test("가상 고객 시험단: 네 명까지만 받고, 화면의 상태·단계·토큰·비용이 DB와 같으며, 업무 자료는 그대로이고, 권한 없는 관리자는 볼 수 없다", async ({ page }) => {
    const root = await request.newContext({ storageState: ADMIN_STATE });
    const before = snapshot();
    const opened = await send(root, "POST", "/api/admin/ai/runs", { agentCd: "VIRTUAL_CUSTOMER" });
    expect(opened.status, JSON.stringify(opened.body)).toBe(202);
    const parent = opened.body.runNo as string, base = `/api/admin/ai/runs`;

    // 네 명은 받고 다섯째는 행을 만들지 않고 거절한다
    const nos: string[] = [];
    for (const [personaCd, scenarioCd] of [["P1", "S13"], ["P4", "S14"], ["P5", "S15"], ["P7", "S16"]]) {
      const c = await send(root, "POST", `${base}/${parent}/customers`, { personaCd, scenarioCd, keyboardOnly: false });
      expect(c.status, JSON.stringify(c.body)).toBe(201);
      expect(c.body.fake).toBe(true);
      nos.push(c.body.runNo);
    }
    expect((await send(root, "POST", `${base}/${parent}/customers`, { personaCd: "P2", scenarioCd: "S02", keyboardOnly: false })).status).toBe(429);
    const rows = () => sql(`SELECT c.RUN_NO, c.AI_RUN_STATUS_CD, c.ENDED_AT IS NOT NULL, c.QUESTION_ENC IS NULL AND c.ANSWER_ENC IS NULL, COUNT(m.AI_MODEL_CALL_ID), COALESCE(SUM(m.INPUT_TOKEN_CNT+m.CACHE_READ_TOKEN_CNT+m.CACHE_WRITE_TOKEN_CNT),0), COALESCE(SUM(m.OUTPUT_TOKEN_CNT),0), c.ACTUAL_COST_AMT + 0 FROM SYS_AI_RUN p JOIN SYS_AI_RUN c ON c.PARENT_AI_RUN_ID = p.AI_RUN_ID AND c.CHILD_SN > 0 LEFT JOIN SYS_AI_MODEL_CALL m ON m.AI_RUN_ID = c.AI_RUN_ID WHERE p.RUN_NO = '${parent}' GROUP BY c.AI_RUN_ID ORDER BY c.CHILD_SN`);
    expect(rows().map((r) => r[0])).toEqual(nos);

    // 셋은 끝까지, 하나는 도중에 멈춘다. 같은 단계를 다시 보내도 모델을 또 부르지 않고, 건너뛴 단계는 받지 않는다
    const secret = "화면에만 있던 글 7391";
    const step = (no: string, stepNo: number) => send(root, "POST", `${base}/${no}/steps`, { stepNo, screen: `/ 첫 화면 ${secret}`, actions: [{ id: "a1", label: "Outer" }, { id: "a2", label: "Bag" }], lastResult: stepNo > 1 ? { action: "a1", error: null } : null });
    const settled = async (no: string, n: number) => {
      let v = {} as { status: string; next: { stepNo: number } | null; used: { steps: number } };
      await expect.poll(async () => ((v = (await send(root, "GET", `${base}/${no}`)).body), v.used?.steps === n && (v.status !== "RUNNING" || v.next?.stepNo === n)), { timeout: 60_000 }).toBe(true);
      return v;
    };
    expect((await step(nos[0], 2)).status).toBe(409);
    for (const no of nos.slice(0, 3)) {
      for (const n of [1, 2, 3]) {
        const s = await step(no, n);
        expect(s.status, JSON.stringify(s.body)).toBe(202);
        await settled(no, n);
        if (n === 1) expect((await step(no, 1)).status).toBe(200);
      }
    }
    expect((await step(nos[3], 1)).status).toBe(202);
    await settled(nos[3], 1);
    expect([200, 202]).toContain((await send(root, "POST", `${base}/${nos[3]}/cancel`)).status);
    await expect.poll(() => rows().map((r) => r[1]), { timeout: 60_000 }).toEqual(["SUCCEEDED", "SUCCEEDED", "SUCCEEDED", "CANCELED"]);
    const db = rows();
    expect(db.map((r) => r[4])).toEqual(["3", "3", "3", "1"]);
    expect(db.map((r) => r.slice(2, 4)), "끝난 시각이 있고 화면의 글은 저장하지 않음").toEqual(db.map(() => ["1", "1"]));

    // 판정은 시험 도구가 남긴 기록에서만 온다. 이름이 다른 폴더는 읽지 않는다
    const view = (runNo: string, verdictCd: string) => JSON.stringify({ customer: { runNo, personaCd: "P1", personaNm: "처음 온 고객", scenarioCd: "S13", scenarioNm: "코트 사기", keyboardOnly: false, verdictCd, verdictNote: "주문이 0건", status: "RUNNING" }, steps: [{ stepNo: 1, at: "2026-12-25T00:41:14", path: "/category/OUTER", action: "a1", reason: "<b>까닭</b>", result: null, elapsedMs: 5849, error: "눌리지 않음" }] });
    for (const [dir, no, v] of [["r01-P1-S13-1", nos[0], "MODEL_MISTAKE"], ["다른이름", nos[1], "PASSED"]]) {
      mkdirSync(join(RECORDS, dir), { recursive: true });
      writeFileSync(join(RECORDS, dir, "view.json"), view(no, v));
    }

    // 부모는 시작 1분 뒤부터 닫힌다
    await expect.poll(() => sql(`SELECT AI_RUN_STATUS_CD FROM SYS_AI_RUN WHERE RUN_NO='${parent}' AND ENDED_AT IS NOT NULL`)[0]?.[0], { timeout: 150_000, intervals: [3000] }).toBe("PARTIALLY_SUCCEEDED");
    expect(snapshot(), "AI 기록 밖의 표가 바뀜").toEqual(before);

    const n0 = calls(), posts = writes(page);
    await page.goto(`${ADMIN}/ai/test-runs`);
    const row = page.getByRole("row", { name: new RegExp(parent) });
    await expect(row).toContainText("가짜 모델");
    // 고객 4, 통과 0, 결함 0, 상한 0, 시작 못 함 1
    expect((await row.getByRole("cell").allTextContents()).slice(3, 8)).toEqual(["4", "0", "0", "0", "1"]);
    await row.getByRole("link", { name: parent }).click();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("가짜 모델 · 실제 AI 결과가 아님");
    // 까닭의 글은 정하지 않는다: 서버가 한 차례 4명 상한도 "시험 차례가 닫힘"으로 적는다 (7번에 알림)
    await expect(page.getByText(/P2 .*S02: ./)).toBeVisible();
    const list = page.getByRole("region", { name: "고객 4명" }).locator("tbody tr");
    await expect(list).toHaveCount(4);
    const n = (s: string) => s.replace(/,/g, "").split("/")[0].trim();
    const shown = (await list.evaluateAll((rs) => rs.map((r) => [...r.children].map((c) => c.textContent ?? ""))));
    // 칸: 고객, 할 일, 실행, 판정, 단계, 모델 호출, 재시도, 입력, 출력, 비용
    expect(shown.map((c) => [n(c[4]), n(c[5]), n(c[6]), n(c[7]), n(c[8])])).toEqual(db.map((r) => [r[4], r[4], "0", r[5], r[6]]));
    for (const [i, c] of shown.entries()) expect(c[9]).toContain(`$${Number(db[i][7]).toFixed(4)}`);
    expect(shown[0][3]).toContain("모델 실수");
    expect(shown.slice(1).map((c) => c[3]), "기록이 없거나 이름이 다른 폴더의 판정은 보이지 않음").toEqual(["판정 전", "판정 전", "판정 전"]);
    await list.first().getByRole("button", { name: /행동 이력/ }).click();
    const steps = page.getByRole("region", { name: /행동 이력/ });
    await expect(steps).toContainText("오류: 눌리지 않음");
    await expect(steps).toContainText("<b>까닭</b>");   // 기록의 글은 글자 그대로
    expect(posts).toEqual([]);
    expect(calls()).toBe(n0);
    await page.screenshot({ path: test.info().outputPath("test_run.png"), fullPage: true });

    const wh = await warehouse();
    for (const path of ["/test-runs", `/test-runs/${parent}`, `/test-runs/${parent}/customers/${nos[0]}/steps`]) expect((await send(wh, "GET", `/api/admin/ai${path}`)).status, path).toBe(403);
    expect((await send(wh, "POST", `${base}/${parent}/customers`, { personaCd: "P1", scenarioCd: "S13", keyboardOnly: false })).status).toBe(403);
    expect((await send(root, "GET", `/api/admin/ai/test-runs/${nos[0]}`)).status, "고객 번호로는 시험이 열리지 않음").toBe(404);
    await wh.dispose();
    await root.dispose();
  });

  test("AI 쇼핑 대회: 기록 파일의 값 그대로이고 순위가 없으며, 이름이 다른 파일과 바로 가기는 읽지 않고, 보는 것만으로 AI를 부르지 않는다", async ({ page }) => {
    const dir = join(RECORDS, "contests");
    mkdirSync(dir, { recursive: true });
    const who = (personaCd: string, o: object = {}) => ({ personaCd, personaNm: `고객 ${personaCd}`, goalNm: `${personaCd}의 과제`, fake: true, modelNm: "fake", commit: "abc12345", started: true, success: false, verdictCd: "MODEL_MISTAKE", verdictNote: "주문이 0건 (1건이어야 함)",
      used: { steps: 3, costUsd: 0.00045 }, limit: { steps: 40 }, elapsedMs: 102000, route: [{ path: "/", steps: 2, elapsedMs: 11698 }, { path: "/checkout", steps: 1, elapsedMs: 5849 }],
      steps: [1, 2, 3].map((stepNo) => ({ stepNo, at: "2026-12-25T00:41:14", path: stepNo > 2 ? "/checkout" : "/", action: `행동 ${stepNo}`, reason: "<img src=x onerror=alert(1)>", result: null, elapsedMs: 5849, error: stepNo > 2 ? "눌리지 않음" : null })), problems: [], ...o });
    // 일부러 번호 차례가 아니게, 성공한 고객을 맨 앞에 둔다
    const body = (contestNo: string, customers: object[]) => JSON.stringify({ contestNo, openedAt: "2026-12-25T00:41:05", closedAt: "2026-12-25T00:43:22", modelNm: "fake", fake: true, commit: "abc12345", environmentNm: "가상 고객 shop-vc", notes: [], total: { costUsd: 0.00135 }, customers });
    const four = [who("P7", { success: true, verdictCd: "PASSED", verdictNote: null }), who("P4"), who("P1"), who("P5", { started: false, success: null, used: null, elapsedMs: null, route: [], steps: [], verdictNote: null })];
    writeFileSync(join(dir, "r97_20261225-004105.json"), body("r97", four));
    writeFileSync(join(dir, "r96_20261225-003000.json"), "{깨진 파일");
    writeFileSync(join(dir, "r95.json"), body("이름이 다른 기록", four));
    const outside = join(RECORDS, "outside.json");
    writeFileSync(outside, body("폴더 밖의 기록", four));
    rmSync(join(dir, "r94_20261225-002000.json"), { force: true });
    symlinkSync(outside, join(dir, "r94_20261225-002000.json"));

    const before = snapshot(), n0 = calls(), posts = writes(page);
    await page.goto(`${ADMIN}/ai/contests`);
    await expect(page.getByRole("alert")).toContainText("읽지 못한 대회 기록이 1개");
    const rows = page.getByRole("table").locator("tbody tr");
    await expect(rows).toHaveCount(1);
    expect((await rows.first().getByRole("cell").allTextContents()).slice(3)).toEqual(["가상 고객 shop-vc", "4", "1", "$0.0014계산값"]);
    await rows.first().getByRole("link", { name: "r97" }).click();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("가짜 모델 · 실제 AI 결과가 아님");
    const t = page.getByRole("table", { name: "고객마다의 결과" });
    await expect(t.getByRole("columnheader")).toHaveText(["항목", "P1 고객 P1", "P4 고객 P4", "P5 고객 P5", "P7 고객 P7"]);
    await expect(t.getByRole("row", { name: /^결과/ }).getByRole("cell")).toHaveText(["실패", "실패", "시작하지 않음", "성공"]);
    await expect(page.getByText(/[1-4]위|우승|점수/)).toHaveCount(0);
    await page.getByRole("button", { name: "P1 고객 P1 행동 보기" }).click();
    await expect(page.getByText("<img src=x onerror=alert(1)>").first()).toBeVisible();
    await page.screenshot({ path: test.info().outputPath("contest.png"), fullPage: true });
    expect(posts).toEqual([]);
    expect(calls()).toBe(n0);
    expect(snapshot()).toEqual(before);

    const root = await request.newContext({ storageState: ADMIN_STATE }), wh = await warehouse();
    for (const id of ["r95", "r94_20261225-002000", "..%2Foutside", "r97_20261225-004105.json"]) expect((await send(root, "GET", `/api/admin/ai/contests/${id}`)).status, id).toBeGreaterThanOrEqual(400);
    for (const path of ["/contests", "/contests/r97_20261225-004105"]) expect((await send(wh, "GET", `/api/admin/ai${path}`)).status, path).toBe(403);
    await root.dispose();
    await wh.dispose();
  });
}
