// 고객에게 보이는 주문 문구 한 곳: 주문·주문 상품 상태(설계 주문목록 화면 ③ 고객 문구 [제안]을 영문으로, 구현 IM-510 A), 환불 상태, 수령 장소, 날짜 표기

export const ORDER_STATUS: Record<string, string> = {
  PAYMENT_PENDING: "Awaiting payment",
  PAYMENT_EXPIRED: "Payment expired",
  PAID: "Preparing",
  SHIPMENT_REQUESTED: "Preparing",
  PARTIALLY_SHIPPED: "Partially shipped",
  SHIPPED: "Shipped",
  DELIVERED: "Delivered",
  COMPLETED: "Completed",
  ALL_CANCELED: "Canceled",
  ALL_RETURNED: "Returned",
  CANCELED_RETURNED: "Canceled / returned",
};

export const ITEM_STATUS: Record<string, string> = {
  PAYMENT_PENDING: "Awaiting payment",
  PAYMENT_EXPIRED: "Payment expired",
  PAID: "Preparing",
  SHIPMENT_REQUESTED: "Preparing",
  SHIPPED: "Shipped",
  DELIVERED: "Delivered",
  PURCHASE_CONFIRMED: "Purchase confirmed",
  CANCELED: "Canceled",
  RETURNED: "Returned",
};

export const REFUND_STATUS: Record<string, string> = {
  IN_PROGRESS: "In progress",
  COMPLETED: "Refunded",
  DELAYED: "Delayed",
};

/** 2026-12-14T10:20:00 → 2026/12/14 (시안 날짜 표기) */
export function ymd(at: string | null | undefined): string {
  return at ? at.slice(0, 10).replaceAll("-", "/") : "";
}

/** 2026-12-14T10:20:00 → 2026/12/14 10:20 */
export function ymdHm(at: string | null | undefined): string {
  return at ? `${ymd(at)} ${at.slice(11, 16)}` : "";
}

/** 수령 장소 (회원 C-60 A 값). 체크아웃 선택과 주문 상세 표시가 함께 쓴다 */
export const DELIVERY_PLACES = [
  { value: "DOOR", label: "At the door" },
  { value: "SECURITY_OFFICE", label: "Security office" },
  { value: "PARCEL_LOCKER", label: "Parcel locker" },
  { value: "IN_PERSON", label: "Hand it to me" },
  { value: "OTHER", label: "Other" },
];
