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
  savedAt?: string | null;
  droppedAmt?: number | null;
  sizes: WishSize[];
};
export type WishPage = { items: Wish[]; nextCursor: string | null; totalCount?: number | null };

const ME = "/api/members/me/wishlist";
export const getWishlist = (c: string | null, dropped = false): Promise<WishPage> => {
  const q = new URLSearchParams({ ...(dropped ? { dropped: "true" } : {}), ...(c ? { cursor: c } : {}) }).toString();
  return call(ME + (q ? `?${q}` : ""));
};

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
    case "PRODUCT_ALERT_LIMIT_EXCEEDED":
      return "You've reached the limit for back-in-stock alerts. Remove one in Product Alerts to add another.";
    case "MEMBER_WITHDRAWAL_PENDING":
      return "Your account is scheduled for deletion. Cancel the deletion in My Profile to use this.";
    case "IDENTITY_REVERIFICATION_REQUIRED":
      return "Please verify your identity in My Account first.";
  }
  return e.status === 401 ? "Please sign in again." : "Something went wrong. Please try again.";
}
