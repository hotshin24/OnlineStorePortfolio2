import { channelSql, aiSql, grouped, groupedCompare, stockSql, readySql, exceptionSql, trendSql } from './extra.mjs';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { pathToFileURL } from 'node:url';
const execute = promisify(execFile);

export function period(today, days) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(today) || ![7,28,91].includes(days)) throw new Error('기준일·기간이 맞지 않습니다');
  const end = new Date(`${today}T00:00:00Z`);
  if (!Number.isFinite(+end) || end.toISOString().slice(0,10) !== today) throw new Error('잘못된 기준일');
  return { from: new Date(+end-days*86400000).toISOString().slice(0,10), until: today,
    to: new Date(+end-86400000).toISOString().slice(0,10) };
}
const testExcluded = `NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL d WHERE d.ORDER_ID=o.ORDER_ID AND d.ORDER_TEST_ACCOUNT_YN='Y')`;
/** ST-14 A·ST-17 A·ST-20 B. 서버 집계 SQL을 사용하지 않고 주문과 완료 환불을 별도로 합산한다. */
export function salesSql(p) {
  // 날짜는 period가 만든 ISO 날짜만 전달한다.
  if (![p.from,p.until].every(x=>/^\d{4}-\d{2}-\d{2}$/.test(x))) throw new Error('잘못된 기간');
  return `SELECT COUNT(*), COALESCE(SUM(o.PAYMENT_AMT+o.DEPOSIT_USED_AMT+o.POINT_USED_AMT),0),
    (SELECT COALESCE(SUM(f.REFUND_TOTAL_AMT),0) FROM PAY_REFUND_REQUEST f JOIN ORD_ORDER o ON o.ORDER_ID=f.ORDER_ID
      WHERE f.COMPLETED_AT>='${p.from}' AND f.COMPLETED_AT<'${p.until}' AND f.REFUND_REQUEST_STATUS_CD='COMPLETED'
      AND o.PAYMENT_COMPLETED_AT IS NOT NULL AND ${testExcluded})
    FROM ORD_ORDER o WHERE o.PAYMENT_COMPLETED_AT>='${p.from}' AND o.PAYMENT_COMPLETED_AT<'${p.until}' AND ${testExcluded}`;
}
function decimal(value) {
  const s=String(value); if(!/^-?\d+(?:\.\d{1,6})?$/.test(s)) throw new Error('숫자 형식 또는 정밀도를 확인할 수 없음');
  if(typeof value==='number' && (!Number.isFinite(value) || Math.abs(value)>Number.MAX_SAFE_INTEGER)) throw new Error('API 숫자 정밀도 범위를 넘음');
  const negative=s.startsWith('-'), [whole,part='']=s.replace(/^-/, '').split('.');
  return BigInt(whole)*1000000n*(negative?-1n:1n)+BigInt(part.padEnd(6,'0'))*(negative?-1n:1n);
}
function amount(n) { const sign=n<0n?'-':''; n=n<0n?-n:n; return sign+(n/1000000n)+((n%1000000n) ? '.'+String(n%1000000n).padStart(6,'0').replace(/0+$/,''):''); }
export function compare(item,api,db,reason) {
  if(reason || api===undefined || api===null || db===undefined || db===null) return {item,api:api??'—',db:db??'—',difference:'—',verdict:'견주지 못함',reason:reason??'필드 또는 권한이 없음'};
  try { const a=decimal(api),b=decimal(db);return {item,api,db,difference:amount(a-b),verdict:a===b?(a===0n?'같음(둘 다 0)':'같음'):'틀림',reason:''}; }
  catch(e){return compare(item,api,db,e.message);}
}
const rowsOf = x => Array.isArray(x)?x:x?.rows;
export async function check({api,sql,today,days,allWarehouses=false}) {
  const p=period(today,days), result=[];
  // 같은 응답을 재사용해 호출 수를 줄이고 항목끼리 API 기준 시각을 맞춘다.
  const fetchApi=api, cache=new Map();
  api=path=>{if(!cache.has(path))cache.set(path,Promise.resolve().then(()=>fetchApi(path)));return cache.get(path);};
  async function part(name,work){try{await work();}catch{result.push(compare(name,null,null,'조회 실패. 접속·권한·스키마를 확인하세요'));}}
  await part('경영 통계',async()=>{
    const response=await api(`/api/admin/stats/sales?from=${p.from}&to=${p.to}`), rows=rowsOf(response);
    if(!Array.isArray(rows)) throw new Error('응답 형식');
    const totals={paidOrderCnt:0n,paidAmt:0n,refundTotalAmt:0n,netSalesAmt:0n};
    for(const r of rows) for(const k of Object.keys(totals)){if(r[k]===undefined) throw new Error('필드 누락'); totals[k]+=decimal(r[k]);}
    const [count,paid,refund]=await sql(salesSql(p));
    const db={paidOrderCnt:count,paidAmt:paid,refundTotalAmt:refund,netSalesAmt:amount(decimal(paid)-decimal(refund))};
    for(const k of Object.keys(totals)) result.push(compare(`경영/${k}`,amount(totals[k]),db[k]));
    const [approved]=await sql(`SELECT COALESCE(SUM(p.APPROVED_AMT),0) FROM PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID=p.ORDER_ID WHERE o.PAYMENT_COMPLETED_AT>='${p.from}' AND o.PAYMENT_COMPLETED_AT<'${p.until}' AND p.APPROVED_AT IS NOT NULL AND p.ABNORMAL_APPROVAL_YN='N' AND ${testExcluded}`);
    result.push(compare('결제/승인액 참고',null,approved,'주문·추가 결제 및 즉시 할인 처리의 통계 PG 금액과의 대응을 확정하지 못해 참고값만 표시'));
    for(const [item,reason] of [['오늘 상품 상위 5개','오늘 결제 기준. 취소·반품 수량의 귀속 및 동순위 기준을 화면 설명만으로 확정하지 못함'],['관리 분류별 판매','선택 기간의 할인 전 금액에서 취소·반품을 차감. 상품 분류 변경 시점과 반품 상품 금액의 귀속을 확정하지 못함'],['취소·반품 비율','화면 weekFrom~weekTo와 주문 수량 5개 이상 조건. 원주문일과 완료일 중 분자 귀속 기준 미확정'],['시즌 판매액','선택 기간이 아닌 현재까지 누적. 시즌 변경 이력과 과거 집계 누락 시 null 처리의 원천 복원 기준 미확정']]) result.push(compare(`경영/${item}`,null,null,reason));
    const [missing]=await sql(`WITH RECURSIVE days AS (SELECT DATE('${p.from}') d UNION ALL SELECT d+INTERVAL 1 DAY FROM days WHERE d+INTERVAL 1 DAY<'${p.until}') SELECT COALESCE(GROUP_CONCAT(DATE_FORMAT(d,'%Y-%m-%d') ORDER BY d),'없음') FROM days WHERE NOT EXISTS (SELECT 1 FROM SYS_STAT_DAILY_SALES s WHERE s.SALES_DT=days.d)`);
    result.push(compare('매출 집계 누락일',null,null,`집계 행이 없는 날: ${missing}. 실제 금액 대조 결과와 별도로 확인`));
  });
  await part('재고',async()=>{
    const response=await api('/api/admin/dashboards/inventory'), stocks=response?.sections?.stocks;
    if(!Array.isArray(stocks)) throw new Error('재고 권한 없음');
    const [available,physical,ledger]=await sql('SELECT COALESCE(SUM(AVAILABLE_QTY),0),COALESCE(SUM(PHYSICAL_TOTAL_QTY),0),(SELECT COALESCE(SUM(PHYSICAL_TOTAL_DELTA_QTY),0) FROM INV_STOCK_LEDGER) FROM INV_STOCK');
    const a=stocks.reduce((n,r)=>n+decimal(r.available),0n);
    result.push(compare('재고/판매 가능 합계',amount(a),available,allWarehouses?undefined:'담당 창고 범위와 DB 전체 범위를 맞추지 못함. 전체 창고 권한을 확인한 뒤 NUMBER_ALL_WAREHOUSES=1 사용'));
    result.push(compare('재고/현재고와 원장 합계',physical,ledger,allWarehouses?undefined:'전체 창고 범위 미확인'));
    result.push(compare('물류/출고 기한 지남·24시간 안',null,null,'SHIP_DUE_DT는 날짜형. 당일 종료 시각과 미출고 잔량·정책 임박 시간의 판정 기준 미확정. 화면은 sections.dueSoonHours를 표시하므로 24시간으로 단정할 수 없음'));
    result.push(compare('물류/서로 겹치지 않는 창고 작업 중·출발 대기',null,null,'화면 stages는 출고 요청 수. 여러 요청과 운송장을 묶는 출고 관계에서 일부만 출발 대기일 때 단계 귀속을 확정하지 못함'));
  });
  await part('AI',async()=>{
    const response=await api(`/api/admin/ai/usage?from=${p.from}&to=${p.to}`);
    const [count,ok,partial,failed,canceled,active,cost]=await sql(`SELECT COUNT(*),COALESCE(SUM(AI_RUN_STATUS_CD='SUCCEEDED'),0),COALESCE(SUM(AI_RUN_STATUS_CD='PARTIALLY_SUCCEEDED'),0),COALESCE(SUM(AI_RUN_STATUS_CD='FAILED'),0),COALESCE(SUM(AI_RUN_STATUS_CD='CANCELED'),0),COALESCE(SUM(ENDED_AT IS NULL),0),COALESCE(SUM(ACTUAL_COST_AMT),0) FROM SYS_AI_RUN WHERE ACCEPTED_AT>='${p.from}' AND ACCEPTED_AT<'${p.until}' AND (EXPECTED_COST_AMT>0 OR CHILD_SN=0 AND AI_BUDGET_TYPE_CD<>'TEST')`);
    for(const [key,value] of Object.entries({totalCnt:count,succeededCnt:ok,partialCnt:partial,failedCnt:failed,canceledCnt:canceled,activeCnt:active})) result.push(compare(`AI/${key}`,response?.runs?.[key],value));
    const c=response?.cost;
    result.push(compare('AI/종료 비용',c?amount(decimal(c.actualUsd)+decimal(c.estimatedUsd)):null,cost,active!=='0'?'진행 중 실행은 호출액과 실행 확정 비용의 기록 시점이 다름':undefined));
    result.push(compare('AI/실제·추정·예약 세부',null,null,'실행 표만으로 호출별 사용량 확정 여부를 재구성할 수 없음'));
  });
  await part('경영/채널별 순매출',async()=>{
    const rows=rowsOf(await api(`/api/admin/stats/sales?from=${p.from}&to=${p.to}`));
    if(!Array.isArray(rows))throw Error('채널 자료 없음');
    const totals=new Map();
    for(const r of rows){if(typeof r.salesChannelCd!=='string')throw Error('채널 없음'); totals.set(r.salesChannelCd,amount(decimal(totals.get(r.salesChannelCd)??0)+decimal(r.netSalesAmt)));}
    groupedCompare(result,compare,'경영/채널 순매출',totals,await grouped(sql,channelSql(p)));
  });
  const scope=allWarehouses?undefined:'담당 창고와 DB 전체 범위 미확인';
  await part('재고/품절·품절 임박',async()=>{
    const r=await api('/api/admin/dashboards/inventory'), stocks=r?.sections?.stocks;
    if(!Array.isArray(stocks))throw Error('재고 권한');
    const values=await sql(stockSql);
    for(const [i,key] of ['soldOut','low'].entries()) result.push(compare(`재고/${key}`,amount(stocks.reduce((n,r)=>n+decimal(r[key]),0n)),values[i],scope));
  });
  await part('물류/작업 지시 전·작업 중 전체',async()=>{
    const s=(await api('/api/admin/dashboards/inventory'))?.sections, values=await sql(readySql);
    result.push(compare('물류/작업 지시 전',s?.stages?.ready??s?.todo?.SHIPMENT_READY,values[0],scope));
    result.push(compare('물류/창고 작업 중 전체(출발 대기 포함)',s?.todo?.SHIPMENT_WAREHOUSE_WORKING,values[1],scope));
  });
  await part('재고/확인 중 예외',async()=>{
    const s=(await api('/api/admin/dashboards/inventory'))?.sections, [value]=await sql(exceptionSql);
    result.push(compare('재고/확인 중 예외',s?.todo?.EXCEPTION_CHECKING,value,scope));
  });
  await part('물류/최근 14일',async()=>{
    const r=await api('/api/admin/dashboards/inventory'), s=r?.sections;
    if(!Array.isArray(s?.trend)||s.trendDays!==undefined&&Number(s.trendDays)!==14)throw Error('14일 자료 없음');
    const date=r.baseAt?.slice(0,10); period(date,7);
    const from=new Date(Date.parse(`${date}T00:00:00Z`)-13*86400000).toISOString().slice(0,10);
    const until=new Date(Date.parse(`${date}T00:00:00Z`)+86400000).toISOString().slice(0,10);
    for(const [key,delivered] of [['shippedCnt',false],['deliveredCnt',true]]){
      const db=await grouped(sql,trendSql(from,until,delivered)), rows=s.trend;
      if(rows.length!==14||new Set(rows.map(x=>x.dt)).size!==14)throw Error('날짜별 자료 부족');
      for(let i=0;i<14;i++){
        const day=new Date(Date.parse(`${from}T00:00:00Z`)+i*86400000).toISOString().slice(0,10), row=rows.find(x=>x.dt===day);
        result.push(compare(`물류/${key}/${day}`,row?.[key],db.get(day)??'0',scope??(day===date?'오늘 진행 중. API와 SQL의 조회 시점 차이가 있어 확정 비교 제외':undefined)));
      }
    }
  });
  await part('AI/서비스별 실행',async()=>{
    const r=await api(`/api/admin/ai/usage?from=${p.from}&to=${p.to}`);
    if(!Array.isArray(r?.agents)||r.agents.some(x=>typeof x.agentCd!=='string')||new Set(r.agents.map(x=>x.agentCd)).size!==r.agents.length)throw Error('서비스 자료 누락 또는 중복');
    groupedCompare(result,compare,'AI/서비스 실행',new Map(r.agents.map(x=>[x.agentCd,x.runCnt])),await grouped(sql,aiSql(p)));
  });
  await part('AI/테스트·실제 모델 호출',async()=>{
    const r=await api(`/api/admin/ai/usage?from=${p.from}&to=${p.to}`);
    if(!Array.isArray(r?.models))throw Error('모델 자료 없음');
    const totals=new Map([['test','0'],['real','0']]);
    for(const x of r.models){if(typeof x.fake!=='boolean')throw Error('모델 구분 없음');const k=x.fake?'test':'real';totals.set(k,amount(decimal(totals.get(k))+decimal(x.modelCallCnt)));}
    groupedCompare(result,compare,'AI/모델 호출',totals,await grouped(sql,aiSql(p,true)));
  });
  return result;
}
export async function main(env=process.env) {
  const required=['NUMBER_BASE_URL','NUMBER_ADMIN_COOKIE','NUMBER_DB_HOST','NUMBER_DB_USER','NUMBER_DB_NAME'];
  if(required.some(k=>!env[k])) throw new Error('필수 환경변수가 없습니다. README를 확인하세요');
  const origin=new URL(env.NUMBER_BASE_URL); if(!['http:','https:'].includes(origin.protocol)||origin.username||origin.password) throw new Error('API 주소가 맞지 않습니다');
  const api=async path=>{const r=await fetch(new URL(path,origin),{headers:{cookie:env.NUMBER_ADMIN_COOKIE},redirect:'error'});if(!r.ok)throw new Error('API 조회 실패');return r.json();};
  const sql=async query=>{
    if(!/^\s*(SELECT|WITH RECURSIVE)\b/i.test(query)||/[;]|\b(INTO|OUTFILE|DUMPFILE|FOR UPDATE|SLEEP|BENCHMARK)\b/i.test(query))throw new Error('허용하지 않는 SQL');
    const {stdout}=await execute('mysql',['--no-defaults','--batch','--skip-column-names','--raw','--connect-timeout=5',`--host=${env.NUMBER_DB_HOST}`,`--port=${env.NUMBER_DB_PORT??3306}`,`--user=${env.NUMBER_DB_USER}`,`--database=${env.NUMBER_DB_NAME}`,'--execute',query],{env:{...process.env,MYSQL_PWD:env.NUMBER_DB_PASSWORD??''},maxBuffer:1024*1024,timeout:30000});return stdout.trimEnd().split('\t');
  };
  const today=env.NUMBER_TODAY??new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());
  const data=await check({api,sql,today,days:Number(env.NUMBER_DAYS??28),allWarehouses:env.NUMBER_ALL_WAREHOUSES==='1'});
  console.log(`기준 한국 날짜 ${today}, 어제까지 ${env.NUMBER_DAYS??28}일. API와 DB는 순차 조회하므로 같은 순간의 스냅샷은 아닙니다.`);
  console.log('| 항목 | 화면의 API 값 | DB 값 | 차이 | 판정 | 까닭 |\n|---|---|---|---|---|---|');
  const safe=x=>String(x).replaceAll('|','/').replace(/[\r\n]/g,' ');
  for(const r of data) console.log('| '+[r.item,r.api,r.db,r.difference,r.verdict,r.reason].map(safe).join(' | ')+' |');
  process.exitCode=data.some(r=>r.verdict==='틀림')?1:data.some(r=>r.verdict==='견주지 못함')?2:0;
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href) main().catch(()=>{console.error('실행 실패. 환경변수·접속·권한을 확인하세요. 인증정보와 원본 오류는 출력하지 않습니다.');process.exitCode=2;});
