// 음성 어댑터 (#9 음성 쇼핑, 설계 초안 docs/AI집중개발_음성쇼핑_2026-12-24.md 3장). 브라우저 기능을 아는 곳은 이 파일 하나다.
// 소리는 이 컴퓨터 안에서만 글자로 바꾼다(processLocally). 안 되는 브라우저는 "못 씀"으로 답하고, 브라우저 회사 서버로 보내는 방식으로 조용히 바꾸지 않는다 (AI-98 답 대기: 보내는 방식은 만들지 않음).
// 마이크는 listen()을 부를 때만 켜지고 말 한마디가 끝나면 꺼진다. 소리를 저장하거나 우리 서버로 보내는 코드는 없다.

export type VoiceLang = "ko-KR" | "en-US";
/** download: 언어 자료를 한 번 내려받으면 쓸 수 있음 */
export type VoiceSupport = "ready" | "download" | "unsupported";
export type VoiceError = "denied" | "no-speech" | "no-mic" | "failed";
export type VoiceHandlers = { onInterim: (text: string) => void; onFinal: (text: string) => void; onError: (e: VoiceError) => void; onEnd: () => void };

type Recognition = {
  lang: string; continuous: boolean; interimResults: boolean; maxAlternatives: number; processLocally: boolean;
  onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }> & { isFinal: boolean }> }) => void) | null;
  onerror: ((e: { error: string }) => void) | null; onend: (() => void) | null;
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

/** 컴퓨터 안의 목소리로만 읽는다. 맞는 목소리가 없으면 false (화면의 글은 그대로 있음). 읽는 동안 마이크를 켜지 않는 것은 부르는 쪽 몫 */
export function speak(text: string, lang: VoiceLang, onEnd: () => void): boolean {
  const s = globalThis.speechSynthesis;
  const voice = s?.getVoices().find((v) => v.localService && v.lang.replace("_", "-").startsWith(lang.slice(0, 2)));
  if (!voice || !text.trim()) return false;
  s.cancel();
  const u = new SpeechSynthesisUtterance(text);
  u.voice = voice;
  u.lang = voice.lang;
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

/** 카드·전화·인증번호처럼 숫자가 길게 이어진 말: 보내지 않고 지운다. 한글로 읽은 숫자("공일공 일이삼사")도 본다 */
export function hasLongNumber(text: string): boolean {
  const t = text.replace(/(영|공|일|이|삼|사|오|육|륙|칠|팔|구)(?=[\s\-.]*(영|공|일|이|삼|사|오|육|륙|칠|팔|구)|\b|$|[\s\-.])/g, "0")
    .replace(/\b(zero|oh|one|two|three|four|five|six|seven|eight|nine)\b/gi, "0");
  return /\d(?:[\s\-.]*\d){6,}/.test(t);
}
