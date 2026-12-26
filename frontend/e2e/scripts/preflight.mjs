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
const specs = [];
function checkModules(dir) {
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (['node_modules', '.auth', 'test-results', 'playwright-report', '.logs', '.media'].includes(entry.name)) continue;
    const path = join(dir, entry.name);
    if (entry.isDirectory()) checkModules(path);
    else if (entry.name.endsWith('.spec.ts') && /^tests\/(admin|customer)\//.test(relative(root, path))) specs.push(relative(root, path));
    else if (entry.name.endsWith('.mjs')) {
      const result = run(['--check', path]);
      if (result.status !== 0) fail(relative(root, path), result.stderr);
      modules++;
    }
  }
}
checkModules(root);
// HTTP·DB·브라우저를 쓰지 않는 공통 도구 회귀 검사를 실제 E2E 준비 전에 실행한다.
const infra = readdirSync(join(root, 'scripts/infra-tests')).filter(file => file.endsWith('.test.mjs')).sort();
const regression = run(['--test', ...infra.map(file => join(root, 'scripts/infra-tests', file))]);
if (regression.status !== 0) fail('scripts/infra-tests', regression.stdout || regression.stderr);
// 인자를 넘기지 않아 파일·프로젝트·shard 선택과 무관하게 전체를 읽는다.
const result = run([require.resolve('@playwright/test/cli'), 'test', '--list', '--reporter=json']);
let report;
try { report = JSON.parse(result.stdout); }
catch { fail('playwright.config.ts', result.stderr || result.stdout || `종료 ${result.status}`); }
if (result.status !== 0 || report.errors?.length) {
  let located = false;
  for (const error of report.errors ?? []) {
    if (!error.location?.file) continue;
    console.error(`전체 읽기 실패: ${error.location.file}: ${clean(error.message ?? error.stack)}`);
    located = true;
  }
  // 일부 변환 오류(import.meta 등)는 Playwright가 위치를 주지 않는다.
  // 실패 때만 파일별 수집을 하여 원인 파일을 찾는다. 시험은 실행하지 않는다.
  if (!located) for (const file of specs) {
    const probe = run([require.resolve('@playwright/test/cli'), 'test', file, '--list', '--reporter=json']);
    let errors;
    try { errors = JSON.parse(probe.stdout).errors; } catch { errors = null; }
    if (errors?.length && errors.every(error => error.message?.startsWith('Error: No tests found'))) continue;
    if (probe.status !== 0 || errors?.length) {
      console.error(`전체 읽기 실패: ${file}: ${clean(errors?.[0]?.message ?? probe.stderr ?? probe.stdout)}`);
      located = true;
    }
  }
  if (!located) console.error(`전체 읽기 실패: playwright.config.ts: ${clean(report.errors?.[0]?.message ?? result.stderr) || result.status}`);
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
console.log(`전체 읽기 통과: ${files.size}파일 ${count}개, 타입 검사, mjs ${modules}파일, 공통 도구 회귀 ${infra.length}파일 (E2E 실행 통과 수 아님)`);
