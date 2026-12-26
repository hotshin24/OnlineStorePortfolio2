import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchStockExceptions } from "../../lib/stocks";

// 재고 메뉴의 탭 6개 (기초 재고는 관리자 11 IM-659 A) (IM-582 A, 창고 이동·세트는 관리자 06 IM-587 A): 목록에만 둔다(상세에는 없음, 결제 IM-575 A와 같게). 예외 탭에 확인 중 건수.
export function StockTabs() {
  const ex = useQuery({ queryKey: ["stockExceptions", "open"], queryFn: () => fetchStockExceptions(new URLSearchParams({ status: "CHECKING" })) });
  return (
    <LinkTabs
      label="재고 메뉴"
      tabs={[
        { to: "/stocks", text: "재고" },
        { to: "/freebie-stocks", text: "사은품" },
        { to: "/stock-exceptions", text: "재고 예외", count: ex.data?.length },
        { to: "/stock-transfers", text: "창고 이동" },
        { to: "/set-conversions", text: "세트 풀기·되묶기" },
        { to: "/stock-recon-runs", text: "대사 실행" },
        { to: "/opening-stocks", text: "기초 재고" },
        { to: "/supply-stocks", text: "운영자재" },   // 4차 (IM-1597 A)
      ]}
    />
  );
}
