const fs = require('node:fs');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const root = require('node:path').resolve(__dirname, '..');
const req = require('node:module').createRequire(root + '/package.json');
const {rolldown} = req('rolldown');
const jsx = req('react/jsx-runtime');
const CompareChart = () => null;
const exportsObject = {};
(async()=>{
const bundle = await rolldown({input:root + '/src/pages/dashboards/DailyTrend.tsx',external:()=>true,transform:{jsx:{runtime:'automatic'}}});
const code = (await bundle.generate({format:'cjs'})).output[0].code;
vm.runInNewContext(code,{exports:exportsObject,require:(name)=>name==='react/jsx-runtime'?jsx:name.includes('CompareChart')?{CompareChart}:name.includes('format')?{num:String}:{default:{}}});
function walk(n, out=[]) { if (!n || typeof n !== 'object') return out; if(Array.isArray(n)){for(const x of n)walk(x,out);return out;} out.push(n);walk(n.props?.children,out); return out; }
const fields=[{key:'paid',name:'결제'}];
for(const spike of [0, 100, 1000000000]){
 const input=[{dt:'2026-12-24',paid:20},{dt:'2026-12-25',paid:null},{dt:'2026-12-26',paid:spike}];
 const copy=JSON.stringify(input);
 const tree=exportsObject.DailyTrend({title:'시험',rows:input,today:'2026-12-26',fields});
 const nodes=walk(tree),chart=nodes.find(n=>n.type===CompareChart);
 assert.equal(JSON.stringify(chart.props.points),JSON.stringify([{label:'12-24',name:'2026-12-24',value:20},{label:'12-25',name:'2026-12-25',value:null}]));
 assert(nodes.some(n=>n.type==='b' && n.props.children===`${spike}건`));
 assert.equal(JSON.stringify(input),copy);
}
const empty=walk(exportsObject.DailyTrend({title:'시험',rows:[{dt:'2026-12-25',paid:2}],today:'2026-12-26',fields}));
assert(empty.some(n=>n.type==='b' && n.props.children==='집계 없음'));

await bundle.close();
const hourBundle = await rolldown({input:root + '/src/pages/dashboards/SecurityHours.tsx',external:()=>true,transform:{jsx:{runtime:'automatic'}}});
const hourCode = (await hourBundle.generate({format:'cjs'})).output[0].code;
let queryResult = {isPending:false,isError:false,data:{page:{totalCnt:6000,items:[{accessedAt:'2026-12-26T09:05:00'},{accessedAt:'2026-12-26T09:06:00'},{accessedAt:'2026-12-26T23:00:00'}]}}};
const hourExports = {};
vm.runInNewContext(hourCode,{exports:hourExports,require:(name)=>name==='react/jsx-runtime'?jsx:name==='@tanstack/react-query'?{useQuery:()=>queryResult}:name.includes('format')?{num:String}:{default:{}}});
const hourTree=walk(hourExports.SecurityHours({today:'2026-12-26',baseAt:'2026-12-26T23:10:00'}));
const cells=hourTree.filter(n=>n.type==='div'&&n.props.tabIndex===0);
assert.equal(cells.length,24);
assert.equal(cells[9].props.title,'9시: 최근 기록 중 2건');
assert.equal(cells[23].props.title,'23시: 최근 기록 중 1건');
assert.equal(cells[0].props.title,'0시: 최근 기록 중 0건');
queryResult.data.page.items=[{accessedAt:null}];
assert.equal(walk(hourExports.SecurityHours({today:'2026-12-26',baseAt:''})).filter(n=>n.props?.tabIndex===0).length,0);
queryResult={isPending:false,isError:true};
assert(walk(hourExports.SecurityHours({today:'2026-12-26',baseAt:''})).some(n=>n.props?.role==='alert'));
await hourBundle.close();
console.log('PASS: 오늘 0·일반값·급증 분리, 누락값 유지, 원자료 불변, 오늘 없음, 실제 발생 시간 집계, 잘못된 시각 차단, API 오류 표시');


})().catch(e=>{console.error(e);process.exit(1)});
