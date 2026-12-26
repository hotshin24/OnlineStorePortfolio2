import { useQuery } from "@tanstack/react-query";
import { adminCall } from "./api";
import type { AiApi, AiError, AiTurn } from "./aiRun";

// 관리자 AI 도우미 (IM-1000 A~IM-1004 A). 계약은 docs/AI설계_3번인계_실행엔진_2026-12-24.md 7장 [초안].
// 사용 권한은 서버가 에이전트 목록·접수·조회마다 확인한다. 화면은 목록에 있는 도우미만 그린다.
export const aiApi: AiApi = {
  start: (body, key) => adminCall("/api/admin/ai/runs", { method: "POST", body: JSON.stringify(body), headers: { "Idempotency-Key": key } }),
  get: (runNo) => adminCall(`/api/admin/ai/runs/${encodeURIComponent(runNo)}`),
  cancel: (runNo) => adminCall(`/api/admin/ai/runs/${encodeURIComponent(runNo)}/cancel`, { method: "POST" }),
};

/** 에이전트 코드 [제안: 3번이 정하면 여기만 바꿈]. 예시 질문은 서버 목록에 examples가 없을 때 쓴다 */
export const AGENT = {
  OPERATIONS: "OPERATIONS_ASSISTANT",     // #4
  DAILY_CHECK: "DAILY_CHECK_EXPLAINER",   // #19
  PRODUCT_DRAFT: "PRODUCT_DRAFT",         // #5
  SALES: "SALES_ANALYST",                 // #10
  SIMULATOR: "BUSINESS_SIMULATOR",        // #14
  PRICE: "PRICE_REVIEW",                  // #13
  AD_REVIEW: "AD_LABEL_REVIEW",           // #16
  MEETING: "OPERATIONS_MEETING",          // #15. 전용 쪽 /ai/meeting에서만 쓴다
  DESIGN_DOC: "DESIGN_DOC",               // #21
} as const;

const EXAMPLES: Record<string, string[]> = {
  [AGENT.OPERATIONS]: ["오늘 출고가 막힌 주문이 있나요?", "재고가 부족한 상품을 알려 주세요."],
  [AGENT.DAILY_CHECK]: ["어젯밤 매일 검증에서 걸린 것을 설명해 주세요."],
  [AGENT.SALES]: ["지난주와 이번 주 순매출을 비교해 주세요."],
  [AGENT.DESIGN_DOC]: ["출고 마감 시각은 어떻게 정했나요?"],
};

export type AiAgent = { agentCd: string; agentNm: string; examples?: string[] };

/** 내가 쓸 수 있는 도우미. 백엔드가 아직 없거나(404) 권한이 없으면 빈 목록이라 AI 단추·카드가 나오지 않는다 */
export const useAgents = (): AiAgent[] => useAgentsQuery().data ?? [];

export function useAgentsQuery() {
  return useQuery({
    queryKey: ["aiAgents"], staleTime: 60_000, retry: false,
    queryFn: async () => {
      const v = await adminCall<unknown>("/api/admin/ai/agents");
      return (Array.isArray(v) ? v : []).filter((a): a is AiAgent => typeof a?.agentCd === "string" && typeof a?.agentNm === "string");
    },
  });
}

/** 자기 화면의 카드(가격 결재, 상품 상세)나 전용 쪽(회의실)에서만 쓰는 도우미. 이것뿐이면 1:1로 물을 도우미가 없다 (관리자글-1 A) */
const OWN_PLACE: string[] = [AGENT.PRICE, AGENT.AD_REVIEW, AGENT.MEETING];
export const hasChat = (agents: AiAgent[]) => agents.some((a) => !OWN_PLACE.includes(a.agentCd));

/** 보던 화면에 맞는 도우미를 먼저 고른다 (AI-121). 짝이 없으면 목록의 첫 도우미 */
const AGENT_OF: [string, string][] = [["/batches", AGENT.DAILY_CHECK], ["/stock-recon-runs", AGENT.DAILY_CHECK], ["/stats/simulator", AGENT.SIMULATOR], ["/stats", AGENT.SALES], ["/dashboards/stats", AGENT.SALES], ["/products/price-changes", AGENT.PRICE],
  ["/products/styles", AGENT.PRODUCT_DRAFT], ["/ai/docs", AGENT.DESIGN_DOC]];
export const agentFor = (path: string, agents: AiAgent[]) => agents.find((a) => a.agentCd === AGENT_OF.find(([p]) => path.startsWith(p))?.[1]) ?? agents[0];

export const examplesOf = (a: AiAgent) => (a.examples?.length ? a.examples : (EXAMPLES[a.agentCd] ?? []));

export function sendErrorText(e: AiError): string {
  if (e.status === 401) return "로그인이 끝났습니다. 다시 로그인해 주세요.";
  if (e.status === 403) return "이 도우미를 쓸 권한이 없습니다.";
  if (e.status === 404) return "이 답을 볼 수 없습니다.";
  if (e.status === 409) return "오래된 요청입니다. 다시 질문해 주세요.";
  if (e.status === 429) return e.detail ?? "지금 이용이 많습니다. 잠시 뒤 다시 시도해 주세요.";
  if (e.status === 503) return "지금은 AI 도우미를 쓸 수 없습니다. 잠시 뒤 다시 시도해 주세요.";
  if (e.status === 400) return e.detail ?? "질문을 확인해 주세요.";
  return "연결이 끊겼습니다. 다시 시도하면 같은 요청을 이어서 확인합니다.";
}
// 문구는 구현 명세 5장 (docs/AI설계_구현명세_2026-12-24.md)
const SPLIT = "한 번에 다루기에는 질문이 큽니다. 나눠서 물어보세요.";
const ERROR = "답을 만들지 못했습니다. 화면의 자료는 그대로 쓸 수 있습니다.";
const FAILURE: Record<string, string> = {
  TOKEN_LIMIT: SPLIT, COST_LIMIT: SPLIT, ANSWER_CUT: SPLIT, CALL_LIMIT: SPLIT, MODEL_ERROR: ERROR, INTERNAL: ERROR, SERVER_STOPPED: ERROR,
  TIMEOUT: "시간이 오래 걸려 멈췄습니다. 기간이나 범위를 줄여 다시 물어보세요.",
  QUEUE_TIMEOUT: "지금은 요청이 많습니다. 잠시 뒤 다시 물어보세요.",
  BAD_REPLY: "답의 형식이 맞지 않아 보여 드리지 않습니다.",
  MODEL_REFUSED: "이 질문에는 답할 수 없습니다.",
  SUBJECT_REVOKED: "로그인이나 권한이 바뀌어 멈췄습니다.",
  // SPEND_LIMIT는 서버의 말을 그대로 보인다: 한도를 정해 둔 자리에서는 서버가 까닭을 적는다
};
export const failureText = (f?: { code?: string; message?: string } | null) => FAILURE[f?.code ?? ""] ?? f?.message ?? "답을 만들지 못했습니다.";
/** 다시 눌러도 결과가 같은 오류에는 단추를 두지 않는다 */
export const canRetry = (t: AiTurn) =>
  t.error ? ![400, 401, 403, 404].includes(t.error.status ?? 0) : !["SUBJECT_REVOKED", "SPEND_LIMIT", "MODEL_REFUSED"].includes(t.run?.failure?.code ?? "");
