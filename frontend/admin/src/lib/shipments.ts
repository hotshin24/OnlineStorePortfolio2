import { adminCall } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";
import type { Row } from "./orders";

// 관리자 출고 API (관리자 04, 조회 구현 IM-315~IM-320, 창고 작업 IM-62~IM-70·IM-81~IM-84·IM-101~IM-113·IM-126~IM-138).
// 목록·상세·가림 해제는 열람 사유 머리글이 필요하고(받는 사람 이름), 창고 작업 API는 담당 창고 범위만 서버가 본다.

export type Page = { page: number; size: number; totalCnt: number; items: Row[]; condition: string };

export type ShipmentDetail = {
  request: Row;
  items: Row[];
  shipments: Row[];
  waybills: Row[];
  waybillItems: Row[];
  statusHists: Row[];
};

export type ShipmentUnmasked = {
  shipmentRequestId: number;
  groups: string[];
  recipients: {
    shipmentNo: string | null;
    recipientContact?: { recipientNm: string; recipientMobilePhone: string | null };
    deliveryAddress?: { postalCode: string; roadAddr: string; lotNumberAddr: string | null; detailAddress: string | null; entranceAccess: string | null; deliveryRequest: string | null };
  }[];
};

/** 목록 검색 조건 (주소 ?… 와 같은 이름, 백엔드 조건 IM-578 A 포함) */
export const SHIPMENT_KEYS = [
  "from", "to", "status", "warehouseId", "orderNo", "shipmentNo", "trackingNo", "reason", "serviceType",
  "holdOnly", "openOnly", "overdue", "dueSoon", "shortageOnly", "sort", "page", "size",
] as const;

export function fetchShipments(params: URLSearchParams, reason: AccessReason): Promise<Page> {
  return adminCall(`/api/admin/shipments?${params}`, { headers: reasonHeaders(reason) });
}

export function fetchShipment(id: string, reason: AccessReason): Promise<ShipmentDetail> {
  return adminCall(`/api/admin/shipments/${encodeURIComponent(id)}`, { headers: reasonHeaders(reason) });
}

export function unmaskShipment(id: string, groups: string[], reason: AccessReason): Promise<ShipmentUnmasked> {
  return adminCall(`/api/admin/shipments/${encodeURIComponent(id)}/unmask`, { method: "POST", headers: reasonHeaders(reason), body: JSON.stringify({ groups }) });
}

/** 막힌 처리: 서버가 409 대신 done=false와 사유를 돌려줌 (작업 지시·출발 확정 등, IM-62 B) */
export type WorkResult = { done: boolean; blockedReasonCd: string | null; message: string | null };

export function releaseRequest(id: number): Promise<WorkResult> {
  return adminCall(`/api/admin/shipment-requests/${id}/release`, { method: "POST" });
}

export function createShipment(shipmentRequestIds: number[]): Promise<{ shipmentId: number; shipmentNo: string; shipmentStatusCd: string }> {
  return adminCall(`/api/admin/shipments`, { method: "POST", body: JSON.stringify({ shipmentRequestIds }) });
}

export function issueWaybill(shipmentId: number, lines: { shipmentRequestItemId: number; qty: number }[], boxSizeCd: string): Promise<{ waybillId: number; trackingNo: string }> {
  return adminCall(`/api/admin/shipments/${shipmentId}/waybills`, { method: "POST", body: JSON.stringify({ lines, boxSizeCd }) });
}

export function verifyPack(waybillId: number, methodCd: string): Promise<void> {
  return adminCall(`/api/admin/waybills/${waybillId}/pack-verification`, { method: "POST", body: JSON.stringify({ methodCd }) });
}

export function dispatchShipment(shipmentId: number): Promise<WorkResult> {
  return adminCall(`/api/admin/shipments/${shipmentId}/dispatch`, { method: "POST" });
}

export type ShortageResult = { done: boolean; blockedReasonCd: string | null; shortageKey: string | null; requestStatusCd: string | null; refundRequestId: number | null };

export function reportPickShortage(itemId: number, qty: number, noticeNo: string): Promise<ShortageResult> {
  return adminCall(`/api/admin/shipment-request-items/${itemId}/pick-shortage`, { method: "POST", body: JSON.stringify({ qty, noticeNo }) });
}

export type CompletionResult = { done: boolean; blockedReasonCd: string | null; waybillStatusCd: string | null; shipmentStatusCd: string | null };

export function markDelivered(waybillId: number, deliveredAt: string, basisDesc: string): Promise<CompletionResult> {
  return adminCall(`/api/admin/waybills/${waybillId}/delivery`, { method: "POST", body: JSON.stringify({ deliveredAt, basisDesc }) });
}

export function revertDelivered(waybillId: number, reasonDesc: string): Promise<CompletionResult> {
  return adminCall(`/api/admin/waybills/${waybillId}/delivery-revert`, { method: "POST", body: JSON.stringify({ reasonDesc }) });
}

export type ShortageLine = { shipmentRequestItemId: number; shortageQty: number; shortageCauseCd: string; damagedQty: number; damageCauseCd: string | null };

export function confirmShortage(waybillId: number, lines: ShortageLine[], basisDesc: string): Promise<{ manualCheckFlagged: boolean }> {
  return adminCall(`/api/admin/waybills/${waybillId}/shortage-confirmation`, { method: "POST", body: JSON.stringify({ lines, basisDesc }) });
}

export function requestMissingReship(waybillId: number, lines: { shipmentRequestItemId: number; qty: number }[]): Promise<{ shipmentRequestId: number; shipmentRequestStatusCd: string }> {
  return adminCall(`/api/admin/waybills/${waybillId}/missing-reshipments`, { method: "POST", body: JSON.stringify({ lines }) });
}

/** 요청 상품 이름 (IM-579 A): 품번 상품명 · 컬러 / 사이즈 */
export function itemName(i: Row | undefined): string {
  if (!i) return "-";
  if (!i.STYLE_NM) return i.FREEBIE_ITEM_ID ? `사은품 ${i.FREEBIE_ITEM_ID}` : `SKU ${i.SKU_ID ?? "-"}`;
  return `${i.STYLE_NM} · ${i.COLOR_DISPLAY_NM ?? "-"} / ${i.SIZE_NM ?? "-"}`;
}

/** 아직 박스에 담지 않은 수량 = 요청 − 담음 − 결품 − 취소 */
export function toPack(i: Row): number {
  return Math.max(0, Number(i.REQUEST_QTY ?? 0) - Number(i.PACKED_TOTAL_QTY ?? 0) - Number(i.OUT_OF_STOCK_QTY ?? 0) - Number(i.CANCELED_QTY ?? 0));
}

