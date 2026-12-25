import { useEffect, useState } from "react";
import { accessToken, useSession } from "@/components/layout/session";
import { aiServiceModes, type AiServiceId } from "@/config/aiStudio";
import type { AiApi, AiError, AiTurn } from "./aiRun";
import { memberCall } from "./order";

// 고객 AI 도우미 (IM-1001 A). 로그인한 회원만 (AI-84 A). 계약은 docs/AI설계_3번인계_실행엔진_2026-12-24.md 7장 [초안].
export const aiApi: AiApi = {
  start: (body, key) => memberCall("/api/members/ai/runs", { method: "POST", body: JSON.stringify(body) }, key),
  get: (runNo) => memberCall(`/api/members/ai/runs/${encodeURIComponent(runNo)}`),
  cancel: (runNo) => memberCall(`/api/members/ai/runs/${encodeURIComponent(runNo)}/cancel`, { method: "POST" }),
};

/** 백엔드가 연결되기 전에는 단추를 숨긴다: 빌드할 때 NEXT_PUBLIC_AI_ASSISTANT=on일 때만 보임 */
export const AI_ENABLED = process.env.NEXT_PUBLIC_AI_ASSISTANT === "on";

export type AiTab = "find" | "size";
/** 에이전트 코드 [제안: 3번이 정하면 여기만 바꿈] */
export const AGENT: Record<AiTab, string> = { find: "PRODUCT_FINDER", size: "SIZE_HELPER" };   // #1, #2

/** AI Studio의 서비스 → 서버의 도우미. 이 판에는 상품 찾기만 있다 (시연용 가지) */
export const SERVICE_AGENT: Partial<Record<AiServiceId, string>> = AGENT;
const openHere = new Set((Object.keys(aiServiceModes) as AiServiceId[]).flatMap((id) => SERVICE_AGENT[id] ?? []));
export const VOICE_ENABLED = false;

let asked: { token: string; list: Promise<string[]> } | undefined;
/** 서버가 지금 이 회원에게 열어 둔 도우미. 목록에 없으면 단추와 탭을 그리지 않는다. 사진 검색은 실제 업체로 보내는 스위치가 꺼져 있으면 서버가 목록에서 뺀다.
 * AI Studio 설정(config/aiStudio.ts)에서 열지 않은 도우미도 뺀다. undefined: 읽는 중, null: 읽지 못함 */
export function useAgentList(): string[] | null | undefined {
  const { status } = useSession();
  const [list, setList] = useState<string[] | null>();
  useEffect(() => {
    const token = accessToken();
    if (!AI_ENABLED || status !== "signedIn" || !token) return;
    if (asked?.token !== token) {
      const list = memberCall<{ agentCd?: string }[]>("/api/members/ai/agents").then((l) => (Array.isArray(l) ? l.flatMap((a) => a.agentCd ?? []) : []));
      asked = { token, list };
      list.catch(() => (asked = undefined));
    }
    let alive = true;
    asked.list.then((l) => alive && setList(l.filter((a) => openHere.has(a))), () => alive && setList(null));
    return () => {
      alive = false;
    };
  }, [status]);
  return status === "signedIn" ? list : [];
}

/** 열린 도우미. 읽는 중이거나 읽지 못했으면 비어 있다 */
export function useAgents(): string[] {
  return useAgentList() ?? NONE;
}
const NONE: string[] = [];

export function sendErrorText(e: AiError): string {
  if (e.status === 401) return "Your session has ended. Please sign in again.";
  if (e.status === 403 || e.status === 404) return "This answer isn't available.";
  if (e.code === "AI_STATE_CHANGED") return "This search has changed or ended. Ask again to continue.";
  if (e.status === 409) return "This request has expired. Please ask again.";
  if (e.status === 429) return "The assistant is busy, or you've reached today's limit. Please try again later.";
  if (e.status === 503) return "The assistant isn't available right now. Please try again later.";
  if (e.status === 400) return "Please check your question and try again.";
  return "The connection was lost. Try again to pick up the same request.";
}

// 실패 안내는 사유 코드로 영문을 고른다 (서버 문구는 관리자용 한글)
const SPLIT = "Please ask about one thing at a time.";
const FAILURE: Record<string, string> = {
  TOKEN_LIMIT: SPLIT,
  COST_LIMIT: SPLIT,
  ANSWER_CUT: SPLIT,
  CALL_LIMIT: SPLIT,
  QUEUE_TIMEOUT: "It's busy right now. Please try again in a moment.",
  BAD_REPLY: "We couldn't prepare an answer. Please try again.",
  TIMEOUT: "That took too long. Please try again.",
  MODEL_REFUSED: "I can't help with that request.",
  SPEND_LIMIT: "The assistant isn't available right now.",
  SUBJECT_REVOKED: "Please sign in again.",
};
export const failureText = (code?: string) => FAILURE[code ?? ""] ?? "Something went wrong. Please try again.";

export const canRetry = (t: AiTurn) =>
  !(t.error?.code === "AI_STATE_CHANGED" && t.follow?.choice) &&   // 지난 단추는 다시 보내지 않는다
  (t.error ? ![400, 401, 403, 404].includes(t.error.status ?? 0) : !["SUBJECT_REVOKED", "SPEND_LIMIT", "MODEL_REFUSED"].includes(t.run?.failure?.code ?? ""));
