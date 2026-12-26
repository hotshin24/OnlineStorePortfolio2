"use client";

import type { FreebieReturnNotice } from "./orderFreebies";
import { memberCall } from "@/lib/order";
import type { Pickup } from "@/lib/tracking";
import { orLockText } from "@/lib/lockRetry";

// 1차 고객 반품 신청 API (클레임 CL-107~CL-116, 2026-12-20). 응답은 언제나 그 주문의 반품 화면 자료 전체.

export type ReturnCandidate = {
  orderItemNo: string;
  styleNm: string;
  colorNm: string;
  sizeNm: string;
  imageUrl: string | null;
  returnableQty: number;
  restricted: boolean;
};
export type ReturnItem = {
  orderItemNo: string;
  styleNm: string;
  colorNm: string;
  sizeNm: string;
  requestedQty: number;
  approvedQty: number;
  itemResultCd?: string;
  reasonCd: string;
};
export type ReturnClaim = {
  freebieReturn?: FreebieReturnNotice | null;
  claimNo: string;
  claimStatusCd: string;
  applicantTypeCd: string;
  faultPartyCd: string;
  requestedAt: string;
  completedAt: string | null;
  withdrawnAt: string | null;
  withdrawable: boolean;
  rejectionReasonCd?: string | null;
  items: ReturnItem[];
  /** 택배 회수가 있는 반품만 (2차). 고객이 직접 보내는 반품은 없다 */
  pickup?: Pickup | null;
};
export type ReturnsView = { returnBy: string | null; candidates: ReturnCandidate[]; claims: ReturnClaim[] };
export type ReturnLine = { orderItemNo: string; qty: number; reasonCd: string };

/**
 * 반품 사유 8개 (CL-110 A, 시안 accountOrderAndReturnsDelivered.html #popupExchangeRequest의 6개 + 단순 변심).
 * 시안의 "Wrong size ordered"는 작음·큼 둘로 나눔 (DB 코드가 둘). seller: 판매자 귀책이라 반송비를 우리가 냄
 */
export const RETURN_REASONS = [
  { value: "SIMPLE_CHANGE_OF_MIND", label: "Changed my mind", seller: false },
  { value: "SIZE_TOO_SMALL", label: "Wrong size ordered - too small", seller: false },
  { value: "SIZE_TOO_LARGE", label: "Wrong size ordered - too large", seller: false },
  { value: "DEFECTIVE", label: "Item is defective or damaged", seller: true },
  { value: "WRONG_DELIVERY", label: "Received the wrong item", seller: true },
  { value: "MISREPRESENTATION", label: "Item does not match the description", seller: true },
  { value: "COLOR_DESIGN_DIFFERENT", label: "Color is different from what I expected", seller: false },
  { value: "OTHER", label: "Other", seller: false },
];
export const RETURN_REASON: Record<string, string> = Object.fromEntries(RETURN_REASONS.map((r) => [r.value, r.label]));
export const RETURN_STATUS: Record<string, string> = { APPROVED: "In progress", COMPLETED: "Completed", WITHDRAWN: "Cancelled", REJECTED: "Return rejected – item not received" };

const base = (orderNo: string) => `/api/members/orders/${encodeURIComponent(orderNo)}/returns`;

export function getReturns(orderNo: string): Promise<ReturnsView> {
  return memberCall(base(orderNo));
}

export function requestReturn(orderNo: string, items: ReturnLine[], reasonDetail: string, freebieReturnQty?: number): Promise<ReturnsView> {
  return memberCall(base(orderNo), { method: "POST", body: JSON.stringify({ items, freebieReturnQty, reasonDetail: reasonDetail || null }) });
}

export function withdrawReturn(orderNo: string, claimNo: string): Promise<ReturnsView> {
  return memberCall(`${base(orderNo)}/${encodeURIComponent(claimNo)}/withdraw`, { method: "POST" });
}

/** 오류 코드 → 고객 문구 */
export function returnErrorText(code?: string): string {
  return code === "WITHDRAWAL_RETURN_NOT_ALLOWED"
    ? "This return can't be requested. The return period may have ended, or the quantity is more than you can return."
    : code === "WITHDRAWAL_RETURN_INVALID"
      ? "Please check the items, quantities and reasons."
      : code === "ROW_VERSION_CONFLICT"
        ? "This return was just updated. Please check it again."
        : orLockText(code, "Something went wrong. Please try again.");
}

/** 반송 주소: 출고 센터 시드 행(ICH01)의 데모 주소를 영문으로 (CL-108 A, 고객 직접 반송) */
export const RETURN_ADDRESS = "MONOWAVE Returns, Building B 1F, 12 Yesimullyu-ro, Icheon-si, Gyeonggi-do 17300";

/** 일부 입고 후 미도착 종료도 상품별 거절을 표시한다. */
export function hasRejectedReturnItems(c: ReturnClaim): boolean {
  return c.claimStatusCd === "REJECTED" || c.items.some((i) => i.itemResultCd === "REJECTED" || i.itemResultCd === "PARTIALLY_APPROVED");
}
export function returnStatusText(c: ReturnClaim): string {
  return hasRejectedReturnItems(c) && c.claimStatusCd !== "REJECTED"
    ? "Partially accepted – remaining return rejected"
    : RETURN_STATUS[c.claimStatusCd] ?? c.claimStatusCd;
}
