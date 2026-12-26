import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchDifferences } from "../../lib/settlement";

/** 대사 메뉴의 탭 (4차 정산, 30번, 태그 트리 관리자화면_4차확장/05 4장) */
export function ReconTabs() {
  const open = useQuery({ queryKey: ["settlementDifferences", "COUNT"], queryFn: () => fetchDifferences(new URLSearchParams("status=UNSOLVED&size=1")), staleTime: 60_000 });
  return <LinkTabs label="대사" tabs={[{ to: "/settlement-differences", text: "차이 건", count: open.data?.openCnt }, { to: "/settlement-runs", text: "대사 실행" }, { to: "/settlement-files", text: "받은 파일" }, { to: "/bank-transactions", text: "은행 거래" }]} />;
}
