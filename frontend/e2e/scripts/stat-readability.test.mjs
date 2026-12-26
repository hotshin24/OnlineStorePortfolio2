import { test } from 'node:test';
import assert from 'node:assert/strict';
import { chartValues, channelComparison } from '../../admin/src/lib/statReadability.ts';

test('집계 전 0과 실제 집계 0·음수를 구별하고 원본 합계를 보존한다', () => {
  const days = [{ date: '2026-12-24', live: false, total: { amount: -20 } }, { date: '2026-12-25', live: false, total: { amount: 0 } }, { date: '2026-12-26', live: true, total: { amount: 500 } }];
  assert.deepEqual(chartValues(days, 'amount'), [-20, 0, null]);
  assert.equal(days[2].total.amount, 500);
  assert.deepEqual(chartValues([{ ...days[0], live: false }], 'amount', '2026-12-24'), [null]);
  assert.deepEqual(chartValues([], 'amount'), []);
});

test('채널의 작은 비교 분모는 비율 대신 숨김 사유, 정상·음수·0 분모는 구별한다', () => {
  assert.equal(channelComparison(22669456700, 29415500).kind, 'small');
  assert.equal(channelComparison(100, 10).kind, 'rate');
  assert.deepEqual(channelComparison(120, 100), { kind: 'rate', rate: 20 });
  assert.deepEqual(channelComparison(0, 100), { kind: 'rate', rate: -100 });
  assert.equal(channelComparison(100, 0).kind, 'none');
  assert.equal(channelComparison(-100, -1).kind, 'none');
});
