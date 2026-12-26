import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, readFileSync, unlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
function probe(sequence) {
  const dir = mkdtempSync(join(tmpdir(), 's36-readiness-'));
  writeFileSync(join(dir, 'curl'), `#!/bin/bash
[[ "$*" == *"X-Sales-Channel: PC"* ]] || exit 64
[[ "$*" == *"--max-time 2"* ]] || exit 64
[[ "$*" == *"http://127.0.0.1:8189/api/categories"* ]] || exit 64
n=0
if [ -f "$COUNTER" ]; then n=$(cat "$COUNTER"); fi
n=$((n+1)); echo "$n" > "$COUNTER"
read -r -a codes <<< "$RESPONSES"
last=$((${'${#codes[@]}'}-1))
index=$((n-1)); if [ "$index" -gt "$last" ]; then index=$last; fi
code=${'${codes[$index]}'}
if [ "$code" = network ]; then exit 7; fi
printf '%s' "$code"
`, { mode: 0o755 });
  writeFileSync(join(dir, 'sleep'), '#!/bin/bash\nexit 0\n', { mode: 0o755 });
  const result = spawnSync('bash', ['-c', '. "$1"; wait_backend http://127.0.0.1:8189/api/categories backend.log', 'readiness-test', fileURLToPath(new URL('../readiness.sh', import.meta.url))], {
    env: { ...process.env, PATH: `${dir}:${process.env.PATH}`, RESPONSES: sequence, COUNTER: join(dir, 'count') }, encoding: 'utf8', timeout: 10000,
  });
  assert.equal(result.error, undefined);
  const count = Number(readFileSync(join(dir, 'count'), 'utf8'));
  for (const file of ['curl', 'sleep', 'count']) unlinkSync(join(dir, file));
  return { ...result, count };
}
for (const [sequence, count] of [['200', 1], ['503 200', 2], ['network 200', 2]]) test(`API 준비 확인: ${sequence}`, () => {
  const result = probe(sequence);
  assert.equal(result.status, 0);
  assert.equal(result.count, count);
});
for (const status of ['404', '500']) test(`HTTP ${status}은 포트가 열려도 준비 성공으로 보지 않음`, () => {
  const result = probe(status);
  assert.equal(result.status, 1);
  assert.equal(result.count, 180);
  assert.match(result.stderr, new RegExp(`HTTP ${status}`));
});
