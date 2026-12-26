import { test } from 'node:test';
import assert from 'node:assert/strict';
import { compare,period,check } from './check.mjs';
test('차이와 둘 다 0을 구분한다',()=>{assert.equal(compare('금액',10,9).verdict,'틀림');assert.equal(compare('금액',0,'0').verdict,'같음(둘 다 0)');assert.equal(compare('금액',null,0).verdict,'견주지 못함');assert.equal(compare('비용','0.000001','0').difference,'0.000001');});
test('한국 기준일의 어제까지 7·28·91일',()=>{assert.deepEqual(period('2026-12-27',7),{from:'2026-12-20',to:'2026-12-26',until:'2026-12-27'});assert.equal(period('2026-12-27',28).from,'2026-11-29');assert.equal(period('2026-12-27',91).from,'2026-09-27');});
test('가짜 API와 원천 DB 값이 다르면 틀림으로 보고한다',async()=>{
 const data=await check({today:'2026-12-27',days:7,api:async path=>{if(path.includes('/stats/sales'))return [{paidOrderCnt:1,paidAmt:100,refundTotalAmt:10,netSalesAmt:90}];throw Error('제공 안 함');},sql:async q=>q.startsWith('WITH')?['2026-12-21']:['1','110','10']});
 assert.equal(data.find(r=>r.item==='경영/paidAmt').verdict,'틀림');assert.equal(data.find(r=>r.item==='경영/netSalesAmt').difference,'-10');assert.ok(data.some(r=>r.reason.includes('2026-12-21')));assert.ok(data.some(r=>r.verdict==='견주지 못함'));
});
