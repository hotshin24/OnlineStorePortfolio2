import { test } from 'node:test';
import assert from 'node:assert/strict';
import { compare,period,check } from './check.mjs';
test('차이와 둘 다 0을 구분한다',()=>{assert.equal(compare('금액',10,9).verdict,'틀림');assert.equal(compare('금액',0,'0').verdict,'같음(둘 다 0)');assert.equal(compare('금액',null,0).verdict,'견주지 못함');assert.equal(compare('비용','0.000001','0').difference,'0.000001');});
test('한국 기준일의 어제까지 7·28·91일',()=>{assert.deepEqual(period('2026-12-27',7),{from:'2026-12-20',to:'2026-12-26',until:'2026-12-27'});assert.equal(period('2026-12-27',28).from,'2026-11-29');assert.equal(period('2026-12-27',91).from,'2026-09-27');});
test('가짜 API와 원천 DB 값이 다르면 틀림으로 보고한다',async()=>{
 const data=await check({today:'2026-12-27',days:7,api:async path=>{if(path.includes('/stats/sales'))return [{paidOrderCnt:1,paidAmt:100,refundTotalAmt:10,netSalesAmt:90}];throw Error('제공 안 함');},sql:async q=>q.startsWith('WITH')?['2026-12-21']:['1','110','10']});
 assert.equal(data.find(r=>r.item==='경영/paidAmt').verdict,'틀림');assert.equal(data.find(r=>r.item==='경영/netSalesAmt').difference,'-10');assert.ok(data.some(r=>r.reason.includes('2026-12-21')));assert.ok(data.some(r=>r.verdict==='견주지 못함'));
});

const fixture = ({allWarehouses=true, mutate=()=>{}, trend=[]}={}) => {
 const usage={runs:{totalCnt:2,succeededCnt:2,partialCnt:0,failedCnt:0,canceledCnt:0,activeCnt:0},cost:{actualUsd:0,estimatedUsd:0},agents:[{agentCd:'HELP',runCnt:2}],models:[{fake:true,modelCallCnt:3},{fake:false,modelCallCnt:2},{fake:false,modelCallCnt:1}]};
 const inventory={baseAt:'2026-12-27T12:00:00',sections:{stocks:[{available:10,soldOut:1,low:2}],todo:{SHIPMENT_READY:3,SHIPMENT_WAREHOUSE_WORKING:4,EXCEPTION_CHECKING:5},trend,trendDays:14}};
 mutate({usage,inventory});
 return {today:'2026-12-27',days:7,allWarehouses,api:async path=>path.includes('/stats/sales')?[{salesChannelCd:'WEB',paidOrderCnt:1,paidAmt:100,refundTotalAmt:110,netSalesAmt:-10}]:path.includes('/ai/')?usage:inventory,sql:async q=>{
   if(q.includes('JSON_ARRAYAGG')) {
     const rows=q.includes('ORD_ORDER')?[{key:'WEB',value:'-10'}]:q.includes('SYS_AI_MODEL_CALL')?[{key:'test',value:'3'},{key:'real',value:'3'}]:q.includes('SYS_AI_RUN')?[{key:'HELP',value:'2'}]:[];
     return [JSON.stringify(rows)];
   }
   if(q.includes('FIRST_GENERAL_ORDERABLE_AT'))return ['1','2'];
   if(q.includes('FROM DLV_SHIPMENT_REQUEST'))return ['3','4'];
   if(q.includes('FROM INV_STOCK_EXCEPTION'))return ['5'];
   if(q.includes('FROM INV_STOCK'))return ['10','10','10'];
   if(q.includes('FROM SYS_AI_RUN'))return ['2','2','0','0','0','0','0'];
   if(q.startsWith('WITH'))return ['없음'];
   return ['1','100','110'];
 }};
};
test('채널 음수 순매출·서비스·모델·상태 수를 분리해 비교한다',async()=>{
 const data=await check(fixture());
 for(const item of ['경영/채널 순매출/WEB','AI/서비스 실행/HELP','AI/모델 호출/test','AI/모델 호출/real','재고/soldOut','재고/low','물류/작업 지시 전','물류/창고 작업 중 전체(출발 대기 포함)','재고/확인 중 예외'])assert.equal(data.find(r=>r.item===item)?.verdict,'같음',item);
});
test('서비스 누락을 0으로 숨기지 않고 모델 구분 누락도 거부한다',async()=>{
 const data=await check(fixture({mutate:({usage})=>{usage.agents=[];delete usage.models[0].fake;}}));
 assert.equal(data.find(r=>r.item==='AI/서비스 실행/HELP').verdict,'견주지 못함');
 assert.equal(data.find(r=>r.item==='AI/테스트·실제 모델 호출').verdict,'견주지 못함');
});
test('전체 창고를 확인하지 않으면 값이 같아도 통과시키지 않는다',async()=>{
 const data=await check(fixture({allWarehouses:false}));
 for(const item of ['재고/low','물류/작업 지시 전','재고/확인 중 예외'])assert.equal(data.find(r=>r.item===item).verdict,'견주지 못함');
});
test('14일 추이는 날짜 누락과 오늘의 진행 수를 구분한다',async()=>{
 const trend=Array.from({length:14},(_,i)=>({dt:`2026-12-${14+i}`,shippedCnt:0,deliveredCnt:0}));
 const data=await check(fixture({trend}));
 assert.equal(data.find(r=>r.item==='물류/shippedCnt/2026-12-14').verdict,'같음(둘 다 0)');
 assert.equal(data.find(r=>r.item==='물류/deliveredCnt/2026-12-27').verdict,'견주지 못함');
 assert.equal((await check(fixture({trend:trend.slice(1)}))).find(r=>r.item==='물류/최근 14일').verdict,'견주지 못함');
});
test('한 항목의 불일치와 조회 실패가 다른 항목 대조를 막지 않는다',async()=>{
 const f=fixture({mutate:({usage})=>{usage.agents[0].runCnt=3;}}), original=f.sql;
 f.sql=async q=>{if(q.includes('FROM INV_STOCK_EXCEPTION'))throw Error('비밀값이 든 오류');return original(q);};
 const data=await check(f);
 assert.equal(data.find(r=>r.item==='AI/서비스 실행/HELP').difference,'1');
 assert.equal(data.find(r=>r.item==='AI/모델 호출/real').verdict,'같음');
 assert.ok(!JSON.stringify(data).includes('비밀값'));
});
