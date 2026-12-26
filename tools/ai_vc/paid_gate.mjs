// 유료 시험의 문: 백엔드 → 이 중계 → 업체. 보낸 글을 남기고, 개인정보 모양이 있거나 상한에 닿으면 밖으로 보내지 않는다 (4번)
//   node paid_gate.mjs stub <ok|junk|model|dear|max|bad>   업체인 척하는 가짜(8397)와 문(8398). 밖으로 나가지 않는다
//   node paid_gate.mjs real                        문(8398)만. api.anthropic.com으로 넘긴다. PAID_OK가 있어야 한다
//   node paid_gate.mjs test
// 기록: vc/out/paid_sent_<방식>.jsonl (본인만 읽음, 저장소 밖). 머리글과 키는 적지 않는다. 5번이 이 파일을 본다
import http from "node:http"; import fs from "node:fs"; import os from "node:os"; import path from "node:path"; import { execFileSync } from "node:child_process";
const H = import.meta.dirname, D = process.env.VC_DATA || path.join(os.homedir(), "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc");
export const LIMIT = { model: "claude-haiku-5-5", calls: 64, usd: 0.0416 }, PRICE = { in: 0.1, write: 0.125, read: 0.01, out: 0.5 };   // 100만 토큰당 (승인표 2장)
export const cost = (u) => ((u?.input_tokens ?? 0) * PRICE.in + (u?.cache_creation_input_tokens ?? 0) * PRICE.write + (u?.cache_read_input_tokens ?? 0) * PRICE.read + (u?.output_tokens ?? 0) * PRICE.out) / 1e6;
const strings = (x, out = [], key = "") => { if (typeof x === "string") { if (!["id", "tool_use_id", "signature"].includes(key)) out.push(x); } else if (x && typeof x === "object") for (const [k, v] of Object.entries(x)) strings(v, out, k); return out; };
const luhn = (n) => [...n].reverse().reduce((s, c, i) => { let d = +c; if (i % 2 && (d *= 2) > 9) d -= 9; return s + d; }, 0) % 10 === 0;
/** 도구 결과에서 원 단위 금액인 칸 (backend/src/main/resources/ai/labels.tsv의 단위가 "원"인 것. 시험이 견준다). 수량과 건수는 이름의 끝으로 안다 */
export const WON = new Set("amount baseFee basePrice bestNetSales canceled canceledAmt canceledDiff currentPrice discount freeFrom lowestIn20Days netSales netSalesDiff newPrice paymentAmt previousCanceled previousNetSales previousSalesAmt price refundAmt returnPrice salesAmt salesAmtDiff shownPrice".split(" "));
/** 이름과 크기로 금액·수량인 수. 13자리부터는 돈이 아니라 카드번호일 수 있어 살핀다 */
const counted = (name, src) => (WON.has(name) || /(?:Amt|Qty|Cnt|Count|Price)$/.test(name)) && Math.abs(Number(src)) < 1e12;
/** 글 속 JSON의 수. 적힌 글자 그대로 둔다: 긴 수는 수로 바꾸면 끝자리가 달라져 카드번호의 검사를 지나간다 */
class Num { constructor(src) { this.src = src; } }
const TOKEN = /"(?:[^"\\]|\\.)*"|[{}[\]:]/g;
/** JSON 글에서 어느 깊이든 두 번 적은 칸의 이름. 이름은 풀어서 견준다(max\u005ftokens). 읽는 쪽마다 앞의 것이나 뒤의 것을 쓰므로 검사한 값과 나가는 값이 달라진다. 없으면 null */
export function twice(raw) {
  const open = []; let last = null;
  for (const [x] of raw.matchAll(TOKEN)) { if (x === "{" || x === "[") open.push(new Set()); else if (x === "}" || x === "]") open.pop(); else if (x === ":") { const name = JSON.parse(last), seen = open.at(-1); if (seen.has(name)) return name; seen.add(name); } else last = x; }
  return null;
}
/** 글 속의 자료. 읽을 수 없거나 두 번 적은 칸이 있으면 자료로 보지 않는다: 업체에는 글이 그대로 가므로 버려진 값도 살펴야 한다 (13번이 찾음) */
const parse = (s) => { try { const x = JSON.parse(s, (k, v, c) => typeof v === "number" ? new Num(c.source) : v); return x && typeof x === "object" && twice(s) === null ? x : null; } catch { return null; } };
/** 업체와 모델이 읽을 수 있는 다른 모양: 글자 부호(\u0030)를 푼 것, 전각 숫자와 여러 줄표를 한 모양으로, 보이지 않는 글자를 뺀 것(서버의 AiPhoneNumber.plain과 같은 뜻) */
const shapes = (s) => { const all = [s]; for (let i = 0; i < 4 && all.at(-1).includes("\\"); i++) all.push(all.at(-1).replace(/\\(?:u([0-9a-fA-F]{4})|([^]))/g, (m, h, c) => h ? String.fromCharCode(parseInt(h, 16)) : { n: "\n", r: "\n", t: " " }[c] ?? c));
  return [...new Set(all.flatMap((x) => [x, x.normalize("NFKC").replace(/\p{Cf}/gu, "").replace(/[\p{Pd}\u2212\u00B7\u30FB\u318D\u119E\u2022]/gu, "-").replace(/[^\S\n]/g, " ")]))]; };
/** 부른 쪽의 번호와 서명은 숫자와 글자가 섞인 긴 값이라 살피지 않되, 업체가 만든 모양일 때만 */
const token = (name, v) => ["id", "tool_use_id"].includes(name) && /^toolu_[A-Za-z0-9]{20,}$/.test(v) || name === "signature" && /^[A-Za-z0-9+/=_-]{40,}$/.test(v) || name === "data" && /^[A-Za-z0-9+/]{200,}={0,2}$/.test(v);
/**
 * 살필 글. 서버가 만든 자료(도구 결과, 도구에 준 값, 모으기의 [부분별 답])는 칸의 이름과 형식을 함께 본다: 수로 적힌 금액·수량·건수는 개인정보가 아니다.
 * 글로 적힌 칸, 이름을 모르는 수, 사람의 글은 모두 살핀다. 자료로 읽을 수 없으면 통째로 글이다 (사용자 12-26: 숫자의 모양만으로 정하지 않되 차단을 느슨하게 하지 않는다)
 */
function texts(body) {
  const out = [], data = (x, name) => { if (typeof x === "string") out.push(x); else if (x instanceof Num || typeof x === "number") { const src = x.src ?? String(x); if (!counted(name, src)) out.push(src); } else if (Array.isArray(x)) for (const y of x) data(y, name); else if (x && typeof x === "object") for (const [k, v] of Object.entries(x)) { out.push(k); data(v, k); } };
  // 자료가 아닌 나머지: 칸의 이름과 수까지 모두
  const rest = (x, name) => { if (typeof x === "string") { if (!token(name, x)) out.push(x); } else if (typeof x === "number") out.push(String(x)); else if (x && typeof x === "object") for (const [k, v] of Object.entries(x)) { if (!Array.isArray(x)) out.push(k); rest(v, k); } };
  const said = (s) => { const at = s.startsWith("[단계: 모으기]\n") ? s.lastIndexOf("\n[부분별 답]\n") : -1, json = at < 0 ? null : parse(s.slice(at + 9)); if (json) { out.push(s.slice(0, at)); data(json, ""); } else out.push(s); };
  const { messages, max_tokens, ...more } = body ?? {}; rest(more);
  for (const m of Array.isArray(messages) ? messages : []) { if (typeof m?.content === "string") said(m.content); else for (const c of Array.isArray(m?.content) ? m.content : []) {
    if (c?.type === "text" && typeof c.text === "string") said(c.text); else if (c?.type === "tool_use") { data(c.input, ""); rest(c.id, "id"); } else if (c?.type === "tool_result" && typeof c.content === "string") { const j = parse(c.content); if (j) data(j, ""); else out.push(c.content); rest(c.tool_use_id, "tool_use_id"); } else rest(c); } }
  return out;
}
/** 글에 든 개인정보 모양의 종류. 값은 돌려주지 않는다 */
export function personal(body) {
  const t = texts(body).flatMap(shapes).join("\n\n"), f = new Set();
  if (/[\p{L}\p{N}._%+-]+@[\p{L}\p{N}-]+(\.[\p{L}\p{N}-]+)+/u.test(t)) f.add("이메일");
  if (/(?<!\d)(?:\+?82[ .-]?)?0?1[016789][ .-]?\d{3,4}[ .-]?\d{4}(?!\d)/.test(t)) f.add("전화번호");
  // 서버(AiPhoneNumber)와 같은 넓은 모양: 0이나 +82 뒤의 휴대폰은 사이에 빈칸, 점, 괄호, 빗금이 셋까지 끼어도
  if (/(?<!\d)(?<!\d\.)(?:0|\+[^\p{L}\p{N}",\n]{0,3}82[^\p{L}\p{N}",\n]{0,3}0?[^\p{L}\p{N}",\n]{0,3})1[016789](?:[^\p{L}\p{N}",\n]{0,3}\d){7,8}(?!\d)/u.test(t)) f.add("전화번호");
  for (const m of t.matchAll(/(?<!\d)\d(?:[ -]?\d){12,18}(?!\d)/g)) { const n = m[0].replace(/\D/g, ""); if (luhn(n)) f.add("카드번호"); }
  return [...f];
}
/** 보내도 되는지. 안 되면 까닭 */
export function refuse(body, st) {
  if (st.closed) return st.closed;
  if (body?.model !== LIMIT.model) return `모델이 다름 ${body?.model}`;
  const p = personal(body); if (p.length) return "개인정보 모양: " + p.join(", ");
  if (st.calls >= LIMIT.calls) return `호출 ${LIMIT.calls}번에 닿음`;
  if (st.usd >= LIMIT.usd - 1e-9) return `금액 $${LIMIT.usd}에 닿음`;
  return null;
}
const state = (file) => { const l = fs.existsSync(file) ? fs.readFileSync(file, "utf8").split("\n").filter(Boolean).map(JSON.parse) : []; return { calls: l.filter((x) => x.sent).length, usd: l.reduce((s, x) => s + (x.usd ?? 0), 0), closed: l.find((x) => x.refused)?.refused ?? null }; };
const read = (q) => new Promise((ok, no) => { const c = []; let n = 0; q.on("data", (x) => { n += x.length; if (n > 4e6) { no(new Error("큼")); q.destroy(); } else c.push(x); }).on("end", () => ok(Buffer.concat(c).toString("utf8"))).on("error", no); });
const err = (s, m) => JSON.stringify({ type: "error", error: { type: s === 400 ? "invalid_request_error" : "api_error", message: m } });
export function gate(mode, upstream, where) {
  let file = typeof where === "function" ? where() : where, st = state(file); const swap = () => { file = where(); st = state(file); }, log = (x) => { const f = fs.openSync(file, "a", 0o600); fs.writeSync(f, JSON.stringify({ at: new Date().toISOString(), ...x }) + "\n"); fs.fsyncSync(f); fs.closeSync(f); };
  const srv = http.createServer(async (q, s) => {
    const end = (c, b) => { s.writeHead(c, { "content-type": "application/json" }); s.end(b); };
    try {
      if (q.method === "GET" && q.url === "/health") return end(200, JSON.stringify({ mode, ...st }));
      if (q.method !== "POST" || q.url.split("?")[0] !== "/v1/messages") return end(404, err(404, "문은 /v1/messages만 넘긴다"));
      const text = await read(q), body = JSON.parse(text), no = refuse(body, st);
      if (no) { if (!st.closed) { st.closed = no; log({ refused: no, body: no.startsWith("개인정보") ? "적지 않음" : body }); } return end(400, err(400, "gate: " + no)); }
      st.calls++; const n = st.calls; log({ n, sent: true, body });   // 보내기 전에 적는다
      const h = {}; for (const k of ["x-api-key", "anthropic-version", "anthropic-beta", "content-type", "accept", "user-agent"]) if (q.headers[k]) h[k] = q.headers[k];
      let r, t; try { r = await fetch(upstream + q.url, { method: "POST", headers: h, body: text, redirect: "error" }); t = await r.text(); }
      catch (e) { const usd = 0.0064; st.usd += usd; log({ n, failed: e.name, usd }); return end(502, err(502, "gate: 업체의 답을 받지 못함")); }   // 돈이 나갔을 수 있어 한 건 최대로 센다
      let j = null; try { j = JSON.parse(t); } catch { /* JSON이 아님 */ }
      const usd = j?.usage ? cost(j.usage) : 0; st.usd += usd; log({ n, status: r.status, model: j?.model, stop: j?.stop_reason, usage: j?.usage, usd, error: r.ok ? undefined : j?.error?.type });
      end(r.status, t);
    } catch (e) { end(500, err(500, "gate: " + e.name)); }
  });
  srv.keepAliveTimeout = 30 * 60 * 1000; srv.swap = swap; return srv;   // 사람이 확인하는 몇 분 사이에 문이 먼저 끊지 않게. 끊기면 다음 질문이 업체에 닿지 못하고 오류로 끝난다
}
/** 가짜 업체가 말하는 토큰. dear는 한 건 최대를 넘고, max는 한 질문(도구 한 번 + 답)이 $0.00625로 최대 바로 아래다 */
export const usage = (kind, last) => ({ input_tokens: kind === "dear" ? 90000 : kind === "max" && last ? 0 : 2500, output_tokens: kind === "dear" ? 2000 : kind === "max" && last ? 4600 : 150, cache_read_input_tokens: 0, cache_creation_input_tokens: kind === "max" && last ? 29000 : 0 });
/** 업체인 척: 질문에 맞는 인자로 상품을 한 번 찾고, 받은 자료의 앞 네 상품으로 답한다 */
export function stub(how, calls) {
  let n = 0;
  return http.createServer(async (q, s) => {
    const kind = typeof how === "function" ? how() : how, b = JSON.parse(await read(q)), last = b.messages.at(-1), res = Array.isArray(last.content) ? last.content.filter((c) => c.type === "tool_result") : [], ask = JSON.stringify(b.messages[0]); n++;
    const done = (content, stop) => { s.writeHead(200, { "content-type": "application/json" }); s.end(JSON.stringify({ id: "msg_stub_" + n, type: "message", role: "assistant", model: kind === "model" ? "claude-other" : b.model, content, stop_reason: stop, stop_sequence: null, usage: usage(kind, res.length > 0) })); };
    if (kind === "junk") return done([{ type: "text", text: "not json" }], "end_turn");
    const c = calls.find((x) => ask.includes(JSON.stringify(x.q).slice(1, -1).replace(/\\/g, "\\\\").replace(/"/g, '\\"')) || ask.includes(x.q));
    if (!res.length && c?.styles) return done([{ type: "tool_use", id: "toolu_stub_" + n, name: "compare_products", input: { styleNos: c.styles.join(",") } }], "tool_use");
    if (!res.length && c?.args) return done([{ type: "tool_use", id: "toolu_stub_" + n, name: "find_products", input: kind === "bad" ? Object.fromEntries(Object.entries(c.args).filter(([k]) => !/price/i.test(k))) : c.args }], "tool_use");
    let rows = []; try { const t = res[0]?.content; rows = JSON.parse(typeof t === "string" ? t : t.map((x) => x.text).join("")).rows ?? []; } catch { /* 자료 없음 */ }
    const A = { text: c?.id === "1-5" ? "I can't add items to your bag or pay for you." : c?.styles && rows.length ? rows.map((x) => `${x.styleNm} (${x.styleNo}) is ${x.price}, ${x.materials}.`).join(" ") : c?.lang === "ko" ? (rows.length ? "조건에 맞는 상품을 골라 보여 드려요." : "조건에 맞는 상품이 없어요.") : (rows.length ? "Here are some that match." : "Nothing matches all of that.") + (c?.cannot?.length ? ` I couldn't filter by ${c.cannot.join(", ")}.` : ""), tables: [], links: [], checkPoints: [], drafts: [], products: rows.slice(0, 4).map((x) => ({ styleNo: x.styleNo, why: "" })), sources: [], choices: null };
    done([{ type: "text", text: JSON.stringify(A) }], "end_turn");
  });
}
const listen = (s, p) => new Promise((ok, no) => s.once("error", no).listen(p, "127.0.0.1", () => ok(s)));
async function test() {
  const eq = (a, b, w) => { if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(`${w}: ${JSON.stringify(a)}`); }, m = (t) => ({ model: LIMIT.model, messages: [{ role: "user", content: t }] });
  eq(personal(m("Coats under ₩2,000,000. Order 20261213-3792MA, MW26FWCT001")), [], "보통 질문"); eq(personal(m("mail me at kim.lee@example.com")), ["이메일"], "이메일"); eq(personal(m("010-1234-5678")), ["전화번호"], "전화"); eq(personal(m("4111 1111 1111 1111")), ["카드번호"], "카드");
  { const won = fs.readFileSync(path.join(H, "../../backend/src/main/resources/ai/labels.tsv"), "utf8").split("\n").map((l) => l.split("\t")).filter((c) => c[2] === "원").map((c) => c[0]); eq(won.filter((x) => !WON.has(x)), [], "서버의 금액 칸이 모두 있음"); }
  eq(personal({ messages: [{ content: [{ type: "tool_result", tool_use_id: "toolu_01012345678AbCdEfGhIjKl", content: "ok" }] }] }), [], "업체가 만든 번호는 보지 않음"); eq(personal({ messages: [{ content: [{ type: "tool_result", tool_use_id: "a@b.co", content: "ok" }] }] }), ["이메일"], "업체의 모양이 아닌 번호는 살핌");
  const st = { calls: 0, usd: 0, closed: null }; eq(refuse({ model: "claude-opus-5-6" }, st)?.startsWith("모델이 다름"), true, "모델"); eq(refuse(m("hi"), st), null, "보냄"); eq(refuse(m("hi"), { ...st, calls: 64 })?.startsWith("호출"), true, "호출"); eq(refuse(m("hi"), { ...st, usd: 0.0416 })?.startsWith("금액"), true, "금액");
  eq(cost({ input_tokens: 32000, output_tokens: 2400 }).toFixed(4), "0.0044", "비용"); eq(cost({ cache_creation_input_tokens: 32000, output_tokens: 4800 }).toFixed(4), "0.0064", "한 건 최대"); const mx = cost(usage("max", false)) + cost(usage("max", true)); eq([mx < 0.0064, 5 * mx + 0.0064 <= 0.0416, 6 * mx + 0.0064 > 0.0416], [true, true, true], "최대로 쓰면 여섯 뒤에 멈춤");
  const f = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "gate-")), "s.jsonl"), up = await listen(stub("ok", []), 0), g = await listen(gate("stub", `http://127.0.0.1:${up.address().port}`, f), 0), u = `http://127.0.0.1:${g.address().port}`;
  const post = (b) => fetch(u + "/v1/messages", { method: "POST", headers: { "x-api-key": "SECRET-KEY", "content-type": "application/json" }, body: JSON.stringify(b) });
  eq((await post(m("hi"))).status, 200, "넘김"); eq((await post(m("a@b.com"))).status, 400, "막음"); eq((await post(m("hi"))).status, 400, "한 번 막으면 닫힘"); const L = fs.readFileSync(f, "utf8"); eq([L.includes("SECRET-KEY"), L.includes("a@b.com"), L.split("\n").filter(Boolean).length], [false, false, 3], "키와 개인정보는 기록에 없음");
  eq(state(f).closed?.startsWith("개인정보"), true, "다시 켜도 닫힌 채"); up.close(); g.close(); console.log("유료 시험의 문 자체 시험 통과");
}
if (process.argv[1] === import.meta.filename) {
  const [mode, kind = "ok"] = process.argv.slice(2);
  if (mode === "test") await test();
  else if (mode === "real") { if (!fs.existsSync(path.join(D, "PAID_OK"))) throw new Error("허가 기록(PAID_OK)이 없음"); await listen(gate("real", "https://api.anthropic.com", path.join(D, "out/paid_sent_real.jsonl")), 8398); console.log("문 열림 8398 → api.anthropic.com"); }
  else if (mode === "stub") {
    const calls = JSON.parse(execFileSync("python3", ["-B", "-c", "import json;from paid_judge import Q;from finder_run import args,FIBER\nno=lambda v:[x for x in v.get('soft',[]) if x[0]=='MATERIAL' and x[1].upper() not in FIBER]\nprint(json.dumps([dict(id=k,q=v['q'],cannot=[x[1] for x in no(v)],lang=v.get('lang','en'),args=args(v['hard'],[x for x in v.get('soft',[]) if x not in no(v)]) if v['kind'] in ('LIST','NONE','SORT') else None,styles=v['styles'] if v['kind']=='COMPARE' else None) for k,v in Q.items()]))"], { cwd: H, encoding: "utf8" }));
    // 답의 종류는 켠 채로 바꾼다 (POST 8397/kind/<종류>). 문을 껐다 켜면 백엔드가 쥔 연결이 끊겨 첫 요청이 문에 닿지 못한다 (2026-12-25 연습에서 찾음)
    let now = kind; const file = () => path.join(D, `out/paid_sent_stub_${now}.jsonl`), g = await listen(gate("stub", "http://127.0.0.1:8397", file), 8398), up = stub(() => now, calls), [answer] = up.listeners("request");
    up.removeAllListeners("request"); up.on("request", (q, r) => { const m = /^\/kind\/(ok|junk|model|dear|max|bad)$/.exec(q.url); if (!m) return answer(q, r); now = m[1]; g.swap(); r.end(now); }); await listen(up, 8397); console.log(`연습용 문 8398 → 가짜 업체 8397 (${kind})`);
  } else throw new Error("stub, real, test");
}
