"use client";

import { call, type ReviewError } from "@/lib/reviews";
import { memberStore } from "@/lib/memberStore";

// 찜 API (3차, 회원 C-402 A). 모양은 docs/db/2-4차구현/29번_API계약_초안.md 2장. 컬러마다 한 건이고 다시 찜해도 처음 것이 그대로다.

export type WishSource = "PRODUCT_DETAIL" | "PRODUCT_LIST" | "EXHIBITION" | "RECOMMENDATION";
export const WISH_SOURCES: string[] = ["PRODUCT_DETAIL", "PRODUCT_LIST", "EXHIBITION", "RECOMMENDATION"];
export type WishFrom = { source: WishSource; preferredSkuId?: number | null; exhibitionNo?: string };
export type WishSize = { skuId: number; sizeCd: string; salePriceAmt: number; soldOut: boolean; purchasable: boolean; saleState: string };
/** available이 거짓이면 이름과 컬러만 있고 나머지는 null */
export type Wish = {
  wishlistItemId: number;
  styleColorId: number;
  available: boolean;
  styleNo: string | null;
  styleNm: string;
  colorCd: string | null;
  colorDisplayNm: string;
  thumbnailUrl: string | null;
  hoverImageUrl: string | null;
  salePriceAmt: number | null;
  compareBasePriceAmt: number | null;
  discountRt: number | null;
  saleState: string | null;
  saleStartAt: string | null;
  preferredSkuId: number | null;
  source: string | null;
  /** 찜했을 때의 판매가와 때. 칸이 생기기 전의 찜은 null. 내린 금액은 서버가 지금 값과 견주어 셈하고, 내렸을 때만 온다 (IM-1570 A) */
  savedPriceAmt?: number | null;
  wishlistedAt?: string | null;
  droppedAmt?: number | null;
  /** 이 상품의 가격 인하 알림을 켰는지. 켤 수 없는 줄(찜할 때의 값을 모름)과 서버가 아직 모르는 판은 오지 않고, 그때는 단추를 두지 않는다 */
  priceAlert?: boolean | null;
  /** 그 이메일을 지금 실제로 보내는지. 서버는 쪽마다 한 번 준다 */
  priceAlertSending?: boolean;
  /** 이메일 광고 동의를 거두어 켜 둔 알림이 가지 않는지 */
  priceAlertPaused?: boolean;
  sizes: WishSize[];
};
export type WishPage = { items: Wish[]; nextCursor: string | null; totalCount?: number | null; /** 가격 인하 이메일을 지금 실제로 보내는지 (WISH_PRICE_DROP_SEND_YN) */ priceAlertSending?: boolean; /** 지금 이메일 광고에 동의한 상태인지. 거두어도 상품마다의 켬은 남는다 */ emailMarketingAgreed?: boolean };

const ME = "/api/members/me/wishlist";
export const getWishlist = (c: string | null, dropped = false): Promise<WishPage> => {
  const q = new URLSearchParams({ ...(dropped ? { dropped: "true" } : {}), ...(c ? { cursor: c } : {}) }).toString();
  return call<WishPage>(ME + (q ? `?${q}` : "")).then((p) => ({ ...p, items: p.items.map((w) => ({ ...w, priceAlertSending: !!p.priceAlertSending, priceAlertPaused: p.emailMarketingAgreed === false })) }));
};

/** 켜기와 끄기. 광고 이메일에 동의하지 않았으면 409 MARKETING_CONSENT_REQUIRED */
export const setPriceAlert = (styleColorId: number, on: boolean): Promise<void> => call(`${ME}/${styleColorId}/price-alert`, { method: on ? "PUT" : "DELETE" });

export const wished = memberStore<ReadonlySet<number>>("wishlist", async () => new Set((await call<{ styleColorIds: number[] }>(`${ME}/keys`)).styleColorIds), new Set());

const sending = new Set<number>();
/** 찜하거나 지운다. 먼저 바뀐 모양을 보이고 실패하면 되돌린다. 같은 컬러가 가는 중이면 false */
export async function setWish(styleColorId: number, on: boolean, from: WishFrom): Promise<boolean> {
  if (sending.has(styleColorId)) return false;
  sending.add(styleColorId);
  const flip = (v: boolean) => {
    const next = new Set(wished.get());
    if (v) next.add(styleColorId);
    else next.delete(styleColorId);
    wished.set(next);
  };
  const was = wished.get().has(styleColorId);
  flip(on);
  try {
    await call(`${ME}/${styleColorId}`, on ? { method: "PUT", body: JSON.stringify(from) } : { method: "DELETE" });
    wished.saved();
    return true;
  } catch (e) {
    flip(was);
    throw e;
  } finally {
    sending.delete(styleColorId);
  }
}

/** 찜과 상품 알림이 함께 쓰는 오류 문구 */
export function savedErrorText(e: ReviewError & { limit?: number }): string {
  switch (e.code) {
    case "PRODUCT_NOT_FOUND":
      return "This item is no longer available.";
    case "PRODUCT_ALERT_NOT_SOLD_OUT":
      return "Alerts aren't available for this size right now.";
    case "PRODUCT_ALERT_ALREADY_ON_SALE":
      return "This color is already on sale.";
    case "PRICE_ALERT_NOT_AVAILABLE":
      return "We don't have the price from when you saved this item. Remove it and save it again to use price alerts.";
    case "WISHLIST_ITEM_NOT_FOUND":
      return "This item is no longer in your wishlist. Please refresh the page.";
    case "PRODUCT_ALERT_LIMIT_EXCEEDED":
      return "You've reached the limit for back-in-stock alerts. Remove one in Product Alerts to add another.";
    case "MEMBER_WITHDRAWAL_PENDING":
      return "Your account is scheduled for deletion. Cancel the deletion in My Profile to use this.";
    case "IDENTITY_REVERIFICATION_REQUIRED":
      return "Please verify your identity in My Account first.";
  }
  return e.status === 401 ? "Please sign in again." : "Something went wrong. Please try again.";
}
