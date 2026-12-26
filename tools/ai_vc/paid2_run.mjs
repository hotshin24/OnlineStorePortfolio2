// 유료-2: 회의실(이어 묻기, 되물음에 고르기), 가격 결재, 사진 검색을 한 질문씩 보낸다 (7번. 상품 찾기의 paid_run.mjs와 문 paid_gate.mjs는 4번)
// 승인(12-25): 실행 35, 호출 400, $0.40 가운데 하나라도 닿으면 추가 승인 없이 멈춤. 실행 = 사람이 보낸 질문 하나. 호출과 돈은 자식 실행까지 모두 센다
//   node paid2_run.mjs plan                      차례와 최악의 합
//   node paid2_run.mjs use     [방식]            이 묶음의 도우미 설정을 쓰기 시작
//   node paid2_run.mjs run     [방식] [--stage]  멈출 곳까지 하나씩. 28일 무대의 차례는 --stage일 때만 보내고, 그 전에는 그 몫을 떼어 둔다
//   node paid2_run.mjs confirm [방식] "본 것"     멈춘 곳을 사람이 확인한 기록. 이것이 있어야 이어진다
//   node paid2_run.mjs choose  [방식] PCR-...     회의실이 되물었을 때 고른 요청. 실행 하나를 더 쓴다
//   node paid2_run.mjs skip    [방식] <차례> "까닭"   보내지 않기로 함
//   node paid2_run.mjs lost    [방식] <차례> "까닭"   결과를 끝내 모르는 질문. 최악으로 센 채 넘어간다
//   node paid2_run.mjs status  [방식] | test
// 방식: 없음 = 가짜 모델 서버 / --rehearsal = 유료 방식 그대로, 업체 대신 가짜(paid2_gate.mjs stub) / --paid = 유료(PAID_OK에 "유료2 claude-haiku-5-5 0.40" 한 줄, 1번이 씀)
// 자료(저장소 밖): <VC_DATA>/paid2_data.json {"price":"PCR-…","photo1":"파일.jpg","photo2":"파일.jpg","asked":[{"q":"…","follows":false}, …]}. asked는 12번의 질문, 적힌 차례대로 묻는다
// 기록: <VC_DATA>/out/paid2_<방식>.jsonl. 질문과 답의 글, 키, 개인정보는 적지 않는다(실행 번호로 화면에서 본다). 키는 서버만 가진다
import net from "node:net"; import fs from "node:fs"; import os from "node:os"; import path from "node:path"; import { randomUUID } from "node:crypto";
const D = process.env.VC_DATA || path.join(os.homedir(), "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc"), EPS = 1e-9;
export const LIMIT = { runs: 35, calls: 400, usd: 0.4 }, MODEL = "claude-haiku-5-5";
/** 질문 하나의 최악. 서버의 실행 상한과 같다: 금액은 시작할 때 서버의 값과 견주고, 호출 수는 답마다 넘지 않았는지 본다 */
export const WORST = { OPERATIONS_MEETING: { calls: 12, usd: 0.019 }, PRICE_REVIEW: { calls: 8, usd: 0.006 }, IMAGE_PRODUCT_FINDER: { calls: 8, usd: 0.0064 } };
const M = "OPERATIONS_MEETING", P = "PRICE_REVIEW", I = "IMAGE_PRODUCT_FINDER";
const T = ["현재 결재 대기 중인 할인 요청을 검토해 주세요.", "판매 실적과 재고 상황을 고려하면 지금 할인이 꼭 필요할까요?", "할인율을 낮추거나 유지하는 경우를 비교해 주세요."];
const talk = (name, stage) => T.map((q, i) => ({ id: `${name}-${i + 1}`, agent: M, conv: name, q, stage, stop: name === "회의1" ? i !== 1 : i === 2 }));
/** conv가 같으면 한 대화로 이어 묻는다. stop = 답을 받은 뒤 사람이 확인할 때까지 멈춤 */
export function steps(d) {
  let n = 0; const asked = (d.asked ?? []).map((a, i) => ({ id: `바꿔물음-${i + 1}`, agent: M, conv: `바꿔물음${a.follows && i ? n : ++n}`, q: a.q, stop: i === (d.asked.length - 1) }));
  const price = (id, stage) => ({ id, agent: P, q: "결재 전에 확인할 점을 알려 주세요.", context: { screenCd: "PRICE_REQUEST", targetNo: d.price }, stage }), photo = (id, file, q, stage) => ({ id, agent: I, q, photo: file, stage, stop: !stage });
  return [...talk("회의1"), price("가격1"), photo("사진1", d.photo1, "But under ₩1,400,000."), ...asked, ...talk("회의2"), { id: "가격2", agent: P, q: "내가 결재할 요청이 있나요?" }, photo("사진2", d.photo2, "But under ₩600,000."),
    ...talk("무대", true), price("무대가격", true), photo("무대사진", d.photo1, "But under ₩1,400,000.", true)];
}
const worst = (s) => WORST[s.agent], add = (l) => l.reduce((t, s) => ({ runs: t.runs + 1, calls: t.calls + worst(s).calls, usd: t.usd + worst(s).usd }), { runs: 0, calls: 0, usd: 0 });
const over = (t) => t.runs > LIMIT.runs ? `실행 ${t.runs} > ${LIMIT.runs}` : t.calls > LIMIT.calls ? `호출 ${t.calls} > ${LIMIT.calls}` : t.usd > LIMIT.usd + EPS ? `금액 $${t.usd.toFixed(6)} > $${LIMIT.usd}` : null;
/** 쓴 것. 결과를 모르는 질문은 최악으로, 문이 센 값이 더 크면 그것으로 */
export function used(all, log, gate) {
  const t = { runs: 0, children: 0, calls: 0, usd: 0 };
  for (const s of log.filter((x) => x.state === "SENT")) {
    const d = log.find((x) => x.state === "DONE" && x.id === s.id), w = WORST[s.agent];
    if (d?.rejected) continue;   // 서버가 받지 않아 실행이 생기지 않음
    t.runs++; t.children += d?.children ?? 0; t.calls += d?.calls ?? w.calls; t.usd += d?.usd ?? w.usd;
  }
  const v = gate?.screen ?? { runs: 0, calls: 0, usd: 0 };   // 사람이 화면에서 직접 물은 것. 실행기의 기록에는 없고 문만 안다
  return gate ? { ...t, runs: Math.max(t.runs + v.runs, gate.runs ?? 0), calls: Math.max(t.calls + v.calls, gate.calls ?? 0), usd: Math.max(t.usd + v.usd, gate.usd ?? 0) } : t;
}
/** 기록만 보고 다음을 정한다. 돌려주는 것: {stop: 까닭, all: 다시 이을 수 없음, need: confirm|choose|lost} 또는 {next} */
export function decide(all, log, { paid = false, stage = false, gate = null } = {}) {
  const at = (st, id) => log.find((x) => x.state === st && x.id === id), done = log.filter((x) => x.state === "DONE"), last = done.at(-1), u = used(all, log, gate), stop = (why, more = {}) => ({ stop: why, used: u, ...more });
  if (gate?.seat) return stop(`문이 화면의 자리(${gate.seat.name})로 열려 있음. 자리를 끝내고 문을 다시 켤 것`, { need: "seat" });
  if (gate?.closed) return stop(`문이 닫힘: ${gate.closed}`, { all: true });
  if (gate?.models?.some((m) => m !== MODEL)) return stop(`업체가 답한 모델이 다름: ${gate.models}`, { all: true });
  for (const x of done.filter((x) => !x.rejected)) {
    if (paid ? x.vendor === "FAKE" || x.model !== MODEL : x.vendor !== "FAKE") return stop(`${x.id} 답한 모델이 다름: ${x.vendor} ${x.model}`, { all: true });
    if (x.calls > WORST[x.agent].calls || x.usd > WORST[x.agent].usd + EPS) return stop(`${x.id} 한 건의 상한을 넘음: 호출 ${x.calls}, $${x.usd}`, { all: true });
  }
  const open = log.find((x) => x.state === "SENT" && !at("DONE", x.id) && !at("LOST", x.id));
  if (open) return stop(`${open.id}의 결과를 모름. 돈이 나갔을 수 있어 다시 보내지 않고 최악으로 셈`, { need: "lost", open });
  if (over(u)) return stop(`승인 한도를 넘음: ${over(u)}`, { all: true });
  const step = (x) => all.find((s) => s.id === x.id.replace(/[+~]+$/, "")) ?? { stop: false }, seen = last && at("CONFIRMED", last.id);
  if (last?.ask && !at("CHOSEN", last.id)) return stop(`${last.id} 회의실이 되물음: ${last.ask.join(", ")}`, { need: "choose", from: last });
  if (last && !seen) {
    const same = done.slice(-2).filter((x) => x.agent === last.agent && x.failure && x.failure === last.failure);
    if (last.rejected) return stop(`${last.id} 서버가 받지 않음: ${last.rejected}`, { need: "confirm" });
    if (same.length === 2) return stop(`같은 까닭의 실패가 두 번 이어짐: ${last.failure}`, { need: "confirm" });
    if (last.cut?.length) return stop(`${last.id} 답이 끊긴 에이전트: ${last.cut.join(", ")}`, { need: "confirm" });
    if (done.length === 1 || step(last).stop) return stop(`${last.id} 뒤 멈춤. 토큰, 비용, 답을 사람이 확인할 것`, { need: "confirm" });
  }
  const chosen = last?.ask && at("CHOSEN", last.id), tries = (s) => log.filter((x) => x.state === "SENT" && x.id.replace(/~+$/, "") === s.id), refused = (x) => at("DONE", x.id)?.rejected,
    gone = (s) => at("SKIPPED", s.id) || tries(s).some((x) => !refused(x))   /* 서버가 받지 않은 것은 확인 뒤에 다시 보낸다 */, left = all.filter((s) => !gone(s)), first = left.find((s) => !s.stage) ?? (stage ? left[0] : null);
  let next = chosen && !at("SENT", `${last.id}+`) ? { ...step(last), id: `${last.id}+`, context: { screenCd: "PRICE_REQUEST", targetNo: chosen.requestNo } } : first;
  if (next && tries(next).length) next = { ...next, id: next.id + "~".repeat(tries(next).length) };
  if (!next) return stop(left.length ? "27일의 차례를 모두 보냄. 무대의 차례는 --stage" : "모두 보냄", { finished: true });
  if (next.conv && !next.id.endsWith("+")) {   // 이어 묻는 질문은 앞 회차가 있어야 뜻이 있다
    const before = all.filter((s) => s.conv === next.conv), i = before.findIndex((s) => s.id === next.id.replace(/~+$/, ""));
    if (i > 0 && !done.some((x) => x.conv === next.conv && x.conversationNo && !x.failure)) return stop(`${next.id}의 앞 회차가 끝나지 않아 이어 물을 수 없음. skip으로 뺄 것`, { need: "skip" });
  }
  // 보내기 전에: 쓴 것 + 이 질문의 최악 + (무대 전이면) 무대에 남긴 몫
  const keep = next.stage ? add([]) : add(left.filter((s) => s.stage)), w = worst(next), after = { runs: u.runs + 1 + keep.runs, calls: u.calls + w.calls + keep.calls, usd: u.usd + w.usd + keep.usd };
  if (over(after)) return stop(`${next.id}을 보내면 한도를 넘을 수 있음: ${over(after)}${keep.runs ? ` (무대에 남긴 실행 ${keep.runs}, 호출 ${keep.calls}, $${keep.usd.toFixed(4)}까지)` : ""}`, { need: "limit" });
  return { next, used: u };
}
/** 보내기 전에 SENT를, 실행 번호를 받자마자 ACCEPTED를 적는다. 도중에 꺼져도 같은 질문을 두 번 사지 않고, 번호가 있으면 결과만 다시 읽는다 */
export async function go(all, opt, io) {
  for (;;) {
    const gate = await io.gate?.() ?? null, s = decide(all, io.read(), { ...opt, gate });
    if (s.open) { const a = io.read().find((x) => x.state === "ACCEPTED" && x.id === s.open.id); if (!a) return s; io.append({ state: "DONE", id: a.id, agent: s.open.agent, conv: s.open.conv, ...(await io.result(a.runNo, s.open)) }); continue; }
    if (s.stop) return s;
    const n = s.next; io.append({ state: "SENT", id: n.id, agent: n.agent, conv: n.conv, commit: io.commit });
    const talked = io.read().filter((x) => x.state === "DONE" && x.conv && x.conv === n.conv && x.conversationNo).at(-1)?.conversationNo ?? null, r = await io.send(n, talked);
    if (r.rejected) { io.append({ state: "DONE", id: n.id, agent: n.agent, conv: n.conv, calls: 0, usd: 0, rejected: r.rejected }); continue; }
    io.append({ state: "ACCEPTED", id: n.id, runNo: r.runNo });
    io.append({ state: "DONE", id: n.id, agent: n.agent, conv: n.conv, ...(await io.result(r.runNo, n)) });
  }
}
/** 관제의 실행 상세와 실행의 답에서 셀 것만 뽑는다. 부모와 자식의 호출을 한 번씩 센 total을 쓴다 */
export function facts(v, ops) {
  const o = ops.value, tree = [o.run, ...o.children], model = tree.flatMap((x) => x.calls.filter((c) => c.kind === "MODEL")), ask = v.answer?.meeting?.ask;
  return { runNo: v.runNo, conversationNo: v.conversationNo, status: v.status, failure: v.failure?.code ?? null, vendor: o.run.fake ? "FAKE" : "ANTHROPIC", model: o.run.modelNm, version: o.run.agentVer,
    children: o.children.length, calls: o.total.modelCallCnt, inputTokens: o.total.inputTokens, outputTokens: o.total.outputTokens, usd: Number(o.total.costUsd), unverified: model.filter((c) => c.usageVerified === false).length, retries: model.filter((c) => c.attempt > 1).length,
    ms: v.startedAt && v.finishedAt ? Date.parse(v.finishedAt) - Date.parse(v.startedAt) : null, agents: o.children.map((c) => ({ agent: c.agentCd, status: c.status, failure: c.failureCd ?? null, output: c.usage.outputTokens, most: Math.max(0, ...c.calls.filter((x) => x.kind === "MODEL").map((x) => x.outputTokens)) })),
    cut: tree.filter((x) => x.calls.some((c) => c.kind === "MODEL" && c.stopCd === "LENGTH") || ["ANSWER_CUT", "TOKEN_LIMIT"].includes(x.failureCd)).map((x) => x.agentCd), ask: ask ? ask.requests.map((r) => r.requestNo) : null };
}
const wait = (t) => new Promise((ok) => setTimeout(ok, t));
async function main([cmd, ...rest]) {
  if (cmd === "test") return (await import("./paid2_test.mjs")).test();
  const real = rest.includes("--paid"), dry = rest.includes("--rehearsal"), paid = real || dry, stage = rest.includes("--stage"), args = rest.filter((x) => !x.startsWith("--")); if (real && dry) throw new Error("--paid와 --rehearsal은 함께 쓰지 않음");
  const mode = real ? "paid" : dry ? "rehearsal" : "fake", F = path.join(D, `out/paid2_${mode}.jsonl`), dataFile = path.join(D, "paid2_data.json"), data = fs.existsSync(dataFile) ? JSON.parse(fs.readFileSync(dataFile, "utf8")) : {}, all = steps(data);
  const read = () => fs.existsSync(F) ? fs.readFileSync(F, "utf8").split("\n").filter(Boolean).map((x) => JSON.parse(x)) : [], append = (x) => { const f = fs.openSync(F, "a", 0o600); fs.writeSync(f, JSON.stringify({ at: new Date().toISOString(), ...x }) + "\n"); fs.fsyncSync(f); fs.closeSync(f); };
  const door = async () => { if (!paid) return null; const h = await fetch("http://127.0.0.1:8398/health").then((r) => r.json()).catch(() => null); if (h?.mode !== (real ? "real" : "stub") || h.batch !== "유료2") throw new Error("문(paid2_gate.mjs)이 켜져 있지 않거나 방식이 다름"); const l = path.join(D, `out/paid2_sent_${h.kind}.jsonl`); return { ...h, models: [...new Set(fs.existsSync(l) ? fs.readFileSync(l, "utf8").split("\n").filter(Boolean).map((x) => JSON.parse(x).model).filter(Boolean) : [])] }; };
  const show = (s) => { for (const x of read()) if (x.state === "DONE") console.log(x.rejected ? `${x.id} 받지 않음 ${x.rejected}` : `${x.id} ${x.status} ${x.runNo} ${x.model} 자식 ${x.children} 호출 ${x.calls}(재시도 ${x.retries}) 입력 ${x.inputTokens} 출력 ${x.outputTokens} $${x.usd} ${x.ms}ms${x.cut?.length ? " 끊김 " + x.cut : ""}`); const u = s.used; console.log(`쓴 것: 실행 ${u.runs}/${LIMIT.runs} (자식 ${u.children}), 호출 ${u.calls}/${LIMIT.calls}, $${u.usd.toFixed(6)}/$${LIMIT.usd}`); console.log(s.stop ? `멈춤: ${s.stop}${s.all ? " (모든 유료 시험을 멈춤)" : s.need ? ` [${s.need}]` : ""}` : `다음 ${s.next.id}`); };
  if (cmd === "plan") { let t = add([]); for (const s of all) { t = { runs: t.runs + 1, calls: t.calls + worst(s).calls, usd: t.usd + worst(s).usd }; console.log(`${s.id}\t${s.agent}\t${t.runs} / ${t.calls} / $${t.usd.toFixed(4)}${s.stop ? "\t여기서 멈춤" : ""}${s.stage ? "\t무대" : ""}`); } return console.log(over(t) ?? "모두 최악이어도 세 한도 안"); }
  // 실행기는 한 번에 하나만: 둘이 함께 돌면 같은 질문을 다른 요청 키로 두 번 보낼 수 있다 (32번이 찾음). 포트가 자물쇠라 꺼지면 저절로 풀린다
  if (cmd !== "status") await new Promise((ok, no) => { const l = net.createServer().once("error", () => no(new Error("다른 paid2_run.mjs가 도는 중"))); l.listen(Number(process.env.PAID2_LOCK ?? 8396), "127.0.0.1", () => { l.unref(); ok(); }); });
  const gate = await door(), now = () => decide(all, read(), { paid, stage, gate });
  if (cmd === "status") return show(now());
  if (cmd === "confirm") { const s = now(); if (s.need !== "confirm" || !args[0]) throw new Error("확인할 곳에서 멈춰 있고, 본 것을 적어야 함"); append({ state: "CONFIRMED", id: read().filter((x) => x.state === "DONE").at(-1).id, memo: args.join(" ") }); return show(now()); }
  if (cmd === "choose") { const s = now(); if (s.need !== "choose" || !s.from.ask.includes(args[0])) throw new Error("되물은 요청 가운데 하나를 골라야 함"); append({ state: "CHOSEN", id: s.from.id, requestNo: args[0] }); return show(now()); }
  if (cmd === "skip" || cmd === "lost") { const [id, ...why] = args, sent = read().some((x) => x.state === "SENT" && x.id === id); if (!why.length || (cmd === "skip" ? sent || !all.some((s) => s.id === id) : now().open?.id !== id)) throw new Error("차례 이름과 까닭을 적을 것"); append({ state: cmd === "skip" ? "SKIPPED" : "LOST", id, memo: why.join(" ") }); return show(now()); }
  if (!["use", "run"].includes(cmd)) throw new Error("plan, use, run, confirm, choose, skip, lost, status, test");
  if (real && !(fs.existsSync(path.join(D, "PAID_OK")) && fs.readFileSync(path.join(D, "PAID_OK"), "utf8").split("\n").some((l) => l.trim() === `유료2 ${MODEL} 0.40`))) throw new Error(`허가 기록이 없음: PAID_OK에 "유료2 ${MODEL} 0.40"`);
  if (cmd === "run" && !data.price) throw new Error(`자료가 없음: ${dataFile}`);
  const { admin, member } = await import("./api.mjs"), root = await admin(path.join(D, "out/admin.json")), usage = await root.call("GET", "/api/admin/ai/usage"), vs = await root.call("GET", "/api/admin/ai/agent-versions");
  if (paid) for (const b of usage.budgets) if (Number(b.limitUsd) > LIMIT.usd + EPS) throw new Error(`서버의 하루 한도가 승인 금액보다 큼: ${b.code} $${b.limitUsd} (VC_CAP_USD=0.40으로 켤 것)`);
  // 회의실은 네 도우미의 설정이 함께 쓰이고 있어야 부른다
  for (const code of [M, P, I, "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"]) {
    const v = vs.filter((x) => x.agentCd === code).sort((a, b) => b.agentVer - a.agentVer)[0];
    if (!v || (paid ? v.modelVendorCd === "FAKE" || v.modelNm !== MODEL : v.modelVendorCd !== "FAKE")) throw new Error(`${code} 설정의 모델이 다름: ${v?.modelVendorCd} ${v?.modelNm}`);
    if (WORST[code] && Number(v.runCostLimitAmt) > WORST[code].usd + EPS) throw new Error(`${code} 서버의 한 건 상한 $${v.runCostLimitAmt}이 셈의 최악 $${WORST[code].usd}보다 큼`);
    if (cmd === "use" && v.status !== "IN_USE") { const r = await root.raw("POST", `/api/admin/ai/agent-versions/${v.aiAgentVersionId}/start`); if (r.status !== 204) throw new Error(`${code} 사용 시작 실패 ${r.status}`); }
    if (cmd === "run" && v.status !== "IN_USE") throw new Error(`${code}를 아직 쓰기 시작하지 않음: paid2_run.mjs use`);
  }
  if (cmd === "use") return console.log(`여섯 설정 사용 중 (${paid ? MODEL : "가짜 모델"})`);
  let customer = null; const who = async (s) => s.agent === I ? customer ??= await member(root, `paid2-${randomUUID().slice(0, 8)}@example.com`, "Paid!2026pw") : root, base = (s) => s.agent === I ? "/api/members/ai/runs" : "/api/admin/ai/runs";
  const commit = path.join(D, "src/COMMIT"), io = { read, append, gate: door, commit: fs.existsSync(commit) ? fs.readFileSync(commit, "utf8").trim() : null,
    async send(s, conversationNo) {
      const body = { agentCd: s.agent, conversationNo, question: s.q, context: s.context ?? null }; if (s.agent === I) Object.assign(body, { image: fs.readFileSync(path.resolve(D, s.photo)).toString("base64"), imageSendConfirmed: true });
      const r = await (await who(s)).raw("POST", base(s), body, { "Idempotency-Key": randomUUID() }); if (r.status >= 400 && r.status < 500 || r.status === 503) return { rejected: `${r.status} ${r.body?.code ?? ""}` }; if (!r.ok || !r.body?.runNo) throw new Error(`${s.id} 접수 결과를 모름 ${r.status}`); return { runNo: r.body.runNo };
    },
    async result(runNo, s) {   // 끝날 때까지. 서버가 120초에서 끊는다. 회원의 실행은 새 회원으로 읽을 수 없어 관제에서만 본다
      const t = Date.now(); let o; for (;;) { o = await root.call("GET", `/api/admin/ops/ai/runs/${runNo}`); if (o.value?.run?.endedAt) break; if (Date.now() - t > 180000) throw new Error(`${s.id} ${runNo} 3분 안에 끝나지 않음. 다시 run하면 결과만 읽음`); await wait(1000); }
      const r = s.agent === I ? null : await root.call("GET", `/api/admin/ai/runs/${runNo}`); return facts(r ?? { runNo, conversationNo: null, status: o.value.run.status, failure: o.value.run.failureCd ? { code: o.value.run.failureCd } : null, startedAt: o.value.run.startedAt, finishedAt: o.value.run.endedAt }, o);
    } };
  show(await go(all, { paid, stage }, io));
}
if (process.argv[1] === import.meta.filename) main(process.argv.slice(2)).catch((e) => { console.error(e.message); process.exit(1); });
