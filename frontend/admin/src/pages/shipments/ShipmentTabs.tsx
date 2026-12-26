import { useQuery } from "@tanstack/react-query";
import { READY } from "../../config/ready";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchApprovalCount } from "../../lib/accidents";
import { fetchPickupCounts } from "../../lib/pickups";

// 출고 메뉴의 탭 (22번 IM-1403 A): 목록에만 둔다.
// 회수 탭의 건수 = 도착했는데 안 센 박스 + 열린 예외 (회수 목록의 숫자 칸과 같은 조회)
export function ShipmentTabs() {
  const { data } = useQuery({ queryKey: ["pickupCounts"], queryFn: fetchPickupCounts, staleTime: 60_000 });
  const approvals = useQuery({ queryKey: ["accidentApprovalCount"], queryFn: fetchApprovalCount, staleTime: 60_000 }).data;
  return (
    <LinkTabs
      label="배송 화면"
      tabs={[
        { to: "/shipments", text: "출고" },
        { to: "/courier-rates", text: "택배 운임표" },
        { to: "/remote-areas", text: "도서산간 기준" },
        { to: "/pickups", text: "회수", count: data && (data.COUNT_WAITING ?? 0) + (data.MANUAL_OPEN ?? 0) },
        ...(READY.lostClaims ? [{ to: "/lost-claims", text: "오지 않은 상품 심사" }] : []),
        { to: "/delivery-accidents", text: "배송 사고" },
        { to: "/delivery-accidents/approvals", text: "사고 승인", count: approvals?.pendingCnt },
      ]}
    />
  );
}
