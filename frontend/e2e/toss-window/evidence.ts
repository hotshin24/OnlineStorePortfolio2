import { spawn } from 'node:child_process';
import { strict as assert } from 'node:assert';
import type { APIRequestContext } from '@playwright/test';

type Row = Record<string, string | number | null>;
const required = (key: string) => {
  const value = process.env[key];
  if (!value) throw new Error(`${key} 필요 (값은 로그에 남기지 않음)`);
  return value;
};

// C34-027: 고정 SELECT만 사용. mysql 설정/로그인 파일을 읽지 않고 실행 프로세스 환경만 사용.
async function sql(query: string): Promise<Row[]> {
  const args = ['--no-defaults', '--no-login-paths', '--batch', '--raw', '--skip-column-names',
    '--connect-timeout=10', '--host', required('TOSS_SQL_HOST'), '--port', required('TOSS_SQL_PORT'),
    '--user', required('TOSS_SQL_USER'), '--database', required('TOSS_SQL_DATABASE')];
  return new Promise((resolve, reject) => {
    const child = spawn('mysql', args, { env: process.env, stdio: ['pipe', 'pipe', 'pipe'] });
    let out = ''; let bytes = 0;
    const timer = setTimeout(() => { child.kill(); reject(new Error('SQL 조회 시간 초과: 환경 분류')); }, 20_000);
    child.stdout.on('data', (chunk: Buffer) => {
      bytes += chunk.length;
      if (bytes > 2_000_000) { child.kill(); reject(new Error('전용 자료 범위 초과')); }
      else out += chunk.toString();
    });
    // 인증/연결 오류에 주소·사용자·비밀이 섞일 수 있어 원문 stderr는 보관하지 않는다.
    child.stderr.resume();
    child.on('error', () => { clearTimeout(timer); reject(new Error('mysql 실행 불가: 환경 분류')); });
    child.on('close', code => {
      clearTimeout(timer);
      if (code !== 0) return reject(new Error(`SQL 조회 종료 ${code}: 환경/스키마 확인 필요`));
      try { resolve(out.trim() ? out.trim().split('\n').map(line => JSON.parse(line) as Row) : []); }
      catch { reject(new Error('SQL JSON 결과 해석 실패')); }
    });
    child.stdin.end(`SET SESSION TRANSACTION ISOLATION LEVEL REPEATABLE READ;\nSTART TRANSACTION READ ONLY;\n${query}\nCOMMIT;\n`);
  });
}

export async function collect(request: APIRequestContext, orderNo: string, paymentNo: string) {
  assert.match(orderNo, /^[0-9]{8}-[2-9A-HJKMNP-Z]{6}$/);
  assert.match(paymentNo, /^[0-9]{8}-[2-9A-HJKMNP-Z]{6}[0-9]{3}$/);
  assert.equal(paymentNo.slice(0, 15), orderNo);
  const read = async (path: string) => {
    const response = await request.get(path, { maxRedirects: 0, timeout: 10_000 });
    assert.equal(response.status(), 200, '재조회 HTTP 200 필요: 권한/환경/제품 구분');
    return response.json() as Promise<Record<string, unknown>>;
  };
  const config = await read('/api/members/payments/pg-config');
  assert.equal(config.pg, 'TOSS_TEST', '별도 사이트 TOSS_TEST 필요');
  assert.match(String(config.clientKey), /^test_(ck|gck)_/);
  const apiPayment = await read(`/api/members/payments/${paymentNo}`);
  const apiOrder = await read(`/api/members/orders/${orderNo}`);
  const scope = `SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO='${orderNo}'`;
  const rows = await sql(`
SELECT JSON_OBJECT('kind','order','no',ORDER_NO,'status',ORDER_STATUS_CD) FROM ORD_ORDER WHERE ORDER_NO='${orderNo}';
SELECT JSON_OBJECT('kind','payment','no',p.PAYMENT_NO,'status',p.PAYMENT_STATUS_CD,
 'request',p.REQUEST_AMT,'approved',p.APPROVED_AMT,'canceled',p.PG_CANCELED_AMT,
 'outside',p.OUTSIDE_PG_REFUNDED_AMT,'pending',p.REFUND_PENDING_AMT,
 'refundStatus',p.PAYMENT_REFUND_STATUS_CD,'environment',x.PG_ENVIRONMENT_CD)
 FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING x ON x.PAYMENT_ID=p.PAYMENT_ID WHERE p.PAYMENT_NO='${paymentNo}';
SELECT JSON_OBJECT('kind','refund','status',r.PAYMENT_REFUND_PROCESS_STATUS_CD,'method',r.REFUND_METHOD_CD,
 'amount',r.REFUND_AMT,'supply',r.TAXABLE_SUPPLY_AMT,'vat',r.VAT_AMT,'taxFree',r.TAX_EXEMPT_AMT)
 FROM PAY_PAYMENT_REFUND r JOIN PAY_PAYMENT p ON p.PAYMENT_ID=r.PAYMENT_ID WHERE p.PAYMENT_NO='${paymentNo}' ORDER BY r.PAYMENT_REFUND_ID;
SELECT JSON_OBJECT('kind','stock','item',c.ORDER_ITEM_ID,'status',c.STOCK_COMMITMENT_STATUS_CD,
 'committed',c.COMMITTED_QTY,'shipped',c.SHIPPED_QTY,'released',c.RELEASED_QTY,'remaining',c.REMAINING_COMMITTED_QTY)
 FROM INV_STOCK_COMMITMENT c JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID=c.ORDER_ITEM_ID WHERE i.ORDER_ID IN (${scope}) ORDER BY c.STOCK_COMMITMENT_ID;
SELECT JSON_OBJECT('kind','revenue','count',COUNT(*),'net',COALESCE(SUM(NET_REVENUE_AMT),0))
 FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_NO='${orderNo}';
SELECT JSON_OBJECT('kind','settlement','count',COUNT(*),'amount',COALESCE(SUM(t.TRANSACTION_AMT),0))
 FROM SCM_SETTLEMENT_PG_TRANSACTION t JOIN PAY_PAYMENT p ON p.PAYMENT_ID=t.PAYMENT_ID WHERE p.PAYMENT_NO='${paymentNo}';`);
  const payments = rows.filter(r => r.kind === 'payment');
  const orders = rows.filter(r => r.kind === 'order');
  assert.equal(payments.length, 1, '결제 SQL 한 행 필요');
  assert.equal(orders.length, 1, '주문 SQL 한 행 필요');
  const payment = payments[0];
  assert.equal(payment.environment, 'PG_TEST');
  assert.equal(apiPayment.paymentNo, paymentNo);
  assert.equal(apiPayment.orderNo, orderNo);
  assert.equal(apiOrder.orderNo, orderNo);
  assert.equal(apiPayment.paymentStatusCd, payment.status);
  assert.equal(Number(apiPayment.requestAmt), Number(payment.request));
  assert.equal(Number(apiPayment.approvedAmt), Number(payment.approved));
  assert.equal(apiOrder.orderStatusCd, orders[0].status);
  // 정책 PYC 2-7 A·5-1 B·6-8 A: 완료 PG취소 합계 및 세금 분할, 잔액 상한.
  const refunds = rows.filter(r => r.kind === 'refund' && r.status === 'COMPLETED' && r.method === 'PG_CANCEL');
  assert.equal(refunds.reduce((sum, r) => sum + Number(r.amount), 0), Number(payment.canceled));
  for (const r of refunds) assert.equal(Number(r.amount), Number(r.supply) + Number(r.vat) + Number(r.taxFree));
  assert.ok(Number(payment.approved) >= Number(payment.canceled) + Number(payment.outside) + Number(payment.pending));
  // 원문 API/PG키/고객정보는 버리고 허용된 상태·금액·집계만 증거로 남긴다.
  return { at: new Date().toISOString(), orderNo, paymentNo, rows };
}
