// 두 앱이 함께 쓰는 파일을 복사한다. 각 앱의 predev·prebuild가 부른다.
// frontend/tokens.css → src/styles/tokens.css (구현 IM-341 A), frontend/shared/의 aiRun.ts, aiExtras.ts → src/lib/ (AI 실행과 새 답 칸)
import { copyFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
for (const app of ['customer', 'admin']) {
  copyFileSync(join(root, 'tokens.css'), join(root, app, 'src', 'styles', 'tokens.css'));
  for (const f of ['aiRun.ts', 'aiExtras.ts']) copyFileSync(join(root, 'shared', f), join(root, app, 'src', 'lib', f));
}
