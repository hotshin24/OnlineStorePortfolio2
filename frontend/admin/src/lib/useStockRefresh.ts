import { useQueryClient } from "@tanstack/react-query";

// 재고 메뉴의 처리 뒤 다시 읽을 것 (관리자 05에서 만들고 관리자 06 창고 이동·세트와 함께 씀). 실패(409)해도 최신 값을 보이게 같이 부른다.
const KEYS = [
  "stock", "stocks", "stockLedger", "stockCommitments", "stockException", "stockExceptions", "stockTransfer", "stockTransfers", "setInfo", "setConversions",
];

export function useStockRefresh() {
  const qc = useQueryClient();
  return () => {
    for (const k of KEYS) qc.invalidateQueries({ queryKey: [k] });
  };
}
