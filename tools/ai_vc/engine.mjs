// AI 엔진 연결부. 구현 명세 4장 #11-A의 API [초안]에 맞춤. 3번이 API를 올리면 칸 이름을 다시 맞춘다. 모델 업체를 직접 부르지 않고 API 키도 다루지 않는다
import { randomUUID } from "node:crypto";
const wait = (ms) => new Promise((x) => setTimeout(x, ms)), MODEL = new Set(["MODEL_ERROR", "MODEL_REFUSED", "ANSWER_CUT", "BAD_REPLY", "SERVER_STOPPED", "INTERNAL", "SPEND_LIMIT"]);
export async function openRun(a) { return (await a.call("POST", "/api/admin/ai/runs", { agentCd: "VIRTUAL_CUSTOMER", question: "가상 고객 시험" }, { "Idempotency-Key": randomUUID() })).runNo; }
/** 고객 한 명 시작. 예산·인원·환경 때문에 거절되면 { rejected: 까닭 }이고 그 고객은 시작하지 않는다 */
export async function startCustomer(a, parent, c) { const r = await a.raw("POST", `/api/admin/ai/runs/${parent}/customers`, c); if (r.status === 429 || r.status === 409) return { rejected: r.body?.code ?? String(r.status) }; if (!r.ok) throw new Error(`고객 시작: ${r.status} ${r.body?.code ?? ""}`); if (typeof r.body.fake !== "boolean") throw new Error("엔진이 가짜 모델인지 알려 주지 않음"); return { runNo: r.body.runNo, fake: r.body.fake }; }
export function engineDecider(a, runNo, { pollMs = 400, maxMs = 90_000 } = {}) {
  let prev = { modelCalls: 0, retries: 0, inputTokens: 0, outputTokens: 0 };
  return async ({ stepNo, input, actions, lastResult }) => {
    const t = Date.now(), body = { stepNo, screen: input, actions: actions.map((x) => ({ id: x.id, label: x.label })), lastResult: lastResult && { action: lastResult.action, error: lastResult.error } };
    // 같은 단계 번호로 다시 보내도 엔진이 한 번만 부르므로, 연결이 끊겼을 때만 한 번 더 보낸다
    let r; try { r = await a.raw("POST", `/api/admin/ai/runs/${runNo}/steps`, body); } catch { await wait(1000); r = await a.raw("POST", `/api/admin/ai/runs/${runNo}/steps`, body); }
    if (!r.ok && r.status !== 409) throw new Error(`단계 요청: ${r.status} ${r.body?.code ?? ""}`);
    for (;;) {
      const s = await a.call("GET", `/api/admin/ai/runs/${runNo}`), u = s.used ?? prev, d = { calls: u.modelCalls - prev.modelCalls, retries: u.retries - prev.retries, inputTokens: u.inputTokens - prev.inputTokens, outputTokens: u.outputTokens - prev.outputTokens, waitMs: Date.now() - t, costUsd: u.costUsd, reservedUsd: u.reservedUsd, estimatedUsd: u.estimatedUsd };
      if (s.failure) { prev = u; return { ...d, end: s.failure.code, modelError: MODEL.has(s.failure.code) ? s.failure.code : null }; }
      if (s.status === "CANCELED") { prev = u; return { ...d, end: "CANCELED" }; }
      if (s.next?.stepNo === stepNo) { prev = u; return { ...d, action: s.next.action, value: s.next.value, reason: s.next.reason }; }
      if (Date.now() - t > maxMs) { await a.raw("POST", `/api/admin/ai/runs/${runNo}/cancel`, {}).catch(() => {}); return { ...d, end: "TIMEOUT", modelError: "NO_REPLY" }; }
      await wait(pollMs);
    }
  };
}
