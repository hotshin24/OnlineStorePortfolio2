import { request, type APIRequestContext } from "@playwright/test";
import { ADMIN_STATE, BACKEND } from "./env";

// 관리자 API로 데이터 만들기 (IM-849 A): 화면에서 시험하지 않는 앞 단계(출고·배송 완료 등)를 백엔드에 바로 부른다.

export async function adminLogin(ctx: APIRequestContext, loginId: string, password: string): Promise<void> {
  const r = await ctx.post(`${BACKEND}/api/admin/auth/login`, { data: { loginId, password } });
  if (!r.ok()) throw new Error(`관리자 로그인 ${loginId}: ${r.status()} ${await r.text()}`);
  // 가짜 문자 업체가 번호를 늦게 기록할 수 있어 잠깐 기다렸다가 데모 번호를 읽음
  let code = "";
  for (let i = 0; i < 20 && !code; i++) {
    await new Promise((x) => setTimeout(x, 300));
    const c = await ctx.get(`${BACKEND}/api/admin/auth/mfa/demo-code`);
    if (c.ok()) code = (await c.json()).code ?? "";
  }
  const m = await ctx.post(`${BACKEND}/api/admin/auth/mfa`, { data: { code }, headers: await csrf(ctx) });
  if (!m.ok()) throw new Error(`2차 인증 ${loginId}: ${m.status()} ${await m.text()}`);
}

async function csrf(ctx: APIRequestContext): Promise<Record<string, string>> {
  const state = await ctx.storageState();
  const c = state.cookies.find((x) => x.name === "SHOP_ADMIN_CSRF");
  return c ? { "X-CSRF-Token": decodeURIComponent(c.value) } : {};
}

export class Admin {
  private constructor(private ctx: APIRequestContext) {}

  static async open(): Promise<Admin> {
    return new Admin(await request.newContext({ storageState: ADMIN_STATE }));
  }

  async close() {
    await this.ctx.dispose();
  }

  async call<T>(method: "GET" | "POST" | "PUT", path: string, data?: unknown, headers: Record<string, string> = {}): Promise<T> {
    const r = await this.ctx.fetch(`${BACKEND}${path}`, { method, data, headers: { ...(method === "GET" ? {} : await csrf(this.ctx)), ...headers } });
    if (!r.ok()) throw new Error(`${method} ${path}: ${r.status()} ${await r.text()}`);
    return (r.status() === 204 ? undefined : await r.json()) as T;
  }

  private reason = { "X-Access-Reason": "ORDER_DELIVERY" };

  /** 주문의 출고 요청 ID (출고 목록을 주문번호로) */
  async requestIdOf(orderNo: string): Promise<number> {
    const p = await this.call<{ items: { SHIPMENT_REQUEST_ID: number }[] }>("GET", `/api/admin/shipments?orderNo=${orderNo}`, undefined, this.reason);
    if (!p.items.length) throw new Error(`출고 요청 없음 ${orderNo}`);
    return p.items[0].SHIPMENT_REQUEST_ID;
  }

  /** 정책값 바꾸기 (공통코드 관리자 API, 화면에서 고칠 수 있는 값만) */
  async setPolicy(groupCd: string, codeCd: string, value: string): Promise<void> {
    const g = await this.call<{ values: { codeId: number; codeCd: string; rowVer: number; attr1Val: string | null }[] }>("GET", `/api/admin/codes/groups/${groupCd}`);
    const v = g.values.find((x) => x.codeCd === codeCd);
    if (!v) throw new Error(`정책 키 없음 ${groupCd}.${codeCd}`);
    if (v.attr1Val !== value) await this.call("PUT", `/api/admin/codes/policies/${v.codeId}`, { value, rowVer: v.rowVer });
  }

  /** 배치 작업 수동 실행 (실행 중이면 잠깐 기다렸다 다시) */
  async runJob(jobCd: string): Promise<void> {
    for (let i = 0; i < 20; i++) {
      const r = await this.ctx.fetch(`${BACKEND}/api/admin/batch-jobs/${jobCd}/runs`, { method: "POST", data: {}, headers: await csrf(this.ctx) });
      if (r.ok()) return;
      const body = await r.text();
      if (!body.includes("BATCH_JOB_RUNNING") && !body.includes("BATCH_QUEUE")) throw new Error(`배치 ${jobCd}: ${r.status()} ${body}`);
      await new Promise((x) => setTimeout(x, 500));
    }
  }

  /**
   * 계약 서면 교부까지 (작업 지시의 조건, IM-230 A): 정기 배치가 꺼져 있어 발송·결과 조회 작업을 손으로 돌린다.
   * 결과 조회는 발송 뒤 정책값 RESULT_INQUIRY_WAIT(테스트 DB는 전역 준비가 1분으로) 뒤에만 결과를 묻는다.
   */
  async issueContract(orderNo: string): Promise<void> {
    await this.runJob("SYS_NOTIFICATION_SEND");
    for (let i = 0; i < 30; i++) {
      const d = await this.call<Record<string, unknown>>("GET", `/api/admin/orders/${orderNo}`, undefined, this.reason);
      if (JSON.stringify(d).includes('"CONTRACT_DOCUMENT_ISSUED_AT":"')) return;
      await new Promise((x) => setTimeout(x, 5000));
      await this.runJob("SYS_NOTIFICATION_SEND");
      await this.runJob("SYS_NOTIFICATION_RESULT_INQUIRY");
    }
    throw new Error(`계약 서면이 교부되지 않음 ${orderNo}`);
  }

  /** 작업 지시 → 출고 생성 → 한 박스 송장·포장 확인 → 출발 확정 */
  async ship(orderNo: string): Promise<void> {
    await this.issueContract(orderNo);
    const req = await this.requestIdOf(orderNo);
    const rel = await this.call<{ done: boolean; blockedReasonCd: string }>("POST", `/api/admin/shipment-requests/${req}/release`);
    if (!rel.done) throw new Error(`작업 지시 막힘 ${rel.blockedReasonCd}`);
    const s = await this.call<{ shipmentId: number }>("POST", "/api/admin/shipments", { shipmentRequestIds: [req] });
    const d = await this.call<{ items: { SHIPMENT_REQUEST_ITEM_ID: number; REQUEST_QTY: number; BUNDLE_DELIVERY_YN: string }[] }>(
      "GET", `/api/admin/shipments/${req}`, undefined, this.reason);
    for (const it of d.items) {
      const w = await this.call<{ waybillId: number }>("POST", `/api/admin/shipments/${s.shipmentId}/waybills`, {
        lines: [{ shipmentRequestItemId: it.SHIPMENT_REQUEST_ITEM_ID, qty: it.REQUEST_QTY }], boxSizeCd: "MEDIUM",
      });
      await this.call("POST", `/api/admin/waybills/${w.waybillId}/pack-verification`, { methodCd: "BARCODE_SCAN" });
    }
    const r = await this.call<{ done: boolean; blockedReasonCd: string }>("POST", `/api/admin/shipments/${s.shipmentId}/dispatch`);
    if (!r.done) throw new Error(`출발 막힘 ${r.blockedReasonCd}`);
  }

  /** 출고된 주문의 운송장을 모두 배송 완료로 */
  async deliver(orderNo: string): Promise<void> {
    const req = await this.requestIdOf(orderNo);
    const d = await this.call<{ waybills: { WAYBILL_ID: number; WAYBILL_STATUS_CD: string }[] }>("GET", `/api/admin/shipments/${req}`, undefined, this.reason);
    await new Promise((x) => setTimeout(x, 1100));   // 배송 완료 일시는 초까지라 같은 초에 출발한 출고보다 앞설 수 있음
    const now = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19);   // 한국 시각 (초까지)
    for (const w of d.waybills.filter((x) => x.WAYBILL_STATUS_CD !== "INVOICE_CANCELED")) {
      await this.call("POST", `/api/admin/waybills/${w.WAYBILL_ID}/delivery`, { deliveredAt: now, basisDesc: "화면 테스트 배송 완료" });
    }
  }
}
