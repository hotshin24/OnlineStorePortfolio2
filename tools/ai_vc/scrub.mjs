// 기록에 남기기 전에 가리는 규칙과, 남은 것이 없는지 다시 보는 검사. 모든 기록 파일은 이 함수를 거친다
import fs from "node:fs"; import path from "node:path";
export const RULES = [
  ["API 키", /\bsk-[A-Za-z0-9_-]{16,}/g], ["토큰", /\beyJ[\w-]{8,}(?:\.[\w-]+){0,2}/g], ["토큰", /\bBearer\s+[\w.~+/=-]{8,}/gi], ["세션", /\b(?:SHOP_(?:RT|JOIN|IDV|SOCIAL\w*|REAUTH|ADMIN_\w+)|JSESSIONID)=[^\s;"',]+/g],
  ["토큰", /([?&#](?:token|code|state|key|session)=)[^&\s"']+/gi], ["이메일", /[\w.+-]+@[\w-]+(?:\.[\w-]+)+/g], ["전화번호", /(?<!\d)(?:\+?82[- ]?|0)1\d[- ]?\d{3,4}[- ]?\d{4}(?!\d)/g],
  ["카드번호", /(?<!\d)(?:\d{4}[- ]?){3}\d{1,4}(?!\d)/g], ["거래 번호", /\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi], ["인증번호", /(?<![\d,.₩#a-f-])\d{6}(?![\d,-])/gi], ["비밀번호", /("?password"?\s*[:=]\s*"?)(?!\{\{|\(가림)[^\s",}]{4,}/gi],
];
/** secrets: 이름 → 원문. 규칙에 안 걸리는 값(비밀번호, 받는 사람 이름, 상세 주소)도 원문 그대로 찾아 가린다 */
export function scrub(text, secrets = {}) {
  let t = String(text); for (const [k, v] of Object.entries(secrets).filter(([, v]) => v && String(v).length >= 4).sort((a, b) => String(b[1]).length - String(a[1]).length)) for (const x of new Set([String(v), JSON.stringify(String(v)).slice(1, -1), encodeURIComponent(v)])) t = t.replaceAll(x, `(${k} 가림)`);
  for (const [n, re] of RULES) t = t.replace(re, (m, g) => typeof g === "string" && m.startsWith(g) ? `${g}(${n} 가림)` : `(${n} 가림)`); return t;
}
// AI 실행 번호는 개인 자료가 아니고, 있어야 DB 행과 관리자 화면이 이 기록을 찾는다. 이 두 칸에 모양이 맞는 값만 그대로 두고, 같은 모양의 결제 거래 번호는 다른 칸이나 글 안에서 계속 가린다
const RUN_KEY = ["engineRunNo", "runNo"], RUN_NO = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/, KEPT = /"(?:engineRunNo|runNo)":\s*"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"/g;
/** 객체 안의 글자 값만 가린 JSON (숫자를 건드려 JSON이 깨지지 않게) */
export const scrubJson = (o, secrets) => JSON.stringify(o, (k, v) => typeof v !== "string" || (RUN_KEY.includes(k) && RUN_NO.test(v)) ? v : scrub(v, secrets));
/** 화면 주소: 경로와 목록 조건만. 나머지 조건과 # 뒤는 버린다 */
export function safeUrl(u, origin) { try { const x = new URL(u, origin), q = [...x.searchParams].filter(([k]) => ["category", "gender", "sort", "color", "months"].includes(k)); return x.pathname + (q.length ? "?" + new URLSearchParams(q) : ""); } catch { return "(주소 아님)"; } }
/** 폴더 안 모든 기록을 다시 읽어 남은 것을 찾는다 → [{file, kind}] (값은 돌려주지 않는다) */
export function scan(dir, secrets = {}) {
  const out = []; for (const f of fs.readdirSync(dir, { recursive: true })) { const p = path.join(dir, String(f)); if (!fs.statSync(p).isFile()) continue; if (/\.(png|jpe?g|webm|zip)$/i.test(p)) { out.push({ file: String(f), kind: "화면 그림(글자를 가릴 수 없음)" }); continue; }
    const t = fs.readFileSync(p, "utf8").replace(KEPT, ""); for (const [k, v] of Object.entries(secrets)) if (v && String(v).length >= 4 && t.includes(String(v))) out.push({ file: String(f), kind: k }); for (const [n, re] of RULES) if ([...t.matchAll(re)].some((m) => !m[0].includes("가림"))) out.push({ file: String(f), kind: n }); } return out;
}
if (process.argv[1] === import.meta.filename) { const r = scan(process.argv[2]); console.log(r.length ? r : "남은 것 없음"); process.exit(r.length ? 1 : 0); }
