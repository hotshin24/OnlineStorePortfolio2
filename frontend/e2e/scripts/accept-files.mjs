// workflow 입력은 셸이나 정규식으로 해석하지 않고 실제 파일과 정확히 대조한다.
import { existsSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const group = process.env.ACCEPT_GROUP;
const selected = process.env.ACCEPT_EVENT === 'workflow_dispatch' || process.argv.includes('--check');
const files = (process.env.ACCEPT_FILES ?? '').trim().split(/\s+/).filter(Boolean);
if (selected && (!['admin', 'customer'].includes(group) || !files.length || files.some(file =>
  !new RegExp(`^${group}/[a-zA-Z0-9_-]+\\.spec\\.ts$`).test(file) || !existsSync(resolve(root, 'tests', file))))) {
  console.error('선택 파일 오류: 묶음 안의 실제 admin/이름.spec.ts 또는 customer/이름.spec.ts 파일을 지정하세요');
  process.exit(1);
}
if (process.argv.includes('--check')) {
  console.log(`선택 파일 확인: ${group} ${files.join(' ')}`);
  process.exit(0);
}
// Playwright의 위치 인자는 정규식이므로 점을 이스케이프하고 끝을 고정한다.
const filters = selected ? files.map(file => `${file.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`) : [];
const result = spawnSync('bash', [resolve(root, 'scripts/run.sh'),
  `--project=${process.env.ACCEPT_PROJECT}`, `--shard=${process.env.ACCEPT_SHARD}`, '--retries=1', ...filters],
  { cwd: root, stdio: 'inherit' });
if (result.error) console.error(result.error.message);
process.exit(result.status ?? 1);
