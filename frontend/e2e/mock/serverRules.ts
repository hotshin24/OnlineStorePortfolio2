import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import type { Request } from "@playwright/test";

// 가짜 응답이 실제 서버보다 너그러우면 화면의 실수가 가려진다 (2026-12-25, 상품평 화면이 열람 사유를 빠뜨렸는데 시험이 통과했음, 22번).
// 그래서 백엔드 컨트롤러를 읽어, 서버가 꼭 요구하는 것이 빠진 관리자 요청을 거절한다.
//  - 쓰기의 X-CSRF-Token (IM-123 A)   - 개인정보 조회의 X-Access-Reason (@PiiQuery, IM-315 A)
//  - 필수 머리글 Idempotency-Key       - 본문 레코드의 @NotNull·@NotBlank 칸 (행 버전 등)
// 이 작업 트리에 아직 합치지 않은 서버의 API는 알 수 없다. 그런 화면의 시험은 필요한 것을 스스로 확인해야 한다.
const ROOT = join(__dirname, "../../../backend/src/main/java");
type Rule = { method: string; path: RegExp; reason: boolean; key: boolean; fields: string[] };

/** open(여는 괄호) 자리부터 짝이 맞는 닫는 괄호까지의 안쪽 */
function inside(s: string, open: number): string {
  let d = 0;
  for (let i = open; i < s.length; i++) {
    if (s[i] === "(") d++;
    if (s[i] === ")" && --d === 0) return s.slice(open + 1, i);
  }
  return "";
}
function requiredFields(src: string, record: string): string[] {
  const at = src.search(new RegExp(`record\\s+${record}\\s*\\(`));
  if (at < 0) return [];
  const flat = inside(src, src.indexOf("(", at)).replace(/\([^()]*(\([^()]*\)[^()]*)*\)/g, "");   // 주석의 괄호 안 쉼표를 없앰
  return flat.split(",").filter((x) => /@NotNull|@NotBlank/.test(x)).map((x) => x.trim().split(/\s+/).at(-1)!);
}
function read(): Rule[] {
  const rules: Rule[] = [];
  for (const f of readdirSync(ROOT, { recursive: true, encoding: "utf8" })) {
    if (!f.endsWith("Controller.java")) continue;
    const src = readFileSync(join(ROOT, f), "utf8");
    if (!src.includes('"/api/admin')) continue;
    const base = src.match(/@RequestMapping\("([^"]*)"\)/)?.[1] ?? "";
    for (const chunk of src.split(/\n {4}\}\n/)) {
      const m = chunk.match(/@(Get|Post|Put|Delete|Patch)Mapping(?:\((?:value\s*=\s*)?"([^"]*)"|\b)/);
      if (!m) continue;
      const pub = chunk.indexOf("public ", m.index), sig = pub < 0 ? "" : inside(chunk, chunk.indexOf("(", pub));
      const pii = chunk.slice(0, pub).match(/@PiiQuery\([^)]*\)/)?.[0];
      const body = sig.match(/@RequestBody\s+(?:@Valid\s+)?(\w+)\s+\w+/)?.[1];
      rules.push({
        method: m[1].toUpperCase(), path: new RegExp(`^${(base + (m[2] ?? "")).replace(/\{[^}]+\}/g, "[^/]+")}$`), reason: !!pii && !pii.includes("fixedReason"),
        key: /@RequestHeader\((?![^)]*required = false)[^)]*"Idempotency-Key"/.test(sig), fields: body ? requiredFields(src, body) : [],
      });
    }
  }
  // 글자 그대로인 경로가 {…}보다 먼저 (/counts가 /{id}에 걸리지 않게)
  return rules.sort((a, b) => a.path.source.split("[^/]+").length - b.path.source.split("[^/]+").length);
}
let rules: Rule[] | undefined;

export function refuse(q: Request): { status: number; code: string; detail: string } | null {
  const path = new URL(q.url()).pathname, method = q.method(), h = q.headers();
  if (!path.startsWith("/api/admin/")) return null;
  const no = (status: number, code: string, detail: string) => ({ status, code, detail: `[가짜 서버] ${detail} (${method} ${path})` });
  if (method !== "GET" && path !== "/api/admin/auth/login" && !h["x-csrf-token"]) return no(403, "CSRF_INVALID", "X-CSRF-Token이 없음");
  const r = (rules ??= read()).find((x) => x.method === method && x.path.test(path));
  if (!r) return null;
  if (r.reason && !h["x-access-reason"]) return no(400, "ACCESS_REASON_REQUIRED", "열람 사유가 없음");
  if (r.key && !h["idempotency-key"]) return no(400, "INVALID_REQUEST", "Idempotency-Key가 없음");
  const type = h["content-type"] ?? "";
  if (r.fields.length > 0 && type.includes("json")) {
    const b = (q.postDataJSON() ?? {}) as Record<string, unknown>;
    const miss = r.fields.filter((f) => b[f] === undefined || b[f] === null || b[f] === "");
    if (miss.length > 0) return no(400, "INVALID_REQUEST", `필수 칸이 없음: ${miss.join(", ")}`);
  }
  return null;
}
