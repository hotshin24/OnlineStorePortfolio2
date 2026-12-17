import { LinkTabs } from "../../components/ui/LinkTabs";

// 역할·권한 메뉴 탭 (화면 IM-723 A): 역할 | 정기 점검
export function RoleTabs() {
  return <LinkTabs label="역할·권한" tabs={[{ to: "/admin-roles", text: "역할" }, { to: "/admin-roles/review", text: "정기 점검" }]} />;
}
