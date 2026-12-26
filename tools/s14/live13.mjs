// 정상 회의 여덟이 막히지 않고 8로 세어지는가 (13번). 틀은 14번의 seat_live. 업체는 이 과정 안의 가짜이고 스스로 센다. 문은 7번의 것을 그대로 따로 띄운다
// 쓰는 값: T(tools/ai_vc), VC_DATA, VC_BACKEND, SQL
import http from "node:http"; import fs from "node:fs"; import path from "node:path"; import { spawn, execFileSync } from "node:child_process"; import { randomUUID } from "node:crypto"; import { Readable } from "node:stream";
const { stub } = await import(process.env.T + "/paid2_gate.mjs"), { admin } = await import(process.env.T + "/api.mjs"), D = process.env.VC_DATA, zz = (t) => new Promise((x) => setTimeout(x, t)), out = [];
const sql = (q) => execFileSync("bash", [...process.env.SQL.split(" ").slice(1), q], { encoding: "utf8" }).trim(), row = (n, ok, d) => { out.push(ok); console.log(`| ${n} | ${ok ? "통과" : "틀림"} | ${d} |`); };
/** 업체: 받은 호출마다 스스로 센다. 답을 못 준 호출도 돈이 나갔다고 본다(가장 나쁜 쪽) */
const V = { hits: 0, usd: 0, plans: 0, how: () => "ok", slow: 250 }, inner = stub("max").listeners("request")[0];
const vendor = http.createServer(async (q, s) => { const c = []; for await (const x of q) c.push(x); const raw = Buffer.concat(c), b = JSON.parse(raw), n = ++V.hits, out = Math.min(b.max_tokens, 600); V.usd += (9000 * 0.1 + out * 0.5) / 1e6; if (b.output_config?.format?.schema?.properties?.scope) V.plans++;
  await zz(V.slow); const h = V.how(n, b); if (h === "drop") return s.destroy(); if (h === "529" || h === "429") { s.writeHead(Number(h), { "content-type": "application/json", "retry-after": "1" }); return s.end(`{"type":"error","error":{"type":"${h === "529" ? "overloaded_error" : "rate_limit_error"}","message":"x"}}`); } if (h === "500") { s.writeHead(500, { "content-type": "application/json" }); return s.end('{"type":"error","error":{"type":"api_error","message":"x"}}'); }
  const end = s.end.bind(s); if (h === "nousage") s.end = (t) => { const j = JSON.parse(t); delete j.usage; end(JSON.stringify(j)); }; if (toolsOnce(b, s)) return; await inner(Object.assign(Readable.from([raw]), { method: "POST", url: q.url, headers: q.headers }), s); });
await new Promise((y) => vendor.listen(8397, "127.0.0.1", y));
const dd = (n) => new Date(Date.now() + 9 * 3600e3 - n * 864e5).toISOString().slice(0, 10), used = new Set();
const value = (k, p) => p?.enum ? p.enum[0] : /from/i.test(k) ? dd(7) : /to$|until/i.test(k) ? dd(1) : p?.type === "integer" || p?.type === "number" ? 1 : p?.type === "array" ? [] : p?.type === "boolean" ? false : "";
function toolsOnce(b, s) { const last = b.messages.at(-1).content; if (!b.tools?.length || b.messages.length > 1 || Array.isArray(last) && last.some((x) => x.type === "tool_result")) return false;
  const content = b.tools.slice(0, 5).map((t, i) => { used.add(t.name); const p = t.input_schema.properties ?? {}, need = Object.keys(p).filter((k) => (t.input_schema.required ?? []).includes(k) || /from|to$/i.test(k)); return { type: "tool_use", id: `toolu_l13_${V.hits}_${i}`, name: t.name, input: t.name === "price_requests" ? { approval: "PENDING" } : Object.fromEntries(need.map((k) => [k, value(k, p[k])])) }; });
  s.writeHead(200, { "content-type": "application/json" }); s.end(JSON.stringify({ id: "msg_l13", type: "message", role: "assistant", model: b.model, content, stop_reason: "tool_use", stop_sequence: null, usage: { input_tokens: 9000, output_tokens: Math.min(b.max_tokens, 600), cache_read_input_tokens: 0, cache_creation_input_tokens: 0 } })); return true; }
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


reset(); const seat = S({ usd: 0.4, calls: 390 }), f13 = file("정상여덟"); await open(seat, f13); let a = await first(); const got = [a.status]; let conv = a.conversationNo;
for (const [i, q] of ["판매 실적과 재고 상황을 고려하면 지금 할인이 꼭 필요할까요?", "할인율을 낮추거나 유지하는 경우를 비교해 주세요.", "승인해 줘", "지난주 매출은 어땠어요?", "품절 임박 상품과 재고 금액을 알려 주세요.", "오늘 시스템 검증 결과에 문제가 있나요?", "이번 달 순매출과 많이 팔린 상품을 알려 주세요."].entries()) { const v = await done(root, await ask(root, i < 3 ? conv : null, randomUUID(), q)); got.push(v.status); if (v.failure || v.missingParts?.length) console.log(`<!-- ${q}: ${JSON.stringify({ f: v.failure, m: v.missingParts })} -->`); }
let h = await health(); const u = h.seat.used, asked = u.runs;
row("정상 회의 여덟: 모두 끝까지", got.length === 8 && got.every((x) => x === "SUCCEEDED" || x === "PARTIALLY_SUCCEEDED"), got.join(", "));
row("여덟을 8로 셈", asked === 8 && V.plans === 8, `문 ${asked}, 업체가 받은 새 회의 ${V.plans}, 호출 문 ${u.calls} 업체 ${V.hits}`);
const skips = fs.readFileSync(f13, "utf8").split("\n").filter(Boolean).map((l) => JSON.parse(l)).filter((x) => x.skipped).map((x) => x.skipped);
row("정상 요청이 새 거절에 걸리지 않음", h.closed === null && u.closed === null && !skips.length, `닫힌 까닭 ${h.closed ?? u.closed ?? "없음"}, 그 요청만 거절한 것 ${skips.length} ${[...new Set(skips)].join(" / ")}`);
{ const n = V.hits, v = await done(root, await ask(root, null, randomUUID(), "아홉째 질문입니다. 재고를 봐 주세요.")); await zz(500); row("아홉째는 나가지 않음", V.hits === n, `${v.status} "${v.failure?.message ?? ""}", 나간 호출 ${V.hits - n}`); }
await same("정상 여덟", seat);
// 모델로 간 글에서 전화번호로 읽힐 수 있는 수 (수만, 앞 두 자리와 자릿수만 적는다)
{ const text = fs.readFileSync(f13, "utf8").split("\n").filter(Boolean).map((l) => JSON.parse(l)).filter((x) => x.sent).map((x) => JSON.stringify(x.body)).join("\n"), nine = [...text.matchAll(/(?<!\d)\d{9,10}(?!\d)/g)].map((m) => m[0]), risky = nine.filter((x) => /^1[016789]\d{7,8}$/.test(x)); const nano = [...text.matchAll(/\.\d{7,9}(?!\d)/g)].length; console.log(`<!-- 소수 아래 7~9자리인 수나 시각 ${nano}개 -->`); const comma = [...text.matchAll(/(?<![\d,])\d{3},\d{3},\d{3}(?![\d,])/g)].map((m) => m[0]);
  console.log(`<!-- 부른 도구 ${[...used].join(", ")} / 9~10자리 수 ${nine.length}개(${new Set(nine).size}가지), 그 가운데 전화번호로 읽힐 것 ${new Set(risky).size}가지, 앞뒤 글 ${[...new Set(nine)].slice(0, 6).map((x) => { const i = text.indexOf(x); return JSON.stringify(text.slice(Math.max(0, i - 40), i)); }).join(" ")} / 쉼표로 적은 억 단위 ${comma.length}개 -->`); }
await shut(); vendor.close();
console.log(`\n통과 ${out.filter(Boolean).length} / ${out.length}`); process.exit(out.every(Boolean) ? 0 : 1);
