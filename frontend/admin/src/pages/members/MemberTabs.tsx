import { LinkTabs } from "../../components/ui/LinkTabs";

// 회원 메뉴 탭 2개 (관리자 12, IM-680 C): 목록 쪽에만 둔다(상세에는 없음, IM-575 A와 같게)
export function MemberTabs({ manualCnt }: { manualCnt?: number }) {
  return (
    <LinkTabs label="회원 메뉴" tabs={[
      { to: "/members", text: "회원 목록" },
      { to: "/members/manual-grades", text: "수동 등급", count: manualCnt },
    ]} />
  );
}
