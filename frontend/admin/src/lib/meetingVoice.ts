import { useCallback, useEffect, useRef, useState } from "react";
import { howToRead, toRead } from "./readAloud";
import { calledAgent, HOST_VOICE, voiceOf } from "./callAgent";
import { hasRecognition, installVoice, localVoices, isStopWord, listen, speak, stopSpeaking, voiceSupport, type VoiceError, type VoiceSupport } from "./voice";

// 회의를 말로 하는 흐름 (HACDS-1 A, HACDS-2 A): 누르고 말하기 → 인식한 문장 확인 → 보내기 → 답 → 진행자가 읽기 → 다시 누르고 말하기.
// 지키는 것: 누르기 전에는 마이크가 켜지지 않음 · 인식한 문장은 사람이 [보내기]를 눌러야 감 · 읽는 동안 마이크는 꺼짐 · 읽는 글은 화면에 보이는 글자이고 읽는 법만 바꿈(readAloud.ts) ·
// 말은 이 컴퓨터 안에서만 글자로 바꾸고(AI-98 A), 안 되는 브라우저면 글로만 씀. 소리를 저장하거나 보내지 않음

/**
 * 회의의 상태는 언제나 이 가운데 하나다. 화면은 이 값 하나로 전체의 모습을 정한다.
 *   checking 처음 말하기를 눌러 브라우저에 확인하는 중 · unsupported 음성을 못 씀(글만) · download 언어 자료가 필요함
 *   idle 대기 → listening 듣는 중 → confirm 인식 완료(고치기) → sending 보냄 → waiting 분석 중 → reading 음성 응답 중 → idle
 *   failed 듣거나 읽지 못함: 같은 자리에서 글로 쓰거나 다시 말하면 벗어난다
 * 글로 물어도 sending부터는 같은 길이다.
 */
export type VoiceState = "checking" | "unsupported" | "download" | "idle" | "listening" | "confirm" | "sending" | "waiting" | "reading" | "failed";
export const VOICE_STATE: Partial<Record<VoiceState, string>> = { checking: "음성 준비 중", listening: "듣는 중", confirm: "인식 완료", sending: "보냄", waiting: "분석 중", reading: "음성 응답 중", failed: "글로 물어 주세요" };
type Phase = "idle" | "checking" | "listening" | "confirm" | "reading" | "failed";
/** 답을 기다리는 일이 먼저다: 그동안에는 듣지도 읽지도 않는다. accepted = 서버가 회의를 받았는가 */
/** support: 아직 묻지 않았으면 null. 말하기를 처음 누를 때 묻는다 */
export function voiceState(support: VoiceSupport | null, phase: Phase, busy: boolean, accepted: boolean): VoiceState {
  if (busy) return accepted ? "waiting" : "sending";
  if (phase === "reading" || phase === "failed" || phase === "checking") return phase;   // 듣지 못하는 브라우저도 읽을 수는 있다
  return support === "ready" || support === null ? phase : support;
}

const ERRORS: Record<VoiceError, string> = {
  denied: "마이크가 막혀 있습니다. 브라우저 설정에서 허용하거나 글로 적어 주세요.",
  "no-mic": "마이크를 찾지 못했습니다. 글로 적어 주세요.",
  "no-speech": "말소리가 들어오지 않았습니다. 다시 말하거나 글로 적어 주세요.",
  "not-understood": "말소리는 들어왔지만 알아듣지 못했습니다. 다시 말하거나 글로 적어 주세요.",
  failed: "음성 인식이 멈췄습니다. 글로 적어 주세요.",
};
const NO_VOICE = "이 컴퓨터에 한국어 목소리가 없어 읽지 못합니다. 화면의 글로 확인해 주세요.";
/** 인식기가 오류도 결과도 주지 않는 때가 실제로 있다. 말없이 켜 두지 않는다 */
const SILENCE_MS = 15_000;

/** 상품 이름과 세는 말은 답보다 늦게 온다. 글자가 이만큼 그대로여야 읽기 시작한다 */
const STILL_MS = 400, STILL_TRIES = 15;

const clean = (s: string | null) => (s ?? "").replace(/\s+/g, " ").trim();
/**
 * 읽을 문장: data-say를 붙인 요소의, 지금 보이는 글자. 따로 만든 글을 읽지 않으므로 화면과 말이 달라질 수 없다.
 * data-say는 서버의 값과 서버의 문장으로 만든 글에만 붙인다. 에이전트(AI)가 쓴 글에는 붙이지 않는다
 */
export function sayLines(root: Element | null): string[] {
  if (!root) return [];
  return [...(root.matches("[data-say]") ? [root] : []), ...root.querySelectorAll("[data-say]")].filter((e) => e.checkVisibility()).map((e) => clean(e.textContent)).filter(Boolean);
}

/** @param busy 답을 기다리는 중. perAgent는 한 에이전트에게만 물은 답을 그 목소리로 읽는가(28일에는 켜지 않음). accepted는 서버가 회의를 받았는가(주지 않으면 받은 것으로 봄). onSend가 false를 돌려주면 보내지 못한 것이고 문장이 그대로 남는다 */
export function useMeetingVoice({ busy, accepted = true, perAgent = false, onSend }: { busy: boolean; accepted?: boolean; perAgent?: boolean; onSend: (text: string) => boolean }) {
  const [support, setSupport] = useState<VoiceSupport | null>(() => (hasRecognition() ? null : "unsupported"));
  const [phase, setPhase] = useState<Phase>("idle");
  const [interim, setInterim] = useState("");
  const [draft, setDraft] = useState("");
  const [sound, setSound] = useState(false);
  const [muted, mute] = useState(false);
  const [saying, setSaying] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const off = useRef<(() => void) | null>(null);
  const hearing = useRef(0);   // 듣기의 차례. 끝난 듣기가 늦게 보낸 알림이 새로 듣는 것을 끄지 않게 (HX-40)
  const silence = useRef<ReturnType<typeof setTimeout>>(undefined);
  const gone = useRef(false), asking = useRef(false);
  const turn = useRef(0);   // 읽기의 차례. 멈추면 올라가고, 옛 차례의 다음 문장은 읽지 않는다

  const waiting = useRef(busy);
  useEffect(() => { waiting.current = busy; }, [busy]);

  const micOff = useCallback(() => {
    hearing.current++;
    clearTimeout(silence.current);
    off.current?.();
    off.current = null;
    setInterim("");
    setPhase((p) => (p === "listening" ? "idle" : p));
  }, []);
  const stop = useCallback(() => {
    turn.current++;
    stopSpeaking();
    setSaying(null);
    setPhase((p) => (p === "reading" ? "idle" : p));
  }, []);

  useEffect(() => {
    globalThis.speechSynthesis?.getVoices();   // 처음 부르면 비어 있는 브라우저가 있어 미리 부른다
    const hide = () => document.hidden && (micOff(), stop());
    gone.current = false;
    document.addEventListener("visibilitychange", hide);
    return () => {
      gone.current = true;
      document.removeEventListener("visibilitychange", hide);
      micOff();
      stop();
    };
  }, [micOff, stop]);

  const fail = (e: VoiceError) => {
    micOff();
    setPhase("failed");
    setError(ERRORS[e]);
  };

  /** 말하기 단추. 한 번 누르면 한마디를 듣고 스스로 꺼진다. 듣는 중에 다시 누르면 그만둔다 */
  async function press() {
    if (busy || asking.current || support === "unsupported" || support === "download") return;
    if (off.current) return micOff();
    stop();   // 읽는 소리가 마이크로 들어오지 않게 먼저 멈춘다
    setError(null);
    if (support === null) {
      asking.current = true;
      setPhase("checking");
      const s = await voiceSupport("ko-KR");
      asking.current = false;
      if (gone.current) return;
      setSupport(s);
      setPhase("idle");
      if (s !== "ready" || document.hidden || waiting.current) return;   // 묻는 사이에 글로 보냈으면 듣지 않는다
    }
    setSound(false);
    setPhase("listening");
    const rest = () => {
      clearTimeout(silence.current);
      silence.current = setTimeout(() => fail("no-speech"), SILENCE_MS);
    };
    rest();
    const me = ++hearing.current, mine = <A extends unknown[]>(f: (...a: A) => void) => (...a: A) => { if (hearing.current === me) f(...a); };
    off.current = listen("ko-KR", {
      onInterim: mine((t: string) => { rest(); setSound(true); setInterim(t); }),
      onSpeech: mine(() => setSound(true)),
      onQuiet: mine(() => setSound(false)),
      onFinal: mine((t: string) => {
        micOff();   // 한마디가 끝났다. 끝 알림을 기다리지 않고 바로 끈다
        if (isStopWord(t)) return setPhase("idle");
        setDraft(t.slice(0, 1000));
        setPhase("confirm");
      }),
      onError: mine(fail),
      onEnd: mine(() => {
        off.current = null;
        clearTimeout(silence.current);
        setInterim("");
        setPhase((p) => (p === "listening" ? "idle" : p));
      }),
    });
  }

  function send() {
    const t = draft.trim();
    if (!t || busy) return;
    micOff();
    stop();
    if (!onSend(t)) return;
    setDraft("");
    setError(null);
    setPhase("idle");
  }

  /** 화면의 글을 차례로 읽는다. answered: 이번에 답한 에이전트(에이전트별 목소리를 켰을 때만 쓴다). all: 화면의 글을 모두 읽는다("전체 듣기"). 없으면 핵심만(toRead). 소리를 껐거나, 듣는 중이거나, 확인할 문장이 있으면 읽지 않는다 */
  function read(root: Element | null, answered: string[] = [], all = false) {
    const { names, tone } = perAgent ? voiceOf(answered, localVoices("ko-KR").map((x) => x.name)) : HOST_VOICE;
    if (muted || off.current || phase === "confirm" || !sayLines(root).length) return;
    stop();
    const mine = turn.current;
    let lines: string[] = [];
    const still = (tries: number) => {
      if (turn.current !== mine) return;
      const now = all ? sayLines(root) : toRead(sayLines(root));
      if (tries && now.join("\n") !== lines.join("\n")) {
        lines = now;
        return void setTimeout(() => still(tries - 1), STILL_MS);
      }
      lines = now;
      next(0);
    };
    const next = (i: number) => {
      if (turn.current !== mine) return;
      if (i >= lines.length) return stop();
      setSaying(lines[i]);
      if (!speak(howToRead(lines[i]), "ko-KR", () => next(i + 1), names, tone)) {
        stop();
        setPhase("failed");
        setError(NO_VOICE);
      }
    };
    setPhase("reading");
    setError(null);
    still(STILL_TRIES);
  }

  const state = voiceState(support, phase, busy, accepted);
  return {
    state, interim, draft, setDraft, sound, saying, error, muted, press: (): void => { void press(); }, send, read, stop,
    /** 보내려는 문장이 부른 에이전트. 서버가 그 에이전트만 부르게 된 뒤에 쓴다. 보내기 전에 화면에 보이고 사람이 뗄 수 있어야 한다 */
    called: calledAgent(draft),
    discard: () => (setDraft(""), setError(null), setPhase("idle")),
    setMuted: (v: boolean) => (v && stop(), mute(v)),
    install: async () => {
      setPhase("checking");
      await installVoice("ko-KR");
      setSupport(await voiceSupport("ko-KR"));
      setPhase("idle");
    },
  };
}
export type MeetingVoice = ReturnType<typeof useMeetingVoice>;
