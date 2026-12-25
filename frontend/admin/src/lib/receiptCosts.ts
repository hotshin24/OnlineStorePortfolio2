import { adminCall } from "./api";

// 입고 원가 조회 (4차, 30번. 서버 AdminReceiptCostController). 원가는 입고와 검수가 저절로 만들어 고치는 API가 없다.
export type ReceiptCostRow = {
  receiptCostId: number; receiptNo: string; arrivedAt: string; purchaseOrderNo: string; styleNo: string; styleNm: string; colorNm: string; skuNo: string; sizeCd: string; costStatusCd: string; receiptQty: number;
  goodsKrwAmt: number; providedMaterialCostAmt: number; landedCostAmt: number; totalCostAmt: number; confirmedUnitCostAmt?: number | null; confirmedAt?: string | null; reversedYn: string;
};
export type CostSummaryRow = { skuNo: string; sizeCd: string; colorNm: string; receiptQty: number; totalCostAmt: number; averageUnitCostAmt: number; provisionalQty: number; targetCostAmt?: number | null };

export const COST_KEYS = ["purchaseOrderNo", "styleNo", "status", "from", "to", "page", "size"] as const;
export const fetchReceiptCosts = (q: URLSearchParams): Promise<{ page: number; size: number; totalCnt: number; items: ReceiptCostRow[] }> => adminCall(`/api/admin/receipt-costs?${q}`);
export const fetchCostSummary = (orderNo: string): Promise<CostSummaryRow[]> => adminCall(`/api/admin/receipt-costs/summary?purchaseOrderNo=${encodeURIComponent(orderNo)}`);
