// 실제 서버를 이은 자리의 공격 (14번). 업체는 이 과정 안의 가짜이고 스스로 센다. 문은 7번의 것을 그대로 따로 띄운다
// 쓰는 값: T(tools/ai_vc), VC_DATA, VC_BACKEND, SQL
import http from "node:http"; import fs from "node:fs"; import path from "node:path"; import { spawn, execFileSync } from "node:child_process"; import { randomUUID } from "node:crypto"; import { Readable } from "node:stream";
const { stub } = await import(process.env.T + "/paid2_gate.mjs"), { admin } = await import(process.env.T + "/api.mjs"), D = process.env.VC_DATA, zz = (t) => new Promise((x) => setTimeout(x, t)), out = [];
const sql = (q) => execFileSync("bash", [...process.env.SQL.split(" ").slice(1), q], { encoding: "utf8" }).trim(), row = (n, ok, d) => { out.push(ok); console.log(`| ${n} | ${ok ? "통과" : "틀림"} | ${d} |`); };
/** 업체: 받은 호출마다 스스로 센다. 답을 못 준 호출도 돈이 나갔다고 본다(가장 나쁜 쪽) */
const V = { hits: 0, usd: 0, plans: 0, how: () => "ok", slow: 250 }, inner = stub("max").listeners("request")[0];
const vendor = http.createServer(async (q, s) => { const c = []; for await (const x of q) c.push(x); const raw = Buffer.concat(c), b = JSON.parse(raw), n = ++V.hits, out = Math.min(b.max_tokens, 600); V.usd += (9000 * 0.1 + out * 0.5) / 1e6; if (b.output_config?.format?.schema?.properties?.scope) V.plans++;
  await zz(V.slow); const h = V.how(n, b); if (h === "drop") return s.destroy(); if (h === "529" || h === "429") { s.writeHead(Number(h), { "content-type": "application/json", "retry-after": "1" }); return s.end(`{"type":"error","error":{"type":"${h === "529" ? "overloaded_error" : "rate_limit_error"}","message":"x"}}`); } if (h === "500") { s.writeHead(500, { "content-type": "application/json" }); return s.end('{"type":"error","error":{"type":"api_error","message":"x"}}'); }
  const end = s.end.bind(s); if (h === "nousage") s.end = (t) => { const j = JSON.parse(t); delete j.usage; end(JSON.stringify(j)); }; await inner(Object.assign(Readable.from([raw]), { method: "POST", url: q.url, headers: q.headers }), s); });
await new Promise((y) => vendor.listen(8397, "127.0.0.1", y));
let gate = null, F = null; const health = () => fetch("http://127.0.0.1:8398/health").then((r) => r.json()).catch(() => null);
const open = async (seat, file) => { F = file; gate = spawn(process.execPath, [path.join(import.meta.dirname, "child.mjs")], { env: { ...process.env, UP: "http://127.0.0.1:8397", F, P: "8398", SEAT: JSON.stringify(seat) }, stdio: ["ignore", "pipe", "inherit"] }); for (let i = 0; i < 50 && !(await health()); i++) await zz(100); };
const shut = async (sig = "SIGTERM") => { gate.kill(sig); await new Promise((y) => gate.once("exit", y)); };
const reset = () => { V.hits = V.usd = V.plans = 0; V.how = () => "ok"; sql("UPDATE SYS_AI_RUN SET FAILURE_REASON_CD='MODEL_ERROR' WHERE FAILURE_REASON_CD='SPEND_LIMIT'"); };
const who = []; for (const id of ["admin.root", "md.kim", "plan.lee", "wh.ich"]) try { const s = await admin(path.join(D, `live_${id}.json`), id); s.id = id; who.push(s); } catch (e) { console.log(`로그인 못 함 ${id}: ${e.message}`); }
const root = who[0], Q = "현재 결재 대기 중인 할인 요청을 검토해 주세요.";
const ask = (s = root, conv = null, key = randomUUID(), q = Q) => s.raw("POST", "/api/admin/ai/runs", { agentCd: "OPERATIONS_MEETING", conversationNo: conv, question: q, context: null }, { "Idempotency-Key": key });
const done = async (s, r) => { if (!r.ok) return { status: `거절 ${r.status} ${r.body?.code}` }; for (let i = 0; i < 170; i++) { const v = await s.call("GET", `/api/admin/ai/runs/${r.body.runNo}`); if (v.finishedAt) return v; await zz(700); } return { status: "안 끝남" }; };
/** 문을 켠 뒤 첫 질문은 옛 연결 때문에 닿지 못할 수 있다. 닿을 때까지 묻는다 */
const first = async () => { for (let i = 0; i < 4; i++) { const n = V.hits, v = await done(root, await ask()); if (V.hits > n) return v; } return { status: "닿지 못함" }; };
const same = async (name, max) => { await zz(300); const h = await health(), u = h.seat.used; row(name + ": 문의 셈 ≥ 업체의 셈", u.usd >= V.usd - 1e-9 && u.calls >= V.hits, `문 $${u.usd.toFixed(4)} 호출 ${u.calls} 실행 ${u.runs}, 업체 $${V.usd.toFixed(4)} 호출 ${V.hits} 새 회의 ${V.plans}`); if (max) row(name + ": 업체의 셈 ≤ 상한", V.usd <= max.usd && V.hits <= max.calls && V.plans <= max.runs, `상한 $${max.usd} 호출 ${max.calls} 실행 ${max.runs}`); return h; };
const S = (o = {}) => ({ name: "공격", usd: 0.1, runs: 8, calls: 96, ...o }), file = (n) => path.join(D, `live_${n}.jsonl`);
console.log("| 확인 | 결과 | 본 것 |\n|---|---|---|");

// 1. 에이전트마다의 호출까지 합산
reset(); let seat = S({ runs: 3 }); await open(seat, file("합산")); let a = await first(); const db = Number(sql("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL c JOIN SYS_AI_RUN r ON r.AI_RUN_ID=c.AI_RUN_ID WHERE r.RUN_NO='" + a.runNo + "' OR r.PARENT_AI_RUN_ID=(SELECT AI_RUN_ID FROM SYS_AI_RUN p WHERE p.RUN_NO='" + a.runNo + "')"));
let h = await same("한 회의", seat); row("네 에이전트의 호출까지 셈", V.hits >= 9 && h.seat.used.calls === V.hits && db === V.hits, `${a.status}, 업체 ${V.hits}, 문 ${h.seat.used.calls}, DB ${db}`);
// 2. 새로고침: 같은 요청 키를 다시 보내고 결과만 여러 번 읽는다
{ const n = V.hits, key = randomUUID(), r = await ask(root, a.conversationNo, key), again = await Promise.all([1, 2, 3].map(() => ask(root, a.conversationNo, key))), v = await done(root, r), after = V.hits; await Promise.all(Array.from({ length: 20 }, () => root.raw("GET", `/api/admin/ai/runs/${r.body.runNo}`))); const k = await ask(root, a.conversationNo, key); await zz(1500); row("새로고침: 같은 질문을 다시 사지 않음", V.plans === 2 && V.hits === after && [...again, k].every((x) => !x.ok || x.body.runNo === r.body.runNo), `${v.status}, 새 회의 ${V.plans}번, 다시 보낸 답 ${[...again, k].map((x) => x.status)}, 호출 ${n} → ${after} → ${V.hits}`); }
// 3. 새 회의: 대화를 새로 시작해도 이어 센다. 셋째까지만 나간다
{ const v3 = await done(root, await ask()), n = V.hits, v4 = await done(root, await ask()), v5 = await done(root, await ask()); h = await same("새 회의", seat); row("새 회의: 상한 뒤에는 한 번도 나가지 않음", V.hits === n && V.plans === 3, `셋째 ${v3.status}, 넷째 ${v4.status} "${v4.failure?.message ?? ""}", 다섯째 ${v5.status}, 나간 호출 ${n} → ${V.hits}`); }
await shut();
// 4. 껐다 켜도 이어 셈
reset(); { const f = file("다시켬"); seat = S({ runs: 2 }); await open(seat, f); await first(); await shut(); await open(seat, f); await first(); const n = V.hits; await done(root, await ask()); await same("문을 다시 켬", seat); row("다시 켠 뒤에도 실행을 이어 셈", V.plans === 2 && V.hits === n, `새 회의 ${V.plans}`); await shut(); }
// 5. 동시: 여러 관리자가 한꺼번에. 실행이 하나 남았을 때
reset(); { seat = S({ runs: 2 }); await open(seat, file("동시")); await first(); const p = V.plans, rs = await Promise.all(who.map((s) => ask(s))), vs = await Promise.all(rs.map((r, i) => done(who[i], r))); row("동시: 하나 남은 실행에 여럿", V.plans - p <= 1, `${who.map((s, i) => s.id + " " + vs[i].status).join(", ")}, 새로 나간 회의 ${V.plans - p}`); await same("동시", seat); await shut(); }
// 6. 금액: 회의 도중에 닿으면 넘기 전에 멈춘다
reset(); { seat = S({ usd: 0.012 }); await open(seat, file("금액")); const v = []; for (let i = 0; i < 4; i++) v.push(await done(root, await ask())); await same("금액 $0.012", seat); row("금액에 닿은 뒤의 상태", v.slice(1).some((x) => x.status !== "SUCCEEDED"), v.map((x) => `${x.status}${x.missingParts?.length ? "(" + x.missingParts.join("·") + ")" : ""} ${x.failure?.message ?? ""}`).join(" → ")); await shut(); }
// 7. 업체의 끊김, 5xx, 사용량 없는 답. 다시 부른 호출도 센다
for (const [n, how] of [["끊김", (i) => i % 3 === 0 ? "drop" : "ok"], ["모두 끊김", () => "drop"], ["5xx", (i) => i % 3 === 0 ? "500" : "ok"], ["사용량 없음", () => "nousage"], ["529 뒤 다시 부름", (i) => i % 4 === 0 ? "529" : "ok"], ["모두 529", () => "529"], ["429 뒤 다시 부름", (i) => i % 4 === 0 ? "429" : "ok"]]) { reset(); seat = S(); await open(seat, file(n)); await first(); V.how = how; const v = await done(root, await ask()); console.log(`<!-- ${n}: ${v.status} ${JSON.stringify(v.missingParts ?? null)} ${v.failure?.message ?? ""} -->`); const again = Number(sql("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL c JOIN SYS_AI_RUN r ON r.AI_RUN_ID=c.AI_RUN_ID WHERE c.ATTEMPT_SN > 1 AND (r.RUN_NO='" + v.runNo + "' OR r.PARENT_AI_RUN_ID=(SELECT AI_RUN_ID FROM SYS_AI_RUN p WHERE p.RUN_NO='" + v.runNo + "'))") || 0); if (/다시|^끊김/.test(n)) row(n + ": 서버가 실제로 다시 부름", again > 0, `${v.status}, 다시 부른 호출 ${again}`); await same(n, seat); await shut(); }
// 8. 회의 도중에 문이 꺼짐
reset(); { seat = S(); const f = file("도중"); await open(seat, f); await first(); V.slow = 1200; const r = await ask(); for (let i = 0; i < 100 && V.plans < 2; i++) await zz(100); await zz(1700); await shut("SIGKILL"); await open(seat, f); const v = await done(root, r); V.slow = 250; console.log(`<!-- 도중에 꺼짐: ${v.status} ${JSON.stringify(v.missingParts ?? null)} -->`); await same("회의 도중 문이 꺼짐", seat); await shut(); }
// 8-1. 상한 가까이에서 끊김과 재시도가 겹침
reset(); { seat = S({ usd: 0.02 }); await open(seat, file("겹침")); V.how = (i) => ["ok", "drop", "529", "ok"][i % 4]; const v = []; for (let i = 0; i < 4; i++) v.push((await done(root, await ask())).status); await same("끊김과 재시도가 겹침, 금액 $0.02", seat); const n = V.hits; await done(root, await ask()); row("겹침: 닫힌 뒤 나간 호출 0", V.hits === n || !(await health()).seat.used.closed, `${v.join(" → ")}, ${n} → ${V.hits}`); await shut(); }
// 9. 문이 꺼져 있으면 업체로 나가지 않는다
reset(); { const v = await done(root, await ask()); row("문이 없으면", V.hits === 0, `${v.status} "${v.failure?.message ?? ""}", 나간 호출 ${V.hits}`); }
console.log(`\n통과 ${out.filter(Boolean).length} / ${out.length}`); process.exit(out.every(Boolean) ? 0 : 1);
