// DB·서버·브라우저를 띄우지 않고 전체 수집 및 공통 준비를 검사한다.
import { spawnSync } from 'node:child_process';
import { readdirSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const require = createRequire(import.meta.url);
const clean = value => String(value).replace(/\x1b\[[0-9;]*m/g, '').replace(/\s+/g, ' ').trim();
function fail(file, message) {
  console.error(`전체 읽기 실패: ${file}: ${clean(message)}`);
  process.exit(1);
}
function run(args) {
  const r = spawnSync(process.execPath, args, { cwd: root, encoding: 'utf8', maxBuffer: 32 * 1024 * 1024 });
  if (r.error) fail(args[0], r.error.message);
  return r;
}
// --list는 전역 준비를 실행하지 않으므로 타입 검사로 그 의존성도 확인한다.
const types = run([join(root, 'node_modules/typescript/bin/tsc'), '-p', '.', '--pretty', 'false']);
if (types.status !== 0) fail('타입 검사', types.stdout || types.stderr);
let modules = 0;
function checkModules(dir) {
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (['node_modules', '.auth', 'test-results', 'playwright-report', '.logs', '.media'].includes(entry.name)) continue;
    const path = join(dir, entry.name);
    if (entry.isDirectory()) checkModules(path);
    else if (entry.name.endsWith('.mjs')) {
      const result = run(['--check', path]);
      if (result.status !== 0) fail(relative(root, path), result.stderr);
      modules++;
    }
  }
}
checkModules(root);
// 인자를 넘기지 않아 파일·프로젝트·shard 선택과 무관하게 전체를 읽는다.
const result = run([require.resolve('@playwright/test/cli'), 'test', '--list', '--reporter=json']);
let report;
try { report = JSON.parse(result.stdout); }
catch { fail('playwright.config.ts', result.stderr || result.stdout || `종료 ${result.status}`); }
if (result.status !== 0 || report.errors?.length) {
  for (const error of report.errors ?? []) {
    const file = error.location?.file ?? error.stack?.match(/(?:tests|lib)\/[^\s:]+\.[cm]?ts/)?.[0] ?? 'playwright.config.ts';
    console.error(`전체 읽기 실패: ${file}: ${clean(error.message ?? error.stack)}`);
  }
  if (!report.errors?.length) console.error(`전체 읽기 실패: playwright.config.ts: ${clean(result.stderr) || result.status}`);
  process.exit(1);
}
let count = 0;
const files = new Set();
function visit(suite) {
  for (const spec of suite.specs ?? []) { files.add(spec.file); count += spec.tests.length; }
  for (const child of suite.suites ?? []) visit(child);
}
for (const suite of report.suites) visit(suite);
if (!count) fail('tests', '수집된 시험이 없습니다');
console.log(`전체 읽기 통과: ${files.size}파일 ${count}개, 타입 검사, mjs ${modules}파일 (실행 통과 수 아님)`);
