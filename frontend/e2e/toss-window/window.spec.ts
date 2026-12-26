import { test, expect } from '@playwright/test';
import { collect } from './evidence';

// C34-027·계약_토스 19:36: 실제 카드 입력 이름은 첫 접근성 트리 뒤 확정. 무인 시험으로 세지 않는다.
test('결제창 첫 접근성 트리 (카드 입력 전 수동 정지)', async ({ page }, info) => {
  test.skip(process.env.TOSS_DISCOVER !== '1', '첫 선택자 확인 때만 실행');
  await page.goto('/checkout');
  // Inspector에서 직접 로그인하고 전용 주문 결제창을 연 뒤, 카드 입력 전에 Resume.
  await page.pause();
  for (const [index, frame] of page.frames().entries()) {
    await info.attach(`frame-${index}-before-card-input`, {
      body: await frame.locator('body').ariaSnapshot(), contentType: 'text/plain',
    });
  }
});

// C34-027: 모든 단계는 운영자가 처리한 뒤 독립 GET·읽기 전용 SQL로 대조한다.
// 근거: 계약_토스 정상→부분→전체 취소, PYC 2-7 A/5-1 B. 매출 WC-18 B/WC-19 C.
test('정상 결제 → 부분 취소 → 잔액 전체 취소 재조회', async ({ page }, info) => {
  test.skip(process.env.TOSS_DISCOVER === '1' || (!!process.env.TOSS_CASE && process.env.TOSS_CASE !== 'lifecycle'), '별도 시나리오와 실제 거래 검증 분리');
  const orderNo = process.env.TOSS_ORDER_NO;
  const paymentNo = process.env.TOSS_PAYMENT_NO;
  expect(orderNo, '전용 주문번호 필요').toBeTruthy();
  expect(paymentNo, '전용 결제번호 필요').toBeTruthy();
  await page.goto('/checkout');
  for (const phase of ['paid', 'partial', 'full'] as const) {
    // 매 단계 Inspector Resume 전 해당 처리를 끝낸다. 취소 API를 추측하거나 직접 PG를 호출하지 않는다.
    console.log(`C34-027 ${phase}: 전용 화면에서 처리 후 Resume`);
    await page.pause();
    const evidence = await collect(page.request, orderNo!, paymentNo!);
    await info.attach(`${phase}-api-sql`, { body: JSON.stringify(evidence, null, 2), contentType: 'application/json' });
    const p = evidence.rows.find(row => row.kind === 'payment')!;
    expect(p.status).toBe('APPROVED');
    expect(Number(p.approved)).toBeGreaterThan(0);
    expect(Number(p.pending)).toBe(0);
    expect(Number(p.outside)).toBe(0);
    expect(p.refundStatus).toBe({ paid: 'NONE', partial: 'PARTIAL', full: 'FULL' }[phase]);
    if (phase === 'paid') expect(Number(p.canceled)).toBe(0);
    if (phase === 'partial') {
      expect(Number(p.canceled)).toBeGreaterThan(0);
      expect(Number(p.canceled)).toBeLessThan(Number(p.approved));
    }
    if (phase === 'full') expect(Number(p.canceled)).toBe(Number(p.approved));
    // WC-18 B: 배송 전 전용 주문만 대상. 결제만으로 상품 매출을 만들지 않는다.
    expect(Number(evidence.rows.find(row => row.kind === 'revenue')!.count)).toBe(0);
    // 정산 건수 기대값은 허용 정책 원문에서 근거 없음: 수집만 하고 31번 판정으로 넘긴다.
    expect(evidence.rows.some(row => row.kind === 'stock'), '재고 확보 자료 필요').toBe(true);
  }
});

// 계약_토스 사용자 취소 / pay_content.py 3-5 C·PYC-44 A: 실패는 승인 0, 주문 미결제.
test('사용자 취소 뒤 다시 읽기', async ({ page }, info) => {
  test.skip(process.env.TOSS_CASE !== 'user-cancel', '전용 취소 주문 실행 때만');
  await page.goto('/checkout');
  await page.pause(); // 직접 로그인·테스트 결제창 열기·사용자 취소·실패 반영 뒤 Resume.
  const evidence = await collect(page.request, process.env.TOSS_ORDER_NO!, process.env.TOSS_PAYMENT_NO!);
  await info.attach('user-cancel-api-sql', { body: JSON.stringify(evidence), contentType: 'application/json' });
  expect(evidence.rows.find(r => r.kind === 'payment')!.status).toBe('FAILED');
  expect(Number(evidence.rows.find(r => r.kind === 'payment')!.approved)).toBe(0);
  expect(evidence.rows.find(r => r.kind === 'order')!.status).toBe('PAYMENT_PENDING');
});

// 계약_토스 승인 두 번 / pay_content.py 3-4 A: 같은 승인 재요청은 상태·금액·재고 효과 불변.
test('승인 재요청 전후 독립 재조회', async ({ page }, info) => {
  test.skip(process.env.TOSS_CASE !== 'duplicate-confirm', '전용 중복 승인 실행 때만');
  await page.goto('/checkout');
  await page.pause(); // 정상 결제 뒤 Resume.
  const before = await collect(page.request, process.env.TOSS_ORDER_NO!, process.env.TOSS_PAYMENT_NO!);
  expect(before.rows.find(r => r.kind === 'payment')!.status).toBe('APPROVED');
  await page.pause(); // 승인 재요청을 실행한 뒤 Resume. 단순 화면 새로고침만으로 대체하지 않는다.
  const after = await collect(page.request, process.env.TOSS_ORDER_NO!, process.env.TOSS_PAYMENT_NO!);
  await info.attach('duplicate-before-after', { body: JSON.stringify({ before, after }), contentType: 'application/json' });
  expect(after.rows).toEqual(before.rows);
});

// 계약_토스 실패 뒤 재시도 / pay_content.py 2-2 C·2-8 B: 같은 주문, 다른 시도 번호, 전 시도 실패 유지.
test('실패 뒤 새 결제 시도 재조회', async ({ page }, info) => {
  test.skip(process.env.TOSS_CASE !== 'retry', '전용 실패·재시도 실행 때만');
  await page.goto('/checkout');
  await page.pause(); // 테스트 결제 실패 처리 뒤 Resume.
  const orderNo = process.env.TOSS_ORDER_NO!;
  const oldNo = process.env.TOSS_PAYMENT_NO!;
  const nextNo = process.env.TOSS_RETRY_PAYMENT_NO!;
  expect(nextNo).not.toBe(oldNo);
  const failed = await collect(page.request, orderNo, oldNo);
  expect(failed.rows.find(r => r.kind === 'payment')!.status).toBe('FAILED');
  await page.pause(); // 같은 주문에서 새 결제 시도로 정상 결제한 뒤 Resume.
  const retry = await collect(page.request, orderNo, nextNo);
  const previous = await collect(page.request, orderNo, oldNo);
  await info.attach('retry-api-sql', { body: JSON.stringify({ failed, retry, previous }), contentType: 'application/json' });
  expect(retry.rows.find(r => r.kind === 'payment')!.status).toBe('APPROVED');
  expect(previous.rows.find(r => r.kind === 'payment')!.status).toBe('FAILED');
  expect(Number(previous.rows.find(r => r.kind === 'payment')!.approved)).toBe(0);
});
