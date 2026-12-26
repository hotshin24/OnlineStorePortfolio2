import { adminCall } from "./api";
import type { MovePage, QtyItem } from "./stockMoves";

// 창고 이동이 모자라게 도착해 주문을 취소할지 정하는 API (STB-109, 이동불량 B, IM-1598 A). 권한 (ORD_ORDER, READ·WRITE). 개인정보 없음.
const BASE = "/api/admin/orders/transfer-shortages";

/** 이동 목록은 창고 이동 목록과 같은 모양(대문자 키) */
export function fetchShortages(p: URLSearchParams): Promise<MovePage> {
  return adminCall(`${BASE}?${p}`);
}

export type ShortageLine = { orderItemId: number; orderNo: string; orderItemNo: string; qty: number; shipDueDt: string | null };
export type ShortagePreview = { inboundPlanId: number; heldQty: number; cancelQty: number; cancels: ShortageLine[]; converts: ShortageLine[]; blockedReason?: string | null };

/** closing = 나머지가 더 오지 않는다고 보고 셈 */
export function fetchShortage(id: number, closing: boolean): Promise<ShortagePreview> {
  return adminCall(`${BASE}/${id}?closing=${closing}`);
}

/** cancelQty는 화면에서 본 수량. 지금과 다르면 409 */
export function confirmShortage(id: number, b: { cancelQty: number; closing: boolean; reason: string }): Promise<{ converted: QtyItem[]; shortages: QtyItem[] }> {
  return adminCall(`${BASE}/${id}/confirm`, { method: "POST", body: JSON.stringify(b) });
}

