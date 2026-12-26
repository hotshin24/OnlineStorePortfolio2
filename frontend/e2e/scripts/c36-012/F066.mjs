import {run,need} from './common.mjs';
await run('F066',async({request:q,event})=>{
 const packs=await q('writer','GET','/api/admin/coupon-packs?type=JOIN');
 event({phase:'ISOLATION_CHECK',active:packs.filter(p=>p.useYn==='Y').map(p=>p.couponPackNo)});
 need(false,'자료 차단: JOIN PackInput/ItemInput에는 회원 조건이 없고 findJoinCandidates는 기간 내 ACTIVE·TEST_ACCOUNT_YN=N 전체를 고른다. 신규회원 1명 격리 보장 불가. 기존 팩 교체·배치 실행 금지. 별도 DB 복제 검수 환경 또는 정식 대상 제한 기능이 필요함.');
});
