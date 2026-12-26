import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, readFileSync, copyFileSync, unlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';

function run(options = {}) {
  const dir = mkdtempSync(join(tmpdir(), 's36-run-lifecycle-'));
  copyFileSync(new URL('../run.sh', import.meta.url), join(dir, 'run.sh'));
  writeFileSync(join(dir, 'preflight.mjs'), 'process.exit(Number(process.env.PREFLIGHT_EXIT ?? 0));');
  writeFileSync(join(dir, 'db.sh'), '#!/bin/bash\nprintf "%s\\n" "$1" >> "$CALLS"\nif [ "$1" = up ]; then exit "${UP_EXIT:-0}"; else exit "${DOWN_EXIT:-0}"; fi\n');
  writeFileSync(join(dir, 'env.sh'), 'export E2E_DIR="$FIXTURE_DIR"\n');
  writeFileSync(join(dir, 'npx'), '#!/bin/bash\necho test >> "$CALLS"\nif [ "${SEND_TERM:-0}" = 1 ]; then kill -TERM "$PPID"; fi\nexit "${TEST_EXIT:-0}"\n', { mode: 0o755 });
  const result = spawnSync('bash', [join(dir, 'run.sh'), '--project=admin-chromium'], {
    env: { ...process.env, PATH: `${dir}:${process.env.PATH}`, FIXTURE_DIR: dir, CALLS: join(dir, 'calls'), ...options },
    encoding: 'utf8', timeout: 5000,
  });
  assert.equal(result.error, undefined);
  let calls = [];
  try { calls = readFileSync(join(dir, 'calls'), 'utf8').trim().split('\n'); } catch (e) { if (e.code !== 'ENOENT') throw e; }
  for (const file of ['run.sh', 'preflight.mjs', 'db.sh', 'env.sh', 'npx', 'calls']) {
    try { unlinkSync(join(dir, file)); } catch (e) { if (e.code !== 'ENOENT') throw e; }
  }
  return { status: result.status, calls };
}
for (const [name, env, status, calls] of [
  ['성공하면 한 번 정리', {}, 0, ['up', 'test', 'down']],
  ['시험 실패 상태 보존', { TEST_EXIT: '7' }, 7, ['up', 'test', 'down']],
  ['서버 준비 실패 상태 보존 및 정리', { UP_EXIT: '9' }, 9, ['up', 'down']],
  ['정리 실패도 실패로 보고', { DOWN_EXIT: '8' }, 8, ['up', 'test', 'down']],
  ['원래 시험 실패가 정리 실패보다 우선', { TEST_EXIT: '7', DOWN_EXIT: '8' }, 7, ['up', 'test', 'down']],
  ['전체 읽기 실패 시 DB를 건드리지 않음', { PREFLIGHT_EXIT: '3' }, 3, []],
  ['종료 신호에도 정리', { SEND_TERM: '1' }, 143, ['up', 'test', 'down']],
]) test(name, () => assert.deepEqual(run(env), { status, calls }));
