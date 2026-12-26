import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createTransport} from './인증전송.mjs';
const root='http://127.0.0.1:8401';
function fixture(options={}) {
  const calls=[];
  const ctx={
    storageState:async()=>({cookies:[{name:'SHOP_ADMIN_CSRF',domain:'127.0.0.1',value:'fake%20csrf'}]}),
    post:async(url, opts)=>{calls.push({url,...opts}); return {ok:()=>true,json:async()=>({accessToken:'fake-token'})};},
    fetch:async(url, opts)=>{calls.push({url,...opts}); return {status:()=>204};},
    dispose:async()=>{calls.push('disposed');},
  };
  const request=createTransport({env:{PREP_WRITER_STATE:'/fake/writer.json',PREP_MEMBER_STATE:'/fake/member.json'},
    contextFactory:async opts=>{calls.push(opts);return ctx;},persist:async()=>{calls.push('persisted');},...options});
  return {request,calls,ctx};
}
test('관리자 상태 연결, CSRF, 리다이렉트 금지, 정리',async()=>{
  const f=fixture();
  assert.deepEqual(await f.request('writer','PUT',root+'/api/admin/example',{a:1}),{status:204,body:undefined});
  assert.equal(f.calls[0].storageState,'/fake/writer.json');
  assert.equal(f.calls[1].headers['X-CSRF-Token'],'fake csrf');
  assert.equal(f.calls[1].maxRedirects,0);
  assert.equal(f.calls.at(-1),'disposed');
});
test('외부·인증정보 URL·역할 경로를 읽기 전 차단',async()=>{
  const f=fixture();
  for (const url of ['https://other.test/api/admin/a','http://u:p@127.0.0.1:8401/api/admin/a',root+'/api/members/me'])
    await assert.rejects(f.request('writer','GET',url));
  await assert.rejects(f.request('approver','GET',root+'/api/admin/a'));
  assert.equal(f.calls.length,0);
});
test('회원 쿠키 갱신 보존 후 PC/Bearer 전송',async()=>{
  const f=fixture(); await f.request('member','GET',root+'/api/members/me');
  assert.equal(f.calls[1].url,root+'/api/members/token/refresh');
  assert.equal(f.calls[2],'persisted');
  assert.equal(f.calls[3].headers.Authorization,'Bearer fake-token');
  assert.equal(f.calls[3].headers['X-Sales-Channel'],'PC');
});
test('인증 포함 예외 문장 차단과 context 정리',async()=>{
  const f=fixture(); f.ctx.fetch=async()=>{throw new Error('secret-cookie');};
  await assert.rejects(f.request('writer','GET',root+'/api/admin/a'),e=>!e.message.includes('secret-cookie'));
  assert.equal(f.calls.at(-1),'disposed');
});
test('권한 거절을 성공으로 바꾸지 않음',async()=>{
  const f=fixture(); f.ctx.fetch=async()=>({status:()=>403,json:async()=>({code:'DENIED'})});
  assert.equal((await f.request('writer','GET',root+'/api/admin/a')).status,403);
});
test('CSRF 누락과 회원 갱신 거절 시 업무 API 미호출',async()=>{
  const admin=fixture(); admin.ctx.storageState=async()=>({cookies:[]});
  await assert.rejects(admin.request('writer','PUT',root+'/api/admin/a',{}));
  assert.deepEqual(admin.calls,[{storageState:'/fake/writer.json'},'disposed']);
  const member=fixture(); member.ctx.post=async()=>({ok:()=>false});
  await assert.rejects(member.request('member','GET',root+'/api/members/me'));
  assert.deepEqual(member.calls,[{storageState:'/fake/member.json'},'disposed']);
});
