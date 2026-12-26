// 음성 어댑터 (#9 음성 쇼핑, 설계 초안 docs/AI집중개발_음성쇼핑_2026-12-24.md 3장). 브라우저 기능을 아는 곳은 이 파일 하나다.
// 소리는 이 컴퓨터 안에서만 글자로 바꾼다(processLocally). 안 되는 브라우저는 "못 씀"으로 답하고, 브라우저 회사 서버로 보내는 방식으로 조용히 바꾸지 않는다 (AI-98 답 대기: 보내는 방식은 만들지 않음).
// 마이크는 listen()을 부를 때만 켜지고 말 한마디가 끝나면 꺼진다. 소리를 저장하거나 우리 서버로 보내는 코드는 없다.

export type VoiceLang = "ko-KR" | "en-US";
/** download: 언어 자료를 한 번 내려받으면 쓸 수 있음 */
export type VoiceSupport = "ready" | "download" | "unsupported";
/** no-speech: 소리가 들어오지 않음(다른 입력 장치가 골라진 때가 많다). not-understood: 말소리는 들었지만 글이 되지 않음 */
export type VoiceError = "denied" | "no-speech" | "not-understood" | "no-mic" | "failed";
export type VoiceHandlers = { onInterim: (text: string) => void; onFinal: (text: string) => void; onError: (e: VoiceError) => void; onEnd: () => void; onSpeech?: () => void; onQuiet?: () => void };

type Recognition = {
  lang: string; continuous: boolean; interimResults: boolean; maxAlternatives: number; processLocally: boolean;
  onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }> & { isFinal: boolean }> }) => void) | null;
  onerror: ((e: { error: string }) => void) | null; onend: (() => void) | null; onspeechstart: (() => void) | null; onspeechend: (() => void) | null; onnomatch: (() => void) | null;
  start: () => void; abort: () => void;
};
type RecognitionClass = {
  new (): Recognition; prototype: object;
  available?: (o: { langs: string[]; processLocally: boolean }) => Promise<string>;
  install?: (o: { langs: string[]; processLocally: boolean }) => Promise<boolean>;
};

function recognition(): RecognitionClass | null {
  const w = globalThis as unknown as { SpeechRecognition?: RecognitionClass; webkitSpeechRecognition?: RecognitionClass };
  const c = w.SpeechRecognition ?? w.webkitSpeechRecognition;
  return c && "processLocally" in c.prototype && typeof c.available === "function" ? c : null;   // 안에서 처리할 수 있다고 밝힌 브라우저만
}

/** 기기 안 인식을 밝힌 브라우저인가. 브라우저에 묻지 않고 있는지만 본다: 쪽을 열 때는 이것만 쓴다 */
export const hasRecognition = () => recognition() !== null;

/** 언어 자료까지 준비됐는가. 창 없이 도는 시험용 브라우저(headless shell)는 이 물음에서 탭이 죽는다(보통 Chrome 159와 새 headless 161은 괜찮음). 쪽을 여는 것만으로는 부르지 않는다 */
export async function voiceSupport(lang: VoiceLang): Promise<VoiceSupport> {
  const c = recognition();
  if (!c) return "unsupported";
  try {
    const s = await c.available!({ langs: [lang], processLocally: true });
    return s === "available" ? "ready" : (s === "downloadable" || s === "downloading") && c.install ? "download" : "unsupported";
  } catch {
    return "unsupported";
  }
}

/** 언어 자료 내려받기. 고객이 단추를 눌렀을 때만 부른다 */
export async function installVoice(lang: VoiceLang): Promise<boolean> {
  try {
    return (await recognition()?.install?.({ langs: [lang], processLocally: true })) === true;
  } catch {
    return false;
  }
}

const ERRORS: Record<string, VoiceError> = { "not-allowed": "denied", "service-not-allowed": "denied", "no-speech": "no-speech", "audio-capture": "no-mic" };

/** 한마디 듣기. 돌려준 함수를 부르면 바로 끄고, 그 뒤에 온 결과는 버린다 */
export function listen(lang: VoiceLang, on: VoiceHandlers): () => void {
  const c = recognition();
  let live = true;
  const end = () => {
    if (!live) return;
    live = false;
    on.onEnd();
  };
  if (!c) {
    on.onError("failed");
    end();
    return () => {};
  }
  const r = new c();
  Object.assign(r, { lang, continuous: false, interimResults: true, maxAlternatives: 1, processLocally: true });
  r.onresult = (e) => {
    if (!live) return;
    const all = Array.from(e.results);
    const text = all.map((x) => x[0].transcript).join("").trim();
    if (text) (all.every((x) => x.isFinal) ? on.onFinal : on.onInterim)(text);
  };
  r.onerror = (e) => {
    if (live && e.error !== "aborted") on.onError(ERRORS[e.error] ?? "failed");
  };
  r.onspeechstart = () => {
    if (live) on.onSpeech?.();
  };
  r.onspeechend = () => {
    if (live) on.onQuiet?.();
  };
  r.onnomatch = () => {
    if (live) on.onError("not-understood");
  };
  r.onend = end;
  const off = () => {
    end();
    r.abort();
  };
  try {
    r.start();
  } catch {
    on.onError("failed");
    off();
  }
  return off;
}

/** 지금 쓰는 마이크 이름(예: "MacBook Air Microphone"). 고객이 마이크를 허용한 뒤에만 브라우저가 알려 준다. 화면 안내에만 쓰고 저장하거나 보내지 않는다 */
export async function micName(): Promise<string | null> {
  try {
    const mics = (await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === "audioinput" && d.label);
    const label = (mics.find((d) => d.deviceId === "default") ?? mics[0])?.label;
    return label ? label.replace(/^(Default|기본값?)\s*-\s*/i, "").replace(/\s*\((Built-in|내장)\)$/i, "") : null;
  } catch {
    return null;
  }
}

/** 이 컴퓨터 안의 목소리 */
export const localVoices = (lang: VoiceLang) => (globalThis.speechSynthesis?.getVoices() ?? []).filter((v) => v.localService && v.lang.replace("_", "-").startsWith(lang.slice(0, 2)));

/** 컴퓨터 안의 목소리로만 읽는다. 맞는 목소리가 없으면 false (화면의 글은 그대로 있음). 읽는 동안 마이크를 켜지 않는 것은 부르는 쪽 몫. prefer: 먼저 고를 목소리 이름 (없으면 첫째). tone: 높낮이와 빠르기 */
export function speak(text: string, lang: VoiceLang, onEnd: () => void, prefer: string[] = [], tone?: { pitch: number; rate: number }): boolean {
  const s = globalThis.speechSynthesis, all = localVoices(lang);
  const voice = prefer.map((n) => all.find((v) => v.name.includes(n))).find(Boolean) ?? all[0];
  if (!voice || !text.trim()) return false;
  s.cancel();
  const u = new SpeechSynthesisUtterance(text);
  u.voice = voice;
  u.lang = voice.lang;
  if (tone) Object.assign(u, tone);
  u.onend = u.onerror = onEnd;
  s.speak(u);
  return true;
}
export const stopSpeaking = () => globalThis.speechSynthesis?.cancel();

/** 마이크를 켤 수 없는 화면: 비밀번호, 인증번호, 카드, 주소를 넣는 곳 (설계 초안 2장 6) */
const NO_MIC = ["/checkout", "/login", "/join", "/auth", "/find-account", "/reset-password", "/account", "/track-order"];
export const micAllowed = (path: string) => !NO_MIC.some((p) => path === p || path.startsWith(`${p}/`));

/** 앱이 바로 알아듣는 말. AI를 부르지 않는다 */
export const isStopWord = (text: string) => /^(그만|그만해|그만해줘|취소|취소해|취소해줘|멈춰|멈춰줘|stop|cancel|never ?mind)$/i.test(text.replace(/[\s.,!?。]+/g, (m) => (/\s/.test(m) ? " " : "")).trim().replace(/([가-힣]) (?=[가-힣])/g, "$1"));

/** 읽어 주기에 관한 말. AI를 부르지 않고 화면이 이미 가진 것을 읽는다 (AI-264 A). more: 다음 상품들, again: 방금 읽은 것 */
export function readCommand(text: string): "more" | "again" | null {
  const t = text.replace(/[\s.,!?。]+/g, "");
  if (/^(더|계속|나머지|나머지도|다음|다음거|다음것도|더계속)(읽어|들려|말해)(줘|주세요|줄래)$|^(나머지도|나머지는|더읽어)$/.test(t)) return "more";
  return /^(다시|한번더|다시한번)(읽어|들려|말해)(줘|주세요|줄래)$/.test(t) ? "again" : null;
}

// 카드·전화·계좌번호 같은 긴 숫자: 보내지 않고 지운다. 기준은 서버(backend AiLongNumber)이고 같은 정규식이다. 바꿀 때 두 곳을 함께 고친다
const SAFE = new RegExp(
  "\\b20[0-9]{6}-[A-Z0-9]{6}\\b" + // 주문번호
    "|(?<![0-9-])(?:19|20)[0-9]{2}(?:[-./][0-9]{1,2}[-./][0-9]{1,2}|(?:0[1-9]|1[0-2])(?:0[1-9]|[12][0-9]|3[01]))(?![0-9-])" + // 날짜
    "|(?:₩|\\bKRW|\\bwon) ?[0-9]{1,10}(?![0-9 -]*[0-9])" +
    "|(?<![0-9])(?<![0-9][ -])(?:2[0-9]|3[01])[05](?: (?:2[0-9]|3[01])[05])+(?![ -]?[0-9])" + // 신발 사이즈 목록
    "|(?<![0-9])(?<![0-9][ -])[0-9]{1,10} ?(?:원|won\\b|KRW\\b)",
  "gi",
);
const NINE = /[0-9](?:[ .()-]{0,2}[0-9]){8,}/;
const SEVEN = /(?<![0-9])(?:[0-9]{3,4}-[0-9]{4}|(?![0-9]*000(?![0-9]))[0-9]{7,8})(?![0-9])/;
const KO = "공영일이삼사오육륙칠팔구", KO_DIGIT = "001234566789";
const READ_KO = new RegExp(`[${KO}](?:[ -]?[${KO}]){6,}`);
const EN = "(?:zero|oh|one|two|three|four|five|six|seven|eight|nine)";
const READ_EN = new RegExp(`\\b${EN}(?:[ ,-]{1,2}${EN}){6,}\\b`, "i");
export function hasLongNumber(text: string): boolean {
  const s = text.normalize("NFKC").replace(SAFE, "#");
  return [NINE, SEVEN, READ_KO, READ_EN].some((r) => r.test(s)) || NINE.test(s.replace(new RegExp(`[${KO}]`, "g"), (c) => KO_DIGIT[KO.indexOf(c)]));
}
