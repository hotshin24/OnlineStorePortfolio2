// 유료-2 실행기의 자체 시험. 서버, DB, 업체 없음 (7번): node paid2_run.mjs test
import fs from "node:fs"; import os from "node:os"; import path from "node:path"; import { LIMIT, MODEL, WORST, decide, facts, go, steps, used } from "./paid2_run.mjs"; import { door, stub, most } from "./paid2_gate.mjs";
const eq = (a, b, w) => { if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(`${w}: ${JSON.stringify(a)} ≠ ${JSON.stringify(b)}`); }, ok = (x, w) => { if (!x) throw new Error(w); };
const DATA = { price: "PCR-20261227-001", photo1: "a.jpg", photo2: "b.jpg", asked: Array.from({ length: 8 }, (_, i) => ({ q: `질문 ${i}`, follows: i % 3 > 0 })) }, ALL = steps(DATA);
/** 기억으로 도는 서버. answer(s)로 답을 바꾼다 */
function world(answer = () => ({}), paid = true) {
  const log = [], sent = [], io = { log, sent, read: () => log, append: (x) => log.push(structuredClone(x)), async send(s, conv) { sent.push({ id: s.id, conv, target: s.context?.targetNo }); const a = answer(s, sent.length); if (a.boom) throw new Error("끊김"); return a.rejected ? { rejected: a.rejected } : { runNo: "R" + sent.length }; },
    async result(runNo, s) { const a = answer(s, sent.length); if (a.lostResult) throw new Error("결과를 못 읽음"); return { runNo, conversationNo: s.conv ? "C-" + s.conv : null, status: "SUCCEEDED", failure: null, vendor: paid ? "ANTHROPIC" : "FAKE", model: paid ? MODEL : "fake", children: 2, calls: 6, usd: 0.004, cut: [], ask: null, ...a }; } };
  return io;
}
const confirm = (io) => io.append({ state: "CONFIRMED", id: io.log.filter((x) => x.state === "DONE").at(-1).id });
async function through(io, opt, most = 60) { let s; for (let i = 0; i < most; i++) { s = await go(ALL, opt, io); if (s.need !== "confirm") return s; confirm(io); } return s; }
export async function test() {
  const P = { paid: true };
  eq([ALL.length, ALL.filter((s) => s.stage).length], [23, 5], "차례의 수");
  // 처음 뒤와 정한 곳에서 멈추고, 확인하기 전에는 다시 켜도 보내지 않는다
  let io = world(), s = await go(ALL, P, io); eq([s.need, io.sent.length], ["confirm", 1], "첫 회차 뒤 멈춤"); s = await go(ALL, P, io); eq(io.sent.length, 1, "확인 전에는 다시 보내지 않음");
  confirm(io); s = await go(ALL, P, io); eq(io.sent.map((x) => x.id), ["회의1-1", "회의1-2", "회의1-3"], "한 벌 뒤 멈춤"); eq(io.sent.map((x) => x.conv), [null, "C-회의1", "C-회의1"], "앞 회차에 이어 물음");
  s = await through(io, P); ok(s.finished, "27일의 차례 끝: " + s.stop); eq([io.sent.length, io.sent.some((x) => x.id.startsWith("무대"))], [18, false], "무대는 보내지 않음"); s = await through(io, { ...P, stage: true }); eq([s.finished, io.sent.length], [true, 23], "무대까지");
  eq(used(ALL, io.log), { runs: 23, children: 46, calls: 138, usd: used(ALL, io.log).usd }, "자식은 실행 수에 넣지 않고 따로 셈"); ok(Math.abs(used(ALL, io.log).usd - 0.092) < 1e-9, "금액");
  // 모두 최악으로 써도 세 한도를 넘지 않고, 무대의 몫이 남는다
  io = world((x) => ({ calls: WORST[x.agent].calls, usd: WORST[x.agent].usd })); s = await through(io, P); let u = used(ALL, io.log); ok(u.runs <= 35 && u.calls <= 400 && u.usd <= 0.4, "최악"); s = await through(io, { ...P, stage: true }); u = used(ALL, io.log); eq([s.finished, u.runs, u.calls, u.usd.toFixed(4)], [true, 23, 252, "0.3602"], "최악으로 무대까지");
  // 한도 셋을 따로: 보내기 전에 막는다
  const many = (n, agent) => Array.from({ length: n }, (_, i) => ({ id: "x" + i, agent })), M = "OPERATIONS_MEETING", loop = async (all, a) => { const w = world(a); let r; for (let i = 0; i < 80; i++) { r = await go(all, P, w); if (r.need !== "confirm") break; confirm(w); } return [r, used(all, w.log), w]; };
  let [r, v] = await loop(many(50, M), () => ({ calls: 1, usd: 0.0001 })); eq([r.need, v.runs], ["limit", 35], "실행 35에서 멈춤"); ok(r.stop.includes("실행 36"), r.stop);
  [r, v] = await loop(many(50, M), () => ({ calls: 12, usd: 0.0001 })); eq([r.need, v.runs, v.calls], ["limit", 33, 396], "호출 400을 넘기 전에 멈춤"); ok(r.stop.includes("호출 408"), r.stop);
  [r, v] = await loop(many(50, M), () => ({ calls: 1, usd: 0.019 })); eq([r.need, v.runs], ["limit", 21], "금액 0.40을 넘기 전에 멈춤"); ok(r.stop.includes("금액"), r.stop);
  const tight = [...many(40, "PRICE_REVIEW"), { id: "무대", agent: M, stage: true }]; [r, v] = await loop(tight, () => ({ calls: 1, usd: 0.0001 })); eq(v.runs, 34, "무대에 실행 하나를 남김");
  // 문이 센 값이 더 크면 그것으로
  io = world(); io.gate = async () => ({ calls: 395, usd: 0.01 }); s = await go(ALL, P, io); eq([s.need, io.sent.length], ["limit", 0], "문의 호출 수");
  io = world(); io.gate = async () => ({ calls: 0, usd: 0, closed: "개인정보 모양: 이메일" }); s = await go(ALL, P, io); eq([s.all, io.sent.length], [true, 0], "문이 닫힘"); io = world(); io.gate = async () => ({ calls: 0, usd: 0, models: ["claude-other"] }); s = await go(ALL, P, io); eq([s.all, io.sent.length], [true, 0], "업체의 모델이 다름");
  // 접수 도중 끊김: 다시 보내지 않고 최악으로 센다
  io = world(() => ({ boom: true })); await go(ALL, P, io).catch(() => {}); s = await go(ALL, P, io); eq([s.need, io.sent.length, used(ALL, io.log).usd], ["lost", 1, 0.019], "결과를 모르면 최악"); io.append({ state: "LOST", id: "회의1-1" }); s = decide(ALL, io.log, P); eq(s.need, "skip", "앞 회차가 없으면 이어 묻지 않음");
  // 번호를 받은 뒤 끊김: 다시 켜면 결과만 읽는다
  let cut = true; io = world(() => ({ lostResult: cut })); await go(ALL, P, io).catch(() => {}); eq(io.log.map((x) => x.state), ["SENT", "ACCEPTED"], "번호까지 남음"); cut = false; s = await go(ALL, P, io); eq([io.sent.length, s.need, used(ALL, io.log).usd], [1, "confirm", 0.004], "한 번만 보내고 실제 값으로 셈");
  // 서버가 받지 않음: 멈추고, 확인 뒤 다시 보낸다. 셈에는 들지 않는다
  io = world((x, n) => n === 1 ? { rejected: "503 AI_UNAVAILABLE" } : {}); s = await go(ALL, P, io); eq([s.need, used(ALL, io.log).runs], ["confirm", 0], "받지 않음"); confirm(io); s = await go(ALL, P, io); confirm(io); s = await go(ALL, P, io); eq(io.sent.map((x) => x.id), ["회의1-1", "회의1-1~", "회의1-2", "회의1-3"], "다시 보내고 이어 감");
  // 되물음: 고르기 전에는 보내지 않고, 고르면 같은 대화에 처음 질문과 그 요청으로
  io = world((x) => x.id === "회의1-1" ? { ask: ["PCR-20261227-001", "PCR-20261227-002"] } : {}); s = await go(ALL, P, io); eq([s.need, io.sent.length], ["choose", 1], "되물음"); s = await go(ALL, P, io); eq(io.sent.length, 1, "고르기 전"); io.append({ state: "CHOSEN", id: "회의1-1", requestNo: "PCR-20261227-002" }); s = await go(ALL, P, io); eq([s.need, io.sent.length], ["confirm", 1], "첫 회차의 토큰과 비용은 골랐어도 따로 확인"); confirm(io); s = await go(ALL, P, io); eq(io.sent.at(1), { id: "회의1-1+", conv: "C-회의1", target: "PCR-20261227-002" }, "고른 요청으로"); eq(s.need, "confirm", "처음 답 뒤에도 멈춤"); confirm(io); s = await go(ALL, P, io); eq(io.sent.at(2).id, "회의1-2", "그다음 회차");
  // 끊긴 답, 같은 실패 두 번, 상한을 넘은 한 건, 다른 모델
  io = world((x) => x.id === "회의1-2" ? { cut: ["SALES_ANALYST"], status: "PARTIALLY_SUCCEEDED" } : {}); await go(ALL, P, io); confirm(io); s = await go(ALL, P, io); ok(s.need === "confirm" && s.stop.includes("SALES_ANALYST") && io.sent.length === 2, "끊긴 답에서 멈춤: " + s.stop);
  [r, v] = [null, null]; { const w = world(() => ({ status: "FAILED", failure: "MODEL_ERROR" })), a = many(9, M); await go(a, P, w); confirm(w); r = await go(a, P, w); ok(r.stop.includes("두 번") && w.sent.length === 2, "같은 실패 두 번: " + r.stop); }
  for (const [bad, why] of [[{ calls: 13 }, "호출"], [{ usd: 0.0191 }, "금액"], [{ model: "claude-other" }, "모델"], [{ vendor: "FAKE" }, "가짜"]]) { const w = world(() => bad); r = await go(ALL, P, w); eq([r.all, w.sent.length], [true, 1], "모든 시험을 멈춤: " + why); confirm(w); r = await go(ALL, P, w); eq([r.all, w.sent.length], [true, 1], "확인해도 이어지지 않음: " + why); }
  io = world(() => ({}), true); r = await go(ALL, { paid: false }, io); ok(r.all, "가짜 방식에서 실제 모델이 답하면 멈춤");
  // 셀 것 뽑기: 자식의 호출까지, 끊긴 자식, 되물음
  const call = (o, stop = "END", attempt = 1) => ({ kind: "MODEL", outputTokens: o, stopCd: stop, attempt, usageVerified: true }), f = facts({ runNo: "R", conversationNo: "C", status: "PARTIALLY_SUCCEEDED", startedAt: "2026-12-27T10:00:00", finishedAt: "2026-12-27T10:00:30", answer: { text: "비밀", meeting: { ask: null } } }, { value: { run: { agentCd: M, modelNm: MODEL, fake: false, agentVer: 3, calls: [call(200)] }, children: [{ agentCd: "SALES_ANALYST", status: "FAILED", failureCd: "ANSWER_CUT", usage: { outputTokens: 1500 }, calls: [call(300, "TOOL_USE", 2), call(1200, "LENGTH"), { kind: "TOOL" }] }], total: { modelCallCnt: 3, inputTokens: 9000, outputTokens: 1700, costUsd: 0.00175 } } });
  eq([f.calls, f.usd, f.cut, f.children, f.retries, f.ms, f.agents[0].most, JSON.stringify(f).includes("비밀")], [3, 0.00175, ["SALES_ANALYST"], 1, 1, 30000, 1200, false], "셀 것");
  // 문: 유료-2의 상한, 다시 켜도 이어 셈, 키를 적지 않음
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "paid2-")), "s.jsonl"), listen = (x) => new Promise((y) => x.listen(0, "127.0.0.1", () => y(`http://127.0.0.1:${x.address().port}`))), up = stub("ok"), U = await listen(up); let g = door("stub", U, file, "t"), G = await listen(g);
  const post = (body) => fetch(G + "/v1/messages", { method: "POST", headers: { "x-api-key": "SECRET-KEY", "content-type": "application/json" }, body: JSON.stringify(body) }), plan = { model: MODEL, max_tokens: 1200, messages: [{ role: "user", content: "[단계: 나누기]\n검토해 주세요" }], output_config: { format: { schema: { type: "object", properties: { scope: { type: "string" } } } } } };
  eq(JSON.parse((await (await post(plan)).json()).content[0].text).parts.length, 4, "가짜 업체의 나누기"); let h = await (await fetch(G + "/health")).json(); eq([h.batch, h.kind, h.calls], ["유료2", "t", 1], "문의 상태"); g.close();
  const rows = Array.from({ length: 399 }, (_, i) => JSON.stringify({ n: i + 2, sent: true })).join("\n") + "\n"; fs.appendFileSync(file, rows); g = door("stub", U, file, "t"); G = await listen(g); h = await (await fetch(G + "/health")).json(); eq(h.calls, 400, "다시 켜도 이어 셈"); eq((await post(plan)).status, 400, "401번째는 업체로 나가지 않음"); ok(!fs.readFileSync(file, "utf8").includes("SECRET-KEY"), "키가 기록에 없음"); g.close(); up.close();
  // 호출마다, 보내기 전에 (사용자 12-26 08:42): 쓴 것 + 기다리는 것의 최대 + 이 호출의 최대가 상한을 넘을 수 있으면 보내지 않는다
  const fresh = (usd) => { const f = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "paid2-")), "s.jsonl"); if (usd) fs.writeFileSync(f, JSON.stringify({ n: 1, sent: true }) + "\n" + JSON.stringify({ n: 1, usd }) + "\n"); return f; }, open2 = async (f, kind = "ok", slow = 0) => { const u = stub(kind, slow), us = await listen(u), d = door("stub", us, f, "t"), at = await listen(d); return { send: (b) => fetch(at + "/v1/messages", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(b) }).then((r) => r.status), health: () => fetch(at + "/health").then((r) => r.json()), close: () => { d.close(); u.close(); } }; };
  const one = most(plan), sent = (f) => fs.readFileSync(f, "utf8").split("\n").filter((l) => l.includes('"sent":true')).length;
  ok(one > (Buffer.byteLength(JSON.stringify(plan)) * 0.125 + 1200 * 0.5) / 1e6, "한 호출의 최대"); ok(most({ ...plan, max_tokens: undefined }) > most({ ...plan, max_tokens: 60000 }), "답의 상한이 없으면 크게 셈");
  const photo = { ...plan, messages: [{ role: "user", content: [{ type: "image", source: { type: "base64", media_type: "image/jpeg", data: "A".repeat(2e6) } }] }] }; ok(most(photo) < 0.003 && most(photo) - one > 0.0005, "사진은 글자 수로 세지 않음"); ok(most({ ...plan, messages: [{ role: "user", content: "가".repeat(40000) }] }) > 0.07, "긴 글의 단가");
  let f2 = fresh(LIMIT.usd - one * 1.01), d2 = await open2(f2); eq(await d2.send(plan), 200, "최대를 더해도 상한 안"); eq(await d2.send(plan), 400, "상한에 닿기 전이라도 다음 호출이 넘을 수 있으면 막음"); let h2 = await d2.health(); ok(h2.usd < LIMIT.usd && h2.closed.includes("다음 호출의 최대") && h2.held === 0, "닫힘: " + JSON.stringify(h2)); eq(sent(f2), 2, "막은 것은 나가지 않음"); d2.close();
  d2 = await open2(f2); ok((await d2.health()).closed, "다시 켜도 닫힌 채"); eq(await d2.send(plan), 400, "다시 켜도 막음"); d2.close();
  f2 = fresh(LIMIT.usd - one * 2.5); d2 = await open2(f2, "ok", 300); eq((await Promise.all([1, 2, 3, 4].map(() => d2.send(plan)))).sort(), [200, 200, 400, 400], "함께 나가는 호출은 서로의 최대를 셈"); d2.close();
  f2 = fresh(0); { const d = door("stub", "http://127.0.0.1:1", f2, "t"), at = await listen(d), big = { ...plan, max_tokens: 30000 }; eq((await fetch(at + "/v1/messages", { method: "POST", body: JSON.stringify(big) })).status, 502, "업체에 닿지 못함"); await new Promise((y) => setTimeout(y, 20)); const x = await (await fetch(at + "/health")).json(); ok(Math.abs(x.usd - most(big)) < 1e-9, "결과를 모르는 호출은 최대로 셈: " + x.usd); d.close(); const again = door("stub", "http://127.0.0.1:1", f2, "t"), at2 = await listen(again); ok(Math.abs((await (await fetch(at2 + "/health")).json()).usd - most(big)) < 1e-9, "다시 켜도 같은 셈"); again.close(); }
  console.log(`유료-2 실행기 자체 시험 통과 (실행 ${LIMIT.runs}, 호출 ${LIMIT.calls}, $${LIMIT.usd})`);
}
