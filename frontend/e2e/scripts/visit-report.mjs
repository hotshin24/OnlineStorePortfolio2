// Shared by shopwalk/menus. Attach BEFORE goto; close one report after both finish.
import { writeFile } from 'node:fs/promises';
const clean = value => String(value ?? '').replace(/[\t\r\n]+/g, ' ');
export function createVisitReport(run, revision) {
  const rows = [];
  return {
    async visit(page, url, source, inspect = async () => {}) {
      const errors = [], api = [];
      const consoleError = msg => { if (msg.type() === 'error') errors.push(msg.text()); };
      const pageError = error => errors.push(error.message);
      const responseError = response => {
        if (new URL(response.url()).pathname.startsWith('/api/') && response.status() >= 400)
          api.push(`${response.status()} ${new URL(response.url()).pathname}`);
      };
      page.on('console', consoleError);
      page.on('pageerror', pageError);
      page.on('response', responseError);
      const row = { source, requested: url, final: '', status: '', result: '성공', error: '' };
      try {
        const response = await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 20000 });
        row.status = response?.status() ?? '응답 없음';
        if (!response || response.status() >= 400) row.result = '실패';
        await inspect(page); // Existing assertions/content inspection belong here.
      } catch (error) { row.result = '실패'; row.error = error.message; }
      finally {
        row.final = page.url();
        if (new URL(row.final).pathname === '/login' && new URL(url).pathname !== '/login') {
          row.result = '실패';
          row.error ||= '로그인 화면으로 이동함';
        }
        page.off('console', consoleError);
        page.off('pageerror', pageError);
        page.off('response', responseError);
        if (errors.length || api.length) row.result = '실패';
        rows.push([run, revision, source, row.requested, row.final, row.status, row.result,
          [...new Set(errors)].join(' | '), [...new Set(api)].join(' | '), row.error]);
      }
      return row;
    },
    async write(path) {
      const header = ['실행', '커밋', '도구', '요청 주소', '최종 주소', 'HTTP 상태', '판정', '콘솔·JS 오류', 'API 오류', '방문 오류'];
      const sorted = [...rows].sort((a, b) => a[2].localeCompare(b[2]) || a[3].localeCompare(b[3]));
      await writeFile(path, [header, ...sorted].map(row => row.map(clean).join('\t')).join('\n') + '\n');
    },
  };
}
