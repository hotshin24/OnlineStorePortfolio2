import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchPlans } from "../../lib/production";
import { can, useMe } from "../../lib/session";

/** "생산 계획"의 탭 셋 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-2) */
export function PlanTabs() {
  const { data: me } = useMe();
  const approve = can(me, "SCM_PURCHASE_ORDER", "APPROVE");
  const wait = useQuery({ queryKey: ["productionPlans", "WAIT"], queryFn: () => fetchPlans(new URLSearchParams("waitingForMe=true&size=1")), enabled: approve });
  return <LinkTabs label="생산 계획" tabs={[{ to: "/production-plans", text: "생산 차수", count: approve ? wait.data?.totalCnt : undefined }, { to: "/season-plans", text: "시즌 계획" }, { to: "/target-costs", text: "목표 원가" }]} />;
}
