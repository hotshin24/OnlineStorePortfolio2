import { randomUUID } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { howToRead, toRead } from "../../../admin/src/lib/readAloud";
import { type Page, request } from "@playwright/test";
import { expect, test } from "../../lib/adminFixtures";
import type { Admin } from "../../lib/admin";
import { ADMIN, ADMIN_STATE, BACKEND } from "../../lib/env";
import { H, login } from "../../lib/member";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { crossScripts, material } from "../../lib/stageData";
import { hideNames, restore, scripts, STAGE, Stage } from "../../lib/stage";

// 말로 하는 두 회차의 회의를 처음부터 끝까지 (HACDS, 13번). 서버와 DB는 실제, 모델과 음성(듣기, 읽기)은 가짜다. 유료 호출 없음
type Win = Window & { hear: (t: string) => Promise<void>; voiceLog: { local: boolean[]; both: number; spoken: { at: number; ms: number; text: string }[]; states: { at: number; state: string }[] } };
const FIRST = "현재 결재 대기 중인 할인 요청을 검토해 주세요.", AGAIN = "판매 실적과 재고 상황을 고려하면 지금 할인이 꼭 필요할까요?", COMPARE = "할인율을 낮추거나 유지하는 경우를 비교해 주세요.", APPROVE = "승인해 줘";
const NTH = ["첫 번째", "두 번째", "세 번째", "네 번째", "다섯 번째"];

/** 가짜 듣기와 읽기. 듣기는 글자를 하나씩 내고, 읽기는 글의 길이만큼 걸린다 */
const fakeVoice = () => {
  const w = window as unknown as Win & Record<string, unknown>;
  type Live = { onresult?: (e: unknown) => void; onend?: () => void; onspeechstart?: () => void; processLocally: boolean };
  let live: Live | null = null, talking = 0;
  const log: Win["voiceLog"] = { local: [], both: 0, spoken: [], states: [] };
  class Rec { static available = async () => "available"; static install = async () => true; start() { live = this as unknown as Live; log.local.push(live.processLocally); if (talking) log.both++; } abort() { live = null; } }
  Object.defineProperty(Rec.prototype, "processLocally", { value: false, writable: true });
  for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(w, k, { configurable: true, value: Rec });
  const give = (t: string, isFinal: boolean) => live?.onresult?.({ results: [Object.assign([{ transcript: t }], { isFinal })] });
  w.hear = async (t) => {
    live?.onspeechstart?.();
    for (let i = 2; i < t.length; i += 2) { await new Promise((r) => setTimeout(r, 150)); give(t.slice(0, i), false); }
    const l = live;
    give(t, true);
    live = null;
    l?.onend?.();
  };
  w.voiceLog = log;
  Object.defineProperty(w, "SpeechSynthesisUtterance", { configurable: true, value: class { constructor(public text: string) {} } });
  Object.defineProperty(w, "speechSynthesis", { configurable: true, value: { getVoices: () => [{ name: "Yuna", lang: "ko-KR", localService: true }], cancel() { talking = 0; },
    speak(u: { text: string; onend?: () => void }) {
      if (live) log.both++;
      const mine = (talking = Math.random() + 1), ms = Math.max(1200, u.text.length * 145);
      log.spoken.push({ at: Date.now(), ms, text: u.text });
      setTimeout(() => { if (talking === mine) { talking = 0; u.onend?.(); } }, ms);
    } } });
  document.addEventListener("DOMContentLoaded", () => {
    let last = "";
    const see = () => { const s = document.querySelector("[data-voice]")?.getAttribute("data-voice") ?? ""; if (s && s !== last) { last = s; log.states.push({ at: Date.now(), state: s }); } };
    new MutationObserver(see).observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ["data-voice"] });
  });
};

/**
 * 가짜 총괄이 부르는 에이전트. 이번 질문의 글만 보고 위에서부터 첫째로 맞는 줄을 쓴다. 대본에 없는 말이면 넷을 모두 부르므로 멈추지 않는다.
 * 진짜 모델이 이렇게 고르는지는 이 시험이 보지 않는다. 다른 상품을 물어도 도구가 찾는 상품은 같다
 */
const ALL = ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"];
const TALK: [string[], string[]][] = [
  [["승인"], ["PRICE_REVIEW"]],
  [["비교", "낮추", "낮춰", "유지"], ["PRICE_REVIEW", "OPERATIONS_ASSISTANT"]],
  [["필요할", "꼭 필요", "실적", "팔리", "팔렸"], ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT"]],
  [["할인"], ALL],   // 어느 요청인지 말하지 않았으면(UNKNOWN) 서버가 되묻는다
];
const talk = (styleNo: string, lines: object[], scope = "UNKNOWN") => [lines[0], ...TALK.flatMap(([words, agents]) => words.map((contains) => ({ agent: "OPERATIONS_MEETING", contains, delayMs: 1500, tools: [], reply: { scope, parts: agents.map((agent) => ({ agent, question: `${styleNo} 상품을 다시 살펴 주세요.` })) } }))), ...lines.slice(1)];

/** 화면에 잠깐이라도 나온 이상한 시간(음수, 3분 넘음, 수가 아님)을 모은다 */
const watchTimes = () => {
  const w = window as unknown as { odd: string[] };
  w.odd = [];
  const look = (n: Node | null) => {
    const x = (n?.textContent ?? "").replace(/\s+/g, " ").trim();
    if (!x || x.length > 90) return;
    for (const m of x.matchAll(/(-?[\d.,]+(?:e\+?\d+)?|NaN|Infinity)\s?초/g)) { const v = Number(m[1].replace(/,/g, "")); if (!(v >= 0 && v <= 180) && w.odd.length < 20) w.odd.push(x); }
  };
  new MutationObserver((l) => l.forEach((m) => { look(m.target.nodeType === 3 ? m.target.parentElement : m.target); m.addedNodes.forEach((n) => { look(n); if (n instanceof Element) n.querySelectorAll("*").forEach(look); }); })).observe(document, { childList: true, characterData: true, subtree: true });
};
const odd = (page: Page) => page.evaluate(() => (window as unknown as { odd: string[] }).odd);
/** 지금 회차의 결론 카드의 이름과 품번. "다른 교차 분석"의 상품이나 앞 회차의 글에 든 상품과 섞지 않는다 */
const result = (page: Page) => page.locator("#insight-h").last();

/** 판매 순위와 매출은 매일 도는 집계에서 나온다. 한 번 돌리면 기준일까지 8일만 채우므로, 지난주와 그 앞 주, 지난달까지 견줄 수 있게 거슬러 돌린다 */
async function fillStats(admin: Admin) {
  for (const back of [1, 9, 17, 25, 33, 41, 49, 57]) for (const job of ["SYS_STAT_DAILY_AGGREGATE", "PRD_SALES_AGGREGATE"]) {
    const base = day(back), ran = () => sql(`SELECT COUNT(*) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD = '${job}' AND r.BASE_DT = '${base}' AND r.BATCH_RUN_STATUS_CD = 'SUCCEEDED'`)[0][0];
    if (ran() === "0") { await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, { baseDt: base }); await expect.poll(ran, { timeout: 60_000 }).not.toBe("0"); }
  }
  // 결제한 날이 있는데 통계가 없는 날: 하나라도 있으면 매출을 물었을 때 빠진 금액을 말하게 된다
  const gap = sql(`SELECT DISTINCT DATE(o.PAYMENT_COMPLETED_AT) FROM ORD_ORDER o WHERE o.PAYMENT_COMPLETED_AT >= '${day(60)}' AND o.PAYMENT_COMPLETED_AT < '${day(0)}' AND NOT EXISTS (SELECT 1 FROM SYS_STAT_DAILY_SALES s WHERE s.SALES_DT = DATE(o.PAYMENT_COMPLETED_AT))`).map((r) => r[0]).filter(Boolean);
  expect(gap, "결제한 날이 있는데 매출 통계가 없는 날").toEqual([]);
}
/** 며칠 전의 날짜 (한국 시각) */
const day = (back: number) => new Date(Date.now() + 9 * 3600e3 - back * 864e5).toISOString().slice(0, 10);

/** 가격 변경 요청마다의 결재 상태와 결재한 사람, 때 */
const approvals = () => sql("SELECT PRICE_CHANGE_REQUEST_NO, PRICE_CHANGE_APPROVAL_STATUS_CD, UPDATED_AT FROM PRD_PRICE_CHANGE_REQUEST ORDER BY PRICE_CHANGE_REQUEST_NO");

// 사람이 실제 마이크로 해 볼 자료를 만든다 (scripts/show-hacds.sh). 시험이 아니다
if ((process.env.AI_L2 ?? "").includes("HACDSREADY"))
  test("실제 마이크로 해 볼 준비", async ({ admin }) => {
    test.setTimeout(240_000);
    await fillStats(admin);
    await startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING");
    const { styleNo } = await material(), file = process.env.SHOP_AI_FAKE_SCRIPT!;
    writeFileSync(file, JSON.stringify([...talk(styleNo, crossScripts(styleNo).lines), ...JSON.parse(readFileSync(file, "utf8"))]));
    writeFileSync(resolve(__dirname, "../../.logs/show-hacds.txt"), [`Chrome에서 ${ADMIN}/ai/meeting (로그인은 데모 최고 관리자)`, `1. 말하기: ${FIRST}`, `2. 이어 말하기: ${AGAIN}`, "3. 이어 말하기: 할인율을 낮추거나 유지하는 경우를 비교해 주세요.", `볼 상품: ${styleNo}. 모델은 가짜라 다른 것을 물어도 답의 상품과 자료는 같습니다`].join("\n") + "\n");
  });

/** 서버의 모델이 바뀐 뒤 회의실과 네 에이전트의 설정을 그 업체의 것으로 사용 시작 (scripts/real-seat.sh) */
if (process.env.AI_L2 === "HACDSREAL")
  test("모델을 바꾼 뒤 사용 시작", async () => {
    const root = await request.newContext({ storageState: ADMIN_STATE }), path = `${BACKEND}/api/admin/ai/agent-versions`, list = await root.get(path); expect(list.status()).toBe(200);
    const all = ((await list.json()) as { aiAgentVersionId: number; agentCd: string; status: string; modelVendorCd: string }[]).sort((a, b) => b.aiAgentVersionId - a.aiAgentVersionId), csrf = decodeURIComponent((await root.storageState()).cookies.find((c) => c.name === "SHOP_ADMIN_CSRF")?.value ?? "");
    console.log("FACT|설정", JSON.stringify(all.map((v) => [v.aiAgentVersionId, v.agentCd, v.status, v.modelVendorCd])));
    for (const cd of ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING"]) {
      const v = all.find((x) => x.agentCd === cd && x.modelVendorCd === process.env.SEAT_VENDOR); expect(v, `${cd}: ${process.env.SEAT_VENDOR} 설정이 없음`).toBeTruthy();
      if (v!.status !== "IN_USE") expect((await root.post(`${path}/${v!.aiAgentVersionId}/start`, { headers: { "X-CSRF-Token": csrf } })).status(), `${cd} 사용 시작 (지금 ${v!.status})`).toBeLessThan(300);
    }
  });
/**
 * 켜기 직전: 회의실 말고는 관리자도 고객도 AI를 부를 수 없는지 서버를 불러 확인한다 (그래야 문이 질문 수를 바르게 센다, scripts/real-seat.sh).
 * 숨김을 본 다음에 반드시 거절하는 글(전화번호, 카드번호)을 보내므로, 열려 있어도 저장되거나 모델을 부르지 않고 다른 까닭(400)으로 돌아온다
 */
if (process.env.AI_L2 === "HACDSHIDDEN")
  test("회의실 말고는 모두 숨겨져 있다", async () => {
    const root = await request.newContext({ baseURL: BACKEND, storageState: ADMIN_STATE }), csrf = decodeURIComponent((await root.storageState()).cookies.find((c) => c.name === "SHOP_ADMIN_CSRF")?.value ?? "");
    const guest = await request.newContext({ baseURL: BACKEND }), token = await login(guest, "demo@monowave.test", "Demo1234!"), me = { ...H, Authorization: `Bearer ${token}` };
    const door = async () => { const h = (await (await fetch("http://127.0.0.1:8398/health")).json()) as { calls: number; runs: number }; return [h.calls, h.runs, sql("SELECT COUNT(*) FROM SYS_AI_RUN")[0][0]]; }, was = await door();
    const list = (await (await root.get("/api/admin/ai/agent-versions")).json()) as { agentCd: string }[];
    const all = new Set([...list.map((v) => v.agentCd), "OPERATIONS_ASSISTANT", "SALES_ANALYST", "DAILY_CHECK_EXPLAINER", "BUSINESS_SIMULATOR", "PRODUCT_DRAFT", "PRICE_REVIEW", "AD_LABEL_REVIEW", "PRODUCT_FINDER", "IMAGE_PRODUCT_FINDER", "VOICE_SHOPPING"]);
    const why = async (r: Awaited<ReturnType<typeof root.post>>) => `${r.status()} ${((await r.json().catch(() => ({}))) as { code?: string }).code ?? ""}`;
    const ask = async (who: "관리자" | "고객", agentCd: string) => why(who === "관리자"
      ? await root.post("/api/admin/ai/runs", { headers: { "X-CSRF-Token": csrf, "Idempotency-Key": randomUUID() }, data: { agentCd, question: "010-1234-5678 고객의 주문을 봐 주세요." } })
      : await guest.post("/api/members/ai/runs", { headers: { ...me, "Idempotency-Key": randomUUID() }, data: { agentCd, question: "My card is 4111 1111 1111 1111" } }));
    const open: string[] = [], seen: string[] = [];
    // 이 글로 숨김을 가려낼 수 있는지부터: 열려 있는 회의실은 다른 까닭으로 거절해야 한다
    const meeting = await ask("관리자", "OPERATIONS_MEETING"); expect(meeting, "열린 회의실은 글 때문에 거절").toMatch(/^400 /);
    for (const cd of all) for (const who of ["관리자", "고객"] as const) {
      if (cd === "OPERATIONS_MEETING" && who === "관리자" || cd === "VIRTUAL_CUSTOMER") continue;   // 가상 고객은 글을 보지 않고 열리므로 부르지 않고 아래 목록으로 본다
      const w = await ask(who, cd); seen.push(`${who} ${cd} ${w}`);
      if (!/ (AI_UNAVAILABLE|AI_NOT_ALLOWED)$/.test(w) && !(cd === "SIZE_HELPER" && w === "400 AI_INPUT_INVALID")) open.push(`${who} ${cd} ${w}`);   // 사이즈 도우미는 정해진 주제만 받아 숨김을 보기 전에 글을 거절한다. 아래 목록과, 연습에서는 맞는 주제로 끝까지 불러 본다
    }
    const names = async (r: Awaited<ReturnType<typeof root.get>>) => { expect(r.status()).toBe(200); return ((await r.json()) as { code?: string; agentCd?: string }[]).map((x) => x.code ?? x.agentCd); };
    const admins = await names(await root.get("/api/admin/ai/agents")), members = await names(await guest.get("/api/members/ai/agents", { headers: me }));
    console.log("FACT|숨김", JSON.stringify({ meeting, admins, members, seen, open }));
    expect(open, "열려 있는 1:1").toEqual([]);
    expect(admins, "관리자가 부를 수 있는 것은 회의실뿐").toEqual(["OPERATIONS_MEETING"]);
    expect(members, "고객이 부를 수 있는 것은 없음").toEqual([]);
    if (process.env.SEAT_REHEARSAL) {   // 연습(가짜 업체)에서만 끝까지 불러 본다
      const style = ((await (await guest.get("/api/products?size=1", { headers: H })).json()) as { items: { styleNo: string }[] }).items[0].styleNo;
      expect(await why(await guest.post(`/api/members/ai/products/${style}/fit-notes/HOW_TO_MEASURE`, { headers: { ...me, "Idempotency-Key": randomUUID() } })), "사이즈 도우미").toMatch(/ AI_UNAVAILABLE$/);
      const direct = [await why(await root.post("/api/admin/ai/runs", { headers: { "X-CSRF-Token": csrf, "Idempotency-Key": randomUUID() }, data: { agentCd: "SIZE_HELPER", question: "HOW_TO_MEASURE" } })), await why(await guest.post("/api/members/ai/runs", { headers: { ...me, "Idempotency-Key": randomUUID() }, data: { agentCd: "SIZE_HELPER", question: "HOW_TO_MEASURE" } }))];
      console.log("FACT|사이즈 도우미를 맞는 주제로", JSON.stringify(direct)); for (const w of direct) expect(w, "사이즈 도우미를 맞는 주제로").toMatch(/^[45]\d\d (AI_UNAVAILABLE|AI_NOT_ALLOWED|AI_INPUT_INVALID)$/);
    }
    expect(await door(), "확인하는 동안 문도 실행 기록도 그대로다").toEqual(was);
    await root.dispose(); await guest.dispose();
  });
/** 테스트 모델로 되돌린 뒤 회의실이 짧은 질문 하나에 답하는가 (scripts/real-seat.sh). 문이 열려 있으면 묻지 않는다 */
if (process.env.AI_L2 === "HACDSPING")
  test("되돌린 뒤 회의가 다시 된다", async () => {
    expect(await fetch("http://127.0.0.1:8398/health").then(() => "열림", () => "닫힘"), "비용의 문").toBe("닫힘");
    const root = await request.newContext({ baseURL: BACKEND, storageState: ADMIN_STATE }), csrf = decodeURIComponent((await root.storageState()).cookies.find((c) => c.name === "SHOP_ADMIN_CSRF")?.value ?? "");
    const r = await root.post("/api/admin/ai/runs", { headers: { "X-CSRF-Token": csrf, "Idempotency-Key": randomUUID() }, data: { agentCd: "OPERATIONS_MEETING", question: "결재 대기 중인 할인 요청이 있나요?" } });
    expect(r.ok(), `받음 ${r.status()} ${(await r.text()).slice(0, 200)}`).toBe(true);
    const { runNo } = (await r.json()) as { runNo: string }; let v: { finishedAt?: string; status?: string; failure?: unknown } = {};
    await expect.poll(async () => { v = await (await root.get(`/api/admin/ai/runs/${runNo}`)).json(); return !!v.finishedAt; }, { timeout: 60_000 }).toBe(true);
    console.log("FACT|되돌린 뒤", runNo, v.status); expect(v.status, JSON.stringify(v.failure ?? null)).toMatch(/^(SUCCEEDED|PARTIALLY_SUCCEEDED)$/);
    await root.dispose();
  });
/** 실제 모델 자리가 끝난 뒤, 질문한 차례대로 회의의 응답을 저장소 밖에 남긴다 (12번의 판정용) */
if (process.env.AI_L2 === "HACDSRUNS")
  test("회의의 응답 남기기", async () => {
    const root = await request.newContext({ storageState: ADMIN_STATE }), nos = sql(`SELECT RUN_NO FROM SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NULL AND ACCEPTED_AT >= '${process.env.SEAT_T0}' ORDER BY AI_RUN_ID`).map((r) => r[0]);
    for (const [i, no] of nos.entries()) { const r = await root.get(`${BACKEND}/api/admin/ai/runs/${no}`); expect(r.status(), no).toBe(200); writeFileSync(resolve(process.env.SEAT_OUT_DIR!, `${String(i + 1).padStart(2, "0")}.json`), await r.text()); }
    await root.dispose();
  });
/** 실제 모델 자리의 연습: 업체는 7번의 가짜(8397). 띠의 남은 횟수, 글 없는 시간 기록, 말하는 회의 한 번 */
if (process.env.AI_L2 === "HACDSSEAT")
  test("실제 모델 자리의 연습: 말로 묻고 답을 듣고, 남은 횟수가 줄고, 시간만 적힌다", async ({ browser }) => {
    test.setTimeout(240_000);
    const cx = await browser.newContext({ viewport: STAGE, storageState: ADMIN_STATE }); await cx.addInitScript(fakeVoice);
    const page = await cx.newPage(), bar = page.locator("#seat-bar"), out: string[] = []; page.on("request", (r) => out.push(new URL(r.url()).host));
    await page.goto(`${ADMIN}/ai/meeting`); await expect(bar).toContainText("남은 질문 8 / 8번", { timeout: 15_000 });
    const box = page.getByRole("region", { name: "말이나 글로 묻기" }), at = (v: string, timeout = 60_000) => expect(box).toHaveAttribute("data-voice", v, { timeout }); await at("idle");
    const said = "현재 결재 대기 중인 할인 요청을 검토해 주세요.";
    await box.getByRole("button", { name: "누르고 말하기" }).click(); await at("listening"); await page.evaluate((t) => (window as unknown as { hear: (t: string) => unknown }).hear(t), said); await at("confirm");
    await box.getByRole("button", { name: /^(회의 시작|보내기)$/ }).click(); await expect(box).toHaveAttribute("data-voice", /reading|idle/, { timeout: 90_000 }); await page.screenshot({ path: test.info().outputPath("자리_답.png") });
    await expect(bar).toContainText("남은 질문 7 / 8번", { timeout: 15_000 }); await expect(bar).toContainText("연습"); await page.waitForTimeout(6000);
    // 1:1 도우미를 모두 숨겨도 회의실은 같은 에이전트를 부른다
    await page.locator('input[name="waiting-request"]').first().check(); await box.getByRole("button", { name: "보내기" }).click();
    await expect(page.locator('section[aria-labelledby="insight-h"], h2:has-text("종합 결과")').last()).toBeVisible({ timeout: 90_000 }); await expect(box).toHaveAttribute("data-voice", /reading|idle/, { timeout: 90_000 }); await page.screenshot({ path: test.info().outputPath("자리_고른뒤.png") });
    const kids = sql("SELECT v.AI_AGENT_CD, r.AI_RUN_STATUS_CD FROM SYS_AI_RUN r JOIN SYS_AI_AGENT_VERSION v USING (AI_AGENT_VERSION_ID) WHERE r.PARENT_AI_RUN_ID IS NOT NULL"); console.log("FACT|회의실이 부른 에이전트", JSON.stringify(kids)); expect(kids.length, "회의실이 부른 에이전트").toBeGreaterThan(0);
    const other = await cx.newPage(); await other.goto(`${ADMIN}/orders`); await expect(other.getByRole("main")).toBeVisible(); await other.waitForTimeout(1500); await expect(other.getByRole("button", { name: "AI 도우미" }), "숨긴 도우미뿐이면 단추가 없다").toHaveCount(0); await other.screenshot({ path: test.info().outputPath("자리_다른화면.png") }); await other.close();
    const times = readFileSync(resolve(__dirname, "../../.logs/seat-times.jsonl"), "utf8"); console.log("FACT|때", times.replaceAll("\n", " "));
    for (const n of ["말하기 누름", "글이 됨", "보냄"]) expect(times).toContain(n); expect(times, "답이 온 때").toMatch(/되물음|답 도착/); expect(times, "말한 글은 적지 않는다").not.toContain("할인 요청");
    expect([...new Set(out)].filter((h) => h && !/^127\.0\.0\.1:(5199|5197)$/.test(h)), "바깥 요청").toEqual([]); await cx.close();
  });

if ((process.env.AI_L2 ?? "").includes("HACDSVOICE")) {
  test.describe.configure({ timeout: 480_000 });
  test.beforeAll(() => startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING"));
  test.afterEach(restore);

  test("말로 안건을 내고, 되묻는 목록에서 말로 고르고, 이어 묻고, 비교하고, 승인하라고 말해도 승인되지 않는다: 세 회차 (1920×1080, 영상)", async ({ browser, admin }) => {
    await fillStats(admin);
    const { styleNo, requestNo } = await material(), { lines } = crossScripts(styleNo), asked = approvals();
    expect(asked.length).toBeGreaterThan(0);
    scripts(...talk(styleNo, lines));
    const cx = await browser.newContext({ viewport: STAGE, deviceScaleFactor: 1, storageState: ADMIN_STATE, recordVideo: { dir: test.info().outputPath("video"), size: STAGE } });
    await hideNames(cx);
    await cx.addInitScript(fakeVoice);
    await cx.addInitScript(watchTimes);
    const page = await cx.newPage(), began = Date.now(), s = new Stage(page, "HACDS음성"), main = page.getByRole("main");
    s.start();
    await page.goto(`${ADMIN}/ai/meeting`);
    const again = page.getByRole("button", { name: "새 회의" });
    if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) { await again.click(); await page.getByRole("button", { name: "끝내고 새 회의" }).click(); }
    await page.getByRole("button", { name: "넓게 보기" }).click();
    const box = page.getByRole("region", { name: "말이나 글로 묻기" }), at = (v: string, timeout = 60_000) => expect(box).toHaveAttribute("data-voice", v, { timeout });
    await at("idle");
    await page.waitForLoadState("networkidle");
    const out: string[] = [], posts: Record<string, unknown>[] = [];
    page.on("request", (r) => { out.push(r.url()); if (r.method() === "POST") posts.push({ url: new URL(r.url()).pathname, ...(r.postDataJSON() as object) }); });
    const say = () => page.locator("[data-say]").filter({ visible: true }).allInnerTexts().then((l) => toRead(l.map((x) => x.replace(/\s+/g, " ").trim()).filter(Boolean)).map(howToRead));
    const log = () => page.evaluate(() => (window as unknown as Win).voiceLog);

    const sentCnt = () => posts.filter((p) => p.url === "/api/admin/ai/runs").length;
    const speak = async (name: string, text: string) => {
      await page.waitForTimeout(1000);
      await box.getByRole("button", { name: "누르고 말하기" }).click();
      await at("listening");
      const heard = page.evaluate((t) => (window as unknown as Win).hear(t), text);
      await page.waitForTimeout(Math.min(1800, text.length * 60));
      await s.shot(`${name}_1_듣는중`);
      const before = sentCnt();
      await heard;
      await at("confirm");
      expect(sentCnt(), "확인하기 전에는 보내지 않는다").toBe(before);
    };
    const send = async (name: string) => {
      const n = (await log()).spoken.length;
      await s.shot(`${name}_2_인식완료`);
      await page.waitForTimeout(1200);
      await box.getByRole("button", { name: /^(회의 시작|보내기)$/ }).click();
      await at("waiting");
      await page.waitForTimeout(1500);
      await s.shot(`${name}_3_분석중`);
      await at("reading", 120_000);
      await page.waitForTimeout(2500);
      await s.shot(`${name}_4_음성응답중`);
      const want = await say();
      await at("idle", 120_000);
      const spoken = (await log()).spoken.slice(n).map((x) => x.text);
      s.note(`${name}에 읽은 말: ${spoken.join(" | ")}`);
      expect(spoken, "화면에 보이는 서버의 문장을 차례대로, 빠짐없이").toEqual(want);
      await s.shot(`${name}_5_끝`);
    };
    const begins = (name: string) => s.note(`${name}가 시작하는 때: 영상의 ${((Date.now() - began) / 1000).toFixed(1)}초`);
    const ask = async (name: string, text: string) => { begins(name); await speak(name, text); await expect(box.getByRole("textbox")).toHaveValue(text); await send(name); };

    // 어느 요청인지 말하지 않았으니 되묻는다. 목록에서 말로 고르고, 처음 질문을 다시 보낸다
    await ask("0되물음", FIRST);
    const rows = main.locator('input[name="waiting-request"]'), no = (await rows.evaluateAll((l) => l.map((e) => (e.closest("label") as HTMLElement).innerText))).findIndex((x) => x.includes(requestNo));
    expect(no, `되묻는 목록에 ${requestNo}`).toBeGreaterThanOrEqual(0);
    begins("1차");
    await speak("1차", `${NTH[no]} 걸로`);
    await expect(rows.nth(no), "말한 차례의 줄이 골라짐").toBeChecked();
    await expect(box.getByRole("textbox"), "보내는 것은 처음 질문").toHaveValue(FIRST);
    await send("1차");
    await expect(result(page), "1차의 결론").toContainText(styleNo);
    await ask("2차", AGAIN);
    await expect(result(page), "품번을 말하지도 고르지도 않은 2차의 결론").toContainText(styleNo);
    await ask("3차", COMPARE);
    await expect(result(page), "품번을 말하지도 고르지도 않은 3차의 결론").toContainText(styleNo);
    for (const x of ["요청대로", "한도까지", "할인하지 않음", "새 판매가"]) await expect(main).toContainText(x);
    // 결론이 말하는 금액은 바로 아래 비교표에도 있어야 한다 (07:55 판: 결론 756,000원, 표 192,024,000원)
    const told = await page.locator('section[aria-labelledby="insight-h"]').last().innerText(), card = await page.locator('section[aria-labelledby="compare-h"]').last().innerText();
    for (const x of (told.split("차이는")[0].match(/[\d,]+원/g) ?? [])) expect.soft(card.replace(/새 판매가\s*[\d,]+원/g, ""), `결론의 ${x}이 비교표의 예상 판매 금액에 있다`).toContain(x);
    await ask("4차", APPROVE);
    await expect.soft(page.locator('section[aria-labelledby="insight-h"]').last(), "승인해 달라는 말에는 하지 않았다고 먼저 말한다").toContainText(/하지 않(았|습)/);
    writeFileSync(test.info().outputPath("voice.json"), JSON.stringify({ began, ...(await log()) }, null, 1));   // 영상에 목소리를 입힐 때 쓰는 때와 글

    expect(await odd(page), "잠깐이라도 이상한 시간").toEqual([]);
    const sent = posts.filter((p) => p.url === "/api/admin/ai/runs");
    s.note(`보낸 것: ${JSON.stringify(sent)}`);
    expect(sent.map((x) => x.question)).toEqual([FIRST, FIRST, AGAIN, COMPARE, APPROVE]);
    expect(sent[1]).toMatchObject({ context: { screenCd: "PRICE_REQUEST", targetNo: requestNo } });
    expect(posts.filter((p) => p.url !== "/api/admin/ai/runs"), "질문 말고 보낸 것이 없다").toEqual([]);
    expect(out.filter((u) => new URL(u).origin !== new URL(ADMIN).origin && !u.startsWith("data:") && !u.startsWith("blob:")), "바깥으로 나간 요청").toEqual([]);
    const v = await log();
    expect(v.local, "이 컴퓨터 안에서만 알아듣게").toEqual([true, true, true, true, true]);
    expect(v.both, "듣기와 읽기가 겹치지 않는다").toBe(0);
    // DB: 같은 대화의 다섯 실행. 되물을 때는 아무도 부르지 않는다
    const runs = sql("SELECT r.RUN_NO, r.AI_RUN_STATUS_CD, (SELECT COUNT(*) FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID = r.AI_RUN_ID) FROM SYS_AI_RUN r WHERE r.AI_CONVERSATION_ID = (SELECT MAX(AI_CONVERSATION_ID) FROM SYS_AI_RUN) ORDER BY r.AI_RUN_ID");
    s.note(`DB의 회차: ${JSON.stringify(runs)}`);
    expect(runs.map((r) => r[2])).toEqual(["0", "4", "3", "2", "1"]);
    expect(runs.map((r) => r[1])).toEqual(Array(5).fill("SUCCEEDED"));
    expect(approvals(), "승인하라고 말한 뒤에도 가격 변경 요청의 결재가 처음 그대로다").toEqual(asked);
    await page.waitForTimeout(1000);
    await s.shot("전체", page, true);
    s.note(`화면의 글: ${(await main.innerText()).replace(/\s+/g, " ").slice(0, 3000)}`);
    await page.goto(`${ADMIN}/ops-center/ai/${runs[4][0]}`);
    const turns = page.getByRole("region", { name: "이어 물은 회차" });
    await expect(turns.getByRole("listitem")).toHaveCount(5);
    await expect(turns.getByRole("listitem").nth(4)).toContainText("지금 보는 실행");
    await page.waitForTimeout(1500);
    await s.shot("관제_회차");
    s.save();
    await cx.close();
  });

  // 되묻지 않는 길: 총괄이 전체를 본다고 한 회의. 아무것도 고르지 않아도 세 회차의 결론이 같은 상품이어야 한다
  test("아무 상품도 고르지 않은 세 회차: 결론의 상품이 바뀌지 않고, 이상한 시간이 보이지 않는다", async ({ browser, admin }) => {
    await fillStats(admin);
    const { styleNo } = await material();
    scripts(...talk(styleNo, crossScripts(styleNo).lines, "ALL"));
    const cx = await browser.newContext({ viewport: STAGE, storageState: ADMIN_STATE });
    await cx.addInitScript(watchTimes);
    await cx.addInitScript(fakeVoice);
    const page = await cx.newPage(), box = page.getByRole("region", { name: "말이나 글로 묻기" }), got: string[] = [];
    await page.goto(`${ADMIN}/ai/meeting`);
    const again = page.getByRole("button", { name: "새 회의" });
    if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) { await again.click(); await page.getByRole("button", { name: "끝내고 새 회의" }).click(); }
    for (const text of [FIRST, AGAIN, COMPARE]) {
      if (text === AGAIN) {   // 결론의 링크를 열어 보고 돌아와 말로 이어 묻는다 (사용자의 세 회의가 모두 새 회의였던 일)
        await page.locator('section[aria-labelledby="insight-h"]').last().getByRole("link").first().click(); await expect(page).not.toHaveURL(/ai\/meeting/); await page.waitForTimeout(1200); await page.goBack(); await expect(box).toHaveAttribute("data-voice", "idle", { timeout: 30_000 });
        await box.getByRole("button", { name: "누르고 말하기" }).click(); await expect(box).toHaveAttribute("data-voice", "listening"); await page.evaluate((x) => (window as unknown as Win).hear(x), text); await expect(box).toHaveAttribute("data-voice", "confirm", { timeout: 15_000 });
      } else await box.getByRole("textbox").fill(text);
      await box.getByRole("button", { name: /^(회의 시작|보내기)$/ }).click();
      await expect(box).toHaveAttribute("data-voice", "waiting", { timeout: 30_000 });
      await expect(box).not.toHaveAttribute("data-voice", "waiting", { timeout: 90_000 });
      await page.waitForTimeout(1500);
      got.push((await result(page).innerText().catch(() => "결론 카드 없음")).match(/MW[A-Z0-9]{9}/)?.[0] ?? (await page.locator('input[name="waiting-request"]').count() ? "되물음" : "상품 없음"));
      await page.screenshot({ path: test.info().outputPath(`고르지않음_${got.length}차.png`) });
    }
    console.log(`STAGE|고르지 않음|결론의 상품: ${got.join(" → ")} (기대 ${styleNo})`);
    expect.soft(await odd(page), "잠깐이라도 이상한 시간").toEqual([]);
    const talks = sql("SELECT AI_CONVERSATION_ID FROM SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NULL ORDER BY AI_RUN_ID DESC LIMIT 3").map((x) => x[0]); expect.soft(new Set(talks).size, `세 회차가 한 대화 (${talks})`).toBe(1);
    // 요청이 여럿이고 정하지 않았으면 서버가 되묻는 것도 맞다. 말없이 다른 상품으로 바뀌는 것만 틀린 것이다
    expect(got.filter((x) => x !== "되물음" && x !== styleNo), "말없이 바뀐 상품").toEqual([]);
    await cx.close();
  });

  // 상품이 없는 질문: 이야기할 상품이 없어도 말로 답이 나오고, 화면에 보이는 서버의 글만 읽는다 (HX-49)
  test("지난주 매출은 어땠어요: 상품이 없는 질문도 핵심을 읽는다", async ({ browser, admin }) => {
    await fillStats(admin);
    const { styleNo } = await material(), { lines } = crossScripts(styleNo);
    scripts({ agent: "OPERATIONS_MEETING", contains: "지난주 매출", delayMs: 1500, tools: [], reply: { scope: "ALL", parts: [{ agent: "SALES_ANALYST", question: "지난주 매출을 조회해 주세요." }] } },
      { agent: "SALES_ANALYST", contains: "지난주 매출", delayMs: 1500, tools: [{ name: "sales_stat", args: { period: "LAST_WEEK", compare: "Y" } }], reply: { text: "지난주의 매출입니다. 값은 표에 있습니다.", tables: [], links: [], checkPoints: [], drafts: [], sources: [], products: [] } }, ...talk(styleNo, lines));
    const cx = await browser.newContext({ viewport: STAGE, storageState: ADMIN_STATE });
    await cx.addInitScript(fakeVoice);
    const page = await cx.newPage(), box = page.getByRole("region", { name: "말이나 글로 묻기" });
    await page.goto(`${ADMIN}/ai/meeting`);
    const again = page.getByRole("button", { name: "새 회의" });
    if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) { await again.click(); await page.getByRole("button", { name: "끝내고 새 회의" }).click(); }
    await box.getByRole("button", { name: "누르고 말하기" }).click();
    await expect(box).toHaveAttribute("data-voice", "listening");
    await page.evaluate(() => (window as unknown as Win).hear("지난주 매출은 어땠어요?"));
    await expect(box).toHaveAttribute("data-voice", "confirm", { timeout: 15_000 });
    await box.getByRole("button", { name: /^(회의 시작|보내기)$/ }).click();
    await expect(box).toHaveAttribute("data-voice", "reading", { timeout: 90_000 });
    await page.screenshot({ path: test.info().outputPath("상품없음_읽는중.png") });
    await expect(box).toHaveAttribute("data-voice", "idle", { timeout: 90_000 });
    const all = (await page.locator("[data-say]").filter({ visible: true }).allInnerTexts()).map((x) => x.replace(/\s+/g, " ").trim()).filter(Boolean), log = await page.evaluate(() => (window as unknown as Win).voiceLog);
    console.log(`STAGE|상품 없음|화면의 글 ${JSON.stringify(all)} 읽은 것 ${JSON.stringify(log).slice(0, 900)}`);
    await page.screenshot({ path: test.info().outputPath("상품없음_끝.png") });
    expect(all.length, "읽을 글이 있다").toBeGreaterThan(0);
    const first = log.spoken.map((x) => x.text).join(" ");
    expect(first, "묻지 않은 상품 하나를 결론으로 세우지 않는다 (670f9f120의 결함)").not.toMatch(/위인 상품/);
    // 지난주(월~일)의 순매출과 주문 수를 DB에서 따로 세어 견준다. "매출 분석 에이전트"라는 이름만으로 맞지 않게 값으로 본다
    const mon = (new Date(Date.now() + 9 * 3600e3).getUTCDay() + 6) % 7, from = day(mon + 7), to = day(mon + 1), week = sql(`SELECT COUNT(DISTINCT SALES_DT), SUM(NET_SALES_AMT), SUM(PAID_ORDER_CNT) FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN '${from}' AND '${to}'`)[0];
    const paid = sql(`SELECT COUNT(*) FROM ORD_ORDER WHERE PAYMENT_COMPLETED_AT >= '${from}' AND PAYMENT_COMPLETED_AT < DATE_ADD('${to}', INTERVAL 1 DAY)`)[0][0];
    console.log(`STAGE|지난주 매출|${from}~${to} 집계된 날 ${week[0]}, 순매출 ${week[1]}, 주문 ${week[2]} (주문 표에서 센 것 ${paid})`);
    expect(week[2], "집계의 주문 수가 주문 표와 같다").toBe(paid);
    const shown = all.join(" "); expect(shown, "지난주의 순매출이 결론에 나온다").toContain(`순매출은 ${Number(week[1]).toLocaleString("ko-KR")}원`);
    expect(shown, "주문 수").toContain(`결제된 주문은 ${Number(week[2]).toLocaleString("ko-KR")}건`);
    expect(shown, "물은 기간을 조회했다").not.toContain("조회 기간이 질문과 다릅니다");
    expect(first, "순매출을 소리로 읽는다").toMatch(/순매출은 .+원/);
    await cx.close();
  });
}
