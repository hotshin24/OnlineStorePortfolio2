import {run,need,today} from './common.mjs';
await run('F080',async({request:q,save,load,event,mode})=>{
 const base='/api/admin/stock-closings';
 const rows=await q('writer','GET',base);
 const ym=mode==='restore'?load().ym:process.env.STOCK_YM;
 need(/^\d{6}$/.test(ym||''),'STOCK_YM=1번이 지정한 별도 종료 월(yyyyMM) 필요');
 const r=rows.find(r=>r.closingYm===ym);
 need(r,'자료 차단: 별도 월 없음. 월 생성 정식 API 없음. 첫 원장 전 월 임의 삽입 금지');
 need(!String(r.monthlyClosingId).startsWith('91800'),'자료 차단: 보호 월은 변경 금지');
 need(ym<today().slice(0,7).replace('-',''),'끝난 달만 사용');
 if(mode==='restore') {
   need(r.monthlyClosingStatusCd==='PRE_CLOSED','원복 대상이 가마감 상태여야 함');
   await q('writer','POST',`${base}/${ym}/pre-close/cancel`); return;
 }
 need(r.monthlyClosingStatusCd==='OPEN','OPEN인 별도 월만 사용');
 const before=new Date(`${ym.slice(0,4)}-${ym.slice(4)}-01T12:00:00Z`); before.setUTCMonth(before.getUTCMonth()-1);
 const previousYm=before.toISOString().slice(0,7).replace('-','');
 if(rows.some(x=>x.closingYm<ym)) need(rows.some(x=>x.closingYm===previousYm && ['CLOSED','FINALIZED'].includes(x.monthlyClosingStatusCd)),'자료 차단: 앞 달 미마감');
 const rec=await q('writer','GET',`${base}/${ym}/reconciliation`);
 need(rec.negatives.length===0 && rec.mismatches.length===0,'대사 불일치 또는 음수. 자료를 고치기 전 중단');
 event({phase:'READY',ym}); if(mode==='check') return;
 need(mode==='prepare','check|prepare|restore'); save({ym});
 await q('writer','POST',`${base}/${ym}/pre-close`);
 await q('writer','POST',`${base}/${ym}/pre-close/cancel`);
 const after=await q('writer','GET',base);
 need(after.find(x=>x.closingYm===ym)?.monthlyClosingStatusCd==='OPEN','가마감 취소 확인 실패');
 event({phase:'RESTORED',ym});
});
