// q(role, method, path, body): 인증 전송은 실행 담당자가 제공한다.
export async function prepare({ q, plan, env, journal, save }) {
  const need = (ok, text) => { if (!ok) throw new Error(text); };
  const id = n => Number.isSafeInteger(n) && n > 0;
  async function section(name, fn) {
    journal.fixtures[name] = { status: 'running' }; save();
    try { journal.fixtures[name] = { status: 'prepared', ...await fn() }; }
    catch (e) { journal.fixtures[name] = { status: 'blocked', reason: e instanceof SyntaxError ? 'API JSON 형식 오류 (본문 비기록)' : e.message }; }
    save();
  }
  async function change(feature, path, body, before, recovery) {
    const entry = { feature, method: 'POST', path, before, recovery, status: 'pending' };
    journal.changes.push(entry); save();
    const result = await q('admin', 'POST', path, body);
    entry.status = 'applied'; save(); return result;
  }
  for (const name of ['session1', 'session2', 'scope']) await section(name, async () => {
    const p = plan[name]; need(p, `${name} 계획 필요`);
    const loginId = `c36.033.${name}`;
    const options = await q('admin', 'GET', '/api/admin/admin-users/options');
    const role = options.roles.find(r => r.roleCd === p.roleCd);
    need(role && (name !== 'scope' || role.roleCd !== 'SUPER_ADMIN'), '유효 역할 필요; 범위 시험에 최고 관리자 금지');
    const scopes = name === 'scope' ? [
      { scopeTypeCd: 'WAREHOUSE', allTargetYn: 'N', warehouseId: p.warehouseId },
      { scopeTypeCd: 'BRAND', allTargetYn: 'N', brandId: p.brandId },
    ] : ['WAREHOUSE', 'BRAND'].map(scopeTypeCd => ({ scopeTypeCd, allTargetYn: 'Y' }));
    if (name === 'scope') {
      need(id(p.warehouseId) && id(p.brandId) && id(p.outsideWarehouseId) && id(p.outsideBrandId), '범위 안팎 창고·브랜드 ID 필요');
      need(p.warehouseId !== p.outsideWarehouseId && p.brandId !== p.outsideBrandId, '범위 안팎 ID가 같음');
      need([p.warehouseId, p.outsideWarehouseId].every(n => options.warehouses.some(w => w.warehouseId === n)) &&
        [p.brandId, p.outsideBrandId].every(n => options.brands.some(b => b.brandId === n)), '사용 중인 범위 안팎 자료 필요');
    }
    const users = await q('admin', 'GET', `/api/admin/admin-users?q=${loginId}&limit=200`);
    let user = users.find(u => u.loginId === loginId);
    if (!user) {
      need(/^\d{10,11}$/.test(p.mobilePhone || ''), '임시 비밀번호를 받을 전용 휴대폰 필요');
      user = await change(name, '/api/admin/admin-users', {
        loginId, employeeNo: `C36_033_${name}`, adminNm: `검수 ${name}`, mobilePhone: p.mobilePhone,
        roles: [{ adminRoleId: role.adminRoleId }], scopes, reasonCd: 'OTHER', reasonCn: 'C36-033 검수 전용 자료',
      }, null, { instruction: '생성 결과 adminUserId를 확인해 전용 계정만 /api/admin/admin-users/{id}/retire. 재실행 시 기존 계정을 자동 변경하지 않음' });
      journal.changes.at(-1).adminUserId = user.adminUserId; save();
    }
    const d = await q('admin', 'GET', `/api/admin/admin-users/${user.adminUserId}`);
    const current = x => !x.revokedAt && (!x.validFromAt || Date.parse(/[Zz]|[+-]\d\d:\d\d$/.test(x.validFromAt) ? x.validFromAt : x.validFromAt + '+09:00') <= Date.now()) && !x.validToAt;
    need(d.roles.filter(current).length === 1 && d.roles.some(r => current(r) && r.adminRoleId === role.adminRoleId), '기존 전용 계정 역할 불일치: 자동 변경 금지');
    const activeScopes = d.scopes.filter(current);
    need(activeScopes.length === scopes.length && scopes.every(s => activeScopes.some(t =>
      t.scopeTypeCd === s.scopeTypeCd && t.allTargetYn === s.allTargetYn &&
      (s.warehouseId == null || t.warehouseId === s.warehouseId) && (s.brandId == null || t.brandId === s.brandId))), '기존 전용 계정 범위 불일치');
    const ready = d.adminUserStatusCd === 'ACTIVE';
    return { status: ready ? 'prepared' : 'blocked', loginId, adminUserId: user.adminUserId, scopes, roleCd: role.roleCd,
      accountStatus: d.adminUserStatusCd, ...(name === 'scope' ? { warehouseId: p.warehouseId, brandId: p.brandId,
        outsideWarehouseId: p.outsideWarehouseId, outsideBrandId: p.outsideBrandId } : {}),
      ...(!ready ? { reason: '임시 비밀번호 수신→MFA→본인 비밀번호 변경 후 재실행. 자동 활성화·비밀번호 수집 없음' } : {}) };
  });
  await section('F071', async () => {
    const base = '/api/members/me/employee';
    let v = await q('member', 'GET', base);
    need(v.open && v.termsVer, '임직원 인증 미개방 또는 약관 없음');
    if (!v.employee) {
      need(env.EMPLOYEE_CODE && env.C36_EMPLOYEE_TERMS_VER === v.termsVer, '기존 F071 request로 코드 수신 후 EMPLOYEE_CODE·동의한 C36_EMPLOYEE_TERMS_VER 필요');
      // 코드는 본문·원장·오류에 저장하지 않는다.
      const e = { feature: 'F071', path: base + '/verification', before: { employee: false }, status: 'pending',
        recovery: '자격 해지는 관리자 업무 절차로 별도 처리; 전용 회원만 사용' };
      journal.changes.push(e); save();
      await q('member', 'POST', base + '/verification', { code: env.EMPLOYEE_CODE, agreed: true, termsVer: v.termsVer });
      e.status = 'applied'; save(); v = await q('member', 'GET', base);
    }
    need(v.employee && !v.reviewing, '임직원 인증 미완료 또는 심사 중');
    return { employee: true, termsVer: v.termsVer };
  });
  await section('F019', async () => {
    need(id(plan.reviewStyleId), '필수 정보가 채워진 검수 전용 reviewStyleId 필요');
    const path = `/api/admin/styles/${plan.reviewStyleId}`;
    let d = await q('admin', 'GET', path);
    need(d.style.STYLE_NO === 'MW27SSKN002', 'C34-030 지정 품번 MW27SSKN002만 변경 가능');
    if (d.style.REGISTRATION_STATUS_CD !== 'REVIEW_REQUESTED') {
      need(['DRAFT', 'REJECTED'].includes(d.style.REGISTRATION_STATUS_CD) && d.style.STYLE_STAGE_CD === 'SALES_REGISTRATION', '판매 등록 단계의 초안·반려 전용 상품만 심사 요청 가능');
      await change('F019', path + '/inspection-request', { rowVer: d.style.ROW_VER },
        { registrationStatus: d.style.REGISTRATION_STATUS_CD, rowVer: d.style.ROW_VER },
        { instruction: '검수 반려 API와 사유를 별도 담당자가 확인. 이전 상태와 완전히 같은 복구는 아님; 승인하지 않음' });
      d = await q('admin', 'GET', path);
    }
    need(d.style.REGISTRATION_STATUS_CD === 'REVIEW_REQUESTED' && d.style.STYLE_NO === 'MW27SSKN002', 'C34-030 chromium 자료 MW27SSKN002 심사 요청 필요');
    need(id(plan.rejectedStyleId) && id(plan.revisionStyleId), 'C34-030 나머지 분기 rejectedStyleId/revisionStyleId 필요');
    const rejected = await q('admin', 'GET', `/api/admin/styles/${plan.rejectedStyleId}`);
    const revision = await q('admin', 'GET', `/api/admin/styles/${plan.revisionStyleId}`);
    need(rejected.style.STYLE_NO === 'MW27SSKN003' && rejected.style.REGISTRATION_STATUS_CD === 'REJECTED', 'C34-030 firefox 자료 MW27SSKN003 반려 상태 필요');
    need(revision.style.STYLE_NO === 'MW26FWJK104' && revision.style.REGISTRATION_STATUS_CD === 'MODIFICATION_REQUESTED', 'C34-030 webkit 자료 MW26FWJK104 수정 심사 상태 필요');
    return { styleId: plan.reviewStyleId, styleNo: d.style.STYLE_NO, rejectedStyleId: plan.rejectedStyleId, revisionStyleId: plan.revisionStyleId };
  });
  await section('F014', async () => {
    const d = await q('admin', 'GET', '/api/admin/payment-exceptions');
    need(Array.isArray(plan.paymentNos) && plan.paymentNos.length > 0, '기존 전용 예외 paymentNos 필요; 결제 장애·실제 거래를 만들지 않음');
    need(plan.paymentNos.every(no => [...d.payments, ...d.cancels].some(x => x.PAYMENT_NO === no || x.TARGET_PAYMENT_NO === no)), '지정 전용 결제 예외가 없음; API 조회 자료 차단');
    return { paymentNos: plan.paymentNos, source: 'existing', limitation: '예외 생성은 구현하지 않음. 분기별 시험 판정은 34번' };
  });
  await section('F075', async () => {
    need(id(plan.unsubscribeSendId), '수신거부 링크를 가진 기존 전용 unsubscribeSendId 필요');
    const d = await q('admin', 'GET', `/api/admin/notification-sends/${plan.unsubscribeSendId}`);
    const found = d.attempts.some(a => {
      const vars = typeof a.TEMPLATE_VARIABLE_JSON === 'string' ? JSON.parse(a.TEMPLATE_VARIABLE_JSON) : a.TEMPLATE_VARIABLE_JSON;
      return typeof vars?.['수신거부링크'] === 'string' && /^https?:\/\//.test(vars['수신거부링크']);
    });
    need(found, '발송 시도에 수신거부링크 변수 없음');
    return { notificationSendId: plan.unsubscribeSendId, source: 'existing', limitation: '실제 발송·수신거부 실행 없음. 링크와 토큰은 저장하지 않음' };
  });
  journal.status = Object.values(journal.fixtures).every(f => f.status === 'prepared') ? 'prepared' : 'partial'; save();
}
