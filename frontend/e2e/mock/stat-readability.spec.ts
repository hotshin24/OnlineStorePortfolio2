import { expect, test } from '@playwright/test';
import { ADMIN, adminSession, json } from './lib';

for (const [path, permission, dateKey, key, title] of [
  ['sales', 'SYS_STAT_SALES', 'salesDt', 'netSalesAmt', '일별 순매출'],
  ['members', 'SYS_STAT_MEMBER', 'statDt', 'joinCnt', '일별 가입'],
]) {
  test(`${path}: 집계 전 날짜에는 0으로 선을 잇지 않는다`, async ({ page }) => {
    await adminSession(page, [`${permission}:READ`], []);
    await page.route(`**/api/admin/stats/${path}?*`, r => json(r, {
      rows: [{ [dateKey]: '2026-12-25', [key]: 100, activeMemberCnt: 5, gradeMemberCount: { WELCOME: 5 } },
        { [dateKey]: '2026-12-26', [key]: 0, live: true, activeMemberCnt: 7, gradeMemberCount: { WELCOME: 7 } }],
      coverage: { missingDates: [], liveDate: '2026-12-26' },
    }));
    await page.goto(`${ADMIN}/stats/${path}?from=2026-12-25&to=2026-12-26`);
    const chart = page.locator('figure').filter({ hasText: title }).first();
    await expect(chart.locator('polyline')).toHaveCount(0);
    await chart.getByRole('img').focus();
    await page.keyboard.press('End');
    await expect(chart.locator('[aria-live]')).toContainText('집계 전');
    if (path === 'members') await expect(page.getByText('상태·등급 기준일: 2026-12-26 · 집계 전 원천 조회 값')).toBeVisible();
  });
}

test('상품 순금액 끝 열을 버튼과 키보드로 읽는다', async ({ page }) => {
  await adminSession(page, ['SYS_STAT_PRODUCT:READ'], []);
  await page.route('**/api/admin/stats/products?*', r => json(r, [{ keyId: 1, rank: 1, keyCd: 'LONG-CODE', keyNm: '긴 상품 이름 '.repeat(12), netAmt: 43416941500 }]));
  await page.goto(`${ADMIN}/stats/products?from=2026-12-01&to=2026-12-26`);
  const region = page.getByRole('group', { name: '상품 판매 통계 전체 열' });
  await page.getByRole('button', { name: '끝 열 보기' }).click();
  const cell = region.locator('tbody td').last();
  const box = await region.boundingBox(), end = await cell.boundingBox();
  expect(box).not.toBeNull(); expect(end).not.toBeNull();
  expect(end!.x + end!.width).toBeLessThanOrEqual(box!.x + box!.width + 1);
  await region.focus(); await page.keyboard.press('Home');
  expect(await region.evaluate(el => el.scrollLeft)).toBe(0);
  await page.keyboard.press('End');
  expect(await region.evaluate(el => el.scrollLeft)).toBeGreaterThan(0);
});

for (const [sent, failed, waiting] of [[4, 0, 3], [3, 1, 3], [0, 0, 7]]) {
  test(`메시지 분모는 처리 완료 ${sent + failed}건이며 대기 ${waiting}건은 제외한다`, async ({ page }) => {
    await adminSession(page, ['SYS_NOTIFICATION:READ'], []);
    await page.route('**/api/admin/dashboards/notifications**', r => json(r, {
      name: 'notifications', baseAt: '2026-12-26T15:00:00',
      sections: { today: { channels: { SMS: { sent, failed, waiting } } }, trend: [], types: [], failures: [] },
    }));
    await page.goto(`${ADMIN}/dashboards/notifications`);
    await expect(page.getByText(`처리 완료 ${sent + failed}건 중 접수·도달 ${sent}건 (대기·발송 안 함 제외)`)).toBeVisible();
    const gauge = page.getByRole('img', { name: /^발송 성공률/ });
    if (sent + failed === 0) await expect(gauge).toHaveCount(0);
    else await expect(gauge).toHaveAccessibleName(new RegExp(`${sent === 4 ? '100.0' : '75.0'}%.*처리 완료 4건 중`));
  });
}

test('채널의 큰 증감률 대신 앞 기간 금액과 생략 사유를 표시한다', async ({ page }) => {
  await adminSession(page, ['SYS_STAT_SALES:READ'], []);
  await page.route('**/api/admin/dashboards/stats**', r => json(r, { name: 'stats', baseAt: '2026-12-26T15:00:00', sections: { today: {} } }));
  const rows = Array.from({ length: 56 }, (_, index) => ({
    salesDt: new Date(Date.UTC(2026, 9, 31 + index)).toISOString().slice(0, 10), salesChannelCd: 'PC',
    netSalesAmt: index < 28 ? 100 : 100000, paidAmt: index < 28 ? 100 : 100000,
  }));
  await page.route('**/api/admin/stats/sales?*', r => json(r, { rows, coverage: { missingDates: [], liveDate: null } }));
  await page.goto(`${ADMIN}/dashboards/stats`);
  const channels = page.getByRole('region', { name: '판매 채널 구성' });
  await expect(channels).toContainText('앞 4주 금액 2,800원');
  await expect(channels).toContainText('비교 기간 값이 작아 비율을 표시하지 않음');
  await expect(channels).not.toContainText('99900.0%');
});
