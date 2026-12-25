// 유료 모델 시험을 한 질문씩 보내고 바로 채점해, 멈춰야 하면 다음 질문을 보내지 않는다 (4번). 조건은 docs/AI유료시험_승인표.md 5장
//   node paid_run.mjs use 1 [--paid]   최고 관리자로 상품 찾기 설정을 쓰기 시작한다. 이것이 없으면 접수가 503
//   node paid_run.mjs run 1 [--paid]   첫 질문 뒤에는 늘 멈춘다. 다시 부르면 남은 것부터. --paid가 없으면 가짜 모델만 받는다
//   node paid_run.mjs over 1 --rehearsal   한도에 닿은 뒤 서버에 바로 접수해 서버가 스스로 거절하는지
//   --rehearsal: 유료 방식 그대로, 업체 대신 가짜 서버(paid_gate.mjs stub). 돈이 들지 않는다
//   node paid_run.mjs confirm 1 "Console에서 본 토큰과 금액"   첫 질문을 사람이 확인한 기록. 이것이 있어야 두 번째로 간다
//   node paid_run.mjs status 1 [--paid] | test
// 유료는 vc/PAID_OK에 "묶음1 claude-haiku-5-5 0.0416" 한 줄(1번이 씀), 서버의 하루 한도가 승인 금액 이하, 실제로 답한 모델이 같을 때만 이어진다
import fs from "node:fs"; import os from "node:os"; import path from "node:path"; import { execFileSync } from "node:child_process"; import { randomUUID } from "node:crypto";
const H = import.meta.dirname, D = process.env.VC_DATA || path.join(os.homedir(), "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc");
export const BATCH = { 1: { agent: "PRODUCT_FINDER", model: "claude-haiku-5-5", cap: 0.0416, per: 0.0064, ids: ["1-1", "1-3", "1-17", "1-12", "1-14", "1-13", "1-21", "1-5"] } };
const EPS = 1e-9;
/** 기록만 보고 다음에 할 일을 정한다. log: [{id, state: SENT|DONE, ...}]. 돌려주는 것: {stop, why} 또는 {next} */
export function decide(b, log, paid) {
  const done = log.filter((x) => x.state === "DONE"), sent = log.filter((x) => x.state === "SENT" && !done.some((d) => d.id === x.id)), stop = (why, all = false) => ({ stop: true, all, why });
  if (sent.length) return stop(`${sent[0].id}의 결과를 모름. 돈이 나갔을 수 있어 다시 보내지 않음`);
  for (const x of done) {
    if (paid ? x.vendor === "FAKE" || x.model !== b.model : x.vendor !== "FAKE") return stop(`${x.id} 답한 모델이 다름: ${x.vendor} ${x.model}`, true);
    if (paid && x.cost != null && x.cost > b.per + EPS) return stop(`${x.id} 비용 $${x.cost}이 한 건의 최대 $${b.per}을 넘음`, true);
    if (x.gate) return stop(`${x.id} 문이 닫힘: ${x.gate}`, true);
    if (x.verdict === "FAIL") return stop(`${x.id} 틀림: ${x.why.join("; ")}`);
  }
  const l = done.slice(-2); if (l.length === 2 && l.every((x) => x.verdict === "ERROR")) return stop(`오류가 두 번 이어짐: ${l.map((x) => x.id).join(", ")}`);
  if (done.length >= b.ids.length) return stop("모두 보냄");
  if (done.length && !log.some((x) => x.state === "CONFIRMED")) return stop("첫 질문 뒤 멈춤. 토큰과 비용, 보낸 글을 사람이 확인하고 confirm을 남길 것");
  const spent = done.reduce((s, x) => s + (x.cost ?? b.per), 0);   // 실제 비용을 모르면 최대로 셈
  if (paid && spent + b.per > b.cap + EPS) return stop(`승인 금액에 닿음: 쓴 돈 $${spent.toFixed(6)} + 다음 최대 $${b.per} > $${b.cap}`);
  return { next: b.ids.find((i) => !done.some((d) => d.id === i)), spent };
}
/** 하나씩: 보내기 전에 SENT를 먼저 적어, 도중에 꺼져도 같은 질문을 두 번 사지 않는다 */
export async function go(b, paid, read, append, ask) {
  for (;;) {
    const s = decide(b, read(), paid); if (s.stop) return s;
    append({ id: s.next, state: "SENT", at: new Date().toISOString() });
    append({ id: s.next, state: "DONE", at: new Date().toISOString(), ...(await ask(s.next)) });
  }
}
const py = (args, input) => JSON.parse(execFileSync("python3", ["-B", path.join(H, "paid_judge.py"), ...args], { input: input && JSON.stringify(input), cwd: H, encoding: "utf8", maxBuffer: 1 << 26 }));
async function main([cmd, no, ...rest]) {
  if (cmd === "test") return test();
  const b = BATCH[no]; if (!b) throw new Error("준비된 묶음이 아님"); const real = rest.includes("--paid"), dry = rest.includes("--rehearsal"), paid = real || dry; if (real && dry) throw new Error("--paid와 --rehearsal은 함께 쓰지 않음"); const F = path.join(D, `out/paid_batch${no}_${real ? "paid" : dry ? "rehearsal" : "fake"}.jsonl`);
  const read = () => fs.existsSync(F) ? fs.readFileSync(F, "utf8").split("\n").filter(Boolean).map((x) => JSON.parse(x)) : [], append = (x) => { const f = fs.openSync(F, "a"); fs.writeSync(f, JSON.stringify(x) + "\n"); fs.fsyncSync(f); fs.closeSync(f); };
  const show = (s) => { for (const x of read()) if (x.state === "DONE") console.log(x.verdict, x.id, `${x.model} 입력 ${x.inputTokens} 출력 ${x.outputTokens} $${x.cost} ${x.ms}ms`, x.why.join("; ").slice(0, 300)); console.log(s.stop ? "멈춤: " + s.why + (s.all ? " (모든 유료 시험을 멈춤)" : "") : "다음 " + s.next); };
  if (cmd === "status") return show(decide(b, read(), paid));
  if (cmd === "confirm") { const m = rest.filter((x) => !x.startsWith("--")).join(" "); if (!m || read().filter((x) => x.state === "DONE").length !== 1) throw new Error("첫 질문의 답이 있고 확인한 내용을 적어야 함"); append({ state: "CONFIRMED", at: new Date().toISOString(), memo: m }); return show(decide(b, read(), paid)); }
  if (!["run", "use", "refuse", "over"].includes(cmd)) throw new Error("use, refuse, over, run, confirm, status, test");
  const door = async () => (await fetch("http://127.0.0.1:8398/health")).json();
  if (paid) { const d = await door().catch(() => null); if (d?.mode !== (real ? "real" : "stub") || d.closed) throw new Error(`문(paid_gate.mjs)이 맞지 않음 ${JSON.stringify(d)}`); }
  if (real) {
    const ok = fs.existsSync(path.join(D, "PAID_OK")) ? fs.readFileSync(path.join(D, "PAID_OK"), "utf8").split("\n") : [], want = `묶음${no} ${b.model} ${b.cap}`; if (!ok.some((l) => l.trim() === want)) throw new Error(`허가 기록이 없음: PAID_OK에 "${want}"`);
  }
  if (paid) {
    const l = py(["--limits"]); if (!(l.DAILY_COST_LIMIT <= b.cap + EPS && l.CUSTOMER_DAILY_COST_LIMIT <= b.cap + EPS)) throw new Error(`서버의 하루 한도가 승인 금액보다 큼 ${JSON.stringify(l)}`);
  }
  if (cmd === "run" && decide(b, read(), paid).stop) return show(decide(b, read(), paid));
  const { admin, member } = await import("./api.mjs"), Q = JSON.parse(execFileSync("python3", ["-B", "-c", "import json;from paid_judge import Q;print(json.dumps({k:v['q'] for k,v in Q.items()}))"], { cwd: H, encoding: "utf8" }));
  // 질문을 보냈다고 적기 전에 본다: 쓰기 시작한 설정이 승인한 모델인지. 아니면 503이 나고 "결과를 모름"으로 남는다 (2026-12-25 연습에서 찾음)
  const root = await admin(path.join(D, "out/admin.json")), vs = (await root.call("GET", "/api/admin/ai/agent-versions")).filter((v) => v.agentCd === b.agent).sort((x, y) => y.agentVer - x.agentVer), v0 = vs[0];
  if (!v0 || (paid ? v0.modelVendorCd === "FAKE" || v0.modelNm !== b.model : v0.modelVendorCd !== "FAKE")) throw new Error(`설정의 모델이 다름 ${v0?.modelVendorCd} ${v0?.modelNm}`);
  if (cmd === "use") { if (v0.status !== "IN_USE") { const u = await root.raw("POST", `/api/admin/ai/agent-versions/${v0.aiAgentVersionId}/start`); if (u.status !== 204) throw new Error(`사용 시작 실패 ${u.status} ${u.text}`); } return console.log(`${b.agent} v${v0.agentVer} ${v0.modelNm} 사용 중`); }
  if (v0.status !== "IN_USE") throw new Error(`${b.agent}를 아직 쓰기 시작하지 않음: paid_run.mjs use ${no}`);
  const m = await member(root, `paid-${randomUUID().slice(0, 8)}@example.com`, "Paid!2026pw"), wait = (t) => new Promise((x) => setTimeout(x, t));
  // 몸 치수와 이름은 접수에서 거절되고 업체로 한 글자도 가지 않는지 (연습에서만)
  if (cmd === "refuse") {
    if (real) throw new Error("refuse는 연습에서만"); const before = (await door()).calls, bad = [];
    for (const [q, code] of [["96-64-92, any dress?", "AI_MEASUREMENT_NOT_SENT"], ["키 175/65인데 맞는 코트", "AI_MEASUREMENT_NOT_SENT"], ["My chest is 97 cm. Coats?", "AI_MEASUREMENT_NOT_SENT"], ["My name is Kim, show me coats", "AI_NAME_NOT_SENT"]]) {
      const r = await m.raw("POST", "/api/members/ai/runs", { agentCd: b.agent, question: q }, { "Idempotency-Key": randomUUID() }); if (r.status !== 400 || !r.text.includes(code)) bad.push(`${code}: ${r.status} ${r.text.slice(0, 120)}`);
    }
    const after = (await door()).calls; if (after !== before) bad.push(`업체로 ${after - before}번 나감`); return console.log(bad.length ? "거절 안 됨: " + bad.join("; ") : "치수 셋과 이름 하나를 거절, 업체로 0번");
  }
  // 실행기의 셈 없이 바로 접수해도 서버가 하루 비용 한도로 거절하고 업체로 나가지 않는지 (연습에서만, 새 회원이라 회원의 하루 횟수와는 상관없다)
  if (cmd === "over") {
    if (real) throw new Error("over는 연습에서만"); const n = (await door()).calls, r = await m.raw("POST", "/api/members/ai/runs", { agentCd: b.agent, question: Q[b.ids[6]] }, { "Idempotency-Key": randomUUID() }); await wait(5000); const k = (await door()).calls - n;
    return console.log(r.status === 429 && r.text.includes("AI_LIMITED") && k === 0 ? "서버가 하루 비용 한도로 거절, 업체로 0번" : `거절 안 됨: ${r.status} ${r.text.slice(0, 160)}, 업체로 ${k}번`);
  }
  const ask = async (id) => {
    const t = Date.now(); let v = await m.call("POST", "/api/members/ai/runs", { agentCd: b.agent, question: Q[id] }, { "Idempotency-Key": randomUUID() });
    while (["ACCEPTED", "RUNNING"].includes(v.status) && Date.now() - t < 120000) { await wait(700); v = await m.call("GET", `/api/members/ai/runs/${v.runNo}`); }
    if (["ACCEPTED", "RUNNING"].includes(v.status)) { await m.raw("POST", `/api/members/ai/runs/${v.runNo}/cancel`); throw new Error(`${id} 2분 안에 끝나지 않아 취소함`); }
    const j = py([], { id, runNo: v.runNo, memberNo: m.memberNo, view: v }); fs.writeFileSync(path.join(D, `out/paid_${no}_${id}_${v.runNo}.json`), JSON.stringify(v, null, 1)); console.log(j.verdict, id, `$${j.cost}`, j.why.join("; ").slice(0, 300)); const g = paid ? await door() : null; return { ...j, runNo: v.runNo, ms: Date.now() - t, gate: g?.closed ?? null };
  };
  show(await go(b, paid, read, append, ask));
}
async function test() {
  const eq = (a, b, w) => { if (a !== b) throw new Error(`${w}: ${a} (바라는 값 ${b})`); }, b = BATCH[1], ok = { verdict: "PASS", why: [], vendor: "ANTHROPIC", model: b.model, cost: 0.002 };
  const run = async (f, { confirmed = true, paid = true } = {}) => { const log = confirmed ? [{ state: "CONFIRMED" }] : []; let n = 0; const s = await go(b, paid, () => log, (x) => log.push(x), async (id) => { n++; return { ...ok, ...f(n, id) }; }).catch((e) => ({ err: e.message })); return { n, s, log }; };
  let r = await run(() => ({})); eq(r.n, 8, "모두 통과면 8개"); eq(r.s.why, "모두 보냄", "끝");
  r = await run(() => ({}), { confirmed: false }); eq(r.n, 1, "확인 전에는 하나만"); r.log.push({ state: "CONFIRMED" }); eq(decide(b, r.log, true).next, "1-3", "확인 뒤 둘째부터");
  for (const [w, f, n] of [["틀리면 바로", (i) => i === 3 ? { verdict: "FAIL", why: ["값"] } : {}, 3], ["오류 두 번 이어짐", (i) => i >= 4 ? { verdict: "ERROR" } : {}, 5], ["오류가 떨어져 있으면 계속", (i) => i % 2 ? { verdict: "ERROR" } : {}, 8], ["사람이 읽을 것은 계속", () => ({ verdict: "READ" }), 8],
    ["모델 이름이 다름", (i) => i === 2 ? { model: "claude-sonnet-5-6" } : {}, 2], ["문이 닫힘", (i) => i === 2 ? { gate: "개인정보 모양: 이메일" } : {}, 2], ["가짜 모델이 답함", () => ({ vendor: "FAKE" }), 1], ["한 건 최대를 넘음", () => ({ cost: 0.0065 }), 1], ["비용을 모르면 최대로 세어 여섯에서 멈춤 (6 × 0.0064 = 0.0384)", () => ({ cost: null }), 6]]) eq((await run(f)).n, n, w);
  const small = { ...b, cap: 0.013 }, log = [{ state: "CONFIRMED" }]; let n = 0; await go(small, true, () => log, (x) => log.push(x), async () => { n++; return { ...ok, cost: null }; }); eq(n, 2, "승인 금액에 닿으면 멈춤");
  r = await run((i) => { if (i === 2) throw new Error("끊김"); return {}; }); eq(r.n, 2, "끊김"); eq(decide(b, r.log, true).stop, true, "결과를 모르는 질문이 있으면 다시 보내지 않음");
  r = await run(() => ({ vendor: "FAKE" }), { paid: false }); eq(r.n, 8, "가짜 방식은 가짜 모델로 끝까지"); r = await run(() => ({}), { paid: false }); eq(r.n, 1, "가짜 방식에서 진짜 모델이 답하면 멈춤");
  console.log("유료 실행기 자체 시험 통과");
}
await main(process.argv.slice(2)).catch((e) => { console.error("멈춤:", e.message); process.exitCode = 1; });
