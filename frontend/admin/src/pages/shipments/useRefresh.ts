import { useQueryClient } from "@tanstack/react-query";

/** 출고 상세의 처리 뒤 다시 읽을 것 */
export function useRefresh() {
  const qc = useQueryClient();
  return () => {
    for (const k of ["shipment", "shipments", "order", "orders", "payments", "refunds", "paymentExceptions"]) qc.invalidateQueries({ queryKey: [k] });
  };
}
