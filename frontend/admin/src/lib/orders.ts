import { adminCall, adminDownload } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";

// 관리자 주문 API (관리자 02). 조회 응답 키는 DB 컬럼 이름 그대로 대문자, DATE는 "yyyy-MM-dd" (구현 IM-554 A).
export type Row = Record<string, string | number | null>;

export type OrderPage = { page: number; size: number; totalCnt: number; items: Row[]; condition: string };

export type OrderDetail = {
  order: Row;
  items: Row[];
  payments: Row[];
  refunds: Row[];
  shipmentRequests: Row[];
  shipments: Row[];
  waybills: Row[];
  itemStatusHists: Row[];
  /** 재판매 의심 근거 (IM-853, 화면 IM-890 A): 기준을 넘은 스타일마다 같은 회원·같은 배송지 합계와 함께 센 주문번호. 넘지 않았으면 styles 빈 목록 */
  resale?: { thresholdQty: number; periodDays: number; styles: { styleNo: string; memberQty: number; addressQty: number; orderNos: string[] }[] } | null;
};

export type Unmasked = {
  orderNo: string;
  groups: string[];
  recipientContact?: { recipientNm: string; recipientMobilePhone: string | null };
  deliveryAddress?: { postalCode: string; roadAddr: string; lotNumberAddr: string | null; detailAddress: string | null; entranceAccess: string | null; deliveryRequest: string | null };
  orderer?: { memberNm: string; mobilePhone: string | null; email: string | null };
};

export type Notification = {
  notificationSendId: number;
  attempt: number;
  type: string;
  channel: string;
  status: string;
  vendorAcceptedAt: string | null;
  resultConfirmedAt: string | null;
  failureReason: string | null;
};

/** 목록 검색 조건 (주소 ?… 와 같은 이름, IM-557 A) */
export const SEARCH_KEYS = ["from", "to", "status", "orderNo", "memberNo", "ordererPhone", "recipientPhone", "holdOnly", "supplyDueDays", "guestOnly", "salesChannel", "resaleOnly", "paidFrom", "paidTo", "excludeTest", "page", "size"] as const;

export function fetchOrders(params: URLSearchParams, reason: AccessReason): Promise<OrderPage> {
  return adminCall(`/api/admin/orders?${params}`, { headers: reasonHeaders(reason) });
}

/** 개인정보 다운로드 (IM-690~IM-696, 화면 IM-705~IM-708): 목록과 같은 조건을 본문으로. 마케팅 사유는 서버가 거절 (IM-694 A) */
export const ORDER_DOWNLOAD_GROUPS: [string, string][] = [
  ["ORDERER", "주문자 (이름·휴대폰·이메일)"],
  ["RECIPIENT_CONTACT", "수령인 (이름·휴대폰)"],
  ["DELIVERY_ADDRESS", "배송지 (우편번호·주소·상세 주소)"],
];

export function downloadOrders(p: URLSearchParams, groups: string[], reason: AccessReason, filePassword: string): Promise<string> {
  const v = (k: string) => p.get(k) || null;
  const body = { from: v("from"), to: v("to"), status: v("status"), orderNo: v("orderNo"), memberNo: v("memberNo"),
    recipientPhone: v("recipientPhone"), ordererPhone: v("ordererPhone"), holdOnly: p.get("holdOnly") === "true",
    supplyDueDays: p.get("supplyDueDays") ? Number(p.get("supplyDueDays")) : null, guestOnly: p.get("guestOnly") === "true",
    salesChannel: v("salesChannel"), resaleOnly: p.get("resaleOnly") === "true",
    paidFrom: v("paidFrom"), paidTo: v("paidTo"), excludeTest: p.get("excludeTest") === "true", groups, filePassword };
  return adminDownload("/api/admin/orders/download", { method: "POST", headers: reasonHeaders(reason), body: JSON.stringify(body) });
}

export function fetchOrder(orderNo: string, reason: AccessReason): Promise<OrderDetail> {
  return adminCall(`/api/admin/orders/${encodeURIComponent(orderNo)}`, { headers: reasonHeaders(reason) });
}

export function unmaskOrder(orderNo: string, groups: string[], reason: AccessReason): Promise<Unmasked> {
  return adminCall(`/api/admin/orders/${encodeURIComponent(orderNo)}/unmask`, {
    method: "POST",
    headers: reasonHeaders(reason),
    body: JSON.stringify({ groups }),
  });
}

export type Requester = { memo: string; requesterTypeCd: string; requestChannelCd: string };

export function holdOrder(orderNo: string, b: Requester & { holdReasonCd: string; rowVersion: number }): Promise<OrderDetail> {
  return adminCall(`/api/admin/orders/${encodeURIComponent(orderNo)}/hold`, { method: "POST", body: JSON.stringify(b) });
}

export function releaseOrder(orderNo: string, b: Requester & { releaseReasonCd: string; rowVersion: number }): Promise<OrderDetail> {
  return adminCall(`/api/admin/orders/${encodeURIComponent(orderNo)}/hold/release`, { method: "POST", body: JSON.stringify(b) });
}

export type AddressInput = {
  recipientNm: string;
  recipientPhone: string;
  postalCode: string;
  roadAddr: string;
  lotNumberAddr: string;
  detailAddress: string;
  deliveryPlaceCd: string;
  entranceAccessMethodCd: string;
  entranceAccess: string;
  deliveryRequest: string;
  legalDongCd: string;
};

export function changeAddress(orderNo: string, b: Requester & { address: AddressInput; requesterVerificationMethodCd: string; rowVersion: number }): Promise<OrderDetail> {
  const a = b.address;
  const address = { ...a, lotNumberAddr: a.lotNumberAddr || null, entranceAccess: a.entranceAccess || null, deliveryRequest: a.deliveryRequest || null, legalDongCd: a.legalDongCd || null };
  return adminCall(`/api/admin/orders/${encodeURIComponent(orderNo)}/delivery-address`, { method: "PUT", body: JSON.stringify({ ...b, address }) });
}

/** 반품 확인을 받는 주문 상품 상태 (OC-372 A) */
export const RETURNABLE = ["DELIVERED", "PURCHASE_CONFIRMED"];

export type ReturnInput = { qty: number; normalQty: number; defectiveQty: number; receiptChannelCd: string; receivedAt: string; arrivedDt: string; memo: string; rowVersion: number;
  /** 검수한 사람이 확정한 사유 (IM-1425 A). 고객 사유와 다르거나 신청 없이 판매자 잘못이면 까닭과 증빙이 필수 */
  confirmedReasonCd: string; reasonChangeDesc: string | null; inspectionEvidenceDesc: string | null;
  /** 택배로 회수한 상품이면 false, 고객이 직접 부쳤으면 true. 회수가 없는 상품이면 보내지 않는다 */
  sentByCustomer?: boolean };

export type ReturnResult = { orderItemStatusCd: string; returnedQty: number; seq: number; refundRequestId: number | null; refundAmt: number | null; waivedDeliveryFeeDeductedAmt: number; deliveryFeeRefundedAmt: number };

/** 저장 전에 보일 수량과 환불 예정액 (STB-42 A). 서버가 셈하고 아무것도 저장하지 않는다 */
export type ReturnPreview = {
  itemNm: string; colorNm: string; sizeNm: string; orderQty: number; canceledQty: number; previousReturnedQty: number;
  qty: number; normalQty: number; defectiveQty: number; remainAfterQty: number;
  productRefundAmt: number; waivedDeliveryFeeDeductedAmt: number; deliveryFeeRefundedAmt: number; refundAmt: number;
  paidAmt: number; alreadyRefundedAmt: number; refundableLeftAmt: number;
  /** 저장하면 만들어질 환불 요청 키. 저장할 때 함께 보내고, 답을 놓치면 이 키로 처리 상태를 읽는다 */
  requestKey: string;
  /** 2차 서버: 사유와 회수에 따라 달라지는 금액 (IM-1425 A) */
  sellerFault?: boolean; lostRefundedQty?: number; refundAmtByRequestedReason?: number; returnShippingFeeDeductedAmt?: number; pointRestoreAmt?: number; pointShortageDeductedAmt?: number;
};

export function previewReturn(orderItemId: number, b: ReturnInput): Promise<ReturnPreview> {
  return adminCall(`/api/admin/order-items/${orderItemId}/withdrawal-returns/preview`, { method: "POST", body: JSON.stringify(b) });
}

/** expectedRefundAmt: 화면에서 본 금액. 서버가 다시 셈한 값과 다르면 409 REFUND_AMOUNT_CHANGED */
export function confirmReturn(orderItemId: number, b: ReturnInput & { expectedRefundAmt: number; requestKey: string; lostRefundedQty?: number }): Promise<ReturnResult> {
  return adminCall(`/api/admin/order-items/${orderItemId}/withdrawal-returns`, { method: "POST", body: JSON.stringify(b) });
}

export function fetchNotifications(orderNo: string): Promise<Notification[]> {
  return adminCall(`/api/admin/orders/${encodeURIComponent(orderNo)}/notifications`);
}

export function resendContract(orderNo: string, seenCnt: number): Promise<{ channel: string; status: string }> {
  return adminCall(`/api/admin/orders/${encodeURIComponent(orderNo)}/contract-document/resend?seenCnt=${seenCnt}`, { method: "POST" });
}

// ---- 공급 기한 목록 (관리자 22 IM-790~IM-794, 백엔드 IM-604 A·IM-606 A): 매일 09:00 감시와 같은 대상. 개인정보 없음 → 열람 사유 없음

export type SupplyItem = {
  orderItemId: number; orderNo: string; orderItemNo: string; styleNm: string; colorNm: string; sizeNm: string;
  supplyActionDueDt: string; timing: "OVERDUE" | "DUE_TODAY" | "UPCOMING";
  orderQty: number; canceledQty: number; shippedQty: number; remainingQty: number;
  blockReasonCd: string; holdReasonCd: string | null; shipmentRequestId: number | null; shipmentRequestStatusCd: string | null;
};
/** 건수(overdueCnt·dueTodayCnt·upcomingCnt·reasonCnts)는 사유 조건과 상관없이 전체, totalCnt만 사유 조건을 적용한 수 */
export type SupplyResult = {
  baseDt: string; overdueCnt: number; dueTodayCnt: number; upcomingCnt: number; reasonCnts: Record<string, number>;
  page: number; size: number; totalCnt: number; items: SupplyItem[];
};

export function fetchSupplyDeadlines(q: URLSearchParams): Promise<SupplyResult> {
  return adminCall(`/api/admin/orders/supply-deadlines?${q}`);
}
