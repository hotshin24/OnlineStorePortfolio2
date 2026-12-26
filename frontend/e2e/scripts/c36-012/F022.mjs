import {run,need,today,addDay} from './common.mjs';
await run('F022',async({request:q,save,load,event,mode})=>{
  const base='/api/admin/stock-grade-standards';
  if(mode==='restore') {
    const s=load(); const r=await q('approver','GET',`${base}/${s.id}`);
    need(r.reasonCn==='C36-012 격리 예약', '본 업무의 예약인지 확인 필요');
    if(r.useYn==='Y') await q('approver','POST',`${base}/${s.id}/cancel`,{reason:'C36-012 격리 예약 원복'});
    return;
  }
  const rows=await q('approver','GET',base+'?grade=NONE');
  const pending=rows.filter(r=>r.useYn==='Y' && r.applyStartDt>today());
  need(!pending.length, '자료 차단: 기존 미래 예약이 있어 새 예약 불가. 기존 예약 취소 금지(GradeStandardService.register).');
  const current=rows.find(r=>r.useYn==='Y' && r.applyStartDt<=today() && (!r.applyEndDt || r.applyEndDt>=today()));
  need(current,'현재 기준 없음');
  let date=addDay(today()); while(rows.some(r=>r.applyStartDt===date)) date=addDay(date);
  event({phase:'PLAN',date,previousId:current.gradeStandardId});
  if(mode==='check') return;
  need(mode==='prepare','check|prepare|restore');
  need(Number(process.env.REQUESTER_ID)>0,'별도 작성 관리자 REQUESTER_ID 필요');
  const created=await q('approver','POST',base,{applyStartDt:date,safetyQty:current.safetyQty,reorderQty:current.reorderQty,
    storageSafetyQty:current.storageSafetyQty,storageReorderQty:current.storageReorderQty,reasonCd:'OTHER',reasonCn:'C36-012 격리 예약',previousId:current.gradeStandardId,requestedByAdminUserId:Number(process.env.REQUESTER_ID)});
  save({id:created.gradeStandardId,previousId:current.gradeStandardId,date});
  await q('approver','POST',`${base}/${created.gradeStandardId}/cancel`,{reason:'C36-012 예약 취소 검증'});
  const after=await q('approver','GET',`${base}/${created.gradeStandardId}`);
  need(after.useYn==='N','취소 상태 불일치');
  const restored=await q('approver','GET',`${base}/${current.gradeStandardId}`);
  need(restored.applyEndDt===current.applyEndDt,'이전 기준 종료일 원복 불일치');
  event({phase:'RESERVATION_CANCELED',id:created.gradeStandardId});
});
