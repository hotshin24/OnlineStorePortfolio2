import { readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { howToRead } from "../../../admin/src/lib/readAloud";
import { expect, test } from "../../lib/adminFixtures";
import type { Admin } from "../../lib/admin";
import { ADMIN, ADMIN_STATE } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { crossScripts, material } from "../../lib/stageData";
import { hideNames, restore, scripts, STAGE, Stage } from "../../lib/stage";

// 말로 하는 두 회차의 회의를 처음부터 끝까지 (HACDS, 13번). 서버와 DB는 실제, 모델과 음성(듣기, 읽기)은 가짜다. 유료 호출 없음
type Win = Window & { hear: (t: string) => Promise<void>; voiceLog: { local: boolean[]; both: number; spoken: { at: number; ms: number; text: string }[]; states: { at: number; state: string }[] } };
const FIRST = "현재 결재 대기 중인 할인 요청을 검토해 주세요.", AGAIN = "판매 실적과 재고 상황을 고려하면 지금 할인이 꼭 필요할까요?";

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
const TALK: [string[], string[]][] = [
  [["비교", "낮추", "낮춰", "유지"], ["PRICE_REVIEW", "OPERATIONS_ASSISTANT"]],
  [["필요할", "꼭 필요", "실적", "팔리", "팔렸"], ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT"]],
];
const twoRounds = (styleNo: string, lines: object[]) => [lines[0], ...TALK.flatMap(([words, agents]) => words.map((contains) => ({ agent: "OPERATIONS_MEETING", contains, delayMs: 1500, tools: [], reply: { parts: agents.map((agent) => ({ agent, question: `${styleNo} 상품을 다시 살펴 주세요.` })) } }))), ...lines.slice(1)];

/** 판매 순위는 매일 도는 집계에서 나온다. 갓 만든 DB에는 없으므로 먼저 돌린다 */
async function fillStats(admin: Admin) {
  for (const [job, t] of [["SYS_STAT_DAILY_AGGREGATE", "SYS_STAT_DAILY_MEMBER"], ["PRD_SALES_AGGREGATE", "PRD_SKU_SALES_DAILY_STAT"]] as const) {
    if (sql(`SELECT COUNT(*) FROM ${t}`)[0][0] === "0") await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, {});
    await expect.poll(() => sql(`SELECT COUNT(*) > 0 FROM ${t}`)[0][0], { timeout: 60_000 }).toBe("1");
  }
}

/** 가격 변경 요청마다의 결재 상태와 결재한 사람, 때 */
const approvals = () => sql("SELECT PRICE_CHANGE_REQUEST_NO, PRICE_CHANGE_APPROVAL_STATUS_CD, UPDATED_AT FROM PRD_PRICE_CHANGE_REQUEST ORDER BY PRICE_CHANGE_REQUEST_NO");

// 사람이 실제 마이크로 해 볼 자료를 만든다 (scripts/show-hacds.sh). 시험이 아니다
if ((process.env.AI_L2 ?? "").includes("HACDSREADY"))
  test("실제 마이크로 해 볼 준비", async ({ admin }) => {
    test.setTimeout(240_000);
    await fillStats(admin);
    await startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING");
    const { styleNo } = await material(), file = process.env.SHOP_AI_FAKE_SCRIPT!;
    writeFileSync(file, JSON.stringify([...twoRounds(styleNo, crossScripts(styleNo).lines), ...JSON.parse(readFileSync(file, "utf8"))]));
    writeFileSync(resolve(__dirname, "../../.logs/show-hacds.txt"), [`Chrome에서 ${ADMIN}/ai/meeting (로그인은 데모 최고 관리자)`, `1. 말하기: ${FIRST}`, `2. 이어 말하기: ${AGAIN}`, "3. 이어 말하기: 할인율을 낮추거나 유지하는 경우를 비교해 주세요.", `볼 상품: ${styleNo}. 모델은 가짜라 다른 것을 물어도 답의 상품과 자료는 같습니다`].join("\n") + "\n");
  });

if ((process.env.AI_L2 ?? "").includes("HACDSVOICE")) {
  test.describe.configure({ timeout: 300_000 });
  test.beforeAll(() => startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING"));
  test.afterEach(restore);

  test("말로 안건을 내고, 듣고, 다시 말해 이어 묻는다: 두 회차 (1920×1080, 영상)", async ({ browser, admin }) => {
    await fillStats(admin);
    const { styleNo } = await material(), { lines } = crossScripts(styleNo), asked = approvals();
    expect(asked.length).toBeGreaterThan(0);
    scripts(...twoRounds(styleNo, lines));
    const cx = await browser.newContext({ viewport: STAGE, deviceScaleFactor: 1, storageState: ADMIN_STATE, recordVideo: { dir: test.info().outputPath("video"), size: STAGE } });
    await hideNames(cx);
    await cx.addInitScript(fakeVoice);
    const page = await cx.newPage(), began = Date.now(), s = new Stage(page, "HACDS음성"), main = page.getByRole("main");
    s.start();
    await page.goto(`${ADMIN}/ai/meeting`);
    const again = page.getByRole("button", { name: "새 회의" });
    if (await again.waitFor({ timeout: 4000 }).then(() => true, () => false)) await again.click();
    await page.getByRole("button", { name: "넓게 보기" }).click();
    const box = page.getByRole("region", { name: "말이나 글로 묻기" }), at = (v: string, timeout = 60_000) => expect(box).toHaveAttribute("data-voice", v, { timeout });
    await at("idle");
    await page.waitForLoadState("networkidle");
    const out: string[] = [], posts: Record<string, unknown>[] = [];
    page.on("request", (r) => { out.push(r.url()); if (r.method() === "POST") posts.push({ url: new URL(r.url()).pathname, ...(r.postDataJSON() as object) }); });
    const say = () => page.locator("[data-say]").filter({ visible: true }).allInnerTexts().then((l) => l.map((x) => howToRead(x.replace(/\s+/g, " ").trim())).filter(Boolean));
    const log = () => page.evaluate(() => (window as unknown as Win).voiceLog);

    const round = async (no: number, text: string, button: string) => {
      const before = (await log()).spoken.length;
      await page.waitForTimeout(1000);
      await box.getByRole("button", { name: "누르고 말하기" }).click();
      await at("listening");
      const heard = page.evaluate((t) => (window as unknown as Win).hear(t), text);
      await page.waitForTimeout(1800);
      await s.shot(`${no}차_1_듣는중`);
      await heard;
      await at("confirm");
      await expect(box.getByRole("textbox")).toHaveValue(text);
      expect(posts.filter((p) => p.url === "/api/admin/ai/runs"), "확인하기 전에는 보내지 않는다").toHaveLength(no - 1);
      await s.shot(`${no}차_2_인식완료`);
      await page.waitForTimeout(1200);
      await box.getByRole("button", { name: button }).click();
      await at("waiting");
      await page.waitForTimeout(3500);
      await s.shot(`${no}차_3_분석중`);
      await at("reading", 120_000);
      await page.waitForTimeout(2500);
      await s.shot(`${no}차_4_음성응답중`);
      const want = await say();
      await at("idle", 120_000);
      const spoken = (await log()).spoken.slice(before).map((x) => x.text);
      s.note(`${no}차에 읽은 말: ${spoken.join(" | ")}`);
      expect(spoken, "화면에 보이는 서버의 문장을 차례대로, 빠짐없이").toEqual(want);
      await s.shot(`${no}차_5_끝`);
    };
    await round(1, FIRST, "회의 시작");
    // 견준 상품이 하나면 저절로 붙고, 둘 이상이면 사람이 고른다
    const pick = box.getByRole("radio", { name: styleNo });
    if (await pick.count()) await pick.check();
    await expect(box).toContainText(styleNo);
    s.note(`2차가 시작하는 때: 영상의 ${((Date.now() - began) / 1000).toFixed(1)}초`);
    await round(2, AGAIN, "보내기");
    await expect(main, "고르지 않아도 2차의 결론이 1차의 상품이다").toContainText(styleNo);
    writeFileSync(test.info().outputPath("voice.json"), JSON.stringify({ began, ...(await log()) }, null, 1));   // 영상에 목소리를 입힐 때 쓰는 때와 글

    const sent = posts.filter((p) => p.url === "/api/admin/ai/runs");
    s.note(`보낸 것: ${JSON.stringify(sent)}`);
    expect(sent).toHaveLength(2);
    expect(sent[0]).toMatchObject({ question: FIRST });
    expect(sent[1]).toMatchObject({ question: AGAIN, conversationNo: expect.any(String) });   // 상품을 고르지 않으면 서버가 앞 회차의 범위를 이어받는다
    expect(posts.filter((p) => p.url !== "/api/admin/ai/runs"), "질문 말고 보낸 것이 없다").toEqual([]);
    expect(out.filter((u) => new URL(u).origin !== new URL(ADMIN).origin && !u.startsWith("data:") && !u.startsWith("blob:")), "바깥으로 나간 요청").toEqual([]);
    const v = await log();
    expect(v.local, "이 컴퓨터 안에서만 알아듣게").toEqual([true, true]);
    expect(v.both, "듣기와 읽기가 겹치지 않는다").toBe(0);
    // DB: 같은 대화의 두 실행. 2차는 세 에이전트만 불렀다
    const runs = sql("SELECT r.RUN_NO, r.AI_RUN_STATUS_CD, (SELECT COUNT(*) FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID = r.AI_RUN_ID) FROM SYS_AI_RUN r WHERE r.AI_CONVERSATION_ID = (SELECT MAX(AI_CONVERSATION_ID) FROM SYS_AI_RUN) ORDER BY r.AI_RUN_ID");
    s.note(`DB의 회차: ${JSON.stringify(runs)}`);
    expect(runs.map((r) => r[2])).toEqual(["4", "3"]);
    expect(runs.map((r) => r[1])).toEqual(["SUCCEEDED", "SUCCEEDED"]);
    expect(approvals(), "두 회차 뒤에도 가격 변경 요청의 결재가 처음 그대로다").toEqual(asked);
    await page.waitForTimeout(1000);
    await s.shot("전체", page, true);
    s.note(`화면의 글: ${(await main.innerText()).replace(/\s+/g, " ").slice(0, 3000)}`);
    await page.goto(`${ADMIN}/ops-center/ai/${runs[1][0]}`);
    const turns = page.getByRole("region", { name: "이어 물은 회차" });
    await expect(turns.getByRole("listitem")).toHaveCount(2);
    await expect(turns.getByRole("listitem").nth(1)).toContainText("지금 보는 실행");
    await page.waitForTimeout(1500);
    await s.shot("관제_회차");
    s.save();
    await cx.close();
  });
}
