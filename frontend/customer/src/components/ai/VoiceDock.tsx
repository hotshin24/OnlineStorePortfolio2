"use client";

import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { addToBag, qtyInBag, removeFromBag, setBagQty } from "@/components/layout/bag";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import { AGENT, aiApi, SIZE_ENABLED, useAgents, VOICE_ENABLED } from "@/lib/ai";
import { addProblem, certain, createActionGate, type AiAction } from "@/lib/aiActions";
import { isDone, readAnswer, useAiConversation, type AiContext, type AiFollow, type AiTurn } from "@/lib/aiRun";
import { channelFromUserAgent } from "@/lib/channel";
import { formatPrice } from "@/lib/format";
import { productHref, type ProductCardData } from "@/lib/product";
import { hasLongNumber, isStopWord, listen, micAllowed, micName, readCommand, speak, stopSpeaking, type VoiceError } from "@/lib/voice";
import { closeDock, markVoiceCheckout, readChosen, setAiFocus, useAiFocus, useDock } from "@/lib/voiceStore";
import { voiceAnswerText, voiceBagAnswer } from "@/lib/voiceAnswer";
import { MIC_ERRORS } from "@/lib/voiceText";
import { RepeatBag } from "@/lib/voiceRepeat";
import { TurnState } from "./AiConversation";
import styles from "./VoiceDock.module.css";

// 음성 쇼핑 막대 (#9). 화면을 덮지 않아 도우미가 가리킨 상품이 보인다. 태그 트리: docs/AI설계_6번인계_음성화면_2026-12-24.md (구현 승인 2026-12-25)
// 지키는 것: 마이크는 단추를 누를 때만 켜짐 · 막는 화면에서는 단추가 없음 · 담기는 상품·색·사이즈·수량이 모두 확실할 때만 바로, 나머지는 단추로(AI-100 A) · 주문과 결제는 이 막대에 없음
const SILENCE_MS = 15_000, MAX_SPOKEN = 300, READ_AT_ONCE = 3;
type Sku = { skuId: number; styleNo: string; styleNm: string; colorCd: string; colorDisplayNm: string; sizeCd: string; salePriceAmt: number | null; purchasable: boolean; perOrderLimitQty?: number };
type Done = { text: string; undo?: { skuId: number; qty: number; turnKey?: string } };
const LIMIT = "한 번에 살 수 있는 수량을 넘어요.", GONE = "지금은 살 수 없는 사이즈예요.";
const cardsOf = (t?: AiTurn) => readAnswer<ProductCardData>(t?.run?.answer)?.products ?? [];

async function readSku(skuId: number): Promise<Sku | undefined> {
  try {
    const r = await fetch(`/api/products/skus?ids=${skuId}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
    return r.ok ? ((await r.json()) as Sku[]).find((k) => k.skuId === skuId) : undefined;
  } catch {
    return undefined;
  }
}
const inBag = qtyInBag;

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
  const [repeatBag] = useState(() => new RepeatBag());
  const adding = useRef(false);
  const offerRequest = useRef(0);
  const [text, setText] = useState("");
  const [interim, setInterim] = useState("");
  const [listening, setListening] = useState(false);
  const [speaking, setSpeaking] = useState(false);
  const [readAloud, setReadAloud] = useState(mode === "voice");
  const [showAll, setShowAll] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [offer, setOffer] = useState<{ sku: Sku; qty: number } | null>(null);
  const [done, setDone] = useState<Done | null>(null);
  const [bagReceipts, setBagReceipts] = useState<Record<string, string>>({});
  const [mic, setMic] = useState<string | null>(null);   // 소리가 들어오지 않았을 때만: 지금 골라진 마이크 이름
  const off = useRef<(() => void) | null>(null);
  const heard = useRef(false);
  const { openAi } = useShell();
  const agents = useAgents();
  const silence = useRef<ReturnType<typeof setTimeout>>(undefined);
  const heading = useRef<HTMLHeadingElement>(null);
  const goingTo = useRef<string | null>(null);
  const seen = useRef<number | null>(null);   // 마지막 질문을 할 때 화면에 골라져 있던 사이즈
  const hearing = useRef(false);   // 듣는 중에는 읽지 않는다: 읽은 말을 고객의 말로 듣지 않게
  const stopped = useRef<string | null>(null);   // "그만"이라고 한 질문. 답이 먼저 끝나도 읽지 않는다
  const said = useRef("");   // 방금 읽은 것 ("다시 읽어 줘")
  const readUpTo = useRef(1);   // 상품을 몇 번째까지 읽었는지 ("더 읽어 줘")
  const last = c.turns[c.turns.length - 1];

  const micOff = useCallback(() => {
    clearTimeout(silence.current);
    off.current?.();
    off.current = null;
    hearing.current = false;
  }, []);
  /** 켜 두었고 듣는 중이 아닐 때만 읽는다 */
  const read = useCallback(
    (what: string) => {
      const say = what.slice(0, MAX_SPOKEN);
      if (!say) return;
      said.current = say;
      if (readAloud && !hearing.current) setSpeaking(speak(say, "ko-KR", () => setSpeaking(false)));
    },
    [readAloud],
  );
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

  const checkedQty = useCallback((skuId: number): number | null => {
    try {
      return inBag(skuId);
    } catch {
      setError("장바구니를 확인하지 못했어요");
      read("장바구니를 확인하지 못했어요");
      return null;
    }
  }, [read]);

  /** 담는 순간의 판매 가능과 한도를 다시 보고 담는다 */
  const add = useCallback(
    async (skuId: number, qty: number) => {
      if (adding.current) return;
      adding.current = true;
      const turnKey = last?.key;
      repeatBag.clear();
      try {
        const now = await readSku(skuId), before = checkedQty(skuId);
        if (before === null) return;
        const bad = addProblem(now, qty, before);
        const problem = bad ? "" : await addToBag(skuId, qty);
        if (bad || problem) {
          const why = bad === "limit" ? LIMIT : bad ? GONE : problem;
          setError(why);
          read(why);
          return;
        }
        setAiFocus({ styleNo: now!.styleNo, skuId });
        const text = `${now!.styleNm}, ${now!.colorDisplayNm}, ${now!.sizeCd} 사이즈 ${qty}개를 담았어요.`;
        setDone({ text, undo: { skuId, qty, turnKey } });
        if (turnKey) setBagReceipts((receipts) => ({ ...receipts, [turnKey]: text }));
        repeatBag.succeeded(skuId);
        read(text);
      } catch {
        setError("담지 못했어요. 다시 시도해 주세요.");
        read("담지 못했어요. 다시 시도해 주세요.");
      } finally {
        adding.current = false;
      }
    },
    [read, repeatBag, last?.key, checkedQty],
  );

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
          const before = checkedQty(a.skuId);
          if (before === null) continue;
          const bad = addProblem(sku, a.qty, before), now = readChosen()?.skuId ?? null;
          if (bad) {
            setError(bad === "limit" ? LIMIT : GONE);
            read(bad === "limit" ? LIMIT : GONE);
          } else if (certain(a.needs, a.skuId, seen.current, now)) await add(a.skuId, a.qty);
          else {
            setOffer({ sku: sku!, qty: a.qty });   // 무엇을 담는지 보이고 고객이 누른다. 서버가 되묻는 말은 이미 읽었다
            if (!a.needs.length) read("화면에서 고른 것과 달라요. 맞으면 담기 단추를 눌러 주세요.");
          }
        } else if (a.type === "OPEN_BAG") go("/bag");
        else {
          markVoiceCheckout(true);
          go("/checkout");
        }
      }
    },
    [go, add, read, checkedQty],
  );

  // 끝난 답: 읽어 주고, 동작은 한 번만 (createActionGate)
  const spoken = useRef<string | null>(null);
  useEffect(() => {
    if (!last?.run || !isDone(last.run) || spoken.current === last.key) return;
    const actions = gate.take(last.key, last.run);
    const fresh = spoken.current !== null;
    spoken.current = last.key;
    void Promise.resolve().then(() => {
      if (fresh && stopped.current !== last.key && last.run?.status !== "CANCELED") {
        if (cardsOf(last).length) readUpTo.current = 1;   // 서버의 답이 첫 상품까지 말한다 (AI-264 A)
        // 바로 담을 때는 "담을게요"가 아니라 담은 결과를 읽는다
        if (!actions.some((a) => a.type === "ADD_TO_BAG" && !a.needs.length)) read(voiceAnswerText(voiceBagAnswer({ text: readAnswer(last.run?.answer)?.text ?? "" }, last.run?.answer).text, last.run?.answer));
      }
      return perform(actions);
    });
  }, [last, gate, perform, read]);
  // "그만"이라고 했는데 접수 응답이 그 뒤에 왔으면 그때 취소를 보낸다
  const cancel = c.cancel;
  useEffect(() => {
    if (last && last.key === stopped.current && last.runNo && !last.canceling && !isDone(last.run)) cancel();
  }, [last, cancel]);

  /** 도는 답을 멈춘다. 늦게 와도 읽거나 동작하지 않는다 */
  function stop() {
    offerRequest.current++;
    repeatBag.clear();
    quiet();
    setOffer(null);
    gate.disarm();
    if (last && c.busy) {
      stopped.current = last.key;
      c.cancel();
    }
  }
  function end() {
    stop();
    closeDock();
  }

  /** 고른 SKU를 함께 보낸다. 서버는 이 대화의 답에 보인 상품만 받으므로 아니면 보내지 않고, 담기는 단추로 확인한다 */
  function selected(): AiFollow | undefined {
    const now = readChosen();
    const from = c.turns.map((t) => !!t.fresh).lastIndexOf(true);
    const talk = c.turns.slice(Math.max(0, from)).filter((t) => t.run?.status === "SUCCEEDED" || t.run?.status === "PARTIALLY_SUCCEEDED");
    return now && talk.some((t) => cardsOf(t).some((p) => p.styleNo === now.styleNo)) ? { selected: { runNo: talk[talk.length - 1].run!.runNo, skuId: now.skuId } } : undefined;
  }

  function readMore() {
    const cards = cardsOf([...c.turns].reverse().find((t) => cardsOf(t).length));
    const next = cards.slice(readUpTo.current, readUpTo.current + READ_AT_ONCE);
    readUpTo.current += next.length;
    const text = next.length ? next.map((p, i) => `${readUpTo.current - next.length + i + 1}번, ${p.styleNm}, ${(p.salePriceAmt ?? 0).toLocaleString("ko-KR")}원`).join(". ") + "." : "더 읽을 상품이 없어요.";
    setDone({ text });
    read(text);
  }

  function send(raw: string) {
    const q = raw.trim();
    if (!q) return;
    quiet();
    setInterim("");
    setError(null);
    if (isStopWord(q)) {
      setText("");
      stop();
      setDone({ text: "멈췄어요." });
      return;
    }
    if (hasLongNumber(q)) {
      setText("");
      setError("안전을 위해 카드번호, 전화번호 같은 긴 숫자는 말하지 말아 주세요. 보내지 않았어요.");
      return;
    }
    const command = readCommand(q);
    if (command && !c.busy) {
      setText("");
      if (command === "more") readMore();
      else read(said.current);
      return;
    }
    if (c.busy || adding.current) {
      setText(q);
      return;
    }
    const request = ++offerRequest.current;
    const repeatSku = repeatBag.request(q);
    if (repeatSku !== undefined) {
      setText("");
      setOffer(null);
      setDone(null);
      const before = repeatSku === null ? 0 : checkedQty(repeatSku);
      if (before === null) return;
      if (repeatSku === null || !before) {
        repeatBag.clear();
        const question = "어떤 상품을 더 담을까요? 상품과 색, 사이즈를 골라 주세요.";
        setDone({ text: question });
        read(question);
      } else void (async () => {
        const sku = await readSku(repeatSku);
        if (request !== offerRequest.current) return;
        const current = checkedQty(repeatSku);
        if (current === null) return;
        const bad = addProblem(sku, 1, current);
        if (bad) {
          repeatBag.clear();
          const why = bad === "limit" ? LIMIT : GONE;
          setError(why);
          read(why);
        } else {
          setOffer({ sku: sku!, qty: 1 });
          read(`${sku!.styleNm}, ${sku!.colorDisplayNm}, ${sku!.sizeCd} 사이즈 1개 더 담을까요?`);
        }
      })();
      return;
    }
    repeatBag.clear();
    setDone(null);
    setOffer(null);
    seen.current = readChosen()?.skuId ?? null;
    const follow = selected();
    setAiFocus(null);
    const styleNo = /^\/products\/([A-Z0-9]+)$/.exec(path)?.[1];
    const context: AiContext = styleNo ? { screenCd: "VOICE_PRODUCT", targetNo: styleNo } : { screenCd: path === "/bag" ? "VOICE_BAG" : "VOICE_LIST" };
    spoken.current ??= "";
    const key = c.ask(q, context, follow);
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
    setError(MIC_ERRORS[why]);
    if (why === "no-speech") void micName().then((n) => setMic(n ?? ""));
  }

  function startMic() {
    quiet();
    heard.current = false;
    setMic(null);
    setError(null);
    setInterim("");
    setListening(true);
    hearing.current = true;
    const rest = () => {
      clearTimeout(silence.current);
      // 인식기가 오류도 결과도 주지 않는 때가 실제로 있다(Chrome 159에서 봄). 말없이 꺼지지 않게 알린다
      silence.current = setTimeout(() => (micOff(), setInterim(""), micFailed("no-speech")), SILENCE_MS);
    };
    rest();
    off.current = listen("ko-KR", {
      onInterim: (t) => (rest(), setInterim(t)),
      // 알아들은 글은 입력칸에 넣고 보낸다. "그만"과 긴 숫자는 여기서 걸러진다
      onFinal: (t) => {
        hearing.current = false;   // 한마디가 끝났다. 곧바로 읽어도 된다
        setText(t);
        latest.current(t);
      },
      onSpeech: () => (heard.current = true),
      onError: micFailed,
      onEnd: () => {
        clearTimeout(silence.current);
        setListening(false);
        hearing.current = false;
      },
    });
  }

  /** 담은 만큼만 뺀다. 그사이 고객이 수량을 바꿨으면 바꾼 것을 지키지 않고 옛 수량으로 돌리지 않게 */
  function undo(u: NonNullable<Done["undo"]>) {
    if (adding.current) return;
    const before = checkedQty(u.skuId);
    if (before === null) return;
    adding.current = true;
    offerRequest.current++;
    repeatBag.clear();
    setError(null);
    void (async () => {
      try {
        const left = before - u.qty;
        const problem = await (left > 0 ? setBagQty(u.skuId, left) : removeFromBag(u.skuId));
        if (problem) {
          setError(problem);
          read(problem);
          return;
        }
        const text = "담은 것을 되돌렸어요.";
        if (u.turnKey) setBagReceipts((receipts) => ({ ...receipts, [u.turnKey!]: text }));
        setOffer(null);
        setDone({ text });
        read(text);
      } catch {
        const text = "되돌리지 못했어요. 다시 시도해 주세요.";
        setError(text);
        read(text);
      } finally {
        adding.current = false;
      }
    })();
  }

  const endButton = (
    <button type="button" className={form.textLink} onClick={end}>
      끝내기
    </button>
  );
  if (!allowed)
    return (
      <section className={styles.dock} aria-label="음성 쇼핑" lang="ko" data-voice-dock="small">
        <p className={styles.row} role="status">
          이 화면에서는 마이크를 켤 수 없어요. 직접 적어 주세요. {endButton}
        </p>
      </section>
    );

  // 다른 도우미로는 고객이 단추를 눌러 넘어간다 (AI-271 A). 어느 상품인지 분명할 때만 보인다: 보고 있는 상품이거나 답의 상품이 하나일 때
  const cards = cardsOf(last), here = /^\/products\/([A-Z0-9]+)$/.exec(path)?.[1];
  const about = cards.find((p) => p.styleNo === here) ?? (cards.length === 1 ? cards[0] : undefined);
  const handOver = (tab: "size" | "style") => (micOff(), quiet(), openAi(tab, about!.styleNo!, about!.styleNm));
  const turns = showAll ? c.turns : c.turns.slice(-1);
  const state = listening ? interim || "듣고 있어요…" : speaking ? "읽고 있어요…" : mode === "voice" ? "마이크 꺼짐" : "";
  return (
    <section className={styles.dock} aria-label="음성 쇼핑" lang="ko" data-voice-dock="full">
      <div className={styles.row}>
        <h2 ref={heading} tabIndex={-1}>
          음성 쇼핑
        </h2>
        {c.turns.length > 1 && (
          <button type="button" className={form.textLink} aria-expanded={showAll} aria-controls="voice-log" onClick={() => setShowAll(!showAll)}>
            {showAll ? "마지막 답만 보기" : "대화 모두 보기"}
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
          <span>답을 소리로 읽기</span>
        </label>
        {endButton}
      </div>
      <div id="voice-log" className={styles.log} role="log" aria-label="질문과 답" tabIndex={0}>
        {c.turns.length === 0 && <p>“검은색 코트 보여 줘”, “30만 원 이하 가방 찾아 줘”처럼 말해 보세요.</p>}
        {turns.map((t) => (
          <div key={t.key}>
            <p className={styles.question}>{t.question || "질문을 불러오고 있어요…"}</p>
            <TurnState
              turn={t}
              busy={c.busy}
              numbered
              bagReceipt={bagReceipts[t.key]}
              onRetry={() => {
                offerRequest.current++;
                repeatBag.clear();
                setOffer(null);
                seen.current = readChosen()?.skuId ?? null;
                const key = c.retry(t);
                if (key) gate.arm(key);
              }}
              onCancel={stop}
            />
          </div>
        ))}
        {about && !c.busy && (
          <div className={styles.row} role="group" aria-label={`${about.styleNm} 더 보기`}>
            {SIZE_ENABLED && (
              <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={() => handOver("size")}>
                사이즈 견주기
              </button>
            )}
            {agents.includes(AGENT.style) && (
              <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={() => handOver("style")}>
                이 상품으로 코디 보기
              </button>
            )}
          </div>
        )}
        {error && (
          <p className={form.alert} role="alert">
            {error}
            {mic !== null && error === MIC_ERRORS["no-speech"] && (
              <>
                <br />
                {mic ? `지금 마이크는 “${mic}”이에요. ` : ""}말하는 마이크가 아니면 컴퓨터의 소리 설정에서 다른 입력을 고르고 다시 시작해 주세요.
              </>
            )}
          </p>
        )}
        {offer && (
          <div className={styles.row} role="group" aria-label="담을까요?">
            <p>
              {offer.sku.styleNm} · {offer.sku.colorDisplayNm} · {offer.sku.sizeCd} · {offer.qty}개
              {offer.sku.salePriceAmt != null && ` · ${formatPrice(offer.sku.salePriceAmt * offer.qty)}`}
            </p>
            <button type="button" className={styles.small} onClick={() => {
                setOffer(null);
                void add(offer.sku.skuId, offer.qty);
              }}>
              담기
            </button>
            <button type="button" className={form.textLink} onClick={() => setOffer(null)}>
              안 담기
            </button>
          </div>
        )}
        {done && (
          <p role="status">
            {done.text}{" "}
            {done.undo && (
              <button type="button" className={form.textLink} onClick={() => undo(done.undo!)}>
                되돌리기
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
            {listening ? "듣기 멈추기" : "말하기"}
          </button>
        )}
        <label>
          <span className={form.srOnly}>찾는 것이나 부탁</span>
          <input type="text" maxLength={1000} placeholder="말하거나 글로 적어 주세요" value={text} onChange={(e) => setText(e.target.value)} autoComplete="off" />
        </label>
        <button type="submit" className={styles.small} disabled={c.busy || !text.trim()}>
          보내기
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
