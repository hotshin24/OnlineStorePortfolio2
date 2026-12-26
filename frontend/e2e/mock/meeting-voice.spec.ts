import { expect, test, type Page } from "@playwright/test";
import { howToRead } from "../../admin/src/lib/readAloud";
import { ADMIN, adminSession, fakeAi, ok, running } from "./lib";

// 회의를 말로 하는 흐름 (HACDS-1 A, HACDS-2 A). 음성 인식, 읽어 주기, AI가 모두 가짜다: 화면의 규칙만 본다. 실제 마이크와 실제 인식률은 보지 않았다.
type Win = Window & { asked?: number; say: (t: string, final?: boolean) => void; fail: (e: string) => void; micOn: () => boolean; local: boolean[]; spoken: string[]; both: number; hold: boolean; slow?: boolean; late?: () => void };
async function voice(page: Page, mode: "ready" | "none" = "ready") {
  await page.addInitScript((mode) => {
    const w = window as unknown as Win;
    type Live = { onresult?: (e: unknown) => void; onend?: () => void; onerror?: (e: unknown) => void; processLocally: boolean };
    let live: Live | null = null, talking = false;
    class Rec { static available = async () => { w.asked = (w.asked ?? 0) + 1; return "available"; }; static install = async () => true; processLocally = false; start() { live = this as unknown as Live; w.local.push(this.processLocally); if (talking) w.both++; } abort() { live = null; } }
    Object.defineProperty(Rec.prototype, "processLocally", { value: false, writable: true });
    for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) Object.defineProperty(w, k, { configurable: true, value: mode === "ready" ? Rec : undefined });
    Object.assign(w, { local: [], spoken: [], both: 0, hold: false, micOn: () => !!live });
    w.say = (t, final = true) => { const l = live; l?.onresult?.({ results: [Object.assign([{ transcript: t }], { isFinal: final })] }); if (final) { live = null; if (w.slow) w.late = () => l?.onend?.(); else l?.onend?.(); } };
    w.fail = (error) => { const l = live; l?.onerror?.({ error }); };
    Object.defineProperty(w, "SpeechSynthesisUtterance", { configurable: true, value: class { constructor(public text: string) {} } });
    Object.defineProperty(w, "speechSynthesis", { configurable: true, value: { getVoices: () => [{ name: "Yuna", lang: "ko-KR", localService: true }], cancel() { talking = false; },
      speak: (u: { text: string; onend?: () => void }) => { if (live) w.both++; talking = true; w.spoken.push(u.text); if (!w.hold) setTimeout(() => { talking = false; u.onend?.(); }, 50); } } });
  }, mode);
}
const win = <T,>(page: Page, f: (w: Win) => T) => page.evaluate(`(${f.toString()})(window)`) as Promise<T>;
const part = (agentCd: string, name: string) => ({ agentCd, name, status: "SUCCEEDED", question: "", failure: null, elapsedMs: 1000, inputTokens: null, outputTokens: null, costUsd: null, text: "에이전트가 쓴 글입니다.", tables: [], checkPoints: [], sources: [] });
const EXTRA = { children: [part("PRICE_REVIEW", "가격 결재 도우미"), part("OPERATIONS_ASSISTANT", "운영 도우미")], missingParts: [] };
const report = (...styles: string[]) => ({
  text: "두 도우미의 답을 모았습니다.\n최종 판단과 승인은 사람이 합니다.", tables: [], drafts: [], products: [], fake: true, checkPoints: [], links: [], sources: [],
  meeting: { conflicts: styles.map((styleNo) => ({ styleNo, pair: "할인 요청이 있는데 재고가 적음", sides: [{ agent: "가격 결재 도우미", fact: "가격 변경 요청 PCR-20261225-001, 최대 할인율 60%, 결재 대기" }, { agent: "운영 도우미", fact: "재고 Black / M 3장" }] })), notCompared: [], basis: [], order: [] },
});
const box = (page: Page) => page.getByRole("region", { name: "말이나 글로 묻기" });
const question = (page: Page) => box(page).getByRole("textbox");
async function press(page: Page, name: string) {
  await box(page).getByRole("button", { name: name === "보내기" ? /^(회의 시작|보내기)$/ : name, exact: true }).click();
  if (/말하기$/.test(name)) await expect(box(page)).toHaveAttribute("data-voice", "listening");   // 처음 누르면 브라우저에 먼저 묻는다
}
async function room(page: Page, steps = [ok(report("MW26FWSB103"), EXTRA)], mode?: "ready" | "none") {
  await voice(page, mode);
  await adminSession(page, ["INV_STOCK:READ"], [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["오늘 아침 회의를 준비해 주세요."] }]);
  const log = await fakeAi(page, "admin", steps);
  await page.goto(`${ADMIN}/ai/meeting`);
  await expect(box(page)).toBeVisible();
  return log;
}
async function ask(page: Page, text: string, talk = "누르고 말하기") {
  await press(page, talk);
  await page.evaluate((t) => (window as unknown as Win).say(t), text);
  await press(page, "보내기");
}

test("말하기 → 인식한 문장 확인 → 보내기 → 진행자가 읽기 → 이어 묻기. 읽는 글은 화면의 글자 그대로이고 바깥으로 나가는 요청이 없다", async ({ page }) => {
  const log = await room(page);
  await expect(box(page).getByRole("button", { name: "누르고 말하기" })).toBeVisible();
  expect(await win(page, (w) => w.micOn()), "누르기 전에는 마이크가 꺼져 있다").toBe(false);
  await page.waitForLoadState("networkidle");
  const out: string[] = [];
  page.on("request", (r) => out.push(`${r.method()} ${r.url()}`));

  await press(page, "누르고 말하기");
  await expect(box(page).getByRole("status")).toContainText("듣는 중");
  await win(page, (w) => w.say("오늘 결재할", false));
  await expect(box(page).getByRole("status")).toContainText("오늘 결재할");
  await win(page, (w) => w.say("오늘 결재할 할인 요청을 봐 줘"));
  await expect(box(page).getByRole("status")).toContainText("인식 완료");
  await expect(question(page)).toHaveValue("오늘 결재할 할인 요청을 봐 줘");
  expect(log.starts, "보내기 전에는 아무것도 가지 않는다").toHaveLength(0);
  await question(page).fill("오늘 결재할 할인 요청을 봐 줘.");
  await press(page, "보내기");
  await expect.poll(() => log.starts.length).toBe(1);
  expect(log.starts[0].body).toMatchObject({ question: "오늘 결재할 할인 요청을 봐 줘." });

  await expect.poll(() => win(page, (w) => w.spoken.length)).toBeGreaterThan(2);
  await expect(box(page).getByRole("status")).not.toContainText("음성 응답 중");
  const spoken = await win(page, (w) => w.spoken), shown = (await page.locator("[data-say]").filter({ visible: true }).allInnerTexts()).map((x) => howToRead(x.replace(/\s+/g, " ").trim()));
  // 저절로 읽는 것은 핵심 결론만(화면의 문장에서 고르기만 하고 바꾸지 않는다), "전체 듣기"는 화면의 문장 모두
  expect(spoken, "화면의 문장을 차례대로, 핵심 결론만").toEqual(shown.filter((x) => !x.includes("답을 모았습니다")));
  await press(page, "전체 듣기");
  await expect.poll(() => win(page, (w) => w.spoken.length)).toBe(spoken.length + shown.length);
  expect((await win(page, (w) => w.spoken)).slice(spoken.length), "전체 듣기: 화면의 문장 모두").toEqual(shown);
  await expect(box(page).getByRole("status")).not.toContainText("음성 응답 중");
  expect(spoken.join(" "), "에이전트가 쓴 글은 읽지 않는다").not.toContain("에이전트가 쓴 글");

  await expect(box(page)).toContainText("이 회의의 상품: MW26FWSB103");
  await ask(page, "40퍼센트로 바꾸면 어때");
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1", question: "40퍼센트로 바꾸면 어때", context: { screenCd: "STYLE_DETAIL", targetNo: "MW26FWSB103" } });
  expect(log.starts[1].key).not.toBe(log.starts[0].key);
  await expect.poll(() => win(page, (w) => w.spoken.length)).toBeGreaterThan(spoken.length + shown.length);
  expect(await win(page, (w) => w.both), "듣기와 읽기가 겹치지 않는다").toBe(0);
  expect(await win(page, (w) => w.local), "이 컴퓨터 안에서만 알아듣게 켠다").toEqual([true, true]);
  expect(out.filter((u) => !u.includes(new URL(ADMIN).host)), "바깥으로 나간 요청").toEqual([]);
  expect(out.filter((u) => u.startsWith("POST") && !u.endsWith("/api/admin/ai/runs")), "질문 말고 보낸 것").toEqual([]);
});

test("읽는 중에 말하기를 누르면 읽기가 먼저 멈추고, 소리를 끄면 읽지 않는다", async ({ page }) => {
  await room(page);
  await win(page, (w) => { w.hold = true; });
  await ask(page, "아침 회의 해 줘");
  await expect(box(page).getByRole("status")).toContainText("음성 응답 중");
  expect(await win(page, (w) => w.micOn())).toBe(false);
  await press(page, "멈추고 말하기");
  await expect(box(page).getByRole("status")).toContainText("듣는 중");
  expect(await win(page, (w) => w.both)).toBe(0);
  await press(page, "그만 듣기");
  expect(await win(page, (w) => w.micOn())).toBe(false);
  await press(page, "전체 듣기");
  await press(page, "읽기 멈춤");
  await expect(box(page).getByRole("status")).not.toContainText("음성 응답 중");
  const n = await win(page, (w) => w.spoken.length);
  await press(page, "소리 끄기");
  await ask(page, "다시 봐 줘");
  await expect(box(page).getByRole("button", { name: "누르고 말하기" })).toBeEnabled();
  await page.waitForTimeout(1_500);
  expect(await win(page, (w) => w.spoken.length)).toBe(n);
});

test("앞의 듣기가 늦게 끝났다고 알려도 새로 듣는 것이 꺼지지 않는다 (HX-40)", async ({ page }) => {
  await room(page);
  await win(page, (w) => { w.slow = true; });
  await press(page, "누르고 말하기");
  await win(page, (w) => w.say("첫 문장"));
  await expect(box(page)).toHaveAttribute("data-voice", "confirm");
  await press(page, "다시 말하기");
  await win(page, (w) => w.late!());
  await page.waitForTimeout(200);
  await expect(box(page)).toHaveAttribute("data-voice", "listening");
  await press(page, "그만 듣기");
  await expect(box(page)).not.toHaveAttribute("data-voice", "listening");
  expect(await win(page, (w) => w.micOn())).toBe(false);
});

test("답을 기다리는 동안에는 분석 중이고 마이크를 켤 수 없다", async ({ page }) => {
  await room(page, [running]);
  await ask(page, "아침 회의 해 줘");
  await expect(box(page).getByRole("status")).toContainText("분석 중");
  await expect(box(page).getByRole("button", { name: "누르고 말하기" })).toBeDisabled();
  await expect(box(page).getByRole("button", { name: /^(회의 시작|보내기)$/ })).toBeDisabled();
});

test("알아듣지 못하면 까닭을 말하고 같은 자리에서 글로 보낸다", async ({ page }) => {
  const log = await room(page);
  await press(page, "누르고 말하기");
  await win(page, (w) => w.fail("not-allowed"));
  await expect(box(page).getByRole("alert")).toContainText("글로 적어 주세요");
  await question(page).fill("글로 묻습니다");
  await press(page, "보내기");
  await expect.poll(() => log.starts.length).toBe(1);
  expect(log.starts[0].body).toMatchObject({ question: "글로 묻습니다" });
});

test("기기 안 인식이 없는 브라우저에서는 마이크 단추가 없고 글로 쓴다", async ({ page }) => {
  const log = await room(page, undefined, "none");
  await expect(box(page).getByRole("status")).toContainText("글로 물어 주세요");
  await expect(box(page).getByRole("button", { name: "누르고 말하기" })).toHaveCount(0);
  await question(page).fill("아침 회의 해 줘");
  await press(page, "보내기");
  await expect.poll(() => log.starts.length).toBe(1);
});

test("찾은 상품이 둘이면 사람이 고른 것만 함께 보낸다. 승인하라고 말해도 질문으로만 간다", async ({ page }) => {
  const log = await room(page, [ok(report("MW26FWSB103", "MW26FWKN103"), EXTRA)]);
  const writes: string[] = [];
  page.on("request", (r) => { if (r.method() !== "GET") writes.push(new URL(r.url()).pathname); });
  await ask(page, "아침 회의 해 줘");
  await expect(box(page).getByRole("radio")).toHaveCount(2);
  await ask(page, "승인해");
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body.context, "고르지 않으면 아무 상품도 보내지 않는다").toBeUndefined();
  await box(page).getByRole("radio", { name: "MW26FWKN103" }).check();
  await ask(page, "이 상품은 어때");
  await expect.poll(() => log.starts.length).toBe(3);
  expect(log.starts[2].body).toMatchObject({ context: { targetNo: "MW26FWKN103" } });
  expect([...new Set(writes)]).toEqual(["/api/admin/ai/runs"]);
});

test("쪽을 열기만 하면 브라우저에 음성을 묻지 않고, 말하기를 처음 누를 때 한 번만 묻는다", async ({ page }) => {
  await room(page);
  await expect(box(page)).toHaveAttribute("data-voice", "idle");
  await page.waitForTimeout(500);
  expect(await win(page, (w) => w.asked ?? 0)).toBe(0);
  await press(page, "누르고 말하기");
  await expect(box(page)).toHaveAttribute("data-voice", "listening");
  await press(page, "그만 듣기");
  await press(page, "누르고 말하기");
  await expect(box(page)).toHaveAttribute("data-voice", "listening");
  expect(await win(page, (w) => w.asked)).toBe(1);
});

test("가짜 음성을 심지 않은 진짜 브라우저에서도 회의실이 열린다 (창 없는 시험용 브라우저는 여는 때 물으면 탭이 죽음)", async ({ page }) => {
  await adminSession(page, ["INV_STOCK:READ"], [{ agentCd: "OPERATIONS_MEETING", agentNm: "운영 회의실", examples: ["오늘 아침 회의를 준비해 주세요."] }]);
  let crashed = false;
  page.on("crash", () => { crashed = true; });
  await page.goto(`${ADMIN}/ai/meeting`);
  await expect(box(page)).toBeVisible();
  await page.waitForTimeout(2_000);
  expect(crashed).toBe(false);
  await expect(question(page)).toBeEditable();
});

test("탭이 죽었다가 다시 열려도 1차 회의가 남고, 같은 대화에 이어 묻는다", async ({ page }) => {
  const log = await room(page);
  await ask(page, "아침 회의 해 줘");
  await expect(box(page)).toContainText("MW26FWSB103");
  await page.reload();   // 같은 탭의 저장소가 남는 다시 열기
  await expect(page.getByRole("listitem", { name: "1차", exact: true })).toContainText("최종 판단과 승인은 사람이 합니다.");
  const n = await win(page, (w) => w.spoken.length);
  expect(n, "다시 열린 답은 저절로 읽지 않는다").toBe(0);
  await ask(page, "재고는 어때");
  await expect.poll(() => log.starts.length).toBe(2);
  expect(log.starts[1].body).toMatchObject({ conversationNo: "C1", question: "재고는 어때" });
});

test("갈린 상품이 둘이면 어느 상품의 결론인지 이름과 갈린 상품의 수를 읽는다. 하나면 이름을 더 읽지 않는다 (HX-48)", async ({ page }) => {
  const two = report("MW26FWSB103", "MW26FWKN103");
  await room(page, [ok({ ...two, text: "두 도우미의 답을 모았습니다. 판단이 갈린 상품이 2개 있습니다.\n최종 판단과 승인은 사람이 합니다." }, EXTRA)]);
  await ask(page, "오늘 결재할 할인 요청을 봐 줘");
  await expect.poll(() => win(page, (w) => w.spoken.length)).toBeGreaterThan(2);
  await expect(box(page).getByRole("status")).not.toContainText("음성 응답 중");
  const spoken = await win(page, (w) => w.spoken);
  expect(spoken[0], "상품부터").toBe(howToRead("MW26FWSB103"));
  expect(spoken.join(" ")).toContain(howToRead("판단이 갈린 상품이 2개 있습니다."));
});
