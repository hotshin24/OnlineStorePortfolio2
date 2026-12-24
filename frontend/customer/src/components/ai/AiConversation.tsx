"use client";

import Link from "next/link";
import { useState, type KeyboardEvent } from "react";
import { ProductCard } from "@/components/product/ProductCard";
import form from "@/components/ui/Form.module.css";
import { aiApi, canRetry, failureText, sendErrorText } from "@/lib/ai";
import { cellText, isDone, keepTogether, readAnswer, useAiConversation, type AiAnswer, type AiContext, type AiTurn } from "@/lib/aiRun";
import type { ProductCardData } from "@/lib/product";
import styles from "./Ai.module.css";

const MAX_QUESTION = 1000;

export function AiConversation({ agentCd, label, placeholder, examples, context }: {
  agentCd: string; label: string; placeholder: string; examples: string[]; context?: AiContext;
}) {
  const c = useAiConversation(aiApi, agentCd, `${agentCd}.${context?.targetNo ?? ""}`);
  const [text, setText] = useState("");

  function submit() {
    if (!text.trim() || c.busy) return;
    c.ask(text, context);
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
            <TurnState turn={t} busy={c.busy} onRetry={() => c.retry(t)} onCancel={c.cancel} />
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
          <button type="button" className={styles.link} onClick={c.reset}>
            Start over
          </button>
        )}
      </form>
    </section>
  );
}

/** numbered: 음성 쇼핑에서 "두 번째 거"라고 말할 수 있게 상품에 번호를 붙인다 */
export function TurnState({ turn: t, busy, numbered = false, onRetry, onCancel }: { turn: AiTurn; busy: boolean; numbered?: boolean; onRetry: () => void; onCancel: () => void }) {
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
  if (t.error) return fail(sendErrorText(t.error));
  if (t.stalled) return fail("This is taking longer than usual and hasn't finished yet.", "Keep checking");
  const r = t.run;
  if (r && isDone(r)) {
    if (r.status === "FAILED") return fail(failureText(r.failure?.code), "Ask again");
    if (r.status === "CANCELED") return fail("Canceled.", "Ask again");
    const answer = readAnswer<ProductCardData>(r.answer);
    return answer ? <Answer answer={answer} numbered={numbered} partial={r.status === "PARTIALLY_SUCCEEDED"} /> : fail("We couldn't read this answer.", "Ask again");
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
      {a.tables.map((t, i) => (
        <div key={i} className={styles.tableWrap}>
          <table className={styles.table} aria-label={t.title ?? `Table ${i + 1}`}>
            <thead>
              <tr>
                {t.columns.map((h, j) => (
                  <th key={j} scope="col">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {t.rows.map((r, j) => (
                <tr key={j}>
                  {r.map((c, k) => {
                    const v = cellText(c, "Yes", "No");
                    return (
                      <td key={k} className={keepTogether(v) ? styles.nowrap : undefined}>
                        {v}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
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
      {a.checkPoints.length > 0 && (
        <ul>
          {a.checkPoints.map((p, i) => (
            <li key={i}>{p}</li>
          ))}
        </ul>
      )}
      {partial && <p>Some information couldn&apos;t be checked, so this answer may be incomplete.</p>}
      {a.links.length > 0 && (
        <ul>
          {a.links.map((l) => (
            <li key={l.path + l.label}>
              <Link href={l.path}>{l.label}</Link>
            </li>
          ))}
        </ul>
      )}
      {a.sources.length > 0 && (
        <details className={styles.sources}>
          <summary>
            {a.sources.length} source{a.sources.length > 1 ? "s" : ""}
          </summary>
          <ul>
            {a.sources.map((s, i) => (
              <li key={i}>{s.path ? <Link href={s.path}>{s.label}</Link> : s.label}</li>
            ))}
          </ul>
        </details>
      )}
    </article>
  );
}
