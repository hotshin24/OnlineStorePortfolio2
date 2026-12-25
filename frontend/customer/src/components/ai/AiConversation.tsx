"use client";

import { useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { useShell } from "@/components/layout/ShellProvider";
import { ProductCard } from "@/components/product/ProductCard";
import form from "@/components/ui/Form.module.css";
import { aiApi, canRetry, failureText, MEASUREMENT_BLOCKED, sendErrorText } from "@/lib/ai";
import { isDone, readAnswer, useAiConversation, type AiAnswer, type AiContext, type AiFollow, type AiTurn } from "@/lib/aiRun";
import type { ProductCardData } from "@/lib/product";
import { readFound } from "@/lib/productSearch";
import { AnswerNotes, AnswerTables } from "./AnswerParts";
import { FindAnswer } from "./FindAnswer";
import styles from "./Ai.module.css";

const MAX_QUESTION = 1000;

export function AiConversation({ agentCd, label, placeholder, examples, context }: {
  agentCd: string; label: string; placeholder: string; examples: string[]; context?: AiContext;
}) {
  const c = useAiConversation(aiApi, agentCd, `${agentCd}.${context?.targetNo ?? ""}`);
  const [text, setText] = useState("");
  // 상품 찾기: 마지막으로 받은 상태 토큰. 더 보기와 조건을 바꾼 것까지 다음 질문에 이어진다. 메모리에만 둔다
  const token = useRef<{ turn: string; value: string } | undefined>(undefined);
  const lastAnswer = [...c.turns].reverse().find((t) => t.run?.status === "SUCCEEDED" || t.run?.status === "PARTIALLY_SUCCEEDED");
  const follow = (): AiFollow | undefined => (token.current && token.current.turn === lastAnswer?.key ? { stateToken: token.current.value } : undefined);

  function submit() {
    if (!text.trim() || c.busy) return;
    c.ask(text, context, follow());
    setText("");
  }
  function onKeyDown(e: KeyboardEvent) {
    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      submit();
    }
  }

  return (
    <section className={styles.conversation} aria-label={label}>
      {c.turns.length === 0 && (
        <ul className={styles.examples} aria-label="Example questions">
          {examples.map((q) => (
            <li key={q}>
              <button type="button" className={styles.example} onClick={() => c.ask(q, context)}>
                {q}
              </button>
            </li>
          ))}
        </ul>
      )}
      <div role="log" aria-label="Questions and answers">
        <ol className={styles.turns}>
        {c.turns.map((t) => (
          <li key={t.key}>
            {t.fresh && <p className={styles.state}>Your earlier chat has ended, so this started a new one.</p>}
            <p className={styles.question}>{t.question || "Loading your question…"}</p>
            <TurnState
              turn={t}
              busy={c.busy}
              onRetry={() => c.retry(t)}
              onCancel={c.cancel}
              found={(answer, partial) => {
                const start = readFound(t.run?.answer);
                return start ? (
                  <FindAnswer
                    runNo={t.run!.runNo}
                    answer={answer}
                    start={start}
                    partial={partial}
                    active={t.key === lastAnswer?.key && !c.busy}
                    onToken={(value) => (token.current = { turn: t.key, value })}
                    onAsk={(o) => c.ask(o.label, context, { ...follow(), choice: { runNo: t.run!.runNo, optionNo: o.optionNo } })}
                  />
                ) : null;
              }}
            />
          </li>
        ))}
      </ol>
      </div>
      <form className={styles.ask} onSubmit={(e) => (e.preventDefault(), submit())}>
        <label>
          Your question
          <textarea rows={3} maxLength={MAX_QUESTION} placeholder={placeholder} value={text} onChange={(e) => setText(e.target.value)} onKeyDown={onKeyDown} />
        </label>
        <button type="submit" className={styles.send} disabled={c.busy || !text.trim()}>
          {c.busy ? "Answering…" : "Send"}
        </button>
        {c.turns.length > 0 && !c.busy && (
          <button type="button" className={styles.link} onClick={() => ((token.current = undefined), c.reset())}>
            Start over
          </button>
        )}
      </form>
    </section>
  );
}

function GoToSize({ styleNo }: { styleNo?: string }) {
  const { openAi } = useShell();
  return (
    <button type="button" className={styles.link} onClick={() => openAi("size", styleNo)}>
      Open Find my size
    </button>
  );
}

/** numbered: 음성 쇼핑에서 "두 번째 거"라고 말할 수 있게 상품에 번호를 붙인다 */
/** found: 상품 찾기 답이면 조건 줄이 있는 화면을 돌려준다. null이면 보통 답으로 그린다 */
export function TurnState({ turn: t, busy, numbered = false, onRetry, onCancel, found }: {
  turn: AiTurn; busy: boolean; numbered?: boolean; onRetry: () => void; onCancel: () => void; found?: (answer: AiAnswer<ProductCardData>, partial: boolean) => ReactNode;
}) {
  const fail = (text: string, action = "Try again") => (
    <p className={form.alert} role="alert">
      {text}{" "}
      {canRetry(t) && (
        <button type="button" className={styles.link} disabled={busy} onClick={onRetry}>
          {action}
        </button>
      )}
    </p>
  );
  // 치수가 든 것 같은 글은 서버가 AI에 보내지 않는다 (치수-글 A). 고객이 고쳐 쓰거나 치수 칸으로 간다
  if (t.error?.code === MEASUREMENT_BLOCKED)
    return (
      <div role="alert" className={form.notice}>
        <p>{sendErrorText(t.error)}</p>
        <GoToSize styleNo={t.context?.targetNo} />
      </div>
    );
  if (t.error) return fail(sendErrorText(t.error));
  if (t.stalled) return fail("This is taking longer than usual and hasn't finished yet.", "Keep checking");
  const r = t.run;
  if (r && isDone(r)) {
    if (r.status === "FAILED") return fail(failureText(r.failure?.code), "Ask again");
    if (r.status === "CANCELED") return fail("Canceled.", "Ask again");
    const answer = readAnswer<ProductCardData>(r.answer);
    const partial = r.status === "PARTIALLY_SUCCEEDED";
    return answer ? (found?.(answer, partial) ?? <Answer answer={answer} numbered={numbered} partial={partial} />) : fail("We couldn't read this answer.", "Ask again");
  }
  const looked = r?.progress?.toolCallCnt ?? 0;
  return (
    <div className={styles.state} role="status">
      <span>
        {t.canceling ? "Canceling…" : !r ? "Sending…" : r.status === "ACCEPTED" ? "Waiting for your turn…" : looked ? "Checking products…" : "Working on your question…"}
      </span>
      {t.runNo && !t.canceling && (
        <button type="button" className={styles.link} onClick={onCancel}>
          Cancel
        </button>
      )}
    </div>
  );
}

/** 답은 글자로만 그린다. 상품은 서버가 고른 상품 카드 자료를 기존 카드로 보인다 (가격·품절은 서버 값) */
function Answer({ answer: a, partial, numbered }: { answer: AiAnswer<ProductCardData>; partial: boolean; numbered: boolean }) {
  return (
    <article className={styles.answer} aria-label="AI answer">
      <span className={styles.badge}>{a.fake ? "Test answer (not a real AI)" : "AI answer"}</span>
      {a.text && <p>{a.text}</p>}
      <AnswerTables answer={a} />
      {a.products.length > 0 && (
        <ul className={styles.products}>
          {a.products.map((p, i) => (
            <li key={p.styleNo}>
              {numbered && <span className={styles.badge}>No. {i + 1}</span>}
              <ProductCard product={p} sizeOpen="float" />
            </li>
          ))}
        </ul>
      )}
      <AnswerNotes answer={a} partial={partial} />
    </article>
  );
}
