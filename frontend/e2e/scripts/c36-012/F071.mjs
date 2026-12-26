import {run,need} from './common.mjs';
await run('F071',async({request:q,event,mode})=>{
 const base='/api/members/me/employee';
 let v=await q('member','GET',base);
 need(v.open && v.termsVer,'환경 차단: 임직원 인증 미개방. 다음 판에서 다시 실행');
 if(mode==='check'){ event({phase:'OPEN',employee:v.employee}); return; }
 if(mode==='request') {
   need(!v.employee,'이미 임직원인 회원 대신 새38-회원 전용 세션 사용');
   need(process.env.EMPLOYEE_EMAIL,'허용 회사 이메일 EMPLOYEE_EMAIL 필요');
   await q('member','POST',base+'/verification-code',{email:process.env.EMPLOYEE_EMAIL});
   event({phase:'CODE_REQUESTED'}); return;
 }
 need(mode==='verify','check|request|verify');
 need(process.env.EMPLOYEE_CODE,'허가된 메일 수신처에서 받은 EMPLOYEE_CODE 필요. 코드를 로그에 쓰지 않음');
 v=await q('member','POST',base+'/verification',{code:process.env.EMPLOYEE_CODE,agreed:true,termsVer:v.termsVer});
 need(v.employee,'임직원 자격 생성 실패');
 const after=await q('member','GET',base); need(after.employee,'임직원 재조회 실패');
 event({phase:'EMPLOYEE_READY'});
});
