import {run,need} from './common.mjs';
await run('F028',async({request:q,save,load,event,mode})=>{
 const base='/api/admin/notification-templates';
 const expect=t=>({expectStatusCd:t.templateApprovalStatusCd,expectUpdatedAt:t.updatedAt});
 const list=await q('writer','GET',base);
 if(mode==='check') { event({phase:'SOURCE_REQUIRED',count:list.length}); return; }
 need(['prepare','restore'].includes(mode),'check|prepare|restore');
 let s=mode==='restore'?load():null;
 if(!s){
   const id=Number(process.env.SOURCE_TEMPLATE_ID),src=list.find(t=>t.notificationTemplateId===id);
   need(src && src.useStartAt && !src.useEndAt,'현재 사용 중인 SOURCE_TEMPLATE_ID 지정 필요');
   need(src.notificationChannelCd==='EMAIL','유료 메시지 채널 제외: EMAIL만 사용');
   need(!list.some(t=>t.notificationTypeCd===src.notificationTypeCd && t.notificationChannelCd===src.notificationChannelCd && t.useStartAt && t.useStartAt>new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hourCycle:'h23'}).format(new Date()).replace(' ','T')), '동일 종류·채널 예약 존재');
   s={source:src,created:[],restored:false}; save(s);
 }
 const publish=async(body,restoring)=>{
   let t;
   if(restoring && s.restoreId) t=list.find(x=>x.notificationTemplateId===s.restoreId);
   if(!t){
     t=await q('writer','POST',base,{sourceTemplateId:s.source.notificationTemplateId,bodyCn:body,variableKeyJson:s.source.variableKeyJson,buttonJson:s.source.buttonJson,changeReasonCn:'C36-012 '+(restoring?'앞 문구 복원':'새 버전 검증')});
     s.created.push(t.notificationTemplateId); if(restoring)s.restoreId=t.notificationTemplateId; save(s);
   }
   const path=`${base}/${t.notificationTemplateId}`;
   if(t.useStartAt) return;
   if(t.templateApprovalStatusCd==='DRAFT') t=await q('writer','POST',path+'/review-request',expect(t));
   if(t.templateApprovalStatusCd==='IN_REVIEW') t=await q('approver','POST',path+'/approve',expect(t));
   need(t.templateApprovalStatusCd==='APPROVED','승인 상태 불일치');
   await q('approver','POST',path+'/start',{...expect(t),startAt:null});
 };
 if(mode==='prepare') {
   need(process.env.NEW_BODY,'NEW_BODY에 승인할 새 문구 지정(변수 보존)');
   try { await publish(process.env.NEW_BODY,false); }
   finally { await publish(s.source.bodyCn,true); s.restored=true; save(s); }
 } else { await publish(s.source.bodyCn,true); s.restored=true; save(s); }
 const after=await q('writer','GET',base);
 const restored=after.find(t=>t.notificationTemplateId===s.restoreId);
 need(restored?.useStartAt && restored.bodyCn===s.source.bodyCn,'앞 문구 새 버전 시작 확인 실패');
 event({phase:'RESTORED',ids:s.created});
});
