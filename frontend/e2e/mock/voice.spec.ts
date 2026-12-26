import { expect, test } from "@playwright/test";
import { addProblem, certain, createActionGate, readActions } from "../../customer/src/lib/aiActions";
import { hasLongNumber, isStopWord, listen, micAllowed, readCommand, speak, voiceSupport, type VoiceError } from "../../customer/src/lib/voice";

// 음성 쇼핑(#9)의 바탕 규칙. 브라우저 화면이 아니라 함수만 본다. 화면은 태그 트리 확인 뒤
const run = (actions: unknown, status = "SUCCEEDED") => ({ runNo: "R", status, answer: { text: "x", actions } }) as never;
const add = { type: "ADD_TO_BAG", skuId: 11, qty: 1, needs: [] };

test("허락한 동작 일곱 가지만 읽고, 하나라도 이상하면 아무것도 하지 않는다", () => {
  expect(readActions([{ type: "OPEN_PRODUCT", styleNo: "MW26FWCT101", colorCd: "BK", price: 1 }, add])).toEqual([{ type: "OPEN_PRODUCT", styleNo: "MW26FWCT101", colorCd: "BK" }, add]);
  for (const bad of [
    [{ type: "PLACE_ORDER" }], [{ type: "PAY", amount: 1 }], [{ type: "AGREE_TERMS" }], [{ type: "SET_ADDRESS" }], [add, { type: "CLICK", selector: "#pay" }],
    [add, add], [add, { type: "OPEN_BAG" }, { type: "OPEN_BAG" }, { type: "OPEN_BAG" }], [{ ...add, qty: 0 }], [{ ...add, qty: 100 }], [{ ...add, qty: 1.5 }], [{ ...add, qty: "2" }], [{ ...add, skuId: -1 }],
    [{ type: "OPEN_PRODUCT", styleNo: "../checkout" }], [{ type: "OPEN_PRODUCT", styleNo: "https://evil.example" }], [{ type: "SELECT_SIZE", styleNo: "A" }], [null], "OPEN_CHECKOUT", { type: "OPEN_CHECKOUT" }, undefined,
  ]) expect(readActions(bad), JSON.stringify(bad)).toEqual([]);
});

test("동작은 방금 물은 답에서 한 번만: 되풀이, 늦은 답, 취소, 실패, 새로고침한 답은 하지 않는다", () => {
  const g = createActionGate();
  expect(g.take("a", run([add]))).toEqual([]);           // 이 화면에서 묻지 않은 답(새로고침)
  g.arm("a");
  expect(g.take("a", run([add], "RUNNING"))).toEqual([]);
  expect(g.take("a", run([add]))).toEqual([add]);
  expect(g.take("a", run([add]))).toEqual([]);           // 같은 답 두 번
  g.arm("b");
  g.arm("c");
  expect(g.take("b", run([add]))).toEqual([]);           // 뒤에 새로 물었으면 앞 답은 늦은 답
  g.disarm();
  expect(g.take("c", run([add]))).toEqual([]);           // 취소한 뒤 도착
  for (const s of ["FAILED", "CANCELED", "PARTIALLY_SUCCEEDED"]) {
    g.arm(s);
    expect(g.take(s, run([add], s))).toEqual([]);
    expect(g.take(s, run([add]))).toEqual([]);
  }
});

test("바로 담기: 서버가 넷을 모두 확인했거나, 묻는 순간 그 사이즈가 골라져 있고 지금도 그대로일 때만 (AI-100 A)", () => {
  expect(certain([], 11, null, null)).toBe(true);
  expect(certain([], 11, 11, 11)).toBe(true);
  expect(certain(["SIZE", "COLOR"], 11, 11, 11)).toBe(true);
  expect(certain(["SIZE"], 11, null, null)).toBe(false);       // 말하지도 고르지도 않음
  expect(certain(["SIZE"], 11, 12, 12)).toBe(false);           // 골라 둔 것이 다름
  expect(certain(["QTY"], 11, 11, 11)).toBe(false);            // 수량을 말하지 않음
  expect(certain(["PRODUCT"], 11, 11, 11)).toBe(false);
  expect(certain([], 11, 11, 12)).toBe(false);                 // 기다리는 동안 다른 것을 고름
  expect(certain([], 11, 12, 12)).toBe(true);                  // 골라 둔 것이 있어도 말로 분명히 다른 것을 부탁함
  expect(readActions([{ type: "ADD_TO_BAG", skuId: 11, qty: 1 }])).toEqual([{ ...add, needs: ["QTY"] }]);   // 확인했다는 말이 없으면 확인하지 못한 것
});

test("읽어 달라는 말은 화면이 알아듣고, 사고 싶다는 말과 헷갈리지 않는다 (AI-264 A)", () => {
  for (const t of ["더 읽어 줘", "나머지도 읽어 주세요.", "나머지도", "계속 읽어줘"]) expect(readCommand(t), t).toBe("more");
  for (const t of ["다시 읽어 줘", "한 번 더 말해 줘"]) expect(readCommand(t), t).toBe("again");
  for (const t of ["더 싼 거 보여 줘", "다른 거 더 보여 줘", "하나 더 담아 줘", "다시 찾아 줘", "두 번째 거 자세히"]) expect(readCommand(t), t).toBeNull();
});

test("담기 직전 확인: 살 수 없거나 한도를 넘으면 담지 않는다", () => {
  expect(addProblem({ purchasable: true, perOrderLimitQty: 2 }, 2, 0)).toBeNull();
  expect(addProblem({ purchasable: true, perOrderLimitQty: 2 }, 1, 2)).toBe("limit");
  expect(addProblem({ purchasable: true }, 50, 50)).toBe("limit");
  expect(addProblem({ purchasable: false }, 1, 0)).toBe("unavailable");
  expect(addProblem(undefined, 1, 0)).toBe("unavailable");
});

test("그만하라는 말, 길게 이어진 숫자, 마이크를 막는 화면", () => {
  for (const t of ["그만", "그만해 줘", "취소", "취소해 줘.", "Stop!", "never mind"]) expect(isStopWord(t), t).toBe(true);
  for (const t of ["주문 취소는 어떻게 해?", "그만한 코트", "nonstop"]) expect(isStopWord(t), t).toBe(false);
  // 예문은 서버 시험 AiLongNumberTest와 같다 (막음 19, 통과 21) + 음성으로 자주 할 말
  for (const t of ["4111 1111 1111 1111", "내 번호는 010-1234-5678이야", "01012345678", "계좌 110-234-567890", "010.1234.5678", "(02) 1234-5678", "call me at 1234-5678", "555-1234", "번호 1234567", "０１０－１２３４－５６７８", "공일공 일이삼사 오육칠팔", "공일공일이삼사오육칠팔", "010 일이삼사 5678", "zero one zero one two three four five six seven eight", "One, two, three, four, five, six, seven", "01012345678원", "010-1234-5678 won", "₩500000 보내 줘 010 1234 5678", "주문 20261213-379212 전화 010-1234-5678"]) expect(hasLongNumber(t), t).toBe(true);
  for (const t of ["under ₩2,000,000", "under 2000000", "between 1000000 and 2000000", "1000000 - 2000000", "₩1234500 이하", "1234500원 이하", "1590000 won coat", "KRW 1590000", "가슴 52.5cm 키 175", "MW26FWCT001 M 있어?", "주문 20261213-379212 언제 와?", "20261213-Z9C4KD", "between 100000 and 200000", "2026-12-24에 산 것", "20261224 주문", "12월 25일 이전에 받을 수 있어?", "이 코트 사이즈 이 사람한테 맞아?", "이백오십만원 이하", "one or two coats, size three", "size 230 235 240", "일이 삼사일 걸려?",
    "키 175에 68킬로", "30만 원 이하 울 코트", "삼십만 원 이하 가방 찾아 줘", "2026년 겨울 코트 2개", "일이 있어서 이 코트 두 벌"]) expect(hasLongNumber(t), t).toBe(false);
  for (const p of ["/", "/products/A", "/category/OUTER", "/bag"]) expect(micAllowed(p), p).toBe(true);
  for (const p of ["/checkout", "/checkout/complete", "/login", "/join", "/auth/callback", "/account/orders", "/reset-password", "/find-account", "/track-order"]) expect(micAllowed(p), p).toBe(false);
});

test("어댑터: 컴퓨터 안에서 처리할 수 있을 때만 듣고, 끈 뒤에 온 결과는 버린다", async () => {
  const g = globalThis as unknown as Record<string, unknown>;
  const made: Record<string, unknown>[] = [];
  let state = "available";
  class Fake { processLocally = false; lang = ""; onresult: ((e: unknown) => void) | null = null; onerror: ((e: unknown) => void) | null = null; onend: (() => void) | null = null; aborted = false;
    constructor() { made.push(this as never); } start() {} abort() { this.aborted = true; } static available = async () => state; static install = async () => true; }
  const word = (t: string, isFinal: boolean) => ({ results: [Object.assign([{ transcript: t }], { isFinal })] });
  try {
    g.webkitSpeechRecognition = class { start() {} };               // 서버로 보내는 방식만 있는 브라우저 (Safari)
    expect(await voiceSupport("ko-KR")).toBe("unsupported");
    delete g.webkitSpeechRecognition;
    Object.defineProperty(Fake.prototype, "processLocally", { value: false, writable: true });
    g.SpeechRecognition = Fake;
    expect(await voiceSupport("ko-KR")).toBe("ready");
    state = "downloadable";
    expect(await voiceSupport("ko-KR")).toBe("download");
    state = "unavailable";
    expect(await voiceSupport("ko-KR")).toBe("unsupported");
    expect(made).toHaveLength(0);                                    // 확인만으로는 마이크를 켜지 않음
    const log: string[] = [], on = { onInterim: (t: string) => log.push(`i:${t}`), onFinal: (t: string) => log.push(`f:${t}`), onError: (e: VoiceError) => log.push(`e:${e}`), onEnd: () => log.push("end") };
    const off = listen("ko-KR", on), r = made[0] as unknown as Fake;
    expect([r.processLocally, r.lang]).toEqual([true, "ko-KR"]);
    r.onresult!(word("검은", false));
    r.onresult!(word("검은색 코트", true));
    off();
    r.onresult!(word("주문해", true));
    r.onend!();
    expect(log).toEqual(["i:검은", "f:검은색 코트", "end"]);
    expect(r.aborted).toBe(true);
    log.length = 0;
    listen("ko-KR", on);
    (made[1] as unknown as Fake).onerror!({ error: "not-allowed" });
    expect(log).toEqual(["e:denied"]);
    const said: unknown[] = [];
    g.SpeechSynthesisUtterance = class { constructor(public text: string) {} };
    g.speechSynthesis = { getVoices: () => [{ lang: "ko-KR", localService: false }], cancel() {}, speak: (u: unknown) => said.push(u) };
    expect(speak("안녕하세요", "ko-KR", () => {})).toBe(false);       // 서버 목소리뿐이면 읽지 않음
    g.speechSynthesis = { getVoices: () => [{ lang: "ko_KR", localService: true }], cancel() {}, speak: (u: unknown) => said.push(u) };
    expect(speak("안녕하세요", "ko-KR", () => {})).toBe(true);
    expect(said).toHaveLength(1);
  } finally {
    for (const k of ["SpeechRecognition", "webkitSpeechRecognition", "speechSynthesis", "SpeechSynthesisUtterance"]) delete g[k];
  }
});
