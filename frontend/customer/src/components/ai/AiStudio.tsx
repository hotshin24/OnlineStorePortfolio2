"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect } from "react";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import { aiServiceModes, aiServices, type AiService, type AiServiceId } from "@/config/aiStudio";
import { SERVICE_AGENT, SIZE_ENABLED, useAgentList, VOICE_ENABLED } from "@/lib/ai";
import styles from "./AiStudio.module.css";

/** open: 누를 수 있음, wait: 로그인이나 서버 목록을 확인하는 중, closed: 단추 없음 */
type State = "open" | "wait" | "closed" | "login";
const TAG = { open: "Available", demo: "Demo" } as const;

export function AiStudio() {
  return (
    <Suspense fallback={<Cards state={(id) => (aiServiceModes[id] ? "wait" : "closed")} />}>
      <Live />
    </Suspense>
  );
}

function Live() {
  const { status } = useSession();
  const agents = useAgentList();
  const { openAi, openAuth } = useShell();
  const router = useRouter();
  const wanted = useSearchParams().get("open");

  const state = (id: AiServiceId): State => {
    if (!aiServiceModes[id] || (id === "voice" && !VOICE_ENABLED) || (id === "size" && !SIZE_ENABLED)) return "closed";
    if (status === "signedOut" && id !== "size") return "login";
    if (id === "size") return "open";   // 치수 비교는 로그인도 AI도 필요 없다 (사이즈-화면 A)
    if (status !== "signedIn" || agents === undefined) return "wait";
    return agents?.includes(SERVICE_AGENT[id]) ? "open" : "closed";
  };
  const show = (id: AiServiceId) => (id === "photo" ? openAi("find", undefined, undefined, true) : openAi(id));
  const start = (id: AiServiceId) => (status === "signedIn" ? show(id) : openAuth("login", `/ai-studio?open=${id}`));

  // 로그인을 마치고 돌아오면 고른 서비스를 연다. 주소의 표시는 바로 지워, 새로고침해도 다시 열리지 않는다
  const target = aiServices.find((s) => s.id === wanted && s.id !== "size")?.id;
  const ready = target && status === "signedIn" ? state(target) : "wait";
  useEffect(() => {
    if (!target || ready === "wait") return;
    router.replace("/ai-studio", { scroll: false });
    if (ready === "open") {
      if (target === "photo") openAi("find", undefined, undefined, true);
      else openAi(target);
    }
  }, [target, ready, router, openAi]);

  return (
    <>
      {agents === null && (
        <p className={form.alert} role="alert">
          We can&apos;t load AI services right now. Please try again later.
        </p>
      )}
      <Cards state={state} onStart={start} signedOut={status === "signedOut"} />
    </>
  );
}

function Cards({ state, onStart, signedOut = false }: { signedOut?: boolean; state: (id: AiServiceId) => State; onStart?: (id: AiServiceId) => void }) {
  return (
    <>
      <ul className={styles.cards}>
        {aiServices.map((s) => (
          <Card key={s.id} service={s} state={state(s.id)} onStart={onStart} />
        ))}
      </ul>
      {Object.values(aiServiceModes).includes("demo") && <p className={styles.demo}>Demo: Test model answers. No external AI is called.</p>}
      <p className={styles.notes}>
        {signedOut && "Sign in to use AI services. "}Comparing measurements works without signing in. AI can make mistakes, so check the product page before you buy. Questions
        and answers are deleted after 30 days. Photos are not stored.
      </p>
    </>
  );
}

function Card({ service: s, state, onStart }: { service: AiService; state: State; onStart?: (id: AiServiceId) => void }) {
  const mode = aiServiceModes[s.id];
  return (
    <li className={styles.card}>
      <span className={`${styles.tag} ${state === "closed" || !mode ? "" : styles[mode]}`}>{state === "closed" || !mode ? "Coming soon" : state === "login" ? "Sign in to check availability" : state === "wait" ? "Checking availability" : TAG[mode]}</span>
      <h2>{s.name}</h2>
      <p>{s.text}</p>
      <ol>
        {s.steps.map((t) => (
          <li key={t}>{t}</li>
        ))}
      </ol>
      {state === "closed" ? (
        <p className={styles.off}>Not available yet</p>
      ) : s.id === "size" ? (
        <Link href="/category" className={styles.action}>
          {s.action}
        </Link>
      ) : (
        <button type="button" className={styles.action} aria-haspopup="dialog" disabled={state === "wait"} onClick={(e) => (e.currentTarget.focus(), onStart?.(s.id))}>
          {s.action}
        </button>
      )}
    </li>
  );
}
