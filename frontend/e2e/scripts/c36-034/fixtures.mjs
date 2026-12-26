export async function prepare({ q, journal, save }) {
  const need = (ok, reason) => { if (!ok) throw Error(`자료: ${reason}`); };
  async function section(name, fn) {
    try { journal.fixtures[name] = { status:'prepared', ...await fn() }; }
    catch (e) { journal.fixtures[name] = { status:'blocked', reason:e.message }; }
    save();
  }
  async function change(role, method, path, body, before, recovery) {
    const entry = { role, method, path, before, recovery, status:'pending' };
    journal.changes.push(entry); save();
    const result = await q(role,method,path,body);
    entry.status='applied';
    if (result?.stockLedgerIds) entry.stockLedgerIds=result.stockLedgerIds;
    save(); return result;
  }
  const limited=[];
  for (const type of ['SINGLE','SET','F061']) await section(type,async () => {
    // 상품·창고 ID는 서버 응답에서 찾는다. 이천(시험 계약의 출고 센터 1)만 준비한다.
    const visible=await q('public','GET','/api/products?size=100&sort=NEW');
    const visibleNos=new Set(visible.items.map(x=>x.styleNo));
    const stocks=await q('admin','GET','/api/admin/stocks?warehouseId=1&size=500');
    let candidate;
    for (let page=1; page<=20 && !candidate; page++) {
      const list=await q('admin','GET',`/api/admin/styles?saleStatus=ON_SALE&size=100&page=${page}`);
      for (const row of list.items) {
        if (row.REGISTRATION_STATUS_CD!=='APPROVED' || !visibleNos.has(row.STYLE_NO)) continue;
        const d=await q('admin','GET',`/api/admin/styles/${row.STYLE_ID}`);
        if (d.pendingRevision || d.style.REGISTRATION_STATUS_CD!=='APPROVED' ||
            (type!=='F061' && d.style.STYLE_COMPOSITION_TYPE_CD!==type)) continue;
        const publicDetail=await q('public','GET',`/api/products/${encodeURIComponent(row.STYLE_NO)}`);
        if (type==='F061' && !(publicDetail.currentSalePriceAmt>0 && publicDetail.currentSalePriceAmt<=100000)) continue;
        // 실제 화면에서 처음 여는 색상의 옵션만 사용한다.
        for (const k of publicDetail.colors?.[0]?.skus ?? []) {
          if (type==='F061' && !(k.salePriceAmt>0 && k.salePriceAmt<=100000)) continue;
          const raw=d.colors.flatMap(c=>c.SKUS).find(x=>x.SKU_ID===k.skuId);
          const stock=stocks.items.find(s=>s.SKU_ID===k.skuId);
          if (!raw || !stock || !Number.isFinite(stock.AVAILABLE_QTY) || !k.purchasable || k.soldOut ||
              (raw.PER_ORDER_LIMIT_QTY!=null && raw.PER_ORDER_LIMIT_QTY<2)) continue;
          candidate={d,k,stock,styleId:row.STYLE_ID,styleNo:row.STYLE_NO}; break;
        }
        if (candidate) break;
      }
      if (list.items.length<100) break;
    }
    need(candidate,`${type} 승인·공개·구매 가능 SKU 없음 (최대 2000상품/센터 500재고 조회)`);
    const {d,k,stock,styleId,styleNo}=candidate;
    if (type!=='F061' && d.saleDetail.PER_ORDER_LIMIT_QTY!==2) {
      const path=`/api/admin/styles/${styleId}/revision`;
      await change('writer','PUT',path,{saleDetail:{PER_ORDER_LIMIT_QTY:2},saleDetailRowVersionNo:d.saleDetail.ROW_VER},
        {perOrderLimitQty:d.saleDetail.PER_ORDER_LIMIT_QTY}, {path,method:'PUT',saleDetail:{PER_ORDER_LIMIT_QTY:d.saleDetail.PER_ORDER_LIMIT_QTY},instruction:'최신 행 버전으로 수정 요청 후 다른 관리자 승인. pending이면 먼저 기존 수정안 상태 확인'});
      await change('admin','POST',path+'/approve',{comment:'C36-034 검수 구매 한도'},null,{instruction:'앞 원래 값으로 새 수정 검수·승인'});
    }
    if (stock.AVAILABLE_QTY<5) await change('admin','POST','/api/admin/opening-stocks',{
      warehouseId:1,items:[{skuId:k.skuId,normalQty:5-stock.AVAILABLE_QTY,defectiveQty:0}],
      businessDt:new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Seoul'}).format(new Date()),reasonNoteCn:'C36-034 검수 자료'},
      {normalQty:stock.NORMAL_QTY,availableQty:stock.AVAILABLE_QTY},
      {path:'/api/admin/opening-stocks/{stockLedgerId}/correction',method:'POST',body:{normalQty:0,defectiveQty:0,reasonNoteCn:'C36-034 추가분 복구'},instruction:'시험 주문 정리 후 담당자가 원장·소비 수량 확인. 자동 복구 금지'});
    const after=await q('public','GET',`/api/products/${encodeURIComponent(styleNo)}`);
    const chosen=after.colors?.[0]?.skus?.find(s=>s.skuId===k.skuId);
    const inventory=await q('admin','GET',`/api/admin/stocks?warehouseId=1&keyword=${encodeURIComponent(styleNo)}&size=500`);
    need(chosen?.purchasable && !chosen.soldOut && inventory.items.some(s=>s.SKU_ID===k.skuId && s.AVAILABLE_QTY>=5),'공개 상품/출고센터 재검증 실패');
    if (type!=='F061') {
      // 현장 product-option-limits-live와 화면은 상품·SKU 중 작은 양의 한도를 쓴다.
      const limits=[after.perOrderLimitQty,chosen.perOrderLimitQty].filter(n=>typeof n==='number' && n>0);
      need(limits.length>0 && Math.min(...limits)===2,'공개 API 유효 구매 한도 2 반영 실패');
    }
    const result={type,styleId,styleNo,skuId:k.skuId,sizeCd:k.sizeCd,warehouseId:1,...(type==='F061'?{}:{limit:2})};
    if (type!=='F061') limited.push(result);
    return result;
  });
  if (limited.length===2) journal.environment.E2E_F007_LIMITED_SKUS=JSON.stringify(limited);
  for (const [styleNo,status] of [['MW27SSKN002','REVIEW_REQUESTED'],['MW27SSKN003','REJECTED'],['MW26FWJK104','MODIFICATION_REQUESTED']]) await section(styleNo,async()=>{
    const list=await q('admin','GET',`/api/admin/styles?keyword=${styleNo}`);
    const row=list.items.find(s=>s.STYLE_NO===styleNo); need(row,`${styleNo} 없음`);
    const path=`/api/admin/styles/${row.STYLE_ID}`;
    let d=await q('admin','GET',path);
    if (status==='REVIEW_REQUESTED' && ['DRAFT','REJECTED'].includes(d.style.REGISTRATION_STATUS_CD) && d.style.STYLE_STAGE_CD==='SALES_REGISTRATION') {
      await change('writer','POST',path+'/inspection-request',{rowVer:d.style.ROW_VER},
        {status:d.style.REGISTRATION_STATUS_CD},{instruction:'원래 상태와 완전 동일한 자동 복구 없음. 검수 담당자 반려 여부 판단'});
      d=await q('admin','GET',path);
    }
    need(d.style.REGISTRATION_STATUS_CD===status,`${styleNo}: ${d.style.REGISTRATION_STATUS_CD}; 필요한 ${status}. 소비된 공용 자료는 되돌리지 않음`);
    return {styleNo,styleId:row.STYLE_ID,registrationStatus:status};
  });
  await section('F014',async()=>{
    const value=await q('admin','GET','/api/admin/payment-exceptions');
    return {status:'blocked',reason:'자료: 미완료 예외 조회만 수행. PG 사례별 격리 자료 생성 계약 없음. 공용 결제 재사용·실제 거래 없음',payments:value.payments.length,cancels:value.cancels.length};
  });
  for (const loginId of ['wh.ich','md.kim']) await section(loginId,async()=>{
    const users=await q('admin','GET',`/api/admin/admin-users?q=${loginId}&limit=200`);
    const user=users.find(x=>x.loginId===loginId); need(user,`${loginId} 없음`);
    const detail=await q('admin','GET',`/api/admin/admin-users/${user.adminUserId}`);
    need(detail.adminUserStatusCd==='ACTIVE',`${loginId} ACTIVE 아님`);
    return {status:'blocked',loginId,scopes:detail.scopes.map(s=>({scopeTypeCd:s.scopeTypeCd,allTargetYn:s.allTargetYn,warehouseId:s.warehouseId,brandId:s.brandId})),
      reason:'자료: 기존 데모 관리자 범위 조회. F039/F053 범위 밖 전용 자료와 접근 거부 검증은 별도 필요; 권한 변경 없음'};
  });
  journal.fixtures.session={status:'blocked',reason:'시험: session-coverage-live는 md.kim을 명시적으로 금지하며 서로 다른 관리자 2명·전용 결제 주문·통계 기간 필요. admin.second 하나로 대체할 수 없어 E2E_SESSION_COVERAGE_DEMOS를 내보내지 않음'};
  journal.fixtures.F071={status:'blocked',reason:'자료: 동의한 약관 버전과 전용 회원 인증 코드 없음. 기존 회원의 자격을 변경하지 않음'};
  journal.fixtures.F075={status:'blocked',reason:'자료: 실제 발급된 전용 수신거부 링크 없음. 임의 발송·링크 조립 없음'};
  journal.status=Object.values(journal.fixtures).every(x=>x.status==='prepared')?'prepared':'partial'; save();
}
