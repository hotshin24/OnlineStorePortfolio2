import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchExceptions } from "../../lib/payments";

// 관리자 03 결제 메뉴의 탭 3개 (IM-561 A): 경로 3개, 예외 처리함 탭에 미처리 건수(결제 행 + 취소 행).
// 목록 3개에만 둔다. 상세(결제·환불 요청)는 "← 목록"과 필요한 단추만 (IM-575 A)
export function PaymentTabs() {
  const ex = useQuery({ queryKey: ["paymentExceptions", false], queryFn: () => fetchExceptions(false) });
  const open = ex.data ? ex.data.payments.length + ex.data.cancels.length : undefined;
  return (
    <LinkTabs
      label="결제 메뉴"
      tabs={[
        { to: "/payments", text: "결제" },
        { to: "/refund-requests", text: "환불 요청" },
        { to: "/payment-exceptions", text: "예외 처리함", count: open },
      ]}
    />
  );
}
