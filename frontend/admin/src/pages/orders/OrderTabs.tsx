import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchSupplyDeadlines } from "../../lib/orders";
import { fetchShortages } from "../../lib/transferShortages";

// 주문 메뉴의 탭 3개 (관리자 22 IM-790 A, 부족 도착은 IM-1598 A): 목록에만 둔다(상세에는 없음, 결제 IM-575 A와 같음).
// 공급 기한 탭의 건수 = 기한 지남 + 오늘 (홈 카드와 같은 조회를 함께 씀)
export function OrderTabs() {
  const s = useQuery({ queryKey: ["supplyDeadlines", "summary"], queryFn: () => fetchSupplyDeadlines(new URLSearchParams({ size: "1" })), staleTime: 60_000 });
  const short = useQuery({ queryKey: ["transferShortages", "summary"], queryFn: () => fetchShortages(new URLSearchParams({ size: "1" })), staleTime: 60_000 });
  const urgent = s.data ? s.data.overdueCnt + s.data.dueTodayCnt : undefined;
  return (
    <LinkTabs
      label="주문 메뉴"
      tabs={[
        { to: "/orders", text: "주문" },
        { to: "/orders/supply-deadlines", text: "공급 기한", count: urgent },
        { to: "/orders/transfer-shortages", text: "부족 도착", count: short.data?.totalCnt },
      ]}
    />
  );
}
