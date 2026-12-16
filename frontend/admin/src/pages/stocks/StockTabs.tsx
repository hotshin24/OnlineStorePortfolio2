import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchStockExceptions } from "../../lib/stocks";

// 관리자 05 재고 메뉴의 탭 3개 (IM-582 A): 목록 3개에만 둔다(상세에는 없음, 결제 IM-575 A와 같게). 예외 탭에 확인 중 건수.
export function StockTabs() {
  const ex = useQuery({ queryKey: ["stockExceptions", "open"], queryFn: () => fetchStockExceptions(new URLSearchParams({ status: "CHECKING" })) });
  return (
    <LinkTabs
      label="재고 메뉴"
      tabs={[
        { to: "/stocks", text: "재고" },
        { to: "/stock-exceptions", text: "재고 예외", count: ex.data?.length },
        { to: "/stock-recon-runs", text: "대사 실행" },
      ]}
    />
  );
}
