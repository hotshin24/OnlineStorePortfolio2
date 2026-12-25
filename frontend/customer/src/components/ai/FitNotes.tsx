"use client";

import { useMemo } from "react";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { AGENT, aiApi, useAgents } from "@/lib/ai";
import { useAiConversation, type AiApi } from "@/lib/aiRun";
import { memberCall } from "@/lib/order";
import { TurnState } from "./AiConversation";
import styles from "./Size.module.css";

const TOPICS: [string, string][] = [
  ["FIT", "How does it fit?"], ["FABRIC", "What is the fabric like?"], ["HOW_TO_MEASURE", "How do I measure?"], ["MODEL", "What is the model wearing?"],
];

/** 정해진 물음 넷. 서버로 가는 것은 품번과 물음의 이름뿐이고 본문이 없다 (치수-한계 B). 치수 칸(SizeCheck)의 값을 받는 자리를 두지 않는다 */
export function FitNotes({ styleNo }: { styleNo: string }) {
  const { status } = useSession();
  const { openAuth } = useShell();
  const agents = useAgents();
  const open = agents.includes(AGENT.size);
  if (status !== "signedOut" && !open) return null;
  return (
    <section aria-labelledby="fit-notes-h">
      <h3 id="fit-notes-h" className={styles.title}>
        About this item
      </h3>
      <p className={styles.small}>Written by AI for everyone looking at this item. It doesn&apos;t know the numbers you entered above.</p>
      {open ? (
        <Notes styleNo={styleNo} />
      ) : (
        <p>
          Sign in to read AI notes.{" "}
          <button type="button" className={styles.link} onClick={() => openAuth("login")}>
            Sign in
          </button>
        </p>
      )}
    </section>
  );
}

function Notes({ styleNo }: { styleNo: string }) {
  const api = useMemo<AiApi>(
    () => ({
      ...aiApi,
      start: (body, key) => {
        const topic = TOPICS.find(([, q]) => q === body.question)?.[0];
        return topic ? memberCall(`/api/members/ai/products/${encodeURIComponent(styleNo)}/fit-notes/${topic}`, { method: "POST" }, key) : Promise.reject({ status: 400 });
      },
    }),
    [styleNo],
  );
  const c = useAiConversation(api, AGENT.size, `${AGENT.size}.${styleNo}`);
  const t = c.turns[c.turns.length - 1];
  return (
    <>
      <div role="group" aria-label="Ask about this item" className={styles.topics}>
        {TOPICS.map(([topic, q]) => (
          <button key={topic} type="button" className={styles.topic} aria-pressed={t?.question === q} disabled={c.busy} onClick={() => c.ask(q)}>
            {q}
          </button>
        ))}
      </div>
      {t && <TurnState key={t.key} turn={t} busy={c.busy} onRetry={() => c.retry(t)} onCancel={c.cancel} />}
    </>
  );
}
