// 실제 모델 자리의 곁다리 (13번). 이 맥북 안에서만(127.0.0.1:5197), 화면은 5199에서 온 것만 받는다.
//   GET /left   7번의 문(8398)이 센 남은 횟수와 금액. 화면 맨 위의 띠가 읽는다
//   POST /t     때의 이름과 시각만 적는다. 말한 글, 고친 글, 답은 받지도 적지도 않는다
// 쓰는 법: node seat-side.mjs <때를 적을 파일>
import http from "node:http"; import fs from "node:fs";
const FROM = "http://127.0.0.1:5199", FILE = process.argv[2];
export const NAMES = ["말하기 누름", "말한 끝", "글이 됨", "보냄", "되물음", "답 도착", "소리 시작", "소리 끝", "글로 고침", "실패"];
/** 문의 /health에서 화면에 보일 것만. 자리가 없으면 null */
export const leftOf = (h) => !h?.seat ? null : { left: Math.max(0, h.seat.runs - h.seat.used.runs), runs: h.seat.runs, usd: Math.round(h.seat.used.usd * 1e4) / 1e4, max: h.seat.usd, closed: !!(h.closed || h.seat.used.closed), real: h.kind === "real" };
export const server = (gate = "http://127.0.0.1:8398", put = (l) => fs.appendFileSync(FILE, l, { mode: 0o600 })) => http.createServer(async (q, s) => {
  const out = (c, b = null) => { s.writeHead(c, { "access-control-allow-origin": FROM, "access-control-allow-headers": "content-type", "content-type": "application/json", "cache-control": "no-store" }); s.end(b === null ? "" : JSON.stringify(b)); };
  if (q.method === "OPTIONS") return out(204);
  if (q.headers.origin !== FROM) return out(403);
  if (q.method === "GET" && q.url === "/left") return fetch(gate + "/health", { signal: AbortSignal.timeout(2000) }).then((r) => r.json()).then((h) => out(200, leftOf(h))).catch(() => out(503));
  if (q.method === "POST" && q.url === "/t") { let t = ""; for await (const c of q) { t += c; if (t.length > 200) return out(413); } try { const x = JSON.parse(t); if (!NAMES.includes(x.name) || !Number.isFinite(x.at)) return out(400); put(JSON.stringify({ name: x.name, at: Math.round(x.at) }) + "\n"); return out(204); } catch { return out(400); } }
  out(404);
});
if (process.argv[1] === import.meta.filename) server().listen(5197, "127.0.0.1", () => console.log("곁다리 준비됨"));
