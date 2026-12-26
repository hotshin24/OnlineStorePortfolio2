import { existsSync } from "node:fs";
import { request, type APIRequestContext } from "@playwright/test";
import { ADMIN_PASSWORD, ADMIN_STATE, BACKEND, MD_STATE, QA_STATE, SECOND_STATE } from "./env";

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

/** 고정 계정의 용도. SUPER_ADMIN을 무권한 검사에 재사용하지 않는다. */
export const ADMIN_PERSONAS: Record<string, { superAdmin: boolean; required?: string[]; forbidden?: string[] }> = {
  "admin.root": { superAdmin: true },
  "admin.second": { superAdmin: true },
  "plan.lee": { superAdmin: false, forbidden: ["CLM_INQUIRY:READ", "PRM_REVIEW:APPROVE"] },
  "md.kim": { superAdmin: false, required: ["PRD_STYLE:WRITE", "CLM_INQUIRY:READ"] },
  "wh.ich": { superAdmin: false, required: ["INV_STOCK:READ"] },
  "qa.park": { superAdmin: false },
};
export function assertAdminPersona(loginId: string, me: { loginId: string; superAdmin: boolean; permissions: string[] }): void {
  const expected = ADMIN_PERSONAS[loginId];
  if (me.loginId !== loginId) throw new Error(`시험 세션 계정 불일치 ${loginId}`);
  if (!expected) return;
  if (me.superAdmin !== expected.superAdmin ||
      expected.required?.some(p => !me.permissions.includes(p)) ||
      expected.forbidden?.some(p => me.permissions.includes(p)))
    throw new Error(`시험 세션 권한 불일치 ${loginId}`);
}

export class Admin {
  private constructor(private ctx: APIRequestContext) {}

  static async open(state: string = ADMIN_STATE): Promise<Admin> {
    return new Admin(await request.newContext({ storageState: state }));
  }

  /** 저장해 둔 두 세션이 아닌 다른 관리자로: 권한이 없는 사람을 서버가 막는지 볼 때.
   * 인증번호는 60초에 한 번만 보낼 수 있어(SY-17 A), 한 번 로그인한 세션을 파일에 두고 브라우저 셋이 나눠 쓴다 */
  static async as(loginId: string): Promise<Admin> {
    // 전역 준비와 같은 파일을 써야 MFA 재전송 제한·세션 교체가 다른 시험을 깨지 않는다.
    const shared: Record<string, string> = { "admin.root": ADMIN_STATE, "md.kim": MD_STATE, "qa.park": QA_STATE, "admin.second": SECOND_STATE };
    const file = shared[loginId] ?? ADMIN_STATE.replace(/[^/]+$/, `as-${loginId}.json`);
    for (let i = 0; ; i++) {
      if (existsSync(file)) {
        const ctx = await request.newContext({ storageState: file });
        const me = await ctx.get(`${BACKEND}/api/admin/me`);
        if (me.ok()) {
          try { assertAdminPersona(loginId, await me.json()); } catch (e) { await ctx.dispose(); throw e; }
          return new Admin(ctx);
        }
        await ctx.dispose();
      }
      const ctx = await request.newContext();
      try {
        await adminLogin(ctx, loginId, ADMIN_PASSWORD);
        const me = await ctx.get(`${BACKEND}/api/admin/me`);
        if (!me.ok()) throw new Error(`시험 관리자 확인 실패 ${loginId}: ${me.status()}`);
        assertAdminPersona(loginId, await me.json());
        await ctx.storageState({ path: file });
        return new Admin(ctx);
      } catch (e) {
        await ctx.dispose();
        if (i >= 14 || !String(e).includes("VERIFICATION_TOO_SOON")) throw e;
        await new Promise((x) => setTimeout(x, 5000));
      }
    }
  }

  async close() {
    await this.ctx.dispose();
  }

  async call<T>(method: "GET" | "POST" | "PUT" | "DELETE", path: string, data?: unknown, headers: Record<string, string> = {}): Promise<T> {
    const r = await this.ctx.fetch(`${BACKEND}${path}`, { method, data, headers: { ...(method === "GET" ? {} : await csrf(this.ctx)), ...headers } });
    if (!r.ok()) throw new Error(`${method} ${path}: ${r.status()} ${await r.text()}`);
    return (r.status() === 204 ? undefined : await r.json()) as T;
  }

  async upload<T>(path: string, multipart: Record<string, string | { name: string; mimeType: string; buffer: Buffer }>): Promise<T> {
    const r = await this.ctx.post(`${BACKEND}${path}`, { multipart, headers: await csrf(this.ctx) });
    if (!r.ok()) throw new Error(`POST ${path}: ${r.status()} ${await r.text()}`);
    return (r.status() === 204 ? undefined : await r.json()) as T;
  }

  readonly reason = { "X-Access-Reason": "ORDER_DELIVERY" };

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
    if (v.attr1Val !== value) await this.call("PUT", `/api/admin/codes/policies/${v.codeId}`, { value, rowVer: v.rowVer, reason: "자동 시험 준비" });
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

  /**
   * 작업 지시 → 출고 생성 → 송장·포장 확인 → 출발 확정.
   * perUnit이면 상품 1개마다 박스 하나 (여러 박스 출고: 부분 배송·박스 하나만 무효 시험용)
   */
  async ship(orderNo: string, opt: { perUnit?: boolean; firstOnly?: boolean } = {}): Promise<void> {
    await this.issueContract(orderNo);
    const req = await this.requestIdOf(orderNo);
    const rel = await this.call<{ done: boolean; blockedReasonCd: string }>("POST", `/api/admin/shipment-requests/${req}/release`);
    if (!rel.done) throw new Error(`작업 지시 막힘 ${rel.blockedReasonCd}`);
    const s = await this.call<{ shipmentId: number }>("POST", "/api/admin/shipments", { shipmentRequestIds: [req] });
    const d = await this.call<{ items: { SHIPMENT_REQUEST_ITEM_ID: number; REQUEST_QTY: number; BUNDLE_DELIVERY_YN: string; FREEBIE_ITEM_ID?: number | null; TARGET_TYPE_CD?: string; ROW_VER: number }[] }>(
      "GET", `/api/admin/shipments/${req}`, undefined, this.reason);
    const gifts = d.items.filter(it => it.FREEBIE_ITEM_ID != null || it.TARGET_TYPE_CD === "FREEBIE");
    const products = d.items.filter(it => !gifts.includes(it));
    let firstBox = true;
    for (const it of opt.firstOnly ? products.slice(0, 1) : products) {   // firstOnly: 첫 상품만 출고 (나눠 배송)
      const boxes = opt.perUnit ? Array<number>(it.REQUEST_QTY).fill(1) : [it.REQUEST_QTY];
      for (const [n, qty] of boxes.entries()) {
        const packedGifts = firstBox ? gifts : [];
        const w = await this.call<{ waybillId: number }>("POST", `/api/admin/shipments/${s.shipmentId}/waybills`, {
          lines: [{ shipmentRequestItemId: it.SHIPMENT_REQUEST_ITEM_ID, qty, rowVer: it.ROW_VER + n },
            ...packedGifts.map(g => ({ shipmentRequestItemId: g.SHIPMENT_REQUEST_ITEM_ID, qty: g.REQUEST_QTY, rowVer: g.ROW_VER }))], boxSizeCd: "MEDIUM",
        });
        await this.call("POST", `/api/admin/waybills/${w.waybillId}/pack-verification`, { methodCd: packedGifts.length ? "MANUAL_COUNT" : "BARCODE_SCAN" });
        firstBox = false;
      }
    }
    const r = await this.call<{ done: boolean; blockedReasonCd: string }>("POST", `/api/admin/shipments/${s.shipmentId}/dispatch`);
    if (!r.done) throw new Error(`출발 막힘 ${r.blockedReasonCd}`);
  }

  /** 출고 요청의 운송장 (송장 취소 포함, ID 순) */
  async waybillsOf(orderNo: string): Promise<{ SHIPMENT_WAYBILL_ID: number; SHIPMENT_WAYBILL_STATUS_CD: string; TRACKING_NO: string }[]> {
    const d = await this.call<{ waybills: { SHIPMENT_WAYBILL_ID: number; SHIPMENT_WAYBILL_STATUS_CD: string; TRACKING_NO: string }[] }>(
      "GET", `/api/admin/shipments/${await this.requestIdOf(orderNo)}`, undefined, this.reason);
    return [...d.waybills].sort((x, y) => x.SHIPMENT_WAYBILL_ID - y.SHIPMENT_WAYBILL_ID);
  }

  /** 출고된 주문의 운송장을 배송 완료로 (only를 주면 그 운송장만) */
  async deliver(orderNo: string, only?: number[]): Promise<void> {
    const req = await this.requestIdOf(orderNo);
    const d = await this.call<{ waybills: { SHIPMENT_WAYBILL_ID: number; SHIPMENT_WAYBILL_STATUS_CD: string }[] }>("GET", `/api/admin/shipments/${req}`, undefined, this.reason);
    await new Promise((x) => setTimeout(x, 1100));   // 배송 완료 일시는 초까지라 같은 초에 출발한 출고보다 앞설 수 있음
    const now = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19);   // 한국 시각 (초까지)
    for (const w of d.waybills.filter((x) => x.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_CANCELED" && (!only || only.includes(x.SHIPMENT_WAYBILL_ID)))) {
      await this.call("POST", `/api/admin/waybills/${w.SHIPMENT_WAYBILL_ID}/delivery`, { deliveredAt: now, basisDesc: "화면 테스트 배송 완료" });
    }
  }

  /**
   * 테스트가 쓸 재고 행 고르기 (3단계): 세 브라우저가 같은 행을 건드리지 않게 slot(테스트 번호 × 3 + 브라우저 번호)마다 다른 행.
   * 조건: 그 창고, 단품, 주문에 잡힌 수량 0, 정상 수량 minNormal 이상(minNormal 0이면 정상·불량 모두 0인 행, 원장이 없는지는 화면이 알려 줌).
   */
  async pickStock(slot: number, opt: { warehouseId?: number; minNormal?: number } = {}): Promise<StockRow> {
    const p = await this.call<{ items: StockRow[] }>("GET", `/api/admin/stocks?warehouseId=${opt.warehouseId ?? 1}&size=500`);
    // 앞 250행만 (주문 테스트는 뒤쪽 행의 SKU를 사서, 주문이 잡은 수량이 이 후보 순서를 바꾸지 않게)
    const pool = p.items.slice(0, 250).filter((r) => r.STYLE_COMPOSITION_TYPE_CD === "SINGLE" && r.RESERVED_QTY === 0 && r.ALLOCATED_QTY === 0
      && r.HOLD_QTY === 0 && (opt.minNormal === 0 ? r.NORMAL_QTY === 0 && r.DEFECTIVE_QTY === 0 : r.NORMAL_QTY >= (opt.minNormal ?? 3)));
    if (pool.length <= slot) throw new Error(`재고 행 모자람 slot ${slot}, 후보 ${pool.length}`);
    return pool[slot];
  }
}

/** 주문 테스트가 살 SKU 후보: 이천 재고 목록 뒤쪽(251행부터)에서 판매 중·판매 가능 5개 이상, 섞어서 */
export async function orderSkuCandidates(a: Admin): Promise<number[]> {
  const p = await a.call<{ items: (StockRow & { AVAILABLE_QTY: number; SKU_SALE_STATUS_CD: string })[] }>("GET", "/api/admin/stocks?warehouseId=1&size=500");
  const ids = p.items.slice(250).filter((r) => r.STYLE_COMPOSITION_TYPE_CD === "SINGLE" && r.SKU_SALE_STATUS_CD === "ON_SALE" && r.AVAILABLE_QTY >= 5).map((r) => r.SKU_ID);
  for (let i = ids.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [ids[i], ids[j]] = [ids[j], ids[i]]; }
  return ids;
}

export type StockRow = {
  STOCK_ID: number; WAREHOUSE_ID: number; SKU_ID: number; SKU_NO: string; STYLE_NO: string; STYLE_NM: string;
  STYLE_COMPOSITION_TYPE_CD: string; NORMAL_QTY: number; RESERVED_QTY: number; ALLOCATED_QTY: number; HOLD_QTY: number; DEFECTIVE_QTY: number;
};

/** 브라우저 번호 (slot 나누기용) */
export const browserNo = (name: string) => ({ chromium: 0, firefox: 1, webkit: 2 } as Record<string, number>)[name] ?? 0;


/**
 * 테스트가 쓸 판매 중 스타일 고르기 (4단계): 승인·판매 중이고 데모 사례(특가·수정 검수)가 아닌 스타일을 ID 순으로 놓고 slot번째.
 * slot은 테스트 번호 × 3 + 브라우저 번호라 세 브라우저·테스트가 같은 스타일을 건드리지 않는다.
 */
export async function pickStyle(a: Admin, slot: number): Promise<StyleRow> {
  const p = await a.call<{ items: StyleRow[] }>("GET", "/api/admin/styles?saleStatus=ON_SALE&size=100");
  const skip = new Set(["MW26FWKN101", "MW26FWKN103", "MW26FWCT101", "MW26FWJK104"]);   // 데모 가격 예약·수정 검수 사례 (DemoProducts)
  const pool = p.items.filter((s) => s.REGISTRATION_STATUS_CD === "APPROVED" && !skip.has(s.STYLE_NO)).sort((x, y) => x.STYLE_ID - y.STYLE_ID);
  if (pool.length <= slot) throw new Error(`스타일 모자람 slot ${slot}, 후보 ${pool.length}`);
  return pool[slot];
}

export type StyleRow = {
  STYLE_ID: number; STYLE_NO: string; STYLE_NM: string; REGISTRATION_STATUS_CD: string; SALE_STATUS_CD: string;
  LIST_PRICE_AMT: number; CURRENT_SALE_PRICE_AMT: number; ROW_VER: number;
};
