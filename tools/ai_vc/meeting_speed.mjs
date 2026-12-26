// 회의 한 회차의 시간을 갈라 본다 (7번). 새로 재지 않고 관제에 이미 남은 접수·시작·끝 시각만 읽는다. 유료 호출 없음
//   node meeting_speed.mjs R-번호 [R-번호 …]   (VC_BACKEND, 관리자 로그인은 api.mjs)
//   node meeting_speed.mjs test
// 네 구간의 합 = 접수부터 서버가 답을 저장할 때까지. 화면에 보이기까지의 폴링과 음성 재생은 여기에 없다(화면에서 잰다)
import path from "node:path"; import os from "node:os";
const t = (x) => Date.parse(x), ms = (a, b) => a && b ? t(b) - t(a) : null, sum = (l) => l.reduce((s, c) => s + (c.startedAt && c.endedAt ? ms(c.startedAt, c.endedAt) : 0), 0);
/** 겹친 시간을 한 번만 센 길이: 도구 여러 개가 함께 돌면 합은 실제보다 길다 */
const wall = (l) => { let s = 0, end = -Infinity; for (const [a, b] of l.filter((c) => c.startedAt && c.endedAt).map((c) => [t(c.startedAt), t(c.endedAt)]).sort((x, y) => x[0] - y[0])) { s += Math.max(0, b - Math.max(a, end)); end = Math.max(end, b); } return s; };
export function split({ run, children = [] }) {
  const ran = children.filter((c) => c.startedAt && c.endedAt), first = ran.map((c) => c.startedAt).sort((a, b) => t(a) - t(b))[0] ?? null, last = ran.map((c) => c.endedAt).sort((a, b) => t(b) - t(a))[0] ?? null, calls = run.calls ?? [], part = (from, to) => calls.filter((c) => c.startedAt && (!from || t(c.startedAt) >= t(from)) && (!to || t(c.startedAt) < t(to))), two = (l) => ({ modelMs: sum(l.filter((c) => c.kind === "MODEL")), toolMs: wall(l.filter((c) => c.kind === "TOOL")), waitMs: l.reduce((s, c) => s + (c.waitMs ?? 0), 0), retries: l.filter((c) => c.attempt > 1).length });
  return { status: run.status, totalMs: ms(run.acceptedAt, run.endedAt), queueMs: ms(run.acceptedAt, run.startedAt), plan: { ms: ms(run.startedAt, first ?? run.endedAt), ...two(part(null, first)) }, agents: first ? { ms: ms(first, last), each: children.map((c) => ({ agent: c.agentCd, status: c.status, ms: ms(c.startedAt, c.endedAt), ...two(c.calls ?? []) })) } : null, report: first ? { ms: ms(last, run.endedAt), ...two(part(last, null)) } : null };
}
const s = (x) => x === null || x === undefined ? "-" : (x / 1000).toFixed(1) + "초", line = (n, x) => `  ${n} ${s(x.ms)} (모델 ${s(x.modelMs)}, 도구 ${s(x.toolMs)}${x.waitMs ? `, 허가 기다림 ${s(x.waitMs)}` : ""}${x.retries ? `, 다시 부름 ${x.retries}` : ""})`;
export const show = (no, r) => [`${no} ${r.status} 전체 ${s(r.totalMs)}`, `  접수 → 시작 ${s(r.queueMs)}`, line("총괄의 배정", r.plan), ...(r.agents ? [`  도우미 ${s(r.agents.ms)} (함께 돎)`, ...r.agents.each.map((a) => "  " + line(a.agent, a) + (a.status === "SUCCEEDED" ? "" : ` ${a.status}`)), line("종합", r.report)] : ["  도우미를 부르지 않음"])].join("\n");
async function test() {
  const at = (n) => new Date(Date.UTC(2026, 11, 26) + n).toISOString().slice(0, 23), c = (kind, a, b, more = {}) => ({ kind, startedAt: at(a), endedAt: at(b), ...more }), eq = (a, b, w) => { if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(`${w}: ${JSON.stringify(a)}`); };
  const r = split({ run: { status: "SUCCEEDED", acceptedAt: at(0), startedAt: at(100), endedAt: at(9000), calls: [c("MODEL", 200, 1500, { waitMs: 50 }), c("TOOL", 1500, 1600), c("TOOL", 6100, 6500), c("TOOL", 6200, 6400), c("MODEL", 6600, 8900, { attempt: 2 })] }, children: [{ agentCd: "가", status: "SUCCEEDED", startedAt: at(2000), endedAt: at(5000), calls: [c("MODEL", 2000, 3000), c("TOOL", 3000, 3500), c("TOOL", 3000, 3400), c("MODEL", 3500, 5000)] }, { agentCd: "나", status: "FAILED", startedAt: at(2100), endedAt: at(6000), calls: [] }, { agentCd: "다", status: "FAILED", startedAt: null, endedAt: at(2000), calls: [] }] });
  eq([r.queueMs, r.plan.ms, r.agents.ms, r.report.ms], [100, 1900, 4000, 3000], "네 구간"); eq(r.queueMs + r.plan.ms + r.agents.ms + r.report.ms, r.totalMs, "네 구간의 합 = 전체"); eq([r.plan.modelMs, r.plan.toolMs, r.plan.waitMs, r.report.modelMs, r.report.toolMs, r.report.retries], [1300, 100, 50, 2300, 400, 1], "총괄의 모델과 도구, 겹친 도구는 한 번만"); eq([r.agents.each[0].modelMs, r.agents.each[0].toolMs, r.agents.each[2].ms], [2500, 500, null], "도우미마다, 시작하지 않은 것");
  const n = split({ run: { status: "SUCCEEDED", acceptedAt: at(0), startedAt: at(10), endedAt: at(500), calls: [c("MODEL", 20, 400)] } }); eq([n.agents, n.plan.ms, n.queueMs + n.plan.ms], [null, 490, n.totalMs], "되묻고 끝난 회차"); console.log("회의 시간 가르기 자체 시험 통과");
}
if (process.argv[1] === import.meta.filename) {
  const nos = process.argv.slice(2); if (nos[0] === "test") await test(); else {
    if (!nos.length) throw new Error("실행 번호를 적을 것"); const D = process.env.VC_DATA || path.join(os.homedir(), "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc"), { admin } = await import("./api.mjs"), root = await admin(path.join(D, "out/admin.json"));
    for (const no of nos) console.log(show(no, split((await root.call("GET", `/api/admin/ops/ai/runs/${encodeURIComponent(no)}`)).value)));
  }
}
