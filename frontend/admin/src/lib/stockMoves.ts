import { adminCall } from "./api";
import type { Me } from "./session";
import type { Row } from "./orders";

// 관리자 창고 이동·세트 풀기·되묶기 API (관리자 06, 처리 IM-277~IM-292, 조회 IM-589 A~IM-591 A). 개인정보가 없어 열람 사유 머리글이 없다.

export type MovePage = { page: number; size: number; totalCnt: number; items: Row[] };

export const TRANSFER_KEYS = [
  "status", "fromWarehouseId", "toWarehouseId", "plannedFrom", "plannedTo", "styleNo", "skuNo", "overdue", "decisionPending", "lossPending", "page", "size",
] as const;

export function fetchTransfers(p: URLSearchParams): Promise<MovePage> {
  return adminCall(`/api/admin/stock-transfers?${p}`);
}

export type TransferDetail = { transfer: Row; commitments: Row[]; ledgers: Row[] };

export function fetchTransfer(id: string): Promise<TransferDetail> {
  return adminCall(`/api/admin/stock-transfers/${encodeURIComponent(id)}`);
}

/** 처리 응답의 이동 (화면은 번호만 쓰고 나머지는 상세를 다시 읽는다) */
type TransferView = { inboundPlanId: number };

function post<T>(path: string, body?: unknown, key?: string): Promise<T> {
  return adminCall(path, { method: "POST", body: body === undefined ? undefined : JSON.stringify(body), headers: key ? { "Idempotency-Key": key } : undefined });
}

export function registerTransfer(b: { skuId: number; fromWarehouseId: number; toWarehouseId: number; plannedQty: number; plannedDt: string }): Promise<TransferView> {
  return post("/api/admin/stock-transfers", b);
}

export function editTransfer(id: number, b: { plannedQty: number; plannedDt: string; delayReasonCd: string | null; rowVer: number }): Promise<TransferView> {
  return adminCall(`/api/admin/stock-transfers/${id}`, { method: "PATCH", body: JSON.stringify(b) });
}

export type QtyItem = { qty: number };

export function dispatchTransfer(id: number, shippedQty: number): Promise<{ moved: QtyItem[] }> {
  return post(`/api/admin/stock-transfers/${id}/dispatch`, { shippedQty });
}

export function arriveTransfer(id: number, goodQty: number, defectiveQty: number, key: string): Promise<{ transfer: { inspectionPendingQty?: number }; converted: QtyItem[]; shortages: QtyItem[] }> {
  return post(`/api/admin/stock-transfers/${id}/arrivals`, { goodQty, defectiveQty }, key);
}

export type ShortageItem = QtyItem & { orderItemId: number; stockCommitmentId: number };
export type ShortagePreview = { heldQty: number; cancelQty: number; cancels: ShortageItem[]; converts: ShortageItem[] };

/** 취소를 확정하거나(closing=false) 접수를 닫으면(true) 취소될 주문. 저장하지 않는다 (STB-109) */
export function fetchShortagePreview(id: number, closing: boolean): Promise<ShortagePreview> {
  return adminCall(`/api/admin/stock-transfers/${id}/shortage-preview?closing=${closing}`);
}

/** 취소 확정. cancelQty는 화면에서 본 수량이고 지금과 다르면 409 */
export function confirmShortage(id: number, cancelQty: number, reason: string): Promise<{ converted: QtyItem[]; shortages: QtyItem[] }> {
  return post(`/api/admin/stock-transfers/${id}/shortage-confirmation`, { cancelQty, reason });
}

export function closeTransfer(id: number, cancelQty: number): Promise<{ converted: QtyItem[]; shortages: QtyItem[] }> {
  return post(`/api/admin/stock-transfers/${id}/close`, cancelQty > 0 ? { cancelQty } : undefined);
}

export function settleTransferLoss(id: number, reasonCn: string, requestedByAdminUserId: number | null): Promise<{ stockExceptionId: number }> {
  return post(`/api/admin/stock-transfers/${id}/loss-settlement`, { reasonCn, requestedByAdminUserId });
}

/** "3건 5장" */
export function countQty(list: QtyItem[]): string {
  return `${list.length}건 ${list.reduce((a, x) => a + x.qty, 0)}장`;
}

/** 담당 창고인지 (-1은 전체 담당). 최종 판단은 서버 */
export function inScope(me: Me | undefined, warehouseId: unknown): boolean {
  return !!me && (me.warehouseScopes.includes(-1) || me.warehouseScopes.includes(Number(warehouseId)));
}

// ---------------------------------------------------------------- 세트

export type SetInfo = { set: Row; components: Row[]; maxBreakdownQty: number; maxAssemblyQty: number; problem: string | null };
export type SetKind = "BREAKDOWN" | "ASSEMBLY";

export function fetchSetSkus(): Promise<Row[]> {
  return adminCall("/api/admin/stocks/set-skus");
}

export function fetchSetInfo(skuId: string, warehouseId: string): Promise<SetInfo> {
  return adminCall(`/api/admin/stocks/set-skus/${encodeURIComponent(skuId)}?warehouseId=${encodeURIComponent(warehouseId)}`);
}

export function convertSet(kind: SetKind, b: { setSkuId: number; warehouseId: number; setQty: number }, key: string): Promise<{ requestKey: string }> {
  return post(`/api/admin/stocks/${kind === "BREAKDOWN" ? "set-breakdowns" : "set-assemblies"}`, b, key);
}

export function correctSet(requestKey: string, setQty: number, reasonCn: string): Promise<{ afterSetQty: number }> {
  return post(`/api/admin/stocks/set-conversions/${encodeURIComponent(requestKey)}/correction`, { setQty, reasonCn });
}

export const CONVERSION_KEYS = ["warehouseId", "kind", "skuNo", "from", "to", "page", "size"] as const;

export function fetchConversions(p: URLSearchParams): Promise<MovePage> {
  return adminCall(`/api/admin/stocks/set-conversions?${p}`);
}

/** 도착 수량 정정 (재고 IC-474 A, 구현 IM-895 A): 도착 원장 1행을 올바른 양품·불량으로, 수량 정리 전만, 도착 창고 담당. 사유 1~334자 */
export function correctArrival(id: number, ledgerId: number, goodQty: number, defectiveQty: number, reason: string): Promise<{ normalDelta: number; defectiveDelta: number }> {
  return adminCall(`/api/admin/stock-transfers/${id}/arrival-corrections`, { method: "POST", body: JSON.stringify({ ledgerId, goodQty, defectiveQty, reason }) });
}
