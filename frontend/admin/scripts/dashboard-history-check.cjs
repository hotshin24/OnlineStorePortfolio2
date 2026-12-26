const assert = require('node:assert/strict');
const vm = require('node:vm');
const path = require('node:path');
const root = path.resolve(__dirname, '..');
const req = require('node:module').createRequire(root + '/package.json');
const { rolldown } = req('rolldown');
const LineChart = () => null, CompareChart = () => null, BiDataTable = () => null;
function walk(n, out = []) {
  if (!n || typeof n !== 'object') return out;
  if (Array.isArray(n)) { n.forEach(x => walk(x, out)); return out; }
  out.push(n); walk(n.props?.children, out); return out;
}
async function load(file) {
  const bundle = await rolldown({ input: root + '/src/' + file, external: () => true, transform: { jsx: { runtime: 'automatic' } } });
  const result = {};
  vm.runInNewContext((await bundle.generate({ format: 'cjs' })).output[0].code, { exports: result, require: name => name === 'react/jsx-runtime' ? req(name) : name.includes('LineChart') ? { LineChart } : name.includes('CompareChart') ? { CompareChart } : name.includes('BiDataTable') ? { BiDataTable } : { default: {} } });
  await bundle.close(); return result;
}
(async () => {
  const { HistoryTrend } = await load('pages/dashboards/HistoryTrend.tsx');
  for (const value of [0, 100, 1e9]) {
    const rows = [{ dt: '2026-12-24', count: 7, zero: 0 }, { dt: '2026-12-25', count: null, zero: 0 }, { dt: '2026-12-26', count: value, zero: 5 }];
    const before = JSON.stringify(rows);
    const props = { title: '검증', rows, today: '2026-12-26', fields: [['count', '건수'], ['zero', '영값']], format: String };
    const nodes = walk(HistoryTrend(props)), chart = nodes.find(n => n.type === LineChart);
    assert.equal(JSON.stringify(chart.props.labels), '["12-24","12-25"]');
    assert.equal(JSON.stringify(chart.props.series), '[{"name":"건수","values":[7,null]}]');
    assert(nodes.some(n => n.type === 'p' && [].concat(n.props.children).join('') === '12-24~12-25 영값 0'));
    assert(nodes.some(n => n.type === 'p' && [].concat(n.props.children).join('').includes(`건수 ${value}`)));
    const separate = walk(HistoryTrend({ ...props, separate: true })).find(n => n.type === CompareChart);
    assert.equal(separate.props.open.value, value);
    assert.equal(separate.props.points.length, 2);
    assert.equal(JSON.stringify(rows), before);
  }
  const empty = walk(HistoryTrend({ title: '빈 자료', rows: [], today: '2026-12-26', fields: [['count', '건수']], format: String }));
  assert(!empty.some(n => n.type === LineChart));
  assert(empty.some(n => n.type === 'p' && [].concat(n.props.children).join('').includes('미집계')));
  const { WaterfallChart } = await load('components/ui/WaterfallChart.tsx');
  const props = { label: '증감', steps: [{ key: 'a', name: '증가', value: 5 }, { key: 'b', name: '감소', value: -2 }, { key: 'c', name: '합계', value: 3, total: true }], format: String };
  assert(walk(WaterfallChart(props)).some(n => n.type === BiDataTable));
  const hidden = walk(WaterfallChart({ ...props, showTable: false }));
  assert(!hidden.some(n => n.type === BiDataTable));
  assert.deepEqual(hidden.filter(n => n.type === 'rect').map(n => n.props.fill), ['var(--c-bi-up)', 'var(--c-bi-down)', 'var(--c-bi-neutral)']);
  console.log('PASS: 기간 0 요약, 누락 유지, 오늘 0·일반·급증 분리, 빈 자료, 표 선택, 증감 색 유지');
})().catch(e => { console.error(e); process.exit(1); });
