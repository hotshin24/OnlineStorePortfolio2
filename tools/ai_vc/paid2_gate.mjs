// 유료-2의 문. 4번의 paid_gate.mjs를 그대로 쓰고(보낸 글 기록, 개인정보 모양이면 닫힘, 키는 적지 않음) 상한과 기록 파일만 유료-2의 것으로 바꾼다 (7번)
//   node paid2_gate.mjs stub [ok|cut|dear|model|max]   가짜 업체(8397)와 문(8398). 밖으로 나가지 않는다
//   node paid2_gate.mjs real                               문(8398)만. PAID_OK에 유료2의 줄이 있어야 한다
// 기록: <VC_DATA>/out/paid2_sent_<real|stub_종류>.jsonl (본인만 읽음, 저장소 밖)
import http from "node:http"; import fs from "node:fs"; import os from "node:os"; import path from "node:path"; import { Readable } from "node:stream"; import { gate, LIMIT as DOOR, PRICE } from "./paid_gate.mjs"; import { LIMIT, MODEL } from "./paid2_run.mjs";
const D = process.env.VC_DATA || path.join(os.homedir(), "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc");
Object.assign(DOOR, { model: MODEL, calls: LIMIT.calls, usd: LIMIT.usd });
/**
 * 이 호출이 가장 비쌀 때의 금액. 토큰은 글자의 바이트 수보다 많을 수 없다고 보고, 사진은 한 장 5,000, 업체가 붙이는 도구 안내는 1,000으로 넉넉히 잡는다.
 * 입력은 캐시에 쓰는 값(가장 비쌈)으로, 답은 max_tokens를 다 쓴 것으로 센다. 10만 토큰을 넘을 수 있으면 긴 글의 단가(다섯 배)
 */
export function most(body) {
  let images = 0; const text = JSON.stringify(body, (k, v) => v?.type === "base64" && typeof v.data === "string" ? (images++, { type: "base64" }) : v), tokens = Buffer.byteLength(text) + images * 5000 + 1000, rate = tokens > 100000 ? 5 : 1;
  return (tokens * PRICE.write + (Number.isInteger(body.max_tokens) && body.max_tokens > 0 ? body.max_tokens : 64000) * PRICE.out) * rate / 1e6;
}
export function door(mode, upstream, file, kind) {
  const g = gate(mode, upstream, file), [pass] = g.listeners("request"), swap = g.swap; g.removeAllListeners("request");
  let held = 0, extra = 0, closed = null; const at = () => typeof file === "function" ? file() : file, log = (x) => fs.appendFileSync(at(), JSON.stringify({ at: new Date().toISOString(), ...x }) + "\n", { mode: 0o600 });
  const seen = () => { let b; pass({ method: "GET", url: "/health" }, { writeHead() {}, end(x) { b = JSON.parse(x); } }); return { ...b, usd: b.usd + extra, closed: b.closed ?? closed }; };
  g.swap = () => { swap(); held = extra = 0; closed = null; };
  g.on("request", async (q, s) => {
    const json = (c, b) => { s.writeHead(c, { "content-type": "application/json" }); s.end(JSON.stringify(b)); };
    if (q.method === "GET" && q.url === "/health") return json(200, { ...seen(), held, batch: "유료2", kind: typeof kind === "function" ? kind() : kind });
    const c = []; let n = 0; try { for await (const x of q) { n += x.length; if (n > 4e6) throw new Error("큼"); c.push(x); } } catch { return json(400, { type: "error", error: { type: "invalid_request_error", message: "gate: 읽지 못함" } }); }
    const raw = Buffer.concat(c); let max = 0; try { max = most(JSON.parse(raw)); } catch { /* 문이 거절한다 */ }
    // 호출마다, 보내기 전에: 쓴 것 + 답을 기다리는 다른 호출의 최대 + 이 호출의 최대가 상한을 넘을 수 있으면 보내지 않고 문을 닫는다 (사용자 12-26 08:42)
    const now = seen();
    if (!now.closed && now.usd + held + max > LIMIT.usd + 1e-9) { closed = `다음 호출의 최대 $${max.toFixed(4)}까지 더하면 $${LIMIT.usd}를 넘을 수 있음 (쓴 것 $${now.usd.toFixed(4)}, 기다리는 것 $${held.toFixed(4)})`; log({ refused: closed }); }
    if (closed) return json(400, { type: "error", error: { type: "invalid_request_error", message: "gate: " + closed } });
    held += max; const mine = at();
    try { await pass(Object.assign(Readable.from([raw]), { method: q.method, url: q.url, headers: q.headers }), s); }
    finally { if (mine === at()) { held = Math.max(0, held - max); if (s.statusCode === 502 && max > 0.0064) { extra += max - 0.0064; log({ more: "답을 받지 못한 호출을 최대로 셈", usd: max - 0.0064 }); } } }   // 문은 0.0064로 적었다
  }); return g;
}
/** 답 형식의 필수 칸을 빈 값으로 채운다. 도우미마다 형식이 달라도 읽힌다 */
const fill = (s, name) => s.anyOf ? null : s.enum ? s.enum[0] : Array.isArray(s.type) ? null : s.type === "object" ? Object.fromEntries((s.required ?? []).map((k) => [k, fill(s.properties[k], k)])) : s.type === "array" ? [] : s.type === "string" ? (name === "text" ? "조회한 자료를 정리했습니다." : "") : s.type === "integer" || s.type === "number" ? 0 : s.type === "boolean" ? false : null;
const day = (n) => new Date(Date.now() + 9 * 3600e3 - n * 864e5).toISOString().slice(0, 10);
const ASK = { price_requests: () => ({ approval: "PENDING" }), product_stat: () => ({ from: day(7), to: day(1) }), stock_search: () => ({}), batch_runs: () => ({}), find_products: () => ({}) };
/** 업체인 척. 회의의 나누기는 몇 번째 회차인지 보고 네 에이전트 → 매출·재고 → 가격을 고른다 */
export function stub(how, slow = 0) {
  let n = 0;
  return http.createServer(async (q, s) => {
    const kind = (typeof how === "function" ? how() : how).split("-")[0], c = []; for await (const x of q) c.push(x); const b = JSON.parse(Buffer.concat(c)), first = b.messages[0].content, text = typeof first === "string" ? first : first.map((x) => x.text ?? "").join(""), last = b.messages.at(-1).content, back = Array.isArray(last) && last.some((x) => x.type === "tool_result"), names = (b.tools ?? []).map((t) => t.name), form = b.output_config?.format?.schema; n++; if (slow) await new Promise((x) => setTimeout(x, slow));
    const size = kind === "dear" ? { input_tokens: 190000, output_tokens: b.max_tokens } : kind === "max" ? { input_tokens: 9000, output_tokens: Math.min(b.max_tokens, 600) } : { input_tokens: 2500, output_tokens: 150 };
    const done = (content, stop) => { s.writeHead(200, { "content-type": "application/json" }); s.end(JSON.stringify({ id: `msg_stub2_${n}`, type: "message", role: "assistant", model: kind === "model" ? "claude-other" : b.model, content, stop_reason: stop, stop_sequence: null, usage: { cache_read_input_tokens: 0, cache_creation_input_tokens: 0, ...size } })); };
    const say = (x, stop = "end_turn") => done([{ type: "text", text: typeof x === "string" ? x : JSON.stringify(x) }], stop), tool = names.find((x) => ASK[x]);
    if (form?.properties?.scope) { const turn = text.split("[앞선 질문]").length - 1, who = [["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"], ["SALES_ANALYST", "OPERATIONS_ASSISTANT"], ["PRICE_REVIEW"]][Math.min(turn, 2)]; return say({ scope: "UNKNOWN", parts: who.map((agent) => ({ agent, question: "맡은 자료를 조회해 정리한다." })) }); }
    if (tool && !back) return done([{ type: "tool_use", id: `toolu_stub2_${n}`, name: tool, input: ASK[tool]() }], "tool_use");
    if (kind === "cut" && names.includes("product_stat")) return say('{"te', "max_tokens");
    return say(form ? fill(form) : "ok");
  });
}
const listen = (s, p) => new Promise((ok, no) => s.once("error", no).listen(p, "127.0.0.1", () => ok(s)));
if (process.argv[1] === import.meta.filename) {
  const [mode, kind = "ok"] = process.argv.slice(2);
  if (mode === "real") { const f = path.join(D, "PAID_OK"); if (!fs.existsSync(f) || !fs.readFileSync(f, "utf8").split("\n").some((l) => l.trim() === `유료2 ${MODEL} 0.40`)) throw new Error("유료2의 허가 기록이 없음"); await listen(door("real", "https://api.anthropic.com", path.join(D, "out/paid2_sent_real.jsonl"), "real"), 8398); console.log("문 열림 8398 → api.anthropic.com (유료2)"); }
  else if (mode === "stub") {
    // 종류는 켠 채로 바꾼다(POST 8397/kind/<종류-번호>, 번호마다 새 기록 파일). 문을 껐다 켜면 백엔드가 쥔 연결이 끊겨 첫 요청이 닿지 못한다 (4번이 연습에서 찾음)
    let now = kind; const g = door("stub", "http://127.0.0.1:8397", () => path.join(D, `out/paid2_sent_stub_${now}.jsonl`), () => `stub_${now}`), up = stub(() => now, Number(process.env.STUB_SLOW_MS ?? 0)), [answer] = up.listeners("request");
    up.removeAllListeners("request"); up.on("request", (q, s) => { const m = /^\/kind\/((ok|cut|dear|model|max)-\d+)$/.exec(q.url); if (!m) return answer(q, s); now = m[1]; g.swap(); s.end(now); }); await listen(up, 8397); await listen(g, 8398); console.log(`연습용 문 8398 → 가짜 업체 8397 (유료2, ${kind})`); }
  else throw new Error("stub, real");
}
