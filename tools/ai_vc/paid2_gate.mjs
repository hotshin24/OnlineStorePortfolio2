// 유료-2의 문: 백엔드 → 이 중계 → 업체. 보낸 글을 남기고, 개인정보 모양이 있거나 상한을 넘을 수 있으면 밖으로 보내지 않는다 (7번. 개인정보 모양과 단가는 4번의 paid_gate.mjs)
//   node paid2_gate.mjs stub [ok|cut|dear|model|max]   가짜 업체(8397)와 문(8398). 밖으로 나가지 않는다
//   node paid2_gate.mjs real [--first]                     문(8398)만. PAID_OK에 유료2의 줄이 있어야 한다. 맨 처음 한 번만 --first(아래)
//   node paid2_gate.mjs real|stub [종류] --seat 이름         사람이 화면에서 직접 묻는 자리. 상한은 PAID_OK의 "유료2-자리 이름 금액 실행 호출" 줄에서만 읽고, 유료2 전체의 상한도 함께 본다
// 기록: ① <VC_DATA>/out/paid2_sent_<real|stub_종류>.jsonl ② 다른 폴더의 같은 사본 ③ 두 폴더 밖의 표시(마지막 순번과 내용의 지문). real은 ② ~/.monowave-paid2/ ③ ~/.monowave-paid2-begun. 이 셋이 곧 셈이다. 머리글과 키는 적지 않는다
// 셈을 확인할 수 없으면 0부터 세지 않고 막는다 (사용자 12-26, STB-166): 켤 때 셋 가운데 하나라도 없거나 서로 맞지 않으면 켜지지 않고(짧은 쪽으로 고치지도 않는다), 도는 도중 바뀌면 다음 호출부터 막는다
//   처음(--first): 셋이 모두 없을 때 한 번만. 표시가 남으므로 기록을 지워도 다시 처음일 수 없다
//   셈이 망가졌을 때: 되살리는 명령은 없다. 업체 Console에서 이 키의 실제 사용액과 호출 수를 사람이 보고, 총괄(1번)과 사용자가 남은 몫을 다시 정한다
// 키: 실제 키는 이 문만 가진다(맥의 열쇠고리 monowave-paid-test에서 켤 때 읽음). 서버에는 가짜 키를 준다: 서버가 주소를 잘못 알아 업체로 바로 가도 401이고 0원이다
import http from "node:http"; import { createHash } from "node:crypto"; import fs from "node:fs"; import os from "node:os"; import path from "node:path"; import { execFileSync } from "node:child_process"; import { cost, personal, PRICE } from "./paid_gate.mjs"; import { LIMIT, MODEL } from "./paid2_run.mjs";
const D = process.env.VC_DATA || path.join(os.homedir(), "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc");
/**
 * 이 호출이 가장 비쌀 때의 금액. 토큰은 글자의 바이트 수보다 많을 수 없다고 보고, 사진은 한 장 5,000, 업체가 붙이는 도구 안내는 1,000으로 넉넉히 잡는다.
 * 입력은 캐시에 쓰는 값(가장 비쌈)으로, 답은 max_tokens를 다 쓴 것으로 센다. 10만 토큰을 넘을 수 있으면 긴 글의 단가(다섯 배)
 */
export function most(body) {
  let images = 0; const text = JSON.stringify(body, (k, v) => v?.type === "base64" && typeof v.data === "string" ? (images++, { type: "base64" }) : v), tokens = Buffer.byteLength(text) + images * 5000 + 1000, rate = tokens > 100000 ? 5 : 1;
  return (tokens * PRICE.write + (Number.isInteger(body.max_tokens) && body.max_tokens > 0 ? body.max_tokens : 64000) * PRICE.out) * rate / 1e6;
}
/**
 * 금액의 최대를 셀 수 있는 글인가. 우리 서버가 보내는 모양만 넘긴다: 업체 쪽 도구(web_search 등), 문서와 주소로 주는 사진, 오래 두는 캐시, 빠른 처리처럼 따로 요금이 붙거나 most가 모르는 것은 보내지 않는다 (32번이 찾음)
 * @return 처음 걸린 것의 이름. 없으면 null
 */
const TOP = new Set(["model", "max_tokens", "system", "messages", "tools", "thinking", "output_config"]), TOOL = new Set(["name", "description", "input_schema"]), FORM = { output_config: ["effort", "format"], format: ["type", "schema"], source: ["type", "media_type", "data"] }, BLOCK = { text: ["text", "citations"], image: ["source"], tool_use: ["id", "name", "input", "caller"], tool_result: ["tool_use_id", "content", "is_error"], thinking: ["thinking", "signature"], redacted_thinking: ["data"] };
export function strange(b, raw = "") {
  if (!b || typeof b !== "object" || Array.isArray(b)) return "글의 모양";
  // 어느 깊이에서든 같은 칸을 두 번 적은 글은 읽는 쪽마다 다르게 읽을 수 있다. 이름은 풀어서 견준다(max\u005ftokens). 정상 요청에는 없다
  const open = []; let last = null; for (const [x] of raw.matchAll(/"(?:[^"\\]|\\.)*"|[{}[\]:]/g)) { if (x === "{" || x === "[") open.push(new Set()); else if (x === "}" || x === "]") open.pop(); else if (x === ":") { const name = JSON.parse(last), seen = open.at(-1); if (seen.has(name)) return "두 번 적은 칸 " + name.slice(0, 40); seen.add(name); } else last = x; }
  if (!Number.isInteger(b.max_tokens) || b.max_tokens < 1) return "max_tokens";
  const key = Object.keys(b).find((k) => !TOP.has(k)); if (key) return key; if (typeof b.system !== "string" && b.system !== undefined) return "system"; if (!Array.isArray(b.messages) || !b.messages.length) return "messages"; if (b.tools !== undefined && !Array.isArray(b.tools)) return "tools";
  for (const t of b.tools ?? []) if (!t || typeof t !== "object" || !t.input_schema || Object.keys(t).some((k) => !TOOL.has(k))) return "tools: " + (t?.type ?? "모르는 칸");
  const only = (o, name) => o === undefined || o && typeof o === "object" && Object.keys(o).every((k) => FORM[name].includes(k));
  if (b.thinking !== undefined && JSON.stringify(b.thinking) !== '{"type":"disabled"}') return "thinking"; if (!only(b.output_config, "output_config") || !only(b.output_config?.format, "format")) return "output_config";
  const blocks = (list) => { for (const x of list) { if (!Object.hasOwn(BLOCK, x?.type ?? "")) return String(x?.type ?? "모르는 조각"); const k = Object.keys(x).find((y) => y !== "type" && !BLOCK[x.type].includes(y)); if (k) return `${x.type}: ${k}`; if (x.citations?.length || x.caller && x.caller.type !== "direct") return x.type; if (x.type === "image" && (x.source?.type !== "base64" || !only(x.source, "source"))) return "image: " + x.source?.type; if (x.type === "tool_result" && typeof x.content !== "string") return "tool_result"; } return null; };
  for (const m of b.messages) { if (!["user", "assistant"].includes(m?.role) || Object.keys(m).length !== 2) return "message"; if (typeof m.content === "string") continue; if (!Array.isArray(m.content)) return "content"; const y = blocks(m.content); if (y) return y; }
  return null;
}
/** 자리의 상한은 허가 기록(PAID_OK)의 줄에서만 읽는다: "유료2-자리 <이름> <금액> <실행> <호출>". 명령에서 늘릴 수 없다 */
export function seatOf(text, name) {
  const l = text.split("\n").map((x) => x.trim().split(/\s+/)).filter((x) => x[0] === "유료2-자리" && x[1] === name); if (l.length !== 1) throw new Error(`자리 ${name}의 허가 줄이 ${l.length}개`);
  const [usd, runs, calls] = l[0].slice(2).map(Number); if (l[0].length !== 5 || ![usd, runs, calls].every((x) => x > 0) || !Number.isInteger(runs) || !Number.isInteger(calls) || usd > LIMIT.usd || runs > LIMIT.runs || calls > LIMIT.calls) throw new Error("자리의 상한이 맞지 않음"); return { name, usd, runs, calls };
}
const amount = (x, w) => { if (typeof x !== "number" || !Number.isFinite(x) || x < 0) throw new Error(`셈 파일의 ${w}이 0 이상의 수가 아님`); return x; };
/** 셈이 있는 세 자리. 실제 것의 사본과 표시는 VC_DATA와 상관없이 하나라, 다른 폴더로 켜도 앞의 셈과 맞지 않으면 켜지지 않는다 */
export function places(file, mode = "stub") {
  if (mode === "real") return [file, path.join(os.homedir(), ".monowave-paid2/sent_real.jsonl"), path.join(os.homedir(), ".monowave-paid2-begun")];
  const m = path.join(process.env.PAID2_MIRROR || path.join(os.tmpdir(), "paid2-mirror"), createHash("sha256").update(path.resolve(file)).digest("hex").slice(0, 16)); return [file, m + ".jsonl", m + ".mark"];
}
const put = (f, x, how) => { fs.mkdirSync(path.dirname(f), { recursive: true, mode: 0o700 }); const h = fs.openSync(f, how, 0o600); try { fs.writeSync(h, x); fs.fsyncSync(h); } finally { fs.closeSync(h); } }, stamp = (rows, hash) => JSON.stringify({ batch: "유료2", rows, sha256: hash.copy().digest("hex") }) + "\n";
/** 시험과 연습에만: 앞서 쓴 것이 있는 셈을 만든다 */
export function seed(file, text) { const [a, b, m] = places(file); put(a, text, "w"); put(b, text, "w"); put(m, stamp(text.split("\n").filter(Boolean).length, createHash("sha256").update(text)), "w"); }
/** 세 자리에 함께 적는 기록. 적기 전과 새로 세기 전에 내가 마지막으로 적은 그대로인지 본다. 하나에만 적힌 채 꺼졌으면 서로 맞지 않아 다시 켜지지 않는다 @param begin 처음 여는 것이 허락됐는가 */
function ledger(file, mode, begin) {
  const [a, b, m] = places(file, mode), all = [a, b, m], read = (f) => { try { return fs.readFileSync(f, "utf8"); } catch (e) { if (e.code === "ENOENT") return null; throw e; } }, no = (why) => { throw new Error(why + ". 앞서 쓴 것을 확인할 수 없어 켜지 않는다"); }, [x, y, z] = all.map(read);
  if (x === null && y === null && z === null) { if (!begin) no("셈 파일이 없음"); } else if (x === null || y === null || z === null) no("셈 파일이 없음: 세 자리 가운데 일부가 없음");
  else if (!x || !y || !z) no("셈 파일이 비었음"); else if (x !== y) no("두 곳의 셈이 서로 다름");
  const hash = createHash("sha256").update(x ?? ""); let rows = (x ?? "").split("\n").filter(Boolean).length; if (z !== null && z !== stamp(rows, hash)) no("셈의 마지막 표시와 맞지 않음(예전 것으로 되돌아갔거나 한쪽만 적힘)");
  const now = () => all.map((f) => { try { const s = fs.statSync(f, { bigint: true }); return `${s.ino} ${s.size} ${s.mtimeNs}`; } catch { return "없음"; } }).join("|"); let last = now();
  return { text: x ?? "", same: () => now() === last, add(row) {
    if (now() !== last) throw new Error("셈 파일이 도중에 바뀜");
    const l = JSON.stringify({ at: new Date().toISOString(), ...row }) + "\n"; put(a, l, "a"); put(b, l, "a"); hash.update(l); rows++; put(m, stamp(rows, hash), "w"); last = now();
  } };
}
/**
 * 셈을 읽는다. 호출마다 두 줄이다: 보내기 전의 {n, sent, max, seat, run}와 답을 받은 뒤의 {n, usd}. 뒤의 줄이 없으면(답을 기다리다 꺼짐) 최대로 센다.
 * 자리는 줄마다 적혀 있어 언제 껐다 켰는지, 며칠인지와 상관없다. 읽을 수 없는 줄이나 이상한 값이 있으면 켜지지 않는다
 */
export function load(text) {
  const t = { calls: new Map(), closed: null, seats: {} };
  for (const x of text.split("\n").filter(Boolean).map((l) => JSON.parse(l))) {
    if (x.sent) { if (!Number.isInteger(x.n) || t.calls.has(x.n)) throw new Error("셈 파일의 번호가 이상함"); t.calls.set(x.n, { max: x.max === undefined ? null : amount(x.max, "최대"), usd: null, seat: x.seat ?? null, run: x.run === true, stage: x.stage ?? null, at: Date.parse(x.at) }); }
    else if (x.usd !== undefined) { const c = t.calls.get(x.n); if (!c) throw new Error("셈 파일에 보내지 않은 호출의 금액이 있음"); if (c.usd !== null) throw new Error("셈 파일에 한 호출의 금액이 두 번 있음"); c.usd = amount(x.usd, "금액"); }
    if (x.refused) t.closed = x.refused; if (x.seatClosed) t.seats[x.seat] = x.seatClosed;
  }
  if ([...t.calls.values()].some((c) => c.max === null && c.usd === null)) throw new Error("셈 파일에 금액을 알 수 없는 호출이 있음");
  return t;
}
/** 고른 호출들의 합. 금액은 끝난 것은 실제, 기다리는 것은 최대 */
const sum = (t, pick = () => true) => [...t.calls.values()].filter(pick).reduce((a, c) => ({ runs: a.runs + (c.run ? 1 : 0), calls: a.calls + 1, usd: a.usd + (c.usd ?? c.max) }), { runs: 0, calls: 0, usd: 0 });
/** 업체의 답에서 실제 금액. 셈을 읽을 수 없으면 null이고 최대로 센다. 입력이 10만 토큰을 넘으면 긴 글의 단가 */
export function paid(status, j) {
  // 거절한 답(4xx)도 0원으로 세지 않는다: 요금이 없다는 공식 문장을 찾지 못했다(오류 문서, 12-26 확인)
  // 모르는 쓰임(업체 도구, 오래 두는 캐시, 다른 등급과 지역)이 적혀 있으면 우리 단가로 셀 수 없다
  const none = (v) => v === null || v === undefined || v === 0 || v === false || typeof v === "object" && Object.values(v).every(none), PLAIN = { service_tier: ["standard"], speed: ["standard"], inference_geo: ["global", "not_available"] };
  const known = (k, v) => ["input_tokens", "output_tokens", "cache_read_input_tokens", "cache_creation_input_tokens", "output_tokens_details"].includes(k) || none(v) || PLAIN[k]?.includes(v) || k === "cache_creation" && Object.entries(v).every(([x, y]) => x === "ephemeral_5m_input_tokens" || none(y));
  if (j?.usage && typeof j.usage === "object" && !Object.entries(j.usage).every(([k, v]) => known(k, v))) return null;
  const u = j?.usage, n = (k, need) => u?.[k] === undefined || u?.[k] === null ? !need : Number.isInteger(u[k]) && u[k] >= 0;
  if (status !== 200 || !n("input_tokens", true) || !n("output_tokens", true) || !n("cache_read_input_tokens") || !n("cache_creation_input_tokens")) return null;
  return cost(u) * ((u.input_tokens + (u.cache_read_input_tokens ?? 0) + (u.cache_creation_input_tokens ?? 0)) > 100000 ? 5 : 1);
}
/** 한 실행의 첫 호출이면 그 글의 모양. 이어지는 호출이면 null: 서버는 도구 결과를 돌려줄 때만 메시지를 더하고, 사람의 글은 언제나 첫 메시지의 글이라 도구 결과가 될 수 없다 */
const PART = /\n맡은 부분만 답한다\. 자료는 한 번에 모두 조회한다\.$/, MEETING_MS = 5 * 60e3;
const stageOf = (b) => { const c = b?.messages, x = c?.[0]?.content, text = typeof x === "string" ? x : Array.isArray(x) ? x.filter((p) => p?.type === "text").map((p) => p.text).join("\n") : ""; const back = c?.at?.(-1); return c?.length > 1 && back.role === "user" && Array.isArray(back.content) && back.content.length > 0 && back.content.every((p) => p?.type === "tool_result") ? null : text.startsWith("[단계: 나누기]") ? "나누기" : text.startsWith("[단계: 모으기]") ? "모으기" : PART.test(text) ? "부분" : "질문"; };
/**
 * 새 질문으로 세는가. 글의 모양은 사람의 질문으로도 만들 수 있어 모양만 믿지 않는다(14번이 찾음): 회의 안의 호출은 앞서 센 나누기 하나마다 부분 넷과 모으기 하나까지만 인정하고,
 * 모으기가 지나갔거나 5분이 넘은 회의의 남은 몫은 쓸 수 없다. 넘으면 새 질문으로 센다. 끊겨서 다시 부른 것도 하나로 더 셀 수 있다(적게 세지 않으려고)
 */
function begins(b, calls) {
  const stage = stageOf(b); let parts = 0, reports = 0; if (stage !== "부분" && stage !== "모으기") return stage !== null;
  for (const c of calls.values()) {
    if (!(Date.now() - c.at < MEETING_MS)) continue;
    if (c.run) { if (c.stage === "나누기") { parts += 4; reports++; } } else if (c.stage === "부분") parts--; else if (c.stage === "모으기") { reports--; parts = Math.min(parts, 4 * reports); }
  }
  return (stage === "부분" ? parts : reports) <= 0;
}
const HEADERS = ["x-api-key", "anthropic-version", "content-type", "accept", "user-agent"];
/**
 * @param seat 사람이 화면에서 직접 묻는 자리의 상한 {name, usd, runs, calls}. 없으면 유료-2 전체의 상한만 본다
 * @param key  업체에 보낼 키. 없으면 받은 머리글을 그대로 넘긴다(가짜 업체)
 */
export function door(mode, upstream, file, kind, seat = null, key = null, begin = mode !== "real") {
  const at = () => typeof file === "function" ? file() : file, open = () => { const book = ledger(at(), mode, begin); return Object.assign(load(book.text), { book }); }; let t = open();
  const LOST = "셈을 확인할 수 없음", log = (was, x) => { try { was.book.add(x); } catch (e) { was.closed = LOST; throw e; } }, mine = (c) => c.seat === seat?.name;
  const srv = http.createServer(async (q, s) => {
    const json = (c, b) => { s.writeHead(c, { "content-type": "application/json" }); s.end(typeof b === "string" ? b : JSON.stringify(b)); }, no = (c, why) => json(c, { type: "error", error: { type: c === 402 ? "billing_error" : c === 400 ? "invalid_request_error" : "api_error", message: "gate: " + why } });
    try {
      if (q.method === "GET" && q.url === "/health") { const all = sum(t); return json(200, { mode, runs: all.runs, calls: all.calls, usd: all.usd, held: sum(t, (c) => c.usd === null).usd, closed: t.closed, seat: seat ? { ...seat, used: { ...sum(t, mine), closed: t.seats[seat.name] ?? null } } : null, screen: sum(t, (c) => c.seat !== null), batch: "유료2", kind: typeof kind === "function" ? kind() : kind }); }
      if (q.method !== "POST" || q.url !== "/v1/messages") return no(404, "문은 /v1/messages만 넘긴다");
      const c = []; let size = 0; for await (const x of q) { size += x.length; if (size > 4e6) return no(400, "글이 너무 큼"); c.push(x); }
      const raw = Buffer.concat(c).toString("utf8"); let body; try { body = JSON.parse(raw); } catch { return no(400, "읽을 수 없는 글"); }
      // 여기부터 보내기 전의 기록까지는 기다림이 없다: 함께 온 호출들이 서로의 최대를 본다
      const was = t, stop = (why, code) => { t.closed = why; log(was, { refused: why }); return no(code, why); };
      if (!t.closed && !t.book.same()) t.closed = LOST;   // 도는 도중 없어지거나 줄거나 바뀜. 파일에 적지 않는다: 켤 때 다시 막힌다
      if (t.closed) return no(402, t.closed);
      // 보내기 전에 거절한 것은 돈도 글도 나가지 않았으므로 그 호출만 거절하고 문은 닫지 않는다: 한 번 잘못 읽어 자리가 끝나지 않게 (13번이 찾음). 까닭만 적고 글은 적지 않는다
      const skip = (why) => { log(was, { skipped: why }); return no(400, why); };
      const odd = q.headers["anthropic-beta"] ? "anthropic-beta" : strange(body, raw); if (odd) return skip("금액을 셀 수 없는 글: " + odd); if (body.model !== MODEL) return skip("모델이 다름 " + String(body.model).slice(0, 60));
      const p = personal(body); if (p.length) return skip("개인정보 모양: " + p.join(", "));
      const max = most(body), stage = stageOf(body), run = begins(body, t.calls), all = sum(t), over = (used, cap) => used + max > cap + 1e-9 ? `다음 호출의 최대 $${max.toFixed(4)}까지 더하면 $${cap}를 넘을 수 있음 (쓴 것과 기다리는 것의 최대 $${used.toFixed(4)})` : null;
      // 402는 업체의 지출 한도와 같은 답이라, 서버가 "요금 없음"으로 적고 새 질문을 받지 않는다. 화면의 말은 서버의 limit-notice다
      const whole = all.calls >= LIMIT.calls ? `호출 ${LIMIT.calls}번에 닿음` : over(all.usd, LIMIT.usd); if (whole) return stop(whole, 402);
      if (run && all.runs >= LIMIT.runs) return no(402, `실행 ${LIMIT.runs}번에 닿음`);   // 도는 것은 끝까지 두고 새 질문만 막는다
      if (seat) {
        const u = sum(t, mine), shut = t.seats[seat.name]; if (shut) return no(402, shut);
        if (run && u.runs >= seat.runs) return no(402, `이 자리의 실행 ${seat.runs}번에 닿음`);   // 도는 회의는 끝까지 두고 새 질문만 막는다
        const why = u.calls >= seat.calls ? `이 자리의 호출 ${seat.calls}번에 닿음` : over(u.usd, seat.usd); if (why) { t.seats[seat.name] = "이 자리: " + why; log(was, { seatClosed: "이 자리: " + why, seat: seat.name }); return no(402, "이 자리: " + why); }
      }
      const n = Math.max(0, ...t.calls.keys()) + 1, call = { max, usd: null, seat: seat?.name ?? null, run, stage, at: Date.now() }; log(was, { n, sent: true, max, seat: call.seat, ...(run ? { run: true } : {}), ...(stage ? { stage } : {}), body }); was.calls.set(n, call);
      const h = {}; for (const k of HEADERS) if (q.headers[k]) h[k] = q.headers[k]; if (key) h["x-api-key"] = key;
      let r, text; try { r = await fetch(upstream + "/v1/messages", { method: "POST", headers: h, body: JSON.stringify(body), redirect: "error" }); text = await r.text(); }
      catch (e) { call.usd = max; log(was, { n, failed: e.name, usd: max }); return no(502, "업체의 답을 받지 못함"); }   // 돈이 나갔을 수 있다
      let j = null; try { j = JSON.parse(text); } catch { /* JSON이 아님 */ }
      const real = paid(r.status, j), unread = real === null; call.usd = unread ? max : real; log(was, { n, status: r.status, model: j?.model, stop: j?.stop_reason, usage: j?.usage, usd: call.usd, ...(unread ? { unread: "셈을 읽지 못해 최대로" } : {}), error: r.ok ? undefined : j?.error?.type });
      json(r.status, text);
    } catch (e) { if (!s.headersSent) no(500, e.name); else s.end(); }
  });
  srv.keepAliveTimeout = 30 * 60 * 1000;   // 사람이 확인하는 몇 분 사이에 문이 먼저 끊지 않게 (4번이 연습에서 찾음)
  srv.swap = () => { t = open(); }; srv.begin = () => log(t, { begin: true }); return srv;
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
// 셈은 포트를 잡은 뒤에 다시 읽는다: 포트가 자물쇠라 문은 하나만 돌고, 앞의 문이 닫히기 직전에 적은 것까지 본다
const listen = (s, p) => new Promise((ok, no) => s.once("error", no).listen(p, "127.0.0.1", () => { s.swap?.(); ok(s); }));
if (process.argv[1] === import.meta.filename) {
  const argv = process.argv.slice(2), first = argv.includes("--first"), at = argv.indexOf("--seat"), seatName = at < 0 ? null : argv.splice(at, 2)[1], [mode, kind = "ok"] = argv.filter((x) => x !== "--first"), OK = () => fs.readFileSync(path.join(D, "PAID_OK"), "utf8"), seat = at < 0 ? null : seatOf(OK(), seatName), told = seat ? ` 자리 ${seat.name}: $${seat.usd}, 실행 ${seat.runs}, 호출 ${seat.calls}` : "";
  if (mode === "real") {
    const f = path.join(D, "out/paid2_sent_real.jsonl");
    if (!fs.existsSync(path.join(D, "PAID_OK")) || !OK().split("\n").some((l) => l.trim() === `유료2 ${MODEL} 0.40`)) throw new Error("유료2의 허가 기록이 없음");
    if (first && places(f, "real").some((x) => fs.existsSync(x))) throw new Error("처음이 아님: 앞서 쓴 기록이나 표시가 있음. --first 없이 켤 것");
    if (!first) door("real", "", f, "real", seat);   // 셈을 먼저 본다. 열쇠고리는 그 뒤에
    let key; try { key = execFileSync("security", ["find-generic-password", "-s", "monowave-paid-test", "-w"], { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }).trim(); } catch { throw new Error("열쇠고리 monowave-paid-test에서 키를 읽지 못함"); }
    if (!key) throw new Error("열쇠고리의 키가 비었음");
    const g = door("real", "https://api.anthropic.com", f, "real", seat, key, first); await listen(g, 8398); if (first) g.begin(); console.log("문 열림 8398 → api.anthropic.com (유료2)" + told);
  } else if (mode === "stub") {
    // 종류는 켠 채로 바꾼다(POST 8397/kind/<종류-번호>, 번호마다 새 기록 파일). 문을 껐다 켜면 백엔드가 쥔 연결이 끊겨 첫 요청이 닿지 못한다 (4번이 연습에서 찾음)
    let now = kind; const g = door("stub", "http://127.0.0.1:8397", () => path.join(D, `out/paid2_sent_stub_${now}.jsonl`), () => `stub_${now}`, seat), up = stub(() => now, Number(process.env.STUB_SLOW_MS ?? 0)), [answer] = up.listeners("request");
    up.removeAllListeners("request"); up.on("request", (q, s) => { const m = /^\/kind\/((ok|cut|dear|model|max)-\d+)$/.exec(q.url); if (!m) return answer(q, s); now = m[1]; g.swap(); s.end(now); }); await listen(up, 8397); await listen(g, 8398); console.log(`연습용 문 8398 → 가짜 업체 8397 (유료2, ${kind})${told}`);
  } else throw new Error("stub, real");
}
