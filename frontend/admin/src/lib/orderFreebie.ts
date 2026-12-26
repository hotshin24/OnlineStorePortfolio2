export type OrderFreebie = {
  name: string; qty: number; statusCd: string;
  waybills: { trackingNo: string; statusCd: string; shippedAt: string }[];
};
