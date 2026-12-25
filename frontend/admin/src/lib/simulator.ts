import { adminCall } from "./api";

// 할인 시뮬레이터 (켜기-시뮬 A, AI-206 A, 시뮬레이터-화면 A). 계산은 모두 서버가 하고 화면은 받은 값을 보이기만 한다.
export type SoldOut = { skuNo: string; color: string; size: string; days: number | null; soldOutDt: string | null };
export type NewPrice = { color: string; currentAmt: number; newAmt: number; fromListPriceRt: number | null; overLimit: boolean | null; registrable: boolean };
export type Scenario = {
  discountRt: number; qtyChangeRt: number; projectedQty: number; projectedAmt: number; diffAmt: number; diffRt: number | null; discountGivenAmt: number; stockLimitedAmt: number | null;
  breakEvenRt: number; breakEvenInRange: boolean; afterCostAmt: number | null; prices: NewPrice[]; firstSoldOut: SoldOut | null; soldOut: SoldOut[];
  /** 사이즈마다 지금 재고가 모두 팔린다고 할 때의 금액 (서버의 셈). 수요의 예측이 아니다 */
  sellOut?: { skuNo: string; color: string; size: string; qty: number | null; amt: number | null }[];
};
export type Simulation = {
  styleNo: string | null; styleNm: string | null; from: string; to: string; days: number; readAt: string; costRt: number | null;
  actual: { soldQty: number; productSalesAmt: number; netSalesAmt: number | null; listPriceAmt: number | null; discountLimitRt: number | null; orderableQty: number | null; missingDays: number | null };
  base: { amt: number; priceChangeAmt: number; droppedQty: number; afterCostAmt: number | null } | null;
  scenarios: Scenario[]; /** 상품 하나일 때 날마다의 판매. 팔린 것이 없는 날은 0 */ daily?: { date: string; soldQty: number; salesAmt: number }[];
  sizes: { skuNo: string; color: string; size: string; soldQty: number; orderableQty: number | null }[]; notes: string[];
};

/** 주소에 두는 조건. 원가율은 주소에 남기지 않고 화면 안에만 둔다 */
export const SIM_KEYS = ["target", "styleNo", "from", "to", "s"] as const;

export function fetchSimulation(q: { styleNo: string | null; from: string; to: string; s: string }, costRt: string): Promise<Simulation> {
  const p = new URLSearchParams({ from: q.from, to: q.to, scenarios: q.s });
  if (costRt) p.set("costRt", costRt);
  const path = q.styleNo === null ? "/api/admin/stats/sales/simulation" : `/api/admin/stats/products/${encodeURIComponent(q.styleNo)}/simulation`;
  return adminCall<Simulation>(`${path}?${p}`);
}

export const signed = (n: number, unit = "") => `${n > 0 ? "+" : ""}${n.toLocaleString("ko-KR")}${unit}`;
