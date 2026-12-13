// frontend/tokens.css → customer·admin의 src/styles/tokens.css (구현 IM-341 A). 각 앱의 predev·prebuild가 부른다.
import { copyFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
for (const app of ['customer', 'admin']) {
  copyFileSync(join(root, 'tokens.css'), join(root, app, 'src', 'styles', 'tokens.css'));
}
