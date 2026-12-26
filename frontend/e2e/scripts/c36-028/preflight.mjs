import {run, need} from '../c36-012/common.mjs';
// 인증 전송은 1번이 주입한다. 공유 DB의 고객 노출 자료를 만들거나 변경하지 않는다.
await run('C36-028', async ({request:q,event}) => {
  const screens = await q('writer','GET','/api/admin/design-review/screens');
  need(screens.screens?.SUMMARY === 'ON', '환경: 설계 검토 SUMMARY가 ON이 아님');
  event({phase:'SERVER_REVIEW_ON',frontendBuildRequired:'VITE_DESIGN_REVIEW=on'});
  const demos = JSON.parse(process.env.E2E_SESSION_COVERAGE_DEMOS || '{}');
  need(Object.keys(demos).length > 0, '자료: E2E_SESSION_COVERAGE_DEMOS 필요; field.config.ts의 프로젝트명 admin 사용');
  const accounts=new Set(), orders=new Set();
  for (const [project,d] of Object.entries(demos)) {
    for(const a of [d.first,d.second]) {
      need(a?.loginId && a.password && !['admin.root','md.kim','plan.lee'].includes(a.loginId) && !accounts.has(a.loginId),'자료: 중복 없는 전용 관리자 2명 필요');
      accounts.add(a.loginId);
    }
    need(/^[A-Za-z0-9-]+$/.test(d.orderNo||'') && !orders.has(d.orderNo),'자료: 프로젝트별 전용 주문 필요');orders.add(d.orderNo);
    const order=await q('writer','GET',`/api/admin/orders/${d.orderNo}`);
    need(order.order?.HOLD_YN === 'N','자료: 보류되지 않은 전용 주문 필요');
    for(const kind of ['covered','missing']) {
      const s=d[kind];
      need(s && [s.from,s.to].every(x=>/^\d{4}-\d{2}-\d{2}$/.test(x)) && s.from<=s.to,'자료: 올바른 통계 기간 필요');
      const data=await q('writer','GET',`/api/admin/stats/sales?${new URLSearchParams(s)}`);
      need(Array.isArray(data.rows) && Array.isArray(data.coverage?.missingDates),'통계 API 계약 불일치');
      need(kind==='covered' ? data.rows.length>0 && data.coverage.missingDates.length===0 : data.coverage.missingDates.length>0,`자료: ${project} ${kind} 기간의 집계 조건 불충족`);
      event({phase:'COVERAGE_CHECKED',project,kind,rows:data.rows.length,missing:data.coverage.missingDates.length});
    }
  }
  event({phase:'PREFLIGHT_ONLY',note:'전용 관리자 로그인/권한, 상품 자료 및 프론트 빌드는 별도 실행 검증 필요'});
});
