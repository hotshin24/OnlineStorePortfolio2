// 6번 화면(/ai/test-runs)이 읽을 모양. frontend/admin/src/lib/aiAdmin.ts의 TestCustomer·TestStep과 같은 칸.
// 3번 백엔드는 runs/<시험 번호>/view.json을 읽기만 한다. 비밀번호 등을 가린 steps.jsonl에서 만들므로 여기서 새로 드러나는 값은 없다
import fs from "node:fs"; import path from "node:path"; import { PERSONA_NM, SCENARIO_NM } from "./scenarios.mjs";
const MAXUSD = { "claude-haiku-5-5": 0.016, "claude-sonnet-5-6": 0.32 };
export function buildView(dir) {
  const r = JSON.parse(fs.readFileSync(path.join(dir, "run.json"), "utf8")), f = path.join(dir, "steps.jsonl"), lines = fs.existsSync(f) ? fs.readFileSync(f, "utf8").split("\n").filter(Boolean).map((l) => JSON.parse(l)) : [], [, personaCd, scenarioCd] = r.run.split("-"), kb = !!r.keyboard, S = lines.filter((x) => x.n);
  const sum = (k) => S.reduce((n, x) => n + (x[k] ?? 0), 0), u = r.used ?? { steps: S.length, modelCalls: sum("calls"), retries: sum("retries"), inputTokens: sum("inputTokens"), outputTokens: sum("outputTokens") }, max = kb ? 50 : 40, cost = MAXUSD[r.condition.model] ?? 0;
  const customer = { runNo: r.engineRunNo ?? r.run, testNo: r.run, personaCd, personaNm: PERSONA_NM[personaCd], scenarioCd, scenarioNm: SCENARIO_NM[scenarioCd], keyboardOnly: kb, modelNm: r.condition.model, fake: !(r.condition.model in MAXUSD), status: r.status === "진행 중" ? "RUNNING" : r.end === "CANCELED" ? "CANCELED" : ["done", "give_up"].includes(r.end) ? "SUCCEEDED" : "FAILED",
    failure: r.end && !["done", "give_up", "CANCELED"].includes(r.end) ? { code: r.end } : null, verdictCd: r.verdictCd ?? null, limitCauseCd: r.limitCause?.cause ?? null, verdictNote: r.verdictNote ?? null,
    used: { steps: u.steps, modelCalls: u.modelCalls, retries: u.retries, inputTokens: u.inputTokens, outputTokens: u.outputTokens, costUsd: u.costUsd ?? 0 }, tokensEstimated: !!u.estimated, limit: { steps: max, modelCalls: max, inputTokens: 120000, outputTokens: 8000, costUsd: cost }, reservedUsd: r.reservedUsd ?? 0, estimatedUsd: r.estimatedUsd ?? 0, startedAt: r.started?.replace(" ", "T") ?? null, finishedAt: r.ended?.replace(" ", "T") ?? null };
  const steps = S.map((x) => ({ stepNo: x.n, at: x.at, path: x.url, action: x.action, reason: x.why || null, result: x.error ? null : (x.net ?? []).filter((n) => n.method && n.method !== "GET").map((n) => `${n.method} ${n.path} ${n.status}`).join(", ") || null, elapsedMs: (x.ms ?? 0) + (x.waitMs ?? 0), error: x.error ?? null }));
  const v = { customer, steps }; fs.writeFileSync(path.join(dir, "view.json.tmp"), JSON.stringify(v)); fs.renameSync(path.join(dir, "view.json.tmp"), path.join(dir, "view.json")); return v;
}
