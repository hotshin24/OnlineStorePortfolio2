/** C33-024 상세 조회 계약. 견적은 아직 미개방이므로 선택 필드로만 읽는다. */
export type OrderFreebie = {
  name: string;
  qty: number;
  unitValueAmt?: number;
  statusCd: string;
  waybills: { trackingNo: string; statusCd: string; shippedAt: string }[];
};
export type FreebieResponse = { freebie?: OrderFreebie | null };
export function freebieStatus(code: string, en = false): string {
  const labels: Record<string, [string, string]> = {
    RESERVED: ["준비 중", "Preparing"],
    PREPARING: ["준비 중", "Preparing"],
    SHIPPED: ["발송됨", "Shipped"],
    RELEASED: ["지급 취소", "Gift canceled"],
    FOLLOW_UP_WAITING: ["따로 발송 예정(배송비 없음)", "Shipping separately (no shipping fee)"],
  };
  return labels[code]?.[en ? 1 : 0] ?? (en ? "Status unavailable" : "상태 확인 필요");
}

export type FreebieReturnNotice = { name: string; qty: number; unitValueAmt: number; returnQty: number | null; notice: string };
export function validGiftReturn(value: string, max: number): boolean {
  return value !== "" && Number.isInteger(Number(value)) && Number(value) >= 0 && Number(value) <= max;
}
