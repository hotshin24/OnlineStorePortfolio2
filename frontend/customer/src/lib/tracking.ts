"use client";

import type { AddressDetail } from "@/lib/addresses";
import { memberCall } from "@/lib/order";
import { ymd } from "@/lib/orderStatus";

// 배송 추적과 택배 회수의 고객 응답 (2차, 16번 s16-return-decision). 상태 이름은 고객 API의 것이라 DB와 셋이 다르다: INVOICE_ISSUED, RETURNING, RETURNED (서버의 CustomerLegacyCodes).
// 무효로 한 기록을 빼고 순서를 정하는 일은 서버가 한다. 화면은 받은 순서 그대로 보인다.

export type Parcel = {
  trackingNo?: string;
  carrierNm?: string;
  trackingUrl?: string;
  shippedAt?: string | null;
  expectedDeliveryDt?: string | null;
  deliveredAt?: string | null;
  orderItemNos?: string[];
  waybillStatusCd?: string;
  // 여기부터 2차에 더하는 칸
  receiptMethodCd?: string | null;
  failureReasonCd?: string | null;
  redeliveryDt?: string | null;
  /** 보일 기록이 있거나 생길 수 있는지. 12개월이 지나 지워졌으면 false */
  hasHistory?: boolean;
};
export type TrackingEvent = { eventId: number; occurredAt: string; statusCd: string; locationNm: string | null };
export type EventPage = { items: TrackingEvent[]; nextCursor: string | null };
type RawPage = { items: TrackingEvent[]; nextCursor: number | null };

export type Pickup = {
  statusCd: string;
  /** 택배사의 접수 결과를 확인하는 중 */
  confirming: boolean;
  preferredDt: string | null;
  scheduledVisitDt: string | null;
  senderNm: string;
  /** 도로명까지. 상세 주소는 회수 주소 API에만 있다 */
  address: string;
  failureReasonCd: string | null;
  /** 모든 박스 가운데 일부만 도착 */
  partlyArrived: boolean;
  addressChangeable: boolean;
  /** 이 날까지 연락이 없으면 자동으로 철회 (CL-216 A). 미리 알릴 때만 */
  autoCancelDt: string | null;
  /** 함께 접수한 다른 반품의 박스에서 이 상품을 빼야 함 (DC-271 A) */
  takeOutOfBox: boolean;
  /** 택배사 분실이 확인돼 환불함 (CL-219 A) */
  lost: boolean;
  parcels: Parcel[];
};

const order = (no: string) => `/api/members/orders/${encodeURIComponent(no)}`;
const pickup = (no: string, claimNo: string) => `${order(no)}/returns/${encodeURIComponent(claimNo)}/pickup-address`;

export const getEvents = (orderNo: string, trackingNo: string, cursor: string | null) =>
  memberCall<RawPage>(`${order(orderNo)}/waybills/${encodeURIComponent(trackingNo)}/events?size=10${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`).then(
    (p): EventPage => ({ items: p.items, nextCursor: p.nextCursor == null ? null : String(p.nextCursor) }),
  );

export type PickupAddress = Omit<AddressDetail, "deliveryAddressId" | "aliasNm" | "defaultYn" | "entranceAccessMethodCd" | "entranceAccess"> & { rowVersion: number };
export const getPickupAddress = (orderNo: string, claimNo: string) => memberCall<PickupAddress>(pickup(orderNo, claimNo));
export const savePickupAddress = (orderNo: string, claimNo: string, body: PickupAddress) => memberCall<void>(pickup(orderNo, claimNo), { method: "PUT", body: JSON.stringify(body) });

/** 택배 한 개의 지금 상태. step은 끝난 단계의 수(1 Shipped, 2 In transit, 3 Delivered), 없으면 단계 대신 안내 */
export type ParcelView = { text: string; step: 1 | 2 | 3 | null; notice?: string };
export function parcelStatus(p: Parcel, returning = false): ParcelView {
  if (returning) return returnStatus(p);
  const why = p.failureReasonCd ? FAILED[p.failureReasonCd] : undefined;
  switch (p.waybillStatusCd) {
    case "IN_TRANSIT":
      return { text: "On the way", step: 2 };
    case "OUT_FOR_DELIVERY":
      return { text: "Out for delivery", step: 2 };
    case "DELIVERED":
      return { text: "Delivered", step: 3 };
    case "DELIVERY_FAILED":
      return {
        text: "Delivery attempted",
        step: null,
        notice: `The carrier couldn't deliver your parcel${why ? ` (${why})` : ""}.${p.redeliveryDt ? ` They'll try again on ${ymd(p.redeliveryDt)}.` : ""}`,
      };
    case "RETURNING":
      return { text: "Coming back to us", step: null, notice: "Your parcel is on its way back to us." };
    case "RETURNED":
      return { text: "Returned to us", step: null, notice: "Your parcel came back to us. We'll contact you." };
    case "LOST":
      return { text: "Lost", step: null, notice: "Your parcel was lost. We'll contact you about what happens next." };
    default: // INVOICE_ISSUED(창고를 떠난 뒤), PICKED_UP, 1차 서버처럼 상태가 없는 때
      return p.deliveredAt ? { text: "Delivered", step: 3 } : { text: "Shipped", step: 1 };
  }
}
/** 반품 택배: 고객 → 우리 창고. 송장만 있고 아직 가져가지 않았으면 끝난 단계가 없다 */
function returnStatus(p: Parcel): ParcelView {
  switch (p.waybillStatusCd) {
    case "PICKED_UP":
      return { text: "Collected", step: 1 };
    case "IN_TRANSIT":
    case "OUT_FOR_DELIVERY":
      return { text: "On its way to us", step: 2 };
    case "DELIVERED":
      return { text: "Arrived at our warehouse", step: 3 };
    case "LOST":
      return { text: "Lost", step: null, notice: "The carrier can't find this parcel. We'll contact you." };
    case "INVOICE_ISSUED":
      return { text: "Waiting for pickup", step: null, notice: "The carrier hasn't collected this parcel yet." };
  }
  return { text: "In progress", step: null, notice: "We're checking this parcel with the carrier." };
}
const FAILED: Record<string, string> = {
  RECIPIENT_ABSENT: "no one was home",
  ADDRESS_UNCLEAR: "the address was unclear",
  ACCESS_UNAVAILABLE: "they couldn't get into the building",
  RECIPIENT_REFUSED: "the delivery was refused",
};

/** 기록 한 줄의 상태 이름 */
export const EVENT_TEXT: Record<string, string> = {
  PICKED_UP: "Collected by the carrier",
  IN_TRANSIT: "In transit",
  OUT_FOR_DELIVERY: "Out for delivery",
  DELIVERED: "Delivered",
  DELIVERY_FAILED: "Delivery attempted",
  RETURNING: "On its way back to us",
  RETURNED: "Back with us",
  LOST: "Lost",
};

export const RECEIVED: Record<string, string> = {
  SELF: "Handed to you",
  PROXY: "Handed to someone at the address",
  SECURITY_OFFICE: "Security office",
  PARCEL_LOCKER: "Parcel locker",
  DOOR: "Front door",
};

export function pickupStatus(p: Pickup): string {
  if (p.confirming) return "We're confirming your pickup with the carrier.";
  switch (p.statusCd) {
    case "PICKUP_READY":
      return "Pickup requested";
    case "PICKUP_BOOKED":
      return p.partlyArrived ? "Part of your return has arrived." : "Pickup booked";
    case "PICKUP_FAILED":
      return "We couldn't collect your return";
    case "ARRIVAL_CHECKING":
      return "Arrived at our warehouse. We're checking your items.";
    case "PICKUP_COMPLETED":
      return "Return received";
    case "CANCELED":
      return "Pickup canceled";
  }
  return "Pickup in progress";
}
export const PICKUP_FAILED: Record<string, string> = {
  CUSTOMER_ABSENT: "No one was there to hand over the parcel.",
  ITEM_NOT_READY: "The parcel wasn't ready.",
  ADDRESS_ERROR: "The carrier couldn't find the address. Please check your pickup address.",
  CUSTOMER_REFUSED: "The pickup was declined at the address.",
  COURIER_MISSED: "The carrier missed the visit. You don't need to do anything.",
};

export function pickupErrorText(code?: string): string {
  switch (code) {
    case "PICKUP_STATE_CONFLICT":
    case "ROW_VERSION_CONFLICT":
      return "Your pickup has just been booked or changed, so the address can't be changed here. Please close this window and check your return.";
    case "PICKUP_AREA_NOT_SUPPORTED":
      return "The carrier doesn't collect from this address.";
    case "INVALID_REQUEST":
    case "PICKUP_INPUT_INVALID":
      return "Please check the address details.";
  }
  return "Something went wrong. Please try again.";
}
