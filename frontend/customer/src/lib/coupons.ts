"use client";

import type { ApiError } from "@/lib/auth";
import { formatPrice } from "@/lib/format";
import { memberCall } from "@/lib/order";

// 고객 쿠폰함 API (2차, 20번 MeCouponController). 실제 서버와는 아직 연결해 보지 않았다.
export type Coupon = {
  memberCouponId: number;
  kind: string;
  name: string;
  benefit: { method: string; value: number | null; maxAmt: number | null };
  minPurchaseAmt: number;
  notice: string | null;
  status: string;
  usageStartAt: string;
  expiresAt: string;
  issueRoute: string;
  orderNo: string | null;
  usedAt: string | null;
  endedAt: string | null;
};
export type CouponPage = { items: Coupon[]; nextCursor: string | null; totalCount: number | null };
/** issued가 false면 이미 받은 쿠폰이다. canReceiveMore면 ownedCnt를 그대로 보내 한 장 더 받을 수 있다 */
export type CodeResult = { coupon: Coupon; issued: boolean; ownedCnt: number; canReceiveMore: boolean };

export function getCoupons(group: "AVAILABLE" | "ENDED", cursor: string | null): Promise<CouponPage> {
  return memberCall(`/api/members/me/coupons?group=${group}&size=10${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`);
}

/** 답이 끊겨 같은 요청을 다시 보내도 한 장만 나간다: 서버가 ownedCnt와 실제로 받은 장수를 견준다 */
export function enterCode(code: string, ownedCnt: number): Promise<CodeResult> {
  return memberCall("/api/members/me/coupons/code", { method: "POST", body: JSON.stringify({ code, ownedCnt }) });
}

/** 이 주문에 쓸 수 있는 내 쿠폰: 미리 보기 응답의 availableCoupons. skuIds는 이 쿠폰이 걸리는 상품. 최소 구매 금액이 모자란 쿠폰도 온다 (16번 OrderDiscountService.AvailableCoupon) */
export type OrderCoupon = Pick<Coupon, "memberCouponId" | "kind" | "name" | "benefit" | "minPurchaseAmt" | "expiresAt"> & { skuIds: number[] };

/** 고른 쿠폰을 쓰지 못한 까닭 (16번 DiscountResolver.Unused) */
export const COUPON_UNUSED: Record<string, string> = {
  NOT_USABLE: "This coupon can't be used anymore.",
  NOT_TARGET: "This coupon doesn't apply to this order.",
  MIN_PURCHASE: "Your order doesn't reach the minimum for this coupon.",
  BETTER_GRADE_DISCOUNT: "Your member discount is better than this coupon, so we kept that.",
  NO_AMOUNT: "There's nothing left to discount.",
  BUDGET_EXHAUSTED: "This coupon has just run out.",
  ALREADY_FREE: "Your delivery is already free.",
};

export const COUPON_KIND: Record<string, string> = { PRODUCT_COUPON: "Item coupon", CART_COUPON: "Bag coupon", DELIVERY_FEE_COUPON: "Shipping coupon" };

export const COUPON_FROM: Record<string, string> = {
  JOIN: "Welcome",
  FIRST_PURCHASE: "First order",
  BIRTHDAY: "Birthday",
  GRADE_COUPON_PACK: "Member grade",
  DOWNLOAD: "Downloaded",
  CODE_ENTRY: "Coupon code",
  ADMIN_GRANT: "From MONOWAVE",
  CLAIM_COMPENSATION: "From Customer Service",
};

export function benefitText({ method, value, maxAmt }: Coupon["benefit"]): string {
  if (method === "FREE_SHIPPING") return "Free shipping";
  if (method === "RATE") return `${value}% off${maxAmt ? `, up to ${formatPrice(maxAmt)}` : ""}`;
  return `${formatPrice(value)} off`;
}

export function couponErrorText(e: ApiError): string {
  switch (e.code) {
    // 없는 코드, 멈춘 쿠폰, 기간 밖을 나눠 알리지 않는다 (코드를 알아맞히지 못하게)
    case "COUPON_CODE_INVALID":
    case "COUPON_NOT_ISSUABLE":
      return "This code isn't valid.";
    case "COUPON_LIMIT_REACHED":
      return "You can't get any more of this coupon.";
    case "COUPON_SOLD_OUT":
      return "All of these coupons have been given out.";
    case "COUPON_MEMBER_NOT_ELIGIBLE":
      return "This coupon isn't available for your account.";
    case "COUPON_CODE_TOO_MANY_ATTEMPTS":
      return "Too many attempts. Please try again later.";
    case "MEMBER_WITHDRAWAL_PENDING":
      return "Coupons aren't available while account deletion is scheduled.";
    case "IDENTITY_REVERIFICATION_REQUIRED":
      return "Please verify your identity again to use coupons.";
  }
  if (e.status === 401) return "Please sign in again.";
  // 연결이 끊긴 때(상태 없음)와 서버 오류: 쿠폰이 나갔는지 모른다. 같은 코드를 다시 넣어도 한 장이다
  return "We couldn't confirm that your coupon was added. Please try again.";
}
