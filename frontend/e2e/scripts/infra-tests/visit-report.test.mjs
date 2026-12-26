import test from 'node:test';
import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { mkdtemp, readFile, unlink } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createVisitReport } from '../visit-report.mjs';

class Page extends EventEmitter {
  url() { return 'http://shop.localhost:3401/login'; }
  async goto() {
    this.emit('console', { type: () => 'error', text: () => 'bad\tconsole\nline' });
    this.emit('response', { url: () => 'http://shop.localhost:3401/api/orders', status: () => 403 });
    return { status: () => 200 };
  }
}

test('both sources share full URLs, HTTP, console, API and failure rows', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'c36-visit-'));
  try {
    const report = createVisitReport('fixture-run', 'fixture-commit');
    const page = new Page();
    await report.visit(page, 'http://shop.localhost:3401/account', 'shopwalk');
    assert.equal(page.listenerCount('console'), 0);
    page.goto = async () => { throw new Error('navigation failed'); };
    await report.visit(page, 'http://admin.localhost:5401/orders', 'menus');
    const path = join(directory, 'report.tsv');
    await report.write(path);
    const rows = (await readFile(path, 'utf8')).trimEnd().split('\n').map(row => row.split('\t'));
    assert.equal(rows.length, 3);
    assert.equal(rows[1][2], 'menus');
    assert.match(rows[1][9], /navigation failed/);
    assert.equal(rows[2][3], 'http://shop.localhost:3401/account');
    assert.equal(rows[2][4], 'http://shop.localhost:3401/login');
    assert.equal(rows[2][5], '200');
    assert.equal(rows[2][6], '실패');
    assert.equal(rows[2][7], 'bad console line');
    assert.equal(rows[2][8], '403 /api/orders');
  } finally { await unlink(join(directory, 'report.tsv')).catch(() => {}); }
});

test('successful visits stay successful and silent login redirects fail', async () => {
  const report = createVisitReport('fixture', 'commit');
  const page = new Page();
  page.goto = async () => ({ status: () => 200 });
  page.url = () => 'http://shop.localhost:3401/account';
  assert.equal((await report.visit(page, page.url(), 'shopwalk')).result, '성공');
  page.url = () => 'http://shop.localhost:3401/login';
  const redirect = await report.visit(page, 'http://shop.localhost:3401/account', 'menus');
  assert.equal(redirect.result, '실패');
  assert.equal(redirect.error, '로그인 화면으로 이동함');
  page.goto = async () => ({ status: () => 503 });
  assert.equal((await report.visit(page, page.url(), 'menus')).result, '실패');
});
