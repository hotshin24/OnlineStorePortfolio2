// 두 앱이 함께 쓰는 파일을 복사한다. 각 앱의 predev·prebuild가 부른다.
// frontend/tokens.css → src/styles/tokens.css (구현 IM-341 A), frontend/shared/aiRun.ts → src/lib/aiRun.ts (AI 실행 공용 로직)
import { copyFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
for (const app of ['customer', 'admin']) {
  copyFileSync(join(root, 'tokens.css'), join(root, app, 'src', 'styles', 'tokens.css'));
  copyFileSync(join(root, 'shared', 'aiRun.ts'), join(root, app, 'src', 'lib', 'aiRun.ts'));
}
