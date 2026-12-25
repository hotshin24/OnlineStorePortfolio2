import { LinkTabs } from "../../components/ui/LinkTabs";
import { can, useMe } from "../../lib/session";

/** 매출·상품 통계와 시뮬레이터 사이의 탭 (시뮬레이터-화면 A). 볼 수 없는 통계의 탭은 뺀다 */
export function StatTabs() {
  const { data: me } = useMe();
  return (
    <LinkTabs label="통계" tabs={[
      ...(can(me, "SYS_STAT_SALES") ? [{ to: "/stats/sales", text: "매출 통계" }] : []),
      ...(can(me, "SYS_STAT_PRODUCT") ? [{ to: "/stats/products", text: "상품 판매 통계" }] : []),
      { to: "/stats/simulator", text: "시뮬레이터" },
    ]} />
  );
}
