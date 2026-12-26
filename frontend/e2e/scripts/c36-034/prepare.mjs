import { openSync, writeSync, ftruncateSync, fsyncSync, closeSync } from 'node:fs';
import { resolve } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createClient, authenticate } from './transport.mjs';
import { prepare } from './fixtures.mjs';

// node frontend/e2e/scripts/c36-034/prepare.mjs — 환경 변수·브라우저·외부 패키지 불필요.
const runId=`C36-034-${new Date().toISOString().replace(/[:.]/g,'-')}-${randomUUID().slice(0,8)}`;
const output=resolve(`${runId}.json`);
let fd;
const journal={task:'C36-034',runId,origin:'http://127.0.0.1:8401',database:'shop_full (API로 DB명 확인 불가; 실행자가 배포 연결 확인)',
  status:'running',fixtures:{},changes:[],environment:{}};
function save() {
  const value=Buffer.from(JSON.stringify(journal,null,2)+'\n');
  ftruncateSync(fd,0);
  let n=0; while(n<value.length) n+=writeSync(fd,value,n,value.length-n,n);
  fsyncSync(fd);
}
try {
  if (process.argv.length!==2) throw Error('인자는 받지 않습니다. 기본 대상은 현장 8401입니다.');
  fd=openSync(output,'wx',0o600); save();
  const clients=new Map();
  const publicClient=createClient();
  const q=async(role,method,path,body)=>{
    if(role==='public') return publicClient(method,path,body);
    const loginId={admin:'admin.second',writer:'md.kim',warehouse:'wh.ich'}[role];
    if(!loginId) throw Error('시험: 알 수 없는 관리자 역할');
    // 실패 Promise도 보존: 같은 실행에서 로그인·MFA를 반복 보내지 않는다.
    if(!clients.has(role)) clients.set(role,(async()=>{
      const client=createClient();
      const me=await authenticate(client,loginId);
      if(role==='admin' && me.superAdmin!==true) throw Error('자료: admin.second 최고 관리자 불일치');
      if(role!=='admin' && me.superAdmin!==false) throw Error('자료: 범위 관리자 최고 권한 오사용');
      return client;
    })());
    return (await clients.get(role))(method,path,body);
  };
  await prepare({q,journal,save});
  console.log(`실행 번호: ${runId}\n결과: ${output}\n상태: ${journal.status}`);
  process.exitCode=journal.status==='prepared'?0:2;
} catch(e) {
  journal.status='failed'; journal.error=e.message;
  if(fd!==undefined) save();
  console.error(e.message); process.exitCode=1;
} finally { if(fd!==undefined) closeSync(fd); }
