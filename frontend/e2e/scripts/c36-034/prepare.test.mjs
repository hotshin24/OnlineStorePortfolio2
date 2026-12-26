import { test } from 'node:test';
import assert from 'node:assert/strict';
import { prepare } from './fixtures.mjs';
import { createClient, authenticate } from './transport.mjs';

test('인증: 로그인 쿠키·MFA CSRF를 전송하고 응답 본문을 오류에 섞지 않음',async()=>{
  const sent=[];
  const q=createClient({fetcher:async(url,options)=>{
    sent.push({url,...options});
    const path=new URL(url).pathname;
    const body=path.endsWith('/demo-code')?{code:'123456'}:path.endsWith('/me')?{loginId:'admin.second'}:{};
    return {ok:true,status:200,headers:{getSetCookie:()=>path.endsWith('/login')?['SHOP_ADMIN_CSRF=a%2Bb; Path=/','SESSION=unit; HttpOnly']:[]},json:async()=>body};
  }});
  await authenticate(q,'admin.second');
  const mfa=sent.find(x=>x.url.endsWith('/mfa'));
  assert.equal(mfa.headers['X-CSRF-Token'],'a+b');
  assert.match(mfa.headers.Cookie,/SESSION=unit/);
  assert.equal(mfa.redirect,'error');
  const bad=createClient({fetcher:async()=>({ok:false,status:403,headers:{getSetCookie:()=>[]},text:()=>{throw Error('must not read');}})});
  await assert.rejects(()=>bad('GET','/api/admin/me'),/^Error: API: GET \/api\/admin\/me: HTTP 403$/);
  await assert.rejects(()=>q('GET','//example.test/api/'),/허용되지/);
});

function harness({failApprove=false,missingSet=false}={}) {
  const calls=[],snapshots=[];
  const rows=[1,2].map(id=>({STYLE_ID:id,STYLE_NO:`SKU${id}`,REGISTRATION_STATUS_CD:'APPROVED',STYLE_COMPOSITION_TYPE_CD:id===1?'SINGLE':'SET'}));
  const limits=new Map([[1,null],[2,null]]),available=new Map([[1,3],[2,3]]);
  const journal={fixtures:{},environment:{},changes:[]};
  const q=async(role,method,path,body)=>{
    calls.push({role,method,path,body});
    if(method==='PUT'){ limits.set(Number(path.split('/')[4]),2); return {}; }
    if(path.endsWith('/approve')) { if(failApprove) throw Error('API: HTTP 403'); return {}; }
    if(path==='/api/admin/opening-stocks') { const id=body.items[0].skuId; available.set(id,available.get(id)+body.items[0].normalQty); return {stockLedgerIds:[100+id]}; }
    if(path.includes('/stocks?')) return {items:rows.map(r=>({SKU_ID:r.STYLE_ID,NORMAL_QTY:3,AVAILABLE_QTY:available.get(r.STYLE_ID)}))};
    if(path.includes('/styles?saleStatus')) {
      assert.match(path,/page=1$/);
      return {items:(missingSet?rows.slice(0,1):rows).map(({STYLE_COMPOSITION_TYPE_CD,...row})=>row)};
    }
    if(path.includes('/styles?keyword')) return {items:[]};
    if(path==='/api/products?size=100&sort=NEW') return {items:rows.map(r=>({styleNo:r.STYLE_NO}))};
    if(path.startsWith('/api/products/')) { const id=Number(path.at(-1)); return {currentSalePriceAmt:50000,perOrderLimitQty:limits.get(id),colors:[{skus:[{skuId:id,sizeCd:'M',salePriceAmt:50000,purchasable:true,soldOut:false,perOrderLimitQty:null}]}]}; }
    if(/^\/api\/admin\/styles\/\d+$/.test(path)) { const id=Number(path.at(-1)); return {style:rows[id-1],saleDetail:{PER_ORDER_LIMIT_QTY:limits.get(id),ROW_VER:1},colors:[{SKUS:[{SKU_ID:id,PER_ORDER_LIMIT_QTY:null}]}]}; }
    if(path==='/api/admin/payment-exceptions') return {payments:[],cancels:[]};
    if(path.startsWith('/api/admin/admin-users?')) return [];
    throw Error(`unexpected ${path}`);
  };
  const run=()=>prepare({q,journal,save:()=>snapshots.push(structuredClone(journal))});
  return {calls,snapshots,journal,run};
}
test('자동 검색·다른 승인자·원장 기록·공개 재조회; 재실행은 쓰기 없음',async()=>{
  const h=harness(); await h.run();
  assert.equal(JSON.parse(h.journal.environment.E2E_F007_LIMITED_SKUS).length,2);
  assert.equal(h.journal.fixtures.F061.status,'prepared');
  assert.equal(h.journal.status,'partial');
  assert.equal(h.journal.environment.E2E_SESSION_COVERAGE_DEMOS,undefined);
  assert.ok(h.calls.some(c=>c.method==='PUT'&&c.role==='writer'));
  assert.ok(h.calls.some(c=>c.path.endsWith('/approve')&&c.role==='admin'));
  assert.ok(h.snapshots.some(s=>s.changes.some(c=>c.status==='pending'&&c.recovery)));
  assert.ok(h.journal.changes.some(c=>c.stockLedgerIds?.length));
  h.calls.length=0; await h.run(); assert.ok(h.calls.every(c=>c.method==='GET'));
});
test('승인 응답 실패는 pending 유지, 다음 자료 점검 계속, 한도 변수 미발급',async()=>{
  const h=harness({failApprove:true}); await h.run();
  assert.equal(h.journal.fixtures.SINGLE.status,'blocked');
  assert.ok(h.journal.changes.some(c=>c.path.endsWith('/approve')&&c.status==='pending'));
  assert.ok(h.journal.fixtures.F014);
  assert.equal(h.journal.environment.E2E_F007_LIMITED_SKUS,undefined);
});
test('SET 자료 없음은 실패로 분리하며 시험용 한도 변수를 만들지 않음',async()=>{
  const h=harness({missingSet:true}); await h.run();
  assert.equal(h.journal.fixtures.SET.status,'blocked');
  assert.match(h.journal.fixtures.SET.reason,/SKU 없음/);
  assert.equal(h.journal.environment.E2E_F007_LIMITED_SKUS,undefined);
});
