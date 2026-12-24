"use client";

import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { addToBag, readBag, removeFromBag, setBagQty } from "@/components/layout/bag";
import { useSession } from "@/components/layout/session";
import form from "@/components/ui/Form.module.css";
import { AGENT, aiApi, VOICE_ENABLED } from "@/lib/ai";
import { addProblem, createActionGate, type AiAction } from "@/lib/aiActions";
import { isDone, readAnswer, useAiConversation, type AiContext } from "@/lib/aiRun";
import { channelFromUserAgent } from "@/lib/channel";
import { formatPrice } from "@/lib/format";
import { productHref } from "@/lib/product";
import { hasLongNumber, isStopWord, listen, micAllowed, micName, speak, stopSpeaking, type VoiceError } from "@/lib/voice";
import { closeDock, markVoiceCheckout, setAiFocus, useAiFocus, useDock } from "@/lib/voiceStore";
import { TurnState } from "./AiConversation";
import styles from "./VoiceDock.module.css";

// 음성 쇼핑 막대 (#9). 화면을 덮지 않아 도우미가 가리킨 상품이 보인다. 태그 트리: docs/AI설계_6번인계_음성화면_2026-12-24.md [사용자 확인 전]
// 지키는 것: 마이크는 단추를 누를 때만 켜짐 · 막는 화면에서는 단추가 없음 · 담기는 고객이 보고 있는 바로 그 사이즈만 바로, 나머지는 단추로(AI-100 A) · 주문과 결제는 이 막대에 없음
const SILENCE_MS = 15_000, MAX_SPOKEN = 300;
const ERRORS: Record<VoiceError, string> = {
  denied: "The microphone is blocked. You can allow it in your browser settings, or type below.",
  "no-mic": "We couldn't find a microphone. You can type below.",
  "no-speech": "We didn't hear anything. Try again, or type below.",
  "not-understood": "We heard you but couldn't make out the words. Try again, or type below.",
  failed: "Voice stopped working. You can type below.",
};
type Sku = { skuId: number; styleNo: string; styleNm: string; colorCd: string; colorDisplayNm: string; sizeCd: string; salePriceAmt: number | null; purchasable: boolean; perOrderLimitQty?: number };
type Done = { text: string; undo?: { skuId: number; qty: number } };

async function readSku(skuId: number): Promise<Sku | undefined> {
  try {
    const r = await fetch(`/api/products/skus?ids=${skuId}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
    return r.ok ? ((await r.json()) as Sku[]).find((k) => k.skuId === skuId) : undefined;
  } catch {
    return undefined;
  }
}
const inBag = (skuId: number) => readBag().find((l) => l.skuId === skuId)?.qty ?? 0;

export function VoiceDock() {
  const dock = useDock();
  const { status } = useSession();
  // 로그아웃하면 닫는다. 대화 글은 로그아웃 처리(clearAiStorage)가 지운다
  useEffect(() => {
    if (status === "signedOut") closeDock();
  }, [status]);
  return VOICE_ENABLED && dock && status === "signedIn" ? <Dock mode={dock} /> : null;
}

function Dock({ mode }: { mode: "voice" | "type" }) {
  const router = useRouter();
  const path = usePathname();
  const allowed = micAllowed(path);
  const c = useAiConversation(aiApi, AGENT.voice, AGENT.voice);
  const [gate] = useState(createActionGate);
  const [text, setText] = useState("");
  const [interim, setInterim] = useState("");
  const [listening, setListening] = useState(false);
  const [speaking, setSpeaking] = useState(false);
  const [readAloud, setReadAloud] = useState(mode === "voice");
  const [showAll, setShowAll] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [offer, setOffer] = useState<{ sku: Sku; qty: number } | null>(null);
  const [done, setDone] = useState<Done | null>(null);
  const [mic, setMic] = useState<string | null>(null);   // 소리가 들어오지 않았을 때만: 지금 골라진 마이크 이름
  const off = useRef<(() => void) | null>(null);
  const heard = useRef(false);
  const silence = useRef<ReturnType<typeof setTimeout>>(undefined);
  const heading = useRef<HTMLHeadingElement>(null);
  const goingTo = useRef<string | null>(null);
  const seen = useRef<number | null>(null);   // 마지막 질문을 할 때 화면에 골라져 있던 사이즈
  const last = c.turns[c.turns.length - 1];

  const micOff = useCallback(() => {
    clearTimeout(silence.current);
    off.current?.();
    off.current = null;
  }, []);
  const quiet = useCallback(() => {
    stopSpeaking();
    setSpeaking(false);
  }, []);

  useEffect(() => heading.current?.focus(), []);
  // 쪽이 바뀌면 마이크를 끈다. 도우미가 옮긴 것이 아니면(고객이 직접 이동) 도는 답의 동작도 버린다
  useEffect(() => {
    micOff();
    if (goingTo.current !== path) gate.disarm();
    goingTo.current = null;
  }, [path, micOff, gate]);
  useEffect(() => {
    const hide = () => {
      if (document.hidden) micOff();
    };
    document.addEventListener("visibilitychange", hide);
    return () => {
      document.removeEventListener("visibilitychange", hide);
      micOff();
      stopSpeaking();
      setAiFocus(null);
      gate.disarm();
    };
  }, [micOff, gate]);

  // 가리킨 것이 막대 뒤에 있으면 보이는 자리까지만 굴린다. 옮겨 간 쪽이 그려질 때까지 잠깐 기다린다. 막대 안의 카드는 뺀다
  const focus = useAiFocus();
  useEffect(() => {
    if (!focus) return;
    let left = 20;
    const t = setInterval(() => {
      const el = document.querySelector("main [data-ai-focus]");
      if (el) el.scrollIntoView({ block: "nearest", behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" });
      if (el || !--left) clearInterval(t);
    }, 150);
    return () => clearInterval(t);
  }, [focus, path]);

  const go = useCallback(
    (href: string) => {
      goingTo.current = href.split("?")[0];
      router.push(href);
    },
    [router],
  );

  /** 담는 순간의 판매 가능과 한도를 다시 보고 담는다. 되돌리면 담기 전 수량으로 */
  const add = useCallback(async (skuId: number, qty: number) => {
    const now = await readSku(skuId), before = inBag(skuId);
    const bad = addProblem(now, qty, before);
    if (bad || addToBag(skuId, qty) === "full") {
      setError(bad === "limit" ? "You've reached the limit for this item." : bad ? "That size isn't available." : "Your bag is full.");
      return;
    }
    setAiFocus({ styleNo: now!.styleNo, skuId });
    setDone({ text: `Added ${now!.styleNm}, ${now!.colorDisplayNm}, ${now!.sizeCd} × ${qty} to your bag.`, undo: { skuId, qty: before } });
  }, []);

  const perform = useCallback(
    async (actions: AiAction[]) => {
      for (const a of actions) {
        if (a.type === "HIGHLIGHT") setAiFocus({ styleNo: a.styleNo, colorCd: a.colorCd });
        else if (a.type === "OPEN_PRODUCT") {
          setAiFocus({ styleNo: a.styleNo, colorCd: a.colorCd });
          go(productHref(a.styleNo, a.colorCd));
        } else if (a.type === "SELECT_COLOR" || a.type === "SELECT_SIZE") {
          setAiFocus(a.type === "SELECT_COLOR" ? { styleNo: a.styleNo, colorCd: a.colorCd } : { styleNo: a.styleNo, skuId: a.skuId });
          if (!window.location.pathname.endsWith(`/products/${a.styleNo}`)) go(productHref(a.styleNo));
        } else if (a.type === "ADD_TO_BAG") {
          const sku = await readSku(a.skuId);
          const bad = addProblem(sku, a.qty, inBag(a.skuId));
          if (bad) setError(bad === "limit" ? "You've reached the limit for this item." : "That size isn't available.");
          // 확실할 때만 바로 담는다: 묻기 전에 이미 골라져 있던 사이즈이고, 그 상품 쪽을 보고 있음. 아니면 무엇을 담는지 보이고 단추로
          else if (seen.current === a.skuId && window.location.pathname === `/products/${sku!.styleNo}`) await add(a.skuId, a.qty);
          else setOffer({ sku: sku!, qty: a.qty });
        } else if (a.type === "OPEN_BAG") go("/bag");
        else {
          markVoiceCheckout(true);
          go("/checkout");
        }
      }
    },
    [go, add],
  );

  // 끝난 답: 읽어 주고, 동작은 한 번만 (createActionGate)
  const spoken = useRef<string | null>(null);
  useEffect(() => {
    if (!last?.run || !isDone(last.run) || spoken.current === last.key) return;
    const actions = gate.take(last.key, last.run);
    const fresh = spoken.current !== null;
    spoken.current = last.key;
    void Promise.resolve().then(() => {
      if (fresh && readAloud && last.run?.status !== "CANCELED") {
        const say = readAnswer(last.run?.answer)?.text.slice(0, MAX_SPOKEN);
        if (say) setSpeaking(speak(say, "ko-KR", () => setSpeaking(false)));
      }
      return perform(actions);
    });
  }, [last, gate, perform, readAloud]);

  function send(raw: string) {
    const q = raw.trim();
    if (!q) return;
    quiet();
    setInterim("");
    setError(null);
    if (isStopWord(q)) {
      setText("");
      setOffer(null);
      gate.disarm();
      if (c.busy) c.cancel();
      setDone({ text: "Stopped." });
      return;
    }
    if (hasLongNumber(q)) {
      setText("");
      setError("For your safety, please don't say card, phone or ID numbers. We didn't send that.");
      return;
    }
    if (c.busy) {
      setText(q);
      return;
    }
    setDone(null);
    setOffer(null);
    seen.current = focus?.skuId ?? null;
    setAiFocus(null);
    const styleNo = /^\/products\/([A-Z0-9]+)$/.exec(path)?.[1];
    const context: AiContext = styleNo ? { screenCd: "VOICE_PRODUCT", targetNo: styleNo } : { screenCd: path === "/bag" ? "VOICE_BAG" : "VOICE_LIST" };
    spoken.current ??= "";
    const key = c.ask(q, context);
    if (key) {
      gate.arm(key);
      setText("");
    }
  }

  // 듣는 동안 답이 끝나거나 쪽이 바뀌어도 지금의 상태로 보낸다
  const latest = useRef(send);
  useEffect(() => {
    latest.current = send;
  });

  /** 소리가 들어오지 않은 것과 알아듣지 못한 것을 구분한다. 앞의 것은 입력 장치가 다른 때가 많아 지금 마이크 이름을 함께 알린다 */
  function micFailed(e: VoiceError) {
    const why = e === "no-speech" && heard.current ? "not-understood" : e;
    setError(ERRORS[why]);
    if (why === "no-speech") void micName().then((n) => setMic(n ?? ""));
  }

  function startMic() {
    quiet();
    heard.current = false;
    setMic(null);
    setError(null);
    setInterim("");
    setListening(true);
    const rest = () => {
      clearTimeout(silence.current);
      // 인식기가 오류도 결과도 주지 않는 때가 실제로 있다(Chrome 159에서 봄). 말없이 꺼지지 않게 알린다
      silence.current = setTimeout(() => (micOff(), setInterim(""), micFailed("no-speech")), SILENCE_MS);
    };
    rest();
    off.current = listen("ko-KR", {
      onInterim: (t) => (rest(), setInterim(t)),
      // 알아들은 글은 입력칸에 넣고 보낸다. "그만"과 긴 숫자는 여기서 걸러진다
      onFinal: (t) => (setText(t), latest.current(t)),
      onSpeech: () => (heard.current = true),
      onError: micFailed,
      onEnd: () => {
        clearTimeout(silence.current);
        setListening(false);
      },
    });
  }

  function undo(u: NonNullable<Done["undo"]>) {
    if (u.qty) setBagQty(u.skuId, u.qty);
    else removeFromBag(u.skuId);
    setDone({ text: "Removed from your bag." });
  }

  const end = (
    <button type="button" className={form.textLink} onClick={closeDock}>
      End
    </button>
  );
  if (!allowed)
    return (
      <section className={styles.dock} aria-label="Voice shopping" data-voice-dock="small">
        <p className={styles.row} role="status">
          The microphone is off here. Please fill in this page yourself. {end}
        </p>
      </section>
    );

  const turns = showAll ? c.turns : c.turns.slice(-1);
  const state = listening ? interim || "Listening…" : speaking ? "Speaking…" : mode === "voice" ? "Microphone off" : "";
  return (
    <section className={styles.dock} aria-label="Voice shopping" data-voice-dock="full">
      <div className={styles.row}>
        <h2 ref={heading} tabIndex={-1}>
          Voice shopping
        </h2>
        {c.turns.length > 1 && (
          <button type="button" className={form.textLink} aria-expanded={showAll} aria-controls="voice-log" onClick={() => setShowAll(!showAll)}>
            {showAll ? "Show latest" : "Show conversation"}
          </button>
        )}
        <label className={form.check}>
          <input
            type="checkbox"
            checked={readAloud}
            onChange={(e) => {
              setReadAloud(e.target.checked);
              if (!e.target.checked) quiet();
            }}
          />
          <span>Read answers aloud</span>
        </label>
        {end}
      </div>
      <div id="voice-log" className={styles.log} role="log" aria-label="Questions and answers" tabIndex={0}>
        {c.turns.length === 0 && <p>Try “검은색 코트 보여 줘” or “30만 원 이하 가방 찾아 줘”.</p>}
        {turns.map((t) => (
          <div key={t.key}>
            <p className={styles.question}>{t.question || "Loading your question…"}</p>
            <TurnState
              turn={t}
              busy={c.busy}
              numbered
              onRetry={() => {
                const key = c.retry(t);
                if (key) gate.arm(key);
              }}
              onCancel={() => {
                gate.disarm();
                c.cancel();
              }}
            />
          </div>
        ))}
        {error && (
          <p className={form.alert} role="alert">
            {error}
            {mic !== null && error === ERRORS["no-speech"] && (
              <>
                <br />
                {mic ? `Your microphone is set to “${mic}”. ` : ""}If that isn&apos;t the one you&apos;re speaking into, choose another input in your computer&apos;s sound settings and start again.
              </>
            )}
          </p>
        )}
        {offer && (
          <div className={styles.row} role="group" aria-label="Add to bag?">
            <p>
              {offer.sku.styleNm} · {offer.sku.colorDisplayNm} · Size {offer.sku.sizeCd} × {offer.qty}
              {offer.sku.salePriceAmt != null && ` · ${formatPrice(offer.sku.salePriceAmt * offer.qty)}`}
            </p>
            <button type="button" className={styles.small} onClick={() => {
                setOffer(null);
                void add(offer.sku.skuId, offer.qty);
              }}>
              Add to bag
            </button>
            <button type="button" className={form.textLink} onClick={() => setOffer(null)}>
              Not now
            </button>
          </div>
        )}
        {done && (
          <p role="status">
            {done.text}{" "}
            {done.undo && (
              <button type="button" className={form.textLink} onClick={() => undo(done.undo!)}>
                Undo
              </button>
            )}
          </p>
        )}
      </div>
      <form
        className={styles.ask}
        onSubmit={(e) => {
          e.preventDefault();
          micOff();
          send(text);
        }}
      >
        {mode === "voice" && (
          <button type="button" className={styles.mic} aria-pressed={listening} onClick={listening ? micOff : startMic}>
            {listening ? "Stop listening" : "Start listening"}
          </button>
        )}
        <label>
          <span className={form.srOnly}>Your request</span>
          <input type="text" maxLength={1000} placeholder="Type or say what you're looking for" value={text} onChange={(e) => setText(e.target.value)} autoComplete="off" />
        </label>
        <button type="submit" className={styles.small} disabled={c.busy || !text.trim()}>
          Send
        </button>
      </form>
      {state && (
        <p className={styles.state} role="status">
          {state}
        </p>
      )}
    </section>
  );
}
