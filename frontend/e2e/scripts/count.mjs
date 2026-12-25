// 나눠 돈 화면 시험이 전체 목록과 같은지 견준다 (.github/workflows/e2e.yml의 count). 사용: node scripts/count.mjs <결과 폴더>
import { execFileSync } from "node:child_process";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

const key = (project, file, line, title) => [project, file, line, title].join(" | ");
function tests(report) {
  const out = [];
  const walk = (s) => {
    for (const c of s.suites ?? []) walk(c);
    for (const sp of s.specs ?? []) for (const t of sp.tests) out.push({ id: key(t.projectName, sp.file, sp.line, sp.title), status: t.status, ran: t.results.length > 0 });
  };
  report.suites.forEach(walk);
  return out;
}

// CI 변수를 비워 목록을 만들 때 결과 파일을 새로 쓰지 않게 한다
const all = tests(JSON.parse(execFileSync("npx", ["playwright", "test", "--list", "--reporter=json"], { env: { ...process.env, CI: "" }, maxBuffer: 1 << 28 }))).map((t) => t.id);
const files = readdirSync(process.argv[2], { recursive: true }).filter((f) => String(f).endsWith("e2e-result.json"));
const done = files.flatMap((f) => tests(JSON.parse(readFileSync(join(process.argv[2], String(f)), "utf8"))));
const seen = new Map();
for (const t of done) if (t.ran) seen.set(t.id, (seen.get(t.id) ?? 0) + 1);
const missing = all.filter((id) => !seen.has(id));
const twice = [...seen].filter(([, n]) => n > 1).map(([id]) => id);
const by = (s) => done.filter((t) => t.status === s).length;
console.log(`목록 ${all.length}개, 돈 것 ${seen.size}개 (결과 파일 ${files.length}개): 통과 ${by("expected")}, 다시 해서 통과 ${by("flaky")}, 건너뜀 ${by("skipped")}, 실패 ${by("unexpected")}`);
if (missing.length) console.error(`돌지 않은 시험 ${missing.length}개:\n` + missing.slice(0, 30).join("\n"));
if (twice.length) console.error(`두 번 돈 시험 ${twice.length}개:\n` + twice.slice(0, 30).join("\n"));
process.exit(all.length === 0 || missing.length || twice.length ? 1 : 0);
