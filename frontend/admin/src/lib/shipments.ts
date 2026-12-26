import type { FreebieResponse } from "./orderFreebies";
import { adminCall } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";
import type { Row } from "./orders";

// 관리자 출고 API (관리자 04, 조회 구현 IM-315~IM-320, 창고 작업 IM-62~IM-70·IM-81~IM-84·IM-101~IM-113·IM-126~IM-138).
// 목록·상세·가림 해제는 열람 사유 머리글이 필요하고(받는 사람 이름), 창고 작업 API는 담당 창고 범위만 서버가 본다.

export type Page = { page: number; size: number; totalCnt: number; items: Row[]; condition: string };

export type ShipmentDetail = FreebieResponse & {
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
  "holdOnly", "openOnly", "overdue", "dueSoon", "shortageOnly", "missingOpen", "cancelStalled", "dispatchStalled", "cutoffMissed", "sort", "page", "size",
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

export function issueWaybill(shipmentId: number, lines: { shipmentRequestItemId: number; qty: number; rowVer: number }[], boxSizeCd: string): Promise<{ waybillId: number; trackingNo: string }> {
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

export type CompletionResult = { done: boolean; blockedReasonCd: string | null; shipmentWaybillStatusCd: string | null; shipmentStatusCd: string | null };

export function markDelivered(waybillId: number, deliveredAt: string, basisDesc: string): Promise<CompletionResult> {
  return adminCall(`/api/admin/waybills/${waybillId}/delivery`, { method: "POST", body: JSON.stringify({ deliveredAt, basisDesc }) });
}

export function revertDelivered(waybillId: number, reasonDesc: string): Promise<CompletionResult> {
  return adminCall(`/api/admin/waybills/${waybillId}/delivery-revert`, { method: "POST", body: JSON.stringify({ reasonDesc }) });
}

export type ShortageLine = { shipmentRequestItemId: number; shortageQty: number; shortageCauseCd: string; confirmedDamagedQty: number; damageCauseCd: string | null };

export function confirmShortage(waybillId: number, lines: ShortageLine[], basisDesc: string): Promise<{ manualCheckFlagged: boolean }> {
  return adminCall(`/api/admin/waybills/${waybillId}/shortage-confirmation`, { method: "POST", body: JSON.stringify({ lines, basisDesc }) });
}

/** 못 받은 수량 가운데 환불도 재발송도 하지 않은 것 (STB-102). 재발송과 환불이 이 수량을 나눠 쓴다 */
export const shortageLeft = (l: Row) => Math.max(0, Number(l.CONFIRMED_SHORTAGE_QTY ?? 0) - Number(l.SHORTAGE_RESHIPMENT_REQUEST_QTY ?? 0) - Number(l.CANCELED_INSTEAD_OF_RESHIPMENT_QTY ?? 0));

/** maxQty: 다시 보낼 재고가 없어 바로 환불할 수 있는 수량. customerMaxQty: 고객이 환불을 요청했을 때의 최대 (재고가 있어도) */
export type MissingRefundQuote = {
  itemNm: string; colorNm: string; sizeNm: string;
  qty: number; maxQty: number; customerMaxQty: number; reshippableQty: number; refundAmt: number; deliveryFeeAmt: number; rowVer: number;
  /** 저장하면 만들어질 환불 요청 키. 수량을 비워 물으면 null */
  requestKey: string | null;
};

/** qty를 비우면 한도만 (금액 0) */
export function quoteMissingRefund(waybillId: number, itemId: number, qty?: number): Promise<MissingRefundQuote> {
  return adminCall(`/api/admin/waybills/${waybillId}/missing-refunds/quote?shipmentRequestItemId=${itemId}${qty === undefined ? "" : `&qty=${qty}`}`);
}

export type MissingRefundInput = {
  shipmentRequestItemId: number; qty: number; rowVer: number; expectedRefundAmt: number; requestKey: string; evidenceDesc: string;
  customerRequest: { receiptChannelCd: string; receivedAt: string; reasonDesc: string } | null;
};

export function requestMissingRefund(waybillId: number, b: MissingRefundInput): Promise<{ refundRequestId: number | null; refundAmt: number; deliveryFeeAmt: number }> {
  return adminCall(`/api/admin/waybills/${waybillId}/missing-refunds`, { method: "POST", body: JSON.stringify(b) });
}

export function requestMissingReship(waybillId: number, lines: { shipmentRequestItemId: number; qty: number; rowVer: number }[]): Promise<{ shipmentRequestId: number; shipmentRequestStatusCd: string }> {
  return adminCall(`/api/admin/waybills/${waybillId}/missing-reshipments`, { method: "POST", body: JSON.stringify({ lines }) });
}

// 출발 전 되돌리기 (관리자 24, 백엔드 IM-795~IM-802): 사유 1~167자 필수, 택배사 호출이 실패하면 502이고 다시 하면 이어서 진행한다

export function cancelWarehouseWork(requestId: number, reasonDesc: string): Promise<void> {
  return adminCall(`/api/admin/shipment-requests/${requestId}/work-cancel`, { method: "POST", body: JSON.stringify({ reasonDesc }) });
}

export function requestDispatchCancel(shipmentId: number, reasonCd: string, reasonDesc: string): Promise<void> {
  return adminCall(`/api/admin/shipments/${shipmentId}/cancel-request`, { method: "POST", body: JSON.stringify({ reasonCd, reasonDesc }) });
}

export function withdrawDispatchCancel(shipmentId: number, reasonDesc: string): Promise<void> {
  return adminCall(`/api/admin/shipments/${shipmentId}/cancel-withdraw`, { method: "POST", body: JSON.stringify({ reasonDesc }) });
}

export type CancelResult = { shipmentId: number; shipmentStatusCd: string; canceledWaybillCnt: number; readyRequestIds: number[]; keptRequestIds: number[] };

export function confirmDispatchCancel(shipmentId: number, cancelWork: boolean, reasonDesc: string): Promise<CancelResult> {
  return adminCall(`/api/admin/shipments/${shipmentId}/cancel-confirm`, { method: "POST", body: JSON.stringify({ cancelWork, reasonDesc }) });
}

export function reissueWaybill(waybillId: number, boxSizeCd: string, reasonDesc: string): Promise<{ waybillId: number; trackingNo: string }> {
  return adminCall(`/api/admin/waybills/${waybillId}/reissue`, { method: "POST", body: JSON.stringify({ boxSizeCd, reasonDesc }) });
}

/** 출고 정체 건수 (홈 카드, IM-811 B). 건수만이라 열람 사유 머리글 없음 */
export type StallCounts = {
  cancelStalledCnt: number; dispatchStalledCnt: number; missingOpenCnt?: number; cancelStalledHours: number; dispatchStalledHours: number;
  cutoffMissedCnt: number; cutoff: ShipCutoff; dueSoonHours: number;
};
/** 당일 출고 마감 (IM-964 B): 시각은 정책값, 작업일은 영업일 달력. passed는 작업일이고 마감이 지났을 때만 true */
export type ShipCutoff = { time: string; shipmentWorkDay: boolean; passed: boolean };

export function fetchStallCounts(): Promise<StallCounts> {
  return adminCall(`/api/admin/shipments/stall-counts`);
}

/** 택배사 송장 취소가 끝나지 않은 운송장 (취소 확정 중 택배사 실패, 철회·출발을 막음, IM-809 A) */
export function carrierCancelOpen(w: Row): boolean {
  return w.SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD === "COURIER_INTERFACE_FAILED" && !w.MANUAL_CHECK_RESOLVED_AT;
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


// 비주문 출고(협찬·임직원 샘플·기타, 구현 IM-835 A·IM-866~IM-869)와 배송 지연 안내 다시 보내기(배송 DC-232 B)

export type NonOrderSku = { SKU_ID: number; SKU_NO: string; STYLE_NO: string; STYLE_NM: string; COLOR_DISPLAY_NM: string; SIZE_CD: string; AVAILABLE_QTY: number };

export type NonOrderRecipient = {
  recipientNm: string; mobilePhone: string; postalCode: string; roadAddr: string; lotNumberAddr: string | null; detailAddress: string;
  deliveryPlaceCd: string | null; deliveryRequest: string | null;
};

export type NonOrderInput = {
  typeCd: string; reasonDesc: string; memberNo: string | null; targetDt: string | null; recipient: NonOrderRecipient; lines: { skuId: number; qty: number }[];
};

export function findNonOrderSkus(no: string): Promise<NonOrderSku[]> {
  return adminCall(`/api/admin/shipment-requests/non-order/skus?no=${encodeURIComponent(no)}`);
}

/** key: 화면이 만든 요청 키. 저장을 두 번 눌러도 요청은 한 건 */
export function createNonOrder(key: string, input: NonOrderInput): Promise<{ shipmentRequestId: number }> {
  return adminCall(`/api/admin/shipment-requests/non-order`, { method: "POST", headers: { "Idempotency-Key": key }, body: JSON.stringify(input) });
}

export function cancelNonOrder(requestId: number, reasonDesc: string): Promise<void> {
  return adminCall(`/api/admin/shipment-requests/${requestId}/non-order-cancel`, { method: "POST", body: JSON.stringify({ reasonDesc }) });
}

export function sendDelayNotice(requestId: number, seenCnt: number): Promise<{ noticeSeq: number }> {
  return adminCall(`/api/admin/shipment-requests/${requestId}/delay-notice?seenCnt=${seenCnt}`, { method: "POST" });
}

// 예외 처리 완료와 찾은 상품 되돌리기 (백엔드 IM-894 A·IM-896 A, 화면은 설계대로 출고 상세의 단추)

/** 출고 예외 처리 완료: 화면에서 본 사유(다르면 409)와 처리 내용 1~167자 */
export function resolveShipmentCheck(shipmentId: number, seenReasonCd: string, reasonDesc: string): Promise<{ resolvedAt: string }> {
  return adminCall(`/api/admin/shipments/${shipmentId}/manual-check/resolve`, { method: "POST", body: JSON.stringify({ seenReasonCd, reasonDesc }) });
}
export function resolveWaybillCheck(waybillId: number, seenReasonCd: string, reasonDesc: string): Promise<{ resolvedAt: string }> {
  return adminCall(`/api/admin/waybills/${waybillId}/manual-check/resolve`, { method: "POST", body: JSON.stringify({ seenReasonCd, reasonDesc }) });
}
/** 창고에서 찾은 상품 되돌리기: 창고 포장 누락으로 미수령을 확정한 줄, 되돌림 누계 ≤ 확정 미수령 (DC-126 A) */
export function returnFoundItem(waybillId: number, shipmentRequestItemId: number, qty: number, note: string, rowVer: number): Promise<{ shipmentReversedQty: number }> {
  return adminCall(`/api/admin/waybills/${waybillId}/found-items`, { method: "POST", body: JSON.stringify({ shipmentRequestItemId, qty, note, rowVer }) });
}
/** 찾은 상품을 되돌릴 수 있는 남은 수량 (0이면 단추 없음) */
export function foundLeft(l: Row): number {
  return l.SHORTAGE_CAUSE_CD === "WAREHOUSE_OMISSION" ? Number(l.CONFIRMED_SHORTAGE_QTY ?? 0) - Number(l.SHIPMENT_REVERSED_QTY ?? 0) : 0;
}

// 출고 확정 무효·출고 일시 정정 (백엔드 IM-821~IM-828, 화면 관리자 27 IM-907~IM-909)
export type VoidResult = { shipmentId: number; shipmentStatusCd: string; voidedWaybillIds: number[]; workCanceledRequestIds: number[] };
/** waybillIds를 비우면 되돌릴 수 있는 박스 전부. 택배사 송장 취소가 실패하면 502이고 다시 하면 이어서 진행 */
export function voidDispatch(shipmentId: number, b: { waybillIds: number[]; reasonCd: string; reasonDesc: string; notPickedUpConfirmed: boolean; cancelWork: boolean }): Promise<VoidResult> {
  return adminCall(`/api/admin/shipments/${shipmentId}/dispatch-void`, { method: "POST", body: JSON.stringify(b) });
}
/** 실제 출발 시각: 송장 발급 뒤 ~ 지금, 배송 완료된 박스가 없을 때만 */
export function correctShippedAt(shipmentId: number, shippedAt: string, reasonDesc: string): Promise<void> {
  return adminCall(`/api/admin/shipments/${shipmentId}/shipped-at-correction`, { method: "POST", body: JSON.stringify({ shippedAt, reasonDesc }) });
}
