import { LinkTabs } from "../../components/ui/LinkTabs";

// 관리자 14 배치 메뉴 탭 2개 (IM-717 A): 목록 쪽에만 둔다 (상세에는 두지 않음, IM-575 A)
export function BatchTabs() {
  return <LinkTabs label="배치 메뉴" tabs={[{ to: "/batches", text: "작업 목록" }, { to: "/batches/runs", text: "실행 이력" }]} />;
}

