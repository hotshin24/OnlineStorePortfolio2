// 고객의 서버/브라우저 기능 스위치가 서로 다른 첫 화면을 만들지 않는지 확인한다.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '../customer');
const ts = require(path.join(root, 'node_modules/typescript'));
const js = ts.transpileModule(fs.readFileSync(path.join(root, 'next.config.ts'), 'utf8'), {
  compilerOptions: { module: ts.ModuleKind.CommonJS },
}).outputText;
const names = new Set();
function walk(dir) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const file = path.join(dir, entry.name);
    if (entry.isDirectory()) walk(file);
    else if (/\.tsx?$/.test(file)) {
      for (const match of fs.readFileSync(file, 'utf8').matchAll(/process\.env\.(NEXT_PUBLIC_\w+)/g)) names.add(match[1]);
    }
  }
}
walk(path.join(root, 'src'));
function config(env) {
  const exports = {};
  new Function('require', 'exports', 'process', js)((id) => {
    if (id === 'node:child_process') return { execFileSync: () => 'test-commit\n' };
    if (id === 'next/constants') return { PHASE_PRODUCTION_BUILD: 'phase-production-build' };
    if (id === './src/config/crawl') return { PRIVATE_PATHS: [] };
    if (id === './src/config/siteUrl') return { resolveSiteUrl: () => 'https://example.test' };
    throw new Error(`Unexpected import: ${id}`);
  }, exports, { env });
  return exports.default;
}
// 미설정일 때도 값을 고정해야 실행 시점의 환경이 첫 화면을 바꾸지 않는다.
const off = config({})('phase-production-build').env;
for (const name of names) {
  assert.ok(Object.hasOwn(off, name), `${name}: 빌드 고정 누락`);
  assert.equal(typeof off[name], 'string', name);
}
const configured = Object.fromEntries([...names].map((name) => [name, 'on']));
const on = config(configured)('phase-production-build').env;
for (const name of names) assert.equal(on[name], name === 'NEXT_PUBLIC_BUILD_COMMIT' ? 'test-commit' : 'on', name);
// next start에서는 빌드된 설정을 실행 환경으로 덮어쓰지 않는다.
assert.equal(config(configured)('phase-production-server').env, undefined);
console.log(`C32-050 통과: 공개 환경 변수 ${names.size}개 빌드 고정·미설정 기본값·실행 시 덮어쓰기 방지`);
