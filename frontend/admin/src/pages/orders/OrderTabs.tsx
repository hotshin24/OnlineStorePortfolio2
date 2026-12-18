import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchSupplyDeadlines } from "../../lib/orders";

// 주문 메뉴의 탭 2개 (관리자 22 IM-790 A): 목록에만 둔다(상세에는 없음, 결제 IM-575 A와 같음).
// 공급 기한 탭의 건수 = 기한 지남 + 오늘 (홈 카드와 같은 조회를 함께 씀)
export function OrderTabs() {
  const s = useQuery({ queryKey: ["supplyDeadlines", "summary"], queryFn: () => fetchSupplyDeadlines(new URLSearchParams({ size: "1" })), staleTime: 60_000 });
  const urgent = s.data ? s.data.overdueCnt + s.data.dueTodayCnt : undefined;
  return (
    <LinkTabs
      label="주문 메뉴"
      tabs={[
        { to: "/orders", text: "주문" },
        { to: "/orders/supply-deadlines", text: "공급 기한", count: urgent },
      ]}
    />
  );
}
